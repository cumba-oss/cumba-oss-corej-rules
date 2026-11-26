package net.cumba.corej.core.ruletestsuites;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.census.CheckSpelling;
import net.cumba.corej.core.census.PerDomainCopyCensus;
import net.cumba.corej.core.census.PerDomainCopyCensus.CopySet;
import net.cumba.corej.core.census.PerDomainCopyCensus.SetClass;
import net.cumba.corej.core.exec.RuleSpecialiser;
import net.cumba.corej.core.expr.ExpressionPrinter;
import net.cumba.corej.core.model.CheckCondition;
import net.cumba.corej.core.model.CheckConditionExpression;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import net.cumba.datatable.view.OverlayDataTable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The proof behind the per-domain copy census's spelling normal form (meta
 * {@code PLAN-bugfix-corej-rule-per-domain-copies} 3.2; RV-MRGb HIGH-1, CL-MRG MED-1;
 * {@link CheckSpelling}): a member the census keys into a set only through a rewrite answers
 * <b>alike on the engine</b> under the Check the merge gives it.
 *
 * <h2>Arm A — each member under its survivor's Check, on the member's data</h2>
 * <p>
 * The merge writes the survivor's own Check, neutralised ({@code --}), into the one rule
 * ({@code PerDomainCopyMerge}), and the engine specialises it at each dataset. So for every member
 * of a census set the merge folds ({@code UNION}, {@code SEV-SPLIT}, {@code NEAR}) whose neutral
 * Check is not the survivor's neutral Check as printed, the member's packaged rule runs twice on
 * the member's own scenarios — with its Check as written, and with the survivor's neutral Check
 * ({@link PerDomainCopyCensus#neutralCheck}) — both specialised at the member's own domain by the
 * engine's specialiser ({@code RuleSpecialiser}, as the census decides a copy), so a {@code --}
 * name read through the DOMAIN cell never stands in for a spelling difference. A set whose Check
 * carries a domain literal is the rewrite's (3.7), not a substitution, and is left out. A compared
 * pair that runs one Check twice is a failure, and every pair whose Checks differ in operand order
 * must have run (CL-MRG MED-1: a member respelled into its own order compared one rule with
 * itself).
 * </p>
 *
 * <h2>Arm B — a taken rewrite on a rule no set folds</h2>
 * <p>
 * Every Published COREJ rule outside arm A whose Check a taken negation rewrite changes (the
 * anchors {@code COREJ-SDTM-0068} and {@code COREJ-SDTM-0312}), and a stable sample of
 * {@value #ORDER_SAMPLE} whose NEUTRAL Check the taken order rewrite reorders (so the guard stays
 * armed once the merge has removed the sets): as written against its own neutral normal form. The
 * order claim is armed by both arms together: arm A's order pairs (none once the merge, R-4.33, has
 * folded every set whose members differ in operand order) and the sample, which must be full and
 * must have run, rule by rule (A3, lane A3-FIN3).
 * </p>
 *
 * <h2>Plants — ERROR, absent and missing included</h2>
 * <p>
 * Each scenario runs on its primary table and on plants of every column: a genuine missing on every
 * row, missing and {@code ""} alternating, the column removed (an absent column is a constant — the
 * never-null doctrine), {@code ""}, {@code "NOT DONE"} and other text, and the column's declared
 * type flipped with a non-blank value (the column-type gate's ERROR) — alone, with every other
 * column missing, with every other column populated, and with every other column removed: the
 * shapes under which {@code and} / {@code or} skip an operand ({@code ExprCompiler.compileAnd} /
 * {@code compileOr}: a skipped operand raises no ERROR). The whole outcome is compared, its ERROR
 * state and reason included ({@code DynamicColumnRespellingDifferentialTest.render}).
 * </p>
 * <p>
 * Built not to disarm itself: the arm-B anchors, every population rule must have scenarios, the
 * order pairs must exist and have run, the type plants must raise an ERROR somewhere, and a plant a
 * table refuses is counted, never dropped silently.
 * </p>
 */
class CheckSpellingEquivalenceGuardTest
{

    private static final Path RESOURCE_BASE = Path.of(System.getProperty("projectBasedir"))
            .resolve("src/test/resources/net/cumba/corej/core/ruletestsuites/corej");

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * {@code -Dcorej.spelling.probe=REWRITE,…}: probe other rewrites than the taken ones (the
     * measurement of a candidate before it is taken — e.g. {@code NOT_EQ,AND_OR_ORDER_ANY}, the
     * unrestricted order rewrite CL-MRG MED-1 refused); default {@link CheckSpelling#TAKEN}.
     */
    static final String PROBE_PROPERTY = "corej.spelling.probe";

    /**
     * {@code -Dcorej.spelling.probe.ids=ID,…}: restrict the run to these rule ids (a member of arm
     * A or a rule of arm B); the population floors are then not asserted.
     */
    static final String PROBE_IDS_PROPERTY = "corej.spelling.probe.ids";

    private static final java.util.regex.Pattern NAMED = java.util.regex.Pattern
            .compile("named=\\[([^\\]]*)\\]");

    /** The stable sample of Checks the order rewrite reorders (arm B). */
    private static final int ORDER_SAMPLE = 20;

    private static final List<String> PLANTED_TEXT = List.of("", "NOT DONE", "not done", "Y", "N",
            "X");

    /** The census classes the merge folds into the survivor's Check. */
    private static final Set<SetClass> FOLDED = Set
            .copyOf(EnumSet.of(SetClass.UNION, SetClass.SEV_SPLIT, SetClass.NEAR));

    private static final Set<CheckSpelling.Rewrite> ORDERS = Set.copyOf(
            EnumSet.of(CheckSpelling.Rewrite.AND_OR_ORDER, CheckSpelling.Rewrite.AND_OR_ORDER_ANY));

    private static final Set<CheckSpelling.Rewrite> NONE = Set.of();

    /**
     * One rule run twice.
     *
     * @param id
     *            the rule whose packaged form and scenarios run
     * @param survivor
     *            arm A: the survivor whose Check it takes; arm B: {@code null}
     * @param after
     *            the Check node of the second run
     * @param order
     *            whether the two Checks differ in operand order (report-order-only outcomes are
     *            then a movement, not a difference)
     */
    record Pair(String id, @Nullable String survivor, JsonNode after, boolean order)
    {

        String label()
        {
            return survivor == null ? id : id + ">" + survivor;
        }
    }

    @Test
    void eachMemberAnswersAlikeUnderTheCheckTheMergeGivesIt() throws IOException
    {
        Set<CheckSpelling.Rewrite> probed = probed();
        Set<CheckSpelling.Rewrite> negations = EnumSet.noneOf(CheckSpelling.Rewrite.class);
        negations.addAll(probed);
        negations.removeAll(ORDERS);
        Set<CheckSpelling.Rewrite> orders = EnumSet.noneOf(CheckSpelling.Rewrite.class);
        orders.addAll(probed);
        orders.retainAll(ORDERS);
        String only = System.getProperty(PROBE_IDS_PROPERTY, "");
        SortedMap<String, JsonNode> corpus = PerDomainCopyCensus
                .readCorpus(CorpusPaths.moduleDir());
        Map<String, ObjectNode> packages = new TreeMap<>();
        Map<String, JsonNode> checks = new TreeMap<>();
        List<String> differences = new ArrayList<>();
        try (Stream<Path> s = Files.list(CorpusPaths.rules()))
        {
            for (Path pkg : s.filter(p -> p.getFileName().toString().startsWith("rules-corej-")
                    && p.getFileName().toString().endsWith(".json")).sorted().toList())
            {
                ObjectNode root = (ObjectNode) JSON.readTree(pkg.toFile());
                packages.put(pkg.getFileName().toString(), root);
                root.get("rules").properties().forEach(e ->
                {
                    JsonNode check = e.getValue().get("Check");
                    if (check != null)
                    {
                        JsonNode was = checks.putIfAbsent(e.getKey(), check);
                        if (was != null && !was.equals(check))
                        {
                            differences.add(e.getKey() + ": its Check differs across packages");
                        }
                    }
                });
            }
        }

        // ---- arm A: each member under its survivor's neutral Check
        Map<String, List<Pair>> pairs = new TreeMap<>();
        Set<String> orderPairs = new TreeSet<>();
        for (CopySet set : PerDomainCopyCensus.census(corpus, probed).sets())
        {
            if (!FOLDED.contains(set.setClass()) || set.check().contains("<DOM>"))
            {
                continue; // a domain literal: the merge rewrites it first (3.7), no substitution
                          // claim
            }
            String survivor = set.ids().get(0);
            JsonNode ns0 = neutral(corpus, checks, survivor);
            for (String id : set.ids().subList(1, set.ids().size()))
            {
                JsonNode nm = neutral(corpus, checks, id);
                // A3-PREP: the census keys binding locals by position (alpha-equivalence) — the
                // survivor's Check is read with the member's own local names, which the member's
                // Bindings define
                JsonNode ns = ns0 == null || corpus.get(survivor) == null || corpus.get(id) == null
                        ? ns0
                        : PerDomainCopyCensus.localsAs(ns0, corpus.get(survivor), corpus.get(id));
                if (ns == null || nm == null)
                {
                    differences.add(id + ">" + survivor + ": no packaged Check");
                    continue;
                }
                if (printed(nm, NONE).equals(printed(ns, NONE)))
                {
                    continue; // one neutral Check: the merge changes nothing the engine runs
                }
                if (!printed(nm, probed).equals(printed(ns, probed)))
                {
                    differences.add(id + ">" + survivor + " (" + set.key()
                            + "): the census keys them alike, their Checks' normal forms differ");
                    continue;
                }
                boolean order = !printed(nm, negations).equals(printed(ns, negations));
                if (order)
                {
                    orderPairs.add(id + ">" + survivor);
                }
                if (selected(only, id))
                {
                    List<Pair> mine = pairs.computeIfAbsent(id, _ -> new ArrayList<>());
                    if (mine.stream().noneMatch(p -> survivor.equals(p.survivor())))
                    {
                        mine.add(new Pair(id, survivor, ns, order));
                    }
                }
            }
        }
        int armA = pairs.size();

        // ---- arm B: a taken rewrite on a rule no set folds (negations + an order sample)
        int sampled = 0;
        Set<String> armB = new TreeSet<>();
        Set<String> orderSample = new TreeSet<>();
        for (Map.Entry<String, JsonNode> e : checks.entrySet())
        {
            String id = e.getKey();
            JsonNode tree = corpus.get(id);
            JsonNode nm = neutral(corpus, checks, id);
            if (pairs.containsKey(id) || tree == null || nm == null || !selected(only, id)
                    || !"Published".equals(tree.path("Core").path("Status").asText()))
            {
                continue;
            }
            boolean negated = !printed(e.getValue(), negations).equals(printed(e.getValue(), NONE));
            boolean reordered = !orders.isEmpty() && !printed(nm, orders).equals(printed(nm, NONE));
            boolean sample = reordered && sampled < ORDER_SAMPLE
                    && Files.isDirectory(RESOURCE_BASE.resolve(id));
            if (negated || sample)
            {
                sampled += sample ? 1 : 0;
                if (sample)
                {
                    orderSample.add(id);
                }
                armB.add(id);
                pairs.put(id, List.of(new Pair(id, null, spell(nm, probed), reordered)));
            }
        }
        assertTrue(
                !negations.contains(CheckSpelling.Rewrite.NOT_EQ) || !only.isBlank()
                        || armB.containsAll(Set.of("COREJ-SDTM-0068", "COREJ-SDTM-0312")),
                "the measured arm-B anchors left the population — the rewrite or the read went"
                        + " blind: " + armB);
        assertTrue(!pairs.isEmpty(), "no rule carries a probed rewrite: the probe is blind");
        // ⚑ A3 (meta PLAN-bugfix-corej-rule-per-domain-copies, lane A3-FIN3, 2026-11-24): the
        // order claim's population is arm A's order pairs AND arm B's order sample. The merge
        // (R-4.33) leaves no census set whose members differ in operand order, so arm A's pairs
        // may be none; the sample is what keeps the claim armed, so it must be full and every
        // sampled rule must have RUN with its order differing (below) - before, a sampled rule was
        // never checked to have run, and the arming demanded arm-A pairs the merge removes.
        assertTrue(
                orders.isEmpty() || !only.isBlank()
                        || (sampled == ORDER_SAMPLE && orderSample.size() == ORDER_SAMPLE),
                "the order rewrite's population went blind: pairs " + orderPairs + ", sample "
                        + orderSample);

        // ---- packages: layer k holds each rule's k-th pair (a member of two sets runs twice)
        Path work = CorpusPaths.moduleDir().resolve("target").resolve("check-spelling");
        int layers = pairs.values().stream().mapToInt(List::size).max().orElse(0);
        List<Map<String, Map<String, Rule>>> before = new ArrayList<>();
        List<Map<String, Map<String, Rule>>> after = new ArrayList<>();
        List<String> identities = new ArrayList<>();
        for (int k = 0; k < layers; k++)
        {
            Path base = clean(work.resolve("base-" + k));
            Path respelled = clean(work.resolve("respelled-" + k));
            for (Map.Entry<String, ObjectNode> pkg : packages.entrySet())
            {
                ObjectNode keepBase = JSON.createObjectNode();
                ObjectNode keepAfter = JSON.createObjectNode();
                int layer = k;
                pkg.getValue().get("rules").properties().forEach(e ->
                {
                    List<Pair> mine = pairs.get(e.getKey());
                    if (mine == null || mine.size() <= layer)
                    {
                        return;
                    }
                    Pair p = mine.get(layer);
                    ObjectNode copy = ((ObjectNode) e.getValue()).deepCopy();
                    copy.set("Check", p.after());
                    keepBase.set(e.getKey(), e.getValue());
                    keepAfter.set(e.getKey(), copy);
                });
                if (!keepBase.isEmpty())
                {
                    write(pkg.getValue(), keepBase, base.resolve(pkg.getKey()));
                    write(pkg.getValue(), keepAfter, respelled.resolve(pkg.getKey()));
                }
            }
            before.add(AbstractRuleTestSuitesFactory.loadFamily(base, "corej"));
            after.add(AbstractRuleTestSuitesFactory.loadFamily(respelled, "corej"));
        }

        // ---- run
        List<String> withoutScenarios = new ArrayList<>();
        Tally tally = new Tally(differences);
        Set<String> ranOrderPairs = new TreeSet<>();
        for (List<Pair> list : pairs.values())
        {
            for (int k = 0; k < list.size(); k++)
            {
                Pair pair = list.get(k);
                Path dir = RESOURCE_BASE.resolve(pair.id());
                List<Path> files = Files.isDirectory(dir) ? scenarios(dir) : List.of();
                if (files.isEmpty())
                {
                    withoutScenarios.add(pair.label());
                }
                JsonNode tree = corpus.get(pair.id());
                String domain = tree == null ? null : PerDomainCopyCensus.singleDomain(tree);
                for (Path file : files)
                {
                    tally.scenarios++;
                    RuleTestScenario s = RuleTestCdt.load(file);
                    // both specialised at the member's own domain (RuleSpecialiser, the census's
                    // specialisation): the survivor's Check "specialised to that member", and the
                    // member as written (a no-op unless it is written with --) — so a -- read
                    // through
                    // the DOMAIN cell never stands in for a spelling difference
                    Rule a = RuleSpecialiser.specialise(
                            AbstractRuleTestSuitesFactory.resolveIn(before.get(k), s), null,
                            domain);
                    Rule b = RuleSpecialiser.specialise(
                            AbstractRuleTestSuitesFactory.resolveIn(after.get(k), s), null, domain);
                    OverlayDataTable primary = s.primaryTable();
                    String rel = pair.label() + " " + RESOURCE_BASE.relativize(file);
                    if (a == null || b == null || primary == null)
                    {
                        differences.add(rel + ": unresolved (" + (a == null) + ", " + (b == null)
                                + ", " + (primary == null) + ")");
                        continue;
                    }
                    if (checkText(a).equals(checkText(b)))
                    {
                        identities.add(rel);
                    }
                    if (pair.order())
                    {
                        ranOrderPairs.add(pair.label()); // arm A's pair or arm B's sampled rule
                    }
                    Run run = new Run(file, s, a, b, pair, tally);
                    run.compare(rel, primary);
                    plants(run, rel, primary);
                }
            }
        }
        String summary = "[check-spelling-equivalence] rewrites " + new TreeSet<>(probed)
                + "; arm A: " + armA + " member(s) under their survivor, order pairs " + orderPairs
                + "; arm B: " + armB + ", order sample " + orderSample + "; scenarios "
                + tally.scenarios + ", compared outcomes " + tally.compared + ", ERROR outcomes "
                + tally.errors + ", refused plants " + tally.refused
                + "; report-order-only outcomes " + tally.orderOnlyCount
                + " (the reported values' emission order follows the" + " Check) in arm A "
                + tally.orderOnlyA + ", arm B " + tally.orderOnlyB;
        System.out.println(summary);
        assertEquals(List.of(), identities,
                "a compared pair runs one Check twice — an identity proves nothing: " + summary);
        Set<String> missing = new TreeSet<>(orderPairs);
        missing.addAll(orderSample);
        missing.removeAll(ranOrderPairs);
        assertTrue(!only.isBlank() || missing.isEmpty(),
                "order pairs (arm A) or order-sample rules (arm B) that never ran on a scenario of"
                        + " their own: " + missing);
        assertEquals(List.of(), withoutScenarios,
                "population rules no scenario exercises, so nothing proves them: " + summary);
        assertTrue(tally.compared > 10 * tally.scenarios, "the plants ran: " + summary);
        assertTrue(tally.errors > 0,
                "no plant raised an ERROR: the type plants went blind: " + summary);
        assertEquals(List.of(), differences, summary);
    }


    private static boolean selected(String aOnly, String aId)
    {
        return aOnly.isBlank() || List.of(aOnly.split(",", -1)).contains(aId);
    }


    /** The plants of every column of the primary table (see the class comment). */
    private static void plants(Run aRun, String aLabel, OverlayDataTable aPrimary)
    {
        int columns = aPrimary.getMetaData().getColumnCount();
        Map<String, DataValueType> types = new LinkedHashMap<>();
        for (int col = 0; col < columns; col++)
        {
            types.put(aPrimary.getMetaData().getColumn(col).getName(),
                    aPrimary.getMetaData().getColumn(col).getType());
        }
        List<String> names = List.copyOf(types.keySet());
        for (String name : names)
        {
            List<String> others = names.stream().filter(n -> !n.equals(name)).toList();
            aRun.plant(aLabel + " " + name + "=MIS", aPrimary,
                    t -> fill(t, name, MissingValue.MIS));
            aRun.plant(aLabel + " " + name + "=MIS|\"\"", aPrimary, t -> alternate(t, name));
            aRun.plant(aLabel + " " + name + " removed", aPrimary, t -> t.removeColumn(name));
            for (String text : PLANTED_TEXT)
            {
                aRun.plant(aLabel + " " + name + "=\"" + text + "\"", aPrimary,
                        t -> fill(t, name, text));
            }
            DataValueType type = types.getOrDefault(name, DataValueType.STRING);
            aRun.plant(aLabel + " " + name + " type-flipped", aPrimary, t -> flip(t, name, type));
            aRun.plant(aLabel + " " + name + " type-flipped, others MIS", aPrimary, t ->
            {
                flip(t, name, type);
                others.forEach(n -> fill(t, n, MissingValue.MIS));
            });
            aRun.plant(aLabel + " " + name + " type-flipped, others populated", aPrimary, t ->
            {
                flip(t, name, type);
                others.forEach(n -> fill(t, n,
                        isNumeric(types.getOrDefault(n, DataValueType.STRING)) ? 1.0d : "X"));
            });
            aRun.plant(aLabel + " " + name + " type-flipped, others removed", aPrimary, t ->
            {
                flip(t, name, type);
                others.forEach(t::removeColumn);
            });
        }
    }

    /** The run's tallies. */
    private static final class Tally
    {

        private final List<String> differences;

        private int scenarios;

        private int compared;

        private int refused;

        private int orderOnlyCount;

        private int errors;

        private final Set<String> orderOnlyA = new TreeSet<>();

        private final Set<String> orderOnlyB = new TreeSet<>();

        Tally(List<String> aDifferences)
        {
            differences = aDifferences;
        }
    }


    /** One scenario's two rules. */
    private record Run(Path file, RuleTestScenario scenario, Rule base, Rule respelled, Pair pair,
            Tally tally)
    {

        void plant(String aLabel, OverlayDataTable aPrimary, Consumer<OverlayDataTable> aMutation)
        {
            OverlayDataTable planted = new OverlayDataTable(aPrimary);
            try
            {
                aMutation.accept(planted);
            }
            catch (RuntimeException e)
            {
                tally.refused++;
                return;
            }
            compare(aLabel, planted);
        }


        /**
         * Compares the two outcomes: equal whole outcomes pass; outcomes that differ ONLY in the
         * order the reported values are emitted pass for a pair whose Checks differ in operand
         * order — the derived Output_Variables follow the Check's reading order, and the finding
         * identity sorts them ({@code FindingIdentity.canonical}), so only the report's column
         * order moves (counted, and listed as a movement); anything else is a difference.
         */
        void compare(String aLabel, OverlayDataTable aPrimary)
        {
            String x = outcome(base, aPrimary, false);
            String y = outcome(respelled, aPrimary, false);
            tally.compared++;
            if (x.contains("errored=true"))
            {
                tally.errors++;
            }
            if (x.equals(y))
            {
                return;
            }
            if (pair.order()
                    && outcome(base, aPrimary, true).equals(outcome(respelled, aPrimary, true)))
            {
                tally.orderOnlyCount++;
                (pair.survivor() == null ? tally.orderOnlyB : tally.orderOnlyA).add(pair.label());
                return;
            }
            tally.differences.add(aLabel + ":\n  as written " + x + "  under the merge  " + y);
        }


        private String outcome(Rule aRule, OverlayDataTable aPrimary, boolean aCanonical)
        {
            try
            {
                ScenarioRunner.@Nullable EvalOutcome o = AbstractRuleTestSuitesFactory
                        .evaluateScenario(file, scenario, aRule, aPrimary);
                return aCanonical
                        ? namesSorted(DynamicColumnRespellingDifferentialTest.renderCanonical(o))
                        : DynamicColumnRespellingDifferentialTest.render(o);
            }
            catch (RuntimeException | AssertionError e)
            {
                return "THROWS " + e.getClass().getSimpleName() + ": " + e.getMessage() + "\n";
            }
        }
    }

    /** The rule's packaged Check with its domain prefix neutralised, as the merge writes it. */
    private static @Nullable JsonNode neutral(Map<String, JsonNode> aCorpus,
            Map<String, JsonNode> aChecks, String aId)
    {
        JsonNode check = aChecks.get(aId);
        JsonNode tree = aCorpus.get(aId);
        return check == null || tree == null ? null
                : PerDomainCopyCensus.neutralCheck(check, PerDomainCopyCensus.singleDomain(tree));
    }


    /** The Check (each level) of a rule as the engine runs it, printed — no rewrite. */
    private static String checkText(Rule aRule)
    {
        StringBuilder sb = new StringBuilder();
        if (aRule.getCheckLevels() != null && aRule.getCheckLevels().size() > 1)
        {
            aRule.getCheckLevels().forEach((severity, level) -> sb.append(severity).append('=')
                    .append(print(level.condition())).append(';'));
        }
        else
        {
            sb.append(print(aRule.getCheck()));
        }
        return sb.toString();
    }


    private static String print(@Nullable CheckCondition aCondition)
    {
        return aCondition instanceof CheckConditionExpression e ? ExpressionPrinter.print(e.expr())
                : String.valueOf(aCondition);
    }


    /** Every expression text of a Check node, each in the given normal form. */
    private static String printed(JsonNode aCheck, Set<CheckSpelling.Rewrite> aRewrites)
    {
        return spell(aCheck, aRewrites).toString();
    }


    private static Set<CheckSpelling.Rewrite> probed()
    {
        String p = System.getProperty(PROBE_PROPERTY, "");
        if (p.isBlank())
        {
            return CheckSpelling.TAKEN;
        }
        Set<CheckSpelling.Rewrite> out = EnumSet.noneOf(CheckSpelling.Rewrite.class);
        for (String r : p.split(",", -1))
        {
            out.add(CheckSpelling.Rewrite.valueOf(r.strip()));
        }
        return out;
    }


    private static JsonNode spell(JsonNode aNode, Set<CheckSpelling.Rewrite> aRewrites)
    {
        if (aNode instanceof ObjectNode o)
        {
            ObjectNode out = JSON.createObjectNode();
            o.properties().forEach(e -> out.set(e.getKey(),
                    "expression".equals(e.getKey()) && e.getValue().isTextual()
                            ? TextNode.valueOf(
                                    CheckSpelling.canonical(e.getValue().asText(), aRewrites))
                            : spell(e.getValue(), aRewrites)));
            return out;
        }
        return aNode;
    }


    private static Path clean(Path aDir) throws IOException
    {
        Files.createDirectories(aDir);
        try (Stream<Path> old = Files.list(aDir))
        {
            for (Path p : old.toList())
            {
                Files.delete(p);
            }
        }
        return aDir;
    }


    private static void write(ObjectNode aRoot, ObjectNode aRules, Path aOut) throws IOException
    {
        ObjectNode copy = aRoot.deepCopy();
        copy.set("rules", aRules);
        Files.writeString(aOut, JSON.writeValueAsString(copy), UTF_8);
    }


    private static List<Path> scenarios(Path aDir) throws IOException
    {
        try (Stream<Path> walk = Files.walk(aDir))
        {
            return walk.filter(p -> p.getFileName().toString().endsWith(".cdt"))
                    .filter(AbstractRuleTestSuitesFactory::hasShebang).sorted().toList();
        }
    }


    /**
     * The canonical rendering with each row's {@code named} list sorted too: the names a finding
     * reports beside empty values follow the Check's reading order as the values do, and the
     * finding identity takes them as a set.
     */
    private static String namesSorted(String aRendered)
    {
        java.util.regex.Matcher m = NAMED.matcher(aRendered);
        StringBuilder out = new StringBuilder();
        while (m.find())
        {
            List<String> names = new ArrayList<>(List.of(m.group(1).split(", ", -1)));
            names.sort(null);
            m.appendReplacement(out, java.util.regex.Matcher
                    .quoteReplacement("named=[" + String.join(", ", names) + "]"));
        }
        m.appendTail(out);
        return out.toString();
    }


    private static boolean isNumeric(DataValueType aType)
    {
        return aType == DataValueType.LONG || aType == DataValueType.DOUBLE;
    }


    /**
     * The column's declared type flipped, every cell a non-blank value of the new type: a text
     * column becomes numeric ({@code 1}), a numeric one text ({@code "X"}) — what the column-type
     * gate refuses against a literal of the other kind ({@code ColumnTypeGate}; an all-blank column
     * is exempt, so the value is never blank).
     */
    private static void flip(OverlayDataTable aTable, String aColumn, DataValueType aType)
    {
        boolean numeric = isNumeric(aType);
        aTable.setColumnType(aColumn, numeric ? DataValueType.STRING : DataValueType.DOUBLE);
        fill(aTable, aColumn, numeric ? "X" : 1.0d);
    }


    private static void fill(OverlayDataTable aTable, String aColumn, Object aValue)
    {
        for (long row = 0; row < aTable.getRowCount(); row++)
        {
            aTable.setValue(row, aColumn, aValue);
        }
    }


    private static void alternate(OverlayDataTable aTable, String aColumn)
    {
        for (long row = 0; row < aTable.getRowCount(); row++)
        {
            aTable.setValue(row, aColumn, row % 2 == 0 ? MissingValue.MIS : "");
        }
    }
}
