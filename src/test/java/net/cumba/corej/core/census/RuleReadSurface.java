package net.cumba.corej.core.census;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import net.cumba.cdisc.metadata.store.standards.AdamDataStructureDetector;
import net.cumba.cdisc.metadata.store.standards.AdamSubclassDetector;
import net.cumba.corej.core.exec.DatasetIdentity;
import net.cumba.corej.core.exec.RuleSpecialiser;
import net.cumba.corej.core.exec.ScopeMatcher;
import net.cumba.corej.core.exec.ScopeVariableEntry;
import net.cumba.corej.core.expr.OperandKind;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.expr.eval.BroadcastFold;
import net.cumba.corej.core.expr.eval.FoldCapability;
import net.cumba.corej.core.gen.WildcardExpander;
import net.cumba.corej.core.model.CheckCondition;
import net.cumba.corej.core.model.CheckConditionAll;
import net.cumba.corej.core.model.CheckConditionAny;
import net.cumba.corej.core.model.CheckConditionExpression;
import net.cumba.corej.core.model.CheckConditionNot;
import net.cumba.corej.core.model.CompiledBinding;
import net.cumba.corej.core.model.ExpansionDirective;
import net.cumba.corej.core.model.MatchDataset;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.VariableRequirement;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioDeclaredScopeProvider;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.view.OverlayDataTable;
import org.jspecify.annotations.Nullable;

/**
 * The ONE read surface of a rule at a dataset ({@code PLAN-corej-minimal-fixture-req-column-scan}
 * section 2 (a), MFX-C10; {@code PLAN-corej-route-coverage} RC-C2): every column NAME the rule may
 * read on the evaluated dataset and on each other dataset of a run, each with the
 * {@linkplain Source sources} it comes from, and every name PATTERN (a wildcard capture, a computed
 * name, a column-list call, a schema walk) as a predicate over names. A missing column is
 * <em>read</em> when it is a name of the view or matches one of its patterns.
 *
 * <p>
 * Who reads it: the gap census classes a missing Required / Expected column R (read) or N (unread)
 * with it ({@link ScenarioReqColumnCensus}); the census guard asserts that every
 * {@code ABSENT-ROUTE} column is read; the padding harness pads only what it calls unread
 * ({@link ScenarioPaddingInvariance}), which is also the instrument that proves it misses no read
 * the data exercises; plan B's route census takes its route columns from it and classifies every
 * name it reports by {@linkplain View#sourcesOf provenance}.
 * </p>
 *
 * <p>
 * What it collects, from the rule specialised at the dataset ({@link RuleSpecialiser}: {@code --}
 * resolved with the dataset's prefix):
 * </p>
 * <ul>
 * <li>{@link Source#CHECK} / {@link Source#PRECONDITION} / {@link Source#BINDING}: the engine's own
 * read walk {@link FoldCapability#readColumnNames} over the compiled Check (every level), the
 * compiled Precondition and every compiled {@code $}-binding;</li>
 * <li>{@link Source#PRESENCE}: the name arguments of {@code var_exists} and the column-status
 * predicates, bare <b>and</b> quoted, which {@code readColumnNames} leaves out on purpose;</li>
 * <li>{@link Source#FOREIGN}: the columns of a foreign reader ({@code domain=} calls but their
 * {@code group=}, {@code referenced_record_count}'s {@code filter=}, the keys of
 * {@code referenced_key_is_unique}) — reads of ANOTHER dataset, attributed to the named dataset
 * when the {@code domain=} value is a literal, else to every other dataset;</li>
 * <li>{@link Source#REQ_ALL} / {@link Source#REQ_ANY} / {@link Source#REQ_ALL_OR_NONE} /
 * {@link Source#REQ_NONE}: the {@code Requirements.Variables} entries as the gate parses them
 * ({@link ScopeVariableEntry#parse}: the type tag dropped, a qualified entry on its dataset);</li>
 * <li>{@link Source#MATCH_KEY}: the {@code Match_Datasets} keys, on both sides;</li>
 * <li>{@link Source#MESSAGE}: the names the message templates fill at the dataset (the specialised
 * rule's name-slot reads, which the report's token resolver substitutes);</li>
 * <li>{@link Source#OUTPUT} / {@link Source#KEEP_ROW} / {@link Source#GROUPING}: the output
 * variables a finding row carries, {@code Keep_Row_Findings}, the {@code Grouping} variables;</li>
 * <li>{@link Source#SUPP_MERGE}: on a SUPP / SQ dataset of a rule whose SUPP merge is on, the
 * columns the merge pivots by;</li>
 * <li>{@link Source#GROUP_KEY}: the {@code group=} members of a foreign reader, on the grouped
 * dataset (the evaluated side is the engine's own {@link FoldCapability#readColumnNames});</li>
 * <li>{@code find_vars(…)}: its literal name or pattern argument as a {@link Source#PRESENCE} read
 * (a pattern also {@link Source#WILDCARD}), a qualified one on its dataset; a computed argument as
 * a {@link Source#COMPUTED} pattern matching every name;</li>
 * <li>patterns — {@link Source#WILDCARD} (an {@code xx} / {@code zz} / {@code y} / {@code w} /
 * {@code *} name, a regex {@code Requirements} entry), {@link Source#COMPUTED} (a {@code ${…}}
 * name, a presence predicate over a computed argument), {@link Source#SCHEMA} (a walk over the
 * dataset's own columns: {@code get_column_order_from_dataset} and its kin, a variable-cursor rule,
 * an {@code Expansion} over the variables — every name matches) and {@link Source#METADATA_LIST} (a
 * list of names the library serves: {@code get_column_order_from_library(core=…)} and its kin —
 * every name of the listed cores matches).</li>
 * </ul>
 *
 * <p>
 * ⚠ The surface over-approximates on purpose where the engine's own walk cannot attribute a read (a
 * computed {@code domain=}, a schema walk): a name wrongly called read costs a register row; a name
 * wrongly called unread is padded and turns the padding harness red, which is how a missed read is
 * found.
 * </p>
 */
