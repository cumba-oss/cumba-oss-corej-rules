package net.cumba.corej.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.cumba.corej.core.exec.Distinct;
import net.cumba.corej.core.exec.EvaluationContext;
import net.cumba.corej.core.exec.MetadataProvider;
import net.cumba.corej.core.exec.ModelQualifierLabel;
import net.cumba.corej.core.exec.ModelQualifierName;
import net.cumba.corej.core.exec.PkNormalization;
import net.cumba.corej.core.exec.QualifierLabel;
import net.cumba.corej.core.exec.QualifierName;
import net.cumba.corej.core.exec.RecordCount;
import net.cumba.corej.core.exec.RuleSpecialiser;
import net.cumba.corej.core.expr.ExpressionPrinter;
import net.cumba.corej.core.expr.OperandKind;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.expr.eval.BroadcastFold;
import net.cumba.corej.core.expr.eval.EmptyColumnCollapse;
import net.cumba.corej.core.expr.eval.ExprCompiler;
import net.cumba.corej.core.expr.eval.FoldCapability;
import net.cumba.corej.core.expr.typed.TypeExpectations;
import net.cumba.corej.core.model.CheckCondition;
import net.cumba.corej.core.model.CheckConditionAll;
import net.cumba.corej.core.model.CheckConditionAny;
import net.cumba.corej.core.model.CheckConditionExpression;
import net.cumba.corej.core.model.CheckConditionNot;
import net.cumba.corej.core.model.CompiledBinding;
import net.cumba.corej.core.model.LevelCheck;
import net.cumba.corej.core.model.Rule;
import net.cumba.datatable.metadata.ICodeList;
import net.cumba.datatable.testkit.MockTable;
import net.cumba.datatable.testkit.TestMetadataFixtures;

/**
 * The <b>computed</b> absent-true-leaf (ATL) detector of {@code PLAN-requirements-doctrine} row 8 —
 * the census behind {@code AbsentColumnVerdictsLintTest} (internal corpus only) (R-4.11b, R-4.11e)
 * — built on the engine's <b>public</b> fold API, never on a regex over the Check text.
 *
 * <h2>What it computes</h2> For every compiled Check root of a loaded rule (the per-level roots of
 * a level-keyed Check, else the single compiled Check — never the authored text), every leaf that
 * reads exactly ONE column is folded with that column absent, exactly as the runner folds it
 * ({@link BroadcastFold#fold} on {@link FoldCapability#censusContext}: the gated columns present,
 * every other column absent, the rule's own type expectations — so an absent column reads
 * {@code MissingValue.MIS} where the rule reads it as a number and {@code ""} otherwise, D76). The
 * leaf is <b>absent-true</b> when that verdict, negated once per enclosing {@code not}, is TRUE. A
 * pair is reported when the leaf has a sibling in its root (the fold of the root then reaches the
 * row path, where the absent leaf paints every row) and the column is neither gated
 * ({@code Requirements.Variables.All} / {@code Any}) nor guarded FOR THAT LEAF (review round 1,
 * HIGH-1): a positive {@code var_exists(X)} or a {@code not empty(X)} (R-5.23's opt-out) among the
 * conjuncts of the leaf's And-ancestors, or a disjunct beside it that fires on X's absence (the
 * authored fire-when-absent pattern {@code not var_exists(X) or …}, or an absence branch whose
 * other conjuncts the leaf's branch shares — never a conditional one). A guard in another disjunct
 * guards nothing. The sibling must be ROW-level: another leaf reading a different column (or the
 * cursor's {@code value()}); a dataset-level or same-column sibling leaves the Check decidable once
 * per dataset.
 *
 * <h2>The two kinds of pair</h2> A pair is <b>mf-discharged</b> when its column is a live
 * {@code Message_Folded} trigger ({@link FoldCapability#triggers}: a polarity-live
 * {@code empty}-family leaf over a plain column outside {@code Keep_Row_Findings}) <b>and</b> the
 * rule declares {@code Outcome.Message_Folded} — the absence reports once per dataset; every other
 * pair is <b>flood</b>-shaped — the absence reports once per record.
 *
 * <h2>Reach, and what is out of reach by design</h2>
 * <ul>
 * <li>{@code X != <number>}, {@code not in}, {@code f(X) != "lit"}, a negated function — every
 * single-column leaf the constant makes true, with no operator list (R-5.22: polarity follows from
 * the constant);</li>
 * <li>a <b>dotted</b> {@code DS.X}: the census context does not evaluate a dotted read, so the
 * reference is renamed to a plain absent column of the same expected type (the rule's own reading
 * of the absent read, D76, which answers for a dotted name as for a plain one) and folded the same
 * way;</li>
 * <li>⭐ a <b>column-vs-column</b> comparison {@code X op Y} ({@code SVY OQ12},
 * {@code PLAN-value-semantics-ruled-unbuilt} VS3, VS-Q6): a leaf reading two columns does not fold
 * at dataset level (D39a), so each side is folded with ITS column absent and the OTHER column
 * replaced by a populated literal of the comparison's family ({@link #populated}) — the leaf is
 * absent-true for a column when it is true for a populated value of the other one: {@code !=} on
 * both sides, an order comparison on its LOW side only ({@code X > Y}: {@code Y} absent orders
 * lowest, D34 #5), {@code ==} on neither. The pair is {@link Shape#COLUMN_PAIR}, attributed per
 * column; it needs no row-level sibling (the other column is read per record by the leaf itself).
 * Besides the per-leaf guards below, a column pair is guarded by a sibling conjunct that reads only
 * its column and is FALSE on its absence ({@link #decidedFalseBySibling}: the hull rules'
 * {@code not empty(earliest_possible(X))}). ⚑ Measured through the runner: a character column
 * absent reads {@code ""}, which the {@code date} family never orders, so a
 * {@code date(X) < date(Y)} is absent-true on neither side; the hull bounds of a blank are missing
 * and order lowest. Until 2026-10-25 this shape was out of reach, and the
 * {@code CorejFamilyRequirementsLintTest} operand check it was handed to covers only a pair with a
 * dotted side;</li>
 * <li>⭐ the {@code filter=} of a <b>cross-domain</b> call ({@code domain=}), inline or inside a
 * {@code $}-binding the root reaches ({@code CDISC-SEND-0167-A}'s
 * {@code distinct(USUBJID, domain="DS", filter=(empty(DSUSCHFL)))}, PACK J review RB5 #6,
 * 2026-10-26): each single-column leaf of the filter is folded with its column absent on a stand-in
 * table of the filter's domain, under the filter's own type expectations, and an absent-true one is
 * the pair {@code <domain>.<column>} ({@link #foreignFilterPairs}) — no sibling asked of the
 * filter, a per-record root asked of the Check. Until then the pair was out of reach and its row
 * was argued by hand. An absent-FALSE filter leaf (the filter selects nothing) and the call's
 * TARGET column ({@code distinct(ETCD, domain="SE")} over an SE without ETCD) flood only under a
 * negative reading of the binding ({@code X not in $b}), which a leaf fold cannot see: since
 * {@code PLAN-absent-column-referential-targets} (2026-11-01) {@link #referentialPairs} reads the
 * consumer's polarity and raises them as {@link Shape#REFERENTIAL_TARGET} /
 * {@link Shape#REFERENTIAL_FILTER};</li>
 * <li>a leaf over a {@code $}-binding is {@code ColumnTypedNumericReadLintTest}'s population (5d),
 * not this one: a binding is not a column read (its cross-domain {@code filter=} leaves are,
 * above);</li>
 * <li>a column-status predicate ({@code var_is_empty}, {@code var_is_all_missing},
 * {@code var_is_single_value}) tests a NAME, not a read — its absent verdict is the predicate's own
 * contract (D76). Decided per carrier 2026-10-07: the five rule files using one read it through a
 * {@code $}-binding ({@code CDISC-SEND-0105} / {@code -0106}, the binding population above) or over
 * the variable cursor {@code varname()} ({@code FDA-SD1078}, {@code PMDA-SD1078},
 * {@code FDA-SD1149}), which names only present columns — none can flood;</li>
 * <li>a glob ({@code *DT}, {@code *}) binds only the columns a dataset has, so it is never
 * absent.</li>
 * </ul>
 */
final class AbsentTrueLeafDetector
{

    /** The synthetic variable wildcard prefix rules are specialised under (the census's). */
    static final String PREFIX = MessageFoldedCoverageLintTest.PREFIX;

    /** The anchor column of the census table (the census's). */
    static final String ANCHOR = MessageFoldedCoverageLintTest.ANCHOR;

    /** The plain column every folded read is renamed to — never on the census table, so absent. */
    static final String STAND_IN = "ZZZABSENT";

    /** Leaf shapes, for the per-shape floors. */
    enum Shape
    {
        /** {@code empty(X)} / {@code is_missing(X)} — the empty family. */
        EMPTY,
        /** {@code X != "lit"}. */
        NEQ_STRING,
        /** {@code X != 5}. */
        NEQ_NUMBER,
        /** {@code X not in [...]}. */
        NOT_IN,
        /** Any other binary leaf ({@code !~}, an order comparison, {@code f(X) != "lit"} …). */
        OTHER_BINARY,
        /**
         * A call that is not an empty-family leaf — a negated function, {@code equalsIgnoreCase} …
         */
        CALL,
        /**
         * A column-vs-column comparison {@code X op Y}, one pair per side it is absent-true for
         * ({@code SVY OQ12}, VS-Q6).
         */
        COLUMN_PAIR,
        /**
         * The TARGET column of a cross-domain binding the Check reads negatively
         * ({@code ETCD not in $se_etcd}, {@code $se_etcd = distinct(ETCD, domain="SE")}): an absent
         * target makes the binding its NVE default, so {@code not in} is true on every candidate
         * row ({@code PLAN-absent-column-referential-targets} AC-Q1, AC-P3).
         */
        REFERENTIAL_TARGET,
        /**
         * A positive {@code filter=} conjunct of such a binding ({@code DSDECOD == "DEATH"}): an
         * absent column keeps no row, the binding is the empty list and {@code not in} is true on
         * every candidate row (AC-P3).
         */
        REFERENTIAL_FILTER
    }


