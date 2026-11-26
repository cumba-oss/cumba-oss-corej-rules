package net.cumba.corej.core.census;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.cumba.corej.authoring.AssembledRule;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.authoring.AuthoredRuleAssembler.StandardVersion;
import net.cumba.corej.core.LegScopes;
import net.cumba.corej.core.LfOutput;
import net.cumba.corej.core.census.ReachClassifier.Library;
import net.cumba.corej.core.expr.convert.RuleCanonicalizer;
import org.jspecify.annotations.Nullable;

/**
 * The rule half of the per-domain copy applier ({@code scripts/merge-per-domain-copies.py}; meta
 * {@code PLAN-bugfix-corej-rule-per-domain-copies} 3.3, 3.6, 3.11, 5.1): the merged survivor of one
 * decided {@code UNION} set, written through {@link RuleCanonicalizer#canonicalFile}.
 *
 * <ul>
 * <li><b>Compared fields</b> — the survivor's, with its domain prefix neutralised at name positions
 * ({@code MHREASND} → {@code --REASND}); the census proved every member equal to it on the
 * specialised form.</li>
 * <li><b>Scope, per version</b> (3.11) — at every package a member binds, the union of the scopes
 * of the members binding it ({@link #unionScope}); every leg carries its package's union and the
 * canonicaliser picks the default (the most frequent) and keeps a leg {@code Scope} only where it
 * differs. Only ids move: a union this class cannot express is refused, never approximated.</li>
 * <li><b>Standards</b> — the union of the members' legs; each leg keeps every member's
 * {@code References} (the catalog entry it is grounded by — the docs keys stay theirs).</li>
 * <li><b>Text</b> — the {@code message_from} member's, neutralised the same way; a bare domain code
 * left in a text field is reported ({@code textReview}) for the decision lane to edit.</li>
 * </ul>
 * <p>
 * ⛔ Refused (LOW-4, decided 2026-11-23): a set whose removed member carries a leg {@code Scope} —
 * one map row carries one scope. The class reads {@code Scope} only through {@link LegScopes}
 * (leg-aware, {@code ScopeReaderRosterCensusTest}).
 * </p>
 */
public final class PerDomainCopyMerge
{

    /** The dataset axes of a scope (the combined ones, 3.2). */
    private static final Set<String> DATASET_AXES = PerDomainCopyCensus.SCOPE_COMBINE;

    private static final String SCOPE = "Scope";

    private static final String STANDARDS = "Standards";

    private static final String DOMAINS = "Domains";

    private static final String INCLUDE = "Include";

    private static final String EXCLUDE = "Exclude";

    /** A transient field: a merged leg's package key until its union Scope is set. */
    private static final String PACKAGE_KEY = "_package";

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    /** plan.json: LF line ends on every platform ({@code PlatformLineEndingGuardTest}). */
    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .defaultPrettyPrinter(LfOutput.prettyPrinter()).build();

    /** The text fields taken from the {@code message_from} member (3.6). */
    private static final List<List<String>> TEXT_FIELDS = List.of(List.of("Description"),
            List.of("Outcome", "Message"), List.of("Outcome", "Message_Folded"),
            List.of("Source", "Variable"), List.of("Source", "Plain_Text"),
            List.of("Source", "Rationale"));

    /**
     * The text fields a decision's text file may set (MED-1; {@code Source.Domain} / {@code Class}
     * too).
     */
    private static final List<List<String>> DECIDED_TEXT_FIELDS = List.of(List.of("Description"),
            List.of("Outcome", "Message"), List.of("Outcome", "Message_Folded"),
            List.of("Source", "Class"), List.of("Source", "Domain"), List.of("Source", "Variable"),
            List.of("Source", "Plain_Text"), List.of("Source", "Rationale"));

    /** The fields TEXT-REVIEW reads (the decided ones). */
    private static final List<List<String>> REVIEWED_FIELDS = DECIDED_TEXT_FIELDS;

    /** The SDTM / SEND class names in the engine's order, as a Source.Class spells them. */
    private static final List<String> CLASS_ORDER = List.of("Interventions", "Events", "Findings",
            "Findings About", "Special Purpose", "Trial Design", "Relationship");

    /** A word n-gram is one domain's own cell wording when this many words long (TEXT-REVIEW). */
    private static final int CELL_NGRAM = 4;

    /** The fields whose wording TEXT-REVIEW compares with the members' own cells. */
    private static final Set<List<String>> CELL_WORDING_FIELDS = Set.of(List.of("Description"),
            List.of("Outcome", "Message"), List.of("Outcome", "Message_Folded"),
            List.of("Source", "Plain_Text"));

