package net.cumba.corej.core.census;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.authoring.AuthoredRuleAssembler.StandardVersion;
import net.cumba.corej.core.census.AbsentNameMessageCensus.Arm;
import net.cumba.corej.core.census.AbsentNameMessageCensus.Counter;
import net.cumba.corej.core.census.AbsentNameMessageCensus.Klass;
import net.cumba.corej.core.census.AbsentNameMessageCensus.Row;
import net.cumba.corej.core.census.ReachClassifier.Library;
import net.cumba.corej.core.model.Rule;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The absent-name message census on synthetic rules
 * ({@code PLAN-corej-absent-column-message-instrument} section 2 (f)): the classes, the gate, the
 * root-per-field map and the library-gate stand-in, each on the smallest rule that shows it.
 */
class AbsentNameMessageCensusTest
{

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private static final String PKG = "SDTMIG 3.4";

    /** Dataset → variable → core: a store with TI, VS, PR, AE, LB as the cases need them. */
    private static final Map<String, Map<String, String>> STORE = Map.of("TI",
            Map.of("STUDYID", "Req", "DOMAIN", "Req", "IETESTCD", "Req", "IECAT", "Req", "IESCAT",
                    "Perm"),
            "VS", Map.of("USUBJID", "Req", "DOMAIN", "Req", "VSTESTCD", "Req"), "PR",
            Map.of("USUBJID", "Req", "DOMAIN", "Req", "PRTRT", "Req"), "AE",
            Map.of("USUBJID", "Req", "DOMAIN", "Req", "AEOCCUR", "Perm", "AESCAT", "Perm",
                    "AEENINT", "Perm", "AETERM", "Req"),
            "LB", Map.of("USUBJID", "Req", "DOMAIN", "Req", "LBORRES", "Exp", "LBSCAT", "Perm"));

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
            return STORE.containsKey(aDomain);
        }


        @Override
        public Set<String> variables(String aDomain)
        {
            return new TreeSet<>(STORE.get(aDomain).keySet());
        }


        @Override
        public @Nullable String classOf(String aDomain)
        {
            return null;
        }


        @Override
        public Set<String> classVariables(String aClass)
        {
            return Set.of();
        }


        @Override
        public @Nullable String core(String aDomain, String aVariable)
        {
            Map<String, String> v = STORE.get(aDomain);
            return v == null ? null : v.get(aVariable);
        }
    };

    /** A synthetic COREJ rule: the given Requirements / Check / Outcome YAML blocks. */
    private static JsonNode tree(String aRequirements, String aCheck, String aOutcome)
        throws IOException
    {
        return YAML.readTree("""
                Core:
                  Id: "COREJ-SDTM-9999"
                  Status: "Published"
                  Version: "1"
                Description: "synthetic"
                Severity: "Warning"
                Executability: "Fully Executable"
                Scope:
                  Domains:
                    Include:
                    - "ALL"
                """ + aRequirements + aCheck + aOutcome + """
                Standards:
                - Organization: "COREJ"
                  Standards:
                  - Name: "SDTMIG"
                    Version: "3.4"
                    References:
                    - Origin: "COREJ Conformance Rules"
                      Rule_Identifier:
                        Id: "COREJ-SDTM-9999"
                        Version: "1"
                      Version: "1.0"
                """);
    }


    private static String check(String aExpression)
    {
        return "Check:\n  expression: >-\n    " + aExpression + "\n";
    }


    private static String message(String aMessage)
    {
        return "Outcome:\n  Message: \"" + aMessage + "\"\n";
    }


    /** The census rows of the rule on one dataset, with the running counts. */
    private static List<Row> rows(JsonNode aTree, String aDataset, Counter aCount)
    {
        StandardVersion sv = AuthoredRuleAssembler.standardsOf(aTree).getFirst();
        Rule rule = MergeEquivalenceArm.load(aTree, sv, "COREJ-SDTM-9999");
        return AbsentNameMessageCensus.pair("COREJ-SDTM-9999", PKG, aTree, rule, aDataset, LIB,
                aCount);
    }


    /** field|name → class (arm appended) of the rule's rows on a dataset. */
    private static Map<String, String> classes(JsonNode aTree, String aDataset)
    {
        Map<String, String> out = new TreeMap<>();
        rows(aTree, aDataset, new Counter())
                .forEach(r -> out.put(r.field() + "|" + r.name(), r.klass() + "/" + r.arm()));
        return out;
    }


    /**
     * The 1510 shape on a TI-shaped dataset: the rule fires through its IESCAT branch, and the
     * message prints TISCAT, which TI does not define — a HIT (arm S, OTHER_BRANCH).
     */
    @Test
    void the1510ShapeOnTiIsAHit() throws IOException
    {
        JsonNode t = tree("""
                Requirements:
                  Variables:
                    Any:
                    - "--SCAT"
                    - "IESCAT"
                """,
                check("(not empty(--SCAT) or not empty(IESCAT)) and (upper(--SCAT) =="
                        + " upper(DOMAIN) or upper(IESCAT) == upper(DOMAIN))"),
                message("--SCAT merely restates the domain."));
        assertEquals(Map.of("Message|TISCAT", "OTHER_BRANCH/S"), classes(t, "TI"));
        assertFalse(rows(t, "TI", new Counter()).getFirst().undecided(),
                "every leaf decided or row-level: no UNDECIDED-LEAF");
    }


    /**
     * RV-MAC H1: the 0603 shape — an N-leaf that also reads present columns stays UNKNOWN on C_abs
     * and is NOT replaced, so the rule can fire on VS without VSREPNUM: a HIT, never
     * THROUGH_ABSENCE.
     */
    @Test
    void the0603ShapeIsAHitNotThroughAbsence() throws IOException
    {
        JsonNode t = tree("", check("not is_unique_set([USUBJID, --TESTCD, --REPNUM])"),
                message("The key USUBJID, --TESTCD, --REPNUM is not unique."));
        assertEquals(Map.of("Message|VSREPNUM", "OTHER_BRANCH/S"), classes(t, "VS"));
    }


    /** The 0014 shape on PR without PRSTAT: V1 FALSE — SILENT, no defect. */
    @Test
    void the0014ShapeIsSilent() throws IOException
    {
        JsonNode t = tree("", check("not empty(--STAT) and --STAT != \"NOT DONE\""),
                message("--STAT is populated but not NOT DONE."));
        assertEquals(Map.of("Message|PRSTAT", "SILENT/S"), classes(t, "PR"));
    }


    /**
     * An absence reporter: the rule fires only because N is absent (its presence predicate is
     * decided by the absence and replaced) — THROUGH_ABSENCE.
     */
    @Test
    void anAbsenceReporterIsThroughAbsence() throws IOException
    {
        JsonNode t = tree("", check("var_exists(\"--OCCUR\") and not var_exists(\"--PRESP\")"),
                message("--OCCUR is present but --PRESP is not."));
        assertEquals(Map.of("Message|AEPRESP", "THROUGH_ABSENCE/S", "Message|AEOCCUR", "SILENT/B"),
                classes(t, "AE"));
    }


    /**
     * The root per field: a level-keyed Check whose INFO level has its own message and fires
     * through the other branch is a HIT on {@code Check.INFO}; its WARNING level falls back to
     * {@code Message}, which is folded with the WARNING root only (where N's absence silences it).
     */
    @Test
    void aLevelMessageIsFoldedWithItsOwnLevel() throws IOException
    {
        JsonNode t = tree("", """
                Check:
                  WARNING:
                    expression: >-
                      not empty(--STAT) and --STAT != "NOT DONE"
                  INFO:
                    expression: >-
                      not empty(--STAT) or not empty(PRTRT)
                    Message: "--STAT or the treatment is populated."
                """, message("--STAT is populated but not NOT DONE."));
        assertEquals(Map.of("Check.INFO|PRSTAT", "OTHER_BRANCH/S", "Message|PRSTAT", "SILENT/S"),
                classes(t, "PR"));
    }


    /**
     * An {@code Any}-group rule whose message names every member: the absent member is a HIT where
     * another member lets the rule run; the present member's absence would leave the group empty,
     * so the gate withholds the rule there (M1) — no candidate, counted as gated.
     */
    @Test
    void anAnyGroupMemberIsGatedOnlyWhenTheGroupEmpties() throws IOException
    {
        JsonNode t = tree("""
                Requirements:
                  Variables:
                    Any:
                    - "--STINT"
                    - "--ENINT"
                """, check("not empty(--STINT) or not empty(--ENINT)"),
                message("--STINT or --ENINT is populated."));
        Counter c = new Counter();
        Map<String, String> got = new TreeMap<>();
        rows(t, "AE", c)
                .forEach(r -> got.put(r.field() + "|" + r.name(), r.klass() + "/" + r.arm()));
        assertEquals(Map.of("Message|AESTINT", "OTHER_BRANCH/S"), got);
        assertEquals(1, c.gated, "AEENINT (Permissible) is withheld by the Any gate without it");
    }


    /** RV-MAC M1: a rule whose {@code All} names N never runs without N — no candidate. */
    @Test
    void aRuleWhoseAllNamesTheNameIsNoCandidate() throws IOException
    {
        JsonNode t = tree("""
                Requirements:
                  Variables:
                    All:
                    - "--STAT"
                """, check("not empty(--STAT) or not empty(PRTRT)"),
                message("--STAT or the treatment is populated."));
        Counter c = new Counter();
        assertEquals(List.of(), rows(t, "PR", c));
        assertEquals(1, c.gated);
    }


    /**
     * CL-TS LOW-2: {@code Message_Folded} renders only where V1 is TRUE and the absent-blind fold
     * is not — with V1 UNKNOWN it is not checked (NOT_SERVED) and {@code Message} is; where an
     * absent column decided the TRUE, {@code Message_Folded} is checked and {@code Message} is not.
     */
    @Test
    void messageFoldedIsCheckedOnlyWhereAnAbsentColumnDecided() throws IOException
    {
        String folded = "Outcome:\n  Message: \"--STAT is wrong.\"\n"
                + "  Message_Folded: \"--STAT is absent or wrong.\"\n";
        JsonNode unknown = tree("", check("not empty(--STAT) or not empty(PRTRT)"), folded);
        assertEquals(
                Map.of("Message|PRSTAT", "OTHER_BRANCH/S", "Message_Folded|PRSTAT", "NOT_SERVED/S"),
                classes(unknown, "PR"));
        JsonNode decided = tree("", check("--STAT != \"NOT DONE\""), folded);
        assertEquals(Map.of("Message|PRSTAT", "NOT_SERVED/S", "Message_Folded|PRSTAT",
                "THROUGH_ABSENCE/S"), classes(decided, "PR"));
    }


    /**
     * The collapse path of {@code Message_Folded}: V1 UNKNOWN, but every polarity-live
     * {@code empty}-family leaf's column is absent, so the runner collapses the row findings into
     * one under {@code Message_Folded} (the 0006 shape {@code not empty(--SCAT) and empty(--CAT)}
     * on a dataset without --CAT) — {@code Message_Folded} is checked and {@code Message} is not.
     */
    @Test
    void theCollapseRendersMessageFolded() throws IOException
    {
        String folded = "Outcome:\n  Message: \"--SCAT without --CAT.\"\n"
                + "  Message_Folded: \"--CAT absent or empty, --SCAT populated.\"\n";
        JsonNode t = tree("", check("not empty(--SCAT) and empty(--CAT)"), folded);
        assertEquals(
                Map.of("Message|AECAT", "NOT_SERVED/S", "Message_Folded|AECAT", "THROUGH_ABSENCE/S",
                        "Message_Folded|AESCAT", "NOT_SERVED/B", "Message|AESCAT", "SILENT/B"),
                classes(t, "AE"),
                "a silent pair renders nothing: SILENT is counted" + " under Message");
    }


    /**
     * CL-TS MED-2: a branch gated on {@code define_available()} is folded with the undecidable
     * stand-in, so the rule can fire there — a HIT, not SILENT (without the stand-in the
     * provider-less census context folds the gate FALSE).
     */
    @Test
    void aLibraryGatedBranchIsAHitNotSilent() throws IOException
    {
        JsonNode t = tree("",
                check("not empty(--SCAT) and upper(--SCAT) == \"A\" or define_available()"
                        + " and not empty(IESCAT)"),
                message("--SCAT is A."));
        assertEquals(Map.of("Message|TISCAT", "OTHER_BRANCH/S"), classes(t, "TI"));
        assertTrue(rows(t, "TI", new Counter()).getFirst().undecided(),
                "the stand-in served: UNDECIDED-LEAF may list it");
        JsonNode fact = tree("",
                check("not empty(--SCAT) and upper(--SCAT) == \"A\" or not"
                        + " empty(ds_label(\"LIBRARY\")) and not empty(IESCAT)"),
                message("--SCAT is A."));
        Row r = rows(fact, "TI", new Counter()).getFirst();
        assertEquals(Klass.OTHER_BRANCH, r.klass());
        assertTrue(r.undecided(), "a provider-backed fact the census cannot serve stays open");
    }


    /**
     * A domain gate is decided by the dataset's own code: the census table's DOMAIN carries it, so
     * {@code ds_domain() != "TI"} kills its branch on TI and the rule is SILENT there (with a
     * placeholder DOMAIN the gate folded TRUE and the pair read as a HIT).
     */
    @Test
    void aDomainGateIsDecidedByTheDatasetsOwnCode() throws IOException
    {
        JsonNode t = tree("",
                check("ds_domain() != \"TI\" and not empty(IESCAT) or not" + " empty(--SCAT)"),
                message("--SCAT or IESCAT is populated."));
        assertEquals(Map.of("Message|TISCAT", "SILENT/S"), classes(t, "TI"));
    }


    /**
     * CL-TS LOW-2, the other side: an opted-in rule whose V1 is TRUE with the absent-blind fold
     * TRUE too (a presence fact decided it, not an absent column) renders {@code Message}, so
     * {@code Message} is checked and {@code Message_Folded} is not.
     */
    @Test
    void aTrueNotDecidedByAbsenceChecksMessage() throws IOException
    {
        String folded = "Outcome:\n  Message: \"--SCAT or IESCAT.\"\n"
                + "  Message_Folded: \"--SCAT is absent.\"\n";
        JsonNode t = tree("", check("var_exists(IESCAT) or not empty(--SCAT)"), folded);
        assertEquals(
                Map.of("Message|TISCAT", "OTHER_BRANCH/S", "Message_Folded|TISCAT", "NOT_SERVED/S"),
                classes(t, "TI"));
    }


    /**
     * Arm B: a Permissible name the store defines is a candidate; an Expected one never is (MAC-C6,
     * counted as guaranteed).
     */
    @Test
    void permissibleIsArmBAndExpectedIsGuaranteed() throws IOException
    {
        JsonNode t = tree("", check("not empty(--SCAT) or not empty(--ORRES)"),
                message("--SCAT or --ORRES is populated."));
        Counter c = new Counter();
        Map<String, String> got = new TreeMap<>();
        rows(t, "LB", c).forEach(r -> got.put(r.field() + "|" + r.name(),
                r.klass() + "/" + r.arm() + "/" + r.core()));
        assertEquals(Map.of("Message|LBSCAT", "OTHER_BRANCH/B/Perm"), got);
        assertEquals(1, c.guaranteed, "LBORRES is Expected");
    }


    /** A dataset the store does not list is {@code ?}: counted by kind, never a candidate. */
    @Test
    void anUnlistedDatasetIsCountedNotACandidate() throws IOException
    {
        JsonNode t = tree("", check("not empty(--SCAT)"), message("--SCAT is populated."));
        Counter c = new Counter();
        assertEquals(List.of(), rows(t, "XF", c));
        assertEquals(Map.of("SPONSOR", 1), c.unknownStore);
    }


    /** The pieces: {@code Row.key} names the register identity; the TSV keeps ten columns. */
    @Test
    void theRowKeyIsTheRegisterIdentity()
    {
        Row r = new Row("R", "P 1", "D", "Message", "N", Arm.S, "-", Klass.OTHER_BRANCH, false,
                "a\tb");
        assertEquals("R|P 1|D|Message|N", r.key());
        assertEquals(10, r.tsv().split("\t", -1).length);
        assertTrue(r.tsv().endsWith("a b"));
    }
}