    /**
     * One absent-true leaf pair.
     *
     * @param rule
     *            the rule id
     * @param column
     *            the column as the authored Check names it ({@code --} restored)
     * @param shape
     *            the leaf's shape
     * @param dotted
     *            whether the column is a dotted {@code DS.X} read
     * @param gated
     *            whether {@code Requirements.Variables.All} / {@code Any} gates it
     * @param datasetGated
     *            whether the rule declares a supplemental dataset in {@code Requirements.Datasets}
     *            (R-4.11b (c): a partial gate for a column that dataset delivers)
     * @param guarded
     *            whether the Check guards it ({@code var_exists} over it, or {@code not empty(X)})
     * @param mfDischarged
     *            whether it is a live {@code Message_Folded} trigger of a rule declaring the key
     */
    record Pair(String rule, String column, Shape shape, boolean dotted, boolean gated,
            boolean datasetGated, boolean guarded, boolean mfDischarged)
    {

        /** The {@code <rule>\t<column>} key of the registers. */
        String key()
        {
            return rule + "\t" + column;
        }


        /** Ungated and unguarded: the pair R-4.11b's completeness check asks about. */
        boolean open()
        {
            return !gated && !guarded;
        }
    }

    private AbsentTrueLeafDetector()
    {
    }

    /**
     * The census over the shipped corpus.
     *
     * @param pairs
     *            every absent-true pair, gated and guarded ones included
     * @param rules
     *            the number of distinct shipped rules visited
     * @param datasetSensitivityRules
     *            the ids of the rules that DECLARE {@code Sensitivity: "Dataset"}
     */
    record Census(List<Pair> pairs, int rules, Set<String> datasetSensitivityRules)
    {
    }

    /**
     * Loads every shipped package with the engine's own loader (native expression installed), and
     * reports every rule's pairs once (first package wins, as the coverage census does).
     *
     * @return the census
     * @throws IOException
     *             when the shipped corpus cannot be read
     */
    static Census census() throws IOException
    {
        List<Path> packages;
        try (Stream<Path> s = Files.list(CorpusPaths.rules()))
        {
            packages = s.filter(p -> p.getFileName().toString().startsWith("rules-")
                    && p.getFileName().toString().endsWith(".json")).sorted().toList();
        }
        if (packages.isEmpty())
        {
            throw new IllegalStateException("no shipped package under " + CorpusPaths.rules()
                    + " (target/rules generated?)");
        }
        ObjectMapper mapper = new ObjectMapper();
        // Leg-aware (meta PLAN-bugfix-corej-rule-per-domain-copies 3.11): the census keeps one
        // package's body per id, but its one use of Scope — the own domains of a referential
        // pair — is read over EVERY package of the id (LegScopes.ownDomains: own at every version).
        Map<String, List<JsonNode>> packageScopes = new HashMap<>();
        for (Path p : packages)
        {
            Map<String, JsonNode> bodies = new LinkedHashMap<>();
            collectBodies(mapper.readTree(p.toFile()), bodies);
            bodies.forEach((id, body) -> packageScopes.computeIfAbsent(id, _ -> new ArrayList<>())
                    .add(body.path("Scope")));
        }
        Set<String> seen = new HashSet<>();
        Set<String> datasetSensitive = new LinkedHashSet<>();
        List<Pair> out = new ArrayList<>();
        for (Path p : packages)
        {
            Map<String, JsonNode> bodies = new LinkedHashMap<>();
            collectBodies(mapper.readTree(p.toFile()), bodies);
            for (Rule rule : RulePackageLoader.load(p).getRules().values())
            {
                String id = Objects.requireNonNull(rule.getCore()).getId();
                if (!seen.add(id))
                {
                    continue;
                }
                if (rule.getLoadError() != null)
                {
                    throw new IllegalStateException(id + ": " + rule.getLoadError());
                }
                JsonNode body = Objects.requireNonNull(bodies.get(id), id);
                if ("Dataset".equals(body.path("Sensitivity").asText("")))
                {
                    datasetSensitive.add(id);
                }
                out.addAll(pairs(rule, ownDomainsAcrossPackages(body, packageScopes.get(id))));
            }
        }
        return new Census(out, seen.size(), datasetSensitive);
    }


    /**
     * Every shipped rule as the engine's loader returns it, keyed by id (first package wins, as the
     * census does).
     *
     * @return id → loaded rule
     * @throws IOException
     *             when the shipped corpus cannot be read
     */
    static Map<String, Rule> shippedRules() throws IOException
    {
        Map<String, Rule> out = new LinkedHashMap<>();
        try (Stream<Path> s = Files.list(CorpusPaths.rules()))
        {
            for (Path p : s.filter(f -> f.getFileName().toString().startsWith("rules-")
                    && f.getFileName().toString().endsWith(".json")).sorted().toList())
            {
                for (Rule rule : RulePackageLoader.load(p).getRules().values())
                {
                    out.putIfAbsent(Objects.requireNonNull(rule.getCore()).getId(), rule);
                }
            }
        }
        return out;
    }


    /**
     * {@code body} as the own-domain read sees it: unchanged while every package of the id carries
     * the same {@code Scope} (every rule today); else a copy whose {@code Scope.Domains.Include} is
     * {@link LegScopes#ownDomains} over the id's package scopes.
     */
    static JsonNode ownDomainsAcrossPackages(JsonNode body,
            @org.jspecify.annotations.Nullable List<JsonNode> scopes)
    {
        if (scopes == null || LegScopes.distinct(scopes).size() <= 1
                || !(body instanceof com.fasterxml.jackson.databind.node.ObjectNode o))
        {
            return body;
        }
        com.fasterxml.jackson.databind.node.ObjectNode copy = o.deepCopy();
        com.fasterxml.jackson.databind.node.ObjectNode scope = copy
                .get("Scope") instanceof com.fasterxml.jackson.databind.node.ObjectNode s ? s
                        : copy.putObject("Scope");
        com.fasterxml.jackson.databind.node.ObjectNode domains = scope
                .get("Domains") instanceof com.fasterxml.jackson.databind.node.ObjectNode d ? d
                        : scope.putObject("Domains");
        com.fasterxml.jackson.databind.node.ArrayNode include = domains.putArray("Include");
        LegScopes.ownDomains(scopes).forEach(include::add);
        return copy;
    }


    private static void collectBodies(JsonNode node, Map<String, JsonNode> out)
    {
        if (node.isObject())
        {
            JsonNode id = node.path("Core").path("Id");
            if (id.isTextual())
            {
                out.putIfAbsent(id.asText(), node);
            }
            node.forEach(child -> collectBodies(child, out));
        }
        else if (node.isArray())
        {
            node.forEach(child -> collectBodies(child, out));
        }
    }


