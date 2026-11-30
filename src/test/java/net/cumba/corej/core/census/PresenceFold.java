package net.cumba.corej.core.census;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import net.cumba.corej.core.exec.EvaluationContext;
import net.cumba.corej.core.expr.ExpressionException;
import net.cumba.corej.core.expr.OperandKind;
import net.cumba.corej.core.expr.RuleDefinitionException;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.expr.eval.BroadcastFold;
import net.cumba.corej.core.expr.eval.BroadcastFold.Verdict;
import net.cumba.corej.core.expr.eval.FoldCapability;
import net.cumba.corej.core.model.CheckCondition;
import net.cumba.corej.core.model.CheckConditionAll;
import net.cumba.corej.core.model.CheckConditionAny;
import net.cumba.corej.core.model.CheckConditionExpression;
import net.cumba.corej.core.model.CheckConditionNot;
import net.cumba.corej.core.model.Rule;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.testkit.MockTable;
import org.jspecify.annotations.Nullable;

/**
 * The ONE dataset-level presence fold of the census instruments — shared by the absent-name message
 * census ({@code PLAN-corej-absent-column-message-instrument} section 2 (c),
 * {@code AbsentNameMessageCensus}) and the route-coverage census ({@code PLAN-corej-route-coverage}
 * I5 liveness, RC-C15): whichever plan lands first creates it, the other only calls it, so the
 * roots, the context and the library-gate stand-in cannot drift between two copies.
 *
 * <p>
 * What it folds: a specialised rule's Check roots ({@link #roots}), each through the engine's own
 * public fold ({@link BroadcastFold#fold(Expr, EvaluationContext, boolean, boolean)}) over
 * {@link FoldCapability#censusContext} on a {@link MockTable} the caller fills with the columns of
 * the dataset in question ({@link #table}). An absent column is a dataset-level constant (D111), so
 * a leaf over only absent columns folds TRUE / FALSE by its own operator; a leaf that also reads a
 * present column stays {@link Verdict#UNKNOWN}; the combinators are Kleene.
 * </p>
 *
 * <p>
 * ⚠ <b>The library-gate stand-in</b> (message plan CL-TS MED-2; route plan RV-RC M2): the census
 * context carries no Define / Library / dictionary provider, and the fold treats every
 * {@link BroadcastFold#isLibraryGateCall library-gate} leaf ({@code define_available()},
 * {@code library_available()}, {@code available(op)}, {@code dictionary_available(t)}) as
 * dataset-constant, so on the census context it folds a DEFINITE value (FALSE: no provider) — a
 * branch gated on one would read silent / masked. Before folding, each such leaf is replaced by
 * {@code not empty(}{@value #STAND_IN}{@code )} over a stand-in column {@link #table} puts on every
 * census table: a row-level read of a present column, which the fold leaves {@code UNKNOWN} in
 * either polarity. The same stand-in takes every other leaf the census context cannot decide
 * honestly ({@link #prepare}): a {@code $}-binding read (the context computes no binding) and a
 * leaf whose fold fails on the context (a dataset fact it cannot serve, e.g. a study inventory).
 * {@link #context} refuses a table without the stand-in column (absent, the stand-in would itself
 * fold FALSE by D111 — the stand-in would be vacuous).
 * </p>
 *
 * <p>
 * <b>The roots</b> are re-stated from the public API in {@code FoldCapability.compiledRoots}' order
 * (that method is package-private): the per-level compiled expressions, else the single compiled
 * Check, else — a rule the native compiler declined ({@code CDISC-AD0304}, {@code CDISC-AD0377},
 * {@code PMDA-AD0133B}) — every {@link CheckConditionExpression} leaf of
 * {@link Rule#checkConditions()}, nested {@code all} / {@code any} / {@code not} walked. A rule
 * with no root at all is LIVE for {@link #masked} (route plan RV-RC M3: a vacuous "every root
 * agrees" over no root must not read as masked).
 * </p>
 */
public final class PresenceFold
{

