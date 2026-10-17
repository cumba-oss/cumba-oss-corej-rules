package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.cumba.corej.core.expr.CheckExpressionParser;
import net.cumba.corej.core.expr.ExpressionPrinter;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.expr.convert.BindingInliner;
import net.cumba.corej.core.model.Rule;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-binding-substitutability} §6 (1), runbook W1a BS0 — the <b>corpus census</b>: every
 * shipped rule with bindings is loaded a second time with every binding inlined by
 * {@link BindingInliner#inline(Expr, Rule)} into the Check, the Precondition and the later bindings
 * (the bindings themselves stay declared, so {@code Output_Variables} keep their names), and the
 * inlined rule must load exactly as the original does — clean. D3 / D16 (G1): a binding is only a
 * name for its expression. A rule whose inlined form earns a load error is a row of
 * {@link #EXPECTED}, an EXACT roster by rule id and reason (memory
 * {@code count-pin-blind-to-rekey}): the declared exceptions stay (C15, a per-variable binding is a
 * cursor, not substitutable by construction); the gaps the W1a units BS1–BS3 widen leave with those
 * units; a new row is a new candidate for the plan's §3 table.
 *
 * <p>
 * Non-vacuity, on every run: a synthetic rule whose binding is a per-variable call is seen by the
 * same collector (its inlined form is the C15 refusal), every package is walked
 * ({@link #PACKAGE_COUNT} as the sibling censuses) and the number of rules with bindings clears a
 * floor.
 * </p>
 */
class BindingSubstitutabilityCorpusCensusTest
{

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** The generated corpus has EXACTLY this many packages (as the sibling censuses pin). */
    private static final int PACKAGE_COUNT = 47;

    /** Floor of rules with bindings the census must have inlined — the corpus was walked. */
    private static final int BOUND_RULES_FLOOR = 500;

    /**
     * The recorded rows {@code <rule id> | <reason>} — measured at clone HEAD after W1a U3
     * (2026-10-07), classified against {@code PLAN-binding-substitutability} §3:
     * <ul>
     * <li><b>C15 — declared exception (Q5):</b> CDISC-AD0002 / AD0034 / AD0035 / AD0085 / AD0199 /
     * AD0590 bind {@code cross_dataset_variable_metadata(…)}, a per-variable map that IS the rule's
     * cursor; inline it is refused by {@code rejectInlinePerVariableCalls}. Stays. (CDISC-AD0086
     * left the shipped population 2026-10-17: parked by rule round 2026-10-15-b, catalog queue T12
     * R-53. AD0034 / AD0035 joined the same day: they read the ADSL data type for their ADSL-copy
     * exception, catalog T14.)</li>
     * <li><b>C4 — LEFT with W1a BS2 (splice slots, ruled Q1 / Q2):</b> CDISC-CG0562 ({@code
     * record_count(group=[…, $TIMING_VARIABLES])}), FDA-SD1117 / PMDA-SD1117 ({@code
     * is_unique_set([…, $natural_key])}), PMDA-SD1152 ({@code is_unique_set([STUDYID,
     * $define_key_variables])}) — until BS2 the {@code $} member spliced while its expression
     * written as the member was {@code PARAMETER_TYPE} (G3 arm) or the {@code record_count}
     * reader's "plain column reference"; since BS2 a dataset-level expression of names splices
     * exactly as the {@code $} member does ({@code GroupSplice.Member}).</li>
     * <li><b>LEFT with W1b SH (coordinator D21), was a BS0 candidate:</b> CDISC-CG0022 — {@code
     * shares_no_elements_with} took its operand as a {@code $}-reference only ("requires a
     * reference name operand"), so the binding {@code $relrec_links_lnkid} had no native form once
     * its operands were inlined; since SH the expression a binding holds is admitted in place, as a
     * dataset-level value evaluated once, and the row is gone.</li>
     * <li><b>PACK I E2 (PI-C3, 2026-10-17) — a gap made VISIBLE, not created:</b> 31 rules whose
     * {@code contains_all} / {@code not contains_all} source or {@code is_ordered_subset_of} name
     * operand is a binding holding an expression (a literal list, {@code upper(…)}, {@code
     * minus(…)}, {@code codelist_terms(…)}, {@code dataset_names()}, {@code distinct(…)}). The set
     * operators compile a {@code $}-reference (or a list-valued {@code var_*} accessor) only, so
     * the inlined form never had a native compile: before E2 it loaded silently with no check and
     * ERRORED at run, which this load-time census could not see; since E2 it is the load error
     * {@code COMPUTED_SET_OPERAND}, whose message advises exactly the bound form these rules use.
     * Candidates for {@code PLAN-binding-substitutability} §3 (a native in-place source would
     * remove them).</li>
     * <li><b>PACK I E6 (PI-Q5 (a), 2026-10-17) — a gap made VISIBLE, not created:</b>
     * CDISC-SEND-0112.1 binds the one-element lists {@code $derived} / {@code $send_derived} as
     * {@code contains_all}'s required operand. Inlined, the operand is a list literal, which the
     * compiler refuses ("a list literal is not a scalar operand"): before E6 the inlined form
     * loaded with no check and ERRORED at run, invisible to this load-time census; since E6 a
     * non-template Check the compiler refuses is a load error. Candidate for
     * {@code PLAN-binding-substitutability} §3, as the E2 rows.</li>
     * </ul>
     */
    private static final Set<String> EXPECTED = new TreeSet<>(Set.of(
            "CDISC-AD0002 | cross_dataset_variable_metadata answers one value per variable and is read only through a binding: that binding is the rule's variable cursor",
            "CDISC-AD0034 | cross_dataset_variable_metadata answers one value per variable and is read only through a binding: that binding is the rule's variable cursor",
            "CDISC-AD0035 | cross_dataset_variable_metadata answers one value per variable and is read only through a binding: that binding is the rule's variable cursor",
            "CDISC-AD0085 | cross_dataset_variable_metadata answers one value per variable and is read only through a binding: that binding is the rule's variable cursor",
            "CDISC-AD0199 | cross_dataset_variable_metadata answers one value per variable and is read only through a binding: that binding is the rule's variable cursor",
            "CDISC-AD0590 | cross_dataset_variable_metadata answers one value per variable and is read only through a binding: that binding is the rule's variable cursor",
            // PACK I E2 (PI-C3): a set operator's source written in place (see above)
            "CDISC-AD9704 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "CDISC-CG0014 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "CDISC-CG0016 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "CDISC-CG0330 | stage A: COMPUTED_SET_OPERAND: is_ordered_subset_of's name operand must be a column or a $-binding, not minus(upper(get_column_order_from_dataset()), subtract=minus(upper(get_column_order_from_dataset",
            "CDISC-CG0664 | stage A: COMPUTED_SET_OPERAND: is_ordered_subset_of's name operand must be a column or a $-binding, not minus(upper(get_column_order_from_dataset()), subtract=minus(upper(get_column_order_from_dataset",
            "CDISC-SEND-0012 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "CDISC-SEND-0013 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "CDISC-SEND-0048 | stage A: COMPUTED_SET_OPERAND: is_ordered_subset_of's name operand must be a column or a $-binding, not minus(upper(get_column_order_from_dataset()), subtract=minus(upper(get_column_order_from_dataset",
            "CDISC-SEND-0056 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not codelist_terms(codelists=[\"SPEC\"], level=\"term\", returntype=\"value\") — bind",
            "CDISC-SEND-0057 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not codelist_terms(codelists=[\"LAT\"], level=\"term\", returntype=\"value\") — bind",
            "CDISC-SEND-0057-A | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not codelist_terms(codelists=[\"DIR\"], level=\"term\", returntype=\"value\") — bind",
            "CDISC-SEND-0057-B | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not codelist_terms(codelists=[\"PORTOT\"], level=\"term\", returntype=\"value\") — bi",
            // PACK I E6 (PI-Q5 (a)): a list literal written in place of a bound required operand
            "CDISC-SEND-0112.1 | [CDISC-SEND-0112.1] Check: the Check has no native expression form: a list literal is not a scalar operand",
            "CDISC-SEND-0111 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not [\"Collected\", \"CRF\", \"eDT\", \"COLLECTED\", \"NOT AVAILABLE\", \"Not Available\"]",
            "CDISC-SEND-0129.1 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not [\"Collected\", \"CRF\", \"eDT\", \"COLLECTED\", \"NOT AVAILABLE\", \"Not Available\",",
            "CDISC-SEND-0282 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not codelist_terms(codelists=[\"SPEC\"], level=\"term\", returntype=\"value\") — bind",
            "CDISC-SEND-0393 | stage A: COMPUTED_SET_OPERAND: is_ordered_subset_of's name operand must be a column or a $-binding, not minus(upper(get_column_order_from_dataset()), subtract=minus(upper(get_column_order_from_dataset",
            "CDISC-SEND-9449 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(var_codelist_coded_values(\"LIBRARY\")) — bind it first:",
            "FDA-SD0054 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "FDA-SD0056 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "FDA-SD0057 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "FDA-SD0061 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not dataset_names() — bind it first:",
            "FDA-SD1079 | stage A: COMPUTED_SET_OPERAND: is_ordered_subset_of's name operand must be a column or a $-binding, not minus(upper(get_column_order_from_dataset()), subtract=minus(upper(get_column_order_from_dataset",
            "FDA-SE0056 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "FDA-SE0057 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "PMDA-AD0047 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "PMDA-AD0253 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not distinct([STUDYID, USUBJID, AESEQ]) — bind it first:",
            "PMDA-SD0054 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "PMDA-SD0056 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "PMDA-SD0057 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not upper(get_column_order_from_dataset()) — bind it first:",
            "PMDA-SD0061 | stage A: COMPUTED_SET_OPERAND: contains_all's source list must be a column, a $-binding or a list-valued var_* accessor, not dataset_names() — bind it first:",
            "PMDA-SD1079 | stage A: COMPUTED_SET_OPERAND: is_ordered_subset_of's name operand must be a column or a $-binding, not minus(upper(get_column_order_from_dataset()), subtract=minus(upper(get_column_order_from_dataset"));

    @Test
    void everyShippedRuleLoadsAlikeWithItsBindingsInlined() throws Exception
    {
        // NON-VACUITY: a per-variable binding (C15) inlined is the cursor refusal.
        Set<String> control = new TreeSet<>();
        ObjectNode controlRule = (ObjectNode) MAPPER.readTree("{\"Core\":{\"Id\":\"BS0-CTRL\"},"
                + "\"Bindings\":[{\"name\":\"$v\",\"expression\":"
                + "\"cross_dataset_variable_metadata(\\\"label\\\", domain=\\\"DM\\\")\"}],"
                + "\"Check\":{\"expression\":\"not empty($v)\"},\"Outcome\":{\"Message\":\"m\"}}");
        Rule original = load("c", controlRule);
        assertNull(original.getLoadError(),
                "the control's bound form loads: " + original.getLoadError());
        census("c", controlRule, original, control);
        assertEquals(1, control.size(),
                "the control must be seen — else the census proves nothing: " + control);
        assertTrue(control.iterator().next().startsWith("BS0-CTRL | "), control.toString());

        List<Path> packages;
        try (Stream<Path> files = Files.list(CorpusPaths.rules()))
        {
            packages = files.filter(p -> p.getFileName().toString().startsWith("rules-")
                    && p.toString().endsWith(".json")).sorted().toList();
        }
        assertEquals(PACKAGE_COUNT, packages.size(), "the generated corpus is complete");
        Set<String> rows = new TreeSet<>();
        int bound = 0;
        for (Path pkg : packages)
        {
            Map<String, Rule> loaded = RulePackageLoader.load(pkg).getRules();
            JsonNode rules = MAPPER.readTree(pkg.toFile()).get("rules");
            for (Map.Entry<String, JsonNode> e : rules.properties())
            {
                JsonNode bindings = e.getValue().get("Bindings");
                if (bindings == null || !bindings.isArray() || bindings.isEmpty())
                {
                    continue;
                }
                Rule rule = loaded.get(e.getKey());
                assertNotNull(rule, e.getKey() + " in " + pkg);
                if (rule.getLoadError() != null)
                {
                    continue; // the sibling census asserts there is none
                }
                bound++;
                census(e.getKey(), (ObjectNode) e.getValue(), rule, rows);
            }
        }
        assertTrue(bound >= BOUND_RULES_FLOOR, "rules with bindings inlined: " + bound);
        assertEquals(EXPECTED, rows, () -> "the corpus substitutability census moved (D3 / D16):\n"
                + String.join("\n", rows));
    }


    /** Loads {@code node} with every binding inlined and records a load error as a row. */
    private static void census(String key, ObjectNode node, Rule rule, Set<String> rows)
        throws Exception
    {
        ObjectNode inlined = node.deepCopy();
        for (String section : List.of("Check", "Precondition"))
        {
            JsonNode s = inlined.get(section);
            if (s != null)
            {
                rewrite(s, rule);
            }
        }
        for (JsonNode b : (ArrayNode) inlined.get("Bindings"))
        {
            rewrite(b, rule);
        }
        Rule reloaded = load(key, inlined);
        String error = reloaded.getLoadError();
        if (error != null)
        {
            rows.add(rule.effectiveId() + " | " + reason(error));
        }
    }


    /** Every {@code "expression"} string under {@code node}, replaced by its inlined print. */
    private static void rewrite(JsonNode node, Rule rule)
    {
        if (node instanceof ObjectNode o)
        {
            JsonNode expression = o.get("expression");
            if (expression != null && expression.isTextual())
            {
                Expr parsed = CheckExpressionParser.parse(expression.asText());
                Expr inlined = BindingInliner.inline(parsed, rule);
                if (inlined != null && inlined != parsed)
                {
                    o.put("expression", ExpressionPrinter.print(inlined));
                }
            }
            for (Iterator<JsonNode> it = o.elements(); it.hasNext();)
            {
                rewrite(it.next(), rule);
            }
        }
        else if (node instanceof ArrayNode a)
        {
            for (JsonNode item : a)
            {
                rewrite(item, rule);
            }
        }
    }


    /** The error's reason without the printed expression — the roster key stays stable. */
    private static String reason(String error)
    {
        String head = error.split("\n", 2)[0];
        int cut = head.length();
        for (String opener : List.of("`", " ("))
        {
            int at = head.indexOf(opener, 40);
            if (at > 0)
            {
                cut = Math.min(cut, at);
            }
        }
        return head.substring(0, Math.min(cut, 200)).strip();
    }


    private static Rule load(String key, ObjectNode node) throws Exception
    {
        ObjectNode rules = MAPPER.createObjectNode();
        rules.set(key, node);
        ObjectNode pkg = MAPPER.createObjectNode();
        // through set(…): the corpus path guard reads it as the rules MAP, not a directory
        pkg.set("rules", rules);
        Rule loaded = RulePackageLoader.loadFromString(MAPPER.writeValueAsString(pkg)).getRules()
                .get(key);
        assertNotNull(loaded, "the rule parses: " + key);
        return loaded;
    }
}
