package net.cumba.corej.core.census;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredDomain;
import net.cumba.cdisc.metadata.store.StoredField;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import net.cumba.cdisc.metadata.store.standards.AdamDataStructureDetector;
import net.cumba.cdisc.metadata.store.standards.SdtmObservationClasses;
import net.cumba.cdisc.metadata.store.standards.WildcardPattern;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.census.ReachClassifier.Library;
import net.cumba.corej.core.census.RuleReadSurface.Source;
import net.cumba.corej.core.exec.AdamStructureContext;
import net.cumba.corej.core.exec.DatasetIdentity;
import net.cumba.corej.core.exec.EvaluationContext;
import net.cumba.corej.core.exec.MetadataProvider;
import net.cumba.corej.core.exec.RuleSpecialiser;
import net.cumba.corej.core.exec.ScopeVariableEntry;
import net.cumba.corej.core.expr.ExpressionPrinter;
import net.cumba.corej.core.expr.OperandKind;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.expr.eval.BroadcastFold;
import net.cumba.corej.core.expr.eval.BroadcastFold.Verdict;
import net.cumba.corej.core.expr.eval.FoldCapability;
import net.cumba.corej.core.gen.WildcardExpander;
import net.cumba.corej.core.gen.WildcardExpander.ExpansionResult;
import net.cumba.corej.core.metadata.store.StoreCtProvider;
import net.cumba.corej.core.metadata.store.StoreLibraryProvider;
import net.cumba.corej.core.metadata.store.StoreMetadataProviderFactory;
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
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import net.cumba.corej.ruletest.cdt.ruletest.LibraryRef;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioDeclaredScopeProvider;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioLibraryResolver;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRuleSelector;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.report.Severity;
import net.cumba.datatable.testkit.MockTable;
import net.cumba.datatable.view.OverlayDataTable;
import org.jspecify.annotations.Nullable;

/**
 * The route census of {@code PLAN-corej-route-coverage} (section 1, invariants I1–I9; section 3
 * (a)): every <em>route</em> a rule offers — a presence decision the engine makes over a set of
 * columns, before (the gate) or while (the Check) it evaluates the rule on a dataset — with its two
 * states PRESENT and ABSENT, whether real data can have each state (its <b>demand</b>), and whether
 * an executing scenario realises it on a shape real data can have and with the state live (its
 * <b>coverage</b>).
 *
 * <p>
 * <b>Subjects</b> (I1, I2) come from the compiled package rule the harness runs
 * ({@link ScenarioRuleSelector#resolveIn}), never from text, identified by their AUTHORED spelling
 * ({@code --SCAT}, {@code TRTxxA}, {@code DM.ARMCD}, {@code STUDYID+DM.STUDYID}): the Check's and
 * the bindings' reads ({@link FoldCapability#readColumnNames}), the presence-predicate arguments in
 * both spellings (the census's own walk, RC-C3), the wildcard names
 * ({@link WildcardExpander#collectWildcardNames(Rule)}), the multi-member {@code Any} members and
 * the {@code All_Or_None} groups of the gate — minus the gate's guaranteed names after {@code --}
 * resolution at each dataset ({@link FoldCapability#guaranteedPresent}), every member of an
 * {@code All_Or_None} group with a guaranteed member, the {@code None} entries and the
 * {@code Match_Datasets} keys and flags. Kinds {@link Kind}.
 * </p>
 *
 * <p>
 * <b>Demand</b> (I6) per (dataset, package) the rule reaches ({@link MessageTokenCensus#universe},
 * {@link MergeEquivalenceArm#inScope}): ABSENT is legitimate when no member is Required / Expected
 * (ADaM Required, CDASHIG HR); PRESENT when every member is defined, or — SDTMIG / SENDIG only, on
 * a general-observation dataset — an Identifier or Timing variable of the model or a qualifier of
 * the dataset's own class ({@link Library#modelVariables}), minus the pinned exception list
 * ({@code route-model-exceptions.tsv}); always in ADaM. A dataset the store does not list is
 * {@code ?} (both states demanded, {@link Demand#DEMANDED_UNKNOWN_STORE}).
 * </p>
 *
 * <p>
 * <b>Coverage</b> (I4, I5, I6): only an executing scenario ({@code violation}, {@code noViolation},
 * {@code executionError}) covers, under the package the harness's own selector picks
 * ({@link ScenarioRuleSelector#packageKey}), on a legitimate (dataset, package) of its own, with
 * the state live: the Check roots the scenario's {@code #runLevel} evaluates, folded with the
 * subject as the scenario has it and flipped ({@link PresenceFold}), are not all the same definite
 * value. A {@code skipped} scenario never covers (it proves the gate).
 * </p>
 */
public final class RouteCoverageCensus
{

    /**
     * The {@code domain=} literal naming the evaluated dataset's own family
     * ({@code GroupedAggregate.isOwnFamily}): its reader's columns are the evaluated dataset's.
     */
    static final String OWN_FAMILY = RuleReadSurface.OWN_FAMILY;

    /**
     * The classes whose domains an associated-persons domain parallels (SDTMIG-AP 1.0 p6 l17-18:
     * the general observation classes; DM beside them).
     */
    static final Set<String> AP_PARALLEL_CLASSES = Set.of("INTERVENTIONS", "EVENTS", "FINDINGS",
            "FINDINGS ABOUT");

    /**
     * The variables applicable to study subjects only, absent from an associated-persons domain
     * whatever the parent's core: USUBJID and SPDEVID (SDTMIG-AP 1.0 p6 l17-20) and the §2.1.2 set
     * (p7 l26-32).
     */
    static final Set<String> SUBJECT_ONLY = Set.of("USUBJID", "SPDEVID", "RFSTDTC", "RFENDTC",
            "RFXSTDTC", "RFXENDTC", "RFICDTC", "RFPENDTC", "ARMCD", "ARM", "ACTARMCD", "ACTARM");

    /**
     * The study-based timing variables an AP domain need not carry whatever the parent's core
     * (XL-CENFIX M-1), {@code --} resolved with the AP domain's prefix. SDTMIG-AP 1.0 p4 l26-28:
     * "Domains which describe the progress of a subject through a study, such as SE, SV, and DS,
     * are not relevant for associated persons because such persons are not in the study, do not
     * have their own visits, do not participate in epochs, and are not dispositioned"; §2.1.3 p7
     * l34-37: "Study-based timing variables such as study day variables or visit variables can be
     * used to place an AP record in the context of the study for the study subject to whom the AP
     * is related. Since study-based timing variables are really references to timing of a study
     * subject, their use is not appropriate if the AP is associated only with the study or with a
     * device which is not a study subject."
     */
    static final List<String> AP_TIMING_NOT_MANDATORY = List.of("VISITNUM", "VISIT", "VISITDY",
            "--DY", "--STDY", "--ENDY", "--BLFL");

    /** Whether a resolved member is one of {@link #AP_TIMING_NOT_MANDATORY} at the prefix. */
    static boolean apTimingNotMandatory(String aMember, String aPrefix)
    {
        String m = aMember.toUpperCase(Locale.ROOT);
        return AP_TIMING_NOT_MANDATORY.stream().anyMatch(
                t -> t.equals(m) || PresenceFold.resolved(t, aPrefix).equalsIgnoreCase(m));
    }


    /** Whether a dataset is an associated-persons domain ({@code APxx}). */
    static boolean isAssociatedPersons(String aDataset)
    {
        return aDataset.length() == 4 && aDataset.startsWith("AP");
    }

    /** The kind of a route subject (I1). */
    public enum Kind
    {
        /** One plain column the Check reads or names in a presence predicate. */
        COL,
        /** One member of a multi-member {@code Requirements.Variables.Any} group. */
        ANY,
        /** One {@code All_Or_None} group with no gate-guaranteed member. */
        AON,
        /** One foreign column read as {@code DS.X}. */
        DOT,
        /** One wildcard name, per expansion. */
        PAT,
        /** One computed name (triaged by hand). */
        CMP
    }


    /** The two states of a subject (I3). */
    public enum State
    {
        PRESENT, ABSENT
    }


    /** The demand class of a route (section 3 (a) 2). */
    public enum Demand
    {

        /** Legitimate on at least one (dataset, package) the rule reaches. */
        DEMANDED,
        /** Legitimate on none known, but the rule reaches a dataset the store does not list. */
        DEMANDED_UNKNOWN_STORE,
        /**
         * Legitimate on no reached (dataset, package), but the state DEFINITELY FIRES the rule on
         * one of them (RC-Q1 (a+), owner 2026-11-28): with the subject in that state and every
         * other column in a legitimate state, the dataset-level fold is a definite violation on
         * every evaluated root ({@link RouteCoverageCensus#fires}). The rule exists because
         * sponsors submit that shape, so it is demanded regardless of I6 and covered on that shape.
         */
        DEMANDED_TARGET,
        /** ABSENT: a member is Required / Expected / HR on every reached (dataset, package). */
        NOT_LEGIT_REQUIRED,
        /** PRESENT: legitimate on no reached (dataset, package). */
        NOT_LEGIT_UNDEFINED,
        /** PAT ABSENT: no full expansion tuple forms without the name's own matches (I3). */
        EXPANSION_GATE,
        /** ANY ABSENT: the gate is unsatisfiable without the member wherever it is legitimate. */
        GATE_UNSATISFIABLE;

        /** The roster token. */
        public String token()
        {
            return name().replace('_', '-');
        }


        /** Whether the state is demanded. */
        public boolean demanded()
        {
            return this == DEMANDED || this == DEMANDED_UNKNOWN_STORE || this == DEMANDED_TARGET;
        }
    }


    /** The coverage class of a route (section 3 (a) 5). */
    public enum Coverage
    {

        COVERED, UNCOVERED, MASKED_ONLY, ILLEGIT_ONLY, HAND;

        /** The roster token. */
        public String token()
        {
            return name().replace('_', '-');
        }
    }


    /**
     * The class of a name the read surface reports that is no route subject (section 3 (a) 1; the
     * plan-A bond, guard assertion (8)). The first seven are the plan's; the rest name the read
     * surface's other provenance (an output column, a grouping key, a foreign reader's read, the
     * SUPP pivot, a schema walk), which decide no presence of the evaluated dataset's columns.
     */
    public enum NonRoute
    {

        GUARANTEED,
        AON_GUARANTEED,
        NONE_ENTRY,
        JOIN_KEY,
        MESSAGE_ONLY,
        METADATA_LIST,
        AON_MEMBER,
        OUTPUT,
        GROUPING,
        FOREIGN,
        SUPP_MERGE,
        SCHEMA,
        PRECONDITION;

        /** The token. */
        public String token()
        {
            return name().replace('_', '-');
        }
    }


    /** Why a name is a subject. */
    public enum Reason
    {
        READ,
        PRESENCE,
        ANY_READ,
        ANY_UNREAD,
        AON_READ,
        AON_UNREAD,
        WILDCARD,
        COMPUTED,
        /** A column of a foreign reader ({@code domain="DS"}): DS's column (CEN-FIX). */
        FOREIGN_READ
    }


    /**
     * The legitimacy of one state on one (dataset, package); {@code TARGET} is a REQUIRED ABSENT or
     * an UNDEFINED PRESENT state that definitely fires the rule there (RC-Q1 (a+)).
     */
    enum Legit
    {
        LEGIT, REQUIRED, UNDEFINED, UNKNOWN, GATE_N, TARGET
    }


    /**
     * One route subject of one rule (the union over its packages).
     *
     * @param rule
     *            the rule id
     * @param kind
     *            the kind
     * @param subject
     *            the authored spelling ({@code AON}: members {@code +}-joined in authored order)
     * @param members
     *            the authored members (type tags dropped)
     * @param reasons
     *            why it is a subject
     * @param groups
     *            {@code ANY}: the authored {@code Any} groups it belongs to; empty otherwise
     * @param foreign
     *            the dataset a foreign reader names ({@code domain="DS"}, its literal; a {@code --}
     *            in it, {@code SUPP--}, resolves at each dataset) when the subject is that reader's
     *            column, or {@code null} for a column of the evaluated dataset: the column is the
     *            NAMED dataset's wherever the rule is evaluated — on DS itself a column of the
     *            evaluated dataset (RV-RC1 L4), elsewhere {@code DS.X} in the run's DS block,
     *            judged on DS for legitimacy (CEN-FIX; {@link #membersAt})
     */
    public record Subject(String rule, Kind kind, String subject, List<String> members,
            Set<Reason> reasons, List<List<String>> groups, @Nullable String foreign)
    {

        /** Copies the collections. */
        public Subject
        {
            members = List.copyOf(members);
            reasons = Set.copyOf(reasons);
            groups = groups.stream().map(List::copyOf).toList();
        }


        /**
         * A subject with a state on every dataset the rule reaches.
         *
         * @param rule
         *            the rule id
         * @param kind
         *            the kind
         * @param subject
         *            the authored spelling
         * @param members
         *            the authored members
         * @param reasons
         *            why it is a subject
         * @param groups
         *            {@code ANY}: its groups
         */
        public Subject(String rule, Kind kind, String subject, List<String> members,
                Set<Reason> reasons, List<List<String>> groups)
        {
            this(rule, kind, subject, members, reasons, groups, null);
        }


        /** Whether the Check never reads or names the subject (an unread gate member / group). */
        public boolean unread()
        {
            return reasons.contains(Reason.ANY_UNREAD) || reasons.contains(Reason.AON_UNREAD);
        }


        /** The subject key {@code kind|subject}. */
        String key()
        {
            return kind + "|" + subject;
        }
    }


    /**
     * One roster row (section 3 (b) 1).
     *
     * @param rule
     *            the rule
     * @param kind
     *            the kind
     * @param subject
     *            the authored subject
     * @param state
     *            the state
     * @param members
     *            the authored members, {@code ,}-joined
     * @param demand
     *            the demand class
     * @param coverage
     *            the coverage class
     */
    public record Route(String rule, Kind kind, String subject, State state, String members,
            Demand demand, Coverage coverage)
    {

        /** The canonical identity {@code rule|kind|subject|state}. */
        public String key()
        {
            return String.join("|", rule, kind.name(), subject, state.name());
        }


        /** The roster line. */
        public String tsv()
        {
            return String.join("\t", rule, kind.name(), subject, state.name(), members,
                    demand.token(), coverage.token());
        }
    }


    /**
     * One executing scenario realising a state (the triage TSV, never the roster: it churns).
     *
     * @param rule
     *            the rule
     * @param kind
     *            the kind
     * @param subject
     *            the subject
     * @param state
     *            the state
     * @param file
     *            the scenario, relative to the suites root
     * @param pkg
     *            the package the harness ran it under
     * @param dataset
     *            the primary dataset's domain code
     * @param legit
     *            the state's legitimacy on the scenario's own (dataset, package)
     * @param live
     *            whether the state is live there (I5)
     * @param verdict
     *            the scenario's declared verdict
     * @param shape
     *            whether every OTHER route subject of the rule has a legitimate state in the
     *            scenario (RC-Q1 (a), I6 "only such a shape covers": a file lacking a Required /
     *            Expected route column, or carrying an undefined one, covers no route; FOLD-CENFIX
     *            M2, the writer's state check)
     */
    public record Cover(String rule, Kind kind, String subject, State state, String file,
            String pkg, String dataset, Legit legit, boolean live, String verdict, boolean shape)
    {

        /** A cover on a legitimate shape. */
        public Cover(String rule, Kind kind, String subject, State state, String file, String pkg,
                String dataset, Legit legit, boolean live, String verdict)
        {
            this(rule, kind, subject, state, file, pkg, dataset, legit, live, verdict, true);
        }


        /** The triage line. */
        public String tsv()
        {
            return String.join("\t", rule, kind.name(), subject, state.name(), file, pkg, dataset,
                    legit.name(), live ? "live" : "masked", verdict)
                    + (shape ? "" : "\tother-illegit");
        }


        /** Whether this cover counts (I5, I6). */
        boolean counts()
        {
            return live && shape && (legit == Legit.LEGIT || legit == Legit.UNKNOWN);
        }


        /**
         * Whether this cover counts for a route of the given demand class: as {@link #counts()},
         * and — a {@code DEMANDED-TARGET} route only — also on the firing shape the demand saw
         * ({@code TARGET}, RC-Q1 (a+)).
         *
         * @param aDemand
         *            the route's demand class
         * @return whether it counts
         */
        public boolean countsFor(Demand aDemand)
        {
            return counts() || (live && shape && legit == Legit.TARGET
                    && aDemand == Demand.DEMANDED_TARGET);
        }
    }


    /**
     * One row of the model exception list (section 3 (b) 6).
     *
     * @param product
     *            the package stem ({@code sendig-3-1-1})
     * @param scope
     *            a dataset code, a normalised class, or {@code *}
     * @param variable
     *            the variable ({@code --} for a prefixed one)
     * @param source
     *            the IG citation
     */
    public record ModelExclusion(String product, String scope, String variable, String source)
    {
    }


    /**
     * One row of the structure supplement ({@code route-structure-supplement.tsv}, ADaM supplement
     * ruling (a), owner 2026-11-28): a Required / Expected core the IG TEXT gives a dataset or an
     * ADaM structure our store serves no list for. NOT CDISC Library content — the store remains
     * the only source of that; a row is read only where the store lists nothing.
     *
     * @param product
     *            the package stem ({@code adamig-1-3}, {@code sdtmig-3-4})
     * @param scope
     *            an ADaM structure token, a dataset code, or {@code AP--} (every associated-persons
     *            dataset without rows of its own)
     * @param variable
     *            the variable ({@code --} for a prefixed one; {@code *} on a {@code NONE} row)
     * @param core
     *            {@code Req}, {@code Exp}, {@code NONE} (no Required variable) or {@code DEFERRED}
     *            (a candidate, never applied)
     * @param source
     *            the IG citation (document, page, line; the quote is in the internal evidence)
     */
    public record Supplement(String product, String scope, String variable, String core,
            String source)
    {
    }


    /** The store view the census decides legitimacy with (injected: a control passes its own). */
    public interface Store
    {

        /**
         * The library of an SDTM / SEND / CDASH package.
         *
         * @param aPackageName
         *            {@code "SDTMIG 3.4"}
         * @return the library
         */
        Library library(String aPackageName);


        /**
         * The ADaM Required variables of a structure.
         *
         * @param aPackageName
         *            {@code "ADAMIG 1.3"}
         * @param aStructure
         *            the structure token
         * @return the names, or {@code null} when the store serves none
         */
        @Nullable
        List<String> adamRequired(String aPackageName, String aStructure);


        /**
         * The store's data type of a variable of a dataset at a package ({@code simpleDatatype}:
         * {@code Char} / {@code Num}), for the route writer's typed cells (WR-FIX (f)); none by
         * default (a control's stub store, a package or dataset the store does not serve).
         *
         * @param aPackageName
         *            {@code "SDTMIG 3.4"}
         * @param aDataset
         *            the dataset
         * @param aVariable
         *            the variable
         * @return the type, or {@code null} when the store serves none
         */
        default @Nullable String dataType(String aPackageName, String aDataset, String aVariable)
        {
            return null;
        }


