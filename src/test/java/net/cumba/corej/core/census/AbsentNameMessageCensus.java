package net.cumba.corej.core.census;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.authoring.AuthoredRuleAssembler.StandardVersion;
import net.cumba.corej.core.census.ReachClassifier.Library;
import net.cumba.corej.core.exec.DatasetIdentity;
import net.cumba.corej.core.exec.EvaluationContext;
import net.cumba.corej.core.exec.RuleSpecialiser;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.expr.eval.BroadcastFold;
import net.cumba.corej.core.expr.eval.BroadcastFold.Verdict;
import net.cumba.corej.core.expr.eval.EmptyColumnCollapse;
import net.cumba.corej.core.expr.eval.FoldCapability;
import net.cumba.corej.core.model.LevelCheck;
import net.cumba.corej.core.model.Rule;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.report.Severity;
import net.cumba.datatable.testkit.MockTable;
import org.jspecify.annotations.Nullable;

/**
 * The absent-name census of the COREJ finding messages
 * ({@code PLAN-corej-absent-column-message-instrument} section 2): a message whose {@code --X}
 * token the engine FILLED on a dataset ({@code MessageTokens}: the name the specialised Check read
 * at a name slot there) can still name a column the dataset does not carry, when the rule fires
 * through another branch — {@code COREJ-SDTM-1510} on TI printed {@code TISCAT} although TI carries
 * IESCAT (round 2026-11-CG, lane X1). {@link MessageTokenCensus} sees only tokens left UNFILLED;
 * this census asks of every filled name whether the dataset is sure to carry it where the rule can
 * fire.
 *
 * <p>
 * <b>Universe</b>: {@link MessageTokenCensus}'s — every non-parked COREJ rule × package × dataset
 * it reaches ({@link MessageTokenCensus#universe}, {@link MergeEquivalenceArm#inScope}) × declared
 * message field ({@code Message}, {@code Message_Folded}, {@code Check.<level>}). For each field,
 * each token of its template the specialised rule filled ({@link Rule#getNameSlotReads()}) gives a
 * name N. A dataset the store does not list (a sponsor stand-in, an ADaM structure) is {@code ?}:
 * counted, never a candidate; a dataset the SDTM Model names records no reads, so fills nothing.
 * </p>
 *
 * <p>
 * <b>Candidates</b> (section 2 (a)): arm {@link Arm#S} — the store does not define N for the
 * dataset at the package's version; arm {@link Arm#B} — it defines N as Permissible (SDTM / SEND
 * {@code Perm}, CDASHIG {@code O} / {@code R/C}); a Required / Expected / Highly Recommended name
 * is never one (MAC-C6). And the rule's gate lets it run without N (RV-MAC M1): N is not among
 * {@link FoldCapability#guaranteedPresent} and
 * {@link MessageTokenCensus#requirements(JsonNode, Set, String)} answers {@code Y} on the store's
 * variables minus N.
 * </p>
 *
 * <p>
 * <b>The folds</b> (section 2 (c)), through {@link PresenceFold} (the engine's public fold on the
 * census context, library gates replaced by the undecidable stand-in): C_abs carries the store's
 * variables minus N, C_pres the same with N. V1 = the root on C_abs; FALSE ⇒ {@link Klass#SILENT}.
 * The N-leaves DECIDED BY N'S ABSENCE (a leaf reading or naming N whose fold alone is definite on
 * C_abs and not that value on C_pres; a leaf that also reads a present column stays UNKNOWN on
 * C_abs and stays in place — RV-MAC H1) are replaced by the constant that disables them (FALSE at
 * an even number of enclosing {@code not}, TRUE at an odd one, counted on the ORIGINAL compiled
 * tree — RV-MAC L5); V2 = that tree on C_abs. V2 not FALSE ⇒ {@link Klass#OTHER_BRANCH} (the rule
 * fires through a part that is not N's absence: the message names a column the dataset does not
 * carry), else {@link Klass#THROUGH_ABSENCE} (it fires only because N is absent: the message is
 * about N's absence).
 * </p>
 *
 * <p>
 * <b>Which root for which field</b> (section 2 (b)): {@code Check.<level>} ↔ that level's root;
 * {@code Message} ↔ the single compiled Check, or the roots of the levels that declare no message
 * of their own. {@code Message_Folded} ↔ the same roots, only where the runner renders it
 * ({@link #rendersFolded}: the absent-decided fold, or the collapse over an absent trigger column);
 * on a rule declaring {@code Message_Folded}, {@code Message} is checked on the complement. Over
 * several roots the strongest class wins (OTHER_BRANCH, THROUGH_ABSENCE, SILENT).
 * </p>
 */
