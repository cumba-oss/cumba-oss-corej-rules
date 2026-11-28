package net.cumba.corej.core.census;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import net.cumba.corej.core.census.ScenarioPaddingInvariance.Comparison;
import net.cumba.corej.core.census.ScenarioPaddingInvariance.Pad;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.ruletest.cdt.ruletest.RunEnvironment;
import net.cumba.corej.ruletest.cdt.ruletest.SidecarResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The padding harness ({@code PLAN-corej-minimal-fixture-req-column-scan} section 2 (d)): the
 * padded copy, the sourced pad values, the finding-row comparison through the corpus's scenario
 * runner (C9 / C10), the commit id (C13) and the rotating sample.
 */
class ScenarioPaddingInvarianceTest
{

    private static final String SCENARIO = """
            #!RuleTest
            #test COREJ-SDTM-9201 expect=noViolation domain=AE
            # a comment
            dataset AE
            col STUDYID
            col USUBJID
            col AETERM
            ---
            S1 | S1-001 | HEADACHE
            .
            S1 | S1-002 | NAUSEA
            ---
            dataset DM
            col STUDYID
            col USUBJID
            ---
            S1 | S1-001
            ---
            """;

    /** The padded copy: a col line per pad before the block's ---, the value on every data row. */
    @Test
    void thePaddedCopyAddsTheColumnsToTheNamedBlockOnly()
    {
        Map<String, Pad> pads = new LinkedHashMap<>();
        pads.put("AESER", new Pad("Char", "N"));
        pads.put("AESEQ", new Pad("Num", "1"));
        String padded = ScenarioPaddingInvariance.padded(SCENARIO, Map.of("AE", pads));
        assertEquals("""
                #!RuleTest
                #test COREJ-SDTM-9201 expect=noViolation domain=AE
                # a comment
                dataset AE
                col STUDYID
                col USUBJID
                col AETERM
                col AESER type=Char
                col AESEQ type=Num
                ---
                S1 | S1-001 | HEADACHE | N | 1
                .
                S1 | S1-002 | NAUSEA | N | 1
                ---
                dataset DM
                col STUDYID
                col USUBJID
                ---
                S1 | S1-001
                ---
                """, padded);
    }


    /** Pad values: the most frequent non-blank stamp cell per version, else a literal by name. */
    @Test
    void padValuesComeFromTheStamps(@TempDir Path aRoot) throws IOException
    {
        Path dir = aRoot.resolve("corej/X");
        Files.createDirectories(dir);
        String stamp = """
                #!RuleTest
                #test X expect=noViolation domain=AE
                #library-ref standard=sdtmig version=3-4
                dataset AE
                col AESER
                col AESEQ type=Num
                ---
                Y | 1
                N | 2
                N | .
                 | 3
                ---
                """;
        Files.writeString(dir.resolve("X-igex34-AE.cdt"), stamp);
        // a hand file is not a stamp: its values are never read
        Files.writeString(dir.resolve("X-valid-AE.cdt"), stamp.replace("Y | 1", "Q | 9")
                .replace("N | 2", "Q | 9").replace("N | .", "Q | 9"));
        ScenarioPaddingInvariance.PadValues v = ScenarioPaddingInvariance.fromStamps(aRoot);
        assertEquals(new Pad("Char", "N"), v.pad("sdtmig 3-4", "AESER"));
        assertEquals(new Pad("Num", "1"), v.pad("sdtmig 3-4", "AESEQ"));
        assertEquals(new Pad("Char", "N"), v.pad("sdtmig 3-3", "AESER"), "any version next");
        assertEquals(new Pad("Char", "2020-01-01"), v.pad("sdtmig 3-4", "AESTDTC"));
        assertEquals(new Pad("Char", "X"), v.pad("sdtmig 3-4", "AEREL"));
    }


    /**
     * DOMAIN pads the block's own domain code and a SUPP block's RDOMAIN its parent's: the engine
     * re-domains a dataset by its DOMAIN cell, so the corpus's most frequent value would move every
     * {@code --} prefix (the P0 pilot's two differences).
     */
    @Test
    void domainAndRdomainPadTheBlocksOwnCodes()
    {
        ScenarioPaddingInvariance.PadValues values = (std, v) -> new Pad("Char", "DM");
        ScenarioReqColumnCensus.Block lb = new ScenarioReqColumnCensus.Block("corej/X/x.cdt",
                "corej", "X", "noViolation", "LBCH", "LB", true, false, "sdtmig 3-4", true, "split",
                null, List.of(), "");
        assertEquals(new Pad("Char", "LB"),
                ScenarioPaddingInvariance.identityPad(lb, "DOMAIN", values));
        assertEquals(new Pad("Char", "DM"),
                ScenarioPaddingInvariance.identityPad(lb, "STUDYID", values));
        ScenarioReqColumnCensus.Block supp = new ScenarioReqColumnCensus.Block("corej/X/x.cdt",
                "corej", "X", "noViolation", "SUPPAE", "SUPPAE", false, false, "sdtmig 3-4", true,
                "domain", null, List.of(), "");
        assertEquals(new Pad("Char", "AE"),
                ScenarioPaddingInvariance.identityPad(supp, "RDOMAIN", values));
    }