        /**
         * The codelists of a variable at a package with their terms in the given CT packages, for
         * the route writer's {@code --set} (WR-FIX2 (v)); none by default.
         *
         * @param aPackageName
         *            {@code "SDTMIG 3.4"}
         * @param aDataset
         *            the dataset
         * @param aVariable
         *            the variable
         * @param aCtPackages
         *            the CT package ids bound (may be empty: then only whether it is codelisted)
         * @return codelist c-code → its submission values, empty when the variable is not
         *         codelisted, or null when the store cannot say
         */
        default @Nullable Map<String, Set<String>> codelistTerms(String aPackageName,
                String aDataset, String aVariable, List<String> aCtPackages)
        {
            return null;
        }


        /**
         * The IG key variables of a dataset at a package, for a generated Define-XML's key sequence
         * (WR-FIX2 (h)); none by default.
         *
         * @param aPackageName
         *            {@code "SDTMIG 3.4"}
         * @param aDataset
         *            the dataset
         * @return the keys in order, empty when the store serves none
         */
        default List<String> keyVariables(String aPackageName, String aDataset)
        {
            return List.of();
        }


        /**
         * The CT package ids the store holds (WR-FIX3: the newest of a family is the last resort of
         * a file that binds no CT); none by default.
         *
         * @return the ids
         */
        default List<String> ctPackages()
        {
            return List.of();
        }


        /**
         * The terms of one instrument's codelist of a QRS class and role - the instrument named by
         * a record's {@code --CAT} value ({@code RSCAT = "APACHE II"} answers APCH1TC / APCH1TN) -
         * as {@code MetadataProvider.getCodelistsOfInstrument} serves them, submission value to
         * decode (RV-WRFIX4 M-5); none by default, and none for a category no CCCAT term names.
         *
         * @param aPackageName
         *            {@code "SDTMIG 3.3"}
         * @param aCtPackages
         *            the CT package ids bound
         * @param aQrsClass
         *            the QRS class
         * @param aRole
         *            {@code Test Code} or {@code Test Name}
         * @param aCategory
         *            the record's category value
         * @return submission value to decode
         */
        default Map<String, String> instrumentTerms(String aPackageName, List<String> aCtPackages,
                String aQrsClass, String aRole, String aCategory)
        {
            return Map.of();
        }


        /**
         * The metadata provider plan A's census ({@code ScenarioReqColumnCensus}) resolves for a
         * library reference - the oracle the route writer completes every block against (LF-WRFIX4
         * M-3); none by default (a planted store).
         *
         * @param aRef
         *            the scenario's library reference
         * @return the provider, empty when the store serves none
         */
        default Optional<MetadataProvider> provider(LibraryRef aRef)
        {
            return Optional.empty();
        }
    }


    /**
     * One scenario of the tree.
     *
     * @param family
     *            its family directory ({@code cdisc}, {@code corej}, …)
     * @param file
     *            its path relative to the suites root
     * @param scenario
     *            the parsed scenario
     */
    public record ScenarioIn(String family, String file, RuleTestScenario scenario)
    {
    }


    /**
     * The census inputs.
     *
     * @param packages
     *            family → package key → id → rule ({@link ScenarioRuleSelector#loadPackages})
     * @param scenarios
     *            the scenarios
     * @param store
     *            the store view
     * @param exceptions
     *            the model exception list
     * @param supplement
     *            the structure supplement ({@link Supplement})
     */
    public record Inputs(Map<String, Map<String, Map<String, Rule>>> packages,
            List<ScenarioIn> scenarios, Store store, List<ModelExclusion> exceptions,
            List<Supplement> supplement, List<CitedColumn> cited)
    {

        /**
         * The inputs without cited columns (a planted run).
         *
         * @param packages
         *            family → package key → id → rule
         * @param scenarios
         *            the scenarios
         * @param store
         *            the store view
         * @param exceptions
         *            the model exception list
         * @param supplement
         *            the structure supplement
         */
        public Inputs(Map<String, Map<String, Map<String, Rule>>> packages,
                List<ScenarioIn> scenarios, Store store, List<ModelExclusion> exceptions,
                List<Supplement> supplement)
        {
            this(packages, scenarios, store, exceptions, supplement, List.of());
        }


        /**
         * The inputs without a structure supplement.
         *
         * @param packages
         *            family → package key → id → rule
         * @param scenarios
         *            the scenarios
         * @param store
         *            the store view
         * @param exceptions
         *            the model exception list
         */
        public Inputs(Map<String, Map<String, Map<String, Rule>>> packages,
                List<ScenarioIn> scenarios, Store store, List<ModelExclusion> exceptions)
        {
            this(packages, scenarios, store, exceptions, List.of(), List.of());
        }
    }


    /**
     * The census result.
     *
     * @param roster
     *            every route, sorted by identity
     * @param covers
     *            every executing realisation of a state
     * @param stats
     *            counts for the status file
     * @param nonRoute
     *            {@code rule|NAME} → the non-route classes of a read-surface name that is no
     *            subject on some reached dataset
     * @param where
     *            route identity → the (package|dataset) pairs per legitimacy the demand saw (the
     *            route worksheet's candidates; triage only)
     * @param unreached
     *            the {@code rule@package} pairs whose rule reaches no dataset of the package's
     *            universe
     */
    public record Result(List<Route> roster, List<Cover> covers, SortedMap<String, Integer> stats,
            SortedMap<String, Set<String>> nonRoute, SortedMap<String, String> where,
            Set<String> unreached)
    {
    }

    /** The rows a fold context gets at least (a one-row table can decide a key leaf). */
    static final int MIN_ROWS = 2;

    /** The cores that make a variable mandatory in a conformant dataset (I6). */
    static final Set<String> MANDATORY_CORES = Set.of("REQ", "EXP", "HR");

    /** The model roles §2.5 admits beside the dataset's own variables (Identifier, Timing). */
    static final Set<String> GENERAL_ROLES = Set.of("IDENTIFIER", "TIMING");

    private static final ObjectMapper JSON = new ObjectMapper();

    private RouteCoverageCensus()
    {
    }

    // ---- subjects -----------------------------------------------------------------------------


    /**
     * The route subjects of one package rule (I1, I2), before the per-dataset removal of the
     * guaranteed names: keyed {@code kind|subject}.
     *
     * @param aId
     *            the rule id
     * @param aRule
     *            the package rule (unspecialised: the authored spelling)
     * @return the subjects
     */
    public static Map<String, Subject> subjects(String aId, Rule aRule)
    {
        Set<String> reads = new LinkedHashSet<>();
        Set<String> presence = new LinkedHashSet<>();
        Set<String> computed = new LinkedHashSet<>();
        List<Expr> walked = new ArrayList<>(PresenceFold.roots(aRule));
        List<CompiledBinding> bindings = aRule.getCompiledBindings();
        if (bindings != null)
        {
            bindings.forEach(b -> walked.add(b.expression()));
        }
        for (Expr e : walked)
        {
            FoldCapability.readColumnNames(e).forEach(n -> reads.add(n.trim()));
            presenceWalk(e, presence, computed);
        }
        Set<String> wildcards = wildcardNames(aRule);
        Set<String> schemaTokens = schemaTokens(aRule);
        Set<String> named = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        reads.forEach(n -> named.add(bare(n)));
        presence.forEach(n -> named.add(bare(n)));

        VariableRequirement vr = aRule.effectiveVariableRequirement();
        Set<String> gateOnly = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Set<String> joinKeys = joinKeys(aRule);
        Map<String, Subject> out = new LinkedHashMap<>();
        // Any members (multi-member groups) and All_Or_None groups route as gate subjects
        Map<String, List<List<String>>> anyMembers = new LinkedHashMap<>();
        if (vr != null && vr.getAnyGroups() != null)
        {
            for (List<String> g : vr.getAnyGroups())
            {
                if (g != null && g.size() > 1)
                {
                    List<String> group = g.stream().map(RouteCoverageCensus::bare).toList();
                    for (String m : group)
                    {
                        anyMembers
                                .computeIfAbsent(m.toUpperCase(Locale.ROOT), k -> new ArrayList<>())
                                .add(group);
                    }
                }
            }
        }
        for (Map.Entry<String, List<List<String>>> e : anyMembers.entrySet())
        {
            String m = e.getValue().getFirst().stream().filter(x -> x.equalsIgnoreCase(e.getKey()))
                    .findFirst().orElse(e.getKey());
            Reason r = named.contains(m) ? Reason.ANY_READ : Reason.ANY_UNREAD;
            out.put(Kind.ANY + "|" + m,
                    new Subject(aId, Kind.ANY, m, List.of(m), EnumSet.of(r), e.getValue()));
            gateOnly.add(m);
        }
        if (vr != null && vr.getAllOrNoneGroups() != null)
        {
            for (List<String> g : vr.getAllOrNoneGroups())
            {
                if (g == null || g.isEmpty())
                {
                    continue;
                }
                List<String> group = g.stream().map(RouteCoverageCensus::bare).toList();
                gateOnly.addAll(group);
                boolean read = group.stream().anyMatch(named::contains);
                if (!read && joinKeys
                        .containsAll(group.stream().map(x -> x.toUpperCase(Locale.ROOT)).toList()))
                {
                    continue; // a join's keys spelled as All_Or_None (P0): JOIN-KEY, no subject
                }
                String id = String.join("+", group);
                out.put(Kind.AON + "|" + id, new Subject(aId, Kind.AON, id, group,
                        EnumSet.of(read ? Reason.AON_READ : Reason.AON_UNREAD), List.of()));
            }
        }
        Set<String> none = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        if (vr != null && vr.getNone() != null)
        {
            vr.getNone().forEach(n -> none.add(bare(n)));
        }
        Map<String, EnumSet<Reason>> plain = new LinkedHashMap<>();
        reads.forEach(
                n -> plain.computeIfAbsent(n, k -> EnumSet.noneOf(Reason.class)).add(Reason.READ));
        presence.forEach(n -> plain.computeIfAbsent(n, k -> EnumSet.noneOf(Reason.class))
                .add(Reason.PRESENCE));
        for (Map.Entry<String, EnumSet<Reason>> e : plain.entrySet())
        {
            String n = bare(e.getKey());
            String upper = n.toUpperCase(Locale.ROOT);
            if (upper.endsWith("._MATCHED_") || gateOnly.contains(n) || none.contains(n)
                    || joinKeys.contains(upper) || schemaTokens.stream().anyMatch(n::contains))
            {
                continue;
            }
            if (wildcards.contains(n))
            {
                EnumSet<Reason> r = EnumSet.copyOf(e.getValue());
                r.add(Reason.WILDCARD);
                out.put(Kind.PAT + "|" + n,
                        new Subject(aId, Kind.PAT, n, List.of(n), r, List.of()));
            }
            else if (n.contains("${"))
            {
                out.put(Kind.CMP + "|" + n, new Subject(aId, Kind.CMP, n, List.of(n),
                        EnumSet.of(Reason.COMPUTED), List.of()));
            }
            else if (ScopeVariableEntry.parse(n).isQualified())
            {
                out.put(Kind.DOT + "|" + n,
                        new Subject(aId, Kind.DOT, n, List.of(n), e.getValue(), List.of()));
            }
            else
            {
                out.put(Kind.COL + "|" + n,
                        new Subject(aId, Kind.COL, n, List.of(n), e.getValue(), List.of()));
            }
        }
        // a wildcard name only a binding or a name slot carries (collectWildcardNames sees it)
        for (String w : wildcards)
        {
            if (!gateOnly.contains(w) && !out.containsKey(Kind.PAT + "|" + w))
            {
                out.put(Kind.PAT + "|" + w, new Subject(aId, Kind.PAT, w, List.of(w),
                        EnumSet.of(Reason.WILDCARD), List.of()));
            }
        }
        // a foreign reader's columns (RV-RC1 L4, CEN-FIX): domain="DS" reads DS's columns
        // wherever the rule is evaluated, so the subject is DS's column (membersAt), its gate
        // tests on the qualified spelling DS.X; domain="--" is the evaluated dataset's own family,
        // so its columns are plain columns of the evaluated dataset. A name the evaluated dataset
        // also routes keeps the one authored identity (COL|X) of the primary read (I2).
        Map<String, Set<String>> foreignReads = new LinkedHashMap<>();
        walked.forEach(e -> foreignReads(e, foreignReads));
        for (Map.Entry<String, Set<String>> f : foreignReads.entrySet())
        {
            boolean own = OWN_FAMILY.equals(f.getKey());
            for (String n : f.getValue())
            {
                String b = bare(n);
                String q = own ? b : f.getKey() + "." + b;
                if (b.indexOf('.') > 0 || gateOnly.contains(q) || none.contains(q)
                        || joinKeys.contains(q.toUpperCase(Locale.ROOT)) || wildcards.contains(b)
                        || b.contains("${") || out.containsKey(Kind.COL + "|" + b))
                {
                    continue;
                }
                out.put(Kind.COL + "|" + b,
                        new Subject(aId, Kind.COL, b, List.of(b),
                                EnumSet.of(own ? Reason.READ : Reason.FOREIGN_READ), List.of(),
                                own ? null : f.getKey()));
            }
        }
        for (String c : computed)
        {
            if (c.contains("varname") || schemaTokens.stream().anyMatch(c::contains))
            {
                continue; // the variable cursor's own name (a non-goal, RuleReadSurface SCHEMA)
            }
            out.putIfAbsent(Kind.CMP + "|" + c, new Subject(aId, Kind.CMP, c, List.of(c),
                    EnumSet.of(Reason.COMPUTED), List.of()));
        }
        return out;
    }


    /**
     * The rule's wildcard names ({@link WildcardExpander#collectWildcardNames(Rule)}) without the
     * {@code Match_Datasets} flags ({@code DM._matched_}: join state, I2).
     */
    static Set<String> wildcardNames(Rule aRule)
    {
        Set<String> out = new LinkedHashSet<>();
        for (String w : WildcardExpander.collectWildcardNames(aRule))
        {
            if (!w.toUpperCase(Locale.ROOT).endsWith("._MATCHED_"))
            {
                out.add(w);
            }
        }
        return out;
    }


    /**
     * The declared {@code Expansion} tokens that walk the dataset's variables ({@code over:
     * variables} / {@code shared_variables}): a name carrying one is the schema walk's own name,
     * present by construction — a non-goal like the variable cursor (section 4), never a subject.
     */
    static Set<String> schemaTokens(Rule aRule)
    {
        Set<String> out = new LinkedHashSet<>();
        if (aRule.getExpansion() != null)
        {
            for (ExpansionDirective d : aRule.getExpansion())
            {
                if (d.getToken() != null && d.getOver() != null
                        && d.getOver().name().endsWith("VARIABLES"))
                {
                    out.add(d.getToken());
                }
            }
        }
        return out;
    }


    /**
     * The census's own presence walk (RC-C3): the name argument of every {@code var_exists} and
     * column-status predicate, bare ({@code Expr.Ref}) <b>and</b> quoted ({@code Expr.Lit}); a
     * {@code $}-reference or a {@code ${…}} name is computed.
     */
    static void presenceWalk(Expr aExpr, Set<String> aNames, Set<String> aComputed)
    {
        switch (aExpr)
        {
        case Expr.Call c ->
        {
            boolean predicate = "var_exists".equals(c.name())
                    || BroadcastFold.BROADCAST_COLUMN_PREDICATES.contains(c.name());
            if (predicate && !c.args().isEmpty())
            {
                switch (c.args().getFirst())
                {
                case Expr.Ref r when r.kind() == OperandKind.OPERATION_REF -> aComputed
                        .add(r.name());
                case Expr.Ref r when r.kind() != OperandKind.BUILTIN ->
                {
                    if (r.name().contains("${"))
                    {
                        aComputed.add(r.name());
                    }
                    else
                    {
                        aNames.add(r.name());
                    }
                }
                case Expr.Lit lit when lit.value() instanceof String s ->
                {
                    if (s.contains("${"))
                    {
                        aComputed.add(s);
                    }
                    else
                    {
                        aNames.add(s);
                    }
                }
                // a computed name argument (concat(…), CDISC-CG0375): spelled as authored (I2),
                // never the AST record text, which an engine refactor of Expr would re-key
                default -> aComputed.add(ExpressionPrinter.print(c.args().getFirst()));
                }
            }
            c.args().forEach(a -> presenceWalk(a, aNames, aComputed));
            c.kwargs().values().forEach(a -> presenceWalk(a, aNames, aComputed));
        }
        case Expr.Not n -> presenceWalk(n.inner(), aNames, aComputed);
        case Expr.And a -> a.parts().forEach(p -> presenceWalk(p, aNames, aComputed));
        case Expr.Or o -> o.parts().forEach(p -> presenceWalk(p, aNames, aComputed));
        case Expr.Binary b ->
        {
            presenceWalk(b.left(), aNames, aComputed);
            presenceWalk(b.right(), aNames, aComputed);
        }
        case Expr.Lit lit when lit.value() instanceof List<?> items -> items.forEach(i ->
        {
            if (i instanceof Expr e)
            {
                presenceWalk(e, aNames, aComputed);
            }
        });
        default ->
        {
            // a reference or a scalar literal
        }
        }
    }


    /**
     * The columns of every foreign reader with a literal {@code domain=} ({@code count(…,
     * domain="DS", filter=…)}): its arguments and keyword arguments but {@code group=} /
     * {@code domain=}, as {@code RuleReadSurface} attributes them — keyed by the named dataset
     * ({@code "--"}: the evaluated dataset's own family). A reader nested in another reads ITS
     * dataset: its columns are its own key's, never the outer reader's (CEN-FIX, the
     * {@code COREJ-SEND-7096} shape).
     */
    static void foreignReads(Expr aExpr, Map<String, Set<String>> aOut)
    {
        switch (aExpr)
        {
        case Expr.Call c ->
        {
            Expr domain = c.kwargs()
                    .get(net.cumba.corej.core.exec.GroupedAggregate.DOMAIN_PARAMETER);
            if (domain instanceof Expr.Lit lit && lit.value() instanceof String ds)
            {
                Set<String> names = aOut.computeIfAbsent(ds.toUpperCase(Locale.ROOT),
                        k -> new LinkedHashSet<>());
                c.args().forEach(a -> RuleReadSurface.ownReads(a, names));
                c.kwargs().forEach((k, v) ->
                {
                    if (!net.cumba.corej.core.exec.GroupedAggregate.GROUP_PARAMETER.equals(k)
                            && !net.cumba.corej.core.exec.GroupedAggregate.DOMAIN_PARAMETER
                                    .equals(k))
                    {
                        RuleReadSurface.ownReads(v, names);
                    }
                });
            }
            c.args().forEach(a -> foreignReads(a, aOut));
            c.kwargs().values().forEach(a -> foreignReads(a, aOut));
        }
        case Expr.Not n -> foreignReads(n.inner(), aOut);
        case Expr.And a -> a.parts().forEach(p -> foreignReads(p, aOut));
        case Expr.Or o -> o.parts().forEach(p -> foreignReads(p, aOut));
        case Expr.Binary b ->
        {
            foreignReads(b.left(), aOut);
            foreignReads(b.right(), aOut);
        }
        default ->
        {
            // a reference or a literal
        }
        }
    }


