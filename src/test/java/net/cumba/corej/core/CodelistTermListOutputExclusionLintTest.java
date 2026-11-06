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
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * PACK L rule round R, item Q-E9-1 / E12-R1 (E12 code review M2, measured 2026-11-06): a rule that
 * reads the field codelist's term lists {@code var_codelist_term_synonyms("LIBRARY")} /
 * {@code var_codelist_term_pref_terms("LIBRARY")} in the <b>cursor form</b> (no variable name: the
 * per-variable rule, {@code value()} / {@code varname()}) carries an explicit
 * {@code Output_Variables} list that excludes both reported keys,
 * {@code !library_variable_codelist_term_synonyms} and
 * {@code !library_variable_codelist_term_pref_terms}. Without them the per-variable projection
 * ({@code RuleRunner.buildVariableViolation}) reports both lists on every finding: tens of
 * kilobytes per cell for UNIT, LOC or METHOD, which an xlsx report truncates at 32 767 characters
 * and a JSON report carries whole.
 *
 * <p>
 * The <b>named form</b> ({@code var_codelist_term_synonyms("CELOC", "LIBRARY")}, a row rule over
 * one field) derives neither key, and the engine refuses an exclusion of a key it never derives (a
 * load error: <i>"names nothing the rule derives"</i>). So the named form must <b>not</b> carry the
 * exclusions, and this lint pins that half too: a rule moved from one form to the other without its
 * {@code Output_Variables} following reds here rather than at load or in a report.
 * </p>
 *
 * <p>
 * Reads the authored view ({@code rules-src/checks}). ⚠ A lint that finds no reader proves nothing,
 * so the populations carry floors ({@link #CURSOR_FLOOR}, {@link #NAMED_FLOOR}), and
 * {@link #plantedControlsAreFlagged()} runs the classifier over planted rule texts, one per defect
 * it must catch (the sensitivity arm).
 * </p>
 */
class CodelistTermListOutputExclusionLintTest
{

    private static final Path CHECKS_DIR = Path.of("rules-src", "checks");

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    static final String EXCL_SYNONYMS = "!library_variable_codelist_term_synonyms";

    static final String EXCL_PREF_TERMS = "!library_variable_codelist_term_pref_terms";

    /** A call of one of the two accessors with its argument list (no nested parentheses inside). */
    private static final Pattern CALL = Pattern
            .compile("var_codelist_term_(?:synonyms|pref_terms)\\s*\\(([^()]*)\\)");

    /** The cursor form: the level literal alone (any letter case). */
    private static final Pattern CURSOR_ARGS = Pattern.compile("\\s*\"(?i:library)\"\\s*");

    /**
     * Round R (lane Q, 2026-11-06): {@code COREJ-CDASH-4254} and its INFO twin
     * {@code COREJ-CDASH-6000}. A floor, not an equality: a later rule may read the lists per
     * variable.
     */
    private static final int CURSOR_FLOOR = 2;

    /**
     * Round R (lane Q, 2026-11-06): the 171 gated CDASH per-field CT entries and their 171 INFO
     * twins.
     */
    private static final int NAMED_FLOOR = 342;

    /**
     * How a rule reads the term lists: not at all, per variable (cursor), per named field, or both.
     */
    enum Form
    {
        NONE, CURSOR, NAMED, BOTH
    }

    static Form formOf(String aText)
    {
        boolean cursor = false;
        boolean named = false;
        Matcher m = CALL.matcher(aText);
        while (m.find())
        {
            if (CURSOR_ARGS.matcher(m.group(1)).matches())
            {
                cursor = true;
            }
            else
            {
                named = true;
            }
        }
        if (cursor && named)
        {
            return Form.BOTH;
        }
        return cursor ? Form.CURSOR : named ? Form.NAMED : Form.NONE;
    }


    /**
     * The defect a rule carries, or {@code null}: a cursor-form reader must exclude both keys; a
     * named-form reader must exclude neither (the engine derives neither).
     */
    static String defectOf(String aExpressions, List<String> aOutputVariables)
    {
        Form form = formOf(aExpressions);
        boolean syn = aOutputVariables.contains(EXCL_SYNONYMS);
        boolean pref = aOutputVariables.contains(EXCL_PREF_TERMS);
        if ((form == Form.CURSOR || form == Form.BOTH) && (!syn || !pref))
        {
            return "reads the term lists per variable but Output_Variables lacks "
                    + (!syn ? EXCL_SYNONYMS : "") + (!syn && !pref ? " and " : "")
                    + (!pref ? EXCL_PREF_TERMS : "");
        }
        if (form == Form.NAMED && (syn || pref))
        {
            return "reads the term lists of a named field, which derives neither key, but"
                    + " Output_Variables excludes one (a load error)";
        }
        return null;
    }


    @SuppressWarnings("unchecked")
    private static String expressionsOf(Map<String, Object> aDoc)
    {
        StringBuilder sb = new StringBuilder();
        if (aDoc.get("Check") instanceof Map<?, ?> c && c.get("expression") instanceof String e)
        {
            sb.append(e).append('\n');
        }
        if (aDoc.get("Bindings") instanceof List<?> bs)
        {
            for (Object b : bs)
            {
                if (b instanceof Map<?, ?> bm && bm.get("expression") instanceof String e)
                {
                    sb.append(e).append('\n');
                }
            }
        }
        return sb.toString();
    }


    private static List<String> outputVariablesOf(Map<String, Object> aDoc)
    {
        List<String> out = new ArrayList<>();
        if (aDoc.get("Outcome") instanceof Map<?, ?> o
                && o.get("Output_Variables") instanceof List<?> ovs)
        {
            for (Object ov : ovs)
            {
                out.add(String.valueOf(ov));
            }
        }
        return out;
    }


    @Test
    @SuppressWarnings("unchecked")
    void termListReadersCarryTheExclusionsTheirFormNeeds() throws IOException
    {
        Map<String, String> defects = new TreeMap<>();
        int cursor = 0;
        int named = 0;
        try (Stream<Path> walk = Files.walk(CHECKS_DIR))
        {
            for (Path p : walk.filter(x -> x.toString().endsWith(".yaml")).sorted().toList())
            {
                Map<String, Object> doc = YAML.readValue(p.toFile(), Map.class);
                String text = expressionsOf(doc);
                Form form = formOf(text);
                if (form == Form.CURSOR || form == Form.BOTH)
                {
                    cursor++;
                }
                if (form == Form.NAMED || form == Form.BOTH)
                {
                    named++;
                }
                String d = defectOf(text, outputVariablesOf(doc));
                if (d != null)
                {
                    defects.put(CHECKS_DIR.relativize(p).toString(), d);
                }
            }
        }
        assertTrue(cursor >= CURSOR_FLOOR, "per-variable readers of the term lists: " + cursor
                + " < floor " + CURSOR_FLOOR + " (a broken walk or a lost rule passes vacuously)");
        assertTrue(named >= NAMED_FLOOR, "named-field readers of the term lists: " + named
                + " < floor " + NAMED_FLOOR + " (a broken walk or a lost rule passes vacuously)");
        assertEquals(Map.of(), defects, "rules whose Output_Variables do not fit how they read the"
                + " codelist term lists (E12 code review M2)");
    }


    /** The sensitivity arm: each planted defect is flagged, and each conforming shape is not. */
    @Test
    void plantedControlsAreFlagged()
    {
        String cursor = "(var_codelist_extensible(\"LIBRARY\") == false or value() in"
                + " var_codelist_term_synonyms(\"LIBRARY\") or value() in"
                + " var_codelist_term_pref_terms(\"library\")) and not empty(value())";
        String named = "var_codelist_extensible(\"CELOC\", \"LIBRARY\") == true and CELOC not in"
                + " var_codelist_term_synonyms(\"CELOC\", \"LIBRARY\")";
        assertEquals(Form.CURSOR, formOf(cursor));
        assertEquals(Form.NAMED, formOf(named));
        assertEquals(Form.NONE, formOf("value() not in var_codelist_coded_values(\"LIBRARY\")"));
        // planted: a per-variable reader without the exclusions, or with one of the two
        assertTrue(defectOf(cursor, List.of()) != null, "no Output_Variables: must be flagged");
        assertTrue(defectOf(cursor, List.of(EXCL_SYNONYMS)) != null, "one exclusion only");
        assertTrue(defectOf(cursor, List.of(EXCL_PREF_TERMS, "!$x")) != null, "one exclusion only");
        // planted: a named-field reader that excludes a key it never derives
        assertTrue(defectOf(named, List.of(EXCL_SYNONYMS, EXCL_PREF_TERMS)) != null,
                "named form with the exclusions: must be flagged");
        // conforming shapes
        assertEquals(null, defectOf(cursor, List.of(EXCL_SYNONYMS, EXCL_PREF_TERMS)));
        assertEquals(null, defectOf(named, List.of()));
        assertEquals(null, defectOf("not empty(value())", List.of()));
    }
}
