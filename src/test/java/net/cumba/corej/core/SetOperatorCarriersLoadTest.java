package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * {@code PLAN-set-operator-computed-operand} SO-C1's named test — a <b>tripwire</b>, not a
 * red-first test: every shipped carrier of a set operator ({@code contains_all} /
 * {@code not contains_all} / {@code is_ordered_subset_of} / {@code is_not_ordered_subset_of}) loads
 * with no load error and installs a {@code checkExpr}, by id, so a narrowing of the operators'
 * admitted operand shapes (a column source, a bare accessor source with a {@code $} / accessor /
 * {@code split_by} required operand, a per-row {@code split_by(--SPEC, "/")} required operand, a
 * per-variable {@code var_vlm_origin_types*("DEFINE")} required operand, per-variable {@code $}
 * operands on both sides) names the rule it stopped. It was green at the pack's start HEAD before
 * the engine change and must stay green.
 *
 * <p>
 * The roster is EXACT (memory {@code count-pin-blind-to-rekey}): the ids are the
 * {@code grep -rl 'contains_all\|ordered_subset_of' rules-src} census of 2026-10-18 (35 rules (36
 * until 2026-11-03: CDISC-AD9704 left, PLAN-family-sheet-only-cleanup U1); the Define-XML corpus
 * carries none), so a carrier that disappears or appears is a roster edit with a cause, never a
 * silent count. None of the carriers is a wildcard template ({@link WildcardExpander#isTemplate});
 * the test asserts that too, because a template's expanded copies compile at the generation seam
 * and a load error there is not this test's to see. {@link #aRefusedCarrierIsNamed()} is the
 * planted control: the same classifier must report a carrier-shaped rule the engine refuses.
 * </p>
 */
class SetOperatorCarriersLoadTest
{

    /** The shipped carriers of a set operator, by id (census 2026-10-18, {@code rules-src}). */
    static final List<String> CARRIERS = List.of("CDISC-CG0014", "CDISC-CG0016", "CDISC-CG0330",
            "CDISC-CG0664", "CDISC-SEND-0012", "CDISC-SEND-0013", "CDISC-SEND-0048",
            "CDISC-SEND-0049", "CDISC-SEND-0056", "CDISC-SEND-0057", "CDISC-SEND-0057-A",
            "CDISC-SEND-0057-B", "CDISC-SEND-0111", "CDISC-SEND-0112.1", "CDISC-SEND-0129.1",
            "CDISC-SEND-0282", "CDISC-SEND-0393", "CDISC-SEND-0041", "DRAFT-900021", "DRAFT-900024",
            "FDA-CT2002-A", "FDA-SD0054", "FDA-SD0056", "FDA-SD0057", "FDA-SD0061", "FDA-SD1079",
            "FDA-SE0056", "FDA-SE0057", "PMDA-AD0047", "PMDA-AD0253", "PMDA-SD0054", "PMDA-SD0056",
            "PMDA-SD0057", "PMDA-SD0061", "PMDA-SD1079");

    @Test
    void everyShippedSetOperatorCarrierLoadsAndCompiles() throws IOException
    {
        Map<String, Rule> byId = new LinkedHashMap<>();
        List<Path> files;
        try (Stream<Path> s = Files.list(CorpusPaths.rules()))
        {
            files = s.filter(p -> p.getFileName().toString().startsWith("rules-")
                    && p.getFileName().toString().endsWith(".json")).sorted().toList();
        }
        assertTrue(!files.isEmpty(), "no rules-*.json package under " + CorpusPaths.rules());
        for (Path file : files)
        {
            RulePackage pkg = RulePackageLoader.load(file);
            for (Map.Entry<String, Rule> e : pkg.getRules().entrySet())
            {
                byId.putIfAbsent(e.getKey(), e.getValue());
            }
        }
        Set<String> missing = new TreeSet<>();
        List<String> offenders = new ArrayList<>();
        for (String id : CARRIERS)
        {
            Rule rule = byId.get(id);
            if (rule == null)
            {
                missing.add(id);
                continue;
            }
            offenders.addAll(classify(id, rule));
        }
        assertEquals(Set.of(), missing,
                "set-operator carriers absent from the built corpus (a retirement is a roster edit)");
        assertTrue(offenders.isEmpty(), "set-operator carrier(s) no longer load and compile ("
                + offenders.size() + "):\n" + String.join("\n", offenders));
    }


    @Test
    void aRefusedCarrierIsNamed() throws IOException
    {
        // ⛔ The planted control: a carrier-shaped rule the engine refuses must be reported by the
        // same classifier — here a quoted name as the contains source, the W8 R1 shape refusal
        // (`"AETERM"` is a string, never a column) that no admission of this plan removes. A
        // loading sibling proves the package itself loaded.
        String json = "{\"rules\":{" + rule("PLANT-OK", "not contains_all(AETERM, [\"A\"])") + ","
                + rule("PLANT-QUOTED", "not contains_all(\"AETERM\", [\"A\"])") + "}}";
        RulePackage pkg = RulePackageLoader.loadFromString(json);
        assertEquals(List.of(), classify("PLANT-OK", pkg.getRules().get("PLANT-OK")));
        List<String> refused = classify("PLANT-QUOTED", pkg.getRules().get("PLANT-QUOTED"));
        assertEquals(1, refused.size(), refused::toString);
        assertTrue(refused.get(0).startsWith("PLANT-QUOTED: load error: "), refused.get(0));
    }


    private static String rule(String aId, String aExpression)
    {
        return "\"" + aId + "\":{\"Core\":{\"Id\":\"" + aId
                + "\",\"Status\":\"Published\",\"Version\":\"1\"},"
                + "\"Description\":\"planted control\",\"Scope\":{\"Domains\":{\"Include\":[\"AE\"]}},"
                + "\"Check\":{\"expression\":\"" + aExpression.replace("\"", "\\\"") + "\"},"
                + "\"Outcome\":{\"Message\":\"planted control\"}}";
    }


    /** The reasons {@code aRule} is not a loading, compiled, non-template carrier (none = fine). */
    private static List<String> classify(String aId, Rule aRule)
    {
        List<String> out = new ArrayList<>();
        if (aRule == null)
        {
            out.add(aId + ": null rule");
            return out;
        }
        if (aRule.getLoadError() != null)
        {
            out.add(aId + ": load error: " + aRule.getLoadError());
        }
        else if (WildcardExpander.isTemplate(aRule))
        {
            out.add(aId + ": a wildcard template (its expanded copies compile at the generation"
                    + " seam, outside this tripwire)");
        }
        else if (aRule.getCheckExpr() == null)
        {
            out.add(aId + ": no checkExpr installed");
        }
        return out;
    }
}
