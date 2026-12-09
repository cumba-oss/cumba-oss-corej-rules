package net.cumba.corej.core.expr.convert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import java.util.Set;
import java.util.TreeMap;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.expr.convert.SourceDocumentVocabulary.Document;
import net.cumba.corej.core.expr.convert.SourceDocumentVocabulary.IdColumn;
import net.cumba.corej.core.expr.convert.SourceDocumentVocabulary.Sheet;
import net.cumba.corej.core.expr.convert.SourceReferenceCensus.Entry;
import net.cumba.corej.core.expr.convert.SourceReferenceCensus.Row;
import net.cumba.corej.core.expr.convert.SourceReferenceClassifier.Kind;
import net.cumba.corej.core.expr.convert.SourceReferenceClassifier.Origin;
import net.cumba.corej.core.expr.convert.SourceReferenceClassifier.Ref;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The typed reference census ({@code PLAN-feature-rule-view-source-docs.md} section 5.1): every
 * reference of every shipped rule — citation section parts, authority references, the page locators
 * of the docs sidecars' {@code Pages}, Define-XML rules — has a kind its document can hold and a
 * locator its closed grammar matches, or is listed in the exception register
 * {@code source-reference-exceptions.tsv}, exactly.
 *
 * <p>
 * Not vacuous: a floor per family and origin at the measured count (zero slack), a roster of the
 * kinds each family must exhibit, the walk's reach (every family of both manifests), and the
 * planted controls below, each of which must red the census.
 * </p>
 * <p>
 * ⚑ To re-measure after a rule round: {@code -Dsource.census.measure=
 *
<dir>
 * } writes the register the corpus calls for and the counts into {@code
 *
<dir>
 * } (the test then fails, naming the files).
 * </p>
 */
class SourceReferenceCensusTest
{

    /**
     * The measured populations, zero slack (Q11 P2, 2026-12-03). The four RATIONALE floors are gone
     * with the Rationale (meta PLAN-cleanup-rule-files-internal-references, RFI-D4): its resolved
     * pages were lifted into the sidecars' {@code Pages}, now {@code PAGE} references of origin
     * {@code CITATION}, so the CITATION floor of COREJ grows by the lift. Only the pages on a
     * document the rule cites, on a line of that edition, were kept: COREJ/CITATION 13904 = 13040 +
     * the 864 kept COREJ locators, CDISC/CITATION 5815 = 5815 + 0 (its three pages named a document
     * the rules do not cite). Measured with {@code -Dsource.census.measure} (2026-12-09).
     */
    private static final Map<String, Integer> FLOORS = Map.ofEntries(
            Map.entry("CDISC/AUTHORITY", 5216), Map.entry("CDISC/CITATION", 5815),
            Map.entry("COREJ/AUTHORITY", 13028), Map.entry("COREJ/CITATION", 13904),
            Map.entry("FDA/AUTHORITY", 9175), Map.entry("FDA/CITATION", 6689),
            Map.entry("PMDA/AUTHORITY", 5754), Map.entry("PMDA/CITATION", 3106),
            Map.entry("DEFINE/DEFINE", 411));

    /**
     * The kinds each family must exhibit (section 5.1; COREJ's authority is its own rules; COREJ's
     * {@code PAGE} comes from its sidecars' {@code Pages} since the Rationale left the rule files).
     */
    private static final Map<String, Set<Kind>> ROSTER = Map.of("CDISC",
            EnumSet.of(Kind.SECTION, Kind.NAMED_SECTION, Kind.WORKBOOK_ROW), "COREJ",
            EnumSet.of(Kind.SECTION, Kind.NAMED_SECTION, Kind.PAGE, Kind.NONE), "FDA",
            EnumSet.of(Kind.WORKBOOK_ROW, Kind.SECTION, Kind.DOCUMENT), "PMDA",
            EnumSet.of(Kind.WORKBOOK_ROW), SourceReferenceCensus.DEFINE,
            EnumSet.of(Kind.WORKBOOK_ROW));

