package net.cumba.corej.core;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * The one way this corpus writes text: every line ends with {@code \n}, whatever the platform.
 *
 * <p>
 * ⚠ Both JDK and Jackson default to the platform line separator: {@code Files.write(path, lines)}
 * ends each line with {@code System.lineSeparator()}, and Jackson's default pretty printer indents
 * objects with {@code DefaultIndenter.SYSTEM_LINEFEED_INSTANCE}. On Windows both write CRLF, so a
 * build there rewrote two tracked {@code generated/derivation/*.tsv} files (a dirty tree after
 * every build), gave the generated {@code packages.json} different bytes from a Linux build of the
 * same commit, and failed {@code CorpusPackagesLicenseTest} (owner's Windows build, 2026-11-04).
 * {@code PlatformLineEndingGuardTest} keeps the platform-default writers out of the test sources.
 * </p>
 */
public final class LfOutput
{

    /** The line terminator of every file this corpus writes. */
    public static final String EOL = "\n";

    /** Jackson's object indenter, two spaces per level as the default one, with {@link #EOL}. */
    public static final DefaultIndenter INDENTER = new DefaultIndenter("  ", EOL);

    private LfOutput()
    {
    }


    /**
     * Jackson's default pretty printer with the {@link #EOL} object indenter (arrays keep the
     * default one-line form), for {@code JsonMapper.builder().defaultPrettyPrinter(…)} or
     * {@code mapper.writer(…)}.
     *
     * @return a new printer
     */
    public static DefaultPrettyPrinter prettyPrinter()
    {
        return new DefaultPrettyPrinter().withObjectIndenter(INDENTER);
    }


    /**
     * {@code aLines}, each followed by {@link #EOL}, as UTF-8: the bytes the JDK's lines writer
     * produces on Linux.
     *
     * @param aLines
     *            the lines, without terminators
     * @return the bytes
     */
    public static byte[] linesBytes(List<String> aLines)
    {
        StringBuilder sb = new StringBuilder();
        for (String line : aLines)
        {
            sb.append(line).append(EOL);
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }


    /**
     * Writes {@code aLines} ({@link #linesBytes}) to {@code aFile} only when its bytes differ, so a
     * build leaves an unchanged tracked file untouched (its mtime too).
     *
     * @param aFile
     *            the file
     * @param aLines
     *            the lines, without terminators
     * @return {@code true} when the file was written
     * @throws IOException
     *             on a read or write failure
     */
    public static boolean writeLinesIfChanged(Path aFile, List<String> aLines) throws IOException
    {
        byte[] bytes = linesBytes(aLines);
        if (Files.isRegularFile(aFile) && Arrays.equals(Files.readAllBytes(aFile), bytes))
        {
            return false;
        }
        Files.write(aFile, bytes);
        return true;
    }
}