public final class AbsentNameMessageCensus
{

    /** The rows a census table gets: two, so a one-row degenerate never decides a key leaf. */
    static final int ROWS = 2;

    /** The Permissible cores of arm B (MAC-C6: Required / Expected / HR never). */
    static final Set<String> PERMISSIBLE = Set.of("PERM", "O", "R/C", "COND");

    private AbsentNameMessageCensus()
    {
    }

    /** The candidate arm. */
    public enum Arm
    {
        /** The store does not define the name for the dataset at the package's version. */
        S,
        /** The store defines it as Permissible. */
        B
    }


    /** The class of a candidate. */
    public enum Klass
    {
        /** The rule can fire through a part that is not the name's absence: a defect. */
        OTHER_BRANCH,
        /** The rule fires only because the name is absent: the message is about the absence. */
        THROUGH_ABSENCE,
        /** The rule cannot fire on the dataset without the name. */
        SILENT,
        /** No root serves the field on this pair (counted only). */
        NOT_SERVED
    }


    /**
     * One candidate.
     *
     * @param id
     *            the rule
     * @param pkg
     *            the package ({@code name version})
     * @param dataset
     *            the dataset
     * @param field
     *            {@code Message}, {@code Message_Folded} or {@code Check.<level>}
     * @param name
     *            the filled name
     * @param arm
     *            the arm
     * @param core
     *            the store's core of the name ({@code -} for arm S)
     * @param klass
     *            the class
     * @param undecided
     *            whether a served root had a leaf the census context cannot decide: one replaced by
     *            the undecidable stand-in (a library gate, a binding read, a failing fold —
     *            {@link PresenceFold#prepare}), or a leaf reading no column that the fold leaves
     *            UNKNOWN (a provider-backed dataset fact such as {@code ds_label("LIBRARY")}) — the
     *            triage reason {@code UNDECIDED-LEAF} applies only to such a row
     * @param rendered
     *            the rendered text
     */
    public record Row(String id, String pkg, String dataset, String field, String name, Arm arm,
            String core, Klass klass, boolean undecided, String rendered)
    {

        /** The identity a register row names: rule, package, dataset, field, name. */
        public String key()
        {
            return String.join("|", id, pkg, dataset, field, name);
        }


        /** The row as a TSV line. */
        public String tsv()
        {
            return String.join("\t", id, pkg, dataset, field, name, arm.name(), core, klass.name(),
                    undecided ? "undecided" : "-", rendered.replace('\t', ' ').replace('\n', ' '));
        }
    }


    /**
     * The census result.
     *
     * @param pairs
     *            the (rule, package, dataset) pairs rendered
     * @param filled
     *            the (pair, field, name) tuples whose name the engine filled, by field shape
     *            ({@code Message}, {@code Message_Folded}, {@code Check.<level>} — {@link #shape})
     * @param unknownStore
     *            filled tuples on a dataset the store does not list ({@code ?}), by dataset kind
     *            ({@link MessageTokenCensus#kindOf})
     * @param guaranteed
     *            filled tuples whose name the store defines as Required / Expected / HR
     * @param gated
     *            candidates the rule's gate withholds without the name (M1)
     * @param rows
     *            every candidate past the gate, SILENT and NOT_SERVED included
     */
    public record Result(int pairs, SortedMap<String, Integer> filled,
            SortedMap<String, Integer> unknownStore, int guaranteed, int gated, List<Row> rows)
    {

        /**
         * The rows of one class.
         *
         * @param aKlass
         *            the class
         * @return the rows
         */
        public List<Row> of(Klass aKlass)
        {
            return rows.stream().filter(r -> r.klass() == aKlass).toList();
        }
    }