    private static final Set<String> FAMILIES = Set.of("CDISC", "COREJ", "FDA", "PMDA",
            SourceReferenceCensus.DEFINE);

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private static SourceDocumentVocabulary vocabulary;

    private static SourceReferenceClassifier classifier;

    private static List<Entry> population;

    private static Map<Row, Integer> register;

    @BeforeAll
    static void classify() throws IOException
    {
        vocabulary = SourceDocumentVocabulary.load();
        classifier = new SourceReferenceClassifier(vocabulary);
        population = SourceReferenceCensus.population(CorpusPaths.releaseRules(),
                CorpusPaths.defineRules(), Path.of("rules-src"),
                Path.of("rules-define-src", "checks"), classifier);
        String measure = System.getProperty("source.census.measure");
        if (measure != null && !measure.isBlank())
        {
            Path dir = Files.createDirectories(Path.of(measure));
            Files.writeString(dir.resolve("source-reference-exceptions.tsv"),
                    SourceReferenceCensus.registerText(SourceReferenceCensus.rows(population)),
                    StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("census-counts.txt"),
                    SourceReferenceCensus.counts(population) + "\n"
                            + SourceReferenceCensus.kinds(population) + "\n",
                    StandardCharsets.UTF_8);
        }
        register = SourceReferenceCensus.readRegister(SourceReferenceCensus.REGISTER);
    }


    private static List<String> problems(List<Entry> aPopulation, Map<Row, Integer> aRegister,
            SourceDocumentVocabulary aVocabulary)
    {
        return SourceReferenceCensus.problems(aPopulation, aRegister, aVocabulary, FLOORS, ROSTER,
                FAMILIES);
    }


    @Test
    void everyShippedReferenceIsTypedOrRegistered()
    {
        assertNull(System.getProperty("source.census.measure"),
                "measure mode wrote the register and counts; copy them and run again");
        List<String> problems = problems(population, register, vocabulary);
        assertEquals(List.of(), problems.size() > 40 ? problems.subList(0, 40) : problems,
                problems.size() + " problem(s)");
    }

    // ------------------------------------------------------------------
    // planted controls (each must red the census)
    // ------------------------------------------------------------------


    private static List<Ref> cite(String aDocument, String aSection) throws IOException
    {
        // concatenated, not String.formatted: the YAML's line ends are \n, never %n
        String docs = "Core: \"X-1\"\nCitations:\n  CDISC|SDTMIG|3.4||X-1|1:\n  - Document: \""
                + aDocument + "\"\n    Section: \"" + aSection + "\"\n";
        String check = "Core:\n  Id: \"X-1\"\n";
        return classifier.classifyRule(check, YAML.readTree(check), docs, YAML.readTree(docs));
    }


    private static List<Entry> plus(List<Ref> aRefs)
    {
        List<Entry> out = new ArrayList<>(population);
        aRefs.forEach(r -> out.add(new Entry("X-1", "CDISC", r)));
        return out;
    }


    @Test
    void anUngrammaticalSectionUnderAPdfIsUnresolvedAndReds() throws IOException
    {
        List<Ref> refs = cite("SDTMIG v3.4", "2..3");
        assertEquals(Kind.UNRESOLVED, refs.get(0).kind());
        assertFalse(problems(plus(refs), register, vocabulary).isEmpty());
    }


    @Test
    void aNumericSectionUnderTheWorkbookWithoutANumericColumnReds() throws IOException
    {
        List<Ref> refs = cite("PMDA Validation Rules v6.0", "193");
        assertEquals(Kind.UNRESOLVED, refs.get(0).kind(), String.valueOf(refs));
        assertFalse(problems(plus(refs), register, vocabulary).isEmpty());
    }


    @Test
    void anUnknownDocumentReds() throws IOException
    {
        List<Ref> refs = cite("No Such Guide v9.9", "1.2");
        assertEquals(SourceReferenceClassifier.UNKNOWN_ALIAS, refs.get(0).reason());
        assertFalse(problems(plus(refs), register, vocabulary).isEmpty());
    }


