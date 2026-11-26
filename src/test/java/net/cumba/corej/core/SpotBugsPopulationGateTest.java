package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link SpotBugsPopulationGate}: an armed SpotBugs gate over an empty population is red, a report
 * listing analysed classes is green, and unarmed the gate only warns.
 */
class SpotBugsPopulationGateTest
{

    private static final String SUMMARY = "<BugCollection><FindBugsSummary timestamp=\"t\" total_classes=\"%d\" referenced_classes=\"9\" total_bugs=\"0\"/></BugCollection>";

    @TempDir
    Path dir;

    @Test
    void aMissingReportIsAProblem() throws IOException
    {
        Optional<String> problem = SpotBugsPopulationGate.problem(dir.resolve("spotbugsXml.xml"));
        assertTrue(problem.isPresent());
        assertTrue(problem.get().contains("no SpotBugs report"), problem.get());
    }


    @Test
    void aReportListingNoClassIsAProblem() throws IOException
    {
        Optional<String> problem = SpotBugsPopulationGate
                .problem(report(SUMMARY.replace("%d", "0")));
        assertTrue(problem.isPresent());
        assertTrue(problem.get().contains("0 analysed classes"), problem.get());
    }


    @Test
    void aReportWithoutTheSummaryCountIsAProblem() throws IOException
    {
        Optional<String> problem = SpotBugsPopulationGate.problem(report("<BugCollection/>"));
        assertTrue(problem.isPresent());
        assertTrue(problem.get().contains("no FindBugsSummary total_classes"), problem.get());
    }


    @Test
    void aReportListingAnalysedClassesPasses() throws IOException
    {
        Path report = report(SUMMARY.replace("%d", "617"));
        assertEquals(Optional.empty(), SpotBugsPopulationGate.problem(report));
        assertEquals(617, SpotBugsPopulationGate
                .analysedClasses(Files.readString(report, StandardCharsets.UTF_8)));
    }


    @Test
    void theSingleQuotedSummarySpotBugsWritesIsRead() throws IOException
    {
        // target/spotbugsXml.xml as SpotBugs 4.10 writes it: single-quoted attributes.
        Path report = report("<BugCollection version='4.10.5'><FindBugsSummary num_packages='20'"
                + " total_classes='620' total_bugs='0'></FindBugsSummary></BugCollection>");
        assertEquals(Optional.empty(), SpotBugsPopulationGate.problem(report));
        assertEquals(620, SpotBugsPopulationGate
                .analysedClasses(Files.readString(report, StandardCharsets.UTF_8)));
    }


    @Test
    void armedTheGateFailsOnAMissingReport()
    {
        String missing = dir.resolve("spotbugsXml.xml").toString();
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> SpotBugsPopulationGate.main(new String[]
                {
                        missing, "true"
                }));
        assertTrue(e.getMessage().startsWith("SpotBugs gate analysed nothing"), e.getMessage());
    }


    @Test
    void armedTheGatePassesAPopulatedReport() throws IOException
    {
        String report = report(SUMMARY.replace("%d", "3")).toString();
        assertDoesNotThrow(() -> SpotBugsPopulationGate.main(new String[]
        {
                report, "true"
        }));
    }


    @Test
    void unarmedTheGateOnlyWarns()
    {
        String missing = dir.resolve("spotbugsXml.xml").toString();
        assertDoesNotThrow(() -> SpotBugsPopulationGate.main(new String[]
        {
                missing, "false"
        }));
    }


    @Test
    void aWrongArgumentCountIsRefused()
    {
        assertThrows(IllegalArgumentException.class, () -> SpotBugsPopulationGate.main(new String[]
        {
                "x"
        }));
    }


    private Path report(String xml) throws IOException
    {
        Path report = dir.resolve("spotbugsXml.xml");
        Files.writeString(report, xml, StandardCharsets.UTF_8);
        return report;
    }
}
