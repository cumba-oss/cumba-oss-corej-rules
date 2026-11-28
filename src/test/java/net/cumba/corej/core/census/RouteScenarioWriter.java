package net.cumba.corej.core.census;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.census.RouteCoverageCensus.Cover;
import net.cumba.corej.core.census.RouteCoverageCensus.Demand;
import net.cumba.corej.core.census.RouteCoverageCensus.Inputs;
import net.cumba.corej.core.census.RouteCoverageCensus.Kind;
import net.cumba.corej.core.census.RouteCoverageCensus.Legit;
import net.cumba.corej.core.census.RouteCoverageCensus.Result;
import net.cumba.corej.core.census.RouteCoverageCensus.Route;
import net.cumba.corej.core.census.RouteCoverageCensus.ScenarioIn;
import net.cumba.corej.core.census.RouteCoverageCensus.State;
import net.cumba.corej.core.census.RouteCoverageCensus.Subject;
import net.cumba.corej.core.exec.ScopeVariableEntry;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.expr.eval.FoldCapability;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.VariableRequirement;
import net.cumba.corej.core.ruletestsuites.CorpusScenarioHarness;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRuleSelector;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner.EvalOutcome;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner.ScenarioEvaluation;
import org.jspecify.annotations.Nullable;

/**
 * The route scenario writer of {@code PLAN-corej-route-coverage} (section 3 (d) 1–2, RC-C9): for
 * one uncovered route (rule, subject, state) it writes a scenario that differs from an existing
 * executing scenario in exactly the target state ({@link Mode#TOGGLE}), or builds one declaring
 * every route state ({@link Mode#BUILD}) — and it never runs the rule.
 *
 * <ol>
 * <li><b>The source</b> (TOGGLE): an executing cover of the route's other state that counts there
 * (live, on a legitimate dataset and package of its own), on a dataset and package where the target
 * state is legitimate too, with every other route subject of the rule in a legitimate state; a
 * {@code violation} file pinning rows first, then any {@code violation}, then {@code noViolation}.
 * None (or an unread {@code Any} member's PRESENT, I5 / RV-RC M1: a source carrying two members
 * would not be live) ⇒ BUILD, every other member of its groups absent.</li>
 * <li><b>The flip</b>: PRESENT adds every member ({@code --} resolved at the dataset, a qualified
 * member in its own block, a wildcard name at its first expansion); ABSENT drops every member.</li>
 * <li><b>Completion</b> (I8, RV-MFX2 H2): every mandatory column of the dataset at the package
 * (Required / Expected, ADaM Required, CDASHIG HR) the file lacks is added — <em>minus every route
 * column of the rule</em>; where a missing mandatory column IS another route's column, or the
 * target ABSENT state is illegitimate there, completion would flip a route, and the writer
 * {@linkplain Refused refuses} (K13). A rule that reads the variable cursor or scans names
 * ({@code varname()}, {@code value()}, {@code var_label()}, {@code variable_count},
 * {@code name_pattern=}, an Expansion over variables) gets no completion: an added column is an
 * added evaluation.</li>
 * <li><b>The state-vector check</b>: the census's own state function is run on the written file
 * ({@link RouteCoverageCensus#run} over that one scenario): the target state must be realised,
 * counting (live, legitimate — a {@code DEMANDED-TARGET} state on its firing shape), every other
 * subject in a legitimate state and, for a TOGGLE, in the state the source had. Any difference is a
 * writer failure, not a scenario.</li>
 * </ol>
 *
 * <p>
 * The file carries no pins: its {@code #test} line keeps the source's verdict (BUILD:
 * {@code noViolation}) as a placeholder, every {@code #expect…} and {@code #note} line of the
 * source is dropped, and a {@code #note} route clause names the route and the source with
 * {@code predicted OWED}; the worksheet beside it holds what the derivation lane (which does not
 * run the scenario) needs. Name: {@code <RULE>-route_<present|absent>_<name>[_<n>]-<DS>.cdt}.
 * </p>
 */
public final class RouteScenarioWriter
{

    /** How a route scenario is made. */
    public enum Mode
    {
        /** From an existing executing scenario, differing in exactly the target state. */
        TOGGLE,
        /** Built from an IG example base or the store's mandatory columns. */
        BUILD
    }


    /**
     * One route to write.
     *
     * @param rule
     *            the rule id
     * @param kind
     *            the subject's kind
     * @param subject
     *            the subject, authored spelling
     * @param state
     *            the target state
     * @param source
     *            a source file (relative to the suites root) the deriver chose, or null to let the
     *            writer choose
     * @param base
     *            an IG example base text for a BUILD, or null for the store's mandatory columns
     * @param value
     *            the cell an added member carries (null: {@value #VALUE})
     */
    public record Request(String rule, Kind kind, String subject, State state,
            @Nullable String source, @Nullable String base, @Nullable String value)
    {
    }


    /**
     * The written scenario.
     *
     * @param mode
     *            how it was made
     * @param name
     *            its file name
     * @param family
     *            the scenario family directory
     * @param text
     *            the {@code .cdt} text, without pins
     * @param worksheet
     *            the derivation worksheet
     * @param source
     *            the TOGGLE source (relative to the suites root), or null
     * @param dataset
     *            the primary dataset
     * @param pkgKey
     *            the package the file runs under
     * @param mates
     *            the {@code kind|subject} keys of the {@code Any} members put present so the gate
     *            runs the rule (an ANY ABSENT's group-mate; BUILD's members of unmet groups): the
     *            one other change a TOGGLE may carry, named in the worksheet (RV-RCW2 M4)
     * @param followers
     *            the {@code kind|subject} keys of the other members of an ANY target's groups:
     *            their state follows the target's (an unread member is PRESENT only alone), so a
     *            TOGGLE's vector check leaves them out
     */
    public record Written(Mode mode, String name, String family, String text, String worksheet,
            @Nullable String source, String dataset, String pkgKey, Set<String> mates,
            Set<String> followers)
    {

        /** Copies the sets. */
        public Written
        {
            mates = Set.copyOf(mates);
            followers = Set.copyOf(followers);
        }
    }


    /**
     * A text after the gate completion, with the {@code Any} members it put present.
     *
     * @param text
     *            the text
     * @param mates
     *            the {@code kind|subject} keys put present
     */
    record Gated(String text, Set<String> mates)
    {
    }


    /** The writer refuses: the route cannot be written without flipping another route. */
    public static final class Refused extends RuntimeException
    {

        private static final long serialVersionUID = 1L;

        Refused(String aMessage)
        {
            super(aMessage);
        }


        Refused(String aMessage, Throwable aCause)
        {
            super(aMessage, aCause);
        }
    }