    @Test
    void anUnpairedJoinMissingFromTheRegisterReds()
    {
        Map<Row, Integer> fewer = new TreeMap<>(register);
        Row unpaired = fewer.keySet().stream()
                .filter(r -> SourceReferenceClassifier.UNPAIRED.equals(r.reason())).findFirst()
                .orElseThrow(() -> new AssertionError("the corpus carries unpaired joins"));
        fewer.remove(unpaired);
        assertFalse(problems(population, fewer, vocabulary).isEmpty());
    }


    @Test
    void aRegisterRowForAReferenceThatClassifiesReds()
    {
        // Q11 review L1-3: a REAL reference of the corpus that classifies (a SECTION, no reason),
        // registered as if it did not - the census must name exactly that row
        Entry real = population.stream()
                .filter(e -> e.ref().kind() == Kind.SECTION && e.ref().reason() == null).findFirst()
                .orElseThrow(() -> new AssertionError("the corpus carries sections"));
        Row row = new Row(real.ruleId(), real.ref().origin().name(), real.ref().authoredDocument(),
                real.ref().authoredLocator(), SourceReferenceClassifier.NOT_IN_GRAMMAR);
        assertFalse(register.containsKey(row), "the planted row is not registered already");
        Map<Row, Integer> more = new TreeMap<>(register);
        more.put(row, 1);
        assertEquals(
                List.of("register row for a reference the census does not list: " + row.line()),
                problems(population, more, vocabulary));
    }


    @Test
    void theDocsTreeEmptiedRedsTheFloor()
    {
        List<Entry> noCitations = population.stream()
                .filter(e -> e.ref().origin() != Origin.CITATION).toList();
        assertTrue(problems(noCitations, SourceReferenceCensus.rows(noCitations), vocabulary)
                .stream().anyMatch(p -> p.contains("below its floor")));
    }


    @Test
    void aFamilyDroppedFromTheWalkRedsTheReach()
    {
        List<Entry> noPmda = population.stream().filter(e -> !"PMDA".equals(e.family())).toList();
        assertTrue(problems(noPmda, SourceReferenceCensus.rows(noPmda), vocabulary).stream()
                .anyMatch(p -> p.startsWith("the walk reached")));
    }


    @Test
    void anAliasMappedToTwoKeysReds()
    {
        List<Document> docs = new ArrayList<>(vocabulary.documents());
        Document first = docs.get(0);
        Document second = docs.get(1);
        docs.set(1, new Document(second.key(), second.publisher(), second.title(), second.version(),
                second.kind(), second.landingPage(),
                java.util.stream.Stream.concat(second.aliases().stream(),
                        java.util.stream.Stream.of(first.aliases().get(0))).toList(),
                second.editions(), second.appendixPattern(), second.domains(),
                second.namedSections(), second.sheets()));
        SourceDocumentVocabulary twice = new SourceDocumentVocabulary(vocabulary.formatVersion(),
                vocabulary.sectionPrefixes(), vocabulary.defineRuleSets(), docs);
        assertTrue(problems(population, register, twice).stream()
                .anyMatch(p -> p.startsWith("alias \"" + first.aliases().get(0) + "\"")));
    }


