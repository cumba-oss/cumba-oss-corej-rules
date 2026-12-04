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

    /**
     * The census's reading of an authored page reference and of a version directly before it (Q11
     * review H1-1). Its patterns are copies of the classifier's grammar ({@code PAGE},
     * {@code VERSION_BEFORE}, {@code SECTION_WORD}) and the scan around them is its own (look-back,
     * one version per page or line of a list, pairing in order). What the check proves: the
     * classifier's code applies that grammar as stated - every page it emits is paired with a page
     * this scan reads, in the same order and count, and a page after a version token names that
     * version's document. What it does NOT prove: that the grammar reads the corpus's prose rightly
     * - a grammar defect is in both copies and passes here (Q11 fold A2 L-a was one). The grammar
     * is pinned by the planted sentences of {@code SourceReferenceCensusTest} and was measured
     * against a separately written python oracle over the shipped corpus.
     */
    private static final Pattern AUTHORED_PAGE = Pattern
            .compile("pp?\\. ?\\d+(?::\\d+(?:[–-](?:\\d+:)?\\d+)?"
                    + "((?:(?:,|\\s+and)\\s*\\d+:\\d+(?:[–-](?:\\d+:)?\\d+)?)*)"
                    + "|(?:[–-]\\d+(?!\\d|:\\d))?((?:,\\s*\\d+(?:[–-]\\d+)?(?!\\d|[.:]\\d))*))");

    private static final Pattern LIST_PAGE = Pattern.compile(",\\s*\\d+");

    private static final Pattern LIST_LINE = Pattern.compile("(?:,|\\band)\\s*\\d+:");

    private static final Pattern VERSION_JUST_BEFORE = Pattern
            .compile("(?:^|[^\\w.])v?(\\d+(?:\\.\\d+)+)[\\s(,;]{1,4}$");

    private static final Pattern NOT_A_VERSION = Pattern.compile(
            "(?i)(?<![A-Za-z])(?:(?:table|tables|section|sections|figure|figures|appendix|example"
                    + "|assumption" + "|chapter|item|step|row|§)\\s*v?"
                    + "(?:(?:[\\d.]+\\s*,\\s*)*[\\d.]+\\s*(?:and|&)\\s*)?"
                    + "|(?:tables|sections|figures)\\s*v?(?:[\\d.]+\\s*,\\s*)+)$");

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
     * @param versionBefore
     *            a Rationale page reference's version token directly before it in the authored text
     *            ({@code 3.1 p. 99}), {@code null} when none or for another origin
     */
    public record Entry(String ruleId, String family, Ref ref, @Nullable String versionBefore)
    {

        /**
         * An entry with no version before it.
         *
         * @param ruleId
         *            the rule's full id
         * @param family
         *            its family
         * @param ref
         *            the reference
         */
        public Entry(String ruleId, String family, Ref ref)
        {
            this(ruleId, family, ref, null);
        }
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
            List<String> before = versionsBefore(
                    checkTree.path("Source").path("Rationale").asText(""));
            int page = 0;
            for (Ref ref : aClassifier.classifyRule(checkText, checkTree, docsText,
                    docsText == null ? null : YAML.readTree(docsText)))
            {
                String version = null;
                if (ref.origin() == SourceReferenceClassifier.Origin.RATIONALE)
                {
                    // the census's own scan pairs with the classifier's in order; a different
                    // count is a problem of its own (see problems)
                    version = page < before.size() ? before.get(page) : MISPAIRED;
                    page++;
                }
                out.add(new Entry(r.getKey(), r.getValue(), ref, version));
            }
            if (page != before.size())
            {
                out.add(new Entry(r.getKey(), r.getValue(),
                        new Ref(Kind.UNRESOLVED, SourceReferenceClassifier.Origin.RATIONALE, null,
                                "", null, "", null, null, "check", 1, null, null),
                        MISPAIRED));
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

    /** The version mark of a page reference the census's own scan cannot pair. */
    static final String MISPAIRED = "?";

    /**
     * Per authored page of a Rationale (each page of a page list), in order, the version token
     * directly before its reference ({@code ""} when none): the census's own scan, see
     * {@link #AUTHORED_PAGE}.
     *
     * @param aRationale
     *            the Rationale text
     * @return one element per page reference
     */
    static List<String> versionsBefore(String aRationale)
    {
        List<String> out = new ArrayList<>();
        java.util.regex.Matcher m = AUTHORED_PAGE.matcher(aRationale);
        while (m.find())
        {
            String before = aRationale.substring(Math.max(0, m.start() - 48), m.start());
            java.util.regex.Matcher v = VERSION_JUST_BEFORE.matcher(before);
            String version = v.find()
                    && !NOT_A_VERSION.matcher(before.substring(0, v.start(1))).find() ? v.group(1)
                            : "";
            // one element per page: a list's pages all follow the version before its first
            int pages = 1;
            java.util.regex.Matcher item = m.group(1) != null ? LIST_LINE.matcher(m.group(1))
                    : LIST_PAGE.matcher(m.group(2));
            while (item.find())
            {
                pages++;
            }
            for (int i = 0; i < pages; i++)
            {
                out.add(version);
            }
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
            String version = versionMismatch(e, aVocabulary);
            if (version != null)
            {
                out.add(e.ruleId() + ": " + version + " - " + e.ref());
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
     * Q11 review H1-1: a page reference directly after a version token names that version's
     * document (a bare {@code 3.1 p. 99} is never the latest edition), or the census and the
     * classifier did not read the Rationale's pages alike. {@code null} when it holds.
     */
    static @Nullable String versionMismatch(Entry aEntry, SourceDocumentVocabulary aVocabulary)
    {
        String before = aEntry.versionBefore();
        if (MISPAIRED.equals(before))
        {
            return "the Rationale's page references do not pair with the census's own reading";
        }
        if (before == null || before.isEmpty() || aEntry.ref().kind() != Kind.PAGE
                || aEntry.ref().documentKey() == null)
        {
            return null;
        }
        String version = aVocabulary.byKey(aEntry.ref().documentKey()).map(Document::version)
                .orElse(null);
        return before.equals(version) ? null
                : "page reference after version " + before + " names " + aEntry.ref().documentKey();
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