public final class RuleReadSurface
{

    /** Where a name of the surface comes from. */
    public enum Source
    {
        /** {@link FoldCapability#readColumnNames} over a compiled Check root. */
        CHECK,
        /** {@link FoldCapability#readColumnNames} over the compiled Precondition. */
        PRECONDITION,
        /** {@link FoldCapability#readColumnNames} over a compiled {@code $}-binding. */
        BINDING,
        /** The name argument of {@code var_exists} or a column-status predicate. */
        PRESENCE,
        /** A column read by a foreign reader (another dataset's read). */
        FOREIGN,
        /** A {@code Requirements.Variables.All} entry. */
        REQ_ALL,
        /** A member of a {@code Requirements.Variables.Any} group. */
        REQ_ANY,
        /** A member of a {@code Requirements.Variables.All_Or_None} group. */
        REQ_ALL_OR_NONE,
        /** A {@code Requirements.Variables.None} entry. */
        REQ_NONE,
        /** A {@code Match_Datasets} key. */
        MATCH_KEY,
        /** A name a message template fills at the dataset. */
        MESSAGE,
        /** An output variable of a finding row. */
        OUTPUT,
        /** A {@code Keep_Row_Findings} name. */
        KEEP_ROW,
        /** A {@code Grouping} variable. */
        GROUPING,
        /** A column the SUPP merge pivots by (a SUPP / SQ dataset). */
        SUPP_MERGE,
        /**
         * A {@code group=} key member of a foreign reader, on the grouped (foreign) dataset: the
         * aggregate keys the foreign records by it, and a member present on one side only is a
         * degenerate key (an ERROR), so the column is read there (MFX-P2 full padding run: 33
         * {@code executionError_*_without_usubjid} scenarios moved when the foreign block was
         * padded with its key).
         */
        GROUP_KEY,
        /**
         * A column whose presence moves the rule's scope verdict through the ADaM structure /
         * subclass detector of an undeclared dataset, for a rule scoped by {@code Data_Structures}
         * / {@code Subclasses} (CL-A L4): asked of a surface built with its table, for the names a
         * caller would add ({@link #scopeDetectorReads}).
         */
        SCOPE_DETECTOR,
        /** A wildcard capture or a regex entry (a pattern). */
        WILDCARD,
        /** A computed name (a pattern). */
        COMPUTED,
        /** A walk over the dataset's own columns (a pattern matching every name). */
        SCHEMA,
        /** A list of names the library serves (a pattern over the listed cores). */
        METADATA_LIST
    }


    /**
     * A name predicate.
     *
     * @param authored
     *            the name or call as the rule writes it
     * @param regex
     *            the anchored, case-insensitive name pattern, or {@code null} for every name
     * @param cores
     *            for {@link Source#METADATA_LIST}: the library cores the list serves, {@code null}
     *            for every core; {@code null} for the other sources
     * @param source
     *            the source
     */
    public record NamePattern(String authored, @Nullable Pattern regex, @Nullable Set<String> cores,
            Source source)
    {

        /**
         * Whether the pattern matches a name of the given library core.
         *
         * @param aName
         *            the column name
         * @param aCore
         *            its core in the expected set ({@code Req} / {@code Exp} / {@code HR}), or
         *            {@code null} when unknown (then a core-restricted list matches)
         * @return the answer
         */
        public boolean matches(String aName, @Nullable String aCore)
        {
            if (cores != null && aCore != null && !cores.contains(aCore))
            {
                return false;
            }
            return regex == null || regex.matcher(aName).matches();
        }
    }


    /**
     * One dataset's view of the surface.
     *
     * @param dataset
     *            the dataset (upper case)
     * @param primary
     *            whether it is the evaluated dataset
     * @param names
     *            name (upper case) → its sources
     * @param patterns
     *            the patterns
     */
    public record View(String dataset, boolean primary, SortedMap<String, Set<Source>> names,
            List<NamePattern> patterns)
    {

        /** Copies the collections. */
        public View
        {
            SortedMap<String, Set<Source>> copy = new TreeMap<>();
            names.forEach((k, v) -> copy.put(k, Collections.unmodifiableSet(EnumSet.copyOf(v))));
            names = Collections.unmodifiableSortedMap(copy);
            patterns = List.copyOf(patterns);
        }


        /**
         * Whether the rule reads the column, its core unknown.
         *
         * @param aName
         *            the column name
         * @return the answer
         */
        public boolean reads(String aName)
        {
            return reads(aName, null);
        }


        /**
         * Whether the rule reads the column of the given library core.
         *
         * @param aName
         *            the column name
         * @param aCore
         *            its core, or {@code null}
         * @return the answer
         */
        public boolean reads(String aName, @Nullable String aCore)
        {
            return !sourcesOf(aName, aCore).isEmpty();
        }


        /**
         * The sources of a name: its own and every matching pattern's — the provenance plan B's
         * route census classifies by (RC-C2).
         *
         * @param aName
         *            the column name
         * @param aCore
         *            its core, or {@code null}
         * @return the sources, empty when the name is unread
         */
        public SortedSet<Source> sourcesOf(String aName, @Nullable String aCore)
        {
            String n = aName.toUpperCase(Locale.ROOT);
            SortedSet<Source> out = new TreeSet<>();
            Set<Source> own = names.get(n);
            if (own != null)
            {
                out.addAll(own);
            }
            for (NamePattern p : patterns)
            {
                if (p.matches(n, aCore))
                {
                    out.add(p.source());
                }
            }
            return out;
        }


        /** Whether a pattern of the view matches every name (a schema walk). */
        public boolean readsEveryName()
        {
            return patterns.stream().anyMatch(p -> p.regex() == null && p.cores() == null);
        }
    }