    /**
     * The stand-in column every census table carries ({@link #table}) and every replaced library
     * gate reads ({@link #standIn}).
     */
    public static final String STAND_IN = "ZZZPRESENT";

    /** A name no census table carries ({@link #constant}{@code (false)}). */
    static final String NO_SUCH_COLUMN = "ZZZNOSUCHCOLUMN";

    private PresenceFold()
    {
    }


    /**
     * The Check roots of a specialised rule, in {@code FoldCapability.compiledRoots}' order: the
     * per-level compiled expressions, else the single compiled Check, else the authored expression
     * leaves of {@link Rule#checkConditions()} (nested forms walked).
     *
     * @param aSpec
     *            the specialised rule
     * @return the roots, empty when the rule has no Check at all
     */
    public static List<Expr> roots(Rule aSpec)
    {
        List<Expr> out = new ArrayList<>();
        if (aSpec.getCheckLevelExprs() != null)
        {
            out.addAll(aSpec.getCheckLevelExprs().values());
        }
        else if (aSpec.getCheckExpr() != null)
        {
            out.add(aSpec.getCheckExpr());
        }
        if (out.isEmpty())
        {
            for (CheckCondition c : aSpec.checkConditions())
            {
                authoredLeaves(c, out);
            }
        }
        return out;
    }


    private static void authoredLeaves(@Nullable CheckCondition aCondition, List<Expr> aOut)
    {
        switch (aCondition)
        {
        case CheckConditionExpression ce -> aOut.add(ce.expr());
        case CheckConditionAll a -> a.getConditions().forEach(c -> authoredLeaves(c, aOut));
        case CheckConditionAny a -> a.getConditions().forEach(c -> authoredLeaves(c, aOut));
        case CheckConditionNot n -> authoredLeaves(n.getCondition(), aOut);
        case null ->
        {
            // no condition
        }
        }
    }


    /**
     * A census table builder already carrying the {@value #STAND_IN} column with {@code aRows}
     * cells; the caller adds the dataset's columns, each with {@code aRows} cells
     * ({@link MockTable#build()} refuses ragged columns).
     *
     * @param aName
     *            the dataset name
     * @param aRows
     *            the row count (at least 1)
     * @return the builder
     */
    public static MockTable table(String aName, int aRows)
    {
        if (aRows < 1)
        {
            throw new IllegalArgumentException("a census table needs at least one row");
        }
        String[] cells = new String[aRows];
        Arrays.fill(cells, "v");
        return MockTable.of().name(aName).col(STAND_IN, cells);
    }


    /**
     * The census context over a table built from {@link #table}.
     *
     * @param aSpec
     *            the specialised rule
     * @param aTable
     *            the table (must carry {@value #STAND_IN})
     * @param aPrefix
     *            the variable wildcard prefix the rule was specialised with
     * @return the context
     * @throws IllegalArgumentException
     *             when the table lacks the stand-in column
     */
    public static EvaluationContext context(Rule aSpec, IDataTable aTable, String aPrefix)
    {
        boolean has = false;
        for (int i = 0; i < aTable.getMetaData().getColumnCount(); i++)
        {
            has |= STAND_IN.equals(aTable.getMetaData().getColumn(i).getName());
        }
        if (!has)
        {
            throw new IllegalArgumentException("census table " + aTable.getMetaData().getName()
                    + " lacks the stand-in column " + STAND_IN
                    + " (build it from PresenceFold.table): the library-gate stand-in would fold"
                    + " FALSE by absence");
        }
        return FoldCapability.censusContext(aSpec, aTable, aPrefix);
    }


    /**
     * Whether a leaf is a library gate the census context cannot decide honestly.
     *
     * @param aLeaf
     *            a non-combinator expression
     * @return whether it is a library-gate call
     */
    public static boolean isLibraryGate(Expr aLeaf)
    {
        return aLeaf instanceof Expr.Call c && BroadcastFold.isLibraryGateCall(c);
    }