    private static final Pattern ALL_EXCEPT = Pattern.compile("^ALL(?:\\s+except\\s+(.*))?$");

    private static final Pattern LIST_SEPARATOR = Pattern.compile("[,;]");

    private static final Pattern NEUTRAL_NAME = Pattern.compile("--([A-Z][A-Z0-9]{1,6})");

    private static final Pattern INNER_HYPHEN = Pattern.compile("(?<=[a-z])-(?=[a-z])");

    private static final Pattern NON_WORD = Pattern.compile("[^a-z0-9\\-]+");

    /**
     * One decided set.
     *
     * @param setKey
     *            the census set key
     * @param survivor
     *            the survivor (the smallest id, R1)
     * @param members
     *            every member, the survivor included
     * @param messageFrom
     *            the member whose text the survivor takes
     * @param texts
     *            the decided survivor text (RV-MRGb MED-1), or {@code null}: {@code Description},
     *            {@code Outcome.Message} / {@code Message_Folded}, {@code Source.*} — each replaces
     *            the neutralised {@code messageFrom} text — and {@code Text_Review_Accepted}, the
     *            TEXT-REVIEW findings the decision read and accepts (e.g. a Rationale naming the
     *            domains whose cells ground it)
     */
    public record Request(String setKey, String survivor, List<String> members, String messageFrom,
            @Nullable JsonNode texts)
    {

        /** A request without decided text. */
        public Request(String setKey, String survivor, List<String> members, String messageFrom)
        {
            this(setKey, survivor, members, messageFrom, null);
        }
    }


    /**
     * The merge of one set.
     *
     * @param setKey
     *            the set
     * @param survivor
     *            the survivor id
     * @param removed
     *            the removed ids
     * @param fileText
     *            the survivor's canonical check file
     * @param legScopes
     *            package → the survivor's effective scope there (read back from the file)
     * @param textReview
     *            text the decision lane must look at (a bare domain code, a member's prefixed name,
     *            a removed id, one domain's own cell wording) and has not accepted
     * @param textAccepted
     *            the TEXT-REVIEW findings the decision accepts ({@code Text_Review_Accepted})
     * @param mapRows
     *            the {@code merged-rule-ids.tsv} rows
     */
    public record Merged(String setKey, String survivor, List<String> removed, String fileText,
            SortedMap<String, JsonNode> legScopes, List<String> textReview,
            List<String> textAccepted, List<List<String>> mapRows)
    {
    }


    /** A set the applier must not merge, with the reason. */
    public static final class Refusal extends RuntimeException
    {

        private static final long serialVersionUID = 1L;

        Refusal(String aMessage)
        {
            super(aMessage);
        }


        Refusal(String aMessage, Throwable aCause)
        {
            super(aMessage, aCause);
        }
    }

    private PerDomainCopyMerge()
    {
    }


    /**
     * Merges one decided set.
     *
     * @param aRequest
     *            the set
     * @param aCorpus
     *            id → authored tree
     * @param aLibraries
     *            the store's libraries by package (only read for a class scope)
     * @param aRound
     *            the round label of the map rows
     * @return the merge
     * @throws Refusal
     *             when the set must not be merged by this applier
     */
    public static Merged merge(Request aRequest, Map<String, JsonNode> aCorpus,
            Function<String, Library> aLibraries, String aRound)
    {
        return merge(aRequest, aCorpus, Map.of(), aLibraries, aRound);
    }


