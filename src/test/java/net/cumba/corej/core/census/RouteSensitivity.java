package net.cumba.corej.core.census;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import net.cumba.cdisc.metadata.store.standards.WildcardPattern;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.census.RouteCoverageCensus.Cover;
import net.cumba.corej.core.census.RouteCoverageCensus.Coverage;
import net.cumba.corej.core.census.RouteCoverageCensus.Kind;
import net.cumba.corej.core.census.RouteCoverageCensus.Result;
import net.cumba.corej.core.census.RouteCoverageCensus.Route;
import net.cumba.corej.core.census.RouteCoverageCensus.State;
import net.cumba.corej.core.exec.MetadataProvider;
import net.cumba.corej.core.exec.ScopeVariableEntry;
import net.cumba.corej.core.exec.Violation;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.expr.eval.ColumnTypeGate;
import net.cumba.corej.core.expr.eval.ExprCompiler;
import net.cumba.corej.core.expr.eval.FoldCapability;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.VariableRequirement;
import net.cumba.corej.core.ruletestsuites.CorpusScenarioHarness;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRuleSelector;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner.EvalOutcome;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner.ScenarioEvaluation;
import org.jspecify.annotations.Nullable;

/**
 * The route sensitivity arms of {@code PLAN-corej-route-coverage} (I8, section 3 (c) and (d) 5): a
 * scenario's text with a route subject mutated, run exactly as the factories run it, and its RUN
 * OUTCOME — execution state (executed / skipped / errored, or stopped) and finding rows — compared
 * with the file's own (RV-RC M1: a {@code noViolation} file whose mutation makes the rule skip has
 * the same, empty, findings, but another outcome).
 *
 * <p>
 * The outcome criterion ({@link Criterion#I8}) is the plan's own, I8: <em>"Every new PRESENT file
 * carries a permanent sensitivity arm whose criterion is the run outcome — execution state and
 * finding rows — not the findings alone"</em>: how the run ended, the finding count and each
 * finding's row and level — no printed value, no subject or sequence field, through which the
 * mutated subject's own value would leak (RV-RCW2 H1, CL-RCW2 H1-residual: the engine prints every
 * column the Check reads, qualified or not). The permanent arm ({@code RouteSensitivityGuardTest})
 * and the register both use it; the other criteria are measured only to be reported.
 * </p>
 *
 * <p>
 * {@link #main} is the ONE-OFF pass of RC-C11 (a) (owner 2026-11-28): existing covers get no
 * permanent arm, but every demanded {@code COVERED} route is tried once — up to
 * {@value #COVERS_PER_ROUTE} of its counting covers, each with the subject mutated (PRESENT: its
 * columns dropped; ABSENT: added non-blank) — and a route whose every tried cover keeps its outcome
 * is {@code INSENSITIVE-ONLY}: its covers do not exercise it, so it reopens as {@code PENDING}. The
 * pass measures every route under all three criteria at once (the owner chooses, RV-RCW2 M1), is
 * deterministic (census order, covers in file order), writes the register input
 * {@code registers/route-reopened-covers.tsv} under the chosen criterion, and names every route it
 * could not measure, with its reason, in {@code registers/route-unmeasured-covers.tsv} (RV-RCW2
 * M2): those stay {@code COVERED}, visibly unmeasured.
 * </p>
 */
public final class RouteSensitivity
{

    /** The covers the one-off pass tries per route (the SA-RC P0 pass's cap). */
    static final int COVERS_PER_ROUTE = 8;

    /**
     * The unread filler column a PRESENT drop keeps when the subject is the block's only column
     * (FOLD-RCW2b): the file and its mutation then both carry it, so the subject stays the one
     * difference.
     */
    static final String FILLER = "ZZRCFILL";

    /** The files' own evaluations the pass keeps at most (they hold their result tables). */
    static final int OWN_CACHE = 512;

    /** The literals of the Check an ABSENT mutation tries at most, per type. */
    static final int LITERALS = 6;

    /** The value an ABSENT subject is added with (non-blank). */
    static final String ADDED = "X";

    /** What of a finding the outcome comparison keeps. */
    public enum Criterion
    {

        /**
         * Everything, every printed value included (the SA-RC P0 pass) — reported only, on the
         * constant ABSENT value.
         */
        LENIENT,
        /**
         * Everything but the mutated subject's own bare-named printed values (RV-RCW2 H1) —
         * reported only: it leaks the subject through qualified keys, wildcard keys, the finding's
         * subject / sequence fields and derived values (CL-RCW2 H1-residual).
         */
        SUBJECT,
        /** {@link #I8} on the constant ABSENT value alone — reported only (CL-RCW2 M1-a). */
        I8_CONSTANT,
        /**
         * The plan's own criterion (I8: the RUN OUTCOME — <em>execution state and finding
         * rows</em>): how the run ended, the finding count and each finding's row and level; no
         * printed value, no subject or sequence field. The permanent arm's and the register's
         * criterion; an ABSENT route is SENSITIVE when any value variant moves it.
         */
        I8;

        /** The token. */
        public String token()
        {
            return name().replace('_', '-');
        }
    }


    /** The pass's verdict on one route. */
    public enum Verdict
    {

        /** Some tried cover's outcome changes with the subject mutated. */
        SENSITIVE,
        /** Every tried cover keeps its outcome: the route reopens (RC-C11 (a)). */
        INSENSITIVE_ONLY,
        /** No cover could be mutated or run: the reason is named (RV-RCW2 M2). */
        NOT_RUN;

        /** The register token. */
        public String token()
        {
            return name().replace('_', '-');
        }
    }


    /** Why a route could not be measured (RV-RCW2 M2). */
    public enum Unmeasured
    {

