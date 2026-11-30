package net.cumba.corej.core.census;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.cumba.cdisc.metadata.store.standards.AdamDataStructureDetector;
import net.cumba.corej.core.exec.AdamSourceDomain;
import net.cumba.corej.core.exec.AdamStructureContext;
import net.cumba.corej.core.exec.CdashPlacement;
import net.cumba.corej.core.exec.DatasetIdentity;
import net.cumba.corej.core.exec.MetadataProvider;
import net.cumba.corej.core.exec.ScopeMatcher;
import net.cumba.corej.core.exec.ScopeVariableEntry;
import net.cumba.corej.core.gen.WildcardExpander;
import net.cumba.corej.core.metadata.CdiscDomainResolver;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.Scope;
import net.cumba.corej.core.model.VariableRequirement;
import net.cumba.corej.ruletest.cdt.ruletest.LibraryRef;
import net.cumba.corej.ruletest.cdt.ruletest.MapBackedLibraryMetadataProvider;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioDeclaredScopeProvider;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRuleSelector;
import net.cumba.corej.ruletest.cdt.ruletest.SidecarResolver;
import net.cumba.datatable.view.OverlayDataTable;
import org.jspecify.annotations.Nullable;

/**
 * The gap census of the {@code .cdt} scenarios ({@code PLAN-corej-minimal-fixture-req-column-scan}
 * section 2 (b)): every scenario of the five families parsed by the format's own parser
 * ({@link RuleTestCdt}, MFX-C1), every dataset block resolved against our metadata store at the
 * scenario's version, its missing Required (CDASHIG: {@code HR}) and Expected columns, and each
 * missing name classed by the rule's ONE read surface ({@link RuleReadSurface}): <b>R</b> read,
 * <b>N</b> unread, or — in a {@code skipped} scenario — <b>withheld</b>, the name the rule's
 * requirements gate withholds the run on.
 *
 * <ol>
 * <li><b>The version:</b> the declared {@code #library-ref} / {@code #library standard=…
 * version=…}; where a file declares none, the rule's single bound version in its family's packages
 * (RV-MFX2 L1); several and no declaration → {@code UNCHECKABLE no-version}.</li>
 * <li><b>The expected sets</b>, from the library the store serves for that version (the resolver
 * injected, {@link Libraries}): SDTM / SEND the dataset's {@code Req} and {@code Exp} columns
 * ({@link MetadataProvider#getColumnOrderOfCores}); CDASHIG its {@code HR} fields; ADaM the
 * Required set of the product production binds for the declared structure, else the detected one
 * ({@link AdamStructureContext}), {@code ADAM OTHER} → {@code UNCHECKABLE adam-other}; {@code --}
 * resolved with the dataset's prefix; an ADaM {@code xx} / {@code y} / {@code --} name matched as a
 * pattern; a SUPP / SQ dataset as SUPPQUAL; a dataset the library does not list →
 * {@code UNCHECKABLE}.</li>
 * <li><b>The gaps</b>, each missing name classed R / N / withheld.</li>
 * <li><b>Withheld</b> (a {@code skipped} scenario only), exactly as {@code README-CDT.md} states
 * the contract and in the gate's own order — the FIRST unmet facet is the skip's cause, as the
 * engine reports it: the first missing {@code All} entry; else every member of the first
 * {@code Any} group none of whose members is present; else (no {@code None} entry present) the
 * missing members of the first {@code All_Or_None} group that is partly present (the whole group
 * missing is the all-absent case, which runs). Entries are parsed as the gate parses them, a
 * qualified entry resolved against the block it names. A second missing name beside the cause is no
 * cause (CL-A M2: an {@code UNEXECUTED} row), and so is every name of a scenario whose run stops
 * BEFORE the variables gate — out of scope, a template that matches no column, an expansion without
 * a binding — which the {@link SkipCause} seam tells (MFX-P2: the runner's skip reasons named 1 927
 * of the first derivation's withheld names wrongly).</li>
 * </ol>
 *
 * <p>
 * Every missing name lands in exactly one of withheld, R and N: R names are the absent-route
 * register's, N names the freeze's ({@code ScenarioReqColumnGuardTest}).
 * </p>
 */
public final class ScenarioReqColumnCensus
{

    /** The expected set a gap is measured against. */
    public enum Kind
    {
        /** Required (CDASHIG: Highly Recommended). */
        REQ,
        /** Expected (SDTM / SEND only). */
        EXP
    }

    /** The five scenario families, in walk order. */
    public static final List<String> FAMILIES = List.of("cdisc", "corej", "draft", "fda", "pmda");

    /**
     * One gap of one block against one expected set.
     *
     * @param kind
     *            the expected set
     * @param missing
     *            the missing names (as the library names them, {@code --} resolved; a pattern name
     *            as written)
     * @param read
     *            the missing names the rule reads and the gate does not withhold (class R)
     * @param unread
     *            the missing names the rule does not read (class N)
     * @param withheld
     *            the missing names the gate withholds the run on (a {@code skipped} scenario)
     * @param readSources
     *            per class-R name, the read surface's sources for it (plan B's provenance, RC-C2)
     */
    public record Gap(Kind kind, SortedSet<String> missing, SortedSet<String> read,
            SortedSet<String> unread, SortedSet<String> withheld,
            SortedMap<String, SortedSet<RuleReadSurface.Source>> readSources)
    {

        /** Copies the collections. */
        public Gap
        {
            missing = new TreeSet<>(missing);
            read = new TreeSet<>(read);
            unread = new TreeSet<>(unread);
            withheld = new TreeSet<>(withheld);
            readSources = new TreeMap<>(readSources);
        }


        /**
         * A gap without provenance (a planted result).
         *
         * @param kind
         *            the set
         * @param missing
         *            the missing names
         * @param read
         *            the class-R names
         * @param unread
         *            the class-N names
         * @param withheld
         *            the withheld names
         */
        public Gap(Kind kind, SortedSet<String> missing, SortedSet<String> read,
                SortedSet<String> unread, SortedSet<String> withheld)
        {
            this(kind, missing, read, unread, withheld, new TreeMap<>());
        }
    }


