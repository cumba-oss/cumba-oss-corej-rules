package net.cumba.corej.core.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.RulePackageLoader;
import net.cumba.corej.core.exec.CdashScenarioRoster;
import net.cumba.corej.core.metadata.store.StoreMetadataProviderFactory;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.RulePackage;
import net.cumba.corej.core.model.ScenarioScope;
import net.cumba.corej.core.model.StandardRef;
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-corej-engine-cdash-scenarios} DS-D3 / C-13 — every {@code Scope.Scenarios} entry a
 * shipped rule carries names a scenario that exists, <b>exactly</b> (DS-D4: case-sensitive), in
 * every CDASHIG version its package binds, on the real seeded metadata store. A misspelt name would
 * otherwise ship as a permanent SKIP ({@code "CDASHIG 2-3 has no EG scenario …"}) that no gate
 * sees.
 *
 * <p>
 * ⚠ Loud on an empty fixture, as {@code LibraryProviderGuardTest} is: without the pickle the store
 * has no CDASH roster and every entry would pass by default — so the roster itself is asserted (the
 * scenario counts per version of {@code CdashStoreViewStoreTest}, P0 census) before any entry is
 * judged, and the guard never {@code assumeTrue}-skips. The checking function is pinned against a
 * planted misspelling, so the guard cannot go blind while the corpus ships no carrier.
 * </p>
 *
 * <p>
 * A version the IG lacks a scenario at is listed in {@link #NOT_AT_VERSION} (entry → versions),
 * never silently passed; it is empty while no shipped rule needs one.
 * </p>
 *
 * <p>
 * Pack review M2 / L8: the {@code .cdt} fixtures' {@code cdash_scenario=} declarations are judged
 * the same way — against the roster of the scenario's {@code #library-ref} CDASHIG version, the
 * dataset's name as its domain — and both checks assert how many entries they judged, so a dropped
 * scope (a loader that stops reading {@code Scenarios}, a fixture walk that finds no declaration)
 * reds instead of passing on nothing.
 * </p>
 */
class ScenarioNamesGuardTest
{

    /** The scenarios per stored CDASHIG version (the P0 census of the seeded store). */
    private static final Map<String, Integer> SCENARIOS = Map.of("2-1", 19, "2-2", 23, "2-3", 26);

    /** {@code DOMAIN: "name"} → the CDASHIG versions whose package may carry it unserved. */
    private static final Map<String, Set<String>> NOT_AT_VERSION = Map.of();

    /** The suites' root: the {@code .cdt} fixtures whose declarations are judged. */
    private static final Path SUITES = Path
            .of("src/test/resources/net/cumba/corej/core/ruletestsuites");

    private static final Pattern LIBRARY_REF = Pattern
            .compile("(?m)^#library-ref\\s+.*\\bstandard=cdashig\\s+version=(\\S+)");

    private static final Pattern DECLARATION = Pattern
            .compile("(?m)^dataset\\s+(\\S+)\\s+.*\\bcdash_scenario=\"([^\"]*)\"");

    private static StoreMetadataProviderFactory factory()
    {
        return MetadataStoreFixture.factory().orElseThrow(() -> new IllegalStateException(
                "No metadata store: set CDISC_PICKLE_CACHE_DIR — the scenario-name guard cannot"
                        + " judge any entry without the CDASHIG rosters"));
    }


    private static CdashScenarioRoster roster(StoreMetadataProviderFactory aFactory,
            String aVersion)
    {
        return aFactory.forCdash("cdashig", aVersion, List.of(), List.of())
                .orElseThrow(() -> new AssertionError("the store holds no cdashig/" + aVersion))
                .cdashScenarioRoster();
    }


    private static int scenarioCount(CdashScenarioRoster aRoster, List<String> aDomains)
    {
        int n = 0;
        for (String d : aDomains)
        {
            n += aRoster.domain(d).map(x -> x.scenarios().size()).orElse(0);
        }
        return n;
    }


    /** How many {@code Scope.Scenarios} entries {@code aRule} carries (L8: the judged count). */
    static int scenarioEntries(Rule aRule)
    {
        return aRule.getScope() == null || aRule.getScope().getScenarios() == null ? 0
                : aRule.getScope().getScenarios().size();
    }


    /**
     * The entries of {@code aRule} the roster lacks, as {@code DOMAIN: "name"}.
     *
     * @param aRule
     *            a rule
     * @param aRoster
     *            the version's roster
     * @return the unknown entries, in order
     */
    static List<String> unknownEntries(Rule aRule, CdashScenarioRoster aRoster)
    {
        List<String> out = new ArrayList<>();
        if (aRule.getScope() == null || aRule.getScope().getScenarios() == null)
        {
            return out;
        }
        for (ScenarioScope e : aRule.getScope().getScenarios())
        {
            if (aRoster.domain(e.getDomain()).flatMap(d -> d.scenario(e.getScenario())).isEmpty())
            {
                out.add(e.getDomain() + ": \"" + e.getScenario() + "\"");
            }
        }
        return out;
    }


    /**
     * The {@code cdash_scenario=} declarations of one {@code .cdt} text its CDASHIG roster lacks,
     * as {@code DOMAIN: "name"}; each judged declaration is added to {@code aJudged}. A declaration
     * without a CDASHIG {@code #library-ref} is reported too: the harness would take it at its
     * word.
     *
     * @param aCdt
     *            the scenario text
     * @param aRosters
     *            the roster of a CDASHIG version ({@code 2-3})
     * @param aJudged
     *            receives every judged declaration
     * @return the unknown declarations, in order
     */
    static List<String> unknownDeclarations(String aCdt,
            Function<String, CdashScenarioRoster> aRosters, List<String> aJudged)
    {
        List<String> out = new ArrayList<>();
        Matcher ref = LIBRARY_REF.matcher(aCdt);
        String version = ref.find() ? ref.group(1) : null;
        Matcher m = DECLARATION.matcher(aCdt);
        while (m.find())
        {
            String domain = m.group(1).toUpperCase(java.util.Locale.ROOT);
            String entry = domain + ": \"" + m.group(2) + "\"";
            aJudged.add(entry);
            if (version == null)
            {
                out.add(entry + " (no CDASHIG #library-ref: nothing binds a roster)");
            }
            else if (aRosters.apply(version).domain(domain).flatMap(d -> d.scenario(m.group(2)))
                    .isEmpty())
            {
                out.add(entry + " is no scenario of cdashig/" + version);
            }
        }
        return out;
    }


    @Test
    void theRostersAreServed_soTheGuardIsNotBlind()
    {
        StoreMetadataProviderFactory f = factory();
        List<String> domains = List.of("DA", "DD", "DM", "DS", "EG", "GF", "LB", "MB", "MI", "MS",
                "PC", "PE", "SA", "SC", "VS");
        SCENARIOS.forEach((version, count) ->
        {
            CdashScenarioRoster r = roster(f, version);
            assertTrue(r.isBound(), version);
            assertEquals(count, scenarioCount(r, domains), "scenarios of cdashig/" + version);
            assertTrue(r.domain("EG")
                    .flatMap(d -> d.scenario("Central Reading with Investigator Assessment"))
                    .isPresent(), version);
        });
    }


    @Test
    void aPlantedMisspellingIsReported() throws IOException
    {
        RulePackage pkg = RulePackageLoader.loadFromString("""
                {"rules":{"P":{"Core":{"Id":"T-P"},"Sensitivity":"Record",
                  "Scope":{"Scenarios":[{"Domain":"EG","Scenario":"Central reading"},
                    {"Domain":"EG","Scenario":"Local Reading"}]},
                  "Outcome":{"Message":"m"},"Check":{"expression":"not empty(STUDYID)"}}}}""");
        assertEquals(List.of("EG: \"Central reading\""),
                unknownEntries(pkg.getRules().get("P"), roster(factory(), "2-3")));
    }


    @Test
    void aPlantedFixtureMisspellingIsReported()
    {
        StoreMetadataProviderFactory f = factory();
        List<String> judged = new ArrayList<>();
        String cdt = """
                #!RuleTest
                #test X expect=skipped domain=EG
                #library-ref standard=cdashig version=2-3
                dataset EG cdash_scenario="Local reading"
                col STUDYID type=Char
                dataset LB cdash_scenario="Local Processing"
                col STUDYID type=Char
                """;
        assertEquals(List.of("EG: \"Local reading\" is no scenario of cdashig/2-3"),
                unknownDeclarations(cdt, v -> roster(f, v), judged));
        assertEquals(2, judged.size(), "both declarations judged: " + judged);
        assertEquals(List
                .of("EG: \"Local Reading\" (no CDASHIG #library-ref: nothing binds a" + " roster)"),
                unknownDeclarations("""
                        #!RuleTest
                        dataset EG cdash_scenario="Local Reading"
                        """, v -> roster(f, v), new ArrayList<>()));
    }


    @Test
    void everyFixtureDeclarationNamesAScenarioOfItsLibraryRefVersion() throws IOException
    {
        StoreMetadataProviderFactory f = factory();
        Map<String, CdashScenarioRoster> rosters = new java.util.HashMap<>();
        List<String> failures = new ArrayList<>();
        List<String> judged = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SUITES))
        {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".cdt")).sorted()
                    .toList())
            {
                for (String u : unknownDeclarations(Files.readString(file),
                        v -> rosters.computeIfAbsent(v, x -> roster(f, x)), judged))
                {
                    failures.add(SUITES.relativize(file) + ": " + u);
                }
            }
        }
        // L8: the walk judged declarations, and every distinct one the corpus ships (measured
        // 2026-11-05: four names over EG, LB, GF, MI, PC) — a dropped scope cannot pass on nothing
        assertTrue(judged.size() >= 33, "fixture declarations judged: " + judged.size());
        assertTrue(new TreeSet<>(judged).size() >= 6,
                "distinct DOMAIN: \"name\" declarations judged: " + new TreeSet<>(judged));
        assertEquals(List.of(), failures);
    }


    @Test
    void everyShippedScenarioEntryExistsInEveryCdashigVersionItsPackageBinds() throws IOException
    {
        StoreMetadataProviderFactory f = factory();
        List<String> failures = new ArrayList<>();
        int packages = 0;
        int judged = 0;
        try (Stream<Path> files = Files.list(CorpusPaths.rules()))
        {
            for (Path file : files.filter(p -> p.getFileName().toString().startsWith("rules-"))
                    .sorted().toList())
            {
                RulePackage pkg = RulePackageLoader.load(file);
                for (StandardRef ref : pkg.getStandards() == null ? List.<StandardRef> of()
                        : pkg.getStandards())
                {
                    if (ref.id() == null || !ref.id().startsWith("cdashig/"))
                    {
                        continue;
                    }
                    String version = ref.id().substring("cdashig/".length());
                    packages++;
                    CdashScenarioRoster r = roster(f, version);
                    for (Rule rule : pkg.getRules().values())
                    {
                        judged += scenarioEntries(rule);
                        for (String entry : unknownEntries(rule, r))
                        {
                            if (!NOT_AT_VERSION.getOrDefault(entry, Set.of()).contains(version))
                            {
                                failures.add(file.getFileName() + " " + rule.effectiveId() + " "
                                        + entry + " is no scenario of cdashig/" + version);
                            }
                        }
                    }
                }
            }
        }
        assertFalse(packages == 0, "no CDASHIG package found under " + CorpusPaths.rules());
        // L8: entries were judged, not only packages found — a loader that dropped Scenarios (or
        // a corpus whose carriers lost the key) would otherwise pass on zero entries. The floor is
        // COREJ-CDASH-1871's one entry in each of the three CDASHIG packages (2026-11-05).
        assertTrue(judged >= 3, "Scope.Scenarios entries judged: " + judged);
        assertEquals(List.of(), failures);
    }
}
