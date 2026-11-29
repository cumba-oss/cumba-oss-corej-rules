package net.cumba.corej.core.census;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.census.ReachClassifier.Library;
import net.cumba.corej.core.census.RouteCoverageCensus.Cover;
import net.cumba.corej.core.census.RouteCoverageCensus.Inputs;
import net.cumba.corej.core.census.RouteCoverageCensus.Kind;
import net.cumba.corej.core.census.RouteCoverageCensus.Legit;
import net.cumba.corej.core.census.RouteCoverageCensus.Legitimacy;
import net.cumba.corej.core.census.RouteCoverageCensus.ModelExclusion;
import net.cumba.corej.core.census.RouteCoverageCensus.Result;
import net.cumba.corej.core.census.RouteCoverageCensus.Route;
import net.cumba.corej.core.census.RouteCoverageCensus.ScenarioIn;
import net.cumba.corej.core.census.RouteCoverageCensus.State;
import net.cumba.corej.core.census.RouteCoverageCensus.Store;
import net.cumba.corej.core.census.RouteCoverageCensus.Subject;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRuleSelector;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The route census ({@code PLAN-corej-route-coverage} section 3 (a); controls K1–K9, K16, K18–K20
 * of section 3 (e)), on synthetic rules loaded by the authoring assembler, scenarios parsed by the
 * engine's own {@link RuleTestCdt}, and a stub store — written red-first against a stub census that
 * returns no subject and no state (lane SA-RC, rule round 2026-11-SA).
 */
class RouteCoverageCensusTest
{

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private static final String SDTM = "SDTMIG 3.4";

    private static final String ADAM = "ADAMIG 1.3";

    // ---- the stub store -----------------------------------------------------------------------

    /** A store over hand-written tables: package → dataset → variable → core. */
    static final class StubStore implements Store
    {

        final Map<String, Map<String, Map<String, String>>> cores = new TreeMap<>();

        final Map<String, Map<String, String>> classes = new TreeMap<>();

        final Map<String, Map<String, String>> model = new TreeMap<>();

        final Map<String, List<String>> adam = new TreeMap<>();

        /** package → domain → field → core: a scenario-only CDASH domain's scenario fields. */
        final Map<String, Map<String, Map<String, String>>> scenarios = new TreeMap<>();

        StubStore scenarioFields(String aPkg, String aDomain, String... aFieldCore)
        {
            Map<String, String> m = scenarios.computeIfAbsent(aPkg, k -> new TreeMap<>())
                    .computeIfAbsent(aDomain, k -> new LinkedHashMap<>());
            for (int i = 0; i < aFieldCore.length; i += 2)
            {
                m.put(aFieldCore[i], aFieldCore[i + 1]);
            }
            return this;
        }

        /** package → dataset → variable → core: the store's derived walk of a SUPP / SQ dataset. */
        final Map<String, Map<String, Map<String, String>>> walks = new TreeMap<>();

        StubStore walk(String aPkg, String aDataset, String... aVarCore)
        {
            Map<String, String> m = walks.computeIfAbsent(aPkg, k -> new TreeMap<>())
                    .computeIfAbsent(aDataset, k -> new LinkedHashMap<>());
            for (int i = 0; i < aVarCore.length; i += 2)
            {
                m.put(aVarCore[i], aVarCore[i + 1]);
            }
            return this;
        }


        StubStore dataset(String aPkg, String aDataset, String aClass, String... aVarCore)
        {
            Map<String, String> m = cores.computeIfAbsent(aPkg, k -> new TreeMap<>())
                    .computeIfAbsent(aDataset, k -> new LinkedHashMap<>());
            for (int i = 0; i < aVarCore.length; i += 2)
            {
                m.put(aVarCore[i], aVarCore[i + 1]);
            }
            classes.computeIfAbsent(aPkg, k -> new TreeMap<>()).put(aDataset, aClass);
            return this;
        }


        StubStore model(String aPkg, String aDataset, String aClass, String... aNameRole)
        {
            Map<String, String> m = model.computeIfAbsent(aPkg + "|" + aDataset + "|" + aClass,
                    k -> new TreeMap<>());
            for (int i = 0; i < aNameRole.length; i += 2)
            {
                m.put(aNameRole[i], aNameRole[i + 1]);
            }
            return this;
        }


        StubStore adam(String aPkg, String aStructure, String... aRequired)
        {
            adam.put(aPkg + "|" + aStructure, List.of(aRequired));
            return this;
        }


        @Override
        public Library library(String aPackageName)
        {
            Map<String, Map<String, String>> tables = cores.getOrDefault(aPackageName, Map.of());
            return new Library()
            {

                @Override
                public boolean known()
                {
                    return !tables.isEmpty();
                }


                @Override
                public boolean defines(String aDomain)
                {
                    return tables.containsKey(aDomain);
                }


                @Override
                public Set<String> variables(String aDomain)
                {
                    return tables.getOrDefault(aDomain, Map.of()).keySet();
                }


                @Override
                public @Nullable String classOf(String aDomain)
                {
                    return classes.getOrDefault(aPackageName, Map.of()).get(aDomain);
                }


                @Override
                public Set<String> classVariables(String aClass)
                {
                    return Set.of();
                }


                @Override
                public Set<String> domains()
                {
                    return tables.keySet();
                }


                @Override
                public @Nullable String core(String aDomain, String aVariable)
                {
                    return tables.getOrDefault(aDomain, Map.of()).get(aVariable);
                }


                @Override
                public Map<String, String> modelVariables(String aDomain, String aClass)
                {
                    return model.getOrDefault(aPackageName + "|" + aDomain + "|" + aClass,
                            Map.of());
                }


                @Override
                public @Nullable Map<String, String> standardCores(String aDataset)
                {
                    return walks.getOrDefault(aPackageName, Map.of()).get(aDataset);
                }


                @Override
                public @Nullable Map<String, String> scenarioCores(String aDomain)
                {
                    return scenarios.getOrDefault(aPackageName, Map.of()).get(aDomain);
                }
            };
        }


        @Override
        public @Nullable List<String> adamRequired(String aPackageName, String aStructure)
        {
            return adam.get(aPackageName + "|" + aStructure);
        }
    }

    // ---- synthetic rules and scenarios --------------------------------------------------------

    /** A loaded synthetic rule at one standard version. */
    static Rule rule(String aId, String aStandard, String aVersion, String aScope,
            String aRequirements, String aCheck, String aExtra)
        throws IOException
    {
        String org = aId.substring(0, aId.indexOf('-'));
        JsonNode tree = YAML.readTree("Core:\n  Id: \"" + aId + "\"\n  Status: \"Published\"\n"
                + "  Version: \"1\"\nDescription: \"synthetic\"\nSeverity: \"Warning\"\n"
                + "Executability: \"Fully Executable\"\nScope:\n" + aScope + aRequirements
                + "Check:\n  expression: >-\n    " + aCheck + "\n"
                + "Outcome:\n  Message: \"synthetic\"\n" + aExtra + "Standards:\n- Organization: \""
                + org + "\"\n  Standards:\n  - Name: \"" + aStandard + "\"\n    Version: \""
                + aVersion + "\"\n    References:\n    - Origin: \"COREJ Conformance Rules\"\n"
                + "      Rule_Identifier:\n        Id: \"" + aId + "\"\n        Version: \"1\"\n"
                + "      Version: \"1.0\"\n");
        return MergeEquivalenceArm.load(tree, AuthoredRuleAssembler.standardsOf(tree).getFirst(),
                aId);
    }


    static String domains(String... aDomains)
    {
        StringBuilder b = new StringBuilder("  Domains:\n    Include:\n");
        for (String d : aDomains)
        {
            b.append("    - \"").append(d).append("\"\n");
        }
        return b.toString();
    }


    /** A scenario: {@code #test} line, an optional {@code #library}, then CDT blocks. */
    static ScenarioIn scenario(String aFamily, String aFile, String aId, String aExpect,
            String aDomain, @Nullable String aLibrary, String aBlocks)
    {
        String text = "#!RuleTest\n#test " + aId + " expect=" + aExpect + " domain=" + aDomain
                + "\n" + (aLibrary == null ? "" : "#library " + aLibrary + "\n") + aBlocks;
        try
        {
            return new ScenarioIn(aFamily, aFamily + "/" + aId + "/" + aFile,
                    RuleTestCdt.parse(text, aFile, null));
        }
        catch (RuntimeException e)
        {
            throw new IllegalStateException("scenario " + aFile + " does not parse:\n" + text, e);
        }
    }


    /** One CDT block: {@code dataset NAME}, char columns, rows of {@code |}-joined cells. */
    static String block(String aName, List<String> aColumns, String... aRows)
    {
        StringBuilder b = new StringBuilder("dataset ").append(aName).append('\n');
        aColumns.forEach(c -> b.append("col ").append(c).append(" type=Char\n"));
        b.append("---\n");
        for (String r : aRows)
        {
            b.append(r).append('\n');
        }
        return b.append("---\n\n").toString();
    }


    static Result run(Map<String, Map<String, Map<String, Rule>>> aPackages,
            List<ScenarioIn> aScenarios, Store aStore, List<ModelExclusion> aExceptions)
    {
        return RouteCoverageCensus.run(new Inputs(aPackages, aScenarios, aStore, aExceptions));
    }


    static Map<String, Map<String, Map<String, Rule>>> packages(String aFamily, String aPkgKey,
            Rule... aRules)
    {
        Map<String, Rule> byId = new TreeMap<>();
        for (Rule r : aRules)
        {
            byId.put(r.getCore().getId(), r);
        }
        Map<String, Map<String, Rule>> pk = new TreeMap<>();
        pk.put(aPkgKey, byId);
        Map<String, Map<String, Map<String, Rule>>> out = new TreeMap<>();
        out.put(aFamily, pk);
        return out;
    }


    static @Nullable Route route(Result aResult, String aRule, Kind aKind, String aSubject,
            State aState)
    {
        String key = String.join("|", aRule, aKind.name(), aSubject, aState.name());
        return aResult.roster().stream().filter(r -> r.key().equals(key)).findFirst().orElse(null);
    }


    static Route must(Result aResult, String aRule, Kind aKind, String aSubject, State aState)
    {
        Route r = route(aResult, aRule, aKind, aSubject, aState);
        assertNotNull(r, "no roster row " + aRule + "|" + aKind + "|" + aSubject + "|" + aState
                + " in " + aResult.roster());
        return r;
    }


    /** An SDTMIG 3.4 AE (Events) with C and D permissible, STUDYID / USUBJID required. */
    static StubStore aeStore()
    {
        return new StubStore().dataset(SDTM, "AE", "Events", "STUDYID", "Req", "USUBJID", "Req",
                "AETERM", "Req", "C", "Perm", "D", "Perm", "A", "Perm");
    }