    private static Rule rule(String aBody, String aCheck)
    {
        return RuleReadSurfaceTest.rule("COREJ-SDTM-9201", "SDTMIG", "3.4", "AE", aBody, aCheck,
                "");
    }


    private static Comparison run(Path aRoot, Rule aRule, Map<String, Pad> aPads) throws IOException
    {
        Path file = aRoot.resolve("corej/COREJ-SDTM-9201/COREJ-SDTM-9201-valid-AE.cdt");
        Files.createDirectories(file.getParent());
        Files.writeString(file, SCENARIO);
        RunEnvironment env = new RunEnvironment(
                RunEnvironment.StoreAvailability.unavailable("none", "no store needed", false),
                null, SidecarResolver.rootedAt(aRoot));
        return ScenarioPaddingInvariance.compare(aRule, file,
                "corej/COREJ-SDTM-9201/COREJ-SDTM-9201-valid-AE.cdt", Map.of("AE", aPads), env,
                aRoot.resolve("evidence"));
    }


    /**
     * A rule that does not read the padded column: identical finding rows. And the copy is written
     * as evidence.
     */
    @Test
    void padsARuleDoesNotReadLeaveTheFindingsIdentical(@TempDir Path aRoot) throws IOException
    {
        Comparison c = run(aRoot, rule("", "not empty(AESER)"),
                Map.of("AEREL", new Pad("Char", "Y")));
        assertTrue(c.identical(), c.toString());
        assertTrue(c.original().contains("executed=true"), c.original());
        assertTrue(Files
                .readString(aRoot
                        .resolve("evidence/corej/COREJ-SDTM-9201/COREJ-SDTM-9201-valid-AE.cdt"))
                .contains("col AEREL type=Char"));
    }


    /**
     * C9: an {@code empty}-family leaf over a column forced into the pad list (the surface sees it,
     * so the parameter is how the plant reaches the harness) — the findings differ.
     */
    @Test
    void c9_aForcedPadOfAReadColumnMovesTheFindings(@TempDir Path aRoot) throws IOException
    {
        Comparison c = run(aRoot, rule("", "not empty(AESER)"),
                Map.of("AESER", new Pad("Char", "Y")));
        assertFalse(c.identical(), c.toString());
        assertTrue(c.padded().contains("violated=true"), c.padded());
    }


    /**
     * C10: the same plant with a BLANK pad — identical: a blank column reads like an absent one
     * under the fold (F7), which is why pads are non-blank.
     */
    @Test
    void c10_aBlankPadIsBlind(@TempDir Path aRoot) throws IOException
    {
        Comparison c = run(aRoot, rule("", "not empty(AESER)"),
                Map.of("AESER", new Pad("Char", "")));
        assertTrue(c.identical(), c.toString());
    }


    /** A column-list read: padding a column the dataset walk lists moves the findings. */
    @Test
    void aColumnListReadSeesThePad(@TempDir Path aRoot) throws IOException
    {
        Rule r = rule("""
                Bindings:
                - name: "$present"
                  expression: "upper(get_column_order_from_dataset())"
                """, "\"AEREL\" in $present");
        Comparison c = run(aRoot, r, Map.of("AEREL", new Pad("Char", "Y")));
        assertFalse(c.identical(), c.toString());
    }


    /** C13: a missing or empty git.commit.id fails loudly — never a fixed seed. */
    @Test
    void c13_aMissingCommitIdFailsLoudly(@TempDir Path aTmp) throws IOException
    {
        Path none = aTmp.resolve("none.properties");
        Files.writeString(none, "git.branch=main\n");
        Path empty = aTmp.resolve("empty.properties");
        Files.writeString(empty, "git.commit.id=\n");
        Path ok = aTmp.resolve("ok.properties");
        Files.writeString(ok, "git.commit.id=3dd8d984b778036c4033077ddcd96613682e4922\n");
        assertThrows(IllegalStateException.class, () -> ScenarioPaddingInvariance.commitId(none));
        assertThrows(IllegalStateException.class, () -> ScenarioPaddingInvariance.commitId(empty));
        assertThrows(IllegalStateException.class,
                () -> ScenarioPaddingInvariance.commitId(aTmp.resolve("absent.properties")));
        assertEquals("3dd8d984b778036c4033077ddcd96613682e4922",
                ScenarioPaddingInvariance.commitId(ok));
    }


