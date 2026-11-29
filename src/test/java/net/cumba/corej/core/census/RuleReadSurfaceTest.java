package net.cumba.corej.core.census;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import net.cumba.corej.authoring.AssembledRule;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.authoring.AuthoredRuleAssembler.StandardVersion;
import net.cumba.corej.core.SuppressFBWarnings;
import net.cumba.corej.core.census.RuleReadSurface.Source;
import net.cumba.corej.core.census.RuleReadSurface.View;
import net.cumba.corej.core.model.Rule;
import org.junit.jupiter.api.Test;

/**
 * The one read surface ({@code PLAN-corej-minimal-fixture-req-column-scan} section 2 (a)): what it
 * calls read, from which source, on which dataset — and what it calls unread.
 */
class RuleReadSurfaceTest
{

    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
    static Rule rule(String aId, String aStandard, String aVersion, String aDomain, String aBody,
            String aCheck, String aOutcome)
    {
        String text = """
                Core:
                  Id: "%s"
                  Status: "Published"
                  Version: "1"
                Description: "Raise an error when the fixture holds."
                Executability: "Fully Executable"
                Scope:
                  Domains:
                    Include:
                    - "%s"
                %sCheck:
                  expression: >-
                    %s
                Outcome:
                  Message: "The fixture holds."
                %sStandards:
                - Organization: "COREJ"
                  Standards:
                  - Name: "%s"
                    Version: "%s"
                """.formatted(aId, aDomain, aBody, aCheck, aOutcome, aStandard, aVersion);
        AssembledRule a = AuthoredRuleAssembler.assemble(text, null, List.of(),
                new StandardVersion(aStandard, aVersion));
        assertFalse(a.hasErrors(), a.toString());
        return a.rule();
    }


    private static View primary(Rule aRule)
    {
        return RuleReadSurface.of(aRule, null, "AE", "AE").primary();
    }


    private static Rule ae(String aBody, String aCheck, String aOutcome)
    {
        return rule("COREJ-SDTM-9101", "SDTMIG", "3.4", "AE", aBody, aCheck, aOutcome);
    }


    /**
     * The Check's reads, its {@code --} resolved at the dataset; a name it does not read is unread.
     */
    @Test
    void theCheckReadsAreReadAndEverythingElseIsUnread()
    {
        View v = primary(ae("", "AETERM == \"X\" and not empty(--DECOD)", ""));
        // the derived output variables carry the Check's reads too
        assertEquals(Set.of(Source.CHECK, Source.OUTPUT), v.sourcesOf("AETERM", null));
        // a --name the Check resolves at a name slot is one the message token resolver may fill
        assertEquals(Set.of(Source.CHECK, Source.MESSAGE, Source.OUTPUT),
                v.sourcesOf("AEDECOD", null));
        assertFalse(v.reads("SEX"));
        assertFalse(v.reads("AESEV"));
        assertFalse(v.readsEveryName());
    }


    /** A presence predicate's name, bare and quoted, is read — readColumnNames leaves it out. */
    @Test
    void presenceArgumentsBareAndQuotedAreRead()
    {
        View v = primary(ae("", "var_exists(\"AESER\") or not var_exists(AEREL)", ""));
        assertEquals(Set.of(Source.PRESENCE), v.sourcesOf("AESER", null));
        assertEquals(Set.of(Source.PRESENCE), v.sourcesOf("AEREL", null));
    }


