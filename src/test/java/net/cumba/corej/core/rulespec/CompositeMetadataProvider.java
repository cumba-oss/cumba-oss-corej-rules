package net.cumba.corej.core.rulespec;

import java.util.List;
import java.util.Map;

import net.cumba.corej.core.exec.DatasetResolver;
import net.cumba.corej.core.exec.DefineStandardReference;
import net.cumba.corej.core.exec.MetadataProvider;
import net.cumba.datatable.IDataTable;
import org.jspecify.annotations.Nullable;

/**
 * Spec-harness {@link MetadataProvider} that layers the store-backed library provider (our unified
 * metadata store, seeded by {@code MetadataStoreFixture}) over the spec's
 * {@link MockLibraryProvider}.
 *
 * <p>
 * Precedence: the spec's explicit mock is authoritative — every query resolves from the mock first,
 * falling back to the store-backed (offline library) provider only when the mock has nothing to
 * say. This realises decision #3's intent (the store supplies the library/model metadata the mocks
 * don't) while never overriding a value a spec deliberately mocked (e.g. a small
 * {@code expected_variables} set). When either delegate is {@code null}, the other answers alone.
 * </p>
 */
final class CompositeMetadataProvider implements MetadataProvider
{

    private final @Nullable MetadataProvider mock;

    private final @Nullable MetadataProvider stored;

    CompositeMetadataProvider(@Nullable MetadataProvider aMock, @Nullable MetadataProvider aStored)
    {
        mock = aMock;
        stored = aStored;
    }

    // ---- library/model queries: mock first (explicit spec mock wins), store fallback ----


    @Override
    public List<String> getRequiredVariables(String domain)
    {
        return firstNonEmptyList(p -> p.getRequiredVariables(domain), mock, stored);
    }


    @Override
    public List<String> getExpectedVariables(String domain)
    {
        return firstNonEmptyList(p -> p.getExpectedVariables(domain), mock, stored);
    }

    // ⚠ Fix #368: delegated for the same reason as the engine's own wrappers — the interface
    // defaults mean "cannot answer", so inheriting them would make every composed provider report
    // that on behalf of one that can. Here the first NON-NULL answer wins rather than the first
    // non-empty one: an empty list is a real answer ("this structure requires nothing"), and
    // folding it into "no answer" would resurrect the vacuity the fix removed.


    @Override
    public boolean supportsStructureKeyedVariables()
    {
        return (mock != null && mock.supportsStructureKeyedVariables())
                || (stored != null && stored.supportsStructureKeyedVariables());
    }


    /**
     * Fix #369 — degraded if either backing provider reports its Library could not be consulted. A
     * composite that answered "library fine" while one half was degraded would let the engine
     * evaluate a library-citing rule against the other half's non-library data.
     */
    @Override
    public boolean isLibraryUnavailable()
    {
        return (mock != null && mock.isLibraryUnavailable())
                || (stored != null && stored.isLibraryUnavailable());
    }

    // ⚠ Phase 3 of PLAN-metadata-product-selection: the TWO-ARG form is the primary one. A
    // composite that delegated only the one-arg convenience would drop the dataset's subclass and
    // resolve every ADaM list from the base structure alone.


    @Override
    public @Nullable List<String> getRequiredVariablesForStructure(String structureToken,
            List<String> subclassTokens)
    {
        return firstNonNullList(
                p -> p.getRequiredVariablesForStructure(structureToken, subclassTokens), mock,
                stored);
    }


    @Override
    public @Nullable List<String> getExpectedVariablesForStructure(String structureToken,
            List<String> subclassTokens)
    {
        return firstNonNullList(
                p -> p.getExpectedVariablesForStructure(structureToken, subclassTokens), mock,
                stored);
    }


    /**
     * Review finding F6 — the structure-keyed provenance, delegated. Log-only in effect, but the
     * log it feeds is {@code OperationExecutor}'s Fix #369 SKIP diagnostic, and without this
     * override every spec run reported {@code declared product(s) <unknown>} — in the very harness
     * this area is debugged from. Mock-first / store-fallback like every other list here: the spec
     * mock declares no products, so in practice this resolves to the store-backed provider's
     * declaration.
     */
    @Override
    public List<String> declaredStructureKeyedProducts()
    {
        return firstNonEmptyList(MetadataProvider::declaredStructureKeyedProducts, mock, stored);
    }


