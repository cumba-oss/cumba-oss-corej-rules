package net.cumba.corej.core.census;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.LegScopes;
import net.cumba.corej.core.census.PerDomainCopyCensus.Census;
import net.cumba.corej.core.census.PerDomainCopyCensus.CopySet;
import net.cumba.corej.core.census.PerDomainCopyCensus.SetClass;
import net.cumba.corej.core.exec.MetadataProvider;
import net.cumba.corej.core.metadata.MetadataLibraryProvider;
import net.cumba.corej.core.metadata.store.StoreMetadataProviderFactory;
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import net.cumba.datatable.testkit.MockTable;
import org.jspecify.annotations.Nullable;

/**
 * The reach classifier (meta {@code PLAN-bugfix-corej-rule-per-domain-copies} 3.4): the legs a
 * merged survivor would <b>gain</b> under a widening, each classified.
 *
 * <p>
 * The default merge is the per-version union (3.11): at every package the survivor's scope is the
 * union of the scopes of the members binding that package, so it gains <b>no</b> leg — proven where
 * it can be, on the merged survivor: {@code PerDomainCopyMerge} reads its package views back
 * against the union, and the merge proof's arm 1 ({@code MergeEquivalenceArm}) reds a GAINED pair.
 * (This class no longer claims it: its own per-version check compared the members with themselves,
 * a tautology — RV-MRGa L3.) A widening — the single-{@code Scope} union across versions, or a
 * generalisation to a class — gains legs, and each gained leg is:
 * </p>
 * <ul>
 * <li>{@link Reach#INERT} — no IG-shaped finding can move: our metadata store's IG table of that
 * package lacks the domain, or lacks a {@code Requirements.Variables.All} variable <b>and</b> the
 * model's walk of the domain's class lacks it ({@link #modelAdmitted}: the class's variables and
 * the general observations' Identifiers and Timing — else a sponsor may add it, SDTMIG 3.4 section
 * 2.5, and the leg is live). A rule without {@code Requirements} is INERT only where the domain
 * itself is absent;</li>
 * <li>{@link Reach#GROUNDED} — a decision row cites an authority at that version for the reach
 * ({@code grounds}: {@code <set key>|<package>|<dataset>} → citation);</li>
 * <li>{@link Reach#LIVE} — neither. ⛔ A general member's gained leg (a class / {@code ALL} /
 * structure scope carried to a package it did not bind) is LIVE unless GROUNDED: the store cannot
 * speak for sponsor-defined or ADaM datasets.</li>
 * </ul>
 * <p>
 * A LIVE leg is simply not widened: that version keeps its union scope (3.4).
 * </p>
 */
public final class ReachClassifier
{

    /** A gained leg's class. */
    public enum Reach
    {
        INERT, GROUNDED, LIVE
    }


    /**
     * One gained leg.
     *
     * @param setKey
     *            the census set
     * @param pkg
     *            the package ({@code "<name> <version>"})
     * @param dataset
     *            the domain, or the general scope's text
     * @param general
     *            whether a general (class / ALL / structure) scope is carried
     * @param reach
     *            its class
     * @param why
     *            the reason
     */
    public record Leg(String setKey, String pkg, String dataset, boolean general, Reach reach,
            String why)
    {
    }


    /** The IG and model tables of one package, as our metadata store has them. */
    public interface Library
    {

        /** Whether the store holds this package at all. */
        boolean known();


        /** Whether the IG defines {@code aDomain} in this package. */
        boolean defines(String aDomain);


        /** The IG's variables of {@code aDomain}. */
        Set<String> variables(String aDomain);


        /** The model class of {@code aDomain}, or null. */
        @Nullable
        String classOf(String aDomain);


        /** The model class table's variables of {@code aClass} ({@code --} names). */
        Set<String> classVariables(String aClass);


        /**
         * The domains the IG defines in this package (the merge proof's universe of IG datasets).
         *
         * @return the IG's dataset names; empty when the store does not know the package
         */
        default Set<String> domains()
        {
            return Set.of();
        }


        /**
         * The IG's core designation of {@code aVariable} in {@code aDomain} as the store serves it
         * ({@code Req} / {@code Exp} / {@code Perm}; CDASHIG {@code HR} / {@code R/C} / {@code O}),
         * or null when the store does not define the variable there.
         *
         * @param aDomain
         *            the dataset
         * @param aVariable
         *            the variable, as the store names it
         * @return the core, or null
         */
        default @Nullable String core(String aDomain, String aVariable)
        {
            return null;
        }