    /**
     * A subject's members as the gate and the census judge them at one dataset (CEN-FIX): a column
     * of the evaluated dataset {@code --}-resolved with its prefix; a foreign reader's column the
     * named dataset's — plain on that dataset itself (its own column), {@code DS.X} elsewhere (the
     * run's DS block: state, legitimacy on DS and gate as for a qualified name).
     *
     * @param aSub
     *            the subject
     * @param aDataset
     *            the evaluated dataset (its domain code)
     * @param aPrefix
     *            its {@code --} prefix
     * @return the members at the dataset
     */
    static List<String> membersAt(Subject aSub, String aDataset, String aPrefix)
    {
        String target = foreignAt(aSub, aDataset);
        if (target == null || target.equalsIgnoreCase(aDataset))
        {
            return resolve(aSub.members(), aPrefix);
        }
        return aSub.members().stream().map(m -> target + "." + m).toList();
    }


    /**
     * The dataset a foreign subject's reader names at one evaluated dataset, resolved as the engine
     * resolves it ({@code SUPP--} on AE is {@code SUPPAE}, on APMH {@code SQAPMH}; FOLD-CENFIX L1),
     * or {@code null} for a column of the evaluated dataset.
     */
    static @Nullable String foreignAt(Subject aSub, String aDataset)
    {
        String f = aSub.foreign();
        return f == null ? null
                : f.contains("--")
                        ? net.cumba.corej.core.exec.CensusDatasetNames.resolve(f, aDataset)
                        : f;
    }


    /**
     * Whether the gate guarantees a subject at a dataset (I2): a member as resolved there; for a
     * foreign subject on its own dataset also the gate's qualified entry {@code DS.X} (on DS a
     * qualified entry naming the evaluated dataset is its own column, CEN-FIX: the
     * {@code CDISC-SEND-0401} {@code SJ.SJSTDTC} shape).
     */
    static boolean guaranteedAt(Subject aSub, List<String> aResolved, Set<String> aGuaranteed,
            String aDataset)
    {
        if (aResolved.stream().anyMatch(aGuaranteed::contains))
        {
            return true;
        }
        String target = foreignAt(aSub, aDataset);
        return target != null && target.equalsIgnoreCase(aDataset) && aSub.members().stream()
                .anyMatch(m -> aGuaranteed.contains((target + "." + m).toUpperCase(Locale.ROOT)));
    }


    /** A gate entry or a read as the gate parses it: the type tag dropped, trimmed. */
    static String bare(String aName)
    {
        ScopeVariableEntry e = ScopeVariableEntry.parse(aName.trim());
        return e.isQualified() && e.qualifier() != null ? e.qualifier() + "." + e.variable()
                : e.variable();
    }


    /**
     * The {@code Match_Datasets} keys, upper case: the left keys bare, the right keys qualified by
     * the joined dataset (both read as join keys, never as column presence, I2).
     */
    static Set<String> joinKeys(Rule aRule)
    {
        Set<String> out = new TreeSet<>();
        List<MatchDataset> match = aRule.getMatchDatasets();
        if (match == null)
        {
            return out;
        }
        for (MatchDataset m : match)
        {
            List<String> left = m.getKeys();
            List<String> right = m.getRightKeys() != null ? m.getRightKeys() : left;
            if (left != null)
            {
                left.forEach(k -> out.add(bare(k).toUpperCase(Locale.ROOT)));
            }
            if (right != null && m.getName() != null)
            {
                right.forEach(k -> out.add((m.getName() + "." + bare(k)).toUpperCase(Locale.ROOT)));
            }
        }
        return out;
    }

    // ---- wildcard seeding (I3) ----------------------------------------------------------------


    /**
     * Whether a {@code PAT} subject has an ABSENT state at all (I3): a full expansion tuple can be
     * built without its own matches — another wildcard name whose capture-group set equals the
     * union seeds one (Step 3), or the other names' groups cover the union (the Step 5 cross-join,
     * which runs only when no union-covering name matched). A name-position bare {@code *} never
     * seeds. Else the name's absence is the expander's no-match, a skip.
     *
     * @param aName
     *            the wildcard name
     * @param aAll
     *            every wildcard name of the rule
     * @return whether an ABSENT state can occur
     */
    public static boolean patternCanBeAbsent(String aName, Collection<String> aAll)
    {
        Set<String> union = new LinkedHashSet<>();
        Map<String, Set<String>> groups = new LinkedHashMap<>();
        for (String w : aAll)
        {
            Set<String> g = new LinkedHashSet<>(WildcardPattern.parse(w).groupNames());
            groups.put(w, g);
            union.addAll(g);
        }
        Set<String> others = new LinkedHashSet<>();
        for (Map.Entry<String, Set<String>> e : groups.entrySet())
        {
            if (e.getKey().equals(aName) || "*".equals(e.getKey()))
            {
                continue;
            }
            if (e.getValue().equals(union))
            {
                return true;
            }
            others.addAll(e.getValue());
        }
        return !union.isEmpty() && others.containsAll(union);
    }

    // ---- legitimacy (I6) ----------------------------------------------------------------------


    /**
     * {@code "sdtmig-3-4"} → {@code "SDTMIG 3.4"} (the library key), {@code "sendig-dart-1-1"} →
     * {@code "SENDIG-DART 1.1"}.
     *
     * @param aKey
     *            the package key
     * @return the package name
     */
    public static String packageName(String aKey)
    {
        Matcher m = Pattern.compile("^(.*?)-(\\d.*)$").matcher(aKey);
        if (!m.matches())
        {
            return aKey.toUpperCase(Locale.ROOT);
        }
        return m.group(1).toUpperCase(Locale.ROOT) + " " + m.group(2).replace('-', '.');
    }


    static boolean isAdam(String aPackageName)
    {
        return aPackageName.toUpperCase(Locale.ROOT).startsWith("ADAM");
    }


    /** Whether the §2.5 / SENDIG model rule applies to a package (SDTMIG and SENDIG only). */
    static boolean modelRule(String aPackageName)
    {
        String p = aPackageName.toUpperCase(Locale.ROOT);
        return p.startsWith("SDTMIG ") || p.startsWith("SENDIG");
    }

    /** A per-run cache of the store reads (keys {@code package|dataset}). */
    static final class Legitimacy
    {

        private final Store store;

        private final Map<String, List<ModelExclusion>> exceptions = new TreeMap<>();

        private final Map<String, Map<String, String>> additions = new TreeMap<>();

        private final Map<String, Map<String, String>> cores = new TreeMap<>();

        private final Map<String, Optional<Set<String>>> adam = new TreeMap<>();

        /** {@code PACKAGE|DATASET} → variable → core: the supplement's applied SDTM / SEND rows. */
        private final Map<String, Map<String, String>> suppDatasets = new TreeMap<>();

        /** {@code PACKAGE|STRUCTURE} → the supplement's Required names (empty: a NONE row). */
        private final Map<String, Set<String>> suppStructures = new TreeMap<>();

        /**
         * The {@code package|dataset} keys whose cores came from the supplement (a partial list).
         */
        private final Set<String> partial = new TreeSet<>();

        Legitimacy(Store aStore, List<ModelExclusion> aExceptions)
        {
            this(aStore, aExceptions, List.of());
        }


        Legitimacy(Store aStore, List<ModelExclusion> aExceptions, List<Supplement> aSupplement)
        {
            store = aStore;
            for (ModelExclusion e : aExceptions)
            {
                exceptions.computeIfAbsent(e.product().toLowerCase(Locale.ROOT),
                        k -> new ArrayList<>()).add(e);
            }
            for (Supplement r : aSupplement)
            {
                String key = packageName(r.product()) + "|" + r.scope().toUpperCase(Locale.ROOT);
                String core = r.core().toUpperCase(Locale.ROOT);
                if ("DEFERRED".equals(core))
                {
                    continue; // a candidate: the dataset / structure stays store-unknown
                }
                if (isAdam(packageName(r.product())))
                {
                    Set<String> req = suppStructures.computeIfAbsent(key, k -> new TreeSet<>());
                    if ("REQ".equals(core))
                    {
                        req.add(r.variable());
                    }
                }
                else
                {
                    suppDatasets.computeIfAbsent(key, k -> new TreeMap<>())
                            .put(r.variable().toUpperCase(Locale.ROOT), core);
                }
            }
        }


        /**
         * Whether the cores of a dataset came from the structure supplement, which lists only the
         * mandatory variables: a name it does not list is unknown there, never undefined.
         */
        boolean partial(String aPkg, String aDataset)
        {
            cores(aPkg, aDataset);
            return partial.contains(aPkg + "|" + aDataset);
        }


        Store store()
        {
            return store;
        }


        /**
         * ABSENT on an associated-persons domain (LF-CENFIX H-1; SDTMIG-AP 1.0 p6 l17-20: the
         * parent's structure without the subject-only variables): REQUIRED when the AP rows make a
         * member mandatory, or the PARENT domain does and it is no subject-only variable; UNKNOWN
         * when the parent's cores are unknown; else LEGIT. The partial AP-- rows alone never make
         * an unlisted name legitimately absent.
         */
        private Legit apAbsent(String aPkg, String aDataset, Map<String, String> aAp,
                List<String> aMembers, boolean aPattern)
        {
            Map<String, String> parent = cores(aPkg, aDataset.substring(2));
            boolean unknown = false;
            String prefix = prefixOf(aDataset);
            for (String m : aMembers)
            {
                if (SUBJECT_ONLY.contains(m.toUpperCase(Locale.ROOT))
                        || apTimingNotMandatory(m, prefix))
                {
                    if (MANDATORY_CORES.contains(aAp.getOrDefault(m, "")))
                    {
                        return Legit.REQUIRED;
                    }
                    continue;
                }
                for (Map<String, String> c : parent == null ? List.of(aAp) : List.of(aAp, parent))
                {
                    boolean mandatory = aPattern
                            ? c.keySet().stream().anyMatch(v -> matches(m, v))
                                    && c.keySet().stream().filter(v -> matches(m, v))
                                            .allMatch(v -> MANDATORY_CORES.contains(c.get(v)))
                            : MANDATORY_CORES.contains(c.getOrDefault(m, ""));
                    if (mandatory)
                    {
                        return Legit.REQUIRED;
                    }
                }
                if (parent == null && !aAp.containsKey(m))
                {
                    unknown = true;
                }
            }
            return unknown ? Legit.UNKNOWN : Legit.LEGIT;
        }


        /**
         * Whether the structure supplement serves the package's generic associated-persons rows
         * ({@code AP--}): its AP domains are then reached and judged (FOLD-CENFIX H1).
         *
         * @param aPkg
         *            the package name
         * @return the answer
         */
        boolean associatedPersons(String aPkg)
        {
            return suppDatasets.containsKey(aPkg + "|AP--");
        }


        /**
         * name → core of a store-defined dataset, or null when the store does not list it. The
         * dataset is looked up as plan A's gap census does ({@code ScenarioReqColumnCensus}): by
         * its own name, then — a SUPP / SQ dataset — the store's derived walk of that dataset
         * ({@link Library#standardCores}, FOLD-CENFIX), else {@code SUPPQUAL}, the IG's one table
         * for every {@code SUPP--}, then — a split dataset ({@code QSCG}) — by its two-letter
         * domain.
         */
        @Nullable
        Map<String, String> cores(String aPkg, String aDataset)
        {
            String key = aPkg + "|" + aDataset;
            if (!cores.containsKey(key))
            {
                Library lib = store.library(aPkg);
                Map<String, String> m = null;
                String table = null;
                if (lib.known())
                {
                    List<String> ladder = new ArrayList<>(List.of(aDataset));
                    if (aDataset.startsWith("SUPP") || aDataset.startsWith("SQ"))
                    {
                        ladder.add("SUPPQUAL");
                    }
                    else if (aDataset.length() > 2)
                    {
                        ladder.add(aDataset.substring(0, 2));
                    }
                    table = ladder.stream().filter(lib::defines).findFirst().orElse(null);
                }
                // a SUPP / SQ dataset the IG prints no table for: the store's derived walk of THAT
                // dataset (SQAPMH gains APID Req, USUBJID Perm) before the printed SUPPQUAL table
                // (FOLD-CENFIX, STORE-AP; the engine reads the same walk)
                Map<String, String> walk = lib.known() && !lib.defines(aDataset)
                        && (aDataset.startsWith("SUPP") || aDataset.startsWith("SQ"))
                                ? lib.standardCores(aDataset)
                                : null;
                if (walk != null)
                {
                    m = new TreeMap<>(walk);
                }
                else if (table != null)
                {
                    m = new TreeMap<>();
                    for (String v : lib.variables(table))
                    {
                        String c = lib.core(table, v);
                        m.put(v.toUpperCase(Locale.ROOT),
                                c == null ? "" : c.toUpperCase(Locale.ROOT));
                    }
                    // a CDASH domain whose fields the IG publishes only in its scenarios (EG):
                    // the scenario fields as the store serves them, never "defines no field"
                    // (LF-CENFIX M-2)
                    Map<String, String> scen = m.isEmpty() ? lib.scenarioCores(table) : null;
                    if (scen != null)
                    {
                        m = new TreeMap<>(scen);
                    }
                }
                else if (lib.known())
                {
                    // the store lists nothing for the dataset: the structure supplement's rows, its
                    // own, else (an associated-persons dataset) the generic AP-- rows
                    Map<String, String> rows = suppDatasets.get(aPkg + "|" + aDataset);
                    if (rows == null && aDataset.length() == 4 && aDataset.startsWith("AP"))
                    {
                        rows = suppDatasets.get(aPkg + "|AP--");
                    }
                    if (rows != null)
                    {
                        m = new TreeMap<>();
                        String prefix = prefixOf(aDataset);
                        for (Map.Entry<String, String> r : rows.entrySet())
                        {
                            m.put(PresenceFold.resolved(r.getKey(), prefix), r.getValue());
                        }
                        partial.add(key);
                    }
                }
                cores.put(key, m);
            }
            return cores.get(key);
        }


        /**
         * The §2.5 additions of a dataset: the model's Identifier and Timing variables and the
         * qualifiers of the dataset's own class (Findings About: and of Findings), minus the
         * exception rows — empty outside SDTMIG / SENDIG or off a general-observation class.
         */
        Map<String, String> additions(String aPkgKey, String aPkg, String aDataset)
        {
            return additions.computeIfAbsent(aPkg + "|" + aDataset, k ->
            {
                Map<String, String> out = new TreeMap<>();
                if (!modelRule(aPkg))
                {
                    return out;
                }
                Library lib = store.library(aPkg);
                String cls = SdtmObservationClasses.normalise(lib.classOf(aDataset));
                if (cls == null || !SdtmObservationClasses.isDetectable(cls))
                {
                    return out;
                }
                lib.modelVariables(aDataset, SdtmObservationClasses.GENERAL_OBSERVATIONS)
                        .forEach((n, role) ->
                        {
                            if (GENERAL_ROLES.contains(role.toUpperCase(Locale.ROOT)))
                            {
                                out.put(n, role);
                            }
                        });
                List<String> classes = new ArrayList<>(List.of(cls));
                if (SdtmObservationClasses.FINDINGS_ABOUT.equals(cls))
                {
                    classes.add(SdtmObservationClasses.FINDINGS);
                }
                for (String c : classes)
                {
                    lib.modelVariables(aDataset, c).forEach((n, role) ->
                    {
                        if (role.toUpperCase(Locale.ROOT).contains("QUALIFIER"))
                        {
                            out.putIfAbsent(n, role);
                        }
                    });
                }
                String prefix = prefixOf(aDataset);
                for (ModelExclusion e : exceptions.getOrDefault(aPkgKey.toLowerCase(Locale.ROOT),
                        List.of()))
                {
                    String scope = e.scope().toUpperCase(Locale.ROOT);
                    if ("*".equals(scope) || scope.equals(aDataset) || scope.equals(cls))
                    {
                        out.remove(PresenceFold.resolved(e.variable(), prefix));
                    }
                }
                return out;
            });
        }


        /** The ADaM Required set of a structure, or null when the store serves none. */
        @Nullable
        Set<String> adamRequired(String aPkg, String aStructure)
        {
            return adam.computeIfAbsent(aPkg + "|" + aStructure, k ->
            {
                List<String> req = store.adamRequired(aPkg, aStructure);
                // as the store writes them: a template keeps its lower-case markers (TRTxxP), so
                // it stays a pattern a concrete name can match; a structure the store serves no
                // list for takes the supplement's (an empty set: a NONE row)
                Set<String> supp = suppStructures.get(aPkg + "|" + aStructure);
                return req != null ? Optional.of(Set.copyOf(req))
                        : supp != null ? Optional.of(Set.copyOf(supp)) : Optional.empty();
            }).orElse(null);
        }


        /**
         * The legitimacy of one state of resolved members on one (dataset, package).
         *
         * @param aPkgKey
         *            the package key
         * @param aDataset
         *            the dataset (domain code, upper case)
         * @param aStructure
         *            ADaM: its structure token, or null when unknown
         * @param aMembers
         *            the resolved member names (upper case; a {@code PAT} member a regex source)
         * @param aPattern
         *            whether the members are wildcard names
         * @param aState
         *            the state
         * @return the legitimacy
         */
        Legit legit(String aPkgKey, String aDataset, @Nullable String aStructure,
                List<String> aMembers, boolean aPattern, State aState)
        {
            String pkg = packageName(aPkgKey);
            if (isAdam(pkg))
            {
                if (aState == State.PRESENT)
                {
                    return Legit.LEGIT;
                }
                Set<String> req = aStructure == null ? null : adamRequired(pkg, aStructure);
                if (req == null)
                {
                    return Legit.UNKNOWN;
                }
                for (String m : aMembers)
                {
                    // a concrete name: Required when the list names it or a Required template
                    // matches it (TRT01P by TRTxxP); a wildcard name: only when the list names the
                    // same template - every name it can expand to is then Required (RV-RC1 L3: "all
                    // hits mandatory", as the SDTM branch asks; a pattern that merely matches one
                    // Required name also expands to Permissible ones, which may be absent)
                    boolean required = aPattern ? req.stream().anyMatch(r -> r.equalsIgnoreCase(m))
                            : req.stream().anyMatch(r -> r.equalsIgnoreCase(m)
                                    || (isWildcardName(r) && matches(r, m)));
                    if (required)
                    {
                        return Legit.REQUIRED;
                    }
                }
                return Legit.LEGIT;
            }
            Map<String, String> c = cores(pkg, aDataset);
            if (c == null)
            {
                return Legit.UNKNOWN;
            }
            // an AP dataset the store defines itself (APDM, APRELSUB: SDTMIG-AP 1.0 3.2's own
            // tables) is judged on that table like any dataset (XL-CENFIX H-1); only a
            // parent-derived AP domain borrows its parent's cores
            if (aState == State.ABSENT && isAssociatedPersons(aDataset)
                    && !store.library(pkg).defines(aDataset))
            {
                return apAbsent(pkg, aDataset, c, aMembers, aPattern);
            }
            if (aState == State.ABSENT)
            {
                for (String m : aMembers)
                {
                    if (aPattern)
                    {
                        List<String> hits = c.keySet().stream().filter(v -> matches(m, v)).toList();
                        if (!hits.isEmpty()
                                && hits.stream().allMatch(v -> MANDATORY_CORES.contains(c.get(v))))
                        {
                            return Legit.REQUIRED;
                        }
                    }
                    else if (MANDATORY_CORES.contains(c.getOrDefault(m, "")))
                    {
                        return Legit.REQUIRED;
                    }
                }
                return Legit.LEGIT;
            }
            Map<String, String> add = additions(aPkgKey, pkg, aDataset);
            boolean unknown = false;
            for (String m : aMembers)
            {
                boolean defined = aPattern
                        ? Stream.concat(c.keySet().stream(), add.keySet().stream()).anyMatch(
                                v -> matches(m, v))
                        : c.containsKey(m) || add.containsKey(m);
                if (!defined && partial(pkg, aDataset))
                {
                    unknown = true; // the supplement lists the mandatory names only
                }
                else if (!defined)
                {
                    return Legit.UNDEFINED;
                }
            }
            return unknown ? Legit.UNKNOWN : Legit.LEGIT;
        }
    }

