package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.cumba.corej.core.gen.WildcardExpander;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.RulePackage;
import org.junit.jupiter.api.Test;

/**
 * Every shipped rule COMPILES: in every built package ({@code rules/rules-*.json}) each rule either
 * carries an installed {@code checkExpr} or is a wildcard TEMPLATE
 * ({@link WildcardExpander#isTemplate}, whose per-dataset expansions are compiled at the generation
 * seam) — and none carries a load error.
 *
 * <p>
 * Since PACK I E6 (owner PI-Q5 (a)) the engine turns a non-template Check that the compiler refuses
 * into a load error, so the rule reports ERROR on every run instead of compiling to nothing. This
 * guard is the corpus half: such a rule fails the build here, by id, rather than in a user's
 * report. It is stricter than {@code NativeCorpusFullCoverageTest}'s static gate, which accepts a
 * load error as "never evaluates".
 * </p>
 *
 * <p>
 * The Define-XML corpus ({@code rules-define/}) is out of scope: its rules are a different model (a
 * {@code Check.kind} the define engine dispatches, not an expression the compiler installs). The
 * population is floored so that a corpus which goes dark (no package found, every rule filtered)
 * cannot pass on an empty census. Floors follow the convention of
 * {@code NativeCorpusFullCoverageTest}: sized on the smaller corpus (the OSS twin, which keeps this
 * file byte-identical), about 2.5 % under the measurement, and only lowered for a named retirement.
 * {@link #anUncompilableCheckIsCaught()} is the planted control: a synthetic package whose Check
 * cannot compile must be reported by the same classifier the corpus census uses.
 * </p>
 */
class ShippedRuleCompilesGuardTest
{

    // Measured 2026-10-17 on the PACK I E6 engine over the built rules/ (3 439 distinct ids):
    // 3 058 compiled + 381 templates, 0 offenders. The OSS twin's rules-src/ was identical to this
    // corpus's that day, so it is the same population. Floor = measurement − ~2.5 %.
    private static final int RULES_COMPILED_FLOOR = 2980;

    private static final int RULES_TEMPLATE_FLOOR = 370;

    /** The census of one tree: distinct compiled / template ids and every offending occurrence. */
    private record Census(Set<String> compiled, Set<String> templates, List<String> offenders)
    {

        Census()
        {
            this(new TreeSet<>(), new TreeSet<>(), new ArrayList<>());
        }
    }

    @Test
    void everyShippedRuleCompilesOrIsATemplate() throws IOException
    {
        Census rules = census(CorpusPaths.rules(), "rules-");

        List<String> offenders = rules.offenders();
        assertTrue(offenders.isEmpty(),
                "shipped rule(s) neither compiled nor a template, or carrying a" + " load error ("
                        + offenders.size() + "):\n" + String.join("\n", offenders));

        System.out.printf(java.util.Locale.ROOT,
                "[compiles-guard] rules/ compiled=%d templates=%d%n", rules.compiled().size(),
                rules.templates().size());
        assertTrue(rules.compiled().size() >= RULES_COMPILED_FLOOR,
                "rules/ compiled " + rules.compiled().size() + " < floor " + RULES_COMPILED_FLOOR);
        assertTrue(rules.templates().size() >= RULES_TEMPLATE_FLOOR, "rules/ templates "
                + rules.templates().size() + " < floor " + RULES_TEMPLATE_FLOOR);
    }


    @Test
    void anUncompilableCheckIsCaught() throws IOException
    {
        // ⛔ The planted control: the same classifier must report a rule whose Check cannot compile.
        // The positive is_sorted_by form is the one E6 made a load error; the unknown function is
        // refused by any engine. A compiling sibling proves the package itself loaded.
        String json = "{\"rules\":{" + rule("PLANT-OK", "AETERM == \"X\"") + ","
                + rule("PLANT-SORTED", "is_sorted_by(AESEQ, by=[asc(AESTDTC)])") + ","
                + rule("PLANT-UNKNOWN", "no_such_function_xyz(AETERM)") + "}}";
        RulePackage pkg = RulePackageLoader.loadFromString(json);
        Census c = new Census();
        for (Map.Entry<String, Rule> e : pkg.getRules().entrySet())
        {
            classify("plant", e.getKey(), e.getValue(), c);
        }
        assertEquals(Set.of("PLANT-OK"), c.compiled(), "the compiling sibling must compile");
        assertEquals(2, c.offenders().size(),
                "both uncompilable Checks must be reported: " + c.offenders());
        assertTrue(c.offenders().stream().anyMatch(s -> s.contains("PLANT-SORTED")),
                c.offenders()::toString);
        assertTrue(c.offenders().stream().anyMatch(s -> s.contains("PLANT-UNKNOWN")),
                c.offenders()::toString);
    }


    private static String rule(String aId, String aExpression)
    {
        return "\"" + aId + "\":{\"Core\":{\"Id\":\"" + aId
                + "\",\"Status\":\"Published\",\"Version\":\"1\"},"
                + "\"Description\":\"planted control\",\"Scope\":{\"Domains\":{\"Include\":[\"AE\"]}},"
                + "\"Check\":{\"expression\":\"" + aExpression.replace("\"", "\\\"") + "\"},"
                + "\"Outcome\":{\"Message\":\"planted control\"}}";
    }


    private static Census census(Path aDir, String aPrefix) throws IOException
    {
        Census c = new Census();
        List<Path> files;
        try (Stream<Path> s = Files.list(aDir))
        {
            files = s.filter(p -> p.getFileName().toString().startsWith(aPrefix)
                    && p.getFileName().toString().endsWith(".json")).sorted().toList();
        }
        assertTrue(!files.isEmpty(), "no " + aPrefix + "*.json package under " + aDir);
        for (Path file : files)
        {
            RulePackage pkg = RulePackageLoader.load(file);
            for (Map.Entry<String, Rule> e : pkg.getRules().entrySet())
            {
                classify(file.getFileName().toString(), e.getKey(), e.getValue(), c);
            }
        }
        return c;
    }


    private static void classify(String aFile, String aKey, Rule aRule, Census aCensus)
    {
        if (aRule == null)
        {
            aCensus.offenders().add(aFile + "/" + aKey + ": null rule");
            return;
        }
        String id = aRule.getCore() != null && aRule.getCore().getId() != null
                ? aRule.getCore().getId()
                : aKey;
        if (aRule.getLoadError() != null)
        {
            aCensus.offenders().add(aFile + "/" + id + ": load error: " + aRule.getLoadError());
        }
        else if (WildcardExpander.isTemplate(aRule))
        {
            aCensus.templates().add(id);
        }
        else if (aRule.getCheckExpr() != null)
        {
            aCensus.compiled().add(id);
        }
        else
        {
            aCensus.offenders().add(aFile + "/" + id + ": no checkExpr and not a template");
        }
    }
}