    /** The target key of the evaluated dataset. */
    static final String PRIMARY = "";

    /** The target key of "every other dataset" (a foreign read the walk cannot attribute). */
    static final String ANY_OTHER = "*";

    /** The {@code domain=} literal of the evaluated dataset's own family. */
    static final String OWN_FAMILY = "--";

    /** The calls that walk the dataset's own columns (a schema read: every name matches). */
    static final Set<String> SCHEMA_CALLS = Set.of("get_column_order_from_dataset",
            "get_dataset_filtered_variables", "variable_names", "variable_count",
            "duplicate_label_variables", "inconsistent_enumerated_columns",
            "column_series_metadata", "natural_key_variables", "split_sibling_length_mismatch");

    /** The schema walk of ANOTHER dataset. */
    static final Set<String> FOREIGN_SCHEMA_CALLS = Set.of("referenced_dataset_variables");

    /**
     * The calls that list names the library (or the Define) serves, with the cores they list —
     * {@code null}: every core.
     */
    static final Map<String, @Nullable Set<String>> METADATA_CALLS = metadataCalls();

    /** The builtin prefixes of a variable-cursor read (every column of the dataset). */
    private static final List<String> VARIABLE_BUILTIN_PREFIXES = List.of("variable_",
            "library_variable_", "define_variable_");

    /** The columns a SUPP merge pivots by. */
    static final Set<String> SUPP_MERGE_COLUMNS = Set.of("STUDYID", "RDOMAIN", "USUBJID", "IDVAR",
            "IDVARVAL", "QNAM", "QVAL");

    /** The dynamic column function: its argument names the columns it reads (an entry). */
    static final String FIND_VARS = "find_vars";

    /**
     * Whether a function (or builtin) enumerates or filters the variable names of a dataset or
     * library - a schema walk, a foreign schema walk, {@code find_vars}, a metadata name list, a
     * variable-cursor builtin: for such a rule an added column is an added evaluation (the route
     * writer's RC-C9 decision, FOLD-WRFIX5).
     *
     * @param aName
     *            the function or builtin name
     * @return whether it enumerates names
     */
    static boolean enumeratesNames(String aName)
    {
        String f = aName.toLowerCase(Locale.ROOT);
        return SCHEMA_CALLS.contains(f) || FOREIGN_SCHEMA_CALLS.contains(f) || FIND_VARS.equals(f)
                || METADATA_CALLS.containsKey(f)
                || VARIABLE_BUILTIN_PREFIXES.stream().anyMatch(f::startsWith);
    }

    private static final Pattern COMPUTED_PART = Pattern.compile("\\$\\{[^}]*}");

    private final SortedMap<String, SortedMap<String, Set<Source>>> names = new TreeMap<>();

    private final Map<String, List<NamePattern>> patterns = new LinkedHashMap<>();

    private final String prefix;

    private final boolean suppMerge;

    private final Set<String> selfNames = new TreeSet<>();

    private final String datasetName;

    /** The evaluated dataset's domain code (a {@code --} in a {@code domain=} literal). */
    private String domainCode = "";

    /** The compiled bindings by name ({@code $x}), for a computed {@code find_vars} argument. */
    private final Map<String, Expr> bindings = new LinkedHashMap<>();

    private @Nullable Rule rule;

    private @Nullable IDataTable table;

    private RuleReadSurface(String aPrefix, boolean aSuppMerge, String aDatasetName)
    {
        prefix = aPrefix;
        suppMerge = aSuppMerge;
        datasetName = aDatasetName.toUpperCase(Locale.ROOT);
    }


    private static Map<String, @Nullable Set<String>> metadataCalls()
    {
        Map<String, @Nullable Set<String>> m = new LinkedHashMap<>();
        m.put("required_variables", Set.of("Req"));
        m.put("expected_variables", Set.of("Req", "Exp"));
        for (String n : List.of("get_column_order_from_library", "get_model_column_order",
                "get_permitted_column_order", "get_model_filtered_variables",
                "get_parent_model_column_order", "referenced_library_variables",
                "define_variable_names", "define_key_variables", "cdash_model_roots",
                "cdash_model_timing_fields"))
        {
            m.put(n, null);
        }
        return Collections.unmodifiableMap(m);
    }


    /**
     * The read surface of a package rule at a dataset.
     *
     * @param aRule
     *            the rule as the harness runs it (a package rule)
     * @param aTable
     *            the evaluated dataset, or {@code null} (then the AP / SUPP nuances of the prefix
     *            are not read)
     * @param aDomainCode
     *            the dataset's CDISC domain code as the engine is handed it
     * @param aDatasetName
     *            the evaluated dataset's own name (a dotted self-reference counts as primary)
     * @return the surface
     */
    public static RuleReadSurface of(Rule aRule, @Nullable IDataTable aTable, String aDomainCode,
            String aDatasetName)
    {
        String prefix = DatasetIdentity.variableWildcardPrefix(aTable, aDomainCode);
        RuleReadSurface s = new RuleReadSurface(prefix == null ? "" : prefix,
                aRule.isSuppMergeEnabled(), aDatasetName);
        s.selfNames.add(aDomainCode.toUpperCase(Locale.ROOT));
        s.domainCode = aDomainCode.toUpperCase(Locale.ROOT);
        s.selfNames.add(aDatasetName.toUpperCase(Locale.ROOT));
        Rule spec = RuleSpecialiser.specialise(aRule, aTable, aDomainCode);
        s.rule = aRule;
        s.table = aTable;
        s.collect(spec == null ? aRule : spec);
        return s;
    }