    /**
     * The legitimacy of one state of a subject's resolved members on one (dataset, package), each
     * member judged on its own dataset (a qualified member {@code Q.X} on {@code Q}, I6): ABSENT is
     * REQUIRED when any member is, else UNKNOWN when any is, else LEGIT; PRESENT is UNDEFINED when
     * any member is, else UNKNOWN when any is, else LEGIT.
     *
     * @param aLegit
     *            the legitimacy cache
     * @param aPkgKey
     *            the package key
     * @param aDataset
     *            the evaluated dataset
     * @param aStructure
     *            ADaM: its structure token, or null
     * @param aResolved
     *            the resolved members ({@link #resolve})
     * @param aPattern
     *            whether the members are wildcard names
     * @param aState
     *            the state
     * @return the combined legitimacy
     */
    static Legit legitOf(Legitimacy aLegit, String aPkgKey, String aDataset,
            @Nullable String aStructure, List<String> aResolved, boolean aPattern, State aState)
    {
        EnumSet<Legit> each = EnumSet.noneOf(Legit.class);
        for (String m : aResolved)
        {
            ScopeVariableEntry e = ScopeVariableEntry.parse(m);
            if (e.isQualified() && e.qualifier() != null)
            {
                String q = e.qualifier().toUpperCase(Locale.ROOT);
                String structure = isAdam(packageName(aPkgKey)) ? MergeEquivalenceArm.ADAM.get(q)
                        : null;
                each.add(isAdam(packageName(aPkgKey)) && !q.startsWith("AD") ? Legit.UNKNOWN
                        : aLegit.legit(aPkgKey, q, structure,
                                List.of(e.variable().toUpperCase(Locale.ROOT)), aPattern, aState));
            }
            else
            {
                each.add(aLegit.legit(aPkgKey, aDataset, aStructure, List.of(m), aPattern, aState));
            }
        }
        Legit bad = aState == State.ABSENT ? Legit.REQUIRED : Legit.UNDEFINED;
        return each.contains(bad) ? bad
                : each.contains(Legit.UNKNOWN) ? Legit.UNKNOWN : Legit.LEGIT;
    }


    static boolean isWildcardName(String aName)
    {
        return WildcardExpander.scopeVariableWildcardPattern(aName) != null
                || aName.indexOf('*') >= 0;
    }


    /** Whether a concrete name matches a wildcard name's pattern. */
    static boolean matches(String aWildcard, String aName)
    {
        try
        {
            return WildcardPattern.parse(aWildcard).regex().matcher(aName).matches();
        }
        catch (RuntimeException e)
        {
            return aWildcard.equalsIgnoreCase(aName);
        }
    }

    // ---- the run ------------------------------------------------------------------------------

    /** Per-route accumulator. */
    private static final class Acc
    {

        final Subject subject;

        final EnumSet<Legit> present = EnumSet.noneOf(Legit.class);

        final EnumSet<Legit> absent = EnumSet.noneOf(Legit.class);

        /**
         * state → legitimacy → the (package|dataset) pairs that gave it (the worksheet's "where").
         */
        final Map<State, Map<Legit, Set<String>>> where = new java.util.EnumMap<>(State.class);

        final List<Cover> presentCovers = new ArrayList<>();

        final List<Cover> absentCovers = new ArrayList<>();

        boolean expansionGate;

        boolean reachedUnguarded;

        Acc(Subject aSubject)
        {
            subject = aSubject;
        }
    }

    /**
     * Runs the census.
     *
     * @param aIn
     *            the inputs
     * @return the result
     */
    public static Result run(Inputs aIn)
    {
        Legitimacy legit = new Legitimacy(aIn.store(), aIn.exceptions(), aIn.supplement());
        SortedMap<String, Integer> stats = new TreeMap<>();
        SortedMap<String, Set<String>> nonRoute = new TreeMap<>();
        Map<String, Map<String, Acc>> accs = new TreeMap<>();
        Map<String, Map<String, Map<String, Subject>>> subjectsByRulePkg = new TreeMap<>();
        Set<String> unreached = new TreeSet<>();
        // demand: every rule × package × reached dataset
        for (Map.Entry<String, Map<String, Map<String, Rule>>> fam : aIn.packages().entrySet())
        {
            for (Map.Entry<String, Map<String, Rule>> pk : new TreeMap<>(fam.getValue()).entrySet())
            {
                String pkgKey = pk.getKey();
                String pkg = packageName(pkgKey);
                for (Map.Entry<String, Rule> r : new TreeMap<>(pk.getValue()).entrySet())
                {
                    String id = r.getKey();
                    Rule rule = r.getValue();
                    Map<String, Subject> subjects = subjects(id, rule);
                    subjectsByRulePkg.computeIfAbsent(id, k -> new TreeMap<>()).put(pkgKey,
                            subjects);
                    Map<String, Acc> ruleAccs = accs.computeIfAbsent(id, k -> new TreeMap<>());
                    subjects.forEach((k, s) -> ruleAccs.putIfAbsent(k, new Acc(s)));
                    Set<String> wildcardNames = wildcardNames(rule);
                    for (Subject s : subjects.values())
                    {
                        if (s.kind() == Kind.PAT && !patternCanBeAbsent(s.subject(), wildcardNames))
                        {
                            ruleAccs.get(s.key()).expansionGate = true;
                        }
                    }
                    int reached = demand(id, pkgKey, pkg, rule, subjects, ruleAccs, legit,
                            nonRoute);
                    stats.merge(reached == 0 ? "rule@pkg unreached" : "rule@pkg reached", 1,
                            Integer::sum);
                    if (reached == 0)
                    {
                        unreached.add(id + "@" + pkgKey);
                    }
                    stats.merge("pairs (rule, package, dataset)", reached, Integer::sum);
                }
            }
        }
        // coverage: every scenario
        Map<String, Map<String, Map<String, Rule>>> packages = aIn.packages();
        Map<String, Set<String>> citedByFile = citedByFile(aIn.cited());
        List<Cover> covers = new ArrayList<>();
        for (ScenarioIn si : aIn.scenarios())
        {
            coverage(si, packages, subjectsByRulePkg, accs, legit, covers, stats,
                    citedByFile.getOrDefault(si.file(), Set.of()));
        }
        List<Route> roster = new ArrayList<>();
        SortedMap<String, String> where = new TreeMap<>();
        for (Map.Entry<String, Map<String, Acc>> e : accs.entrySet())
        {
            for (Acc a : e.getValue().values())
            {
                if (!a.reachedUnguarded && a.subject.kind() != Kind.CMP)
                {
                    stats.merge("subjects guaranteed on every reached dataset (no subject)", 1,
                            Integer::sum);
                    continue;
                }
                for (State st : State.values())
                {
                    Route rt = route(a, st);
                    roster.add(rt);
                    StringBuilder w = new StringBuilder();
                    a.where.getOrDefault(st, Map.of())
                            .forEach((l, ps) -> w.append(w.isEmpty() ? "" : " ").append(l)
                                    .append('=').append(String.join(",", ps)));
                    where.put(rt.key(), w.toString());
                }
            }
        }
        roster.sort((x, y) -> x.key().compareTo(y.key()));
        return new Result(List.copyOf(roster), covers, stats, nonRoute, where, unreached);
    }


    private static Route route(Acc aAcc, State aState)
    {
        Subject s = aAcc.subject;
        Set<Legit> l = aState == State.PRESENT ? aAcc.present : aAcc.absent;
        List<Cover> covers = aState == State.PRESENT ? aAcc.presentCovers : aAcc.absentCovers;
        Demand d = demandOf(s, aState, l, aAcc.expansionGate);
        // a DEMANDED-TARGET state is covered on its firing shape (RC-Q1 (a+)); every other state
        // only on a legitimate (dataset, package) of the cover's own (I6)
        boolean target = d == Demand.DEMANDED_TARGET;
        Coverage c;
        if (s.kind() == Kind.CMP)
        {
            c = Coverage.HAND;
        }
        else if (covers.stream().anyMatch(x -> x.countsFor(d)))
        {
            c = Coverage.COVERED;
        }
        else if (covers.stream().anyMatch(x -> x.shape() && (x.legit() == Legit.LEGIT
                || x.legit() == Legit.UNKNOWN || (target && x.legit() == Legit.TARGET))))
        {
            c = Coverage.MASKED_ONLY;
        }
        else if (!covers.isEmpty())
        {
            c = Coverage.ILLEGIT_ONLY;
        }
        else
        {
            c = Coverage.UNCOVERED;
        }
        return new Route(s.rule(), s.kind(), s.subject(), aState, String.join(",", s.members()), d,
                c);
    }


    /**
     * The demand class of one state (section 3 (a) 2), from the legitimacy the reached (dataset,
     * package) pairs gave it — the one decision point: legitimate somewhere is {@code DEMANDED}; a
     * state that definitely fires the rule somewhere {@code DEMANDED-TARGET} (RC-Q1 (a+), owner
     * 2026-11-28: RV-RC1 H1's class; before the store-unknown class, RV-RCW2 L3); a store-unknown
     * dataset {@code DEMANDED-UNKNOWN-STORE}; else the NOT-LEGIT classes.
     *
     * @param aSubject
     *            the subject
     * @param aState
     *            the state
     * @param aLegit
     *            the legitimacy values the reached pairs gave
     * @param aExpansionGate
     *            whether the subject's ABSENT is the expander's no-match
     * @return the demand class
     */
    static Demand demandOf(Subject aSubject, State aState, Set<Legit> aLegit,
            boolean aExpansionGate)
    {
        if (aSubject.kind() == Kind.CMP)
        {
            return Demand.DEMANDED;
        }
        if (aState == State.ABSENT && aExpansionGate)
        {
            return Demand.EXPANSION_GATE;
        }
        if (aLegit.contains(Legit.LEGIT))
        {
            return Demand.DEMANDED;
        }
        // a state that fires somewhere is DEMANDED-TARGET even where another dataset is
        // store-unknown: its firing-shape covers then count, and its store-unknown covers count
        // anyway (Cover.counts admits UNKNOWN) - the other order lost the firing covers (RV-RCW2
        // L3)
        if (aLegit.contains(Legit.TARGET))
        {
            return Demand.DEMANDED_TARGET;
        }
        if (aLegit.contains(Legit.UNKNOWN))
        {
            return Demand.DEMANDED_UNKNOWN_STORE;
        }
        if (aState == State.ABSENT && aLegit.contains(Legit.GATE_N))
        {
            return Demand.GATE_UNSATISFIABLE;
        }
        return aState == State.ABSENT ? Demand.NOT_LEGIT_REQUIRED : Demand.NOT_LEGIT_UNDEFINED;
    }


    /** The datasets of a package a rule reaches (name → class or structure). */
    static SortedMap<String, String> reached(Rule aRule, String aPkg, Store aStore)
    {
        return reached(aRule, aPkg, aStore, false);
    }


    /**
     * The datasets of a package a rule reaches (name → class), with — where the structure
     * supplement serves the package's associated-persons rows
     * ({@link Legitimacy#associatedPersons}) — the associated-persons domain that parallels each
     * general-observation-class domain and DM ({@code APAE} beside {@code AE}, of AE's class;
     * SDTMIG-AP 1.0 p6 l17-18; FOLD-CENFIX H1).
     *
     * @param aRule
     *            the rule
     * @param aPkg
     *            the package name
     * @param aStore
     *            the store
     * @param aAssociatedPersons
     *            whether the package carries associated-persons domains
     * @return the reached datasets
     */
    static SortedMap<String, String> reached(Rule aRule, String aPkg, Store aStore,
            boolean aAssociatedPersons)
    {
        List<JsonNode> scopes = new ArrayList<>();
        if (aRule.getScope() != null)
        {
            scopes.add(JSON.valueToTree(aRule.getScope()));
        }
        for (Rule v : aRule.getScopeVariants())
        {
            if (v.getScope() != null)
            {
                scopes.add(JSON.valueToTree(v.getScope()));
            }
        }
        Map<String, String> universe;
        if (isAdam(aPkg))
        {
            universe = new TreeMap<>(MergeEquivalenceArm.ADAM);
            for (JsonNode s : scopes)
            {
                s.path("Domains").path("Include").forEach(n ->
                {
                    // a scope-named ADaM dataset ("ADTTE", or a name pattern "ADTTE*" whose stem
                    // stands for it): its structure is unknown to the store, so its ABSENT
                    // legitimacy is ? (I6)
                    String d = n.asText().toUpperCase(Locale.ROOT).replaceAll("\\*$", "");
                    if (d.matches("AD[A-Z0-9]{1,6}"))
                    {
                        universe.putIfAbsent(d, "");
                    }
                });
            }
        }
        else
        {
            universe = MessageTokenCensus.universe(aPkg, aStore::library, scopes);
            if (aStore.library(aPkg).known())
            {
                // the synthetic sponsor stand-ins of the merge proof are no store-listed dataset:
                // for legitimacy they would turn every Required-everywhere ABSENT state of a
                // class-scoped rule into DEMANDED-UNKNOWN-STORE (I6's USUBJID example)
                MergeEquivalenceArm.SPONSOR.keySet().forEach(universe::remove);
            }
            if (aAssociatedPersons)
            {
                new TreeMap<>(universe).forEach((d, cls) ->
                {
                    if (d.length() == 2 && (AP_PARALLEL_CLASSES.contains(
                            cls.replace('-', ' ').toUpperCase(Locale.ROOT)) || "DM".equals(d)))
                    {
                        universe.putIfAbsent("AP" + d, cls);
                    }
                });
            }
        }
        SortedMap<String, String> out = new TreeMap<>();
        universe.forEach((d, cls) ->
        {
            if (MergeEquivalenceArm.inScope(aRule, d, cls, aPkg))
            {
                out.put(d, cls);
            }
        });
        return out;
    }


    private static int demand(String aId, String aPkgKey, String aPkg, Rule aRule,
            Map<String, Subject> aSubjects, Map<String, Acc> aAccs, Legitimacy aLegit,
            SortedMap<String, Set<String>> aNonRoute)
    {
        SortedMap<String, String> reached = reached(aRule, aPkg, aLegit.store(),
                aLegit.associatedPersons(aPkg));
        if (reached.isEmpty() && !isAdam(aPkg) && !aLegit.store().library(aPkg).known())
        {
            // a package the store does not hold at all (a TIG leg): no dataset can be placed, so
            // every subject is ? both ways (I6) - never silently dropped from the roster (I7)
            for (Subject s : aSubjects.values())
            {
                Acc acc = aAccs.get(s.key());
                acc.reachedUnguarded = true;
                acc.present.add(Legit.UNKNOWN);
                acc.absent.add(Legit.UNKNOWN);
                note(acc, State.PRESENT, Legit.UNKNOWN, aPkgKey + "|(no store product)");
                note(acc, State.ABSENT, Legit.UNKNOWN, aPkgKey + "|(no store product)");
            }
            return 0;
        }
        JsonNode tree = gateTree(aRule);
        for (Map.Entry<String, String> d : reached.entrySet())
        {
            String ds = d.getKey();
            String prefix = prefixOf(ds);
            Set<String> guaranteed = upper(FoldCapability.guaranteedPresent(aRule, prefix));
            String structure = isAdam(aPkg) && !d.getValue().isEmpty() ? d.getValue() : null;
            for (Subject s : aSubjects.values())
            {
                Acc acc = aAccs.get(s.key());
                if (s.kind() == Kind.CMP)
                {
                    continue;
                }
                List<String> resolved = membersAt(s, ds, prefix);
                if (guaranteedAt(s, resolved, guaranteed, ds))
                {
                    continue; // guaranteed here (an AON group: every member, I2)
                }
                acc.reachedUnguarded = true;
                boolean pattern = s.kind() == Kind.PAT;
                Legit pres = legitOf(aLegit, aPkgKey, ds, structure, resolved, pattern,
                        State.PRESENT);
                if (pres == Legit.UNDEFINED
                        && fires(aRule, s, State.PRESENT, aPkg, ds, structure, resolved, aLegit))
                {
                    pres = Legit.TARGET;
                }
                acc.present.add(pres);
                // a qualified member is judged on its own dataset: name it beside the reached one
                String at = aPkgKey + "|" + ds
                        + resolved.stream().filter(m -> m.indexOf('.') > 0)
                                .map(m -> ">" + m.substring(0, m.indexOf('.'))).distinct()
                                .reduce("", String::concat);
                note(acc, State.PRESENT, pres, at);
                Legit abs = legitOf(aLegit, aPkgKey, ds, structure, resolved, pattern,
                        State.ABSENT);
                if (abs == Legit.LEGIT && s.kind() == Kind.ANY)
                {
                    Map<String, String> c = aLegit.cores(aPkg, ds);
                    if (c != null && !aLegit.partial(aPkg, ds))
                    {
                        Set<String> without = new TreeSet<>(c.keySet());
                        without.removeAll(resolved);
                        if ("N".equals(MessageTokenCensus.requirements(tree, without, ds)))
                        {
                            abs = Legit.GATE_N;
                        }
                    }
                }
                if (abs == Legit.REQUIRED
                        && fires(aRule, s, State.ABSENT, aPkg, ds, structure, resolved, aLegit))
                {
                    abs = Legit.TARGET;
                }
                acc.absent.add(abs);
                note(acc, State.ABSENT, abs, at);
            }
            nonRoute(aId, aRule, ds, prefix, guaranteed, aSubjects, aNonRoute);
        }
        return reached.size();
    }


    private static void note(Acc aAcc, State aState, Legit aLegit, String aWhere)
    {
        aAcc.where.computeIfAbsent(aState, k -> new java.util.EnumMap<>(Legit.class))
                .computeIfAbsent(aLegit, k -> new TreeSet<>()).add(aWhere);
    }