    /** First non-null answer among the given providers, or {@code null} when none answers. */
    private static @Nullable List<String> firstNonNullList(
            java.util.function.Function<MetadataProvider, @Nullable List<String>> aFn,
            @Nullable MetadataProvider... aProviders)
    {
        for (MetadataProvider p : aProviders)
        {
            if (p == null)
            {
                continue;
            }
            List<String> answer = aFn.apply(p);
            if (answer != null)
            {
                return answer;
            }
        }
        return null;
    }


    @Override
    public List<String> getColumnOrder(String domain)
    {
        return firstNonEmptyList(p -> p.getColumnOrder(domain), mock, stored);
    }


    /** CE-Q1 (PLAN-corej-engine-cdash-metadata): the mock's IG fields by core, else the store's. */
    @Override
    public List<String> getColumnOrderOfCores(String domain, java.util.Set<String> cores)
    {
        List<String> fromMock = mock != null ? mock.getColumnOrderOfCores(domain, cores)
                : List.of();
        return !fromMock.isEmpty() || stored == null ? fromMock
                : stored.getColumnOrderOfCores(domain, cores);
    }


    /** C-8b: a refusal of either provider stands — the mock's first, then the store's. */
    @Override
    public @Nullable String libraryReadRefusal(net.cumba.corej.core.exec.LibraryRead read,
            String domain)
    {
        String fromMock = mock != null ? mock.libraryReadRefusal(read, domain) : null;
        return fromMock != null || stored == null ? fromMock
                : stored.libraryReadRefusal(read, domain);
    }


    /**
     * PLAN-corej-engine-cdash-scenarios DS-D3: the store's CDASH scenario roster when it binds one,
     * else the mock's (a mock binds none).
     */
    @Override
    public net.cumba.corej.core.exec.CdashScenarioRoster cdashScenarioRoster()
    {
        net.cumba.corej.core.exec.CdashScenarioRoster fromStore = stored != null
                ? stored.cdashScenarioRoster()
                : net.cumba.corej.core.exec.CdashScenarioRoster.NONE;
        return fromStore.isBound() || mock == null ? fromStore : mock.cdashScenarioRoster();
    }


    /**
     * PLAN-corej-engine-pack-l-gaps G-513 (P3): the store's CDASH Model when it binds one, else the
     * mock's (a mock binds none) — composed as the scenario roster.
     */
    @Override
    public net.cumba.corej.core.exec.CdashModel cdashModel()
    {
        net.cumba.corej.core.exec.CdashModel fromStore = stored != null ? stored.cdashModel()
                : net.cumba.corej.core.exec.CdashModel.NONE;
        return fromStore.isBound() || mock == null ? fromStore : mock.cdashModel();
    }


    /** DS-D14: the placed refusal, composed as the unplaced one. */
    @Override
    public @Nullable String libraryReadRefusal(net.cumba.corej.core.exec.LibraryRead read,
            String domain, net.cumba.corej.core.exec.CdashPlacement placement)
    {
        String fromMock = mock != null ? mock.libraryReadRefusal(read, domain, placement) : null;
        return fromMock != null || stored == null ? fromMock
                : stored.libraryReadRefusal(read, domain, placement);
    }


    /** DS-D14: the placed column order, composed as the unplaced one. */
    @Override
    public List<String> getColumnOrder(String domain,
            net.cumba.corej.core.exec.CdashPlacement placement)
    {
        return firstNonEmptyList(p -> p.getColumnOrder(domain, placement), mock, stored);
    }