    @Test
    void aSuffixLetterIdIsNeverMatchedByItsPrefix() throws IOException
    {
        List<Ref> whole = cite("PMDA Validation Rules v6.0", "AD0005B");
        assertEquals(Kind.WORKBOOK_ROW, whole.get(0).kind());
        assertEquals("AD0005B", whole.get(0).locator(), "AD0005B stays AD0005B");

        // planted: a grammar without the suffix letter - the anchored match refuses, never a prefix
        Document pmda = vocabulary.byKey("PMDA-VALIDATION-RULES/6.0").orElseThrow();
        List<Document> docs = new ArrayList<>(vocabulary.documents());
        docs.set(docs.indexOf(pmda), new Document(pmda.key(), pmda.publisher(), pmda.title(),
                pmda.version(), pmda.kind(), pmda.landingPage(), pmda.aliases(), pmda.editions(),
                pmda.appendixPattern(), pmda.domains(), pmda.namedSections(),
                List.of(new Sheet("ADaM Rules",
                        List.of(new IdColumn("RULE ID", "rule", "[A-Z]{2}\\d{4}", false, null))))));
        SourceReferenceClassifier truncated = new SourceReferenceClassifier(
                new SourceDocumentVocabulary(vocabulary.formatVersion(),
                        vocabulary.sectionPrefixes(), vocabulary.defineRuleSets(), docs));
        String docsText = """
                Core: "X-1"
                Citations:
                  PMDA|ADaMIG|1.3||X-1|1:
                  - Document: "PMDA Validation Rules v6.0"
                    Section: "AD0005B"
                """;
        String check = "Core:\n  Id: \"X-1\"\n";
        List<Ref> refs = truncated.classifyRule(check, YAML.readTree(check), docsText,
                YAML.readTree(docsText));
        assertEquals(Kind.UNRESOLVED, refs.get(0).kind(), String.valueOf(refs));
    }

    // ------------------------------------------------------------------
    // positive arms
    // ------------------------------------------------------------------


    @Test
    void theValidatorsPublisherIdsAreRowsOfItsPublisherIdColumn() throws IOException
    {
        for (String id : List.of("FDAB011", "193", "266.1", "CG0425"))
        {
            Ref ref = cite("FDA Validator Rules v1.6", id).get(0);
            assertEquals(Kind.WORKBOOK_ROW, ref.kind(), id);
            assertEquals("Publisher ID", ref.idColumn(), id);
            assertEquals(id, ref.locator(), id);
        }
        List<Ref> list = cite("FDA Validator Rules v1.6", "CG0425, 266.1");
        assertEquals(List.of("CG0425", "266.1"), list.stream().map(Ref::locator).toList(),
                "an id list: one row reference per id");
        assertEquals("CG0253.1", cite("FDA Validator Rules v1.6", "CG0253.1").get(0).locator(),
                "CG0253.1 keeps its .1");
        Ref own = cite("FDA Validator Rules v1.6", "SD1027").get(0);
        assertEquals("FDA Validator Rule ID", own.idColumn(), "the Validator's own rule id");
    }


    // "4.1.4.1" is a TCG section number, not an IP address
    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    @Test
    void aTcgSectionRoutesToTheTechnicalConformanceGuide() throws IOException
    {
        Ref ref = cite("FDA Validator Rules v1.6", "TCG 4.1.4.1").get(0);
        assertEquals(Kind.SECTION, ref.kind());
        assertEquals("FDA-SDTCG/6.2", ref.documentKey());
        assertEquals("4.1.4.1", ref.locator());
        assertEquals("TCG 4.1.4.1", ref.authoredLocator(), "the authored text is kept");
    }


    @Test
    void joinedCitationsPairPositionallyOrNotAtAll() throws IOException
    {
        List<Ref> paired = cite("Model v2.1; ADaMIG v1.0", "6; 2.3.1");
        assertEquals(List.of("ADAM/2.1", "ADAMIG/1.0"),
                paired.stream().map(Ref::documentKey).toList());
        List<Ref> unpaired = cite("IG v3.4|Model v2.0", "2.5|Concepts|Classes");
        assertTrue(
                unpaired.stream()
                        .allMatch(r -> r.kind() == Kind.DOCUMENT
                                && SourceReferenceClassifier.UNPAIRED.equals(r.reason())),
                String.valueOf(unpaired));
    }


