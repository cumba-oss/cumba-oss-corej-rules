package net.cumba.corej.core.doc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.cumba.corej.authoring.DirectiveHelp;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import org.junit.jupiter.api.Test;

/**
 * The scenario directive reference ({@code rule-guide/reference/scenario-directives.md}) is held to
 * the engine's directive set ({@code PLAN-feature-rule-editor-extras} C1, after
 * {@link FunctionReferenceParameterTableTest} and owner RE-Q7): its {@code ### #name} headings are
 * exactly {@link RuleTestCdt#DIRECTIVES} plus {@link RuleTestCdt#SHEBANG}, in both directions; each
 * section has a syntax line that names its directive and a summary; and every <b>Example</b> block
 * parses as a scenario through {@link RuleTestCdt#parse}, so a syntax the parser rejects cannot sit
 * in the page an author copies from. The rule editor reads the same page through
 * {@link DirectiveHelp} for its completion and hover help.
 */
class ScenarioDirectiveReferenceTest
{

    /** A floor, so a page that lost its examples cannot pass the example check vacuously. */
    private static final int MIN_EXAMPLES_PARSED = 25;

    /**
     * Minimal sidecars for the examples that name one: any {@code .yaml} name gets a YAML sidecar
     * that both the library and the define channel read; a {@code .xml} name is recorded by the
     * parser and only opened by a run.
     */
    private static final String SIDECAR_YAML = """
            domains:
              AE:
                variable-metadata:
                  AETERM: { label: "Reported Term for the Adverse Event" }
            """;

    private static DirectiveHelp page() throws IOException
    {
        return DirectiveHelp.parse(Files.readString(
                CorpusPaths.moduleDir().resolve("rule-guide/reference/scenario-directives.md"),
                StandardCharsets.UTF_8));
    }


    /** The headings the page must carry: the shebang and every directive, with its {@code #}. */
    private static Set<String> engineHeadings()
    {
        Set<String> expected = new LinkedHashSet<>();
        expected.add(RuleTestCdt.SHEBANG);
        for (String keyword : RuleTestCdt.DIRECTIVES)
        {
            expected.add("#" + keyword);
        }
        return expected;
    }


    @Test
    void theHeadingsAreTheEnginesDirectives() throws IOException
    {
        DirectiveHelp help = page();
        assertEquals(List.of(), compare(help.entries().keySet(), engineHeadings()));
        assertEquals(RuleTestCdt.DIRECTIVES.size() + 1, help.entries().size());
    }


    @Test
    void everySectionHasASyntaxLineNamingItsDirectiveAndASummary() throws IOException
    {
        List<String> problems = new ArrayList<>();
        for (DirectiveHelp.Entry e : page().entries().values())
        {
            if (!(e.syntax().equals(e.name()) || e.syntax().startsWith(e.name() + " ")))
            {
                problems.add(e.name() + ": the syntax line '" + e.syntax()
                        + "' does not start with the directive");
            }
            if (e.summary().isBlank())
            {
                problems.add(e.name() + ": no summary paragraph");
            }
            if (!e.sections().containsKey("Example"))
            {
                problems.add(e.name() + ": no Example");
            }
        }
        assertEquals(List.of(), problems);
    }


    /**
     * RV-O12-M-A M2: a sub-section opens only at a paragraph start from
     * {@link DirectiveHelp#TITLES}. The parsed sections hold only those titles, and no paragraph of
     * the page starts with another bold title (it would be dropped from the help without a word) —
     * outside fenced blocks and after the page's own closing thematic break.
     */
    @Test
    void everySubSectionTitleIsAKnownTitle() throws IOException
    {
        List<String> problems = new ArrayList<>();
        for (DirectiveHelp.Entry e : page().entries().values())
        {
            for (String title : e.sections().keySet())
            {
                if (!DirectiveHelp.TITLES.contains(title))
                {
                    problems.add(e.name() + ": a section titled " + title);
                }
            }
        }
        problems.addAll(unknownTitles(Files.readString(
                CorpusPaths.moduleDir().resolve("rule-guide/reference/scenario-directives.md"),
                StandardCharsets.UTF_8)));
        assertEquals(List.of(), problems);
        assertEquals(List.of("line 5: **Notes** opens a paragraph but is no known title"),
                unknownTitles("### #x\n\n`#x`\n\n**Notes** dropped.\n\n**Constraints** kept.\n"),
                "the scan sees an unknown title (in-code control)");
    }