    /** The cell an added member or completed column carries by default. */
    static final String VALUE = "X";

    /** The calls and names that read the variable cursor or scan names (no completion). */
    static final Set<String> CURSOR_NAMES = Set.of("varname", "value", "var_label",
            "variable_count");

    /** The prelude lines a written file drops from its source (pins and notes). */
    static final List<String> PIN_LINES = List.of("#expectViolationCount", "#expectViolationAt",
            "#expect-execution-error", "#note");

    private RouteScenarioWriter()
    {
    }


    /**
     * Writes one route scenario.
     *
     * @param aReq
     *            the route
     * @param aIn
     *            the census inputs (packages, scenarios, store, exception list, supplement)
     * @param aCensus
     *            the census result over them
     * @param aText
     *            a scenario's text by its path relative to the suites root
     * @param aParse
     *            parses a written text as the factories would (text, relative path) → scenario
     * @return the written scenario
     * @throws Refused
     *             when the route cannot be written without flipping another route, or the written
     *             file fails the state-vector check
     */
    public static Written write(Request aReq, Inputs aIn, Result aCensus,
            Function<String, String> aText, BiFunction<String, String, RuleTestScenario> aParse)
    {
        return write(aReq, aIn, aCensus, aText, aParse, RouteScenarioWriter::runInCorpus);
    }

    /**
     * The engine run the state-vector check refuses a skipping file with: the rule, the written
     * scenario, its path relative to the suites root → the run's outcome.
     */
    @FunctionalInterface
    public interface Runner
    {

        /**
         * Runs a written scenario.
         *
         * @param aRule
         *            the rule
         * @param aScenario
         *            the parsed written file
         * @param aRel
         *            its path relative to the suites root
         * @return the outcome, or null when the scope or a stop kept the rule from running
         */
        @Nullable
        EvalOutcome run(Rule aRule, RuleTestScenario aScenario, String aRel);
    }

    /** The corpus's own harness: the engine run the factories make (its gate included). */
    static @Nullable EvalOutcome runInCorpus(Rule aRule, RuleTestScenario aScenario, String aRel)
    {
        ScenarioEvaluation e = CorpusScenarioHarness.evaluate(aRule, aScenario,
                CorpusPaths.moduleDir()
                        .resolve("src/test/resources/net/cumba/corej/core/ruletestsuites")
                        .resolve(aRel));
        return e == null ? null : e.outcome();
    }


    /**
     * Writes one route scenario, refusing a written file the engine does not execute.
     *
     * @param aReq
     *            the route
     * @param aIn
     *            the census inputs
     * @param aCensus
     *            the census result over them
     * @param aText
     *            a scenario's text by its path relative to the suites root
     * @param aParse
     *            parses a written text as the factories would (text, relative path) → scenario
     * @param aRunner
     *            the engine run of the written file
     * @return the written scenario
     * @throws Refused
     *             as {@link #write(Request, Inputs, Result, Function, BiFunction)}, and when the
     *             written file does not execute
     */
    public static Written write(Request aReq, Inputs aIn, Result aCensus,
            Function<String, String> aText, BiFunction<String, String, RuleTestScenario> aParse,
            Runner aRunner)
    {
        String key = String.join("|", aReq.rule(), aReq.kind().name(), aReq.subject(),
                aReq.state().name());
        Route route = aCensus.roster().stream().filter(r -> r.key().equals(key)).findFirst()
                .orElseThrow(() -> new Refused("no roster route " + key));
        if (!route.demand().demanded())
        {
            throw new Refused(key + " is " + route.demand().token() + ": not demanded");
        }
        RouteCoverageCensus.Legitimacy legit = new RouteCoverageCensus.Legitimacy(aIn.store(),
                aIn.exceptions(), aIn.supplement());
        Subject sub = subject(aIn, aReq);
        State other = aReq.state() == State.PRESENT ? State.ABSENT : State.PRESENT;
        boolean forceBuild = sub.kind() == Kind.ANY && sub.unread()
                && aReq.state() == State.PRESENT;
        Cover source = forceBuild ? null : source(aReq, route, other, aCensus, legit, aText, sub);
        Written w = source == null ? build(aReq, route, sub, aIn, aCensus, legit)
                : toggle(aReq, route, sub, source, aIn, aCensus, legit, aText);
        check(aReq, route, w, aIn, aCensus, aParse, aRunner);
        return w;
    }


    /** The subject at the first package holding the rule. */
    static Subject subject(Inputs aIn, Request aReq)
    {
        for (Map<String, Map<String, Rule>> fam : aIn.packages().values())
        {
            for (Map<String, Rule> pk : new TreeMap<>(fam).values())
            {
                Rule r = pk.get(aReq.rule());
                if (r != null)
                {
                    Subject s = RouteCoverageCensus.subjects(aReq.rule(), r)
                            .get(aReq.kind() + "|" + aReq.subject());
                    if (s != null)
                    {
                        return s;
                    }
                }
            }
        }
        throw new Refused(
                "no subject " + aReq.kind() + "|" + aReq.subject() + " of " + aReq.rule());
    }


    /** The rule of a package key. */
    static Rule rule(Inputs aIn, String aRule, String aPkgKey)
    {
        for (Map<String, Map<String, Rule>> fam : aIn.packages().values())
        {
            Map<String, Rule> pk = fam.get(aPkgKey);
            if (pk != null && pk.containsKey(aRule))
            {
                return pk.get(aRule);
            }
        }
        throw new Refused(aRule + " is not in package " + aPkgKey);
    }


    /** The family directory holding the rule's packages. */
    static String family(Inputs aIn, String aRule)
    {
        for (Map.Entry<String, Map<String, Map<String, Rule>>> fam : aIn.packages().entrySet())
        {
            if (fam.getValue().values().stream().anyMatch(p -> p.containsKey(aRule)))
            {
                return fam.getKey();
            }
        }
        throw new Refused("no family holds " + aRule);
    }

    // ---- choosing the source -------------------------------------------------------------------