    @Test
    void everyReferenceLineHoldsItsAuthoredLocator() throws IOException
    {
        // sampled per kind: the first reference of each kind of each family whose line is known
        Map<String, Integer> checked = new TreeMap<>();
        for (Entry e : population)
        {
            Ref r = e.ref();
            String key = e.family() + "/" + r.kind();
            if (checked.containsKey(key) || r.kind() == Kind.UNRESOLVED
                    || r.authoredLocator().isEmpty() || "—".equals(r.authoredLocator())
                    || e.family().equals("DEFINE"))
            {
                continue;
            }
            Path file = Path.of("rules-src", r.part().equals("docs") ? "docs" : "checks",
                    e.family(), e.ruleId() + ".yaml");
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            // the line and the next, as YAML may fold a long scalar there (a "\\" continuation)
            String line = (lines.get(r.line() - 1) + " "
                    + (r.line() < lines.size() ? lines.get(r.line()) : "")).replace("\\", " ")
                            .replaceAll("\\s+", " ");
            // Q11 review L1-3: a page reference's whole authored text, not its first four
            // characters ("p. 1" sat on most Rationale lines)
            String probe = r.kind() == Kind.PAGE ? r.authoredLocator()
                    : r.authoredLocator().split(",", -1)[0].strip();
            assertTrue(line.contains(probe),
                    e.ruleId() + " " + r + " -> line " + r.line() + ": " + line);
            checked.put(key, r.line());
        }
        assertTrue(checked.size() >= 10, "sampled " + checked);
    }

    // ------------------------------------------------------------------
    // page locators (Pages, RFI-C9)
    // ------------------------------------------------------------------

    private static final String LEG = "CDISC|SENDIG|3.1.1||X-1|1";

    /** The references of a rule citing {@code aCited} under {@link #LEG}, with {@code aPages}. */
    private static List<Ref> withPages(String aCited, String aPages) throws IOException
    {
        String docs = "Core: \"X-1\"\nCitations:\n  " + LEG + ":\n  - Document: \"" + aCited
                + "\"\n    Section: \"1\"\nPages:\n" + aPages;
        String check = "Core:\n  Id: \"X-1\"\n";
        return classifier.classifyRule(check, YAML.readTree(check), docs, YAML.readTree(docs))
                .stream().filter(r -> r.kind() == Kind.PAGE || r.kind() == Kind.UNRESOLVED)
                .toList();
    }


    @Test
    void aPagesLocatorIsAPageReferenceOfOriginCitation() throws IOException
    {
        List<Ref> pages = withPages("SENDIG v3.1.1", "  " + LEG
                + ":\n  - Document: \"SENDIG v3.1.1\"\n"
                + "    Locators:\n    - \"p. 7:42–8:3\"\n    - \"p. 101–102\"\n    - \"p. 5\"\n"
                + "    - \"p. 9:3\"\n    - \"p. 9:3–7\"\n");
        assertEquals(List.of("p. 7:42–8:3", "p. 101–102", "p. 5", "p. 9:3", "p. 9:3–7"),
                pages.stream().map(Ref::locator).toList(), String.valueOf(pages));
        Document sendig = vocabulary.byKey("SENDIG/3.1.1").orElseThrow();
        for (Ref r : pages)
        {
            assertEquals(Kind.PAGE, r.kind(), String.valueOf(r));
            assertEquals(Origin.CITATION, r.origin(),
                    "a lifted page is reference data, a citation's");
            assertEquals("SENDIG/3.1.1", r.documentKey());
            assertEquals(LEG, r.standardLeg(), "on the reference key it was lifted to");
            assertEquals("docs", r.part());
            assertEquals(sendig.editions().isEmpty() ? null : sendig.editions().get(0).sha256(),
                    r.editionSha256(), "the edition the data browser resolves a page by");
            assertNull(SourceReferenceCensus.typed(r, vocabulary), "the census grammar holds it");
            assertNull(SourceReferenceCensus.pageMismatch(r, vocabulary));
        }
        assertEquals(List.of(10, 11, 12, 13, 14), pages.stream().map(Ref::line).toList(),
                "each locator on its own line of the sidecar");
    }