    /**
     * One dataset block of one scenario.
     *
     * @param path
     *            the scenario, {@code /}-separated relative to the suites root
     * @param family
     *            its family
     * @param ruleId
     *            its rule
     * @param expect
     *            its verdict token
     * @param dataset
     *            the block's dataset name (upper case)
     * @param code
     *            the CDISC domain code the engine is handed for the block (upper case)
     * @param primary
     *            whether it is the scenario's {@code domain=} dataset
     * @param stamp
     *            whether the file is a generated IG-example stamp ({@code -igex})
     * @param standard
     *            the {@code standard version} the block was resolved at, or {@code -}
     * @param declared
     *            whether the scenario declares that version (else the rule's single bound one)
     * @param how
     *            how the expected set was found ({@code domain}, {@code suppqual},
     *            {@code adam:<structure>}, {@code cdash})
     * @param uncheckable
     *            the reason the block could not be checked, or {@code null}
     * @param gaps
     *            the gaps (none when the block lacks nothing)
     * @param note
     *            the scenario's {@code #note}, or {@code ""}
     */
    public record Block(String path, String family, String ruleId, String expect, String dataset,
            String code, boolean primary, boolean stamp, String standard, boolean declared,
            String how, @Nullable String uncheckable, List<Gap> gaps, String note)
    {

        /** Copies the gaps. */
        public Block
        {
            gaps = List.copyOf(gaps);
        }


        /** Whether the block was resolved and lacks nothing. */
        public boolean ok()
        {
            return uncheckable == null && gaps.isEmpty();
        }


        /** Whether the scenario is a {@code skipped} one. */
        public boolean skipped()
        {
            return "skipped".equals(expect);
        }


        /**
         * The canonical identity of a set of missing names of this block:
         * {@code path|dataset|names}, the names sorted and {@code ,}-joined (section 2 (c) 2).
         *
         * @param aNames
         *            the names
         * @return the identity
         */
        public String identity(Collection<String> aNames)
        {
            return path + "|" + dataset + "|" + String.join(",", new TreeSet<>(aNames));
        }


        /**
         * The freeze key of a gap: rule, family, stamp / hand, primary / sidecar, set.
         *
         * @param aKind
         *            the set
         * @return the key
         */
        public String key(Kind aKind)
        {
            return ruleId + " " + family + " " + (stamp ? "stamp" : "hand") + " "
                    + (primary ? "primary" : "sidecar") + " " + aKind;
        }
    }


    /**
     * The census result.
     *
     * @param files
     *            the scenario files parsed, as {@code /}-separated paths relative to the root
     * @param blocks
     *            every dataset block of every parsed file
     * @param unparsed
     *            {@code path: reason} of every file the parser refused (a red, never a silent drop)
     */
    public record Result(SortedSet<String> files, List<Block> blocks, List<String> unparsed)
    {

        /** Copies the collections. */
        public Result
        {
            files = new TreeSet<>(files);
            blocks = List.copyOf(blocks);
            unparsed = List.copyOf(unparsed);
        }
    }


    /**
     * The library seam: a {@code #library-ref} → the provider our store serves for it. Production
     * resolves through {@code ScenarioLibraryResolver} over the store factory; a control injects
     * any resolver (an empty store, C7).
     */
    @FunctionalInterface
    public interface Libraries
    {

        /**
         * The provider for a reference.
         *
         * @param aRef
         *            the reference
         * @return the provider, empty when the store does not serve it
         */
        Optional<MetadataProvider> resolve(LibraryRef aRef);
    }


    /**
     * The skip seam: the reason the runner gives for a {@code skipped} scenario, which tells
     * whether the run reached the variables gate at all (its text names a
     * {@code Requirements.Variables} facet) — never which names are withheld: those are derived
     * from the rule's requirements and the blocks, and the guard checks every one against this very
     * text (the independent oracle).
     */
    @FunctionalInterface
    public interface SkipCause
    {

        /**
         * The runner's skip reason.
         *
         * @param aPath
         *            the scenario, relative to the suites root
         * @param aScenario
         *            the parsed scenario
         * @param aRule
         *            the rule the harness runs for it
         * @return the reason, or {@code null} when the rule ran
         */
        @Nullable
        String reasonOf(String aPath, RuleTestScenario aScenario, Rule aRule);
    }

    /** The text by which a skip reason names the variables gate. */
    static final String VARIABLES_GATE = "Requirements.Variables.";

    private static final Pattern TWO_LETTER = Pattern.compile("[A-Z]{2}");

    private final Function<String, Map<String, Map<String, Rule>>> packages;

    private final Libraries libraries;

    private final @Nullable SkipCause skipCause;

    private final Map<String, Optional<MetadataProvider>> providerCache = new HashMap<>();

    /**
     * The read surfaces built so far, per rule OBJECT and dataset inputs ({@link SurfaceKey}). ⚠
     * Never key a rule by {@code System.identityHashCode} (at most 31 bits, not unique) or by
     * {@code getId()} ({@code null} for a package rule, whose identity is its {@code Core.Id} AND
     * its package): the former key {@code identityHashCode|getId()|…} handed a rule another rule's
     * surface whenever two hashes collided — a silent wrong read set, decided by the JVM's hash
     * sequence (DX-2145: in the full-corpus JVM only, COREJ-SDTM-2145 at SDTMIG 3.4 hashed as
     * COREJ-SDTM-2120 at 3.2 did, and its SUPPAE / SQAPMH files took 2120's surface — every parent
     * gap read as unread).
     */
    private final Map<SurfaceKey, RuleReadSurface> surfaceCache = new HashMap<>();