        /**
         * The store's derived walk of a dataset the IG prints no table for (a SUPP / SQ dataset:
         * {@link MetadataProvider#getStandardVariablesDetailed}, which builds SQAPMH with APID Req
         * and USUBJID Perm from the model's AP class): name (upper case) → core, or null when the
         * store serves no walk (FOLD-CENFIX, STORE-AP).
         *
         * @param aDataset
         *            the dataset
         * @return name → core, or null
         */
        default @Nullable Map<String, String> standardCores(String aDataset)
        {
            return null;
        }


        /**
         * The fields of a CDASH domain the IG publishes only in its scenarios (no domain-level
         * field table: CDASHIG 2.x EG, LB, …), as the store serves them
         * ({@link MetadataProvider#cdashScenarioRoster}): name (upper case) → core, HR only where
         * EVERY scenario (counted as distinct scenarios) carries the field as HR; a field HR in
         * only some scenarios reads {@code O} (a scenario without it, or with a weaker core, makes
         * its absence legitimate); a field never HR keeps its core; null when the domain has a
         * field table or no scenario (LF-CENFIX M-2, XL-CENFIX L-2).
         *
         * @param aDomain
         *            the domain
         * @return name → core, or null
         */
        default @Nullable Map<String, String> scenarioCores(String aDomain)
        {
            return null;
        }


        /**
         * The SDTM model's walk of one observation class for {@code aDomain}, as the store serves
         * it to the engine ({@link MetadataProvider#getStandardModelVariablesForClass}: the model
         * the IG's {@code modelHref} names, {@code --} substituted with the dataset's code): name →
         * its model role ({@code Identifier}, {@code Topic}, {@code Timing}, {@code … Qualifier}).
         * The class {@code GENERAL OBSERVATIONS} walks the Identifier and Timing variables every
         * general-observation dataset may carry (SDTMIG 3.4 section 2.5) — the route census's model
         * rule ({@code PLAN-corej-route-coverage} RC-C17). ⚠ {@link #classVariables} answers
         * nothing on the store (its harness fallback is empty there), which is why this method
         * exists beside it.
         *
         * @param aDomain
         *            the dataset
         * @param aClass
         *            the normalised class ({@code FINDINGS}, {@code GENERAL OBSERVATIONS}, …)
         * @return name → role, empty when the store serves no walk (an ADaM or CDASH package, a
         *         class the model does not carry)
         */
        default Map<String, String> modelVariables(String aDomain, String aClass)
        {
            return Map.of();
        }
    }

    private ReachClassifier()
    {
    }


    /**
     * The legs the single-{@code Scope} union gains: every member's datasets, at every package the
     * set binds, minus what the members binding that package reach — each classified.
     *
     * @param aSet
     *            the census set
     * @param aRules
     *            id → authored tree
     * @param aLibraries
     *            package → its library
     * @param aGrounds
     *            {@code <set key>|<package>|<dataset>} → the citation that grounds the reach
     * @return the gained legs
     */
    public static List<Leg> gainedUnderSingleScopeUnion(CopySet aSet, Map<String, JsonNode> aRules,
            Function<String, Library> aLibraries, Map<String, String> aGrounds)
    {
        Map<String, Set<String>> reached = reachedByPackage(aSet, aRules);
        Map<String, String> owner = new LinkedHashMap<>();
        Set<String> all = new LinkedHashSet<>();
        for (String id : aSet.ids())
        {
            for (JsonNode scope : LegScopes.distinctScopes(aRules.get(id)))
            {
                for (String d : datasetsOf(scope))
                {
                    all.add(d);
                    owner.putIfAbsent(d, id);
                }
            }
        }
        List<Leg> out = new ArrayList<>();
        for (Map.Entry<String, Set<String>> e : reached.entrySet())
        {
            String pkg = e.getKey();
            for (String d : all)
            {
                if (e.getValue().contains(d))
                {
                    continue;
                }
                boolean general = !d.matches("[A-Z]{2}");
                String ground = aGrounds.get(aSet.key() + "|" + pkg + "|" + d);
                Leg leg;
                if (ground != null)
                {
                    leg = new Leg(aSet.key(), pkg, d, general, Reach.GROUNDED, ground);
                }
                else if (general)
                {
                    leg = new Leg(aSet.key(), pkg, d, true, Reach.LIVE,
                            "a general scope carried to a package it did not bind: LIVE unless"
                                    + " GROUNDED");
                }
                else
                {
                    leg = classifyDomainLeg(aSet.key(), pkg, d,
                            requirements(aRules.get(Objects.requireNonNull(owner.get(d))), d),
                            aLibraries.apply(pkg));
                }
                out.add(leg);
            }
        }
        return out;
    }


