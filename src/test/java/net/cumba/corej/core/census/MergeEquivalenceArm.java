package net.cumba.corej.core.census;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import net.cumba.cdisc.metadata.store.standards.AdamDataStructureDetector;
import net.cumba.corej.authoring.AssembledRule;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.authoring.AuthoredRuleAssembler.StandardVersion;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.LegScopes;
import net.cumba.corej.core.census.ReachClassifier.Library;
import net.cumba.corej.core.exec.RuleSpecialiser;
import net.cumba.corej.core.exec.ScopeMatcher;
import net.cumba.corej.core.model.Rule;
import org.jspecify.annotations.Nullable;

/**
 * The specialisation-equivalence arm of the merge proof (meta
 * {@code PLAN-bugfix-corej-rule-per-domain-copies} 7.2 arm 1): for every map row and every old
 * (member scope × version) pair, the old member's rule from the <b>before</b> tree, specialised at
 * a dataset of that pair, equals the survivor's rule from the <b>after</b> tree <b>as that
 * version's package carries it</b> (its leg {@code Scope}), specialised at the same dataset — Check
 * (each level), precondition, bindings, output variables, {@code Requirements}, severity — and the
 * survivor's per-version scope reaches no (dataset × version) pair that no member reached, unless
 * the pair is a listed widening.
 *
 * <p>
 * The datasets: every domain our metadata store's IG defines in the package, every domain a
 * member's or the survivor's scope names there, and a synthetic sponsor-defined dataset per class
 * ({@code XF} Findings, {@code XE} Events, {@code XI} Interventions; for ADaM {@code ADXB} BDS,
 * {@code ADXO} OCCDS, {@code ADSL}) — a class or {@code ALL}-scoped member has no domain to stand
 * for its reach (CL-MERGE L6). Membership is the engine's {@link ScopeMatcher}; specialisation the
 * engine's {@link RuleSpecialiser}. An arm that checked no pair is red (a reach floor).
 * </p>
 */
public final class MergeEquivalenceArm
{

    /** The synthetic sponsor-defined SDTM / SEND datasets, by class (CL-MERGE L6). */
    static final Map<String, String> SPONSOR = Map.of("XF", "FINDINGS", "XE", "EVENTS", "XI",
            "INTERVENTIONS");