    /**
     * The absent-true pairs of one loaded rule, de-duplicated by column (the first shape seen wins;
     * a column is mf-discharged / gated / guarded as a property of the rule, not the leaf).
     *
     * @param rule
     *            the rule as the loader returns it (native expression installed)
     * @param json
     *            the shipped rule body (for the gates and {@code Requirements.Datasets} as written)
     * @return the pairs, in Check order
     */
    static List<Pair> pairs(Rule rule, JsonNode json)
    {
        Probe probe = probe(rule);
        Rule spec = probe.spec();
        EvaluationContext ctx = probe.ctx();
        TypeExpectations expectations = probe.expectations();
        Set<String> triggers = upper(liveTriggers(probe));
        boolean declaresKey = rule.getOutcome() != null
                && rule.getOutcome().getMessageFolded() != null;
        Set<String> gates = upper(writtenGates(json));
        boolean supplementalDataset = declaresSupplementalDataset(json);
        String checkText = json.path("Check").toString();

        Map<String, Pair> out = new LinkedHashMap<>();
        for (Expr root : compiledRoots(spec))
        {
            List<Leaf> leaves = new ArrayList<>();
            collect(root, false, leaves);
            // ⭐ guards are per LEAF (review round 1, HIGH-1): only a positive var_exists(X) /
            // not empty(X) among the leaf's own And-ancestors' conjuncts silences it — a guard in
            // ANOTHER disjunct does not (FDA-SE2352 / EXDOSE was invisible with root-wide guards)
            java.util.IdentityHashMap<Expr, Set<String>> guards = new java.util.IdentityHashMap<>();
            Map<String, Expr> bindingMap = bindings(spec);
            leafGuards(root, false, Set.of(), guards);
            java.util.IdentityHashMap<Expr, List<Conjunct>> siblings = new java.util.IdentityHashMap<>();
            siblingConjuncts(root, false, List.of(), siblings);
            for (Leaf leaf : leaves)
            {
                Set<String> reads = FoldCapability.readColumnNames(leaf.expr());
                if (reads.size() == 2)
                {
                    for (String x : columnPairSides(leaf, ctx, expectations))
                    {
                        String written = written(x, checkText);
                        boolean dotted = x.indexOf('.') > 0;
                        String upperX = x.toUpperCase(Locale.ROOT);
                        Pair p = new Pair(rule.getCore() == null ? "?" : rule.getCore().getId(),
                                written, Shape.COLUMN_PAIR, dotted,
                                gates.contains(written.toUpperCase(Locale.ROOT)), false,
                                guards.getOrDefault(leaf.expr(), Set.of()).contains(upperX)
                                        || decidedFalseBySibling(
                                                siblings.getOrDefault(leaf.expr(), List.of()), x,
                                                ctx, expectations),
                                declaresKey && !dotted && triggers.contains(upperX));
                        Pair prior = out.get(written);
                        if (prior == null || (prior.guarded() && !p.guarded()))
                        {
                            out.put(written, p);
                        }
                    }
                    continue;
                }
                if (reads.size() != 1)
                {
                    continue;
                }
                String x = reads.iterator().next();
                // a glob (`*DT`, `*`) binds only the columns a dataset HAS — a per-variable cursor
                // over present names — so it is never absent and never floods
                if (x.indexOf('*') >= 0 || !hasRowLevelSibling(leaf, x, leaves, bindingMap)
                        || !absentTrue(leaf, x, ctx, expectations))
                {
                    continue;
                }
                String written = written(x, checkText);
                String upperX = x.toUpperCase(Locale.ROOT);
                boolean dotted = x.indexOf('.') > 0;
                boolean gated = gates.contains(written.toUpperCase(Locale.ROOT));
                Shape shape = shapeOf(leaf.expr());
                Pair p = new Pair(rule.getCore() == null ? "?" : rule.getCore().getId(), written,
                        shape, dotted, gated,
                        // R-4.11b (c): a supplemental dataset delivers a QUALIFIER, which a rule
                        // tests by an empty-family leaf (the SUPP-QNAM pivot's spelling)
                        supplementalDataset && !gated && shape == Shape.EMPTY,
                        guards.getOrDefault(leaf.expr(), Set.of()).contains(upperX),
                        declaresKey && !dotted && triggers.contains(upperX));
                // the same column in several leaves or levels: an unguarded leaf wins — one open
                // leaf is enough to flood (review round 1: putIfAbsent kept the first, guarded one)
                Pair prior = out.get(written);
                if (prior == null || (prior.guarded() && !p.guarded()))
                {
                    out.put(written, p);
                }
            }
            // ⭐ the filter= of a cross-domain call (PACK J review RB5 #6): its leaves read THAT
            // table's columns, which the leaf walk above does not reach as such
            for (Pair p : foreignFilterPairs(rule, root, spec, gates, json))
            {
                Pair prior = out.get(p.column());
                if (prior == null || (prior.guarded() && !p.guarded()))
                {
                    out.put(p.column(), p);
                }
            }
            // ⭐ the target and positive filter conjuncts of a negatively consumed cross-domain
            // binding (PLAN-absent-column-referential-targets I1): flood only through the
            // consumer's polarity, which the leaf folds above do not have
            for (Pair p : referentialPairs(rule, root, spec, gates, json))
            {
                out.putIfAbsent(p.column(), p);
            }
        }
        return new ArrayList<>(out.values());
    }


    /**
     * The referential pairs of {@code root} ({@code PLAN-absent-column-referential-targets} I1,
     * I10; AC-Q1, AC-P3, AC-P7): for every {@code $}-binding the root reads NEGATIVELY — the right
     * operand of {@code X not in $b}, or of {@code X in $b} under an odd number of {@code not}s —
     * whose expression is a call carrying {@code domain="D"}, one {@link Shape#REFERENTIAL_TARGET}
     * pair {@code D.COL} per target column (the call's first positional argument: a column, or a
     * list of columns for a tuple), and one {@link Shape#REFERENTIAL_FILTER} pair per POSITIVE
     * conjunct of its {@code filter=} (a leaf that is false on its column's absence, at the top
     * level of the filter's {@code and}s) whose column is not already a target. An absent target
     * answers the binding's NVE default ({@code [""]}), an absent positive filter column keeps no
     * row ({@code []}); either way {@code not in} is true on every candidate row. A positive
     * consumer ({@code X in $b}) raises nothing: absent, the leaf is false and the rule silent
     * (R-5.22). ⚑ A binding over the rule's OWN scoped dataset ({@code domain="AE"} on an
     * {@code AE}-scoped rule, AC-P7) is not raised: that dataset cannot be absent while the rule
     * runs on it. As {@link #foreignFilterPairs}, the root must read per record. ⚠ Out of reach: a
     * filter conjunct inside an {@code or} (one absent alternative does not empty the filter) and a
     * binding that wraps the call in another function; none is consumed negatively in the corpus at
     * the widening.
     */
    static List<Pair> referentialPairs(Rule rule, Expr root, Rule spec, Set<String> gates,
            JsonNode json)
    {
        if (!rowLevel(root, "", bindings(spec), new HashSet<>()))
        {
            return List.of();
        }
        Map<String, Expr> raw = new LinkedHashMap<>();
        for (CompiledBinding b : spec.bindingOrder())
        {
            raw.put(bindingName(b.name()), b.expression());
        }
        Set<String> own = new HashSet<>();
        json.path("Scope").path("Domains").path("Include")
                .forEach(n -> own.add(n.asText().toUpperCase(Locale.ROOT)));
        List<Leaf> leaves = new ArrayList<>();
        collect(root, false, leaves);
        Set<String> negative = new LinkedHashSet<>();
        for (Leaf leaf : leaves)
        {
            if (leaf.expr() instanceof Expr.Binary b
                    && ((b.op() == Expr.BinOp.NOT_IN && !leaf.negated())
                            || (b.op() == Expr.BinOp.IN && leaf.negated()))
                    && b.right() instanceof Expr.Ref r && r.kind() == OperandKind.OPERATION_REF)
            {
                negative.add(bindingName(r.name()));
            }
        }
        String text = json.path("Check").toString() + json.path("Bindings").toString();
        String id = rule.getCore() == null ? "?" : rule.getCore().getId();
        Map<String, Pair> out = new LinkedHashMap<>();
        for (String name : negative)
        {
            if (!(raw.get(name) instanceof Expr.Call call) || call.args().isEmpty())
            {
                continue;
            }
            Expr domainArg = call.kwargs()
                    .get(net.cumba.corej.core.exec.GroupedAggregate.DOMAIN_PARAMETER);
            String domain = domainArg == null ? null : datasetOf(domainArg);
            // ⚠ AC-P7 is wider than its reasoning (round review B-L1, speculative): it skips the
            // whole binding when its dataset is in Scope.Domains.Include, although (1) an
            // own-dataset FILTER column (AEOUT on an AE-scoped rule) can be absent while the
            // dataset cannot, and (2) a multi-domain Include would also hide a dataset that can
            // really be absent while the rule runs on another one. Measured 2026-11-01: it hides
            // only FDA-SD9749 and no multi-domain Include names a domain= dataset - narrow it the
            // day a second rule meets either case.
            if (domain == null || own.contains(domain.toUpperCase(Locale.ROOT)))
            {
                continue;
            }
            Set<String> targets = new LinkedHashSet<>();
            for (Expr t : targetColumns(call.args().get(0)))
            {
                if (t instanceof Expr.Ref ref && ref.kind() == OperandKind.COLUMN)
                {
                    targets.add(unqualified(ref.name(), domain));
                }
            }
            for (String t : targets)
            {
                String column = domain + "." + written(t, text);
                out.putIfAbsent(column, new Pair(id, column, Shape.REFERENTIAL_TARGET, true,
                        gates.contains(column.toUpperCase(Locale.ROOT)), false, false, false));
            }
            Expr filter = call.kwargs()
                    .get(net.cumba.corej.core.exec.GroupedAggregate.FILTER_PARAMETER);
            if (filter == null)
            {
                continue;
            }
            TypeExpectations expectations = TypeExpectations.of(List.of(filter));
            EvaluationContext ctx = filterContext(domain, expectations);
            List<Leaf> conjuncts = new ArrayList<>();
            topConjuncts(filter, conjuncts);
            for (Leaf leaf : conjuncts)
            {
                Set<String> reads = FoldCapability.readColumnNames(leaf.expr());
                if (reads.size() != 1)
                {
                    continue;
                }
                String x = reads.iterator().next();
                String bare = unqualified(x, domain);
                // review RV-OD2 M1 (rule round 2026-11-SA): a filter comparing the column with one
                // of the rule's single-valued dataset-level bindings (RDOMAIN == $domain,
                // $domain: upper(ds_domain())) is the literal comparison's shape - the binding is
                // an opaque, non-missing value, so an absent column (read "") is never equal to it;
                // unresolved, the fold decided nothing and the pair went unraised
                Leaf folded = new Leaf(opaqueScalarBindings(leaf.expr(), raw), leaf.negated());
                if (x.indexOf('*') >= 0 || targets.stream().anyMatch(bare::equalsIgnoreCase)
                        || absentVerdict(folded, x, ctx,
                                expectations) != BroadcastFold.Verdict.FALSE)
                {
                    continue;
                }
                String column = domain + "." + written(bare, text);
                out.putIfAbsent(column, new Pair(id, column, Shape.REFERENTIAL_FILTER, true,
                        gates.contains(column.toUpperCase(Locale.ROOT)), false, false, false));
            }
        }
        return new ArrayList<>(out.values());
    }

    /** The stand-in value of a single-valued dataset-level binding (RV-OD2 M1). */
    static final String OPAQUE_BINDING_VALUE = "<an opaque dataset-level value>";