    /** The row-level stand-in: {@code not empty(ZZZPRESENT)}. */
    static Expr standInLeaf()
    {
        return new Expr.Not(new Expr.Call("empty",
                List.of(new Expr.Ref(STAND_IN, OperandKind.COLUMN)), Map.of()));
    }


    /**
     * The root with every library-gate leaf replaced by the row-level stand-in.
     *
     * @param aRoot
     *            a Check root
     * @return the root to fold
     */
    public static Expr standIn(Expr aRoot)
    {
        return standIn(aRoot, _ -> false);
    }


    /**
     * The root with every library-gate leaf, and every leaf {@code aAlso} accepts, replaced by the
     * row-level stand-in (a caller's further leaves the census context cannot decide honestly).
     *
     * @param aRoot
     *            a Check root
     * @param aAlso
     *            further leaves to replace
     * @return the root to fold
     */
    public static Expr standIn(Expr aRoot, Predicate<Expr> aAlso)
    {
        return switch (aRoot)
        {
        case Expr.And a -> new Expr.And(a.parts().stream().map(p -> standIn(p, aAlso)).toList());
        case Expr.Or o -> new Expr.Or(o.parts().stream().map(p -> standIn(p, aAlso)).toList());
        case Expr.Not n -> new Expr.Not(standIn(n.inner(), aAlso));
        default -> isLibraryGate(aRoot) || readsBinding(aRoot) || aAlso.test(aRoot) ? standInLeaf()
                : aRoot;
        };
    }


    /**
     * Whether an expression reads a {@code $}-binding anywhere: the census context computes no
     * binding, so the engine's fold would refuse the operand at evaluation (NV11: an operand that
     * does not exist is the rule's error) — such a leaf is one the context cannot decide, and stays
     * UNKNOWN through the stand-in.
     *
     * @param aExpr
     *            the expression
     * @return whether it reads a binding
     */
    public static boolean readsBinding(Expr aExpr)
    {
        return switch (aExpr)
        {
        case Expr.Ref r -> BroadcastFold.isBindingReference(r);
        case Expr.Call c -> c.args().stream().anyMatch(PresenceFold::readsBinding)
                || c.kwargs().values().stream().anyMatch(PresenceFold::readsBinding);
        case Expr.Binary b -> readsBinding(b.left()) || readsBinding(b.right());
        case Expr.Not n -> readsBinding(n.inner());
        case Expr.And a -> a.parts().stream().anyMatch(PresenceFold::readsBinding);
        case Expr.Or o -> o.parts().stream().anyMatch(PresenceFold::readsBinding);
        case Expr.Lit lit when lit.value() instanceof List<?> items -> items.stream()
                .anyMatch(i -> i instanceof Expr e && readsBinding(e));
        case Expr.Lit lit when lit.value() instanceof Expr.SidedKey k -> readsBinding(k.left())
                || readsBinding(k.right());
        case Expr.Lit _ -> false;
        };
    }


    /**
     * A leaf the fold decides to {@code aValue} on every census table: a presence fact over the
     * stand-in column (present, TRUE) or over a name no census table carries (FALSE). A boolean
     * literal is not used: the native evaluator does not compile one as a leaf, so it would fold
     * UNKNOWN.
     *
     * @param aValue
     *            the value
     * @return the constant leaf
     */
    public static Expr constant(boolean aValue)
    {
        return new Expr.Call("var_exists",
                List.of(new Expr.Lit(Expr.LitKind.STRING, aValue ? STAND_IN : NO_SUCH_COLUMN)),
                Map.of());
    }


    /**
     * Whether the engine's fold of a leaf fails on a census context: a dataset fact the context
     * cannot serve (a study inventory {@code variable_count} needs, an operand the context does not
     * define) — a leaf the census cannot decide, not an answer.
     *
     * @param aLeaf
     *            a non-combinator expression
     * @param aContext
     *            the context
     * @return whether either arm of the fold (absent-aware, absent-blind) fails
     */
    public static boolean foldFails(Expr aLeaf, EvaluationContext aContext)
    {
        try
        {
            BroadcastFold.fold(aLeaf, aContext, false, false);
            BroadcastFold.fold(aLeaf, aContext, false, true);
            return false;
        }
        catch (ExpressionException | RuleDefinitionException | IllegalStateException
                | IllegalArgumentException e)
        {
            return true;
        }
    }