    /**
     * The synthetic ADaM datasets, one per structure token the engine knows (RV-MRGa L1 b:
     * {@code "ADSL"} is no structure token and device structures were missing), each with its
     * structure set ({@link AdamDataStructureDetector#structureSet}: a medical-device BDS dataset
     * is a BDS dataset too).
     */
    static final Map<String, String> ADAM = adamUniverse();

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private static final ObjectMapper JSON = new ObjectMapper()
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS);

    /**
     * The arm's verdict.
     *
     * @param pairs
     *            the (member × package × dataset) pairs compared
     * @param problems
     *            every lost, changed or gained pair; empty = green
     */
    public record Verdict(int pairs, List<String> problems)
    {
    }

    /**
     * The fields of a rule that a merge must not change and the signature does not already hold
     * (plan 7.2 "the other compared fields"; RV-MRGa L1 c): the census's compared view without the
     * Check, Requirements and Bindings (in {@link #signature}) — Sensitivity, Executability,
     * Keep_Row_Findings, Output_Variables, Match_Datasets, Grouping, Expansion, wildcards, the
     * Scope's non-dataset axes (Use_Case, Scenarios), the folded message's presence.
     */
    static final Set<String> SIGNED_ELSEWHERE = Set.of("Check", "Requirements", "Bindings");

    private MergeEquivalenceArm()
    {
    }


    /**
     * Runs the arm.
     *
     * @param aBefore
     *            id → authored tree of the before corpus
     * @param aAfter
     *            id → authored tree of the after corpus
     * @param aMap
     *            removed id → survivor (the map rows)
     * @param aWidenings
     *            listed widenings, {@code <survivor>|<package>|<dataset>}
     * @param aLibraries
     *            the store's libraries by package
     * @return the verdict
     */
    public static Verdict run(Map<String, JsonNode> aBefore, Map<String, JsonNode> aAfter,
            Map<String, String> aMap, Set<String> aWidenings, Function<String, Library> aLibraries)
    {
        return run(aBefore, aAfter, aMap, aWidenings, aLibraries, null);
    }


    /**
     * {@link #run(Map, Map, Map, Set, Function)} with the after tree's generated packages: the
     * survivor's scope at each package is also read independently (RV-MRGb MED-2, the arm's common
     * mode) — from the raw {@code Standards} legs by a reader of its own, and, when given, from the
     * generated package file itself — and must equal the authoring assembler's view the arm
     * specialises.
     *
     * @param aBefore
     *            id → authored tree of the before corpus
     * @param aAfter
     *            id → authored tree of the after corpus
     * @param aMap
     *            removed id → survivor (the map rows; a chained survivor is followed to the id the
     *            after corpus authors)
     * @param aWidenings
     *            listed widenings, {@code <survivor>|<package>|<dataset>}
     * @param aLibraries
     *            the store's libraries by package
     * @param aPackages
     *            the after tree's generated packages ({@code target/rules}), or {@code null}
     * @return the verdict
     */
    public static Verdict run(Map<String, JsonNode> aBefore, Map<String, JsonNode> aAfter,
            Map<String, String> aMap, Set<String> aWidenings, Function<String, Library> aLibraries,
            @Nullable Path aPackages)
    {
        // a survivor merged later itself (W1's chains 7220 → 0469 → 0379, 7237 → 7236 → 0379) is
        // followed to the id the after corpus authors, cycle-safe, as arm 2 (snapassert-merge.py)
        // and the message arm do — read raw, the chain reported its middle id as a survivor gone
        // from the after corpus and compared its members with nothing (A5-2's instrument gap)
        Map<String, List<String>> members = new TreeMap<>();
        aMap.forEach((old, survivor) -> members
                .computeIfAbsent(MergeMessageArm.finalSurvivor(survivor, aMap, aAfter),
                        _ -> new ArrayList<>())
                .add(old));
        List<String> problems = new ArrayList<>();
        int pairs = 0;
        // L1 d: a removed id with no map row is never compared — every id the merge deleted must
        // map
        Set<String> deleted = new TreeSet<>(aBefore.keySet());
        deleted.removeAll(aAfter.keySet());
        deleted.removeAll(aMap.keySet());
        deleted.forEach(id -> problems.add("DELETED " + id + ": gone from the after corpus, and no"
                + " map row names it — its reach is compared nowhere"));
        for (Map.Entry<String, List<String>> e : members.entrySet())
        {
            String s = e.getKey();
            int setPairs = 0;
            JsonNode after = aAfter.get(s);
            if (after == null)
            {
                problems.add(s + ": the survivor is not in the after corpus");
                continue;
            }
            List<String> ids = new ArrayList<>(e.getValue());
            if (aBefore.containsKey(s))
            {
                ids.add(0, s);
            }
            Map<String, Map<StandardVersion, Rule>> old = new LinkedHashMap<>();
            for (String m : ids)
            {
                JsonNode tree = aBefore.get(m);
                if (tree == null)
                {
                    problems.add(s + ": member " + m + " is not in the before corpus");
                    continue;
                }
                Map<StandardVersion, Rule> byPkg = new LinkedHashMap<>();
                for (StandardVersion sv : AuthoredRuleAssembler.standardsOf(tree))
                {
                    byPkg.put(sv, load(tree, sv, m));
                }
                old.put(m, byPkg);
            }
            Map<StandardVersion, Rule> survivor = new LinkedHashMap<>();
            for (StandardVersion sv : AuthoredRuleAssembler.standardsOf(after))
            {
                survivor.put(sv, load(after, sv, s));
            }
            Set<StandardVersion> packages = new java.util.LinkedHashSet<>(survivor.keySet());
            old.values().forEach(m -> packages.addAll(m.keySet()));
            for (StandardVersion sv : packages)
            {
                String pkg = sv.name() + " " + sv.version();
                Rule sRule = survivor.get(sv);
                SortedMap<String, String> universe = universe(pkg, aLibraries,
                        scopesAt(aBefore, ids, sv),
                        sRule == null ? List.of()
                                : List.of(AuthoredRuleAssembler.scopeOf(after, sv.name(),
                                        sv.version())));
                Set<String> reached = new TreeSet<>();
                for (Map.Entry<String, Map<StandardVersion, Rule>> m : old.entrySet())
                {
                    Rule mRule = m.getValue().get(sv);
                    if (mRule == null)
                    {
                        continue;
                    }
                    if (sRule == null)
                    {
                        problems.add(
                                s + ": does not bind " + pkg + " (member " + m.getKey() + " did)");
                        continue;
                    }
                    for (Map.Entry<String, String> d : universe.entrySet())
                    {
                        if (!inScope(mRule, d.getKey(), d.getValue(), pkg))
                        {
                            continue;
                        }
                        pairs++;
                        setPairs++;
                        reached.add(d.getKey());
                        String where = m.getKey() + "@" + pkg + "/" + d.getKey();
                        if (!inScope(sRule, d.getKey(), d.getValue(), pkg))
                        {
                            problems.add("LOST " + where + ": " + s + " does not reach it");
                            continue;
                        }
                        String a = signature(mRule, d.getKey()) + "|other="
                                + others(aBefore.get(m.getKey()), d.getKey());
                        String b = signature(sRule, d.getKey()) + "|other="
                                + others(after, d.getKey());
                        if (!a.equals(b))
                        {
                            problems.add("CHANGED " + where + " → " + s + ":\n    before " + a
                                    + "\n    after  " + b);
                        }
                    }
                }
                if (sRule == null)
                {
                    continue;
                }
                String twin = crossCheck(after, sv, aPackages);
                if (twin != null)
                {
                    problems.add("COMMON-MODE " + s + "@" + pkg + ": " + twin);
                }
                for (Map.Entry<String, String> d : universe.entrySet())
                {
                    if (inScope(sRule, d.getKey(), d.getValue(), pkg)
                            && !reached.contains(d.getKey())
                            && !aWidenings.contains(s + "|" + pkg + "|" + d.getKey()))
                    {
                        problems.add("GAINED " + s + "@" + pkg + "/" + d.getKey()
                                + ": no member reached it and no widening is listed");
                    }
                }
            }
            if (setPairs == 0)
            {
                // L1 b: the floor is per set — one set compared on no pair proves nothing for it
                problems.add(s + ": no (member × package × dataset) pair compared — the arm is"
                        + " blind to this set (reach floor per set)");
            }
        }
        if (pairs == 0)
        {
            problems.add("no pair compared: the arm went blind (reach floor)");
        }
        return new Verdict(pairs, problems);
    }


    /**
     * The other compared fields of a rule at a dataset: the census's compared view without what
     * {@link #signature} holds, each {@code --} name resolved to the dataset's prefix the way the
     * engine resolves {@code Keep_Row_Findings} ({@code EmptyColumnCollapse}) and Requirements.
     */
    static String others(JsonNode aTree, String aDataset)
    {
        com.fasterxml.jackson.databind.node.ObjectNode view = PerDomainCopyCensus
                .comparedView(aTree);
        SIGNED_ELSEWHERE.forEach(view::remove);
        return LegScopes.sortedText(view).replace("\"--", "\"" + aDataset);
    }


    /**
     * The survivor's scope at one package, read three ways that share no code: the raw legs (a
     * leg's own {@code Scope}, else the rule's — read here, never through {@link LegScopes}), the
     * authoring assembler ({@link AuthoredRuleAssembler#scopeOf}, which the arm's rules and the
     * merger use), and the generated package file. {@code null} when they agree; else what differs.
     */
    static @Nullable String crossCheck(JsonNode aSurvivor, StandardVersion aSv,
            @Nullable Path aPackages)
    {
        JsonNode raw = null;
        for (JsonNode authority : aSurvivor.path("Standards"))
        {
            for (JsonNode leg : authority.path("Standards"))
            {
                if (aSv.name().equals(leg.path("Name").asText())
                        && aSv.version().equals(leg.path("Version").asText()))
                {
                    raw = leg.has("Scope") ? leg.get("Scope") : aSurvivor.get("Scope");
                }
            }
        }
        if (raw == null)
        {
            return "no raw leg names the package";
        }
        JsonNode engine = AuthoredRuleAssembler.scopeOf(aSurvivor, aSv.name(), aSv.version());
        String rawText = LegScopes.sortedText(raw);
        if (engine == null || !rawText.equals(LegScopes.sortedText(engine)))
        {
            return "the raw leg reads " + rawText + ", the assembler " + engine;
        }
        if (aPackages == null)
        {
            return null;
        }
        Path file = aPackages.resolve("rules-corej-" + aSv.name().toLowerCase(Locale.ROOT) + "-"
                + aSv.version().replace('.', '-') + ".json");
        if (!Files.isRegularFile(file))
        {
            return "no generated package " + file.getFileName();
        }
        try
        {
            JsonNode rule = JSON.readTree(file.toFile()).path("rules")
                    .path(aSurvivor.path("Core").path("Id").asText());
            if (rule.isMissingNode())
            {
                return file.getFileName() + " does not carry the survivor";
            }
            String shipped = LegScopes.sortedText(rule.path("Scope"));
            return rawText.equals(shipped) ? null
                    : "the raw leg reads " + rawText + ", " + file.getFileName() + " ships "
                            + shipped;
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    /** The synthetic ADaM datasets: a name per engine structure token. */
    private static Map<String, String> adamUniverse()
    {
        Map<String, String> out = new TreeMap<>();
        for (String token : new TreeSet<>(AdamDataStructureDetector.STRUCTURE_TOKENS))
        {
            StringBuilder initials = new StringBuilder();
            for (String w : token.split(" ", -1))
            {
                if (!w.isEmpty())
                {
                    initials.append(w.charAt(0));
                }
            }
            out.put("SUBJECT LEVEL ANALYSIS DATASET".equals(token) ? "ADSL" : "ADX" + initials,
                    token);
        }
        return Map.copyOf(out);
    }


    /** Every member's effective scope at one package. */
    static List<JsonNode> scopesAt(Map<String, JsonNode> aBefore, List<String> aIds,
            StandardVersion aSv)
    {
        List<JsonNode> out = new ArrayList<>();
        for (String id : aIds)
        {
            JsonNode t = aBefore.get(id);
            if (t != null && AuthoredRuleAssembler.belongs(t, aSv.name(), aSv.version()))
            {
                JsonNode scope = LegScopes.packageScopes(t).get(aSv.name() + " " + aSv.version());
                if (scope != null)
                {
                    out.add(scope);
                }
            }
        }
        return out;
    }


    /**
     * The datasets of one package (name → class or structure): the IG's domains on our store, every
     * explicit domain the scopes name, the synthetic sponsor-defined ones.
     */
    static SortedMap<String, String> universe(String aPackage, Function<String, Library> aLibraries,
            List<JsonNode> aMemberScopes, List<JsonNode> aSurvivorScopes)
    {
        SortedMap<String, String> out = new TreeMap<>();
        if (aPackage.toUpperCase(Locale.ROOT).startsWith("ADAM"))
        {
            out.putAll(ADAM);
            return out;
        }
        Library lib = aLibraries.apply(aPackage);
        for (String d : lib.domains())
        {
            out.put(d, classOrEmpty(lib, d));
        }
        List<JsonNode> scopes = new ArrayList<>(aMemberScopes);
        scopes.addAll(aSurvivorScopes);
        for (JsonNode s : scopes)
        {
            for (String list : List.of("Include", "Exclude"))
            {
                s.path("Domains").path(list).forEach(n ->
                {
                    String d = n.asText().toUpperCase(Locale.ROOT);
                    if (d.matches("[A-Z][A-Z0-9]{1,7}") && !"ALL".equals(d))
                    {
                        out.putIfAbsent(d, lib.known() ? classOrEmpty(lib, d) : "");
                    }
                });
            }
        }
        out.putAll(SPONSOR);
        return out;
    }


    private static String classOrEmpty(Library aLib, String aDomain)
    {
        String c = aLib.classOf(aDomain);
        return c == null ? "" : c.toUpperCase(Locale.ROOT);
    }


    /** Whether the engine runs {@code aRule} on the dataset. */
    static boolean inScope(Rule aRule, String aDataset, String aClass, String aPackage)
    {
        if (ScopeMatcher.describeDomainMismatch(aRule, aDataset, aDataset) != null)
        {
            return false;
        }
        if (aPackage.toUpperCase(Locale.ROOT).startsWith("ADAM"))
        {
            return ScopeMatcher.describeDataStructureMismatch(aRule,
                    AdamDataStructureDetector.structureSet(aClass)) == null;
        }
        return ScopeMatcher.describeClassMismatch(aRule, aClass.isEmpty() ? null : aClass) == null;
    }


    /**
     * What the engine runs on the dataset: the census signature, the Requirements with their
     * {@code --} names resolved at the dataset, the authored severity.
     */
    static String signature(Rule aRule, String aDataset)
    {
        Rule spec = RuleSpecialiser.specialise(aRule, null, aDataset);
        String requirements;
        try
        {
            requirements = JSON.writeValueAsString(spec.getRequirements());
        }
        catch (JsonProcessingException e)
        {
            throw new IllegalStateException("Requirements not comparable", e);
        }
        // the specialiser leaves Requirements as authored; the run resolves a "--" name against
        // the dataset's prefix ("--REASND (resolved CEREASND)"), so the arm resolves it the same
        // way
        String resolved = requirements.replace("\"--", "\"" + aDataset);
        return PerDomainCopyCensus.signature(spec) + "|req=" + resolved + "|sev="
                + spec.getRawSeverity();
    }


    static Rule load(JsonNode aTree, StandardVersion aSv, String aId)
    {
        try
        {
            AssembledRule a = AuthoredRuleAssembler.assemble(YAML.writeValueAsString(aTree), null,
                    List.of(), aSv);
            if (a.hasErrors() || a.rule() == null)
            {
                throw new IllegalStateException(aId + " does not load at " + aSv);
            }
            return a.rule();
        }
        catch (JsonProcessingException e)
        {
            throw new UncheckedIOException(e);
        }
    }

    /** The {@code class} of a hand fold: a decided fold outside the census, not a copy merge. */
    static final String FOLD = "FOLD";

    /**
     * {@code old_id → survivor_id} of a {@code merged-rule-ids.tsv}, its {@link #FOLD} rows left
     * out and each printed: a hand fold has a different Check from its survivor by design, so no
     * merge-proof arm compares it as a merged copy (MergeMessageArm reads the map through here).
     */
    static SortedMap<String, String> mapRows(Path aTsv) throws IOException
    {
        SortedMap<String, String> folds = new TreeMap<>();
        SortedMap<String, String> out = mapRows(aTsv, folds);
        printFolds(folds);
        return out;
    }


    /**
     * {@code old_id → survivor_id} of a {@code merged-rule-ids.tsv} without its {@link #FOLD} rows,
     * which go to {@code aFolds} instead (the header's {@code class} column; a map without that
     * column has none).
     */
    static SortedMap<String, String> mapRows(Path aTsv, Map<String, String> aFolds)
        throws IOException
    {
        SortedMap<String, String> out = new TreeMap<>();
        int klass = -2;
        for (String line : Files.readAllLines(aTsv, StandardCharsets.UTF_8))
        {
            if (line.isBlank() || line.startsWith("#"))
            {
                continue;
            }
            String[] c = line.split("\t", -1);
            if (klass == -2)
            {
                klass = List.of(c).indexOf("class");
                continue;
            }
            if (klass >= 0 && klass < c.length && FOLD.equals(c[klass]))
            {
                aFolds.put(c[0], c[1]);
            }
            else
            {
                out.put(c[0], c[1]);
            }
        }
        return out;
    }


    private static void printFolds(Map<String, String> aFolds)
    {
        aFolds.forEach((old, survivor) -> System.out
                .println("[merge-map] hand fold, not a copy merge: " + old + " -> " + survivor));
    }


    /**
     * Runs the arm on two module trees; the map is the after tree's
     * {@code registers/rule-inventory/merged-rule-ids.tsv}.
     *
     * @param args
     *            {@code <before module dir> <after module dir> [widenings.tsv]} (widenings:
     *            {@code survivor, package, dataset} per line); the after tree's
     *            {@code target/rules}, when it exists, is the cross-check's packages
     * @throws IOException
     *             when a tree cannot be read
     */
    public static void main(String[] args) throws IOException
    {
        Path before = Path.of(args[0]);
        Path after = Path.of(args[1]);
        Set<String> widenings = new TreeSet<>();
        if (args.length > 2)
        {
            for (String l : Files.readAllLines(Path.of(args[2]), StandardCharsets.UTF_8))
            {
                if (!l.isBlank() && !l.startsWith("#"))
                {
                    widenings.add(String.join("|", l.split("\t", -1)));
                }
            }
        }
        SortedMap<String, String> folds = new TreeMap<>();
        Map<String, String> map = mapRows(
                after.resolve("registers").resolve("rule-inventory").resolve("merged-rule-ids.tsv"),
                folds);
        printFolds(folds);
        // a folded id is no copy of its survivor: it leaves the before corpus uncompared, rather
        // than reading as a deletion no map row names
        SortedMap<String, JsonNode> beforeCorpus = new TreeMap<>(
                PerDomainCopyCensus.readCorpus(before));
        beforeCorpus.keySet().removeAll(folds.keySet());
        // the after tree's generated packages, where CorpusPaths puts them in a module
        Path packages = after.resolve(CorpusPaths.moduleDir().toAbsolutePath().normalize()
                .relativize(CorpusPaths.rules().toAbsolutePath().normalize()));
        boolean generated = Files.isDirectory(packages);
        // RV-R-3 LOW-6: say whether the generated-package half of the cross-check runs — without
        // the after tree's packages crossCheck compares the raw legs with the assembler only
        System.out.println(generated
                ? "[merge-arm-1] generated-package cross-check: RAN against " + packages
                : "[merge-arm-1] generated-package cross-check: SKIPPED — no " + packages
                        + " (build the after tree to process-test-classes to run it); the raw"
                        + " legs are still compared with the assembler");
        Verdict v = run(beforeCorpus, PerDomainCopyCensus.readCorpus(after), map, widenings,
                PerDomainCopyMerge.lazyLibraries(), generated ? packages : null);
        System.out.println("[merge-arm-1] map rows " + map.size() + ", survivors "
                + new TreeSet<>(map.values()) + ", pairs compared " + v.pairs() + ", problems "
                + v.problems().size());
        v.problems().forEach(p -> System.out.println("  " + p));
        if (!v.problems().isEmpty())
        {
            System.exit(1);
        }
    }
}