    /** DS-D14: the placed fields by core, composed as the unplaced one. */
    @Override
    public List<String> getColumnOrderOfCores(String domain, java.util.Set<String> cores,
            net.cumba.corej.core.exec.CdashPlacement placement)
    {
        List<String> fromMock = mock != null ? mock.getColumnOrderOfCores(domain, cores, placement)
                : List.of();
        return !fromMock.isEmpty() || stored == null ? fromMock
                : stored.getColumnOrderOfCores(domain, cores, placement);
    }


    @Override
    public List<String> getCodelistTerms(String codelistCode)
    {
        return firstNonEmptyList(p -> p.getCodelistTerms(codelistCode), mock, stored);
    }


    // Same precedence as getCodelistTerms: an explicit spec mock wins, the store-backed library
    // answers otherwise. Inheriting the interface's honest-empty default here would flip every
    // non-(term,value) codelist_terms shape to LIBRARY_NOT_AVAILABLE on behalf of a
    // store-backed provider that CAN answer — exactly the shape the Fix #368 note above warns
    // about.
    @Override
    public java.util.Optional<net.cumba.datatable.metadata.ICodeList> getCodelist(
            String aCodelistName)
    {
        for (MetadataProvider p : new MetadataProvider[]
        {
                mock, stored
        })
        {
            if (p != null)
            {
                java.util.Optional<net.cumba.datatable.metadata.ICodeList> cl = p
                        .getCodelist(aCodelistName);
                if (cl.isPresent())
                {
                    return cl;
                }
            }
        }
        return java.util.Optional.empty();
    }


    // Same precedence as getCodelist: a spec mock's non-empty answer wins, the store-backed
    // library answers otherwise. A capability (PLAN-ct-class-exemption-data-rules §4.2):
    // inheriting the empty default would silently turn every ct_class_terms exemption off here.
    @Override
    public List<net.cumba.datatable.metadata.ICodeList> getCodelistsOfClass(String aQrsClass,
            String aRole)
    {
        if (mock != null)
        {
            List<net.cumba.datatable.metadata.ICodeList> fromMock = mock
                    .getCodelistsOfClass(aQrsClass, aRole);
            if (!fromMock.isEmpty())
            {
                return fromMock;
            }
        }
        return stored != null ? stored.getCodelistsOfClass(aQrsClass, aRole) : List.of();
    }


    // PLAN-corej-engine-pack-l-gaps U4 (P8): the bound CT's codelists, the same precedence (the
    // mock's when it declares any, else the store's); the interface default refuses.
    @Override
    public List<net.cumba.datatable.metadata.ICodeList> getBoundCtCodelists()
    {
        if (mock != null)
        {
            List<net.cumba.datatable.metadata.ICodeList> fromMock = mock.getBoundCtCodelists();
            if (!fromMock.isEmpty())
            {
                return fromMock;
            }
        }
        return stored != null ? stored.getBoundCtCodelists() : List.of();
    }


    // PLAN-corej-engine-sdtm-increment-gaps G-351: the same precedence for one instrument's lists;
    // inheriting the empty default would silently turn every instrument= rule off here.
    @Override
    public List<net.cumba.datatable.metadata.ICodeList> getCodelistsOfInstrument(String aQrsClass,
            String aRole, String aCategoryValue)
    {
        if (mock != null)
        {
            List<net.cumba.datatable.metadata.ICodeList> fromMock = mock
                    .getCodelistsOfInstrument(aQrsClass, aRole, aCategoryValue);
            if (!fromMock.isEmpty())
            {
                return fromMock;
            }
        }
        return stored != null ? stored.getCodelistsOfInstrument(aQrsClass, aRole, aCategoryValue)
                : List.of();
    }


    // PLAN-corej-engine-sdtm-increment-gaps G-350: a spec mock's served pairings win; otherwise the
    // store-backed library answers. Inheriting the NO_LOOKUP default would SKIP every
    // codetable_terms rule its store could answer (unit 1's chain-A lesson, U2-42).
    @Override
    public net.cumba.corej.core.exec.CodetableAnswer getCodetableTerms(String aCodetable,
            String aDomain, List<String> aKeyVariables,
            net.cumba.cdisc.metadata.store.CodetableRole aRole)
    {
        if (mock != null)
        {
            net.cumba.corej.core.exec.CodetableAnswer fromMock = mock.getCodetableTerms(aCodetable,
                    aDomain, aKeyVariables, aRole);
            if (fromMock instanceof net.cumba.corej.core.exec.CodetableAnswer.Pairings
                    || stored == null)
            {
                return fromMock;
            }
        }
        return stored != null ? stored.getCodetableTerms(aCodetable, aDomain, aKeyVariables, aRole)
                : net.cumba.corej.core.exec.CodetableAnswer.NO_LOOKUP;
    }


