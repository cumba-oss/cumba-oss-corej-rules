package net.cumba.corej.core.census;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.cumba.cdisc.metadata.store.MetadataStoreWriter;
import net.cumba.corej.core.SuppressFBWarnings;
import net.cumba.corej.core.census.ScenarioReqColumnCensus.Block;
import net.cumba.corej.core.census.ScenarioReqColumnCensus.Gap;
import net.cumba.corej.core.census.ScenarioReqColumnCensus.Kind;
import net.cumba.corej.core.metadata.store.StoreMetadataProviderFactory;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioLibraryResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The gap census ({@code PLAN-corej-minimal-fixture-req-column-scan} section 2 (b)) on synthetic
 * scenarios against our metadata store: the expected sets per family, the R / N / withheld split,
 * the version fallback, and an empty store.
 */
class ScenarioReqColumnCensusTest
{

    private static final String AE_ID = "COREJ-SDTM-9101";

    private static StoreMetadataProviderFactory store()
    {
        return MetadataStoreFixture.factory().orElseThrow(() -> new IllegalStateException(
                "the census tests need our metadata store: export CDISC_PICKLE_CACHE_DIR"));
    }


    private static ScenarioReqColumnCensus census(Map<String, Map<String, Rule>> aPackages)
    {
        StoreMetadataProviderFactory f = store();
        return new ScenarioReqColumnCensus(family -> aPackages,
                ref -> ScenarioLibraryResolver.resolve(ref, f));
    }


    private static ScenarioReqColumnCensus census(Map<String, Map<String, Rule>> aPackages,
            ScenarioReqColumnCensus.SkipCause aSkipCause)
    {
        StoreMetadataProviderFactory f = store();
        return new ScenarioReqColumnCensus(family -> aPackages,
                ref -> ScenarioLibraryResolver.resolve(ref, f), aSkipCause);
    }


    private static List<Block> blocks(ScenarioReqColumnCensus aCensus, String aText)
    {
        return aCensus.blocks("corej/X/x.cdt", "corej", RuleTestCdt.parse(aText, "x.cdt", null));
    }


    private static Gap gap(Block aBlock, Kind aKind)
    {
        return aBlock.gaps().stream().filter(g -> g.kind() == aKind).findFirst()
                .orElseThrow(() -> new AssertionError("no " + aKind + " gap in " + aBlock));
    }


    private static Rule aeRule(String aBody, String aCheck)
    {
        return RuleReadSurfaceTest.rule(AE_ID, "SDTMIG", "3.4", "AE", aBody, aCheck, "");
    }


    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
    private static String ae(String aExpect, String aLibrary, String aExtraCol, String aExtraCell)
    {
        return """
                #!RuleTest
                #test COREJ-SDTM-9101 expect=%s domain=AE
                %s
                dataset AE
                col STUDYID
                col DOMAIN
                col USUBJID
                col AESEQ type=Num
                col AETERM
                %s---
                S1 | AE | S1-001 | 1 | HEADACHE%s
                ---
                """.formatted(aExpect, aLibrary, aExtraCol, aExtraCell);
    }


    /**
     * SDTMIG 3.4 AE: the missing Required AEDECOD is class R (the Check reads it), the missing
     * Expected columns are class N (nothing reads them), AESER read by the Check is class R.
     */
    @Test
    void requiredAndExpectedGapsAreClassedByTheReadSurface()
    {
        ScenarioReqColumnCensus c = census(Map.of("sdtmig-3-4",
                Map.of(AE_ID, aeRule("", "empty(AEDECOD) or AESER == \"Y\""))));
        Block b = blocks(c, ae("violation", "#library-ref standard=sdtmig version=3-4", "", ""))
                .getFirst();
        assertNull(b.uncheckable(), b.toString());
        assertEquals("domain", b.how());
        Gap req = gap(b, Kind.REQ);
        assertEquals(Set.of("AEDECOD"), req.missing());
        assertEquals(Set.of("AEDECOD"), req.read());
        assertTrue(req.readSources().get("AEDECOD").contains(RuleReadSurface.Source.CHECK));
        Gap exp = gap(b, Kind.EXP);
        assertTrue(exp.read().contains("AESER"), exp.toString());
        assertTrue(exp.unread().containsAll(Set.of("AESTDTC", "AEENDTC", "AEREL")), exp.toString());
        assertFalse(exp.unread().contains("AESER"));
        assertEquals(exp.missing().size(), exp.read().size() + exp.unread().size());
        assertTrue(exp.withheld().isEmpty());
    }