    /**
     * The view of the evaluated dataset.
     *
     * @return the view
     */
    public View primary()
    {
        SortedMap<String, Set<Source>> out = new TreeMap<>();
        List<NamePattern> pats = new ArrayList<>();
        merge(out, pats, PRIMARY);
        for (String self : selfNames)
        {
            merge(out, pats, self);
        }
        return new View(datasetName, true, out, pats);
    }


    /**
     * The view of another dataset of the run.
     *
     * @param aDataset
     *            its name
     * @return the view
     */
    public View other(String aDataset)
    {
        String ds = aDataset.toUpperCase(Locale.ROOT);
        SortedMap<String, Set<Source>> out = new TreeMap<>();
        List<NamePattern> pats = new ArrayList<>();
        merge(out, pats, ds);
        merge(out, pats, ANY_OTHER);
        if (suppMerge && (ds.startsWith("SUPP") || ds.startsWith("SQ")))
        {
            SUPP_MERGE_COLUMNS.forEach(c -> out
                    .computeIfAbsent(c, k -> EnumSet.noneOf(Source.class)).add(Source.SUPP_MERGE));
        }
        return new View(ds, false, out, pats);
    }


    /**
     * The view of a dataset: {@link #primary()} when it is the evaluated one, else {@link #other}.
     *
     * @param aDataset
     *            the dataset name
     * @param aPrimary
     *            whether it is the evaluated dataset
     * @return the view
     */
    public View view(String aDataset, boolean aPrimary)
    {
        return aPrimary ? primary() : other(aDataset);
    }


    private void merge(SortedMap<String, Set<Source>> aOut, List<NamePattern> aPatterns,
            String aTarget)
    {
        SortedMap<String, Set<Source>> n = names.get(aTarget);
        if (n != null)
        {
            n.forEach(
                    (k, v) -> aOut.computeIfAbsent(k, x -> EnumSet.noneOf(Source.class)).addAll(v));
        }
        List<NamePattern> p = patterns.get(aTarget);
        if (p != null)
        {
            aPatterns.addAll(p);
        }
    }

    // ---- collection ---------------------------------------------------------------------------