        /** A PAT ABSENT: no concrete name to add — by design, the expansion is the engine's. */
        PAT_ABSENT,
        /** No cover's file carries the subject's column where the mutation looks for it. */
        NO_COLUMN,
        /**
         * The subject names every column (a bare {@code *} wildcard): its other state is a block
         * with no column — no {@code .cdt} expresses it, and no filler can stay unread.
         */
        PAT_STAR,
        /** The drop leaves no column and every filler name is read or named by the gate. */
        FILLER_READ,
        /** The mutated file does not parse or run. */
        MUTATED_UNRUNNABLE,
        /** The cover's own file or rule could not be loaded. */
        UNLOADABLE;

        /** The register token. */
        public String token()
        {
            return name().replace('_', '-');
        }
    }

    private RouteSensitivity()
    {
    }


    /**
     * The run outcome under the permanent arm's criterion ({@link Criterion#I8}): how the run
     * ended, the finding count and each finding's row and level — nothing else.
     *
     * @param aEvaluation
     *            the evaluation, or null (no primary block)
     * @param aSubject
     *            the mutated subject's column names (upper case); unused by I8, which prints no
     *            value at all
     * @return the outcome signature
     */
    public static String outcome(@Nullable ScenarioEvaluation aEvaluation, Set<String> aSubject)
    {
        return outcome(aEvaluation, aSubject, Criterion.I8);
    }


    /**
     * The run outcome of an evaluation (RV-RC M1): how it ended (stopped, not run, executed /
     * skipped, errored) and the finding count, then per finding — under {@link Criterion#I8} /
     * {@link Criterion#I8_CONSTANT} its row and level only; under the report-only LENIENT / SUBJECT
     * its row, subject, sequence, keys, level and printed values (SUBJECT without the subject's
     * bare-named ones).
     *
     * @param aEvaluation
     *            the evaluation, or null (no primary block)
     * @param aSubject
     *            the mutated subject's column names (upper case)
     * @param aCriterion
     *            the criterion
     * @return the outcome signature
     */
    public static String outcome(@Nullable ScenarioEvaluation aEvaluation, Set<String> aSubject,
            Criterion aCriterion)
    {
        if (aEvaluation == null)
        {
            return "NO-PRIMARY";
        }
        if (aEvaluation.stop() != null)
        {
            return "STOP " + aEvaluation.stop().outcome() + " " + aEvaluation.stop().code();
        }
        EvalOutcome o = aEvaluation.outcome();
        if (o == null)
        {
            return "NOT-RUN scope=" + aEvaluation.scopeGate().inScope();
        }
        StringBuilder b = new StringBuilder(o.executed() ? "EXECUTED" : "SKIPPED")
                .append(o.errored() ? " ERRORED" : "").append(" n=").append(o.totalCount());
        for (Violation v : o.violations())
        {
            if (aCriterion == Criterion.I8 || aCriterion == Criterion.I8_CONSTANT)
            {
                b.append(" | row=").append(v.getRow()).append(" level=").append(v.getLevel());
                continue;
            }
            Map<String, String> values = new TreeMap<>();
            v.getValues().forEach((k, x) ->
            {
                if (aCriterion == Criterion.LENIENT
                        || !aSubject.contains(k.toUpperCase(Locale.ROOT)))
                {
                    values.put(k, x);
                }
            });
            b.append(" | row=").append(v.getRow()).append(" subject=").append(v.getUsubjid())
                    .append(" seq=").append(v.getSeq()).append(" keys=")
                    .append(new TreeMap<>(v.getKeys())).append(" level=").append(v.getLevel())
                    .append(" values=").append(values);
        }
        return b.toString();
    }


    /**
     * A scenario text with a route subject put in the other state: PRESENT → every member's column
     * dropped (a qualified member from its own block, a wildcard name every column it matches);
     * ABSENT → every member's column added non-blank ({@value #ADDED}, as Char; the overload with
     * served types types it as the store serves it, WR-FIX6).
     *
     * @param aText
     *            the scenario text
     * @param aKind
     *            the subject's kind
     * @param aResolved
     *            the members resolved at the scenario's dataset
     *            ({@link RouteCoverageCensus#resolve})
     * @param aState
     *            the state the scenario has
     * @param aPrimary
     *            the primary block's dataset
     * @return the mutated text, or null when no member could be mutated (a {@code PAT} ABSENT: no
     *         concrete name to add; a member already in the other state)
     *         <p>
     *         The one-off pass adds an ABSENT subject through {@link #absentVariants} instead (the
     *         constant, per-row distinct, blank and each Check literal, typed by the gate); this
     *         method is the guard's {@code drop} and the constant case.
     *         </p>
     */
    public static @Nullable String mutate(String aText, Kind aKind, List<String> aResolved,
            State aState, String aPrimary)
    {
        return mutate(aText, aKind, aResolved, aState, aPrimary, m -> null);
    }


    /**
     * As {@link #mutate(String, Kind, List, State, String)}, an ABSENT member's column typed by the
     * type the store serves for it (WR-FIX6, {@link #servedTypes}): a numeric one is added as
     * {@code type=Num} with {@code 1}, every other (no type served included) as {@code type=Char}
     * with {@value #ADDED}.
     *
     * @param aText
     *            the scenario text
     * @param aKind
     *            the subject's kind
     * @param aResolved
     *            the members resolved at the scenario's dataset
     * @param aState
     *            the state the scenario has
     * @param aPrimary
     *            the primary block's dataset
     * @param aServed
     *            member (as resolved) → the type the store serves, or null when it serves none
     * @return the mutated text, or null when no member could be mutated
     */
    public static @Nullable String mutate(String aText, Kind aKind, List<String> aResolved,
            State aState, String aPrimary, Function<String, @Nullable String> aServed)
    {
        String text = aText;
        boolean any = false;
        for (String m : aResolved)
        {
            ScopeVariableEntry e = ScopeVariableEntry.parse(m);
            String ds = e.isQualified() && e.qualifier() != null ? e.qualifier() : aPrimary;
            String var = e.isQualified() ? e.variable() : m;
            String next;
            if (aState == State.PRESENT)
            {
                Predicate<String> hit = aKind == Kind.PAT ? pattern(var).asMatchPredicate()
                        : n -> n.equalsIgnoreCase(var);
                next = CdtText.drop(text, ds, hit);
            }
            else
            {
                if (aKind == Kind.PAT)
                {
                    return null;
                }
                boolean num = numericType(aServed.apply(m));
                next = CdtText.add(text, ds,
                        "col " + var.toUpperCase(Locale.ROOT) + " type=" + (num ? "Num" : "Char"),
                        num ? "1" : ADDED);
            }
            if (next != null)
            {
                text = next;
                any = true;
            }
        }
        return any ? text : null;
    }