    /**
     * Runs the census.
     *
     * @param aRules
     *            id → authored tree (COREJ)
     * @param aLibraries
     *            the store libraries per package
     * @return the result
     */
    public static Result run(Map<String, JsonNode> aRules, Function<String, Library> aLibraries)
    {
        Counter c = new Counter();
        List<Row> rows = new ArrayList<>();
        for (Map.Entry<String, JsonNode> e : aRules.entrySet())
        {
            String id = e.getKey();
            JsonNode tree = e.getValue();
            if (AuthoredRuleAssembler.isParked(tree))
            {
                continue;
            }
            for (StandardVersion sv : AuthoredRuleAssembler.standardsOf(tree))
            {
                String pkg = sv.name() + " " + sv.version();
                Rule rule = MergeEquivalenceArm.load(tree, sv, id);
                JsonNode scope = AuthoredRuleAssembler.scopeOf(tree, sv.name(), sv.version());
                SortedMap<String, String> universe = MessageTokenCensus.universe(pkg, aLibraries,
                        List.of(scope));
                Library lib = pkg.toUpperCase(Locale.ROOT).startsWith("ADAM") ? null
                        : aLibraries.apply(pkg);
                for (Map.Entry<String, String> d : universe.entrySet())
                {
                    if (!MergeEquivalenceArm.inScope(rule, d.getKey(), d.getValue(), pkg))
                    {
                        continue;
                    }
                    c.pairs++;
                    rows.addAll(pair(id, pkg, tree, rule, d.getKey(), lib, c));
                }
            }
        }
        return new Result(c.pairs, c.filled, c.unknownStore, c.guaranteed, c.gated, rows);
    }

    /** The running counts. */
    static final class Counter
    {

        int pairs;

        final SortedMap<String, Integer> filled = new TreeMap<>();

        final SortedMap<String, Integer> unknownStore = new TreeMap<>();

        int guaranteed;

        int gated;
    }

    /**
     * The candidates of one (rule, package, dataset) pair.
     *
     * @param aId
     *            the rule id
     * @param aPkg
     *            the package
     * @param aTree
     *            the authored tree
     * @param aRule
     *            the loaded rule at the package
     * @param aDataset
     *            the dataset
     * @param aLib
     *            the store library of the package, or null (ADaM)
     * @param aCount
     *            the running counts
     * @return the rows
     */
    static List<Row> pair(String aId, String aPkg, JsonNode aTree, Rule aRule, String aDataset,
            @Nullable Library aLib, Counter aCount)
    {
        List<Row> out = new ArrayList<>();
        if ("MODEL".equals(MessageTokenCensus.kindOf(aPkg, aDataset)))
        {
            return out;
        }
        Rule spec = RuleSpecialiser.specialise(aRule, null, aDataset);
        if (spec == null || spec.getNameSlotReads().isEmpty())
        {
            return out;
        }
        Map<String, String> templates = templates(spec);
        String prefix = DatasetIdentity.variableWildcardPrefix(null, aDataset);
        String pre = prefix == null ? "" : prefix;
        Set<String> gate = upper(FoldCapability.guaranteedPresent(spec, pre));
        Library lib = aLib != null && aLib.known() && aLib.defines(aDataset) ? aLib : null;
        Set<String> store = lib != null ? upper(lib.variables(aDataset)) : Set.of();
        for (Map.Entry<String, String> f : templates.entrySet())
        {
            SortedMap<String, String> names = new TreeMap<>();
            for (String token : MessageTokenCensus.tokens(f.getValue()).keySet())
            {
                String n = spec.getNameSlotReads().get(token);
                if (n != null)
                {
                    names.put(n.toUpperCase(Locale.ROOT), token);
                }
            }
            if (names.isEmpty())
            {
                continue;
            }
            String rendered = MergeMessageArm.resolve(spec, f.getValue());
            for (String n : names.keySet())
            {
                aCount.filled.merge(shape(f.getKey()), 1, Integer::sum);
                if (lib == null)
                {
                    aCount.unknownStore.merge(MessageTokenCensus.kindOf(aPkg, aDataset), 1,
                            Integer::sum);
                    continue;
                }
                Arm arm;
                String core = "-";
                if (!store.contains(n))
                {
                    arm = Arm.S;
                }
                else
                {
                    String k = lib.core(aDataset, n);
                    core = k == null ? "?" : k;
                    if (k == null || !PERMISSIBLE.contains(k.toUpperCase(Locale.ROOT)))
                    {
                        aCount.guaranteed++;
                        continue;
                    }
                    arm = Arm.B;
                }
                Set<String> without = new TreeSet<>(store);
                without.remove(n);
                if (gate.contains(n)
                        || "N".equals(MessageTokenCensus.requirements(aTree, without, aDataset)))
                {
                    aCount.gated++;
                    continue;
                }
                Classified k = classify(spec, f.getKey(), without, n, aDataset, pre);
                out.add(new Row(aId, aPkg, aDataset, f.getKey(), n, arm, core, k.klass(),
                        k.undecided(), rendered));
            }
        }
        return out;
    }