    /**
     * Requirements entries, a qualified one on its own dataset; Match_Datasets keys on both sides.
     */
    @Test
    void requirementsAndMatchKeysCarryTheirSources()
    {
        Rule r = ae("""
                Requirements:
                  Variables:
                    All:
                    - "STUDYID"
                    - "USUBJID"
                    - "AETERM"
                    - "DM.STUDYID"
                    - "DM.USUBJID"
                    - "DM.ARMCD"
                    Any:
                    - - "AESTDTC"
                      - "AEENDTC"
                    All_Or_None:
                    - - "AELLT"
                      - "AELLTCD"
                    - - "STUDYID"
                      - "DM.STUDYID"
                    - - "USUBJID"
                      - "DM.USUBJID"
                  Datasets:
                  - "DM"
                Match_Datasets:
                - Name: "DM"
                  Keys:
                  - "STUDYID"
                  - "USUBJID"
                """, "not empty(AETERM) and DM.ARMCD == \"SCRNFAIL\"", "");
        RuleReadSurface s = RuleReadSurface.of(r, null, "AE", "AE");
        View ae = s.primary();
        assertTrue(ae.sourcesOf("AETERM", null).containsAll(Set.of(Source.CHECK, Source.REQ_ALL)));
        assertEquals(Set.of(Source.REQ_ANY), ae.sourcesOf("AEENDTC", null));
        assertEquals(Set.of(Source.REQ_ALL_OR_NONE), ae.sourcesOf("AELLTCD", null));
        assertTrue(ae.sourcesOf("USUBJID", null)
                .containsAll(Set.of(Source.MATCH_KEY, Source.REQ_ALL)));
        assertFalse(ae.reads("ARMCD"), "a dotted read is DM's, not AE's");
        View dm = s.other("DM");
        assertTrue(dm.sourcesOf("ARMCD", null).containsAll(Set.of(Source.CHECK, Source.REQ_ALL)));
        assertTrue(dm.sourcesOf("STUDYID", null).contains(Source.MATCH_KEY));
        assertFalse(dm.reads("AETERM"));
    }


    /** The output variables a finding row carries are read (a pad there would show in the row). */
    @Test
    void outputVariablesAreRead()
    {
        View v = primary(ae("", "not empty(AETERM)", """
                  Output_Variables:
                  - "AESEV"
                """));
        assertTrue(v.sourcesOf("AESEV", null).contains(Source.OUTPUT));
    }


    /** A foreign reader's columns are the named dataset's reads, never the evaluated one's. */
    @Test
    void aForeignReadersColumnsBelongToItsDataset()
    {
        Rule r = ae("""
                Bindings:
                - name: "$dm_male"
                  expression: "record_count(domain=\\"DM\\", filter=(SEX == \\"M\\"))"
                """, "$dm_male > 0 and not empty(AETERM)", "");
        RuleReadSurface s = RuleReadSurface.of(r, null, "AE", "AE");
        assertFalse(s.primary().reads("SEX"));
        assertEquals(Set.of(Source.FOREIGN), s.other("DM").sourcesOf("SEX", null));
    }


    /**
     * CEN-FIX: {@code domain="--"} is the evaluated dataset's own family, so its reader's columns
     * are the evaluated dataset's reads ({@code --} resolved there), never a dataset named "--"; a
     * reader nested in it reads ITS dataset only ({@code COREJ-SEND-7096} shape).
     */
    @Test
    void anOwnFamilyReaderReadsTheEvaluatedDatasetAndANestedReaderItsOwn()
    {
        Rule r = ae(
                """
                        Bindings:
                        - name: "$late"
                          expression: "max(--SEQ, domain=\\"--\\", filter=(date(--DTC) > date(min_date(RFSTDTC,\\
                            \\ domain=\\"DM\\", group=[USUBJID]))), group=[USUBJID])"
                        """,
                "$late > 0 and not empty(AETERM)", "");
        RuleReadSurface s = RuleReadSurface.of(r, null, "AE", "AE");
        assertTrue(s.primary().sourcesOf("AEDTC", null).contains(Source.FOREIGN),
                s.primary().toString());
        assertTrue(s.primary().sourcesOf("AESEQ", null).contains(Source.FOREIGN),
                s.primary().toString());
        assertFalse(s.primary().reads("RFSTDTC"), s.primary().toString());
        assertEquals(Set.of(Source.FOREIGN), s.other("DM").sourcesOf("RFSTDTC", null));
        assertFalse(s.other("--").reads("RFSTDTC"),
                "the outer reader never collects the inner one's");
    }


    /**
     * CEN-FIX: a {@code --} in a {@code domain=} literal resolves at the dataset (SUPP-- on AE).
     */
    @Test
    void aSuppFamilyReaderReadsTheEvaluatedDatasetsSupplement()
    {
        Rule r = ae("""
                Bindings:
                - name: "$q"
                  expression: "record_count(domain=\\"SUPP--\\", filter=(QORIG == \\"X\\"))"
                """, "$q > 0 and not empty(AETERM)", "");
        RuleReadSurface s = RuleReadSurface.of(r, null, "AE", "AE");
        assertEquals(Set.of(Source.FOREIGN), s.other("SUPPAE").sourcesOf("QORIG", null));
        assertFalse(s.primary().reads("QORIG"));
    }