    /** One domain leg against the store: INERT or LIVE (3.4). */
    static Leg classifyDomainLeg(String aSetKey, String aPkg, String aDomain,
            List<String> aRequired, Library aLibrary)
    {
        if (!aLibrary.known())
        {
            return new Leg(aSetKey, aPkg, aDomain, false, Reach.LIVE,
                    "no store product for " + aPkg + ": INERT cannot be shown");
        }
        if (!aLibrary.defines(aDomain))
        {
            return new Leg(aSetKey, aPkg, aDomain, false, Reach.INERT,
                    aDomain + " is not defined at " + aPkg);
        }
        if (aRequired.isEmpty())
        {
            return new Leg(aSetKey, aPkg, aDomain, false, Reach.LIVE,
                    "no Requirements: INERT only where the domain is absent");
        }
        String cls = aLibrary.classOf(aDomain);
        Set<String> admitted = modelAdmitted(aLibrary, aDomain, cls);
        for (String v : aRequired)
        {
            if (!aLibrary.variables(aDomain).contains(v)
                    && !admitted.contains(v.toUpperCase(Locale.ROOT)))
            {
                return new Leg(aSetKey, aPkg, aDomain, false, Reach.INERT, v + " is neither in the "
                        + aDomain + " table nor the model's " + cls + " walk at " + aPkg);
            }
        }
        return new Leg(aSetKey, aPkg, aDomain, false, Reach.LIVE,
                "the domain and every required variable exist at " + aPkg);
    }


    /**
     * The variables the SDTM model lets a sponsor add to {@code aDomain} (SDTMIG 3.4 section 2.5):
     * the model's walk of the dataset's own class and the general observations' Identifiers and
     * Timing, {@code --} substituted ({@link Library#modelVariables}). Until RV-RC1 M2 this read
     * {@link Library#classVariables}, which our store answers with nothing — so every leg whose
     * Requirements named a model variable the IG table lacks read INERT, the dangerous direction (a
     * widening that gains a live leg).
     */
    static Set<String> modelAdmitted(Library aLibrary, String aDomain, @Nullable String aClass)
    {
        Set<String> out = new TreeSet<>();
        String cls = net.cumba.cdisc.metadata.store.standards.SdtmObservationClasses
                .normalise(aClass);
        if (cls == null)
        {
            return out;
        }
        out.addAll(aLibrary.modelVariables(aDomain, cls).keySet());
        aLibrary.modelVariables(aDomain,
                net.cumba.cdisc.metadata.store.standards.SdtmObservationClasses.GENERAL_OBSERVATIONS)
                .forEach((n, role) ->
                {
                    String r = role.toUpperCase(Locale.ROOT);
                    if ("IDENTIFIER".equals(r) || "TIMING".equals(r))
                    {
                        out.add(n);
                    }
                });
        return out;
    }


    /** package → the datasets the members binding it reach. */
    private static Map<String, Set<String>> reachedByPackage(CopySet aSet,
            Map<String, JsonNode> aRules)
    {
        Map<String, Set<String>> out = new TreeMap<>();
        for (String id : aSet.ids())
        {
            LegScopes.packageScopes(aRules.get(id)).forEach((pkg, scope) -> out
                    .computeIfAbsent(pkg, _ -> new TreeSet<>()).addAll(datasetsOf(scope)));
        }
        return out;
    }


    /**
     * The datasets a scope names: its {@code Domains.Include} codes; for a scope without one (a
     * class, structure or exclude scope) the scope's own text, a general reach.
     */
    static Set<String> datasetsOf(JsonNode aScope)
    {
        Set<String> out = new TreeSet<>();
        JsonNode include = aScope.path("Domains").path("Include");
        boolean concrete = include.size() > 0 && aScope.size() == 1
                && aScope.path("Domains").size() == 1;
        if (concrete)
        {
            include.forEach(d -> out.add(d.asText().toUpperCase(Locale.ROOT)));
        }
        else
        {
            out.add(LegScopes.sortedText(aScope));
        }
        return out;
    }