    /**
     * DX-2145: two distinct rule objects whose identity hashes collide (the seam forces every rule
     * into ONE bucket) never share a read surface. The former key
     * {@code identityHashCode|getId()|…} did — a package rule's {@code getId()} is {@code null} —
     * so the second rule, which never reads AEDECOD, reported the first rule's read of it (in the
     * full-corpus JVM COREJ-SDTM-2145 at SDTMIG 3.4 took the surface of COREJ-SDTM-2120 at 3.2,
     * hash {@code 0x52aa15be} both).
     */
    @Test
    void rulesWhoseIdentityHashesCollideNeverShareAReadSurface()
    {
        Rule reads = RuleReadSurfaceTest.rule(AE_ID, "SDTMIG", "3.3", "AE", "", "empty(AEDECOD)",
                "");
        Rule readsNot = RuleReadSurfaceTest.rule(AE_ID, "SDTMIG", "3.4", "AE", "", "AESER == \"Y\"",
                "");
        StoreMetadataProviderFactory f = store();
        ScenarioReqColumnCensus c = new ScenarioReqColumnCensus(
                family -> Map.of("sdtmig-3-3", Map.of(AE_ID, reads), "sdtmig-3-4",
                        Map.of(AE_ID, readsNot)),
                ref -> ScenarioLibraryResolver.resolve(ref, f), null, o -> 0);
        Gap first = gap(
                blocks(c, ae("violation", "#library-ref standard=sdtmig version=3-3", "", ""))
                        .getFirst(),
                Kind.REQ);
        assertEquals(Set.of("AEDECOD"), first.read(), first.toString());
        Gap second = gap(
                blocks(c, ae("noViolation", "#library-ref standard=sdtmig version=3-4", "", ""))
                        .getFirst(),
                Kind.REQ);
        assertEquals(Set.of("AEDECOD"), second.missing(), second.toString());
        assertEquals(Set.of("AEDECOD"), second.unread(), second.toString());
    }


    /** CDASHIG 2.3: the Highly Recommended fields are the one expected set. */
    @Test
    void aCdashBlockIsMeasuredAgainstItsHighlyRecommendedFields()
    {
        String id = "COREJ-CDASH-9101";
        Rule r = RuleReadSurfaceTest.rule(id, "CDASHIG", "2.3", "AE", "", "not empty(AETERM)", "");
        ScenarioReqColumnCensus c = census(Map.of("cdashig-2-3", Map.of(id, r)));
        Block b = blocks(c, """
                #!RuleTest
                #test COREJ-CDASH-9101 expect=noViolation domain=AE
                #library-ref standard=cdashig version=2-3
                dataset AE
                col STUDYID
                col SITEID
                col SUBJID
                col AETERM
                ---
                S1 | 01 | 001 | HEADACHE
                ---
                """).getFirst();
        assertEquals("cdash", b.how());
        assertEquals(1, b.gaps().size());
        assertEquals(Set.of("AESTDAT", "AEREL"), gap(b, Kind.REQ).missing());
    }


    /**
     * ADaMIG 1.2 OCCDS: the Required set of the OCCDS product production binds (adam-occds-1-1).
     */
    @Test
    void anAdamOccdsBlockReadsTheBoundOccdsProduct()
    {
        String id = "COREJ-ADAM-9101";
        Rule r = RuleReadSurfaceTest.rule(id, "ADaMIG", "1.2", "ADAE", "", "not empty(AETERM)", "");
        ScenarioReqColumnCensus c = census(Map.of("adamig-1-2", Map.of(id, r)));
        Block b = blocks(c, """
                #!RuleTest
                #test COREJ-ADAM-9101 expect=noViolation domain=ADAE
                #library-ref standard=adamig version=1-2
                dataset ADAE class=OCCDS
                col STUDYID
                col USUBJID
                col AETERM
                col AESEQ type=Num
                ---
                S1 | S1-001 | HEADACHE | 1
                ---
                """).getFirst();
        assertNull(b.uncheckable(), b.toString());
        assertEquals("adam:OCCURRENCE DATA STRUCTURE", b.how());
        Gap req = gap(b, Kind.REQ);
        // the OCCDS --DECOD template resolves to the dataset's one source domain (AE)
        assertTrue(req.missing().contains("AEDECOD"), req.toString());
        assertFalse(req.missing().contains("AETERM"));
        assertTrue(req.missing().stream().noneMatch(n -> n.startsWith("--")), req.toString());
    }