    /** FOLD-CENFIX L1: {@code SUPP--} on APMH is SQAPMH, as the engine resolves it. */
    @Test
    void aSuppFamilyReaderOnAnApDatasetReadsItsSqap()
    {
        Rule r = rule("COREJ-SDTM-9102", "SDTMIG", "3.4", "APMH", """
                Bindings:
                - name: "$q"
                  expression: "record_count(domain=\\"SUPP--\\", filter=(QORIG == \\"X\\"))"
                """, "$q > 0 and not empty(MHTERM)", "");
        RuleReadSurface s = RuleReadSurface.of(r, null, "APMH", "APMH");
        assertEquals(Set.of(Source.FOREIGN), s.other("SQAPMH").sourcesOf("QORIG", null));
    }


    /** A walk over the dataset's own columns reads every name (a schema pattern). */
    @Test
    void aSchemaWalkReadsEveryName()
    {
        View v = primary(ae("""
                Bindings:
                - name: "$present"
                  expression: "upper(get_column_order_from_dataset())"
                """, "\"AEREL\" in $present", ""));
        assertTrue(v.readsEveryName());
        assertEquals(Set.of(Source.SCHEMA), v.sourcesOf("ANYTHING", "Exp"));
    }


    /** A library column list reads the names of its cores only. */
    @Test
    void aLibraryColumnListReadsItsCoresOnly()
    {
        View v = primary(ae("""
                Bindings:
                - name: "$req"
                  expression: "upper(get_column_order_from_library(core=[\\"Req\\"]))"
                """, "count($req) > 0", ""));
        assertEquals(Set.of(Source.METADATA_LIST), v.sourcesOf("AEDECOD", "Req"));
        assertFalse(v.reads("AESTDTC", "Exp"));
        assertTrue(v.reads("AESTDTC", null), "an unknown core: the list may hold it");
    }


    /** A wildcard capture is a pattern: every name it matches is read, others are not. */
    @Test
    void aWildcardCaptureIsAPattern()
    {
        Rule r = rule("COREJ-ADAM-9101", "ADaMIG", "1.3", "ADSL", "",
                "not empty(TRTxxP) and TRTxxP != \"PLACEBO\"", "");
        View v = RuleReadSurface.of(r, null, "ADSL", "ADSL").primary();
        assertTrue(v.sourcesOf("TRT01P", null).contains(Source.WILDCARD), v.toString());
        assertTrue(v.reads("TRT12P"));
        assertFalse(v.reads("TRT01A"));
        assertFalse(v.reads("TRTP"));
    }


    /** A SUPP dataset of a run is read by the SUPP merge on its pivot columns only. */
    @Test
    void aSuppDatasetIsReadByTheMerge()
    {
        RuleReadSurface s = RuleReadSurface.of(ae("", "not empty(AETERM)", ""), null, "AE", "AE");
        View supp = s.other("SUPPAE");
        assertEquals(Set.of(Source.SUPP_MERGE), supp.sourcesOf("QNAM", null));
        assertFalse(supp.reads("QORIG"));
        assertFalse(s.other("DM").reads("QNAM"));
    }


    /**
     * A foreign reader's {@code group=} key is read on the grouped dataset — a plain member by its
     * name, a sided member by its right side (MFX-P2: a padded {@code SV.USUBJID} turned a
     * degenerate-key ERROR into a run).
     */
    @Test
    void aForeignGroupKeyIsReadOnTheGroupedDataset()
    {
        RuleReadSurface s = RuleReadSurface.of(
                ae("", "not (VISITNUM in distinct(VISITNUM, domain=\"SV\","
                        + " group=[USUBJID, {left: AESPID, right: SVSPID}]))", ""),
                null, "AE", "AE");
        assertEquals(Set.of(Source.GROUP_KEY), s.other("SV").sourcesOf("USUBJID", null));
        assertEquals(Set.of(Source.GROUP_KEY), s.other("SV").sourcesOf("SVSPID", null));
        assertTrue(s.other("SV").sourcesOf("VISITNUM", null).contains(Source.FOREIGN));
        assertFalse(s.other("SV").reads("AESPID"));
        assertFalse(s.other("DM").reads("USUBJID"));
    }


