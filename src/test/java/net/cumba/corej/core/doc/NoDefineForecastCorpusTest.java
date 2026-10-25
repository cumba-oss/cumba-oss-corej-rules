package net.cumba.corej.core.doc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.exec.DefineNeed;
import net.cumba.corej.core.exec.DefinePresence;
import net.cumba.corej.core.exec.ProviderRequirements;
import net.cumba.corej.core.metadata.store.StoreMetadataProviderFactory;
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import net.cumba.corej.core.run.DatasetExecutionSummary;
import net.cumba.corej.core.run.StudyValidationParams;
import net.cumba.corej.core.run.StudyValidationResult;
import net.cumba.corej.core.run.StudyValidationService;
import net.cumba.datatable.manager.local.LocalDataTableManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * {@code PLAN-bugfix-engine-leftovers} EB4 (G-30, ruling EB-Q1 (c)) over the shipped corpus: the
 * pre-run forecast of a run with <b>no Define-XML</b> lists exactly the rules the run skips for it.
 * The same study and corpus as {@link FindingsSnapshot}, with the define left out.
 *
 * <ul>
 * <li>every rule an execution SKIPs with the no-Define text ({@link DefineNeed#SKIP_MESSAGE}) is
 * forecast;</li>
 * <li>no forecast rule executes on any dataset (a forecast rule may still skip for an earlier
 * reason — scope, an absent dataset — before the Define gate is reached);</li>
 * <li>the guarded carriers of catalog {@code Q1} (e) / {@code Q21} (c), {@code CDISC-CG0387} …
 * {@code CG0396}, are not forecast: they run their no-Define arm. Until EB4 the forecast named them
 * as skipped while they executed (the review's MED-1).</li>
 * </ul>
 *
 * <p>
 * Opt-in like the snapshot ({@code -Dcorej.findingsSnapshot=true}): it needs the untracked
 * {@code testdata/study} and the pickle corpus behind the metadata store.
 * </p>
 */
@Tag(FindingsSnapshot.TAG)
class NoDefineForecastCorpusTest
{

    /**
     * The guarded carriers the study's AE executes (CG0395 / CG0396 skip there on their
     * Requirements gate: the study has no AESMIE / AECONTRT-style column for them).
     */
    private static final Set<String> GUARDED_CARRIERS = Set.of("CDISC-CG0387", "CDISC-CG0388",
            "CDISC-CG0389", "CDISC-CG0390", "CDISC-CG0391", "CDISC-CG0392", "CDISC-CG0393",
            "CDISC-CG0394");

    private static StudyValidationResult runWithoutDefine() throws IOException
    {
        Path study = FindingsSnapshot.studyDir();
        if (!Files.isDirectory(study))
        {
            throw new IOException("study fixture not found: " + study);
        }
        Path store = MetadataStoreFixture.storeFile().orElseThrow(() -> new IOException(
                "CDISC_PICKLE_CACHE_DIR / -Dcdisc.pickle.cache.dir must name the pickle corpus"));
        StudyValidationParams params = StudyValidationParams.builder()
                .manager(new LocalDataTableManager()).dataLibrary(study.toString())
                .rulesPackages(FindingsSnapshot.RULES_PACKAGES)
                .rulesDir(CorpusPaths.rules().toString()).ruleThreads(FindingsSnapshot.RULE_THREADS)
                .maxErrorsPerRule(FindingsSnapshot.MAX_ERRORS_PER_RULE)
                .severityThreshold(FindingsSnapshot.SEVERITY_THRESHOLD).build();
        String prev = System.getProperty(StoreMetadataProviderFactory.STORE_PROPERTY);
        System.setProperty(StoreMetadataProviderFactory.STORE_PROPERTY, store.toString());
        try
        {
            return new StudyValidationService().validate(params);
        }
        finally
        {
            if (prev == null)
            {
                System.clearProperty(StoreMetadataProviderFactory.STORE_PROPERTY);
            }
            else
            {
                System.setProperty(StoreMetadataProviderFactory.STORE_PROPERTY, prev);
            }
        }
    }


    @Test
    @EnabledIfSystemProperty(named = "corej.findingsSnapshot", matches = "true")
    void theForecastIsTheRunWithoutADefine() throws IOException
    {
        StudyValidationResult result = runWithoutDefine();
        Set<String> defineSkipped = new TreeSet<>();
        Set<String> executed = new TreeSet<>();
        for (DatasetExecutionSummary s : result.executionSummaries())
        {
            for (DatasetExecutionSummary.RuleExecution e : s.ruleExecutions())
            {
                if (e.coreId() == null)
                {
                    continue;
                }
                if (DefineNeed.SKIP_MESSAGE.equals(e.notExecutedReason()))
                {
                    defineSkipped.add(e.coreId());
                }
                else if ("EXECUTED".equals(e.status()))
                {
                    executed.add(e.coreId());
                }
            }
        }
        Set<String> forecast = new TreeSet<>(ProviderRequirements
                .forecast(result.rules(), true, false, DefinePresence.ABSENT).define());

        Set<String> unforecast = new TreeSet<>(defineSkipped);
        unforecast.removeAll(forecast);
        assertEquals(Set.of(), unforecast, "skipped for want of a Define but not forecast");
        Set<String> forecastButRan = new TreeSet<>(forecast);
        forecastButRan.retainAll(executed);
        assertEquals(Set.of(), forecastButRan, "forecast as skipped but executed");

        // the instrument sees both sides
        assertFalse(defineSkipped.isEmpty(), "no rule skipped for the missing Define: blind");
        for (String carrier : GUARDED_CARRIERS)
        {
            assertFalse(forecast.contains(carrier), carrier + " is guarded: not forecast");
        }
        assertTrue(executed.containsAll(GUARDED_CARRIERS),
                "the guarded carriers run their no-Define arm: " + GUARDED_CARRIERS);
    }
}