    private static final List<String> AE_BASE = List.of("STUDYID", "USUBJID", "AETERM");

    // ---- K1 / K2: a skip never covers an Any member's ABSENT (RV-MFX2 H1) ---------------------

    private static Rule anyRule() throws IOException
    {
        return rule("COREJ-SDTM-9981", "SDTMIG", "3.4", domains("AE"),
                "Requirements:\n  Variables:\n    Any:\n    - \"C\"\n    - \"D\"\n",
                "C == \"x\" or D == \"y\"", "");
    }


    private static List<ScenarioIn> k1Scenarios()
    {
        String lib = "standard=sdtmig version=3-4";
        List<ScenarioIn> s = new ArrayList<>();
        s.add(scenario("corej", "skip-AE.cdt", "COREJ-SDTM-9981", "skipped", "AE", lib,
                block("AE", AE_BASE, "S | 1 | t")));
        s.add(scenario("corej", "both-AE.cdt", "COREJ-SDTM-9981", "violation", "AE", lib, block(
                "AE", List.of("STUDYID", "USUBJID", "AETERM", "C", "D"), "S | 1 | t | x | y")));
        return s;
    }


    @Test
    void k1_aSkipWithTheMemberAbsentDoesNotCoverItsAbsentState() throws IOException
    {
        Result r = run(packages("corej", "sdtmig-3-4", anyRule()), k1Scenarios(), aeStore(),
                List.of());
        Route c = must(r, "COREJ-SDTM-9981", Kind.ANY, "C", State.ABSENT);
        assertEquals(RouteCoverageCensus.Demand.DEMANDED, c.demand(), c.toString());
        assertEquals(RouteCoverageCensus.Coverage.UNCOVERED, c.coverage(), c.toString());
        assertEquals(RouteCoverageCensus.Coverage.COVERED,
                must(r, "COREJ-SDTM-9981", Kind.ANY, "C", State.PRESENT).coverage());
    }


    @Test
    void k2_anExecutingScenarioWithTheMemberAbsentAndAnotherPresentCoversIt() throws IOException
    {
        List<ScenarioIn> s = new ArrayList<>(k1Scenarios());
        s.add(scenario("corej", "d-only-AE.cdt", "COREJ-SDTM-9981", "violation", "AE",
                "standard=sdtmig version=3-4",
                block("AE", List.of("STUDYID", "USUBJID", "AETERM", "D"), "S | 1 | t | y")));
        Result r = run(packages("corej", "sdtmig-3-4", anyRule()), s, aeStore(), List.of());
        assertEquals(RouteCoverageCensus.Coverage.COVERED,
                must(r, "COREJ-SDTM-9981", Kind.ANY, "C", State.ABSENT).coverage());
    }

    // ---- K3: the quoted presence spelling names a subject (RV-MFX2 M2) ------------------------