    /** The bucket of a rule in {@link #surfaceCache}: {@code System.identityHashCode}. */
    private final ToIntFunction<Object> identityHash;

    /**
     * A {@link #surfaceCache} key: the rule compared BY REFERENCE (its identity hash only picks the
     * bucket) and the dataset inputs the surface is built from.
     */
    private record SurfaceKey(Rule rule, int bucket, String dataset)
    {

        @Override
        public boolean equals(@Nullable Object aOther)
        {
            return aOther instanceof SurfaceKey k && k.rule == rule && k.dataset.equals(dataset);
        }


        @Override
        public int hashCode()
        {
            return 31 * bucket + dataset.hashCode();
        }
    }

    /**
     * A census over the given packages and libraries.
     *
     * @param aPackages
     *            family → its packages ({@link ScenarioRuleSelector#loadPackages}), the rules the
     *            harness runs
     * @param aLibraries
     *            the library resolver
     */
    public ScenarioReqColumnCensus(Function<String, Map<String, Map<String, Rule>>> aPackages,
            Libraries aLibraries)
    {
        this(aPackages, aLibraries, null);
    }


    /**
     * A census whose {@code skipped} scenarios are told apart by the runner's skip reason
     * ({@link SkipCause}): a run that stops before the variables gate withholds nothing.
     *
     * @param aPackages
     *            family → its packages
     * @param aLibraries
     *            the library resolver
     * @param aSkipCause
     *            the skip seam, or {@code null} (every skipped scenario reaches the gate)
     */
    public ScenarioReqColumnCensus(Function<String, Map<String, Map<String, Rule>>> aPackages,
            Libraries aLibraries, @Nullable SkipCause aSkipCause)
    {
        this(aPackages, aLibraries, aSkipCause, System::identityHashCode);
    }


    /**
     * A census whose rules are bucketed by {@code aIdentityHash} — the test seam that proves a
     * cached read surface is the asking rule's own: a test forces every rule into ONE bucket.
     */
    ScenarioReqColumnCensus(Function<String, Map<String, Map<String, Rule>>> aPackages,
            Libraries aLibraries, @Nullable SkipCause aSkipCause,
            ToIntFunction<Object> aIdentityHash)
    {
        packages = aPackages;
        libraries = aLibraries;
        skipCause = aSkipCause;
        identityHash = aIdentityHash;
    }


