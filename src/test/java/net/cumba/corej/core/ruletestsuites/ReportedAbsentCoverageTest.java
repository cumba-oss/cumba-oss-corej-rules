package net.cumba.corej.core.ruletestsuites;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The {@code #reported-absent} coverage gate of {@link AbstractRuleTestSuitesFactory}: a listed
 * dataset must be one whose absence the family package reports — production derives the engine's
 * {@code reportedDatasets} from the run's rules, never from a list. Both arms run the shipped
 * {@code FDA-SE1148} (an EX date read against a TS parameter) on a scenario without TS, through the
 * factory's own {@code runScenario}: {@code FDA-SD1115} ({@code not ds_exists("TS")}) is in the
 * {@code sendig-3-1-1} package, so TS is covered; no rule there reports POOLDEF.
 */
class ReportedAbsentCoverageTest
{

    /** FDA-SE1148's valid-EX data, TS not supplied; {@code @NAMES@} takes the directive's names. */
    private static final String SCENARIO = """
            #!RuleTest
            #test FDA-SE1148 expect=skipped domain=EX
            #library standard=sendig version=3-1-1
            #reported-absent @NAMES@
            dataset EX class=INTERVENTIONS label="Exposure"
            col STUDYID type=Char label="Study Identifier"
            col DOMAIN  type=Char label="Domain Abbreviation"
            col USUBJID type=Char label="Unique Subject Identifier"
            col EXSEQ   type=Num  label="Sequence Number"
            col EXTRT   type=Char label="Name of Treatment"
            col EXSTDTC type=Char label="Start Date/Time of Treatment"
            ---
            S1 | EX | 001 | 1 | DRUG A | 2020-01-01
            ---
            """;

    private static Path scenario(Path aDir, String aReportedAbsent) throws IOException
    {
        Path file = aDir.resolve("FDA-SE1148-reported-absent.cdt");
        Files.writeString(file, SCENARIO.replace("@NAMES@", aReportedAbsent), UTF_8);
        return file;
    }


    @Test
    void aDatasetThePackageReportsAbsentSilencesTheDependant(@TempDir Path aDir) throws IOException
    {
        // FDA-SD1115 reports TS's absence, so the SKIP the scenario declares is one a run takes:
        // the scenario passing (no assertion error) IS the claim.
        Path file = scenario(aDir, "TS");
        assertDoesNotThrow(() -> new RuleTestSuitesFdaFactoryTest().runScenario(file),
                "a #reported-absent name the package reports must pass");
    }


    @Test
    void aDatasetNoPresenceRuleReportsFailsTheScenario(@TempDir Path aDir) throws IOException
    {
        // TS is covered and silences SE1148, so without the gate the scenario PASSES; POOLDEF is
        // reported by no rule of the package, which is what the failure must name.
        Path file = scenario(aDir, "TS POOLDEF");
        AssertionError e = assertThrows(AssertionError.class,
                () -> new RuleTestSuitesFdaFactoryTest().runScenario(file));
        String message = String.valueOf(e.getMessage());
        assertTrue(message.contains("declares #reported-absent [POOLDEF], but no rule of the fda"
                + " family's 'sendig-3-1-1' package reports that absence"), message);
        assertTrue(message.contains("the package reports [") && message.contains("TS"), message);
    }
}