    /**
     * {@link #merge(Request, Map, Function, String)} with the members' docs side-cars, which
     * TEXT-REVIEW reads for one domain's own cell wording.
     *
     * @param aRequest
     *            the set
     * @param aCorpus
     *            id → authored tree
     * @param aDocs
     *            id → docs side-car tree (a member without one has no cell wording)
     * @param aLibraries
     *            the store's libraries by package (only read for a class scope)
     * @param aRound
     *            the round label of the map rows
     * @return the merge
     * @throws Refusal
     *             when the set must not be merged by this applier
     */
    public static Merged merge(Request aRequest, Map<String, JsonNode> aCorpus,
            Map<String, JsonNode> aDocs, Function<String, Library> aLibraries, String aRound)
    {
        List<String> ids = new ArrayList<>(new TreeSet<>(aRequest.members()));
        if (ids.size() < 2 || !ids.get(0).equals(aRequest.survivor()))
        {
            throw new Refusal("the survivor must be the smallest id of two or more members (R1): "
                    + aRequest.survivor() + " of " + ids);
        }
        List<JsonNode> trees = new ArrayList<>();
        for (String id : ids)
        {
            JsonNode t = aCorpus.get(id);
            if (t == null)
            {
                throw new Refusal(id + " is not authored (changed since the snapshot)");
            }
            if (!id.equals(aRequest.survivor()) && LegScopes.hasLegScope(t))
            {
                throw new Refusal("LEG-SCOPED-FORMER: " + id
                        + " would be removed and carries a leg Scope; one map row carries one"
                        + " scope (plan A1 LOW-4) — re-decide by hand");
            }
            trees.add(t);
        }
        JsonNode survivor = trees.get(0);
        JsonNode textFrom = aCorpus.get(aRequest.messageFrom());
        if (textFrom == null || !ids.contains(aRequest.messageFrom()))
        {
            throw new Refusal("message_from " + aRequest.messageFrom() + " is no member");
        }

        // ---- per-version union
        Map<String, List<JsonNode>> byPackage = new LinkedHashMap<>();
        for (JsonNode t : trees)
        {
            LegScopes.packageScopes(t)
                    .forEach((p, s) -> byPackage.computeIfAbsent(p, _ -> new ArrayList<>()).add(s));
        }
        if (byPackage.containsKey("*"))
        {
            throw new Refusal("a member binds no Standards leg");
        }
        SortedMap<String, JsonNode> union = new TreeMap<>();
        byPackage.forEach((p, scopes) -> union.put(p, unionScope(p, scopes, aLibraries)));

        // ---- the survivor tree
        String survivorDomain = PerDomainCopyCensus.singleDomain(survivor);
        ObjectNode merged = (ObjectNode) PerDomainCopyCensus.neutralTree(survivor, survivorDomain)
                .deepCopy();
        String textDomain = PerDomainCopyCensus.singleDomain(textFrom);
        for (List<String> f : TEXT_FIELDS)
        {
            JsonNode v = path(textFrom, f);
            if (v != null && v.isTextual())
            {
                set(merged, f, TextNode.valueOf(neutral(v.asText(), textDomain)));
            }
        }
        if (merged.get("Source") instanceof ObjectNode source)
        {
            // RV-MRGb MED-1: one coherent list each, never the members' lists pasted together
            source.put("Domain", unionDomains(trees));
            source.put("Class", unionClasses(trees));
        }
        JsonNode texts = aRequest.texts();
        if (texts != null)
        {
            for (List<String> f : DECIDED_TEXT_FIELDS)
            {
                JsonNode v = path(texts, f);
                if (v != null && v.isTextual())
                {
                    set(merged, f, TextNode.valueOf(v.asText()));
                }
            }
        }
        merged.set(STANDARDS, mergedStandards(trees, union));
        merged.set(SCOPE, union.values().iterator().next().deepCopy());

        String text;
        try
        {
            text = RuleCanonicalizer.canonicalFile(YAML.writeValueAsString(merged));
        }
        catch (IOException | IllegalStateException e)
        {
            throw new Refusal("the canonicaliser refused the survivor: " + e.getMessage(), e);
        }

        // ---- read back: the package views are the union, and every package loads
        JsonNode back;
        try
        {
            back = AuthoredRuleAssembler.readYamlTree(text);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
        SortedMap<String, JsonNode> views = new TreeMap<>(LegScopes.packageScopes(back));
        if (!keysAndTexts(views).equals(keysAndTexts(union)))
        {
            throw new Refusal("the canonical survivor's package scopes differ from the union: "
                    + keysAndTexts(views) + " vs " + keysAndTexts(union));
        }
        for (StandardVersion sv : AuthoredRuleAssembler.standardsOf(back))
        {
            AssembledRule a = AuthoredRuleAssembler.assemble(text, null, List.of(), sv);
            if (a.hasErrors())
            {
                throw new Refusal("the survivor does not load at " + sv + ": " + a);
            }
        }

        List<String> review = new ArrayList<>(textReview(back, trees, ids, aDocs));
        List<String> accepted = new ArrayList<>();
        if (texts != null)
        {
            Set<String> ok = new LinkedHashSet<>();
            texts.path("Text_Review_Accepted").forEach(n -> ok.add(n.asText()));
            review.removeIf(r ->
            {
                if (ok.contains(r))
                {
                    accepted.add(r);
                    return true;
                }
                return false;
            });
            ok.removeAll(accepted);
            ok.forEach(r -> review.add("Text_Review_Accepted names no finding (stale): " + r));
        }
        List<List<String>> rows = new ArrayList<>();
        for (int i = 1; i < ids.size(); i++)
        {
            JsonNode t = trees.get(i);
            JsonNode own = t.get(SCOPE);
            rows.add(List.of(ids.get(i), aRequest.survivor(),
                    PerDomainCopyCensus.familyOf(ids.get(i)) == null ? "?"
                            : PerDomainCopyCensus.familyOf(ids.get(i)),
                    own == null ? "{}" : LegScopes.sortedText(own),
                    String.join(",", LegScopes.packageScopes(t).keySet()), aRequest.setKey(),
                    aRound, "UNION"));
        }
        return new Merged(aRequest.setKey(), aRequest.survivor(), ids.subList(1, ids.size()), text,
                views, review, accepted, rows);
    }


    /**
     * The union of the scopes the members bind at one package, in canonical form — include-only
     * scopes give the sorted union of their domains; one general scope (a class list with an
     * {@code Exclude}, or {@code ALL} minus an {@code Exclude}) beside include-only scopes loses
     * from its {@code Exclude} exactly the domains the others include, each proven inside the class
     * on our metadata store. Every other shape is refused: never approximated.
     *
     * @param aPackage
     *            the package ({@code "<name> <version>"})
     * @param aScopes
     *            the members' scopes there
     * @param aLibraries
     *            the store's libraries by package
     * @return the union
     * @throws Refusal
     *             when the union is not expressible here
     */
    static JsonNode unionScope(String aPackage, List<JsonNode> aScopes,
            Function<String, Library> aLibraries)
    {
        Set<String> rest = new LinkedHashSet<>();
        List<ObjectNode> axes = new ArrayList<>();
        for (JsonNode s : aScopes)
        {
            ObjectNode r = ((ObjectNode) s).deepCopy();
            ObjectNode a = JsonNodeFactory.instance.objectNode();
            for (String axis : DATASET_AXES)
            {
                if (r.has(axis))
                {
                    a.set(axis, r.remove(axis));
                }
            }
            rest.add(LegScopes.sortedText(r));
            axes.add(a);
        }
        if (rest.size() != 1)
        {
            throw new Refusal(aPackage + ": the members' non-dataset Scope axes differ " + rest);
        }
        ObjectNode out = ((ObjectNode) aScopes.get(0)).deepCopy();
        DATASET_AXES.forEach(out::remove);

        List<ObjectNode> general = axes.stream().filter(a -> !includeOnly(a)).toList();
        Set<String> included = new TreeSet<>();
        axes.stream().filter(PerDomainCopyMerge::includeOnly)
                .forEach(a -> a.path(DOMAINS).path(INCLUDE).forEach(d -> included.add(d.asText())));
        if (general.isEmpty())
        {
            ArrayNode include = out.putObject(DOMAINS).putArray(INCLUDE);
            included.forEach(include::add);
            return out;
        }
        if (general.stream().map(LegScopes::sortedText).distinct().count() != 1)
        {
            throw new Refusal(aPackage + ": more than one general scope " + general
                    + " — the union is decided by hand (scope_form)");
        }
        ObjectNode g = general.get(0).deepCopy();
        Set<String> keys = new TreeSet<>();
        g.fieldNames().forEachRemaining(keys::add);
        boolean classScope = g.has("Classes");
        boolean allBut = !classScope;
        boolean classesOk = !classScope
                || (g.get("Classes").size() == 1 && g.get("Classes").has(INCLUDE));
        boolean domainsOk = !g.has(DOMAINS)
                || (g.get(DOMAINS).size() == 1 && g.get(DOMAINS).has(EXCLUDE));
        if (!Set.of("Classes", DOMAINS).containsAll(keys) || keys.isEmpty() || !classesOk
                || !domainsOk)
        {
            throw new Refusal(aPackage + ": general scope " + g
                    + " is no class list or ALL with an Exclude — decided by hand");
        }
        Set<String> classes = new TreeSet<>();
        g.path("Classes").path(INCLUDE).forEach(c -> classes.add(classKey(c.asText())));
        List<String> exclude = new ArrayList<>();
        g.path(DOMAINS).path(EXCLUDE).forEach(d -> exclude.add(d.asText()));
        for (String d : included)
        {
            if (classScope)
            {
                Library lib = aLibraries.apply(aPackage);
                String cls = lib.known() ? lib.classOf(d) : null;
                if (cls == null || !classes.contains(classKey(cls)))
                {
                    throw new Refusal(aPackage + ": " + d + " (class " + cls
                            + " on our store) is outside the class scope " + classes
                            + " — the union is not one Scope");
                }
            }
            exclude.remove(d);
        }
        if (g.has("Classes"))
        {
            out.set("Classes", g.get("Classes"));
        }
        if (!exclude.isEmpty())
        {
            ArrayNode ex = out.putObject(DOMAINS).putArray(EXCLUDE);
            exclude.forEach(ex::add);
        }
        else if (allBut)
        {
            throw new Refusal(aPackage + ": the union is every domain (an empty Exclude) — no"
                    + " Scope spells it; decided by hand");
        }
        return out;
    }


    private static boolean includeOnly(JsonNode aAxes)
    {
        return aAxes.size() == 1 && aAxes.path(DOMAINS).size() == 1
                && aAxes.path(DOMAINS).has(INCLUDE);
    }


    private static String classKey(String aClass)
    {
        return aClass.toUpperCase(Locale.ROOT).replace('_', ' ').strip();
    }


    /**
     * The union of the members' {@code Standards} legs, keyed by organisation and package; a leg
     * keeps every member's {@code References} (data-equal ones once) and carries its package's
     * union as its {@code Scope}; legs ordered by standard name, then version.
     */
    static ArrayNode mergedStandards(List<JsonNode> aTrees, Map<String, JsonNode> aUnion)
    {
        Map<String, ObjectNode> authorities = new LinkedHashMap<>();
        Map<String, Map<String, ObjectNode>> legs = new LinkedHashMap<>();
        for (JsonNode t : aTrees)
        {
            for (JsonNode authority : t.path(STANDARDS))
            {
                String org = authority.path("Organization").asText();
                authorities.computeIfAbsent(org, _ ->
                {
                    ObjectNode a = ((ObjectNode) authority).deepCopy();
                    a.remove(STANDARDS);
                    return a;
                });
                Map<String, ObjectNode> byPkg = legs.computeIfAbsent(org,
                        _ -> new LinkedHashMap<>());
                for (JsonNode leg : authority.path(STANDARDS))
                {
                    // RV-MRGa NIT: the citation key's leg is Name + Substandard + Version
                    String pkg = leg.path("Name").asText() + " " + leg.path("Version").asText();
                    String legKey = leg.path("Name").asText() + "|"
                            + leg.path("Substandard").asText("") + "|"
                            + leg.path("Version").asText();
                    ObjectNode have = byPkg.get(legKey);
                    if (have == null)
                    {
                        ObjectNode copy = ((ObjectNode) leg).deepCopy();
                        copy.remove(SCOPE);
                        copy.put(PACKAGE_KEY, pkg);
                        byPkg.put(legKey, copy);
                        continue;
                    }
                    ArrayNode refs = have.get("References") instanceof ArrayNode a ? a
                            : have.putArray("References");
                    Set<String> seen = new LinkedHashSet<>();
                    refs.forEach(r -> seen.add(LegScopes.sortedText(r)));
                    for (JsonNode r : leg.path("References"))
                    {
                        if (seen.add(LegScopes.sortedText(r)))
                        {
                            refs.add(r.deepCopy());
                        }
                    }
                }
            }
        }
        ArrayNode out = JsonNodeFactory.instance.arrayNode();
        authorities.forEach((org, a) ->
        {
            List<Map.Entry<String, ObjectNode>> sorted = new ArrayList<>(legs.get(org).entrySet());
            sorted.sort(Comparator
                    .comparing(
                            (Map.Entry<String, ObjectNode> e) -> e.getValue().path("Name").asText())
                    .thenComparing(e -> e.getValue().path("Version").asText(),
                            PerDomainCopyMerge::compareVersions));
            ArrayNode stds = a.putArray(STANDARDS);
            for (Map.Entry<String, ObjectNode> e : sorted)
            {
                ObjectNode leg = e.getValue();
                JsonNode scope = aUnion.get(leg.remove(PACKAGE_KEY).asText());
                if (scope != null)
                {
                    leg.set(SCOPE, scope.deepCopy());
                }
                if (leg.get("References") instanceof ArrayNode refs)
                {
                    // one order the catalog generator reproduces without knowing the removed ids:
                    // by the catalog entry each reference names, then its version
                    List<JsonNode> list = new ArrayList<>();
                    refs.forEach(list::add);
                    list.sort(Comparator
                            .comparing(
                                    (JsonNode r) -> r.path("Rule_Identifier").path("Id").asText())
                            .thenComparing(r -> r.path("Rule_Identifier").path("Version").asText())
                            .thenComparing(LegScopes::sortedText));
                    refs.removeAll();
                    list.forEach(refs::add);
                }
                stds.add(leg);
            }
            out.add(a);
        });
        return out;
    }


    /** Dotted versions numerically ({@code 3.1.2} before {@code 3.2}); text otherwise. */
    static int compareVersions(String a, String b)
    {
        String[] x = a.split("\\.", -1);
        String[] y = b.split("\\.", -1);
        for (int i = 0; i < Math.max(x.length, y.length); i++)
        {
            String p = i < x.length ? x[i] : "";
            String q = i < y.length ? y[i] : "";
            int c = p.matches("\\d+") && q.matches("\\d+")
                    ? Integer.compare(Integer.parseInt(p), Integer.parseInt(q))
                    : p.compareTo(q);
            if (c != 0)
            {
                return c;
            }
        }
        return 0;
    }


    /**
     * The members' {@code Source.Domain} lists as ONE list (RV-MRGb MED-1): codes are united; a
     * member that reads {@code ALL} (optionally {@code ALL except …}) makes the union {@code ALL}
     * minus what every such member excludes and no member names — so {@code "ALL except BG, BW, …"}
     * beside the per-domain members {@code BG}, {@code BW}, … reads {@code "ALL"}, never the two
     * lists pasted together.
     */
    static String unionDomains(List<JsonNode> aTrees)
    {
        Set<String> codes = new TreeSet<>();
        List<String> except = null;
        for (JsonNode t : aTrees)
        {
            String v = t.path("Source").path("Domain").asText("").strip();
            if (v.isEmpty())
            {
                continue;
            }
            Matcher all = ALL_EXCEPT.matcher(v);
            if (all.matches())
            {
                List<String> x = all.group(1) == null ? List.of() : split(all.group(1));
                if (except == null)
                {
                    except = new ArrayList<>(x);
                }
                else
                {
                    except.retainAll(x);
                }
            }
            else
            {
                codes.addAll(split(v));
            }
        }
        if (except == null)
        {
            return String.join(", ", codes);
        }
        except.removeAll(codes);
        return except.isEmpty() ? "ALL" : "ALL except " + String.join(", ", except);
    }


    /**
     * The members' {@code Source.Class} lists as ONE list, each class once in the engine's order
     * and the sheet's spelling ({@code INTERVENTIONS} and {@code Interventions} are one class).
     */
    static String unionClasses(List<JsonNode> aTrees)
    {
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode t : aTrees)
        {
            for (String c : split(t.path("Source").path("Class").asText("")))
            {
                seen.add(CLASS_ORDER.stream().filter(k -> k.equalsIgnoreCase(c)).findFirst()
                        .orElse(c));
            }
        }
        List<String> out = new ArrayList<>(seen);
        out.sort(Comparator.comparingInt((String c) ->
        {
            int i = CLASS_ORDER.indexOf(c);
            return i < 0 ? CLASS_ORDER.size() : i;
        }));
        return String.join(", ", out);
    }


