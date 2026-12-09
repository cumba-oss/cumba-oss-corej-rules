package net.cumba.corej.core.expr.convert;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import net.cumba.corej.core.RulePackageManifest;
import net.cumba.corej.core.expr.convert.SourceDocumentVocabulary.Document;
import net.cumba.corej.core.expr.convert.SourceReferenceClassifier.Kind;
import net.cumba.corej.core.expr.convert.SourceReferenceClassifier.Ref;
import net.cumba.corej.define.conformance.rule.DefineRulePackageManifest;
import org.jspecify.annotations.Nullable;

/**
 * The typed reference census ({@code PLAN-feature-rule-view-source-docs.md} section 5.1) as data
 * and checks, so {@code SourceReferenceCensusTest} runs the checks on the shipped corpus (no
 * problem) and on planted variants (a problem each).
 *
 * <p>
 * The population is every reference of every <b>shipped</b> rule — the ids of the release packages
 * and of the Define-XML packages, never the family folders (parked and draft rules are not shipped)
 * — classified by {@link SourceReferenceClassifier} from the authored files.
 * </p>
 */
public final class SourceReferenceCensus
{

    /** The family name the Define-XML rules are counted under. */
    public static final String DEFINE = "DEFINE";

    /** The exception register, module-relative. */
    public static final Path REGISTER = Path.of("src", "test", "resources", "registers",
            "source-reference-exceptions.tsv");

    private static final Pattern SECTION = Pattern.compile("\\d+(\\.\\d+)*");

    private static final Pattern PAGE = Pattern.compile("p\\. \\d+(:\\d+(–(\\d+:)?\\d+)?|–\\d+)?");

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private SourceReferenceCensus()
    {
    }

    /**
     * One reference of one shipped rule.
     *
     * @param ruleId
     *            the rule's full id
     * @param family
     *            its family ({@value #DEFINE} for a Define-XML rule)
     * @param ref
     *            the reference
     */
    public record Entry(String ruleId, String family, Ref ref)
    {
    }


    /**
     * The register key of a reference that carries a reason.
     *
     * @param ruleId
     *            the rule
     * @param origin
     *            where it was authored
     * @param document
     *            the authored document
     * @param locator
     *            the authored locator
     * @param reason
     *            the neutral reason
     */
    public record Row(String ruleId, String origin, String document, String locator,
            String reason) implements Comparable<Row>
    {

        @Override
        public int compareTo(Row o)
        {
            return toString().compareTo(o.toString());
        }


        /** The register line without its count. */
        String line()
        {
            return String.join("\t", ruleId, origin, document, locator, reason);
        }
    }

    /**
     * Classifies every reference of every shipped rule.
     *
     * @param aReleaseDir
     *            the generated release tree
     * @param aDefineDir
     *            the generated Define-XML tree
     * @param aSrcRoot
     *            {@code rules-src}
     * @param aDefineChecks
     *            {@code rules-define-src/checks}
     * @param aClassifier
     *            the classifier
     * @return the population, rule-id ordered per family
     * @throws IOException
     *             if a file cannot be read
     */
    public static List<Entry> population(Path aReleaseDir, Path aDefineDir, Path aSrcRoot,
            Path aDefineChecks, SourceReferenceClassifier aClassifier)
        throws IOException
    {
        List<Entry> out = new ArrayList<>();
        TreeMap<String, String> familyOf = new TreeMap<>();
        for (RulePackageManifest.Entry e : RulePackageManifest.load(aReleaseDir).packages())
        {
            JsonNode pkg = new ObjectMapper().readTree(aReleaseDir.resolve(e.file()).toFile());
            pkg.path("rules").properties().forEach(r -> familyOf.put(r.getKey(), e.family()));
        }
        for (Map.Entry<String, String> r : familyOf.entrySet())
        {
            Path check = aSrcRoot.resolve("checks").resolve(r.getValue())
                    .resolve(r.getKey() + ".yaml");
            Path docs = aSrcRoot.resolve("docs").resolve(r.getValue())
                    .resolve(r.getKey() + ".yaml");
            String checkText = Files.readString(check, StandardCharsets.UTF_8);
            String docsText = Files.isRegularFile(docs)
                    ? Files.readString(docs, StandardCharsets.UTF_8)
                    : null;
            JsonNode checkTree = YAML.readTree(checkText);
            for (Ref ref : aClassifier.classifyRule(checkText, checkTree, docsText,
                    docsText == null ? null : YAML.readTree(docsText)))
            {
                out.add(new Entry(r.getKey(), r.getValue(), ref));
            }
        }
        TreeMap<String, String> defineFamilyOf = new TreeMap<>();
        for (DefineRulePackageManifest.Entry e : DefineRulePackageManifest.load(aDefineDir)
                .packages())
        {
            JsonNode pkg = new ObjectMapper().readTree(aDefineDir.resolve(e.file()).toFile());
            pkg.path("rules").properties().forEach(r -> defineFamilyOf.put(r.getKey(), e.family()));
        }
        for (Map.Entry<String, String> r : defineFamilyOf.entrySet())
        {
            String text = Files.readString(
                    aDefineChecks.resolve(r.getValue()).resolve(r.getKey() + ".yaml"),
                    StandardCharsets.UTF_8);
            out.add(new Entry(r.getKey(), DEFINE,
                    aClassifier.classifyDefineRule(text, YAML.readTree(text))));
        }
        return out;
    }