    /**
     * The scalar functions a single-valued dataset-level binding may be built of: the evaluated
     * dataset's own metadata and element-wise string functions over it — no column, no list.
     */
    private static final Set<String> SCALAR_DATASET_LEVEL_CALLS = Set.of("ds_domain", "ds_name",
            "ds_label", "upper", "lower", "prefix", "suffix", "concat", "substr", "strip");

    /**
     * {@code e} with every {@code $} reference to a single-valued dataset-level binding of
     * {@code aBindings} replaced by one opaque, non-missing string literal (review RV-OD2 M1): the
     * binding reads no column and returns one value (its expression is built of literals and
     * {@link #SCALAR_DATASET_LEVEL_CALLS} only), so a comparison with it folds as the literal
     * comparison it stands for. Any other binding stays as written.
     */
    static Expr opaqueScalarBindings(Expr e, Map<String, Expr> aBindings)
    {
        return switch (e)
        {
        case Expr.Ref r when r.kind() == OperandKind.OPERATION_REF
                && aBindings.containsKey(bindingName(r.name()))
                && scalarDatasetLevel(aBindings.get(bindingName(r.name()))) -> new Expr.Lit(
                        Expr.LitKind.STRING, OPAQUE_BINDING_VALUE);
        case Expr.Call c ->
        {
            List<Expr> args = new ArrayList<>();
            c.args().forEach(a -> args.add(opaqueScalarBindings(a, aBindings)));
            Map<String, Expr> kwargs = new LinkedHashMap<>();
            c.kwargs().forEach((k, v) -> kwargs.put(k, opaqueScalarBindings(v, aBindings)));
            yield new Expr.Call(c.name(), args, kwargs);
        }
        case Expr.Binary b -> new Expr.Binary(b.op(), opaqueScalarBindings(b.left(), aBindings),
                opaqueScalarBindings(b.right(), aBindings));
        case Expr.Not n -> new Expr.Not(opaqueScalarBindings(n.inner(), aBindings));
        default -> e;
        };
    }


    /** Whether {@code e} is built of literals and scalar dataset-level calls only. */
    static boolean scalarDatasetLevel(@org.jspecify.annotations.Nullable Expr e)
    {
        return switch (e)
        {
        case null -> false;
        case Expr.Lit l -> l.kind() == Expr.LitKind.STRING || l.kind() == Expr.LitKind.NUMBER;
        case Expr.Call c -> SCALAR_DATASET_LEVEL_CALLS.contains(c.name())
                && c.args().stream().allMatch(AbsentTrueLeafDetector::scalarDatasetLevel)
                && c.kwargs().values().stream()
                        .allMatch(AbsentTrueLeafDetector::scalarDatasetLevel);
        default -> false;
        };
    }


    /** A call's target operand as a list of expressions: a list literal's members, else itself. */
    private static List<Expr> targetColumns(Expr target)
    {
        if (target instanceof Expr.Lit lit && lit.value() instanceof List<?> members)
        {
            List<Expr> out = new ArrayList<>();
            members.forEach(m -> out.add((Expr) m));
            return out;
        }
        return List.of(target);
    }


    /**
     * The leaves of {@code e}'s top-level {@code and}s (a leaf inside an {@code or} is skipped).
     */
    private static void topConjuncts(Expr e, List<Leaf> out)
    {
        switch (e)
        {
        case Expr.And and -> and.parts().forEach(p -> topConjuncts(p, out));
        case Expr.Or _ ->
        {
            // one absent alternative does not empty the filter
        }
        default -> out.add(new Leaf(e, false));
        }
    }

    /**
     * A {@code filter=} of a call reading another table ({@code domain=}) and the table it filters.
     *
     * @param domain
     *            the {@code domain=} dataset as written ({@code "DS"}, {@code SUPP--})
     * @param filter
     *            the filter, evaluated per record of that table
     */
    record ForeignFilter(String domain, Expr filter)
    {
    }

    /**
     * The absent-true pairs of the cross-domain filters {@code root} reaches (PACK J review RB5
     * #6). A {@code filter=} under {@code domain=} is evaluated per record of THAT table, on its
     * own context and under its own type expectations ({@code GroupedAggregate.tableContext}: no
     * joins, no SUPP merge, {@code TypeExpectations.of(filter)}), so each of its single-column
     * leaves is folded with its column absent on a stand-in table of the filter's domain. An
     * absent-true leaf makes the filter keep every record its other conjuncts keep (a lone leaf:
     * every record) — the filter's condition is erased by the absence, as an absent-true Check leaf
     * erases the Check's. The pair is {@code <domain>.<column>}, the spelling the rule's
     * {@code Requirements.Variables} gate it with ({@code DS.DSUSCHFL}), {@link Pair#dotted()}, and
     * never a {@code Message_Folded} trigger (the trigger test reads the evaluated table only).
     * Guards are the filter's own ({@link #leafGuards} over the filter). No sibling is asked of the
     * filter (a lone leaf is the whole erasure), but the ROOT must read per record
     * ({@link #rowLevel}): a root decided once per dataset ({@code record_count(domain="TS",
     * filter=(…)) == 0}) reports a wrong selection once, never per record. The calls are the inline
     * ones of the root and those of every {@code $}-binding it reaches, transitively.
     * <p>
     * ⚠ Not this method's: an absent-FALSE filter leaf ({@code DSDECOD == "DEATH"} on a DS without
     * {@code DSDECOD}) selects NO record, which floods only where the Check reads the binding
     * negatively ({@code USUBJID not in $deaths}), and the call's TARGET column (measured
     * 2026-10-26: {@code FDA-SD1379} / {@code PMDA-SD1379}'s {@code ETCD not in $se_etcd},
     * {@code $se_etcd = distinct(ETCD, domain="SE")}, fires on every TE record of a study whose SE
     * lacks ETCD) — both need the consumer's polarity, which {@link #referentialPairs} reads; a
     * {@code filter=} without {@code domain=} reads the evaluated table and is the leaf walk's.
     * </p>
     */
    static List<Pair> foreignFilterPairs(Rule rule, Expr root, Rule spec, Set<String> gates,
            JsonNode json)
    {
        Map<String, Expr> bindingMap = bindings(spec);
        if (!rowLevel(root, "", bindingMap, new HashSet<>()))
        {
            return List.of();
        }
        Map<String, Expr> raw = new LinkedHashMap<>();
        for (CompiledBinding b : spec.bindingOrder())
        {
            raw.put(bindingName(b.name()), b.expression());
        }
        List<ForeignFilter> filters = new ArrayList<>();
        foreignFilters(root, raw, new HashSet<>(), filters);
        String text = json.path("Check").toString() + json.path("Bindings").toString();
        String id = rule.getCore() == null ? "?" : rule.getCore().getId();
        List<Pair> out = new ArrayList<>();
        for (ForeignFilter f : filters)
        {
            Expr filter = f.filter();
            TypeExpectations expectations = TypeExpectations.of(List.of(filter));
            EvaluationContext ctx = filterContext(f.domain(), expectations);
            List<Leaf> leaves = new ArrayList<>();
            collect(filter, false, leaves);
            java.util.IdentityHashMap<Expr, Set<String>> guards = new java.util.IdentityHashMap<>();
            leafGuards(filter, false, Set.of(), guards);
            for (Leaf leaf : leaves)
            {
                // the columns the leaf reads on ITS table: a nested foreign reader's own columns
                // are skipped by readColumnNames itself (PLAN-fold-lint-foreign-filter-columns
                // D-F1)
                Set<String> reads = FoldCapability.readColumnNames(leaf.expr());
                if (reads.size() != 1)
                {
                    continue;
                }
                String x = reads.iterator().next();
                if (x.indexOf('*') >= 0 || !absentTrue(leaf, x, ctx, expectations))
                {
                    continue;
                }
                String bare = unqualified(x, f.domain());
                String column = f.domain() + "." + written(bare, text);
                Set<String> guard = guards.getOrDefault(leaf.expr(), Set.of());
                out.add(new Pair(id, column, shapeOf(leaf.expr()), true,
                        gates.contains(column.toUpperCase(Locale.ROOT)), false,
                        guard.contains(x.toUpperCase(Locale.ROOT))
                                || guard.contains(bare.toUpperCase(Locale.ROOT)),
                        false));
            }
        }
        return out;
    }


    /**
     * Every {@code filter=} of a call carrying {@code domain=} that {@code e} reaches: inline,
     * nested (a nested call's filter is its own domain's), and through every {@code $}-binding
     * read, transitively, each binding once.
     */
    static void foreignFilters(Expr e, Map<String, Expr> bindings, Set<String> seen,
            List<ForeignFilter> out)
    {
        switch (e)
        {
        case Expr.Ref r when r.kind() == OperandKind.OPERATION_REF ->
        {
            String name = bindingName(r.name());
            Expr b = bindings.get(name);
            if (b != null && seen.add(name))
            {
                foreignFilters(b, bindings, seen, out);
            }
        }
        case Expr.Call c ->
        {
            Expr domain = c.kwargs()
                    .get(net.cumba.corej.core.exec.GroupedAggregate.DOMAIN_PARAMETER);
            Expr filter = c.kwargs()
                    .get(net.cumba.corej.core.exec.GroupedAggregate.FILTER_PARAMETER);
            String name = domain == null ? null : datasetOf(domain);
            if (name != null && filter != null)
            {
                out.add(new ForeignFilter(name, filter));
            }
            c.args().forEach(a -> foreignFilters(a, bindings, seen, out));
            c.kwargs().values().forEach(a -> foreignFilters(a, bindings, seen, out));
        }
        case Expr.Binary b ->
        {
            foreignFilters(b.left(), bindings, seen, out);
            foreignFilters(b.right(), bindings, seen, out);
        }
        case Expr.And a -> a.parts().forEach(p -> foreignFilters(p, bindings, seen, out));
        case Expr.Or o -> o.parts().forEach(p -> foreignFilters(p, bindings, seen, out));
        case Expr.Not n -> foreignFilters(n.inner(), bindings, seen, out);
        case Expr.Lit lit when lit.value() instanceof List<?> members -> members
                .forEach(m -> foreignFilters((Expr) m, bindings, seen, out));
        case Expr.Ref _,Expr.Lit _ ->
        {
            // a column, a scalar literal: no call
        }
        }
    }