    /** Paragraph-start {@code **Title**} lines of a directive section whose title is unknown. */
    static List<String> unknownTitles(String aPage)
    {
        List<String> out = new ArrayList<>();
        String[] lines = aPage.split("\\R", -1);
        boolean fence = false;
        boolean inSection = false;
        boolean paragraphStart = true;
        for (int i = 0; i < lines.length; i++)
        {
            String t = lines[i].strip();
            if (t.startsWith("```"))
            {
                fence = !fence;
                paragraphStart = false;
                continue;
            }
            if (fence)
            {
                continue;
            }
            if (t.startsWith("### #"))
            {
                inSection = true;
            }
            else if (t.startsWith("## ") || t.matches("^([-*_])(\\s*\\1){2,}$"))
            {
                inSection = false;
            }
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\*\\*([^*]+)\\*\\*")
                    .matcher(t);
            if (inSection && paragraphStart && m.find()
                    && !DirectiveHelp.TITLES.contains(m.group(1).strip()))
            {
                out.add("line " + (i + 1) + ": **" + m.group(1) + "** opens a paragraph but is no"
                        + " known title");
            }
            paragraphStart = t.isEmpty();
        }
        return out;
    }


    /**
     * The risk the plan names: the page is authority-like for authors, and a syntax line the parser
     * rejects would be a silent defect. Every Example is a complete scenario, parsed by the engine
     * here, and it uses the directive of its own section.
     */
    @Test
    void everyExampleParsesAsAScenario() throws IOException
    {
        List<String> problems = new ArrayList<>();
        int parsed = 0;
        for (DirectiveHelp.Entry e : page().entries().values())
        {
            String example = fenced(e.sections().getOrDefault("Example", ""));
            if (!example.lines().anyMatch(l -> l.equals(e.name()) || l.startsWith(e.name() + " ")))
            {
                problems.add(e.name() + ": the Example does not use the directive");
            }
            try
            {
                RuleTestCdt.parse(example, e.name(),
                        path -> path.endsWith(".yaml")
                                ? new ByteArrayInputStream(
                                        SIDECAR_YAML.getBytes(StandardCharsets.UTF_8))
                                : null);
                parsed++;
            }
            catch (RuntimeException ex)
            {
                problems.add(e.name() + ": " + ex.getMessage());
            }
        }
        assertEquals(List.of(), problems);
        assertTrue(parsed >= MIN_EXAMPLES_PARSED, "examples parsed: " + parsed);
    }


    /**
     * RV-O12-L4, a permanent in-code control after
     * {@code FunctionReferenceParameterTableTest.theComparisonSeesADrift}: the comparison the main
     * test runs reports an extra heading and a missing one with their exact messages, and a
     * matching set with none.
     */
    @Test
    void theComparisonSeesADriftBothWays()
    {
        Set<String> engine = engineHeadings();
        Set<String> extra = new LinkedHashSet<>(engine);
        extra.add("#frobnicate");
        assertEquals(List.of("#frobnicate: a section for a directive the engine does not accept"),
                compare(extra, engine));
        Set<String> missing = new LinkedHashSet<>(engine);
        missing.remove("#runLevel");
        assertEquals(List.of("#runLevel: a directive the engine accepts has no section"),
                compare(missing, engine));
        assertEquals(List.of(), compare(engine, engine));
        DirectiveHelp planted = DirectiveHelp
                .parse("### #test\n\n`#test`\n\nRuns.\n\n### #extra\n");
        assertEquals(List.of("#extra: a section for a directive the engine does not accept"),
                compare(planted.entries().keySet(), Set.of("#test")));
    }


    /** The drift between the page's headings and the engine's, one line per heading. */
    static List<String> compare(Collection<String> aPage, Collection<String> aEngine)
    {
        List<String> problems = new ArrayList<>();
        for (String heading : aPage)
        {
            if (!aEngine.contains(heading))
            {
                problems.add(heading + ": a section for a directive the engine does not accept");
            }
        }
        for (String heading : aEngine)
        {
            if (!aPage.contains(heading))
            {
                problems.add(heading + ": a directive the engine accepts has no section");
            }
        }
        return problems;
    }


    /** The text inside the first fenced block of a sub-section. */
    private static String fenced(String aSection)
    {
        StringBuilder out = new StringBuilder();
        boolean in = false;
        for (String line : aSection.split("\\R", -1))
        {
            if (line.strip().startsWith("```"))
            {
                if (in)
                {
                    break;
                }
                in = true;
                continue;
            }
            if (in)
            {
                out.append(line).append('\n');
            }
        }
        return out.toString();
    }

}