    /** The register rows (with counts) the population calls for: every reference with a reason. */
    public static Map<Row, Integer> rows(List<Entry> aPopulation)
    {
        Map<Row, Integer> out = new TreeMap<>();
        for (Entry e : aPopulation)
        {
            Ref r = e.ref();
            if (r.reason() != null)
            {
                out.merge(new Row(e.ruleId(), r.origin().name(), r.authoredDocument(),
                        r.authoredLocator(), r.reason()), 1, Integer::sum);
            }
        }
        return out;
    }


    /** Reads the register: {@code rule_id, origin, document, locator, reason, count}. */
    public static Map<Row, Integer> readRegister(Path aFile) throws IOException
    {
        Map<Row, Integer> out = new TreeMap<>();
        for (String line : Files.readAllLines(aFile, StandardCharsets.UTF_8))
        {
            if (line.isBlank() || line.startsWith("#") || line.startsWith("rule_id\t"))
            {
                continue;
            }
            String[] f = line.split("\t", -1);
            out.put(new Row(f[0], f[1], f[2], f[3], f[4]), Integer.parseInt(f[5]));
        }
        return out;
    }


    /** The register text of a set of rows. */
    public static String registerText(Map<Row, Integer> aRows)
    {
        StringBuilder sb = new StringBuilder();
        sb.append("# The source-reference exception register (PLAN-feature-rule-view-source-docs.md"
                + " section 5.1):\n");
        sb.append("# every shipped reference the classifier cannot type, or a join it cannot pair."
                + " Exact: SourceReferenceCensusTest\n");
        sb.append("# fails on a missing and on a surplus row. Corpus defects for a rule round; the"
                + " reasons are neutral.\n");
        sb.append("rule_id\torigin\tdocument\tlocator\treason\tcount\n");
        aRows.forEach((r, n) -> sb.append(r.line()).append('\t').append(n).append('\n'));
        return sb.toString();
    }


    /** Reference count per {@code family/origin}. */
    public static Map<String, Integer> counts(List<Entry> aPopulation)
    {
        Map<String, Integer> out = new TreeMap<>();
        aPopulation.forEach(e -> out.merge(e.family() + "/" + e.ref().origin(), 1, Integer::sum));
        return out;
    }


    /** The kinds each family exhibits. */
    public static Map<String, Set<Kind>> kinds(List<Entry> aPopulation)
    {
        Map<String, Set<Kind>> out = new TreeMap<>();
        aPopulation.forEach(e -> out.computeIfAbsent(e.family(), _ -> EnumSet.noneOf(Kind.class))
                .add(e.ref().kind()));
        return out;
    }


    /**
     * Every census check (section 5.1) over a population.
     *
     * @param aPopulation
     *            the classified references
     * @param aRegister
     *            the exception register
     * @param aVocabulary
     *            the vocabulary
     * @param aFloors
     *            {@code family/origin} → the least count (the measured one, zero slack)
     * @param aRoster
     *            family → the kinds it must exhibit
     * @param aFamilies
     *            the families the walk must reach
     * @return the problems, empty when the census holds
     */
    public static List<String> problems(List<Entry> aPopulation, Map<Row, Integer> aRegister,
            SourceDocumentVocabulary aVocabulary, Map<String, Integer> aFloors,
            Map<String, Set<Kind>> aRoster, Set<String> aFamilies)
    {
        List<String> out = new ArrayList<>();
        for (Entry e : aPopulation)
        {
            String typed = typed(e.ref(), aVocabulary);
            if (typed != null)
            {
                out.add(e.ruleId() + ": " + typed + " - " + e.ref());
            }
            String page = pageMismatch(e.ref(), aVocabulary);
            if (page != null)
            {
                out.add(e.ruleId() + ": " + page + " - " + e.ref());
            }
        }
        Map<Row, Integer> wanted = rows(aPopulation);
        for (Row r : union(wanted.keySet(), aRegister.keySet()))
        {
            Integer want = wanted.get(r);
            Integer got = aRegister.get(r);
            if (want == null)
            {
                out.add("register row for a reference the census does not list: " + r.line());
            }
            else if (!want.equals(got))
            {
                out.add("unregistered reference (" + want + " in the corpus, " + got
                        + " registered): " + r.line());
            }
        }
        Map<String, Integer> counts = counts(aPopulation);
        aFloors.forEach((k, floor) ->
        {
            int n = counts.getOrDefault(k, 0);
            if (n < floor)
            {
                out.add("population " + k + " is " + n + ", below its floor " + floor);
            }
        });
        Map<String, Set<Kind>> kinds = kinds(aPopulation);
        aRoster.forEach((family, need) ->
        {
            Set<Kind> missing = EnumSet.noneOf(Kind.class);
            missing.addAll(need);
            missing.removeAll(kinds.getOrDefault(family, Set.of()));
            if (!missing.isEmpty())
            {
                out.add("family " + family + " exhibits no " + missing);
            }
        });
        if (!kinds.keySet().equals(aFamilies))
        {
            out.add("the walk reached " + kinds.keySet() + ", expected " + aFamilies);
        }
        aVocabulary.aliasOwners().forEach((alias, keys) ->
        {
            if (keys.size() != 1)
            {
                out.add("alias \"" + alias + "\" maps to " + keys);
            }
        });
        return out;
    }


