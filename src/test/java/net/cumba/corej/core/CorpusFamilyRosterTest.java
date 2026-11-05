package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.cumba.corej.core.doc.FindingsSnapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code PLAN-engine-corpus-unowned-gaps} UG-6 (UG-D7): the corpus's rule families are ONE roster
 * ({@link CorpusPaths#RELEASED_FAMILIES}, {@link CorpusPaths#UNRELEASED_FAMILIES}), and the roster
 * is checked against the disk in every build — a sixth family directory under
 * {@code rules-src/checks/} or the scenario tree is red here, where the hand-written lists it
 * replaced skipped it silently (and the release split shipped it by default). Also checked here,
 * always on (the snapshot run itself is opt-in): {@link FindingsSnapshot#FAMILIES} names exactly
 * the families whose {@code sdtmig-3-4} package the generated manifest carries.
 *
 * <p>
 * The disk-derived set must be non-empty, and a missing directory FAILS — an empty roster that
 * equals nothing would be a silent pass (memory {@code silent-disarming-guards}).
 * </p>
 */
class CorpusFamilyRosterTest
{

    private static final Path CHECKS = CorpusPaths.moduleDir().resolve("rules-src")
            .resolve("checks");

    private static final Path SCENARIOS = CorpusPaths.moduleDir()
            .resolve("src/test/resources/net/cumba/corej/core/ruletestsuites");

    @TempDir
    Path temp;

    /** The family directory names directly under {@code aRoot}; a missing root fails. */
    static Set<String> diskFamilies(Path aRoot)
    {
        if (!Files.isDirectory(aRoot))
        {
            throw new IllegalStateException("no family root " + aRoot);
        }
        Set<String> out = new TreeSet<>();
        try (Stream<Path> dirs = Files.list(aRoot))
        {
            dirs.filter(Files::isDirectory).map(d -> d.getFileName().toString()).forEach(out::add);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
        if (out.isEmpty())
        {
            throw new IllegalStateException("no family directory under " + aRoot);
        }
        return out;
    }


    /**
     * The roster violations of one tree: the rosters overlapping, or the authored and the scenario
     * family directories not equal to their union (scenario names lower-case).
     */
    static List<String> violations(Path aChecks, Path aScenarios, Collection<String> aReleased,
            Collection<String> aUnreleased)
    {
        List<String> out = new ArrayList<>();
        Set<String> both = new TreeSet<>(aReleased);
        both.retainAll(aUnreleased);
        if (!both.isEmpty())
        {
            out.add("in both rosters: " + both);
        }
        Set<String> union = new TreeSet<>(aReleased);
        union.addAll(aUnreleased);
        Set<String> authored = diskFamilies(aChecks);
        if (!authored.equals(union))
        {
            out.add(aChecks + " holds " + authored + ", the roster names " + union);
        }
        Set<String> lower = new TreeSet<>();
        union.forEach(f -> lower.add(f.toLowerCase(Locale.ROOT)));
        Set<String> scenarios = diskFamilies(aScenarios);
        if (!scenarios.equals(lower))
        {
            out.add(aScenarios + " holds " + scenarios + ", the roster names " + lower);
        }
        return out;
    }


    /**
     * The families whose {@code rules-<family>-sdtmig-3-4.json} package {@code aManifest} carries,
     * against {@code aFamilies}; empty when they agree.
     */
    static List<String> snapshotFamilyViolations(JsonNode aManifest, Collection<String> aFamilies)
    {
        Set<String> packaged = new TreeSet<>();
        for (JsonNode pkg : aManifest.path("packages"))
        {
            String file = pkg.path("file").asText();
            String family = pkg.path("family").asText();
            if (file.equals("rules-" + family.toLowerCase(Locale.ROOT) + "-"
                    + FindingsSnapshot.STANDARD + "-" + FindingsSnapshot.VERSION + ".json"))
            {
                packaged.add(family);
            }
        }
        Set<String> named = new TreeSet<>(aFamilies);
        return packaged.equals(named) ? List.of()
                : List.of("the manifest packages " + FindingsSnapshot.STANDARD + "-"
                        + FindingsSnapshot.VERSION + " for " + packaged + ", the snapshot names "
                        + named);
    }


    @Test
    void theRealTreeHoldsExactlyTheRosteredFamilies()
    {
        assertEquals(List.of(), violations(CHECKS, SCENARIOS, CorpusPaths.RELEASED_FAMILIES,
                CorpusPaths.UNRELEASED_FAMILIES));
        assertEquals(List.of("CDISC", "COREJ", "DRAFT", "FDA", "PMDA"), CorpusPaths.families());
        Set<String> publishers = new HashSet<>(CorpusPaths.RELEASED_FAMILIES);
        assertTrue(publishers.containsAll(CorpusPaths.PUBLISHER_FAMILIES),
                "the publishers are released families");
        assertFalse(CorpusPaths.PUBLISHER_FAMILIES.contains("COREJ"), "COREJ is our own family");
    }


    @Test
    void theSnapshotNamesExactlyTheManifestsSdtmig34Families() throws IOException
    {
        JsonNode manifest = new ObjectMapper()
                .readTree(CorpusPaths.rules("packages.json").toFile());
        assertTrue(manifest.path("packages").size() > 0, "an empty manifest: vacuous");
        assertEquals(List.of(), snapshotFamilyViolations(manifest, FindingsSnapshot.FAMILIES));
    }


    @Test
    void aSixthFamilyDirectoryIsRed() throws IOException
    {
        Path checks = familyTree("checks", CorpusPaths.families());
        Path scenarios = familyTree("suites", CorpusPaths.scenarioFamilies());
        assertEquals(List.of(), violations(checks, scenarios, CorpusPaths.RELEASED_FAMILIES,
                CorpusPaths.UNRELEASED_FAMILIES), "the control: the roster's own tree");
        Files.createDirectory(checks.resolve("SPONSOR"));
        assertEquals(1, violations(checks, scenarios, CorpusPaths.RELEASED_FAMILIES,
                CorpusPaths.UNRELEASED_FAMILIES).size());
        Files.createDirectory(scenarios.resolve("sponsor"));
        assertEquals(2, violations(checks, scenarios, CorpusPaths.RELEASED_FAMILIES,
                CorpusPaths.UNRELEASED_FAMILIES).size());
    }


    @Test
    void aFamilyInBothRostersIsRed() throws IOException
    {
        Path checks = familyTree("checks", CorpusPaths.families());
        Path scenarios = familyTree("suites", CorpusPaths.scenarioFamilies());
        List<String> v = violations(checks, scenarios,
                List.of("CDISC", "COREJ", "DRAFT", "FDA", "PMDA"), CorpusPaths.UNRELEASED_FAMILIES);
        assertEquals(List.of("in both rosters: [DRAFT]"), v);
    }


    @Test
    void aMissingOrEmptyFamilyRootFailsNeverPasses() throws IOException
    {
        assertThrows(IllegalStateException.class, () -> diskFamilies(temp.resolve("absent")));
        Path empty = Files.createDirectory(temp.resolve("empty"));
        assertThrows(IllegalStateException.class, () -> diskFamilies(empty));
    }


    @Test
    void aManifestWithoutAFamilysPackageIsRed() throws IOException
    {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode manifest = mapper.readTree("{\"packages\":["
                + "{\"file\":\"rules-cdisc-sdtmig-3-4.json\",\"family\":\"CDISC\"},"
                + "{\"file\":\"rules-fda-sdtmig-3-4.json\",\"family\":\"FDA\"},"
                + "{\"file\":\"rules-fda-sendig-3-1.json\",\"family\":\"FDA\"}]}");
        assertEquals(List.of(), snapshotFamilyViolations(manifest, List.of("CDISC", "FDA")));
        assertEquals(1, snapshotFamilyViolations(manifest, List.of("CDISC", "FDA", "PMDA")).size());
        assertEquals(1, snapshotFamilyViolations(manifest, List.of("CDISC")).size());
    }


    private Path familyTree(String aName, List<String> aFamilies) throws IOException
    {
        Path root = Files.createDirectory(temp.resolve(aName));
        for (String f : aFamilies)
        {
            Files.createDirectory(root.resolve(f));
        }
        return root;
    }
}