    /**
     * The non-route classes of the read-surface names at one dataset that are no subject there
     * (section 3 (a) 1).
     */
    private static void nonRoute(String aId, Rule aRule, String aDataset, String aPrefix,
            Set<String> aGuaranteed, Map<String, Subject> aSubjects,
            SortedMap<String, Set<String>> aOut)
    {
        RuleReadSurface surface = RuleReadSurface.of(aRule, null, aDataset, aDataset);
        RuleReadSurface.View view = surface.primary();
        Set<String> subjectNames = new TreeSet<>();
        Set<String> aonMembers = new TreeSet<>();
        Set<String> aonGuaranteed = new TreeSet<>();
        for (Subject s : aSubjects.values())
        {
            List<String> resolved = membersAt(s, aDataset, aPrefix);
            if (s.kind() == Kind.AON)
            {
                (resolved.stream().anyMatch(aGuaranteed::contains) ? aonGuaranteed : aonMembers)
                        .addAll(resolved);
            }
            else
            {
                subjectNames.addAll(resolved);
            }
        }
        VariableRequirement vr = aRule.effectiveVariableRequirement();
        if (vr != null && vr.getAllOrNoneGroups() != null)
        {
            for (List<String> g : vr.getAllOrNoneGroups())
            {
                List<String> resolved = resolve(g.stream().map(RouteCoverageCensus::bare).toList(),
                        aPrefix);
                if (resolved.stream().anyMatch(aGuaranteed::contains))
                {
                    aonGuaranteed.addAll(resolved);
                }
            }
        }
        for (Map.Entry<String, Set<Source>> n : view.names().entrySet())
        {
            String name = n.getKey();
            if (subjectNames.contains(name))
            {
                continue;
            }
            NonRoute c = classOf(name, n.getValue(), aGuaranteed, aonGuaranteed, aonMembers);
            aOut.computeIfAbsent(aId + "|" + name, k -> new TreeSet<>()).add(c.token());
        }
    }


    /**
     * The plan-A bond (guard assertion (8), F13): what a column the rule reads on a dataset is to
     * this census — {@code SUBJECT <kind> <authored>} when it is (a member of) a route subject of
     * the rule there, else its non-route class, else {@code null} (the two plans' surfaces drifted
     * apart).
     *
     * @param aId
     *            the rule id
     * @param aRule
     *            the package rule the scenario runs
     * @param aPrimary
     *            the scenario's primary dataset (the one the rule is evaluated on)
     * @param aDataset
     *            the dataset the column is missing from (the primary, or another block)
     * @param aColumn
     *            the column (a wildcard template as written)
     * @return the class, or null
     */
    public static @Nullable String classify(String aId, Rule aRule, String aPrimary,
            String aDataset, String aColumn)
    {
        String primary = aPrimary.toUpperCase(Locale.ROOT);
        String ds = aDataset.toUpperCase(Locale.ROOT);
        boolean isPrimary = primary.equals(ds);
        boolean template = isWildcardName(aColumn);
        String col = template ? aColumn : aColumn.toUpperCase(Locale.ROOT);
        String prefix = prefixOf(primary);
        Set<String> guaranteed = upper(FoldCapability.guaranteedPresent(aRule, prefix));
        Map<String, Subject> subjects = subjects(aId, aRule);
        Set<String> aonMembers = new TreeSet<>();
        Set<String> aonGuaranteed = new TreeSet<>();
        String want = isPrimary ? col : ds + "." + col;
        for (Subject s : subjects.values())
        {
            List<String> resolved = membersAt(s, primary, prefix);
            // a template column (plan A reads a Required TRTxxP) binds the concrete names it
            // matches (a Check naming TRT01P), and a PAT subject binds the concrete columns
            boolean hit = resolved.stream()
                    .anyMatch(m -> m.equalsIgnoreCase(want)
                            || (s.kind() == Kind.PAT && !template && matches(m, col))
                            || (template && s.kind() != Kind.PAT && matches(col, m)));
            boolean guard = guaranteedAt(s, resolved, guaranteed, primary);
            if (s.kind() == Kind.AON)
            {
                (guard ? aonGuaranteed : aonMembers).addAll(resolved);
            }
            if (hit && !guard)
            {
                return "SUBJECT " + s.kind() + " " + s.subject();
            }
        }
        RuleReadSurface surface = RuleReadSurface.of(aRule, null, primary, primary);
        RuleReadSurface.View view = isPrimary ? surface.primary() : surface.other(ds);
        Set<Source> sources = view.sourcesOf(col, null);
        if (sources.isEmpty() && !guaranteed.contains(want.toUpperCase(Locale.ROOT)))
        {
            return null;
        }
        return classOf(want.toUpperCase(Locale.ROOT), sources, guaranteed, aonGuaranteed,
                aonMembers).token();
    }


    /**
     * The non-route class of one name by its provenance (first match wins).
     *
     * <p>
     * {@link Source#SCOPE_DETECTOR} has no class here, on purpose: this census builds its read
     * surfaces WITHOUT a table ({@link #classify}: a rule's reads per dataset, not per scenario),
     * so {@link RuleReadSurface#scopeDetectorReads} never runs for it and the source cannot reach
     * this method. The detector read is scenario-level — what an undeclared ADaM block's columns
     * make the structure / subclass detector decide — and plan A's census adds it (CL-MFXP2 L1).
     * </p>
     */
    static NonRoute classOf(String aName, Set<Source> aSources, Set<String> aGuaranteed,
            Set<String> aAonGuaranteed, Set<String> aAonMembers)
    {
        if (aAonGuaranteed.contains(aName))
        {
            return NonRoute.AON_GUARANTEED;
        }
        if (aGuaranteed.contains(aName))
        {
            return NonRoute.GUARANTEED;
        }
        if (aAonMembers.contains(aName))
        {
            return NonRoute.AON_MEMBER;
        }
        if (aSources.contains(Source.REQ_NONE))
        {
            return NonRoute.NONE_ENTRY;
        }
        if (aSources.contains(Source.MATCH_KEY) || aSources.contains(Source.GROUP_KEY)
                || aSources.contains(Source.REQ_ALL_OR_NONE))
        {
            return NonRoute.JOIN_KEY;
        }
        if (aSources.contains(Source.PRECONDITION))
        {
            return NonRoute.PRECONDITION;
        }
        if (aSources.contains(Source.FOREIGN))
        {
            return NonRoute.FOREIGN;
        }
        if (aSources.contains(Source.SUPP_MERGE))
        {
            return NonRoute.SUPP_MERGE;
        }
        if (aSources.contains(Source.GROUPING))
        {
            return NonRoute.GROUPING;
        }
        if (aSources.contains(Source.OUTPUT) || aSources.contains(Source.KEEP_ROW))
        {
            return NonRoute.OUTPUT;
        }
        if (aSources.contains(Source.MESSAGE))
        {
            return NonRoute.MESSAGE_ONLY;
        }
        if (aSources.contains(Source.METADATA_LIST))
        {
            return NonRoute.METADATA_LIST;
        }
        return NonRoute.SCHEMA;
    }


    /**
     * RC-Q1 (a+), owner 2026-11-28: whether an illegitimate state DEFINITELY FIRES the rule on one
     * reached (dataset, package) — RV-RC1 H1's {@code DEMANDED-TARGET} test. The census table is
     * the dataset as a conformant study has it apart from the subject: its mandatory columns
     * (Required / Expected / HR; ADaM: the structure's Required list), the gate's guaranteed names,
     * one defined member of every {@code Any} group the table would leave unmet — then the subject
     * put in the state (PRESENT: its members added; ABSENT: removed). The gate must pass on that
     * column set ({@link MessageTokenCensus#requirements(JsonNode, Set, String)}), and every root
     * the default run level evaluates must fold to a definite violation ({@link Verdict#TRUE}) with
     * every column all blank AND with every column non-blank: a fold no value can change.
     *
     * <p>
     * Not decided — so never a target — for a {@code DOT} subject (the census context models only
     * gate-guaranteed foreign columns), a {@code PAT} or {@code CMP} subject or a wildcard template
     * rule (the concrete name is per expansion), an unread gate subject (the Check never reads it:
     * its only behaviour is the gate's), a qualified member, a dataset the store does not list, and
     * a rule with no root (zero roots fire nothing).
     * </p>
     *
     * @param aRule
     *            the package rule
     * @param aSub
     *            the subject
     * @param aState
     *            the illegitimate state
     * @param aPkg
     *            the package name
     * @param aDataset
     *            the reached dataset
     * @param aStructure
     *            ADaM: its structure, or null
     * @param aResolved
     *            the subject's members resolved at the dataset
     * @param aLegit
     *            the legitimacy cache (the store's cores)
     * @return whether the state definitely fires the rule there
     */
    static boolean fires(Rule aRule, Subject aSub, State aState, String aPkg, String aDataset,
            @Nullable String aStructure, List<String> aResolved, Legitimacy aLegit)
    {
        if (aSub.kind() == Kind.DOT || aSub.kind() == Kind.PAT || aSub.kind() == Kind.CMP
                || aSub.unread() || aResolved.stream().anyMatch(m -> m.indexOf('.') > 0)
                || WildcardExpander.isTemplate(aRule))
        {
            return false;
        }
        Set<String> columns = new TreeSet<>();
        if (isAdam(aPkg))
        {
            Set<String> req = aStructure == null ? null : aLegit.adamRequired(aPkg, aStructure);
            if (req == null)
            {
                return false;
            }
            req.stream().filter(n -> !isWildcardName(n))
                    .forEach(n -> columns.add(n.toUpperCase(Locale.ROOT)));
        }
        else
        {
            Map<String, String> cores = aLegit.cores(aPkg, aDataset);
            if (cores == null)
            {
                return false;
            }
            cores.forEach((v, c) ->
            {
                if (MANDATORY_CORES.contains(c))
                {
                    columns.add(v);
                }
            });
        }
        String prefix = prefixOf(aDataset);
        FoldCapability.guaranteedPresent(aRule, prefix).stream()
                .filter(n -> n.indexOf('.') < 0 && !isWildcardName(n))
                .forEach(n -> columns.add(n.toUpperCase(Locale.ROOT)));
        Set<String> own = upper(aResolved);
        // the state first, then the Any groups it leaves unmet (RV-RCW2 L1: a group read "met"
        // by S before S is removed would never get its mate; a mate added before S is added could
        // suppress the fire)
        if (aState == State.PRESENT)
        {
            columns.addAll(own);
        }
        else
        {
            columns.removeAll(own);
        }
        VariableRequirement vr = aRule.effectiveVariableRequirement();
        if (vr != null && vr.getAnyGroups() != null)
        {
            Map<String, String> cores = isAdam(aPkg) || aLegit.partial(aPkg, aDataset) ? null
                    : aLegit.cores(aPkg, aDataset);
            for (List<String> g : vr.getAnyGroups())
            {
                List<String> members = upper(
                        resolve(g.stream().map(RouteCoverageCensus::bare).toList(), prefix))
                                .stream().filter(m -> m.indexOf('.') < 0).toList();
                if (members.stream().anyMatch(columns::contains))
                {
                    continue;
                }
                members.stream().filter(m -> !own.contains(m) && !isWildcardName(m))
                        .filter(m -> cores == null || cores.containsKey(m)).findFirst()
                        .ifPresent(columns::add);
            }
        }
        if (!"Y".equals(MessageTokenCensus.requirements(gateTree(aRule), columns, aDataset)))
        {
            return false;
        }
        for (boolean nonBlank : new boolean[]
        {
                false, true
        })
        {
            MockTable t = PresenceFold.table(aDataset, MIN_ROWS);
            String[] cells = new String[MIN_ROWS];
            java.util.Arrays.fill(cells, nonBlank ? "a" : "");
            columns.forEach(n -> t.col(n, cells.clone()));
            IDataTable table = t.build();
            Rule spec = RuleSpecialiser.specialise(aRule, table, aDataset);
            if (spec == null || !definitelyFires(spec, table, prefix, aDataset,
                    datasetClass(aLegit.store(), aPkg, aDataset)))
            {
                return false;
            }
        }
        return true;
    }


    /**
     * Whether a specialised rule definitely fires on a census table: SOME root the default run
     * level evaluates folds TRUE (a level rule fires when any of its levels does, RV-RCW2 L2); a
     * rule the compiler declined is folded on its authored condition TREE — {@code all} / {@code
     * any} / {@code not} combined three-valued — never on its bare leaves, whose polarity the leaf
     * list drops.
     *
     * @param aSpec
     *            the specialised rule
     * @param aTable
     *            the census table
     * @param aPrefix
     *            the variable wildcard prefix
     * @return whether it definitely fires
     */
    static boolean definitelyFires(Rule aSpec, IDataTable aTable, String aPrefix)
    {
        return definitelyFires(aSpec, aTable, aPrefix, null, null);
    }


    /**
     * {@link #definitelyFires(Rule, IDataTable, String)} with the evaluated dataset's own facts
     * decided as the liveness fold decides a scenario's (FOLD-CENFIX L5): {@code ds_exists} of the
     * dataset is TRUE, of any other dataset and {@code var_exists(DS.X)} undecidable (a conformant
     * study's inventory is unknown), {@code ds_class()} the dataset's class.
     *
     * @param aSpec
     *            the specialised rule
     * @param aTable
     *            the census table
     * @param aPrefix
     *            the variable wildcard prefix
     * @param aDataset
     *            the evaluated dataset, or null (no facts decided)
     * @param aClass
     *            its class, or null
     * @return whether it definitely fires
     */
    static boolean definitelyFires(Rule aSpec, IDataTable aTable, String aPrefix,
            @Nullable String aDataset, @Nullable String aClass)
    {
        if (aSpec.getCheckLevelExprs() != null || aSpec.getCheckExpr() != null)
        {
            return folds(aSpec,
                    rootsAt(aSpec, null).stream().map(r -> firingFacts(r, aDataset, aClass))
                            .toList(),
                    aTable, aPrefix, Set.of()).stream().anyMatch(v -> v == Verdict.TRUE);
        }
        List<CheckCondition> conditions = new ArrayList<>();
        if (aSpec.getCheckLevels() != null)
        {
            aSpec.getCheckLevels().forEach((level, c) ->
            {
                if (level.compareTo(Severity.WARNING) <= 0)
                {
                    conditions.add(c.condition());
                }
            });
        }
        else
        {
            conditions.addAll(aSpec.checkConditions());
        }
        return conditions.stream()
                .anyMatch(c -> tree(c, aSpec, aTable, aPrefix, aDataset, aClass) == Verdict.TRUE);
    }


    /** A root prepared for the firing test at a dataset (null: as authored). */
    private static Expr firingFacts(Expr aRoot, @Nullable String aDataset, @Nullable String aClass)
    {
        if (aDataset == null)
        {
            return aRoot;
        }
        Expr decided = withClass(datasetFacts(aRoot, aDataset), aClass);
        return PresenceFold.standIn(decided, RouteCoverageCensus::readsProviderFact);
    }


    /**
     * The firing test's dataset facts: {@code ds_exists} of the evaluated dataset TRUE; of another
     * dataset, and {@code var_exists(DS.X)}, the undecidable stand-in.
     */
    static Expr datasetFacts(Expr aRoot, String aDataset)
    {
        return switch (aRoot)
        {
        case Expr.And a -> new Expr.And(
                a.parts().stream().map(p -> datasetFacts(p, aDataset)).toList());
        case Expr.Or o -> new Expr.Or(
                o.parts().stream().map(p -> datasetFacts(p, aDataset)).toList());
        case Expr.Not n -> new Expr.Not(datasetFacts(n.inner(), aDataset));
        case Expr.Call c when BroadcastFold.isExistsCall(c) ->
        {
            String name = existsName(c.args().getFirst());
            if (name == null || name.contains("${"))
            {
                yield aRoot;
            }
            String upper = name.toUpperCase(Locale.ROOT);
            if ("ds_exists".equals(c.name()))
            {
                yield upper.equals(aDataset.toUpperCase(Locale.ROOT)) ? PresenceFold.constant(true)
                        : PresenceFold.standInLeaf();
            }
            yield upper.indexOf('.') > 0 ? PresenceFold.standInLeaf() : aRoot;
        }
        default -> aRoot;
        };
    }


    /** A dataset's class in the store (an AP-- dataset: its parent's), or null. */
    static @Nullable String datasetClass(Store aStore, String aPkg, String aDataset)
    {
        Library lib = aStore.library(aPkg);
        String c = lib.classOf(aDataset);
        if (c == null && aDataset.length() == 4 && aDataset.startsWith("AP"))
        {
            c = lib.classOf(aDataset.substring(2));
        }
        return c;
    }


    /** An authored condition tree folded three-valued (a leaf through {@link #folds}). */
    static Verdict tree(@Nullable CheckCondition aCondition, Rule aSpec, IDataTable aTable,
            String aPrefix)
    {
        return tree(aCondition, aSpec, aTable, aPrefix, null, null);
    }


    /** {@link #tree(CheckCondition, Rule, IDataTable, String)} with the dataset's facts (L5). */
    static Verdict tree(@Nullable CheckCondition aCondition, Rule aSpec, IDataTable aTable,
            String aPrefix, @Nullable String aDataset, @Nullable String aClass)
    {
        return switch (aCondition)
        {
        case CheckConditionExpression e -> folds(aSpec,
                List.of(firingFacts(e.expr(), aDataset, aClass)), aTable, aPrefix, Set.of())
                        .getFirst();
        case CheckConditionAll a ->
        {
            List<Verdict> v = a.getConditions().stream()
                    .map(c -> tree(c, aSpec, aTable, aPrefix, aDataset, aClass)).toList();
            yield v.contains(Verdict.FALSE) ? Verdict.FALSE
                    : !v.isEmpty() && v.stream().allMatch(x -> x == Verdict.TRUE) ? Verdict.TRUE
                            : Verdict.UNKNOWN;
        }
        case CheckConditionAny a ->
        {
            List<Verdict> v = a.getConditions().stream()
                    .map(c -> tree(c, aSpec, aTable, aPrefix, aDataset, aClass)).toList();
            yield v.contains(Verdict.TRUE) ? Verdict.TRUE
                    : !v.isEmpty() && v.stream().allMatch(x -> x == Verdict.FALSE) ? Verdict.FALSE
                            : Verdict.UNKNOWN;
        }
        case CheckConditionNot n ->
        {
            Verdict v = tree(n.getCondition(), aSpec, aTable, aPrefix, aDataset, aClass);
            yield v == Verdict.TRUE ? Verdict.FALSE : v == Verdict.FALSE ? Verdict.TRUE : v;
        }
        case null -> Verdict.UNKNOWN;
        };
    }


    /** The rule's {@code Requirements} as the gate overload reads them. */
    static JsonNode gateTree(Rule aRule)
    {
        ObjectNode n = JSON.createObjectNode();
        if (aRule.getRequirements() != null)
        {
            n.set("Requirements", JSON.valueToTree(aRule.getRequirements()));
        }
        return n;
    }


    /**
     * The variable wildcard prefix of a dataset NAME, where no table is at hand: the engine's own
     * ({@link DatasetIdentity#variableWildcardPrefix}: the code, {@code ""} on a SUPP / SQ dataset)
     * — except an associated-persons dataset {@code AP--}, whose variables carry the parent
     * domain's prefix ({@code APMH} reads {@code MHTERM}), which the engine reads from the table's
     * {@code AP} suffix.
     *
     * @param aDataset
     *            the dataset name or code
     * @return the prefix, {@code ""} when none
     */
    static String prefixOf(String aDataset)
    {
        String ds = aDataset.toUpperCase(Locale.ROOT);
        if (ds.length() == 4 && ds.startsWith("AP"))
        {
            return ds.substring(2);
        }
        return Objects.requireNonNullElse(DatasetIdentity.variableWildcardPrefix(null, ds), "");
    }