    /**
     * The shape of a field: {@code Message}, {@code Message_Folded}, or {@code Check.<level>} for
     * every level's own message.
     *
     * @param aField
     *            the field
     * @return the shape
     */
    public static String shape(String aField)
    {
        return aField.startsWith("Check.") ? "Check.<level>" : aField;
    }


    /** The declared message templates of a specialised rule, by field. */
    static Map<String, String> templates(Rule aSpec)
    {
        Map<String, String> out = new LinkedHashMap<>();
        if (aSpec.getOutcome() != null)
        {
            if (aSpec.getOutcome().getMessage() != null)
            {
                out.put("Message", aSpec.getOutcome().getMessage());
            }
            if (aSpec.getOutcome().getMessageFolded() != null)
            {
                out.put("Message_Folded", aSpec.getOutcome().getMessageFolded());
            }
        }
        if (aSpec.getCheckLevels() != null)
        {
            new TreeMap<>(aSpec.getCheckLevels()).forEach((level, check) ->
            {
                if (check.message() != null)
                {
                    out.put("Check." + level, check.message());
                }
            });
        }
        return out;
    }


    /**
     * The roots a field's message is rendered for (section 2 (b)): {@code Check.<level>} its
     * level's; {@code Message} / {@code Message_Folded} the single Check, or the levels without a
     * message of their own.
     */
    static List<Expr> rootsOf(Rule aSpec, String aField)
    {
        Map<Severity, Expr> levels = aSpec.getCheckLevelExprs();
        if (levels == null)
        {
            return aField.startsWith("Check.") ? List.of() : PresenceFold.roots(aSpec);
        }
        List<Expr> out = new ArrayList<>();
        Map<Severity, LevelCheck> declared = aSpec.getCheckLevels();
        for (Map.Entry<Severity, Expr> e : levels.entrySet())
        {
            LevelCheck lc = declared == null ? null : declared.get(e.getKey());
            boolean own = lc != null && lc.message() != null;
            if (aField.equals("Check." + e.getKey()) || (!aField.startsWith("Check.") && !own))
            {
                out.add(e.getValue());
            }
        }
        return out;
    }


    /**
     * The class of one (field, name) on a dataset: the strongest over the field's roots.
     *
     * @param aSpec
     *            the specialised rule
     * @param aField
     *            the field
     * @param aWithout
     *            the dataset's store variables minus the name
     * @param aName
     *            the name
     * @param aDataset
     *            the dataset
     * @param aPrefix
     *            the variable wildcard prefix
     * @return the class, and whether a stand-in served
     */
    static Classified classify(Rule aSpec, String aField, Set<String> aWithout, String aName,
            String aDataset, String aPrefix)
    {
        EvaluationContext abs = PresenceFold.context(aSpec, table(aDataset, aWithout, null),
                aPrefix);
        EvaluationContext pres = PresenceFold.context(aSpec, table(aDataset, aWithout, aName),
                aPrefix);
        boolean folded = aSpec.getOutcome() != null
                && aSpec.getOutcome().getMessageFolded() != null;
        Klass best = Klass.NOT_SERVED;
        boolean undecided = false;
        for (Expr root : rootsOf(aSpec, aField))
        {
            Expr r = PresenceFold.standIn(root, leaf -> PresenceFold.foldFails(leaf, abs)
                    || PresenceFold.foldFails(leaf, pres));
            boolean open = !r.equals(root) || undecidedFact(r, abs);
            Verdict v1 = BroadcastFold.fold(r, abs, false, false);
            boolean rendersFolded = folded && v1 != Verdict.FALSE
                    && rendersFolded(aSpec, r, v1, abs);
            if (("Message_Folded".equals(aField) && !rendersFolded)
                    || ("Message".equals(aField) && rendersFolded))
            {
                continue;
            }
            Klass k;
            if (v1 == Verdict.FALSE)
            {
                k = Klass.SILENT;
            }
            else
            {
                Expr v2tree = disable(r, aName, aPrefix, abs, pres, 0);
                k = BroadcastFold.fold(v2tree, abs, false, false) == Verdict.FALSE
                        ? Klass.THROUGH_ABSENCE
                        : Klass.OTHER_BRANCH;
            }
            if (k.compareTo(best) < 0)
            {
                best = k;
            }
            undecided |= open;
        }
        return new Classified(best, undecided);
    }