    /**
     * The TOGGLE source (section 3 (d) 1), or null when none qualifies.
     */
    static @Nullable Cover source(Request aReq, Route aRoute, State aOther, Result aCensus,
            RouteCoverageCensus.Legitimacy aLegit, Function<String, String> aText,
            @Nullable Subject aSub)
    {
        List<Cover> all = aCensus.covers();
        List<Cover> candidates = new ArrayList<>();
        for (Cover c : all)
        {
            if (!c.rule().equals(aReq.rule()) || c.kind() != aReq.kind()
                    || !c.subject().equals(aReq.subject()) || c.state() != aOther || !c.counts()
                    || "executionError".equals(c.verdict()))
            {
                continue;
            }
            if (aReq.source() != null && !aReq.source().equals(c.file()))
            {
                continue;
            }
            if (aReq.source() == null && !legitHere(aLegit, aRoute, c, aReq.state(), aCensus))
            {
                continue;
            }
            boolean othersLegit = all.stream()
                    .filter(o -> o.file().equals(c.file()) && o.rule().equals(c.rule())
                            && !(o.kind() == c.kind() && o.subject().equals(c.subject())))
                    .allMatch(o -> o.legit() == Legit.LEGIT || o.legit() == Legit.UNKNOWN);
            if (aReq.source() != null || othersLegit)
            {
                candidates.add(c);
            }
        }
        candidates.sort(Comparator.comparingInt((Cover c) -> mateNeeded(c, aRoute, aSub, aText))
                .thenComparingInt(c -> rank(c, aText)).thenComparing(Cover::file));
        return candidates.isEmpty() ? null : candidates.getFirst();
    }


    /**
     * 1 when an ANY ABSENT toggle of the cover's file would leave one of the member's groups
     * without a present member (the TOGGLE then needs a gate-mate, RV-RCW2 M4), else 0 — a source
     * that needs none differs from the written file in exactly the target state.
     */
    private static int mateNeeded(Cover aCover, Route aRoute, @Nullable Subject aSub,
            Function<String, String> aText)
    {
        if (aSub == null || aSub.kind() != Kind.ANY || aRoute.state() != State.ABSENT)
        {
            return 0;
        }
        String text = aText.apply(aCover.file());
        String primary = CdtText.primary(text);
        if (primary == null)
        {
            return 1;
        }
        Set<String> cols = columnsOf(text, primary);
        String prefix = RouteCoverageCensus.prefixOf(aCover.dataset());
        Set<String> own = new TreeSet<>();
        RouteCoverageCensus.resolve(aSub.members(), prefix)
                .forEach(m -> own.add(m.toUpperCase(Locale.ROOT)));
        for (List<String> g : aSub.groups())
        {
            boolean met = RouteCoverageCensus.resolve(g, prefix).stream()
                    .map(m -> m.toUpperCase(Locale.ROOT))
                    .anyMatch(m -> !own.contains(m) && (m.indexOf('.') > 0 || cols.contains(m)));
            if (!met)
            {
                return 1;
            }
        }
        return 0;
    }


    private static int rank(Cover aCover, Function<String, String> aText)
    {
        if ("violation".equals(aCover.verdict()))
        {
            return aText.apply(aCover.file()).contains("#expectViolationAt") ? 0 : 1;
        }
        return 2;
    }


    /**
     * Whether the target state is legitimate on the cover's own (dataset, package) — for a
     * DEMANDED-TARGET route: whether that pair is one where the demand saw the state FIRE (RV-RCW2
     * L7: a TOGGLE elsewhere would not count, and the state check would refuse it).
     */
    private static boolean legitHere(RouteCoverageCensus.Legitimacy aLegit, Route aRoute,
            Cover aCover, State aTarget, Result aCensus)
    {
        if (aRoute.demand() == Demand.DEMANDED_TARGET)
        {
            return pairs(aCensus, aRoute.key(), "TARGET")
                    .contains(aCover.pkg() + "|" + aCover.dataset());
        }
        List<String> resolved = RouteCoverageCensus.resolve(
                List.of(aRoute.members().split(",", -1)),
                RouteCoverageCensus.prefixOf(aCover.dataset()));
        Legit l = RouteCoverageCensus.legitOf(aLegit, aCover.pkg(), aCover.dataset(), null,
                resolved, aRoute.kind() == Kind.PAT, aTarget);
        return l == Legit.LEGIT || l == Legit.UNKNOWN;
    }


    /** The (package|dataset) pairs the demand saw give a route a legitimacy ({@code where}). */
    static Set<String> pairs(Result aCensus, String aKey, String aLegit)
    {
        Set<String> out = new TreeSet<>();
        for (String part : aCensus.where().getOrDefault(aKey, "").split(" ", -1))
        {
            if (part.startsWith(aLegit + "="))
            {
                for (String pair : part.substring(aLegit.length() + 1).split(",", -1))
                {
                    out.add(pair.indexOf('>') > 0 ? pair.substring(0, pair.indexOf('>')) : pair);
                }
            }
        }
        return out;
    }

    // ---- TOGGLE and BUILD ----------------------------------------------------------------------


    private static Written toggle(Request aReq, Route aRoute, Subject aSub, Cover aSource,
            Inputs aIn, Result aCensus, RouteCoverageCensus.Legitimacy aLegit,
            Function<String, String> aText)
    {
        String text = aText.apply(aSource.file());
        String primary = Objects.requireNonNullElse(CdtText.primary(text), aSource.dataset());
        List<String> resolved = RouteCoverageCensus.resolve(aSub.members(),
                RouteCoverageCensus.prefixOf(aSource.dataset()));
        Rule rule = rule(aIn, aReq.rule(), aSource.pkg());
        Set<String> numeric = RouteSensitivity.numericNames(rule,
                RouteCoverageCensus.prefixOf(aSource.dataset()));
        String flipped = flip(text, aSub, resolved, aReq.state(), primary, aReq, numeric);
        Gated gated = new Gated(flipped, Set.of());
        if (aSub.kind() == Kind.ANY && aReq.state() == State.ABSENT)
        {
            gated = gate(flipped, rule, resolved, RouteCoverageCensus.prefixOf(aSource.dataset()),
                    primary, aLegit, RouteCoverageCensus.packageName(aSource.pkg()),
                    aSource.dataset(), false);
        }
        String completed = complete(gated.text(), rule, aSub, aReq.state(), primary,
                aSource.dataset(), aSource.pkg(), aCensus, aLegit, aRoute);
        String name = name(aReq, aSub, resolved, primary);
        String out = prelude(completed, aReq, name, aSource.file(), text);
        return new Written(Mode.TOGGLE, name, family(aIn, aReq.rule()), out,
                worksheet(aRoute, rule, Mode.TOGGLE, aSource.file(), text, aSource.pkg(), primary,
                        gated.mates()),
                aSource.file(), primary, aSource.pkg(), gated.mates(), followers(aSub));
    }


