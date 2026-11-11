package net.cumba.corej.core.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import net.cumba.corej.core.run.DatasetExecutionSummary;
import net.cumba.corej.core.run.StudyValidationParams;
import net.cumba.corej.core.run.StudyValidationResult;
import net.cumba.corej.core.run.StudyValidationService;
import net.cumba.datatable.manager.local.LocalDataTableManager;
import net.cumba.datatable.report.FindingKind;
import net.cumba.datatable.report.Severity;
import net.cumba.datatable.report.ValidationFinding;
import net.cumba.datatable.report.ValidationReportMember;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-feature-sdtm-run-reads-adam-adsl} P1 (catalog {@code O-1041}): an SDTM run sees the
 * ADaM ADSL when it is bound as <b>reference data</b>, which is how a real SDTM run gets it.
 *
 * <p>
 * {@code CDISC-CG0375} (<i>TDANCVAR names no variable of the ADaM ADSL dataset</i>) requires the
 * dataset ADSL ({@code Requirements.Datasets}) and reads it through
 * {@code var_exists(concat("ADSL.", TDANCVAR))}. Its {@code .cdt} suites put ADSL in the same
 * library as TD; the rule-test format cannot bind a reference library, so this test runs the whole
 * {@link StudyValidationService} over a TD-only SDTMIG 3.4 folder with an ADaM folder holding only
 * {@code adsl.json} as {@link StudyValidationParams#referenceData()}:
 * </p>
 * <ul>
 * <li>(a) a TDANCVAR naming a variable ADSL lacks ⇒ exactly one finding, at that TD row, and the
 * rule EXECUTED on TD;</li>
 * <li>(b) every TDANCVAR names an ADSL variable ⇒ no finding, and the rule EXECUTED on TD (a SKIP
 * also reports no finding, so "none" alone would pass on a rule that never ran);</li>
 * <li>(c) no reference library ⇒ the rule is SKIPPED on TD (its dataset requirement is unmet),
 * never passed silently.</li>
 * </ul>
 *
 * <p>
 * Fixtures: {@code src/test/resources/fixtures/cg0375-reference-data/} (provenance in that folder's
 * {@code README.md}). Every case asserts that the TD folder holds no ADSL, so the ADSL the rule
 * sees can only be the reference one. The metadata store is required ({@code orElseThrow}), never a
 * skip.
 * </p>
 */
class CdiscCg0375ReferenceDataIntegrationTest
{

    private static final String RULE = "CDISC-CG0375";

    private static final Path FIXTURES = CorpusPaths.moduleDir()
            .resolve("src/test/resources/fixtures/cg0375-reference-data");

    /** TD after SDTMIG 3.4 TD Example 1: every TDANCVAR is {@code ANCH1DT}. */
    private static final Path TD_NAMED = FIXTURES.resolve("td-sdtm-named");

    /** The same TD with row 2 anchored on {@code ANCH2DT}, which ADSL does not carry. */
    private static final Path TD_UNNAMED = FIXTURES.resolve("td-sdtm-unnamed");

    /** An ADaM folder holding only {@code adsl.json} (ANCH1DT, RANDDT; no define). */
    private static final Path ADAM_REF = FIXTURES.resolve("adam-ref");

    private static StudyValidationResult run(Path tdFolder, List<String> referenceData)
        throws IOException
    {
        assertTdOnly(tdFolder);
        Path store = MetadataStoreFixture.storeFile().orElseThrow(() -> new IOException(
                "CDISC_PICKLE_CACHE_DIR / -Dcdisc.pickle.cache.dir must name the pickle corpus"));
        StudyValidationParams params = StudyValidationParams.builder()
                .manager(new LocalDataTableManager()).dataLibrary(tdFolder.toString())
                .referenceData(referenceData).rulesPackages(List.of("cdisc-sdtmig-3-4"))
                .rulesDir(CorpusPaths.rules().toString()).includeRules(List.of(RULE))
                .metadataStore(store.toString()).ruleThreads(1).maxErrorsPerRule(50)
                .severityThreshold(Severity.INFO).build();
        return new StudyValidationService().validate(params);
    }


    /** The data library is TD alone: the ADSL a rule sees can only come from the reference data. */
    private static void assertTdOnly(Path tdFolder) throws IOException
    {
        List<String> names = new ArrayList<>();
        try (Stream<Path> files = Files.list(tdFolder))
        {
            files.forEach(p -> names.add(p.getFileName().toString()));
        }
        assertEquals(List.of("td.json"), names, tdFolder + " must hold TD only");
    }


    /** CG0375's one execution row on TD; it must be there whatever the outcome. */
    private static DatasetExecutionSummary.RuleExecution onTd(StudyValidationResult result)
    {
        List<String> targets = result.executionSummaries().stream()
                .map(s -> s.domain().toUpperCase(Locale.ROOT)).toList();
        assertEquals(List.of("TD"), targets, "TD is the only validation target; ADSL never one");
        List<DatasetExecutionSummary.RuleExecution> rows = result.executionSummaries().get(0)
                .ruleExecutions().stream().filter(e -> RULE.equals(e.coreId())).toList();
        assertEquals(1, rows.size(), RULE + " must have exactly one execution row on TD: " + rows);
        return rows.get(0);
    }


    /** The 0-based TD rows of CG0375's findings. */
    private static List<Integer> findingRows(StudyValidationResult result)
    {
        List<Integer> rows = new ArrayList<>();
        for (ValidationReportMember m : result.report().getMembers())
        {
            for (ValidationFinding f : m.getFindings())
            {
                if (!RULE.equals(f.getRuleId()))
                {
                    continue;
                }
                assertEquals("TD", m.getDomain().toUpperCase(Locale.ROOT), "finding off TD");
                assertEquals(FindingKind.RULE_VIOLATION, f.getKind());
                assertTrue(f.hasRows(), "a record-level finding carries its rows");
                for (int pos = 0; pos < f.getRowCount(); pos++)
                {
                    rows.add(f.getRows().rowIndexAt(pos));
                }
            }
        }
        return rows;
    }


    @Test
    void aTdAnchorAdslLacksIsReportedAtItsRow() throws IOException
    {
        StudyValidationResult result = run(TD_UNNAMED, List.of(ADAM_REF.toString()));

        DatasetExecutionSummary.RuleExecution e = onTd(result);
        assertEquals("EXECUTED", e.status(),
                "the reference ADSL satisfies Requirements.Datasets: " + e.notExecutedReason());
        assertEquals(1, e.violations());
        assertEquals(List.of(1), findingRows(result), "the ANCH2DT row (row 2, 0-based 1)");
    }


    @Test
    void everyTdAnchorInAdslIsSilentButEvaluated() throws IOException
    {
        StudyValidationResult result = run(TD_NAMED, List.of(ADAM_REF.toString()));

        DatasetExecutionSummary.RuleExecution e = onTd(result);
        assertEquals("EXECUTED", e.status(), "evaluated, not skipped: " + e.notExecutedReason());
        assertEquals(0, e.violations());
        assertEquals(List.of(), findingRows(result));
    }


    @Test
    void withoutAReferenceLibraryTheRuleIsSkippedNotPassed() throws IOException
    {
        StudyValidationResult result = run(TD_UNNAMED, List.of());

        DatasetExecutionSummary.RuleExecution e = onTd(result);
        assertEquals("SKIPPED", e.status(), "no ADSL bound: the requirement is unmet");
        assertNotNull(e.notExecutedReason(), "a skip names its reason");
        assertTrue(e.notExecutedReason().contains("ADSL"),
                "the skip names the missing dataset: " + e.notExecutedReason());
        assertEquals(List.of(), findingRows(result));
    }
}