    /**
     * Whether an opted-in rule's finding on this root renders {@code Message_Folded} on C_abs — the
     * runner's two paths ({@code RuleRunner}, the Check fold and the row path), on the census's
     * schema facts: (1) the fold — V1 TRUE, the absent-blind fold not TRUE (an absent column
     * decided it), and every polarity-live {@code empty}-family leaf decided
     * ({@link EmptyColumnCollapse#everyLiveLeafDecided}, owner refinement 2026-10-07); (2) the
     * present-but-empty collapse — V1 UNKNOWN, the row path runs, and the collapse applies on the
     * table ({@link EmptyColumnCollapse#foldableColumns} non-empty: every live leaf's column absent
     * here). Everywhere else the finding renders {@code Message}. A collapse a PRESENT column could
     * trigger by being blank on every record is a data fact the census cannot see: there the census
     * serves {@code Message} — the same root, so the same class, under the other field.
     */
    static boolean rendersFolded(Rule aSpec, Expr aRoot, Verdict aV1, EvaluationContext aAbs)
    {
        Set<String> keep = EmptyColumnCollapse.resolveKeepRowFindings(aSpec.getOutcome(), aAbs);
        if (aV1 == Verdict.TRUE)
        {
            return BroadcastFold.fold(aRoot, aAbs, false, true) != Verdict.TRUE
                    && EmptyColumnCollapse.everyLiveLeafDecided(aRoot, aAbs, keep);
        }
        return !EmptyColumnCollapse.foldableColumns(aRoot, aAbs, keep).isEmpty();
    }


    /**
     * Whether a root holds a leaf that reads no column and still folds UNKNOWN on the context — a
     * dataset fact the census context cannot serve (a provider-backed accessor without its
     * provider), which the fold leaves undecided by itself.
     */
    static boolean undecidedFact(Expr aNode, EvaluationContext aContext)
    {
        return switch (aNode)
        {
        case Expr.And a -> a.parts().stream().anyMatch(p -> undecidedFact(p, aContext));
        case Expr.Or o -> o.parts().stream().anyMatch(p -> undecidedFact(p, aContext));
        case Expr.Not n -> undecidedFact(n.inner(), aContext);
        default -> leafNames(aNode, "").isEmpty()
                && BroadcastFold.fold(aNode, aContext, false, false) == Verdict.UNKNOWN;
        };
    }

    /**
     * The class of one (field, name) and whether a leaf the census cannot decide served.
     *
     * @param klass
     *            the class
     * @param undecided
     *            whether a served root had such a leaf ({@link Row#undecided})
     */
    record Classified(Klass klass, boolean undecided)
    {
    }

    /**
     * The tree with every N-leaf decided by N's absence replaced by the constant that disables it
     * (FALSE at even {@code not} depth, TRUE at odd), the depth counted on the tree as compiled.
     */
    static Expr disable(Expr aNode, String aName, String aPrefix, EvaluationContext aAbs,
            EvaluationContext aPres, int aDepth)
    {
        return switch (aNode)
        {
        case Expr.And a -> new Expr.And(a.parts().stream()
                .map(p -> disable(p, aName, aPrefix, aAbs, aPres, aDepth)).toList());
        case Expr.Or o -> new Expr.Or(o.parts().stream()
                .map(p -> disable(p, aName, aPrefix, aAbs, aPres, aDepth)).toList());
        case Expr.Not n -> new Expr.Not(
                disable(n.inner(), aName, aPrefix, aAbs, aPres, aDepth + 1));
        default -> decidedByAbsence(aNode, aName, aPrefix, aAbs, aPres)
                ? PresenceFold.constant(aDepth % 2 != 0)
                : aNode;
        };
    }


    /**
     * Whether a leaf reads or names N and its fold alone is definite on C_abs and not that value on
     * C_pres (a presence predicate on N always is; a leaf that also reads a present column stays
     * UNKNOWN on C_abs and is not).
     */
    static boolean decidedByAbsence(Expr aLeaf, String aName, String aPrefix,
            EvaluationContext aAbs, EvaluationContext aPres)
    {
        if (!leafNames(aLeaf, aPrefix).contains(aName))
        {
            return false;
        }
        Verdict a = BroadcastFold.fold(aLeaf, aAbs, false, false);
        return a != Verdict.UNKNOWN && BroadcastFold.fold(aLeaf, aPres, false, false) != a;
    }