    private static Written build(Request aReq, Route aRoute, Subject aSub, Inputs aIn,
            Result aCensus, RouteCoverageCensus.Legitimacy aLegit)
    {
        String[] at = place(aRoute, aCensus);
        String pkgKey = at[0];
        String ds = at[1];
        Rule rule = rule(aIn, aReq.rule(), pkgKey);
        String prefix = RouteCoverageCensus.prefixOf(ds);
        String pkg = RouteCoverageCensus.packageName(pkgKey);
        String structure = RouteCoverageCensus.isAdam(pkg) ? MergeEquivalenceArm.ADAM.get(ds)
                : null;
        String text;
        if (aReq.base() != null)
        {
            text = aReq.base();
        }
        else
        {
            StringBuilder b = new StringBuilder("dataset ").append(ds);
            if (structure != null)
            {
                b.append(" class=\"").append(structure).append('"');
            }
            b.append('\n');
            // one column every BUILD starts from, never a route column (completion adds the rest)
            b.append("col ").append(PresenceFold.STAND_IN).append(" type=Char\n---\n").append(VALUE)
                    .append("1\n").append(VALUE).append("2\n---\n");
            text = b.toString();
        }
        String primary = CdtText.blocks(CdtText.lines(text)).isEmpty() ? ds
                : CdtText.blocks(CdtText.lines(text)).getFirst().name();
        List<String> resolved = RouteCoverageCensus.resolve(aSub.members(), prefix);
        // every other route subject ABSENT unless mandatory (completion cannot add a route
        // column, so a mandatory one is put PRESENT here, as the plan's BUILD declares)
        Set<String> mandatory = mandatory(aLegit, pkg, ds, structure);
        Set<String> numeric = RouteSensitivity.numericNames(rule, prefix);
        String t = text;
        for (Subject o : subjects(aIn, aReq.rule(), pkgKey))
        {
            if (o.key().equals(aSub.key()) || o.kind() == Kind.CMP || o.kind() == Kind.PAT)
            {
                continue;
            }
            List<String> om = RouteCoverageCensus.resolve(o.members(), prefix);
            boolean req = om.stream().anyMatch(m -> mandatory.contains(m.toUpperCase(Locale.ROOT)));
            String next = req ? flip(t, o, om, State.PRESENT, primary, aReq, numeric)
                    : flip(t, o, om, State.ABSENT, primary, aReq, numeric);
            t = next;
        }
        t = flip(t, aSub, resolved, aReq.state(), primary, aReq, numeric);
        Gated gated = gate(t, rule, resolved, prefix, primary, aLegit, pkg, ds, true);
        t = gated.text();
        String completed = complete(t, rule, aSub, aReq.state(), primary, ds, pkgKey, aCensus,
                aLegit, aRoute);
        completed = CdtText.drop(completed, primary, n -> n.equals(PresenceFold.STAND_IN)) == null
                ? completed
                : Objects.requireNonNull(
                        CdtText.drop(completed, primary, n -> n.equals(PresenceFold.STAND_IN)));
        String name = name(aReq, aSub, resolved, primary);
        String[] std = pkgKey.split("-", 2);
        String head = "#!RuleTest\n#test " + aReq.rule() + " expect=noViolation domain=" + primary
                + "\n#library standard=" + std[0] + " version=" + std[1] + "\n";
        String out = prelude(head + completed, aReq, name, null, "");
        return new Written(Mode.BUILD, name, family(aIn, aReq.rule()), out,
                worksheet(aRoute, rule, Mode.BUILD, null, "", pkgKey, primary, gated.mates()), null,
                primary, pkgKey, gated.mates(), followers(aSub));
    }


    /** The BUILD's (package, dataset): a legitimate pair the demand saw, else a firing one. */
    static String[] place(Route aRoute, Result aCensus)
    {
        String where = aCensus.where().getOrDefault(aRoute.key(), "");
        for (String legit : List.of("LEGIT", "TARGET", "UNKNOWN"))
        {
            for (String part : where.split(" ", -1))
            {
                if (part.startsWith(legit + "="))
                {
                    String first = part.substring(legit.length() + 1).split(",", -1)[0];
                    String pair = first.indexOf('>') > 0 ? first.substring(0, first.indexOf('>'))
                            : first;
                    String[] f = pair.split("\\|", 2);
                    if (f.length == 2 && !f[1].startsWith("("))
                    {
                        return f;
                    }
                }
            }
        }
        throw new Refused("no (package, dataset) to build " + aRoute.key() + " on: " + where);
    }


    private static List<Subject> subjects(Inputs aIn, String aRule, String aPkgKey)
    {
        return new ArrayList<>(
                RouteCoverageCensus.subjects(aRule, rule(aIn, aRule, aPkgKey)).values());
    }


    /**
     * The gate completion (RV-RCW2 M4): with {@code aAllNames}, every non-qualified name the gate
     * guarantees ({@code Requirements.Variables.All}) the primary block lacks is added — such a
     * name is never a route subject; then one member of every {@code Any} group the block leaves
     * without a present member, never the target's own (a member the dataset defines first). The
     * members put present are returned as mates.
     */
    static Gated gate(String aText, Rule aRule, List<String> aResolved, String aPrefix,
            String aPrimary, RouteCoverageCensus.Legitimacy aLegit, String aPkg, String aDataset,
            boolean aAllNames)
    {
        Set<String> numeric = RouteSensitivity.numericNames(aRule, aPrefix);
        String text = aText;
        if (aAllNames)
        {
            for (String n : new TreeSet<>(FoldCapability.guaranteedPresent(aRule, aPrefix)))
            {
                if (n.indexOf('.') < 0 && !RouteCoverageCensus.isWildcardName(n)
                        && !columnsOf(text, aPrimary).contains(n.toUpperCase(Locale.ROOT)))
                {
                    String name = n.toUpperCase(Locale.ROOT);
                    String next = CdtText.add(text, aPrimary, colLine(name, numeric),
                            cell(name, numeric));
                    text = next == null ? text : next;
                }
            }
        }
        Set<String> mates = new TreeSet<>();
        VariableRequirement vr = aRule.effectiveVariableRequirement();
        if (vr == null || vr.getAnyGroups() == null)
        {
            return new Gated(text, mates);
        }
        Map<String, String> cores = aLegit.partial(aPkg, aDataset) ? null
                : aLegit.cores(aPkg, aDataset);
        Set<String> own = new TreeSet<>();
        aResolved.forEach(m -> own.add(m.toUpperCase(Locale.ROOT)));
        for (List<String> g : vr.getAnyGroups())
        {
            List<String> authored = g.stream().map(RouteCoverageCensus::bare).toList();
            List<String> members = RouteCoverageCensus.resolve(authored, aPrefix);
            Set<String> cols = columnsOf(text, aPrimary);
            if (members.stream()
                    .anyMatch(m -> m.indexOf('.') > 0 || cols.contains(m.toUpperCase(Locale.ROOT))))
            {
                continue;
            }
            int pick = -1;
            for (int i = 0; i < members.size() && pick < 0; i++)
            {
                String m = members.get(i).toUpperCase(Locale.ROOT);
                if (!own.contains(m) && !RouteCoverageCensus.isWildcardName(m)
                        && (cores == null || cores.containsKey(m)))
                {
                    pick = i;
                }
            }
            for (int i = 0; i < members.size() && pick < 0; i++)
            {
                String m = members.get(i).toUpperCase(Locale.ROOT);
                if (!own.contains(m) && !RouteCoverageCensus.isWildcardName(m))
                {
                    pick = i;
                }
            }
            if (pick >= 0)
            {
                String name = members.get(pick).toUpperCase(Locale.ROOT);
                String next = CdtText.add(text, aPrimary, colLine(name, numeric),
                        cell(name, numeric));
                if (next != null)
                {
                    text = next;
                    mates.add(Kind.ANY + "|" + authored.get(pick));
                }
            }
        }
        return new Gated(text, mates);
    }


