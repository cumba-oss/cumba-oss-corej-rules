package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.cumba.corej.core.expr.convert.RuleFileHeader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Every authored rule file — {@code rules-src/checks/**}, {@code rules-src/docs/**} and
 * {@code rules-define-src/**} — opens with exactly the licence header ({@link RuleFileHeader}): the
 * copyright line, then the SPDX line, once. A missing, altered or doubled header is red, and so is
 * a header line further down the file.
 *
 * <p>
 * It is the net under every writer of rule YAML: {@code RuleCanonicalizer} writes the header back
 * on a file walk, the splicing writers keep it, the COREJ generator emits it, and a file created by
 * hand or in the rule editor without it fails here. The corpus's header applier adds it to the docs
 * and Define-XML trees.
 * </p>
 */
class AuthoredRuleLicenseHeaderTest
{

    /** Population floors (FLOORS, never pins): a walk of the wrong directory finds nothing. */
    private static final int MIN_CHECK_FILES = 3000;

    /** @see #MIN_CHECK_FILES */
    private static final int MIN_DOC_FILES = 3000;

    /** @see #MIN_CHECK_FILES */
    private static final int MIN_DEFINE_FILES = 300;

    @Test
    void everyAuthoredRuleFileOpensWithTheLicenseHeader() throws IOException
    {
        Path module = CorpusPaths.moduleDir();
        assertTree(module.resolve("rules-src").resolve("checks"), MIN_CHECK_FILES);
        assertTree(module.resolve("rules-src").resolve("docs"), MIN_DOC_FILES);
        assertTree(module.resolve("rules-define-src"), MIN_DEFINE_FILES);
    }


    /** The planted control: each defect the guard names, in a tree of its own. */
    @Test
    void aMissingAlteredOrDoubledHeaderIsNamed(@TempDir Path aDir) throws IOException
    {
        String body = "Core:\n  Id: \"X-1\"\n";
        write(aDir, "ok.yaml", RuleFileHeader.HEADER + body);
        write(aDir, "missing.yaml", body);
        write(aDir, "altered.yaml", RuleFileHeader.HEADER.replace("2025-2026", "2026") + body);
        write(aDir, "doubled.yaml", RuleFileHeader.HEADER + RuleFileHeader.HEADER + body);
        write(aDir, "only-spdx.yaml", RuleFileHeader.SPDX_LINE + "\n" + body);
        write(aDir, "later.yaml", RuleFileHeader.HEADER + body + RuleFileHeader.SPDX_LINE + "\n");

        List<String> defects = defects(aDir);

        assertEquals(
                List.of("altered.yaml", "doubled.yaml", "later.yaml", "missing.yaml",
                        "only-spdx.yaml"),
                defects.stream().map(d -> d.substring(0, d.indexOf(':'))).toList());
    }


    private static void assertTree(Path aTree, int aFloor) throws IOException
    {
        assertTrue(Files.isDirectory(aTree), aTree + " is not a directory");
        long files = yamlFiles(aTree).size();
        assertTrue(files >= aFloor, "only " + files + " rule file(s) under " + aTree + "; " + aFloor
                + "+ expected. This is the VOID RUN, not a clean corpus.");
        List<String> defects = defects(aTree);
        assertEquals(List.of(), defects,
                defects.size() + " of " + files + " file(s) under " + aTree
                        + " do not open with exactly the licence header (RuleFileHeader; add it"
                        + " with the header applier or a RuleCanonicalizer file walk):\n"
                        + String.join("\n", defects.subList(0, Math.min(20, defects.size()))));
    }


    private static List<String> defects(Path aTree) throws IOException
    {
        List<String> out = new ArrayList<>();
        for (Path p : yamlFiles(aTree))
        {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            String name = aTree.relativize(p).toString();
            if (!RuleFileHeader.hasHeader(text))
            {
                out.add(name + ": the file does not open with the header");
                continue;
            }
            String body = RuleFileHeader.body(text);
            if (body.contains(RuleFileHeader.COPYRIGHT_LINE)
                    || body.contains(RuleFileHeader.SPDX_LINE))
            {
                out.add(name + ": a header line appears a second time");
            }
        }
        return out;
    }


    private static List<Path> yamlFiles(Path aTree) throws IOException
    {
        try (Stream<Path> s = Files.walk(aTree))
        {
            return s.filter(p -> p.getFileName().toString().endsWith(".yaml")).sorted().toList();
        }
    }


    private static void write(Path aDir, String aName, String aText) throws IOException
    {
        Files.writeString(aDir.resolve(aName), aText, StandardCharsets.UTF_8);
    }
}