    static List<String> resolve(List<String> aMembers, String aPrefix)
    {
        List<String> out = new ArrayList<>();
        for (String m : aMembers)
        {
            ScopeVariableEntry e = ScopeVariableEntry.parse(m);
            if (e.isQualified() && e.qualifier() != null)
            {
                String fp = prefixOf(e.qualifier());
                out.add(e.qualifier().toUpperCase(Locale.ROOT) + "."
                        + PresenceFold.resolved(e.variable(), fp));
            }
            else
            {
                out.add(isWildcardName(m) ? m : PresenceFold.resolved(m, aPrefix));
            }
        }
        return out;
    }


    private static Set<String> upper(Collection<String> aNames)
    {
        Set<String> out = new TreeSet<>();
        aNames.forEach(n -> out.add(n.toUpperCase(Locale.ROOT)));
        return out;
    }

    // ---- coverage -----------------------------------------------------------------------------


    private static void coverage(ScenarioIn aIn,
            Map<String, Map<String, Map<String, Rule>>> aPackages,
            Map<String, Map<String, Map<String, Subject>>> aSubjects,
            Map<String, Map<String, Acc>> aAccs, Legitimacy aLegit, List<Cover> aCovers,
            SortedMap<String, Integer> aStats, Set<String> aCited)
    {
        RuleTestScenario s = aIn.scenario();
        Map<String, Map<String, Rule>> family = aPackages.get(aIn.family());
        if (family == null)
        {
            aStats.merge("scenarios of a family without packages", 1, Integer::sum);
            return;
        }
        List<String> holding = new ArrayList<>();
        family.forEach((k, v) ->
        {
            if (v.containsKey(s.getCoreId()))
            {
                holding.add(k);
            }
        });
        Rule rule = ScenarioRuleSelector.resolveIn(family, s);
        String pkgKey = ScenarioRuleSelector.packageKey(s, holding);
        if (rule == null || pkgKey == null)
        {
            aStats.merge("scenarios whose rule the selector does not resolve", 1, Integer::sum);
            return;
        }
        if (s.getExpect() == RuleTestScenario.Verdict.SKIPPED)
        {
            aStats.merge("scenarios skipped (gate evidence only)", 1, Integer::sum);
            return;
        }
        aStats.merge("scenarios executing", 1, Integer::sum);
        OverlayDataTable primary = s.primaryTable();
        Map<String, Subject> subjects = aSubjects.getOrDefault(s.getCoreId(), Map.of()).get(pkgKey);
        if (primary == null || subjects == null)
        {
            aStats.merge("executing scenarios without a primary block", 1, Integer::sum);
            return;
        }
        String code = ScenarioRunner.engineDomainOf(primary, s.resolver()).toUpperCase(Locale.ROOT);
        String prefix = Objects
                .requireNonNullElse(DatasetIdentity.variableWildcardPrefix(primary, code), "");
        Rule spec = RuleSpecialiser.specialise(rule, primary, code);
        if (spec == null)
        {
            return;
        }
        Set<String> guaranteed = upper(FoldCapability.guaranteedPresent(rule, prefix));
        Set<String> columns = columnsOf(primary);
        if (rule.isSuppMergeEnabled())
        {
            columns.addAll(suppQualifiers(s, code));
        }
        String structure = isAdam(packageName(pkgKey)) ? structureOf(primary) : null;
        List<Rule> runs = List.of(spec);
        boolean template = WildcardExpander.isTemplate(spec);
        if (template)
        {
            ExpansionResult x = WildcardExpander.tryExpand(spec, primary.getMetaData());
            runs = x instanceof ExpansionResult.Expanded e ? e.rules() : List.of();
        }
        Map<String, Acc> accs = aAccs.get(s.getCoreId());
        Set<String> wildcards = wildcardNames(rule);
        // RV-WRFIX4 H-1: the committed register, never the file's own note
        Set<String> cited = aCited;
        String dsClass = isAdam(packageName(pkgKey)) ? null
                : scenarioClass(primary, aLegit.store(), packageName(pkgKey), code);
        List<Cover> mine = new ArrayList<>();
        for (Subject sub : subjects.values())
        {
            if (sub.kind() == Kind.CMP)
            {
                continue;
            }
            Acc acc = accs.get(sub.key());
            List<String> resolved = membersAt(sub, code, prefix);
            if (guaranteedAt(sub, resolved, guaranteed, code))
            {
                continue;
            }
            for (Rule run : runs)
            {
                List<String> concrete = resolved;
                if (sub.kind() == Kind.PAT)
                {
                    String c = concreteName(run, sub.subject(), wildcards);
                    if (c == null)
                    {
                        continue;
                    }
                    concrete = List.of(c);
                }
                State st = stateOf(sub, concrete, columns, s, prefix);
                if (st == null)
                {
                    continue;
                }
                Legit l = legitOf(aLegit, pkgKey, code, structure, concrete, sub.kind() == Kind.PAT,
                        st);
                if (l == Legit.UNDEFINED && st == State.PRESENT
                        && allCited(cited, concrete, code, primary.getMetaData().getName()))
                {
                    l = Legit.LEGIT; // the register cites the IG text permitting it (WR-FIX4 (aaa))
                }
                if ((l == Legit.REQUIRED || l == Legit.UNDEFINED)
                        && acc.where.getOrDefault(st, Map.of()).getOrDefault(Legit.TARGET, Set.of())
                                .contains(pkgKey + "|" + code))
                {
                    l = Legit.TARGET; // the shape the demand saw fire the rule (RC-Q1 (a+))
                }
                boolean live = live(sub, st, run, primary, prefix, concrete, s, dsClass);
                mine.add(new Cover(sub.rule(), sub.kind(), sub.subject(), st, aIn.file(), pkgKey,
                        code, l, live, s.getExpect().token()));
                if (sub.kind() != Kind.PAT || !template)
                {
                    break; // one state per scenario for a non-wildcard subject
                }
            }
        }
        // RC-Q1 (a), I6: the scenario is a legitimate shape for a route only when every OTHER
        // subject's state in it is legitimate (FOLD-CENFIX M2; RouteScenarioWriter.vectorProblems)
        Set<String> illegit = new TreeSet<>();
        mine.stream().filter(c -> c.legit() != Legit.LEGIT && c.legit() != Legit.UNKNOWN)
                .forEach(c -> illegit.add(c.kind() + "|" + c.subject()));
        for (Cover c : mine)
        {
            String key = c.kind() + "|" + c.subject();
            boolean shape = illegit.stream().allMatch(key::equals);
            Cover cv = new Cover(c.rule(), c.kind(), c.subject(), c.state(), c.file(), c.pkg(),
                    c.dataset(), c.legit(), c.live(), c.verdict(), shape);
            aCovers.add(cv);
            Acc acc = accs.get(key);
            (c.state() == State.PRESENT ? acc.presentCovers : acc.absentCovers).add(cv);
        }
    }


    /**
     * The concrete column an expansion bound a wildcard name to: the expanded rule's read and
     * presence names matched back to the pattern.
     */
    static @Nullable String concreteName(Rule aExpanded, String aWildcard, Set<String> aAll)
    {
        Set<String> names = new LinkedHashSet<>();
        Set<String> computed = new LinkedHashSet<>();
        List<Expr> walked = new ArrayList<>(PresenceFold.roots(aExpanded));
        if (aExpanded.getCompiledBindings() != null)
        {
            aExpanded.getCompiledBindings().forEach(b -> walked.add(b.expression()));
        }
        for (Expr e : walked)
        {
            names.addAll(FoldCapability.readColumnNames(e));
            presenceWalk(e, names, computed);
        }
        for (String n : names)
        {
            String b = bare(n);
            if (matches(aWildcard, b) && aAll.stream().noneMatch(o -> !o.equals(aWildcard)
                    && matches(o, b) && specificity(o) > specificity(aWildcard)))
            {
                return b.toUpperCase(Locale.ROOT);
            }
        }
        return null;
    }


    private static int specificity(String aWildcard)
    {
        return aWildcard.replaceAll("xx|zz|y|w|\\*", "").length();
    }


    /** The state of a subject in a scenario, or null when it has none there. */
    static @Nullable State stateOf(Subject aSub, List<String> aConcrete, Set<String> aColumns,
            RuleTestScenario aScenario, String aPrefix)
    {
        return switch (aSub.kind())
        {
        case DOT -> blockState(aConcrete.getFirst(), aScenario);
        case AON ->
        {
            int present = 0;
            for (String m : aConcrete)
            {
                ScopeVariableEntry q = ScopeVariableEntry.parse(m);
                if (q.isQualified() && q.qualifier() != null
                        && foreignColumns(aScenario, q.qualifier()) == null)
                {
                    yield null; // no block of the member's dataset: dataset presence, no state
                }
                if (has(m, aColumns, aScenario))
                {
                    present++;
                }
            }
            yield present == aConcrete.size() ? State.PRESENT : present == 0 ? State.ABSENT : null;
        }
        case ANY ->
        {
            boolean here = has(aConcrete.getFirst(), aColumns, aScenario);
            if (!here)
            {
                yield State.ABSENT;
            }
            if (!aSub.unread())
            {
                yield State.PRESENT;
            }
            // I5: an unread member's PRESENT state is live only as the sole present member of at
            // least one of its groups (dropping it then turns the run into a skip)
            for (List<String> g : aSub.groups())
            {
                boolean alone = true;
                for (String m : resolve(g, aPrefix))
                {
                    if (!m.equalsIgnoreCase(aConcrete.getFirst()) && has(m, aColumns, aScenario))
                    {
                        alone = false;
                    }
                }
                if (alone)
                {
                    yield State.PRESENT;
                }
            }
            yield null;
        }
        default ->
        {
            // a foreign reader's column away from its own dataset: its block, as a DOT (CEN-FIX)
            if (aSub.foreign() != null && aConcrete.getFirst().indexOf('.') > 0)
            {
                yield blockState(aConcrete.getFirst(), aScenario);
            }
            yield has(aConcrete.getFirst(), aColumns, aScenario) ? State.PRESENT : State.ABSENT;
        }
        };
    }


    /** A qualified column's state in its block; no block of that dataset: no state. */
    private static @Nullable State blockState(String aQualified, RuleTestScenario aScenario)
    {
        ScopeVariableEntry e = ScopeVariableEntry.parse(aQualified);
        Set<String> foreign = foreignColumns(aScenario, Objects.requireNonNull(e.qualifier()));
        if (foreign == null)
        {
            return null;
        }
        return foreign.contains(e.variable().toUpperCase(Locale.ROOT)) ? State.PRESENT
                : State.ABSENT;
    }


    private static boolean has(String aName, Set<String> aColumns, RuleTestScenario aScenario)
    {
        ScopeVariableEntry e = ScopeVariableEntry.parse(aName);
        if (e.isQualified() && e.qualifier() != null)
        {
            Set<String> f = foreignColumns(aScenario, e.qualifier());
            return f != null && f.contains(e.variable().toUpperCase(Locale.ROOT));
        }
        return aColumns.contains(aName.toUpperCase(Locale.ROOT));
    }


    private static @Nullable Set<String> foreignColumns(RuleTestScenario aScenario, String aDataset)
    {
        for (OverlayDataTable t : aScenario.getDatasets())
        {
            if (aDataset.equalsIgnoreCase(t.getMetaData().getName()))
            {
                return columnsOf(t);
            }
        }
        return null;
    }


    static Set<String> columnsOf(IDataTable aTable)
    {
        Set<String> out = new TreeSet<>();
        for (int i = 0; i < aTable.getMetaData().getColumnCount(); i++)
        {
            out.add(aTable.getMetaData().getColumn(i).getName().toUpperCase(Locale.ROOT));
        }
        return out;
    }


    /** The qualifiers a scenario's SUPP block delivers to the primary (QNAM values). */
    private static Set<String> suppQualifiers(RuleTestScenario aScenario, String aCode)
    {
        Set<String> out = new TreeSet<>();
        for (OverlayDataTable t : aScenario.getDatasets())
        {
            String n = t.getMetaData().getName().toUpperCase(Locale.ROOT);
            if (!n.equals("SUPP" + aCode) && !n.equals("SUPPQUAL"))
            {
                continue;
            }
            int q = -1;
            for (int i = 0; i < t.getMetaData().getColumnCount(); i++)
            {
                if ("QNAM".equalsIgnoreCase(t.getMetaData().getColumn(i).getName()))
                {
                    q = i;
                }
            }
            if (q < 0)
            {
                continue;
            }
            for (long r = 0; r < t.getRowCount(); r++)
            {
                Object v = t.getValue(r, q);
                if (v != null && !v.toString().isBlank())
                {
                    out.add(v.toString().trim().toUpperCase(Locale.ROOT));
                }
            }
        }
        return out;
    }


    private static @Nullable String structureOf(OverlayDataTable aPrimary)
    {
        String declared = ScenarioDeclaredScopeProvider.effectiveDeclaredStructure(aPrimary);
        List<String> structures = declared != null
                ? AdamDataStructureDetector.structureSet(declared)
                : AdamStructureContext.detectAll(aPrimary.getMetaData(), null, null);
        return structures.isEmpty() || AdamDataStructureDetector.OTHER.equals(structures.getFirst())
                ? null
                : structures.getFirst();
    }

    // ---- liveness (I5) ------------------------------------------------------------------------


    /**
     * Whether a state is live in a scenario (I5): a {@code DOT} subject and an unread gate subject
     * are live by the stated exceptions — and so is a foreign reader's column read in the run's
     * block of its dataset ({@code DS.X} at a dataset other than DS: the census context models no
     * foreign block, the DOT exception's own reason; CEN-FIX); every other subject is folded on the
     * roots the scenario's run level evaluates, the scenario's primary columns with their own
     * values, the subject as it is and flipped.
     */
    static boolean live(Subject aSub, State aState, Rule aRun, IDataTable aPrimary, String aPrefix,
            List<String> aConcrete, RuleTestScenario aScenario)
    {
        return live(aSub, aState, aRun, aPrimary, aPrefix, aConcrete, aScenario, null);
    }


    /**
     * {@link #live(Subject, State, Rule, IDataTable, String, List, RuleTestScenario)} with the
     * scenario's dataset class ({@code ds_class()}, FOLD-CENFIX M1), or {@code null} when nothing
     * places the dataset (the leaf then stands in).
     */
    static boolean live(Subject aSub, State aState, Rule aRun, IDataTable aPrimary, String aPrefix,
            List<String> aConcrete, RuleTestScenario aScenario, @Nullable String aClass)
    {
        if (aSub.kind() == Kind.DOT || aSub.unread())
        {
            return true;
        }
        List<Expr> roots = rootsAt(aRun, aScenario.getRunLevel());
        if (roots.isEmpty())
        {
            return true; // zero roots: live, never masked (RV-RC M3)
        }
        Set<String> local = new TreeSet<>();
        aConcrete.stream().filter(m -> m.indexOf('.') < 0)
                .forEach(m -> local.add(m.toUpperCase(Locale.ROOT)));
        if (local.isEmpty())
        {
            return true;
        }
        Set<String> supplied = suppliedForeign(aScenario);
        Set<String> inventory = inventory(aScenario, aPrimary);
        List<Expr> decided = roots.stream()
                .map(r -> withClass(scenarioFacts(r, supplied, inventory), aClass)).toList();
        List<List<Verdict>> variants = new ArrayList<>();
        variants.add(scenarioFolds(aRun, decided, table(aPrimary, Set.of(), Set.of(), false),
                aPrefix, supplied));
        if (aState == State.PRESENT)
        {
            variants.add(scenarioFolds(aRun, decided, table(aPrimary, local, Set.of(), false),
                    aPrefix, supplied));
        }
        else
        {
            variants.add(scenarioFolds(aRun, decided, table(aPrimary, Set.of(), local, false),
                    aPrefix, supplied));
            variants.add(scenarioFolds(aRun, decided, table(aPrimary, Set.of(), local, true),
                    aPrefix, supplied));
        }
        return !PresenceFold.masked(variants);
    }


    /** {@code Q.X} for every column X of every block Q of the scenario, upper case. */
    static Set<String> suppliedForeign(RuleTestScenario aScenario)
    {
        Set<String> out = new TreeSet<>();
        for (OverlayDataTable t : aScenario.getDatasets())
        {
            String q = t.getMetaData().getName().toUpperCase(Locale.ROOT);
            columnsOf(t).forEach(c -> out.add(q + "." + c));
        }
        return out;
    }


    /** Whether a leaf reads a supplied foreign column. */
    static boolean readsSupplied(Expr aLeaf, Set<String> aSupplied)
    {
        for (String n : FoldCapability.readColumnNames(aLeaf))
        {
            if (n.indexOf('.') > 0 && aSupplied.contains(n.toUpperCase(Locale.ROOT)))
            {
                return true;
            }
        }
        return false;
    }

    /**
     * The library facts a provider-less census context folds to a definite value it cannot know
     * (the dataset's class, subclass, structure, label, standard membership): such a leaf stands
     * in, as the library gates do (F11, CL-TS MED-2 of the message plan; CEN-FIX, the
     * {@code COREJ-SDTM-0480} {@code ds_class()} shape). {@code ds_name()} / {@code ds_domain()}
     * are the census table's own name and DOMAIN column, so they stay.
     */
    static final Set<String> PROVIDER_FACT_CALLS = Set.of("ds_class", "ds_subclass", "ds_structure",
            "ds_label", "ds_is_nonstandard");

    /** The scenario's dataset inventory: the evaluated dataset and every block, upper case. */
    static Set<String> inventory(RuleTestScenario aScenario, IDataTable aPrimary)
    {
        Set<String> out = new TreeSet<>();
        out.add(aPrimary.getMetaData().getName().toUpperCase(Locale.ROOT));
        aScenario.getDatasets()
                .forEach(t -> out.add(t.getMetaData().getName().toUpperCase(Locale.ROOT)));
        return out;
    }


    /**
     * A root with the scenario's own dataset facts decided (CEN-FIX): {@code ds_exists(DS)} is the
     * scenario's inventory and {@code var_exists(DS.X)} its DS block's columns — facts the census
     * context, which holds the evaluated dataset alone, folded FALSE always (the
     * {@code COREJ-SDTM-0475} / {@code 0583} and {@code FDA-SD1340} shapes). A computed name is
     * left to the fold.
     */
    static Expr scenarioFacts(Expr aRoot, Set<String> aSupplied, Set<String> aInventory)
    {
        return switch (aRoot)
        {
        case Expr.And a -> new Expr.And(
                a.parts().stream().map(p -> scenarioFacts(p, aSupplied, aInventory)).toList());
        case Expr.Or o -> new Expr.Or(
                o.parts().stream().map(p -> scenarioFacts(p, aSupplied, aInventory)).toList());
        case Expr.Not n -> new Expr.Not(scenarioFacts(n.inner(), aSupplied, aInventory));
        case Expr.Call c when BroadcastFold.isExistsCall(c) ->
        {
            String name = existsName(c.args().getFirst());
            if (name == null || name.contains("${"))
            {
                yield aRoot;
            }
            String upper = name.toUpperCase(Locale.ROOT);
            if ("ds_exists".equals(c.name()))
            {
                yield PresenceFold.constant(aInventory.contains(upper));
            }
            yield upper.indexOf('.') > 0 ? PresenceFold.constant(aSupplied.contains(upper)) : aRoot;
        }
        default -> aRoot;
        };
    }


