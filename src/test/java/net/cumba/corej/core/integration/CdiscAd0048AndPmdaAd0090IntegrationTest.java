package net.cumba.corej.core.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.RulePackageLoader;
import net.cumba.corej.core.exec.DatasetResolver;
import net.cumba.corej.core.exec.RuleExecutionResult;
import net.cumba.corej.core.exec.RuleExecutionStatus;
import net.cumba.corej.core.exec.RuleRunnerCalls;
import net.cumba.corej.core.expr.convert.RulePackageExpressionJson;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.RulePackage;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.testkit.MockTable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * End-to-end integration tests for the {@code variable_count(name_pattern=…)} function as the
 * shipped variable-presence rules use it, loaded from the generated packages:
 * <ul>
 * <li>CDISC-AD0048 — ADSL must carry at least one variable whose name ends in FL (pattern
 * {@code ^.+FL$}).</li>
 * <li>PMDA-AD0090 — a BDS dataset must carry at least one subject-level or record-level treatment
 * variable (ARM, ACTARM, TRTxxP/A, TRTSEQP/A, TRxxPGy/AGy, TSEQPGy/AGy, TRTP/A, TRTPGy/AGy).</li>
 * </ul>
 *
 * <p>
 * Both claims used to rest on hardcoded {@code DatasetRuleResolver} handlers
 * ({@code generateFlagPresenceCheck}, {@code generateTreatmentPresenceCheck}). The treatment claim
 * was then carried by the synthetic {@code CDISC-AD9001-TRTPRES} of a monorepo-only additions
 * package that never reached this corpus; its authority-sourced successor is PMDA-AD0090 (PMDA
 * Validation Rules AD0090), which these tests now run.
 * </p>
 *
 * <p>
 * The {@code .cdt} suites ({@code CDISC-AD0048/*}, {@code PMDA-AD0090/*}) cover the basic fires /
 * does-not-fire pair; this class pins the pattern edges they do not: several flags, a bare
 * {@code FL}, the grouped {@code TRTPGy} and {@code ARM} identifiers, and a {@code TRT}- prefixed
 * sponsor variable that must not count.
 * </p>
 */
class CdiscAd0048AndPmdaAd0090IntegrationTest
{

    private static RulePackage cdisc13;

    private static RulePackage pmda13;

    @BeforeAll
    static void loadPackages() throws IOException
    {
        cdisc13 = RulePackageLoader.load(CorpusPaths.rules("rules-cdisc-adamig-1-3.json"));
        pmda13 = RulePackageLoader.load(CorpusPaths.rules("rules-pmda-adamig-1-3.json"));
    }


    /** The shipped rule, which must be in the package and load without a load error. */
    private static Rule findByCoreId(RulePackage pkg, String coreId)
    {
        Rule rule = pkg.getRules().get(coreId);
        assertNotNull(rule, "Rule not in package: " + coreId);
        assertNull(rule.getLoadError(), coreId + " must load without a load error");
        return rule;
    }


    private static IDataTable adsl(String... extraCols)
    {
        MockTable mt = MockTable.of().col("STUDYID", "S001").col("USUBJID", "S01");
        mt.name("ADSL");
        for (String c : extraCols)
        {
            mt.col(c, "Y");
        }
        return mt.build();
    }


    private static IDataTable adlbc(String column, String value)
    {
        return MockTable.of().col("STUDYID", "S001").col("USUBJID", "S01").col("PARAMCD", "ALT")
                .col(column, value).name("ADLBC").build();
    }


    private static DatasetResolver self(IDataTable t)
    {
        return name -> name.equals(t.getMetaData().getName()) ? t : null;
    }


    /**
     * Runs {@code rule} on {@code table} and requires it EXECUTED: a SKIP or ERROR also reports
     * zero violations, so a no-fire case would otherwise pass on a rule that never ran.
     */
    private static RuleExecutionResult run(Rule rule, IDataTable table)
    {
        RuleExecutionResult result = RuleRunnerCalls.execute(rule, table, self(table));
        assertEquals(RuleExecutionStatus.EXECUTED, result.getStatus(), result.getStatusMessage());
        return result;
    }

    // ---- CDISC-AD0048 ----


    @Test
    void cdiscAd0048_noFlColumn_oneViolation()
    {
        Rule rule = findByCoreId(cdisc13, "CDISC-AD0048");

        IDataTable adsl = adsl("AGE", "SEX", "RACE");

        RuleExecutionResult result = run(rule, adsl);

        assertEquals(1, result.getViolationCount(),
                "ADSL has no *FL column → variable_count=0 → rule fires once");
    }


    @Test
    void cdiscAd0048_oneFlColumn_noViolation()
    {
        Rule rule = findByCoreId(cdisc13, "CDISC-AD0048");

        IDataTable adsl = adsl("SAFFL");

        RuleExecutionResult result = run(rule, adsl);

        assertEquals(0, result.getViolationCount(),
                "ADSL has SAFFL → variable_count=1 → rule does not fire");
    }


    @Test
    void cdiscAd0048_multipleFlColumns_noViolation()
    {
        Rule rule = findByCoreId(cdisc13, "CDISC-AD0048");

        IDataTable adsl = adsl("SAFFL", "EFFFL", "ITTFL");

        RuleExecutionResult result = run(rule, adsl);

        assertEquals(0, result.getViolationCount(),
                "ADSL has multiple *FL columns → variable_count>0 → rule does not fire");
    }


    @Test
    void cdiscAd0048_columnNamedFL_alone_doesNotMatch()
    {
        // The regex is `^.+FL$` — requires at least one character before FL.
        // A column literally named `FL` is not a *suffixed* flag; it's not
        // counted. Confirms the regex anchoring matches the original wildcard
        // (`*FL` → `^(.+)FL$`).
        Rule rule = findByCoreId(cdisc13, "CDISC-AD0048");

        IDataTable adsl = adsl("FL");

        RuleExecutionResult result = run(rule, adsl);

        assertEquals(1, result.getViolationCount(),
                "Bare 'FL' column does not satisfy `^.+FL$` → variable_count=0 → rule fires");
    }

    // ---- PMDA-AD0090 ----


    @Test
    void pmdaAd0090_noTreatmentVariable_oneViolation()
    {
        Rule rule = findByCoreId(pmda13, "PMDA-AD0090");

        IDataTable adlbc = adlbc("AVAL", "1");

        RuleExecutionResult result = run(rule, adlbc);

        assertEquals(1, result.getViolationCount(),
                "No treatment variable in a BDS dataset → rule fires once");
    }


    @Test
    void pmdaAd0090_recordLevelTrtp_noViolation()
    {
        Rule rule = findByCoreId(pmda13, "PMDA-AD0090");

        IDataTable adlbc = adlbc("TRTP", "Drug A");

        RuleExecutionResult result = run(rule, adlbc);

        assertEquals(0, result.getViolationCount(),
                "TRTP present → treatment variable count > 0 → no violation");
    }


    /**
     * Cases proving that the presence of one treatment-identification variable silences
     * PMDA-AD0090:
     * <ul>
     * <li>{@code TRT01P} — indexed {@code TRTxxP}.</li>
     * <li>{@code TRTPG1} — grouped {@code TRTPGy}.</li>
     * <li>{@code ARM} — ARM counts as a treatment identifier.</li>
     * </ul>
     */
    @ParameterizedTest(name = "pmdaAd0090_{0}_noViolation")
    @CsvSource(
    {
            "TRT01P,    Drug A,         TRT01P present → treatment variable count > 0 → no violation",
            "TRTPG1,    Group 1,        TRTPG1 present → treatment variable count > 0 → no violation",
            "ARM,       Treatment Arm A, ARM present → counts as treatment identifier → no violation"
    })
    void pmdaAd0090_columnPresent_noViolation(String columnName, String columnValue, String reason)
    {
        Rule rule = findByCoreId(pmda13, "PMDA-AD0090");

        IDataTable adlbc = adlbc(columnName, columnValue);

        RuleExecutionResult result = run(rule, adlbc);

        assertEquals(0, result.getViolationCount(), reason);
    }


    @Test
    void pmdaAd0090_columnPrefixedWithTrt_butNotMatching_fires()
    {
        // Verifies the regex anchoring: a sponsor-named column like
        // ``TRTRESP`` (Treatment Response) is NOT a treatment-identification
        // variable per the description and must not silence the rule.
        Rule rule = findByCoreId(pmda13, "PMDA-AD0090");

        IDataTable adlbc = adlbc("TRTRESP", "Responder");

        RuleExecutionResult result = run(rule, adlbc);

        assertEquals(1, result.getViolationCount(),
                "TRTRESP doesn't match the treatment identifier patterns → rule fires");
    }


    @Test
    void pmdaAd0090_compilesNativelyOnVariableCount()
    {
        // The rule ships in the PMDA ADaMIG 1.3 package, compiles natively, and counts the
        // treatment variables through variable_count(name_pattern=…) — the function the cases
        // above exercise, not a per-name exists() chain that would ignore the anchoring.
        Rule rule = findByCoreId(pmda13, "PMDA-AD0090");
        assertNotNull(rule.getCore());
        assertEquals("PMDA-AD0090", rule.getCore().getId());
        assertNotNull(rule.getExecutability());
        assertNotNull(rule.getCheckExpr(), "the rule must be native");
        assertFalse(rule.bindingOrder().isEmpty(),
                "the treatment-variable count is a binding of the shipped rule");
        String expr = RulePackageExpressionJson.toExpressionJson(rule);
        assertTrue(expr.contains("variable_count(") && expr.contains("name_pattern"),
                "the rule counts via variable_count(name_pattern=…): " + expr);
    }
}