    /**
     * {@code find_vars}: a literal pattern reads every name it matches, a qualified one on its
     * dataset (MFX-P2: COREJ-ADAM-0402 / 0601 moved when a padded {@code CMTRT} / {@code DOSEU}
     * matched).
     */
    @Test
    void findVarsReadsTheNamesItsEntryMatches()
    {
        View v = primary(ae("", "count(find_vars(\"/^[A-Z]{2}(SEQ|TERM|TRT)$/\")) == 0"
                + " and count(find_vars(\"DOSEU*\")) == 0 and count(find_vars(\"DM.ARM*\")) > 0",
                ""));
        assertTrue(v.reads("CMTRT"), v.toString());
        assertTrue(v.sourcesOf("DOSEU", null).contains(Source.PRESENCE), v.toString());
        assertFalse(v.reads("CMDOSE"));
        assertFalse(v.reads("ARMCD"));
        RuleReadSurface s = RuleReadSurface.of(ae("", "count(find_vars(\"DM.ARM*\")) > 0", ""),
                null, "AE", "AE");
        assertTrue(s.other("DM").reads("ARMCD"));
    }


    /**
     * A computed {@code find_vars} argument resolves through its binding (RV-MFXP2 M1): the
     * binding's literal parts in order, a computed part any text, a leading {@code ADSL.} the
     * dataset it reads — never every column of the evaluated one.
     */
    @Test
    void aComputedFindVarsArgumentResolvesThroughItsBinding()
    {
        Rule r = rule("COREJ-ADAM-9102", "ADaMIG", "1.3", "ADEFF", """
                Bindings:
                - name: "$p_s"
                  expression: "concat(\\"ADSL.PxxS\\", printf(\\"%d\\", ASPER))"
                """, "not empty(ASPER) and count(find_vars($p_s)) == 0", "");
        RuleReadSurface s = RuleReadSurface.of(r, null, "ADEFF", "ADEFF");
        assertFalse(s.primary().reads("PARAM"), s.primary().toString());
        assertFalse(s.primary().readsEveryName());
        assertTrue(s.primary().reads("ASPER"));
        assertTrue(s.other("ADSL").sourcesOf("P01S1", null).contains(Source.PRESENCE),
                s.other("ADSL").toString());
        assertFalse(s.other("ADSL").reads("TRT01P"));
    }


    /**
     * The scope detector (CL-A L4, RV-MFXP2 L1): on an undeclared-subclass OCCDS dataset of a rule
     * scoped to subclass ADVERSE EVENT, adding AETERM (with the other candidates, together) moves
     * the scope verdict, so AETERM is read; AESER alone does not; a surface without its table, or a
     * rule without such a scope, reads none.
     */
    @Test
    void theScopeDetectorReadsWhatMovesTheScopeVerdict()
    {
        String text = """
                #!RuleTest
                #test COREJ-ADAM-9103 expect=skipped domain=ADAE
                #library-ref standard=adamig version=1-3
                dataset ADAE structure=OCCDS
                col STUDYID type=Char
                col USUBJID type=Char
                col AESEQ type=Num
                col AEBODSYS type=Char
                ---
                ABC | ABC-001 | 1 | Nervous system disorders
                ---
                """;
        var table = net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt.parse(text, "x.cdt", null)
                .primaryTable();
        Rule scoped = rule("COREJ-ADAM-9103", "ADaMIG", "1.3", "ADAE", """
                Scope:
                  Subclasses:
                    Include:
                    - "ADVERSE EVENT"
                """.replace("Scope:\n", ""), "not empty(AESEQ)", "");
        assertEquals(Set.of("AETERM"), RuleReadSurface.of(scoped, table, "ADAE", "ADAE")
                .scopeDetectorReads(List.of("AETERM", "AESER")));
        assertEquals(Set.of(), RuleReadSurface.of(scoped, table, "ADAE", "ADAE")
                .scopeDetectorReads(List.of("AESER")));
        assertEquals(Set.of(), RuleReadSurface.of(scoped, null, "ADAE", "ADAE")
                .scopeDetectorReads(List.of("AETERM")));
        Rule plain = rule("COREJ-ADAM-9104", "ADaMIG", "1.3", "ADAE", "", "not empty(AESEQ)", "");
        assertEquals(Set.of(), RuleReadSurface.of(plain, table, "ADAE", "ADAE")
                .scopeDetectorReads(List.of("AETERM")));
    }