    /**
     * Runs the census over a suites root (its family subtrees).
     *
     * @param aRoot
     *            the {@code ruletestsuites/} root
     * @param aFamilies
     *            the families to walk
     * @return the result
     */
    public Result run(Path aRoot, List<String> aFamilies)
    {
        SidecarResolver sidecars;
        try
        {
            sidecars = SidecarResolver.rootedAt(aRoot);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException("the suites root is not a directory: " + aRoot, e);
        }
        SortedSet<String> files = new TreeSet<>();
        List<Block> blocks = new ArrayList<>();
        List<String> unparsed = new ArrayList<>();
        for (String family : aFamilies)
        {
            Path dir = aRoot.resolve(family);
            if (!Files.isDirectory(dir))
            {
                continue;
            }
            List<Path> cdts;
            try (Stream<Path> walk = Files.walk(dir))
            {
                cdts = walk.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".cdt")).sorted().toList();
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
            for (Path p : cdts)
            {
                String rel = relative(aRoot, p);
                files.add(rel);
                RuleTestScenario s;
                try
                {
                    s = RuleTestCdt.parse(Files.readString(p, StandardCharsets.UTF_8), p.toString(),
                            sidecars.includeResolver(p));
                }
                catch (IOException | RuntimeException e)
                {
                    unparsed.add(rel + ": " + e.getMessage());
                    continue;
                }
                blocks.addAll(blocks(rel, family, s));
            }
        }
        return new Result(files, blocks, unparsed);
    }


    /** A path relative to the root, {@code /}-separated. */
    static String relative(Path aRoot, Path aFile)
    {
        return aRoot.relativize(aFile).toString().replace('\\', '/');
    }


    /**
     * The blocks of one parsed scenario.
     *
     * @param aPath
     *            its path relative to the suites root
     * @param aFamily
     *            its family
     * @param aScenario
     *            the parsed scenario
     * @return its blocks, in file order
     */
    public List<Block> blocks(String aPath, String aFamily, RuleTestScenario aScenario)
    {
        List<Block> out = new ArrayList<>();
        Map<String, Map<String, Rule>> pkgs = packages.apply(aFamily);
        Rule rule = pkgs == null ? null : ScenarioRuleSelector.resolveIn(pkgs, aScenario);
        String expect = aScenario.getExpect() == null ? "-" : aScenario.getExpect().token();
        String note = aScenario.getNote() == null ? "" : aScenario.getNote();
        boolean stamp = aPath.contains("-igex");
        Version version = version(aScenario, pkgs);
        String primaryName = aScenario.getDomain() == null ? ""
                : aScenario.getDomain().toUpperCase(Locale.ROOT);
        Map<String, Set<String>> columnsByDataset = new HashMap<>();
        for (OverlayDataTable t : aScenario.getDatasets())
        {
            columnsByDataset.put(nameOf(t), upper(DatasetIdentity.datasetColumnNames(t)));
            String code = CdiscDomainResolver.cdiscDomainOf(t, aScenario.resolver());
            columnsByDataset.putIfAbsent(code.toUpperCase(Locale.ROOT),
                    upper(DatasetIdentity.datasetColumnNames(t)));
        }
        List<String> cause = rule == null || !"skipped".equals(expect) ? List.of()
                : withheldCause(aPath, aScenario, rule, primaryName, columnsByDataset);
        for (OverlayDataTable t : aScenario.getDatasets())
        {
            String ds = nameOf(t);
            boolean primary = ds.equals(primaryName);
            String code = CdiscDomainResolver.cdiscDomainOf(t, aScenario.resolver())
                    .toUpperCase(Locale.ROOT);
            String standard = version.ref == null ? "-"
                    : version.ref.getStandard() + " " + version.ref.getVersion();
            if (rule == null)
            {
                out.add(new Block(aPath, aFamily, aScenario.getCoreId(), expect, ds, code, primary,
                        stamp, standard, version.declared, "-", "no-rule", List.of(), note));
                continue;
            }
            if (version.ref == null)
            {
                out.add(new Block(aPath, aFamily, aScenario.getCoreId(), expect, ds, code, primary,
                        stamp, standard, false, "-", version.reason, List.of(), note));
                continue;
            }
            Optional<MetadataProvider> provider = provider(version.ref);
            if (provider.isEmpty())
            {
                out.add(new Block(aPath, aFamily, aScenario.getCoreId(), expect, ds, code, primary,
                        stamp, standard, version.declared, "-", "not-served", List.of(), note));
                continue;
            }
            Expected expected = expected(version.ref, provider.get(), t, ds, code);
            if (expected.uncheckable != null)
            {
                out.add(new Block(aPath, aFamily, aScenario.getCoreId(), expect, ds, code, primary,
                        stamp, standard, version.declared, expected.how, expected.uncheckable,
                        List.of(), note));
                continue;
            }
            Set<String> have = columnsByDataset.get(ds);
            RuleReadSurface.View view = surface(rule, aScenario, primary ? t : primaryOf(aScenario),
                    primaryName).view(ds, primary);
            SortedSet<String> detector = primary && expected.how.startsWith("adam:")
                    ? detectorReads(rule, t, code, primaryName, expected, have, view, cause, ds)
                    : new TreeSet<>();
            List<Gap> gaps = new ArrayList<>();
            for (Map.Entry<Kind, Map<String, String>> e : expected.sets.entrySet())
            {
                SortedSet<String> missing = new TreeSet<>();
                for (String name : e.getValue().keySet())
                {
                    if (!present(name, have))
                    {
                        missing.add(name);
                    }
                }
                if (missing.isEmpty())
                {
                    continue;
                }
                SortedSet<String> withheld = new TreeSet<>();
                SortedSet<String> read = new TreeSet<>();
                SortedSet<String> unread = new TreeSet<>();
                SortedMap<String, SortedSet<RuleReadSurface.Source>> readSources = new TreeMap<>();
                for (String m : missing)
                {
                    String core = e.getValue().get(m);
                    SortedSet<RuleReadSurface.Source> src = sources(view, m, core);
                    if (detector.contains(m))
                    {
                        src.add(RuleReadSurface.Source.SCOPE_DETECTOR);
                    }
                    if (withheld(cause, m, ds, code, primary))
                    {
                        withheld.add(m);
                    }
                    else if (!src.isEmpty())
                    {
                        read.add(m);
                        readSources.put(m, src);
                    }
                    else
                    {
                        unread.add(m);
                    }
                }
                gaps.add(new Gap(e.getKey(), missing, read, unread, withheld, readSources));
            }
            out.add(new Block(aPath, aFamily, aScenario.getCoreId(), expect, ds, code, primary,
                    stamp, standard, version.declared, expected.how, null, gaps, note));
        }
        return out;
    }


    /**
     * The sources through which the view reads a missing name, empty when it does not (a pattern
     * name of the expected set — {@code TRTxxP}, an ADaM {@code --TERM} — is read when the rule
     * reads a name it matches, or writes the same pattern).
     */
    static SortedSet<RuleReadSurface.Source> sources(RuleReadSurface.View aView, String aMissing,
            @Nullable String aCore)
    {
        SortedSet<RuleReadSurface.Source> out = new TreeSet<>(aView.sourcesOf(aMissing, aCore));
        Pattern p = namePattern(aMissing);
        if (p == null)
        {
            return out;
        }
        aView.names().forEach((n, src) ->
        {
            if (p.matcher(n).matches())
            {
                out.addAll(src);
            }
        });
        for (RuleReadSurface.NamePattern np : aView.patterns())
        {
            if (np.authored().equalsIgnoreCase(aMissing) || (np.regex() == null
                    && (np.cores() == null || aCore == null || np.cores().contains(aCore))))
            {
                out.add(np.source());
            }
        }
        return out;
    }


    private static @Nullable OverlayDataTable primaryOf(RuleTestScenario aScenario)
    {
        return aScenario.primaryTable();
    }


    private RuleReadSurface surface(Rule aRule, RuleTestScenario aScenario,
            @Nullable OverlayDataTable aPrimary, String aPrimaryName)
    {
        String code = aPrimary == null ? aPrimaryName
                : CdiscDomainResolver.cdiscDomainOf(aPrimary, aScenario.resolver());
        SurfaceKey key = new SurfaceKey(aRule, identityHash.applyAsInt(aRule),
                aPrimaryName + "|" + code + "|" + (aPrimary == null ? "" : apKey(aPrimary, code)));
        return surfaceCache.computeIfAbsent(key,
                k -> RuleReadSurface.of(aRule, aPrimary, code, aPrimaryName));
    }


    /** The AP suffix the prefix reads from the data (an AP-- dataset), else empty. */
    private static String apKey(OverlayDataTable aTable, String aCode)
    {
        String p = DatasetIdentity.variableWildcardPrefix(aTable, aCode);
        return p == null ? "" : p;
    }


    private static String nameOf(OverlayDataTable aTable)
    {
        String n = aTable.getMetaData().getName();
        return n == null ? "" : n.toUpperCase(Locale.ROOT);
    }


    private static Set<String> upper(Collection<String> aNames)
    {
        Set<String> out = new LinkedHashSet<>();
        aNames.forEach(n -> out.add(n.toUpperCase(Locale.ROOT)));
        return out;
    }


    /** Whether a name (or, for a pattern name, any expansion of it) is a column. */
    static boolean present(String aName, Set<String> aHave)
    {
        if (aHave.contains(aName.toUpperCase(Locale.ROOT)))
        {
            return true;
        }
        Pattern p = namePattern(aName);
        return p != null && aHave.stream().anyMatch(c -> p.matcher(c).matches());
    }


    /**
     * The pattern of an expected-set name written as a template ({@code TRTxxP}, {@code --TERM} of
     * an ADaM structure), else {@code null}.
     */
    static @Nullable Pattern namePattern(String aName)
    {
        if (aName.startsWith("--"))
        {
            return Pattern.compile("[A-Z]{2}" + Pattern.quote(aName.substring(2)),
                    Pattern.CASE_INSENSITIVE);
        }
        return WildcardExpander.scopeVariableWildcardPattern(aName);
    }

    // ---- the version --------------------------------------------------------------------------

    private record Version(@Nullable LibraryRef ref, boolean declared, String reason)
    {
    }

    private static Version version(RuleTestScenario aScenario,
            @Nullable Map<String, Map<String, Rule>> aPackages)
    {
        if (aScenario.getLibraryRef() != null)
        {
            return new Version(aScenario.getLibraryRef(), true, "");
        }
        MapBackedLibraryMetadataProvider lib = aScenario.getLibrary();
        if (lib != null && !ScenarioRuleSelector.UNDECLARED_STANDARD.equals(lib.getStandard()))
        {
            return new Version(ref(lib.getStandard(), lib.getVersion()), true, "");
        }
        // undeclared: the rule's single bound version in its family's packages (RV-MFX2 L1)
        List<String> holding = new ArrayList<>();
        if (aPackages != null)
        {
            aPackages.forEach((k, v) ->
            {
                if (v != null && v.containsKey(aScenario.getCoreId()))
                {
                    holding.add(k);
                }
            });
        }
        if (holding.size() != 1)
        {
            return new Version(null, false, holding.isEmpty() ? "no-rule" : "no-version");
        }
        String key = holding.get(0);
        int dash = key.indexOf('-');
        String standard = key.substring(0, dash);
        if ("tig".equals(standard))
        {
            return new Version(null, false, "no-version tig");
        }
        return new Version(ref(standard, key.substring(dash + 1)), false, "");
    }


    /**
     * A reference in the {@code #library-ref} spelling: a SEND sub-standard written
     * {@code standard=sendig-dart version=1-2} is {@code sendig} / {@code dart-1-2}, the key the
     * store serves it under.
     */
    static LibraryRef ref(String aStandard, String aVersion)
    {
        String std = aStandard.toLowerCase(Locale.ROOT);
        if (std.startsWith("sendig-"))
        {
            return LibraryRef.builder().standard("sendig")
                    .version(std.substring("sendig-".length()) + "-" + aVersion).build();
        }
        return LibraryRef.builder().standard(aStandard).version(aVersion).build();
    }


    private Optional<MetadataProvider> provider(LibraryRef aRef)
    {
        String key = aRef.getStandard() + "|" + aRef.getVersion() + "|" + aRef.getProducts() + "|"
                + aRef.getSubstandard();
        return providerCache.computeIfAbsent(key, k ->
        {
            // a store-backed ref keeps its products; its CT pins do not change the variables
            LibraryRef bare = LibraryRef.builder().standard(aRef.getStandard())
                    .version(aRef.getVersion()).products(aRef.getProducts())
                    .substandard(aRef.getSubstandard()).companion(LibraryRef.COMPANION_NONE)
                    .build();
            try
            {
                return libraries.resolve(bare);
            }
            catch (RuntimeException e)
            {
                return Optional.empty();
            }
        });
    }

    // ---- the expected sets --------------------------------------------------------------------

    private record Expected(Map<Kind, Map<String, String>> sets, String how,
            @Nullable String uncheckable)
    {
    }

    private static Expected expected(LibraryRef aRef, MetadataProvider aProvider,
            OverlayDataTable aTable, String aDataset, String aCode)
    {
        String family = aRef.family();
        if (family.startsWith("adam"))
        {
            return adam(aProvider, aTable, aDataset);
        }
        String prefix = DatasetIdentity.variableWildcardPrefix(aTable, aCode);
        boolean cdash = family.startsWith("cdash");
        String lookup = null;
        CdashPlacement placement = null;
        String how = "domain";
        for (String candidate : candidates(aDataset, aCode))
        {
            // a CDASH IG's scenario-only domain answers through the dataset's placement (DS-D14)
            CdashPlacement place = cdash
                    ? CdashPlacement.of(aTable, candidate, aProvider.cdashScenarioRoster())
                    : null;
            List<String> order = place == null ? aProvider.getColumnOrder(candidate)
                    : aProvider.getColumnOrder(candidate, place);
            if (!order.isEmpty())
            {
                lookup = candidate;
                placement = place;
                how = cdash ? "cdash"
                        : candidate.equals("SUPPQUAL") ? "suppqual"
                                : candidate.equals(aDataset) ? "domain" : "split";
                break;
            }
        }
        if (lookup == null)
        {
            return new Expected(Map.of(), "-", cdash ? "not-in-library cdash" : "not-in-library");
        }
        Map<Kind, Map<String, String>> sets = new TreeMap<>();
        if (cdash)
        {
            sets.put(Kind.REQ, cores(aProvider, lookup, "HR", prefix, placement));
            return new Expected(sets, how, null);
        }
        sets.put(Kind.REQ, cores(aProvider, lookup, "Req", prefix, null));
        sets.put(Kind.EXP, cores(aProvider, lookup, "Exp", prefix, null));
        return new Expected(sets, how, null);
    }


    private static List<String> candidates(String aDataset, String aCode)
    {
        List<String> out = new ArrayList<>();
        out.add(aDataset);
        if (!aCode.equals(aDataset))
        {
            out.add(aCode);
        }
        if (aDataset.startsWith("SUPP") || aDataset.startsWith("SQ"))
        {
            out.add("SUPPQUAL");
        }
        if (aDataset.length() > 2 && TWO_LETTER.matcher(aDataset.substring(0, 2)).matches())
        {
            out.add(aDataset.substring(0, 2));
        }
        return out;
    }


    /** The names of one core, {@code --} resolved, name → core. */
    private static Map<String, String> cores(MetadataProvider aProvider, String aDomain,
            String aCore, @Nullable String aPrefix, @Nullable CdashPlacement aPlacement)
    {
        Map<String, String> out = new TreeMap<>();
        List<String> names = aPlacement == null
                ? aProvider.getColumnOrderOfCores(aDomain, Set.of(aCore))
                : aProvider.getColumnOrderOfCores(aDomain, Set.of(aCore), aPlacement);
        for (String n : names)
        {
            String name = n.startsWith("--") && aPrefix != null ? aPrefix + n.substring(2) : n;
            out.put(name.toUpperCase(Locale.ROOT), aCore);
        }
        return out;
    }


    private static Expected adam(MetadataProvider aProvider, OverlayDataTable aTable,
            String aDataset)
    {
        String declared = ScenarioDeclaredScopeProvider.effectiveDeclaredStructure(aTable);
        List<String> structures = declared != null
                ? AdamDataStructureDetector.structureSet(declared)
                : AdamStructureContext.detectAll(aTable.getMetaData(), null, aProvider);
        if (structures.isEmpty() || AdamDataStructureDetector.OTHER.equals(structures.get(0)))
        {
            return new Expected(Map.of(), "adam:" + AdamDataStructureDetector.OTHER, "adam-other");
        }
        List<String> declaredSub = ScenarioDeclaredScopeProvider.declaredSubclasses(aTable);
        List<String> subclasses = declaredSub.isEmpty()
                ? AdamStructureContext.detectSubclasses(aTable.getMetaData(), null, aProvider,
                        structures)
                : declaredSub;
        for (String token : structures)
        {
            List<String> req = aProvider.getRequiredVariablesForStructure(token, subclasses);
            if (req != null)
            {
                Map<String, String> names = new TreeMap<>();
                adamNames(req, aProvider, aTable, structures, subclasses)
                        .forEach(n -> names.put(keepMarkers(n), "Req"));
                Map<Kind, Map<String, String>> sets = new TreeMap<>();
                sets.put(Kind.REQ, names);
                return new Expected(sets, "adam:" + token, null);
            }
        }
        return new Expected(Map.of(), "adam:" + structures.get(0),
                "adam-structure-not-served " + aDataset);
    }


    /**
     * The published names production demands of the dataset ({@code LibraryLists}'
     * {@code resolvePublishedNames}, mirrored with the same public pieces): a {@code --} name
     * resolves to the dataset's single source domain when its topic template applies, else it is
     * not demanded; a name carrying another SDTM domain's prefix is not demanded of a dataset whose
     * occurrence variables name other domains and not this one. A template name ({@code TRTxxP})
     * stays a template: it is present when a column matches it.
     */
    private static List<String> adamNames(List<String> aPublished, MetadataProvider aProvider,
            OverlayDataTable aTable, List<String> aStructures, List<String> aSubclasses)
    {
        AdamSourceDomain.SourceDomains sources = AdamSourceDomain.domainsOf(aTable);
        String source = AdamSourceDomain.singleDomainOf(sources);
        String sourceClass = source == null ? null
                : AdamSourceDomain.observationClassOf(sources, source);
        String domain = CdiscDomainResolver.cdiscDomainOf(aTable);
        List<String> out = new ArrayList<>();
        for (String name : aPublished)
        {
            if (name.contains("--"))
            {
                if (source != null && AdamSourceDomain.topicTemplateApplies(name, sourceClass))
                {
                    out.add(name.replace("--", source));
                }
                continue;
            }
            Map<String, String> attributes = aProvider.getVariableMetadata(aTable, aStructures,
                    aSubclasses, domain, name);
            String carried = AdamSourceDomain.carriedDomainOf(name,
                    attributes == null ? null : attributes.get("description"));
            if (carried != null && AdamSourceDomain.carriesAnotherDomain(sources, carried))
            {
                continue;
            }
            out.add(name);
        }
        return out;
    }


    /** An ADaM name keeps its lower-case template markers ({@code TRTxxP}); else upper case. */
    private static String keepMarkers(String aName)
    {
        return WildcardExpander.scopeVariableWildcardPattern(aName) != null ? aName
                : aName.toUpperCase(Locale.ROOT);
    }

    // ---- withheld -----------------------------------------------------------------------------


    private List<String> withheldCause(String aPath, RuleTestScenario aScenario, Rule aRule,
            String aPrimaryName, Map<String, Set<String>> aColumns)
    {
        if (skipCause != null)
        {
            String reason = skipCause.reasonOf(aPath, aScenario, aRule);
            if (reason == null || !reason.contains(VARIABLES_GATE))
            {
                return List.of(); // the run stopped before the variables gate, or ran
            }
        }
        return gateCause(aRule, aPrimaryName, aColumns);
    }


    /**
     * The entries the variables gate stops on, in the gate's order (the format's table,
     * {@code README-CDT.md}; the engine reports the first unmet facet): the first missing
     * {@code All} entry; else the members of the first {@code Any} group with no member present;
     * else nothing when a {@code None} entry is present (the cause is a present column); else the
     * missing members of the first partly-present {@code All_Or_None} group. Empty when every facet
     * is met.
     *
     * @param aRule
     *            the rule
     * @param aPrimaryName
     *            the evaluated dataset's name
     * @param aColumns
     *            dataset (and domain code) → its columns, upper case
     * @return the entries as authored
     */
    static List<String> gateCause(Rule aRule, String aPrimaryName,
            Map<String, Set<String>> aColumns)
    {
        VariableRequirement req = aRule.effectiveVariableRequirement();
        if (req == null)
        {
            return List.of();
        }
        if (req.getAll() != null)
        {
            for (String e : req.getAll())
            {
                if (!memberPresent(e, aPrimaryName, aColumns))
                {
                    return List.of(e);
                }
            }
        }
        if (req.getAnyGroups() != null)
        {
            for (List<String> g : req.getAnyGroups())
            {
                if (g.stream().noneMatch(e -> memberPresent(e, aPrimaryName, aColumns)))
                {
                    return List.copyOf(g);
                }
            }
        }
        if (req.getNone() != null
                && req.getNone().stream().anyMatch(e -> memberPresent(e, aPrimaryName, aColumns)))
        {
            return List.of();
        }
        if (req.getAllOrNoneGroups() != null)
        {
            for (List<String> g : req.getAllOrNoneGroups())
            {
                List<String> absent = g.stream()
                        .filter(e -> !memberPresent(e, aPrimaryName, aColumns)).toList();
                if (!absent.isEmpty() && absent.size() < g.size())
                {
                    return absent;
                }
            }
        }
        return List.of();
    }


    /**
     * Whether a missing name of a block is withheld: an entry of the gate's cause names it.
     *
     * @param aCause
     *            the cause ({@link #gateCause})
     * @param aMissing
     *            the missing name
     * @param aDataset
     *            the block's dataset
     * @param aCode
     *            its domain code
     * @param aPrimary
     *            whether it is the evaluated dataset
     * @return the answer
     */
    static boolean withheld(List<String> aCause, String aMissing, String aDataset, String aCode,
            boolean aPrimary)
    {
        return aCause.stream().anyMatch(e -> targets(e, aMissing, aDataset, aCode, aPrimary));
    }


    /**
     * The scope-detector reads of an ADaM primary block
     * ({@link RuleReadSurface#scopeDetectorReads}, one surface, RV-MFXP2 L1): its would-be unread
     * names — missing, withheld by nothing, read by no other source, no pattern — added TOGETHER,
     * as the padding harness pads them (CL-A L4, MFX-P2: COREJ-ADAM-0741 / PMDA-AD0258 — an
     * {@code AETERM} pad made {@code ADVERSE EVENT} detected and the rule ran). The surface is
     * built fresh on this block's table (the cached surfaces are keyed without one).
     */
    private static SortedSet<String> detectorReads(Rule aRule, OverlayDataTable aTable,
            String aCode, String aPrimaryName, Expected aExpected, Set<String> aHave,
            RuleReadSurface.View aView, List<String> aCause, String aDataset)
    {
        Scope scope = aRule.getScope();
        if (scope == null || (scope.getDataStructures() == null && scope.getSubclasses() == null))
        {
            return new TreeSet<>();
        }
        SortedSet<String> candidates = new TreeSet<>();
        for (Map.Entry<Kind, Map<String, String>> e : aExpected.sets.entrySet())
        {
            for (String name : e.getValue().keySet())
            {
                if (!present(name, aHave) && namePattern(name) == null
                        && !withheld(aCause, name, aDataset, aCode, true)
                        && sources(aView, name, e.getValue().get(name)).isEmpty())
                {
                    candidates.add(name);
                }
            }
        }
        return RuleReadSurface.of(aRule, aTable, aCode, aPrimaryName)
                .scopeDetectorReads(candidates);
    }


    /** Whether an entry names the missing column of this block. */
    private static boolean targets(String aEntry, String aMissing, String aDataset, String aCode,
            boolean aPrimary)
    {
        ScopeVariableEntry e = ScopeVariableEntry.parse(aEntry);
        String q = e.qualifier() == null ? null : e.qualifier().toUpperCase(Locale.ROOT);
        if (q == null ? !aPrimary : !(q.equals(aDataset) || q.equals(aCode)))
        {
            return false;
        }
        String v = resolve(e.variable(), q == null ? aCode : q);
        Pattern p = entryPattern(v);
        return p != null ? p.matcher(aMissing).matches() : v.equalsIgnoreCase(aMissing);
    }


    /** Whether an entry's column is present in the block it names. */
    private static boolean memberPresent(String aEntry, String aPrimaryName,
            Map<String, Set<String>> aColumns)
    {
        ScopeVariableEntry e = ScopeVariableEntry.parse(aEntry);
        String q = e.qualifier() == null ? aPrimaryName : e.qualifier().toUpperCase(Locale.ROOT);
        Set<String> have = aColumns.get(q);
        if (have == null)
        {
            return false;
        }
        String v = resolve(e.variable(), q);
        Pattern p = entryPattern(v);
        return p != null ? have.stream().anyMatch(c -> p.matcher(c).matches())
                : have.contains(v.toUpperCase(Locale.ROOT));
    }


    /**
     * A gate entry's pattern as the gate compiles it: a {@code /…/} regex or a glob, else the
     * wildcard markers; {@code null} for a literal.
     */
    private static @Nullable Pattern entryPattern(String aVariable)
    {
        Pattern p = ScopeMatcher.scopePattern(aVariable);
        return p != null ? p : WildcardExpander.scopeVariableWildcardPattern(aVariable);
    }


    private static String resolve(String aVariable, String aDataset)
    {
        if (!aVariable.startsWith("--"))
        {
            return aVariable;
        }
        String prefix = DatasetIdentity.variableWildcardPrefix(null, aDataset);
        return (prefix == null ? "" : prefix) + aVariable.substring(2);
    }

    // ---- the TSV ------------------------------------------------------------------------------


    /**
     * One TSV line per block and set (an OK or UNCHECKABLE block: one line).
     *
     * @param aResult
     *            the result
     * @return the lines
     */
    public static List<String> tsv(Result aResult)
    {
        List<String> out = new ArrayList<>();
        out.add("family\tpath\trule\texpect\tdataset\trole\tkind\tstandard\tdeclared\thow\tverdict"
                + "\tset\tmissing\tread\tunread\twithheld\tsources");
        for (Block b : aResult.blocks())
        {
            String head = String.join("\t", b.family(), b.path(), b.ruleId(), b.expect(),
                    b.dataset(), b.primary() ? "P" : "S", b.stamp() ? "stamp" : "hand",
                    b.standard(), b.declared() ? "Y" : "N", b.how());
            if (b.uncheckable() != null)
            {
                out.add(head + "\tUNCHECKABLE " + b.uncheckable() + "\t-\t-\t-\t-\t-\t-");
            }
            else if (b.gaps().isEmpty())
            {
                out.add(head + "\tOK\t-\t-\t-\t-\t-\t-");
            }
            for (Gap g : b.gaps())
            {
                out.add(head + "\tGAP\t" + g.kind() + "\t" + join(g.missing()) + "\t"
                        + join(g.read()) + "\t" + join(g.unread()) + "\t" + join(g.withheld())
                        + "\t" + provenance(g));
            }
        }
        return out;
    }


    private static String provenance(Gap aGap)
    {
        List<String> out = new ArrayList<>();
        aGap.readSources().forEach((n, src) ->
        {
            List<String> names = new ArrayList<>();
            src.forEach(x -> names.add(x.name()));
            out.add(n + ":" + String.join("+", names));
        });
        return out.isEmpty() ? "-" : String.join(",", out);
    }


    private static String firstWord(String aText)
    {
        int sp = aText.indexOf(' ');
        return sp < 0 ? aText : aText.substring(0, sp);
    }


    private static String join(Collection<String> aNames)
    {
        return aNames.isEmpty() ? "-" : String.join(",", aNames);
    }


    /**
     * Counts of a result, as {@code name → count} (the P0 figures).
     *
     * @param aResult
     *            the result
     * @return the counts
     */
    public static SortedMap<String, Long> counts(Result aResult)
    {
        SortedMap<String, Long> c = new TreeMap<>();
        Map<String, Set<String>> files = new TreeMap<>();
        for (Block b : aResult.blocks())
        {
            c.merge("blocks", 1L, Long::sum);
            if (b.uncheckable() != null)
            {
                c.merge("blocks.uncheckable." + firstWord(b.uncheckable()), 1L, Long::sum);
                continue;
            }
            c.merge("blocks.resolved", 1L, Long::sum);
            c.merge("blocks.resolved." + (b.declared() ? "declared" : "fallback"), 1L, Long::sum);
            if (b.gaps().isEmpty())
            {
                c.merge("blocks.ok", 1L, Long::sum);
            }
            for (Gap g : b.gaps())
            {
                String k = g.kind().name();
                String exe = b.skipped() ? "skipped" : "executing";
                c.merge("gap." + k, 1L, Long::sum);
                files.computeIfAbsent("gap." + k, x -> new TreeSet<>()).add(b.path());
                if (!g.read().isEmpty())
                {
                    c.merge("gap." + k + ".R." + exe, 1L, Long::sum);
                    c.merge("gap." + k + ".R." + exe + "." + (b.stamp() ? "stamp" : "hand"), 1L,
                            Long::sum);
                    files.computeIfAbsent("gap." + k + ".R." + exe, x -> new TreeSet<>())
                            .add(b.path());
                }
                else if (!g.unread().isEmpty())
                {
                    c.merge("gap." + k + ".N." + exe, 1L, Long::sum);
                }
                else
                {
                    c.merge("gap." + k + ".W-only", 1L, Long::sum);
                }
                if (!g.withheld().isEmpty())
                {
                    c.merge("gap." + k + ".withheld-blocks", 1L, Long::sum);
                }
                if (!g.unread().isEmpty())
                {
                    c.merge("gap." + k + ".has-N", 1L, Long::sum);
                }
            }
        }
        files.forEach((k, v) -> c.put("files." + k, (long) v.size()));
        c.put("files", (long) aResult.files().size());
        c.put("files.unparsed", (long) aResult.unparsed().size());
        return c;
    }
}