    @Test
    void k3_aQuotedPresenceArgumentIsASubject() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9982", "SDTMIG", "3.4", domains("AE"), "", "var_exists(\"C\")",
                "");
        Map<String, Subject> s = RouteCoverageCensus.subjects("COREJ-SDTM-9982", rule);
        assertTrue(s.containsKey("COL|C"), s.toString());
        assertTrue(s.get("COL|C").reasons().contains(RouteCoverageCensus.Reason.PRESENCE));
        Result r = run(packages("corej", "sdtmig-3-4", rule), List.of(), aeStore(), List.of());
        assertNotNull(route(r, "COREJ-SDTM-9982", Kind.COL, "C", State.PRESENT));
    }


    /**
     * A computed presence argument that is no reference and no literal
     * ({@code var_exists(concat(…))}, {@code CDISC-CG0375}) is a {@code CMP} subject spelled as the
     * rule writes it (I2: the authored spelling is the route identity), never as the engine's AST
     * record text, which re-keys the roster on any engine refactor of {@code Expr} (P2).
     */
    @Test
    void p2_aComputedPresenceCallIsSpelledAsAuthored() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9983", "SDTMIG", "3.4", domains("AE"), "",
                "not empty(C) and not var_exists(concat(\"ADSL.\", C))", "");
        Map<String, Subject> s = RouteCoverageCensus.subjects("COREJ-SDTM-9983", rule);
        assertTrue(s.containsKey("CMP|concat(\"ADSL.\", C)"), s.keySet().toString());
        assertTrue(s.keySet().stream().noneMatch(k -> k.contains("Call[")), s.keySet().toString());
    }

    // ---- K4 / K5: wildcard seeding (RV-MFX2 M1, RV-RC L2) -------------------------------------

    private static final String ADSL_SCOPE = "  Data_Structures:\n    Include:\n"
            + "    - \"SUBJECT LEVEL ANALYSIS DATASET\"\n";

    private static final String XX = "wildcards:\n  xx:\n    min: 1\n    max: 99\n";

    private static StubStore adamStore()
    {
        return new StubStore().adam(ADAM, "SUBJECT LEVEL ANALYSIS DATASET", "STUDYID", "USUBJID",
                "TRTxxP");
    }


    @Test
    void k4i_twoPatternsWithTheSameGroupsEachSeedAndRealiseTheOthersAbsence() throws IOException
    {
        Rule rule = rule("CDISC-AD9964", "ADaMIG", "1.3", ADSL_SCOPE, "",
                "var_exists(\"TRTxxAN\") and not var_exists(\"TRTxxA\")", XX);
        assertTrue(RouteCoverageCensus.patternCanBeAbsent("TRTxxAN", List.of("TRTxxAN", "TRTxxA")));
        assertTrue(RouteCoverageCensus.patternCanBeAbsent("TRTxxA", List.of("TRTxxAN", "TRTxxA")));
        String lib = "standard=adamig version=1-3";
        List<ScenarioIn> s = List.of(
                scenario("cdisc", "an-only-ADSL.cdt", "CDISC-AD9964", "violation", "ADSL", lib,
                        block("ADSL", List.of("STUDYID", "USUBJID", "TRT01AN"), "S | 1 | 1")),
                scenario("cdisc", "a-only-ADSL.cdt", "CDISC-AD9964", "noViolation", "ADSL", lib,
                        block("ADSL", List.of("STUDYID", "USUBJID", "TRT01A"), "S | 1 | A")),
                scenario("cdisc", "both-ADSL.cdt", "CDISC-AD9964", "noViolation", "ADSL", lib,
                        block("ADSL", List.of("STUDYID", "USUBJID", "TRT01A", "TRT01AN"),
                                "S | 1 | A | 1")));
        Result r = run(packages("cdisc", "adamig-1-3", rule), s, adamStore(), List.of());
        Route aAbsent = must(r, "CDISC-AD9964", Kind.PAT, "TRTxxA", State.ABSENT);
        assertEquals(RouteCoverageCensus.Demand.DEMANDED, aAbsent.demand());
        assertEquals(RouteCoverageCensus.Coverage.COVERED, aAbsent.coverage(),
                "TRT01A absent is realised by TRT01AN's tuple, live");
        // TRT01AN absent occurs only beside TRT01A, where the Check is FALSE either way: masked
        assertEquals(RouteCoverageCensus.Coverage.MASKED_ONLY,
                must(r, "CDISC-AD9964", Kind.PAT, "TRTxxAN", State.ABSENT).coverage());
        assertEquals(RouteCoverageCensus.Coverage.COVERED,
                must(r, "CDISC-AD9964", Kind.PAT, "TRTxxAN", State.PRESENT).coverage());
    }


    @Test
    void k4ii_onlyTheUnionCoveringNameSeedsAndItsAbsenceIsTheExpansionGate() throws IOException
    {
        List<String> names = List.of("TRTxxP", "TRTxxA", "TRxxPGy");
        assertTrue(RouteCoverageCensus.patternCanBeAbsent("TRTxxP", names));
        assertTrue(RouteCoverageCensus.patternCanBeAbsent("TRTxxA", names));
        assertFalse(RouteCoverageCensus.patternCanBeAbsent("TRxxPGy", names),
                "Step 5's cross-join of TRTxxP and TRTxxA cannot cover y");
        Rule rule = rule("CDISC-AD9965", "ADaMIG", "1.3", ADSL_SCOPE, "",
                "not empty(TRxxPGy) and empty(TRTxxP) and empty(TRTxxA)",
                "wildcards:\n  xx:\n    min: 1\n    max: 99\n  y:\n    min: 1\n    max: 9\n");
        List<ScenarioIn> s = List.of(scenario("cdisc", "g-only-ADSL.cdt", "CDISC-AD9965",
                "violation", "ADSL", "standard=adamig version=1-3",
                block("ADSL", List.of("STUDYID", "USUBJID", "TR01PG1"), "S | 1 | G")));
        Result r = run(packages("cdisc", "adamig-1-3", rule), s, adamStore(), List.of());
        assertEquals(RouteCoverageCensus.Demand.EXPANSION_GATE,
                must(r, "CDISC-AD9965", Kind.PAT, "TRxxPGy", State.ABSENT).demand());
        List<Cover> covers = r.covers().stream()
                .filter(c -> c.state() == State.ABSENT && c.kind() == Kind.PAT).toList();
        assertTrue(covers.stream().anyMatch(c -> c.subject().equals("TRTxxP")), covers.toString());
        assertTrue(covers.stream().anyMatch(c -> c.subject().equals("TRTxxA")), covers.toString());
    }


    @Test
    void k5_aSinglePatternsAbsenceIsTheExpansionGate() throws IOException
    {
        Rule rule = rule("CDISC-AD9966", "ADaMIG", "1.3", ADSL_SCOPE, "", "not empty(*FL)", "");
        Result r = run(packages("cdisc", "adamig-1-3", rule), List.of(), adamStore(), List.of());
        assertEquals(RouteCoverageCensus.Demand.EXPANSION_GATE,
                must(r, "CDISC-AD9966", Kind.PAT, "*FL", State.ABSENT).demand());
        assertEquals(RouteCoverageCensus.Demand.DEMANDED,
                must(r, "CDISC-AD9966", Kind.PAT, "*FL", State.PRESENT).demand());
    }

    // ---- K6: a cover counts only on a legitimate (dataset, version) of its own (RV-MFX2 M3) ---


    @Test
    void k6_aDmWithoutUsubjidDoesNotCoverUsubjidAbsenceWhichIsDemandedOnTs() throws IOException
    {
        StubStore store = new StubStore()
                .dataset(SDTM, "DM", "Special-Purpose", "STUDYID", "Req", "USUBJID", "Req")
                .dataset(SDTM, "TS", "Trial Design", "STUDYID", "Req", "TSPARMCD", "Req");
        Rule rule = rule("COREJ-SDTM-9983", "SDTMIG", "3.4", domains("DM", "TS"), "",
                "not empty(USUBJID) and STUDYID == \"S\"", "");
        List<ScenarioIn> s = List
                .of(scenario("corej", "no-usubjid-DM.cdt", "COREJ-SDTM-9983", "noViolation", "DM",
                        "standard=sdtmig version=3-4", block("DM", List.of("STUDYID"), "S")));
        Result r = run(packages("corej", "sdtmig-3-4", rule), s, store, List.of());
        Route u = must(r, "COREJ-SDTM-9983", Kind.COL, "USUBJID", State.ABSENT);
        assertEquals(RouteCoverageCensus.Demand.DEMANDED, u.demand(), "legitimate on TS");
        assertEquals(RouteCoverageCensus.Coverage.ILLEGIT_ONLY, u.coverage(),
                "USUBJID is Required in DM");
    }

    // ---- RC-Q1 (a+): a state that definitely fires the rule is demanded (owner 2026-11-28) ------


    /**
     * RC-Q1 (a+), RV-RC1 H1: a state I6 calls illegitimate everywhere is still demanded when, with
     * every other column legitimate, it definitely fires the rule — and a cover on that shape
     * counts. A state the Check does not decide to a violation, or decides only by a value, stays
     * not demanded (K6's shape keeps its strict reading).
     */
    @Test
    void rcQ1aPlus_anIllegitimateStateThatDefinitelyFiresTheRuleIsDemandedAndCoveredThere()
        throws IOException
    {
        StubStore store = new StubStore().dataset(SDTM, "DM", "Special-Purpose", "STUDYID", "Req",
                "USUBJID", "Req", "X", "Perm");
        Rule absent = rule("COREJ-SDTM-9990", "SDTMIG", "3.4", domains("DM"), "",
                "not var_exists(USUBJID)", "");
        Rule present = rule("COREJ-SDTM-9991", "SDTMIG", "3.4", domains("DM"), "",
                "var_exists(\"Z\")", "");
        Rule quiet = rule("COREJ-SDTM-9992", "SDTMIG", "3.4", domains("DM"), "",
                "not empty(USUBJID) and STUDYID == \"S\"", "");
        Rule valued = rule("COREJ-SDTM-9993", "SDTMIG", "3.4", domains("DM"), "",
                "var_exists(Z) and STUDYID == \"S\"", "");
        String lib = "standard=sdtmig version=3-4";
        List<ScenarioIn> s = List.of(
                scenario("corej", "no-usubjid-DM.cdt", "COREJ-SDTM-9990", "violation", "DM", lib,
                        block("DM", List.of("STUDYID"), "S")),
                scenario("corej", "no-usubjid-DM.cdt", "COREJ-SDTM-9992", "noViolation", "DM", lib,
                        block("DM", List.of("STUDYID"), "S")));
        Result r = run(packages("corej", "sdtmig-3-4", absent, present, quiet, valued), s, store,
                List.of());
        Route a = must(r, "COREJ-SDTM-9990", Kind.COL, "USUBJID", State.ABSENT);
        assertEquals(RouteCoverageCensus.Demand.DEMANDED_TARGET, a.demand(), a.toString());
        assertEquals(RouteCoverageCensus.Coverage.COVERED, a.coverage(),
                "the firing shape covers a DEMANDED-TARGET state");
        Route p = must(r, "COREJ-SDTM-9991", Kind.COL, "Z", State.PRESENT);
        assertEquals(RouteCoverageCensus.Demand.DEMANDED_TARGET, p.demand(), p.toString());
        assertEquals(RouteCoverageCensus.Coverage.UNCOVERED, p.coverage());
        assertTrue(p.demand().demanded());
        assertEquals("DEMANDED-TARGET", p.demand().token());
        Route q = must(r, "COREJ-SDTM-9992", Kind.COL, "USUBJID", State.ABSENT);
        assertEquals(RouteCoverageCensus.Demand.NOT_LEGIT_REQUIRED, q.demand(),
                "the Check is FALSE there: not a target");
        assertEquals(RouteCoverageCensus.Coverage.ILLEGIT_ONLY, q.coverage(),
                "the strict reading stays for every other state");
        assertEquals(RouteCoverageCensus.Demand.NOT_LEGIT_UNDEFINED,
                must(r, "COREJ-SDTM-9993", Kind.COL, "Z", State.PRESENT).demand(),
                "fires only for some values: not definite");
    }


    /** A synthetic rule with a raw {@code Check:} block (levels, say). */
    static Rule ruleWithCheck(String aId, String aScope, String aRequirements, String aCheckBlock)
        throws IOException
    {
        String org = aId.substring(0, aId.indexOf('-'));
        JsonNode tree = YAML.readTree("Core:\n  Id: \"" + aId + "\"\n  Status: \"Published\"\n"
                + "  Version: \"1\"\nDescription: \"synthetic\"\n"
                + "Executability: \"Fully Executable\"\nScope:\n" + aScope + aRequirements
                + "Check:\n" + aCheckBlock + "Outcome:\n  Message: \"synthetic\"\n"
                + "Standards:\n- Organization: \"" + org
                + "\"\n  Standards:\n  - Name: \"SDTMIG\"\n"
                + "    Version: \"3.4\"\n    References:\n    - Origin: \"COREJ Conformance Rules\"\n"
                + "      Rule_Identifier:\n        Id: \"" + aId + "\"\n        Version: \"1\"\n"
                + "      Version: \"1.0\"\n");
        return MergeEquivalenceArm.load(tree, AuthoredRuleAssembler.standardsOf(tree).getFirst(),
                aId);
    }


    private static StubStore dmStore()
    {
        return new StubStore().dataset(SDTM, "DM", "Special-Purpose", "STUDYID", "Req", "USUBJID",
                "Req", "A", "Req", "B", "Perm");
    }


    /**
     * RV-RCW2 L1: the target test applies the state first and completes the {@code Any} groups it
     * leaves unmet — ABSENT of a Required {@code Any} member gets its Permissible mate, and PRESENT
     * of an undefined member is not suppressed by a mate added before it.
     */
    @Test
    void l1_theTargetTestCompletesTheAnyGroupsAfterTheState() throws IOException
    {
        String any = "Requirements:\n  Variables:\n    Any:\n    - \"A\"\n    - \"B\"\n";
        Rule absent = rule("COREJ-SDTM-9961", "SDTMIG", "3.4", domains("DM"), any,
                "not var_exists(A)", "");
        Result r = run(packages("corej", "sdtmig-3-4", absent), List.of(), dmStore(), List.of());
        assertEquals(RouteCoverageCensus.Demand.DEMANDED_TARGET,
                must(r, "COREJ-SDTM-9961", Kind.ANY, "A", State.ABSENT).demand());
        Rule both = rule("COREJ-SDTM-9962", "SDTMIG", "3.4", domains("DM"),
                "Requirements:\n  Variables:\n    Any:\n    - \"Z\"\n    - \"B\"\n",
                "var_exists(\"Z\") and not var_exists(\"B\")", "");
        Result r2 = run(packages("corej", "sdtmig-3-4", both), List.of(), dmStore(), List.of());
        assertEquals(RouteCoverageCensus.Demand.DEMANDED_TARGET,
                must(r2, "COREJ-SDTM-9962", Kind.ANY, "Z", State.PRESENT).demand(),
                "Z added first meets its group: no mate B to suppress the fire");
    }


    /**
     * RV-RCW2 L2: a level rule fires when ANY evaluated level folds TRUE; a rule the compiler
     * declined is folded on its condition tree, so a {@code not} keeps its polarity.
     */
    @Test
    void l2_anyLevelFiresAndTheFallbackFoldsTheConditionTree() throws IOException
    {
        Rule levels = ruleWithCheck("COREJ-SDTM-9963", domains("DM"), "",
                "  ERROR:\n    expression: >-\n      not var_exists(A)\n"
                        + "  WARNING:\n    expression: >-\n      not var_exists(A) and STUDYID =="
                        + " \"S\"\n");
        assertNotNull(levels.getCheckLevelExprs(), "a compiled level rule");
        Result r = run(packages("corej", "sdtmig-3-4", levels), List.of(), dmStore(), List.of());
        assertEquals(RouteCoverageCensus.Demand.DEMANDED_TARGET,
                must(r, "COREJ-SDTM-9963", Kind.COL, "A", State.ABSENT).demand(),
                "the ERROR level fires, the WARNING level is value-dependent");
        Rule declined = rule("COREJ-SDTM-9964", "SDTMIG", "3.4", domains("DM"), "",
                "var_exists(\"Z\")", "");
        net.cumba.corej.core.expr.ast.Expr leaf = declined.getCheckExpr();
        declined.setCheckExpr(null);
        declined.setCheckLevelExprs(null);
        declined.setCheck(new net.cumba.corej.core.model.CheckConditionNot(
                new net.cumba.corej.core.model.CheckConditionExpression(leaf, "var_exists(Z)")));
        assertEquals(List.of(leaf), PresenceFold.roots(declined), "the leaf list drops the not");
        var withZ = PresenceFold.table("DM", 2).col("Z", "a", "a").build();
        var withoutZ = PresenceFold.table("DM", 2).build();
        assertFalse(RouteCoverageCensus.definitelyFires(declined, withZ, "DM"),
                "not var_exists(Z) with Z present: the tree folds FALSE (the leaf alone is TRUE)");
        assertTrue(RouteCoverageCensus.definitelyFires(declined, withoutZ, "DM"));
    }


    /**
     * RV-RCW2 L3: a state that fires on one dataset and is store-unknown on another is
     * DEMANDED-TARGET, so its firing-shape cover counts.
     */
    @Test
    void l3_aTargetOutranksAStoreUnknownDataset() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9965", "SDTMIG", "3.4", domains("DM", "ZZ"), "",
                "not var_exists(A)", "");
        List<ScenarioIn> s = List.of(scenario("corej", "no-a-DM.cdt", "COREJ-SDTM-9965",
                "violation", "DM", "standard=sdtmig version=3-4",
                block("DM", List.of("STUDYID", "USUBJID"), "S | 1")));
        Result r = run(packages("corej", "sdtmig-3-4", rule), s, dmStore(), List.of());
        Route a = must(r, "COREJ-SDTM-9965", Kind.COL, "A", State.ABSENT);
        assertTrue(r.where().get(a.key()).contains("UNKNOWN="), r.where().get(a.key()));
        assertEquals(RouteCoverageCensus.Demand.DEMANDED_TARGET, a.demand());
        assertEquals(RouteCoverageCensus.Coverage.COVERED, a.coverage());
    }


    /** RV-RCW2 L5: a missing structure supplement is loud, never an empty list. */
    @Test
    void l5_aMissingSupplementFileIsLoud()
    {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> RouteCoverageCensus
                        .supplement(java.nio.file.Path.of("no-such-supplement.tsv")));
    }

    // ---- the structure supplement (ADaM supplement ruling (a), owner 2026-11-28) ---------------


    /**
     * The structure supplement fills, from the IG text, the mandatory cores of a dataset or an ADaM
     * structure the store serves no list for — and nothing else: a name it does not list stays
     * unknown (never undefined), a DEFERRED row is never applied, a NONE row means no Required
     * variable, and a row for a dataset / structure the store lists is dead ({@code shadowed}).
     */
    @Test
    void theStructureSupplementFillsOnlyWhatTheStoreLacks() throws IOException
    {
        StubStore store = aeStore().adam(ADAM, "SUBJECT LEVEL ANALYSIS DATASET", "STUDYID");
        Rule du = rule("COREJ-SDTM-9994", "SDTMIG", "3.4", domains("DU"), "",
                "not empty(DUSEQ) and not empty(DUXX)", "");
        Rule md = rule("COREJ-ADAM-9995", "ADaMIG", "1.3",
                "  Data_Structures:\n    Include:\n    - \"MEDICAL DEVICE BASIC DATA STRUCTURE\"\n",
                "", "not empty(SPDEVID) and PARAM == \"x\"", "");
        Rule other = rule("COREJ-ADAM-9996", "ADaMIG", "1.3",
                "  Data_Structures:\n    Include:\n    - \"ADAM OTHER\"\n", "",
                "not empty(STUDYID) and PARAM == \"x\"", "");
        Rule dl = rule("COREJ-ADAM-9997", "ADaMIG", "1.3",
                "  Data_Structures:\n    Include:\n    - \"DEVICE LEVEL ANALYSIS DATASET\"\n", "",
                "not empty(DEVSDT) and PARAM == \"x\"", "");
        List<RouteCoverageCensus.Supplement> supp = List.of(
                new RouteCoverageCensus.Supplement("sdtmig-3-4", "DU", "--SEQ", "Req", "s"),
                new RouteCoverageCensus.Supplement("sdtmig-3-4", "AE", "C", "Exp", "s"),
                new RouteCoverageCensus.Supplement("adamig-1-3",
                        "MEDICAL DEVICE BASIC DATA STRUCTURE", "SPDEVID", "Req", "s"),
                new RouteCoverageCensus.Supplement("adamig-1-3", "ADAM OTHER", "*", "NONE", "s"),
                new RouteCoverageCensus.Supplement("adamig-1-3", "DEVICE LEVEL ANALYSIS DATASET",
                        "DEVSDT", "DEFERRED", "s"),
                new RouteCoverageCensus.Supplement("adamig-1-3", "SUBJECT LEVEL ANALYSIS DATASET",
                        "USUBJID", "Req", "s"));
        Map<String, Map<String, Map<String, Rule>>> pk = packages("corej", "sdtmig-3-4", du);
        pk.get("corej").put("adamig-1-3", new TreeMap<>(
                Map.of("COREJ-ADAM-9995", md, "COREJ-ADAM-9996", other, "COREJ-ADAM-9997", dl)));
        Result without = RouteCoverageCensus.run(new Inputs(pk, List.of(), store, List.of()));
        Result with = RouteCoverageCensus.run(new Inputs(pk, List.of(), store, List.of(), supp));
        RouteCoverageCensus.Demand unknown = RouteCoverageCensus.Demand.DEMANDED_UNKNOWN_STORE;
        assertEquals(unknown,
                must(without, "COREJ-SDTM-9994", Kind.COL, "DUSEQ", State.ABSENT).demand());
        assertEquals(RouteCoverageCensus.Demand.NOT_LEGIT_REQUIRED,
                must(with, "COREJ-SDTM-9994", Kind.COL, "DUSEQ", State.ABSENT).demand(),
                "--SEQ resolved at DU: Required by the supplement");
        assertEquals(unknown,
                must(with, "COREJ-SDTM-9994", Kind.COL, "DUXX", State.PRESENT).demand(),
                "a name the supplement does not list stays unknown, never undefined");
        assertEquals(RouteCoverageCensus.Demand.DEMANDED,
                must(with, "COREJ-SDTM-9994", Kind.COL, "DUXX", State.ABSENT).demand());
        assertEquals(unknown,
                must(without, "COREJ-ADAM-9995", Kind.COL, "SPDEVID", State.ABSENT).demand());
        assertEquals(RouteCoverageCensus.Demand.NOT_LEGIT_REQUIRED,
                must(with, "COREJ-ADAM-9995", Kind.COL, "SPDEVID", State.ABSENT).demand());
        assertEquals(RouteCoverageCensus.Demand.DEMANDED,
                must(with, "COREJ-ADAM-9996", Kind.COL, "STUDYID", State.ABSENT).demand(),
                "a NONE row: ADAM OTHER has no Required variable");
        assertEquals(unknown,
                must(with, "COREJ-ADAM-9997", Kind.COL, "DEVSDT", State.ABSENT).demand(),
                "a DEFERRED row is never applied");
        assertEquals(List.of(supp.get(1), supp.get(5)), RouteCoverageCensus.shadowed(store, supp),
                "a row for a dataset / structure the store lists is dead");
    }

    // ---- K7: All_Or_None is one unit (RV-MFX2 M5, RV-RC L5) -----------------------------------


    @Test
    void k7_anAllOrNoneGroupHasPresentAndAbsentButNoPartialState() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9984", "SDTMIG", "3.4", domains("AE"),
                "Requirements:\n  Variables:\n    All_Or_None:\n    - - \"C\"\n      - \"D\"\n",
                "C == D", "");
        String lib = "standard=sdtmig version=3-4";
        List<ScenarioIn> s = List.of(
                scenario("corej", "c-only-AE.cdt", "COREJ-SDTM-9984", "noViolation", "AE", lib,
                        block("AE", List.of("STUDYID", "USUBJID", "AETERM", "C"), "S | 1 | t | x")),
                scenario("corej", "both-AE.cdt", "COREJ-SDTM-9984", "violation", "AE", lib,
                        block("AE", List.of("STUDYID", "USUBJID", "AETERM", "C", "D"),
                                "S | 1 | t | x | y")),
                scenario("corej", "neither-AE.cdt", "COREJ-SDTM-9984", "noViolation", "AE", lib,
                        block("AE", AE_BASE, "S | 1 | t")));
        Result r = run(packages("corej", "sdtmig-3-4", rule), s, aeStore(), List.of());
        assertNotNull(route(r, "COREJ-SDTM-9984", Kind.AON, "C+D", State.PRESENT));
        assertTrue(r.covers().stream().noneMatch(c -> c.file().endsWith("c-only-AE.cdt")),
                "a partial group realises no state");
        assertTrue(r.covers().stream().anyMatch(c -> c.file().endsWith("both-AE.cdt")
                && c.state() == State.PRESENT && c.kind() == Kind.AON));
        assertTrue(r.covers().stream().anyMatch(c -> c.file().endsWith("neither-AE.cdt")
                && c.state() == State.ABSENT && c.kind() == Kind.AON));
        assertTrue(r.roster().stream().noneMatch(x -> x.kind() == Kind.COL),
                "a live group's members route with the group");
    }


    @Test
    void k7_aGroupWithAGuaranteedMemberIsNoUnitAndItsFreeMemberIsGuaranteed() throws IOException
    {
        StubStore store = aeStore().dataset(SDTM, "DM", "Special-Purpose", "A", "Perm");
        Rule rule = rule("COREJ-SDTM-9985", "SDTMIG", "3.4", domains("AE"),
                "Requirements:\n  Variables:\n    All:\n    - \"A\"\n    All_Or_None:\n"
                        + "    - - \"A\"\n      - \"DM.A\"\n",
                "DM.A == A", "");
        assertTrue(RouteCoverageCensus.subjects("COREJ-SDTM-9985", rule).containsKey("AON|A+DM.A"),
                "the group is a subject before the per-dataset removal");
        Result r = run(packages("corej", "sdtmig-3-4", rule), List.of(), store, List.of());
        assertTrue(r.roster().stream().noneMatch(x -> x.rule().equals("COREJ-SDTM-9985")),
                "no subject: " + r.roster());
        assertEquals(1, r.stats().get("subjects guaranteed on every reached dataset (no subject)"),
                r.stats().toString());
        assertEquals(Set.of("AON-GUARANTEED"), r.nonRoute().get("COREJ-SDTM-9985|A"));
    }

    // ---- K8 / K9: liveness (I5; RV-RC M2) ------------------------------------------------------


    @Test
    void k8_aStateAnotherPresenceLeafDecidesIsMasked() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9986", "SDTMIG", "3.4", domains("AE"), "",
                "var_exists(A) and not empty(C)", "");
        List<ScenarioIn> s = List.of(scenario("corej", "c-no-a-AE.cdt", "COREJ-SDTM-9986",
                "noViolation", "AE", "standard=sdtmig version=3-4",
                block("AE", List.of("STUDYID", "USUBJID", "AETERM", "C"), "S | 1 | t | x")));
        Result r = run(packages("corej", "sdtmig-3-4", rule), s, aeStore(), List.of());
        assertEquals(RouteCoverageCensus.Coverage.MASKED_ONLY,
                must(r, "COREJ-SDTM-9986", Kind.COL, "C", State.PRESENT).coverage());
    }


    @Test
    void k9_aLibraryGateStandsInSoTheStateBehindItIsLive() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9987", "SDTMIG", "3.4", domains("AE"), "",
                "define_available() and not empty(C)", "");
        List<ScenarioIn> s = List.of(scenario("corej", "c-AE.cdt", "COREJ-SDTM-9987", "violation",
                "AE", "standard=sdtmig version=3-4",
                block("AE", List.of("STUDYID", "USUBJID", "AETERM", "C"), "S | 1 | t | x")));
        Result r = run(packages("corej", "sdtmig-3-4", rule), s, aeStore(), List.of());
        assertEquals(RouteCoverageCensus.Coverage.COVERED,
                must(r, "COREJ-SDTM-9987", Kind.COL, "C", State.PRESENT).coverage(),
                "the provider-less fold would decide define_available() FALSE (K9's red arm)");
    }

    // ---- K16: the harness's own selector picks the package (RV-MFX2 L1) -----------------------


    @Test
    void k16_anUndeclaredScenarioRunsUnderTheSelectorsPackage() throws IOException
    {
        Rule r32 = rule("COREJ-SDTM-9988", "SDTMIG", "3.2", domains("AE"), "", "not empty(C)", "");
        Rule r34 = rule("COREJ-SDTM-9988", "SDTMIG", "3.4", domains("AE"), "", "not empty(C)", "");
        Map<String, Map<String, Map<String, Rule>>> pk = packages("corej", "sdtmig-3-4", r34);
        pk.get("corej").put("sdtmig-3-2", Map.of("COREJ-SDTM-9988", r32));
        ScenarioIn s = scenario("corej", "undeclared-AE.cdt", "COREJ-SDTM-9988", "violation", "AE",
                null, block("AE", List.of("STUDYID", "USUBJID", "AETERM", "C"), "S | 1 | t | x"));
        StubStore store = aeStore();
        store.dataset("SDTMIG 3.2", "AE", "Events", "STUDYID", "Req", "C", "Perm");
        Result r = run(pk, List.of(s), store, List.of());
        String expected = ScenarioRuleSelector.packageKey(s.scenario(),
                List.of("sdtmig-3-2", "sdtmig-3-4"));
        assertEquals("sdtmig-3-4", expected);
        assertTrue(r.covers().stream().allMatch(c -> c.pkg().equals(expected)),
                r.covers().toString());
        assertFalse(r.covers().isEmpty());
    }

    // ---- K18: the §2.5 / SENDIG model rule (RV-RC H1, CL-RC L3) -------------------------------


    @Test
    void k18_theModelRuleAdmitsTimingAndOwnClassQualifiersMinusTheExceptions()
    {
        StubStore store = new StubStore()
                .dataset(SDTM, "VS", "Findings", "VSTESTCD", "Req", "VSORRES", "Exp")
                .model(SDTM, "VS", "GENERAL OBSERVATIONS", "USUBJID", "Identifier", "VSSTDTC",
                        "Timing", "VSENDTC", "Timing")
                .model(SDTM, "VS", "FINDINGS", "VSPOS", "Record Qualifier", "VSTESTCD", "Topic")
                .dataset("SENDIG 3.1.1", "EX", "Interventions", "EXTRT", "Req")
                .model("SENDIG 3.1.1", "EX", "INTERVENTIONS", "EXPRESP", "Variable Qualifier")
                .dataset("CDASHIG 2.3", "VS", "Findings", "VSTESTCD", "HR")
                .model("CDASHIG 2.3", "VS", "GENERAL OBSERVATIONS", "VSSTDTC", "Timing");
        List<ModelExclusion> ex = List.of(
                new ModelExclusion("sendig-3-1-1", "*", "--PRESP", "SENDIG 3.1.1 p242 l40"),
                new ModelExclusion("sdtmig-3-4", "VS", "VSENDTC", "planted (K18)"));
        Legitimacy l = new Legitimacy(store, ex);
        assertEquals(Legit.LEGIT,
                l.legit("sdtmig-3-4", "VS", null, List.of("VSSTDTC"), false, State.PRESENT),
                "a Timing variable VS does not define");
        assertEquals(Legit.LEGIT,
                l.legit("sdtmig-3-4", "VS", null, List.of("VSPOS"), false, State.PRESENT),
                "a Findings qualifier");
        assertEquals(Legit.UNDEFINED,
                l.legit("sdtmig-3-4", "VS", null, List.of("VSSER"), false, State.PRESENT),
                "an Events qualifier on a Findings dataset");
        assertEquals(Legit.UNDEFINED,
                l.legit("sendig-3-1-1", "EX", null, List.of("EXPRESP"), false, State.PRESENT),
                "SENDIG Appendix E");
        assertEquals(Legit.UNDEFINED,
                l.legit("sdtmig-3-4", "VS", null, List.of("VSENDTC"), false, State.PRESENT),
                "the planted exception row");
        assertEquals(Legit.UNDEFINED,
                l.legit("cdashig-2-3", "VS", null, List.of("VSSTDTC"), false, State.PRESENT),
                "no model rule in CDASHIG");
        assertEquals(Legit.REQUIRED,
                l.legit("sdtmig-3-4", "VS", null, List.of("VSORRES"), false, State.ABSENT),
                "Expected");
        assertEquals(Legit.REQUIRED,
                l.legit("cdashig-2-3", "VS", null, List.of("VSTESTCD"), false, State.ABSENT),
                "Highly Recommended");
        assertEquals(Legit.UNKNOWN,
                l.legit("sdtmig-3-4", "XX", null, List.of("XXX"), false, State.ABSENT),
                "a dataset the store does not list");
    }


    /**
     * RV-RC1 L3: ADaM ABSENT — a concrete name is Required when the structure's list names it or a
     * Required template matches it (TRT01P by TRTxxP); a wildcard name only when the list names the
     * same template ("all hits mandatory"); a pattern that merely matches one Required name (*P)
     * also expands to Permissible names and stays legitimate.
     */
    @Test
    void adamAbsenceIsRequiredOnlyWhenEveryNameThePatternCanTakeIsRequired()
    {
        Legitimacy l = new Legitimacy(adamStore(), List.of());
        String adsl = "SUBJECT LEVEL ANALYSIS DATASET";
        assertEquals(Legit.REQUIRED,
                l.legit("adamig-1-3", "ADSL", adsl, List.of("TRT01P"), false, State.ABSENT));
        assertEquals(Legit.REQUIRED,
                l.legit("adamig-1-3", "ADSL", adsl, List.of("TRTxxP"), true, State.ABSENT));
        assertEquals(Legit.LEGIT,
                l.legit("adamig-1-3", "ADSL", adsl, List.of("*P"), true, State.ABSENT));
        assertEquals(Legit.REQUIRED,
                l.legit("adamig-1-3", "ADSL", adsl, List.of("USUBJID"), false, State.ABSENT));
        assertEquals(Legit.LEGIT,
                l.legit("adamig-1-3", "ADSL", adsl, List.of("SAFFL"), false, State.ABSENT));
        assertEquals(Legit.UNKNOWN,
                l.legit("adamig-1-3", "ADXX", null, List.of("SAFFL"), false, State.ABSENT));
    }


    /**
     * K18's pin: the names our store serves for the model walks the rule reads — VS's Findings
     * qualifiers and the general observations' Identifiers and Timing at SDTMIG 3.4 — by exact
     * identity (count and sha256 of the sorted {@code name|role} lines).
     */
    @Test
    void k18_theStoresModelWalksArePinned()
    {
        Library lib = ReachClassifier.storeLibraries().apply(SDTM);
        Map<String, String> go = lib.modelVariables("VS", "GENERAL OBSERVATIONS");
        Map<String, String> findings = lib.modelVariables("VS", "FINDINGS");
        assertEquals("Timing", go.get("VSSTDTC"));
        assertEquals("Identifier", go.get("USUBJID"));
        assertFalse(findings.containsKey("VSSER"));
        assertEquals(61, go.size(), go.toString());
        assertEquals(130, findings.size(), findings.toString());
        assertEquals(GO_SHA256, sha(go));
        assertEquals(FINDINGS_SHA256, sha(findings));
        assertTrue(lib.classVariables("Findings").isEmpty(),
                "classVariables serves nothing on the store (why modelVariables exists)");
    }

    /** sha256 of the SDTMIG 3.4 VS GENERAL OBSERVATIONS walk ({@code name|role} lines). */
    static final String GO_SHA256 = "8474b12f1e942c5d3789bb276f1e617dc2ae68f268f525d67eb59a81eddac872";

    /** sha256 of the SDTMIG 3.4 VS FINDINGS walk. */
    static final String FINDINGS_SHA256 = "3bfcf530c9d4d7bf740e4c4c5a90b1402ac164f7852c60d403f83459686d901b";

    static String sha(Map<String, String> aWalk)
    {
        List<String> lines = new ArrayList<>();
        new TreeMap<>(aWalk).forEach((k, v) -> lines.add(k + "|" + v));
        try
        {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(String.join("\n", lines).getBytes(StandardCharsets.UTF_8)));
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException(e);
        }
    }

    // ---- K19: the checkConditions() fallback; zero roots is live (RV-RC M3) -------------------


    @Test
    void k19_aRuleTheCompilerDeclinedHasRootsAndZeroRootsIsLive() throws IOException
    {
        Rule ad0304 = ScenarioRuleSelector.loadPackages(CorpusPaths.rules(), "cdisc")
                .get("adamig-1-3").get("CDISC-AD0304");
        assertNotNull(ad0304, "CDISC-AD0304 in the cdisc adamig-1-3 package");
        assertTrue(ad0304.getCheckExpr() == null && ad0304.getCheckLevelExprs() == null,
                "CDISC-AD0304 has no compiled Check (the fallback is what this control proves)");
        assertFalse(RouteCoverageCensus.rootsAt(ad0304, null).isEmpty());
        Rule none = new Rule();
        assertTrue(PresenceFold.roots(none).isEmpty(), "a rule with no condition has no root");
        Subject c = new Subject("COREJ-SDTM-9989", Kind.COL, "C", List.of("C"),
                Set.of(RouteCoverageCensus.Reason.READ), List.of());
        assertTrue(
                RouteCoverageCensus.live(c, State.PRESENT, none,
                        net.cumba.datatable.testkit.MockTable.of().name("AE").col("C", "x").build(),
                        "AE", List.of("C"),
                        scenario("corej", "x-AE.cdt", "COREJ-SDTM-9989", "violation", "AE", null,
                                block("AE", List.of("C"), "x")).scenario()),
                "no root at all is live, never masked");
    }

    // ---- K20: an unread Any member's PRESENT is live only as the sole present member ----------


    @Test
    void k20_anUnreadAnyMemberPresentBesideAnotherHasNoStateAloneItIsPresent() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9990", "SDTMIG", "3.4", domains("AE"),
                "Requirements:\n  Variables:\n    Any:\n    - \"C\"\n    - \"D\"\n",
                "not var_exists(\"A\")", "");
        String lib = "standard=sdtmig version=3-4";
        List<ScenarioIn> beside = List.of(scenario("corej", "both-AE.cdt", "COREJ-SDTM-9990",
                "violation", "AE", lib, block("AE",
                        List.of("STUDYID", "USUBJID", "AETERM", "C", "D"), "S | 1 | t | x | y")));
        Result r1 = run(packages("corej", "sdtmig-3-4", rule), beside, aeStore(), List.of());
        assertEquals(RouteCoverageCensus.Coverage.UNCOVERED,
                must(r1, "COREJ-SDTM-9990", Kind.ANY, "C", State.PRESENT).coverage(),
                "beside D, dropping C changes nothing: no state");
        List<ScenarioIn> alone = List.of(scenario("corej", "c-AE.cdt", "COREJ-SDTM-9990",
                "violation", "AE", lib,
                block("AE", List.of("STUDYID", "USUBJID", "AETERM", "C"), "S | 1 | t | x")));
        Result r2 = run(packages("corej", "sdtmig-3-4", rule), alone, aeStore(), List.of());
        assertEquals(RouteCoverageCensus.Coverage.COVERED,
                must(r2, "COREJ-SDTM-9990", Kind.ANY, "C", State.PRESENT).coverage());
    }

    // ---- a package the store does not hold: its subjects stay visible (I6, I7) ----------------


    @Test
    void aRuleOfAPackageTheStoreDoesNotHoldKeepsItsSubjectsAsUnknownStore() throws IOException
    {
        Rule rule = rule("DRAFT-999001", "SDTMIG", "3.4",
                "  Classes:\n    Include:\n    - \"RELATIONSHIP\"\n", "", "not empty(IDVAR)", "");
        Map<String, Map<String, Map<String, Rule>>> pk = packages("draft", "tig-sdtm-1-0", rule);
        Result r = run(pk, List.of(), new StubStore(), List.of());
        assertEquals(1, r.unreached().size(), r.unreached().toString());
        assertEquals(RouteCoverageCensus.Demand.DEMANDED_UNKNOWN_STORE,
                must(r, "DRAFT-999001", Kind.COL, "IDVAR", State.PRESENT).demand());
        assertEquals(RouteCoverageCensus.Demand.DEMANDED_UNKNOWN_STORE,
                must(r, "DRAFT-999001", Kind.COL, "IDVAR", State.ABSENT).demand());
    }

    // ---- RV-RC1 L4 / CEN-FIX: a foreign reader's columns are the NAMED dataset's ---------------


    /** A store with AE (Events) and DS (Events, DSCAT permissible) at SDTMIG 3.4. */
    private static StubStore aeDsStore()
    {
        return aeStore().dataset(SDTM, "DS", "Events", "STUDYID", "Req", "USUBJID", "Req", "DSTERM",
                "Req", "DSCAT", "Perm");
    }


    /**
     * CEN-FIX (CDISC-CG0022, CDISC-SEND-0401 / 0403): a column a {@code domain="DS"} reader reads
     * is DS's column wherever the rule is evaluated — its states sit on every reached dataset (on
     * DS itself as a column of the evaluated dataset, elsewhere in the run's DS block), its
     * legitimacy is judged on DS, and its (dataset, package) set names DS. The defect it replaces
     * gave the column states on DS alone, so no scenario evaluating another dataset could cover it.
     */
    @Test
    void aForeignReadersColumnIsTheNamedDatasetsColumnOnEveryReachedDataset() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9992", "SDTMIG", "3.4", domains("AE", "DS"), "",
                "record_count(domain=\"DS\", group=[USUBJID], filter=(DSCAT == \"X\")) > 1", "");
        Subject s = RouteCoverageCensus.subjects("COREJ-SDTM-9992", rule).get("COL|DSCAT");
        assertNotNull(s, "DSCAT read on DS by a reader pointed at DS");
        assertEquals("DS", s.foreign());
        String lib = "standard=sdtmig version=3-4";
        List<ScenarioIn> sc = List.of(
                scenario("corej", "ds-block-AE.cdt", "COREJ-SDTM-9992", "violation", "AE", lib,
                        block("AE", AE_BASE, "S | 1 | t")
                                + block("DS", List.of("STUDYID", "USUBJID", "DSTERM", "DSCAT"),
                                        "S | 1 | d | X", "S | 1 | e | X")),
                scenario("corej", "no-block-AE.cdt", "COREJ-SDTM-9992", "noViolation", "AE", lib,
                        block("AE", AE_BASE, "S | 1 | t")));
        Result r = run(packages("corej", "sdtmig-3-4", rule), sc, aeDsStore(), List.of());
        Route absent = must(r, "COREJ-SDTM-9992", Kind.COL, "DSCAT", State.ABSENT);
        assertEquals(RouteCoverageCensus.Demand.DEMANDED, absent.demand());
        String where = r.where().get("COREJ-SDTM-9992|COL|DSCAT|ABSENT");
        assertTrue(where.contains("sdtmig-3-4|DS") && where.contains("sdtmig-3-4|AE>DS"),
                "states on DS itself and on AE through its DS block: " + where);
        assertEquals(RouteCoverageCensus.Coverage.COVERED,
                must(r, "COREJ-SDTM-9992", Kind.COL, "DSCAT", State.PRESENT).coverage(),
                "the AE scenario's DS block carries DSCAT");
        assertTrue(
                r.covers().stream().noneMatch(
                        c -> c.file().endsWith("no-block-AE.cdt") && "DSCAT".equals(c.subject())),
                "no DS block: no state (dataset presence)");
    }


    /**
     * CEN-FIX: the foreign column's legitimacy is the NAMED dataset's — DSTERM is Required in DS,
     * so its ABSENT state is legitimate nowhere, though AE does not define DSTERM at all.
     */
    @Test
    void aForeignReadersColumnIsJudgedOnTheNamedDataset() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9995", "SDTMIG", "3.4", domains("AE"), "",
                "record_count(domain=\"DS\", filter=(DSTERM == \"X\")) > 1", "");
        Result r = run(packages("corej", "sdtmig-3-4", rule), List.of(), aeDsStore(), List.of());
        assertEquals(RouteCoverageCensus.Demand.NOT_LEGIT_REQUIRED,
                must(r, "COREJ-SDTM-9995", Kind.COL, "DSTERM", State.ABSENT).demand());
        assertEquals(RouteCoverageCensus.Demand.DEMANDED,
                must(r, "COREJ-SDTM-9995", Kind.COL, "DSTERM", State.PRESENT).demand());
        assertTrue(r.where().get("COREJ-SDTM-9995|COL|DSTERM|PRESENT").contains("|AE>DS"),
                r.where().toString());
    }


    /**
     * CEN-FIX (the CDISC-SEND-0401 shape): a gate entry {@code DS.X} guarantees the reader's X on
     * every dataset — on DS itself too (a qualified entry naming the evaluated dataset is its own
     * column) — so X is no route anywhere.
     */
    @Test
    void aForeignColumnTheGateGuaranteesIsNoRoute() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9993", "SDTMIG", "3.4", domains("AE", "DS"),
                "Requirements:\n  Variables:\n    All:\n    - \"DS.DSCAT\"\n",
                "record_count(domain=\"DS\", filter=(DSCAT == \"X\")) > 1", "");
        Result r = run(packages("corej", "sdtmig-3-4", rule), List.of(), aeDsStore(), List.of());
        assertTrue(
                route(r, "COREJ-SDTM-9993", Kind.COL, "DSCAT", State.PRESENT) == null
                        && route(r, "COREJ-SDTM-9993", Kind.COL, "DSCAT", State.ABSENT) == null,
                "DS.DSCAT is gate-guaranteed wherever the reader reads it: " + r.roster());
    }


    /**
     * CEN-FIX (the COREJ-SEND-7096 shape): {@code domain="--"} is the evaluated dataset's own
     * family, so its columns are the evaluated dataset's; a reader nested in it reads ITS dataset,
     * never the outer one's.
     */
    @Test
    void anOwnFamilyReaderReadsTheEvaluatedDatasetAndANestedReaderItsOwn() throws IOException
    {
        StubStore store = aeStore().dataset(SDTM, "DM", "Special-Purpose", "STUDYID", "Req",
                "USUBJID", "Req", "RFSTDTC", "Exp");
        store.dataset(SDTM, "AE", "Events", "AESEQ", "Req", "AEDTC", "Perm");
        Rule rule = rule("COREJ-SDTM-9994", "SDTMIG", "3.4", domains("AE"), "",
                "max(--SEQ, domain=\"--\", filter=(date(--DTC) > date(min_date(RFSTDTC,"
                        + " domain=\"DM\", group=[USUBJID]))), group=[USUBJID]) > 0",
                "");
        Map<String, Subject> subjects = RouteCoverageCensus.subjects("COREJ-SDTM-9994", rule);
        Subject dtc = subjects.get("COL|--DTC");
        assertNotNull(dtc, "--DTC under domain=\"--\" is a column of the evaluated dataset");
        assertEquals(null, dtc.foreign());
        Subject rf = subjects.get("COL|RFSTDTC");
        assertNotNull(rf, "RFSTDTC is read by the nested DM reader");
        assertEquals("DM", rf.foreign());
        Result r = run(packages("corej", "sdtmig-3-4", rule), List.of(), store, List.of());
        assertTrue(r.where().get("COREJ-SDTM-9994|COL|--DTC|ABSENT").contains("sdtmig-3-4|AE"),
                r.where().toString());
        assertTrue(r.where().get("COREJ-SDTM-9994|COL|RFSTDTC|PRESENT").contains("|AE>DM"),
                r.where().toString());
    }


    /**
     * FOLD-CENFIX M2 (RC-Q1 (a), I6 "only such a shape covers"): a cover counts only when EVERY
     * route subject's state in the scenario is legitimate on its (dataset, package) — the writer's
     * state check. An AE file without the Required AETERM covers no other route of the rule.
     */
    @Test
    void aCoverOnAShapeWithAnIllegitimateOtherSubjectDoesNotCount() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9988", "SDTMIG", "3.4", domains("AE"), "",
                "C == \"x\" or AETERM == \"y\"", "");
        String lib = "standard=sdtmig version=3-4";
        List<ScenarioIn> bad = List
                .of(scenario("corej", "no-term-AE.cdt", "COREJ-SDTM-9988", "noViolation", "AE", lib,
                        block("AE", List.of("STUDYID", "USUBJID", "C"), "S | 1 | x")));
        Result r = run(packages("corej", "sdtmig-3-4", rule), bad, aeStore(), List.of());
        assertEquals(RouteCoverageCensus.Coverage.ILLEGIT_ONLY,
                must(r, "COREJ-SDTM-9988", Kind.COL, "C", State.PRESENT).coverage(),
                "AETERM is Required: the file is an illegitimate shape for every route");
        List<ScenarioIn> good = List.of(scenario("corej", "term-AE.cdt", "COREJ-SDTM-9988",
                "violation", "AE", lib,
                block("AE", List.of("STUDYID", "USUBJID", "AETERM", "C"), "S | 1 | t | x")));
        assertEquals(RouteCoverageCensus.Coverage.COVERED,
                must(run(packages("corej", "sdtmig-3-4", rule), good, aeStore(), List.of()),
                        "COREJ-SDTM-9988", Kind.COL, "C", State.PRESENT).coverage());
    }


    /**
     * FOLD-CENFIX H1 (CDISC-CG0554-C): an associated-persons domain parallels every general
     * observation class domain and DM (SDTMIG-AP 1.0 p6 l17-18), without USUBJID: a rule scoped by
     * class reaches APAE beside AE, where the structure supplement's AP-- rows judge it, so USUBJID
     * ABSENT is legitimate there.
     */
    @Test
    void aClassScopedRuleReachesTheAssociatedPersonsParallelDomain() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9987", "SDTMIG", "3.4",
                "  Classes:\n    Include:\n    - \"EVENTS\"\n", "",
                "not var_exists(\"USUBJID\") and not var_exists(\"APID\")", "");
        List<RouteCoverageCensus.Supplement> supp = List.of(
                new RouteCoverageCensus.Supplement("sdtmig-3-4", "AP--", "APID", "Req",
                        "SDTMIG-AP 1.0 p6 l31-38"),
                new RouteCoverageCensus.Supplement("sdtmig-3-4", "AP--", "STUDYID", "Req",
                        "SDTMIG-AP 1.0 p6 l29"));
        Result r = RouteCoverageCensus.run(new Inputs(packages("corej", "sdtmig-3-4", rule),
                List.of(), aeStore(), List.of(), supp));
        String where = r.where().get("COREJ-SDTM-9987|COL|USUBJID|ABSENT");
        assertTrue(where.contains("LEGIT=sdtmig-3-4|APAE"), where);
        assertEquals(RouteCoverageCensus.Demand.DEMANDED,
                must(r, "COREJ-SDTM-9987", Kind.COL, "USUBJID", State.ABSENT).demand());
        Result none = run(packages("corej", "sdtmig-3-4", rule), List.of(), aeStore(), List.of());
        assertFalse(none.where().get("COREJ-SDTM-9987|COL|USUBJID|ABSENT").contains("APAE"),
                "no AP-- rows for the package: no AP domain reached");
    }


    /**
     * FOLD-CENFIX L1: a {@code SUPP--} reader resolves as the engine does
     * ({@code DatasetIdentity.resolveDatasetWildcard}): on APMH it reads SQAPMH, never SUPPAPMH.
     */
    @Test
    void aSuppFamilyReaderResolvesAsTheEngineDoes() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9985", "SDTMIG", "3.4", domains("APMH"), "",
                "record_count(domain=\"SUPP--\", filter=(QORIG == \"X\")) > 0", "");
        Subject q = RouteCoverageCensus.subjects("COREJ-SDTM-9985", rule).get("COL|QORIG");
        assertNotNull(q);
        assertEquals(List.of("SQAPMH.QORIG"), RouteCoverageCensus.membersAt(q, "APMH", "MH"));
        assertEquals(List.of("SUPPAE.QORIG"), RouteCoverageCensus.membersAt(q, "AE", "AE"));
    }


    /**
     * FOLD-CENFIX L5: {@code fires()} (RC-Q1 (a+)) folds with the same dataset facts as the
     * liveness fold — {@code ds_exists} of the evaluated dataset is TRUE there — so an ABSENT state
     * of a Required column that definitely fires is DEMANDED-TARGET, not NOT-LEGIT-REQUIRED.
     */
    @Test
    void theFiringTestDecidesTheEvaluatedDatasetsOwnFacts() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9984", "SDTMIG", "3.4", domains("AE"), "",
                "ds_exists(\"AE\") and not var_exists(\"AETERM\")", "");
        Result r = run(packages("corej", "sdtmig-3-4", rule), List.of(), aeStore(), List.of());
        assertEquals(RouteCoverageCensus.Demand.DEMANDED_TARGET,
                must(r, "COREJ-SDTM-9984", Kind.COL, "AETERM", State.ABSENT).demand());
    }


    /**
     * FOLD-CENFIX (COREJ-SDTM-7215, STORE-AP): a SUPP / SQ dataset's cores are the store's derived
     * walk of THAT dataset ({@code getStandardVariablesDetailed}: SQAPMH gains APID Req, USUBJID
     * Perm), never the IG's printed SUPPQUAL table, which has no APID.
     */
    @Test
    void aSupplementalDatasetTakesTheStoresWalkNotTheSuppqualTable() throws IOException
    {
        StubStore store = aeStore().dataset(SDTM, "SUPPQUAL", "Relationship", "STUDYID", "Req",
                "RDOMAIN", "Req", "USUBJID", "Req", "IDVAR", "Exp", "QNAM", "Req").walk(SDTM,
                        "SQAPMH", "STUDYID", "Req", "RDOMAIN", "Req", "USUBJID", "Perm", "APID",
                        "Req", "IDVAR", "Exp", "QNAM", "Req");
        Rule rule = rule("COREJ-SDTM-9989", "SDTMIG", "3.4", domains("SQAPMH"), "",
                "not is_unique_set([RDOMAIN, APID, USUBJID, IDVAR, QNAM])", "");
        Result r = run(packages("corej", "sdtmig-3-4", rule), List.of(), store, List.of());
        assertEquals(RouteCoverageCensus.Demand.DEMANDED,
                must(r, "COREJ-SDTM-9989", Kind.COL, "APID", State.PRESENT).demand(),
                r.where().toString());
        assertEquals(RouteCoverageCensus.Demand.DEMANDED,
                must(r, "COREJ-SDTM-9989", Kind.COL, "USUBJID", State.ABSENT).demand(),
                "USUBJID is Perm in the walk");
    }


    /**
     * LF-CENFIX H-1 (SDTMIG-AP 1.0 p6 l17-20): an AP domain has its parent's structure without the
     * subject-only variables, so a parent's Required / Expected column is mandatory on the AP
     * domain too — AETERM ABSENT is legitimate on neither AE nor APAE — while USUBJID is not.
     */
    @Test
    void anApDomainKeepsItsParentsMandatoryColumnsButTheSubjectOnlyOnes() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9982", "SDTMIG", "3.4",
                "  Classes:\n    Include:\n    - \"EVENTS\"\n", "",
                "AETERM == \"x\" and USUBJID == \"y\"", "");
        List<RouteCoverageCensus.Supplement> supp = List.of(
                new RouteCoverageCensus.Supplement("sdtmig-3-4", "AP--", "APID", "Req",
                        "SDTMIG-AP 1.0 p6 l31-38"),
                new RouteCoverageCensus.Supplement("sdtmig-3-4", "AP--", "STUDYID", "Req",
                        "SDTMIG-AP 1.0 p6 l29"));
        Result r = RouteCoverageCensus.run(new Inputs(packages("corej", "sdtmig-3-4", rule),
                List.of(), aeStore(), List.of(), supp));
        assertEquals(RouteCoverageCensus.Demand.NOT_LEGIT_REQUIRED,
                must(r, "COREJ-SDTM-9982", Kind.COL, "AETERM", State.ABSENT).demand(),
                r.where().get("COREJ-SDTM-9982|COL|AETERM|ABSENT"));
        assertEquals(RouteCoverageCensus.Demand.DEMANDED,
                must(r, "COREJ-SDTM-9982", Kind.COL, "USUBJID", State.ABSENT).demand(),
                "USUBJID is subject-only: legitimately absent on APAE");
    }


    /**
     * XL-CENFIX H-1 / M-1: an AP dataset the store defines itself (APDM, SDTMIG-AP 1.0 3.2 p11:
     * AGEU Perm) is judged on its OWN table, never on the parent's (DM: AGEU Exp); on a
     * parent-derived AP domain the study-based timing variables (VISITNUM, --DY, --BLFL …) are not
     * mandatory (SDTMIG-AP 1.0 p4 l26-28, p7 l34-37) though the parent's core says Exp.
     */
    @Test
    void anApDatasetTheStoreDefinesIsJudgedOnItsOwnTableAndApTimingIsNotMandatory()
        throws IOException
    {
        StubStore store = aeStore()
                .dataset(SDTM, "DM", "Special-Purpose", "STUDYID", "Req", "USUBJID", "Req", "AGEU",
                        "Exp")
                .dataset(SDTM, "APDM", "Special-Purpose", "STUDYID", "Req", "APID", "Req", "AGEU",
                        "Perm")
                .dataset(SDTM, "AE", "Events", "VISITNUM", "Exp", "AEBLFL", "Exp");
        Legitimacy l = new Legitimacy(store, List.of(),
                List.of(new RouteCoverageCensus.Supplement("sdtmig-3-4", "AP--", "APID", "Req",
                        "SDTMIG-AP 1.0 p6 l31-38")));
        assertEquals(Legit.LEGIT,
                l.legit("sdtmig-3-4", "APDM", null, List.of("AGEU"), false, State.ABSENT),
                "APDM's own table: AGEU Perm");
        assertEquals(Legit.REQUIRED,
                l.legit("sdtmig-3-4", "APAE", null, List.of("AETERM"), false, State.ABSENT),
                "a parent-derived AP domain keeps the parent's Req topic");
        assertEquals(Legit.LEGIT,
                l.legit("sdtmig-3-4", "APAE", null, List.of("VISITNUM"), false, State.ABSENT),
                "APs do not have their own visits");
        assertEquals(Legit.LEGIT,
                l.legit("sdtmig-3-4", "APAE", null, List.of("AEBLFL"), false, State.ABSENT),
                "study-based timing is not mandatory on AP data");
    }


    /**
     * LF-CENFIX M-2 (COREJ-CDASH-1871): a CDASH domain the IG publishes fields for only in its
     * scenarios (EG) is judged on those scenario fields, as the store serves them
     * ({@code cdashScenarioRoster}), never as a domain that defines no field.
     */
    @Test
    void aScenarioOnlyCdashDomainIsJudgedOnItsScenarioFields() throws IOException
    {
        StubStore store = new StubStore().dataset("CDASHIG 2.1", "EG", "Findings").scenarioFields(
                "CDASHIG 2.1", "EG", "STUDYID", "HR", "SITEID", "HR", "EGDAT", "R/C");
        Rule rule = rule("COREJ-CDASH-9981", "CDASHIG", "2.1", domains("EG"), "",
                "not empty(SITEID) and EGDAT == \"x\"", "");
        Result r = run(packages("corej", "cdashig-2-1", rule), List.of(), store, List.of());
        assertEquals(RouteCoverageCensus.Demand.DEMANDED,
                must(r, "COREJ-CDASH-9981", Kind.COL, "SITEID", State.PRESENT).demand(),
                r.where().toString());
        assertEquals(RouteCoverageCensus.Demand.NOT_LEGIT_REQUIRED,
                must(r, "COREJ-CDASH-9981", Kind.COL, "SITEID", State.ABSENT).demand());
    }

    // ---- CEN-FIX: the liveness fold decides the scenario's own dataset facts ------------------

    private static final String DM_MATCH = "Match_Datasets:\n- Keys:\n  - \"STUDYID\"\n  - \"USUBJID\"\n"
            + "  Cardinality: \"n:1\"\n  Name: \"DM\"\n";

    private static final String DM_GATE = "Requirements:\n  Variables:\n    All:\n    - \"STUDYID\"\n"
            + "    - \"USUBJID\"\n    All_Or_None:\n    - - \"STUDYID\"\n      - \"DM.STUDYID\"\n"
            + "    - - \"USUBJID\"\n      - \"DM.USUBJID\"\n";

    private static Route liveRoute(Rule aRule, String aId, String aBlocks) throws IOException
    {
        StubStore store = aeStore()
                .dataset(SDTM, "DM", "Special-Purpose", "STUDYID", "Req", "USUBJID", "Req", "A",
                        "Perm")
                .dataset(SDTM, "TS", "Trial Design", "STUDYID", "Req", "TSPARMCD", "Req");
        List<ScenarioIn> sc = List.of(scenario("corej", "live-AE.cdt", aId, "violation", "AE",
                "standard=sdtmig version=3-4",
                block("AE", List.of("STUDYID", "USUBJID", "AETERM", "C"), "S | 1 | t | x")
                        + aBlocks));
        return must(run(packages("corej", "sdtmig-3-4", aRule), sc, store, List.of()), aId,
                Kind.COL, "C", State.PRESENT);
    }


    /**
     * CEN-FIX (FDA / PMDA-SD1340): {@code var_exists(DM.A)} is the scenario's DM block's fact —
     * TRUE when the block carries A, FALSE when it does not; the provider-less census context
     * folded it FALSE always, which masked every other subject of the root.
     */
    @Test
    void aPresenceTestOfASuppliedForeignColumnIsTheBlocksFact() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9996", "SDTMIG", "3.4", domains("AE"), DM_GATE,
                "C == \"x\" and var_exists(DM.A) and DM.A == \"y\"", DM_MATCH);
        assertEquals(RouteCoverageCensus.Coverage.COVERED,
                liveRoute(rule, "COREJ-SDTM-9996",
                        block("DM", List.of("STUDYID", "USUBJID", "A"), "S | 1 | y")).coverage(),
                "the DM block carries A");
        assertEquals(RouteCoverageCensus.Coverage.MASKED_ONLY,
                liveRoute(rule, "COREJ-SDTM-9996",
                        block("DM", List.of("STUDYID", "USUBJID"), "S | 1")).coverage(),
                "the DM block lacks A: var_exists(DM.A) is FALSE and masks C");
    }


    /**
     * CEN-FIX (COREJ-SDTM-0475 / 0583): {@code ds_exists("DS")} is the scenario's dataset inventory
     * — TRUE for the evaluated dataset and every block, FALSE otherwise; the census context, which
     * holds no inventory, folded it FALSE always.
     */
    @Test
    void aDatasetPresenceTestIsTheScenariosInventory() throws IOException
    {
        Rule own = rule("COREJ-SDTM-9997", "SDTMIG", "3.4", domains("AE"), "",
                "ds_exists(\"AE\") and C == \"x\"", "");
        assertEquals(RouteCoverageCensus.Coverage.COVERED,
                liveRoute(own, "COREJ-SDTM-9997", "").coverage(), "AE exists: C is live");
        Rule none = rule("COREJ-SDTM-9998", "SDTMIG", "3.4", domains("AE"), "",
                "not ds_exists(\"TS\") and C == \"x\"", "");
        assertEquals(RouteCoverageCensus.Coverage.MASKED_ONLY,
                liveRoute(none, "COREJ-SDTM-9998",
                        block("TS", List.of("STUDYID", "TSPARMCD"), "S | STYPE")).coverage(),
                "a TS block exists: not ds_exists(\"TS\") is FALSE and masks C");
    }


    /**
     * CEN-FIX (COREJ-SDTM-0480), FOLD-CENFIX M1: {@code ds_class()} is the scenario's class — its
     * {@code class=} or the store's class of the dataset — decided as {@code ds_exists} is: on AE
     * (Events) a Check {@code not (ds_class() in ["EVENTS"] and var_exists("C"))} is live for C,
     * one testing {@code ["FINDINGS"]} is TRUE whatever C is (masked); never the provider-less
     * context's FALSE.
     */
    @Test
    void aDatasetClassTestIsTheScenariosClass() throws IOException
    {
        Rule own = rule("COREJ-SDTM-9999", "SDTMIG", "3.4", domains("AE"), "",
                "not (ds_class() in [\"EVENTS\"] and var_exists(\"C\"))", "");
        assertEquals(RouteCoverageCensus.Coverage.COVERED,
                liveRoute(own, "COREJ-SDTM-9999", "").coverage());
        Rule other = rule("COREJ-SDTM-9986", "SDTMIG", "3.4", domains("AE"), "",
                "not (ds_class() in [\"FINDINGS\"] and var_exists(\"C\"))", "");
        assertEquals(RouteCoverageCensus.Coverage.MASKED_ONLY,
                liveRoute(other, "COREJ-SDTM-9986", "").coverage(),
                "AE is no Findings dataset: the leaf is FALSE whatever C is");
    }


    /**
     * RV-RC1 L4: the census routes the Check's and the bindings' reads; a Precondition's reads
     * would decide presence too (I1, a dataset-level gate: FALSE skips the run) but are not walked.
     * Every Precondition the packages carry today is the loader's injected
     * {@code library_available()} gate, which reads no column — this pins that: a Precondition that
     * reads or names a column is red until the census routes it.
     */
    @Test
    void everyPreconditionReadsNoColumnSoNoneNeedsRouting()
    {
        List<String> carriers = new ArrayList<>();
        List<String> reading = new ArrayList<>();
        for (String family : List.of("cdisc", "corej", "draft", "fda", "pmda"))
        {
            ScenarioRuleSelector.loadPackages(CorpusPaths.rules(), family)
                    .forEach((k, rules) -> rules.forEach((id, rule) ->
                    {
                        net.cumba.corej.core.expr.ast.Expr pre = rule.getPreconditionExpr();
                        if (pre == null)
                        {
                            return;
                        }
                        carriers.add(id);
                        Set<String> names = new java.util.TreeSet<>(
                                net.cumba.corej.core.expr.eval.FoldCapability.readColumnNames(pre));
                        Set<String> computed = new java.util.TreeSet<>();
                        RouteCoverageCensus.presenceWalk(pre, names, computed);
                        names.addAll(computed);
                        if (!names.isEmpty())
                        {
                            reading.add(id + "@" + k + " " + names);
                        }
                    }));
        }
        assertFalse(carriers.isEmpty(), "the corpus carries injected library gates (present)");
        assertEquals(List.of(), reading, "a Precondition reads a column: route its reads in"
                + " RouteCoverageCensus.subjects and fold it with the roots before it ships");
    }


    /**
     * RV-RC1 L1: every row of the model exception list removes a name the model rule would admit on
     * some dataset in its scope at its product (a dataset of that code, of that class, or — for
     * {@code *} — any general-observation dataset the store holds): a dead row is red.
     */
    @Test
    void everyExceptionRowRemovesANameTheModelWouldAdmit() throws IOException
    {
        java.nio.file.Path file = CorpusPaths.moduleDir().resolve(
                "src/test/resources/net/cumba/corej/core/census/route-model-exceptions.tsv");
        List<ModelExclusion> rows = RouteCoverageCensus.exceptions(file);
        assertFalse(rows.isEmpty());
        Store store = RouteCoverageCensus.storeView();
        Legitimacy open = new Legitimacy(store, List.of());
        List<String> dead = new ArrayList<>();
        for (ModelExclusion e : rows)
        {
            String pkg = RouteCoverageCensus.packageName(e.product());
            Library lib = store.library(pkg);
            String scope = e.scope().toUpperCase(java.util.Locale.ROOT);
            boolean removes = false;
            for (String ds : lib.domains())
            {
                String cls = net.cumba.cdisc.metadata.store.standards.SdtmObservationClasses
                        .normalise(lib.classOf(ds));
                boolean inScope = "*".equals(scope)
                        ? cls != null
                                && net.cumba.cdisc.metadata.store.standards.SdtmObservationClasses
                                        .isDetectable(cls)
                        : scope.equals(ds) || scope.equals(cls);
                if (inScope && open.additions(e.product(), pkg, ds).containsKey(
                        PresenceFold.resolved(e.variable(), RouteCoverageCensus.prefixOf(ds))))
                {
                    removes = true;
                    break;
                }
            }
            if (!removes)
            {
                dead.add(String.join("\t", e.product(), e.scope(), e.variable()));
            }
        }
        assertEquals(List.of(), dead, "exception rows that remove nothing (dead)");
    }

    // ---- the plan-A bond (guard assertion (8), F13) -------------------------------------------


    @Test
    void classifyBindsEveryReadColumnToASubjectOrANonRouteClass() throws IOException
    {
        Rule rule = rule("COREJ-SDTM-9991", "SDTMIG", "3.4", domains("AE"),
                "Requirements:\n  Variables:\n    All:\n    - \"--TERM\"\n    None:\n"
                        + "    - \"AEOCCUR\"\n",
                "not empty(--SCAT) and AETERM != DM.ARMCD and not var_exists(\"TRT01P\")", "");
        assertEquals("SUBJECT COL --SCAT",
                RouteCoverageCensus.classify("COREJ-SDTM-9991", rule, "AE", "AE", "AESCAT"));
        assertEquals("GUARANTEED",
                RouteCoverageCensus.classify("COREJ-SDTM-9991", rule, "AE", "AE", "AETERM"));
        assertEquals("NONE-ENTRY",
                RouteCoverageCensus.classify("COREJ-SDTM-9991", rule, "AE", "AE", "AEOCCUR"));
        assertEquals("SUBJECT DOT DM.ARMCD",
                RouteCoverageCensus.classify("COREJ-SDTM-9991", rule, "AE", "DM", "ARMCD"));
        assertEquals("SUBJECT COL TRT01P",
                RouteCoverageCensus.classify("COREJ-SDTM-9991", rule, "AE", "AE", "TRTxxP"),
                "a template column binds the concrete name it matches");
        assertEquals(null,
                RouteCoverageCensus.classify("COREJ-SDTM-9991", rule, "AE", "AE", "AEDECOD"),
                "a column the rule does not read is unbound");
        assertEquals("AE", RouteCoverageCensus.prefixOf("APAE"), "AP-- reads its parent's prefix");
        assertEquals("", RouteCoverageCensus.prefixOf("SUPPAE"));
    }
}