    // PLAN-feature-store-iso3166-countries ISO-D7: a spec mock's served list wins; otherwise the
    // store-backed library answers. Inheriting the NO_STORE default would SKIP every
    // reference_terms rule its store could answer.
    @Override
    public net.cumba.corej.core.exec.ReferenceTermsAnswer getReferenceTerms(String aList)
    {
        if (mock != null)
        {
            net.cumba.corej.core.exec.ReferenceTermsAnswer fromMock = mock.getReferenceTerms(aList);
            if (fromMock.isServed() || stored == null)
            {
                return fromMock;
            }
        }
        return stored != null ? stored.getReferenceTerms(aList)
                : net.cumba.corej.core.exec.ReferenceTermsAnswer.NO_STORE;
    }


    // G-400: a spec mock's label wins; otherwise the store-backed library answers, and without one
    // the label cannot be served. Inheriting the UNSERVABLE default would SKIP every FA label rule.
    @Override
    public net.cumba.corej.core.exec.QualifierLabel getModelQualifierLabel(String aFragment)
    {
        if (mock != null)
        {
            net.cumba.corej.core.exec.QualifierLabel fromMock = mock
                    .getModelQualifierLabel(aFragment);
            // a mock's label wins; without a store, any served answer of the mock (a label or
            // not-a-qualifier) is the answer — only UNSERVABLE falls through (review (ii) L2)
            if (fromMock instanceof net.cumba.corej.core.exec.QualifierLabel.Label
                    || (stored == null
                            && !(fromMock instanceof net.cumba.corej.core.exec.QualifierLabel.Unservable)))
            {
                return fromMock;
            }
        }
        return stored != null ? stored.getModelQualifierLabel(aFragment)
                : net.cumba.corej.core.exec.QualifierLabel.UNSERVABLE;
    }


    // Meta PLAN-engine-model-qualifier-fragment G-414: the reverse, with the same precedence - a
    // spec mock's name wins; otherwise the store-backed library answers, and without one the name
    // cannot be served. Inheriting the UNSERVABLE default would SKIP every converse FA rule
    // (FATESTCD != model_qualifier_name(FATEST)) a spec runs.
    @Override
    public net.cumba.corej.core.exec.QualifierName getModelQualifierName(String aLabel)
    {
        if (mock != null)
        {
            net.cumba.corej.core.exec.QualifierName fromMock = mock.getModelQualifierName(aLabel);
            // a mock's name wins; without a store, any served answer of the mock (a name or
            // not-a-qualifier-label) is the answer - only UNSERVABLE falls through
            if (fromMock instanceof net.cumba.corej.core.exec.QualifierName.Name || (stored == null
                    && !(fromMock instanceof net.cumba.corej.core.exec.QualifierName.Unservable)))
            {
                return fromMock;
            }
        }
        return stored != null ? stored.getModelQualifierName(aLabel)
                : net.cumba.corej.core.exec.QualifierName.UNSERVABLE;
    }