    private static @Nullable String existsName(Expr aArg)
    {
        return switch (aArg)
        {
        case Expr.Lit lit when lit.value() instanceof String s -> s;
        case Expr.Ref r when r.kind() != OperandKind.OPERATION_REF
                && r.kind() != OperandKind.BUILTIN -> r.name();
        default -> null;
        };
    }


    /**
     * The expression with every {@code ds_class()} / {@code ds_class("DATA")} call replaced by the
     * scenario's class literal (FOLD-CENFIX M1: decided per scenario, as {@code ds_exists} is);
     * with no class the call stays and stands in ({@link #PROVIDER_FACT_CALLS}).
     */
    static Expr withClass(Expr aExpr, @Nullable String aClass)
    {
        if (aClass == null)
        {
            return aExpr;
        }
        return switch (aExpr)
        {
        case Expr.Call c when "ds_class".equals(c.name()) && c.kwargs().isEmpty()
                && (c.args().isEmpty()
                        || (c.args().size() == 1 && c.args().getFirst() instanceof Expr.Lit l
                                && "DATA".equals(l.value()))) -> new Expr.Lit(Expr.LitKind.STRING,
                                        aClass.toUpperCase(Locale.ROOT));
        case Expr.Call c ->
        {
            Map<String, Expr> kw = new LinkedHashMap<>();
            c.kwargs().forEach((k, v) -> kw.put(k, withClass(v, aClass)));
            yield new Expr.Call(c.name(), c.args().stream().map(a -> withClass(a, aClass)).toList(),
                    kw);
        }
        case Expr.Binary b -> new Expr.Binary(b.op(), withClass(b.left(), aClass),
                withClass(b.right(), aClass));
        case Expr.Not n -> new Expr.Not(withClass(n.inner(), aClass));
        case Expr.And a -> new Expr.And(a.parts().stream().map(p -> withClass(p, aClass)).toList());
        case Expr.Or o -> new Expr.Or(o.parts().stream().map(p -> withClass(p, aClass)).toList());
        default -> aExpr;
        };
    }


    /**
     * The scenario's dataset class, as the harness's {@code ds_class("DATA")} reads it where the
     * census can know it: the {@code class=} declaration, else the store's class of the dataset at
     * the scenario's package, else (an AP-- dataset) its parent's (SDTMIG-AP 1.0 p6 l17-18); null
     * when none places it.
     */
    static @Nullable String scenarioClass(OverlayDataTable aPrimary, Store aStore, String aPkg,
            String aCode)
    {
        String declared = ScenarioDeclaredScopeProvider.declaredClass(aPrimary);
        if (declared != null)
        {
            return declared;
        }
        return datasetClass(aStore, aPkg, aCode);
    }


    /** Whether a leaf calls a library fact the census context cannot serve. */
    static boolean readsProviderFact(Expr aExpr)
    {
        return switch (aExpr)
        {
        case Expr.Call c -> PROVIDER_FACT_CALLS.contains(c.name())
                || c.args().stream().anyMatch(RouteCoverageCensus::readsProviderFact)
                || c.kwargs().values().stream().anyMatch(RouteCoverageCensus::readsProviderFact);
        case Expr.Binary b -> readsProviderFact(b.left()) || readsProviderFact(b.right());
        case Expr.Not n -> readsProviderFact(n.inner());
        case Expr.And a -> a.parts().stream().anyMatch(RouteCoverageCensus::readsProviderFact);
        case Expr.Or o -> o.parts().stream().anyMatch(RouteCoverageCensus::readsProviderFact);
        case Expr.Lit lit when lit.value() instanceof List<?> items -> items.stream()
                .anyMatch(i -> i instanceof Expr e && readsProviderFact(e));
        default -> false;
        };
    }


    /**
     * {@link #folds} for a scenario's state (I5): its roots already carry the scenario's dataset
     * facts ({@link #scenarioFacts}); a library fact stands in too ({@link #PROVIDER_FACT_CALLS}).
     */
    private static List<Verdict> scenarioFolds(Rule aSpec, List<Expr> aRoots, IDataTable aTable,
            String aPrefix, Set<String> aSupplied)
    {
        return folds(aSpec, aRoots.stream()
                .map(r -> PresenceFold.standIn(r, RouteCoverageCensus::readsProviderFact)).toList(),
                aTable, aPrefix, aSupplied);
    }


    /** The Check roots a run level evaluates ({@code RuleRunner}: level ≤ threshold). */
    static List<Expr> rootsAt(Rule aSpec, @Nullable Severity aRunLevel)
    {
        Map<Severity, Expr> levels = aSpec.getCheckLevelExprs();
        if (levels == null)
        {
            return PresenceFold.roots(aSpec);
        }
        Severity threshold = aRunLevel == null ? Severity.WARNING : aRunLevel;
        List<Expr> out = new ArrayList<>();
        levels.forEach((level, e) ->
        {
            if (level.compareTo(threshold) <= 0)
            {
                out.add(e);
            }
        });
        return out;
    }


    /**
     * The roots folded on one census table: every leaf the context cannot decide stands in
     * ({@link PresenceFold#standIn}: a library gate, a binding read, a failing fold) — and a leaf
     * reading a foreign column {@code Q.X} the scenario supplies (block {@code Q} carrying
     * {@code X}): the census context joins only the gate's qualified columns
     * ({@link FoldCapability#censusContext}), so it would read the supplied column absent and
     * decide the leaf; one the scenario does not supply reads the not-supplied value, as the run.
     */
    private static List<Verdict> folds(Rule aSpec, List<Expr> aRoots, IDataTable aTable,
            String aPrefix, Set<String> aSupplied)
    {
        EvaluationContext ctx = PresenceFold.context(aSpec, aTable, aPrefix);
        List<Verdict> out = new ArrayList<>();
        for (Expr root : aRoots)
        {
            Verdict v;
            try
            {
                Expr r = PresenceFold.standIn(root, leaf -> readsSupplied(leaf, aSupplied)
                        || PresenceFold.foldFails(leaf, ctx));
                v = BroadcastFold.fold(r, ctx, false, false);
            }
            catch (RuntimeException e)
            {
                v = Verdict.UNKNOWN; // a leaf the census context cannot decide
            }
            out.add(v);
        }
        return out;
    }


    /**
     * A census table over the scenario's primary: its columns with their own values, minus
     * {@code aDrop}, plus {@code aAdd} (all blank, or non-blank), plus the stand-in.
     */
    static IDataTable table(IDataTable aPrimary, Set<String> aDrop, Set<String> aAdd,
            boolean aAddNonBlank)
    {
        int rows = (int) Math.max(MIN_ROWS, aPrimary.getRowCount());
        MockTable t = PresenceFold.table(aPrimary.getMetaData().getName(), rows);
        for (int c = 0; c < aPrimary.getMetaData().getColumnCount(); c++)
        {
            String name = aPrimary.getMetaData().getColumn(c).getName();
            if (aDrop.contains(name.toUpperCase(Locale.ROOT))
                    || PresenceFold.STAND_IN.equalsIgnoreCase(name))
            {
                continue;
            }
            String[] cells = new String[rows];
            for (int r = 0; r < rows; r++)
            {
                Object v = r < aPrimary.getRowCount() ? aPrimary.getValue(r, c) : null;
                cells[r] = v == null ? "" : v.toString();
            }
            t.col(name, cells);
        }
        for (String a : aAdd)
        {
            String[] cells = new String[rows];
            java.util.Arrays.fill(cells, aAddNonBlank ? "a" : "");
            t.col(a, cells);
        }
        return t.build();
    }

    // ---- the tree -----------------------------------------------------------------------------