    private static List<String> split(String aList)
    {
        List<String> out = new ArrayList<>();
        for (String p : LIST_SEPARATOR.split(aList, -1))
        {
            if (!p.isBlank())
            {
                out.add(p.strip());
            }
        }
        return out;
    }


    /** {@code <DOM>XXXX} at a name position → {@code --XXXX}. */
    static String neutral(String aText, @Nullable String aDomain)
    {
        return aDomain == null ? aText
                : PerDomainCopyCensus.prefixPattern(aDomain).matcher(aText).replaceAll("--");
    }


    /**
     * TEXT-REVIEW (3.6; RV-MRGb MED-1): text of the survivor that speaks for one member — in each
     * decided text field ({@code Description}, the messages, every {@code Source} field) a bare
     * member domain code (not in {@code Source.Domain}, which lists them), a member's
     * domain-prefixed name of a variable the rule reads ({@code MHREASND}), a removed id, and — in
     * {@code Description}, the messages and {@code Plain_Text} — a run of {@value #CELL_NGRAM}
     * words taken from the cell of one domain: a word run the members' own docs citations carry for
     * fewer than half of the members ({@code "a prespecified condition was"}, MH's alone).
     */
    static List<String> textReview(JsonNode aSurvivor, List<JsonNode> aTrees, List<String> aIds)
    {
        return textReview(aSurvivor, aTrees, aIds, Map.of());
    }