    private static Pattern pattern(String aWildcard)
    {
        return Pattern.compile(WildcardPattern.parse(aWildcard).regex().pattern(),
                Pattern.CASE_INSENSITIVE);
    }


    /**
     * Whether a served data type is numeric ({@link RouteScenarioWriter#NUMERIC_TYPES}).
     *
     * @param aType
     *            the type, or null
     * @return whether it is numeric (null: no)
     */
    static boolean numericType(@Nullable String aType)
    {
        return aType != null
                && RouteScenarioWriter.NUMERIC_TYPES.contains(aType.toLowerCase(Locale.ROOT));
    }


    /**
     * The data type the metadata store SERVES for each member of a scenario (WR-FIX6), for the
     * file's standard and version: the scenario's own library as its run resolves it
     * ({@link ScenarioRunner#resolveLibrary}: its {@code #library-ref} standard and version, its
     * declared products, the D10-inferred OCCDS, the host's companions) — or, a file without a
     * {@code #library-ref} (no library line, or a hermetic {@code #library}), the store library of
     * the package its rule runs from ({@code aPkgKey}, as the census selects it) — read as the
     * engine's LIBRARY variable read reads it ({@link ExprCompiler#libraryVariableMetadata}: the
     * structure-keyed tier first, on the member's block): the {@code simpleDatatype} a
     * {@code var_type("LIBRARY")} sees. A member the store serves no type for (no package, no
     * product, no variable) maps to null: its column is then added as Char, never typed by a guess.
     *
     * @param aText
     *            the file's own text (unmutated)
     * @param aFile
     *            the file (the sidecar base)
     * @param aPkgKey
     *            the package key the file's rule runs from ({@code adamig-1-3}), or null when none
     *            is known (then only a {@code #library-ref} types)
     * @param aPrimary
     *            the primary block's dataset (an unqualified member's)
     * @return member ({@code COL} or {@code DS.COL}) → the served type, or null
     */
    static Function<String, @Nullable String> servedTypes(String aText, Path aFile,
            @Nullable String aPkgKey, String aPrimary)
    {
        RuleTestScenario s;
        try
        {
            s = CorpusScenarioHarness.parse(aText, aFile);
            if (s.getLibraryRef() == null && aPkgKey != null)
            {
                s = CorpusScenarioHarness.parse(withLibraryRef(aText, aPkgKey), aFile);
            }
        }
        catch (RuntimeException e)
        {
            return m -> null; // a text the typing copy cannot parse: no type served
        }
        return servedTypes(s, aPrimary);
    }


    /**
     * A text's library lines replaced by the {@code #library-ref} of a package, after its
     * {@code #test} line — the copy {@link #servedTypes(String, Path, String, String)} reads the
     * store through; never run.
     */
    static String withLibraryRef(String aText, String aPkgKey)
    {
        StringBuilder b = new StringBuilder();
        boolean put = false;
        for (String l : CdtText.lines(aText))
        {
            if (l.startsWith("#library"))
            {
                continue;
            }
            b.append(l).append('\n');
            if (!put && l.startsWith("#test"))
            {
                b.append(RouteScenarioWriter.libraryLine(aPkgKey, true)).append('\n');
                put = true;
            }
        }
        return b.toString();
    }


    /**
     * The served types of a parsed scenario's {@code #library-ref}
     * ({@link #servedTypes(String, Path, String, String)}); none without one.
     *
     * @param aScenario
     *            the scenario, or null
     * @param aPrimary
     *            the primary block's dataset
     * @return member → the served type, or null
     */
    static Function<String, @Nullable String> servedTypes(@Nullable RuleTestScenario aScenario,
            String aPrimary)
    {
        if (aScenario == null || aScenario.getLibraryRef() == null)
        {
            return m -> null;
        }
        var env = CorpusScenarioHarness.environment();
        MetadataProvider provider = ScenarioRunner
                .resolveLibrary(aScenario, env.store(), env.companions()).provider();
        if (provider == null)
        {
            return m -> null;
        }
        var resolver = aScenario.resolver();
        var primary = aScenario.primaryTable();
        return m ->
        {
            ScopeVariableEntry e = ScopeVariableEntry.parse(m);
            String ds = (e.isQualified() && e.qualifier() != null ? e.qualifier() : aPrimary)
                    .toUpperCase(Locale.ROOT);
            String var = (e.isQualified() ? e.variable() : m).toUpperCase(Locale.ROOT);
            var table = ds.equalsIgnoreCase(aPrimary) && primary != null ? primary
                    : resolver.resolve(ds);
            return ExprCompiler.libraryVariableMetadata(provider, table, resolver, ds, var)
                    .get("simpleDatatype");
        };
    }


    /**
     * The bare column names of resolved members (a qualified member's variable), upper case — whose
     * printed values the {@link Criterion#SUBJECT} outcome leaves out.
     *
     * @param aResolved
     *            the resolved members
     * @return the names
     */
    public static Set<String> columns(List<String> aResolved)
    {
        Set<String> out = new TreeSet<>();
        for (String m : aResolved)
        {
            ScopeVariableEntry e = ScopeVariableEntry.parse(m);
            out.add((e.isQualified() ? e.variable() : m).toUpperCase(Locale.ROOT));
        }
        return out;
    }