    /**
     * The member's {@code Requirements.Variables.All}, its {@code --} names resolved to
     * {@code aDomain}.
     */
    static List<String> requirements(JsonNode aRule, String aDomain)
    {
        List<String> out = new ArrayList<>();
        aRule.path("Requirements").path("Variables").path("All").forEach(v ->
        {
            String name = v.asText();
            int colon = name.indexOf(':');
            name = colon > 0 ? name.substring(0, colon) : name;
            out.add(name.startsWith("--") ? aDomain + name.substring(2) : name);
        });
        return out;
    }


    /** The store's libraries, by package name ({@code "SDTMIG 3.4"} → {@code sdtmig/3-4}). */
    static Function<String, Library> storeLibraries()
    {
        StoreMetadataProviderFactory factory = MetadataStoreFixture.factory()
                .orElseThrow(() -> new IllegalStateException(
                        "no metadata store: set CDISC_PICKLE_CACHE_DIR (the reach classifier reads"
                                + " the IG and model tables from it)"));
        Map<String, Library> cache = new TreeMap<>();
        return pkg -> cache.computeIfAbsent(pkg, p -> library(factory, p));
    }


    /**
     * The merged cores of a scenario-only CDASH domain ({@link Library#scenarioCores}): HR only
     * where every DISTINCT scenario carries the field as HR (XL-CENFIX L-2: a field listed twice in
     * one scenario still counts that scenario once), {@code O} where it is HR in only some, a field
     * never HR keeps its core.
     *
     * @param aDomain
     *            the domain's scenarios as the store serves them
     * @return name (upper case) → core
     */
    static Map<String, String> mergeScenarioCores(
            net.cumba.corej.core.exec.CdashScenarioRoster.DomainScenarios aDomain)
    {
        Map<String, String> out = new LinkedHashMap<>();
        Map<String, Set<String>> hrIn = new TreeMap<>();
        int n = aDomain.scenarios().size();
        for (net.cumba.corej.core.exec.CdashScenarioRoster.Scenario sc : aDomain.scenarios())
        {
            for (net.cumba.cdisc.metadata.store.StoredField f : sc.fields())
            {
                String name = f.name() == null ? null : f.name().toUpperCase(Locale.ROOT);
                if (name == null)
                {
                    continue;
                }
                String core = f.core() == null ? "" : f.core().toUpperCase(Locale.ROOT);
                if ("HR".equals(core))
                {
                    // distinct scenarios, not occurrences (XL-CENFIX L-2)
                    hrIn.computeIfAbsent(name, k -> new TreeSet<>()).add(sc.name());
                }
                else
                {
                    out.put(name, core);
                }
                out.putIfAbsent(name, core);
            }
        }
        // HR only where every scenario carries the field as HR
        hrIn.forEach((name, in) -> out.put(name, in.size() == n ? "HR" : "O"));
        return out;
    }


