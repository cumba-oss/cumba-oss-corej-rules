package net.cumba.corej.core.census;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.cumba.corej.authoring.AssembledRule;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.LegScopes;
import net.cumba.corej.core.exec.RuleSpecialiser;
import net.cumba.corej.core.expr.ExpressionPrinter;
import net.cumba.corej.core.model.CheckCondition;
import net.cumba.corej.core.model.CheckConditionExpression;
import net.cumba.corej.core.model.CompiledBinding;
import net.cumba.corej.core.model.LevelCheck;
import net.cumba.corej.core.model.Rule;
import net.cumba.datatable.report.Severity;
import org.jspecify.annotations.Nullable;

/**
 * The per-domain copy census (meta {@code PLAN-bugfix-corej-rule-per-domain-copies} 3.2, 5.1): the
 * Published rules of one COREJ family that are <b>one check</b> — equal on every field of the rule
 * except a named combine list — and so must be one rule (R1, R2, R-4.33).
 *
 * <h2>The key, by exclusion</h2>
 * <p>
 * Two members are compared on every top-level field <b>except</b> {@link #COMBINE} ({@code Core},
 * {@code Description}, {@code Severity} — compared separately, R3 — {@code Source},
 * {@code Source_Proposed}, {@code Standards}), every dataset axis of {@code Scope}
 * ({@link #SCOPE_COMBINE}) and the message texts ({@code Outcome.Message},
 * {@code Outcome.Message_Folded} — its <em>presence</em> is compared — and a level's
 * {@code Message}). Every other field, an unknown one included, is compared; a top-level key
 * outside {@link #KNOWN} is a census problem, so a future axis can never be silently uncompared.
 * </p>
 *
 * <h2>Proposed by text, decided by specialisation</h2>
 * <p>
 * A member whose {@code Scope} is one domain has that domain's prefix replaced by {@code --} where
 * it starts a name ({@code BWREASND} ≡ {@code --REASND}); a quoted domain code ({@code "BW"})
 * becomes {@code "<DOM>"}. Members with an equal key are a candidate set. The engine then decides:
 * each such member's neutralised rule, specialised at its own domain
 * ({@link RuleSpecialiser#specialise}), must give back the member's own Check, levels,
 * precondition, bindings and output variables — a name inside a string literal at a non-name slot
 * stays verbatim there ({@code "AEUSCHFL"} is no {@code --USCHFL}), so such a member is no copy and
 * leaves the set ({@link Census#notCopies}). A set whose key holds {@code "<DOM>"} is
 * {@link SetClass#REWRITE}: a domain literal needs a domain-neutral rewrite first (3.7).
 * </p>
 *
 * <h2>Classes</h2>
 * <p>
 * {@link SetClass#UNION} (merge by per-version union), {@link SetClass#SEV_SPLIT} (severities
 * differ — R3 decides), {@link SetClass#REWRITE}, {@link SetClass#LEG_SCOPED_FORMER} (a member that
 * would be removed carries a leg {@code Scope}: one map row carries one scope, so the merge is
 * refused — plan A1 LOW-4, decided 2026-11-23), {@link SetClass#NEAR} (the same Check but a
 * difference in {@code Requirements}, {@code Executability} or {@code Bindings} — judged, 3.10) and
 * {@link SetClass#VERSION_CHECK} (rules generated from one catalog entry per version with different
 * Checks — owner-ruled keep class, OQ-1, report-only).
 * </p>
 */
public final class PerDomainCopyCensus
{

    /** The COREJ families, each its own id space (R2: COREJ-SDTM and COREJ-SEND stay separate). */
    public static final List<String> FAMILIES = List.of("COREJ-ADAM", "COREJ-CDASH", "COREJ-SDTM",
            "COREJ-SEND");

    /** Top-level fields a merge combines (never compared; Severity is compared separately). */
    static final Set<String> COMBINE = Set.of("Core", "Description", "Severity", "Source",
            "Source_Proposed", "Standards");

    /**
     * Top-level fields compared whole (Scope and Outcome minus their combined parts).
     * {@code Supp_Merge} and {@code Supp_Keys} are compared: {@code Supp_Merge: false} changes what
     * the rule reads (no SUPP-- merge), so two rules that differ there are not one check.
     */
    static final Set<String> COMPARED = Set.of("Sensitivity", "Executability", "ExecutabilityHint",
            "Scope", "Requirements", "Match_Datasets", "Grouping", "Variable_Universe", "Bindings",
            "Check", "Outcome", "Expansion", "wildcards", "wildcardExclude",
            "wildcardPairCatalogue", "skipIfLibraryDefined", "Supp_Merge", "Supp_Keys");

    /** Every top-level field the census knows. */
    static final Set<String> KNOWN;

    static
    {
        Set<String> k = new TreeSet<>(COMBINE);
        k.addAll(COMPARED);
        KNOWN = Collections.unmodifiableSet(k);
    }

    /** The dataset axes of {@code Scope}: combined. Every other Scope axis is compared. */
    static final Set<String> SCOPE_COMBINE = Set.of("Domains", "Classes", "Data_Structures",
            "Subclasses", "Datasets");

    /** Fields a near-set may differ in (3.10). */
    static final Set<String> NEAR_FIELDS = Set.of("Requirements", "Executability", "Bindings");

    /**
     * The near fields a per-version difference may sit in (3.8 {@code VERSION-LOGIC}: a per-version
     * {@code Requirements} / {@code Bindings}; a per-version {@code Check} is no near-set).
     */
    static final Set<String> VERSION_FIELDS = Set.of("Requirements", "Bindings");

