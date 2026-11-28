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
import java.util.function.Predicate;
import java.util.regex.Pattern;
import net.cumba.cdisc.metadata.store.standards.WildcardPattern;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.census.RouteCoverageCensus.Cover;
import net.cumba.corej.core.census.RouteCoverageCensus.Coverage;
import net.cumba.corej.core.census.RouteCoverageCensus.Kind;
import net.cumba.corej.core.census.RouteCoverageCensus.Result;
import net.cumba.corej.core.census.RouteCoverageCensus.Route;
import net.cumba.corej.core.census.RouteCoverageCensus.State;
import net.cumba.corej.core.exec.ScopeVariableEntry;
import net.cumba.corej.core.exec.Violation;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.expr.eval.FoldCapability;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.ruletestsuites.CorpusScenarioHarness;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRuleSelector;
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
 * The outcome criterion ({@link Criterion}): the permanent arm ({@code RouteSensitivityGuardTest})
 * and the register both compare with the mutated subject's OWN printed values left out (RV-RCW2 H1:
 * the engine prints every column the Check reads, so a {@code set} that leaves the subject's leaf
 * true still changed the printed value and read as sensitive); every other part of the finding,
 * other columns' values included, stays in.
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

    /** The value an ABSENT subject is added with (non-blank). */
    static final String ADDED = "X";

    /** What of a finding the outcome comparison keeps. */
    public enum Criterion
    {

        /** Everything, the mutated subject's own printed values included (the SA-RC P0 pass). */
        LENIENT,
        /**
         * Everything but the mutated subject's own printed values (RV-RCW2 H1): the permanent arm's
         * and the register's criterion.
         */
        SUBJECT,
        /** The execution state and the finding rows' identity only, no printed value at all. */
        FINDINGS_ONLY;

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
     * The run outcome under the permanent arm's criterion ({@link Criterion#SUBJECT}).
     *
     * @param aEvaluation
     *            the evaluation, or null (no primary block)
     * @param aSubject
     *            the mutated subject's column names (upper case), whose printed values are left out
     * @return the outcome signature
     */
    public static String outcome(@Nullable ScenarioEvaluation aEvaluation, Set<String> aSubject)
    {
        return outcome(aEvaluation, aSubject, Criterion.SUBJECT);
    }


    /**
     * The run outcome of an evaluation (RV-RC M1): how it ended (stopped, not run, executed /
     * skipped, errored), the finding count and every finding row — its row, subject, sequence,
     * keys, level and, as the criterion says, its printed values.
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
            Map<String, String> values = new TreeMap<>();
            if (aCriterion != Criterion.FINDINGS_ONLY)
            {
                v.getValues().forEach((k, x) ->
                {
                    if (aCriterion == Criterion.LENIENT
                            || !aSubject.contains(k.toUpperCase(Locale.ROOT)))
                    {
                        values.put(k, x);
                    }
                });
            }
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
     * ABSENT → every member's column added non-blank ({@value #ADDED}).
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
     */
    public static @Nullable String mutate(String aText, Kind aKind, List<String> aResolved,
            State aState, String aPrimary)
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
                next = CdtText.add(text, ds, "col " + var.toUpperCase(Locale.ROOT) + " type=Char",
                        ADDED);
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
        List<String> resolved = RouteCoverageCensus.resolve(
                List.of(aRoute.members().split(",", -1)),
                RouteCoverageCensus.prefixOf(aCover.dataset()));
        String mutated = mutate(text, aRoute.kind(), resolved, aRoute.state(), primary);
        if (mutated == null)
        {
            return new Trial(Map.of(),
                    aRoute.kind() == Kind.PAT && aRoute.state() == State.ABSENT
                            ? Unmeasured.PAT_ABSENT
                            : Unmeasured.NO_COLUMN);
        }
        String ownText = null;
        if (aRoute.state() == State.PRESENT && noColumn(mutated, primary))
        {
            Filled f = keepAColumn(text, aRule, aRoute.kind(), resolved, primary);
            if (f.failure() != null)
            {
                return new Trial(Map.of(), f.failure());
            }
            ownText = f.own();
            mutated = Objects.requireNonNull(f.mutated());
        }
        if (aOwn.size() > OWN_CACHE)
        {
            aOwn.clear(); // bounded: an evaluation holds its result tables
        }
        ScenarioEvaluation own;
        try
        {
            String filled = ownText;
            own = filled != null
                    ? CorpusScenarioHarness.evaluate(aRule,
                            CorpusScenarioHarness.parse(filled, aFile), aFile)
                    : aOwn.computeIfAbsent(aCover.file(), k ->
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
        }
        catch (RuntimeException e)
        {
            return new Trial(Map.of(), Unmeasured.UNLOADABLE);
        }
        ScenarioEvaluation other;
        try
        {
            other = CorpusScenarioHarness.evaluate(aRule,
                    CorpusScenarioHarness.parse(mutated, aFile), aFile);
        }
        catch (RuntimeException e)
        {
            return new Trial(Map.of(), Unmeasured.MUTATED_UNRUNNABLE);
        }
        Set<String> subject = columns(resolved);
        Map<Criterion, Boolean> changed = new java.util.EnumMap<>(Criterion.class);
        for (Criterion c : Criterion.values())
        {
            changed.put(c, !outcome(own, subject, c).equals(outcome(other, subject, c)));
        }
        return new Trial(changed, null);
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
     * @return route identity → {@code <LENIENT> <SUBJECT> <FINDINGS-ONLY> <ran> <reason>} (tab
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
                t.changed().forEach((k, v) -> changed.merge(k, v, Boolean::logicalOr));
            }
            StringBuilder line = new StringBuilder();
            for (Criterion c : Criterion.values())
            {
                Verdict v = ran == 0 ? Verdict.NOT_RUN
                        : Boolean.TRUE.equals(changed.get(c)) ? Verdict.SENSITIVE
                                : Verdict.INSENSITIVE_ONLY;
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
     *            [LENIENT|SUBJECT|FINDINGS_ONLY]} (default {@code SUBJECT}, the permanent arm's)
     * @throws IOException
     *             when the tree cannot be read or a file written
     */
    public static void main(String[] args) throws IOException
    {
        Criterion chosen = args.length > 3 ? Criterion.valueOf(args[3]) : Criterion.SUBJECT;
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
                RouteCoverageCensus.supplement(census.resolve("route-structure-supplement.tsv"))));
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
                reopened.add(route + "\t" + slice(k) + "\t" + f[3]);
            }
            if (f[0].equals(Verdict.NOT_RUN.token()))
            {
                unmeasured.add(route + "\t" + f[4]);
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
                + COVERS_PER_ROUTE + " counting covers per route, PRESENT dropped / ABSENT added"
                + " non-blank), criterion " + chosen.token()
                + ";\n# frozen like the cut and drained"
                + " by added -route_ files (RouteCoverageGuardTest assertion (2)).\n"
                + "rule\tkind\tsubject\tstate\tslice\tcovers_tried\n";
        Files.writeString(Path.of(args[1]),
                header + String.join("\n", reopened) + (reopened.isEmpty() ? "" : "\n"),
                StandardCharsets.UTF_8);
        String uheader = "# The covered routes the one-off sensitivity pass could not measure"
                + " (RC-C11 (a), RV-RCW2 M2): they stay\n# COVERED, visibly unmeasured, with the"
                + " reason. PAT-ABSENT is by design (no concrete name to add: the expansion is the\n"
                + "# engine's); PAT-STAR is by design (a bare * subject names every column: its other"
                + " state is a block with no\n# column, and no filler stays unread; a drop of a"
                + " block's only column otherwise keeps the unread filler " + FILLER
                + "); the others name what the mutation met. Generated by"
                + " RouteSensitivity.main; frozen and pinned by\n# count (RouteCoverageGuardTest"
                + " assertion (3)).\nrule\tkind\tsubject\tstate\treason\n";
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