    /**
     * The dataset a {@code domain=} argument names — a string literal or a bare name — else null.
     */
    private static @org.jspecify.annotations.Nullable String datasetOf(Expr domain)
    {
        return switch (domain)
        {
        case Expr.Lit lit when lit.value() instanceof String s -> s;
        case Expr.Ref r when r.kind() == OperandKind.COLUMN -> r.name();
        default -> null;
        };
    }


    /** {@code x} without a leading {@code <domain>.} qualifier (the engine strips it, D9). */
    private static String unqualified(String x, String domain)
    {
        int dot = x.indexOf('.');
        return dot > 0 && x.substring(0, dot).equalsIgnoreCase(domain) ? x.substring(dot + 1) : x;
    }


    /**
     * The context a cross-domain filter is folded on: a stand-in table of the filter's domain (an
     * anchor column only — every column the filter reads is absent), the filter's own type
     * expectations, no joins, no SUPP merge, no variables (the engine's {@code tableContext}).
     */
    static EvaluationContext filterContext(String domain, TypeExpectations expectations)
    {
        return EvaluationContext.builder()
                .table(MockTable.of().name(domain).col(ANCHOR, "v").build()).domainName(domain)
                .numericExpectedColumns(expectations.numericDefaultColumns())
                .numericExpectedDynamicSites(expectations.numericDynamicSites()).build();
    }

    /**
     * A rule specialised under {@link #PREFIX}, on its census context (the gated columns present,
     * every other column absent), with its type expectations.
     *
     * @param spec
     *            the specialised rule
     * @param ctx
     *            the census context
     * @param expectations
     *            the specialised rule's type expectations
     */
    record Probe(Rule spec, EvaluationContext ctx, TypeExpectations expectations)
    {
    }

    /** The census probe of a loaded rule — the context the coverage census builds. */
    static Probe probe(Rule rule)
    {
        Rule spec = Objects.requireNonNull(RuleSpecialiser.specialise(rule, null, PREFIX));
        MockTable table = MockTable.of().name(PREFIX).col(ANCHOR, "v");
        for (String gated : FoldCapability.guaranteedPresent(spec, PREFIX))
        {
            if (!gated.equalsIgnoreCase(ANCHOR) && gated.indexOf('.') < 0)
            {
                table.col(gated, "v");
            }
        }
        EvaluationContext ctx = FoldCapability.censusContext(spec, table.build(), PREFIX);
        return new Probe(spec, ctx, TypeExpectations.forRule(spec));
    }


    /**
     * The rule's live {@code Message_Folded} triggers ({@link FoldCapability#triggers}: a
     * polarity-live {@code empty}-family leaf over a plain column outside
     * {@code Keep_Row_Findings}), as the specialised Check names them ({@code --} resolved to
     * {@link #PREFIX}).
     */
    static Set<String> liveTriggers(Probe probe)
    {
        return FoldCapability
                .triggers(probe.spec(), probe.ctx(), EmptyColumnCollapse
                        .resolveKeepRowFindings(probe.spec().getOutcome(), probe.ctx()))
                .blank().keySet();
    }


    /**
     * {@code name} as the specialised Check names it: a leading {@code --} resolved to
     * {@link #PREFIX}, as {@code RuleSpecialiser} resolves it (the inverse of {@link #written}).
     */
    static String specialised(String name)
    {
        String n = name.trim();
        return n.startsWith("--") ? PREFIX + n.substring(2) : n;
    }

    /** A leaf of a compiled root and its polarity. */
    record Leaf(Expr expr, boolean negated)
    {
    }

    private static void collect(Expr e, boolean negated, List<Leaf> out)
    {
        switch (e)
        {
        case Expr.Not not -> collect(not.inner(), !negated, out);
        case Expr.And and -> and.parts().forEach(p -> collect(p, negated, out));
        case Expr.Or or -> or.parts().forEach(p -> collect(p, negated, out));
        default -> out.add(new Leaf(e, negated));
        }
    }


    /**
     * The compiled roots: the per-level expressions of a level-keyed Check, else the single
     * compiled Check (the same choice {@code FoldCapability.compiledRoots} makes; the authored text
     * is never read).
     */
    static List<Expr> compiledRoots(Rule spec)
    {
        List<Expr> roots = new ArrayList<>();
        if (spec.getCheckLevelExprs() != null)
        {
            roots.addAll(spec.getCheckLevelExprs().values());
        }
        else if (spec.getCheckExpr() != null)
        {
            roots.add(spec.getCheckExpr());
        }
        if (roots.isEmpty())
        {
            // an ADaM template rule is compiled per expansion only (WildcardExpander), so its
            // specialised form carries no compiled Check: the parsed authored expression of EVERY
            // level is the one form there is — FoldCapability's own fallback, for the same rules,
            // with a nested all / any / not kept as its combinator
            for (LevelCheck level : spec.effectiveCheckLevels().values())
            {
                Expr e = asExpr(level.condition());
                if (e != null)
                {
                    roots.add(e);
                }
            }
        }
        return roots;
    }


    /** An authored condition as an expression, its {@code all} / {@code any} / {@code not} kept. */
    private static @org.jspecify.annotations.Nullable Expr asExpr(
            @org.jspecify.annotations.Nullable CheckCondition c)
    {
        return switch (c)
        {
        case CheckConditionExpression ce -> ce.expr();
        case CheckConditionAll all -> new Expr.And(all.getConditions().stream()
                .map(AbsentTrueLeafDetector::asExpr).filter(Objects::nonNull).toList());
        case CheckConditionAny any -> new Expr.Or(any.getConditions().stream()
                .map(AbsentTrueLeafDetector::asExpr).filter(Objects::nonNull).toList());
        case CheckConditionNot not ->
        {
            Expr inner = asExpr(not.getCondition());
            yield inner == null ? null : new Expr.Not(inner);
        }
        case null -> null;
        };
    }


    /**
     * Whether {@code leaf}, with its one column {@code x} absent, is TRUE after its polarity — the
     * runner's own fold ({@link BroadcastFold#fold}, the absent arm on). A dotted read is renamed
     * to a plain absent stand-in that carries the dotted name's own type expectation (D76).
     */
    static boolean absentTrue(Leaf leaf, String x, EvaluationContext ctx,
            TypeExpectations expectations)
    {
        return absentVerdict(leaf, x, ctx, expectations) == BroadcastFold.Verdict.TRUE;
    }

    /** The fixed label {@link #CENSUS_LABELS} answers for every qualifier fragment. */
    static final String CENSUS_LABEL = "Census Qualifier Label";

    /**
     * The fixed name {@link #CENSUS_LABELS} answers for every label (meta
     * {@code PLAN-engine-model-qualifier-fragment} G-414, FQ-D14).
     */
    static final String CENSUS_NAME = "CENSUSQ";

    /** The codelists {@link #CENSUS_LABELS} serves for {@code pk_normalization} (U4). */
    private static final Set<String> CENSUS_PK_CODELISTS = Set.of("PKPARMCD", "PKPARM");

    /**
     * The census's stand-in CDISC Library: it serves the SDTM model's qualifier labels and names
     * only (one fixed, non-blank label for every fragment, one fixed name for every label) and the
     * two PK parameter codelists without a term (U4) — every other lookup answers empty, and
     * {@link #absentVerdict} attaches it only to a leaf that reads {@code model_qualifier_label},
     * {@code model_qualifier_name} or {@code pk_normalization}. T2 round 1 M1 of meta
     * {@code PLAN-corej-sdtm-thin-domain-increment}, replacing a catch that turned every
     * provider-backed leaf UNKNOWN; the reverse joined with meta
     * {@code PLAN-engine-model-qualifier-fragment} G-414 (FQ-D14).
     */
    static final MetadataProvider CENSUS_LABELS = new MetadataProvider()
    {

        @Override
        public QualifierLabel getModelQualifierLabel(String aFragment)
        {
            return new QualifierLabel.Label(CENSUS_LABEL);
        }


        @Override
        public QualifierName getModelQualifierName(String aLabel)
        {
            return new QualifierName.Name(CENSUS_NAME);
        }


        // U4: the PK parameter codelists, present and empty - every code's class is missing
        @Override
        public Optional<ICodeList> getCodelist(String aCodelistName)
        {
            return CENSUS_PK_CODELISTS.contains(aCodelistName)
                    ? Optional.of(TestMetadataFixtures.codelist(aCodelistName).build())
                    : Optional.empty();
        }


        @Override
        public List<String> getRequiredVariables(String domain)
        {
            return List.of();
        }


        @Override
        public List<String> getExpectedVariables(String domain)
        {
            return List.of();
        }


        @Override
        public List<String> getColumnOrder(String domain)
        {
            return List.of();
        }


        @Override
        public boolean isDomainCustom(String domain)
        {
            return false;
        }


        @Override
        public List<String> getCodelistTerms(String codelistCode)
        {
            return List.of();
        }


        @Override
        public Map<String, String> getVariableMetadata(String domain, String variable)
        {
            return Map.of();
        }


        @Override
        public List<Map<String, String>> getDomainVariables(String domain)
        {
            return List.of();
        }


        @Override
        public Map<String, String> getDatasetMetadata(String domain)
        {
            return Map.of();
        }


        @Override
        public Optional<Boolean> isCodelistExtensible(String codelistName)
        {
            return Optional.empty();
        }


        @Override
        public String getStandard()
        {
            return "";
        }
    };

