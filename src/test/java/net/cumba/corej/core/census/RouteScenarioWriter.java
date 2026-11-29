package net.cumba.corej.core.census;

import java.io.IOException;
import java.io.UncheckedIOException;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
import net.cumba.corej.core.model.MatchDataset;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.VariableRequirement;
import net.cumba.corej.core.ruletestsuites.CorpusScenarioHarness;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.RunEnvironment;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRuleSelector;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner.EvalOutcome;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner.ScenarioEvaluation;
import net.cumba.corej.ruletest.cdt.ruletest.SidecarResolver;
import net.cumba.datatable.study.DomainOfHead;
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
 * run the scenario) needs. Name: {@code <RULE>-route_<present|absent>_<name>[_<n>]-<DS>.cdt}, the
 * name the subject's concrete spelling at the FILE's dataset.
 * </p>
 *
 * <p>
 * A BUILD (WR-FIX, round 2026-11-SA): {@code DOMAIN} carries the file dataset's domain code (a
 * split its parent's, {@code LBCH} → {@code LB}) and {@code RDOMAIN} the parent's — the engine
 * resolves {@code --} from that cell, so a placeholder {@code X} made {@code --SOC} read
 * {@code XSOC}; every added cell is typed by the store ({@code Num} {@code 1}, an ISO date, a flag
 * {@code Y}, else {@code X}); a base of ANOTHER version loses the columns the target version does
 * not define (listed), an exact-version base is kept as printed; the header is the base's own
 * {@code #library-ref} (version re-set to the target), else the form the rule's (or family's)
 * executing sources use; the gate and completion add only columns defined at the target; the
 * deriver may declare co-subject states ({@link With}: PRESENT, PRESENT-but-EMPTY, ABSENT, a
 * wildcard subject at its first expansion), foreign blocks (keyed to the primary's subjects), the
 * package and the dataset, and a Define-XML fixture of the target version (chosen or generated) —
 * every declared state is proved by the state-vector check.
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
     * A co-subject state a BUILD declares (plan section 3 (d) 1: "the rest as the deriver states").
     */
    public enum Declared
    {

        /** Every member present, with typed cells. */
        PRESENT,
        /** Every member present, every cell blank (an {@code Any} co-member present but empty). */
        EMPTY,
        /** Every member dropped. */
        ABSENT;

        /** The census state this declaration is. */
        public State state()
        {
            return this == ABSENT ? State.ABSENT : State.PRESENT;
        }
    }


    /**
     * One declared co-subject ({@code --with <subject>=<PRESENT|EMPTY|ABSENT>}).
     *
     * @param subject
     *            the subject: its authored spelling ({@code --TPT}, {@code AyIND},
     *            {@code DM.RFXSTDTC}), its concrete spelling at the dataset ({@code BGTPT}), or
     *            {@code <KIND>:<subject>} where two kinds share a spelling
     * @param state
     *            the declared state
     */
    public record With(String subject, Declared state)
    {

        /**
         * Parses {@code <subject>=<PRESENT|EMPTY|ABSENT>}.
         *
         * @param aSpec
         *            the option value
         * @return the declaration
         */
        public static With parse(String aSpec)
        {
            int eq = aSpec.lastIndexOf('=');
            if (eq <= 0)
            {
                throw new IllegalArgumentException(
                        "--with expects <subject>=<PRESENT|EMPTY|ABSENT>, got " + aSpec);
            }
            return new With(aSpec.substring(0, eq),
                    Declared.valueOf(aSpec.substring(eq + 1).toUpperCase(Locale.ROOT)));
        }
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
     *            the cell the target's added members carry (null: the typed cell)
     * @param with
     *            BUILD: the co-subject states the deriver declares
     * @param pkg
     *            BUILD: the package key to build under (one the rule binds), or null for the
     *            demand's first legitimate pair
     * @param dataset
     *            BUILD: the dataset to build on, or null (the base's, else the demand's)
     * @param bases
     *            the IG-example base directory foreign blocks are taken from (catalog
     *            {@code scenarios/igex-bases}), or null to complete them from the store
     * @param blocks
     *            BUILD: foreign datasets to add as blocks (keyed to the primary's subjects)
     * @param define
     *            BUILD: a Define-XML fixture path of the target version, {@code generate} or
     *            {@code generate:<KEY>,<KEY>…} to generate one, or null for none
     */
    public record Request(String rule, Kind kind, String subject, State state,
            @Nullable String source, @Nullable String base, @Nullable String value, List<With> with,
            @Nullable String pkg, @Nullable String dataset, @Nullable Path bases,
            List<String> blocks, @Nullable String define)
    {

        /** Copies the lists. */
        public Request
        {
            with = List.copyOf(with);
            blocks = List.copyOf(blocks);
        }


        /**
         * A route with no BUILD declarations (the writer chooses TOGGLE or BUILD).
         *
         * @param rule
         *            the rule id
         * @param kind
         *            the subject's kind
         * @param subject
         *            the subject
         * @param state
         *            the target state
         * @param source
         *            a source file, or null
         * @param base
         *            an IG example base text, or null
         * @param value
         *            the target's cell, or null
         */
        public Request(String rule, Kind kind, String subject, State state, @Nullable String source,
                @Nullable String base, @Nullable String value)
        {
            this(rule, kind, subject, state, source, base, value, List.of(), null, null, null,
                    List.of(), null);
        }


        /** Whether the request declares anything only a BUILD can honour. */
        boolean buildOnly()
        {
            return !with.isEmpty() || pkg != null || dataset != null || !blocks.isEmpty()
                    || define != null;
        }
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
     * @param declared
     *            BUILD: {@code kind|subject} → the state the deriver declared (the state check
     *            proves each realised, legitimate and live)
     * @param sidecars
     *            file name → content of the files written beside the scenario (a Define-XML)
     * @param dropped
     *            {@code DS.COL} of every base column dropped as undefined at the target version
     */
    public record Written(Mode mode, String name, String family, String text, String worksheet,
            @Nullable String source, String dataset, String pkgKey, Set<String> mates,
            Set<String> followers, Map<String, Declared> declared, Map<String, String> sidecars,
            List<String> dropped)
    {

        /** Copies the collections. */
        public Written
        {
            mates = Set.copyOf(mates);
            followers = Set.copyOf(followers);
            declared = Map.copyOf(declared);
            sidecars = Map.copyOf(sidecars);
            dropped = List.copyOf(dropped);
        }


        /**
         * A written scenario without declarations, sidecars or dropped columns.
         *
         * @param mode
         *            how it was made
         * @param name
         *            its file name
         * @param family
         *            the family directory
         * @param text
         *            the text
         * @param worksheet
         *            the worksheet
         * @param source
         *            the TOGGLE source, or null
         * @param dataset
         *            the primary dataset
         * @param pkgKey
         *            the package
         * @param mates
         *            the gate mates
         * @param followers
         *            the followers
         */
        public Written(Mode mode, String name, String family, String text, String worksheet,
                @Nullable String source, String dataset, String pkgKey, Set<String> mates,
                Set<String> followers)
        {
            this(mode, name, family, text, worksheet, source, dataset, pkgKey, mates, followers,
                    Map.of(), Map.of(), List.of());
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
        return write(aReq, aIn, aCensus, aText, aParse, CORPUS);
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


        /**
         * Runs a written scenario whose sidecars (a Define-XML) are not yet on disk; by default as
         * {@link #run(Rule, RuleTestScenario, String)} (a planted runner ignores them).
         *
         * @param aRule
         *            the rule
         * @param aScenario
         *            the parsed written file
         * @param aRel
         *            its path relative to the suites root
         * @param aSidecars
         *            file name → content, written beside the scenario
         * @return the outcome, or null
         */
        default @Nullable EvalOutcome run(Rule aRule, RuleTestScenario aScenario, String aRel,
                Map<String, String> aSidecars)
        {
            return run(aRule, aScenario, aRel);
        }
    }

    /**
     * The corpus runner: the suites tree, or — a file with sidecars — a scratch tree holding them
     * beside the scenario, with the sidecar resolver rooted there (the corpus's own confinement).
     */
    static final Runner CORPUS = new Runner()
    {

        @Override
        public @Nullable EvalOutcome run(Rule aRule, RuleTestScenario aScenario, String aRel)
        {
            return runInCorpus(aRule, aScenario, aRel);
        }


        @Override
        public @Nullable EvalOutcome run(Rule aRule, RuleTestScenario aScenario, String aRel,
                Map<String, String> aSidecars)
        {
            if (aSidecars.isEmpty())
            {
                return run(aRule, aScenario, aRel);
            }
            var primary = aScenario.primaryTable();
            if (primary == null)
            {
                return null;
            }
            Path root = null;
            try
            {
                root = Files.createTempDirectory("route-writer-");
                Path file = root.resolve(aRel);
                Files.createDirectories(Objects.requireNonNull(file.getParent()));
                for (Map.Entry<String, String> e : aSidecars.entrySet())
                {
                    Files.writeString(file.resolveSibling(e.getKey()), e.getValue(),
                            StandardCharsets.UTF_8);
                }
                RunEnvironment env = CorpusScenarioHarness.environment();
                RunEnvironment here = new RunEnvironment(env.store(), env.dictionariesDir(),
                        SidecarResolver.rootedAt(root), env.companions());
                return ScenarioRunner.evaluate(aRule, aScenario, primary, file, here, null)
                        .outcome();
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
            finally
            {
                deleteTree(root);
            }
        }
    };

    private static void deleteTree(@Nullable Path aRoot)
    {
        if (aRoot == null)
        {
            return;
        }
        try (var walk = Files.walk(aRoot))
        {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList())
            {
                Files.deleteIfExists(p);
            }
        }
        catch (IOException e)
        {
            // a scratch tree under the temporary directory: reported, nothing to repair
            System.err.println("[route-scenario] scratch tree " + aRoot + " not removed: " + e);
        }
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
        if (aReq.buildOnly() && aReq.source() != null)
        {
            throw new Refused("source= names a TOGGLE, and a TOGGLE differs from its source in the"
                    + " target state only: --with / package= / dataset= / block= / define= are"
                    + " BUILD declarations");
        }
        boolean forceBuild = aReq.buildOnly()
                || (sub.kind() == Kind.ANY && sub.unread() && aReq.state() == State.PRESENT);
        Cover source = forceBuild ? null : source(aReq, route, other, aCensus, legit, aText, sub);
        Written w = source == null ? build(aReq, route, sub, aIn, aCensus, legit, aText)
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
        String prefix = RouteCoverageCensus.prefixOf(aSource.dataset());
        List<String> resolved = RouteCoverageCensus.resolve(aSub.members(), prefix);
        Rule rule = rule(aIn, aReq.rule(), aSource.pkg());
        Typer typer = typer(aIn, aLegit, rule, aSource.pkg(), primary, aSource.dataset(), true,
                text);
        String flipped = flip(text, aSub, resolved, aReq.state(), primary, aReq.value(), false,
                typer, null);
        Gated gated = new Gated(flipped, Set.of());
        if (aSub.kind() == Kind.ANY && aReq.state() == State.ABSENT)
        {
            gated = gate(flipped, rule, resolved, prefix, primary, aLegit, aSource.pkg(),
                    aSource.dataset(), false, typer, null);
        }
        String completed = complete(gated.text(), rule, aSub, aReq.state(), primary,
                aSource.dataset(), aSource.pkg(), aCensus, aLegit, aRoute, typer);
        String name = name(aReq, aSub, resolved, primary);
        String out = prelude(completed, aReq, name, aSource.file(), text);
        StringBuilder notes = new StringBuilder();
        notes.append(typer.note());
        return new Written(Mode.TOGGLE, name, family(aIn, aReq.rule()), out,
                worksheet(aRoute, rule, Mode.TOGGLE, aSource.file(), text, aSource.pkg(), primary,
                        gated.mates(), notes.toString()),
                aSource.file(), primary, aSource.pkg(), gated.mates(), followers(aSub));
    }

    /** The context a BUILD threads through its flips and its foreign blocks. */
    static final class Build
    {

        final Inputs in;

        final RouteCoverageCensus.Legitimacy legit;

        final Rule rule;

        final String ruleId;

        final String pkgKey;

        final String primary;

        final @Nullable Path bases;

        final List<String> blockNotes = new ArrayList<>();

        Build(Inputs aIn, RouteCoverageCensus.Legitimacy aLegit, Rule aRule, String aRuleId,
                String aPkgKey, String aPrimary, @Nullable Path aBases)
        {
            in = aIn;
            legit = aLegit;
            rule = aRule;
            ruleId = aRuleId;
            pkgKey = aPkgKey;
            primary = aPrimary;
            bases = aBases;
        }
    }

    private static Written build(Request aReq, Route aRoute, Subject aSub, Inputs aIn,
            Result aCensus, RouteCoverageCensus.Legitimacy aLegit, Function<String, String> aText)
    {
        String pkgKey;
        String placed;
        if (aReq.pkg() != null && (aReq.dataset() != null || aReq.base() != null))
        {
            pkgKey = aReq.pkg();
            placed = aReq.dataset();
        }
        else
        {
            String[] at = place(aRoute, aCensus, aReq.pkg());
            pkgKey = at[0];
            placed = aReq.dataset() != null ? aReq.dataset() : at[1];
        }
        Rule rule = rule(aIn, aReq.rule(), pkgKey);
        String pkg = RouteCoverageCensus.packageName(pkgKey);
        StringBuilder notes = new StringBuilder();
        List<String> dropped = new ArrayList<>();
        String header;
        String text;
        if (aReq.base() != null)
        {
            Base base = Base.parse(aReq.base());
            if (base.primary() == null)
            {
                throw new Refused("the base has no dataset block");
            }
            if (aReq.dataset() != null && !aReq.dataset().equalsIgnoreCase(base.primary()))
            {
                throw new Refused("dataset=" + aReq.dataset() + " but the base's dataset is "
                        + base.primary());
            }
            placed = base.primary();
            header = base.header(pkgKey, notes);
            text = base.body();
            if (base.otherVersion(pkgKey))
            {
                text = dropUndefined(text, rule, aReq.rule(), aLegit, pkgKey, dropped);
                notes.append("dropped (base of ").append(base.standard()).append(' ')
                        .append(base.version()).append(", undefined at ").append(pkgKey)
                        .append(") ").append(dropped).append('\n');
            }
            else
            {
                notes.append("base at the exact version, kept as printed\n");
            }
        }
        else
        {
            if (placed == null)
            {
                throw new Refused("no dataset to build " + aRoute.key() + " on");
            }
            header = header(aIn, aReq.rule(), family(aIn, aReq.rule()), pkgKey, aText, notes);
            String structure = RouteCoverageCensus.isAdam(pkg)
                    ? MergeEquivalenceArm.ADAM.get(placed.toUpperCase(Locale.ROOT))
                    : null;
            StringBuilder b = new StringBuilder("dataset ").append(placed);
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
        String primary = Objects.requireNonNull(placed);
        String domain = domainCode(aLegit, pkgKey, primary);
        String ds = domain != null ? domain : primary.toUpperCase(Locale.ROOT);
        String prefix = RouteCoverageCensus.prefixOf(ds);
        String structure = RouteCoverageCensus.isAdam(pkg) ? adamStructure(text, primary, ds)
                : null;
        Build ctx = new Build(aIn, aLegit, rule, aReq.rule(), pkgKey, primary, aReq.bases());
        Typer typer = typer(aIn, aLegit, rule, pkgKey, primary, ds, true, text);
        for (String extra : aReq.blocks())
        {
            text = addBlock(text, extra.toUpperCase(Locale.ROOT), ctx, typer);
        }
        List<String> resolved = RouteCoverageCensus.resolve(aSub.members(), prefix);
        List<Subject> subjects = subjects(aIn, aReq.rule(), pkgKey);
        Map<String, Declared> declared = declared(aReq, subjects, aSub, prefix);
        // every other route subject ABSENT unless mandatory or declared (completion cannot add a
        // route column, so a mandatory one is put PRESENT here, as the plan's BUILD declares);
        // a wildcard subject the gate names or the structure requires is realised at its first
        // expansion (WR-FIX (q))
        Set<String> mandatory = mandatory(aLegit, pkg, ds, structure);
        Set<String> gateNames = new TreeSet<>();
        FoldCapability.guaranteedPresent(rule, prefix)
                .forEach(n -> gateNames.add(n.toUpperCase(Locale.ROOT)));
        Set<String> templates = mandatoryTemplates(aLegit, pkg, structure);
        Map<String, String> states = new TreeMap<>();
        String t = text;
        // the defaults first, the declarations last: a later default ABSENT of a subject sharing a
        // column never undoes a declaration
        List<Subject> ordered = new ArrayList<>(subjects);
        ordered.sort(Comparator.comparingInt(o -> declared.containsKey(o.key()) ? 1 : 0));
        for (Subject o : ordered)
        {
            if (o.key().equals(aSub.key()) || o.kind() == Kind.CMP)
            {
                continue;
            }
            List<String> om = RouteCoverageCensus.resolve(o.members(), prefix);
            Declared d = declared.get(o.key());
            String why;
            if (d != null)
            {
                why = "declared";
            }
            else if (o.kind() == Kind.PAT)
            {
                boolean need = om.stream().map(m -> m.toUpperCase(Locale.ROOT))
                        .anyMatch(m -> gateNames.contains(m) || templates.contains(m));
                if (!need)
                {
                    continue; // a wildcard subject nobody asks for keeps the base's columns
                }
                d = Declared.PRESENT;
                why = "gate / structure";
            }
            else
            {
                String cur = t;
                boolean req = om.stream()
                        .anyMatch(m -> mandatory.contains(m.toUpperCase(Locale.ROOT))
                                || mandatoryForeign(aLegit, pkgKey, m, cur));
                d = req ? Declared.PRESENT : Declared.ABSENT;
                why = req ? "mandatory" : "default";
            }
            if ("declared".equals(why))
            {
                Legit l = RouteCoverageCensus.legitOf(aLegit, pkgKey, ds, structure, om,
                        o.kind() == Kind.PAT, d.state());
                if (l != Legit.LEGIT && l != Legit.UNKNOWN)
                {
                    throw new Refused("the declared co-subject " + o.subject() + "=" + d
                            + " is illegitimate on " + ds + " at " + pkgKey + " (" + l + ")");
                }
            }
            states.put(o.key(), d + " (" + why + ")");
            t = flip(t, o, om, d.state(), primary, null, d == Declared.EMPTY, typer, ctx);
        }
        if (aRoute.demand() != Demand.DEMANDED_TARGET)
        {
            Legit l = RouteCoverageCensus.legitOf(aLegit, pkgKey, ds, structure, resolved,
                    aSub.kind() == Kind.PAT, aReq.state());
            if (l != Legit.LEGIT && l != Legit.UNKNOWN)
            {
                throw new Refused("the target " + aReq.state() + " of " + aSub.subject()
                        + " is illegitimate on " + ds + " at " + pkgKey + " (" + l + ")");
            }
        }
        states.put(aSub.key(), aReq.state() + " (target)");
        t = flip(t, aSub, resolved, aReq.state(), primary, aReq.value(), false, typer, ctx);
        Gated gated = gate(t, rule, resolved, prefix, primary, aLegit, pkgKey, ds, true, typer,
                ctx);
        t = gated.text();
        String completed = complete(t, rule, aSub, aReq.state(), primary, ds, pkgKey, aCensus,
                aLegit, aRoute, typer);
        completed = CdtText.drop(completed, primary, n -> n.equals(PresenceFold.STAND_IN)) == null
                ? completed
                : Objects.requireNonNull(
                        CdtText.drop(completed, primary, n -> n.equals(PresenceFold.STAND_IN)));
        String name = name(aReq, aSub, resolved, primary);
        Map<String, String> sidecars = new TreeMap<>();
        String defineLine = "";
        if (aReq.define() != null)
        {
            String file = name.replace(".cdt", ".define.xml");
            sidecars.put(file, define(aReq.define(), completed, pkgKey, primary, notes));
            defineLine = "#define-xml " + file + "\n";
        }
        String head = "#!RuleTest\n#test " + aReq.rule() + " expect=noViolation domain=" + primary
                + "\n" + header + defineLine;
        String out = prelude(head + completed, aReq, name, null, "");
        notes.append("declared states (plan 3 (d) 1) ").append(states).append('\n');
        ctx.blockNotes.forEach(n -> notes.append("foreign block ").append(n).append('\n'));
        notes.append(typer.note());
        return new Written(Mode.BUILD, name, family(aIn, aReq.rule()), out,
                worksheet(aRoute, rule, Mode.BUILD, null, "", pkgKey, primary, gated.mates(),
                        notes.toString()),
                null, primary, pkgKey, gated.mates(), followers(aSub), declared, sidecars, dropped);
    }


    /** The deriver's declarations, by subject key; the target itself cannot be declared. */
    static Map<String, Declared> declared(Request aReq, List<Subject> aSubjects, Subject aTarget,
            String aPrefix)
    {
        Map<String, Declared> out = new TreeMap<>();
        for (With w : aReq.with())
        {
            String spec = w.subject();
            String kind = null;
            int colon = spec.indexOf(':');
            if (colon > 0 && java.util.Arrays.stream(Kind.values())
                    .anyMatch(k -> k.name().equals(spec.substring(0, colon))))
            {
                kind = spec.substring(0, colon);
            }
            String name = kind == null ? spec : spec.substring(colon + 1);
            String k = kind;
            List<Subject> hits = aSubjects.stream()
                    .filter(x -> k == null || x.kind().name().equals(k))
                    .filter(x -> x.subject().equalsIgnoreCase(name)
                            || RouteCoverageCensus.resolve(x.members(), aPrefix).stream()
                                    .anyMatch(m -> m.equalsIgnoreCase(name)))
                    .toList();
            if (hits.isEmpty())
            {
                throw new Refused("--with " + spec + ": no route subject of " + aReq.rule()
                        + " is spelled so");
            }
            if (hits.size() > 1)
            {
                throw new Refused("--with " + spec + " names " + hits.size()
                        + " subjects: write <KIND>:" + name);
            }
            if (hits.getFirst().key().equals(aTarget.key()))
            {
                throw new Refused("--with " + spec + " names the target itself");
            }
            out.put(hits.getFirst().key(), w.state());
        }
        return out;
    }


    /**
     * Whether a qualified member is mandatory in its own dataset and that dataset's block is in the
     * text (a foreign block a BUILD carries is completed like the primary).
     */
    private static boolean mandatoryForeign(RouteCoverageCensus.Legitimacy aLegit, String aPkgKey,
            String aMember, String aText)
    {
        ScopeVariableEntry e = ScopeVariableEntry.parse(aMember);
        if (!e.isQualified() || e.qualifier() == null
                || CdtText.block(CdtText.lines(aText), e.qualifier()) == null)
        {
            return false;
        }
        String pkg = RouteCoverageCensus.packageName(aPkgKey);
        return mandatory(aLegit, pkg, e.qualifier().toUpperCase(Locale.ROOT), null)
                .contains(e.variable().toUpperCase(Locale.ROOT));
    }


    /** The ADaM structure's Required wildcard templates ({@code TRTxxP}), upper case. */
    private static Set<String> mandatoryTemplates(RouteCoverageCensus.Legitimacy aLegit,
            String aPkg, @Nullable String aStructure)
    {
        Set<String> out = new TreeSet<>();
        if (RouteCoverageCensus.isAdam(aPkg) && aStructure != null)
        {
            Set<String> req = aLegit.adamRequired(aPkg, aStructure);
            if (req != null)
            {
                req.stream().filter(RouteCoverageCensus::isWildcardName)
                        .forEach(n -> out.add(n.toUpperCase(Locale.ROOT)));
            }
        }
        return out;
    }

    // ---- domain codes, cell types, headers ------------------------------------------------------


    /**
     * The {@code DOMAIN} cell of a dataset (WR-FIX (a)), found as the census finds its table
     * ({@code Legitimacy.cores}: the name, else — a split — its two-letter domain): the code
     * itself, an associated-persons code as written ({@code APMH}), {@code LBCH} → {@code LB}; null
     * for a data set the SDTM Model names (SUPP, SQ, RELREC, POOLDEF …: no {@code DOMAIN}) and for
     * ADaM.
     *
     * @param aLegit
     *            the legitimacy cache (its store)
     * @param aPkgKey
     *            the package key
     * @param aDataset
     *            the dataset
     * @return the domain code, or null
     */
    static @Nullable String domainCode(RouteCoverageCensus.Legitimacy aLegit, String aPkgKey,
            String aDataset)
    {
        String pkg = RouteCoverageCensus.packageName(aPkgKey);
        String ds = aDataset.toUpperCase(Locale.ROOT);
        if (RouteCoverageCensus.isAdam(pkg) || DomainOfHead.namedByTheModel(ds))
        {
            return null;
        }
        if (ds.length() >= 4 && ds.startsWith("AP"))
        {
            return ds;
        }
        var lib = aLegit.store().library(pkg);
        if (lib.known() && lib.defines(ds))
        {
            return ds;
        }
        return ds.length() > 2 ? ds.substring(0, 2) : ds;
    }


    /**
     * The {@code RDOMAIN} cell of a block (WR-FIX (l)): a {@code SUPP--} / {@code SQ--} block's
     * parent ({@code SUPPLB} → {@code LB}, {@code SQAPMH} → {@code APMH}) — the engine keys the
     * supplemental family and the SUPPQUAL label on it; a relationship or comment block beside a
     * primary relates the primary's domain; one that IS the primary the first other block's, else
     * {@code DM}.
     */
    static String rdomainCode(RouteCoverageCensus.Legitimacy aLegit, String aPkgKey, String aBlock,
            @Nullable String aPrimaryDomain, @Nullable String aOtherDomain)
    {
        String ds = aBlock.toUpperCase(Locale.ROOT);
        String rest = ds.startsWith("SUPP") ? ds.substring(4)
                : ds.startsWith("SQ") ? ds.substring(2) : null;
        if (rest != null && !rest.isEmpty())
        {
            return Objects.requireNonNullElse(domainCode(aLegit, aPkgKey, rest), rest);
        }
        if (aPrimaryDomain != null)
        {
            return aPrimaryDomain;
        }
        return aOtherDomain != null ? aOtherDomain : "DM";
    }

    /**
     * How a written cell is typed (WR-FIX (f)): by the store's data type at the target version, the
     * rule's numeric reads ({@code :N} entries, numeric comparisons) and the ADaM naming
     * conventions where the store serves no type (BDS); {@code DOMAIN} / {@code RDOMAIN} carry the
     * domain codes (WR-FIX (a), (l)).
     */
    static final class Typer
    {

        private final Set<String> numeric;

        private final Function<String, @Nullable String> storeType;

        private final boolean adam;

        private final @Nullable String domain;

        private final @Nullable String rdomain;

        private final Set<String> typed = new TreeSet<>();

        Typer(Set<String> aNumeric, Function<String, @Nullable String> aStoreType, boolean aAdam,
                @Nullable String aDomain, @Nullable String aRdomain)
        {
            numeric = aNumeric;
            storeType = aStoreType;
            adam = aAdam;
            domain = aDomain;
            rdomain = aRdomain;
        }


        boolean num(String aName)
        {
            String n = aName.toUpperCase(Locale.ROOT);
            if (numeric.contains(n))
            {
                return true;
            }
            String t = storeType.apply(n);
            if (t != null)
            {
                return NUMERIC_TYPES.contains(t.toLowerCase(Locale.ROOT));
            }
            return adam && adamNumeric(n);
        }


        String colLine(String aName)
        {
            return "col " + aName + " type=" + (num(aName) ? "Num" : "Char");
        }


        String cell(String aName)
        {
            String n = aName.toUpperCase(Locale.ROOT);
            typed.add(n);
            if (n.equals("DOMAIN") && domain != null)
            {
                return domain;
            }
            if (n.equals("RDOMAIN") && rdomain != null)
            {
                return rdomain;
            }
            if (num(n))
            {
                return "1";
            }
            if (n.endsWith("DTC"))
            {
                return ISO_DATE;
            }
            return n.endsWith("FL") ? "Y" : VALUE;
        }


        @Nullable
        String storeTypeOf(String aName)
        {
            return storeType.apply(aName.toUpperCase(Locale.ROOT));
        }


        String blank(String aName)
        {
            return num(aName) ? "." : "";
        }


        String note()
        {
            return "cells typed (Num 1, ISO date " + ISO_DATE + ", flag Y, else " + VALUE
                    + "; DOMAIN " + domain + ", RDOMAIN " + rdomain + ")"
                    + (typed.isEmpty() ? "" : " on " + typed) + "\n";
        }
    }

    /** The store's numeric data types. */
    static final Set<String> NUMERIC_TYPES = Set.of("num", "integer", "float", "double");

    /** The ISO 8601 date an added date cell carries. */
    static final String ISO_DATE = "2020-01-01";

    /** ADaMIG naming: numeric dates, times, days, codes ({@code *N}) and the analysis values. */
    static boolean adamNumeric(String aName)
    {
        return Set.of("AVAL", "BASE", "CHG", "PCHG", "AGE", "R2BASE", "R2A1LO", "R2A1HI").contains(
                aName) || aName.endsWith("DT") || aName.endsWith("DTM") || aName.endsWith("TM")
                || aName.endsWith("DY") || (aName.endsWith("N") && !aName.endsWith("ACN"));
    }


    /** A block's typer: its domain codes, the store's types at the package, the rule's reads. */
    static Typer typer(Inputs aIn, RouteCoverageCensus.Legitimacy aLegit, Rule aRule,
            String aPkgKey, String aBlock, String aDomainHint, boolean aPrimary, String aText)
    {
        String pkg = RouteCoverageCensus.packageName(aPkgKey);
        String domain = domainCode(aLegit, aPkgKey, aBlock);
        if (domain == null && !RouteCoverageCensus.isAdam(pkg)
                && !DomainOfHead.namedByTheModel(aBlock))
        {
            domain = aDomainHint;
        }
        String other = null;
        for (CdtText.Block b : CdtText.blocks(CdtText.lines(aText)))
        {
            if (!b.name().equalsIgnoreCase(aBlock) && other == null)
            {
                other = domainCode(aLegit, aPkgKey, b.name());
            }
        }
        String rdomain = aPrimary ? rdomainCode(aLegit, aPkgKey, aBlock, null, other) : null;
        String table = domain != null ? domain : aBlock.toUpperCase(Locale.ROOT);
        String block = aBlock.toUpperCase(Locale.ROOT);
        Set<String> numeric = RouteSensitivity.numericNames(aRule,
                RouteCoverageCensus.prefixOf(table));
        Function<String, @Nullable String> types = v ->
        {
            String t = aIn.store().dataType(pkg, block, v);
            if (t == null && !table.equals(block))
            {
                t = aIn.store().dataType(pkg, table, v);
            }
            if (t == null && (block.startsWith("SUPP") || block.startsWith("SQ")))
            {
                t = aIn.store().dataType(pkg, "SUPPQUAL", v);
            }
            return t;
        };
        return new Typer(numeric, types, RouteCoverageCensus.isAdam(pkg), domain, rdomain);
    }


    /**
     * {@code sendig-dart-1-1} → {@code [sendig-dart, 1-1]} (WR-FIX (n): never at the first hyphen).
     */
    static String[] standardVersion(String aPkgKey)
    {
        Matcher m = Pattern.compile("^(.*?)-(\\d.*)$").matcher(aPkgKey);
        return m.matches() ? new String[]
        {
                m.group(1), m.group(2)
        } : new String[]
        {
                aPkgKey, ""
        };
    }


    /**
     * The package key a library line names: {@code standard=sendig version=dart-1-1} (the
     * {@code #library-ref} spelling) and {@code standard=sendig-dart version=1-1} (the
     * {@code #library} one) are both {@code sendig-dart-1-1}.
     */
    static String packageKeyOf(@Nullable String aStandard, @Nullable String aVersion)
    {
        String std = String.valueOf(aStandard).toLowerCase(Locale.ROOT);
        String ver = String.valueOf(aVersion).toLowerCase(Locale.ROOT);
        if (std.equals("sendig") && ver.startsWith("dart-"))
        {
            return "sendig-dart-" + ver.substring("dart-".length());
        }
        return std + "-" + ver;
    }


    /**
     * A package's {@code standard=} / {@code version=} tokens as a library directive spells them
     * (WR-FIX (n), measured on the corpus: 1 674 {@code #library-ref standard=sendig
     * version=dart-…} and 364 {@code #library standard=sendig-dart version=…} lines, none other):
     * {@code #library-ref} folds a SENDIG companion into the version, {@code #library} names it in
     * the standard; never the first-hyphen split ({@code #library standard=sendig
     * version=dart-1-1}).
     */
    static String libraryLine(String aPkgKey, boolean aRef)
    {
        String[] sv = standardVersion(aPkgKey);
        String std = sv[0];
        String ver = sv[1];
        if (aRef && std.startsWith("sendig-"))
        {
            ver = std.substring("sendig-".length()) + "-" + ver;
            std = "sendig";
        }
        return (aRef ? "#library-ref" : "#library") + " standard=" + std + " version=" + ver;
    }


    /** The {@code standard=} and {@code version=} tokens of a library line. */
    private static String[] libraryTokens(String aLine)
    {
        String std = null;
        String ver = null;
        for (String f : aLine.trim().split("\\s+", -1))
        {
            if (f.startsWith("standard="))
            {
                std = f.substring("standard=".length());
            }
            else if (f.startsWith("version="))
            {
                ver = f.substring("version=".length());
            }
        }
        return new String[]
        {
                std, ver
        };
    }


    /**
     * The library header of a BUILD without a base (WR-FIX (e), (i)): the form the rule's own
     * executing sources at the package use (their line, as written), else the family's majority
     * form ({@code #library-ref} on a tie: the store library bound, as the IG-example sources).
     */
    static String header(Inputs aIn, String aRule, String aFamily, String aPkgKey,
            Function<String, String> aText, StringBuilder aNotes)
    {
        List<String> ref = new ArrayList<>();
        List<String> lib = new ArrayList<>();
        List<ScenarioIn> own = aIn.scenarios().stream()
                .filter(x -> x.family().equals(aFamily) && aRule.equals(x.scenario().getCoreId())
                        && x.scenario().getExpect() != RuleTestScenario.Verdict.SKIPPED)
                .sorted(Comparator.comparing(ScenarioIn::file)).toList();
        for (ScenarioIn x : own)
        {
            String text;
            try
            {
                text = aText.apply(x.file());
            }
            catch (RuntimeException e)
            {
                continue;
            }
            if (text == null)
            {
                continue;
            }
            for (String l : CdtText.lines(text))
            {
                String[] tok = libraryTokens(l);
                if ((l.startsWith("#library-ref ") || l.startsWith("#library "))
                        && packageKeyOf(tok[0], tok[1]).equals(aPkgKey))
                {
                    (l.startsWith("#library-ref ") ? ref : lib).add(l.strip());
                    break;
                }
            }
        }
        if (!ref.isEmpty() || !lib.isEmpty())
        {
            boolean useRef = ref.size() >= lib.size();
            String line = useRef ? ref.getFirst() : lib.getFirst();
            aNotes.append("header from the rule's executing sources (").append(ref.size())
                    .append(" #library-ref / ").append(lib.size()).append(" #library): ")
                    .append(line).append('\n');
            return line + "\n";
        }
        long refs = aIn.scenarios().stream().filter(x -> x.family().equals(aFamily))
                .filter(x -> x.scenario().getLibraryRef() != null).count();
        long libs = aIn.scenarios().stream().filter(x -> x.family().equals(aFamily))
                .filter(x -> x.scenario().getLibrary() != null).count();
        String line = libraryLine(aPkgKey, refs >= libs);
        aNotes.append("header in the ").append(aFamily).append(" family's form (").append(refs)
                .append(" #library-ref / ").append(libs).append(" #library): ").append(line)
                .append('\n');
        return line + "\n";
    }

    /**
     * An IG-example base: its header lines (comments, {@code #library-ref}, {@code #runLevel}), its
     * blocks, the standard and version its library line names.
     *
     * @param lines
     *            the header lines before the first block
     * @param body
     *            the blocks
     * @param standard
     *            the library line's {@code standard=}, or null
     * @param version
     *            its {@code version=}, or null
     * @param primary
     *            the first block's dataset, or null
     */
    record Base(List<String> lines, String body, @Nullable String standard,
            @Nullable String version, @Nullable String primary)
    {

        static Base parse(String aText)
        {
            List<String> all = CdtText.lines(aText);
            int first = 0;
            while (first < all.size() && !all.get(first).trim().startsWith("dataset "))
            {
                first++;
            }
            List<String> head = new ArrayList<>(all.subList(0, first));
            String body = String.join("\n", all.subList(first, all.size()));
            String std = null;
            String ver = null;
            for (String l : head)
            {
                if (l.startsWith("#library-ref ") || l.startsWith("#library "))
                {
                    for (String f : l.trim().split("\\s+", -1))
                    {
                        if (f.startsWith("standard="))
                        {
                            std = f.substring("standard=".length());
                        }
                        else if (f.startsWith("version="))
                        {
                            ver = f.substring("version=".length());
                        }
                    }
                }
            }
            List<CdtText.Block> blocks = CdtText.blocks(CdtText.lines(body));
            return new Base(head, body, std, ver,
                    blocks.isEmpty() ? null : blocks.getFirst().name());
        }


        /** Whether the base is of another standard or version than the package. */
        boolean otherVersion(String aPkgKey)
        {
            // a base without a library line is taken at the target version (nothing dropped)
            return standard != null && version != null
                    && !packageKeyOf(standard, version).equals(aPkgKey);
        }


        /**
         * The base's header kept (WR-FIX (i)): its comment and run-level lines, its
         * {@code #library-ref} with the target's standard and version (a {@code product=} of
         * another version dropped), no second library line; a base without one gets the
         * {@code #library-ref} of the target.
         */
        String header(String aPkgKey, StringBuilder aNotes)
        {
            String[] target = libraryTokens(libraryLine(aPkgKey, true));
            boolean other = otherVersion(aPkgKey);
            StringBuilder out = new StringBuilder();
            boolean lib = false;
            for (String l : lines)
            {
                if (l.startsWith("#!RuleTest") || l.startsWith("#test "))
                {
                    continue;
                }
                if (l.startsWith("#library-ref ") || l.startsWith("#library "))
                {
                    if (lib)
                    {
                        continue;
                    }
                    lib = true;
                    List<String> f = new ArrayList<>();
                    f.add("#library-ref");
                    f.add("standard=" + target[0]);
                    f.add("version=" + target[1]);
                    for (String x : l.trim().split("\\s+", -1))
                    {
                        if (x.startsWith("standard=") || x.startsWith("version=")
                                || x.startsWith("#library") || (other && x.startsWith("product=")))
                        {
                            continue;
                        }
                        f.add(x);
                    }
                    out.append(String.join(" ", f)).append('\n');
                    continue;
                }
                if (!l.isBlank())
                {
                    out.append(l).append('\n');
                }
            }
            if (!lib)
            {
                out.append(libraryLine(aPkgKey, true)).append('\n');
            }
            aNotes.append("header from the base (").append(standard).append(' ').append(version)
                    .append(other ? ", re-set to " + aPkgKey : "").append(")\n");
            return out.toString();
        }
    }

    /**
     * A base of another version (WR-FIX (c)): every non-route column of every block the target
     * version does not define for its dataset (the census's legitimacy: the store's cores plus the
     * SDTMIG section 2.5 / SENDIG model rule) is dropped and listed.
     */
    private static String dropUndefined(String aText, Rule aRule, String aRuleId,
            RouteCoverageCensus.Legitimacy aLegit, String aPkgKey, List<String> aDropped)
    {
        String text = aText;
        List<String> lines = CdtText.lines(text);
        for (CdtText.Block b : CdtText.blocks(lines))
        {
            String block = b.name().toUpperCase(Locale.ROOT);
            String domain = domainCode(aLegit, aPkgKey, block);
            String ds = domain != null ? domain : block;
            Set<String> routes = routeColumns(aRule, aRuleId, RouteCoverageCensus.prefixOf(ds));
            Set<String> foreignRoutes = qualifiedRouteColumns(aRule, aRuleId, block);
            String structure = RouteCoverageCensus.isAdam(RouteCoverageCensus.packageName(aPkgKey))
                    ? adamStructure(text, b.name(), block)
                    : null;
            for (String c : CdtText.columns(lines, b))
            {
                String u = c.toUpperCase(Locale.ROOT);
                if (routes.contains(u) || foreignRoutes.contains(u)
                        || u.equals(PresenceFold.STAND_IN))
                {
                    continue;
                }
                Legit l = aLegit.legit(aPkgKey, ds, structure, List.of(u), false, State.PRESENT);
                if (l == Legit.UNDEFINED)
                {
                    String next = CdtText.drop(text, b.name(), n -> n.equalsIgnoreCase(c));
                    if (next != null)
                    {
                        text = next;
                        aDropped.add(block + "." + u);
                    }
                }
            }
            lines = CdtText.lines(text);
        }
        return text;
    }


    /** The rule's qualified route columns on a dataset ({@code DS.X} → {@code X}), upper case. */
    static Set<String> qualifiedRouteColumns(Rule aRule, String aRuleId, String aDataset)
    {
        Set<String> out = new TreeSet<>();
        for (Subject s : RouteCoverageCensus.subjects(aRuleId, aRule).values())
        {
            for (String m : RouteCoverageCensus.resolve(s.members(), ""))
            {
                ScopeVariableEntry e = ScopeVariableEntry.parse(m);
                if (e.isQualified() && aDataset.equalsIgnoreCase(e.qualifier()))
                {
                    out.add(e.variable().toUpperCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    // ---- foreign blocks -------------------------------------------------------------------------


    /**
     * Adds a foreign block (WR-FIX (g)): the dataset's IG-example base at the package's exact
     * version where the base directory has one, else completed (its mandatory columns minus the
     * rule's route columns there); one row per distinct join-key tuple of the primary, the keys
     * ({@code STUDYID}, {@code USUBJID} and the rule's {@code Match_Datasets} keys for it) carrying
     * the primary's values, so the join meets the primary's subjects.
     */
    static String addBlock(String aText, String aDataset, Build aCtx, Typer aPrimaryTyper)
    {
        List<String> lines = CdtText.lines(aText);
        if (CdtText.block(lines, aDataset) != null)
        {
            return aText;
        }
        // the join keys both datasets define: the primary gets its own first (a store-list BUILD
        // holds only its seed column before completion, so the block would be keyed to nothing)
        List<String> candidates = new ArrayList<>(List.of("STUDYID", "USUBJID"));
        List<MatchDataset> match = aCtx.rule.getMatchDatasets();
        if (match != null)
        {
            for (MatchDataset m : match)
            {
                if (m != null && aDataset.equalsIgnoreCase(m.getName()) && m.getKeys() != null)
                {
                    for (String k : m.getKeys())
                    {
                        String u = k.trim().toUpperCase(Locale.ROOT);
                        if (u.matches("[A-Z][A-Z0-9_]*") && !candidates.contains(u))
                        {
                            candidates.add(u);
                        }
                    }
                }
            }
        }
        String foreignDomain = domainCode(aCtx.legit, aCtx.pkgKey, aDataset);
        String primaryDomain0 = domainCode(aCtx.legit, aCtx.pkgKey, aCtx.primary);
        String text0 = aText;
        Set<String> keys = new java.util.LinkedHashSet<>();
        Set<String> routes = routeColumns(aCtx.rule, aCtx.ruleId, RouteCoverageCensus.prefixOf(
                primaryDomain0 != null ? primaryDomain0 : aCtx.primary.toUpperCase(Locale.ROOT)));
        CdtText.Block p0 = CdtText.block(lines, aCtx.primary);
        if (p0 == null)
        {
            throw new Refused(
                    "no primary block " + aCtx.primary + " to key the " + aDataset + " block to");
        }
        List<String> have0 = CdtText.columns(lines, p0).stream()
                .map(c -> c.toUpperCase(Locale.ROOT)).toList();
        for (String k : candidates)
        {
            // a key that is a route column the file lacks is added only where the dataset requires
            // it (the BUILD puts a mandatory route column PRESENT anyway), never otherwise
            if (routes.contains(k) && !have0.contains(k) && !mandatory(aCtx.legit,
                    RouteCoverageCensus.packageName(aCtx.pkgKey),
                    primaryDomain0 != null ? primaryDomain0 : aCtx.primary.toUpperCase(Locale.ROOT),
                    null).contains(k))
            {
                continue;
            }
            if (aCtx.legit.legit(aCtx.pkgKey, foreignDomain != null ? foreignDomain : aDataset,
                    null, List.of(k), false, State.PRESENT) == Legit.UNDEFINED
                    || aCtx.legit.legit(aCtx.pkgKey,
                            primaryDomain0 != null ? primaryDomain0 : aCtx.primary, null,
                            List.of(k), false, State.PRESENT) == Legit.UNDEFINED)
            {
                continue;
            }
            String next = CdtText.add(text0, aCtx.primary, aPrimaryTyper.colLine(k),
                    aPrimaryTyper.cell(k));
            text0 = next == null ? text0 : next;
            keys.add(k);
        }
        if (keys.isEmpty())
        {
            throw new Refused("no join key (STUDYID, USUBJID, the rule's Match_Datasets keys) is"
                    + " defined for both " + aCtx.primary + " and " + aDataset + " at "
                    + aCtx.pkgKey + ": the " + aDataset + " block cannot meet the primary");
        }
        lines = CdtText.lines(text0);
        CdtText.Block p = CdtText.block(lines, aCtx.primary);
        if (p == null)
        {
            throw new Refused(
                    "no primary block " + aCtx.primary + " to key the " + aDataset + " block to");
        }
        List<String> pcols = CdtText.columns(lines, p).stream().map(c -> c.toUpperCase(Locale.ROOT))
                .toList();
        List<List<String>> tuples = new ArrayList<>();
        for (int r : p.rows())
        {
            List<String> cells = CdtText.cells(lines.get(r));
            List<String> tuple = new ArrayList<>();
            for (String k : keys)
            {
                int i = pcols.indexOf(k);
                tuple.add(i < cells.size() ? cells.get(i) : "");
            }
            if (!tuples.contains(tuple))
            {
                tuples.add(tuple);
            }
        }
        if (tuples.isEmpty())
        {
            tuples.add(keys.stream().map(k -> VALUE).toList());
        }
        String pkg = RouteCoverageCensus.packageName(aCtx.pkgKey);
        Typer typer = typer(aCtx.in, aCtx.legit, aCtx.rule, aCtx.pkgKey, aDataset,
                Objects.requireNonNullElse(domainCode(aCtx.legit, aCtx.pkgKey, aDataset), aDataset),
                false, text0);
        String primaryDomain = domainCode(aCtx.legit, aCtx.pkgKey, aCtx.primary);
        Typer foreign = new Typer(Set.of(), typer::storeTypeOf, RouteCoverageCensus.isAdam(pkg),
                domainCode(aCtx.legit, aCtx.pkgKey, aDataset),
                rdomainCode(aCtx.legit, aCtx.pkgKey, aDataset, primaryDomain, null));
        Path basePath = baseFile(aCtx.bases, aDataset, aCtx.pkgKey);
        List<String> cols = new ArrayList<>();
        List<List<String>> rows = new ArrayList<>();
        String how;
        if (basePath != null)
        {
            String bt;
            try
            {
                bt = Files.readString(basePath, StandardCharsets.UTF_8);
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
            List<String> bl = CdtText.lines(Base.parse(bt).body());
            CdtText.Block b = Objects.requireNonNull(CdtText.block(bl, aDataset));
            b.cols().forEach(i -> cols.add(bl.get(i).trim()));
            List<String> names = CdtText.columns(bl, b).stream()
                    .map(c -> c.toUpperCase(Locale.ROOT)).toList();
            for (String k : keys)
            {
                if (!names.contains(k))
                {
                    cols.add(foreign.colLine(k));
                }
            }
            List<String> all = new ArrayList<>(names);
            keys.stream().filter(k -> !names.contains(k)).forEach(all::add);
            for (int n = 0; n < tuples.size(); n++)
            {
                List<String> src = b.rows().isEmpty() ? List.of()
                        : CdtText.cells(bl.get(b.rows().get(n % b.rows().size())));
                List<String> row = new ArrayList<>();
                for (int i = 0; i < all.size(); i++)
                {
                    int k = new ArrayList<>(keys).indexOf(all.get(i));
                    row.add(k >= 0 ? tuples.get(n).get(k)
                            : i < src.size() ? src.get(i) : foreign.cell(all.get(i)));
                }
                rows.add(row);
            }
            how = "from base " + basePath.getFileName();
        }
        else
        {
            Set<String> foreignRoutes = qualifiedRouteColumns(aCtx.rule, aCtx.ruleId, aDataset);
            List<String> all = new ArrayList<>(keys);
            for (String m : mandatory(aCtx.legit, pkg, aDataset, null))
            {
                if (!all.contains(m) && !foreignRoutes.contains(m))
                {
                    all.add(m);
                }
            }
            all.forEach(c -> cols.add(foreign.colLine(c)));
            for (List<String> tuple : tuples)
            {
                List<String> row = new ArrayList<>(tuple);
                for (int i = keys.size(); i < all.size(); i++)
                {
                    row.add(foreign.cell(all.get(i)));
                }
                rows.add(row);
            }
            how = "completed from the store";
        }
        StringBuilder b = new StringBuilder(text0.endsWith("\n") ? text0 : text0 + "\n");
        b.append("\ndataset ").append(aDataset).append('\n');
        cols.forEach(c -> b.append(c).append('\n'));
        b.append("---\n");
        rows.forEach(r -> b.append(String.join(" | ", r)).append('\n'));
        b.append("---\n");
        aCtx.blockNotes.add(aDataset + " " + how + ", keys " + keys + " = the primary's ("
                + tuples.size() + " rows)");
        return b.toString();
    }


    /** The IG-example base of a dataset at the package's exact version, or null. */
    static @Nullable Path baseFile(@Nullable Path aBases, String aDataset, String aPkgKey)
    {
        if (aBases == null || !Files.isDirectory(aBases))
        {
            return null;
        }
        String[] sv = standardVersion(aPkgKey);
        String suffix = switch (sv[0])
        {
        case "sendig" -> "-SENDIG";
        case "sendig-dart" -> "-SENDIG-DART";
        default -> "";
        };
        String stem = aDataset.toUpperCase(Locale.ROOT) + suffix + "-" + sv[1].replace('-', '.');
        List<Path> hits = new ArrayList<>();
        try (var list = Files.list(aBases))
        {
            list.filter(f -> f.getFileName().toString().equals(stem + ".body")
                    || (f.getFileName().toString().startsWith(stem + "-ex")
                            && f.getFileName().toString().endsWith(".body")))
                    .sorted().forEach(hits::add);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
        for (Path h : hits)
        {
            try
            {
                Base b = Base.parse(Files.readString(h, StandardCharsets.UTF_8));
                if (!b.otherVersion(aPkgKey)
                        && CdtText.block(CdtText.lines(b.body()), aDataset) != null)
                {
                    return h;
                }
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
        }
        return null;
    }

    // ---- Define-XML -----------------------------------------------------------------------------


    /**
     * The Define-XML sidecar of a BUILD (WR-FIX (h)): a chosen fixture, proved to declare the
     * target standard and version (a fixture of another version is never grafted on), or a
     * generated Define-XML 2.1 of the written blocks declaring the target, with the key sequence
     * given ({@code generate:<KEY>,…}; default {@code STUDYID}, {@code USUBJID}).
     */
    static String define(String aSpec, String aText, String aPkgKey, String aPrimary,
            StringBuilder aNotes)
    {
        String[] sv = standardVersion(aPkgKey);
        String name = defineStandard(sv[0]);
        String version = sv[1].replaceFirst("^dart-", "").replace('-', '.');
        if (!aSpec.startsWith("generate"))
        {
            String xml;
            try
            {
                xml = Files.readString(Path.of(aSpec), StandardCharsets.UTF_8);
            }
            catch (IOException e)
            {
                throw new Refused("the Define-XML fixture " + aSpec + " cannot be read", e);
            }
            List<String> declared = new ArrayList<>();
            Matcher mdv = Pattern
                    .compile("StandardName=\"([^\"]*)\"[^>]*StandardVersion=\"([^\"]*)\"")
                    .matcher(xml);
            while (mdv.find())
            {
                declared.add(mdv.group(1) + " " + mdv.group(2));
            }
            Matcher std = Pattern.compile("<def:Standard\\b[^>]*>").matcher(xml);
            while (std.find())
            {
                Matcher n = Pattern.compile("\\bName=\"([^\"]*)\"").matcher(std.group());
                Matcher v = Pattern.compile("\\bVersion=\"([^\"]*)\"").matcher(std.group());
                if (n.find() && v.find())
                {
                    declared.add(n.group(1) + " " + v.group(1));
                }
            }
            String want = name + " " + version;
            if (declared.stream().noneMatch(d -> d.equalsIgnoreCase(want)))
            {
                throw new Refused("the Define-XML fixture " + aSpec + " declares " + declared
                        + ", not the target " + want + ": a fixture of another version is never"
                        + " grafted on");
            }
            aNotes.append("define-xml fixture ").append(aSpec).append(" (declares ").append(want)
                    .append(")\n");
            return xml;
        }
        List<String> keys = aSpec.startsWith("generate:") ? List
                .of(aSpec.substring("generate:".length()).toUpperCase(Locale.ROOT).split(",", -1))
                : List.of("STUDYID", "USUBJID");
        StringBuilder x = new StringBuilder();
        x.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        x.append("<ODM xmlns=\"http://www.cdisc.org/ns/odm/v1.3\""
                + " xmlns:def=\"http://www.cdisc.org/ns/def/v2.1\" ODMVersion=\"1.3.2\""
                + " FileType=\"Snapshot\" FileOID=\"DEF.ROUTE\""
                + " CreationDateTime=\"2026-11-29T00:00:00\">\n");
        x.append("  <Study OID=\"S1\">\n");
        x.append("    <MetaDataVersion OID=\"MDV.1\" Name=\"route writer\" DefineVersion=\"2.1.0\"")
                .append(" StandardName=\"").append(name).append("\" StandardVersion=\"")
                .append(version).append("\">\n");
        List<String> lines = CdtText.lines(aText);
        List<String> items = new ArrayList<>();
        for (CdtText.Block b : CdtText.blocks(lines))
        {
            String ds = b.name().toUpperCase(Locale.ROOT);
            x.append("      <ItemGroupDef OID=\"IG.").append(ds).append("\" Name=\"").append(ds)
                    .append("\" Domain=\"")
                    .append(ds.length() > 2 && !ds.startsWith("AP")
                            && !DomainOfHead.namedByTheModel(ds) ? ds.substring(0, 2) : ds)
                    .append("\" Repeating=\"Yes\" Purpose=\"Tabulation\" SASDatasetName=\"")
                    .append(ds).append("\">\n");
            int order = 1;
            List<String> cols = CdtText.columns(lines, b);
            for (int i = 0; i < cols.size(); i++)
            {
                String c = cols.get(i).toUpperCase(Locale.ROOT);
                int seq = ds.equalsIgnoreCase(aPrimary) ? keys.indexOf(c) : -1;
                x.append("        <ItemRef ItemOID=\"IT.").append(ds).append('.').append(c)
                        .append("\" OrderNumber=\"").append(order++).append("\" Mandatory=\"No\"")
                        .append(seq >= 0 ? " KeySequence=\"" + (seq + 1) + "\"" : "")
                        .append("/>\n");
                boolean num = lines.get(b.cols().get(i)).contains("type=Num");
                items.add("      <ItemDef OID=\"IT." + ds + "." + c + "\" Name=\"" + c
                        + "\" DataType=\"" + (num ? "float" : "text") + "\" Length=\"200\">"
                        + "<Description><TranslatedText xml:lang=\"en\">" + c
                        + "</TranslatedText></Description><def:Origin Type=\"Collected\"/>"
                        + "</ItemDef>\n");
            }
            x.append("      </ItemGroupDef>\n");
        }
        items.forEach(x::append);
        x.append("    </MetaDataVersion>\n  </Study>\n</ODM>\n");
        aNotes.append("define-xml generated (").append(name).append(' ').append(version)
                .append(", keys of ").append(aPrimary).append(' ').append(keys).append(")\n");
        return x.toString();
    }


    /** The Define-XML standard name of a package's standard token. */
    static String defineStandard(String aStandard)
    {
        return switch (aStandard.toLowerCase(Locale.ROOT))
        {
        case "sdtmig" -> "SDTMIG";
        case "sendig" -> "SENDIG";
        case "sendig-dart" -> "SENDIG-DART";
        case "adamig" -> "ADaMIG";
        case "cdashig" -> "CDASHIG";
        default -> aStandard.toUpperCase(Locale.ROOT);
        };
    }


    /** The BUILD's (package, dataset): a legitimate pair the demand saw, else a firing one. */
    static String[] place(Route aRoute, Result aCensus)
    {
        return place(aRoute, aCensus, null);
    }


    /**
     * {@link #place(Route, Result)} restricted to one package (WR-FIX (s): {@code package=}); a
     * package the demand saw no pair at is refused — name the dataset too.
     */
    static String[] place(Route aRoute, Result aCensus, @Nullable String aPkg)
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
                    if (f.length == 2 && !f[1].startsWith("(") && aPkg == null)
                    {
                        return f;
                    }
                    if (aPkg != null)
                    {
                        for (String any : part.substring(legit.length() + 1).split(",", -1))
                        {
                            String pr = any.indexOf('>') > 0 ? any.substring(0, any.indexOf('>'))
                                    : any;
                            String[] g = pr.split("\\|", 2);
                            if (g.length == 2 && g[0].equals(aPkg) && !g[1].startsWith("("))
                            {
                                return g;
                            }
                        }
                    }
                }
            }
        }
        throw new Refused("no (package, dataset) to build " + aRoute.key() + " on"
                + (aPkg == null ? "" : " at " + aPkg + " (name dataset= too)") + ": " + where);
    }


    private static List<Subject> subjects(Inputs aIn, String aRule, String aPkgKey)
    {
        return new ArrayList<>(
                RouteCoverageCensus.subjects(aRule, rule(aIn, aRule, aPkgKey)).values());
    }


    /**
     * The gate completion (RV-RCW2 M4): with {@code aAllNames}, every non-qualified name the gate
     * guarantees ({@code Requirements.Variables.All}) the primary block lacks is added — such a
     * name is never a route subject; a wildcard name at its first expansion ({@code AyIND} →
     * {@code A1IND}, WR-FIX (q)); then one member of every {@code Any} group the block leaves
     * without a present member, never the target's own (a member the dataset's store table defines
     * first, then one the model rule allows, then one the store cannot judge). Only a name defined
     * at the target version is added (WR-FIX (p)): an undefined {@code All} name, or a group no
     * member of which is defined, is a refusal. The members put present are returned as mates.
     */
    static Gated gate(String aText, Rule aRule, List<String> aResolved, String aPrefix,
            String aPrimary, RouteCoverageCensus.Legitimacy aLegit, String aPkgKey, String aDataset,
            boolean aAllNames, Typer aTyper, @Nullable Build aCtx)
    {
        String text = aText;
        String pkg = RouteCoverageCensus.packageName(aPkgKey);
        String structure = RouteCoverageCensus.isAdam(pkg)
                ? adamStructure(aText, aPrimary, aDataset)
                : null;
        if (aAllNames)
        {
            for (String n : new TreeSet<>(FoldCapability.guaranteedPresent(aRule, aPrefix)))
            {
                if (n.indexOf('.') >= 0)
                {
                    if (aCtx != null)
                    {
                        text = gateForeign(text, n, aLegit, aPkgKey, aTyper, aCtx);
                    }
                    continue;
                }
                String concrete = RouteCoverageCensus.isWildcardName(n) ? concrete(n) : n;
                if (concrete == null)
                {
                    continue;
                }
                String name = concrete.toUpperCase(Locale.ROOT);
                Set<String> cols = columnsOf(text, aPrimary);
                boolean met = RouteCoverageCensus.isWildcardName(n)
                        ? cols.stream().anyMatch(c -> RouteCoverageCensus.matches(n, c))
                        : cols.contains(name);
                if (met)
                {
                    continue;
                }
                Legit l = aLegit.legit(aPkgKey, aDataset, structure, List.of(name), false,
                        State.PRESENT);
                if (l == Legit.UNDEFINED)
                {
                    throw new Refused("the gate's All name " + n + " is not defined for " + aDataset
                            + " at " + aPkgKey + ": no legitimate shape there");
                }
                String next = CdtText.add(text, aPrimary, aTyper.colLine(name), aTyper.cell(name));
                text = next == null ? text : next;
            }
        }
        Set<String> mates = new TreeSet<>();
        VariableRequirement vr = aRule.effectiveVariableRequirement();
        if (vr == null || vr.getAnyGroups() == null)
        {
            return new Gated(text, mates);
        }
        Map<String, String> cores = aLegit.partial(pkg, aDataset) ? null
                : aLegit.cores(pkg, aDataset);
        Set<String> own = new TreeSet<>();
        aResolved.forEach(m -> own.add(m.toUpperCase(Locale.ROOT)));
        for (List<String> g : vr.getAnyGroups())
        {
            List<String> authored = g.stream().map(RouteCoverageCensus::bare).toList();
            List<String> members = RouteCoverageCensus.resolve(authored, aPrefix);
            Set<String> cols = columnsOf(text, aPrimary);
            if (members.stream().anyMatch(m -> m.indexOf('.') > 0
                    || cols.contains(m.toUpperCase(Locale.ROOT))
                    || (RouteCoverageCensus.isWildcardName(m)
                            && cols.stream().anyMatch(c -> RouteCoverageCensus.matches(m, c)))))
            {
                continue;
            }
            int pick = -1;
            String pickName = null;
            for (int pass = 0; pass < 3 && pick < 0; pass++)
            {
                for (int i = 0; i < members.size() && pick < 0; i++)
                {
                    String m = members.get(i).toUpperCase(Locale.ROOT);
                    String name = RouteCoverageCensus.isWildcardName(members.get(i))
                            ? concrete(members.get(i))
                            : m;
                    if (own.contains(m) || name == null)
                    {
                        continue;
                    }
                    String upper = name.toUpperCase(Locale.ROOT);
                    Legit l = aLegit.legit(aPkgKey, aDataset, structure, List.of(upper), false,
                            State.PRESENT);
                    boolean ok = switch (pass)
                    {
                    case 0 -> cores != null && cores.containsKey(upper);
                    case 1 -> l == Legit.LEGIT;
                    default -> l == Legit.UNKNOWN;
                    };
                    if (ok)
                    {
                        pick = i;
                        pickName = upper;
                    }
                }
            }
            if (pick < 0 || pickName == null)
            {
                throw new Refused("no member of the Any group " + authored + " other than the"
                        + " target is defined for " + aDataset + " at " + aPkgKey
                        + ": the gate cannot be met on a legitimate shape");
            }
            String next = CdtText.add(text, aPrimary, aTyper.colLine(pickName),
                    aTyper.cell(pickName));
            if (next != null)
            {
                text = next;
                mates.add(Kind.ANY + "|" + authored.get(pick));
            }
        }
        return new Gated(text, mates);
    }


    /**
     * A qualified name the gate guarantees ({@code EX.USUBJID}, {@code TV.VISITNUM}): its block
     * added (keyed to the primary, WR-FIX (g)) and the column in it - only where the target version
     * defines it (WR-FIX (p)).
     */
    private static String gateForeign(String aText, String aName,
            RouteCoverageCensus.Legitimacy aLegit, String aPkgKey, Typer aTyper, Build aCtx)
    {
        ScopeVariableEntry e = ScopeVariableEntry.parse(aName);
        if (!e.isQualified() || e.qualifier() == null
                || RouteCoverageCensus.isWildcardName(e.qualifier()))
        {
            return aText;
        }
        String ds = qualifierAt(e.qualifier(), aCtx.primary, aCtx).toUpperCase(Locale.ROOT);
        String var = e.variable().toUpperCase(Locale.ROOT);
        if (RouteCoverageCensus.isWildcardName(var) || ds.equalsIgnoreCase(aCtx.primary))
        {
            return aText;
        }
        String domain = domainCode(aLegit, aPkgKey, ds);
        Legit l = aLegit.legit(aPkgKey, domain != null ? domain : ds, null, List.of(var), false,
                State.PRESENT);
        if (l == Legit.UNDEFINED)
        {
            throw new Refused("the gate's All name " + aName + " is not defined for " + ds + " at "
                    + aPkgKey + ": no legitimate shape there");
        }
        String text = addBlock(aText, ds, aCtx, aTyper);
        Typer typer = typer(aCtx.in, aLegit, aCtx.rule, aPkgKey, ds,
                Objects.requireNonNullElse(domain, ds), false, text);
        String next = CdtText.add(text, ds, typer.colLine(var), typer.cell(var));
        return next == null ? text : next;
    }


    /** Whether every cell of every member of a subject in the written file is blank. */
    private static boolean blank(Inputs aIn, String aRule, Written aW, String aKey)
    {
        Subject sub = RouteCoverageCensus.subjects(aRule, rule(aIn, aRule, aW.pkgKey())).get(aKey);
        if (sub == null)
        {
            return false;
        }
        List<String> lines = CdtText.lines(aW.text());
        for (String m : RouteCoverageCensus.resolve(sub.members(),
                RouteCoverageCensus.prefixOf(aW.dataset())))
        {
            ScopeVariableEntry x = ScopeVariableEntry.parse(m);
            String ds = x.isQualified() && x.qualifier() != null ? x.qualifier() : aW.dataset();
            String var = x.isQualified() ? x.variable() : m;
            String name = sub.kind() == Kind.PAT ? Objects.requireNonNullElse(concrete(var), var)
                    : var;
            CdtText.Block b = CdtText.block(lines, ds);
            if (b == null)
            {
                return false;
            }
            int i = -1;
            List<String> cols = CdtText.columns(lines, b);
            for (int k = 0; k < cols.size(); k++)
            {
                if (cols.get(k).equalsIgnoreCase(name))
                {
                    i = k;
                }
            }
            if (i < 0)
            {
                return false;
            }
            for (int r : b.rows())
            {
                List<String> cells = CdtText.cells(lines.get(r));
                if (i < cells.size() && !cells.get(i).isEmpty() && !".".equals(cells.get(i)))
                {
                    return false;
                }
            }
        }
        return true;
    }


    /**
     * Whether a subject is one the rule's gate guarantees and the written file carries every member
     * of it (a qualified one in its own block).
     */
    private static boolean carried(Inputs aIn, String aRule, Written aW, String aKey)
    {
        Subject sub = RouteCoverageCensus.subjects(aRule, rule(aIn, aRule, aW.pkgKey())).get(aKey);
        if (sub == null)
        {
            return false;
        }
        String prefix = RouteCoverageCensus.prefixOf(aW.dataset());
        Set<String> guaranteed = new TreeSet<>();
        FoldCapability.guaranteedPresent(rule(aIn, aRule, aW.pkgKey()), prefix)
                .forEach(n -> guaranteed.add(n.toUpperCase(Locale.ROOT)));
        List<String> resolved = RouteCoverageCensus.resolve(sub.members(), prefix);
        if (resolved.stream().noneMatch(m -> guaranteed.contains(m.toUpperCase(Locale.ROOT))))
        {
            return false;
        }
        List<String> lines = CdtText.lines(aW.text());
        for (String m : resolved)
        {
            ScopeVariableEntry x = ScopeVariableEntry.parse(m);
            String ds = x.isQualified() && x.qualifier() != null ? x.qualifier() : aW.dataset();
            String var = x.isQualified() ? x.variable() : m;
            CdtText.Block b = CdtText.block(lines, ds);
            if (b == null || CdtText.columns(lines, b).stream().noneMatch(var::equalsIgnoreCase))
            {
                return false;
            }
        }
        return true;
    }


    /**
     * A qualifier as the engine resolves it on the primary: {@code SUPP--} / {@code SQ--} take the
     * primary's domain code ({@code SUPPAE}, {@code SQAPMH}); any other is its own name.
     */
    static String qualifierAt(String aQualifier, String aPrimary, @Nullable Build aCtx)
    {
        String q = aQualifier.toUpperCase(Locale.ROOT);
        if (!q.endsWith("--"))
        {
            return aQualifier;
        }
        String domain = aCtx == null ? null : domainCode(aCtx.legit, aCtx.pkgKey, aPrimary);
        return q.substring(0, q.length() - 2)
                + Objects.requireNonNullElse(domain, aPrimary.toUpperCase(Locale.ROOT));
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
        return gateProblem(aRule, aText, aPrimary, aPrimary);
    }


    /**
     * {@link #gateProblem(Rule, String, String)} with {@code --} resolved from the domain code the
     * engine is handed ({@link ScenarioRunner#engineDomainOf}: a split member's {@code DOMAIN}, an
     * associated-persons dataset's code), not from the block name.
     *
     * @param aRule
     *            the package rule
     * @param aText
     *            the written text
     * @param aPrimary
     *            the primary block
     * @param aDomain
     *            the engine's domain code of it
     * @return null, or the refusal
     */
    static @Nullable String gateProblem(Rule aRule, String aText, String aPrimary, String aDomain)
    {
        Set<String> cols = columnsOf(aText, aPrimary);
        String verdict = MessageTokenCensus.requirements(RouteCoverageCensus.gateTree(aRule), cols,
                aDomain);
        return "Y".equals(verdict) ? null
                : "the written " + aPrimary + " block would skip at the rule's gate (Requirements"
                        + " unmet on " + cols + ")";
    }


    /**
     * Puts a subject in a state: PRESENT adds every member (typed cells, {@code aValue} for the
     * target, blank cells for an EMPTY declaration), ABSENT drops every member. A qualified member
     * goes into its own block; a BUILD ({@code aCtx}) adds a missing foreign block first (WR-FIX
     * (g)), a TOGGLE refuses.
     */
    static String flip(String aText, Subject aSub, List<String> aResolved, State aState,
            String aPrimary, @Nullable String aValue, boolean aEmpty, Typer aTyper,
            @Nullable Build aCtx)
    {
        String text = aText;
        for (String m : aResolved)
        {
            ScopeVariableEntry e = ScopeVariableEntry.parse(m);
            String ds = e.isQualified() && e.qualifier() != null
                    ? qualifierAt(e.qualifier(), aPrimary, aCtx)
                    : aPrimary;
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
                String concrete = aSub.kind() == Kind.PAT || RouteCoverageCensus.isWildcardName(var)
                        ? concrete(var)
                        : var;
                if (concrete == null)
                {
                    throw new Refused(
                            "a wildcard name with a leading * has no first expansion: " + var);
                }
                if (CdtText.block(CdtText.lines(text), ds) == null)
                {
                    if (aCtx == null || ds.equalsIgnoreCase(aPrimary))
                    {
                        throw new Refused("no " + ds + " block to put " + m + " in");
                    }
                    text = addBlock(text, ds.toUpperCase(Locale.ROOT), aCtx, aTyper);
                }
                String name = concrete.toUpperCase(Locale.ROOT);
                Typer typer = ds.equalsIgnoreCase(aPrimary) || aCtx == null ? aTyper
                        : typer(aCtx.in, aCtx.legit, aCtx.rule, aCtx.pkgKey, ds, Objects
                                .requireNonNullElse(domainCode(aCtx.legit, aCtx.pkgKey, ds), ds),
                                false, text);
                String cell = aEmpty ? typer.blank(name)
                        : Objects.requireNonNullElse(aValue, typer.cell(name));
                String next = CdtText.add(text, ds, typer.colLine(name), cell);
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
            Route aRoute, Typer aTyper)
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
            String next = CdtText.add(text, aPrimary, aTyper.colLine(m), aTyper.cell(m));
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
                Matcher m = Pattern.compile("(?:class|structure)=(\"[^\"]*\"|\\S+)").matcher(t);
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
            String aSourceText, String aPkgKey, String aPrimary, Set<String> aMates, String aNotes)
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
        b.append(aNotes);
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
        String gate = gateProblem(rule, aW.text(), aW.dataset(),
                ScenarioRunner.engineDomainOf(scenario));
        if (gate != null)
        {
            throw new Refused("state-vector check of " + aW.name() + ": " + gate);
        }
        // the engine's own gate (CL-RCW2 M4-residual): the census re-implementation errs toward
        // "runs" (types, None, All_Or_None, wildcards), the unsafe direction for a refusal
        EvalOutcome run;
        try
        {
            run = aRunner.run(rule, scenario, rel, aW.sidecars());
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
        problems.addAll(declaredProblems(aReq.rule(), aW, r.covers(),
                k -> carried(aIn, aReq.rule(), aW, k), k -> blank(aIn, aReq.rule(), aW, k)));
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


    /**
     * The declared co-subjects' verdicts (WR-FIX (b)): each realised in its declared state, on a
     * legitimate shape (I6) and live (I5).
     *
     * @param aRule
     *            the rule
     * @param aW
     *            the written scenario
     * @param aWritten
     *            the census covers of the written file
     * @return the problems, empty when every declaration holds
     */
    static List<String> declaredProblems(String aRule, Written aW, List<Cover> aWritten,
            java.util.function.Predicate<String> aGuaranteedAndCarried,
            java.util.function.Predicate<String> aBlank)
    {
        List<String> out = new ArrayList<>();
        aW.declared().forEach((k, d) ->
        {
            String key = aRule + "|" + k;
            List<Cover> mine = aWritten.stream().filter(c -> key(c).equals(key)).toList();
            if (mine.isEmpty())
            {
                // the census gives a gate-guaranteed subject no state: PRESENT is then proved by
                // the file carrying every member (the engine ran it, so the gate held)
                if (d != Declared.ABSENT && aGuaranteedAndCarried.test(k))
                {
                    return;
                }
                out.add("the declared co-subject " + k + "=" + d + " has no state in the written"
                        + " file");
                return;
            }
            if (d == Declared.EMPTY && !aBlank.test(k))
            {
                out.add("the declared co-subject " + k + "=EMPTY carries a non-blank cell");
            }
            for (Cover c : mine)
            {
                if (c.state() != d.state())
                {
                    out.add("the declared co-subject " + k + "=" + d + " is " + c.state());
                }
                else if (c.legit() != Legit.LEGIT && c.legit() != Legit.UNKNOWN)
                {
                    out.add("the declared co-subject " + k + "=" + d + " is on an illegitimate"
                            + " shape (" + c.legit() + ")");
                }
                else if (!c.live())
                {
                    out.add("the declared co-subject " + k + "=" + d + " is masked (I5)");
                }
            }
        });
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
     *            [base=<file>] [value=<cell>]} and the BUILD declarations, each also as
     *            {@code --<name> <value>}: {@code with=<subject>=<PRESENT|EMPTY|ABSENT>}
     *            (repeatable), {@code package=<key>}, {@code dataset=<DS>}, {@code block=<DS>}
     *            (repeatable), {@code bases=<igex-bases dir>},
     *            {@code define=<file>|generate[:<KEY>,…]}
     * @throws IOException
     *             when the tree cannot be read or a file written
     */
    public static void main(String[] args) throws IOException
    {
        if (args.length < 5)
        {
            throw new IllegalArgumentException(USAGE);
        }
        Map<String, String> opt = new LinkedHashMap<>();
        List<With> with = new ArrayList<>();
        List<String> blocks = new ArrayList<>();
        for (int i = 5; i < args.length; i++)
        {
            String a = args[i];
            String k;
            String v;
            if (a.startsWith("--"))
            {
                if (i + 1 >= args.length)
                {
                    throw new IllegalArgumentException(a + " needs a value; " + USAGE);
                }
                k = a.substring(2);
                v = args[++i];
            }
            else
            {
                int eq = a.indexOf('=');
                if (eq <= 0)
                {
                    throw new IllegalArgumentException("not an option: " + a + "; " + USAGE);
                }
                k = a.substring(0, eq);
                v = a.substring(eq + 1);
            }
            switch (k)
            {
            case "with" -> with.add(With.parse(v));
            case "block" -> blocks.add(v);
            case "source", "base", "value", "package", "dataset", "bases", "define" -> opt.put(k,
                    v);
            default -> throw new IllegalArgumentException("unknown option " + k + "; " + USAGE);
            }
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
                opt.get("source"), base, opt.get("value"), with, opt.get("package"),
                opt.get("dataset"), opt.containsKey("bases") ? Path.of(opt.get("bases")) : null,
                blocks, opt.get("define"));
        Written w = write(req, in, r, rel ->
        {
            try
            {
                return Files.readString(suites.resolve(rel), StandardCharsets.UTF_8);
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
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
        String text = w.text();
        for (Map.Entry<String, String> e : w.sidecars().entrySet())
        {
            // a sidecar is named after its scenario: a renamed scenario renames it too
            String file = e.getKey().replace(w.name().replace(".cdt", ""),
                    name.replace(".cdt", ""));
            text = text.replace("#define-xml " + e.getKey(), "#define-xml " + file);
            Files.writeString(out.resolve(file), e.getValue(), StandardCharsets.UTF_8);
        }
        Files.writeString(out.resolve(name), text.endsWith("\n") ? text : text + "\n",
                StandardCharsets.UTF_8);
        Files.writeString(out.resolve(name.replace(".cdt", ".worksheet.txt")), w.worksheet(),
                StandardCharsets.UTF_8);
        System.out.println("[route-scenario] " + w.mode() + " " + name
                + (w.source() == null ? "" : " from " + w.source()) + " (" + w.pkgKey() + ", "
                + w.dataset() + ")");
    }

    /** The command line. */
    static final String USAGE = "usage: <rule> <kind> <subject> <PRESENT|ABSENT> <out-dir>"
            + " [source=<rel>] [base=<file>] [value=<cell>] [--with <subject>=<PRESENT|EMPTY|ABSENT>]..."
            + " [--package <key>] [--dataset <DS>] [--block <DS>]... [--bases <igex-bases dir>]"
            + " [--define <file>|generate[:<KEY>,...]]";
}