    /**
     * ⚠⚠ Delegated — the sibling of the codelist accessors above ({@link #getCodelistTerms},
     * {@link #getCodelist}), and the one that was missed. The interface default is {@code Map.of()}
     * ("I have no code map"), which is honest for a leaf and silently wrong here:
     * {@code MetadataLibraryProvider} — the store half every spec naming a standard/version
     * composes in — <b>does</b> implement it, so inheriting the default made
     * {@code library_variable_code_pair_matches} (FDA-CT2003 / PMDA-CT2003) see no concept ids on
     * the spec path, with no diagnostic. Same shape as the {@code getCodelist} case closed in
     * 4b710bc2, one accessor over.
     *
     * <p>
     * Merge semantics: {@link #firstNonEmptyMap}, i.e. <b>whole-answer precedence</b>, not a
     * per-key union of the two halves — the same helper every other {@code Map<String, String>}
     * accessor on this class uses ({@code getVariableMetadata}, {@code getDatasetMetadata}).
     * Deliberate rather than incidental: the class contract above is that the spec's explicit mock
     * is authoritative and the store answers only what the mock does not, so a union would let
     * store-derived concept ids leak into a map a spec deliberately mocked and silently change that
     * spec's verdict. An empty map here is "cannot answer" (see the interface javadoc), never a
     * meaningful answer, so folding it into the fallback loses nothing.
     * </p>
     */
    @Override
    public Map<String, String> getCodelistCodeMap(String aDomain, String aVariable)
    {
        return firstNonEmptyMap(p -> p.getCodelistCodeMap(aDomain, aVariable), mock, stored);
    }


    @Override
    public List<String> getCodelistAttribute(String ctPackageId, String ctAttribute)
    {
        // The mock has no CT-package access; this resolves from the store-backed provider.
        return firstNonEmptyList(p -> p.getCodelistAttribute(ctPackageId, ctAttribute), mock,
                stored);
    }


    @Override
    public List<Map<String, String>> getModelVariables(String domain)
    {
        return firstNonEmptyMapList(p -> p.getModelVariables(domain), mock, stored);
    }


    @Override
    public List<Map<String, String>> getModelVariablesForClass(String aModelClass)
    {
        return firstNonEmptyMapList(p -> p.getModelVariablesForClass(aModelClass), mock, stored);
    }


    @Override
    public @Nullable List<String> getStandardModelVariables(IDataTable aTable,
            DatasetResolver aResolver)
    {
        return firstNonNull(p -> p.getStandardModelVariables(aTable, aResolver), mock, stored);
    }


    @Override
    public @Nullable List<Map<String, String>> getStandardModelVariablesDetailed(IDataTable aTable,
            DatasetResolver aResolver)
    {
        return firstNonNull(p -> p.getStandardModelVariablesDetailed(aTable, aResolver), mock,
                stored);
    }


    @Override
    public @Nullable List<Map<String, String>> getStandardModelVariablesForClass(IDataTable aTable,
            DatasetResolver aResolver, String aModelClass)
    {
        return firstNonNull(
                p -> p.getStandardModelVariablesForClass(aTable, aResolver, aModelClass), mock,
                stored);
    }


    @Override
    public @Nullable List<Map<String, String>> getStandardVariablesDetailed(IDataTable aTable,
            DatasetResolver aResolver)
    {
        return firstNonNull(p -> p.getStandardVariablesDetailed(aTable, aResolver), mock, stored);
    }


    @Override
    public @Nullable List<String> getStandardVariableNames()
    {
        // EC-13 — mirror the Python harness, whose `variable_names` reads the mock-built
        // `variables_metadata` only. The spec mock wins; the store answers only when no mock is
        // supplied (no shipping spec relies on the real product here).
        return firstNonNull(MetadataProvider::getStandardVariableNames, mock, stored);
    }


    @Override
    public @Nullable List<String> getStandardDatasetNames()
    {
        // EC-14 layer (i) — the spec mock wins; the store answers only when no mock is supplied.
        return firstNonNull(MetadataProvider::getStandardDatasetNames, mock, stored);
    }


    /**
     * <b>R11</b> — the name-keyed carry-over lookup.
     *
     * <p>
     * ⛔⛔ <b>Review finding R-5 — this was {@code firstNonNull}, and that made the store half
     * unreachable.</b> {@code MetadataProvider.getPublishedVariablesByName} is a {@code default}
     * method returning {@code List.of()}, so a mock that does not override it answers EMPTY BUT
     * NON-NULL — and {@code firstNonNull} accepted that as the answer for every variable name.
     * Measured: mock alone {@code []}, store alone one candidate, composite {@code []}. Every other
     * non-nullable list accessor here uses {@code firstNonEmptyList} for exactly this reason (see
     * {@code getDeclaredSubClasses}). Same trap as the {@code default}-method decorator hole that
     * has now bitten this plan three times.
     * </p>
     */
    @Override
    public List<PublishedVariable> getPublishedVariablesByName(String variableName)
    {
        return firstNonEmptyList(p -> p.getPublishedVariablesByName(variableName), mock, stored);
    }