    /**
     * The sample: one file per rule of the commit's stratum, reproducible, rotating with the
     * commit, its size the stratum's size; every rule is sampled within k commits.
     */
    @Test
    void theSampleRotatesByCommit()
    {
        Map<String, List<String>> eligible = new TreeMap<>();
        for (int i = 0; i < 60; i++)
        {
            eligible.put(String.format(Locale.ROOT, "COREJ-SDTM-%04d", i),
                    List.of("c" + i + ".cdt", "a" + i + ".cdt", "b" + i + ".cdt"));
        }
        int k = 3;
        String a = "1111111111111111111111111111111111111111";
        SortedMap<String, String> s = ScenarioPaddingInvariance.sample(eligible, a, k);
        assertEquals(s, ScenarioPaddingInvariance.sample(eligible, a, k));
        assertEquals(ScenarioPaddingInvariance.stratumSize(eligible,
                ScenarioPaddingInvariance.hashMod(a, k), k), s.size());
        s.forEach((rule, file) -> assertTrue(eligible.get(rule).contains(file)));
        java.util.Set<String> covered = new java.util.TreeSet<>();
        java.util.Set<SortedMap<String, String>> distinct = new java.util.HashSet<>();
        for (int i = 0; i < 40; i++)
        {
            SortedMap<String, String> pick = ScenarioPaddingInvariance.sample(eligible,
                    Integer.toHexString(i * 7919), k);
            covered.addAll(pick.keySet());
            distinct.add(pick);
        }
        assertEquals(eligible.keySet(), covered, "every rule sampled across commits");
        assertTrue(distinct.size() > k, "the files rotate within a stratum too");
        assertNotEquals(ScenarioPaddingInvariance.sample(eligible, a, k),
                ScenarioPaddingInvariance.sample(eligible, "2" + a.substring(1), k));
    }


    /**
     * The DOMAIN pad is the domain the ENGINE is handed (RV-MFXP2 L5): a DOMAIN-less split member a
     * {@code #define-xml} declares {@code LB} is padded {@code LB}, never its file name
     * {@code LBCH} (MFX-P2: COREJ-SDTM-3403); a scenario without a DOMAIN pad is returned as given.
     */
    @Test
    void theDomainPadIsTheEnginesDomain(@TempDir Path aRoot) throws IOException
    {
        Path define = aRoot.resolve("corej/X/x-define.xml");
        Files.createDirectories(define.getParent());
        try (var in = ScenarioPaddingInvarianceTest.class
                .getResourceAsStream("/net/cumba/corej/core/ruletestsuites/corej/COREJ-SDTM-3403/"
                        + "COREJ-SDTM-3403-declared-member-define.xml"))
        {
            Files.copy(java.util.Objects.requireNonNull(in), define);
        }
        String text = """
                #!RuleTest
                #test COREJ-SDTM-9301 expect=noViolation domain=LBCH
                #library-ref standard=sdtmig version=3-4
                #define-xml x-define.xml
                dataset LBCH class="FINDINGS"
                col STUDYID type=Char
                col USUBJID type=Char
                col LBSEQ type=Num
                ---
                S1 | S1-01 | 1
                ---
                """;
        Path file = aRoot.resolve("corej/X/x-LBCH.cdt");
        Files.writeString(file, text);
        RunEnvironment env = new RunEnvironment(
                RunEnvironment.StoreAvailability.unavailable("none", "no store needed", false),
                null, SidecarResolver.rootedAt(aRoot));
        var scenario = net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt.parse(text,
                file.toString(), env.sidecars().includeResolver(file));
        Map<String, Map<String, Pad>> pads = Map.of("LBCH",
                Map.of("DOMAIN", new Pad("Char", "LBCH"), "LBTESTCD", new Pad("Char", "ALB")));
        Map<String, Map<String, Pad>> engine = ScenarioPaddingInvariance.engineDomains(scenario,
                file, env, pads);
        assertEquals(new Pad("Char", "LB"), engine.get("LBCH").get("DOMAIN"));
        assertEquals(new Pad("Char", "ALB"), engine.get("LBCH").get("LBTESTCD"));
        Map<String, Map<String, Pad>> noDomain = Map.of("LBCH",
                Map.of("LBTESTCD", new Pad("Char", "ALB")));
        assertEquals(noDomain,
                ScenarioPaddingInvariance.engineDomains(scenario, file, env, noDomain));
    }
}