    /**
     * A PRESENT drop on a block whose only column is the subject keeps one unread filler column
     * (FOLD-RCW2b): the file's own text and its mutation, both with {@value #FILLER} added — or why
     * not. The filler must be a name no root or binding reads, no presence predicate names, no
     * wildcard name of the rule matches and the gate does not name: the gate's verdict on the
     * mutated block is the same with and without it, so it can neither make the gate pass nor fail.
     *
     * @param aText
     *            the file's text
     * @param aRule
     *            the rule the file runs
     * @param aKind
     *            the subject's kind
     * @param aResolved
     *            the subject's members resolved at the dataset
     * @param aPrimary
     *            the primary dataset
     * @return the pair, or the reason it cannot be made
     */
    static Filled keepAColumn(String aText, Rule aRule, Kind aKind, List<String> aResolved,
            String aPrimary)
    {
        if (aKind == Kind.PAT && aResolved.stream().anyMatch(m -> m.trim().equals("*")))
        {
            return new Filled(null, null, Unmeasured.PAT_STAR);
        }
        Set<String> names = new TreeSet<>();
        Set<String> computed = new TreeSet<>();
        List<Expr> walk = new ArrayList<>(PresenceFold.roots(aRule));
        if (aRule.getCompiledBindings() != null)
        {
            aRule.getCompiledBindings().forEach(b -> walk.add(b.expression()));
        }
        for (Expr e : walk)
        {
            FoldCapability.readColumnNames(e).forEach(n -> names.add(RouteCoverageCensus.bare(n)));
            RouteCoverageCensus.presenceWalk(e, names, computed);
        }
        names.addAll(RouteCoverageCensus.wildcardNames(aRule));
        boolean read = !computed.isEmpty() || names.stream()
                .anyMatch(n -> n.equalsIgnoreCase(FILLER) || (RouteCoverageCensus.isWildcardName(n)
                        && RouteCoverageCensus.matches(n, FILLER)));
        if (read)
        {
            return new Filled(null, null, Unmeasured.FILLER_READ);
        }
        String own = CdtText.add(aText, aPrimary, "col " + FILLER + " type=Char", ADDED);
        String mutated = own == null ? null
                : mutate(own, aKind, aResolved, State.PRESENT, aPrimary);
        if (mutated == null)
        {
            return new Filled(null, null, Unmeasured.NO_COLUMN);
        }
        List<String> lines = CdtText.lines(mutated);
        CdtText.Block b = CdtText.block(lines, aPrimary);
        Set<String> with = new TreeSet<>();
        if (b != null)
        {
            CdtText.columns(lines, b).forEach(c -> with.add(c.toUpperCase(Locale.ROOT)));
        }
        Set<String> without = new TreeSet<>(with);
        without.remove(FILLER);
        var tree = RouteCoverageCensus.gateTree(aRule);
        if (!MessageTokenCensus.requirements(tree, with, aPrimary)
                .equals(MessageTokenCensus.requirements(tree, without, aPrimary)))
        {
            return new Filled(null, null, Unmeasured.FILLER_READ);
        }
        return new Filled(own, mutated, null);
    }