    /**
     * Whether the variants of a near-set — the members grouped by their values of the differing
     * fields — bind pairwise disjoint packages (A3-PREP: SEND 0307 / 0352, one check whose Bindings
     * differ by version, which OQ-1 keeps as separate ids).
     */
    static boolean versionDisjoint(List<Member> aGroup, Set<String> aDiffering)
    {
        Map<String, Set<String>> byVariant = new LinkedHashMap<>();
        for (Member m : aGroup)
        {
            StringBuilder v = new StringBuilder();
            aDiffering.forEach(f -> v.append(m.normalised(f)).append('\u0000'));
            byVariant.computeIfAbsent(v.toString(), _ -> new TreeSet<>())
                    .addAll(m.packageScopes().keySet());
        }
        if (byVariant.size() < 2)
        {
            return false;
        }
        Set<String> seen = new TreeSet<>();
        for (Set<String> pkgs : byVariant.values())
        {
            for (String p : pkgs)
            {
                if (!seen.add(p))
                {
                    return false;
                }
            }
        }
        return true;
    }

    /** The class of a census set. */
    public enum SetClass
    {

        UNION, SEV_SPLIT, REWRITE, LEG_SCOPED_FORMER, NEAR, VERSION_CHECK;

        /** The TSV spelling ({@code SEV-SPLIT}). */
        public String label()
        {
            return name().replace('_', '-');
        }
    }


    /**
     * One census set.
     *
     * @param family
     *            the COREJ family
     * @param key
     *            the set key: {@code <family>:<smallest id>}
     * @param setClass
     *            the class
     * @param ids
     *            the members, sorted
     * @param severities
     *            severity → members
     * @param versions
     *            package ({@code "<name> <version>"}) → the union of the members' include domains
     *            there, or the distinct scopes when a member is not include-scoped
     * @param flags
     *            notes: overlap pairs, version-only, a near-set's differing fields
     * @param check
     *            the neutralised Check text (truncated), for the reader
     */
    public record CopySet(String family, String key, SetClass setClass, List<String> ids,
            SortedMap<String, List<String>> severities, SortedMap<String, String> versions,
            List<String> flags, String check)
    {
    }


    /**
     * The census.
     *
     * @param sets
     *            every set of two or more Published rules of one family
     * @param notCopies
     *            members a candidate key proposed and specialisation refused, with the reason
     * @param problems
     *            unknown fields, unloadable members — each fails the guard
     * @param published
     *            the Published COREJ rules read, per family
     */
    public record Census(List<CopySet> sets, SortedMap<String, String> notCopies,
            List<String> problems, SortedMap<String, Integer> published)
    {
    }

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private static final Pattern TWO_LETTER = Pattern.compile("[A-Z]{2}");

    private PerDomainCopyCensus()
    {
    }


    /**
     * Reads {@code rules-src/checks/COREJ/*.yaml} of {@code aModuleDir}, keyed by {@code Core.Id}.
     */
    public static SortedMap<String, JsonNode> readCorpus(Path aModuleDir) throws IOException
    {
        SortedMap<String, JsonNode> out = new TreeMap<>();
        Path dir = aModuleDir.resolve("rules-src").resolve("checks").resolve("COREJ");
        List<Path> files;
        try (Stream<Path> s = Files.list(dir))
        {
            files = s.filter(p -> p.getFileName().toString().endsWith(".yaml")).sorted().toList();
        }
        for (Path f : files)
        {
            JsonNode tree = YAML.readTree(Files.readString(f, StandardCharsets.UTF_8));
            out.put(tree.path("Core").path("Id").asText(f.getFileName().toString()), tree);
        }
        return out;
    }


    /** The census of the corpus of {@link CorpusPaths#moduleDir()}. */
    public static Census corpus() throws IOException
    {
        return census(readCorpus(CorpusPaths.moduleDir()));
    }


    /**
     * The census of {@code aRules} (id → authored tree; non-COREJ and non-Published rules are
     * ignored).
     */
    public static Census census(Map<String, JsonNode> aRules)
    {
        return census(aRules, CheckSpelling.TAKEN);
    }


