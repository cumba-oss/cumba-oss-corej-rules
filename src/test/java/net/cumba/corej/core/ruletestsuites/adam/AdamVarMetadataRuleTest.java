package net.cumba.corej.core.ruletestsuites.adam;

import java.util.Map;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.support.OverlayDataTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Tests for ADaM Variable Metadata Check rules.
 *
 * <p>
 * All 254 scenarios migrated to extended-CDT scenarios via the sibling-aware capture. Only
 * CDISC-AD0640 stays in Java because its columns include a name with {@code =}
 * ({@code SUPPAE.QNAM=AETRTEM}) that {@code CdtParser} currently rejects (key=value token in a
 * column line). Fixing the parser or the capture would recover both methods.
 * </p>
 *
 * <p>
 * Since the cross-dataset reference {@code SUPPAE.QNAM=AETRTEM} now resolves via the
 * {@code DatasetResolver} (per the dotted exists/not_exists support added in commit 60c36e0a), the
 * tests register a real {@code SUPPAE} table with the resolver instead of relying on a literal
 * column name.
 * </p>
 */
class AdamVarMetadataRuleTest extends AbstractAdamRuleTest // NOSONAR S3577 —
                                                           // Underscore-categorised name is the
                                                           // suite convention.
{

    private static IDataTable suppaeWithAetrtem()
    {
        OverlayDataTable suppae = OverlayDataTable.empty("SUPPAE", "SUPPAE", 1);
        suppae.addColumn("USUBJID");
        suppae.addColumn("QNAM");
        suppae.addColumn("QVAL");
        suppae.setValue(0, "USUBJID", "S01");
        suppae.setValue(0, "QNAM", "AETRTEM");
        suppae.setValue(0, "QVAL", "Y");
        return suppae;
    }


    /**
     * {@code AETERM} carries the scope signal, not the check: CDISC-AD0640 is scoped to
     * {@code Scope.Data_Structures OCCURRENCE DATA STRUCTURE} + {@code Scope.Subclasses ADVERSE
     * EVENT}, both of which are detected from the dataset's columns
     * ({@code AdamDataStructureDetector} / {@code AdamSubclassDetector}). Without it these tables
     * detect as {@code ADAM OTHER} and the rule is skipped — silently vacuous for the
     * {@code _valid} case and a hard failure for {@code _invalid}. {@code AETERM} is deliberate:
     * the rule's check is on {@code AETRTEM}, so the signal column cannot perturb the verdict.
     */
    @Test
    void CDISC_AD0640_valid()
    {
        var table = virtualTable("ADAE", 1, "USUBJID", "AESEQ", "AETERM", "AETRTEM");
        Map<String, IDataTable> overrides = Map.of("ADAE", table, "SUPPAE", suppaeWithAetrtem());
        assertNoViolation("CDISC-AD0640", table, "ADAE", resolverWith(overrides));
    }


    @Test
    void CDISC_AD0640_invalid()
    {
        var table = virtualTable("ADAE", 1, "USUBJID", "AESEQ", "AETERM");
        Map<String, IDataTable> overrides = Map.of("ADAE", table, "SUPPAE", suppaeWithAetrtem());
        assertViolation("CDISC-AD0640", table, "ADAE", resolverWith(overrides));
    }

    // ---- Regex-rewrite rules: retired 2026-10-17 ----
    // The seven CDISC-AD0041 / 0043 cases here pinned rules that rule round 2026-10-15-b parks
    // (catalog corpus queue T13: ADaMIG leaves the display format of a numeric date to the
    // producer). A parked rule ships in no package, so getRule() cannot load it; the per-column
    // metadata iteration they also exercised stays covered by the CDISC-AD0005 cases below.

    // ---- VCVM regex-rewrite rules (post-2026-04-27) ----
    // CDISC-AD0005 used to expand via WildcardExpander (one rule per *FL column).
    // Rewritten as ``Value Check with Variable Metadata`` with
    // ``variable_name matches_regex ^.+FL$`` + ``variable_value`` row-level
    // checks. Engine iterates each column; the regex folds to FALSE on
    // non-FL columns, the row checks fire on bad cell values.


    @Test
    void CDISC_AD0005_invalid_flWithBadValue()
    {
        // FL column with value other than Y/N/null → fires on that row.
        OverlayDataTable table = virtualTable("ADSL", 1, "USUBJID", "SAFFL");
        table.setValue(0, "USUBJID", "S01");
        table.setValue(0, "SAFFL", "X");
        assertViolation("CDISC-AD0005", table, "ADSL");
    }


    @ParameterizedTest(name = "CDISC_AD0005 valid: SAFFL={0}")
    @CsvSource(value =
    {
            "Y", "N", "null"
    }, nullValues = "null")
    void CDISC_AD0005_valid_flWithAllowedValue(String saffl)
    {
        // Allowed FL values: Y, N, or null (non_empty fails → no fire).
        OverlayDataTable table = virtualTable("ADSL", 1, "USUBJID", "SAFFL");
        table.setValue(0, "USUBJID", "S01");
        if (saffl != null)
        {
            table.setValue(0, "SAFFL", saffl);
        }
        assertNoViolation("CDISC-AD0005", table, "ADSL");
    }


    @Test
    void CDISC_AD0005_valid_nonFlColumnIgnored()
    {
        // Column not ending in FL with a bad value → regex doesn't match
        // → no fire.
        OverlayDataTable table = virtualTable("ADSL", 1, "USUBJID", "RACE");
        table.setValue(0, "USUBJID", "S01");
        table.setValue(0, "RACE", "X");
        assertNoViolation("CDISC-AD0005", table, "ADSL");
    }


    @Test
    void CDISC_AD0005_invalid_multipleFlColumnsOnePerViolation()
    {
        // Two FL columns both with bad values → engine iterates each column;
        // expects per-column violations (Sensitivity = Record).
        OverlayDataTable table = virtualTable("ADSL", 1, "USUBJID", "SAFFL", "EFFFL");
        table.setValue(0, "USUBJID", "S01");
        table.setValue(0, "SAFFL", "X");
        table.setValue(0, "EFFFL", "Q");
        assertViolation("CDISC-AD0005", table, "ADSL");
    }

}
