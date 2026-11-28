package net.cumba.corej.core.census;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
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
 * {@link #main} is the ONE-OFF pass of RC-C11 (a) (owner 2026-11-28): existing covers get no
 * permanent arm, but every demanded {@code COVERED} route is tried once — up to
 * {@value #COVERS_PER_ROUTE} of its counting covers, each with the subject mutated (PRESENT: its
 * columns dropped; ABSENT: added non-blank) — and a route whose every tried cover keeps its outcome
 * is {@code INSENSITIVE-ONLY}: its covers do not exercise it, so it reopens as {@code PENDING}. The
 * pass is deterministic (census order, covers in file order) and writes the register input
 * {@code registers/route-reopened-covers.tsv} the guard reads (internal-only).
 * </p>
 */
public final class RouteSensitivity
{

    /** The covers the one-off pass tries per route (the SA-RC P0 pass's cap). */
    static final int COVERS_PER_ROUTE = 8;

    /** The value an ABSENT subject is added with (non-blank). */
    static final String ADDED = "X";

    /** The pass's verdict on one route. */
    public enum Verdict
    {

        /** Some tried cover's outcome changes with the subject mutated. */
        SENSITIVE,
        /** Every tried cover keeps its outcome: the route reopens (RC-C11 (a)). */
        INSENSITIVE_ONLY,
        /** No cover could be mutated or run (a PAT ABSENT has no concrete name to add). */
        NOT_RUN;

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
     * The run outcome of an evaluation (RV-RC M1): how it ended (stopped, not run, executed /
     * skipped, errored), the finding count and every finding row — its row, subject, sequence,
     * keys, level and values (the variables it reports), as the SA-RC P0 pass compared them.
     *
     * @param aEvaluation
     *            the evaluation, or null (no primary block)
     * @return the outcome signature
     */
    public static String outcome(@Nullable ScenarioEvaluation aEvaluation)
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
            Map<String, String> values = new TreeMap<>(v.getValues());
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
     * Whether one cover's outcome depends on its subject: the scenario run as it is and with the
     * subject mutated ({@link #mutate}), outcomes compared.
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
     *            a cache of the files' own outcomes (file → outcome)
     * @return TRUE / FALSE, or null when the cover could not be mutated or run
     */
    static @Nullable Boolean depends(Rule aRule, Route aRoute, Cover aCover, Path aFile,
            Map<String, String> aOwn)
    {
        try
        {
            String text = Files.readString(aFile, StandardCharsets.UTF_8);
            String primary = CdtText.primary(text);
            if (primary == null)
            {
                return null;
            }
            List<String> resolved = RouteCoverageCensus.resolve(
                    List.of(aRoute.members().split(",", -1)),
                    RouteCoverageCensus.prefixOf(aCover.dataset()));
            String mutated = mutate(text, aRoute.kind(), resolved, aRoute.state(), primary);
            if (mutated == null)
            {
                return null;
            }
            String own = aOwn.computeIfAbsent(aCover.file(), k ->
            {
                try
                {
                    RuleTestScenario s = CorpusScenarioHarness.load(aFile);
                    return outcome(CorpusScenarioHarness.evaluate(aRule, s, aFile));
                }
                catch (IOException e)
                {
                    throw new java.io.UncheckedIOException(e);
                }
            });
            String other = outcome(CorpusScenarioHarness.evaluate(aRule,
                    CorpusScenarioHarness.parse(mutated, aFile), aFile));
            return !own.equals(other);
        }
        catch (IOException | RuntimeException e)
        {
            return null;
        }
    }


    /**
     * The one-off pass (RC-C11 (a)): every demanded {@code COVERED} route of the census, its
     * counting covers tried in file order, up to {@value #COVERS_PER_ROUTE}.
     *
     * @param aCensus
     *            the census result
     * @param aPackages
     *            family → package key → id → rule
     * @param aSuites
     *            the {@code ruletestsuites/} root
     * @return route identity → verdict and the covers tried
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
        Map<String, String> own = new TreeMap<>();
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
            boolean changed = false;
            for (Cover c : covers)
            {
                if (ran >= COVERS_PER_ROUTE || changed)
                {
                    break;
                }
                Map<String, Map<String, Rule>> family = aPackages
                        .get(c.file().substring(0, c.file().indexOf('/')));
                if (family == null)
                {
                    continue;
                }
                Path file = aSuites.resolve(c.file());
                Rule rule;
                try
                {
                    rule = ScenarioRuleSelector.resolveIn(family, CorpusScenarioHarness.load(file));
                }
                catch (IOException | RuntimeException e)
                {
                    continue;
                }
                if (rule == null)
                {
                    continue;
                }
                Boolean d = depends(rule, r, c, file, own);
                if (d != null)
                {
                    ran++;
                    changed = d;
                }
            }
            Verdict v = ran == 0 ? Verdict.NOT_RUN
                    : changed ? Verdict.SENSITIVE : Verdict.INSENSITIVE_ONLY;
            out.put(r.key(), v.token() + "\t" + ran);
        }
        return out;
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
     * Runs the census and the one-off pass and writes the measurement and the register input.
     *
     * @param args
     *            {@code <measurement.tsv> <route-reopened-covers.tsv>}
     * @throws IOException
     *             when the tree cannot be read or a file written
     */
    public static void main(String[] args) throws IOException
    {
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
        Map<String, int[]> strata = new TreeMap<>();
        verdicts.forEach((k, v) ->
        {
            all.add(k.replace('|', '\t') + "\t" + v);
            String[] f = k.split("\\|", -1);
            int[] t = strata.computeIfAbsent(f[1] + "/" + f[3], x -> new int[3]);
            t[v.startsWith("SENSITIVE") ? 0 : v.startsWith("INSENSITIVE") ? 1 : 2]++;
            if (v.startsWith(Verdict.INSENSITIVE_ONLY.token()))
            {
                reopened.add(k.replace('|', '\t') + "\t" + slice(k) + "\t" + v.split("\t", -1)[1]);
            }
        });
        Files.writeString(Path.of(args[0]), String.join("\n", all) + "\n", StandardCharsets.UTF_8);
        String header = "# The covered routes whose every tried cover keeps its run outcome with the"
                + " subject mutated:\n# reopened as PENDING (PLAN-corej-route-coverage RC-C11 (a),"
                + " owner 2026-11-28). Generated by\n# RouteSensitivity.main, the one-off pass (up to "
                + COVERS_PER_ROUTE + " counting covers per route, PRESENT dropped / ABSENT added"
                + " non-blank);\n# frozen like the cut and drained by added -route_ files"
                + " (RouteCoverageGuardTest assertion (2)).\n"
                + "rule\tkind\tsubject\tstate\tslice\tcovers_tried\n";
        Files.writeString(Path.of(args[1]),
                header + String.join("\n", reopened) + (reopened.isEmpty() ? "" : "\n"),
                StandardCharsets.UTF_8);
        System.out.println(
                "[route-sensitivity] routes " + verdicts.size() + ", reopened " + reopened.size()
                        + " (R1 " + reopened.stream().filter(l -> l.contains("\tR1\t")).count()
                        + "), parse failures " + failures.size());
        strata.forEach((k, t) -> System.out.println(
                "  " + k + " sensitive=" + t[0] + " insensitive=" + t[1] + " not-run=" + t[2]));
    }
}