    private static RuleReadSurface boundFindVars(String aBinding)
    {
        Rule r = rule("COREJ-SDTM-9105", "SDTMIG", "3.4", "AE",
                "Bindings:\n- name: \"$e\"\n  expression: \"" + aBinding + "\"\n",
                "count(find_vars($e)) == 0", "");
        return RuleReadSurface.of(r, null, "AE", "AE");
    }


    /**
     * A bound literal goes through the same entry parse as a literal argument (CL-MFXP2): a glob, a
     * regex, a {@code --} name, a {@code ${…}} name, a qualified {@code DS.VAR} on DS; a computed
     * dataset part reads the variable on every other dataset; no literal part reads every name.
     */
    @Test
    void aBoundFindVarsLiteralIsParsedLikeAnEntry()
    {
        View glob = boundFindVars("\\\"*FL\\\"").primary();
        assertTrue(glob.reads("SAFFL"), glob.toString());
        assertFalse(glob.reads("AESEQ"));
        View regex = boundFindVars("\\\"/^AE.*TERM$/\\\"").primary();
        assertTrue(regex.reads("AETERM"), regex.toString());
        assertFalse(regex.reads("CMTERM"));
        View dashes = boundFindVars("\\\"--DECOD\\\"").primary();
        assertTrue(dashes.reads("AEDECOD"), dashes.toString());
        assertFalse(dashes.reads("AETERM"));
        View dollar = boundFindVars("\\\"AE${n}FL\\\"").primary();
        assertTrue(dollar.reads("AE1FL"), dollar.toString());
        assertFalse(dollar.reads("AESEQ"));
        RuleReadSurface qualified = boundFindVars("\\\"DM.ARMCD\\\"");
        assertTrue(qualified.other("DM").reads("ARMCD"), qualified.other("DM").toString());
        assertFalse(qualified.primary().reads("ARMCD"));
        RuleReadSurface computedDataset = boundFindVars("concat(DOMVAR, \\\".ARMCD\\\")");
        assertTrue(computedDataset.other("DM").reads("ARMCD"),
                computedDataset.other("DM").toString());
        assertFalse(computedDataset.other("DM").reads("ARM"));
        RuleReadSurface none = boundFindVars("upper(AETERM)");
        assertTrue(none.primary().readsEveryName(), none.primary().toString());
        assertTrue(none.other("DM").readsEveryName(), none.other("DM").toString());
    }


    /**
     * The detector's fallback: when no single candidate restores the scope verdict (either of two
     * names detects ADVERSE EVENT), every candidate is read.
     */
    @Test
    void theScopeDetectorReadsEveryCandidateWhenNoSingleOneRestoresTheVerdict()
    {
        String text = """
                #!RuleTest
                #test COREJ-ADAM-9106 expect=skipped domain=ADAE
                #library-ref standard=adamig version=1-3
                dataset ADAE structure=OCCDS
                col STUDYID type=Char
                col USUBJID type=Char
                col AESEQ type=Num
                ---
                ABC | ABC-001 | 1
                ---
                """;
        var table = net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt.parse(text, "x.cdt", null)
                .primaryTable();
        Rule scoped = rule("COREJ-ADAM-9106", "ADaMIG", "1.3", "ADAE", """
                  Subclasses:
                    Include:
                    - "ADVERSE EVENT"
                """, "not empty(AESEQ)", "");
        assertEquals(Set.of("AETERM", "AEDECOD", "AESER"),
                RuleReadSurface.of(scoped, table, "ADAE", "ADAE")
                        .scopeDetectorReads(List.of("AETERM", "AEDECOD", "AESER")));
    }
}