    /**
     * The census of {@code aRules} with the Check texts keyed in a given spelling normal form
     * ({@link CheckSpelling}; {@code null} = the texts as written — the measurement's baseline).
     */
    public static Census census(Map<String, JsonNode> aRules,
            @Nullable Set<CheckSpelling.Rewrite> aSpelling)
    {
        List<String> problems = new ArrayList<>();
        SortedMap<String, Integer> published = new TreeMap<>();
        Map<String, Member> members = new TreeMap<>();
        for (Map.Entry<String, JsonNode> e : aRules.entrySet())
        {
            String id = e.getKey();
            String family = familyOf(id);
            JsonNode tree = e.getValue();
            if (family == null || !"Published".equals(tree.path("Core").path("Status").asText()))
            {
                continue;
            }
            published.merge(family, 1, Integer::sum);
            List<String> unknown = new ArrayList<>();
            tree.fieldNames().forEachRemaining(k ->
            {
                if (!KNOWN.contains(k))
                {
                    unknown.add(k);
                }
            });
            if (!unknown.isEmpty())
            {
                problems.add(id + ": top-level field(s) the census does not know " + unknown
                        + " — classify each as compared or combined (PerDomainCopyCensus.KNOWN)");
                continue;
            }
            members.put(id, Member.of(id, family, tree, aSpelling));
        }

        // ---- propose by text
        Map<String, List<Member>> byKey = new LinkedHashMap<>();
        for (Member m : members.values())
        {
            byKey.computeIfAbsent(m.family() + "\u0000" + m.key(), _ -> new ArrayList<>()).add(m);
        }
        List<CopySet> sets = new ArrayList<>();
        SortedMap<String, String> notCopies = new TreeMap<>();
        Map<String, String> setOf = new LinkedHashMap<>();
        for (List<Member> group : byKey.values())
        {
            if (group.size() < 2)
            {
                continue;
            }
            List<Member> decided = group;
            // A3-PREP: a "<DOM>" literal needs a rewrite only when the members' domains differ — a
            // set of one domain's rules shares the one literal (SDTM 0116 / 5204: ds_exists("AE")).
            // Rules of ONE domain whose views are equal as written are copies without the round
            // trip: neutralising "AEBODSYS" inside a literal changes nothing between them (the
            // round
            // trip refused exactly those 7 pairs)
            boolean oneDomain = group.get(0).domain() != null
                    && group.stream().map(Member::domain).distinct().count() == 1;
            boolean rewrite = group.get(0).key().contains("<DOM>") && !oneDomain;
            boolean asWritten = oneDomain
                    && group.stream().map(Member::writtenKey).distinct().count() == 1;
            if (!rewrite)
            {
                decided = new ArrayList<>();
                for (Member m : group)
                {
                    String why = asWritten ? null : roundTripProblem(m);
                    if (why == null)
                    {
                        decided.add(m);
                    }
                    else
                    {
                        notCopies.put(m.id(), why);
                    }
                }
            }
            if (decided.size() < 2)
            {
                continue;
            }
            CopySet set = copySet(decided, rewrite ? SetClass.REWRITE : null, List.of());
            sets.add(set);
            set.ids().forEach(id -> setOf.put(id, set.key()));
        }

        // ---- near-sets: the same check, a difference only in Requirements / Executability /
        // Bindings, across members that are not one copy set
        Map<String, List<Member>> byNear = new LinkedHashMap<>();
        for (Member m : members.values())
        {
            byNear.computeIfAbsent(m.family() + "\u0000" + m.nearKey(), _ -> new ArrayList<>())
                    .add(m);
        }
        for (List<Member> group : byNear.values())
        {
            Set<String> units = new LinkedHashSet<>();
            group.forEach(m -> units.add(setOf.getOrDefault(m.id(), m.id())));
            if (units.size() < 2)
            {
                continue;
            }
            Set<String> differing = new TreeSet<>();
            for (String f : NEAR_FIELDS)
            {
                Set<String> values = new LinkedHashSet<>();
                group.forEach(m -> values.add(m.normalised(f)));
                if (values.size() > 1)
                {
                    differing.add(f);
                }
            }
            if (differing.isEmpty())
            {
                // the same compared view everywhere: members specialisation refused (notCopies),
                // never near-copies
                continue;
            }
            List<String> flags = new ArrayList<>(List.of("near:" + String.join(",", differing)));
            if (VERSION_FIELDS.containsAll(differing) && differing.stream().anyMatch(
                    f -> group.stream().map(m -> m.renamedNormalised(f)).distinct().count() > 1)
                    && versionDisjoint(group, differing))
            {
                // A3-PREP: a per-version Requirements / Bindings difference (3.8 VERSION-LOGIC);
                // with OQ-1 ruled no, the owner-ruled keep class (3.12) — report-only
                flags.add("version-disjoint");
                sets.add(copySet(group, SetClass.VERSION_CHECK, flags));
                continue;
            }
            sets.add(copySet(group, SetClass.NEAR, flags));
        }

        // ---- VERSION-CHECK (report-only, owner-ruled keep class): one catalog entry, one id per
        // version, different Checks
        Map<String, List<Member>> byEntry = new TreeMap<>();
        for (Member m : members.values())
        {
            for (String entry : m.entryIds())
            {
                if (!entry.equals(m.id()))
                {
                    byEntry.computeIfAbsent(entry, _ -> new ArrayList<>()).add(m);
                }
            }
        }
        for (Map.Entry<String, List<Member>> e : byEntry.entrySet())
        {
            List<Member> group = e.getValue();
            Set<String> checks = new LinkedHashSet<>();
            group.forEach(m -> checks.add(m.normalised("Check")));
            if (group.size() >= 2 && checks.size() > 1)
            {
                sets.add(copySet(group, SetClass.VERSION_CHECK, List.of("entry:" + e.getKey())));
            }
        }
        sets.sort(java.util.Comparator.comparing(CopySet::family).thenComparing(CopySet::setClass)
                .thenComparing(CopySet::key));
        return new Census(List.copyOf(sets), notCopies, List.copyOf(problems), published);
    }


    private static CopySet copySet(List<Member> aMembers, @Nullable SetClass aClass,
            List<String> aFlags)
    {
        List<Member> sorted = new ArrayList<>(aMembers);
        sorted.sort(java.util.Comparator.comparing(Member::id));
        Member survivor = sorted.get(0);
        SortedMap<String, List<String>> severities = new TreeMap<>();
        for (Member m : sorted)
        {
            severities.computeIfAbsent(m.severity(), _ -> new ArrayList<>()).add(m.id());
        }
        List<String> flags = new ArrayList<>(aFlags);
        SetClass cls = aClass;
        if (cls == null)
        {
            boolean legFormer = sorted.stream().skip(1).anyMatch(Member::legScoped);
            // A3-PREP: a severity split outranks a leg-scoped member — the split is kept by its
            // severity (SEVERITY-SHEET), and its parts' merges refuse a leg-scoped former
            // themselves
            cls = severities.size() > 1 ? SetClass.SEV_SPLIT
                    : legFormer ? SetClass.LEG_SCOPED_FORMER : SetClass.UNION;
            if (legFormer)
            {
                flags.add("leg-scoped former: " + sorted.stream().skip(1).filter(Member::legScoped)
                        .map(Member::id).toList());
            }
            Set<String> scopes = new LinkedHashSet<>();
            sorted.forEach(m -> scopes.add(m.datasetScopeKey()));
            if (scopes.size() == 1)
            {
                flags.add("version-only");
            }
            flags.addAll(overlaps(sorted));
            Set<String> orders = new LinkedHashSet<>();
            sorted.forEach(m -> orders.add(normalise(
                    m.tree().path("Requirements").path("Variables").path("All").toString(),
                    m.domain())));
            if (orders.size() > 1)
            {
                flags.add("requirements-order");
            }
        }
        SortedMap<String, String> versions = new TreeMap<>();
        Map<String, List<JsonNode>> byPackage = new TreeMap<>();
        for (Member m : sorted)
        {
            m.packageScopes().forEach((pkg, scope) -> byPackage
                    .computeIfAbsent(pkg, _ -> new ArrayList<>()).add(scope));
        }
        byPackage.forEach((pkg, scopes) -> versions.put(pkg, unionText(scopes)));
        String check = survivor.normalised("Check");
        return new CopySet(survivor.family(), survivor.family() + ":" + survivor.id(), cls,
                sorted.stream().map(Member::id).toList(), severities, versions, flags,
                check.length() > 160 ? check.substring(0, 160) : check);
    }