    /**
     * The root prepared for one census context: every leaf the context cannot decide honestly — a
     * library gate, a {@code $}-binding read ({@link #standIn}), a leaf whose fold fails there
     * ({@link #foldFails}) — replaced by the row-level stand-in.
     *
     * @param aRoot
     *            a Check root
     * @param aContext
     *            the context
     * @return the root to fold on that context
     */
    public static Expr prepare(Expr aRoot, EvaluationContext aContext)
    {
        return standIn(aRoot, leaf -> foldFails(leaf, aContext));
    }


    /**
     * Folds one root (or one leaf) on a census context, prepared first ({@link #prepare}).
     *
     * @param aRoot
     *            the expression
     * @param aContext
     *            the context ({@link #context})
     * @param aAbsentBlind
     *            the runner's absent-blind arm (the D111 absent-column arm off)
     * @return the verdict
     */
    public static Verdict fold(Expr aRoot, EvaluationContext aContext, boolean aAbsentBlind)
    {
        return BroadcastFold.fold(prepare(aRoot, aContext), aContext, false, aAbsentBlind);
    }


    /**
     * Folds every root of a specialised rule on a census table, library gates replaced — the route
     * census's liveness fold ({@code PLAN-corej-route-coverage} section 3 (a) 4).
     *
     * @param aSpec
     *            the specialised rule
     * @param aTable
     *            the table built from {@link #table}
     * @param aPrefix
     *            the variable wildcard prefix
     * @return one verdict per root, in {@link #roots} order (empty for a rule with no root)
     */
    public static List<Verdict> fold(Rule aSpec, IDataTable aTable, String aPrefix)
    {
        EvaluationContext ctx = context(aSpec, aTable, aPrefix);
        List<Verdict> out = new ArrayList<>();
        for (Expr root : roots(aSpec))
        {
            out.add(fold(root, ctx, false));
        }
        return out;
    }


    /**
     * Whether a state is masked: every variant's fold (the state as it is, and each flip) gives the
     * same DEFINITE value, root by root, on every root. No root at all is live (RV-RC M3); a
     * variant list whose root counts differ is refused.
     *
     * @param aVariants
     *            per variant, one verdict per root ({@link #fold(Rule, IDataTable, String)})
     * @return whether the state is masked
     */
    public static boolean masked(List<List<Verdict>> aVariants)
    {
        if (aVariants.isEmpty() || aVariants.getFirst().isEmpty())
        {
            return false;
        }
        int n = aVariants.getFirst().size();
        for (List<Verdict> v : aVariants)
        {
            if (v.size() != n)
            {
                throw new IllegalArgumentException(
                        "variants fold different root counts: " + aVariants);
            }
        }
        for (int r = 0; r < n; r++)
        {
            Verdict first = aVariants.getFirst().get(r);
            if (first == Verdict.UNKNOWN)
            {
                return false;
            }
            for (List<Verdict> v : aVariants)
            {
                if (v.get(r) != first)
                {
                    return false;
                }
            }
        }
        return true;
    }


    /**
     * {@code aName} with a leading {@code --} resolved to {@code aPrefix}, upper-cased — how a
     * specialised Check names a templated column.
     *
     * @param aName
     *            the name as written
     * @param aPrefix
     *            the variable wildcard prefix
     * @return the resolved name
     */
    public static String resolved(String aName, String aPrefix)
    {
        String n = aName.trim().toUpperCase(Locale.ROOT);
        return n.startsWith("--") ? aPrefix.toUpperCase(Locale.ROOT) + n.substring(2) : n;
    }
}