    @Override
    public boolean isDomainCustom(String domain)
    {
        // Custom iff the explicit spec mock declares it custom OR the store-backed provider
        // computes it custom from product membership. A plain mock-first read would shadow the
        // store with the mock's false-by-default for un-mocked domains, hiding a genuinely custom
        // domain (CORE-000376, where no domain_is_custom mock is supplied). No spec mocks
        // domain_is_custom=false, so the OR cannot override a deliberate negative mock.
        return (mock != null && mock.isDomainCustom(domain))
                || (stored != null && stored.isDomainCustom(domain));
    }


    /**
     * F-corej-ct-02 — strictly mock-primary, and deliberately <em>not</em> a {@code firstNonEmpty}
     * fallback onto the store half.
     *
     * <p>
     * The mock now answers {@link java.util.Optional#empty()} for a codelist it does not hold, so
     * an empty answer here is an honest "the spec's metadata cannot resolve this codelist" and the
     * engine surfaces it as a rule SKIP. Deferring to the store-backed library on empty would let
     * real CT answer where the scenario deliberately declares its own metadata, which can make a
     * rule <em>fire</em> where the spec never described the codelist at all.
     * </p>
     */
    @Override
    public java.util.Optional<Boolean> isCodelistExtensible(String codelistName)
    {
        MetadataProvider primary = mock != null ? mock : stored;
        return primary != null ? primary.isCodelistExtensible(codelistName)
                : java.util.Optional.empty();
    }


    /**
     * G-516 ({@code PLAN-corej-engine-pack-l-gaps} §10.1 M-b): forwarded to the same primary as
     * {@link #isCodelistExtensible} — the interface default refuses.
     */
    @Override
    public java.util.Optional<Boolean> isCodelistListExtensible(List<String> codelistNames)
    {
        MetadataProvider primary = mock != null ? mock : stored;
        return primary != null ? primary.isCodelistListExtensible(codelistNames)
                : java.util.Optional.empty();
    }

    // ---- study/dataset queries: mock first, store fallback ----


    @Override
    public Map<String, String> getVariableMetadata(String domain, String variable)
    {
        return firstNonEmptyMap(p -> p.getVariableMetadata(domain, variable), mock, stored);
    }


    /** DS-D14: the placed variable read, composed as the unplaced one. */
    @Override
    public Map<String, String> getVariableMetadata(String domain, String variable,
            net.cumba.corej.core.exec.CdashPlacement placement)
    {
        return firstNonEmptyMap(p -> p.getVariableMetadata(domain, variable, placement), mock,
                stored);
    }


    /**
     * {@code PLAN-library-var-custom-domains} — the LIBRARY read's IG-absent tier, with the same
     * whole-answer precedence as {@link #getVariableMetadata}.
     */
    @Override
    public Map<String, String> getIgAbsentVariableMetadata(IDataTable aTable,
            DatasetResolver aResolver, String aDomain, String aVariable)
    {
        return firstNonEmptyMap(
                p -> p.getIgAbsentVariableMetadata(aTable, aResolver, aDomain, aVariable), mock,
                stored);
    }


    /**
     * PLAN-library-template-label-resolution: the structure-keyed read is the LIBRARY read's first
     * tier for an ADaM product; inheriting its self-delegating default would route the stored
     * provider's answer through the domain-keyed read and lose every non-ADSL row.
     */
    @Override
    public Map<String, String> getVariableMetadata(IDataTable aTable, List<String> aStructures,
            List<String> aSubclasses, String aDomain, String aVariable)
    {
        return firstNonEmptyMap(
                p -> p.getVariableMetadata(aTable, aStructures, aSubclasses, aDomain, aVariable),
                mock, stored);
    }


