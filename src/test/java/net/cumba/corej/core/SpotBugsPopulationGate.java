package net.cumba.corej.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The population check of this repo's SpotBugs gate, run by the {@code spotbugs-population}
 * execution of the pom's SpotBugs profile, after {@code spotbugs:check} in {@code verify}.
 *
 * <p>
 * SpotBugs passes a check over an EMPTY population: with no class to analyse it skips its report
 * goal, writes no report, and {@code check} has nothing to fail on. This repo has no production
 * Java, so until {@code includeTests} was set that was every build: an armed gate that had analysed
 * nothing (owner ruling 2026-11-26). This class fails the armed build when the report is missing or
 * lists 0 analysed classes.
 *
 * <p>
 * Arguments: the report path ({@code target/spotbugsXml.xml}) and whether the gate is armed (the
 * value of {@code spotbugs.failOnError}). Unarmed, a problem is printed as a warning only, matching
 * the report-only mode of the other findings.
 */
public final class SpotBugsPopulationGate
{

    /**
     * {@code total_classes} of the report's summary element: the classes SpotBugs analysed. Either
     * quote: SpotBugs writes {@code target/spotbugsXml.xml} with single-quoted attributes.
     */
    private static final Pattern TOTAL_CLASSES = Pattern
            .compile("<FindBugsSummary\\b[^>]*\\btotal_classes=(['\"])(\\d+)\\1");

    private SpotBugsPopulationGate()
    {
    }


    /**
     * Runs the check.
     *
     * @param args
     *            the report path and {@code true} / {@code false} for armed
     * @throws IOException
     *             when the report exists but cannot be read
     * @throws IllegalStateException
     *             when armed and the report analysed nothing (the JVM exits 1)
     */
    public static void main(String[] args) throws IOException
    {
        if (args.length != 2)
        {
            throw new IllegalArgumentException(
                    "usage: SpotBugsPopulationGate <spotbugsXml.xml> <armed true|false>");
        }
        Path report = Path.of(args[0]);
        boolean armed = Boolean.parseBoolean(args[1]);
        Optional<String> problem = problem(report);
        if (problem.isEmpty())
        {
            System.out.println("SpotBugs population: "
                    + analysedClasses(Files.readString(report, StandardCharsets.UTF_8))
                    + " classes analysed (" + report + ")");
            return;
        }
        if (armed)
        {
            throw new IllegalStateException("SpotBugs gate analysed nothing: " + problem.get());
        }
        System.out
                .println("[WARNING] SpotBugs population (unarmed, not failing): " + problem.get());
    }


    /**
     * What is wrong with the report, or empty when it lists at least one analysed class.
     *
     * @param report
     *            the SpotBugs XML report
     * @return the problem, phrased for the build log
     * @throws IOException
     *             when the report exists but cannot be read
     */
    static Optional<String> problem(Path report) throws IOException
    {
        if (!Files.isRegularFile(report))
        {
            return Optional.of("no SpotBugs report at " + report
                    + " - SpotBugs skips its report goal when it finds no class to analyse (is includeTests still set? were the test classes compiled?)");
        }
        int analysed = analysedClasses(Files.readString(report, StandardCharsets.UTF_8));
        if (analysed < 0)
        {
            return Optional.of("the SpotBugs report " + report
                    + " carries no FindBugsSummary total_classes attribute");
        }
        if (analysed == 0)
        {
            return Optional.of("the SpotBugs report " + report + " lists 0 analysed classes");
        }
        return Optional.empty();
    }


    /**
     * The {@code total_classes} count of a SpotBugs XML report.
     *
     * @param xml
     *            the report text
     * @return the count, or -1 when the report carries none
     */
    static int analysedClasses(String xml)
    {
        Matcher m = TOTAL_CLASSES.matcher(xml);
        return m.find() ? Integer.parseInt(m.group(2)) : -1;
    }
}