    /**
     * Every scenario under the suites root ({@code Files.walk}, the factories' own filter: a
     * {@code .cdt} file with the shebang), its family the first path segment.
     *
     * @param aRoot
     *            the {@code ruletestsuites/} root
     * @param aFailures
     *            receives {@code file: reason} for a file that does not parse
     * @return the scenarios, sorted by path
     * @throws IOException
     *             when the tree cannot be walked
     */
    public static List<ScenarioIn> scenarios(Path aRoot, List<String> aFailures) throws IOException
    {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(aRoot))
        {
            files = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".cdt")).sorted().toList();
        }
        List<ScenarioIn> out = new ArrayList<>();
        for (Path p : files)
        {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            if (!RuleTestCdt.hasShebang(text))
            {
                continue;
            }
            String rel = aRoot.relativize(p).toString().replace('\\', '/');
            try
            {
                out.add(new ScenarioIn(rel.substring(0, rel.indexOf('/')), rel,
                        RuleTestCdt.load(p)));
            }
            catch (IOException | RuntimeException e)
            {
                aFailures.add(rel + ": " + e.getMessage());
            }
        }
        return out;
    }


    /**
     * The model exception list.
     *
     * @param aFile
     *            {@code route-model-exceptions.tsv}
     * @return the rows (header and blank lines skipped)
     * @throws IOException
     *             when it cannot be read
     */
    public static List<ModelExclusion> exceptions(Path aFile) throws IOException
    {
        List<ModelExclusion> out = new ArrayList<>();
        if (!Files.exists(aFile))
        {
            return out;
        }
        for (String line : Files.readAllLines(aFile, StandardCharsets.UTF_8))
        {
            if (line.isBlank() || line.startsWith("#") || line.startsWith("product\t"))
            {
                continue;
            }
            String[] c = line.split("\t", -1);
            out.add(new ModelExclusion(c[0], c[1], c[2], c.length > 3 ? c[3] : ""));
        }
        return out;
    }


    /**
     * The structure supplement.
     *
     * @param aFile
     *            {@code route-structure-supplement.tsv}
     * @return the rows ({@code #} comments, the header and blank lines skipped)
     * @throws IOException
     *             when it cannot be read
     */
    public static List<Supplement> supplement(Path aFile) throws IOException
    {
        List<Supplement> out = new ArrayList<>();
        if (!Files.exists(aFile))
        {
            // loud (RV-RCW2 L5): a moved or renamed supplement would otherwise run the census
            // and the RC-C11 pass silently without it
            throw new IllegalStateException("no structure supplement at " + aFile
                    + " - the census reads it on every run (ADaM supplement ruling (a))");
        }
        for (String line : Files.readAllLines(aFile, StandardCharsets.UTF_8))
        {
            if (line.isBlank() || line.startsWith("#") || line.startsWith("product\t"))
            {
                continue;
            }
            String[] c = line.split("\t", -1);
            if (c.length != 5)
            {
                throw new IllegalArgumentException(
                        aFile + ": a supplement row has " + c.length + " fields, 5 owed: " + line);
            }
            out.add(new Supplement(c[0], c[1], c[2], c[3], c[4]));
        }
        return out;
    }


    /**
     * The supplement rows the store makes dead: an SDTM / SEND row whose dataset the store lists,
     * an ADaM row whose structure the store serves a Required list for — the supplement only fills
     * what the store lacks, so such a row is never read and must go.
     *
     * @param aStore
     *            the store view
     * @param aRows
     *            the supplement
     * @return the dead rows, in input order
     */
    public static List<Supplement> shadowed(Store aStore, List<Supplement> aRows)
    {
        List<Supplement> out = new ArrayList<>();
        for (Supplement r : aRows)
        {
            String pkg = packageName(r.product());
            String scope = r.scope().toUpperCase(Locale.ROOT);
            boolean dead = isAdam(pkg) ? aStore.adamRequired(pkg, scope) != null
                    : !scope.endsWith("--") && aStore.library(pkg).known()
                            && aStore.library(pkg).defines(scope);
            if (dead)
            {
                out.add(r);
            }
        }
        return out;
    }


    /** The store view over our metadata store ({@link MetadataStoreFixture}). */
    public static Store storeView()
    {
        Function<String, Library> libraries = ReachClassifier.storeLibraries();
        StoreMetadataProviderFactory factory = MetadataStoreFixture.factory().orElseThrow(
                () -> new IllegalStateException("no metadata store: set CDISC_PICKLE_CACHE_DIR"));
        Map<String, Optional<MetadataProvider>> adam = new TreeMap<>();
        Map<String, Optional<MetadataProvider>> typed = new TreeMap<>();
        return new Store()
        {

            @Override
            public Library library(String aPackageName)
            {
                return libraries.apply(aPackageName);
            }


            @Override
            public @Nullable List<String> adamRequired(String aPackageName, String aStructure)
            {
                String version = aPackageName.substring(aPackageName.lastIndexOf(' ') + 1)
                        .replace('.', '-');
                Optional<MetadataProvider> p = adam.computeIfAbsent(version,
                        v -> factory.forAdam("adamig", v, List.of(), List.of(), List.of()));
                return p.map(x -> x.getRequiredVariablesForStructure(aStructure, List.of()))
                        .orElse(null);
            }


            @Override
            public Optional<MetadataProvider> provider(LibraryRef aRef)
            {
                return ScenarioLibraryResolver.resolve(aRef, factory);
            }


            @Override
            public Map<String, String> instrumentTerms(String aPackageName,
                    List<String> aCtPackages, String aQrsClass, String aRole, String aCategory)
            {
                int space = aPackageName.lastIndexOf(' ');
                if (space < 0 || aCtPackages.isEmpty())
                {
                    return Map.of();
                }
                String name = aPackageName.substring(0, space).toLowerCase(Locale.ROOT);
                String version = aPackageName.substring(space + 1).replace('.', '-');
                Map<String, String> out = new TreeMap<>();
                factory.forSdtm(name, version, aCtPackages)
                        .ifPresent(p -> p.getCodelistsOfInstrument(aQrsClass, aRole, aCategory)
                                .forEach(l -> l.getEntries().forEach(
                                        e -> out.put(e.getCodeValue(), e.getDecodeValue()))));
                return out;
            }


            @Override
            public List<String> ctPackages()
            {
                MetadataStore store = openStore();
                return store == null ? List.of() : store.heldCtPackageIds();
            }


            @Override
            public List<String> keyVariables(String aPackageName, String aDataset)
            {
                Optional<MetadataProvider> p = typed.computeIfAbsent(aPackageName,
                        n -> typedProvider(factory, n));
                return p.map(x -> x.getKeyVariables(aDataset)).orElse(List.of()).stream()
                        .map(k -> k.toUpperCase(Locale.ROOT)).toList();
            }


            @Override
            // the store is opened once per JVM and stays open, read-only (openStore)
            @SuppressWarnings("PMD.CloseResource")
            public @Nullable Map<String, Set<String>> codelistTerms(String aPackageName,
                    String aDataset, String aVariable, List<String> aCtPackages)
            {
                MetadataStore store = openStore();
                if (store == null)
                {
                    return null;
                }
                int space = aPackageName.lastIndexOf(' ');
                if (space < 0)
                {
                    return null;
                }
                List<String> codes = StoreLibraryProvider.over(store).variableCodelistCCodes(
                        aPackageName.substring(0, space), aPackageName.substring(space + 1),
                        aDataset, aVariable);
                if (codes.isEmpty())
                {
                    // the library provider serves SDTMIG / SENDIG only; an ADaM structure's
                    // variables and a CDASH domain's fields carry their codelistIds in the
                    // product itself (WR-FIX3: ADaMIG 1.3 ADSL.AGEU -> C66781)
                    codes = productCodelists(store, aPackageName, aDataset, aVariable);
                }
                Map<String, Set<String>> out = new TreeMap<>();
                StoreCtProvider ct = aCtPackages.isEmpty() ? null
                        : StoreCtProvider.of(store, aCtPackages);
                for (String c : codes)
                {
                    Set<String> terms = new TreeSet<>();
                    if (ct != null)
                    {
                        ct.codelistByCCode(c)
                                .ifPresent(l -> terms.addAll(l.termsBySubmissionValue().keySet()));
                    }
                    out.put(c, terms);
                }
                return out;
            }


            @Override
            // the store is opened once per JVM and stays open, read-only (openStore)
            @SuppressWarnings("PMD.CloseResource")
            public @Nullable String dataType(String aPackageName, String aDataset, String aVariable)
            {
                Optional<MetadataProvider> p = typed.computeIfAbsent(aPackageName,
                        n -> typedProvider(factory, n));
                String t = p
                        .map(x -> x.getVariableMetadata(aDataset, aVariable).get("simpleDatatype"))
                        .orElse(null);
                if (t == null)
                {
                    // WR-FIX4 (bbb): an ADaM BDS / OCCDS variable (APERIOD) or a CDASH field the
                    // provider answers no type for - the product's own simpleDatatype, so a TOGGLE
                    // flip and a BUILD type the column alike
                    MetadataStore store = openStore();
                    t = store == null ? null
                            : productDatatype(store, aPackageName, aDataset, aVariable);
                }
                return t;
            }
        };
    }


    /**
     * The codelistIds of an ADaM variable (the structure named as the dataset, else the first
     * structure carrying it) or of a CDASH field (the domain named as the dataset) at a package.
     */
    static List<String> productCodelists(MetadataStore aStore, String aPackageName, String aDataset,
            String aVariable)
    {
        int space = aPackageName.lastIndexOf(' ');
        String name = aPackageName.substring(0, space).toLowerCase(Locale.ROOT);
        String version = aPackageName.substring(space + 1).replace('.', '-');
        String key = name.startsWith("adam") ? "standards/adam/" + name + "-" + version
                : name.startsWith("cdash") ? "standards/" + name + "/" + version : null;
        Optional<StoredProduct> product = key == null ? Optional.empty() : aStore.product(key);
        if (product.isEmpty())
        {
            return List.of();
        }
        List<String> first = null;
        for (StoredDataStructure d : product.get().dataStructures())
        {
            for (StoredVariableSet vs : d.variableSets())
            {
                for (StoredVariable v : vs.variables())
                {
                    if (aVariable.equalsIgnoreCase(v.name()) && v.codelistIds() != null)
                    {
                        if (aDataset.equalsIgnoreCase(d.name()))
                        {
                            return v.codelistIds();
                        }
                        first = first == null ? v.codelistIds() : first;
                    }
                }
            }
        }
        for (StoredClass c : product.get().classes())
        {
            for (StoredDomain d : c.domains())
            {
                if (!aDataset.equalsIgnoreCase(d.name()))
                {
                    continue;
                }
                for (StoredField f : d.fields())
                {
                    if (aVariable.equalsIgnoreCase(f.name()) && f.codelistIds() != null)
                    {
                        return f.codelistIds();
                    }
                }
            }
        }
        return first == null ? List.of() : first;
    }


    /**
     * The simpleDatatype of an ADaM variable (the structure named as the dataset, else the first
     * structure carrying it) or a CDASH field (the domain named as the dataset) at a package.
     */
    static @Nullable String productDatatype(MetadataStore aStore, String aPackageName,
            String aDataset, String aVariable)
    {
        int space = aPackageName.lastIndexOf(' ');
        if (space < 0)
        {
            return null;
        }
        String name = aPackageName.substring(0, space).toLowerCase(Locale.ROOT);
        String version = aPackageName.substring(space + 1).replace('.', '-');
        String key = name.startsWith("adam") ? "standards/adam/" + name + "-" + version
                : name.startsWith("cdash") ? "standards/" + name + "/" + version : null;
        Optional<StoredProduct> product = key == null ? Optional.empty() : aStore.product(key);
        if (product.isEmpty())
        {
            return null;
        }
        String first = null;
        for (StoredDataStructure d : product.get().dataStructures())
        {
            for (StoredVariableSet vs : d.variableSets())
            {
                for (StoredVariable v : vs.variables())
                {
                    if (aVariable.equalsIgnoreCase(v.name()) && v.simpleDatatype() != null)
                    {
                        if (aDataset.equalsIgnoreCase(d.name()))
                        {
                            return v.simpleDatatype();
                        }
                        first = first == null ? v.simpleDatatype() : first;
                    }
                }
            }
        }
        for (StoredClass c : product.get().classes())
        {
            for (StoredDomain d : c.domains())
            {
                if (!aDataset.equalsIgnoreCase(d.name()))
                {
                    continue;
                }
                for (StoredField f : d.fields())
                {
                    if (aVariable.equalsIgnoreCase(f.name()) && f.simpleDatatype() != null)
                    {
                        return f.simpleDatatype();
                    }
                }
            }
        }
        return first;
    }

    /** The committed register of IG-cited columns (internal-only: the twin has none). */
    public static final String CITED_REGISTER = "registers/route-cited-columns.tsv";

    /**
     * One row of the cited-column register (RV-WRFIX4 H-1): a column the IG text permits, made
     * legitimate in one file - the file (relative to the suites root), the column {@code DS.COL},
     * the document and version of the text layer, the page and line(s), and the cited lines as the
     * layer prints them (joined by a space). A docs-required guard verifies every row.
     *
     * @param file
     *            the scenario, relative to the suites root
     * @param column
     *            {@code DS.COL}, upper case
     * @param document
     *            the text layer's document ({@code SDTMIG})
     * @param version
     *            its version ({@code 3.4})
     * @param page
     *            the page
     * @param from
     *            the first line
     * @param to
     *            the last line
     * @param quote
     *            the cited lines
     */
    public record CitedColumn(String file, String column, String document, String version, int page,
            int from, int to, String quote)
    {

        /** The reference as {@code --add-col} spells it: {@code DOC/VER:page:line[-line]}. */
        public String ref()
        {
            return document + "/" + version + ":" + page + ":" + from
                    + (to == from ? "" : "-" + to);
        }


        /** The register row. */
        public String tsv()
        {
            return String.join("\t", file, column, document + "/" + version,
                    page + ":" + from + (to == from ? "" : "-" + to), quote);
        }


        /**
         * A citation parsed from {@code --add-col <DS>.<COL>=<DOC>/<VER>:<page>:<line>[-<line>]},
         * its quote empty.
         *
         * @param aFile
         *            the scenario
         * @param aColumn
         *            {@code DS.COL}
         * @param aRef
         *            the reference
         * @return the row
         */
        public static CitedColumn parse(String aFile, String aColumn, String aRef)
        {
            Matcher m = Pattern.compile("^([^:]+)/([^:/]+):p?(\\d+):(\\d+)(?:-(\\d+))?$")
                    .matcher(aRef.trim());
            if (!m.matches() || aColumn.indexOf('.') <= 0)
            {
                throw new IllegalArgumentException("a citation is <DS>.<COL>=<DOC>/<VER>:<page>:"
                        + "<line>[-<line>], got " + aColumn + "=" + aRef);
            }
            int from = Integer.parseInt(m.group(4));
            return new CitedColumn(aFile, aColumn.toUpperCase(Locale.ROOT), m.group(1), m.group(2),
                    Integer.parseInt(m.group(3)), from,
                    m.group(5) == null ? from : Integer.parseInt(m.group(5)), "");
        }


        /** The same row with its quote. */
        public CitedColumn withQuote(String aQuote)
        {
            return new CitedColumn(file, column, document, version, page, from, to, aQuote);
        }
    }

    /**
     * The register's rows; none when the file is absent (the twin). A comment ({@code #}) and the
     * header are skipped; a malformed row is an error.
     *
     * @param aFile
     *            the register
     * @return its rows
     * @throws IOException
     *             when it cannot be read
     */
    public static List<CitedColumn> citedColumns(Path aFile) throws IOException
    {
        List<CitedColumn> out = new ArrayList<>();
        if (!Files.isRegularFile(aFile))
        {
            return out;
        }
        for (String l : Files.readAllLines(aFile, StandardCharsets.UTF_8))
        {
            if (l.isBlank() || l.startsWith("#") || l.startsWith("file\t"))
            {
                continue;
            }
            String[] f = l.split("\t", -1);
            if (f.length != 5)
            {
                throw new IllegalArgumentException(aFile + ": a row has 5 fields: " + l);
            }
            out.add(CitedColumn.parse(f[0], f[1], f[2] + ":" + f[3]).withQuote(f[4]));
        }
        return out;
    }


    /** The cited {@code DS.COL} names by file. */
    static Map<String, Set<String>> citedByFile(List<CitedColumn> aRows)
    {
        Map<String, Set<String>> out = new TreeMap<>();
        aRows.forEach(r -> out.computeIfAbsent(r.file(), k -> new TreeSet<>()).add(r.column()));
        return out;
    }

    /**
     * One text layer: {@code page:line} to text, and its section map (title, first and last
     * page:line) where one exists.
     *
     * @param lines
     *            {@code page:line} to text
     * @param sections
     *            {@code {title, page, line, end_page, end_line}} rows
     */
    public record Layer(Map<String, String> lines, List<String[]> sections)
    {
    }

    /**
     * A layer of {@code <root>/text-layers/<doc>/<ver>.tsv} (and its {@code .sections.tsv}), or
     * null when the layer file is absent.
     *
     * @param aRoot
     *            the cdisc-docs root
     * @param aDocument
     *            the document
     * @param aVersion
     *            the version
     * @return the layer, or null
     */
    public static @Nullable Layer layer(Path aRoot, String aDocument, String aVersion)
    {
        Path dir = aRoot.resolve("text-layers").resolve(aDocument);
        Path file = dir.resolve(aVersion + ".tsv");
        if (!Files.isRegularFile(file))
        {
            return null;
        }
        try
        {
            Map<String, String> lines = new java.util.HashMap<>();
            for (String l : Files.readAllLines(file, StandardCharsets.UTF_8))
            {
                String[] f = l.split("\t", 3);
                if (f.length == 3)
                {
                    lines.put(f[0] + ":" + f[1], f[2]);
                }
            }
            List<String[]> sections = new ArrayList<>();
            Path sec = dir.resolve(aVersion + ".sections.tsv");
            if (Files.isRegularFile(sec))
            {
                for (String l : Files.readAllLines(sec, StandardCharsets.UTF_8))
                {
                    String[] f = l.split("\t", -1);
                    if (f.length >= 6 && f[2].matches("\\d+") && f[3].matches("\\d+")
                            && f[4].matches("\\d+") && f[5].matches("\\d+"))
                    {
                        sections.add(new String[]
                        {
                                f[1], f[2], f[3], f[4], f[5]
                        });
                    }
                }
            }
            return new Layer(lines, sections);
        }
        catch (IOException e)
        {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** The model document each IG version implements (its own text may permit a column too). */
    private static final Map<String, String> MODEL_OF = Map.ofEntries(
            Map.entry("SDTMIG/3.1.2", "SDTM/1.2"), Map.entry("SDTMIG/3.1.3", "SDTM/1.3"),
            Map.entry("SDTMIG/3.2", "SDTM/1.4"), Map.entry("SDTMIG/3.3", "SDTM/1.7"),
            Map.entry("SDTMIG/3.4", "SDTM/2.0"), Map.entry("CDASHIG/2.0", "CDASH-MODEL/1.0"),
            Map.entry("CDASHIG/2.1", "CDASH-MODEL/1.1"),
            Map.entry("CDASHIG/2.2", "CDASH-MODEL/1.2"),
            Map.entry("CDASHIG/2.3", "CDASH-MODEL/1.3"), Map.entry("ADAMIG/1.0", "ADaM/2.1"),
            Map.entry("ADAMIG/1.1", "ADaM/2.1"), Map.entry("ADAMIG/1.2", "ADaM/2.1"),
            Map.entry("ADAMIG/1.3", "ADaM/2.1"));

    /**
     * The documents a column of the package may be cited from: the package's own IG at its version
     * and the model document that IG version implements ({@code SDTMIG 3.4}: {@code SDTMIG/3.4},
     * {@code SDTM/2.0}); a SENDIG cites its own IG only.
     *
     * @param aPackageName
     *            {@code "SDTMIG 3.4"}
     * @return {@code DOC/VER} names, upper case
     */
    static Set<String> citableDocuments(String aPackageName)
    {
        int space = aPackageName.lastIndexOf(' ');
        if (space < 0)
        {
            return Set.of();
        }
        String own = aPackageName.substring(0, space).toUpperCase(Locale.ROOT) + "/"
                + aPackageName.substring(space + 1);
        Set<String> out = new TreeSet<>(Set.of(own));
        String model = MODEL_OF.get(own);
        if (model != null)
        {
            out.add(model.toUpperCase(Locale.ROOT));
        }
        return out;
    }


    /**
     * Verifies one cited column against its text layer (RV-WRFIX4 H-2), the one helper the writer
     * and the docs-required guard share: the document is the package's own IG (or its model
     * document) at the version under test; the cited lines exist and, joined, are the row's quote
     * (when it has one); they name the column as a whole word ({@code \bCOL\b}; a numbered overflow
     * column {@code TSVAL1} also by its root followed by a lower-case {@code n} or a number); and
     * the cited lines, or the title of a section holding them, name the dataset or its domain.
     *
     * @param aRow
     *            the row
     * @param aPackageName
     *            the scenario's package ({@code "SDTMIG 3.4"})
     * @param aLayers
     *            {@code DOC/VER} to its layer, null when absent
     * @return the problems, empty when the row verifies
     */
    public static List<String> verifyCitation(CitedColumn aRow, String aPackageName,
            Function<String, @Nullable Layer> aLayers)
    {
        List<String> out = new ArrayList<>();
        String doc = aRow.document() + "/" + aRow.version();
        if (!citableDocuments(aPackageName).contains(doc.toUpperCase(Locale.ROOT)))
        {
            out.add(aRow.ref() + " is not " + aPackageName + "'s IG or model document "
                    + citableDocuments(aPackageName));
            return out;
        }
        Layer layer = aLayers.apply(doc);
        if (layer == null)
        {
            out.add("no text layer " + doc);
            return out;
        }
        List<String> texts = new ArrayList<>();
        for (int n = aRow.from(); n <= aRow.to(); n++)
        {
            String t = layer.lines().get(aRow.page() + ":" + n);
            if (t == null)
            {
                out.add(aRow.ref() + ": the layer has no line " + aRow.page() + ":" + n);
                return out;
            }
            texts.add(t.strip());
        }
        String joined = String.join(" ", texts);
        if (!aRow.quote().isEmpty() && !aRow.quote().equals(joined))
        {
            out.add(aRow.ref() + ": the quote is not the cited lines (" + joined + ")");
        }
        // LF-WRFIX4 M-2: the IG writes names in upper case, so every match is case-sensitive on
        // the layer's own text - English prose (be, is, age, arm) names nothing
        String body = joined.replace('\u2013', '-');
        String ds = aRow.column().substring(0, aRow.column().indexOf('.'));
        String col = aRow.column().substring(aRow.column().indexOf('.') + 1);
        String stem = col.replaceAll("\\d+$", "");
        // the overflow form is the IG's own: the root and a lower-case n or a number (TSVAL1 to
        // TSVALn) - LBSTRESN is another variable, never LBSTRES1's root
        boolean named = word(col).matcher(body).find() || (!stem.equals(col) && Pattern
                .compile("(?<![A-Za-z0-9_])" + Pattern.quote(stem) + "(n|\\d+)(?![A-Za-z0-9_])")
                .matcher(body).find());
        if (!named)
        {
            out.add(aRow.ref() + " does not name " + col + " as a word (" + joined + ")");
        }
        Set<String> names = new TreeSet<>(Set.of(ds));
        if (ds.startsWith("SUPP") && ds.length() > 4)
        {
            names.add(ds.substring(4));
        }
        else if (ds.length() > 2 && ds.substring(0, 2).matches("[A-Z]{2}"))
        {
            names.add(ds.substring(0, 2));
        }
        // the dataset is named by the cited lines as "(XX)" or "XX domain" / "XX dataset", or by
        // the title of a section holding them as a whole token
        boolean dataset = names.stream()
                .anyMatch(n -> Pattern.compile("\\(" + Pattern.quote(n) + "\\)|(?<![A-Za-z0-9_])"
                        + Pattern.quote(n) + " (domain|Domain|dataset|data set)(?![A-Za-z0-9_])")
                        .matcher(body).find());
        for (String[] sec : layer.sections())
        {
            if (!dataset && within(aRow.page(), aRow.from(), sec)
                    && names.stream().anyMatch(n -> word(n).matcher(sec[0]).find()))
            {
                dataset = true;
            }
        }
        if (!dataset)
        {
            out.add(aRow.ref() + ": neither the cited lines nor their section name " + names);
        }
        return out;
    }


    private static Pattern word(String aName)
    {
        return Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(aName) + "(?![A-Za-z0-9_])");
    }


    private static boolean within(int aPage, int aLine, String[] aSection)
    {
        long at = aPage * 100_000L + aLine;
        long from = Long.parseLong(aSection[1]) * 100_000L + Long.parseLong(aSection[2]);
        long to = Long.parseLong(aSection[3]) * 100_000L + Long.parseLong(aSection[4]);
        return at >= from && at <= to;
    }


    /**
     * Whether every member is cited: a qualified one by its own {@code DS.COL}, an unqualified one
     * on the dataset by its code or its block name.
     */
    static boolean allCited(Set<String> aCited, List<String> aMembers, String aCode,
            @Nullable String aBlock)
    {
        if (aCited.isEmpty() || aMembers.isEmpty())
        {
            return false;
        }
        for (String m : aMembers)
        {
            String u = m.toUpperCase(Locale.ROOT);
            boolean hit = u.indexOf('.') > 0 ? aCited.contains(u)
                    : aCited.contains(aCode.toUpperCase(Locale.ROOT) + "." + u) || (aBlock != null
                            && aCited.contains(aBlock.toUpperCase(Locale.ROOT) + "." + u));
            if (!hit)
            {
                return false;
            }
        }
        return true;
    }


    /** The seeded store, opened once per JVM (read-only), or null when none resolves. */
    private static @Nullable MetadataStore openStore()
    {
        synchronized (STORE_LOCK)
        {
            if (openedStore == null)
            {
                Optional<Path> file = MetadataStoreFixture.storeFile();
                if (file.isEmpty())
                {
                    return null;
                }
                try
                {
                    openedStore = MetadataStore.open(file.get());
                }
                catch (IOException e)
                {
                    throw new java.io.UncheckedIOException(e);
                }
            }
            return openedStore;
        }
    }

    private static final Object STORE_LOCK = new Object();

    private static @Nullable MetadataStore openedStore;

    /** The store provider of a package by its name ({@code "SENDIG-DART 1.1"}), for data types. */
    private static Optional<MetadataProvider> typedProvider(StoreMetadataProviderFactory aFactory,
            String aPackageName)
    {
        int space = aPackageName.lastIndexOf(' ');
        if (space < 0)
        {
            return Optional.empty();
        }
        String name = aPackageName.substring(0, space).toLowerCase(Locale.ROOT);
        String version = aPackageName.substring(space + 1).replace('.', '-');
        if (name.startsWith("sendig-"))
        {
            version = name.substring("sendig-".length()) + "-" + version;
            name = "sendig";
        }
        if (name.startsWith("adam"))
        {
            return aFactory.forAdam(name, version, List.of(), List.of(), List.of());
        }
        return name.startsWith("cdash") ? aFactory.forCdash(name, version, List.of(), List.of())
                : name.startsWith("sdtm") || name.startsWith("send")
                        ? aFactory.forSdtm(name, version, List.of())
                        : Optional.empty();
    }


    /**
     * Runs the census on the module tree and writes the roster and the triage TSV.
     *
     * @param args
     *            {@code <roster.tsv> <triage.tsv>}
     * @throws IOException
     *             when the tree cannot be read or a file written
     */
    public static void main(String[] args) throws IOException
    {
        long t0 = System.nanoTime();
        Path module = CorpusPaths.moduleDir();
        Map<String, Map<String, Map<String, Rule>>> packages = new TreeMap<>();
        for (String family : List.of("cdisc", "corej", "draft", "fda", "pmda"))
        {
            packages.put(family, ScenarioRuleSelector.loadPackages(CorpusPaths.rules(), family));
        }
        List<String> failures = new ArrayList<>();
        List<ScenarioIn> scenarios = scenarios(
                module.resolve("src/test/resources/net/cumba/corej/core/ruletestsuites"), failures);
        long t1 = System.nanoTime();
        Path census = module.resolve("src/test/resources/net/cumba/corej/core/census");
        Result r = run(new Inputs(packages, scenarios, storeView(),
                exceptions(census.resolve("route-model-exceptions.tsv")),
                supplement(census.resolve("route-structure-supplement.tsv")),
                citedColumns(module.resolve(CITED_REGISTER))));
        long t2 = System.nanoTime();
        List<String> lines = new ArrayList<>();
        r.roster().forEach(x -> lines.add(x.tsv()));
        // LF on every platform (PlatformLineEndingGuardTest)
        Files.writeString(Path.of(args[0]), String.join("\n", lines) + "\n",
                StandardCharsets.UTF_8);
        List<String> tri = new ArrayList<>();
        r.covers().forEach(x -> tri.add(x.tsv()));
        Files.writeString(Path.of(args[1]), String.join("\n", tri) + "\n", StandardCharsets.UTF_8);
        if (args.length > 3)
        {
            List<String> wh = new ArrayList<>();
            r.where().forEach((k, v) -> wh.add(k + "\t" + v));
            Files.writeString(Path.of(args[3]), String.join("\n", wh) + "\n",
                    StandardCharsets.UTF_8);
        }
        if (args.length > 2)
        {
            List<String> nr = new ArrayList<>();
            r.nonRoute()
                    .forEach((k, v) -> nr.add(k.replace('|', '\t') + "\t" + String.join(",", v)));
            Files.writeString(Path.of(args[2]), String.join("\n", nr) + "\n",
                    StandardCharsets.UTF_8);
        }
        System.out.println("[route-census] scenarios " + scenarios.size() + ", parse failures "
                + failures.size() + ", roster " + r.roster().size() + ", covers "
                + r.covers().size() + ", load " + (t1 - t0) / 1_000_000 + " ms, census "
                + (t2 - t1) / 1_000_000 + " ms");
        r.stats().forEach((k, v) -> System.out.println("  " + k + " = " + v));
        failures.stream().limit(20).forEach(f -> System.out.println("  PARSE " + f));
        r.unreached().forEach(u -> System.out.println("  UNREACHED " + u));
    }
}
