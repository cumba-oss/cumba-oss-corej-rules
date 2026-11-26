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
 * The two exclusions are not enough (round R close, review-1 M2, 2026-11-06). A cursor-form reader
 * that also reads the field's terms ({@code var_codelist_coded_values("LIBRARY")}, or the codes) is
 * reported with that whole list too: the engine derives
 * {@code library_variable_codelist_coded_values} from the read, so it is in the effective
 * {@code Output_Variables} whatever the author lists (measured on a {@code COREJ-CDASH-4254} SEX
 * finding: {@code [F, INTERSEX, M, U]} beside the field; the effective-OV golden). So such a reader
 * also excludes {@code !library_variable_codelist_coded_values} (and
 * {@code !library_variable_codelist_coded_codes} where it reads the codes), and it names at least
 * one positive (non-{@code !}) entry, as the Q-E9-1 agenda row asks: never an empty or fully
 * excluded list.
 * </p>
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

    /** A cursor-form read of the field's term or code list (the whole-codelist keys). */
    private static final Pattern WHOLE_LIST_CALL = Pattern
            .compile("var_codelist_coded_(values|codes)\\s*\\(\\s*\"(?i:library)\"\\s*\\)");

    static final String EXCL_CODED_VALUES = "!library_variable_codelist_coded_values";

    static final String EXCL_CODED_CODES = "!library_variable_codelist_coded_codes";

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
    // 342 -> 99 (meta PLAN-bugfix-corej-rule-per-domain-copies A3, lane A3-FIN3, 2026-11-24): the
    // per-domain copy merge (R-4.33, Q607) folded the per-field readers into their survivors - the
    // 243 named-field readers that leave are all removed ids, every survivor still reads its
    // field by name (measured on the applied tree, the floor's policy).
    private static final int NAMED_FLOOR = 99;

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
     * The defect a rule carries, or {@code null}: a cursor-form reader must exclude both keys and
     * name at least one positive entry (an exclusion-only list falls back to the default
     * projection); a named-form reader must exclude neither (the engine derives neither).
     */
    static String defectOf(String aExpressions, List<String> aOutputVariables)
    {
        return defectOf(aExpressions, Map.of(), aOutputVariables);
    }


    /**
     * As {@link #defectOf(String, List)}, binding-aware (B1 round close, meta
     * PLAN-corej-cdisc-grounded-ports, 2026-11-22; {@code COREJ-SEND-7052}): a whole-list read in
     * the Check derives the library key, so the key's exclusion is owed; a whole-list read BOUND to
     * a name derives that name instead, so the bound name's exclusion ({@code !$name}) is owed and
     * the library key is not (the loader refuses it there: "names nothing the rule derives").
     */
    static String defectOf(String aCheck, Map<String, String> aBindings,
            List<String> aOutputVariables)
    {
        String aExpressions = aCheck + "\n" + String.join("\n", aBindings.values());
        Form form = formOf(aExpressions);
        boolean syn = aOutputVariables.contains(EXCL_SYNONYMS);
        boolean pref = aOutputVariables.contains(EXCL_PREF_TERMS);
        if ((form == Form.CURSOR || form == Form.BOTH) && (!syn || !pref))
        {
            return "reads the term lists per variable but Output_Variables lacks "
                    + (!syn ? EXCL_SYNONYMS : "") + (!syn && !pref ? " and " : "")
                    + (!pref ? EXCL_PREF_TERMS : "");
        }
        if (form == Form.CURSOR || form == Form.BOTH)
        {
            Matcher w = WHOLE_LIST_CALL.matcher(aCheck);
            while (w.find())
            {
                String excl = "values".equals(w.group(1)) ? EXCL_CODED_VALUES : EXCL_CODED_CODES;
                if (!aOutputVariables.contains(excl))
                {
                    return "reads the field's whole term or code list per variable but"
                            + " Output_Variables lacks " + excl
                            + " (the engine derives it: every finding carries the whole codelist)";
                }
            }
            for (Map.Entry<String, String> b : aBindings.entrySet())
            {
                if (WHOLE_LIST_CALL.matcher(b.getValue()).find()
                        && !aOutputVariables.contains("!" + b.getKey()))
                {
                    return "binds the field's whole term or code list per variable as " + b.getKey()
                            + " but Output_Variables lacks !" + b.getKey()
                            + " (the engine derives the bound name: every finding carries the whole"
                            + " codelist)";
                }
            }
        }
        if ((form == Form.CURSOR || form == Form.BOTH)
                && aOutputVariables.stream().allMatch(ov -> ov.startsWith("!")))
        {
            return "reads the term lists per variable but Output_Variables names no positive"
                    + " entry, so the finding falls back to the default projection (the whole"
                    + " codelist)";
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


    private static String checkOf(Map<String, Object> aDoc)
    {
        return aDoc.get("Check") instanceof Map<?, ?> c && c.get("expression") instanceof String e
                ? e
                : "";
    }


    private static Map<String, String> bindingsOf(Map<String, Object> aDoc)
    {
        Map<String, String> out = new TreeMap<>();
        if (aDoc.get("Bindings") instanceof List<?> bs)
        {
            for (Object b : bs)
            {
                if (b instanceof Map<?, ?> bm && bm.get("name") instanceof String n
                        && bm.get("expression") instanceof String e)
                {
                    out.put(n, e);
                }
            }
        }
        return out;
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
                String d = defectOf(checkOf(doc), bindingsOf(doc), outputVariablesOf(doc));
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
        // planted (review-1 M2): both exclusions but no positive entry — never a fully excluded
        // list
        assertTrue(defectOf(cursor, List.of(EXCL_SYNONYMS, EXCL_PREF_TERMS)) != null,
                "exclusion-only Output_Variables: must be flagged");
        assertTrue(defectOf(cursor, List.of(EXCL_SYNONYMS, EXCL_PREF_TERMS, "!$x")) != null,
                "exclusion-only Output_Variables: must be flagged");
        // planted (review-1 M2): a cursor reader of the whole term list that does not exclude it
        String cursorWithTerms = cursor
                + " and value() not in var_codelist_coded_values(\"LIBRARY\")";
        assertTrue(
                defectOf(cursorWithTerms,
                        List.of("library_variable_codelist", EXCL_SYNONYMS,
                                EXCL_PREF_TERMS)) != null,
                "whole term list derived and not excluded: must be flagged");
        assertTrue(
                defectOf(cursor + " and \"C1\" in var_codelist_coded_codes(\"library\")",
                        List.of("library_variable_codelist", EXCL_SYNONYMS,
                                EXCL_PREF_TERMS)) != null,
                "whole code list derived and not excluded: must be flagged");
        assertTrue(
                defectOf(cursorWithTerms,
                        List.of(EXCL_CODED_VALUES, EXCL_SYNONYMS, EXCL_PREF_TERMS)) != null,
                "every list excluded but no positive entry: must be flagged");
        assertEquals(null, defectOf(cursorWithTerms, List.of("library_variable_codelist",
                EXCL_CODED_VALUES, EXCL_SYNONYMS, EXCL_PREF_TERMS)));
        // B1 round close (meta PLAN-corej-cdisc-grounded-ports, 2026-11-22; COREJ-SEND-7052): a
        // whole-list read BOUND to a name derives that name, not the library key - the bound
        // name's exclusion is the conforming form (the loader refuses the library key there), and
        // a bound read left unexcluded is still flagged.
        Map<String, String> bound = Map.of("$cv", "var_codelist_coded_values(\"LIBRARY\")");
        assertEquals(null, defectOf(cursor, bound,
                List.of("library_variable_codelist", "!$cv", EXCL_SYNONYMS, EXCL_PREF_TERMS)));
        assertTrue(
                defectOf(cursor, bound,
                        List.of("library_variable_codelist", EXCL_SYNONYMS,
                                EXCL_PREF_TERMS)) != null,
                "bound whole term list not excluded: must be flagged");
        assertTrue(
                defectOf(cursorWithTerms, Map.of(),
                        List.of("library_variable_codelist", "!$cv", EXCL_SYNONYMS,
                                EXCL_PREF_TERMS)) != null,
                "an unbound whole-list read is not excused by an unrelated binding exclusion");
        // planted: a named-field reader that excludes a key it never derives
        assertTrue(defectOf(named, List.of(EXCL_SYNONYMS, EXCL_PREF_TERMS)) != null,
                "named form with the exclusions: must be flagged");
        // conforming shapes
        assertEquals(null, defectOf(cursor,
                List.of("variable_name", "variable_value", EXCL_SYNONYMS, EXCL_PREF_TERMS)));
        assertEquals(null,
                defectOf(cursor, List.of(EXCL_PREF_TERMS, "variable_name", EXCL_SYNONYMS)));
        assertEquals(null, defectOf(named, List.of()));
        assertEquals(null, defectOf("not empty(value())", List.of()));
    }
}