    @Override
    public List<String> getColumnOrderForStructures(List<String> aStructures,
            List<String> aSubclasses, String aDomain)
    {
        return firstNonEmptyList(
                p -> p.getColumnOrderForStructures(aStructures, aSubclasses, aDomain), mock,
                stored);
    }


    @Override
    public List<Map<String, String>> getDomainVariables(String domain)
    {
        return firstNonEmptyMapList(p -> p.getDomainVariables(domain), mock, stored);
    }


    @Override
    public Map<String, String> getDatasetMetadata(String domain)
    {
        return firstNonEmptyMap(p -> p.getDatasetMetadata(domain), mock, stored);
    }


    /**
     * G-204 ({@code PLAN-corej-engine-gaps-send}): declared when either half declares it — a
     * composite that inherited the {@code false} default would turn a declared, keyless dataset
     * back into the {@code define_key_variables} SKIP on behalf of a half that knows better.
     * Neither half is a Define today (as for {@code getKeyVariables}), so both answer {@code false}
     * and the rulespec harness keeps its SKIP; the delegation is the decorator contract.
     */
    @Override
    public boolean declaresDataset(String domain)
    {
        return (mock != null && mock.declaresDataset(domain))
                || (stored != null && stored.declaresDataset(domain));
    }


    @Override
    public List<String> getPublishedCtPackages()
    {
        return firstNonEmptyList(MetadataProvider::getPublishedCtPackages, mock, stored);
    }


    /**
     * Fix #235: the declared {@code def:Class} tier, mock first. Without this override the
     * composite fell through to {@link MetadataProvider}'s {@code null} default and silently
     * swallowed {@link MockLibraryProvider#getDeclaredDatasetClass}'s answer whenever a
     * store-backed provider provider was present — i.e. on every spec that names a
     * standard/version, which is all of the ADaM ones. Same mock-wins precedence as every other
     * accessor here.
     */
    @Override
    public @Nullable String getDeclaredDatasetClass(String aDatasetName)
    {
        return firstNonNull(p -> p.getDeclaredDatasetClass(aDatasetName), mock, stored);
    }


    /**
     * {@code PLAN-bugfix-engine-leftovers} EB2: the Define-declared domain of a dataset, from
     * whichever half declares it — the decorator contract (neither half is a Define today, so both
     * answer {@code null}).
     */
    @Override
    public @Nullable String getDeclaredDatasetDomain(String aDatasetName)
    {
        return firstNonNull(p -> p.getDeclaredDatasetDomain(aDatasetName), mock, stored);
    }


    /**
     * Phase 11 finding F6c — the {@code def:SubClass} half of the declared tier, which Fix #235
     * added the {@code def:Class} half of and left here. Same mock-wins precedence; first
     * <em>non-empty</em> rather than first non-null, because the contract's "declares nothing" is
     * the empty list, not {@code null}, so an empty answer from the mock must fall through to the
     * the store exactly as every other list accessor in this class does.
     */
    @Override
    public List<String> getDeclaredSubClasses(String aDatasetName)
    {
        return firstNonEmptyList(p -> p.getDeclaredSubClasses(aDatasetName), mock, stored);
    }


    /**
     * {@code PLAN-corej-engine-followups-0e} EF5 (a): the define's OWN subclass statement — the
     * first half that knows the dataset answers ({@code null} is "does not know"), so the composite
     * never substitutes the merged {@link #getDeclaredSubClasses} answer for a define fact. Neither
     * half is a Define today, so both answer the interface default and the composite does too; the
     * delegation is the decorator contract (classified by the gaps-send plan's phase 3).
     */
    @Override
    public @Nullable List<String> getDefineDeclaredSubClasses(String aDatasetName)
    {
        if (mock != null)
        {
            List<String> own = mock.getDefineDeclaredSubClasses(aDatasetName);
            if (own != null)
            {
                return own;
            }
        }
        return stored != null ? stored.getDefineDeclaredSubClasses(aDatasetName) : null;
    }