    private void collect(Rule aRule)
    {
        List<Expr> roots = new ArrayList<>();
        if (aRule.getCompiledBindings() != null)
        {
            aRule.getCompiledBindings().forEach(b -> bindings.put(b.name(), b.expression()));
        }
        if (aRule.getCheckLevelExprs() != null)
        {
            roots.addAll(aRule.getCheckLevelExprs().values());
        }
        else if (aRule.getCheckExpr() != null)
        {
            roots.add(aRule.getCheckExpr());
        }
        if (roots.isEmpty())
        {
            // no compiled Check (a template the native compiler declined): the authored leaves
            for (CheckCondition c : aRule.checkConditions())
            {
                authoredLeaves(c, roots);
            }
        }
        roots.forEach(r -> walk(r, Source.CHECK));
        if (aRule.getPreconditionExpr() != null)
        {
            walk(aRule.getPreconditionExpr(), Source.PRECONDITION);
        }
        List<CompiledBinding> bindings = aRule.getCompiledBindings();
        if (bindings != null)
        {
            bindings.forEach(b -> walk(b.expression(), Source.BINDING));
        }
        if (aRule.getEvaluationDomain() != null && aRule.getEvaluationDomain().varCursor())
        {
            schema(PRIMARY, "variable cursor");
        }
        requirements(aRule.effectiveVariableRequirement());
        matchDatasets(aRule.getMatchDatasets());
        aRule.getNameSlotReads().values().forEach(n -> name(n, Source.MESSAGE));
        if (aRule.getOutcome() != null)
        {
            all(aRule.getOutcome().getOutputVariables(), Source.OUTPUT);
            all(aRule.getOutcome().getKeepRowFindings(), Source.KEEP_ROW);
        }
        all(aRule.getEffectiveOutputVariables(), Source.OUTPUT);
        if (aRule.getGrouping() != null)
        {
            all(aRule.getGrouping().getVariables(), Source.GROUPING);
        }
        List<ExpansionDirective> expansion = aRule.getExpansion();
        if (expansion != null)
        {
            for (ExpansionDirective d : expansion)
            {
                if (d.getOver() != null && d.getOver().name().endsWith("VARIABLES"))
                {
                    schema(PRIMARY, "Expansion over " + d.getOverJson());
                    if ("SHARED_VARIABLES".equals(d.getOver().name()))
                    {
                        schema(ANY_OTHER, "Expansion over " + d.getOverJson());
                    }
                }
            }
        }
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


    private void all(@Nullable Collection<String> aNames, Source aSource)
    {
        if (aNames != null)
        {
            for (String n : aNames)
            {
                if (n != null && !n.isBlank())
                {
                    // an Output_Variables exclusion is written !X; it names X all the same
                    name(n.startsWith("!") ? n.substring(1) : n, aSource);
                }
            }
        }
    }


    private void walk(Expr aRoot, Source aSource)
    {
        FoldCapability.readColumnNames(aRoot).forEach(n -> name(n, aSource));
        calls(aRoot);
    }


    /** The walk of the reads {@code readColumnNames} leaves out on purpose. */
    private void calls(Expr aExpr)
    {
        switch (aExpr)
        {
        case Expr.Ref r ->
        {
            if (r.kind() == OperandKind.BUILTIN && VARIABLE_BUILTIN_PREFIXES.stream()
                    .anyMatch(p -> r.name().toLowerCase(Locale.ROOT).startsWith(p)))
            {
                schema(PRIMARY, r.name());
            }
        }
        case Expr.Not n -> calls(n.inner());
        case Expr.And a -> a.parts().forEach(this::calls);
        case Expr.Or o -> o.parts().forEach(this::calls);
        case Expr.Binary b ->
        {
            calls(b.left());
            calls(b.right());
        }
        case Expr.Call c -> call(c);
        case Expr.Lit lit when lit.kind() == Expr.LitKind.LIST -> ((List<?>) lit.value())
                .forEach(item -> calls((Expr) item));
        case Expr.Lit lit when lit.kind() == Expr.LitKind.SIDED ->
        {
            Expr.SidedKey key = (Expr.SidedKey) lit.value();
            calls(key.left());
            calls(key.right());
        }
        case Expr.Lit _ ->
        {
            // a scalar literal
        }
        }
    }


    private void call(Expr.Call aCall)
    {
        String fn = aCall.name();
        if ((BroadcastFold.isExistsCall(aCall) && fn.startsWith("var_"))
                || BroadcastFold.isBroadcastColumnPredicate(aCall))
        {
            presence(aCall.args().get(0));
        }
        else if (("var_exists".equals(fn) || BroadcastFold.BROADCAST_COLUMN_PREDICATES.contains(fn))
                && !aCall.args().isEmpty())
        {
            // over a $-binding or a computed argument: the name differs per record
            presence(aCall.args().get(0));
        }
        Expr domain = aCall.kwargs()
                .get(net.cumba.corej.core.exec.GroupedAggregate.DOMAIN_PARAMETER);
        String foreign = domain == null ? null
                : domain instanceof Expr.Lit lit && lit.value() instanceof String s
                        ? foreignTarget(s)
                        : ANY_OTHER;
        if (SCHEMA_CALLS.contains(fn))
        {
            schema(foreign == null ? PRIMARY : foreign, fn + "()");
        }
        if (FOREIGN_SCHEMA_CALLS.contains(fn))
        {
            schema(foreign == null ? ANY_OTHER : foreign, fn + "()");
        }
        if (METADATA_CALLS.containsKey(fn))
        {
            metadata(aCall, foreign == null ? PRIMARY : foreign);
        }
        if (FIND_VARS.equals(fn) && !aCall.args().isEmpty())
        {
            findVars(aCall.args().get(0));
        }
        if (foreign != null)
        {
            aCall.args().forEach(a -> foreignNames(a, foreign));
            aCall.kwargs().forEach((k, v) ->
            {
                if (net.cumba.corej.core.exec.GroupedAggregate.GROUP_PARAMETER.equals(k))
                {
                    groupKeys(v, foreign);
                }
                else if (!net.cumba.corej.core.exec.GroupedAggregate.DOMAIN_PARAMETER.equals(k))
                {
                    foreignNames(v, foreign);
                }
            });
        }
        else if (net.cumba.corej.core.exec.ReferencedRecordCount.NAME.equals(fn))
        {
            Expr filter = aCall.kwargs()
                    .get(net.cumba.corej.core.exec.ReferencedRecordCount.FILTER_PARAMETER);
            if (filter != null)
            {
                foreignNames(filter, ANY_OTHER);
            }
        }
        else if (net.cumba.corej.core.exec.ReferencedKeyUniqueness.NAME.equals(fn))
        {
            aCall.args().forEach(a -> foreignNames(a, ANY_OTHER));
            aCall.kwargs().values().forEach(a -> foreignNames(a, ANY_OTHER));
        }
        aCall.args().forEach(this::calls);
        aCall.kwargs().values().forEach(this::calls);
    }


    private void presence(Expr aArg)
    {
        switch (aArg)
        {
        case Expr.Ref r when r.kind() == OperandKind.OPERATION_REF ->
        {
            // a $-binding: its expression is walked as a binding (its reads are BINDING)
        }
        case Expr.Ref r when r.kind() != OperandKind.BUILTIN -> name(r.name(), Source.PRESENCE);
        case Expr.Lit lit when lit.value() instanceof String s -> name(s, Source.PRESENCE);
        default -> pattern(PRIMARY,
                new NamePattern(String.valueOf(aArg), null, null, Source.COMPUTED));
        }
    }


    /**
     * {@code find_vars(e)}: a literal entry is read as the gate parses it ({@link #name}: a name, a
     * pattern {@code *X} / {@code /re/}, a marker template, {@code --X}, a {@code ${…}} name, a
     * qualified {@code DS.VAR} on its dataset). A {@code $}-binding argument resolves through the
     * binding, as {@link #presence} leaves it to the binding's walk (RV-MFXP2 M1, CL-MFXP2):
     * <ul>
     * <li>a binding that is one string literal is that entry, parsed the same way;</li>
     * <li>a {@code concat} is its parts in order, each computed part any text: the dataset is the
     * part before the first {@code .} — its literal, else ANY other dataset when it is computed (so
     * {@code concat($ds, ".VAR")} reads {@code VAR} wherever it may be, never nothing) — and the
     * variable part is parsed as an entry when it is all literal, else matched literal fragment by
     * fragment ({@code concat("ADSL.PxxS", printf("%d", ASPER))} reads {@code ADSL} names
     * {@code PxxS<n>});</li>
     * <li>an argument with no literal part may name ANY column, of the evaluated dataset and of
     * every other one.</li>
     * </ul>
     */
    private void findVars(Expr aArg)
    {
        if (aArg instanceof Expr.Lit lit && lit.value() instanceof String s)
        {
            name(s, Source.PRESENCE);
            return;
        }
        Expr shape = aArg;
        if (aArg instanceof Expr.Ref r && r.kind() == OperandKind.OPERATION_REF)
        {
            Expr bound = bindings.get(r.name());
            if (bound == null)
            {
                bound = bindings
                        .get(r.name().startsWith("$") ? r.name().substring(1) : "$" + r.name());
            }
            shape = bound == null ? aArg : bound;
        }
        List<@Nullable String> parts = new ArrayList<>();
        literalParts(shape, parts);
        if (parts.stream().allMatch(x -> x == null))
        {
            pattern(PRIMARY, new NamePattern(String.valueOf(aArg), null, null, Source.COMPUTED));
            pattern(ANY_OTHER, new NamePattern(String.valueOf(aArg), null, null, Source.COMPUTED));
            return;
        }
        if (parts.size() == 1)
        {
            name(java.util.Objects.requireNonNull(parts.getFirst()), Source.PRESENCE);
            return;
        }
        // split the dataset part off at the first '.' of a literal part
        String target = PRIMARY;
        List<@Nullable String> variable = new ArrayList<>();
        boolean split = false;
        boolean computedDataset = false;
        for (String part : parts)
        {
            if (!split && part != null && part.indexOf('.') >= 0)
            {
                int dot = part.indexOf('.');
                String head = part.substring(0, dot);
                if (computedDataset)
                {
                    target = ANY_OTHER;
                }
                else if (!head.isEmpty())
                {
                    target = head.toUpperCase(Locale.ROOT);
                }
                else
                {
                    target = ANY_OTHER;
                }
                split = true;
                variable.clear();
                variable.add(part.substring(dot + 1));
                continue;
            }
            if (!split && part == null)
            {
                computedDataset = true;
            }
            variable.add(part);
        }
        if (!split)
        {
            target = PRIMARY;
            variable = parts;
        }
        if (variable.stream().allMatch(x -> x != null))
        {
            add(target, String.join("", variable.stream().map(String::valueOf).toList()),
                    Source.PRESENCE);
            return;
        }
        StringBuilder re = new StringBuilder();
        for (String part : variable)
        {
            if (part == null)
            {
                re.append(".*");
            }
            else if (!part.isEmpty())
            {
                Pattern marker = WildcardExpander.scopeVariableWildcardPattern(part);
                String m = marker == null ? Pattern.quote(part) : marker.pattern();
                // a marker pattern is anchored for a whole name; here it is one part of it
                m = m.startsWith("^") ? m.substring(1) : m;
                re.append(
                        m.endsWith("$") && !m.endsWith("\\$") ? m.substring(0, m.length() - 1) : m);
            }
        }
        Pattern regex = Pattern.compile(re.toString(), Pattern.CASE_INSENSITIVE);
        pattern(target, new NamePattern(String.valueOf(aArg), regex, null, Source.PRESENCE));
        pattern(target, new NamePattern(String.valueOf(aArg), regex, null, Source.COMPUTED));
    }


    /**
     * The text shape of a computed name: a string literal is itself, a {@code concat} its arguments
     * in order, anything else one computed part ({@code null}).
     */
    private static void literalParts(Expr aExpr, List<@Nullable String> aOut)
    {
        if (aExpr instanceof Expr.Lit lit && lit.value() instanceof String s)
        {
            aOut.add(s);
        }
        else if (aExpr instanceof Expr.Call c && "concat".equals(c.name()))
        {
            c.args().forEach(a -> literalParts(a, aOut));
        }
        else
        {
            aOut.add(null);
        }
    }

    // ---- the scope detector (CL-A L4, RV-MFXP2 L1) ---------------------------------------------


    /**
     * The names whose presence moves the rule's SCOPE VERDICT on the evaluated dataset through the
     * ADaM structure / subclass detector ({@link Source#SCOPE_DETECTOR}): the candidates are added
     * TOGETHER, as the padding harness adds them; when the verdict
     * ({@link ScopeMatcher#describeDataStructureMismatch} and
     * {@link ScopeMatcher#describeSubclassMismatch}) changes, the names whose removal alone
     * restores it are the reads, else every candidate is. A declared structure and subclass never
     * move; a rule without a {@code Data_Structures} / {@code Subclasses} scope, or a surface built
     * without its table, reads none.
     *
     * @param aCandidates
     *            the names to add (upper case)
     * @return the detector reads, sorted
     */
    public SortedSet<String> scopeDetectorReads(Collection<String> aCandidates)
    {
        SortedSet<String> out = new TreeSet<>();
        Rule r = rule;
        IDataTable t = table;
        if (r == null || t == null || aCandidates.isEmpty() || r.getScope() == null
                || (r.getScope().getDataStructures() == null
                        && r.getScope().getSubclasses() == null))
        {
            return out;
        }
        String declared = t instanceof OverlayDataTable o
                ? ScenarioDeclaredScopeProvider.effectiveDeclaredStructure(o)
                : null;
        List<String> declaredSub = t instanceof OverlayDataTable o
                ? ScenarioDeclaredScopeProvider.declaredSubclasses(o)
                : List.of();
        if (declared != null && !declaredSub.isEmpty())
        {
            return out;
        }
        List<String> base = new ArrayList<>();
        DatasetIdentity.datasetColumnNames(t).forEach(c -> base.add(c.toUpperCase(Locale.ROOT)));
        List<String> all = new ArrayList<>(base);
        aCandidates.forEach(c -> all.add(c.toUpperCase(Locale.ROOT)));
        String name = t.getMetaData().getName();
        boolean before = inScope(r, name, base, declared, declaredSub);
        if (before == inScope(r, name, all, declared, declaredSub))
        {
            return out;
        }
        for (String c : aCandidates)
        {
            List<String> without = new ArrayList<>(all);
            without.remove(c.toUpperCase(Locale.ROOT));
            if (inScope(r, name, without, declared, declaredSub) == before)
            {
                out.add(c.toUpperCase(Locale.ROOT));
            }
        }
        if (out.isEmpty())
        {
            aCandidates.forEach(c -> out.add(c.toUpperCase(Locale.ROOT)));
        }
        return out;
    }


    private static boolean inScope(Rule aRule, @Nullable String aName, List<String> aColumns,
            @Nullable String aDeclared, List<String> aDeclaredSub)
    {
        List<String> structures = aDeclared != null
                ? AdamDataStructureDetector.structureSet(aDeclared)
                : AdamDataStructureDetector.detectAll(aName, aColumns, null, false);
        List<String> subclasses = !aDeclaredSub.isEmpty() ? aDeclaredSub
                : AdamSubclassDetector.resolve(aName, structures, aColumns, List.of(), false);
        return ScopeMatcher.describeDataStructureMismatch(aRule, structures) == null
                && ScopeMatcher.describeSubclassMismatch(aRule, structures, subclasses) == null;
    }


    /**
     * The {@code group=} members of a foreign reader, on the grouped dataset: a plain member by its
     * name less any qualifier, a sided member ({@code {left: X, right: Y}}) by its right side.
     */
    private void groupKeys(Expr aExpr, String aTarget)
    {
        switch (aExpr)
        {
        case Expr.Lit lit when lit.kind() == Expr.LitKind.LIST -> ((List<?>) lit.value())
                .forEach(item -> groupKeys((Expr) item, aTarget));
        case Expr.Lit lit when lit.kind() == Expr.LitKind.SIDED -> groupKeys(
                ((Expr.SidedKey) lit.value()).right(), aTarget);
        default ->
        {
            for (String n : FoldCapability.referencedColumnNames(aExpr))
            {
                int dot = n.lastIndexOf('.');
                add(aTarget, dot > 0 ? n.substring(dot + 1) : n, Source.GROUP_KEY);
            }
        }
        }
    }


    /**
     * The target of a literal {@code domain=} (CEN-FIX): {@code "--"} is the evaluated dataset's
     * own family (its reads are the evaluated dataset's, {@link #PRIMARY}); another {@code --}
     * resolves as the engine resolves it ({@code SUPP--} on AE reads {@code SUPPAE}, on APMH
     * {@code SQAPMH}; FOLD-CENFIX L1); else the named dataset.
     */
    private String foreignTarget(String aLiteral)
    {
        String ds = aLiteral.toUpperCase(Locale.ROOT);
        if (OWN_FAMILY.equals(ds))
        {
            return PRIMARY;
        }
        return ds.contains("--") && !domainCode.isEmpty()
                ? net.cumba.corej.core.exec.CensusDatasetNames.resolve(ds, domainCode)
                : ds;
    }


    /**
     * The column references of one part of a foreign reader, as
     * {@link FoldCapability#referencedColumnNames} collects them, but never into a nested reader (a
     * call carrying its own {@code domain=}): that one reads ITS dataset and is attributed there by
     * its own visit (CEN-FIX, the {@code COREJ-SEND-7096} shape) — the route census keys its
     * foreign subjects by the same walk.
     *
     * @param aExpr
     *            the part
     * @param aOut
     *            the names, in encounter order
     */
    static void ownReads(Expr aExpr, Set<String> aOut)
    {
        switch (aExpr)
        {
        case Expr.Call c when c.kwargs()
                .containsKey(net.cumba.corej.core.exec.GroupedAggregate.DOMAIN_PARAMETER) ->
        {
            // a nested reader: its own dataset's columns
        }
        case Expr.Call c ->
        {
            c.args().forEach(a -> ownReads(a, aOut));
            c.kwargs().values().forEach(a -> ownReads(a, aOut));
        }
        case Expr.Not n -> ownReads(n.inner(), aOut);
        case Expr.And a -> a.parts().forEach(p -> ownReads(p, aOut));
        case Expr.Or o -> o.parts().forEach(p -> ownReads(p, aOut));
        case Expr.Binary b ->
        {
            ownReads(b.left(), aOut);
            ownReads(b.right(), aOut);
        }
        case Expr.Lit lit when lit.kind() == Expr.LitKind.LIST -> ((List<?>) lit.value())
                .forEach(item -> ownReads((Expr) item, aOut));
        default -> aOut.addAll(FoldCapability.referencedColumnNames(aExpr));
        }
    }


    private void foreignNames(Expr aExpr, String aTarget)
    {
        Set<String> own = new java.util.LinkedHashSet<>();
        ownReads(aExpr, own);
        for (String n : own)
        {
            if (n.indexOf('.') > 0)
            {
                name(n, Source.FOREIGN);
            }
            else
            {
                add(aTarget, n, Source.FOREIGN);
            }
        }
    }


    private void schema(String aTarget, String aAuthored)
    {
        pattern(aTarget, new NamePattern(aAuthored, null, null, Source.SCHEMA));
    }


    private void metadata(Expr.Call aCall, String aTarget)
    {
        Set<String> cores = METADATA_CALLS.get(aCall.name());
        Expr core = aCall.kwargs().get("core");
        if (core instanceof Expr.Lit lit && lit.kind() == Expr.LitKind.LIST)
        {
            Set<String> listed = new TreeSet<>();
            boolean literal = true;
            for (Object item : (List<?>) lit.value())
            {
                if (item instanceof Expr.Lit l && l.value() instanceof String s)
                {
                    listed.add(s);
                }
                else
                {
                    literal = false;
                }
            }
            cores = literal ? listed : null;
        }
        else if (core instanceof Expr.Lit lit && lit.value() instanceof String s)
        {
            cores = Set.of(s);
        }
        pattern(aTarget, new NamePattern(aCall.name() + "()", null, cores, Source.METADATA_LIST));
    }


    private void requirements(@Nullable VariableRequirement aReq)
    {
        if (aReq == null)
        {
            return;
        }
        all(aReq.getAll(), Source.REQ_ALL);
        all(aReq.getNone(), Source.REQ_NONE);
        if (aReq.getAnyGroups() != null)
        {
            aReq.getAnyGroups().forEach(g -> all(g, Source.REQ_ANY));
        }
        if (aReq.getAllOrNoneGroups() != null)
        {
            aReq.getAllOrNoneGroups().forEach(g -> all(g, Source.REQ_ALL_OR_NONE));
        }
    }


    private void matchDatasets(@Nullable List<MatchDataset> aMatch)
    {
        if (aMatch == null)
        {
            return;
        }
        for (MatchDataset m : aMatch)
        {
            String ds = m.getName() == null ? ANY_OTHER : m.getName().toUpperCase(Locale.ROOT);
            List<String> left = m.getKeys();
            List<String> right = m.getRightKeys();
            if (left != null)
            {
                left.forEach(k -> keyName(k, PRIMARY));
            }
            List<String> theirs = right != null ? right : left;
            if (theirs != null)
            {
                theirs.forEach(k -> keyName(k, ds));
            }
        }
    }


    private void keyName(@Nullable String aKey, String aTarget)
    {
        if (aKey != null && !aKey.isBlank())
        {
            add(aTarget, aKey, Source.MATCH_KEY);
        }
    }


    /** A name as written: dotted → its dataset, else the evaluated one. */
    private void name(String aName, Source aSource)
    {
        String raw = aName.trim();
        if (raw.isEmpty() || (raw.startsWith("$") && !raw.startsWith("${")))
        {
            return; // a binding reference: its expression is walked as a binding
        }
        ScopeVariableEntry e = ScopeVariableEntry.parse(raw);
        if (e.isQualified() && e.qualifier() != null)
        {
            add(e.qualifier().toUpperCase(Locale.ROOT), e.variable(), aSource);
        }
        else
        {
            add(PRIMARY, e.variable(), aSource);
        }
    }


    private void add(String aTarget, String aVariable, Source aSource)
    {
        String target = aTarget.toUpperCase(Locale.ROOT);
        String v = aVariable.trim();
        if (v.startsWith("--"))
        {
            String p = PRIMARY.equals(target) || selfNames.contains(target) ? prefix
                    : ANY_OTHER.equals(target) ? null
                            : DatasetIdentity.variableWildcardPrefix(null, target);
            if (p == null)
            {
                pattern(target,
                        new NamePattern(v, Pattern.compile(
                                "[A-Z0-9]{0,4}"
                                        + Pattern.quote(v.substring(2).toUpperCase(Locale.ROOT)),
                                Pattern.CASE_INSENSITIVE), null, Source.WILDCARD));
                return;
            }
            v = p + v.substring(2);
        }
        if (v.contains("${"))
        {
            pattern(target, new NamePattern(v, computed(v), null, Source.COMPUTED));
            return;
        }
        if (ScopeVariableEntry.isWholeEntryRegex(v))
        {
            pattern(target, new NamePattern(v,
                    Pattern.compile(v.substring(1, v.length() - 1), Pattern.CASE_INSENSITIVE), null,
                    Source.WILDCARD));
            return;
        }
        Pattern wildcard = WildcardExpander.scopeVariableWildcardPattern(v);
        if (wildcard == null && v.indexOf('*') >= 0)
        {
            wildcard = Pattern.compile(
                    Pattern.quote(v).replace("*", "\\E.*\\Q").replace("\\Q\\E", ""),
                    Pattern.CASE_INSENSITIVE);
        }
        if (wildcard != null)
        {
            // the source the name came from is kept beside the pattern's own: plan B reads both
            pattern(target, new NamePattern(v, wildcard, null, Source.WILDCARD));
            pattern(target, new NamePattern(v, wildcard, null, aSource));
            return;
        }
        names.computeIfAbsent(target, k -> new TreeMap<>())
                .computeIfAbsent(v.toUpperCase(Locale.ROOT), k -> EnumSet.noneOf(Source.class))
                .add(aSource);
    }


    private static Pattern computed(String aName)
    {
        StringBuilder re = new StringBuilder();
        java.util.regex.Matcher m = COMPUTED_PART.matcher(aName);
        int at = 0;
        while (m.find())
        {
            re.append(Pattern.quote(aName.substring(at, m.start()))).append(".*");
            at = m.end();
        }
        re.append(Pattern.quote(aName.substring(at)));
        return Pattern.compile(re.toString(), Pattern.CASE_INSENSITIVE);
    }


    private void pattern(String aTarget, NamePattern aPattern)
    {
        List<NamePattern> list = patterns.computeIfAbsent(aTarget.toUpperCase(Locale.ROOT),
                k -> new ArrayList<>());
        if (!list.contains(aPattern))
        {
            list.add(aPattern);
        }
    }
}
