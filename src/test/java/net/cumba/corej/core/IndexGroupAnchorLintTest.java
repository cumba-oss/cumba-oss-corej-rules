package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.cumba.cdisc.metadata.store.standards.WildcardPattern;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.gen.WildcardExpander;
import net.cumba.corej.core.model.CheckCondition;
import net.cumba.corej.core.model.CheckConditionAll;
import net.cumba.corej.core.model.CheckConditionAny;
import net.cumba.corej.core.model.CheckConditionExpression;
import net.cumba.corej.core.model.CheckConditionNot;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.RulePackage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The index-group anchor gate: in a rule whose presence templates carry wildcard index groups,
 * <b>every top-level disjunct of every Check level has a positive presence anchor carrying the
 * rule's full index-group set</b> (rule round 2026-11-CG, lane RR-TOOLS, unit IDX-GROUP; FW-AR4-2 /
 * RV-W5AR-AR4).
 *
 * <p>
 * <b>Why.</b> {@link WildcardExpander} expands a template rule over the UNION of the index groups
 * of all its wildcard names, and seeds the expansion tuples only from the columns of the names
 * whose own group set IS that union (its Step 3; Step 5 cross-joins partial groups and needs every
 * group bound). A Check mixing {@code TRTxxPN} ({@code {xx}}) with {@code TRxxPGyN} ({@code {xx,
 * y}}) therefore expands to NOTHING on a dataset without a {@code y}-indexed column: the
 * {@code {xx}} disjunct is skipped exactly where it should report ({@code COREJ-ADAM-2037} /
 * {@code 2062} were split for this, FW-AR4-2, A2's FW-A2-6 shape). The same loss hits a disjunct
 * with no positive anchor at all beside an anchored one ({@code var_exists("TRTxxP") or X == "Y"}
 * is skipped on zero matches, and the {@code X} branch with it — the second shape
 * {@code WildcardUniversalAbsenceLintTest} names and does not check). A disjunct is safe when it
 * can only be true on a tuple the expander seeds: when it tests, in positive polarity, the presence
 * of a template whose group set is the rule's union.
 * </p>
 *
 * <h2>Detection, on the parsed Check</h2>
 * <p>
 * The population is every rule of the generated corpus ({@link CorpusPaths#rules()}, loaded through
 * {@link RulePackageLoader}) whose wildcard names
 * ({@link WildcardExpander#collectWildcardNames(Rule)}, the expander's own list) carry an index
 * group ({@link WildcardPattern#parse}'s {@code groupNames}) and which either tests a presence
 * template ({@code var_exists} / {@code ds_exists} of a name
 * {@link WildcardExpander#hasRealWildcards} classifies as a template) or mixes index-group sets.
 * Each Check level is split into its top-level disjuncts (a {@code CheckConditionAny}'s members, an
 * {@code or} expression's parts, flattened). A disjunct is ANCHORED when it can be true only where
 * a template carrying the full set is present ({@link #anchors}): a positive presence call of one,
 * or {@code not empty(…)} of one (an absent column reads as a constant missing value); {@code and}
 * anchors when any part does, {@code or} only when every branch does, {@code not} swaps the two. An
 * unanchored disjunct that reads a full-set template the rule REQUIRES
 * ({@code Requirements.Variables.All}) is cleared (the rule is withheld without it); any other is
 * an offender, unless it is one of the pinned {@link #KNOWN_UNANCHORED}. A rule carrying a COMPILED
 * binding with a wildcard is counted apart: pinned, so a new one asks for a decision.
 * </p>
 *
 * <h2>Non-vacuity, every run</h2>
 * <ul>
 * <li>the population and the mixed-group sub-population are pinned EXACTLY;</li>
 * <li>21 synthetic rules parsed through {@link RulePackageLoader#loadFromString} — the planted
 * controls — show the detector flags the unsplit {@code {xx}} / {@code {xx, y}} Check, an
 * unanchored or negated-only branch, a comparison operand, an anchor inside a nested {@code or} or
 * under {@code not (… and …)}, a disjunct that does not read the required template and a mixed rule
 * without a presence call; and passes the split rules, a wide anchor, a double negation, an anchor
 * in every branch, {@code not empty} of a full-set template and a required full-set template that
 * the disjunct reads.</li>
 * </ul>
 */
class IndexGroupAnchorLintTest
{

    /**
     * Distinct shipped rules in the population (a presence template, an index group). ⚠ EXACT: a
     * new one moves it, and this test then checks its every disjunct is anchored. Measured
     * 2026-11-23 (RR-TOOLS IDX-GROUP) on round corpus {@code e5d2f041c}; 169 -> 174 at the landing
     * (LND-B23i, round corpus {@code f54406e22}): the B3 rules landed since, COREJ-ADAM-2037 / 2038
     * / 2046 / 2062 / 2063, each anchored.
     */
    // 174 -> 171 (meta PLAN-bugfix-corej-rule-per-domain-copies A3, lane A3-FIN3, 2026-11-24):
    // three members the per-domain copy merge removed (R-4.33, Q607) leave; their survivors stay
    // in the population, each anchored; the pre-merge tree minus the removed ids measures the same
    // 171.
    // 171 -> 167 (rule round 2026-11-CG worklist 1.1, lane W1, 2026-11-26): COREJ-ADAM-0691, 0693,
    // 0835 and 2046 merged into COREJ-ADAM-0688 (R-4.33, Q607), which stays in the population
    // with 2046's anchored *GRyN / *GRy disjunct; re-derived from the run.
    // 167 -> 168 (meta PLAN-corej-adam-residuals U-ADAE2, rule round 2026-11-SA, lane SA-ADR):
    // COREJ-ADAM-1210, the named SEVGRyN / RELGRyN / TOXGGRyN presence rule at ADaMIG 1.0 (each
    // disjunct anchored by its own positive var_exists); re-derived from the run.
    // 168 -> 172 (meta PLAN-corej-q80-neighbour-triage P3-B lane A, rule round 2026-11-SA, landing
    // lane LND-Q80, 2026-11-28): the new ADaM value rules COREJ-ADAM-2095, 2098, 2100 and 2101
    // (index-group templates: *CATy / SHIFTy / MCRITyML, *GRy, TRTxxP / TRTxxA (N)), each disjunct
    // anchored (the anchor assertion stayed green); the mixed sub-population unchanged at 24;
    // measured from the census at bbdac87ea and here, re-derived from the run.
    private static final int EXPECTED_POPULATION = 172;

    /**
     * Of {@link #EXPECTED_POPULATION}, the rules whose wildcard names carry DIFFERENT index-group
     * sets (the FW-AR4-2 shape needs one). Measured as above.
     */
    private static final int EXPECTED_MIXED_GROUP_RULES = 24;

    /** Population rules whose compiled bindings carry a wildcard name. Measured as above. */
    private static final int EXPECTED_BINDING_TEMPLATE_RULES = 0;

    /**
     * Population rules anchored by a REQUIRED template carrying the full set
     * ({@code Requirements.Variables.All}). Measured as above; 2 -> 4 in rule round 2026-11-CG unit
     * ADAM (RR-SCOPE U3 C9): COREJ-ADAM-0028 / 0029 gained {@code Variables.All: [TRxxPGy, TRTxxP]}
     * / {@code [TRxxAGy, TRTxxA]} (R-7.8) and left {@link #KNOWN_UNANCHORED}.
     */
    private static final int EXPECTED_REQUIREMENT_ANCHORED_RULES = 4;

    /**
     * LOW (c)'s measured residue, EXACT both ways: mixed-group rules without a presence call whose
     * disjunct has no anchor the walk can see. Empty since rule round 2026-11-CG unit ADAM: its two
     * members, COREJ-ADAM-0028 / 0029 ({@code has_multiple_values_for(TRxxPGy, TRTxxP)} /
     * {@code (TRxxAGy, TRTxxA)}), now require the compared columns (R-7.8) and are
     * requirement-anchored. A new unanchored rule is an offender, not a member: fix the rule.
     */
    private static final Set<String> KNOWN_UNANCHORED = Set.of();

    private static final Set<String> PRESENCE_CALLS = Set.of("var_exists", "ds_exists");

    private static final String STANDARDS = "\"standards\": [{\"id\": \"adam/adamig-1-3\","
            + " \"role\": \"primary\"}]";

    enum Polarity
    {

        POSITIVE, NEGATED, UNKNOWN;

        Polarity flip()
        {
            return switch (this)
            {
            case POSITIVE -> NEGATED;
            case NEGATED -> POSITIVE;
            case UNKNOWN -> UNKNOWN;
            };
        }
    }


    /** The corpus census. */
    static final class Census
    {

        final Set<String> population = new TreeSet<>();

        final Set<String> mixed = new TreeSet<>();

        final Set<String> bindingTemplates = new TreeSet<>();

        /** Population rules anchored by a required template carrying the full set. */
        final Set<String> requirementAnchored = new TreeSet<>();

        /** rule id → the offending disjuncts, each as "level n disjunct k: anchors …". */
        final Map<String, List<String>> offenders = new TreeMap<>();
    }

    @Test
    void everyDisjunctHasAnAnchorCarryingTheFullIndexGroupSet() throws IOException
    {
        Census census = censusOf(CorpusPaths.rules());
        assertEquals(KNOWN_UNANCHORED,
                new TreeSet<>(census.offenders.keySet()).stream().filter(KNOWN_UNANCHORED::contains)
                        .collect(java.util.stream.Collectors.toSet()),
                "a KNOWN_UNANCHORED rule is anchored now (or gone): remove it from the set");
        KNOWN_UNANCHORED.forEach(census.offenders::remove);
        List<String> lines = new ArrayList<>();
        census.offenders.forEach((id, ds) -> lines.add(id + ": " + ds));
        assertTrue(census.offenders.isEmpty(), census.offenders.size()
                + " rule(s) have a top-level disjunct without a positive presence anchor carrying"
                + " the rule's full index-group set. The wildcard expander seeds its tuples only"
                + " from names carrying every index group of the rule (WildcardExpander Step 3),"
                + " so such a disjunct is SKIPPED on data lacking the wider-indexed columns —"
                + " exactly where it may report. Split the Check per index-group set (one rule for"
                + " the {xx} pairs, one for the {xx, y} pairs: COREJ-ADAM-2037 / 2062), or give"
                + " the disjunct the positive var_exists anchor it has (rule-guide"
                + " authoring/wildcards.md).\n  " + String.join("\n  ", lines));
        String measured = "measured: population " + census.population.size() + ", mixed "
                + census.mixed.size() + ", requirement-anchored "
                + census.requirementAnchored.size() + ", binding templates "
                + census.bindingTemplates.size() + " — ";
        assertEquals(EXPECTED_POPULATION, census.population.size(), measured
                + "rules with an indexed presence template or mixed index groups — a new one? this test checks its every"
                + " disjunct is anchored; move the pin: " + census.population);
        assertEquals(EXPECTED_MIXED_GROUP_RULES, census.mixed.size(),
                measured + "rules mixing index-group sets: " + census.mixed);
        assertEquals(EXPECTED_REQUIREMENT_ANCHORED_RULES, census.requirementAnchored.size(),
                measured + "rules anchored by a required template: " + census.requirementAnchored);
        assertEquals(EXPECTED_BINDING_TEMPLATE_RULES, census.bindingTemplates.size(), measured
                + "rules whose compiled binding carries a wildcard — decide whether the binding can"
                + " lose a disjunct's tuple, then move the pin: " + census.bindingTemplates);
    }


    @Test
    void theDetectorSeesEachShape() throws IOException
    {
        // (a) the planted control, FW-AR4-2: one Check over the {xx} AND the {xx, y} pairs
        // (COREJ-ADAM-2037 before its split) — the {xx} disjunct's anchors carry {xx} only.
        String unsplit = "(var_exists(\\\"TRTxxPN\\\") and not var_exists(\\\"TRTxxP\\\"))"
                + " or (var_exists(\\\"TRxxPGyN\\\") and not var_exists(\\\"TRxxPGy\\\"))";
        Census mixed = censusOfRule("T-UNSPLIT", unsplit);
        assertEquals(Set.of("T-UNSPLIT"), mixed.offenders.keySet(), mixed.offenders::toString);
        assertEquals(1, mixed.offenders.get("T-UNSPLIT").size(),
                "only the {xx} disjunct offends: " + mixed.offenders);
        assertTrue(mixed.offenders.get("T-UNSPLIT").get(0).contains("TRTxxPN"),
                mixed.offenders::toString);
        assertEquals(Set.of("T-UNSPLIT"), mixed.mixed);

        // (b) the split: each rule one index-group set, each disjunct anchored — clean.
        Census xx = censusOfRule("T-XX",
                "(var_exists(\\\"TRTxxPN\\\") and not"
                        + " var_exists(\\\"TRTxxP\\\")) or (var_exists(\\\"TRTxxAN\\\") and not"
                        + " var_exists(\\\"TRTxxA\\\"))");
        assertTrue(xx.offenders.isEmpty(), xx.offenders::toString);
        assertEquals(Set.of("T-XX"), xx.population);
        assertTrue(xx.mixed.isEmpty(), xx.mixed::toString);
        Census xxy = censusOfRule("T-XXY",
                "var_exists(\\\"TRxxPGyN\\\") and not var_exists(\\\"TRxxPGy\\\")");
        assertTrue(xxy.offenders.isEmpty(), xxy.offenders::toString);

        // (c) a disjunct with no template beside an anchored one: skipped with it, flagged.
        Census bare = censusOfRule("T-BARE",
                "(var_exists(\\\"TRTxxAN\\\") and not var_exists(\\\"TRTxxA\\\")) or AVAL > 100");
        assertEquals(Set.of("T-BARE"), bare.offenders.keySet(), bare.offenders::toString);

        // (d) a mixed Check whose every disjunct anchors on a {xx, y} name: clean.
        Census wide = censusOfRule("T-WIDE",
                "var_exists(\\\"TRxxPGyN\\\") and not" + " var_exists(\\\"TRTxxP\\\")");
        assertTrue(wide.offenders.isEmpty(), wide.offenders::toString);
        assertEquals(Set.of("T-WIDE"), wide.mixed);

        // (e) polarity: a negated-only disjunct offends, a double negation anchors.
        Census negated = censusOfRule("T-NEG", "(var_exists(\\\"TRTxxAN\\\") and not"
                + " var_exists(\\\"TRTxxA\\\")) or not var_exists(\\\"TRTxxP\\\")");
        assertEquals(Set.of("T-NEG"), negated.offenders.keySet(), negated.offenders::toString);
        Census doubleNot = censusOfRule("T-NOT-NOT",
                "not (not var_exists(\\\"TRTxxAN\\\")) and not var_exists(\\\"TRTxxA\\\")");
        assertTrue(doubleNot.offenders.isEmpty(), doubleNot.offenders::toString);

        // (f) a presence call inside a comparison never anchors.
        Census cmp = censusOfRule("T-CMP",
                "var_exists(\\\"TRTxxAN\\\") == true and not" + " var_exists(\\\"TRTxxA\\\")");
        assertEquals(Set.of("T-CMP"), cmp.offenders.keySet(), cmp.offenders::toString);

        // (h) a REQUIRED template carrying the full set anchors every disjunct (the PMDA-AD0234
        // shape: TRTxxA positive, TRxxAGy in Requirements.Variables.All) — and only the full set.
        String keyed = "var_exists(\\\"TRTxxA\\\") and not empty(TRTxxA) and"
                + " is_inconsistent_across_dataset(TRxxAGy, keys=[TRTxxA])";
        Census req = censusOfRule("T-REQ", keyed, "{\"Variables\": {\"All\": [\"TRxxAGy\"]}}");
        assertTrue(req.offenders.isEmpty(), req.offenders::toString);
        assertEquals(Set.of("T-REQ"), req.requirementAnchored);
        Census reqNarrow = censusOfRule("T-REQ-XX", keyed,
                "{\"Variables\": {\"All\": [\"TRTxxA\"]}}");
        assertEquals(Set.of("T-REQ-XX"), reqNarrow.offenders.keySet(),
                reqNarrow.offenders::toString);

        // (i) LOW (a), RV-RR-TOOLS: an anchor inside a nested `or` is no anchor — the other branch
        // can
        // be true without it; under `not` the two swap (not (not A and X) is A or not X)
        Census nestedOr = censusOfRule("T-NESTED-OR", "(var_exists(\\\"TRxxPGyN\\\") or AVAL > 1)"
                + " and not var_exists(\\\"TRxxPGy\\\")");
        assertEquals(Set.of("T-NESTED-OR"), nestedOr.offenders.keySet(),
                nestedOr.offenders::toString);
        Census notAnd = censusOfRule("T-NOT-AND",
                "not (not var_exists(\\\"TRxxPGyN\\\") and AVAL > 1)");
        assertEquals(Set.of("T-NOT-AND"), notAnd.offenders.keySet(), notAnd.offenders::toString);
        Census notOr = censusOfRule("T-NOT-OR",
                "not (not var_exists(\\\"TRxxPGyN\\\") or AVAL > 1)");
        assertTrue(notOr.offenders.isEmpty(), notOr.offenders::toString);
        Census bothBranches = censusOfRule("T-BOTH", "(var_exists(\\\"TRxxPGyN\\\") or"
                + " var_exists(\\\"TRxxAGyN\\\")) and not var_exists(\\\"TRxxPGy\\\")");
        assertTrue(bothBranches.offenders.isEmpty(), bothBranches.offenders::toString);

        // (j) LOW (b): the required full-set template clears only the disjunct that READS it
        String twoBranches = "(" + keyed + ") or (var_exists(\\\"TRTxxPN\\\") and not"
                + " var_exists(\\\"TRTxxP\\\"))";
        Census perDisjunct = censusOfRule("T-REQ-ONE", twoBranches,
                "{\"Variables\": {\"All\": [\"TRxxAGy\"]}}");
        assertEquals(1, perDisjunct.offenders.getOrDefault("T-REQ-ONE", List.of()).size(),
                perDisjunct.offenders::toString);
        assertTrue(perDisjunct.offenders.get("T-REQ-ONE").get(0).contains("disjunct 2"),
                perDisjunct.offenders::toString);
        assertEquals(Set.of("T-REQ-ONE"), perDisjunct.requirementAnchored);

        // (k) LOW (c): a mixed-group rule without any presence call is in the population and gated;
        // `not empty(<full-set template>)` anchors (CDISC-AD0231), `empty(...)` does not
        Census bareMixed = censusOfRule("T-BARE-MIXED", "(not empty(TRTxxPN) and empty(TRTxxP)) or"
                + " (not empty(TRxxPGyN) and empty(TRxxPGy))");
        assertEquals(Set.of("T-BARE-MIXED"), bareMixed.population);
        assertEquals(Set.of("T-BARE-MIXED"), bareMixed.offenders.keySet(),
                bareMixed.offenders::toString);
        assertTrue(censusOfRule("T-BARE-ONE", "not empty(TRTxxPN) and empty(TRTxxP)").population
                .isEmpty(), "a single-group rule without a presence call stays out");
        assertTrue(censusOfRule("T-NOT-EMPTY", "not empty(TRxxPGy) and not empty(TRTxxP) and"
                + " has_multiple_values_for(TRxxPGy, TRTxxP)").offenders.isEmpty());
        assertEquals(Set.of("T-EMPTY"),
                censusOfRule("T-EMPTY", "empty(TRxxPGy) and not" + " empty(TRTxxP)").offenders
                        .keySet());

        // (g) out of the population: no presence template (find_vars never anchors an
        // expansion), or a template without an index group (`--`, a bare `*` pairing).
        assertTrue(
                censusOfRule("T-FV", "count(find_vars(\\\"TRTxxP\\\")) == 0").population.isEmpty());
        assertTrue(censusOfRule("T-PAIR",
                "var_exists(\\\"*N\\\") and not var_exists(\\\"*\\\")").population.isEmpty());
    }


    /** The census of every {@code rules-*.json} package in {@code aRulesDir}. */
    static Census censusOf(Path aRulesDir) throws IOException
    {
        List<Path> packages;
        try (Stream<Path> files = Files.list(aRulesDir))
        {
            packages = files.filter(p -> p.getFileName().toString().startsWith("rules-")
                    && p.getFileName().toString().endsWith(".json")).sorted().toList();
        }
        assertTrue(!packages.isEmpty(), "no rule package under " + aRulesDir);
        Census census = new Census();
        for (Path file : packages)
        {
            addPackage(census, RulePackageLoader.load(file));
        }
        return census;
    }


    private static Census censusOfRule(String anId, String anExpression) throws IOException
    {
        return censusOfRule(anId, anExpression, null);
    }


    private static Census censusOfRule(String anId, String anExpression,
            @Nullable String aRequirements)
        throws IOException
    {
        String json = "{" + STANDARDS + ", \"rules\": {\"" + anId + "\": {\"Core\": {\"Id\": \""
                + anId + "\", \"Status\": \"Published\", \"Version\": \"1\"},"
                + (aRequirements == null ? "" : " \"Requirements\": " + aRequirements + ",")
                + " \"Check\": {\"expression\": \"" + anExpression + "\"}}}}";
        RulePackage pkg = RulePackageLoader.loadFromString(json);
        Rule loaded = pkg.getRules().get(anId);
        // a fixture that fails to LOAD has no Check to walk: every "clean" assertion would pass
        assertNotNull(loaded, json);
        assertNull(loaded.getLoadError(),
                () -> anId + " must load clean: " + loaded.getLoadError());
        Census census = new Census();
        addPackage(census, pkg);
        return census;
    }


    private static void addPackage(Census census, RulePackage pkg)
    {
        for (Rule rule : pkg.getRules().values())
        {
            if (rule != null)
            {
                add(census, rule);
            }
        }
    }


    private static void add(Census census, Rule rule)
    {
        Set<String> names = WildcardExpander.collectWildcardNames(rule);
        Set<String> union = new TreeSet<>();
        Set<Set<String>> groupSets = new LinkedHashSet<>();
        for (String name : names)
        {
            Set<String> g = withoutStar(groupsOf(name));
            union.addAll(g);
            groupSets.add(g);
        }
        if (union.isEmpty())
        {
            return;
        }
        boolean mixed = groupSets.size() > 1;
        List<List<Object>> levels = new ArrayList<>();
        boolean anyPresence = false;
        for (CheckCondition level : rule.checkConditions())
        {
            List<Object> ds = disjuncts(level);
            for (Object d : ds)
            {
                List<Site> sites = new ArrayList<>();
                walkAny(d, Polarity.POSITIVE, sites);
                anyPresence |= !sites.isEmpty();
            }
            levels.add(ds);
        }
        // LOW (c): a mixed-group rule is gated with or without a presence call — its {xx} branch
        // loses the tuple the same way
        if (!anyPresence && !mixed)
        {
            return;
        }
        String id = idOf(rule);
        if (!census.population.add(id))
        {
            return; // one rule id ships in several version packages: judged once
        }
        if (mixed)
        {
            census.mixed.add(id);
        }
        if (rule.getCompiledBindings() != null && rule.getCompiledBindings().stream()
                .anyMatch(b -> !WildcardExpander
                        .collectWildcardNames(new CheckConditionExpression(b.expression(), id))
                        .isEmpty()))
        {
            census.bindingTemplates.add(id);
        }
        // a template the rule REQUIRES (Requirements.Variables.All) carrying the full set: without
        // a
        // column of it the rule is withheld anyway — LOW (b): it clears only a disjunct that READS
        // such a name (PMDA-AD0234: TRTxxA positive, TRxxAGy required and read)
        Set<String> requiredFull = new TreeSet<>();
        if (rule.getRequirements() != null && rule.getRequirements().getVariables() != null
                && rule.getRequirements().getVariables().getAll() != null)
        {
            rule.getRequirements().getVariables().getAll().stream()
                    .map(e -> e.replaceFirst(":[NCnc]$", "")).filter(e -> !e.startsWith("/")
                            && names.contains(e) && withoutStar(groupsOf(e)).equals(union))
                    .forEach(requiredFull::add);
        }
        boolean byRequirement = false;
        for (int level = 0; level < levels.size(); level++)
        {
            List<Object> ds = levels.get(level);
            for (int k = 0; k < ds.size(); k++)
            {
                Object disjunct = ds.get(k);
                if (anchors(disjunct, true, union))
                {
                    continue;
                }
                Set<String> read = namesOf(disjunct, id);
                read.retainAll(requiredFull);
                if (!read.isEmpty())
                {
                    byRequirement = true;
                    continue;
                }
                List<Site> sites = new ArrayList<>();
                walkAny(disjunct, Polarity.POSITIVE, sites);
                census.offenders.computeIfAbsent(id, _ -> new ArrayList<>())
                        .add("level " + (level + 1) + " disjunct " + (k + 1) + " (union " + union
                                + "): presence sites " + sites);
            }
        }
        if (byRequirement)
        {
            census.requirementAnchored.add(id);
        }
    }


    /**
     * LOW (a): whether {@code node} can be true only where a full-set template is present — a
     * presence call of such a template in positive polarity; {@code and} anchors when ANY part
     * does, {@code or} only when EVERY branch does; under {@code not} the two swap (De Morgan).
     * Anything else (a comparison operand, a call argument, a bare reference) never anchors.
     */
    static boolean anchors(@Nullable Object node, boolean positive, Set<String> union)
    {
        return switch (node)
        {
        case CheckConditionAll all -> positive
                ? all.getConditions().stream().anyMatch(c -> anchors(c, true, union))
                : all.getConditions().stream().allMatch(c -> anchors(c, false, union));
        case CheckConditionAny any -> positive
                ? any.getConditions().stream().allMatch(c -> anchors(c, true, union))
                : any.getConditions().stream().anyMatch(c -> anchors(c, false, union));
        case CheckConditionNot not -> anchors(not.getCondition(), !positive, union);
        case CheckConditionExpression expr -> anchors(expr.expr(), positive, union);
        case Expr.And a -> positive ? a.parts().stream().anyMatch(p -> anchors(p, true, union))
                : a.parts().stream().allMatch(p -> anchors(p, false, union));
        case Expr.Or o -> positive ? o.parts().stream().allMatch(p -> anchors(p, true, union))
                : o.parts().stream().anyMatch(p -> anchors(p, false, union));
        case Expr.Not n -> anchors(n.inner(), !positive, union);
        case Expr.Call c ->
        {
            String template = PRESENCE_CALLS.contains(c.name()) && c.args().size() == 1
                    ? templateName(c.args().get(0))
                    : null;
            if (template != null)
            {
                yield positive && withoutStar(groupsOf(template)).equals(union);
            }
            // `not empty(T)` of a full-set template: an absent column reads as a constant missing
            // value (never null), so a non-empty T implies T present — the CDISC-AD0231 guard form
            yield !positive && "empty".equals(c.name()) && c.args().size() == 1
                    && c.args().get(0) instanceof Expr.Ref r && fullSetName(r.name(), union);
        }
        case null, default -> false;
        };
    }


    private static boolean fullSetName(String aName, Set<String> union)
    {
        Expr probe = new Expr.Call("var_exists", List.of(new Expr.Lit(Expr.LitKind.STRING, aName)),
                Map.of());
        return WildcardExpander.hasRealWildcards(new CheckConditionExpression(probe, aName))
                && withoutStar(groupsOf(aName)).equals(union);
    }


    /** Every wildcard name {@code disjunct} reads, in any position (the expander's own list). */
    private static Set<String> namesOf(Object disjunct, String anId)
    {
        CheckCondition c = disjunct instanceof CheckCondition cc ? cc
                : new CheckConditionExpression((Expr) disjunct, anId);
        return new TreeSet<>(WildcardExpander.collectWildcardNames(c));
    }

    /** One presence call naming a template, with its polarity inside its disjunct. */
    record Site(String template, Polarity polarity)
    {

        @Override
        public String toString()
        {
            return (polarity == Polarity.POSITIVE ? "" : polarity + " ") + template
                    + groupsOf(template);
        }
    }

    private static Set<String> groupsOf(String aName)
    {
        return new TreeSet<>(WildcardPattern.parse(aName).groupNames());
    }


    private static Set<String> withoutStar(Set<String> groups)
    {
        Set<String> g = new TreeSet<>(groups);
        g.remove("*");
        return g;
    }


    /**
     * The top-level disjuncts of a Check level: the members of an {@code Any}, the parts of an
     * {@code or} expression, flattened; any other node is one disjunct.
     */
    static List<Object> disjuncts(@Nullable CheckCondition level)
    {
        List<Object> out = new ArrayList<>();
        switch (level)
        {
        case CheckConditionAny any -> any.getConditions().forEach(c -> out.addAll(disjuncts(c)));
        case CheckConditionExpression expr -> out.addAll(disjuncts(expr.expr()));
        case null ->
        {
            // no Check on this level
        }
        default -> out.add(level);
        }
        return out;
    }


    private static List<Object> disjuncts(Expr e)
    {
        List<Object> out = new ArrayList<>();
        if (e instanceof Expr.Or o)
        {
            o.parts().forEach(p -> out.addAll(disjuncts(p)));
        }
        else
        {
            out.add(e);
        }
        return out;
    }


    private static void walkAny(Object node, Polarity polarity, List<Site> sites)
    {
        if (node instanceof CheckCondition c)
        {
            walk(c, polarity, sites);
        }
        else if (node instanceof Expr e)
        {
            walk(e, polarity, sites);
        }
    }


    private static void walk(@Nullable CheckCondition condition, Polarity polarity,
            List<Site> sites)
    {
        switch (condition)
        {
        case CheckConditionAll all -> all.getConditions().forEach(c -> walk(c, polarity, sites));
        case CheckConditionAny any -> any.getConditions().forEach(c -> walk(c, polarity, sites));
        case CheckConditionNot not -> walk(not.getCondition(), polarity.flip(), sites);
        case CheckConditionExpression expr -> walk(expr.expr(), polarity, sites);
        case null ->
        {
            // no Check on this level
        }
        }
    }


    private static void walk(Expr e, Polarity polarity, List<Site> sites)
    {
        switch (e)
        {
        case Expr.And a -> a.parts().forEach(p -> walk(p, polarity, sites));
        case Expr.Or o -> o.parts().forEach(p -> walk(p, polarity, sites));
        case Expr.Not n -> walk(n.inner(), polarity.flip(), sites);
        case Expr.Call c ->
        {
            String template = PRESENCE_CALLS.contains(c.name()) && c.args().size() == 1
                    ? templateName(c.args().get(0))
                    : null;
            if (template != null)
            {
                sites.add(new Site(template, polarity));
                return;
            }
            c.args().forEach(a -> walk(a, Polarity.UNKNOWN, sites));
            c.kwargs().values().forEach(a -> walk(a, Polarity.UNKNOWN, sites));
        }
        case Expr.Binary b ->
        {
            walk(b.left(), Polarity.UNKNOWN, sites);
            walk(b.right(), Polarity.UNKNOWN, sites);
        }
        case Expr.Lit l ->
        {
            if (l.kind() == Expr.LitKind.LIST && l.value() instanceof List<?> items)
            {
                items.stream().filter(Expr.class::isInstance)
                        .forEach(i -> walk((Expr) i, Polarity.UNKNOWN, sites));
            }
        }
        case Expr.Ref _ ->
        {
            // a bare reference is no presence site
        }
        }
    }


    /** The name operand of a presence call when the EXPANDER classifies it as a template. */
    private static @Nullable String templateName(Expr operand)
    {
        String name = switch (operand)
        {
        case Expr.Lit l when l.kind() == Expr.LitKind.STRING -> (String) l.value();
        case Expr.Ref r -> r.name();
        default -> null;
        };
        if (name == null)
        {
            return null;
        }
        Expr probe = new Expr.Call("var_exists", List.of(new Expr.Lit(Expr.LitKind.STRING, name)),
                Map.of());
        return WildcardExpander.hasRealWildcards(new CheckConditionExpression(probe, name)) ? name
                : null;
    }


    private static String idOf(Rule rule)
    {
        return rule.getCore() != null && rule.getCore().getId() != null ? rule.getCore().getId()
                : String.valueOf(rule.getId());
    }
}
