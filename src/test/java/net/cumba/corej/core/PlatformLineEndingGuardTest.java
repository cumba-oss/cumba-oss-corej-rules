package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Every file this corpus writes ends its lines with {@code \n} on every platform
 * ({@link LfOutput}).
 *
 * <p>
 * ⚠ Linux CI cannot see a platform-default writer: there the platform separator IS {@code \n}. So
 * besides pinning the exact bytes {@link LfOutput} writes, this test scans the test sources for the
 * writers that follow the platform (owner's Windows build, 2026-11-04: a dirty tree after every
 * build and a red {@code CorpusPackagesLicenseTest}).
 * </p>
 */
class PlatformLineEndingGuardTest
{

    /** The forbidden shapes; a file using {@code INDENT_OUTPUT} must also name the LF printer. */
    private static final Map<String, Pattern> FORBIDDEN = forbidden();

    private static final Pattern INDENT_OUTPUT = Pattern.compile("\\bINDENT_OUTPUT\\b");

    private static final String LF_PRINTER = "LfOutput.prettyPrinter()";

    /** This file names the shapes as text. */
    private static final String SELF = "PlatformLineEndingGuardTest.java";

    /** The test sources scanned: 301 on 2026-11-04; a floor, so a broken walk cannot pass. */
    private static final int MIN_SOURCES = 250;

    private static Map<String, Pattern> forbidden()
    {
        Map<String, Pattern> m = new LinkedHashMap<>();
        m.put("Jackson's platform-default pretty printer",
                Pattern.compile("writerWithDefaultPrettyPrinter\\s*\\("));
        // The Iterable overload is the only Files.write taking a Charset.
        m.put("Files.write of lines (platform line separator)",
                Pattern.compile("Files\\.write\\([^;]*StandardCharsets\\."));
        return m;
    }


    @Test
    void theLfPrinterWritesTheSameBytesOnEveryPlatform() throws IOException
    {
        assertEquals("\n", LfOutput.INDENTER.getEol());
        ObjectMapper json = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT)
                .defaultPrettyPrinter(LfOutput.prettyPrinter()).build();
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("b", 1);
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("a", inner);
        value.put("c", List.of(1, 2));
        assertEquals("{\n  \"a\" : {\n    \"b\" : 1\n  },\n  \"c\" : [ 1, 2 ]\n}",
                json.writeValueAsString(value));
    }


    @Test
    void anUnchangedFileIsNotRewritten(@TempDir Path aDir) throws IOException
    {
        Path f = aDir.resolve("report.tsv");
        assertTrue(LfOutput.writeLinesIfChanged(f, List.of("# head", "a\tb")));
        assertEquals("# head\na\tb\n", Files.readString(f, StandardCharsets.UTF_8));
        FileTime old = FileTime.fromMillis(1_000_000_000_000L);
        Files.setLastModifiedTime(f, old);
        assertFalse(LfOutput.writeLinesIfChanged(f, List.of("# head", "a\tb")));
        assertEquals(old, Files.getLastModifiedTime(f), "an equal file must keep its mtime");
        assertTrue(LfOutput.writeLinesIfChanged(f, List.of("# head", "a\tc")));
        assertEquals("# head\na\tc\n", Files.readString(f, StandardCharsets.UTF_8));
        assertEquals(0, LfOutput.linesBytes(List.of()).length);
    }


    @Test
    void theScanSeesEveryForbiddenShape()
    {
        assertEquals(List.of("Jackson's platform-default pretty printer"), violations(
                "new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(f, v);"));
        assertEquals(List.of("Files.write of lines (platform line separator)"),
                violations("Files.write(out, lines, StandardCharsets.UTF_8);"));
        assertEquals(List.of("INDENT_OUTPUT without " + LF_PRINTER),
                violations("new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);"));
        assertEquals(List.of(), violations("JsonMapper.builder().enable(SerializationFeature"
                + ".INDENT_OUTPUT).defaultPrettyPrinter(" + LF_PRINTER + ")"));
        assertEquals(List.of(), violations("Files.write(out, LfOutput.linesBytes(lines));"));
    }


    @Test
    void noTestSourceWritesWithThePlatformLineSeparator() throws IOException
    {
        Path root = CorpusPaths.moduleDir().resolve("src").resolve("test").resolve("java");
        List<Path> sources;
        try (Stream<Path> s = Files.walk(root))
        {
            sources = s.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
        assertTrue(sources.size() >= MIN_SOURCES,
                "only " + sources.size() + " sources under " + root + "; the scan is blind");
        assertTrue(sources.stream().anyMatch(p -> p.getFileName().toString().equals(SELF)),
                "the scan does not see this file; " + root + " is the wrong tree");
        List<String> bad = new ArrayList<>();
        for (Path p : sources)
        {
            if (p.getFileName().toString().equals(SELF))
            {
                continue;
            }
            for (String v : violations(Files.readString(p, StandardCharsets.UTF_8)))
            {
                bad.add(root.relativize(p) + ": " + v);
            }
        }
        assertEquals(List.of(), bad, "write text through LfOutput (\\n on every platform)");
    }


    private static List<String> violations(String aSource)
    {
        List<String> out = new ArrayList<>();
        FORBIDDEN.forEach((name, pattern) ->
        {
            if (pattern.matcher(aSource).find())
            {
                out.add(name);
            }
        });
        if (INDENT_OUTPUT.matcher(aSource).find() && !aSource.contains(LF_PRINTER))
        {
            out.add("INDENT_OUTPUT without " + LF_PRINTER);
        }
        return out;
    }
}