    @Test
    void aPagesEntryOnADocumentNotCitedUnderItsKeyIsUnresolvedAndReds() throws IOException
    {
        List<Ref> pages = withPages("SENDIG v3.1.1", "  " + LEG
                + ":\n  - Document: \"SENDIG v3.1\"\n" + "    Locators:\n    - \"p. 5\"\n");
        assertEquals(1, pages.size(), String.valueOf(pages));
        assertEquals(Kind.UNRESOLVED, pages.get(0).kind());
        assertEquals(SourceReferenceClassifier.PAGE_NOT_CITED, pages.get(0).reason());
        assertFalse(problems(plus(pages), register, vocabulary).isEmpty(),
                "an unregistered unresolved page reds");
        assertEquals(SourceReferenceClassifier.UNKNOWN_ALIAS,
                withPages("SENDIG v3.1.1",
                        "  " + LEG
                                + ":\n  - Document: \"no such\"\n    Locators:\n    - \"p. 5\"\n")
                                        .get(0).reason());
    }


    @Test
    void aPagesLocatorOutsideTheGrammarIsUnresolved() throws IOException
    {
        for (String locator : List.of("pp. 5", "p.5", "page 5", "p. 5, 6", "p. 5-6", "p. 5:"))
        {
            List<Ref> pages = withPages("SENDIG v3.1.1",
                    "  " + LEG + ":\n  - Document: \"SENDIG v3.1.1\"\n" + "    Locators:\n    - \""
                            + locator + "\"\n");
            assertEquals(1, pages.size(), locator + " " + pages);
            assertEquals(SourceReferenceClassifier.NOT_IN_GRAMMAR, pages.get(0).reason(), locator);
        }
    }


    @Test
    void theRationaleIsNoReferenceSource() throws IOException
    {
        String docs = "Core: \"X-1\"\nCitations:\n  " + LEG + ":\n  - Document: \"SENDIG v3.1.1\"\n"
                + "    Section: \"1\"\n";
        String check = "Core:\n  Id: \"X-1\"\nSource:\n  Rationale: \"as SENDIG 3.1 p. 99 says\"\n";
        List<Ref> refs = classifier.classifyRule(check, YAML.readTree(check), docs,
                YAML.readTree(docs));
        assertEquals(List.of(Origin.CITATION), refs.stream().map(Ref::origin).distinct().toList(),
                String.valueOf(refs));
        assertTrue(refs.stream().noneMatch(r -> r.kind() == Kind.PAGE), String.valueOf(refs));
        assertTrue(population.stream().noneMatch(e -> e.ref().origin() == Origin.RATIONALE),
                "no shipped reference is read from a Rationale");
    }


    @Test
    void aPageNotReadFromPagesReds()
    {
        Ref old = new Ref(Kind.PAGE, Origin.RATIONALE, "SENDIG/3.1.1", "SENDIG v3.1.1", "p. 5",
                "p. 5", null, null, "check", 1, null, null);
        assertTrue(problems(plus(List.of(old)), register, vocabulary).stream()
                .anyMatch(p -> p.contains("a page reference not read from Pages")));
        Ref wrong = new Ref(Kind.PAGE, Origin.CITATION, "SENDIG/3.1", "SENDIG v3.1.1", "p. 5",
                "p. 5", null, LEG, "docs", 1, null, null);
        assertTrue(problems(plus(List.of(wrong)), register, vocabulary).stream()
                .anyMatch(p -> p.contains("is not the one SENDIG v3.1.1 names")));
    }


    @Test
    void theDefineReferenceIsTheRuleSetsWorkbookRow() throws IOException
    {
        String text = Files.readString(
                Path.of("rules-define-src", "checks", "PMDA", "PMDA-DD0012.yaml"),
                StandardCharsets.UTF_8);
        JsonNode tree = YAML.readTree(text);
        Ref ref = classifier.classifyDefineRule(text, tree);
        assertEquals(Kind.WORKBOOK_ROW, ref.kind());
        assertEquals("PMDA-VALIDATION-RULES/6.0", ref.documentKey());
        assertEquals("DD0012", ref.locator());
    }
}