    /**
     * A page reference is read from a sidecar's {@code Pages}: origin {@code CITATION}, on a
     * reference key, and its document is the one its authored {@code Document} names (the census's
     * own reading of the alias, against the classifier's). {@code null} when it holds.
     */
    static @Nullable String pageMismatch(Ref aRef, SourceDocumentVocabulary aVocabulary)
    {
        if (aRef.kind() != Kind.PAGE)
        {
            return null;
        }
        if (aRef.origin() != SourceReferenceClassifier.Origin.CITATION
                || aRef.standardLeg() == null)
        {
            return "a page reference not read from Pages";
        }
        for (String part : aRef.authoredDocument().split("[;|]", -1))
        {
            Optional<Document> d = aVocabulary.byAlias(part.strip());
            if (d.isPresent())
            {
                return d.get().key().equals(aRef.documentKey()) ? null
                        : "page document " + aRef.documentKey() + " is not the one "
                                + aRef.authoredDocument() + " names (" + d.get().key() + ")";
            }
        }
        return "page document " + aRef.authoredDocument() + " is no alias";
    }


    /** Why a reference is not typed as its kind allows, or {@code null} when it is. */
    static String typed(Ref aRef, SourceDocumentVocabulary aVocabulary)
    {
        if (aRef.kind() == Kind.UNRESOLVED)
        {
            return aRef.reason() == null ? "unresolved without a reason" : null;
        }
        Optional<Document> doc = aRef.documentKey() == null ? Optional.empty()
                : aVocabulary.byKey(aRef.documentKey());
        if (doc.isEmpty())
        {
            return "document key " + aRef.documentKey() + " not in the vocabulary";
        }
        Document d = doc.get();
        String kind = d.kindLower();
        String locator = aRef.locator() == null ? "" : aRef.locator();
        return switch (aRef.kind())
        {
        case SECTION -> !"pdf".equals(kind) && !"html".equals(kind) ? "SECTION on a " + kind
                : SECTION.matcher(locator).matches() ? null : "SECTION locator not \\d+(\\.\\d+)*";
        case NAMED_SECTION -> !"pdf".equals(kind) && !"html".equals(kind)
                ? "NAMED_SECTION on a " + kind
                : d.domains().contains(locator) || d.isAppendix(locator)
                        || d.namedSections().contains(locator) ? null
                                : "NAMED_SECTION not a domain, appendix or named section";
        case WORKBOOK_ROW -> !"xlsx".equals(kind) ? "WORKBOOK_ROW on a " + kind
                : d.idColumns().stream().anyMatch(
                        c -> c.header().equals(aRef.idColumn()) && c.matches(locator)) ? null
                                : "WORKBOOK_ROW id not in its column's grammar";
        case PAGE -> !"pdf".equals(kind) ? "PAGE on a " + kind
                : PAGE.matcher(locator).matches() ? null : "PAGE locator not p. N[:L[–[M:]K]]";
        case DOCUMENT -> "none".equals(kind) ? "DOCUMENT on a none document"
                : SourceReferenceClassifier.UNPAIRED.equals(aRef.reason())
                        || aRef.authoredLocator().isEmpty() || "—".equals(aRef.authoredLocator())
                        || d.aliases().contains(aRef.authoredLocator()) ? null
                                : "DOCUMENT with a section";
        case NONE -> "none".equals(kind) ? null : "NONE on a " + kind;
        case UNRESOLVED -> null;
        };
    }


    private static Set<Row> union(Set<Row> a, Set<Row> b)
    {
        Set<Row> u = new TreeSet<>(a);
        u.addAll(b);
        return u;
    }
}