    /**
     * The leaf's verdict with its one column {@code x} absent, after its polarity: TRUE (it fires
     * on every row of an absent column), FALSE (a positive test: silent on one), or UNKNOWN (not
     * decided by the absence alone).
     */
    static BroadcastFold.Verdict absentVerdict(Leaf leaf, String x, EvaluationContext ctx,
            TypeExpectations expectations)
    {
        EvaluationContext c = ctx;
        // ⭐ Every column is folded through the ABSENT stand-in, whatever its kind: a gated column
        // is PRESENT on the census context — a bare one in its table, a qualified one of a
        // declared join through that join's presence-only part (FoldCapability.censusContext) —
        // so a direct fold would read it and decide nothing (R-4.11e's gated pairs need the absent
        // reading too); an ungated qualified column is absent there like an ungated bare one;
        // and a marker template binds no capture there. The stand-in
        // carries the original name's own type expectation (D76), so a plain ungated column folds
        // exactly as it would under its own name.
        Expr e = rename(leaf.expr(), x);
        if (expectations.numericExpected(x))
        {
            Set<String> numeric = new HashSet<>(ctx.getNumericExpectedColumns());
            numeric.add(STAND_IN);
            c = ctx.toBuilder().numericExpectedColumns(numeric).build();
        }
        String printed = ExpressionPrinter.print(e);
        if (c.getLibraryProvider() == null && (printed.contains(ModelQualifierLabel.NAME + "(")
                || printed.contains(ModelQualifierName.NAME + "(")
                || printed.contains(PkNormalization.NAME + "(")))
        {
            // ⭐ A leaf reading model_qualifier_label (COREJ-SDTM-3417, the first corpus reader of
            // G-400; meta PLAN-corej-sdtm-thin-domain-increment, T2 round 1 M1) needs a CDISC
            // Library answer, which the census context does not carry. CENSUS_LABELS answers every
            // fragment with one fixed label, the shape of a served model, so the absent arm decides
            // like any other comparison (FATEST != model_qualifier_label(FATESTCD) with FATEST
            // absent reads "" - FATEST is character, D76 - and "" != "label" is TRUE). Scoped to
            // this function only: any other library call still meets no provider and fails the
            // census loudly, never a silent UNKNOWN. Its reverse, model_qualifier_name (G-414, meta
            // PLAN-engine-model-qualifier-fragment FQ-D14), is served the same way: one fixed name
            // for every label (FATESTCD != model_qualifier_name(FATEST) with FATESTCD absent reads
            // "" != "CENSUSQ", TRUE). pk_normalization (meta PLAN-corej-engine-pack-l-gaps U4,
            // CDISC-CG0555 - CG0560) is served the same way: the census CT holds the two PK
            // parameter codelists without a term, so a code reads the computed missing (an absent
            // PPTESTCD reads "", whose class is missing) and pk_normalization(X) == "dose" folds
            // FALSE, never a guessed class.
            c = c.toBuilder().libraryProvider(CENSUS_LABELS).build();
        }
        BroadcastFold.Verdict v = BroadcastFold.fold(e, c, false);
        if (!leaf.negated() || v == BroadcastFold.Verdict.UNKNOWN)
        {
            return v;
        }
        return v == BroadcastFold.Verdict.TRUE ? BroadcastFold.Verdict.FALSE
                : BroadcastFold.Verdict.TRUE;
    }


    /**
     * {@code e} with every reference to {@code x} — plain, {@code --}-templated, ADaM-marker or
     * dotted — replaced by {@link #STAND_IN}.
     */
    static Expr rename(Expr e, String x)
    {
        return replace(e, x, new Expr.Ref(STAND_IN, OperandKind.COLUMN));
    }


    /**
     * {@code e} with every reference to {@code x} — plain, {@code --}-templated, ADaM-marker or
     * dotted — replaced by {@code with}.
     */
    static Expr replace(Expr e, String x, Expr with)
    {
        return switch (e)
        {
        case Expr.Ref r when (r.kind() == OperandKind.DOTTED_REF
                || r.kind() == OperandKind.WILDCARD_COLUMN || r.kind() == OperandKind.COLUMN)
                && r.name().equals(x) -> with;
        case Expr.Call c ->
        {
            List<Expr> args = new ArrayList<>();
            c.args().forEach(a -> args.add(replace(a, x, with)));
            Map<String, Expr> kwargs = new LinkedHashMap<>();
            c.kwargs().forEach((k, v) -> kwargs.put(k, replace(v, x, with)));
            yield new Expr.Call(c.name(), args, kwargs);
        }
        case Expr.Binary b -> new Expr.Binary(b.op(), replace(b.left(), x, with),
                replace(b.right(), x, with));
        case Expr.And a -> new Expr.And(a.parts().stream().map(p -> replace(p, x, with)).toList());
        case Expr.Or o -> new Expr.Or(o.parts().stream().map(p -> replace(p, x, with)).toList());
        case Expr.Not n -> new Expr.Not(replace(n.inner(), x, with));
        default -> e;
        };
    }

    /** The comparison operators a column-vs-column leaf is read under (VS3). */
    private static final Set<Expr.BinOp> COMPARISONS = Set.of(Expr.BinOp.EQ, Expr.BinOp.NEQ,
            Expr.BinOp.LT, Expr.BinOp.GT, Expr.BinOp.LE, Expr.BinOp.GE);

    /**
     * The columns a column-vs-column comparison {@code X op Y} is absent-true for (VS-Q6): each
     * side's one column folded absent, the other side's column given a populated value
     * ({@link #populated}). Empty for any other two-column leaf (a call over two columns, an
     * arithmetic side), a side reading a glob, or a side reading no column or two.
     *
     * @param leaf
     *            the leaf and its polarity
     * @param ctx
     *            the census context
     * @param expectations
     *            the rule's type expectations
     * @return the absent-true columns, in operand order
     */
    static List<String> columnPairSides(Leaf leaf, EvaluationContext ctx,
            TypeExpectations expectations)
    {
        if (!(leaf.expr() instanceof Expr.Binary b) || !COMPARISONS.contains(b.op()))
        {
            return List.of();
        }
        Set<String> left = FoldCapability.readColumnNames(b.left());
        Set<String> right = FoldCapability.readColumnNames(b.right());
        if (left.size() != 1 || right.size() != 1)
        {
            return List.of();
        }
        String l = left.iterator().next();
        String r = right.iterator().next();
        if (l.equals(r) || l.indexOf('*') >= 0 || r.indexOf('*') >= 0)
        {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String[] side : List.of(new String[]
        {
                l, r
        }, new String[]
        {
                r, l
        }))
        {
            Expr withOther = replace(b, side[1], populated(b, side[1], expectations));
            if (absentTrue(new Leaf(withOther, leaf.negated()), side[0], ctx, expectations))
            {
                out.add(side[0]);
            }
        }
        return out;
    }


    /**
     * A populated value for the column {@code other} of the comparison {@code b}, of the family the
     * comparison routes by (its first side's marker, then the other's — the compiler's
     * {@code family()} order): a calendar date for {@code date} / {@code date_part}, a time of day
     * for {@code time} / {@code time_part}, an ISO duration for {@code duration} /
     * {@code duration_between}, digit text under {@code num}; on the plain route a number where the
     * rule reads {@code other} as one, else a word.
     */
    static Expr populated(Expr.Binary b, String other, TypeExpectations expectations)
    {
        String family = markerName(b.left());
        if (family == null)
        {
            family = markerName(b.right());
        }
        String text = family == null ? null : collectedSample(b, other);
        if (text == null && family != null)
        {
            text = sampleFor(family);
        }
        if (text != null)
        {
            return new Expr.Lit(Expr.LitKind.STRING, text);
        }
        return expectations.numericExpected(other) ? new Expr.Lit(Expr.LitKind.NUMBER, 5.0)
                : new Expr.Lit(Expr.LitKind.STRING, "v");
    }


    /**
     * Records, for every leaf, the conjuncts of its And-acting ancestors other than the branch the
     * leaf sits in (an {@code And}, or an {@code Or} under an odd number of {@code not}s), each
     * with its polarity. A disjunct is no sibling: a guard in another disjunct guards nothing.
     */
    static void siblingConjuncts(Expr e, boolean negated, List<Conjunct> inherited,
            java.util.IdentityHashMap<Expr, List<Conjunct>> out)
    {
        switch (e)
        {
        case Expr.Not n -> siblingConjuncts(n.inner(), !negated, inherited, out);
        case Expr.And a when !negated -> andActing(a.parts(), negated, inherited, out);
        case Expr.Or o when negated -> andActing(o.parts(), negated, inherited, out);
        case Expr.And a -> a.parts().forEach(p -> siblingConjuncts(p, negated, inherited, out));
        case Expr.Or o -> o.parts().forEach(p -> siblingConjuncts(p, negated, inherited, out));
        default -> out.put(e, inherited);
        }
    }