    /** Whether a block of a text has no column left. */
    static boolean noColumn(String aText, String aPrimary)
    {
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, aPrimary);
        return b != null && b.cols().isEmpty();
    }

    /**
     * A filled pair: the file's own text and its mutation, both with the filler; or the reason.
     *
     * @param own
     *            the own text with the filler, or null
     * @param mutated
     *            the mutation with the filler, or null
     * @param failure
     *            the reason, or null
     */
    record Filled(@Nullable String own, @Nullable String mutated, @Nullable Unmeasured failure)
    {
    }


    /**
     * One cover tried: per criterion whether its outcome changed, or why it could not be tried.
     *
     * @param changed
     *            criterion → changed (empty when not tried)
     * @param failure
     *            why it was not tried, or null
     */
    record Trial(Map<Criterion, Boolean> changed, @Nullable Unmeasured failure)
    {
    }

    /**
     * The route's members where the census states them at a dataset
     * ({@link RouteCoverageCensus#membersAt}): a foreign reader's column ({@code domain="DS"}) is
     * {@code DS.X}, mutated in the run's DS block, except on DS itself (FOLD-CENFIX; before, the
     * pass looked for it on the evaluated dataset and called it NO-COLUMN).
     *
     * @param aRule
     *            the package rule
     * @param aRoute
     *            the route
     * @param aDataset
     *            the cover's evaluated dataset
     * @return the members to mutate
     */
    static List<String> trialMembers(Rule aRule, Route aRoute, String aDataset)
    {
        String prefix = RouteCoverageCensus.prefixOf(aDataset);
        RouteCoverageCensus.Subject sub = RouteCoverageCensus.subjects(aRoute.rule(), aRule)
                .get(aRoute.kind() + "|" + aRoute.subject());
        return sub != null ? RouteCoverageCensus.membersAt(sub, aDataset, prefix)
                : RouteCoverageCensus.resolve(List.of(aRoute.members().split(",", -1)), prefix);
    }


    /**
     * Whether one cover's outcome depends on its subject, under every criterion: the scenario run
     * as it is and with the subject mutated ({@link #mutate}).
     *
     * @param aRule
     *            the rule the harness's selector resolves for the scenario
     * @param aRoute
     *            the route
     * @param aCover
     *            the cover
     * @param aFile
     *            the cover's file
     * @param aOwn
     *            a cache of the files' own evaluations
     * @return the trial
     */
    static Trial trial(Rule aRule, Route aRoute, Cover aCover, Path aFile,
            Map<String, ScenarioEvaluation> aOwn)
    {
        String text;
        try
        {
            text = Files.readString(aFile, StandardCharsets.UTF_8);
        }
        catch (IOException e)
        {
            return new Trial(Map.of(), Unmeasured.UNLOADABLE);
        }
        String primary = CdtText.primary(text);
        if (primary == null)
        {
            return new Trial(Map.of(), Unmeasured.UNLOADABLE);
        }
        List<String> resolved = trialMembers(aRule, aRoute, aCover.dataset());
        String prefix = RouteCoverageCensus.prefixOf(aCover.dataset());
        Kind kind = aRoute.kind();
        if (kind == Kind.PAT && aRoute.state() == State.PRESENT
                && resolved.stream().anyMatch(m -> m.trim().equals("*")))
        {
            // a bare * is a stem template beside *N / *C (CL-RCW2 M3-a): its concrete columns are
            // the stems whose N / C sibling the file carries
            resolved = stems(text, primary, aRule);
            if (resolved.isEmpty())
            {
                return new Trial(Map.of(), Unmeasured.PAT_STAR);
            }
            kind = Kind.COL;
        }
        List<String> mutations = new ArrayList<>();
        String ownText = null;
        if (aRoute.state() == State.PRESENT)
        {
            String mutated = mutate(text, kind, resolved, State.PRESENT, primary);
            if (mutated == null)
            {
                return new Trial(Map.of(), Unmeasured.NO_COLUMN);
            }
            if (noColumn(mutated, primary))
            {
                Filled f = keepAColumn(text, aRule, kind, resolved, primary);
                if (f.failure() != null)
                {
                    return new Trial(Map.of(), f.failure());
                }
                ownText = f.own();
                mutated = Objects.requireNonNull(f.mutated());
            }
            mutations.add(mutated);
        }
        else
        {
            if (kind == Kind.PAT)
            {
                return new Trial(Map.of(), Unmeasured.PAT_ABSENT);
            }
            // WR-FIX6: each added column typed as the store serves it for the file's library
            mutations.addAll(absentVariants(text, aRule, resolved, primary, prefix,
                    servedTypes(text, aFile, aCover.pkg(), primary)));
            if (mutations.isEmpty())
            {
                return new Trial(Map.of(), Unmeasured.NO_COLUMN);
            }
        }
        if (aOwn.size() > OWN_CACHE)
        {
            aOwn.clear(); // bounded: an evaluation holds its result tables
        }
        ScenarioEvaluation own;
        try
        {
            ScenarioEvaluation plain = aOwn.computeIfAbsent(aCover.file(), k ->
            {
                try
                {
                    RuleTestScenario s = CorpusScenarioHarness.load(aFile);
                    return CorpusScenarioHarness.evaluate(aRule, s, aFile);
                }
                catch (IOException e)
                {
                    throw new java.io.UncheckedIOException(e);
                }
            });
            own = plain;
            if (ownText != null)
            {
                own = CorpusScenarioHarness.evaluate(aRule,
                        CorpusScenarioHarness.parse(ownText, aFile), aFile);
                // the filler's third refusal (CL-RCW2 L-a): the cover's own outcome with the
                // filler equals its outcome without it, every printed value included
                if (!outcome(own, Set.of(), Criterion.LENIENT)
                        .equals(outcome(plain, Set.of(), Criterion.LENIENT)))
                {
                    return new Trial(Map.of(), Unmeasured.FILLER_READ);
                }
            }
        }
        catch (RuntimeException e)
        {
            return new Trial(Map.of(), Unmeasured.UNLOADABLE);
        }
        Set<String> subject = columns(resolved);
        ScenarioEvaluation mine = own;
        List<Supplier<@Nullable Function<Criterion, String>>> others = new ArrayList<>();
        for (String m : mutations)
        {
            others.add(() ->
            {
                try
                {
                    ScenarioEvaluation e = CorpusScenarioHarness.evaluate(aRule,
                            CorpusScenarioHarness.parse(m, aFile), aFile);
                    return c -> outcome(e, subject, c);
                }
                catch (RuntimeException ex)
                {
                    return null; // thrown: this variant measures nothing
                }
            });
        }
        Map<Criterion, Boolean> changed = compare(c -> outcome(mine, subject, c), others);
        return changed.isEmpty() ? new Trial(Map.of(), Unmeasured.MUTATED_UNRUNNABLE)
                : new Trial(changed, null);
    }


    /**
     * One cover's comparison over its mutations (CL2-RCW2 L1): every criterion but
     * {@link Criterion#I8_CONSTANT} is compared on every variant that runs, as I8 is; I8_CONSTANT
     * on the constant (the first) alone. A variant that throws measures nothing — so a criterion no
     * variant measured is ABSENT from the result (unmeasured), never "unchanged". The variants run
     * lazily and stop once I8 moved (every other criterion keeps I8's finding rows, so it moved
     * too).
     *
     * @param aOwn
     *            criterion → the file's own outcome
     * @param aOthers
     *            per mutation, its outcome by criterion — or null when it threw
     * @return the measured criteria → whether the outcome changed
     */
    static Map<Criterion, Boolean> compare(Function<Criterion, String> aOwn,
            List<Supplier<@Nullable Function<Criterion, String>>> aOthers)
    {
        Map<Criterion, Boolean> changed = new java.util.EnumMap<>(Criterion.class);
        for (int i = 0; i < aOthers.size() && !Boolean.TRUE.equals(changed.get(Criterion.I8)); i++)
        {
            Function<Criterion, String> other = aOthers.get(i).get();
            if (other == null)
            {
                continue;
            }
            for (Criterion c : Criterion.values())
            {
                if (c != Criterion.I8_CONSTANT || i == 0)
                {
                    changed.merge(c, !aOwn.apply(c).equals(other.apply(c)), Boolean::logicalOr);
                }
            }
        }
        return changed;
    }


    /**
     * The concrete stem columns of a bare {@code *} template in a block: every column X whose
     * sibling X + suffix the file carries, for each suffix of the rule's other leading-{@code *}
     * wildcard names ({@code *N} → AVISIT beside AVISITN).
     *
     * @param aText
     *            the text
     * @param aPrimary
     *            the primary dataset
     * @param aRule
     *            the rule
     * @return the stems, in column order
     */
    static List<String> stems(String aText, String aPrimary, Rule aRule)
    {
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, aPrimary);
        if (b == null)
        {
            return List.of();
        }
        List<String> cols = new ArrayList<>();
        CdtText.columns(lines, b).forEach(c -> cols.add(c.toUpperCase(Locale.ROOT)));
        List<String> suffixes = new ArrayList<>();
        for (String w : RouteCoverageCensus.wildcardNames(aRule))
        {
            if (w.startsWith("*") && w.length() > 1 && w.indexOf('*', 1) < 0)
            {
                suffixes.add(w.substring(1).toUpperCase(Locale.ROOT));
            }
        }
        List<String> out = new ArrayList<>();
        for (String c : cols)
        {
            if (suffixes.stream().anyMatch(s -> cols.contains(c + s)) && !out.contains(c))
            {
                out.add(c);
            }
        }
        return out;
    }


    /**
     * The ABSENT mutations of a subject (CL-RCW2 M1-a): its columns added with, in turn, the
     * constant {@value #ADDED} (numeric {@code 1} for a {@code :N} gate entry), a distinct value
     * per row, each literal the Check compares against (strings for a character column, numbers for
     * a numeric one; at most {@value #LITERALS}), and blank — so a {@code !=} leaf or a key list
     * the constant cannot tell from absence still moves. The first is the constant.
     *
     * @param aText
     *            the text
     * @param aRule
     *            the rule
     * @param aResolved
     *            the resolved members
     * @param aPrimary
     *            the primary dataset
     * @param aPrefix
     *            the variable prefix
     * @return the mutated texts, the constant one first (empty when no member could be added)
     */
    static List<String> absentVariants(String aText, Rule aRule, List<String> aResolved,
            String aPrimary, String aPrefix)
    {
        return absentVariants(aText, aRule, aResolved, aPrimary, aPrefix, m -> null);
    }


    /**
     * As {@link #absentVariants(String, Rule, List, String, String)}, each member typed by the type
     * the store serves for it (WR-FIX6, {@link #servedTypes}), else — the store serving none — by
     * the gate ({@link #numericNames}).
     *
     * @param aText
     *            the text
     * @param aRule
     *            the rule
     * @param aResolved
     *            the resolved members
     * @param aPrimary
     *            the primary dataset
     * @param aPrefix
     *            the variable prefix
     * @param aServed
     *            member (as resolved) → the type the store serves, or null when it serves none
     * @return the mutated texts, the constant one first (empty when no member could be added)
     */
    static List<String> absentVariants(String aText, Rule aRule, List<String> aResolved,
            String aPrimary, String aPrefix, Function<String, @Nullable String> aServed)
    {
        Set<String> numeric = numericNames(aRule, aPrefix);
        List<String> strings = new ArrayList<>();
        List<String> numbers = new ArrayList<>();
        literals(aRule, strings, numbers);
        List<String> out = new ArrayList<>();
        for (int v = 0; v < 3 + LITERALS; v++)
        {
            String t = aText;
            boolean any = false;
            for (String m : aResolved)
            {
                ScopeVariableEntry e = ScopeVariableEntry.parse(m);
                String ds = e.isQualified() && e.qualifier() != null ? e.qualifier() : aPrimary;
                String var = (e.isQualified() ? e.variable() : m).toUpperCase(Locale.ROOT);
                String served = aServed.apply(m);
                boolean num = served != null ? numericType(served) : numeric.contains(var);
                List<String> lits = num ? numbers : strings;
                List<String> values;
                if (v == 0)
                {
                    values = List.of(num ? "1" : ADDED);
                }
                else if (v == 1)
                {
                    values = new ArrayList<>();
                    for (int n = 1; n <= 99; n++)
                    {
                        values.add(num ? String.valueOf(n) : ADDED + n);
                    }
                }
                else if (v == 2)
                {
                    values = List.of("");
                }
                else if (v - 3 < lits.size())
                {
                    values = List.of(quoted(lits.get(v - 3)));
                }
                else
                {
                    continue;
                }
                String next = CdtText.addEach(t, ds,
                        "col " + var + " type=" + (num ? "Num" : "Char"), values);
                if (next != null)
                {
                    t = next;
                    any = true;
                }
            }
            if (any && !out.contains(t))
            {
                out.add(t);
            }
        }
        return out;
    }


    /** A cell for a literal: quoted when it has spaces or a pipe, as the .cdt grammar wants. */
    private static String quoted(String aValue)
    {
        return aValue.isBlank() || aValue.contains("|") || !aValue.equals(aValue.trim())
                || aValue.contains("  ") ? "\"" + aValue.replace("\"", "") + "\"" : aValue;
    }


    /**
     * The names the rule's gate types numeric ({@code :N} / {@code :Num} entries of All, Any,
     * All_Or_None and None), resolved at the prefix, upper case — written as {@code type=Num}
     * columns with numeric values (CL-RCW2 M4-residual / L-d).
     *
     * @param aRule
     *            the rule
     * @param aPrefix
     *            the variable prefix
     * @return the names
     */
    public static Set<String> numericNames(Rule aRule, String aPrefix)
    {
        Set<String> out = new TreeSet<>();
        VariableRequirement vr = aRule.effectiveVariableRequirement();
        if (vr == null)
        {
            return out;
        }
        List<String> raw = new ArrayList<>();
        if (vr.getAll() != null)
        {
            raw.addAll(vr.getAll());
        }
        if (vr.getNone() != null)
        {
            raw.addAll(vr.getNone());
        }
        if (vr.getAnyGroups() != null)
        {
            vr.getAnyGroups().forEach(raw::addAll);
        }
        if (vr.getAllOrNoneGroups() != null)
        {
            vr.getAllOrNoneGroups().forEach(raw::addAll);
        }
        for (String r : raw)
        {
            ScopeVariableEntry e = ScopeVariableEntry.parse(r);
            if (e.requiredKind() == ColumnTypeGate.Kind.NUMERIC)
            {
                out.add(PresenceFold.resolved(e.variable(), aPrefix));
            }
        }
        return out;
    }


    /** The string and number literals the rule's roots and bindings compare against, in order. */
    static void literals(Rule aRule, List<String> aStrings, List<String> aNumbers)
    {
        List<Expr> walk = new ArrayList<>(PresenceFold.roots(aRule));
        if (aRule.getCompiledBindings() != null)
        {
            aRule.getCompiledBindings().forEach(b -> walk.add(b.expression()));
        }
        walk.forEach(e -> literals(e, aStrings, aNumbers));
    }


    private static void literals(Expr aExpr, List<String> aStrings, List<String> aNumbers)
    {
        switch (aExpr)
        {
        case Expr.Lit l ->
        {
            if (l.kind() == Expr.LitKind.STRING && l.value() instanceof String v
                    && aStrings.size() < LITERALS && !aStrings.contains(v))
            {
                aStrings.add(v);
            }
            else if (l.kind() == Expr.LitKind.NUMBER && l.value() instanceof Double d
                    && aNumbers.size() < LITERALS)
            {
                String n = new java.math.BigDecimal(d.toString()).stripTrailingZeros()
                        .toPlainString();
                if (!aNumbers.contains(n))
                {
                    aNumbers.add(n);
                }
            }
            else if (l.value() instanceof List<?> list)
            {
                list.forEach(x ->
                {
                    if (x instanceof Expr e)
                    {
                        literals(e, aStrings, aNumbers);
                    }
                });
            }
        }
        case Expr.Call c ->
        {
            c.args().forEach(a -> literals(a, aStrings, aNumbers));
            c.kwargs().values().forEach(a -> literals(a, aStrings, aNumbers));
        }
        case Expr.Binary b ->
        {
            literals(b.left(), aStrings, aNumbers);
            literals(b.right(), aStrings, aNumbers);
        }
        case Expr.And a -> a.parts().forEach(x -> literals(x, aStrings, aNumbers));
        case Expr.Or o -> o.parts().forEach(x -> literals(x, aStrings, aNumbers));
        case Expr.Not n -> literals(n.inner(), aStrings, aNumbers);
        case Expr.Ref ignored ->
        {
            // a column, no literal
        }
        }
    }


    /**
     * The one-off pass (RC-C11 (a)): every demanded {@code COVERED} route of the census, its
     * counting covers tried in file order, up to {@value #COVERS_PER_ROUTE}, under every criterion
     * at once (a criterion stops counting a route once one of its covers changed).
     *
     * @param aCensus
     *            the census result
     * @param aPackages
     *            family → package key → id → rule
     * @param aSuites
     *            the {@code ruletestsuites/} root
     * @return route identity → {@code <LENIENT> <SUBJECT> <I8-CONSTANT> <I8> <ran> <reason>} (tab
     *         separated; the reason {@code -} unless every verdict is NOT-RUN)
     */
    public static SortedMap<String, String> pass(Result aCensus,
            Map<String, Map<String, Map<String, Rule>>> aPackages, Path aSuites)
    {
        Map<String, List<Cover>> byRoute = new TreeMap<>();
        for (Cover c : aCensus.covers())
        {
            byRoute.computeIfAbsent(
                    String.join("|", c.rule(), c.kind().name(), c.subject(), c.state().name()),
                    k -> new ArrayList<>()).add(c);
        }
        Map<String, ScenarioEvaluation> own = new TreeMap<>();
        SortedMap<String, String> out = new TreeMap<>();
        for (Route r : aCensus.roster())
        {
            if (r.kind() == Kind.CMP || !r.demand().demanded() || r.coverage() != Coverage.COVERED)
            {
                continue;
            }
            List<Cover> covers = new ArrayList<>(byRoute.getOrDefault(r.key(), List.of()).stream()
                    .filter(c -> c.countsFor(r.demand())).toList());
            covers.sort((x, y) -> x.file().compareTo(y.file()));
            int ran = 0;
            Map<Criterion, Boolean> changed = new java.util.EnumMap<>(Criterion.class);
            Map<Criterion, Integer> ranBy = new java.util.EnumMap<>(Criterion.class);
            Unmeasured reason = null;
            for (Cover c : covers)
            {
                if (ran >= COVERS_PER_ROUTE || (changed.size() == Criterion.values().length
                        && !changed.containsValue(false)))
                {
                    break;
                }
                Map<String, Map<String, Rule>> family = aPackages
                        .get(c.file().substring(0, c.file().indexOf('/')));
                Rule rule = null;
                if (family != null)
                {
                    try
                    {
                        rule = ScenarioRuleSelector.resolveIn(family,
                                CorpusScenarioHarness.load(aSuites.resolve(c.file())));
                    }
                    catch (IOException | RuntimeException e)
                    {
                        rule = null;
                    }
                }
                if (rule == null)
                {
                    reason = Unmeasured.UNLOADABLE;
                    continue;
                }
                Trial t = trial(rule, r, c, aSuites.resolve(c.file()), own);
                if (t.failure() != null)
                {
                    reason = t.failure();
                    continue;
                }
                ran++;
                t.changed().forEach((k, v) ->
                {
                    changed.merge(k, v, Boolean::logicalOr);
                    ranBy.merge(k, 1, Integer::sum);
                });
            }
            StringBuilder line = new StringBuilder();
            for (Criterion c : Criterion.values())
            {
                Verdict v = verdict(ranBy.getOrDefault(c, 0), changed.get(c));
                line.append(v.token()).append('\t');
            }
            line.append(ran).append('\t')
                    .append(ran == 0
                            ? Objects.requireNonNullElse(reason, Unmeasured.NO_COLUMN).token()
                            : "-");
            out.put(r.key(), line.toString());
        }
        return out;
    }


    /**
     * A route's verdict under one criterion: NOT-RUN when no tried cover measured it (CL2-RCW2 L1:
     * a criterion whose variants all threw is unmeasured, never "unchanged"), else SENSITIVE when
     * one changed, else INSENSITIVE-ONLY.
     *
     * @param aMeasured
     *            the covers that measured the criterion
     * @param aChanged
     *            whether one of them changed, or null
     * @return the verdict
     */
    static Verdict verdict(int aMeasured, @Nullable Boolean aChanged)
    {
        return aMeasured == 0 ? Verdict.NOT_RUN
                : Boolean.TRUE.equals(aChanged) ? Verdict.SENSITIVE : Verdict.INSENSITIVE_ONLY;
    }


    /** The measurement column of a criterion's verdict (the criteria in declaration order). */
    static int column(Criterion aCriterion)
    {
        return List.of(Criterion.values()).indexOf(aCriterion);
    }


    /**
     * The round-1 slice a reopened route joins (the cut's rule: PRESENT or an {@code Any} member's
     * ABSENT → {@code R1}, every other ABSENT → {@code LATER}).
     *
     * @param aKey
     *            the route identity
     * @return the slice
     */
    static String slice(String aKey)
    {
        String[] f = aKey.split("\\|", -1);
        return "PRESENT".equals(f[3]) || "ANY".equals(f[1]) ? "R1" : "LATER";
    }


    /**
     * Runs the census and the one-off pass and writes the measurement and the two register inputs.
     *
     * @param args
     *            {@code <measurement.tsv> <route-reopened-covers.tsv> <route-unmeasured-covers.tsv>
     *            [LENIENT|SUBJECT|I8_CONSTANT|I8]} (default {@code I8}, the permanent arm's)
     * @throws IOException
     *             when the tree cannot be read or a file written
     */
    public static void main(String[] args) throws IOException
    {
        Criterion chosen = args.length > 3 ? Criterion.valueOf(args[3]) : Criterion.I8;
        Path module = CorpusPaths.moduleDir();
        Map<String, Map<String, Map<String, Rule>>> packages = new TreeMap<>();
        for (String family : List.of("cdisc", "corej", "draft", "fda", "pmda"))
        {
            packages.put(family, ScenarioRuleSelector.loadPackages(CorpusPaths.rules(), family));
        }
        Path suites = module.resolve("src/test/resources/net/cumba/corej/core/ruletestsuites");
        Path census = module.resolve("src/test/resources/net/cumba/corej/core/census");
        List<String> failures = new ArrayList<>();
        Result r = RouteCoverageCensus.run(new RouteCoverageCensus.Inputs(packages,
                RouteCoverageCensus.scenarios(suites, failures), RouteCoverageCensus.storeView(),
                RouteCoverageCensus.exceptions(census.resolve("route-model-exceptions.tsv")),
                RouteCoverageCensus.supplement(census.resolve("route-structure-supplement.tsv")),
                RouteCoverageCensus
                        .citedColumns(module.resolve(RouteCoverageCensus.CITED_REGISTER))));
        SortedMap<String, String> verdicts = pass(r, packages, suites);
        List<String> all = new ArrayList<>();
        List<String> reopened = new ArrayList<>();
        List<String> unmeasured = new ArrayList<>();
        Map<String, int[]> tally = new TreeMap<>();
        verdicts.forEach((k, v) ->
        {
            all.add(k.replace('|', '\t') + "\t" + v);
            String[] f = v.split("\t", -1);
            String route = k.replace('|', '\t');
            if (f[column(chosen)].equals(Verdict.INSENSITIVE_ONLY.token()))
            {
                reopened.add(route + "\t" + slice(k) + "\t" + f[4]);
            }
            if (f[0].equals(Verdict.NOT_RUN.token()))
            {
                unmeasured.add(route + "\t" + f[5]);
            }
            for (Criterion c : Criterion.values())
            {
                if (f[column(c)].equals(Verdict.INSENSITIVE_ONLY.token()))
                {
                    tally.computeIfAbsent(c.token(), x -> new int[2])[slice(k).equals("R1") ? 0
                            : 1]++;
                }
            }
        });
        Files.writeString(Path.of(args[0]), String.join("\n", all) + "\n", StandardCharsets.UTF_8);
        String header = "# The covered routes whose every tried cover keeps its run outcome with the"
                + " subject mutated:\n# reopened as PENDING (PLAN-corej-route-coverage RC-C11 (a),"
                + " owner 2026-11-28). Generated by\n# RouteSensitivity.main, the one-off pass (up to "
                + COVERS_PER_ROUTE + " counting covers per route; PRESENT dropped, ABSENT added"
                + " with the constant,\n# per-row distinct, blank and each Check literal),"
                + " criterion " + chosen.token() + "; frozen like the cut, drained by added\n"
                + "# -route_ files. Read by RouteCoverageGuardTest's corpus test from P2"
                + " (assertions (2) / (3)); nothing reads it before.\n"
                + "rule\tkind\tsubject\tstate\tslice\tcovers_tried\n";
        Files.writeString(Path.of(args[1]),
                header + String.join("\n", reopened) + (reopened.isEmpty() ? "" : "\n"),
                StandardCharsets.UTF_8);
        String uheader = "# The covered routes the one-off sensitivity pass could not measure"
                + " (RC-C11 (a), RV-RCW2 M2): they stay\n# COVERED, visibly unmeasured, with the"
                + " reason. PAT-ABSENT is by design (no concrete name to add: the expansion is the\n"
                + "# engine's). PAT-STAR: a bare * template with no stem column in a tried cover;"
                + " FILLER-READ: a single-column\n# drop whose filler " + FILLER + " is read, named"
                + " by the gate or moves the cover's own outcome. Frozen; read by\n"
                + "# RouteCoverageGuardTest's corpus test from P2 (assertion (3)); nothing reads it"
                + " before.\nrule\tkind\tsubject\tstate\treason\n";
        Files.writeString(Path.of(args[2]),
                uheader + String.join("\n", unmeasured) + (unmeasured.isEmpty() ? "" : "\n"),
                StandardCharsets.UTF_8);
        System.out.println("[route-sensitivity] routes " + verdicts.size() + ", criterion "
                + chosen.token() + ": reopened " + reopened.size() + ", unmeasured "
                + unmeasured.size() + ", parse failures " + failures.size());
        tally.forEach((c, t) -> System.out.println(
                "  " + c + " reopened R1 " + t[0] + " LATER " + t[1] + " total " + (t[0] + t[1])));
    }
}