    static List<String> textReview(JsonNode aSurvivor, List<JsonNode> aTrees, List<String> aIds,
            Map<String, JsonNode> aDocs)
    {
        Set<String> domains = new TreeSet<>();
        aTrees.forEach(t ->
        {
            String d = PerDomainCopyCensus.singleDomain(t);
            if (d != null)
            {
                domains.add(d);
            }
        });
        Set<String> suffixes = new TreeSet<>();
        Matcher names = NEUTRAL_NAME.matcher(
                aSurvivor.path("Check").toString() + aSurvivor.path("Requirements").toString());
        while (names.find())
        {
            suffixes.add(names.group(1));
        }
        Map<String, Set<String>> cells = new LinkedHashMap<>();
        for (int i = 0; i < aIds.size(); i++)
        {
            JsonNode doc = aDocs.get(aIds.get(i));
            String d = PerDomainCopyCensus.singleDomain(aTrees.get(i));
            Set<String> grams = new LinkedHashSet<>();
            if (doc != null)
            {
                doc.path("Citations").forEach(items -> items.forEach(item -> grams
                        .addAll(ngrams(neutral(item.path("Cited_Guidance").asText(""), d)))));
            }
            cells.put(aIds.get(i), grams);
        }
        List<String> out = new ArrayList<>();
        for (List<String> f : REVIEWED_FIELDS)
        {
            JsonNode v = path(aSurvivor, f);
            if (v == null || !v.isTextual())
            {
                continue;
            }
            String text = v.asText();
            Set<String> hits = new TreeSet<>();
            if (!f.equals(List.of("Source", "Domain")))
            {
                for (String d : domains)
                {
                    if (word(d).matcher(text).find())
                    {
                        hits.add(d);
                    }
                    for (String sfx : suffixes)
                    {
                        if (word(d + sfx).matcher(text).find())
                        {
                            hits.add(d + sfx);
                        }
                    }
                }
            }
            for (String id : aIds.subList(1, aIds.size()))
            {
                if (text.contains(id))
                {
                    hits.add(id);
                }
            }
            if (!hits.isEmpty())
            {
                out.add(String.join(".", f) + ": " + hits);
            }
            if (!CELL_WORDING_FIELDS.contains(f))
            {
                continue;
            }
            Set<String> own = new TreeSet<>();
            for (String g : ngrams(text))
            {
                List<String> carriers = cells.entrySet().stream()
                        .filter(c -> c.getValue().contains(g)).map(Map.Entry::getKey).toList();
                if (!carriers.isEmpty() && carriers.size() * 2 < aIds.size())
                {
                    own.add("'" + g + "' (" + String.join(" ", carriers) + ")");
                }
            }
            if (!own.isEmpty())
            {
                out.add(String.join(".", f) + ": one domain's cell wording " + own);
            }
        }
        return out;
    }