    private static void andActing(List<Expr> parts, boolean negated, List<Conjunct> inherited,
            java.util.IdentityHashMap<Expr, List<Conjunct>> out)
    {
        for (int i = 0; i < parts.size(); i++)
        {
            List<Conjunct> mine = new ArrayList<>(inherited);
            for (int j = 0; j < parts.size(); j++)
            {
                if (j != i)
                {
                    mine.add(new Conjunct(parts.get(j), negated));
                }
            }
            siblingConjuncts(parts.get(i), negated, mine, out);
        }
    }


    /**
     * Whether a sibling conjunct reading ONLY {@code x} is FALSE on its absence — the runner's own
     * fold, so a column pair beside {@code not empty(earliest_possible(X))} (the hull rules'
     * spelling, {@code CDISC-CG0078}'s INFO level) is guarded exactly as beside
     * {@code not empty(X)}. A conjunct reading another column too is not folded: the census context
     * holds every ungated column absent, and only {@code x} may be.
     */
    static boolean decidedFalseBySibling(List<Conjunct> siblings, String x, EvaluationContext ctx,
            TypeExpectations expectations)
    {
        for (Conjunct c : siblings)
        {
            if (FoldCapability.readColumnNames(c.expr()).equals(Set.of(x))
                    && absentVerdict(new Leaf(c.expr(), c.negated()), x, ctx,
                            expectations) == BroadcastFold.Verdict.FALSE)
            {
                return true;
            }
        }
        return false;
    }


    /**
     * ⭐ {@code PLAN-corej-engine-cdash-dates-scenarios} C-13: a populated text for {@code other}
     * when it is read by a side of {@code b} carrying the collected-date keyword
     * ({@code date(x, format=…)} / {@code time(x, format=…)}) — a value of THAT format
     * ({@link #sampleForFormat}), because the family's ISO sample is unreadable there, so the
     * census would read the side as unpositionable rather than populated; else {@code null}.
     */
    static @org.jspecify.annotations.Nullable String collectedSample(Expr.Binary b, String other)
    {
        for (Expr side : List.of(b.left(), b.right()))
        {
            if (side instanceof Expr.Call c && ("date".equals(c.name()) || "time".equals(c.name()))
                    && c.kwargs().get("format") instanceof Expr.Lit lit
                    && lit.kind() == Expr.LitKind.STRING && c.args().size() == 1
                    && reads(c.args().get(0), other))
            {
                return sampleForFormat(String.valueOf(lit.value()));
            }
        }
        return null;
    }


    /**
     * A value of the collected format {@code format}: {@code 15-JUN-2012}, {@code 15-JUN-2012
     * 10:30}, {@code 10:30}, … — the calendar day of {@link #sampleFor}'s {@code 2012-06-15}.
     */
    static String sampleForFormat(String format)
    {
        return format.replace("DD-MON-YYYY", "15-JUN-2012").replace("HH", "10").replace("MM", "30")
                .replace("SS", "45");
    }


    /** Whether {@code e} reads the column {@code name} anywhere. */
    private static boolean reads(Expr e, String name)
    {
        return switch (e)
        {
        case Expr.Ref r -> r.name().equalsIgnoreCase(name);
        case Expr.Call c -> c.args().stream().anyMatch(a -> reads(a, name))
                || c.kwargs().values().stream().anyMatch(a -> reads(a, name));
        case Expr.Binary bin -> reads(bin.left(), name) || reads(bin.right(), name);
        default -> false;
        };
    }


    /**
     * A populated text of the marker family {@code family}, else {@code null} (the plain route).
     * {@code AbsentTrueLeafDetectorTest} asserts every {@link ExprCompiler#comparisonMarkers()}
     * entry has one, so a marker the compiler gains cannot fall back to the plain route here.
     */
    static @org.jspecify.annotations.Nullable String sampleFor(String family)
    {
        return switch (family)
        {
        case "date", "date_part" -> "2012-06-15";
        case "time", "time_part" -> "10:30";
        case "duration", "duration_between" -> "P1D";
        case "num" -> "5";
        default -> null;
        };
    }


    /**
     * The routing marker a comparison side is written with, else {@code null}: the compiler's own
     * classification ({@link ExprCompiler#routingMarker} — the {@code markerOf} the comparison
     * routing reads: a conversion or mode tag, and the two-argument {@code duration_between} hull
     * operand as {@code duration}), never a transcribed list (PACK J reviews RB4 #5, J-b lane fc
     * hand-over).
     */
    private static @org.jspecify.annotations.Nullable String markerName(Expr side)
    {
        return ExprCompiler.routingMarker(side);
    }


    /**
     * The row-level sibling a flood needs: another leaf of the same root that reads, per record,
     * something OTHER than {@code x}. A dataset-level sibling (a presence test, a dataset fact, a
     * scalar binding — {@code read_value(…, mode="FIRST")}, a {@code distinct(…, domain=…)}) and a
     * same-column sibling leave the root decidable once per dataset (review round 1). ⚠ Per-record
     * reads the column-name census does not list count too (confirmation look MED-1): the members
     * of a list literal ({@code is_unique_set([USUBJID, X])}), the cursor's {@code value()}, and a
     * {@code $}-binding that is grouped ({@code record_count(group=…)}) or per-row
     * ({@code dictionary_has_decode(CMTRT)}).
     */
    static boolean hasRowLevelSibling(Leaf leaf, String x, List<Leaf> leaves,
            Map<String, Expr> bindings)
    {
        for (Leaf other : leaves)
        {
            if (other != leaf && rowLevel(other.expr(), x, bindings, new HashSet<>()))
            {
                return true;
            }
        }
        return false;
    }

    /** The calls whose result is one value per dataset, whatever their arguments read. */
    private static final Set<String> DATASET_LEVEL_CALLS = Set.of("max", "min", "max_date",
            "min_date", "earliest_date", "latest_date", "record_count", "distinct", "read_value",
            "count", "dataset_names", "study_domains", "find_vars", "codelist_terms", "sum",
            "mean");

    /**
     * Whether {@code e} reads something per record other than the column {@code x}: a column read
     * (bare, templated or dotted), the cursor's {@code value()}, a list member that does, a grouped
     * aggregate, or a binding whose own expression does. A whole-column aggregate over the primary
     * (an ungrouped {@code max(X)}), a read of another table ({@code domain=}) and a literal are
     * one value per dataset.
     */
    static boolean rowLevel(Expr e, String x, Map<String, Expr> bindings, Set<String> seen)
    {
        return switch (e)
        {
        case Expr.Ref r when r.kind() == OperandKind.OPERATION_REF ->
        {
            String name = bindingName(r.name());
            Expr b = bindings.get(name);
            // a binding the engine derived dataset-level is a literal stand-in in the map
            yield b != null && seen.add(name) && rowLevel(b, x, bindings, seen);
        }
        case Expr.Ref r when r.kind() == OperandKind.COLUMN
                || r.kind() == OperandKind.WILDCARD_COLUMN
                || r.kind() == OperandKind.DOTTED_REF -> !r.name().equalsIgnoreCase(x);
        case Expr.Lit lit when lit.value() instanceof List<?> members -> members.stream()
                .anyMatch(m -> m instanceof Expr me && rowLevel(me, x, bindings, seen));
        case Expr.Call c ->
        {
            if ("value".equals(c.name()) || RecordCount.isGrouped(c) || Distinct.isGrouped(c))
            {
                yield true;
            }
            if (EmptyColumnCollapse.readsAnotherTable(c) || DATASET_LEVEL_CALLS.contains(c.name())
                    || BroadcastFold.isExistsCall(c))
            {
                yield false;
            }
            yield c.args().stream().anyMatch(a -> rowLevel(a, x, bindings, seen))
                    || c.kwargs().values().stream().anyMatch(a -> rowLevel(a, x, bindings, seen));
        }
        case Expr.Binary b -> rowLevel(b.left(), x, bindings, seen)
                || rowLevel(b.right(), x, bindings, seen);
        case Expr.And a -> a.parts().stream().anyMatch(p -> rowLevel(p, x, bindings, seen));
        case Expr.Or o -> o.parts().stream().anyMatch(p -> rowLevel(p, x, bindings, seen));
        case Expr.Not n -> rowLevel(n.inner(), x, bindings, seen);
        // what the guarded arms above leave: a scalar literal, and a reference of any other kind
        case Expr.Ref _,Expr.Lit _ -> false;
        };
    }


    /** A binding's name as the binding map keys it ({@code $} stripped). */
    static String bindingName(String ref)
    {
        return ref.startsWith("$") ? ref.substring(1) : ref;
    }


    /**
     * The rule's bindings, name → expression, with the ENGINE's own level classification applied: a
     * binding whose derived evaluation domain ({@code CompiledBinding.domain}, installed by the
     * loader — SPEC §3.2, "a binding's level is derived") carries no row cursor is one value per
     * dataset and stands in as a literal; a row-level one keeps its expression, so a binding that
     * reads only {@code x} still counts as the same column.
     */
    static Map<String, Expr> bindings(Rule spec)
    {
        Map<String, Expr> out = new LinkedHashMap<>();
        for (CompiledBinding b : spec.bindingOrder())
        {
            boolean datasetLevel = b.domain() != null && !b.domain().rowCursor();
            out.put(bindingName(b.name()),
                    datasetLevel ? new Expr.Lit(Expr.LitKind.BOOL, true) : b.expression());
        }
        return out;
    }