    /** A SUPP block is measured against SUPPQUAL's columns. */
    @Test
    void aSuppBlockIsMeasuredAgainstSuppqual()
    {
        ScenarioReqColumnCensus c = census(
                Map.of("sdtmig-3-4", Map.of(AE_ID, aeRule("", "not empty(AETERM)"))));
        List<Block> bs = blocks(c, """
                #!RuleTest
                #test COREJ-SDTM-9101 expect=noViolation domain=AE
                #library-ref standard=sdtmig version=3-4
                dataset AE
                col STUDYID
                col DOMAIN
                col USUBJID
                col AESEQ type=Num
                col AETERM
                ---
                S1 | AE | S1-001 | 1 | HEADACHE
                ---
                dataset SUPPAE
                col STUDYID
                col RDOMAIN
                col USUBJID
                col IDVAR
                col IDVARVAL
                col QNAM
                col QLABEL
                col QVAL
                col QEVAL
                ---
                S1 | AE | S1-001 | AESEQ | 1 | AETRTEM | Treatment Emergent | Y | INVESTIGATOR
                ---
                """);
        Block supp = bs.stream().filter(x -> "SUPPAE".equals(x.dataset())).findFirst()
                .orElseThrow(() -> new AssertionError(bs.toString()));
        assertFalse(supp.primary());
        Gap req = gap(supp, Kind.REQ);
        assertEquals(Set.of("QORIG"), req.missing());
        // the SUPP merge pivots by QNAM / QVAL, not by QORIG
        assertEquals(Set.of("QORIG"), req.unread());
    }


    /**
     * Withheld follows the format's table in the gate's order — the first unmet facet is the skip's
     * cause: a missing All entry is withheld, and an All_Or_None member missing beside it is NO
     * cause (it stays R: the UNEXECUTED row, CL-A M2); with the All entry present, the missing
     * member of the partly present All_Or_None group is withheld; the whole group missing is the
     * all-absent case, which runs — not withheld (C4b, census side).
     */
    @Test
    void withheldFollowsTheFormatsTableInTheGatesOrder()
    {
        Rule r = aeRule("""
                Requirements:
                  Variables:
                    All:
                    - "AEDECOD"
                    All_Or_None:
                    - - "AESTDTC"
                      - "AEENDTC"
                """, "not empty(AEDECOD) and AESTDTC <= AEENDTC");
        ScenarioReqColumnCensus c = census(Map.of("sdtmig-3-4", Map.of(AE_ID, r)));
        Block first = blocks(c, ae("skipped", "#library-ref standard=sdtmig version=3-4",
                "col AESTDTC\n", " | 2020-01-01")).getFirst();
        assertEquals(Set.of("AEDECOD"), gap(first, Kind.REQ).withheld());
        assertTrue(gap(first, Kind.REQ).read().isEmpty());
        assertTrue(gap(first, Kind.EXP).withheld().isEmpty(), gap(first, Kind.EXP).toString());
        assertTrue(gap(first, Kind.EXP).read().contains("AEENDTC"),
                "a second missing name beside the cause stays R (the UNEXECUTED row)");
        Block partial = blocks(c, ae("skipped", "#library-ref standard=sdtmig version=3-4",
                "col AEDECOD\ncol AESTDTC\n", " | HEADACHE | 2020-01-01")).getFirst();
        assertEquals(Set.of("AEENDTC"), gap(partial, Kind.EXP).withheld());
        Block whole = blocks(c, ae("skipped", "#library-ref standard=sdtmig version=3-4",
                "col AEDECOD\n", " | HEADACHE")).getFirst();
        assertFalse(gap(whole, Kind.EXP).withheld().contains("AEENDTC"));
        assertFalse(gap(whole, Kind.EXP).withheld().contains("AESTDTC"));
        assertTrue(gap(whole, Kind.EXP).read().containsAll(Set.of("AESTDTC", "AEENDTC")),
                "a non-cause read gap of a skipped scenario stays R (the UNEXECUTED row)");
        // an executing scenario withholds nothing
        Block exec = blocks(c, ae("violation", "#library-ref standard=sdtmig version=3-4", "", ""))
                .getFirst();
        assertTrue(gap(exec, Kind.REQ).withheld().isEmpty());
        assertEquals(Set.of("AEDECOD"), gap(exec, Kind.REQ).read());
    }


