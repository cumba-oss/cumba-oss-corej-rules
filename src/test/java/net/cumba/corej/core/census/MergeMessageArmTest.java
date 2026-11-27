package net.cumba.corej.core.census;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import net.cumba.corej.core.census.ReachClassifier.Library;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The message arm's classification and the token census's pieces (rule round 2026-11-CG, lane X1;
 * CL-A3 MED-1 / LOW-1).
 */
class MergeMessageArmTest
{

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * MED-1: a survivor that prints a token MORE OFTEN than every member printed it introduced it.
     * COREJ-CDASH-2202's survivor printed {@code --OBJ} twice where each member printed it once
     * (the merge's neutral text of {@code FAOBJ} / {@code SROBJ}); the arm read the token TYPE,
     * found it among the members' and called both occurrences pre-existing.
     */
    @Test
    void aTokenPrintedMoreOftenThanByAnyMemberIsIntroduced()
    {
        assertEquals(Map.of("--OBJ", 1), MergeMessageArm.introduced(Map.of("--OBJ", 2),
                List.of(Map.of("--OBJ", 1), Map.of("--OBJ", 1))));
        assertEquals(Map.of(), MergeMessageArm.introduced(Map.of("--OBJ", 2),
                List.of(Map.of("--OBJ", 1), Map.of("--OBJ", 2))));
    }


    /** A token no member printed counts from zero; with no member text every token is new. */
    @Test
    void aTokenNoMemberPrintedCountsFromZero()
    {
        assertEquals(Map.of("--TRT", 1), MergeMessageArm.introduced(Map.of("--SEQ", 1, "--TRT", 1),
                List.of(Map.of("--SEQ", 1))));
        assertEquals(Map.of("--SEQ", 3), MergeMessageArm.introduced(Map.of("--SEQ", 3), List.of()));
    }


    /**
     * The census counts occurrences of MessageTokens' token shape outside double-quoted spans; a
     * dataset-name pattern ({@code SUPP--}, {@code AP--}) and a {@code ---X} are no tokens.
     */
    @Test
    void theCensusCountsUnquotedTokens()
    {
        SortedMap<String, Integer> t = MessageTokenCensus.tokens(
                "--STDTC is after --ENDTC; \"--STDTC\" names the placeholder; --STDTC again; a SUPP-- "
                        + "or AP-- dataset; ---X; LBSTDTC.");
        assertEquals(Map.of("--STDTC", 2, "--ENDTC", 1), t);
    }


    /**
     * RV-R-3 LOW-8: an unterminated quote does not hide the tail — the engine's MessageTokens
     * toggles at every quote, so it leaves every token after the last one unsubstituted and the
     * reader sees it; a token inside a CLOSED quoted span stays uncounted (deliberate literal
     * text).
     */
    @Test
    void anUnterminatedQuoteDoesNotHideTheTail()
    {
        assertEquals(Map.of("--STDTC", 1, "--ENDTC", 2), MessageTokenCensus.tokens(
                "--STDTC names \"--DTC\" here; then \"--ENDTC is open," + " and --ENDTC again"));
        assertEquals(Map.of("--ENDTC", 1), MessageTokenCensus.tokens("\"--ENDTC"));
        assertEquals(Map.of(), MessageTokenCensus.tokens("\"--ENDTC\""));
    }


    /**
     * LOW-1: a scope that INCLUDES a dataset-name pattern reaches the pattern's stand-in, so a
     * {@code SUPP--} rule is rendered; a scope without the pattern gains nothing, and an ADaM
     * package keeps its synthetic structures.
     */
    @Test
    void aDatasetNamePatternGetsItsStandIn() throws IOException
    {
        JsonNode supp = JSON.readTree("{\"Domains\": {\"Include\": [\"SUPP--\", \"SQAP--\"]}}");
        JsonNode ap = JSON
                .readTree("{\"Domains\": {\"Include\": [\"AP--\"], \"Exclude\": [\"SUPP--\"]}}");
        SortedMap<String, String> u = MessageTokenCensus.universe("SDTMIG 3.4", p -> LIB,
                List.of(supp));
        assertTrue(u.containsKey("SUPPAE") && u.containsKey("SQAPMH") && u.containsKey("AE"),
                u.toString());
        assertFalse(u.containsKey("APMH"), u.toString());
        SortedMap<String, String> v = MessageTokenCensus.universe("SDTMIG 3.4", p -> LIB,
                List.of(ap));
        assertTrue(v.containsKey("APMH"), v.toString());
        assertFalse(v.containsKey("SUPPAE"), "an Exclude pattern reaches nothing: " + v);
        assertEquals("MODEL", MessageTokenCensus.kindOf("SDTMIG 3.4", "SUPPAE"));
        assertEquals("MODEL", MessageTokenCensus.kindOf("SDTMIG 3.4", "RELREC"));
        assertEquals("DOMAIN", MessageTokenCensus.kindOf("SDTMIG 3.4", "APMH"));
        assertEquals("SPONSOR", MessageTokenCensus.kindOf("SDTMIG 3.4", "XF"));
        assertEquals("ADAM", MessageTokenCensus.kindOf("ADaMIG 1.3", "ADXBDS"));
    }


    /**
     * The census reads Requirements as the bind-time gate does: a {@code :type} suffix dropped,
     * {@code --} resolved with the engine's variable prefix (the dataset's code; none on a SUPP
     * dataset), an {@code Any} group met by one name.
     */
    @Test
    void theCensusReadsRequirementsAsTheGateDoes() throws IOException
    {
        JsonNode typed = JSON
                .readTree("{\"Requirements\": {\"Variables\": {\"All\": [\"--STDY:N\"]}}}");
        JsonNode any = JSON.readTree(
                "{\"Requirements\": {\"Variables\": {\"Any\": [\"--STRF\", \"--ENRF\"]}}}");
        JsonNode supp = JSON
                .readTree("{\"Requirements\": {\"Variables\": {\"All\": [\"--QNAM\"]}}}");
        assertEquals("Y", MessageTokenCensus.requirements(typed, LIB, "AE"));
        assertEquals("Y", MessageTokenCensus.requirements(any, LIB, "AE"));
        assertEquals("N", MessageTokenCensus.requirements(typed, LIB, "RELREC"));
        assertEquals("Y", MessageTokenCensus.requirements(supp, LIB, "SUPPAE"));
        assertEquals("?", MessageTokenCensus.requirements(typed, LIB, "XX"));
    }


    /**
     * The variable-set overload ({@code PLAN-corej-absent-column-message-instrument} section 2 (d),
     * {@code PLAN-corej-route-coverage} RC-C15) is the gate the library form delegates to: the same
     * answer on the store's variables, and {@code N} once a removed name empties an {@code Any}
     * group or was an {@code All} entry; a qualified entry stays met.
     */
    @Test
    void theVariableSetOverloadIsTheOneGate() throws IOException
    {
        JsonNode any = JSON.readTree(
                "{\"Requirements\": {\"Variables\": {\"Any\": [\"--STRF\", \"--ENRF\"]}}}");
        JsonNode all = JSON.readTree(
                "{\"Requirements\": {\"Variables\": {\"All\": [\"--TERM\", \"DM.RFSTDTC\"]}}}");
        assertEquals(MessageTokenCensus.requirements(any, LIB, "AE"),
                MessageTokenCensus.requirements(any, LIB.variables("AE"), "AE"));
        assertEquals("Y", MessageTokenCensus.requirements(any, Set.of("AEENRF"), "AE"));
        assertEquals("N", MessageTokenCensus.requirements(any, Set.of("AETERM"), "AE"));
        assertEquals("Y", MessageTokenCensus.requirements(all, Set.of("AETERM"), "AE"));
        assertEquals("N", MessageTokenCensus.requirements(all, Set.of(), "AE"));
        assertEquals("Y", MessageTokenCensus.requirements(JSON.readTree("{\"Requirements\": {}}"),
                Set.of(), "AE"));
    }


    /**
     * RV-X1 MED-1: a QUALIFIED entry ({@code DM.RFSTDTC}) is decided by the gate against the
     * foreign dataset of the study, never against the dataset in hand, so the census counts it as
     * met and a rule is withheld only by a name of the dataset itself. Before, the entry was looked
     * up among the dataset's own variables and answered {@code N} everywhere — 14 REQ rows of the
     * register were never re-checked (the reviewer's scenario: COREJ-SDTM-0162 with
     * {@code All: [USUBJID, DM.RFSTDTC]} runs on SUPPQUAL, the census still said {@code N}).
     */
    @Test
    void aQualifiedEntryIsDecidedOffTheDataset() throws IOException
    {
        JsonNode local = JSON.readTree(
                "{\"Requirements\": {\"Variables\": {\"All\": [\"--DY\", \"DM.RFSTDTC\"]}}}");
        JsonNode foreignOnly = JSON.readTree(
                "{\"Requirements\": {\"Variables\": {\"All\": [\"USUBJID\", \"DM.RFSTDTC\"]}}}");
        JsonNode typedForeign = JSON.readTree(
                "{\"Requirements\": {\"Variables\": {\"Any\": [\"--STRF\", \"DM.RFSTDTC:C\"]}}}");
        assertEquals("N", MessageTokenCensus.requirements(local, LIB, "RELREC"));
        assertEquals("Y", MessageTokenCensus.requirements(foreignOnly, LIB, "SUPPQUAL"));
        assertEquals("Y", MessageTokenCensus.requirements(typedForeign, LIB, "RELREC"));
    }


    /**
     * The arm follows a chained survivor to the id the after corpus authors (W1: 7220 → 0469 →
     * 0379), stops at a survivor that is authored, and does not loop on a cycle.
     */
    @Test
    void aChainedSurvivorIsFollowedToTheAuthoredId() throws IOException
    {
        JsonNode rule = JSON.readTree("{}");
        Map<String, String> map = Map.of("COREJ-SDTM-7220", "COREJ-SDTM-0469", "COREJ-SDTM-0469",
                "COREJ-SDTM-0379", "COREJ-SDTM-9001", "COREJ-SDTM-9002", "COREJ-SDTM-9002",
                "COREJ-SDTM-9001");
        Map<String, JsonNode> after = Map.of("COREJ-SDTM-0379", rule);
        assertEquals("COREJ-SDTM-0379",
                MergeMessageArm.finalSurvivor("COREJ-SDTM-0469", map, after));
        assertEquals("COREJ-SDTM-0379",
                MergeMessageArm.finalSurvivor("COREJ-SDTM-0379", map, after));
        assertEquals("COREJ-SDTM-0123",
                MergeMessageArm.finalSurvivor("COREJ-SDTM-0123", map, after));
        assertTrue(Set.of("COREJ-SDTM-9001", "COREJ-SDTM-9002")
                .contains(MergeMessageArm.finalSurvivor("COREJ-SDTM-9001", map, after)));
    }

    /** A store library defining AE only. */
    private static final Library LIB = new Library()
    {

        @Override
        public boolean known()
        {
            return true;
        }


        @Override
        public boolean defines(String aDomain)
        {
            return Set.of("AE", "RELREC", "SUPPAE", "SUPPQUAL", "DM").contains(aDomain);
        }


        @Override
        public Set<String> variables(String aDomain)
        {
            return switch (aDomain)
            {
            case "AE" -> Set.of("AESTDY", "AEENRF");
            case "RELREC" -> Set.of("STUDYID", "RDOMAIN", "USUBJID", "IDVAR", "IDVARVAL", "RELTYPE",
                    "RELID");
            case "SUPPAE", "SUPPQUAL" -> Set.of("STUDYID", "RDOMAIN", "USUBJID", "IDVAR",
                    "IDVARVAL", "QNAM", "QLABEL", "QVAL", "QORIG", "QEVAL");
            case "DM" -> Set.of("STUDYID", "USUBJID", "RFSTDTC");
            default -> Set.of();
            };
        }


        @Override
        public @Nullable String classOf(String aDomain)
        {
            return "AE".equals(aDomain) ? "Events" : null;
        }


        @Override
        public Set<String> classVariables(String aClass)
        {
            return Set.of();
        }


        @Override
        public Set<String> domains()
        {
            return Set.of("AE");
        }
        // RELREC / SUPPAE are defined (variables served) but kept out of domains(): the universe
        // test above reads AE alone
    };
}