    private static Library library(StoreMetadataProviderFactory aFactory, String aPkg)
    {
        int space = aPkg.lastIndexOf(' ');
        String name = aPkg.substring(0, space).toLowerCase(Locale.ROOT);
        String version = aPkg.substring(space + 1).replace('.', '-');
        String standard = name;
        if (name.startsWith("sendig-"))
        {
            standard = "sendig";
            version = name.substring("sendig-".length()) + "-" + version;
        }
        Optional<MetadataProvider> provider = name.startsWith("cdash")
                ? aFactory.forCdash(standard, version, List.of(), List.of())
                : name.startsWith("sdtm") || name.startsWith("send")
                        ? aFactory.forSdtm(standard, version, List.of())
                        : Optional.empty();
        MetadataProvider p = provider.orElse(null);
        List<String> names = p == null ? null : p.getStandardDatasetNames();
        Set<String> defined = names == null ? Set.of() : Set.copyOf(names);
        return new Library()
        {

            @Override
            public boolean known()
            {
                return p != null && !defined.isEmpty();
            }


            @Override
            public boolean defines(String aDomain)
            {
                return defined.contains(aDomain);
            }


            @Override
            public Set<String> variables(String aDomain)
            {
                Set<String> out = new TreeSet<>();
                Objects.requireNonNull(p).getDomainVariables(aDomain)
                        .forEach(v -> Optional.ofNullable(v.get("name")).ifPresent(out::add));
                return out;
            }


            @Override
            public @Nullable String classOf(String aDomain)
            {
                return p instanceof MetadataLibraryProvider l ? l.getDatasetClass(aDomain) : null;
            }


            @Override
            public Set<String> domains()
            {
                return new TreeSet<>(defined);
            }


            @Override
            public @Nullable String core(String aDomain, String aVariable)
            {
                for (Map<String, String> v : Objects.requireNonNull(p).getDomainVariables(aDomain))
                {
                    if (aVariable.equalsIgnoreCase(v.get("name")))
                    {
                        return v.get("core");
                    }
                }
                return null;
            }


            @Override
            public Set<String> classVariables(String aClass)
            {
                Set<String> out = new TreeSet<>();
                Objects.requireNonNull(p).getModelVariablesForClass(aClass)
                        .forEach(v -> Optional.ofNullable(v.get("name")).ifPresent(out::add));
                return out;
            }


            @Override
            public Map<String, String> modelVariables(String aDomain, String aClass)
            {
                if (p == null)
                {
                    return Map.of();
                }
                List<Map<String, String>> walk = p.getStandardModelVariablesForClass(
                        MockTable.of().name(aDomain).col("DOMAIN", aDomain).build(), null, aClass);
                Map<String, String> out = new TreeMap<>();
                if (walk != null)
                {
                    for (Map<String, String> v : walk)
                    {
                        String name = v.get("name");
                        if (name != null)
                        {
                            out.put(name.toUpperCase(Locale.ROOT), String.valueOf(v.get("role")));
                        }
                    }
                }
                return out;
            }


            @Override
            public @Nullable Map<String, String> scenarioCores(String aDomain)
            {
                if (p == null)
                {
                    return null;
                }
                Optional<net.cumba.corej.core.exec.CdashScenarioRoster.DomainScenarios> d = p
                        .cdashScenarioRoster().domain(aDomain);
                if (d.isEmpty() || d.get().hasFieldTable() || d.get().scenarios().isEmpty())
                {
                    return null;
                }
                return mergeScenarioCores(d.get());
            }


            @Override
            public @Nullable Map<String, String> standardCores(String aDataset)
            {
                if (p == null)
                {
                    return null;
                }
                List<Map<String, String>> walk = p.getStandardVariablesDetailed(
                        MockTable.of().name(aDataset).col("DOMAIN", aDataset).build(), _ -> null);
                if (walk == null || walk.isEmpty())
                {
                    return null;
                }
                Map<String, String> out = new LinkedHashMap<>();
                for (Map<String, String> v : walk)
                {
                    String name = v.get("name");
                    if (name != null)
                    {
                        String core = v.get("core");
                        out.put(name.toUpperCase(Locale.ROOT),
                                core == null ? "" : core.toUpperCase(Locale.ROOT));
                    }
                }
                return out;
            }
        };
    }


    /**
     * Writes the single-Scope-union reach of every UNION / SEV-SPLIT set (the 3.4 sizing; the
     * decision lanes' worksheet) to {@code target/per-domain-copy-reach.tsv}.
     *
     * @param args
     *            {@code [output path]}
     * @throws IOException
     *             when the corpus cannot be read or the file written
     */
    public static void main(String[] args) throws IOException
    {
        Map<String, JsonNode> rules = PerDomainCopyCensus.readCorpus(CorpusPaths.moduleDir());
        Census census = PerDomainCopyCensus.census(rules);
        Function<String, Library> libraries = storeLibraries();
        StringBuilder sb = new StringBuilder("set_key\tpackage\tdataset\tgeneral\treach\twhy\n");
        Map<Reach, Integer> counts = new TreeMap<>();
        for (CopySet s : census.sets())
        {
            if (s.setClass() != SetClass.UNION && s.setClass() != SetClass.SEV_SPLIT)
            {
                continue;
            }
            for (Leg l : gainedUnderSingleScopeUnion(s, rules, libraries, Map.of()))
            {
                counts.merge(l.reach(), 1, Integer::sum);
                sb.append(String.join("\t", l.setKey(), l.pkg(), l.dataset(),
                        Boolean.toString(l.general()), l.reach().name(), l.why())).append('\n');
            }
        }
        Path out = args.length > 0 ? Path.of(args[0])
                : CorpusPaths.moduleDir().resolve("target").resolve("per-domain-copy-reach.tsv");
        Files.createDirectories(Objects.requireNonNull(out.toAbsolutePath().getParent()));
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
        System.out.println("[per-domain-copy-reach] " + counts + " -> " + out);
    }
}