    /**
     * {@code PLAN-corej-engine-pack-l-gaps} P4 (EG-FSC-01): the define's own standard reference —
     * the first half that answers anything but the interface default {@code NOT_SERVED}. Neither
     * half is a Define today, so both answer the default and the composite does too; the delegation
     * is the decorator contract, as for {@link #getDefineDeclaredSubClasses}.
     */
    @Override
    public DefineStandardReference getDefineStandardReference(String aDatasetName)
    {
        if (mock != null)
        {
            DefineStandardReference own = mock.getDefineStandardReference(aDatasetName);
            if (own != DefineStandardReference.NOT_SERVED)
            {
                return own;
            }
        }
        return stored != null ? stored.getDefineStandardReference(aDatasetName)
                : DefineStandardReference.NOT_SERVED;
    }


    @Override
    public @Nullable String getDatasetClass(String aDomain)
    {
        return firstNonNull(p -> p.getDatasetClass(aDomain), mock, stored);
    }


    @Override
    public @Nullable String getDatasetClass(@Nullable String aMemberName, String aCdiscDomain)
    {
        return firstNonNull(p -> p.getDatasetClass(aMemberName, aCdiscDomain), mock, stored);
    }


    @Override
    public String getStandard()
    {
        MetadataProvider primary = mock != null ? mock : stored;
        return primary != null ? primary.getStandard() : "";
    }


    @Override
    public @Nullable String getDefineVersion()
    {
        return firstNonNull(MetadataProvider::getDefineVersion, mock, stored);
    }


    /**
     * PLAN-engine-gap-define-version-accessor (EG-3): the bound define's version, as its sibling.
     */
    @Override
    public @Nullable String getBoundDefineVersion()
    {
        return firstNonNull(MetadataProvider::getBoundDefineVersion, mock, stored);
    }


    @Override
    public @Nullable String getVersion()
    {
        return firstNonNull(MetadataProvider::getVersion, mock, stored);
    }

    // ---- helpers ----

    private interface Fn<T>
    {

        T apply(MetadataProvider p);
    }

    /**
     * The first provider whose list answer is non-empty, else the second's, else empty.
     *
     * <p>
     * ⛔ Generic in the element type since review finding R-5: the carry-over accessor answers
     * {@code List<PublishedVariable>}, and it was the one list accessor here NOT routed through
     * this helper — it used {@code firstNonNull}, which accepts the {@code default} method's empty
     * but non-null {@code List.of()} as an answer and so never consulted the second provider.
     * </p>
     */
    private static <T> List<T> firstNonEmptyList(Fn<List<T>> fn, @Nullable MetadataProvider first,
            @Nullable MetadataProvider second)
    {
        if (first != null)
        {
            List<T> r = fn.apply(first);
            if (r != null && !r.isEmpty())
            {
                return r;
            }
        }
        return second != null ? fn.apply(second) : List.of();
    }


    private static List<Map<String, String>> firstNonEmptyMapList(Fn<List<Map<String, String>>> fn,
            @Nullable MetadataProvider first, @Nullable MetadataProvider second)
    {
        if (first != null)
        {
            List<Map<String, String>> r = fn.apply(first);
            if (r != null && !r.isEmpty())
            {
                return r;
            }
        }
        return second != null ? fn.apply(second) : List.of();
    }


    private static Map<String, String> firstNonEmptyMap(Fn<Map<String, String>> fn,
            @Nullable MetadataProvider first, @Nullable MetadataProvider second)
    {
        if (first != null)
        {
            Map<String, String> r = fn.apply(first);
            if (r != null && !r.isEmpty())
            {
                return r;
            }
        }
        return second != null ? fn.apply(second) : Map.of();
    }


    private static <T> @Nullable T firstNonNull(Fn<@Nullable T> fn,
            @Nullable MetadataProvider first, @Nullable MetadataProvider second)
    {
        if (first != null)
        {
            T r = fn.apply(first);
            if (r != null)
            {
                return r;
            }
        }
        return second != null ? fn.apply(second) : null;
    }
}