    /**
     * The skip seam: a run that stops before the variables gate (out of scope, a template matching
     * no column) withholds nothing, though its missing All entry would be the gate's cause; a run
     * stopped by the gate withholds it.
     */
    @Test
    void aRunStoppedBeforeTheVariablesGateWithholdsNothing()
    {
        Rule r = aeRule("""
                Requirements:
                  Variables:
                    All:
                    - "AEDECOD"
                """, "not empty(AEDECOD)");
        String text = ae("skipped", "#library-ref standard=sdtmig version=3-4", "", "");
        Map<String, Map<String, Rule>> pkgs = Map.of("sdtmig-3-4", Map.of(AE_ID, r));
        Block scope = blocks(census(pkgs,
                (p, s, rule) -> "out of scope: domain AE not in Scope.Domains.Include [CM]"), text)
                        .getFirst();
        assertTrue(gap(scope, Kind.REQ).withheld().isEmpty());
        assertEquals(Set.of("AEDECOD"), gap(scope, Kind.REQ).read());
        Block gate = blocks(census(pkgs,
                (p, s, rule) -> "SKIPPED: Rule skipped — Requirements.Variables.All variable"
                        + " AEDECOD not present in dataset"),
                text).getFirst();
        assertEquals(Set.of("AEDECOD"), gap(gate, Kind.REQ).withheld());
    }


    /**
     * An undeclared file is resolved at its rule's single bound version; a rule bound at two
     * versions leaves it UNCHECKABLE no-version.
     */
    @Test
    void anUndeclaredFileTakesItsRulesSingleVersion()
    {
        Rule r = aeRule("", "not empty(AETERM)");
        Block one = blocks(census(Map.of("sdtmig-3-4", Map.of(AE_ID, r))),
                ae("noViolation", "", "", "")).getFirst();
        assertNull(one.uncheckable(), one.toString());
        assertFalse(one.declared());
        assertEquals("sdtmig 3-4", one.standard());
        Block two = blocks(
                census(Map.of("sdtmig-3-4", Map.of(AE_ID, r), "sdtmig-3-3", Map.of(AE_ID, r))),
                ae("noViolation", "", "", "")).getFirst();
        assertEquals("no-version", two.uncheckable());
    }


    /** A Required template name ({@code TRTxxP}) the rule reads through the same wildcard is R. */
    @Test
    void aWildcardReadIsClassR()
    {
        String id = "COREJ-ADAM-9102";
        Rule r = RuleReadSurfaceTest.rule(id, "ADaMIG", "1.3", "ADSL", "",
                "not empty(TRTxxP) and TRTxxP != \"PLACEBO\"", "");
        Block b = blocks(census(Map.of("adamig-1-3", Map.of(id, r))), """
                #!RuleTest
                #test COREJ-ADAM-9102 expect=noViolation domain=ADSL
                #library-ref standard=adamig version=1-3
                dataset ADSL
                col STUDYID
                col USUBJID
                ---
                S1 | S1-001
                ---
                """).getFirst();
        Gap req = gap(b, Kind.REQ);
        assertTrue(req.read().contains("TRTxxP"), req.toString());
        assertTrue(req.readSources().get("TRTxxP").contains(RuleReadSurface.Source.WILDCARD));
        assertFalse(req.read().contains("SUBJID"), req.toString());
    }


    /** C7 (real): the census on an empty store resolves nothing — every block UNCHECKABLE. */
    @Test
    void anEmptyStoreResolvesNothing(@TempDir Path aTmp) throws IOException
    {
        Path empty = aTmp.resolve("empty.zip");
        new MetadataStoreWriter().publishedCtPackages(List.of()).productCatalogue(List.of())
                .write(empty);
        StoreMetadataProviderFactory f = StoreMetadataProviderFactory.open(empty);
        ScenarioReqColumnCensus c = new ScenarioReqColumnCensus(
                family -> Map.of("sdtmig-3-4", Map.of(AE_ID, aeRule("", "not empty(AETERM)"))),
                ref -> ScenarioLibraryResolver.resolve(ref, f));
        Path suites = aTmp.resolve("suites");
        Path file = suites.resolve("corej/X/COREJ-SDTM-9101-valid-AE.cdt");
        Files.createDirectories(file.getParent());
        Files.writeString(file,
                ae("noViolation", "#library-ref standard=sdtmig version=3-4", "", ""));
        ScenarioReqColumnCensus.Result r = c.run(suites, ScenarioReqColumnCensus.FAMILIES);
        assertEquals(Set.of("corej/X/COREJ-SDTM-9101-valid-AE.cdt"), r.files());
        assertEquals(1, r.blocks().size());
        assertEquals("not-served", r.blocks().getFirst().uncheckable());
        assertTrue(r.blocks().stream().noneMatch(Block::ok));
    }
}