    /**
     * A general member's scope that reaches a single-domain member's domain at a package BOTH bind
     * (MD-18: two ids report the same finding there): {@code overlap:<general>/<domain>@<packages>}
     * — A3-PREP: version-aware (each package's own scope, the leg Scope included) and class-aware
     * (a {@code Classes} scope reaches a domain whose class on our metadata store is in it); a
     * package whose reach this reading cannot decide (another dataset axis, a class the store does
     * not know) is flagged {@code overlap?:}.
     */
    private static List<String> overlaps(List<Member> aMembers)
    {
        List<String> out = new ArrayList<>();
        // two members of ONE domain at a package both bind (A3-CDASH 2262: 4801 + 5403 both NV at
        // CDASHIG 2.3) report the same finding twice there
        for (int i = 0; i < aMembers.size(); i++)
        {
            for (int j = i + 1; j < aMembers.size(); j++)
            {
                Member a = aMembers.get(i);
                Member b = aMembers.get(j);
                if (a.domain() != null && a.domain().equals(b.domain()))
                {
                    List<String> shared = a.packageScopes().keySet().stream()
                            .filter(b.packageScopes()::containsKey).sorted().toList();
                    if (!shared.isEmpty())
                    {
                        out.add("overlap:" + a.id() + "+" + b.id() + "/" + a.domain() + "@"
                                + String.join(",", shared));
                    }
                }
            }
        }
        for (Member g : aMembers)
        {
            if (g.domain() != null)
            {
                continue;
            }
            for (Member s : aMembers)
            {
                String d = s.domain();
                if (d == null)
                {
                    continue;
                }
                List<String> sure = new ArrayList<>();
                List<String> unsure = new ArrayList<>();
                for (Map.Entry<String, JsonNode> e : g.packageScopes().entrySet())
                {
                    if (!s.packageScopes().containsKey(e.getKey()))
                    {
                        continue;
                    }
                    Boolean r = reaches(e.getValue(), d, e.getKey());
                    if (r == null)
                    {
                        unsure.add(e.getKey());
                    }
                    else if (r)
                    {
                        sure.add(e.getKey());
                    }
                }
                if (!sure.isEmpty())
                {
                    out.add("overlap:" + g.id() + "/" + d + "@" + String.join(",", sure));
                }
                if (!unsure.isEmpty())
                {
                    out.add("overlap?:" + g.id() + "/" + d + "@" + String.join(",", unsure));
                }
            }
        }
        return out;
    }

    /** Store libraries, opened on the first class-scoped overlap question (null: unavailable). */
    private static java.util.function.@Nullable Function<String, ReachClassifier.Library> libraries;

    private static boolean librariesTried;

    /**
     * Whether a package scope reaches a domain: {@code Domains} include / exclude, {@code Classes}
     * by the domain's class on our metadata store; {@code null} when undecidable here.
     */
    static @Nullable Boolean reaches(JsonNode aScope, String aDomain, String aPackage)
    {
        for (String axis : List.of("Data_Structures", "Subclasses", "Datasets"))
        {
            if (aScope.has(axis))
            {
                return null;
            }
        }
        Set<String> include = texts(aScope.path("Domains").path("Include"));
        Set<String> exclude = texts(aScope.path("Domains").path("Exclude"));
        if (exclude.contains(aDomain)
                || (!include.isEmpty() && !include.contains(aDomain) && !include.contains("ALL")))
        {
            return false;
        }
        JsonNode classes = aScope.path("Classes");
        if (classes.isMissingNode() || classes.isEmpty())
        {
            return true;
        }
        String cls = classOf(aPackage, aDomain);
        if (cls == null)
        {
            return null;
        }
        return classReaches(classes, cls);
    }


    /**
     * Whether a {@code Classes} scope reaches a dataset of class {@code aClass} — the engine's
     * membership (RV-A3b L1).
     */
    static boolean classReaches(JsonNode aClasses, String aClass)
    {
        Set<String> in = texts(aClasses.path("Include"));
        Set<String> out = texts(aClasses.path("Exclude"));
        String key = aClass.toUpperCase(Locale.ROOT).replace('_', ' ');
        // RV-A3b L1: the engine's subsumption (ScopeMatcher.describeClassMismatch) - a FINDINGS
        // entry, Include or Exclude, also matches a FINDINGS ABOUT dataset, as the merge adopted
        // in A3-FIN2 (PerDomainCopyMerge.unionScope)
        java.util.function.Predicate<String> matches = c -> c.replace('_', ' ').equals(key)
                || ("FINDINGS ABOUT".equals(key) && "FINDINGS".equals(c.replace('_', ' ')));
        return (in.isEmpty() || in.stream().anyMatch(matches)) && out.stream().noneMatch(matches);
    }