    /**
     * A conjunct of a branch, with its polarity — compared structurally (the {@code Expr} records'
     * own equality).
     *
     * @param expr
     *            the conjunct, its {@code not}s stripped
     * @param negated
     *            whether an odd number of {@code not}s encloses it
     */
    record Conjunct(Expr expr, boolean negated)
    {
    }


    /**
     * An authored-absence guard of a disjunction: a branch fires on {@code column}'s absence when
     * its {@code others} conjuncts hold too.
     *
     * @param column
     *            the upper-cased column
     * @param others
     *            the absence branch's other conjuncts
     */
    record AbsenceGuard(String column, Set<Conjunct> others)
    {
    }

    /**
     * Records, for every leaf, the columns guaranteed present or whose absence is authored: a
     * positive {@code var_exists(X)} (or a negated {@code var_not_exists(X)}) or a
     * {@code not empty(X)} among the conjuncts of an ancestor that acts as an {@code and} (an
     * {@code And}, or an {@code Or} under an odd number of {@code not}s); or an absence branch of
     * an ancestor disjunction (below). A guard in another disjunct guards nothing.
     */
    static void leafGuards(Expr e, boolean negated, Set<String> inherited,
            java.util.IdentityHashMap<Expr, Set<String>> out)
    {
        walk(e, negated, inherited, List.of(), out);
    }


    private static void walk(Expr e, boolean negated, Set<String> inherited,
            List<AbsenceGuard> conditional, java.util.IdentityHashMap<Expr, Set<String>> out)
    {
        switch (e)
        {
        case Expr.Not n -> walk(n.inner(), !negated, inherited, conditional, out);
        case Expr.And a when !negated -> conjunction(a.parts(), negated, inherited, conditional,
                out);
        case Expr.Or o when negated -> conjunction(o.parts(), negated, inherited, conditional, out);
        case Expr.And a -> disjunction(a.parts(), negated, inherited, conditional, out);
        case Expr.Or o -> disjunction(o.parts(), negated, inherited, conditional, out);
        default ->
        {
            Set<String> g = new HashSet<>(inherited);
            Conjunct self = new Conjunct(e, negated);
            conditional.stream().filter(c -> !c.others().contains(self))
                    .forEach(c -> g.add(c.column()));
            out.put(e, g);
        }
        }
    }


    private static void conjunction(List<Expr> parts, boolean negated, Set<String> inherited,
            List<AbsenceGuard> conditional, java.util.IdentityHashMap<Expr, Set<String>> out)
    {
        Set<String> local = new HashSet<>(inherited);
        parts.forEach(p -> guardsOf(p, negated, local));
        parts.forEach(p -> walk(p, negated, local, conditional, out));
    }


    /**
     * A disjunction: no disjunct guards another — but a disjunct that fires on X's ABSENCE makes
     * the Check's absent reading of X AUTHORED for a sibling branch that ASKS THE SAME QUESTION:
     * the deliberate fire-when-absent pattern {@code not var_exists(X) or <predicate over X>} (a
     * bare absence test always counts), or a decomposition branch whose other conjuncts are all
     * conjuncts of the leaf's own branch too ({@code CDISC-CG0348}). A CONDITIONAL absence branch
     * ({@code not var_exists(X) and C}, C not in the leaf's branch) speaks for other records and
     * guards nothing (confirmation look MED-2). Measured at the fold: the clause removes 58 pairs.
     */
    private static void disjunction(List<Expr> parts, boolean negated, Set<String> inherited,
            List<AbsenceGuard> conditional, java.util.IdentityHashMap<Expr, Set<String>> out)
    {
        List<Set<Conjunct>> conj = new ArrayList<>();
        parts.forEach(p -> conj.add(conjuncts(p, negated)));
        for (int i = 0; i < parts.size(); i++)
        {
            List<AbsenceGuard> local = new ArrayList<>(conditional);
            for (int j = 0; j < parts.size(); j++)
            {
                if (j == i)
                {
                    continue;
                }
                for (Conjunct c : conj.get(j))
                {
                    String column = absenceColumn(c);
                    if (column == null)
                    {
                        continue;
                    }
                    Set<Conjunct> others = new LinkedHashSet<>(conj.get(j));
                    others.remove(c);
                    if (conj.get(i).containsAll(others))
                    {
                        local.add(new AbsenceGuard(column, others));
                    }
                }
            }
            walk(parts.get(i), negated, inherited, local, out);
        }
    }


    /** The conjuncts of a branch: an and-acting node flattened, every other node one conjunct. */
    static Set<Conjunct> conjuncts(Expr e, boolean negated)
    {
        Set<Conjunct> out = new LinkedHashSet<>();
        switch (e)
        {
        case Expr.Not n -> out.addAll(conjuncts(n.inner(), !negated));
        case Expr.And a when !negated -> a.parts().forEach(p -> out.addAll(conjuncts(p, negated)));
        case Expr.Or o when negated -> o.parts().forEach(p -> out.addAll(conjuncts(p, negated)));
        default -> out.add(new Conjunct(e, negated));
        }
        return out;
    }


    /** The column a conjunct tests for ABSENCE (fires when it is absent), else null. */
    private static @org.jspecify.annotations.Nullable String absenceColumn(Conjunct c)
    {
        if (c.expr() instanceof Expr.Call call && call.args().size() == 1)
        {
            String name = switch (call.args().getFirst())
            {
            case Expr.Ref r -> r.name();
            case Expr.Lit lit when lit.value() instanceof String str -> str;
            default -> null;
            };
            boolean absence = "var_exists".equals(call.name()) ? c.negated()
                    : "var_not_exists".equals(call.name()) && !c.negated();
            return name != null && absence ? name.toUpperCase(Locale.ROOT) : null;
        }
        return null;
    }


    /** The columns a conjunct guarantees present when it holds. */
    private static void guardsOf(Expr e, boolean negated, Set<String> out)
    {
        switch (e)
        {
        case Expr.Not n -> guardsOf(n.inner(), !negated, out);
        case Expr.And a when !negated -> a.parts().forEach(p -> guardsOf(p, negated, out));
        case Expr.Or o when negated -> o.parts().forEach(p -> guardsOf(p, negated, out));
        case Expr.Call c when c.args().size() == 1 ->
        {
            String name = switch (c.args().getFirst())
            {
            case Expr.Ref r -> r.name();
            case Expr.Lit lit when lit.value() instanceof String str -> str;
            default -> null;
            };
            boolean guard = switch (c.name())
            {
            case "var_exists" -> !negated;
            case "var_not_exists", "empty", "is_missing" -> negated;
            default -> false;
            };
            if (name != null && guard)
            {
                out.add(name.toUpperCase(Locale.ROOT));
            }
        }
        default ->
        {
            // an Or (a disjunct guarantees nothing), a comparison, a literal
        }
        }
    }


    static Shape shapeOf(Expr e)
    {
        if (e instanceof Expr.Call c)
        {
            return EmptyColumnCollapse.EMPTY_FAMILY.contains(c.name()) ? Shape.EMPTY : Shape.CALL;
        }
        if (e instanceof Expr.Binary b)
        {
            if (b.op() == Expr.BinOp.NOT_IN)
            {
                return Shape.NOT_IN;
            }
            if (b.op() == Expr.BinOp.NEQ && b.left() instanceof Expr.Ref
                    && b.right() instanceof Expr.Lit lit)
            {
                return lit.kind() == Expr.LitKind.NUMBER ? Shape.NEQ_NUMBER
                        : lit.kind() == Expr.LitKind.STRING ? Shape.NEQ_STRING : Shape.OTHER_BINARY;
            }
            return Shape.OTHER_BINARY;
        }
        return Shape.OTHER_BINARY;
    }


    /**
     * The census name back in the authored spelling: the specialised {@code XX} prefix returns to
     * {@code --} where the shipped Check writes it that way.
     */
    static String written(String x, String checkText)
    {
        if (checkText.contains(x))
        {
            return x;
        }
        String back = x.replace(PREFIX, "--");
        return checkText.contains(back) ? back : x;
    }


    /** {@code Requirements.Variables.All} and every {@code Any} member, as written. */
    static Set<String> writtenGates(JsonNode rule)
    {
        Set<String> gate = new LinkedHashSet<>();
        JsonNode req = rule.path("Requirements").path("Variables");
        for (String key : List.of("All", "Any"))
        {
            for (JsonNode n : req.path(key))
            {
                if (n.isArray())
                {
                    n.forEach(m -> gate.add(stripSuffix(m.asText())));
                }
                else
                {
                    gate.add(stripSuffix(n.asText()));
                }
            }
        }
        return gate;
    }


    /**
     * The entry without its type tag, through the gate's own parser
     * ({@code PLAN-bugfix-engine-leftovers} EB3: this was a copy that stripped any colon suffix).
     */
    private static String stripSuffix(String entry)
    {
        return net.cumba.corej.core.exec.ScopeVariableEntry.withoutTypeTag(entry.trim());
    }


    /** Whether {@code Requirements.Datasets} names a supplemental dataset (R-4.11b (c)). */
    static boolean declaresSupplementalDataset(JsonNode rule)
    {
        for (JsonNode d : rule.path("Requirements").path("Datasets"))
        {
            String name = d.asText().toUpperCase(Locale.ROOT);
            if (name.startsWith("SUPP") || name.startsWith("SQAP"))
            {
                return true;
            }
        }
        return false;
    }


    private static Set<String> upper(Set<String> in)
    {
        Set<String> out = new HashSet<>();
        in.forEach(s -> out.add(s.toUpperCase(Locale.ROOT)));
        return out;
    }
}