    /** The other members of an ANY subject's groups, as {@code ANY|<authored>}. */
    static Set<String> followers(Subject aSub)
    {
        Set<String> out = new TreeSet<>();
        if (aSub.kind() == Kind.ANY)
        {
            aSub.groups().forEach(g -> g.forEach(m ->
            {
                String b = RouteCoverageCensus.bare(m);
                if (!b.equals(aSub.subject()))
                {
                    out.add(Kind.ANY + "|" + b);
                }
            }));
        }
        return out;
    }


    /**
     * A {@code col} line with the type the gate demands (CL-RCW2 M4-residual: a {@code :N} entry
     * gets a numeric column — a non-blank character one fails the engine's type gate).
     */
    static String colLine(String aName, Set<String> aNumeric)
    {
        return "col " + aName + " type=" + (aNumeric.contains(aName) ? "Num" : "Char");
    }


    /** The cell a written column carries: {@code 1} for a numeric one, else {@value #VALUE}. */
    static String cell(String aName, Set<String> aNumeric)
    {
        return aNumeric.contains(aName) ? "1" : VALUE;
    }


    private static Set<String> columnsOf(String aText, String aPrimary)
    {
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, aPrimary);
        Set<String> out = new TreeSet<>();
        if (b != null)
        {
            CdtText.columns(lines, b).forEach(c -> out.add(c.toUpperCase(Locale.ROOT)));
        }
        return out;
    }


    /**
     * Whether the rule's gate runs on the written primary block (the one gate implementation,
     * {@code MessageTokenCensus.requirements}): null when it does, else why not (RV-RCW2 M4 — the
     * census decides "executing" from the declared verdict, never from the gate).
     *
     * @param aRule
     *            the package rule
     * @param aText
     *            the written text
     * @param aPrimary
     *            the primary dataset
     * @return null, or the refusal
     */
    static @Nullable String gateProblem(Rule aRule, String aText, String aPrimary)
    {
        Set<String> cols = columnsOf(aText, aPrimary);
        String verdict = MessageTokenCensus.requirements(RouteCoverageCensus.gateTree(aRule), cols,
                aPrimary);
        return "Y".equals(verdict) ? null
                : "the written " + aPrimary + " block would skip at the rule's gate (Requirements"
                        + " unmet on " + cols + ")";
    }


    /** Puts a subject in a state: PRESENT adds every member, ABSENT drops every member. */
    static String flip(String aText, Subject aSub, List<String> aResolved, State aState,
            String aPrimary, Request aReq, Set<String> aNumeric)
    {
        String text = aText;
        for (String m : aResolved)
        {
            ScopeVariableEntry e = ScopeVariableEntry.parse(m);
            String ds = e.isQualified() && e.qualifier() != null ? e.qualifier() : aPrimary;
            String var = e.isQualified() ? e.variable() : m;
            if (aState == State.ABSENT)
            {
                String next = aSub.kind() == Kind.PAT
                        ? CdtText.drop(text, ds, n -> RouteCoverageCensus.matches(var, n))
                        : CdtText.drop(text, ds, n -> n.equalsIgnoreCase(var));
                text = next == null ? text : next;
            }
            else
            {
                String concrete = aSub.kind() == Kind.PAT ? concrete(var) : var;
                if (concrete == null)
                {
                    throw new Refused(
                            "a wildcard name with a leading * has no first expansion: " + var);
                }
                if (CdtText.block(CdtText.lines(text), ds) == null)
                {
                    throw new Refused("no " + ds + " block to put " + m + " in");
                }
                String name = concrete.toUpperCase(Locale.ROOT);
                String next = CdtText.add(text, ds, colLine(name, aNumeric),
                        Objects.requireNonNullElse(aReq.value(), cell(name, aNumeric)));
                text = next == null ? text : next;
            }
        }
        return text;
    }


    /** A wildcard name's first expansion ({@code xx}/{@code zz} → 01, {@code y}/{@code w} → 1). */
    static @Nullable String concrete(String aWildcard)
    {
        if (aWildcard.indexOf('*') >= 0)
        {
            return null;
        }
        return aWildcard.replace("xx", "01").replace("zz", "01").replace("y", "1").replace("w",
                "1");
    }

    // ---- completion ----------------------------------------------------------------------------


    /** The mandatory columns of a dataset at a package (upper case; ADaM: the Required list). */
    static Set<String> mandatory(RouteCoverageCensus.Legitimacy aLegit, String aPkg,
            String aDataset, @Nullable String aStructure)
    {
        Set<String> out = new TreeSet<>();
        if (RouteCoverageCensus.isAdam(aPkg))
        {
            Set<String> req = aStructure == null ? null : aLegit.adamRequired(aPkg, aStructure);
            if (req != null)
            {
                req.stream().filter(n -> !RouteCoverageCensus.isWildcardName(n))
                        .forEach(n -> out.add(n.toUpperCase(Locale.ROOT)));
            }
            return out;
        }
        Map<String, String> cores = aLegit.cores(aPkg, aDataset);
        if (cores != null)
        {
            cores.forEach((v, c) ->
            {
                if (RouteCoverageCensus.MANDATORY_CORES.contains(c))
                {
                    out.add(v);
                }
            });
        }
        return out;
    }


    /** Every route column of the rule at a dataset (upper case; a wildcard name as written). */
    static Set<String> routeColumns(Rule aRule, String aRuleId, String aPrefix)
    {
        Set<String> out = new TreeSet<>();
        for (Subject s : RouteCoverageCensus.subjects(aRuleId, aRule).values())
        {
            for (String m : RouteCoverageCensus.resolve(s.members(), aPrefix))
            {
                ScopeVariableEntry e = ScopeVariableEntry.parse(m);
                if (!e.isQualified())
                {
                    out.add(RouteCoverageCensus.isWildcardName(m) ? m : m.toUpperCase(Locale.ROOT));
                }
            }
        }
        return out;
    }


    /**
     * Completion (I8): the mandatory columns the primary block lacks, minus every route column —
     * refused where a missing mandatory column is another route's, or the target ABSENT state is
     * mandatory there and not a {@code DEMANDED-TARGET} state (K13); none for a cursor rule.
     */
    static String complete(String aText, Rule aRule, Subject aSub, State aState, String aPrimary,
            String aDataset, String aPkgKey, Result aCensus, RouteCoverageCensus.Legitimacy aLegit,
            Route aRoute)
    {
        if (scansNames(aRule))
        {
            return aText;
        }
        String pkg = RouteCoverageCensus.packageName(aPkgKey);
        String structure = RouteCoverageCensus.isAdam(pkg)
                ? adamStructure(aText, aPrimary, aDataset)
                : null;
        Set<String> mandatory = mandatory(aLegit, pkg, aDataset, structure);
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, aPrimary);
        if (b == null)
        {
            throw new Refused("no primary block " + aPrimary);
        }
        Set<String> have = new TreeSet<>();
        CdtText.columns(lines, b).forEach(c -> have.add(c.toUpperCase(Locale.ROOT)));
        String prefix = RouteCoverageCensus.prefixOf(aDataset);
        Set<String> own = new TreeSet<>();
        RouteCoverageCensus.resolve(aSub.members(), prefix)
                .forEach(m -> own.add(m.toUpperCase(Locale.ROOT)));
        Set<String> routes = routeColumns(aRule, aRoute.rule(), prefix);
        String text = aText;
        for (String m : mandatory)
        {
            if (have.contains(m))
            {
                continue;
            }
            if (own.contains(m))
            {
                if (aState == State.ABSENT && aRoute.demand() != Demand.DEMANDED_TARGET)
                {
                    throw new Refused("completion would re-add the target " + m + " (Required /"
                            + " Expected on " + aDataset + " at " + aPkgKey + "): its ABSENT"
                            + " state is not legitimate there");
                }
                continue;
            }
            boolean route = routes.contains(m)
                    || routes.stream().anyMatch(r -> RouteCoverageCensus.isWildcardName(r)
                            && RouteCoverageCensus.matches(r, m));
            if (route)
            {
                throw new Refused("completion would set the route column " + m + " present"
                        + " (mandatory on " + aDataset + " at " + aPkgKey + ", another route of "
                        + aRoute.rule() + "): choose another source or build it");
            }
            Set<String> numeric = RouteSensitivity.numericNames(aRule, prefix);
            String next = CdtText.add(text, aPrimary, colLine(m, numeric), cell(m, numeric));
            text = next == null ? text : next;
        }
        return text;
    }


    private static @Nullable String adamStructure(String aText, String aPrimary, String aDataset)
    {
        for (String l : CdtText.lines(aText))
        {
            String t = l.trim();
            if (t.startsWith("dataset " + aPrimary + " ") || t.equals("dataset " + aPrimary))
            {
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("(?:class|structure)=(\"[^\"]*\"|\\S+)").matcher(t);
                if (m.find())
                {
                    String v = m.group(1).replace("\"", "");
                    return switch (v.toUpperCase(Locale.ROOT))
                    {
                    case "ADSL" -> "SUBJECT LEVEL ANALYSIS DATASET";
                    case "BDS" -> "BASIC DATA STRUCTURE";
                    case "OCCDS" -> "OCCURRENCE DATA STRUCTURE";
                    case "MD-BDS" -> "MEDICAL DEVICE BASIC DATA STRUCTURE";
                    case "MD-OCCDS" -> "MEDICAL DEVICE OCCURRENCE DATA STRUCTURE";
                    default -> v.toUpperCase(Locale.ROOT);
                    };
                }
            }
        }
        return MergeEquivalenceArm.ADAM.get(aDataset);
    }


    /**
     * Whether a rule reads the variable cursor or scans names — then completion would add an
     * evaluation, so a written file gets none.
     *
     * @param aRule
     *            the package rule
     * @return whether it does
     */
    static boolean scansNames(Rule aRule)
    {
        if (!RouteCoverageCensus.schemaTokens(aRule).isEmpty())
        {
            return true;
        }
        List<Expr> walk = new ArrayList<>(PresenceFold.roots(aRule));
        if (aRule.getCompiledBindings() != null)
        {
            aRule.getCompiledBindings().forEach(b -> walk.add(b.expression()));
        }
        return walk.stream().anyMatch(RouteScenarioWriter::cursor);
    }


    private static boolean cursor(Expr aExpr)
    {
        return switch (aExpr)
        {
        case Expr.Call c -> CURSOR_NAMES.contains(c.name().toLowerCase(Locale.ROOT))
                || c.kwargs().containsKey("name_pattern")
                || c.args().stream().anyMatch(RouteScenarioWriter::cursor)
                || c.kwargs().values().stream().anyMatch(RouteScenarioWriter::cursor);
        case Expr.Ref r -> CURSOR_NAMES.contains(r.name().toLowerCase(Locale.ROOT));
        case Expr.Binary b -> cursor(b.left()) || cursor(b.right());
        case Expr.And a -> a.parts().stream().anyMatch(RouteScenarioWriter::cursor);
        case Expr.Or o -> o.parts().stream().anyMatch(RouteScenarioWriter::cursor);
        case Expr.Not n -> cursor(n.inner());
        case Expr.Lit l -> l.value() instanceof List<?> list
                && list.stream().anyMatch(x -> x instanceof Expr e && cursor(e));
        };
    }

    // ---- naming, prelude, worksheet ------------------------------------------------------------


    /** {@code <RULE>-route_<state>_<name>-<DS>.cdt} (the {@code _<n>} suffix is the caller's). */
    static String name(Request aReq, Subject aSub, List<String> aResolved, String aPrimary)
    {
        String first = aResolved.getFirst();
        String n = switch (aSub.kind())
        {
        case PAT -> Objects.requireNonNullElse(concrete(first), first).toUpperCase(Locale.ROOT);
        case AON -> "aon_" + first.replace('.', '_').toUpperCase(Locale.ROOT);
        default -> first.replace('.', '_').toUpperCase(Locale.ROOT);
        };
        return aReq.rule() + "-route_" + aReq.state().name().toLowerCase(Locale.ROOT) + "_" + n
                + "-" + aPrimary.toUpperCase(Locale.ROOT) + ".cdt";
    }


    /**
     * The file's prelude: the source's lines minus its pins and notes, then the {@code #note} route
     * clause (the derivation replaces {@code predicted OWED}).
     */
    private static String prelude(String aText, Request aReq, String aName,
            @Nullable String aSource, String aSourceText)
    {
        List<String> out = new ArrayList<>();
        int at = -1;
        for (String l : CdtText.lines(aText))
        {
            if (PIN_LINES.stream().anyMatch(l::startsWith))
            {
                continue;
            }
            out.add(l);
            if (l.startsWith("#test ") && at < 0)
            {
                at = out.size();
            }
        }
        String concrete = aName.substring(aName.indexOf("-route_") + "-route_".length(),
                aName.lastIndexOf('-'));
        concrete = concrete.substring(concrete.indexOf('_') + 1);
        String clause = "#note \"route: " + aReq.state() + " " + concrete + " (subject "
                + aReq.subject() + ", " + aReq.kind() + "); source "
                + (aSource == null ? "BUILD" : aSource) + " pins " + pinSummary(aSourceText)
                + "; predicted OWED\"";
        out.add(at < 0 ? 0 : at, clause);
        return String.join("\n", out);
    }


    /**
     * The source's pins as the route clause names them: {@code <n> at rows <r,…>} — the
     * {@code #expectViolationCount} (else the {@code #expectViolationAt} lines' count) and the
     * {@code row=} of every {@code #expectViolationAt}; {@code 0} for a source without pins.
     *
     * @param aText
     *            the source's text
     * @return the summary
     */
    static String pinSummary(String aText)
    {
        String count = null;
        List<String> rows = new ArrayList<>();
        int at = 0;
        for (String l : pins(aText))
        {
            String[] f = l.trim().split("\\s+", -1);
            if (f[0].equals("#expectViolationCount") && f.length > 1)
            {
                count = f[1];
            }
            else if (f[0].equals("#expectViolationAt"))
            {
                at++;
                for (String x : f)
                {
                    if (x.startsWith("row="))
                    {
                        rows.add(x.substring("row=".length()));
                    }
                }
            }
        }
        String n = count != null ? count : String.valueOf(at);
        return rows.isEmpty() ? n : n + " at rows " + String.join(",", rows);
    }


    private static List<String> pins(String aText)
    {
        List<String> out = new ArrayList<>();
        for (String l : CdtText.lines(aText))
        {
            if (l.startsWith("#expectViolationAt") || l.startsWith("#expectViolationCount"))
            {
                out.add(l);
            }
        }
        return out;
    }


    private static String worksheet(Route aRoute, Rule aRule, Mode aMode, @Nullable String aSource,
            String aSourceText, String aPkgKey, String aPrimary, Set<String> aMates)
    {
        StringBuilder b = new StringBuilder();
        b.append("route ").append(aRoute.key()).append(" (").append(aRoute.demand().token())
                .append(", ").append(aRoute.coverage().token()).append(")\n");
        b.append("mode ").append(aMode).append(aSource == null ? "" : " from " + aSource)
                .append(", package ").append(aPkgKey).append(", dataset ").append(aPrimary)
                .append('\n');
        b.append("check ").append(PresenceFold.roots(aRule)).append('\n');
        VariableRequirement vr = aRule.effectiveVariableRequirement();
        b.append("gate ")
                .append(vr == null ? "-"
                        : "All " + vr.getAll() + " Any " + vr.getAnyGroups() + " All_Or_None "
                                + vr.getAllOrNoneGroups())
                .append('\n');
        if (!aMates.isEmpty())
        {
            b.append("gate mates put present ").append(aMates).append('\n');
        }
        b.append("authority OWED (the catalog Ground for COREJ, the sheet row otherwise)\n");
        b.append("source pins\n");
        pins(aSourceText).forEach(p -> b.append("  ").append(p).append('\n'));
        b.append("derive: #test expect=, #expectViolationCount, one #expectViolationAt per finding,"
                + " the #note clause's 'predicted <m> at rows <...> because <reason>' - BEFORE the"
                + " run; a PRESENT file also owes its registers/route-sensitivity.tsv row\n");
        return b.toString();
    }

    // ---- the state-vector check ----------------------------------------------------------------


    /**
     * The state-vector check: the census's own state function on the written file.
     */
    static void check(Request aReq, Route aRoute, Written aW, Inputs aIn, Result aCensus,
            BiFunction<String, String, RuleTestScenario> aParse, Runner aRunner)
    {
        String rel = aW.family() + "/" + aReq.rule() + "/" + aW.name();
        RuleTestScenario scenario;
        try
        {
            scenario = aParse.apply(aW.text(), rel);
        }
        catch (RuntimeException e)
        {
            throw new Refused("the written file does not parse: " + e.getMessage(), e);
        }
        Map<String, Map<String, Map<String, Rule>>> one = new TreeMap<>();
        for (Map.Entry<String, Map<String, Map<String, Rule>>> fam : aIn.packages().entrySet())
        {
            Map<String, Map<String, Rule>> pk = new TreeMap<>();
            fam.getValue().forEach((k, v) ->
            {
                if (v.containsKey(aReq.rule()))
                {
                    pk.put(k, Map.of(aReq.rule(), v.get(aReq.rule())));
                }
            });
            if (!pk.isEmpty())
            {
                one.put(fam.getKey(), pk);
            }
        }
        Rule rule = rule(aIn, aReq.rule(), aW.pkgKey());
        String gate = gateProblem(rule, aW.text(), aW.dataset());
        if (gate != null)
        {
            throw new Refused("state-vector check of " + aW.name() + ": " + gate);
        }
        // the engine's own gate (CL-RCW2 M4-residual): the census re-implementation errs toward
        // "runs" (types, None, All_Or_None, wildcards), the unsafe direction for a refusal
        EvalOutcome run;
        try
        {
            run = aRunner.run(rule, scenario, rel);
        }
        catch (RuntimeException e)
        {
            throw new Refused("the written file cannot be run: " + e.getMessage(), e);
        }
        boolean errorExpected = scenario.getExpect() == RuleTestScenario.Verdict.EXECUTION_ERROR;
        // an errored run is refused unless the file declares executionError (CL2-RCW2 L3), and a
        // non-executed one unless it errored as declared
        if (run == null || (run.errored() && !errorExpected)
                || (!run.executed() && !(errorExpected && run.errored())))
        {
            throw new Refused("state-vector check of " + aW.name() + ": the engine does not run"
                    + " the rule on the written file ("
                    + (run == null ? "out of scope or stopped"
                            : run.errored() ? "an execution error the file does not declare"
                                    : "skipped: " + run.notExecutedReason())
                    + ")");
        }
        Result r = RouteCoverageCensus
                .run(new Inputs(one, List.of(new ScenarioIn(aW.family(), rel, scenario)),
                        aIn.store(), aIn.exceptions(), aIn.supplement()));
        List<String> problems = vectorProblems(aRoute, aW, r.covers(), aCensus.covers(), rel);
        if (!problems.isEmpty())
        {
            throw new Refused(
                    "state-vector check of " + aW.name() + ": " + String.join("; ", problems));
        }
    }


    /**
     * The state-vector check's verdicts on the written file's covers: the target realised and
     * counting, every other subject legitimate, and (TOGGLE) every other subject in the source's
     * state.
     *
     * @param aRoute
     *            the target route
     * @param aW
     *            the written scenario
     * @param aWritten
     *            the census covers of the written file
     * @param aAll
     *            the corpus census covers (the source's)
     * @param aRel
     *            the written file's relative path
     * @return the problems, empty when the file passes
     */
    static List<String> vectorProblems(Route aRoute, Written aW, List<Cover> aWritten,
            List<Cover> aAll, String aRel)
    {
        List<String> out = new ArrayList<>();
        String target = String.join("|", aRoute.rule(), aRoute.kind().name(), aRoute.subject());
        boolean realised = aWritten.stream().anyMatch(c -> key(c).equals(target)
                && c.state() == aRoute.state() && c.countsFor(aRoute.demand()));
        if (!realised)
        {
            out.add("the target " + aRoute.state() + " of " + aRoute.subject()
                    + " is not realised live on a legitimate shape (" + covers(aWritten, target)
                    + ")");
        }
        Map<String, Set<State>> written = vector(aWritten, aRel, aRoute.rule(), target);
        for (Cover c : aWritten)
        {
            if (!key(c).equals(target) && c.legit() != Legit.LEGIT && c.legit() != Legit.UNKNOWN)
            {
                out.add("subject " + c.subject() + " (" + c.kind() + ") is " + c.state()
                        + " on an illegitimate shape (" + c.legit() + ")");
            }
        }
        if (aW.mode() == Mode.TOGGLE && aW.source() != null)
        {
            Map<String, Set<State>> source = vector(aAll, aW.source(), aRoute.rule(), target);
            // a gate-mate is the one other change a TOGGLE may carry (RV-RCW2 M4), named
            Set<String> exempt = new TreeSet<>(aW.mates());
            exempt.addAll(aW.followers());
            exempt.forEach(m ->
            {
                source.remove(aRoute.rule() + "|" + m);
                written.remove(aRoute.rule() + "|" + m);
            });
            if (!source.equals(written))
            {
                out.add("another subject changed state: source " + source + ", written " + written);
            }
        }
        return out;
    }


    private static String key(Cover aCover)
    {
        return String.join("|", aCover.rule(), aCover.kind().name(), aCover.subject());
    }


    private static String covers(List<Cover> aCovers, String aKey)
    {
        return aCovers.stream().filter(c -> key(c).equals(aKey))
                .map(c -> c.state() + "/" + c.legit() + "/" + (c.live() ? "live" : "masked"))
                .toList().toString();
    }


    /** subject → its states in one file, the target left out. */
    static Map<String, Set<State>> vector(List<Cover> aCovers, String aFile, String aRule,
            String aTarget)
    {
        Map<String, Set<State>> out = new TreeMap<>();
        for (Cover c : aCovers)
        {
            if (c.file().equals(aFile) && c.rule().equals(aRule) && !key(c).equals(aTarget))
            {
                out.computeIfAbsent(key(c), k -> new TreeSet<>()).add(c.state());
            }
        }
        return out;
    }

    // ---- main ----------------------------------------------------------------------------------


    /**
     * Writes one route scenario and its worksheet into a directory (never into the suites: the
     * derivation and the run come first).
     *
     * @param args
     *            {@code <rule> <kind> <subject> <PRESENT|ABSENT> <out-dir> [source=<rel>]
     *            [base=<file>] [value=<cell>]}
     * @throws IOException
     *             when the tree cannot be read or a file written
     */
    public static void main(String[] args) throws IOException
    {
        if (args.length < 5)
        {
            throw new IllegalArgumentException("usage: <rule> <kind> <subject> <PRESENT|ABSENT>"
                    + " <out-dir> [source=<rel>] [base=<file>] [value=<cell>]");
        }
        Map<String, String> opt = new LinkedHashMap<>();
        for (int i = 5; i < args.length; i++)
        {
            int eq = args[i].indexOf('=');
            opt.put(args[i].substring(0, eq), args[i].substring(eq + 1));
        }
        Path module = CorpusPaths.moduleDir();
        Map<String, Map<String, Map<String, Rule>>> packages = new TreeMap<>();
        for (String family : List.of("cdisc", "corej", "draft", "fda", "pmda"))
        {
            packages.put(family, ScenarioRuleSelector.loadPackages(CorpusPaths.rules(), family));
        }
        Path suites = module.resolve("src/test/resources/net/cumba/corej/core/ruletestsuites");
        Path census = module.resolve("src/test/resources/net/cumba/corej/core/census");
        List<String> failures = new ArrayList<>();
        Inputs in = new Inputs(packages, RouteCoverageCensus.scenarios(suites, failures),
                RouteCoverageCensus.storeView(),
                RouteCoverageCensus.exceptions(census.resolve("route-model-exceptions.tsv")),
                RouteCoverageCensus.supplement(census.resolve("route-structure-supplement.tsv")));
        Result r = RouteCoverageCensus.run(in);
        String base = opt.containsKey("base")
                ? Files.readString(Path.of(opt.get("base")), StandardCharsets.UTF_8)
                : null;
        Request req = new Request(args[0], Kind.valueOf(args[1]), args[2], State.valueOf(args[3]),
                opt.get("source"), base, opt.get("value"));
        Written w = write(req, in, r, rel ->
        {
            try
            {
                return Files.readString(suites.resolve(rel), StandardCharsets.UTF_8);
            }
            catch (IOException e)
            {
                throw new java.io.UncheckedIOException(e);
            }
        }, (text, rel) -> CorpusScenarioHarness.parse(text, suites.resolve(rel)));
        Path out = Path.of(args[4]);
        Files.createDirectories(out);
        String name = w.name();
        for (int n = 2; Files.exists(out.resolve(name)); n++)
        {
            name = w.name().replace("-" + w.dataset().toUpperCase(Locale.ROOT) + ".cdt",
                    "_" + n + "-" + w.dataset().toUpperCase(Locale.ROOT) + ".cdt");
        }
        Files.writeString(out.resolve(name), w.text().endsWith("\n") ? w.text() : w.text() + "\n",
                StandardCharsets.UTF_8);
        Files.writeString(out.resolve(name.replace(".cdt", ".worksheet.txt")), w.worksheet(),
                StandardCharsets.UTF_8);
        System.out.println("[route-scenario] " + w.mode() + " " + name
                + (w.source() == null ? "" : " from " + w.source()) + " (" + w.pkgKey() + ", "
                + w.dataset() + ")");
    }
}