    private static synchronized @Nullable String classOf(String aPackage, String aDomain)
    {
        if (!librariesTried)
        {
            librariesTried = true;
            try
            {
                libraries = ReachClassifier.storeLibraries();
            }
            catch (RuntimeException | LinkageError e)
            {
                libraries = null;
            }
        }
        if (libraries == null)
        {
            return null;
        }
        try
        {
            ReachClassifier.Library lib = libraries.apply(aPackage);
            return lib.known() ? lib.classOf(aDomain) : null;
        }
        catch (RuntimeException e)
        {
            return null;
        }
    }


    private static Set<String> texts(JsonNode aArray)
    {
        Set<String> out = new LinkedHashSet<>();
        aArray.forEach(n -> out.add(n.asText().toUpperCase(Locale.ROOT)));
        return out;
    }


    /** Include-scoped scopes: their union; otherwise the distinct scopes as text. */
    private static String unionText(List<JsonNode> aScopes)
    {
        boolean includeOnly = aScopes.stream().allMatch(s -> s.size() == 1
                && s.path("Domains").size() == 1 && s.path("Domains").has("Include"));
        if (includeOnly)
        {
            Set<String> union = new TreeSet<>();
            aScopes.forEach(s -> union.addAll(texts(s.path("Domains").path("Include"))));
            return String.join(",", union);
        }
        List<String> distinct = new ArrayList<>();
        LegScopes.distinct(aScopes).forEach(s -> distinct.add(s.toString()));
        return String.join(" | ", distinct);
    }


    /**
     * {@code null} when the member's neutralised rule, specialised at the member's own domain,
     * gives back the member; else why not. A member without a single domain is its own neutral
     * form.
     */
    static @Nullable String roundTripProblem(Member aMember)
    {
        String domain = aMember.domain();
        if (domain == null)
        {
            return null;
        }
        Rule own = load(aMember.tree());
        Rule neutral = load(aMember.neutral());
        if (own == null)
        {
            return "does not load";
        }
        if (neutral == null)
        {
            return "the neutralised rule does not load";
        }
        String a = signature(RuleSpecialiser.specialise(own, null, domain));
        String b = signature(RuleSpecialiser.specialise(neutral, null, domain));
        return a.equals(b) ? null
                : "specialised at " + domain
                        + " the neutral rule differs (a name at a non-name slot)";
    }