    private static Pattern word(String aWord)
    {
        return Pattern.compile("(?<![A-Za-z0-9_\\-])" + Pattern.quote(aWord) + "(?![A-Za-z0-9_])");
    }


    /** The word {@value #CELL_NGRAM}-grams of a text: lower case, hyphens inside words dropped. */
    static Set<String> ngrams(String aText)
    {
        String norm = NON_WORD
                .matcher(INNER_HYPHEN.matcher(aText.toLowerCase(Locale.ROOT)).replaceAll(""))
                .replaceAll(" ").strip();
        Set<String> out = new LinkedHashSet<>();
        if (norm.isEmpty())
        {
            return out;
        }
        List<String> w = List.of(norm.split(" ", -1));
        for (int i = 0; i + CELL_NGRAM <= w.size(); i++)
        {
            out.add(String.join(" ", w.subList(i, i + CELL_NGRAM)));
        }
        return out;
    }


    private static @Nullable JsonNode path(JsonNode aTree, List<String> aPath)
    {
        JsonNode n = aTree;
        for (String k : aPath)
        {
            n = n.get(k);
            if (n == null)
            {
                return null;
            }
        }
        return n;
    }


    private static void set(ObjectNode aTree, List<String> aPath, JsonNode aValue)
    {
        ObjectNode n = aTree;
        for (int i = 0; i < aPath.size() - 1; i++)
        {
            n = n.get(aPath.get(i)) instanceof ObjectNode next ? next : n.putObject(aPath.get(i));
        }
        n.set(aPath.get(aPath.size() - 1), aValue);
    }