    /**
     * Every column name a leaf reads or names, {@code --} resolved, upper-cased: the engine's
     * {@link FoldCapability#referencedColumnNames} (bare, templated, dotted, presence arguments
     * written bare) plus the quoted name argument of a presence or column-status predicate.
     */
    static Set<String> leafNames(Expr aLeaf, String aPrefix)
    {
        Set<String> out = new TreeSet<>();
        FoldCapability.referencedColumnNames(aLeaf)
                .forEach(n -> out.add(PresenceFold.resolved(n, aPrefix)));
        quoted(aLeaf, out, aPrefix);
        return out;
    }


    private static void quoted(Expr aExpr, Set<String> aOut, String aPrefix)
    {
        switch (aExpr)
        {
        case Expr.Call c ->
        {
            if ((BroadcastFold.isExistsCall(c) || BroadcastFold.isBroadcastColumnPredicate(c))
                    && c.args().getFirst() instanceof Expr.Lit lit
                    && lit.value() instanceof String s)
            {
                aOut.add(PresenceFold.resolved(s, aPrefix));
            }
            c.args().forEach(a -> quoted(a, aOut, aPrefix));
            c.kwargs().values().forEach(a -> quoted(a, aOut, aPrefix));
        }
        case Expr.Not n -> quoted(n.inner(), aOut, aPrefix);
        case Expr.And a -> a.parts().forEach(p -> quoted(p, aOut, aPrefix));
        case Expr.Or o -> o.parts().forEach(p -> quoted(p, aOut, aPrefix));
        case Expr.Binary b ->
        {
            quoted(b.left(), aOut, aPrefix);
            quoted(b.right(), aOut, aPrefix);
        }
        default ->
        {
            // a reference or a literal
        }
        }
    }


    /**
     * A census table: the stand-in, the given variables, and {@code aAlso} when not null. Every
     * cell is a populated placeholder — a present column is read per record, so its values decide
     * no leaf — but {@code DOMAIN} carries the dataset's own code, as a conformant dataset does:
     * {@code ds_domain()} reads it, and a placeholder would decide a domain gate wrongly (measured:
     * {@code ds_domain() not in ["AE", "MH"]} folded TRUE on AE).
     */
    static IDataTable table(String aDataset, Set<String> aVariables, @Nullable String aAlso)
    {
        MockTable t = PresenceFold.table(aDataset, ROWS);
        for (String v : aVariables)
        {
            column(t, v, aDataset);
        }
        if (aAlso != null)
        {
            column(t, aAlso, aDataset);
        }
        return t.build();
    }


    private static void column(MockTable aTable, String aName, String aDataset)
    {
        if ("DOMAIN".equals(aName))
        {
            aTable.col(aName, aDataset, aDataset);
        }
        else
        {
            aTable.col(aName, "a", "b");
        }
    }


    private static Set<String> upper(Set<String> aNames)
    {
        Set<String> out = new TreeSet<>();
        aNames.forEach(n -> out.add(n.toUpperCase(Locale.ROOT)));
        return out;
    }


    /**
     * Runs the census on a module tree and writes every row for triage.
     *
     * @param args
     *            {@code <module dir> <rows.tsv>}
     * @throws IOException
     *             when the tree cannot be read or the TSV written
     */
    public static void main(String[] args) throws IOException
    {
        Result r = run(PerDomainCopyCensus.readCorpus(Path.of(args[0])),
                PerDomainCopyMerge.lazyLibraries());
        List<String> lines = new ArrayList<>();
        r.rows().forEach(row -> lines.add(row.tsv()));
        // LF on every platform (PlatformLineEndingGuardTest)
        Files.writeString(Path.of(args[1]), lines.isEmpty() ? "" : String.join("\n", lines) + "\n",
                StandardCharsets.UTF_8);
        Map<String, Integer> byKlass = new TreeMap<>();
        r.rows().forEach(row -> byKlass.merge(row.arm() + "/" + row.klass(), 1, Integer::sum));
        System.out.println("[absent-name-census] pairs " + r.pairs() + ", filled " + r.filled()
                + ", unknown store " + r.unknownStore() + ", guaranteed " + r.guaranteed()
                + ", gated " + r.gated() + ", candidates " + r.rows().size() + " " + byKlass);
    }
}