    private static @Nullable Rule load(JsonNode aTree)
    {
        try
        {
            AssembledRule assembled = AuthoredRuleAssembler.assemble(YAML.writeValueAsString(aTree),
                    null, List.of(), null);
            return assembled.hasErrors() ? null : assembled.rule();
        }
        catch (JsonProcessingException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    /**
     * What specialisation decides: the Check (each level), the precondition, the bindings, the
     * output variables.
     */
    static String signature(@Nullable Rule aRule)
    {
        if (aRule == null)
        {
            return "<null>";
        }
        StringBuilder sb = new StringBuilder();
        if (aRule.getCheckLevels() != null && aRule.getCheckLevels().size() > 1)
        {
            for (Map.Entry<Severity, LevelCheck> e : aRule.getCheckLevels().entrySet())
            {
                sb.append(e.getKey()).append('=').append(print(e.getValue().condition()))
                        .append(';');
            }
        }
        else
        {
            sb.append(print(aRule.getCheck()));
        }
        sb.append("|pre=").append(print(aRule.getPrecondition()));
        for (CompiledBinding b : aRule.bindingOrder())
        {
            sb.append("|$").append(b.name()).append('=')
                    .append(ExpressionPrinter.print(b.expression()));
        }
        sb.append("|out=").append(aRule.getOutcome() == null ? "-"
                : String.valueOf(aRule.getOutcome().getOutputVariables()));
        return sb.toString();
    }


    /**
     * A condition in the census's spelling normal form ({@link CheckSpelling#TAKEN}) — the merge
     * proof compares what the engine runs, and {@code CheckSpellingEquivalenceGuardTest} proves the
     * taken rewrites answer alike on the engine.
     */
    private static String print(@Nullable CheckCondition aCondition)
    {
        if (aCondition == null)
        {
            return "-";
        }
        return aCondition instanceof CheckConditionExpression e
                ? ExpressionPrinter.print(CheckSpelling.rewrite(e.expr(), CheckSpelling.TAKEN))
                : aCondition.toString();
    }


    /** The family of an id ({@code COREJ-SDTM-0153} → {@code COREJ-SDTM}), or null. */
    static @Nullable String familyOf(String aId)
    {
        for (String f : FAMILIES)
        {
            if (aId.startsWith(f + "-"))
            {
                return f;
            }
        }
        return null;
    }

    /**
     * One Published COREJ rule as the census reads it.
     *
     * @param id
     *            the id
     * @param family
     *            its family
     * @param tree
     *            the authored tree
     * @param domain
     *            its one domain, when its Scope is {@code Domains.Include} of exactly one code
     * @param severity
     *            its severity ({@code Error} when absent)
     * @param key
     *            the candidate key (neutralised compared view)
     * @param nearKey
     *            the key without {@link #NEAR_FIELDS}
     * @param neutral
     *            the authored tree with its domain prefix neutralised in the compared fields
     * @param legScoped
     *            whether a Standards leg carries its own Scope
     * @param packageScopes
     *            package → effective scope
     * @param entryIds
     *            the COREJ rule identifiers its Standards references name (the catalog entry)
     * @param spelling
     *            the Check spelling normal form of the key ({@code null}: as written)
     */
    record Member(String id, String family, JsonNode tree, @Nullable String domain, String severity,
            String key, String nearKey, JsonNode neutral, boolean legScoped,
            Map<String, JsonNode> packageScopes, Set<String> entryIds,
            @Nullable Set<CheckSpelling.Rewrite> spelling)
    {

        static Member of(String aId, String aFamily, JsonNode aTree)
        {
            return of(aId, aFamily, aTree, CheckSpelling.TAKEN);
        }


        static Member of(String aId, String aFamily, JsonNode aTree,
                @Nullable Set<CheckSpelling.Rewrite> aSpelling)
        {
            String domain = singleDomain(aTree);
            ObjectNode view = renamedLocals(spelled(comparedView(aTree), aSpelling, domain));
            ObjectNode near = view.deepCopy();
            NEAR_FIELDS.forEach(near::remove);
            Set<String> entries = new TreeSet<>();
            for (JsonNode org : aTree.path("Standards"))
            {
                for (JsonNode leg : org.path("Standards"))
                {
                    for (JsonNode ref : leg.path("References"))
                    {
                        String rid = ref.path("Rule_Identifier").path("Id").asText("");
                        if (rid.startsWith("COREJ-"))
                        {
                            entries.add(rid);
                        }
                    }
                }
            }
            return new Member(aId, aFamily, aTree, domain,
                    aTree.path("Severity").asText("Error").toLowerCase(Locale.ROOT),
                    normalise(sortedText(view), domain), normalise(sortedText(near), domain),
                    neutralTree(aTree, domain), LegScopes.hasLegScope(aTree),
                    LegScopes.packageScopes(aTree), entries, aSpelling);
        }


        /** One field of the compared view, neutralised (for the near-set's differing fields). */
        String normalised(String aField)
        {
            JsonNode v = spelled(comparedView(tree), spelling, domain).get(aField);
            return v == null ? "-" : normalise(sortedText(v), domain);
        }


        /**
         * One field of the compared view with the binding local names renamed by their order
         * ({@link #renamedLocals}), neutralised.
         */
        String renamedNormalised(String aField)
        {
            JsonNode v = renamedLocals(spelled(comparedView(tree), spelling, domain)).get(aField);
            return v == null ? "-" : normalise(sortedText(v), domain);
        }


        /** The compared view as written (locals renamed, no domain neutralised). */
        String writtenKey()
        {
            return sortedText(renamedLocals(spelled(comparedView(tree, null), spelling, null)))
                    .replaceAll("\\s+", " ").strip();
        }


        /** The rule's dataset scope as text (for the version-only flag). */
        String datasetScopeKey()
        {
            ObjectNode axes = JsonNodeFactory.instance.objectNode();
            for (String a : SCOPE_COMBINE)
            {
                if (tree.path("Scope").has(a))
                {
                    axes.set(a, tree.path("Scope").get(a));
                }
            }
            return sortedText(axes);
        }
    }

    /** The rule without its combined parts — what two copies must agree on. */
    static ObjectNode comparedView(JsonNode aTree)
    {
        return comparedView(aTree, singleDomain(aTree));
    }


    /**
     * {@link #comparedView(JsonNode)} for a rule of one domain ({@code null}: none) — its
     * {@code Requirements.Variables.All} sorted by the neutral names.
     */
    static ObjectNode comparedView(JsonNode aTree, @Nullable String aDomain)
    {
        ObjectNode view = ((ObjectNode) aTree).deepCopy();
        COMBINE.forEach(view::remove);
        if (view.get("Scope") instanceof ObjectNode scope)
        {
            SCOPE_COMBINE.forEach(scope::remove);
        }
        if (view.get("Outcome") instanceof ObjectNode outcome)
        {
            boolean folded = outcome.has("Message_Folded");
            outcome.remove("Message");
            outcome.remove("Message_Folded");
            outcome.put("_message_folded_present", folded);
        }
        if (view.path("Requirements").path("Variables").get("All") instanceof ArrayNode all)
        {
            // A3-PREP: the All list is a set — its order only picks which missing variable a skip
            // reason names first (the merge takes the survivor's order: a skip-reason movement,
            // flagged "requirements-order")
            List<String> names = new ArrayList<>();
            all.forEach(n -> names.add(n.isTextual() ? n.asText() : n.toString()));
            if (names.stream().allMatch(n -> !n.startsWith("{")))
            {
                names.sort(java.util.Comparator.comparing(n -> aDomain == null ? n
                        : prefixPattern(aDomain).matcher(n).replaceAll("--")));
                all.removeAll();
                names.forEach(all::add);
            }
        }
        if (view.get("Check") instanceof ObjectNode check)
        {
            check.forEach(level ->
            {
                if (level instanceof ObjectNode l)
                {
                    l.remove("Message");
                }
            });
        }
        return view;
    }

    /** A binding local name ({@code $name}) at a token boundary. */
    private static final Pattern LOCAL = Pattern.compile("\\$[A-Za-z_][A-Za-z0-9_]*");

    /**
     * The view with every binding local name renamed by its position in {@code Bindings}
     * ({@code $_1}, {@code $_2}, …) in every text of the view — A3-PREP (SEND 0312 / the 0926 set:
     * two rules that differ only in a local's name are one check up to an ALIGN of the Bindings).
     * Used for the near key only: a copy set keeps the names verbatim, so the survivor's Check runs
     * a member's own Bindings unchanged ({@code CheckSpellingEquivalenceGuardTest}).
     */
    static ObjectNode renamedLocals(ObjectNode aView)
    {
        // named by FIRST USE in the Check (then the unused ones by their place in Bindings), so a
        // Bindings list that only lists the same locals in another order still differs in Bindings
        // and nowhere else (SEND 3924 / 3932: a near-set, not two unrelated rules)
        Set<String> declared = new LinkedHashSet<>();
        for (JsonNode b : aView.path("Bindings"))
        {
            String n = b.path("name").asText("");
            if (n.startsWith("$"))
            {
                declared.add(n);
            }
        }
        Map<String, String> names = new LinkedHashMap<>();
        Matcher used = LOCAL.matcher(aView.path("Check").toString());
        while (used.find())
        {
            if (declared.contains(used.group()) && !names.containsKey(used.group()))
            {
                names.put(used.group(), "$_" + (names.size() + 1));
            }
        }
        for (String n : declared)
        {
            names.putIfAbsent(n, "$_" + (names.size() + 1));
        }
        ObjectNode copy = aView.deepCopy();
        if (names.isEmpty())
        {
            return copy;
        }
        return (ObjectNode) renameTexts(copy, names);
    }


    /**
     * {@code aNode} (a Check, or any rule part) with the binding local names of {@code aFrom}
     * renamed to those of {@code aTo} by their position in {@code Bindings} — the survivor's Check
     * read with a member's own locals (alpha-equivalence, {@link #renamedLocals}); unchanged when
     * either rule has no Bindings or the lists differ in length.
     *
     * @param aNode
     *            the node to rename in
     * @param aFrom
     *            the rule whose local names the node uses
     * @param aTo
     *            the rule whose local names it should use
     * @return the renamed copy
     */
    public static JsonNode localsAs(JsonNode aNode, JsonNode aFrom, JsonNode aTo)
    {
        List<String> from = localOrder(aFrom);
        List<String> to = localOrder(aTo);
        if (from.isEmpty() || from.size() != to.size() || from.equals(to))
        {
            return aNode.deepCopy();
        }
        Map<String, String> names = new LinkedHashMap<>();
        for (int i = 0; i < from.size(); i++)
        {
            names.putIfAbsent(from.get(i), to.get(i));
        }
        return renameTexts(aNode.deepCopy(), names);
    }


    /**
     * A rule's binding locals in the order {@link #renamedLocals} keys them: first use in the
     * Check, then the unused ones by their place in Bindings.
     */
    static List<String> localOrder(JsonNode aRule)
    {
        Set<String> declared = new LinkedHashSet<>();
        aRule.path("Bindings").forEach(b ->
        {
            String n = b.path("name").asText("");
            if (n.startsWith("$"))
            {
                declared.add(n);
            }
        });
        Set<String> out = new LinkedHashSet<>();
        Matcher used = LOCAL.matcher(aRule.path("Check").toString());
        while (used.find())
        {
            if (declared.contains(used.group()))
            {
                out.add(used.group());
            }
        }
        out.addAll(declared);
        return new ArrayList<>(out);
    }


    private static JsonNode renameTexts(JsonNode aNode, Map<String, String> aNames)
    {
        if (aNode.isTextual())
        {
            Matcher m = LOCAL.matcher(aNode.asText());
            StringBuilder sb = new StringBuilder();
            while (m.find())
            {
                m.appendReplacement(sb,
                        Matcher.quoteReplacement(aNames.getOrDefault(m.group(), m.group())));
            }
            m.appendTail(sb);
            return TextNode.valueOf(sb.toString());
        }
        if (aNode instanceof ObjectNode o)
        {
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            o.properties().forEach(e -> out.set(e.getKey(), renameTexts(e.getValue(), aNames)));
            return out;
        }
        if (aNode instanceof ArrayNode a)
        {
            ArrayNode out = JsonNodeFactory.instance.arrayNode();
            a.forEach(e -> out.add(renameTexts(e, aNames)));
            return out;
        }
        return aNode;
    }


    /**
     * The compared view with every {@code expression} text under {@code Check} in the spelling
     * normal form ({@link CheckSpelling}) of its NEUTRAL text — the member's domain prefix replaced
     * by {@code --} first, so an order rewrite sorts the same names for every member; unchanged for
     * {@code null}.
     */
    static ObjectNode spelled(ObjectNode aView, @Nullable Set<CheckSpelling.Rewrite> aSpelling,
            @Nullable String aDomain)
    {
        if (aSpelling != null && aView.get("Check") instanceof ObjectNode check)
        {
            aView.set("Check", spellTexts(check, aSpelling, aDomain));
        }
        return aView;
    }


    private static JsonNode spellTexts(JsonNode aNode, Set<CheckSpelling.Rewrite> aSpelling,
            @Nullable String aDomain)
    {
        if (aNode instanceof ObjectNode o)
        {
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            o.properties()
                    .forEach(
                            e -> out.set(e.getKey(),
                                    "expression".equals(e.getKey()) && e.getValue().isTextual()
                                            ? TextNode.valueOf(
                                                    CheckSpelling.canonical(
                                                            aDomain == null ? e.getValue().asText()
                                                                    : prefixPattern(aDomain)
                                                                            .matcher(e.getValue()
                                                                                    .asText())
                                                                            .replaceAll("--"),
                                                            aSpelling))
                                            : spellTexts(e.getValue(), aSpelling, aDomain)));
            return out;
        }
        return aNode;
    }


    /** The rule's one domain, when its Scope is {@code Domains.Include} of exactly one code. */
    public static @Nullable String singleDomain(JsonNode aTree)
    {
        JsonNode include = aTree.path("Scope").path("Domains").path("Include");
        if (include.size() == 1 && TWO_LETTER.matcher(include.get(0).asText()).matches())
        {
            return include.get(0).asText();
        }
        return null;
    }


    /**
     * The textual neutralisation: {@code <DOM>XXXX} at the start of a name → {@code --XXXX}; a
     * quoted {@code "<DOM>"} → {@code "<DOM>"} the placeholder; whitespace collapsed.
     */
    static String normalise(String aText, @Nullable String aDomain)
    {
        String s = aText;
        if (aDomain != null)
        {
            s = prefixPattern(aDomain).matcher(s).replaceAll("--");
            s = s.replace("\\\"" + aDomain + "\\\"", "\\\"<DOM>\\\"").replace("\"" + aDomain + "\"",
                    "\"<DOM>\"");
        }
        return s.replaceAll("\\s+", " ").strip();
    }


    static Pattern prefixPattern(String aDomain)
    {
        return Pattern.compile("(?<![A-Za-z0-9_\\-])" + Pattern.quote(aDomain)
                + "(?=[A-Z][A-Z0-9]{1,6}(?![A-Za-z0-9_]))");
    }


    /**
     * The authored tree with the domain prefix neutralised in every text of the compared fields.
     */
    static JsonNode neutralTree(JsonNode aTree, @Nullable String aDomain)
    {
        if (aDomain == null)
        {
            return aTree;
        }
        ObjectNode copy = ((ObjectNode) aTree).deepCopy();
        Pattern p = prefixPattern(aDomain);
        for (String f : COMPARED)
        {
            if (!f.equals("Scope") && copy.has(f))
            {
                copy.set(f, rewriteTexts(copy.get(f), p));
            }
        }
        return copy;
    }


    /**
     * A {@code Check} node as the merge writes it into the survivor (3.6, {@link #neutralTree}):
     * every text under it with the domain prefix neutralised to {@code --} — the engine specialises
     * it at each dataset ({@code RuleSpecialiser}); unchanged for a {@code null} domain (CL-MRG
     * MED-1: the equivalence guard runs each member's data under its survivor's Check in this
     * form).
     *
     * @param aCheck
     *            the Check node
     * @param aDomain
     *            the rule's one domain ({@link #singleDomain}), or {@code null}
     * @return the neutral Check node
     */
    public static JsonNode neutralCheck(JsonNode aCheck, @Nullable String aDomain)
    {
        return aDomain == null ? aCheck.deepCopy() : rewriteTexts(aCheck, prefixPattern(aDomain));
    }


    private static JsonNode rewriteTexts(JsonNode aNode, Pattern aPrefix)
    {
        if (aNode.isTextual())
        {
            Matcher m = aPrefix.matcher(aNode.asText());
            return TextNode.valueOf(m.replaceAll("--"));
        }
        if (aNode instanceof ObjectNode o)
        {
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            o.properties().forEach(e -> out.set(e.getKey(), rewriteTexts(e.getValue(), aPrefix)));
            return out;
        }
        if (aNode instanceof ArrayNode a)
        {
            ArrayNode out = JsonNodeFactory.instance.arrayNode();
            a.forEach(e -> out.add(rewriteTexts(e, aPrefix)));
            return out;
        }
        return aNode;
    }


    private static String sortedText(JsonNode aNode)
    {
        return sorted(aNode).toString();
    }


    private static JsonNode sorted(JsonNode aNode)
    {
        if (aNode.isObject())
        {
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            new TreeSet<>(iterable(aNode)).forEach(k -> out.set(k, sorted(aNode.get(k))));
            return out;
        }
        if (aNode.isArray())
        {
            ArrayNode out = JsonNodeFactory.instance.arrayNode();
            aNode.forEach(e -> out.add(sorted(e)));
            return out;
        }
        return aNode;
    }


    private static List<String> iterable(JsonNode aNode)
    {
        List<String> keys = new ArrayList<>();
        aNode.fieldNames().forEachRemaining(keys::add);
        return keys;
    }


    /**
     * The census as TSV ({@code scripts/gen-per-domain-copy-census.sh} writes it to
     * {@code target/per-domain-copy-census.tsv}, the decision lanes' worksheet — MD-20).
     */
    public static String tsv(Census aCensus)
    {
        StringBuilder sb = new StringBuilder(
                "family\tset_key\tclass\tn\tmembers\tseverities\tversions\tflags\tcheck\n");
        for (CopySet s : aCensus.sets())
        {
            sb.append(String.join("\t", s.family(), s.key(), s.setClass().label(),
                    Integer.toString(s.ids().size()), String.join(",", s.ids()),
                    s.severities().toString(), s.versions().toString(), String.join(";", s.flags()),
                    s.check().replace('\t', ' '))).append('\n');
        }
        return sb.toString();
    }


    /**
     * Writes the census TSV.
     *
     * @param args
     *            {@code [output path [module dir]]} (default
     *            {@code target/per-domain-copy-census.tsv} of {@link CorpusPaths#moduleDir()})
     * @throws IOException
     *             when the corpus cannot be read or the file written
     */
    public static void main(String[] args) throws IOException
    {
        // A3-PREP: [output path [module dir]] — the applier's census of an edited overlay module
        Census c = args.length > 1 ? census(readCorpus(Path.of(args[1]))) : corpus();
        Path out = args.length > 0 ? Path.of(args[0])
                : CorpusPaths.moduleDir().resolve("target").resolve("per-domain-copy-census.tsv");
        Files.createDirectories(Objects.requireNonNull(out.toAbsolutePath().getParent()));
        Files.writeString(out, tsv(c), StandardCharsets.UTF_8);
        System.out.println("[per-domain-copy-census] " + c.sets().size() + " sets, problems "
                + c.problems().size() + ", not copies " + c.notCopies().size() + " -> " + out);
    }
}
