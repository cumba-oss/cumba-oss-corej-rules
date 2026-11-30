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
import java.util.Optional;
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
     * The cell edits a BUILD applies after its completion, in this order (WR-FIX2): repeated rows,
     * added rows, set cells; and the CT packages its header binds.
     *
     * @param repeats
     *            {@code <n>[:<k>]}: primary data row n (1-based) copied k times (default once)
     *            right after itself, so the rule's other keys are shared ((t))
     * @param addRows
     *            {@code <DS>:<col>=<value>,…}: a row of block DS, a copy of its first row with the
     *            given cells ((v), e.g. a TS parameter row)
     * @param sets
     *            {@code [<DS>.]<col>[@<row>]=<value>}: a non-target cell (every row, or row n), a
     *            missing non-route column added ((v), (x), (y))
     * @param ct
     *            CT package ids the header binds ({@code ct=}), against which a codelisted cell is
     *            checked
     */
    public record Edits(List<String> repeats, List<String> addRows, List<String> sets,
            List<String> ct, Map<String, String> cites, Map<String, String> accepts)
    {

        /**
         * Edits without accepted fills.
         *
         * @param repeats
         *            the repeated rows
         * @param addRows
         *            the added rows
         * @param sets
         *            the set cells
         * @param ct
         *            the bound CT
         * @param cites
         *            the cited columns
         */
        public Edits(List<String> repeats, List<String> addRows, List<String> sets, List<String> ct,
                Map<String, String> cites)
        {
            this(repeats, addRows, sets, ct, cites, Map.of());
        }


        /**
         * Edits without cited columns.
         *
         * @param repeats
         *            the repeated rows
         * @param addRows
         *            the added rows
         * @param sets
         *            the set cells
         * @param ct
         *            the bound CT
         */
        public Edits(List<String> repeats, List<String> addRows, List<String> sets, List<String> ct)
        {
            this(repeats, addRows, sets, ct, Map.of());
        }

        /** No edits. */
        public static final Edits NONE = new Edits(List.of(), List.of(), List.of(), List.of(),
                Map.of(), Map.of());

        /** Copies the lists. */
        public Edits
        {
            repeats = List.copyOf(repeats);
            addRows = List.copyOf(addRows);
            sets = List.copyOf(sets);
            ct = List.copyOf(ct);
            cites = Map.copyOf(cites);
            accepts = Map.copyOf(accepts);
        }


        /** Whether there are none. */
        boolean isEmpty()
        {
            return repeats.isEmpty() && addRows.isEmpty() && sets.isEmpty() && ct.isEmpty()
                    && cites.isEmpty();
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
     * @param edits
     *            BUILD: the cell edits of WR-FIX2 (repeated rows, added rows, set cells, bound CT)
     */
    public record Request(String rule, Kind kind, String subject, State state,
            @Nullable String source, @Nullable String base, @Nullable String value, List<With> with,
            @Nullable String pkg, @Nullable String dataset, @Nullable Path bases,
            List<String> blocks, @Nullable String define, Edits edits)
    {

        /** Copies the lists. */
        public Request
        {
            with = List.copyOf(with);
            blocks = List.copyOf(blocks);
        }


        /**
         * A route with the BUILD declarations of WR-FIX and no repeated rows.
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
         * @param with
         *            the co-subject declarations
         * @param pkg
         *            the package key, or null
         * @param dataset
         *            the dataset, or null
         * @param bases
         *            the base directory, or null
         * @param blocks
         *            the foreign blocks
         * @param define
         *            the Define-XML option, or null
         */
        public Request(String rule, Kind kind, String subject, State state, @Nullable String source,
                @Nullable String base, @Nullable String value, List<With> with,
                @Nullable String pkg, @Nullable String dataset, @Nullable Path bases,
                List<String> blocks, @Nullable String define)
        {
            this(rule, kind, subject, state, source, base, value, with, pkg, dataset, bases, blocks,
                    define, Edits.NONE);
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
                    List.of(), null, Edits.NONE);
        }


        /** Whether the request declares anything only a BUILD can honour. */
        boolean buildOnly()
        {
            return buildDeclarations() || !edits.isEmpty();
        }


        /**
         * The declarations only a BUILD takes (WR-FIX5 (ttt): a TOGGLE named by {@code source=}
         * takes the value edits {@code --set} / {@code --add-row} / {@code --repeat-row}; its CT
         * and its columns stay its source's).
         */
        boolean buildDeclarations()
        {
            return !with.isEmpty() || pkg != null || dataset != null || !blocks.isEmpty()
                    || define != null || !edits.ct().isEmpty() || !edits.cites().isEmpty();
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

        /** The same scenario with another text. */
        Written withText(String aText)
        {
            return new Written(mode, name, family, aText, worksheet, source, dataset, pkgKey, mates,
                    followers, declared, sidecars, dropped);
        }


        /** The same scenario with another worksheet. */
        Written withWorksheet(String aWorksheet)
        {
            return new Written(mode, name, family, text, aWorksheet, source, dataset, pkgKey, mates,
                    followers, declared, sidecars, dropped);
        }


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
        return write(aReq, aIn, aCensus, aText, aParse, aRunner, true);
    }


    /**
     * {@link #write(Request, Inputs, Result, Function, BiFunction, Runner)}, the sensitivity
     * pre-check (WR-FIX2 (bb)) on or off — off only for the unit cases of other writer defects,
     * whose planted rules are not built to fire.
     *
     * @param aReq
     *            the route
     * @param aIn
     *            the census inputs
     * @param aCensus
     *            the census result
     * @param aText
     *            a scenario's text by its path
     * @param aParse
     *            the parser
     * @param aRunner
     *            the engine run
     * @param aSensitivity
     *            whether a PRESENT file must pass the sensitivity pre-check
     * @return the written scenario
     */
    static Written write(Request aReq, Inputs aIn, Result aCensus, Function<String, String> aText,
            BiFunction<String, String, RuleTestScenario> aParse, Runner aRunner,
            boolean aSensitivity)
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
        if (aReq.buildDeclarations() && aReq.source() != null)
        {
            throw new Refused("source= names a TOGGLE, and a TOGGLE differs from its source in the"
                    + " target state only: --with / package= / dataset= / block= / define= / --ct"
                    + " / --add-col are BUILD declarations (--set / --add-row / --repeat-row are"
                    + " a TOGGLE's too)");
        }
        // an explicit source= with value edits stays a TOGGLE (WR-FIX5 (ttt)); without one, edits
        // ask for a BUILD as before
        boolean forceBuild = (aReq.source() == null ? aReq.buildOnly() : aReq.buildDeclarations())
                || (sub.kind() == Kind.ANY && sub.unread() && aReq.state() == State.PRESENT);
        Cover source = forceBuild ? null : source(aReq, route, other, aCensus, legit, aText, sub);
        CELLS.set(new Cells(aReq.bases()));
        try
        {
            Written w = source == null ? build(aReq, route, sub, aIn, aCensus, legit, aText)
                    : toggle(aReq, route, sub, source, aIn, aCensus, legit, aText);
            check(aReq, route, w, aIn, aCensus, aParse, aRunner);
            if (aSensitivity)
            {
                // WR-FIX5 (rrr): no outcome decided by the writer's own fill
                String originText = source != null ? aText.apply(source.file()) : aReq.base();
                List<String> fills = fillsTheCheckReads(aReq, w, aIn,
                        rule(aIn, aReq.rule(), w.pkgKey()), legit, sub, originText);
                if (!fills.isEmpty())
                {
                    w = w.withWorksheet(w.worksheet() + String.join("\n", fills) + "\n");
                }
                // FOLD-WRFIX5 LOW-2: an accepted fill is recorded in the file's own #note
                List<String> acc = fills.stream().filter(l -> l.contains(" - accepted: "))
                        .map(l -> l.substring("fill read by the Check: ".length())).toList();
                if (!acc.isEmpty())
                {
                    w = w.withText(noteAccepted(w.text(), acc));
                }
            }
            if (aSensitivity && aReq.state() == State.PRESENT)
            {
                Sensitivity found = sensitivity(aReq, w, sub, aIn, aParse, aRunner);
                if (found == Sensitivity.NONE)
                {
                    throw new Refused("NO-SENSITIVITY: no candidate mutation of " + sub.subject()
                            + " in " + w.name() + " changes the run outcome (I8) - share the"
                            + " rule's other keys (--repeat-row) or give the cells a firing needs"
                            + " (--set / --add-row)");
                }
                if (found == Sensitivity.UNKNOWN)
                {
                    throw new Refused("SENSITIVITY ?: the pre-check's budget of " + MAX_MUTATIONS
                            + " runs ended before every row of " + sub.subject() + " in " + w.name()
                            + " was tried - not measured, not NO-SENSITIVITY");
                }
                w = w.withWorksheet(w.worksheet() + "sensitivity pre-check: differs\n");
            }
            return w;
        }
        finally
        {
            CELLS.remove();
        }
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
                    || !c.subject().equals(aReq.subject()) || c.state() != aOther
                    // the state itself live and legitimate; the file's other subjects are judged
                    // below (othersLegit), so a named source is still taken and refused at
                    // completion (K13) though its shape no longer counts (FOLD-CENFIX M2)
                    || !c.live() || (c.legit() != Legit.LEGIT && c.legit() != Legit.UNKNOWN)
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
        Cells cells = Objects.requireNonNull(CELLS.get());
        cells.bound.addAll(ctOf(text));
        if (cells.bound.isEmpty())
        {
            // a TOGGLE never binds a CT its source does not: terms of the corpus's CT, unbound
            cells.fallback.addAll(
                    corpusCt(aIn, aReq.rule(), family(aIn, aReq.rule()), aSource.pkg(), cells.why));
        }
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
        StringBuilder notes = new StringBuilder();
        String completed = complete(gated.text(), rule, aSub, aReq.state(), primary,
                aSource.dataset(), aSource.pkg(), aCensus, aLegit, aRoute, typer);
        completed = completeOthers(completed, aIn, aLegit, rule, aReq.rule(), primary,
                aSource.pkg(), untouchable(aReq, rule), notes);
        completed = sequences(completed, aLegit, aSource.pkg(), notes, primary,
                reads(rule, aReq.rule(), prefix), surface(rule, aLegit, aSource.pkg(), primary));
        completed = completeByCensus("", completed, aIn, aLegit, rule, aReq,
                family(aIn, aReq.rule()), aSource.pkg(), primary, resolved, prefix, notes,
                aSource.file());
        // WR-FIX5 (ttt) - COREJ-SDTM-3265: the deriver's value edits apply to a TOGGLE's output
        // (a realistic shape the IG bases lack); the header's ct= packages bind the checks
        completed = edits(completed, aReq, aIn, aLegit, rule, aSub, resolved, primary, prefix,
                aSource.pkg(), headerLines(completed), notes);
        String name = name(aReq, aSub, resolved, primary);
        String out = prelude(completed, aReq, name, aSource.file(), text);
        Cells used = CELLS.get();
        if (used != null && !used.usedFallback.isEmpty())
        {
            notes.append("CT terms for codelisted cells, unbound (a TOGGLE keeps its source's"
                    + " header) ").append(used.why).append('\n');
        }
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
        // WR-FIX4 (aaa): a column the IG text explicitly permits, cited by page and line; the
        // citation must resolve in the text layer to lines naming the column
        Set<String> cited = new TreeSet<>();
        aReq.edits().cites().forEach((col, ref) ->
        {
            verifyCite("", col, ref, pkg);
            cited.add(col.toUpperCase(Locale.ROOT));
            notes.append("cited ").append(col.toUpperCase(Locale.ROOT)).append(" (").append(ref)
                    .append(")\n");
        });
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
                text = dropUndefined(text, rule, aReq.rule(), aLegit, pkgKey, dropped, cited);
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
            else
            {
                String cls = sourceClass(aIn, aReq.rule(), family(aIn, aReq.rule()), placed, aText);
                if (cls != null)
                {
                    b.append(" class=").append(cls);
                    notes.append("block class=").append(cls)
                            .append(" as the executing sources write it\n");
                }
            }
            b.append('\n');
            // one column every BUILD starts from, never a route column (completion adds the rest)
            b.append("col ").append(PresenceFold.STAND_IN).append(" type=Char\n---\n").append(VALUE)
                    .append("1\n").append(VALUE).append("2\n---\n");
            text = b.toString();
        }
        if (aReq.base() == null && aReq.dataset() == null)
        {
            placed = suppParent(aLegit, pkgKey, Objects.requireNonNull(placed), notes);
        }
        String primary = Objects.requireNonNull(placed);
        Cells cells = Objects.requireNonNull(CELLS.get());
        cells.bound.addAll(ctOf(header));
        cells.bound.addAll(aReq.edits().ct());
        if (cells.bound.isEmpty())
        {
            cells.fallback.addAll(
                    corpusCt(aIn, aReq.rule(), family(aIn, aReq.rule()), pkgKey, cells.why));
        }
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
                // WR-FIX4 (kkk): an IG base keeps every column it prints unless the route needs it
                // ABSENT (the target, or a --with <col>=ABSENT): dropping VSTPT / VSELTM from an
                // IG example made the base contradict itself (COREJ-SEND-1801)
                boolean printed = aReq.base() != null && !om.isEmpty()
                        && om.stream().allMatch(m -> columnIn(cur, m, primary));
                d = req || printed ? Declared.PRESENT : Declared.ABSENT;
                why = req ? "mandatory" : printed ? "the IG base prints it" : "default";
            }
            if ("declared".equals(why))
            {
                Legit l = RouteCoverageCensus.legitOf(aLegit, pkgKey, ds, structure, om,
                        o.kind() == Kind.PAT, d.state());
                if (l == Legit.UNDEFINED && RouteCoverageCensus.allCited(cited, om, ds, primary))
                {
                    l = Legit.LEGIT; // every member cited from the IG text (WR-FIX4 (aaa))
                }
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
        completed = completeOthers(completed, aIn, aLegit, rule, aReq.rule(), primary, pkgKey,
                untouchable(aReq, rule), notes);
        // realism of the writer's own cells (WR-FIX2 (ff), (gg), duplicates of D-3), then the edits
        completed = sequences(completed, aLegit, pkgKey, notes, primary,
                reads(rule, aReq.rule(), prefix), surface(rule, aLegit, pkgKey, primary));
        completed = pools(completed, primary, pkgKey, resolved, notes);
        // RV-WRFIX4 H-3: the exactly-one repair on every subject-level SEND block, after keying
        for (CdtText.Block other : CdtText.blocks(CdtText.lines(completed)))
        {
            if (!other.name().equalsIgnoreCase(primary))
            {
                // LF-WRFIX4 L-4: a block keyed to the primary keeps the target's state with it
                boolean keyed = aReq.blocks().stream().anyMatch(other.name()::equalsIgnoreCase);
                completed = pools(completed, other.name(), pkgKey, keyed ? resolved : List.of(),
                        notes);
            }
        }
        completed = distinctRows(completed, primary, routeColumns(rule, aReq.rule(), prefix),
                notes);
        completed = varyGrouped(completed, primary, groupedNames(rule, prefix), resolved,
                aReq.base() == null ? Set.of() : columnsOf(aReq.base(), primary), typer, notes,
                new TreeSet<>(aReq.blocks()));
        // rows a varied key spread
        completed = sequences(completed, aLegit, pkgKey, notes, primary,
                reads(rule, aReq.rule(), prefix), surface(rule, aLegit, pkgKey, primary));
        completed = edits(completed, aReq, aIn, aLegit, rule, aSub, resolved, primary, prefix,
                pkgKey, header, notes);
        completed = completeByCensus(
                "#!RuleTest\n#test " + aReq.rule() + " expect=noViolation domain=" + primary + "\n"
                        + header,
                completed, aIn, aLegit, rule, aReq, family(aIn, aReq.rule()), pkgKey, primary,
                resolved, prefix, notes);
        // WR-FIX2 (ii): the declared vector is the written file's - a default ABSENT the gate
        // required is recorded PRESENT, any other difference is a writer failure
        reconcile(states, completed, subjects, aSub, prefix, primary, gated.mates());
        List<String> bind = new ArrayList<>(aReq.edits().ct());
        bind.addAll(cells.usedFallback);
        if (!bind.isEmpty() && header.startsWith("#library "))
        {
            // WR-FIX4 (xx): a hermetic #library binds no CT (no corpus file carries ct= on one):
            // the BUILD's library line becomes the #library-ref of the same standard and version
            header = header.replaceFirst("^#library [^\\n]*", libraryLine(pkgKey, true));
            notes.append("header switched to #library-ref to bind the CT ").append(bind)
                    .append('\n');
        }
        if (!bind.isEmpty() && header.startsWith("#library-ref "))
        {
            header = bindCt(header, bind);
            if (!cells.usedFallback.isEmpty())
            {
                notes.append("CT bound for codelisted cells ").append(cells.why).append('\n');
            }
        }
        String name = name(aReq, aSub, resolved, primary);
        Map<String, String> sidecars = new TreeMap<>();
        String defineLine = "";
        if (aReq.define() != null)
        {
            String file = name.replace(".cdt", ".define.xml");
            sidecars.put(file, define(aReq.define(), completed, pkgKey, primary, notes, aIn));
            defineLine = "#define-xml " + file + "\n";
        }
        String head = "#!RuleTest\n#test " + aReq.rule() + " expect=noViolation domain=" + primary
                + "\n" + header + defineLine;
        String out = prelude(head + completed, aReq, name, null, "");
        duplicate(out, aIn, aReq.rule(), aText);
        notes.append("declared states (plan 3 (d) 1) ").append(states).append('\n');
        ctx.blockNotes.forEach(n -> notes.append("foreign block ").append(n).append('\n'));
        notes.append(typer.note());
        return new Written(Mode.BUILD, name, family(aIn, aReq.rule()), out,
                worksheet(aRoute, rule, Mode.BUILD, null, "", pkgKey, primary, gated.mates(),
                        notes.toString()),
                null, primary, pkgKey, gated.mates(), followers(aSub), declared, sidecars, dropped);
    }


    /**
     * WR-FIX2 (gg): a block's own {@code --SEQ} that the writer left constant ({@code 1} on every
     * row) is numbered 1.. per subject in row order, as the IG asks of a sequence number.
     */
    static String sequences(String aText, RouteCoverageCensus.Legitimacy aLegit, String aPkgKey,
            StringBuilder aNotes)
    {
        return sequences(aText, aLegit, aPkgKey, aNotes, "", Set.of());
    }


    /**
     * As {@link #sequences(String, RouteCoverageCensus.Legitimacy, String, StringBuilder)}, but a
     * {@code --SEQ} the rule reads - unqualified on the primary, {@code DS.COL} elsewhere - keeps
     * its values (LF-WRFIX4 M-1: FDA-SD0005-invalid-pool-LB's LBSEQ 1,1 is what fires the pool
     * branch; renumbered, the violation was gone).
     */
    static String sequences(String aText, RouteCoverageCensus.Legitimacy aLegit, String aPkgKey,
            StringBuilder aNotes, String aPrimary, Set<String> aReads)
    {
        return sequences(aText, aLegit, aPkgKey, aNotes, aPrimary, aReads, null);
    }


    /**
     * As above, a --SEQ also kept where plan A's read surface of the compiled rule reads it at the
     * block (XL-WRFIX4 LOW-1: join keys, expansion tokens - CDISC-AD0898 {@code &DOM&.&DOM&SEQ}
     * reads AE.AESEQ - None-listed and computed names).
     */
    static String sequences(String aText, RouteCoverageCensus.Legitimacy aLegit, String aPkgKey,
            StringBuilder aNotes, String aPrimary, Set<String> aReads,
            @Nullable RuleReadSurface aSurface)
    {
        String text = aText;
        for (String name : CdtText.blocks(CdtText.lines(text)).stream().map(CdtText.Block::name)
                .toList())
        {
            List<String> lines = CdtText.lines(text);
            CdtText.Block b = CdtText.block(lines, name);
            String domain = domainCode(aLegit, aPkgKey, name);
            if (b == null || domain == null || b.rows().size() < 2)
            {
                continue;
            }
            List<String> cols = CdtText.columns(lines, b).stream()
                    .map(c -> c.toUpperCase(Locale.ROOT)).toList();
            String seqName = RouteCoverageCensus.prefixOf(domain) + "SEQ";
            int seq = cols.indexOf(seqName);
            int subj = cols.indexOf("USUBJID") >= 0 ? cols.indexOf("USUBJID")
                    : cols.indexOf("POOLID");
            if (seq < 0)
            {
                continue;
            }
            if (aReads.contains(name.toUpperCase(Locale.ROOT) + "." + seqName)
                    || (name.equalsIgnoreCase(aPrimary) && aReads.contains(seqName))
                    || (aSurface != null && aSurface
                            .view(name.toUpperCase(Locale.ROOT), name.equalsIgnoreCase(aPrimary))
                            .reads(seqName)))
            {
                aNotes.append(name.toUpperCase(Locale.ROOT)).append(' ').append(seqName)
                        .append(" kept as it is: the rule reads it\n");
                continue;
            }
            Set<String> values = new TreeSet<>();
            for (int r : b.rows())
            {
                List<String> c = CdtText.cells(lines.get(r));
                values.add(seq < c.size() ? c.get(seq) : "");
            }
            if (!values.equals(Set.of("1")))
            {
                continue; // printed or deliberate numbers stay
            }
            Map<String, Integer> next = new TreeMap<>();
            for (int r : b.rows())
            {
                List<String> c = new ArrayList<>(CdtText.cells(lines.get(r)));
                String who = subj >= 0 && subj < c.size() ? c.get(subj) : "";
                c.set(seq, String.valueOf(next.merge(who, 1, Integer::sum)));
                lines.set(r, String.join(" | ", c));
            }
            text = String.join("\n", lines);
            aNotes.append(name.toUpperCase(Locale.ROOT)).append(' ').append(cols.get(seq))
                    .append(" numbered per subject\n");
            markRewritten(name, seqName);
        }
        return text;
    }


    /**
     * WR-FIX2 (ff), SEND (COREJ-SEND-0925): a record names a subject or a pool, never both and
     * never neither - a populated POOLID makes a pool record when POOLID is the target (or the
     * USUBJID is blank), otherwise a POOLID beside a populated USUBJID is blanked; a row left with
     * neither gets the filler subject.
     */
    static String pools(String aText, String aPrimary, String aPkgKey, List<String> aTarget,
            StringBuilder aNotes)
    {
        // WR-FIX4 (eee): a data set the SDTM Model names (RELREC, SUPP--, POOLDEF …) keeps its
        // printed blank subjects - RELREC's dataset-level RELTYPE rows have neither USUBJID nor
        // POOLID, and an X there alone fires the rule (COREJ-SEND-0305)
        if (!standardVersion(aPkgKey)[0].startsWith("sendig")
                || DomainOfHead.namedByTheModel(aPrimary))
        {
            return aText;
        }
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, aPrimary);
        if (b == null)
        {
            return aText;
        }
        List<String> cols = CdtText.columns(lines, b).stream().map(c -> c.toUpperCase(Locale.ROOT))
                .toList();
        int u = cols.indexOf("USUBJID");
        int p = cols.indexOf("POOLID");
        if (u < 0 && p < 0)
        {
            return aText;
        }
        if (u < 0 || p < 0)
        {
            // WR-FIX4 (hhh): with one of the two only, a record names it (SEND-0168: an FW row
            // with USUBJID blank and no POOLID)
            // a target cell the route needs blank is never refilled (RV-WRFIX4 L-8)
            String only = u >= 0 ? "USUBJID" : "POOLID";
            if (aTarget.stream().anyMatch(only::equalsIgnoreCase))
            {
                return aText;
            }
            return onlyOne(aText, lines, b, u >= 0 ? u : p, u >= 0 ? VALUE : "POOL1", aNotes);
        }
        boolean poolTarget = aTarget.stream().anyMatch("POOLID"::equalsIgnoreCase);
        boolean subjectTarget = aTarget.stream().anyMatch("USUBJID"::equalsIgnoreCase);
        boolean changed = false;
        for (int n = 0; n < b.rows().size(); n++)
        {
            int r = b.rows().get(n);
            List<String> c = new ArrayList<>(CdtText.cells(lines.get(r)));
            if (Math.max(u, p) >= c.size())
            {
                continue;
            }
            String uv = c.get(u);
            String pv = c.get(p);
            // WR-FIX4 (nnn): each record by its own cells - with the target POOLID a populated
            // POOLID is a pool record (value= / --set gave it), a blank one a subject's; no row
            // is forced (SEND-0314 / 0323: row 1 lost the pool value= gave it, SEND-0352 likewise)
            boolean pooled = poolTarget ? !pv.isEmpty() : uv.isEmpty() && !pv.isEmpty();
            if (pooled)
            {
                c.set(u, "");
            }
            else
            {
                c.set(p, "");
                c.set(u, uv.isEmpty() && !subjectTarget ? VALUE : uv);
            }
            if (!c.get(u).equals(uv) || !c.get(p).equals(pv))
            {
                lines.set(r, String.join(" | ", c));
                changed = true;
            }
        }
        if (changed)
        {
            aNotes.append("USUBJID / POOLID made exclusive per record (SEND)\n");
            markRewritten(aPrimary, "USUBJID");
            markRewritten(aPrimary, "POOLID");
        }
        return changed ? String.join("\n", lines) : aText;
    }


    /**
     * WR-FIX4 (lll): a grouped or keyed column the writer filled with one constant (not the
     * target's, not an identifier, not printed by the base) gets varied realistic values, so the
     * groups are not all one.
     */
    static String varyGrouped(String aText, String aPrimary, Set<String> aGrouped,
            List<String> aTarget, Set<String> aBasePrinted, Typer aTyper, StringBuilder aNotes)
    {
        return varyGrouped(aText, aPrimary, aGrouped, aTarget, aBasePrinted, aTyper, aNotes,
                Set.of());
    }


    /**
     * As {@link #varyGrouped(String, String, Set, List, Set, Typer, StringBuilder)}; a varied join
     * key is spread only into the blocks the BUILD keyed to the primary ({@code --block}).
     */
    static String varyGrouped(String aText, String aPrimary, Set<String> aGrouped,
            List<String> aTarget, Set<String> aBasePrinted, Typer aTyper, StringBuilder aNotes,
            Set<String> aAdded)
    {
        Set<String> skip = new TreeSet<>(
                Set.of("STUDYID", "DOMAIN", "RDOMAIN", "USUBJID", "POOLID"));
        aTarget.forEach(m -> skip.add(m.toUpperCase(Locale.ROOT)));
        String text = aText;
        for (String g : aGrouped)
        {
            if (skip.contains(g) || aBasePrinted.contains(g))
            {
                continue;
            }
            List<String> lines = CdtText.lines(text);
            CdtText.Block b = CdtText.block(lines, aPrimary);
            if (b == null || b.rows().size() < 2)
            {
                continue;
            }
            List<String> cols = CdtText.columns(lines, b);
            int at = -1;
            for (int i = 0; i < cols.size(); i++)
            {
                if (cols.get(i).equalsIgnoreCase(g))
                {
                    at = i;
                }
            }
            if (at < 0)
            {
                continue;
            }
            Set<String> values = new TreeSet<>();
            for (int r : b.rows())
            {
                List<String> c = CdtText.cells(lines.get(r));
                values.add(at < c.size() ? c.get(at) : "");
            }
            if (values.size() != 1 || !values.contains(aTyper.cell(g)))
            {
                continue; // varied already, or not the writer's filler
            }
            String filler = aTyper.cell(g);
            List<String> varied = aTyper.varied(g, b.rows().size());
            for (int n = 0; n < b.rows().size(); n++)
            {
                List<String> c = new ArrayList<>(CdtText.cells(lines.get(b.rows().get(n))));
                c.set(at, varied.get(n));
                lines.set(b.rows().get(n), String.join(" | ", c));
            }
            text = String.join("\n", lines);
            text = spreadKey(text, aPrimary, g, filler, new java.util.LinkedHashSet<>(varied),
                    aAdded);
            text = startBeforeEnd(text, aPrimary, g);
            markRewritten(aPrimary, g);
            aNotes.append(g).append(" varied per row (the rule groups by it)\n");
        }
        return text;
    }


    /**
     * WR-FIX4 (ooo), plan A's completeness (ScenarioReqColumnGuardTest): every block besides the
     * primary - an IG base's minimal DM, a sidecar, a foreign block - carries its dataset's
     * Required / Expected columns at the package (an ADaM block its structure's Required), typed by
     * the store and filled per row by that block's typer. A column a route of the rule names, or a
     * declared ABSENT co-subject, is left as it is (noted).
     */
    static String completeOthers(String aText, Inputs aIn, RouteCoverageCensus.Legitimacy aLegit,
            Rule aRule, String aRuleId, String aPrimary, String aPkgKey, Set<String> aAbsent,
            StringBuilder aNotes)
    {
        String pkg = RouteCoverageCensus.packageName(aPkgKey);
        if (scansNames(aRule))
        {
            return aText; // WR-FIX5 (vvv) / RC-C9: no completion for a cursor rule
        }
        String text = aText;
        RuleReadSurface gate = surface(aRule, aLegit, aPkgKey, aPrimary);
        for (CdtText.Block blk : CdtText.blocks(CdtText.lines(aText)))
        {
            String name = blk.name();
            String ds = name.toUpperCase(Locale.ROOT);
            if (ds.equalsIgnoreCase(aPrimary))
            {
                continue;
            }
            String structure = RouteCoverageCensus.isAdam(pkg) ? adamStructure(text, name, ds)
                    : null;
            Set<String> mandatory = mandatory(aLegit, pkg, ds, structure);
            if (mandatory.isEmpty())
            {
                continue;
            }
            Set<String> have = columnsOf(text, name);
            // XL-WRFIX4 LOW-4: a column the rule reads unqualified at the block's prefix (split
            // siblings through domain="--", COREJ-SEND-7096) is the rule's, not completion's
            Set<String> routes = routeColumns(aRule, aRuleId, RouteCoverageCensus.prefixOf(ds));
            Typer typer = typer(aIn, aLegit, aRule, aPkgKey, name, ds, false, text);
            int rows = rowsOf(text, name);
            for (String m : mandatory)
            {
                if (have.contains(m))
                {
                    continue;
                }
                if (aAbsent.contains(ds + "." + m) || routes.contains(m)
                        || noneListed(gate, name, false, m))
                {
                    aNotes.append(ds).append('.').append(m).append(
                            " left absent (the target, a declared ABSENT or a route column)\n");
                    continue;
                }
                List<String> cells = new ArrayList<>();
                for (int i = 0; i < Math.max(1, rows); i++)
                {
                    cells.add(typer.completionCell(m));
                }
                String next = CdtText.addEach(text, name, typer.colLine(m), cells);
                text = next == null ? text : next;
            }
        }
        if (!text.equals(aText))
        {
            aNotes.append("secondary blocks completed to their Required / Expected columns\n");
        }
        return text;
    }


    /**
     * RV-WRFIX4 M-4: a varied column that another block carries with the single filler value (a
     * join key the BUILD copied from the primary's one tuple) gets each row once per varied value,
     * so every primary row still joins.
     */
    static String spreadKey(String aText, String aPrimary, String aColumn, String aFiller,
            Set<String> aValues, Set<String> aAdded)
    {
        String text = aText;
        for (CdtText.Block blk : CdtText.blocks(CdtText.lines(aText)))
        {
            // LF-WRFIX4 L-3: only a block the BUILD keyed to the primary - a base's SE / TA rows
            // that happen to hold the filler are never duplicated
            if (blk.name().equalsIgnoreCase(aPrimary)
                    || aAdded.stream().noneMatch(blk.name()::equalsIgnoreCase))
            {
                continue;
            }
            List<String> lines = CdtText.lines(text);
            CdtText.Block b = CdtText.block(lines, blk.name());
            if (b == null || b.rows().isEmpty())
            {
                continue;
            }
            List<String> cols = CdtText.columns(lines, b);
            int at = -1;
            for (int i = 0; i < cols.size(); i++)
            {
                if (cols.get(i).equalsIgnoreCase(aColumn))
                {
                    at = i;
                }
            }
            if (at < 0)
            {
                continue;
            }
            int col = at;
            List<List<String>> rows = new ArrayList<>();
            b.rows().forEach(r -> rows.add(CdtText.cells(lines.get(r))));
            if (!rows.stream().allMatch(c -> col < c.size() && c.get(col).equals(aFiller))
                    || b.rows().getLast() - b.rows().getFirst() + 1 != b.rows().size())
            {
                continue; // the block's own values stay (or a commented body is not rewritten)
            }
            List<String> out = new ArrayList<>();
            for (String v : aValues)
            {
                for (List<String> c : rows)
                {
                    List<String> copy = new ArrayList<>(c);
                    copy.set(col, v);
                    out.add(String.join(" | ", copy));
                }
            }
            markRewritten(blk.name(), aColumn);
            int first = b.rows().getFirst();
            int last = b.rows().getLast();
            List<String> next = new ArrayList<>(lines.subList(0, first));
            next.addAll(out);
            next.addAll(lines.subList(last + 1, lines.size()));
            text = String.join("\n", next);
        }
        return text;
    }


    /**
     * LF-WRFIX4 M-3: plan A's own census ({@code ScenarioReqColumnCensus}, the oracle of
     * {@code ScenarioReqColumnGuardTest}) run over the written text; every Required / Expected name
     * it finds missing in a block - its ADaM structure and subclass detected as the census detects
     * them - is added, typed by that block's typer, except the target's members, the rule's route
     * columns and the declared ABSENT ones. A template name ({@code TRTxxP}) is carried as period
     * 01. A planted store serves no provider: then nothing changes.
     */
    static String completeByCensus(String aHead, String aBody, Inputs aIn,
            RouteCoverageCensus.Legitimacy aLegit, Rule aRule, Request aReq, String aFamily,
            String aPkgKey, String aPrimary, List<String> aTarget, String aPrefix,
            StringBuilder aNotes)
    {
        return completeByCensus(aHead, aBody, aIn, aLegit, aRule, aReq, aFamily, aPkgKey, aPrimary,
                aTarget, aPrefix, aNotes, null);
    }


    /** As above; a TOGGLE parses at its source's path, so its includes resolve there. */
    static String completeByCensus(String aHead, String aBody, Inputs aIn,
            RouteCoverageCensus.Legitimacy aLegit, Rule aRule, Request aReq, String aFamily,
            String aPkgKey, String aPrimary, List<String> aTarget, String aPrefix,
            StringBuilder aNotes, @Nullable String aSourceRel)
    {
        Map<String, Map<String, Rule>> family = aIn.packages().get(aFamily);
        if (family == null || scansNames(aRule))
        {
            return aBody; // WR-FIX5 (vvv) / RC-C9: no completion for a cursor rule
        }
        ScenarioReqColumnCensus census = new ScenarioReqColumnCensus(f -> aIn.packages().get(f),
                ref -> aIn.store().provider(ref));
        RuleTestScenario parsed;
        String rel = aSourceRel != null ? aSourceRel : aFamily + "/" + aReq.rule() + "/route.cdt";
        try
        {
            // XL-WRFIX4 LOW-2: with the suites' sidecar resolver (#library-include, e.g.
            // CDISC-AD0200-invalid-ADSL-include.cdt), as the guard parses; a failure refuses
            Path suites = CorpusPaths.moduleDir()
                    .resolve("src/test/resources/net/cumba/corej/core/ruletestsuites");
            parsed = net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt.parse(aHead + aBody, rel,
                    Files.isDirectory(suites)
                            ? SidecarResolver.rootedAt(suites).includeResolver(suites.resolve(rel))
                            : null);
        }
        catch (IOException | RuntimeException e)
        {
            throw new Refused("plan A's census cannot read the written file (" + e.getMessage()
                    + "): its completeness cannot be checked", e);
        }
        Set<String> keep = untouchable(aReq, aRule);
        Set<String> own = ownNames(aTarget, aPrimary, aPrimary);
        own.addAll(routeColumns(aRule, aReq.rule(), aPrefix));
        RuleReadSurface gate = surface(aRule, aLegit, aPkgKey, aPrimary);
        String body = aBody;
        for (ScenarioReqColumnCensus.Block b : census.blocks(rel, aFamily, parsed))
        {
            String block = blockNamed(body, b.dataset());
            if (block == null)
            {
                continue;
            }
            Typer typer = typer(aIn, aLegit, aRule, aPkgKey, block, b.code(), b.primary(), body);
            int rows = rowsOf(body, block);
            List<String> added = new ArrayList<>();
            for (ScenarioReqColumnCensus.Gap g : b.gaps())
            {
                for (String missing : g.missing())
                {
                    String m = missing.replace("xx", "01").replace("zz", "01");
                    String u = m.toUpperCase(Locale.ROOT);
                    // XL-WRFIX4 LOW-3: a template target (TRTxxP) owns its expansion (TRT01P)
                    boolean mine = own.contains(u) || own.contains(missing)
                            || own.stream().anyMatch(r -> RouteCoverageCensus.isWildcardName(r)
                                    && RouteCoverageCensus.matches(r, u));
                    if (!m.equals(u) || keep.contains(b.dataset() + "." + u)
                            || (b.primary() && mine) || noneListed(gate, block, b.primary(), u))
                    {
                        continue; // a template left, or the route's own column
                    }
                    List<String> cells = new ArrayList<>();
                    for (int i = 0; i < Math.max(1, rows); i++)
                    {
                        cells.add(typer.completionCell(u));
                    }
                    String next = CdtText.addEach(body, block, typer.colLine(u), cells);
                    if (next != null)
                    {
                        body = next;
                        added.add(u);
                    }
                }
            }
            if (!added.isEmpty())
            {
                aNotes.append(b.dataset()).append(" completed by plan A's census ").append(added)
                        .append('\n');
            }
        }
        return body;
    }


    /** The sentence of a cursor rule's admission row (RC-C9). */
    static String admissionSentence(String aRule)
    {
        return "RC-C9: " + aRule + " reads the variable cursor / scans names; an added column is an"
                + " added evaluation";
    }


    /**
     * WR-FIX5 (vvv): the plan A admission rows ({@code registers/scenario-minimal-admitted.tsv}:
     * key, identity, MINIMAL-BY-DESIGN, sentence) of a cursor rule's written file - one per block
     * and set whose missing Required / Expected names the rule does not read, as plan A's own
     * census computes them ({@code key(kind)}, {@code identity(unread)}); the read gaps get their
     * COLUMN-WALK absent-route rows at landing. Empty for any other rule.
     */
    static List<String> admissionRows(String aText, Inputs aIn, Rule aRule, String aRuleId,
            String aFamily, String aRel)
    {
        List<String> out = new ArrayList<>();
        if (!scansNames(aRule) || aIn.packages().get(aFamily) == null)
        {
            return out;
        }
        ScenarioReqColumnCensus census = new ScenarioReqColumnCensus(f -> aIn.packages().get(f),
                ref -> aIn.store().provider(ref));
        for (ScenarioReqColumnCensus.Block b : census.blocks(aRel, aFamily,
                parseForCensus(aText, aRel)))
        {
            for (ScenarioReqColumnCensus.Gap g : b.gaps())
            {
                if (!g.unread().isEmpty())
                {
                    out.add(String.join("\t", b.key(g.kind()), b.identity(g.unread()),
                            "MINIMAL-BY-DESIGN", admissionSentence(aRuleId)));
                }
            }
        }
        return out;
    }


    /** A written text parsed as plan A's guard parses it (the suites' sidecar resolver). */
    static RuleTestScenario parseForCensus(String aText, String aRel)
    {
        try
        {
            Path suites = CorpusPaths.moduleDir()
                    .resolve("src/test/resources/net/cumba/corej/core/ruletestsuites");
            return net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt.parse(aText, aRel,
                    Files.isDirectory(suites)
                            ? SidecarResolver.rootedAt(suites).includeResolver(suites.resolve(aRel))
                            : null);
        }
        catch (IOException | RuntimeException e)
        {
            throw new Refused("plan A's census cannot read the written file (" + e.getMessage()
                    + "): its completeness cannot be checked", e);
        }
    }


    /** The block of a text whose name is the dataset's (any case), or null. */
    private static @Nullable String blockNamed(String aText, String aDataset)
    {
        for (CdtText.Block b : CdtText.blocks(CdtText.lines(aText)))
        {
            if (b.name().equalsIgnoreCase(aDataset))
            {
                return b.name();
            }
        }
        return null;
    }


    /**
     * LF-WRFIX4 L-3: after a varied --STDTC (or --ENDTC) the pair stays ordered per row - an end
     * before its start takes the start.
     */
    static String startBeforeEnd(String aText, String aBlock, String aVaried)
    {
        if (!aVaried.endsWith("STDTC") && !aVaried.endsWith("ENDTC"))
        {
            return aText;
        }
        String stem = aVaried.substring(0, aVaried.length() - 5);
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, aBlock);
        if (b == null)
        {
            return aText;
        }
        List<String> cols = CdtText.columns(lines, b).stream().map(c -> c.toUpperCase(Locale.ROOT))
                .toList();
        int st = cols.indexOf(stem + "STDTC");
        int en = cols.indexOf(stem + "ENDTC");
        if (st < 0 || en < 0)
        {
            return aText;
        }
        boolean changed = false;
        for (int r : b.rows())
        {
            List<String> c = new ArrayList<>(CdtText.cells(lines.get(r)));
            if (Math.max(st, en) < c.size() && !c.get(st).isEmpty() && !c.get(en).isEmpty()
                    && c.get(en).compareTo(c.get(st)) < 0)
            {
                c.set(en, c.get(st));
                lines.set(r, String.join(" | ", c));
                markRewritten(aBlock, cols.get(en));
                changed = true;
            }
        }
        return changed ? String.join("\n", lines) : aText;
    }


    /** The number of data rows of a block (0 without it). */
    static int rowsOf(String aText, String aBlock)
    {
        CdtText.Block b = CdtText.block(CdtText.lines(aText), aBlock);
        return b == null ? 0 : b.rows().size();
    }


    /**
     * The names the rule groups or keys by: the references inside a {@code group=}, {@code by=},
     * {@code keys=} or {@code within=} argument of any Check root or binding ({@code --} resolved),
     * upper case.
     */
    static Set<String> groupedNames(Rule aRule, String aPrefix)
    {
        Set<String> out = new TreeSet<>();
        List<Expr> walk = new ArrayList<>(PresenceFold.roots(aRule));
        if (aRule.getCompiledBindings() != null)
        {
            aRule.getCompiledBindings().forEach(b -> walk.add(b.expression()));
        }
        walk.forEach(e -> collectGrouped(e, false, out));
        Set<String> resolved = new TreeSet<>();
        out.forEach(n -> resolved.add(PresenceFold.resolved(n, aPrefix).toUpperCase(Locale.ROOT)));
        return resolved;
    }


    private static void collectGrouped(Expr aExpr, boolean aInGroup, Set<String> aOut)
    {
        switch (aExpr)
        {
        case Expr.Call c ->
        {
            c.args().forEach(x -> collectGrouped(x, aInGroup, aOut));
            c.kwargs().forEach((k, v) -> collectGrouped(v,
                    aInGroup || Set.of("group", "by", "keys", "within").contains(k), aOut));
        }
        case Expr.Ref r ->
        {
            if (aInGroup)
            {
                aOut.add(r.name());
            }
        }
        case Expr.Binary b ->
        {
            collectGrouped(b.left(), aInGroup, aOut);
            collectGrouped(b.right(), aInGroup, aOut);
        }
        case Expr.And a -> a.parts().forEach(x -> collectGrouped(x, aInGroup, aOut));
        case Expr.Or o -> o.parts().forEach(x -> collectGrouped(x, aInGroup, aOut));
        case Expr.Not n -> collectGrouped(n.inner(), aInGroup, aOut);
        case Expr.Lit l ->
        {
            if (l.value() instanceof List<?> list)
            {
                list.forEach(x ->
                {
                    if (x instanceof Expr e)
                    {
                        collectGrouped(e, aInGroup, aOut);
                    }
                    else if (aInGroup && x instanceof String name)
                    {
                        aOut.add(name);
                    }
                });
            }
        }
        }
    }


    /** The qualified names completion leaves alone: the declared / target ones and the routes. */
    static Set<String> untouchable(Request aReq, Rule aRule)
    {
        Set<String> out = new TreeSet<>(declaredAbsent(aReq));
        out.addAll(qualifiedRouteColumns(aRule, aReq.rule()));
        return out;
    }


    /** Whether a block carries the column with a populated cell on some row. */
    static boolean populated(List<String> aLines, CdtText.Block aBlock, String aColumn)
    {
        List<String> cols = CdtText.columns(aLines, aBlock);
        int at = -1;
        for (int i = 0; i < cols.size(); i++)
        {
            if (cols.get(i).equalsIgnoreCase(aColumn))
            {
                at = i;
            }
        }
        if (at < 0)
        {
            return false;
        }
        for (int r : aBlock.rows())
        {
            List<String> c = CdtText.cells(aLines.get(r));
            if (at < c.size() && !c.get(at).isEmpty())
            {
                return true;
            }
        }
        return false;
    }


    /**
     * The qualified {@code DS.COL} names completion never adds: those a request declares ABSENT,
     * and the target's own qualified members (LF-WRFIX4 H-1: FDA-SD1205's DOT DM.RFXSTDTC ABSENT
     * was re-added, Exp in DM), upper case.
     */
    static Set<String> declaredAbsent(Request aReq)
    {
        Set<String> out = new TreeSet<>();
        for (String m : aReq.subject().split("\\+", -1))
        {
            if (m.indexOf('.') > 0)
            {
                out.add(m.trim().toUpperCase(Locale.ROOT));
            }
        }
        for (With w : aReq.with())
        {
            if (w.state() == Declared.ABSENT && w.subject().contains("."))
            {
                out.add(w.subject().toUpperCase(Locale.ROOT));
            }
        }
        return out;
    }


    /** A blank subject (or pool) cell of a block that carries only that one filled. */
    private static String onlyOne(String aText, List<String> aLines, CdtText.Block aBlock, int aAt,
            String aFill, StringBuilder aNotes)
    {
        boolean changed = false;
        for (int r : aBlock.rows())
        {
            List<String> c = new ArrayList<>(CdtText.cells(aLines.get(r)));
            if (aAt < c.size() && c.get(aAt).isEmpty())
            {
                c.set(aAt, aFill);
                aLines.set(r, String.join(" | ", c));
                changed = true;
            }
        }
        if (changed)
        {
            aNotes.append("a blank USUBJID / POOLID filled: every SEND record names one\n");
            markRewritten(aBlock.name(), CdtText.columns(aLines, aBlock).get(aAt));
        }
        return changed ? String.join("\n", aLines) : aText;
    }


    /**
     * Identical primary rows (two copies of the writer's fillers) are a duplicate record real data
     * does not have: a later row's first filler cell of a non-route, non-key column is numbered.
     */
    static String distinctRows(String aText, String aPrimary, Set<String> aRoutes,
            StringBuilder aNotes)
    {
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, aPrimary);
        if (b == null)
        {
            return aText;
        }
        List<String> cols = CdtText.columns(lines, b).stream().map(c -> c.toUpperCase(Locale.ROOT))
                .toList();
        Set<String> keys = Set.of("STUDYID", "DOMAIN", "RDOMAIN", "USUBJID", "POOLID");
        Set<String> seen = new java.util.HashSet<>();
        boolean changed = false;
        for (int n = 0; n < b.rows().size(); n++)
        {
            int r = b.rows().get(n);
            if (seen.add(lines.get(r).trim()))
            {
                continue;
            }
            List<String> c = new ArrayList<>(CdtText.cells(lines.get(r)));
            for (int i = 0; i < c.size() && i < cols.size(); i++)
            {
                if (VALUE.equals(c.get(i)) && !keys.contains(cols.get(i))
                        && !aRoutes.contains(cols.get(i)))
                {
                    c.set(i, VALUE + (n + 1));
                    markRewritten(aPrimary, cols.get(i));
                    lines.set(r, String.join(" | ", c));
                    seen.add(lines.get(r).trim());
                    changed = true;
                    break;
                }
            }
        }
        if (changed)
        {
            aNotes.append("identical filler rows made distinct\n");
        }
        return changed ? String.join("\n", lines) : aText;
    }


    /**
     * WR-FIX2 (ii): each recorded state against the written file (every member's column present or
     * not, a qualified one in its block). A default ABSENT the gate or completion required is
     * recorded PRESENT with why; a target, declared or mandatory state the file contradicts is a
     * writer failure.
     */
    static void reconcile(Map<String, String> aStates, String aText, List<Subject> aSubjects,
            Subject aTarget, String aPrefix, String aPrimary, Set<String> aMates)
    {
        List<String> lines = CdtText.lines(aText);
        List<Subject> all = new ArrayList<>(aSubjects);
        if (all.stream().noneMatch(x -> x.key().equals(aTarget.key())))
        {
            all.add(aTarget);
        }
        for (Subject o : all)
        {
            String recorded = aStates.get(o.key());
            if (recorded == null || o.kind() == Kind.PAT || o.kind() == Kind.CMP)
            {
                continue;
            }
            boolean present = true;
            for (String m : RouteCoverageCensus.resolve(o.members(), aPrefix))
            {
                ScopeVariableEntry e = ScopeVariableEntry.parse(m);
                String ds = e.isQualified() && e.qualifier() != null ? e.qualifier() : aPrimary;
                String var = e.isQualified() ? e.variable() : m;
                CdtText.Block b = CdtText.block(lines, ds);
                present &= b != null
                        && CdtText.columns(lines, b).stream().anyMatch(var::equalsIgnoreCase);
            }
            String actual = present ? "PRESENT" : "ABSENT";
            if (recorded.startsWith(actual) || (recorded.startsWith("EMPTY") && present))
            {
                continue;
            }
            if (recorded.endsWith("(default)") || aMates.contains(o.key()))
            {
                aStates.put(o.key(),
                        actual + (present ? " (gate / completion required)" : " (default)"));
                continue;
            }
            throw new Refused("the worksheet's state of " + o.subject() + " is " + recorded
                    + ", the written file has it " + actual + " (WR-FIX2 (ii))");
        }
    }


    /**
     * WR-FIX2 (jj): a BUILD byte-identical, apart from its notes, pins and verdict, to a scenario
     * the rule already has adds no evidence and is refused.
     */
    static void duplicate(String aText, Inputs aIn, String aRule, Function<String, String> aTexts)
    {
        String mine = evidence(aText);
        for (ScenarioIn x : aIn.scenarios())
        {
            if (!aRule.equals(x.scenario().getCoreId()))
            {
                continue;
            }
            String theirs;
            try
            {
                theirs = aTexts.apply(x.file());
            }
            catch (RuntimeException e)
            {
                continue;
            }
            if (theirs != null && evidence(theirs).equals(mine))
            {
                throw new Refused("DUPLICATE: the BUILD is byte-identical, apart from its notes,"
                        + " to " + x.file() + ", so it adds no evidence");
            }
        }
    }


    /** A text without notes, pins, comments, verdict or blank lines. */
    static String evidence(String aText)
    {
        StringBuilder b = new StringBuilder();
        for (String l : CdtText.lines(aText))
        {
            String t = l.strip();
            if (t.isEmpty() || t.startsWith("#note") || t.startsWith("#expect")
                    || (t.startsWith("#") && !t.startsWith("#test") && !t.startsWith("#library")
                            && !t.startsWith("#define") && !t.startsWith("#runLevel")))
            {
                continue;
            }
            b.append(t.startsWith("#test ") ? t.replaceAll(" expect=\\S+", "") : t).append('\n');
        }
        return b.toString();
    }


    /** Whether a text carries a member's column (a qualified one in its own block). */
    static boolean columnIn(String aText, String aMember, String aPrimary)
    {
        ScopeVariableEntry e = ScopeVariableEntry.parse(aMember);
        String ds = e.isQualified() && e.qualifier() != null ? e.qualifier() : aPrimary;
        String var = e.isQualified() ? e.variable() : aMember;
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, ds);
        return b != null && CdtText.columns(lines, b).stream().anyMatch(var::equalsIgnoreCase);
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

        private final Function<String, @Nullable String> preferred;

        /** The date a completed ISO date column carries: the file's own first, else ISO_DATE. */
        private String isoDate = ISO_DATE;

        /** A codelisted column's terms in the bound CT (sorted), empty when none. */
        private Function<String, List<String>> allTerms = n -> List.of();

        Typer(Set<String> aNumeric, Function<String, @Nullable String> aStoreType, boolean aAdam,
                @Nullable String aDomain, @Nullable String aRdomain)
        {
            this(aNumeric, aStoreType, aAdam, aDomain, aRdomain, n -> null);
        }


        Typer(Set<String> aNumeric, Function<String, @Nullable String> aStoreType, boolean aAdam,
                @Nullable String aDomain, @Nullable String aRdomain,
                Function<String, @Nullable String> aPreferred)
        {
            numeric = aNumeric;
            storeType = aStoreType;
            adam = aAdam;
            domain = aDomain;
            rdomain = aRdomain;
            preferred = aPreferred;
        }


        /** The realistic value of a character column (a CT term, an IG example's), or null. */
        @Nullable
        String preferredOf(String aName)
        {
            return preferred.apply(aName.toUpperCase(Locale.ROOT));
        }


        boolean num(String aName)
        {
            String n = aName.toUpperCase(Locale.ROOT);
            if (numeric.contains(n)
                    || (domain != null && n.equals(RouteCoverageCensus.prefixOf(domain) + "SEQ")))
            {
                // WR-FIX4 (bbb): a dataset's own --SEQ is a number even where the store serves no
                // type for the dataset (FDA-SD1453: DISEQ was Char X); sequences() numbers it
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
            if (domain != null && (n.equals(RouteCoverageCensus.prefixOf(domain) + "STAT")
                    || n.equals(RouteCoverageCensus.prefixOf(domain) + "REASND")))
            {
                // WR-FIX4 (iii): a completed status / reason-not-done is blank - "NOT DONE" beside
                // a result is a contradiction real data does not carry (CDISC-SEND-0367 PYSTAT)
                return "";
            }
            if (n.endsWith("DTC"))
            {
                return isoDate; // WR-FIX4: the file's own first date, so dates stay consistent
            }
            String iso = isoDurationOrTime(n);
            if (iso != null)
            {
                return iso;
            }
            // WR-FIX2 (cc): a codelisted column a CT term of the bound package, else the IG
            // example's value for the column - never the filler where either exists
            String real = preferred.apply(n);
            if (real != null)
            {
                return real;
            }
            String typed = realistic(n, domain);
            if (typed != null)
            {
                return typed;
            }
            return n.endsWith("FL") ? "Y" : VALUE;
        }


        /**
         * A completion cell (LF-WRFIX4 L-1): as {@link #cell}, but DM's conditionally-null Expected
         * columns stay blank - ARMNRS / ACTARMUD beside a populated ARMCD, DTHFL / DTHDTC for a
         * living subject (a route that needs them sets them itself).
         */
        String completionCell(String aName)
        {
            String n = aName.toUpperCase(Locale.ROOT);
            if ("DM".equals(domain) && Set.of("ARMNRS", "ACTARMUD", "DTHFL", "DTHDTC").contains(n))
            {
                typed.add(n);
                return "";
            }
            return cell(aName);
        }

        /** Suffix (after the domain prefix) or full name to a realistic value (WR-FIX5 (6)). */
        private static final Map<String, String> REALISTIC = Map.ofEntries(
                Map.entry("TERM", "HEADACHE"), Map.entry("DECOD", "HEADACHE"),
                Map.entry("BODSYS", "NERVOUS SYSTEM DISORDERS"),
                Map.entry("SOC", "NERVOUS SYSTEM DISORDERS"), Map.entry("ORRES", "NORMAL"),
                Map.entry("STRESC", "NORMAL"), Map.entry("TPT", "PREDOSE"),
                Map.entry("CAT", "GENERAL"), Map.entry("SCAT", "GENERAL"), Map.entry("SPID", "1"),
                Map.entry("GRPID", "1"), Map.entry("REFID", "1"), Map.entry("LNKID", "1"),
                Map.entry("NAM", "CENTRAL LABORATORY"), Map.entry("POS", "SUPINE"),
                Map.entry("TRT", "PLACEBO"), Map.entry("DOSFRM", "TABLET"),
                Map.entry("ROUTE", "ORAL"), Map.entry("DOSU", "mg"), Map.entry("VISIT", "VISIT 1"),
                Map.entry("EPOCH", "TREATMENT"), Map.entry("ARM", "PLACEBO"),
                Map.entry("ACTARM", "PLACEBO"), Map.entry("ARMCD", "PBO"),
                Map.entry("ACTARMCD", "PBO"), Map.entry("COUNTRY", "USA"),
                Map.entry("SITEID", "001"), Map.entry("SUBJID", "001"), Map.entry("INVID", "001"),
                Map.entry("INVNAM", "SMITH"), Map.entry("RACE", "WHITE"),
                Map.entry("ETHNIC", "NOT HISPANIC OR LATINO"), Map.entry("SEX", "F"),
                Map.entry("AGEU", "YEARS"), Map.entry("SPECIES", "RAT"),
                Map.entry("STRAIN", "SPRAGUE-DAWLEY"), Map.entry("SETCD", "1"));

        /**
         * WR-FIX5 (6): a realistic value for an unbound Char column the CT and the IG example leave
         * open, by its name (whole, or after the dataset's prefix), or null (the filler then).
         */
        static @Nullable String realistic(String aName, @Nullable String aDomain)
        {
            String n = aName.toUpperCase(Locale.ROOT);
            if (REALISTIC.containsKey(n))
            {
                return REALISTIC.get(n);
            }
            String prefix = aDomain == null ? null : RouteCoverageCensus.prefixOf(aDomain);
            if (prefix != null && n.startsWith(prefix) && n.length() > prefix.length())
            {
                return REALISTIC.get(n.substring(prefix.length()));
            }
            return null;
        }


        @Nullable
        String storeTypeOf(String aName)
        {
            return storeType.apply(aName.toUpperCase(Locale.ROOT));
        }


        /**
         * Varied realistic values for a grouped column (WR-FIX4 (lll), RV-WRFIX4 M-4), each in the
         * column's own format: 1..n for a number, the bound codelist's terms in turn, ISO 8601
         * dates a day apart for a --DTC, ISO durations an hour / a day apart for --ELTM / --DUR /
         * the intervals, Y / N for a flag, else X1..Xn.
         */
        List<String> varied(String aName, int aRows)
        {
            String n = aName.toUpperCase(Locale.ROOT);
            typed.add(n);
            List<String> terms = num(n) ? List.of() : allTerms.apply(n);
            List<String> out = new ArrayList<>();
            for (int i = 0; i < Math.max(1, aRows); i++)
            {
                out.add(variant(n, terms, i));
            }
            return out;
        }


        /** The flags the IGs allow only "Y" or null (baseline, last-observation, derived, ADaM). */
        static boolean yOrNull(String aName)
        {
            return aName.endsWith("BLFL") || aName.endsWith("LOBXFL") || aName.endsWith("DRVFL")
                    || aName.equals("ABLFL") || aName.matches("ANL\\d{2}FL");
        }


        private String variant(String aName, List<String> aTerms, int aIndex)
        {
            if (num(aName))
            {
                return String.valueOf(aIndex + 1);
            }
            if (aName.endsWith("FL") && yOrNull(aName))
            {
                // LF-WRFIX4 L-2: a Y-or-null flag is Y or blank, never N
                return aIndex % 2 == 0 ? "Y" : "";
            }
            if (aName.endsWith("FL") && aTerms.containsAll(List.of("Y", "N")))
            {
                return aIndex % 2 == 0 ? "Y" : "N"; // an NY list: Y / N only
            }
            if (!aTerms.isEmpty())
            {
                return aTerms.get(aIndex % aTerms.size());
            }
            if (aName.endsWith("DTC"))
            {
                java.time.LocalDate d = java.time.LocalDate.parse(isoDate.length() >= 10
                        && isoDate.substring(0, 10).matches("\\d{4}-\\d{2}-\\d{2}")
                                ? isoDate.substring(0, 10)
                                : ISO_DATE);
                return d.plusDays(aIndex).toString();
            }
            String iso = isoDurationOrTime(aName);
            if (iso != null)
            {
                return aName.endsWith("TIM")
                        ? String.format(Locale.ROOT, "%02d:00", 10 + aIndex % 12)
                        : aName.endsWith("ELTM") ? "PT" + (aIndex + 1) + "H"
                                : iso.replace("1", String.valueOf(aIndex + 1));
            }
            if (aName.endsWith("FL"))
            {
                return aIndex % 2 == 0 ? "Y" : "N";
            }
            return VALUE + (aIndex + 1);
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

    /**
     * The ISO 8601 cell of a character duration or time variable (WR-FIX2 (u)), by the IG's format:
     * {@code --ELTM} (planned elapsed time) {@code PT1H}; {@code --DUR} (duration) {@code P1D};
     * {@code --EVLINT}, {@code --STINT}, {@code --ENINT} (intervals relative to a reference)
     * {@code -P1D}; a CDASH time field ({@code --TIM}) {@code 10:00}; else null.
     *
     * @param aName
     *            the variable, upper case
     * @return the cell, or null
     */
    static @Nullable String isoDurationOrTime(String aName)
    {
        if (aName.endsWith("ELTM"))
        {
            return "PT1H";
        }
        if (aName.endsWith("DUR"))
        {
            return "P1D";
        }
        if (aName.endsWith("EVLINT") || aName.endsWith("STINT") || aName.endsWith("ENINT"))
        {
            return "-P1D";
        }
        return aName.endsWith("TIM") ? "10:00" : null;
    }


    /**
     * Repeats a primary data row (WR-FIX2 (t), {@code <n>[:<k>]}): row n (1-based) copied verbatim
     * k times right after itself, so the rule's other keys are shared and the derivation varies
     * only what it needs; the dataset's own {@code --SEQ} is renumbered past the block's highest
     * value unless the rule reads it (a route column), and the worksheet records it.
     */
    static String repeatRow(String aText, String aPrimary, String aSpec, Set<String> aRoutes,
            String aPrefix, StringBuilder aNotes)
    {
        String[] f = aSpec.split(":", -1);
        int n;
        int k;
        try
        {
            n = Integer.parseInt(f[0].trim());
            k = f.length > 1 ? Integer.parseInt(f[1].trim()) : 1;
        }
        catch (NumberFormatException e)
        {
            throw new Refused("--repeat-row expects <n>[:<k>], got " + aSpec, e);
        }
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, aPrimary);
        if (b == null || n < 1 || n > b.rows().size() || k < 1 || f.length > 2)
        {
            throw new Refused("--repeat-row " + aSpec + ": the " + aPrimary + " block has "
                    + (b == null ? 0 : b.rows().size()) + " data rows (n 1-based, k >= 1)");
        }
        String row = lines.get(b.rows().get(n - 1));
        if (row.trim().equals(CdtText.ALL_MISSING))
        {
            throw new Refused("--repeat-row " + aSpec + ": row " + n + " is the all-missing row");
        }
        List<String> cols = CdtText.columns(lines, b);
        String seq = aPrefix + "SEQ";
        int at = -1;
        for (int i = 0; i < cols.size(); i++)
        {
            if (cols.get(i).equalsIgnoreCase(seq) && !aPrefix.isEmpty()
                    && !aRoutes.contains(seq.toUpperCase(Locale.ROOT)))
            {
                at = i;
            }
        }
        long next = 0;
        if (at >= 0)
        {
            for (int r : b.rows())
            {
                List<String> cells = CdtText.cells(lines.get(r));
                try
                {
                    next = Math.max(next, Long.parseLong(cells.get(at)));
                }
                catch (NumberFormatException | IndexOutOfBoundsException e)
                {
                    next = Math.max(next, 0);
                }
            }
        }
        List<String> copies = new ArrayList<>();
        List<String> renumbered = new ArrayList<>();
        for (int c = 0; c < k; c++)
        {
            if (at >= 0)
            {
                List<String> cells = new ArrayList<>(CdtText.cells(row));
                cells.set(at, String.valueOf(++next));
                renumbered.add(String.valueOf(next));
                copies.add(String.join(" | ", cells));
            }
            else
            {
                copies.add(row);
            }
        }
        lines.addAll(b.rows().get(n - 1) + 1, copies);
        if (at >= 0)
        {
            markRewritten(aPrimary, seq);
        }
        aNotes.append("repeated ").append(aPrimary).append(" row ").append(n).append(" x").append(k)
                .append(" (verbatim")
                .append(at >= 0 ? ", " + seq.toUpperCase(Locale.ROOT) + " renumbered " + renumbered
                        : "")
                .append("; the derivation varies only what it needs)\n");
        return String.join("\n", lines);
    }


    /**
     * The WR-FIX2 edits of a BUILD, after its completion: repeated rows, added rows, set cells —
     * never a cell of the target subject (its state is the route; co-subject states are
     * {@code --with}'s), a missing route column never added, a numeric column only a number, a
     * codelisted column only a term of the CT packages the header binds. Each is recorded in the
     * worksheet; the state-vector check then runs on the result.
     */
    static String edits(String aText, Request aReq, Inputs aIn,
            RouteCoverageCensus.Legitimacy aLegit, Rule aRule, Subject aTarget,
            List<String> aResolved, String aPrimary, String aPrefix, String aPkgKey, String aHeader,
            StringBuilder aNotes)
    {
        Edits e = aReq.edits();
        if (e.isEmpty())
        {
            return aText;
        }
        String text = aText;
        Set<String> routes = routeColumns(aRule, aReq.rule(), aPrefix);
        for (String spec : e.repeats())
        {
            text = repeatRow(text, aPrimary, spec, routes, aPrefix, aNotes);
        }
        List<String> ct = new ArrayList<>(e.ct());
        for (String f : aHeader.trim().split("\\s+", -1))
        {
            if (f.startsWith("ct="))
            {
                ct.add(f.substring("ct=".length()));
            }
        }
        // a hermetic #library binds no CT: a BUILD that binds one switches to #library-ref
        // (WR-FIX2 (xx), build())
        Set<String> target = new TreeSet<>();
        for (String m : aResolved)
        {
            ScopeVariableEntry x = ScopeVariableEntry.parse(m);
            String ds = x.isQualified() && x.qualifier() != null ? x.qualifier() : aPrimary;
            String var = x.isQualified() ? x.variable()
                    : aTarget.kind() == Kind.PAT ? Objects.requireNonNullElse(concrete(m), m) : m;
            target.add((ds + "." + var).toUpperCase(Locale.ROOT));
        }
        for (String spec : e.addRows())
        {
            int colon = spec.indexOf(':');
            if (colon <= 0)
            {
                throw new Refused("--add-row expects <DS> <col>=<value>,..., got " + spec);
            }
            String ds = spec.substring(0, colon).trim();
            Map<String, String> cells = new LinkedHashMap<>();
            for (String kv : spec.substring(colon + 1).split(",", -1))
            {
                int eq = kv.indexOf('=');
                if (eq <= 0)
                {
                    throw new Refused("--add-row " + spec + ": not <col>=<value>: " + kv);
                }
                cells.put(kv.substring(0, eq).trim().toUpperCase(Locale.ROOT),
                        kv.substring(eq + 1).trim());
            }
            text = addRow(text, ds, cells, target, aIn, aLegit, aPkgKey, aRule, aPrimary, ct,
                    aNotes);
        }
        Set<String> cited = new TreeSet<>();
        e.cites().keySet().forEach(k -> cited.add(k.toUpperCase(Locale.ROOT)));
        for (String col : cited)
        {
            text = addCited(text, col, routes, aRule, aReq.rule(), aIn, aLegit, aPkgKey, aPrimary,
                    aNotes);
        }
        for (String spec : e.sets())
        {
            text = setCell(text, spec, target, routes, aIn, aLegit, aPkgKey, aRule, aPrimary,
                    aReq.rule(), ct, aNotes, cited);
        }
        Cells cells = CELLS.get();
        if (cells != null)
        {
            for (Deferred d : cells.deferred)
            {
                if (!clinicalClassificationTerm(text, d.dataset(), d.column(), d.value(), d.rows(),
                        aIn, aPkgKey, ct))
                {
                    checkValue(d.dataset(), d.column(), d.value(), d.num(), aIn, aPkgKey, ct);
                }
            }
            cells.deferred.clear();
        }
        return text;
    }


    /** Whether the rule's Check or bindings read the Define-XML key variables. */
    static boolean readsDefineKeys(Rule aRule)
    {
        StringBuilder b = new StringBuilder();
        PresenceFold.roots(aRule).forEach(b::append);
        if (aRule.getCompiledBindings() != null)
        {
            aRule.getCompiledBindings().forEach(x -> b.append(x.expression()));
        }
        return b.toString().toLowerCase(Locale.ROOT).contains("define_key");
    }


    /** The text with its route clause extended by the accepted fills (FOLD-WRFIX5 LOW-2). */
    static String noteAccepted(String aText, List<String> aAccepted)
    {
        List<String> lines = new ArrayList<>(CdtText.lines(aText));
        for (int i = 0; i < lines.size(); i++)
        {
            String l = lines.get(i);
            if (l.startsWith("#note \"route: ") && l.endsWith("\""))
            {
                lines.set(i, l.substring(0, l.length() - 1) + "; fill accepted: "
                        + String.join("; ", aAccepted).replace('"', '\'') + "\"");
                break;
            }
        }
        return String.join("\n", lines);
    }


    /** Records the rows of a column an edit authored (FOLD-WRFIX5 M-3). */
    static void authored(String aBlock, String aColumn, List<Integer> aRows)
    {
        Cells c = CELLS.get();
        if (c != null)
        {
            c.authoredRows.computeIfAbsent((aBlock + "." + aColumn).toUpperCase(Locale.ROOT),
                    k -> new TreeSet<>()).addAll(aRows);
        }
    }


    /** Records a column a writer pass rewrote (WR-FIX5 (rrr)). */
    static void markRewritten(String aBlock, String aColumn)
    {
        Cells c = CELLS.get();
        if (c != null)
        {
            c.rewritten.add((aBlock + "." + aColumn).toUpperCase(Locale.ROOT));
        }
    }

    /** The sources through which plan A's read surface says the compiled Check reads a column. */
    private static final Set<RuleReadSurface.Source> CHECK_READS = Set.of(
            RuleReadSurface.Source.CHECK, RuleReadSurface.Source.PRECONDITION,
            RuleReadSurface.Source.BINDING, RuleReadSurface.Source.PRESENCE,
            RuleReadSurface.Source.FOREIGN, RuleReadSurface.Source.GROUP_KEY,
            RuleReadSurface.Source.MATCH_KEY, RuleReadSurface.Source.GROUPING,
            // LF-WRFIX5 LOW-1: the pattern-only sources - a ${} name and a computed find_vars
            // argument (COMPUTED), a foreign -- name without a prefix (WILDCARD)
            RuleReadSurface.Source.COMPUTED, RuleReadSurface.Source.WILDCARD);

    /** The sources of a read that the compiled Check decides on (LF-WRFIX5 LOW-1). */
    static Set<RuleReadSurface.Source> checkReads(Set<RuleReadSurface.Source> aSources)
    {
        Set<RuleReadSurface.Source> out = new TreeSet<>(aSources);
        out.retainAll(CHECK_READS);
        return out;
    }


    /**
     * WR-FIX5 (rrr) - COREJ-ADAM-1003 (a completed DESEQ matched by a cursor), COREJ-CDASH-0801 /
     * 3087 / 3434 (a gate --YN=N), 0823 (CMSTDAT UN-MAR-2020, DM.RFICDAT 15-JAN-2020): the columns
     * the compiled Check reads (plan A's read surface; every column for a cursor rule) whose values
     * are the writer's own fill - a column the base / source / IG-base block did not bring, or a
     * writer pass rewrote - and that no edit authors ({@code --set}, {@code --add-row},
     * {@code value=} on the target). Each is listed; one neither authored nor accepted
     * ({@code --accept-fill <DS>.<COL>=<reason>}) refuses the write.
     *
     * @return the worksheet lines
     */
    static List<String> fillsTheCheckReads(Request aReq, Written aW, Inputs aIn, Rule aRule,
            RouteCoverageCensus.Legitimacy aLegit, Subject aSub, @Nullable String aOrigin)
    {
        Map<String, Set<String>> origin = new TreeMap<>();
        if (aOrigin != null)
        {
            List<String> ol = CdtText.lines(aOrigin);
            for (CdtText.Block b : CdtText.blocks(ol))
            {
                Set<String> o = origin.computeIfAbsent(b.name().toUpperCase(Locale.ROOT),
                        k -> new TreeSet<>());
                CdtText.columns(ol, b).forEach(c -> o.add(c.toUpperCase(Locale.ROOT)));
            }
        }
        Cells cells = CELLS.get();
        Set<String> rewritten = cells == null ? Set.of() : cells.rewritten;
        if (cells != null)
        {
            cells.origin
                    .forEach((k, v) -> origin.computeIfAbsent(k, x -> new TreeSet<>()).addAll(v));
        }
        String primary = aW.dataset().toUpperCase(Locale.ROOT);
        Map<String, Set<Integer>> authored = cells == null ? Map.of() : cells.authoredRows;
        Set<String> target = new TreeSet<>();
        String prefix = RouteCoverageCensus.prefixOf(primary);
        for (String m : RouteCoverageCensus.resolve(aSub.members(), prefix))
        {
            String u = m.toUpperCase(Locale.ROOT);
            target.add(u.indexOf('.') > 0 ? u : primary + "." + u);
        }
        Map<String, String> accepted = new TreeMap<>();
        aReq.edits().accepts().forEach((k, v) ->
        {
            if (v == null || v.isBlank())
            {
                throw new Refused("--accept-fill " + k + "=: an accepted fill names its reason");
            }
            accepted.put(k.toUpperCase(Locale.ROOT), v.trim());
        });
        Set<String> used = new TreeSet<>();
        RuleReadSurface surface = surface(aRule, aLegit, aW.pkgKey(), aW.dataset());
        boolean cursor = scansNames(aRule);
        List<String> lines = CdtText.lines(aW.text());
        List<String> out = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        for (CdtText.Block b : CdtText.blocks(lines))
        {
            String ds = b.name().toUpperCase(Locale.ROOT);
            boolean isPrimary = ds.equals(primary);
            Set<String> from = origin.getOrDefault(ds, Set.of());
            for (String c : CdtText.columns(lines, b))
            {
                String col = c.toUpperCase(Locale.ROOT);
                String key = ds + "." + col;
                if (target.contains(key) || (from.contains(col) && !rewritten.contains(key)))
                {
                    continue; // the route's own, or authored by the base / source as printed
                }
                // FOLD-WRFIX5 M-2: every read, a pattern read (TRTxxPN, *, regex, ${}, a foreign
                // --)
                // included
                Set<RuleReadSurface.Source> src = checkReads(
                        surface.view(ds, isPrimary).sourcesOf(col, null));
                boolean presenceOnly = src.equals(Set.of(RuleReadSurface.Source.PRESENCE));
                // LOW-4: a column only tested for presence decides nothing by its values - listed
                // only where the writer added it
                boolean read = (!src.isEmpty() && !(presenceOnly && from.contains(col)))
                        || (cursor && isPrimary);
                if (!read)
                {
                    continue;
                }
                String how = from.contains(col) ? "rewritten by the writer" : "the writer's fill";
                // M-3: authored per row - a partial edit leaves the other rows the writer's
                Set<Integer> rows = authored.getOrDefault(key, Set.of());
                List<Integer> fillRows = new ArrayList<>();
                for (int n = 1; n <= b.rows().size(); n++)
                {
                    if (!rows.contains(0) && !rows.contains(n))
                    {
                        fillRows.add(n);
                    }
                }
                if (fillRows.isEmpty())
                {
                    out.add("fill read by the Check: " + key + " (" + how
                            + ") - authored by an edit");
                }
                else if (accepted.containsKey(key))
                {
                    used.add(key);
                    out.add("fill read by the Check: " + key + " (" + how + ", rows " + fillRows
                            + ") - accepted: " + accepted.get(key));
                }
                else
                {
                    out.add("fill read by the Check: " + key + " (" + how + ", rows " + fillRows
                            + ") - REFUSED");
                    refused.add(key + " rows " + fillRows);
                }
            }
        }
        // FOLD-WRFIX5 M-5: a generated Define's KeySequence is the writer's fill too - where the
        // Check reads the Define keys (CDISC-CG0019 $define_key_variables) it is authored with
        // --define generate:<keys> or accepted as <DS>.KEYSEQUENCE
        if ("generate".equals(aReq.define()) && readsDefineKeys(aRule))
        {
            String key = primary + ".KEYSEQUENCE";
            if (accepted.containsKey(key))
            {
                used.add(key);
                out.add("fill read by the Check: " + key + " (the generated Define's keys) -"
                        + " accepted: " + accepted.get(key));
            }
            else
            {
                out.add("fill read by the Check: " + key
                        + " (the generated Define's keys) - REFUSED");
                refused.add(key);
            }
        }
        Set<String> unmatched = new TreeSet<>(accepted.keySet());
        unmatched.removeAll(used);
        if (!unmatched.isEmpty())
        {
            throw new Refused("--accept-fill " + unmatched + ": no listed fill the Check reads -"
                    + " a stale or mistyped accept");
        }
        if (!refused.isEmpty())
        {
            throw new Refused("FILL-DECIDES: the Check reads " + refused + " whose values are the"
                    + " writer's own fill - author them (--set / --add-row / value=) or accept them"
                    + " (--accept-fill <DS>.<COL>=<reason>)");
        }
        return out;
    }

    /** An edit's RS test code / name value, checked on the final text (WR-FIX5 (1)). */
    record Deferred(String dataset, String column, String value, List<Integer> rows, boolean num)
    {
    }

    /** Defers the check of an RS RSTESTCD / RSTEST value to the final text; false otherwise. */
    private static boolean defer(String aDataset, String aColumn, String aValue,
            List<Integer> aRows, boolean aNum)
    {
        Cells cells = CELLS.get();
        if (cells == null || !"RS".equalsIgnoreCase(aDataset)
                || !Set.of("RSTESTCD", "RSTEST").contains(aColumn.toUpperCase(Locale.ROOT)))
        {
            return false;
        }
        cells.deferred.add(new Deferred(aDataset, aColumn.toUpperCase(Locale.ROOT), aValue,
                List.copyOf(aRows), aNum));
        return true;
    }


    /** A text's directive lines ({@code #...}), joined. */
    static String headerLines(String aText)
    {
        StringBuilder b = new StringBuilder();
        for (String l : CdtText.lines(aText))
        {
            if (l.startsWith("#"))
            {
                b.append(l).append('\n');
            }
        }
        return b.toString();
    }


    /** The {@code ct=} packages a text's {@code #library-ref} line binds. */
    static List<String> ctOf(String aText)
    {
        List<String> out = new ArrayList<>();
        for (String l : CdtText.lines(aText))
        {
            if (l.startsWith("#library-ref "))
            {
                for (String f : l.trim().split("\\s+", -1))
                {
                    if (f.startsWith("ct="))
                    {
                        out.add(f.substring("ct=".length()));
                    }
                }
            }
        }
        return out;
    }

    /** The parents a SUPP-- BUILD prefers, in order, when the placed one is not defined. */
    static final List<String> SUPP_PARENTS = List.of("AE", "LB", "CM", "MH", "VS", "MI", "CL", "MA",
            "BW", "EX", "DS");

    /**
     * WR-FIX2 (dd): a SUPP-- / SQ-- BUILD on a parent the standard does not define (SENDIG has no
     * AE) moves to the first parent the package's library defines; any other dataset is kept.
     */
    static String suppParent(RouteCoverageCensus.Legitimacy aLegit, String aPkgKey, String aPlaced,
            StringBuilder aNotes)
    {
        String ds = aPlaced.toUpperCase(Locale.ROOT);
        String head = ds.startsWith("SUPP") ? "SUPP" : ds.startsWith("SQ") ? "SQ" : null;
        if (head == null || ds.length() <= head.length())
        {
            return aPlaced;
        }
        var lib = aLegit.store().library(RouteCoverageCensus.packageName(aPkgKey));
        String parent = ds.substring(head.length());
        if (!lib.known() || lib.defines(parent) || parent.startsWith("AP"))
        {
            return aPlaced;
        }
        for (String p : SUPP_PARENTS)
        {
            if (lib.defines(p))
            {
                aNotes.append("SUPP parent ").append(parent).append(" is not defined at ")
                        .append(aPkgKey).append(": built on ").append(head).append(p).append('\n');
                return head + p;
            }
        }
        throw new Refused(
                ds + ": the package " + aPkgKey + " defines none of the parents " + SUPP_PARENTS);
    }

    /**
     * The sensitivity pre-check's budget of engine runs (WR-FIX4 (zz)): every row the subject
     * reaches is tried; a budget hit is {@link Sensitivity#UNKNOWN}, never NONE.
     */
    static final int MAX_MUTATIONS = 4000;

    /** The values one row's cell is set to at most (the Check literals, blank, alternatives). */
    static final int MAX_PER_ROW = 8;

    /** The sensitivity pre-check's verdict. */
    enum Sensitivity
    {
        /** Some candidate mutation changes the I8 outcome. */
        DIFFERS,
        /** Every candidate was tried and none changes it. */
        NONE,
        /** The budget ended first: not measured. */
        UNKNOWN
    }

    /**
     * {@link #sensitivity} as a boolean ({@code DIFFERS}), for callers that need only the yes.
     *
     * @param aReq
     *            the route
     * @param aW
     *            the written scenario
     * @param aSub
     *            the target subject
     * @param aIn
     *            the census inputs
     * @param aParse
     *            the parser
     * @param aRunner
     *            the engine run
     * @return whether some mutation differs
     */
    static boolean sensitive(Request aReq, Written aW, Subject aSub, Inputs aIn,
            BiFunction<String, String, RuleTestScenario> aParse, Runner aRunner)
    {
        return sensitivity(aReq, aW, aSub, aIn, aParse, aRunner) == Sensitivity.DIFFERS;
    }


    /**
     * The sensitivity pre-check (WR-FIX2 (bb), coordinator 08:36:21Z): whether some candidate
     * mutation of the target changes the run's I8 outcome (execution state plus each finding's row
     * and level). The candidates follow plan section 3 (d) 5: {@code drop} for a pure presence
     * route or an unread {@code Any} member, else {@code set} of one member's cell on one row to
     * another value (a Check literal, blank, another row's value, a typed alternative). Only the
     * boolean leaves this method: never a finding, a count or a row, so the pins stay blind (I8),
     * as with the state check's execution state.
     */
    static Sensitivity sensitivity(Request aReq, Written aW, Subject aSub, Inputs aIn,
            BiFunction<String, String, RuleTestScenario> aParse, Runner aRunner)
    {
        Rule rule = rule(aIn, aReq.rule(), aW.pkgKey());
        String rel = aW.family() + "/" + aReq.rule() + "/" + aW.name();
        String primary = aW.dataset();
        String own = i8(aW.text(), rule, rel, aW.sidecars(), aParse, aRunner);
        RuleTestScenario parsed = aParse.apply(aW.text(), rel);
        String prefix = RouteCoverageCensus.prefixOf(ScenarioRunner.engineDomainOf(parsed));
        List<String> resolved = RouteCoverageCensus.resolve(aSub.members(), prefix);
        // drop-to-skip only for a pure presence route or an unread Any member (plan 3 (d) 5); an
        // All_Or_None group is set, never dropped: a partial group proves the gate, not the Check
        boolean presence = (aSub.kind() == Kind.ANY && aSub.unread()) || (aSub.kind() != Kind.AON
                && !aSub.reasons().isEmpty()
                && aSub.reasons().stream().allMatch(r -> r == RouteCoverageCensus.Reason.PRESENCE));
        if (presence)
        {
            String mutated = RouteSensitivity.mutate(aW.text(), aSub.kind(), resolved,
                    State.PRESENT, primary);
            if (mutated == null)
            {
                return Sensitivity.NONE;
            }
            if (RouteSensitivity.noColumn(mutated, primary))
            {
                RouteSensitivity.Filled f = RouteSensitivity.keepAColumn(aW.text(), rule,
                        aSub.kind(), resolved, primary);
                if (f.failure() != null || f.own() == null || f.mutated() == null)
                {
                    return Sensitivity.NONE;
                }
                mutated = f.mutated();
                own = i8(f.own(), rule, rel, aW.sidecars(), aParse, aRunner);
            }
            return own.equals(i8(mutated, rule, rel, aW.sidecars(), aParse, aRunner))
                    ? Sensitivity.NONE
                    : Sensitivity.DIFFERS;
        }
        List<String> strings = new ArrayList<>();
        List<String> numbers = new ArrayList<>();
        RouteSensitivity.literals(rule, strings, numbers);
        int tried = 0;
        boolean truncated = false;
        List<String> lines = CdtText.lines(aW.text());
        // WR-FIX4 (yy) / (zz): every row the subject reaches, the firing-relevant ones first - the
        // own run's finding rows (used here only, never reported) and the rows the deriver's
        // --set / --add-row / --repeat-row edits touched; the old fixed cap of 80 runs never
        // reached the late trigger and target rows of a long base (TS-3.2: FDA-SD1309 rows 23 /
        // 41) and read NO-SENSITIVITY; a budget or per-row value cut that ends before a verdict is
        // UNKNOWN now
        Set<Long> firing = findingRows(aW.text(), rule, rel, aW.sidecars(), aParse, aRunner);
        // WR-FIX5 (2): the columns the Check reads beside the member - a Check comparing two
        // columns
        // (COREJ-SEND-3324 upper(--CAT) == upper(DOMAIN)) moves only when the member takes its
        // peer's value on that row
        Set<String> peerNames = routeColumns(rule, aReq.rule(), prefix);
        Set<Integer> edited = editedRows(aReq.edits(), primary, lines);
        for (String m : resolved)
        {
            ScopeVariableEntry e = ScopeVariableEntry.parse(m);
            String ds = e.isQualified() && e.qualifier() != null
                    ? qualifierAt(e.qualifier(), primary, null)
                    : primary;
            String var = e.isQualified() ? e.variable()
                    : aSub.kind() == Kind.PAT ? Objects.requireNonNullElse(concrete(m), m) : m;
            CdtText.Block b = CdtText.block(lines, ds);
            if (b == null)
            {
                continue;
            }
            List<String> cols = CdtText.columns(lines, b);
            int at = -1;
            for (int k = 0; k < cols.size(); k++)
            {
                if (cols.get(k).equalsIgnoreCase(var))
                {
                    at = k;
                }
            }
            if (at < 0)
            {
                continue;
            }
            boolean num = lines.get(b.cols().get(at)).contains("type=Num");
            List<String> column = new ArrayList<>();
            for (int r : b.rows())
            {
                List<String> c = CdtText.cells(lines.get(r));
                column.add(at < c.size() ? c.get(at) : "");
            }
            for (int r : rowOrder(column.size(), firing, edited))
            {
                List<String> values = candidates(column, r, num, strings, numbers,
                        peers(lines, b, cols, at, r, peerNames));
                if (values.size() > MAX_PER_ROW)
                {
                    truncated = true;
                    values = values.subList(0, MAX_PER_ROW);
                }
                for (String v : values)
                {
                    if (tried++ >= MAX_MUTATIONS)
                    {
                        return Sensitivity.UNKNOWN;
                    }
                    String mutated = CdtText.set(aW.text(), ds, cols.get(at), v, List.of(r + 1));
                    if (mutated == null)
                    {
                        continue;
                    }
                    String theirs = i8(mutated, rule, rel, aW.sidecars(), aParse, aRunner);
                    // a set must keep the execution state and move the findings (WR-FIX2 (kk))
                    if (!own.equals(theirs) && own.charAt(0) == 'E' && theirs.charAt(0) == 'E')
                    {
                        return Sensitivity.DIFFERS;
                    }
                }
            }
        }
        return truncated ? Sensitivity.UNKNOWN : Sensitivity.NONE;
    }


    /**
     * The values a row's cell is set to: Check literals, blank, other rows', a typed alternative.
     */
    private static List<String> candidates(List<String> aColumn, int aRow, boolean aNum,
            List<String> aStrings, List<String> aNumbers, List<String> aPeers)
    {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        String cur = aColumn.get(aRow);
        out.addAll(aPeers);
        if (aNum)
        {
            out.addAll(aNumbers);
            out.add(".");
            try
            {
                out.add(String.valueOf(Long.parseLong(cur) + 1));
            }
            catch (NumberFormatException e)
            {
                out.add("2");
            }
        }
        else
        {
            out.addAll(aStrings);
            out.add("");
            out.add(cur.isEmpty() ? VALUE : cur + "2");
            out.add(VALUE); // WR-FIX5 (2): the filler, a value outside every present one
        }
        out.addAll(aColumn);
        out.remove(cur);
        return new ArrayList<>(out);
    }


    /** The row's cells of the other columns the Check reads (non-blank, distinct, in order). */
    static List<String> peers(List<String> aLines, CdtText.Block aBlock, List<String> aCols,
            int aAt, int aRow, Set<String> aRead)
    {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        List<String> c = CdtText.cells(aLines.get(aBlock.rows().get(aRow)));
        for (int i = 0; i < aCols.size() && i < c.size(); i++)
        {
            if (i != aAt && aRead.contains(aCols.get(i).toUpperCase(Locale.ROOT))
                    && !c.get(i).isEmpty())
            {
                out.add(c.get(i));
            }
        }
        return new ArrayList<>(out);
    }


    /**
     * The 0-based rows of a block to try: those of a finding of the own run (its record number,
     * 1-based, and the same index 0-based), then the edited ones, then the rest in order.
     */
    static List<Integer> rowOrder(int aRows, Set<Long> aFiring, Set<Integer> aEdited)
    {
        java.util.LinkedHashSet<Integer> out = new java.util.LinkedHashSet<>();
        for (int r = 0; r < aRows; r++)
        {
            if (aFiring.contains((long) r + 1) || aFiring.contains((long) r))
            {
                out.add(r);
            }
        }
        aEdited.stream().filter(r -> r >= 0 && r < aRows).sorted().forEach(out::add);
        for (int r = 0; r < aRows; r++)
        {
            out.add(r);
        }
        return new ArrayList<>(out);
    }


    /** The 0-based primary rows the deriver's edits touched: --set @rows and added rows. */
    private static Set<Integer> editedRows(Edits aEdits, String aPrimary, List<String> aLines)
    {
        Set<Integer> out = new TreeSet<>();
        for (String spec : aEdits.sets())
        {
            int eq = spec.indexOf('=');
            String left = eq > 0 ? spec.substring(0, eq) : spec;
            int at = left.indexOf('@');
            int dot = left.indexOf('.');
            boolean primary = dot < 0 || left.substring(0, dot).equalsIgnoreCase(aPrimary);
            String row = at > 0 ? left.substring(at + 1).trim() : "";
            if (primary && row.matches("\\d{1,9}"))
            {
                out.add(Integer.parseInt(row) - 1);
            }
        }
        CdtText.Block b = CdtText.block(aLines, aPrimary);
        if (b != null)
        {
            int added = (int) aEdits.addRows().stream()
                    .filter(a -> a.startsWith(aPrimary + ":")
                            || a.startsWith(aPrimary.toUpperCase(Locale.ROOT) + ":"))
                    .count() + aEdits.repeats().size();
            for (int k = 1; k <= added; k++)
            {
                out.add(b.rows().size() - k);
            }
        }
        return out;
    }


    /** The own run's finding rows, kept inside the pre-check to order its candidates. */
    private static Set<Long> findingRows(String aText, Rule aRule, String aRel,
            Map<String, String> aSidecars, BiFunction<String, String, RuleTestScenario> aParse,
            Runner aRunner)
    {
        Set<Long> out = new TreeSet<>();
        try
        {
            EvalOutcome o = aRunner.run(aRule, aParse.apply(aText, aRel), aRel, aSidecars);
            if (o != null)
            {
                o.violations().forEach(v -> out.add(v.getRow()));
            }
        }
        catch (RuntimeException e)
        {
            return out; // an unparseable or erroring own run: no rows to prefer
        }
        return out;
    }


    /** The I8 outcome of a text's run, kept inside the pre-check: never returned or printed. */
    private static String i8(String aText, Rule aRule, String aRel, Map<String, String> aSidecars,
            BiFunction<String, String, RuleTestScenario> aParse, Runner aRunner)
    {
        EvalOutcome o;
        try
        {
            o = aRunner.run(aRule, aParse.apply(aText, aRel), aRel, aSidecars);
        }
        catch (RuntimeException e)
        {
            return "THREW";
        }
        if (o == null)
        {
            return "NOT-RUN";
        }
        StringBuilder b = new StringBuilder(o.executed() ? "E" : "S").append(o.errored() ? "!" : "")
                .append(o.totalCount());
        o.violations()
                .forEach(v -> b.append('|').append(v.getRow()).append(':').append(v.getLevel()));
        return b.toString();
    }


    /** The header with {@code ct=} tokens appended to its {@code #library-ref} line. */
    static String bindCt(String aHeader, List<String> aCt)
    {
        List<String> out = new ArrayList<>();
        for (String l : CdtText.lines(aHeader))
        {
            if (l.startsWith("#library-ref "))
            {
                StringBuilder b = new StringBuilder(l.stripTrailing());
                aCt.stream().filter(c -> !l.contains(" ct=" + c))
                        .forEach(c -> b.append(" ct=").append(c));
                out.add(b.toString());
            }
            else
            {
                out.add(l);
            }
        }
        return String.join("\n", out);
    }


    /**
     * WR-FIX4 (jjj), RV-WRFIX4 M-5, SDTMIG 3.3 p300 l76-84: an RS test code or name on rows whose
     * RSCAT names a Clinical Classification instrument (a CCCAT term) is bound by THAT instrument's
     * Test Code / Test Name list - its terms pass there (APCH101 under RSCAT APACHE II), another
     * instrument's do not, and the row's RSTESTCD / RSTEST pair (one item: the same decode).
     *
     * @return true when every targeted row is an instrument row and the value is its term; false
     *         when a row is no instrument row (the variable's own IG codelists bind it)
     */
    static boolean clinicalClassificationTerm(String aText, String aDataset, String aColumn,
            String aValue, List<Integer> aRows, Inputs aIn, String aPkgKey, List<String> aCt)
    {
        String role = "RSTESTCD".equals(aColumn) ? "Test Code"
                : "RSTEST".equals(aColumn) ? "Test Name" : null;
        Cells cells = CELLS.get();
        List<String> ct = !aCt.isEmpty() ? aCt : cells != null ? cells.fallback : List.of();
        if (role == null || !"RS".equalsIgnoreCase(aDataset) || ct.isEmpty())
        {
            return false;
        }
        String mate = "RSTESTCD".equals(aColumn) ? "RSTEST" : "RSTESTCD";
        String mateRole = "Test Code".equals(role) ? "Test Name" : "Test Code";
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, aDataset);
        if (b == null)
        {
            return false;
        }
        List<String> cols = CdtText.columns(lines, b).stream().map(c -> c.toUpperCase(Locale.ROOT))
                .toList();
        int cat = cols.indexOf("RSCAT");
        int other = cols.indexOf(mate);
        if (cat < 0)
        {
            return false;
        }
        String pkg = RouteCoverageCensus.packageName(aPkgKey);
        for (int n = 1; n <= b.rows().size(); n++)
        {
            if (!aRows.isEmpty() && !aRows.contains(n))
            {
                continue;
            }
            List<String> c = CdtText.cells(lines.get(b.rows().get(n - 1)));
            String category = cat < c.size() ? c.get(cat) : "";
            Map<String, String> terms = aIn.store().instrumentTerms(pkg, ct,
                    "Clinical Classification", role, category);
            if (terms.isEmpty())
            {
                return false; // no instrument row: the IG codelists bind it
            }
            if (!terms.containsKey(aValue))
            {
                throw new Refused(aDataset + "." + aColumn + "=" + aValue + " is no term of the "
                        + category + " " + role + " list (row " + n + ", RSCAT binds the"
                        + " instrument's codelist)");
            }
            String mateValue = other >= 0 && other < c.size() ? c.get(other) : "";
            if (!mateValue.isEmpty() && !VALUE.equals(mateValue))
            {
                String mateDecode = aIn.store()
                        .instrumentTerms(pkg, ct, "Clinical Classification", mateRole, category)
                        .get(mateValue);
                String decode = terms.get(aValue);
                if (decode == null || !decode.equals(mateDecode))
                {
                    throw new Refused(aDataset + "." + aColumn + "=" + aValue + " and " + mate + "="
                            + mateValue + " name different items of " + category + " (row " + n
                            + "): set the pair");
                }
            }
        }
        return true;
    }


    /** One cell value checked against its column: numeric for Num, a term for a codelist. */
    private static void checkValue(String aDataset, String aColumn, String aValue, boolean aNum,
            Inputs aIn, String aPkgKey, List<String> aCt)
    {
        if (aValue.isEmpty() || ".".equals(aValue))
        {
            return; // blank: no value to check
        }
        if (aNum)
        {
            try
            {
                Double.parseDouble(aValue);
            }
            catch (NumberFormatException e)
            {
                throw new Refused(
                        aDataset + "." + aColumn + " is numeric: " + aValue + " is no number", e);
            }
            return;
        }
        Map<String, Set<String>> lists;
        try
        {
            lists = aIn.store().codelistTerms(RouteCoverageCensus.packageName(aPkgKey), aDataset,
                    aColumn, aCt);
        }
        catch (RuntimeException e)
        {
            throw new Refused("the CT packages " + aCt + " cannot be bound: " + e.getMessage(), e);
        }
        if (lists == null || lists.isEmpty())
        {
            return; // not codelisted at the package
        }
        List<String> ct = aCt;
        Cells cells = CELLS.get();
        if (ct.isEmpty() && cells != null && !cells.fallback.isEmpty())
        {
            // WR-FIX4 (xx): the CT the corpus binds is taken and bound in the header (a
            // #library header becomes #library-ref), as a codelisted completed cell's is
            ct = cells.fallback;
            cells.usedFallback.addAll(ct);
            lists = aIn.store().codelistTerms(RouteCoverageCensus.packageName(aPkgKey), aDataset,
                    aColumn, ct);
            if (lists == null)
            {
                return;
            }
        }
        if (ct.isEmpty())
        {
            throw new Refused(aDataset + "." + aColumn + " is codelisted " + lists.keySet()
                    + ": bind a CT package (--ct <id>) to set it");
        }
        if (lists.values().stream().noneMatch(t -> t.contains(aValue)))
        {
            throw new Refused(aDataset + "." + aColumn + "=" + aValue + " is no term of "
                    + lists.keySet() + " in " + ct);
        }
    }


    /**
     * {@code --add-row <DS>:<col>=<value>,…}: a copy of block DS's first data row with the given
     * cells (its own {@code --SEQ} renumbered past the block's highest) — never a target cell, only
     * columns the block has.
     */
    private static String addRow(String aText, String aDataset, Map<String, String> aCells,
            Set<String> aTarget, Inputs aIn, RouteCoverageCensus.Legitimacy aLegit, String aPkgKey,
            Rule aRule, String aPrimary, List<String> aCt, StringBuilder aNotes)
    {
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, aDataset);
        if (b == null || b.rows().isEmpty())
        {
            throw new Refused("--add-row: no " + aDataset + " block with a data row to copy");
        }
        List<String> cols = CdtText.columns(lines, b).stream().map(c -> c.toUpperCase(Locale.ROOT))
                .toList();
        String ds = b.name().toUpperCase(Locale.ROOT);
        String domain = domainCode(aLegit, aPkgKey, ds);
        Typer typer = typer(aIn, aLegit, aRule, aPkgKey, ds, Objects.requireNonNullElse(domain, ds),
                ds.equalsIgnoreCase(aPrimary), aText);
        List<String> cells = new ArrayList<>(CdtText.cells(lines.get(b.rows().getFirst())));
        for (Map.Entry<String, String> c : aCells.entrySet())
        {
            int i = cols.indexOf(c.getKey());
            if (i < 0)
            {
                throw new Refused("--add-row: " + aDataset + " has no column " + c.getKey()
                        + " (set a non-route column first with --set)");
            }
            if (aTarget.contains(ds + "." + c.getKey()))
            {
                throw new Refused("--add-row never sets the target " + c.getKey());
            }
            // WR-FIX5 (1): an added RS row's test code / name takes the instrument lookup too
            if (!defer(ds, c.getKey(), c.getValue(), List.of(b.rows().size() + 1),
                    typer.num(c.getKey())))
            {
                checkValue(ds, c.getKey(), c.getValue(), typer.num(c.getKey()), aIn, aPkgKey, aCt);
            }
            cells.set(i, c.getValue());
            authored(ds, c.getKey(), List.of(b.rows().size() + 1));
        }
        String seq = Objects.requireNonNullElse(domain, ds) + "SEQ";
        int at = cols.indexOf(seq);
        if (at >= 0 && !aCells.containsKey(seq))
        {
            long max = 0;
            for (int r : b.rows())
            {
                try
                {
                    max = Math.max(max, Long.parseLong(CdtText.cells(lines.get(r)).get(at)));
                }
                catch (NumberFormatException | IndexOutOfBoundsException e)
                {
                    max = Math.max(max, 0);
                }
            }
            cells.set(at, String.valueOf(max + 1));
            markRewritten(ds, seq); // LF-WRFIX5 LOW-2, as repeatRow
        }
        lines.add(b.rows().getLast() + 1, String.join(" | ", cells));
        aNotes.append("added ").append(ds).append(" row (a copy of row 1) with ").append(aCells)
                .append('\n');
        return String.join("\n", lines);
    }


    /**
     * {@code --set [<DS>.]<col>[@<row>]=<value>}: a cell (every data row, or row n) of a non-target
     * column — a co-subject's column keeps its state, only its values vary ((x)); a block's cell
     * ((y)); a missing non-route column defined at the version is added first.
     */
    private static String setCell(String aText, String aSpec, Set<String> aTarget,
            Set<String> aRoutes, Inputs aIn, RouteCoverageCensus.Legitimacy aLegit, String aPkgKey,
            Rule aRule, String aPrimary, String aRuleId, List<String> aCt, StringBuilder aNotes,
            Set<String> aCited)
    {
        int eq = aSpec.indexOf('=');
        if (eq <= 0)
        {
            throw new Refused("--set expects [<DS>.]<col>[@<row>]=<value>, got " + aSpec);
        }
        String left = aSpec.substring(0, eq).trim();
        String value = aSpec.substring(eq + 1);
        List<Integer> rows = new ArrayList<>();
        int at = left.indexOf('@');
        if (at > 0)
        {
            try
            {
                rows.add(Integer.parseInt(left.substring(at + 1).trim()));
            }
            catch (NumberFormatException e)
            {
                throw new Refused("--set " + aSpec + ": the row is no number", e);
            }
            left = left.substring(0, at);
        }
        int dot = left.indexOf('.');
        String ds = (dot > 0 ? left.substring(0, dot) : aPrimary).toUpperCase(Locale.ROOT);
        String col = (dot > 0 ? left.substring(dot + 1) : left).toUpperCase(Locale.ROOT);
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, ds);
        if (b == null)
        {
            throw new Refused("--set " + aSpec + ": no " + ds + " block (add it with --block)");
        }
        boolean isTarget = aTarget.contains(ds + "." + col);
        // WR-FIX4 (ww): a target cell takes a value (a blank too) only while its state stays the
        // route's - a PRESENT target keeps its column, the state-vector check proves its state
        // (COREJ-SEND-3935: pool rows with USUBJID blank and POOLID populated); an ABSENT target
        // is never added by a set
        if (isTarget && CdtText.columns(lines, b).stream().noneMatch(col::equalsIgnoreCase))
        {
            throw new Refused("--set " + aSpec + ": the target " + col + " is ABSENT in the"
                    + " file; a set would make it PRESENT (its state is the route)");
        }
        if (rows.stream().anyMatch(r -> r < 1 || r > b.rows().size()))
        {
            throw new Refused("--set " + aSpec + ": the " + ds + " block has " + b.rows().size()
                    + " data rows");
        }
        String domain = domainCode(aLegit, aPkgKey, ds);
        Typer typer = typer(aIn, aLegit, aRule, aPkgKey, ds, Objects.requireNonNullElse(domain, ds),
                ds.equalsIgnoreCase(aPrimary), aText);
        String text = aText;
        boolean has = CdtText.columns(lines, b).stream().anyMatch(col::equalsIgnoreCase);
        if (!has)
        {
            boolean route = ds.equalsIgnoreCase(aPrimary) ? aRoutes.contains(col)
                    : qualifiedRouteColumns(aRule, aRuleId, ds).contains(col);
            if (route)
            {
                throw new Refused("--set " + aSpec + ": " + col + " is a route column the file"
                        + " lacks - declare its state with --with");
            }
            Legit l = aLegit.legit(aPkgKey, Objects.requireNonNullElse(domain, ds), null,
                    List.of(col), false, State.PRESENT);
            if (l == Legit.UNDEFINED && !aCited.contains(ds + "." + col))
            {
                throw new Refused("--set " + aSpec + ": " + col + " is not defined for " + ds
                        + " at " + aPkgKey + " (cite the IG text with --add-col if it permits it)");
            }
            text = Objects
                    .requireNonNull(CdtText.add(text, ds, typer.colLine(col), typer.cell(col)));
        }
        if (!defer(ds, col, value, rows, typer.num(col)))
        {
            checkValue(ds, col, value, typer.num(col), aIn, aPkgKey, aCt);
        }
        String next = CdtText.set(text, ds, col, value, rows);
        authored(ds, col, rows.isEmpty() ? List.of(0) : rows);
        aNotes.append("set ").append(isTarget ? "target " : "").append(ds).append('.').append(col)
                .append(rows.isEmpty() ? " (every row)" : " @ row " + rows.getFirst())
                .append(" = \"").append(value).append('"').append(has ? "" : " (column added)")
                .append('\n');
        return next == null ? text : next;
    }


    /**
     * WR-FIX4 (aaa), RV-WRFIX4 H-2: a citation {@code <DOC>/<VER>:<page>:<line>[-<line>]} verified
     * against the IG text layers ({@code -Dcdisc.docs.dir} or {@code CDISC_DOCS_DIR},
     * {@code text-layers/<DOC>/<VER>.tsv}) by the census's {@code verifyCitation} - the one helper
     * the docs-required guard runs over the register: the package's own IG or model document at its
     * version, the column named as a word, the dataset named by the lines or their section.
     *
     * @return the register row, its quote the cited lines
     */
    static RouteCoverageCensus.CitedColumn verifyCite(String aFile, String aColumn, String aRef,
            String aPackageName)
    {
        RouteCoverageCensus.CitedColumn row;
        try
        {
            row = RouteCoverageCensus.CitedColumn.parse(aFile, aColumn, aRef);
        }
        catch (IllegalArgumentException e)
        {
            throw new Refused("--add-col " + e.getMessage(), e);
        }
        String root = Objects.requireNonNullElse(System.getProperty("cdisc.docs.dir"),
                Objects.requireNonNullElse(System.getenv("CDISC_DOCS_DIR"), ""));
        if (root.isEmpty())
        {
            throw new Refused("--add-col " + aColumn + ": the citation needs the IG text layers"
                    + " (-Dcdisc.docs.dir or CDISC_DOCS_DIR)");
        }
        Map<String, RouteCoverageCensus.@Nullable Layer> layers = new TreeMap<>();
        Function<String, RouteCoverageCensus.@Nullable Layer> load = d -> layers.computeIfAbsent(d,
                k -> RouteCoverageCensus.layer(Path.of(root), k.substring(0, k.indexOf('/')),
                        k.substring(k.indexOf('/') + 1)));
        List<String> problems = RouteCoverageCensus.verifyCitation(row, aPackageName, load);
        if (!problems.isEmpty())
        {
            throw new Refused("--add-col " + aColumn + ": " + String.join("; ", problems));
        }
        RouteCoverageCensus.Layer layer = Objects
                .requireNonNull(load.apply(row.document() + "/" + row.version()));
        List<String> texts = new ArrayList<>();
        for (int n = row.from(); n <= row.to(); n++)
        {
            texts.add(Objects.requireNonNull(layer.lines().get(row.page() + ":" + n)).strip());
        }
        return row.withQuote(String.join(" ", texts));
    }


    /** The register rows of a request's citations for one written file. */
    static List<RouteCoverageCensus.CitedColumn> citedRows(Request aReq, String aFile,
            String aPkgKey)
    {
        List<RouteCoverageCensus.CitedColumn> out = new ArrayList<>();
        new TreeMap<>(aReq.edits().cites()).forEach((col, ref) -> out
                .add(verifyCite(aFile, col, ref, RouteCoverageCensus.packageName(aPkgKey))));
        return out;
    }


    /**
     * A cited column added to its block when absent and no route column of the rule (a route
     * column's state is --with's): a numbered overflow column ({@code TSVAL1}) as its root column,
     * its cells blank; any other typed by the store.
     */
    private static String addCited(String aText, String aColumn, Set<String> aRoutes, Rule aRule,
            String aRuleId, Inputs aIn, RouteCoverageCensus.Legitimacy aLegit, String aPkgKey,
            String aPrimary, StringBuilder aNotes)
    {
        int dot = aColumn.indexOf('.');
        String ds = dot > 0 ? aColumn.substring(0, dot) : aPrimary.toUpperCase(Locale.ROOT);
        String col = aColumn.substring(dot + 1);
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, ds);
        if (b == null || CdtText.columns(lines, b).stream().anyMatch(col::equalsIgnoreCase))
        {
            return aText;
        }
        boolean route = ds.equalsIgnoreCase(aPrimary) ? aRoutes.contains(col)
                : qualifiedRouteColumns(aRule, aRuleId, ds).contains(col);
        if (route)
        {
            return aText; // cited for its legitimacy; its state is --with's
        }
        String stem = col.replaceAll("\\d+$", "");
        List<String> names = CdtText.columns(lines, b);
        String next = null;
        for (int i = 0; i < names.size() && !stem.equals(col); i++)
        {
            if (names.get(i).equalsIgnoreCase(stem))
            {
                String line = lines.get(b.cols().get(i)).trim()
                        .replaceFirst("^col\\s+" + Pattern.quote(names.get(i)), "col " + col);
                next = CdtText.add(aText, ds, line, "");
            }
        }
        if (next == null)
        {
            String domain = domainCode(aLegit, aPkgKey, ds);
            Typer typer = typer(aIn, aLegit, aRule, aPkgKey, ds,
                    Objects.requireNonNullElse(domain, ds), ds.equalsIgnoreCase(aPrimary), aText);
            next = CdtText.add(aText, ds, typer.colLine(col), typer.cell(col));
        }
        aNotes.append("added cited ").append(ds).append('.').append(col).append('\n');
        return next == null ? aText : next;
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
        Cells cells = CELLS.get();
        Function<String, @Nullable String> preferred = cells == null ? n -> null
                : n -> cells.preferred(aIn, pkg, aPkgKey, table, block, n);
        Typer t = new Typer(numeric, types, RouteCoverageCensus.isAdam(pkg), domain, rdomain,
                preferred);
        t.isoDate = firstDate(aText);
        if (cells != null)
        {
            t.allTerms = n -> cells.terms(aIn, pkg, table, n);
        }
        return t;
    }


    /**
     * The first ISO 8601 date ({@code YYYY-MM-DD}) a {@code --DTC} cell of the text carries, else
     * {@link #ISO_DATE}: a completed date stays consistent with the base's own (SEND-0401: an
     * SJSTDTC of 2020 beside 2008 BG dates).
     */
    static String firstDate(String aText)
    {
        List<String> lines = CdtText.lines(aText);
        for (CdtText.Block b : CdtText.blocks(lines))
        {
            List<String> cols = CdtText.columns(lines, b);
            for (int r : b.rows())
            {
                List<String> cells = CdtText.cells(lines.get(r));
                for (int i = 0; i < cols.size() && i < cells.size(); i++)
                {
                    String c = cells.get(i);
                    if (cols.get(i).toUpperCase(Locale.ROOT).endsWith("DTC")
                            && c.matches("\\d{4}-\\d{2}-\\d{2}.*"))
                    {
                        return c.substring(0, 10);
                    }
                }
            }
        }
        return ISO_DATE;
    }

    /**
     * Where a written character cell gets a realistic value (WR-FIX2 (cc)) during one write: the CT
     * packages the file binds (the header's {@code ct=}, {@code --ct}), the CT the rule's or
     * family's executing sources bind (taken for a term only when the file binds none; a BUILD then
     * binds it in its header), and the IG-example base directory.
     */
    static final class Cells
    {

        final List<String> bound = new ArrayList<>();

        final List<String> fallback = new ArrayList<>();

        final @Nullable Path bases;

        final Set<String> usedFallback = new TreeSet<>();

        /**
         * WR-FIX5 (1) / (uuu): the RS test code / name values of the edits, checked once on the
         * final text - RSCAT and the pair's other half are then in place, whatever the edit order.
         */
        final List<Deferred> deferred = new ArrayList<>();

        /**
         * WR-FIX5 (rrr): the columns an IG-base foreign block brought (block, upper case), and the
         * {@code DS.COL} columns a writer pass rewrote ({@code sequences}, {@code pools}).
         */
        final Map<String, Set<String>> origin = new TreeMap<>();

        final Set<String> rewritten = new TreeSet<>();

        /**
         * FOLD-WRFIX5 M-3: the rows an edit authored per {@code DS.COL} (1-based; 0 = every row).
         */
        final Map<String, Set<Integer>> authoredRows = new TreeMap<>();

        /** Why each fallback CT package was chosen (the worksheet records it). */
        final List<String> why = new ArrayList<>();

        private final Map<String, @Nullable String> memo = new TreeMap<>();

        Cells(@Nullable Path aBases)
        {
            bases = aBases;
        }


        @Nullable
        String preferred(Inputs aIn, String aPkg, String aPkgKey, String aTable, String aBlock,
                String aName)
        {
            String key = aPkgKey + "|" + aBlock + "|" + aName + "|" + bound;
            if (memo.containsKey(key))
            {
                return memo.get(key);
            }
            String v = term(aIn, aPkg, aTable, aName);
            if (v == null)
            {
                v = igValue(aBlock, aName, aPkgKey);
            }
            memo.put(key, v);
            return v;
        }


        /** Every term of a codelisted column in the CT (sorted; the fallback marked used). */
        List<String> terms(Inputs aIn, String aPkg, String aTable, String aName)
        {
            List<String> ct = bound.isEmpty() ? fallback : bound;
            if (ct.isEmpty())
            {
                return List.of();
            }
            Map<String, Set<String>> lists;
            try
            {
                lists = aIn.store().codelistTerms(aPkg, aTable, aName, ct);
            }
            catch (RuntimeException e)
            {
                return List.of(); // a CT the store cannot bind: no terms, the filler answers
            }
            Set<String> out = new TreeSet<>();
            if (lists != null)
            {
                lists.values().forEach(out::addAll);
            }
            if (!out.isEmpty() && bound.isEmpty())
            {
                usedFallback.addAll(fallback);
            }
            return new ArrayList<>(out);
        }


        private @Nullable String term(Inputs aIn, String aPkg, String aTable, String aName)
        {
            List<String> ct = bound.isEmpty() ? fallback : bound;
            if (ct.isEmpty())
            {
                return null;
            }
            Map<String, Set<String>> lists;
            try
            {
                lists = aIn.store().codelistTerms(aPkg, aTable, aName, ct);
            }
            catch (RuntimeException e)
            {
                return null; // a CT the store cannot bind: no term, the next source answers
            }
            if (lists == null)
            {
                return null;
            }
            for (Set<String> terms : lists.values())
            {
                if (!terms.isEmpty())
                {
                    if (bound.isEmpty())
                    {
                        usedFallback.addAll(fallback);
                    }
                    return new TreeSet<>(terms).first();
                }
            }
            return null;
        }


        private @Nullable String igValue(String aBlock, String aName, String aPkgKey)
        {
            Path file = baseFile(bases, aBlock, aPkgKey);
            if (file == null)
            {
                return null;
            }
            try
            {
                List<String> lines = CdtText
                        .lines(Base.parse(Files.readString(file, StandardCharsets.UTF_8)).body());
                CdtText.Block b = CdtText.block(lines, aBlock);
                if (b == null)
                {
                    return null;
                }
                int i = -1;
                List<String> cols = CdtText.columns(lines, b);
                for (int k = 0; k < cols.size(); k++)
                {
                    if (cols.get(k).equalsIgnoreCase(aName))
                    {
                        i = k;
                    }
                }
                for (int r = 0; i >= 0 && r < b.rows().size(); r++)
                {
                    List<String> c = CdtText.cells(lines.get(b.rows().get(r)));
                    if (i < c.size() && !c.get(i).isEmpty() && !".".equals(c.get(i)))
                    {
                        return c.get(i);
                    }
                }
                return null;
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
        }
    }

    /** The cell sources of the write in progress (one write per thread at a time). */
    static final ThreadLocal<@Nullable Cells> CELLS = new ThreadLocal<>();

    /**
     * The CT families a standard's codelisted cells draw on (WR-FIX3, coordinator): SDTMIG
     * {@code sdtmct}, SENDIG {@code sendct}, ADaMIG {@code sdtmct} + {@code adamct}, CDASHIG
     * {@code cdashct} + {@code sdtmct} (ADaM and CDASH variables mostly reference SDTM CT
     * codelists).
     */
    static List<String> ctFamilies(String aPkgKey)
    {
        String std = standardVersion(aPkgKey)[0];
        return std.startsWith("send") ? List.of("sendct-")
                : std.startsWith("sdtm") ? List.of("sdtmct-")
                        : std.startsWith("adam") ? List.of("sdtmct-", "adamct-")
                                : std.startsWith("cdash") ? List.of("cdashct-", "sdtmct-")
                                        : List.of();
    }


    /**
     * The CT a file that binds none takes for its codelisted cells, one package per CT family of
     * the standard ({@link #ctFamilies}): the version the rule's own executing sources bind most
     * often, else the family's most frequent, else the newest package the store holds (WR-FIX3,
     * coordinator) — each choice and its reason in {@code aWhy}.
     */
    static List<String> corpusCt(Inputs aIn, String aRule, String aFamily, String aPkgKey,
            List<String> aWhy)
    {
        List<String> out = new ArrayList<>();
        for (String prefix : ctFamilies(aPkgKey))
        {
            Map<String, Integer> own = new TreeMap<>();
            Map<String, Integer> fam = new TreeMap<>();
            for (ScenarioIn x : aIn.scenarios())
            {
                if (!x.family().equals(aFamily) || x.scenario().getLibraryRef() == null)
                {
                    continue;
                }
                for (String c : x.scenario().getLibraryRef().getCtPackages())
                {
                    if (c.startsWith(prefix))
                    {
                        fam.merge(c, 1, Integer::sum);
                        if (aRule.equals(x.scenario().getCoreId()))
                        {
                            own.merge(c, 1, Integer::sum);
                        }
                    }
                }
            }
            String why = !own.isEmpty() ? "the rule's executing sources"
                    : !fam.isEmpty() ? "the " + aFamily + " family's most frequent" : null;
            Optional<String> pick = (own.isEmpty() ? fam : own).entrySet().stream().max(Map.Entry
                    .<String, Integer> comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                    .map(Map.Entry::getKey);
            if (pick.isEmpty())
            {
                pick = aIn.store().ctPackages().stream().filter(c -> c.startsWith(prefix))
                        .max(Comparator.naturalOrder());
                why = "the newest the store holds";
            }
            if (pick.isPresent())
            {
                out.add(pick.get());
                aWhy.add(pick.get() + " (" + why + ")");
            }
        }
        return out;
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
            RouteCoverageCensus.Legitimacy aLegit, String aPkgKey, List<String> aDropped,
            Set<String> aCited)
    {
        String text = aText;
        // by name: a drop shifts every later line, so a block list taken before the first drop
        // indexes past the text (WR-FIX2 (w) / (z): IndexOutOfBounds on LB-3.4 and AE-3.4 bases)
        List<String> names = CdtText.blocks(CdtText.lines(text)).stream().map(CdtText.Block::name)
                .toList();
        for (String name : names)
        {
            List<String> lines = CdtText.lines(text);
            CdtText.Block b = CdtText.block(lines, name);
            if (b == null)
            {
                continue;
            }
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
                        || u.equals(PresenceFold.STAND_IN) || aCited.contains(block + "." + u))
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
        // POOLID too (WR-FIX4 (hhh)): a child record's pool is its parent's (SEND-0121 CO / BW)
        List<String> candidates = new ArrayList<>(List.of("STUDYID", "USUBJID", "POOLID"));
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
        if (!populated(lines, p0, "POOLID"))
        {
            // RV-WRFIX4 H-3: POOLID keys a child only to a primary that names a pool - a filler
            // pool on a subject's records gave CO rows a subject AND a pool no parent has
            candidates.remove("POOLID");
        }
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
                rdomainCode(aCtx.legit, aCtx.pkgKey, aDataset, primaryDomain, null),
                typer::preferredOf);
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
            Cells cl = CELLS.get();
            if (cl != null)
            {
                Set<String> o = cl.origin.computeIfAbsent(aDataset.toUpperCase(Locale.ROOT),
                        k -> new TreeSet<>());
                o.addAll(names);
                o.addAll(keys); // the join keys carry the primary's values
            }
        }
        else
        {
            Set<String> foreignRoutes = qualifiedRouteColumns(aCtx.rule, aCtx.ruleId, aDataset);
            List<String> all = new ArrayList<>(keys);
            // FOLD-WRFIX5 LOW-1 / RC-C9: a cursor rule's foreign block carries its keys only
            for (String m : scansNames(aCtx.rule) ? Set.<String> of()
                    : mandatory(aCtx.legit, pkg, aDataset, null))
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
            StringBuilder aNotes, Inputs aIn)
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
        // WR-FIX2 (h): the IG key structure the store serves for the dataset, unless given
        List<String> keys = aSpec.startsWith("generate:") ? List
                .of(aSpec.substring("generate:".length()).toUpperCase(Locale.ROOT).split(",", -1))
                : null;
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
        StringBuilder keyNotes = new StringBuilder();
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
            List<String> blockKeys = keys != null && ds.equalsIgnoreCase(aPrimary) ? keys
                    : naturalKeys(aIn, aPkgKey, ds, cols);
            keyNotes.append(' ').append(ds).append(blockKeys).append(
                    keys != null && ds.equalsIgnoreCase(aPrimary) ? " (authored)" : " (generated)");
            for (int i = 0; i < cols.size(); i++)
            {
                String c = cols.get(i).toUpperCase(Locale.ROOT);
                int seq = blockKeys.indexOf(c);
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
                .append(", keys").append(keyNotes).append(")\n");
        return x.toString();
    }


    /**
     * WR-FIX5 (5) - CDISC-CG0019 fired on a generated Define keyed STUDYID / USUBJID only: a
     * block's key structure - the one the store serves for the dataset, else a natural key unique
     * by construction: STUDYID, USUBJID (or a SEND pool's POOLID) and the dataset's own --SEQ
     * (numbered per subject), as far as the block carries them.
     */
    static List<String> naturalKeys(Inputs aIn, String aPkgKey, String aDataset,
            List<String> aColumns)
    {
        Set<String> have = new TreeSet<>();
        aColumns.forEach(c -> have.add(c.toUpperCase(Locale.ROOT)));
        List<String> stored = aIn.store().keyVariables(RouteCoverageCensus.packageName(aPkgKey),
                aDataset);
        if (!stored.isEmpty())
        {
            // FOLD-WRFIX5 M-5: the store's key restricted to the columns the block carries, as a
            // real Define keeps it (never swapped for a key unique by construction)
            return stored.stream().filter(have::contains).toList();
        }
        List<String> out = new ArrayList<>();
        for (String k : List.of("STUDYID", "USUBJID", "POOLID",
                RouteCoverageCensus.prefixOf(aDataset) + "SEQ"))
        {
            if (have.contains(k) && !("POOLID".equals(k) && out.contains("USUBJID")))
            {
                out.add(k);
            }
        }
        return out;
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
            // WR-FIX2 (nn): the dataset's own prefix's member first (MHSEV is no ADAE column);
            // another prefix's only where no own member is legitimate
            String ownPrefix = RouteCoverageCensus.isAdam(pkg) ? adamSdtmPrefix(aDataset) : aPrefix;
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < members.size(); i++)
            {
                order.add(i);
            }
            if (ownPrefix != null && !ownPrefix.isEmpty())
            {
                String op = ownPrefix.toUpperCase(Locale.ROOT);
                order.sort(Comparator.comparingInt(
                        i -> members.get(i).toUpperCase(Locale.ROOT).startsWith(op) ? 0 : 1));
            }
            for (int pass = 0; pass < 3 && pick < 0; pass++)
            {
                for (int o = 0; o < order.size() && pick < 0; o++)
                {
                    int i = order.get(o);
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
                // WR-FIX4 (ccc): value=<member>=<v>[;<member>=<v>…] gives each member its own
                // value; a member it does not name keeps its typed cell (or, present, its cells)
                String mine = memberValue(aValue, m, var, ds, aPrimary);
                String cell = aEmpty ? typer.blank(name)
                        : Objects.requireNonNullElse(mine, typer.cell(name));
                String next = CdtText.add(text, ds, typer.colLine(name), cell);
                if (next == null && !aEmpty && mine != null)
                {
                    // the target's column the base already carries (DRAFT-900001..4: the AE-3.4
                    // base prints AESOCCD empty): value= gives its cells, the state stays PRESENT
                    next = CdtText.set(text, ds, name, mine, List.of());
                }
                if (next == null && aEmpty)
                {
                    // a column the base already carries: EMPTY blanks its cells (WR-FIX2: the
                    // declaration was refused as "carries a non-blank cell" before)
                    next = CdtText.set(text, ds, name, cell, List.of());
                }
                text = next == null ? text : next;
            }
        }
        return text;
    }


    /**
     * The value= cell of one member: a plain value is every member's; a list
     * {@code <member>=<v>[;<member>=<v>…]} gives a member (authored, resolved, bare or
     * {@code DS.COL}) its own, and none to a member it does not name.
     */
    static @Nullable String memberValue(@Nullable String aValue, String aMember, String aVar,
            String aDataset, String aPrimary)
    {
        if (aValue == null || !aValue.contains("="))
        {
            return aValue;
        }
        for (String part : aValue.split(";", -1))
        {
            int eq = part.indexOf('=');
            if (eq <= 0)
            {
                continue;
            }
            String key = part.substring(0, eq).trim();
            boolean hit = key.equalsIgnoreCase(aMember) || key.equalsIgnoreCase(aVar)
                    || key.equalsIgnoreCase(aDataset + "." + aVar)
                    || (aDataset.equalsIgnoreCase(aPrimary) && key.equalsIgnoreCase(aVar));
            if (hit)
            {
                return part.substring(eq + 1);
            }
        }
        return null;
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
            if (req == null && aStructure != null && aStructure.startsWith(MEDICAL_DEVICE))
            {
                // WR-FIX4 (fff): an ADaM-MD structure (ADDATES: MD BDS) the store lists no Required
                // variables for takes its base structure's, as the ADLB path does
                req = aLegit.adamRequired(aPkg, aStructure.substring(MEDICAL_DEVICE.length()));
            }
            if (req == null && aStructure != null)
            {
                req = Set.of("STUDYID", "USUBJID"); // ADaMIG: every ADaM dataset's keys
            }
            String sdtm = adamSdtmPrefix(aDataset);
            if (req != null)
            {
                for (String n : req)
                {
                    if (RouteCoverageCensus.isWildcardName(n) && n.contains("xx"))
                    {
                        // WR-FIX4 (ooo): a period template (TRTxxP) is carried as period 01
                        // (COREJ-ADAM-1182's ADSL sidecar lacked TRTxxP)
                        out.add(n.replace("xx", "01").toUpperCase(Locale.ROOT));
                        continue;
                    }
                    if (RouteCoverageCensus.isWildcardName(n))
                    {
                        continue;
                    }
                    String u = n.toUpperCase(Locale.ROOT);
                    // WR-FIX2 (mm): an ADaM --X names the SDTM prefix the dataset carries (ADMH:
                    // MHSEQ); without one the column is omitted - a literal -- is never written
                    if (u.startsWith("--"))
                    {
                        if (sdtm != null)
                        {
                            out.add(sdtm + u.substring(2));
                        }
                        continue;
                    }
                    out.add(u);
                }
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

    /** (family|dataset) → the class= token its executing sources write, or "" for none. */
    private static final Map<String, String> CLASS_MEMO = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * WR-FIX2 (ll): the {@code class=} token a block of the dataset carries in the rule's own
     * executing sources, else in the family's (the majority of those that write one), or null.
     */
    static @Nullable String sourceClass(Inputs aIn, String aRule, String aFamily, String aDataset,
            Function<String, String> aText)
    {
        String own = classIn(aIn, aFamily, aDataset, aText, aRule::equals);
        if (own != null)
        {
            return own.isEmpty() ? null : own;
        }
        String key = aFamily + "|" + aDataset.toUpperCase(Locale.ROOT);
        String fam = CLASS_MEMO.computeIfAbsent(key, k -> Objects
                .requireNonNullElse(classIn(aIn, aFamily, aDataset, aText, x -> true), ""));
        return fam.isEmpty() ? null : fam;
    }


    /** The majority class= of a dataset's primary blocks among matching executing scenarios. */
    private static @Nullable String classIn(Inputs aIn, String aFamily, String aDataset,
            Function<String, String> aText, java.util.function.Predicate<String> aRule)
    {
        Map<String, Integer> counts = new TreeMap<>();
        int seen = 0;
        for (ScenarioIn x : aIn.scenarios())
        {
            if (!x.family().equals(aFamily) || !aRule.test(x.scenario().getCoreId())
                    || x.scenario().getExpect() == RuleTestScenario.Verdict.SKIPPED
                    || !aDataset.equalsIgnoreCase(x.scenario().getDomain()))
            {
                continue;
            }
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
                String t = l.trim();
                if (t.startsWith("dataset " + aDataset.toUpperCase(Locale.ROOT) + " ")
                        || t.equals("dataset " + aDataset.toUpperCase(Locale.ROOT)))
                {
                    seen++;
                    Matcher m = Pattern.compile("\\bclass=(\"[^\"]*\"|\\S+)").matcher(t);
                    counts.merge(m.find() ? m.group(1) : "", 1, Integer::sum);
                    break;
                }
            }
        }
        if (seen == 0)
        {
            return null;
        }
        return counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey)
                .orElse(null);
    }

    /** The prefix of an ADaM-MD structure's name ({@code MEDICAL DEVICE BASIC DATA STRUCTURE}). */
    static final String MEDICAL_DEVICE = "MEDICAL DEVICE ";

    /** The SDTM prefix an ADaM dataset carries ({@code ADMH} → {@code MH}), or null. */
    static @Nullable String adamSdtmPrefix(String aDataset)
    {
        String ds = aDataset.toUpperCase(Locale.ROOT);
        return ds.length() == 4 && ds.startsWith("AD") && Character.isLetter(ds.charAt(2))
                && Character.isLetter(ds.charAt(3)) && !"ADSL".equals(ds) ? ds.substring(2) : null;
    }


    /**
     * The members as the primary block spells them, upper case (XL-WRFIX4 MED-1): a qualified
     * member of the primary itself ({@code SJ.SJSTDTC} on SJ, CDISC-SEND-0401) also by its bare
     * name, so completion never re-adds it; another dataset's stays qualified. A template name
     * keeps its markers.
     */
    static Set<String> ownNames(List<String> aMembers, String aPrimary, String aDataset)
    {
        Set<String> out = new TreeSet<>();
        for (String m : aMembers)
        {
            String u = RouteCoverageCensus.isWildcardName(m) ? m : m.toUpperCase(Locale.ROOT);
            out.add(u);
            int dot = u.indexOf('.');
            if (dot > 0 && (u.substring(0, dot).equalsIgnoreCase(aPrimary)
                    || u.substring(0, dot).equalsIgnoreCase(aDataset)))
            {
                out.add(u.substring(dot + 1));
            }
        }
        return out;
    }


    /**
     * WR-FIX5 (sss) - COREJ-SDTM-7020 (completion added DM.RFSTDTC and the rule skipped every
     * file): whether the rule lists the column in {@code Requirements.Variables.None} at the block
     * - its presence gates the rule off, so completion never adds it.
     */
    static boolean noneListed(RuleReadSurface aSurface, String aBlock, boolean aPrimary,
            String aColumn)
    {
        Set<RuleReadSurface.Source> src = aSurface.view(aBlock.toUpperCase(Locale.ROOT), aPrimary)
                .names().get(aColumn.toUpperCase(Locale.ROOT));
        return src != null && src.contains(RuleReadSurface.Source.REQ_NONE);
    }


    /** Plan A's read surface of the rule at the primary (its domain code as the engine has it). */
    static RuleReadSurface surface(Rule aRule, RouteCoverageCensus.Legitimacy aLegit,
            String aPkgKey, String aPrimary)
    {
        String code = Objects.requireNonNullElse(domainCode(aLegit, aPkgKey, aPrimary), aPrimary);
        return RuleReadSurface.of(aRule, null, code, aPrimary.toUpperCase(Locale.ROOT));
    }


    /** What the rule reads by name: its route columns, unqualified (resolved) and qualified. */
    static Set<String> reads(Rule aRule, String aRuleId, String aPrefix)
    {
        Set<String> out = new TreeSet<>(routeColumns(aRule, aRuleId, aPrefix));
        out.addAll(qualifiedRouteColumns(aRule, aRuleId));
        return out;
    }


    /** The qualified route columns of a rule ({@code DS.COL}, upper case; LF-WRFIX4 H-1). */
    static Set<String> qualifiedRouteColumns(Rule aRule, String aRuleId)
    {
        Set<String> out = new TreeSet<>();
        for (Subject s : RouteCoverageCensus.subjects(aRuleId, aRule).values())
        {
            for (String m : s.members())
            {
                if (ScopeVariableEntry.parse(m).isQualified())
                {
                    out.add(m.toUpperCase(Locale.ROOT));
                }
            }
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
        String pkg = RouteCoverageCensus.packageName(aPkgKey);
        if (scansNames(aRule))
        {
            // WR-FIX5 (vvv), plan B section 3 (d) 2 / RC-C9: no completion for a rule that reads
            // the variable cursor or scans names - an added column is an added evaluation
            // (COREJ-ADAM-1003's completed DESEQ fired); only the dataset's identifiers (WR-FIX4
            // (mmm), COREJ-ADAM-0019) - the minimal file is admitted at landing (MINIMAL-BY-DESIGN)
            return identifiers(aText, aRule, aRoute.rule(), aSub, aPrimary, aDataset, aPkgKey,
                    aLegit, aTyper);
        }
        String start = aText;
        String structure = RouteCoverageCensus.isAdam(pkg)
                ? adamStructure(start, aPrimary, aDataset)
                : null;
        Set<String> mandatory = mandatory(aLegit, pkg, aDataset, structure);
        List<String> lines = CdtText.lines(start);
        CdtText.Block b = CdtText.block(lines, aPrimary);
        if (b == null)
        {
            throw new Refused("no primary block " + aPrimary);
        }
        Set<String> have = new TreeSet<>();
        CdtText.columns(lines, b).forEach(c -> have.add(c.toUpperCase(Locale.ROOT)));
        String prefix = RouteCoverageCensus.prefixOf(aDataset);
        Set<String> own = ownNames(RouteCoverageCensus.resolve(aSub.members(), prefix), aPrimary,
                aDataset);
        Set<String> routes = new TreeSet<>(routeColumns(aRule, aRoute.rule(), prefix));
        ownNames(new ArrayList<>(qualifiedRouteColumns(aRule, aRoute.rule())), aPrimary, aDataset)
                .stream().filter(n -> n.indexOf('.') < 0).forEach(routes::add);
        Set<String> grouped = groupedNames(aRule, prefix);
        RuleReadSurface gate = surface(aRule, aLegit, aPkgKey, aPrimary);
        String text = start;
        for (String m : mandatory)
        {
            if (have.contains(m) || noneListed(gate, aPrimary, true, m))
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
            // WR-FIX4 (lll): a column the rule groups or keys by gets varied realistic values -
            // one constant makes every group one (CG0536 EPOCH, SEND-0083 BGTPTNUM)
            String next = grouped.contains(m)
                    ? CdtText.addEach(text, aPrimary, aTyper.colLine(m),
                            aTyper.varied(m, rowsOf(text, aPrimary)))
                    : CdtText.add(text, aPrimary, aTyper.colLine(m), aTyper.completionCell(m));
            text = next == null ? text : next;
        }
        return text;
    }


    /**
     * The identifiers a record of the dataset carries: STUDYID, USUBJID (ADaM); STUDYID, DOMAIN,
     * USUBJID (or a SEND pool's POOLID) and the dataset's own --SEQ where the IG defines them (SDTM
     * / SEND) - added when absent and no route column of the rule.
     */
    static String identifiers(String aText, Rule aRule, String aRuleId, Subject aSub,
            String aPrimary, String aDataset, String aPkgKey, RouteCoverageCensus.Legitimacy aLegit,
            Typer aTyper)
    {
        String pkg = RouteCoverageCensus.packageName(aPkgKey);
        String prefix = RouteCoverageCensus.prefixOf(aDataset);
        List<String> ids = RouteCoverageCensus.isAdam(pkg) ? List.of("STUDYID", "USUBJID")
                : List.of("STUDYID", "DOMAIN", "USUBJID", prefix + "SEQ");
        Set<String> routes = routeColumns(aRule, aRuleId, prefix);
        Set<String> own = new TreeSet<>();
        RouteCoverageCensus.resolve(aSub.members(), prefix)
                .forEach(m -> own.add(m.toUpperCase(Locale.ROOT)));
        String text = aText;
        for (String id : ids)
        {
            boolean defined = RouteCoverageCensus.isAdam(pkg) || aLegit.legit(aPkgKey, aDataset,
                    null, List.of(id), false, State.PRESENT) != Legit.UNDEFINED;
            if (!defined || routes.contains(id) || own.contains(id)
                    || noneListed(surface(aRule, aLegit, aPkgKey, aPrimary), aPrimary, true, id))
            {
                continue;
            }
            String next = CdtText.add(text, aPrimary, aTyper.colLine(id), aTyper.cell(id));
            text = next == null ? text : next;
        }
        return text;
    }


    static @Nullable String adamStructure(String aText, String aPrimary, String aDataset)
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
        String known = MergeEquivalenceArm.ADAM.get(aDataset);
        if (known != null)
        {
            return known;
        }
        // WR-FIX4 (ooo): a block named by its data (ADLB, ADAE) takes the structure its columns
        // show - BDS by its parameter columns, OCCDS by a topic --TERM / --DECOD - so plan A's
        // Required list completes it (COREJ-ADAM-0162 / 0326: ADLB toggles lacked PARAM)
        Set<String> cols = columnsOf(aText, aPrimary);
        if (cols.stream().anyMatch(c -> Set.of("PARAMCD", "PARAM", "AVAL", "AVALC").contains(c)))
        {
            return "BASIC DATA STRUCTURE";
        }
        if (cols.stream().anyMatch(c -> c.endsWith("TERM") || c.endsWith("DECOD")))
        {
            return "OCCURRENCE DATA STRUCTURE";
        }
        return null;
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
        // FOLD-WRFIX5: every function plan A's read surface knows to enumerate or filter variable
        // names (find_vars - CDISC-SEND-0114 - get_dataset_filtered_variables - CDISC-CG0562 -,
        // the schema and metadata walks, the variable_ builtins), not a hand list
        case Expr.Call c -> CURSOR_NAMES.contains(c.name().toLowerCase(Locale.ROOT))
                || RuleReadSurface.enumeratesNames(c.name())
                || c.kwargs().containsKey("name_pattern")
                || c.args().stream().anyMatch(RouteScenarioWriter::cursor)
                || c.kwargs().values().stream().anyMatch(RouteScenarioWriter::cursor);
        case Expr.Ref r -> CURSOR_NAMES.contains(r.name().toLowerCase(Locale.ROOT))
                || RuleReadSurface.enumeratesNames(r.name());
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
        // WR-FIX2 (oo): the scope the package rule runs with, as compiled from rules-src (a
        // merged or split catalog entry's per-version leg), so the deriver need not rebuild it
        b.append("scope (compiled, ").append(aPkgKey).append(") ").append(aRule.getScope())
                .append('\n');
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
                + " run; a PRESENT file also owes its registers/route-sensitivity.tsv row (drop /"
                + " set), an ABSENT file of a reopened route its add arm (add / add <member>=<value>)"
                + "\n");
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
        Result r = RouteCoverageCensus.run(
                new Inputs(one, List.of(new ScenarioIn(aW.family(), rel, scenario)), aIn.store(),
                        aIn.exceptions(), aIn.supplement(), citedRows(aReq, rel, aW.pkgKey())));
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
     * The declared co-subjects' verdicts (WR-FIX (b)): each realised in its declared state and on a
     * legitimate shape (I6); only the target must be live (WR-FIX2 (aa)).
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
                // only the TARGET must be live (WR-FIX2 (aa), coordinator): a declared co-subject
                // is realised and legitimate - var_exists(A) and not var_exists(B) masks B's
                // declaration by construction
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
        List<String> repeats = new ArrayList<>();
        List<String> sets = new ArrayList<>();
        List<String> addRows = new ArrayList<>();
        List<String> ct = new ArrayList<>();
        Map<String, String> cites = new LinkedHashMap<>();
        Map<String, String> accepts = new LinkedHashMap<>();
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
                if ("add-row".equals(k))
                {
                    // --add-row <DS> <col>=<value>,...: two tokens
                    if (i + 1 >= args.length)
                    {
                        throw new IllegalArgumentException(
                                "--add-row needs <DS> <col>=<value>,...");
                    }
                    v = String.join(":", v, args[++i]);
                }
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
            case "repeat-row" -> repeats.add(v);
            case "set" -> sets.add(v);
            case "ct" -> ct.add(v);
            case "add-row" -> addRows.add(v);
            case "accept-fill" ->
            {
                int eq = v.indexOf('=');
                if (eq <= 0)
                {
                    throw new IllegalArgumentException("--accept-fill expects <DS>.<COL>=<reason>");
                }
                accepts.put(v.substring(0, eq), v.substring(eq + 1));
            }
            case "add-col" ->
            {
                int eq = v.indexOf('=');
                if (eq <= 0)
                {
                    throw new IllegalArgumentException(
                            "--add-col expects <DS>.<COL>=<DOC>/<VER>:<page>:<line>[-<line>]");
                }
                cites.put(v.substring(0, eq), v.substring(eq + 1));
            }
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
        Path register = module.resolve(RouteCoverageCensus.CITED_REGISTER);
        Inputs in = new Inputs(packages, RouteCoverageCensus.scenarios(suites, failures),
                RouteCoverageCensus.storeView(),
                RouteCoverageCensus.exceptions(census.resolve("route-model-exceptions.tsv")),
                RouteCoverageCensus.supplement(census.resolve("route-structure-supplement.tsv")),
                RouteCoverageCensus.citedColumns(register));
        Result r = RouteCoverageCensus.run(in);
        String base = opt.containsKey("base")
                ? Files.readString(Path.of(opt.get("base")), StandardCharsets.UTF_8)
                : null;
        Request req = new Request(args[0], Kind.valueOf(args[1]), args[2], State.valueOf(args[3]),
                opt.get("source"), base, opt.get("value"), with, opt.get("package"),
                opt.get("dataset"), opt.containsKey("bases") ? Path.of(opt.get("bases")) : null,
                blocks, opt.get("define"), new Edits(repeats, addRows, sets, ct, cites, accepts));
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
        // WR-FIX5 (vvv): a cursor rule's minimal file carries its plan A admission rows beside it
        // RV-WRFIX5 LOW-3: the identity at the landed path - relative to the suites when the
        // out-dir is inside them, else the <family>/<rule>/<name> the landing copies it to
        Path landed = out.toAbsolutePath().normalize().resolve(name);
        String landedRel = landed.startsWith(suites.toAbsolutePath().normalize())
                ? suites.toAbsolutePath().normalize().relativize(landed).toString().replace('\\',
                        '/')
                : w.family() + "/" + req.rule() + "/" + name;
        List<String> admitted = admissionRows(text, in, rule(in, req.rule(), w.pkgKey()),
                req.rule(), w.family(), landedRel);
        String sheet = w.worksheet();
        if (!admitted.isEmpty())
        {
            Files.writeString(out.resolve(name.replace(".cdt", ".admitted.tsv")),
                    String.join("\n", admitted) + "\n", StandardCharsets.UTF_8);
            sheet += "plan A admission rows (RC-C9, for registers/scenario-minimal-admitted.tsv):\n"
                    + String.join("\n", admitted) + "\n";
        }
        Files.writeString(out.resolve(name.replace(".cdt", ".worksheet.txt")), sheet,
                StandardCharsets.UTF_8);
        // RV-WRFIX4 H-1: a cited column's row goes to the committed register (the census reads
        // only that), keyed to the file's suites path; the docs-required guard re-verifies it
        // LF-WRFIX4 L-6: only a file written into the suites gets its row; a scratch out-dir gets
        // the rows beside the file, for the landing to append
        List<RouteCoverageCensus.CitedColumn> rows = citedRows(req,
                w.family() + "/" + req.rule() + "/" + name, w.pkgKey());
        if (out.toAbsolutePath().normalize().startsWith(suites.toAbsolutePath().normalize()))
        {
            appendCited(register, rows);
        }
        else if (!rows.isEmpty())
        {
            List<String> tsv = new ArrayList<>();
            rows.forEach(c -> tsv.add(c.tsv()));
            Files.writeString(out.resolve(name.replace(".cdt", ".cited.tsv")),
                    String.join("\n", tsv) + "\n", StandardCharsets.UTF_8);
        }
        System.out.println("[route-scenario] " + w.mode() + " " + name
                + (w.source() == null ? "" : " from " + w.source()) + " (" + w.pkgKey() + ", "
                + w.dataset() + ")");
    }


    /**
     * Appends register rows not yet present (by file and column; a changed citation replaces the
     * old row), the header first in a new register.
     */
    static void appendCited(Path aRegister, List<RouteCoverageCensus.CitedColumn> aRows)
        throws IOException
    {
        if (aRows.isEmpty())
        {
            return;
        }
        List<String> lines = Files.isRegularFile(aRegister)
                ? new ArrayList<>(Files.readAllLines(aRegister, StandardCharsets.UTF_8))
                : new ArrayList<>(List.of("# The IG-cited columns of route scenarios (RV-WRFIX4"
                        + " H-1): written by the route writer's --add-col, read by the census,"
                        + " verified against the text layers by RouteCoverageGuardTest.",
                        "file\tcolumn\tdocument\tat\tquote"));
        for (RouteCoverageCensus.CitedColumn r : aRows)
        {
            String key = r.file() + "\t" + r.column() + "\t";
            lines.removeIf(l -> l.startsWith(key));
            lines.add(r.tsv());
        }
        Files.createDirectories(Objects.requireNonNull(aRegister.toAbsolutePath().getParent()));
        Files.writeString(aRegister, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
    }

    /** The command line. */
    static final String USAGE = "usage: <rule> <kind> <subject> <PRESENT|ABSENT> <out-dir>"
            + " [source=<rel>] [base=<file>] [value=<cell>] [--with <subject>=<PRESENT|EMPTY|ABSENT>]..."
            + " [--package <key>] [--dataset <DS>] [--block <DS>]... [--bases <igex-bases dir>]"
            + " [--define <file>|generate[:<KEY>,...]] [--repeat-row <n>[:<k>]]..."
            + " [--set [<DS>.]<col>[@<row>]=<value>]... [--add-row <DS> <col>=<value>,...]..."
            + " [--ct <CT package id>]... [--add-col <DS>.<COL>=<DOC>/<VER>:<page>:<line>[-<line>]]..."
            + " [--accept-fill <DS>.<COL>=<reason>]...";
}
