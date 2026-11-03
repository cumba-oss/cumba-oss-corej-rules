package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * {@code ct_class_terms(…, instrument=…)} answers the <b>empty list</b> for a record whose
 * instrument has no list — a missing {@code --CAT}, a sponsor instrument, the CT irregularity
 * {@code FACT-ICM V4} ({@code PLAN-corej-engine-sdtm-increment-gaps} ENG-D3 / ENG-D4). An unguarded
 * {@code X not in …} FIRES on that empty list, so every such membership must be guarded by the
 * list-emptiness form {@code not empty($b)} (unit-1 review (i) M1). Two shapes are refused:
 *
 * <ul>
 * <li>an inline {@code not in ct_class_terms(…, instrument=…)} — no binding to guard;</li>
 * <li>a binding {@code $b} over the instrument form that a Check reads with {@code not in $b}
 * without a {@code not empty($b)} anywhere in the Check.</li>
 * </ul>
 *
 * <p>
 * The authored corpus holds no instrument form yet (the gap increment's QS / FT rows add the
 * first), so the lint is proven non-vacuous on synthetic rules, red and clean, before it reads the
 * corpus.
 * </p>
 */
class InstrumentListGuardLintTest
{

    private static final Path CHECKS_DIR = Path.of("rules-src", "checks");

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private static final Pattern INSTRUMENT_CALL = Pattern
            .compile("ct_class_terms\\s*\\([^)]*\\binstrument\\s*=");

    private static final Pattern INLINE_NOT_IN = Pattern
            .compile("not\\s+in\\s+ct_class_terms\\s*\\([^)]*\\binstrument\\s*=");

    @Test
    void theAuthoredCorpusGuardsEveryInstrumentMembership() throws IOException
    {
        List<String> violations = new ArrayList<>();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(CHECKS_DIR))
        {
            files = walk.filter(p -> p.getFileName().toString().endsWith(".yaml")).sorted()
                    .toList();
        }
        assertTrue(files.size() > 1000, "the corpus walk found " + files.size() + " rules");
        for (Path file : files)
        {
            violations.addAll(check(file.toString(), Files.readString(file)));
        }
        assertEquals(List.of(), violations);
    }


    @Test
    void aGuardedBindingIsClean() throws IOException
    {
        assertEquals(List.of(), check("ok", rule(
                "ct_class_terms(ct_class=\"Questionnaire\", ct_role=\"Test Code\", instrument=QSCAT)",
                "not empty($tc) and QSTESTCD not in $tc")));
        // the aggregate form is no instrument form: an empty answer there is the CC1 contract
        assertEquals(List.of(),
                check("agg",
                        rule("ct_class_terms(ct_class=\"Questionnaire\", ct_role=\"Test Code\")",
                                "QSTESTCD not in $tc")));
    }


    @Test
    void anUnguardedBindingAndAnInlineFormAreRed() throws IOException
    {
        List<String> unguarded = check("R1", rule(
                "ct_class_terms(ct_class=\"Questionnaire\", ct_role=\"Test Code\", instrument=QSCAT)",
                "QSTESTCD not in $tc"));
        assertEquals(1, unguarded.size(), unguarded.toString());
        assertTrue(unguarded.get(0).contains("$tc"), unguarded.get(0));
        List<String> inline = check("R2", rule("upper(\"a\")",
                "QSTESTCD not in ct_class_terms(ct_class=\"Questionnaire\", ct_role=\"Test Code\","
                        + " instrument=QSCAT)"));
        assertEquals(1, inline.size(), inline.toString());
        assertTrue(inline.get(0).contains("inline"), inline.get(0));
    }


    /** The lint over one rule file's text. */
    static List<String> check(String aName, String aYaml) throws IOException
    {
        Map<?, ?> rule = YAML.readValue(aYaml, Map.class);
        List<String> checkTexts = new ArrayList<>();
        strings(rule.get("Check"), checkTexts);
        List<String> out = new ArrayList<>();
        for (String text : checkTexts)
        {
            if (INLINE_NOT_IN.matcher(text).find())
            {
                out.add(aName + ": inline 'not in ct_class_terms(…, instrument=…)' — bind it and"
                        + " guard with not empty($b)");
            }
        }
        if (rule.get("Bindings") instanceof List<?> bindings)
        {
            for (Object b : bindings)
            {
                if (b instanceof Map<?, ?> m && m.get("name") instanceof String name
                        && m.get("expression") instanceof String expr
                        && INSTRUMENT_CALL.matcher(expr).find())
                {
                    Pattern notIn = Pattern.compile("not\\s+in\\s+" + Pattern.quote(name) + "\\b");
                    Pattern guard = Pattern
                            .compile("not\\s+empty\\s*\\(\\s*" + Pattern.quote(name) + "\\s*\\)");
                    boolean read = checkTexts.stream().anyMatch(t -> notIn.matcher(t).find());
                    boolean guarded = checkTexts.stream().anyMatch(t -> guard.matcher(t).find());
                    if (read && !guarded)
                    {
                        out.add(aName + ": 'not in " + name
                                + "' over ct_class_terms(…, instrument=…)" + " without not empty("
                                + name + ") — the empty list fires");
                    }
                }
            }
        }
        return out;
    }


    private static void strings(Object aNode, List<String> aOut)
    {
        if (aNode instanceof String s)
        {
            aOut.add(s);
        }
        else if (aNode instanceof Map<?, ?> m)
        {
            m.values().forEach(v -> strings(v, aOut));
        }
        else if (aNode instanceof List<?> l)
        {
            l.forEach(v -> strings(v, aOut));
        }
    }


    private static String rule(String aBinding, String aCheck) throws IOException
    {
        return YAML.writeValueAsString(Map.of("Core", Map.of("Id", "X"), "Bindings",
                List.of(Map.of("name", "$tc", "expression", aBinding)), "Check",
                Map.of("expression", aCheck)));
    }
}
