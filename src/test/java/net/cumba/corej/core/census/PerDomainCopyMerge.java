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

    private static final String FINDINGS = "FINDINGS";

    private static final String FINDINGS_ABOUT = "FINDINGS ABOUT";

    /** A transient field: a merged leg's package key until its union Scope is set. */
    private static final String PACKAGE_KEY = "_package";

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    /** plan.json: LF line ends on every platform ({@code PlatformLineEndingGuardTest}). */
    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .defaultPrettyPrinter(LfOutput.prettyPrinter()).build();

    /**
     * The text fields taken from the {@code message_from} member (3.6). Never
     * {@code Source.Rationale}: the hand-written rationale lives in the private rule catalog, not
     * in a rule file (meta {@code PLAN-cleanup-rule-files-internal-references}, RFI-C9a).
     */
    private static final List<List<String>> TEXT_FIELDS = List.of(List.of("Description"),
            List.of("Outcome", "Message"), List.of("Outcome", "Message_Folded"),
            List.of("Source", "Variable"), List.of("Source", "Variable_or_Item"),
            List.of("Source", "Plain_Text"));

    /**
     * The text fields a decision's text file may set (MED-1; {@code Source.Domain} / {@code Class}
     * too; never {@code Source.Rationale}, as {@link #TEXT_FIELDS}).
     */
    private static final List<List<String>> DECIDED_TEXT_FIELDS = List.of(List.of("Description"),
            List.of("Outcome", "Message"), List.of("Outcome", "Message_Folded"),
            List.of("Source", "Class"), List.of("Source", "Domain"), List.of("Source", "Variable"),
            List.of("Source", "Variable_or_Item"), List.of("Source", "Subclass"),
            List.of("Source", "Plain_Text"));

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
            @Nullable JsonNode texts, String mapClass)
    {

        /** A request without decided text. */
        public Request(String setKey, String survivor, List<String> members, String messageFrom)
        {
            this(setKey, survivor, members, messageFrom, null);
        }


        /** A pure union ({@code UNION} map rows). */
        public Request(String setKey, String survivor, List<String> members, String messageFrom,
                @Nullable JsonNode texts)
        {
            this(setKey, survivor, members, messageFrom, texts, "UNION");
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
        // A3-FIN: a union the tool cannot form (a member domain outside the general member's class
        // scope, several general scopes) is decided by hand per package — the texts file's
        // Scope_Union, plan 3.3 "decided by hand (scope_form)"; its reach is the 7.2 arms' to prove
        JsonNode decided = aRequest.texts() == null ? null : aRequest.texts().get("Scope_Union");
        if (decided != null)
        {
            decided.fieldNames().forEachRemaining(p ->
            {
                if (!byPackage.containsKey(p))
                {
                    throw new Refusal("Scope_Union names " + p + ", which no member binds");
                }
            });
        }
        SortedMap<String, JsonNode> union = new TreeMap<>();
        byPackage.forEach((p, scopes) -> union.put(p,
                decided != null && decided.has(p) ? decidedScope(p, scopes, decided.get(p))
                        : unionScope(p, scopes, aLibraries)));

        // ---- the survivor tree
        String survivorDomain = PerDomainCopyCensus.singleDomain(survivor);
        // A3-FIN2: a set whose members all have the survivor's one domain keeps the survivor's own
        // spelling — the neutral form turns a string at a non-name slot ("PRDECOD" compared with
        // varname()) into "--DECOD", which no specialisation resolves (COREJ-SDTM-0998 / 0999)
        boolean oneDomain = survivorDomain != null && trees.stream()
                .allMatch(t -> survivorDomain.equals(PerDomainCopyCensus.singleDomain(t)));
        ObjectNode merged = (ObjectNode) (oneDomain ? survivor
                : PerDomainCopyCensus.neutralTree(survivor, survivorDomain)).deepCopy();
        String textDomain = PerDomainCopyCensus.singleDomain(textFrom);
        for (List<String> f : TEXT_FIELDS)
        {
            JsonNode v = path(textFrom, f);
            if (v != null && v.isTextual())
            {
                // RV-A3b HIGH-1: a one-domain set keeps its text as written too - the report
                // resolves a --X message token only where the specialised Check read that template
                // (MessageTokens), and a Check in the survivor's own spelling reads none, so a
                // neutral token would be printed verbatim (SDTM 0469 / 0470 / 0379 / 0998)
                set(merged, f,
                        TextNode.valueOf(oneDomain ? v.asText() : neutral(v.asText(), textDomain)));
            }
        }
        if (merged.get("Source") instanceof ObjectNode source)
        {
            // RV-MRGb MED-1: one coherent list each, never the members' lists pasted together;
            // A3-FIN4: a list no member carries stays absent (never an empty field none of them
            // had)
            putList(source, "Domain", unionDomains(trees));
            putList(source, "Class",
                    PerDomainCopyCensus.familyOf(aRequest.survivor()) != null
                            && aRequest.survivor().startsWith("COREJ-ADAM-")
                                    ? unionAdamClasses(trees)
                                    : unionClasses(trees));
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
        if (merged.get("Source") instanceof ObjectNode source)
        {
            canonicalSourceOrder(source);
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
                    aRound, aRequest.mapClass()));
        }
        return new Merged(aRequest.setKey(), aRequest.survivor(), ids.subList(1, ids.size()), text,
                views, review, accepted, rows);
    }


    /**
     * A decided union (A3-FIN): the members' non-dataset {@code Scope} axes with the decided
     * dataset axes. A decided scope that is no mapping, or that sets a non-dataset axis other than
     * the members' one value, is refused.
     */
    static JsonNode decidedScope(String aPackage, List<JsonNode> aScopes, JsonNode aDecided)
    {
        if (!(aDecided instanceof ObjectNode d))
        {
            throw new Refusal(aPackage + ": the decided Scope_Union is no mapping: " + aDecided);
        }
        Set<String> rest = new LinkedHashSet<>();
        for (JsonNode s : aScopes)
        {
            ObjectNode r = ((ObjectNode) s).deepCopy();
            DATASET_AXES.forEach(r::remove);
            rest.add(LegScopes.sortedText(r));
        }
        ObjectNode decidedRest = d.deepCopy();
        DATASET_AXES.forEach(decidedRest::remove);
        if (rest.size() != 1
                || (!decidedRest.isEmpty() && !rest.contains(LegScopes.sortedText(decidedRest))))
        {
            throw new Refusal(aPackage + ": the decided Scope_Union sets other non-dataset axes"
                    + " than the members' " + rest);
        }
        ObjectNode out = ((ObjectNode) aScopes.get(0)).deepCopy();
        DATASET_AXES.forEach(out::remove);
        d.properties().forEach(e ->
        {
            if (DATASET_AXES.contains(e.getKey()))
            {
                out.set(e.getKey(), e.getValue().deepCopy());
            }
        });
        return out;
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
            // A3-FIN5: the member's written axis order - DATASET_AXES is a Set.of, whose iteration
            // order is drawn per JVM (5 survivors' Scope came back in either order between runs)
            List<String> written = new ArrayList<>();
            r.fieldNames().forEachRemaining(written::add);
            for (String axis : written)
            {
                if (DATASET_AXES.contains(axis))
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
        // A3-PREP: members of ONE dataset scope at this package (a version-only part of the set) —
        // that scope; members scoped on ONE same axis by Include only (ADaM Data_Structures,
        // Subclasses, Datasets — Domains below) — the union of those Includes
        if (axes.stream().map(LegScopes::sortedText).distinct().count() == 1)
        {
            axes.get(0).properties().forEach(e -> out.set(e.getKey(), e.getValue().deepCopy()));
            return out;
        }
        String axis = oneDifferingIncludeAxis(axes);
        if (axis != null)
        {
            // the members agree on every other axis (a class / structure co-restriction they
            // share) and differ on one Include list only: the union of that list
            axes.get(0).properties().forEach(e -> out.set(e.getKey(), e.getValue().deepCopy()));
            Set<String> union = new TreeSet<>();
            axes.forEach(a -> a.path(axis).path(INCLUDE).forEach(v -> union.add(v.asText())));
            ArrayNode include = out.putObject(axis).putArray(INCLUDE);
            union.forEach(include::add);
            return out;
        }
        if (axes.stream().allMatch(
                a -> a.size() == 1 && a.path(DOMAINS).size() == 1 && a.path(DOMAINS).has(EXCLUDE)))
        {
            // several "every domain except …" members: the union excludes what EVERY one excludes
            Set<String> common = null;
            for (ObjectNode a : axes)
            {
                Set<String> ex = new TreeSet<>();
                a.path(DOMAINS).path(EXCLUDE).forEach(v -> ex.add(v.asText()));
                if (common == null)
                {
                    common = ex;
                }
                else
                {
                    common.retainAll(ex);
                }
            }
            ObjectNode d = out.putObject(DOMAINS);
            if (common == null || common.isEmpty())
            {
                d.putArray(INCLUDE).add("ALL");
            }
            else
            {
                ArrayNode ex = d.putArray(EXCLUDE);
                common.forEach(ex::add);
            }
            return out;
        }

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
                // A3-FIN2: the engine's membership — a FINDINGS class scope reaches a FINDINGS
                // ABOUT dataset (ScopeMatcher.describeClassMismatch), never the reverse
                if (cls == null || !(classes.contains(classKey(cls))
                        || (FINDINGS_ABOUT.equals(classKey(cls)) && classes.contains(FINDINGS))))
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
            // A3-PREP: the per-domain members bring back every domain the general member
            // excluded — every dataset, spelled as the specification's sole scope marker
            out.putObject(DOMAINS).putArray(INCLUDE).add("ALL");
        }
        return out;
    }


    /**
     * The one dataset axis the members' scopes differ on, when every member uses the same axes, the
     * others agree, and each member's differing axis is an {@code Include} only; else null.
     */
    private static @Nullable String oneDifferingIncludeAxis(List<ObjectNode> aAxes)
    {
        Set<String> names = new TreeSet<>();
        aAxes.get(0).fieldNames().forEachRemaining(names::add);
        String differing = null;
        for (String n : names)
        {
            Set<String> values = new TreeSet<>();
            for (ObjectNode a : aAxes)
            {
                Set<String> own = new TreeSet<>();
                a.fieldNames().forEachRemaining(own::add);
                if (!own.equals(names))
                {
                    return null;
                }
                values.add(LegScopes.sortedText(a.get(n)));
            }
            if (values.size() > 1)
            {
                if (differing != null)
                {
                    return null;
                }
                differing = n;
            }
        }
        if (differing == null)
        {
            return null;
        }
        String d = differing;
        return aAxes.stream().allMatch(a -> a.path(d).size() == 1 && a.path(d).has(INCLUDE)) ? d
                : null;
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
     * The generator's {@code Source} key order (catalog {@code generate-corej-rules.py}, its
     * {@code src_keys}: SDTM-like {@code Class, Domain, Variable, ...}, ADaM
     * {@code Class, Subclass,
     * Variable_or_Item, ...}); a key outside it keeps its place after them.
     */
    private static final List<String> SOURCE_ORDER = List.of("Class", "Subclass", "Domain",
            "Variable", "Variable_or_Item", "Condition", "Rule", "Plain_Text", "Severity");

    /**
     * A3-FIN4: a key the merge adds to {@code Source} (a decided {@code Variable}, a union list) is
     * written in the generator's order, not appended - the catalog generator emits the merged rule
     * in that order, and the canonicaliser keeps a {@code Source} as written (0033 and 0106 drifted
     * by the position of their decided {@code Variable}).
     */
    static void canonicalSourceOrder(ObjectNode aSource)
    {
        Map<String, JsonNode> rest = new LinkedHashMap<>();
        aSource.properties().forEach(e -> rest.put(e.getKey(), e.getValue()));
        aSource.removeAll();
        for (String k : SOURCE_ORDER)
        {
            JsonNode v = rest.remove(k);
            if (v != null)
            {
                aSource.set(k, v);
            }
        }
        rest.forEach(aSource::set);
    }


    /** A union list into {@code Source}, or the key removed when no member carried one. */
    private static void putList(ObjectNode aSource, String aKey, String aList)
    {
        if (aList.isEmpty())
        {
            aSource.remove(aKey);
        }
        else
        {
            aSource.put(aKey, aList);
        }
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


    /**
     * The members' ADaM {@code Source.Class} lists as ONE list (A3-ADAM F1): an ADaM class names a
     * structure ({@code "BASIC DATA STRUCTURE"}), so the list is {@code "; "}-separated, each class
     * once, in the members' order (by id) — never the SDTM class order, never comma-split.
     */
    static String unionAdamClasses(List<JsonNode> aTrees)
    {
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode t : aTrees)
        {
            for (String c : t.path("Source").path("Class").asText("").split(";", -1))
            {
                if (!c.isBlank())
                {
                    seen.add(c.strip());
                }
            }
        }
        return String.join("; ", seen);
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


    /**
     * {@code <DOM>XXXX} at a name position → {@code --XXXX} — never the start of a rule id
     * ({@code COREJ-SEND-0961}, {@code CORE-000123} for a {@code CO} member: the name is followed
     * by a hyphen, an optional word and a hyphen, then a digit; A3-FIN2). Text only: the census key
     * keeps {@link PerDomainCopyCensus#prefixPattern} unchanged (its compared fields carry no id).
     */
    static String neutral(String aText, @Nullable String aDomain)
    {
        if (aDomain == null)
        {
            return aText;
        }
        Matcher m = Pattern
                .compile("(?<![A-Za-z0-9_\\-])" + Pattern.quote(aDomain)
                        + "(?=([A-Z][A-Z0-9]{1,6})(?![A-Za-z0-9_])(?!-(?:[A-Z]+-)?[0-9]))")
                .matcher(aText);
        StringBuilder out = new StringBuilder();
        while (m.find())
        {
            // RV-A3b L2: a prose word that merely starts with the domain code is no variable name
            // ("per SENDIG 3.1"@SE, "the COREJ rule"@CO, "SUPPQUAL"@SU); CL-A3 LOW-4: nor is the
            // name of a dataset the SDTM Model names ("SUPPAE"@SU, "APRELSUB"@AP, "SQAPMH"@SQ)
            String word = aDomain + m.group(1);
            m.appendReplacement(out,
                    PROSE_WORDS.contains(word)
                            || net.cumba.datatable.study.DomainOfHead.namedByTheModel(word)
                                    ? aDomain
                                    : "--");
        }
        m.appendTail(out);
        return out.toString();
    }

    /**
     * Upper-case words of rule prose that begin with a domain code and name no variable — the
     * standards, the relationship and supplemental datasets, the products — never neutralised
     * (RV-A3b L2).
     */
    static final Set<String> PROSE_WORDS = Set.of("SENDIG", "SDTMIG", "CDASHIG", "ADAMIG", "SDTM",
            "SEND", "CDASH", "ADAM", "CDISC", "COREJ", "CORE", "SUPPQUAL", "SUPP", "RELREC",
            "RELSUB", "RELSPEC", "RELREF", "POOLDEF", "MEDDRA", "TRUE", "FALSE", "NULL", "TEXT",
            "DEFINE");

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
        // A3-ADAM F1: an ADaM member scoped to ONE structure or subclass speaks for it when the
        // survivor's text names that structure ("BDS", "TTE") outside the Source lists
        Set<String> structures = new TreeSet<>();
        aTrees.forEach(t ->
        {
            for (String axis : List.of("Data_Structures", "Subclasses"))
            {
                JsonNode inc = t.path("Scope").path(axis).path(INCLUDE);
                if (inc.size() == 1)
                {
                    structures.add(inc.get(0).asText());
                }
            }
        });
        if (structures.size() < 2)
        {
            structures.clear(); // one structure for every member: naming it speaks for all
        }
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
            if (!f.equals(List.of("Source", "Class")) && !f.equals(List.of("Source", "Subclass")))
            {
                for (String st : structures)
                {
                    if (word(st).matcher(text).find())
                    {
                        hits.add(st);
                    }
                }
            }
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

    /** A neutral prefix {@code --X} at a name position (re-prefixed to a member's own domain). */
    private static final Pattern NEUTRAL_AT_NAME = Pattern
            .compile("(?<![A-Za-z0-9_\\-])--(?=[A-Z][A-Z0-9]{1,6}(?![A-Za-z0-9_]))");

    /**
     * One field edit of a member BEFORE the merge (A3; plan 3.5 severity ALIGN, 3.7 REWRITE, 3.10
     * near-copy ALIGN — the order is edit → census → merge, so the census, not the decision, says
     * the edited members are one check).
     *
     * @param id
     *            the member edited
     * @param path
     *            the field ({@code Executability}, {@code Requirements}, {@code Severity},
     *            {@code Check}, …)
     * @param value
     *            the new value (texts in the neutral {@code --} form), or {@code null} with
     *            {@code from}; a JSON {@code null} removes the field
     * @param from
     *            the member whose value (neutralised at its own domain) is taken, or {@code null}
     */
    public record Edit(String id, List<String> path, @Nullable JsonNode value,
            @Nullable String from)
    {
    }

    /**
     * A member with its decided field edits, through the canonicaliser: each value in the neutral
     * form ({@code from}: the source member's value neutralised at its own domain), re-prefixed to
     * the member's own domain at name positions (a member of no single domain keeps {@code --});
     * the edited member must still load at every version it binds.
     *
     * @param aId
     *            the member
     * @param aEdits
     *            its edits, applied in order
     * @param aCorpus
     *            id → authored tree
     * @return the edited member's canonical check file
     * @throws Refusal
     *             when an edit names no member or field, or the edited member does not load
     */
    public static String edit(String aId, List<Edit> aEdits, Map<String, JsonNode> aCorpus)
    {
        JsonNode own = aCorpus.get(aId);
        if (own == null)
        {
            throw new Refusal(aId + " is not authored (changed since the decision)");
        }
        ObjectNode tree = ((ObjectNode) own).deepCopy();
        for (Edit e : aEdits)
        {
            // the domain of the tree AS EDITED so far (a Scope edit that adds a domain leaves the
            // later texts neutral — the LEG-MOVE arm)
            String domain = PerDomainCopyCensus.singleDomain(tree);
            JsonNode v = e.value();
            if (e.from() != null)
            {
                JsonNode src = aCorpus.get(e.from());
                JsonNode sv = src == null ? null : path(src, e.path());
                if (sv == null)
                {
                    throw new Refusal(aId + ": " + String.join(".", e.path()) + " from " + e.from()
                            + ": the source member has no such field");
                }
                v = PerDomainCopyCensus.neutralCheck(sv, PerDomainCopyCensus.singleDomain(src));
            }
            if (v == null || v.isNull())
            {
                remove(tree, e.path());
            }
            else
            {
                set(tree, e.path(), prefixed(v, domain));
            }
        }
        String text;
        try
        {
            text = RuleCanonicalizer.canonicalFile(YAML.writeValueAsString(tree));
            JsonNode back = AuthoredRuleAssembler.readYamlTree(text);
            for (StandardVersion sv : AuthoredRuleAssembler.standardsOf(back))
            {
                AssembledRule a = AuthoredRuleAssembler.assemble(text, null, List.of(), sv);
                if (a.hasErrors())
                {
                    throw new Refusal(
                            aId + ": the edited member does not load at " + sv + ": " + a);
                }
            }
        }
        catch (IOException | IllegalStateException x)
        {
            throw new Refusal(
                    aId + ": the canonicaliser refused the edited member: " + x.getMessage(), x);
        }
        return text;
    }


    /** Every text of a node with {@code --X} at a name position re-prefixed to a domain. */
    static JsonNode prefixed(JsonNode aNode, @Nullable String aDomain)
    {
        if (aDomain == null)
        {
            return aNode.deepCopy();
        }
        if (aNode.isTextual())
        {
            return TextNode.valueOf(NEUTRAL_AT_NAME.matcher(aNode.asText())
                    .replaceAll(Matcher.quoteReplacement(aDomain)));
        }
        if (aNode instanceof ObjectNode o)
        {
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            o.properties().forEach(e -> out.set(e.getKey(), prefixed(e.getValue(), aDomain)));
            return out;
        }
        if (aNode instanceof ArrayNode a)
        {
            ArrayNode out = JsonNodeFactory.instance.arrayNode();
            a.forEach(e -> out.add(prefixed(e, aDomain)));
            return out;
        }
        return aNode.deepCopy();
    }


    private static void remove(ObjectNode aTree, List<String> aPath)
    {
        JsonNode n = aTree;
        for (int i = 0; i < aPath.size() - 1; i++)
        {
            n = n.get(aPath.get(i));
            if (n == null)
            {
                return;
            }
        }
        if (n instanceof ObjectNode o)
        {
            o.remove(aPath.get(aPath.size() - 1));
        }
    }


    /**
     * The edit mode of {@link #main}: {@code --edit <module dir> <edits.tsv> <out dir>}; the edits
     * file's columns are {@code id, path (dotted), from (id or -), value (JSON or -)}; writes
     * {@code checks/<id>.yaml} per edited member and {@code edit-plan.json} (edited ids, refusals).
     */
    static void editMain(String[] args) throws IOException
    {
        Path module = Path.of(args[1]);
        Path out = Path.of(args[3]);
        SortedMap<String, JsonNode> corpus = PerDomainCopyCensus.readCorpus(module);
        Map<String, List<Edit>> byId = new LinkedHashMap<>();
        boolean header = true;
        for (String line : Files.readAllLines(Path.of(args[2]), StandardCharsets.UTF_8))
        {
            if (line.isBlank() || line.startsWith("#") || header)
            {
                header = header && (line.isBlank() || line.startsWith("#"));
                continue;
            }
            String[] c = line.split("\t", -1);
            JsonNode value = "-".equals(c[3]) ? null : JSON.readTree(c[3]);
            byId.computeIfAbsent(c[0], _ -> new ArrayList<>()).add(new Edit(c[0],
                    List.of(c[1].split("\\.", -1)), value, "-".equals(c[2]) ? null : c[2]));
        }
        Files.createDirectories(out.resolve("checks"));
        ObjectNode plan = JsonNodeFactory.instance.objectNode();
        ArrayNode edited = plan.putArray("edited");
        ArrayNode refused = plan.putArray("refused");
        for (Map.Entry<String, List<Edit>> e : byId.entrySet())
        {
            try
            {
                Files.writeString(out.resolve("checks").resolve(e.getKey() + ".yaml"),
                        edit(e.getKey(), e.getValue(), corpus), StandardCharsets.UTF_8);
                edited.add(e.getKey());
            }
            catch (Refusal x)
            {
                ObjectNode r = refused.addObject();
                r.put("id", e.getKey());
                r.put("reason", x.getMessage());
            }
        }
        Files.writeString(out.resolve("edit-plan.json"), JSON.writeValueAsString(plan) + "\n",
                StandardCharsets.UTF_8);
        System.out.println("[per-domain-copy-merge] edit: " + edited.size() + " edited, "
                + refused.size() + " refused -> " + out);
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
        if (args.length > 0 && "--edit".equals(args[0]))
        {
            editMain(args);
            return;
        }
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
            Request r = new Request(c[0], c[1], List.of(c[2].split(",", -1)), c[3], texts,
                    c.length > 5 && !c[5].isBlank() ? c[5] : "UNION");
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