    private static Map<String, String> keysAndTexts(Map<String, JsonNode> aScopes)
    {
        Map<String, String> out = new TreeMap<>();
        aScopes.forEach((k, v) -> out.put(k, LegScopes.sortedText(v)));
        return out;
    }


    /** Lazily opened store libraries (only a class-scope union reads them). */
    static Function<String, Library> lazyLibraries()
    {
        return new Function<>()
        {

            private @Nullable Function<String, Library> libraries;

            @Override
            public Library apply(String aPackage)
            {
                if (libraries == null)
                {
                    libraries = ReachClassifier.storeLibraries();
                }
                return libraries.apply(aPackage);
            }
        };
    }


    /**
     * Merges every set of a request file and writes the plan directory the applier reads:
     * {@code checks/<survivor>.yaml} (canonical) and {@code plan.json} (per set: survivor, removed,
     * leg scopes, every member's package scopes before the merge, text review, map rows; refusals
     * with their reason).
     *
     * @param args
     *            {@code <module dir> <request.tsv> <out dir> [round]}; the request file's columns
     *            are {@code set_key, survivor, members, message_from}
     * @throws IOException
     *             when a file cannot be read or written
     */
    public static void main(String[] args) throws IOException
    {
        Path module = Path.of(args[0]);
        Path out = Path.of(args[2]);
        String round = args.length > 3 ? args[3] : "-";
        SortedMap<String, JsonNode> corpus = PerDomainCopyCensus.readCorpus(module);
        Map<String, JsonNode> docs = new TreeMap<>();
        Path docsDir = module.resolve("rules-src").resolve("docs").resolve("COREJ");
        Function<String, Library> libraries = lazyLibraries();
        Files.createDirectories(out.resolve("checks"));
        ObjectNode plan = JsonNodeFactory.instance.objectNode();
        ArrayNode sets = plan.putArray("sets");
        ArrayNode refused = plan.putArray("refused");
        boolean header = true;
        for (String line : Files.readAllLines(Path.of(args[1]), StandardCharsets.UTF_8))
        {
            if (line.isBlank() || line.startsWith("#") || header)
            {
                header = header && (line.isBlank() || line.startsWith("#"));
                continue;
            }
            String[] c = line.split("\t", -1);
            JsonNode texts = c.length > 4 && !c[4].isBlank() && !"-".equals(c[4])
                    ? YAML.readTree(Files.readString(Path.of(c[4]), StandardCharsets.UTF_8))
                    : null;
            Request r = new Request(c[0], c[1], List.of(c[2].split(",", -1)), c[3], texts);
            for (String id : r.members())
            {
                Path d = docsDir.resolve(id + ".yaml");
                if (!docs.containsKey(id) && Files.isRegularFile(d))
                {
                    docs.put(id, YAML.readTree(Files.readString(d, StandardCharsets.UTF_8)));
                }
            }
            try
            {
                Merged m = merge(r, corpus, docs, libraries, round);
                Files.writeString(out.resolve("checks").resolve(m.survivor() + ".yaml"),
                        m.fileText(), StandardCharsets.UTF_8);
                ObjectNode s = sets.addObject();
                s.put("set_key", m.setKey());
                s.put("survivor", m.survivor());
                m.removed().forEach(s.putArray("removed")::add);
                ObjectNode legs = s.putObject("leg_scopes");
                m.legScopes().forEach(legs::set);
                m.textReview().forEach(s.putArray("text_review")::add);
                m.textAccepted().forEach(s.putArray("text_accepted")::add);
                ObjectNode members = s.putObject("member_scopes");
                for (String id : r.members())
                {
                    ObjectNode byPkg = members.putObject(id);
                    LegScopes.packageScopes(corpus.get(id)).forEach(byPkg::set);
                }
                ArrayNode rows = s.putArray("map_rows");
                m.mapRows().forEach(row ->
                {
                    ArrayNode a = rows.addArray();
                    row.forEach(a::add);
                });
            }
            catch (Refusal e)
            {
                ObjectNode x = refused.addObject();
                x.put("set_key", r.setKey());
                x.put("reason", e.getMessage());
            }
        }
        Files.writeString(out.resolve("plan.json"), JSON.writeValueAsString(plan) + "\n",
                StandardCharsets.UTF_8);
        System.out.println("[per-domain-copy-merge] " + sets.size() + " merged, " + refused.size()
                + " refused -> " + out);
    }
}
