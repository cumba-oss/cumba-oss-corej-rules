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
 * reference of every shipped rule — citation section parts, authority references, Rationale page
 * references, Define-XML rules — has a kind its document can hold and a locator its closed grammar
 * matches, or is listed in the exception register {@code source-reference-exceptions.tsv}, exactly.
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
     * The measured populations, zero slack (Q11 P2, 2026-12-03; COREJ/RATIONALE re-measured at Q11
     * fold A2, page lists, and at fold A3, line lists).
     */
    private static final Map<String, Integer> FLOORS = Map.ofEntries(
            Map.entry("CDISC/AUTHORITY", 5216), Map.entry("CDISC/CITATION", 5815),
            Map.entry("CDISC/RATIONALE", 5), Map.entry("COREJ/AUTHORITY", 13028),
            Map.entry("COREJ/CITATION", 13040), Map.entry("COREJ/RATIONALE", 1248),
            Map.entry("FDA/AUTHORITY", 9175), Map.entry("FDA/CITATION", 6689),
            Map.entry("FDA/RATIONALE", 20), Map.entry("PMDA/AUTHORITY", 5754),
            Map.entry("PMDA/CITATION", 3106), Map.entry("PMDA/RATIONALE", 27),
            Map.entry("DEFINE/DEFINE", 411));

    /** The kinds each family must exhibit (section 5.1; COREJ's authority is its own rules). */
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
    // Rationale pages (Q11 review H1-1, M1-1)
    // ------------------------------------------------------------------


    /** The Rationale page references of a rule citing {@code aCited} (section 1). */
    private static List<Ref> pagesOf(String aCited, String aRationale) throws IOException
    {
        String docs = "Core: \"X-1\"\nCitations:\n  CDISC|SENDIG|3.1.1||X-1|1:\n  - Document: \""
                + aCited + "\"\n    Section: \"1\"\n";
        String check = "Core:\n  Id: \"X-1\"\nSource:\n  Rationale: \"" + aRationale + "\"\n";
        return classifier.classifyRule(check, YAML.readTree(check), docs, YAML.readTree(docs))
                .stream().filter(r -> r.origin() == Origin.RATIONALE).toList();
    }


    @Test
    void aBareVersionBeforeAPageNamesThatEditionOfTheCitedSeries() throws IOException
    {
        // COREJ-SEND-2196's own Rationale: each page is its version's, never the latest edition
        String check = Files.readString(
                Path.of("rules-src", "checks", "COREJ", "COREJ-SEND-2196.yaml"),
                StandardCharsets.UTF_8);
        String docs = Files.readString(
                Path.of("rules-src", "docs", "COREJ", "COREJ-SEND-2196.yaml"),
                StandardCharsets.UTF_8);
        List<Ref> pages = classifier
                .classifyRule(check, YAML.readTree(check), docs, YAML.readTree(docs)).stream()
                .filter(r -> r.origin() == Origin.RATIONALE).toList();
        assertEquals(List.of("SENDIG/3.1.1", "SENDIG/3.1", "SENDIG/3.0"),
                pages.stream().map(Ref::documentKey).toList(), String.valueOf(pages));
        assertEquals(List.of("p. 101", "p. 99", "p. 101–102"),
                pages.stream().map(Ref::locator).toList(), "pp. 101–102 keeps its end page");

        assertEquals(List.of("SENDIG/3.1", "SENDIG/3.0"),
                pagesOf("SENDIG v3.1.1", "the same at 3.1 (p. 9) and 3.0, p. 8").stream()
                        .map(Ref::documentKey).toList(),
                "a version, then a parenthesis or a comma");
    }


    @Test
    void aNameBeforePpIsSeenAndASectionNumberIsNoVersion() throws IOException
    {
        assertEquals("SENDIG/3.1",
                pagesOf("SENDIG v3.1.1", "as SENDIG 3.1 pp. 99–100 says").get(0).documentKey(),
                "pp. names its document as p. does");
        Ref section = pagesOf("SENDIG v3.1.1", "section 3.1 (p. 12:3-4)").get(0);
        assertEquals("SENDIG/3.1.1", section.documentKey(), "3.1 is a section here");
    }


    @Test
    void aNumberListAfterASectionWordIsNoVersion() throws IOException
    {
        // Q11 fold A2 L-a: COREJ-SDTM-4218's own sentence; 2.5.8 is a figure, not an edition
        String sentence = "Figures 2.5.2 and 2.5.8 (p. 9, p. 11) print DO";
        List<Ref> pages = pagesOf("SENDIG v3.1.1", sentence);
        assertEquals(List.of("SENDIG/3.1.1", "SENDIG/3.1.1"),
                pages.stream().map(Ref::documentKey).toList(), String.valueOf(pages));
        assertEquals("SENDIG/3.1.1",
                pagesOf("SENDIG v3.1.1", "Tables 3.1, 3.2 & 3.3 p. 5").get(0).documentKey(),
                "a comma and an ampersand list too");
        assertEquals(List.of("", ""), SourceReferenceCensus.versionsBefore(sentence),
                "the census reads it alike");
        String check = Files.readString(
                Path.of("rules-src", "checks", "COREJ", "COREJ-SDTM-4218.yaml"),
                StandardCharsets.UTF_8);
        String docs = Files.readString(
                Path.of("rules-src", "docs", "COREJ", "COREJ-SDTM-4218.yaml"),
                StandardCharsets.UTF_8);
        List<Ref> rule = classifier
                .classifyRule(check, YAML.readTree(check), docs, YAML.readTree(docs)).stream()
                .filter(r -> "p. 9".equals(r.locator()) || "p. 9".equals(r.authoredLocator()))
                .toList();
        assertEquals(1, rule.size(), String.valueOf(rule));
        assertEquals("SDTMIG-MD/1.1", rule.get(0).documentKey(), String.valueOf(rule));
    }


    /** The Rationale page references of a rule citing each of {@code aCited} (section 1). */
    private static List<Ref> pagesCiting(List<String> aCited, String aRationale) throws IOException
    {
        StringBuilder docs = new StringBuilder("Core: \"X-1\"\nCitations:\n");
        for (String cited : aCited)
        {
            docs.append("  CDISC|SDTMIG|").append(cited.substring(cited.lastIndexOf('v') + 1))
                    .append("||X-1|1:\n  - Document: \"").append(cited)
                    .append("\"\n    Section: \"1\"\n");
        }
        String check = "Core:\n  Id: \"X-1\"\nSource:\n  Rationale: \"" + aRationale + "\"\n";
        return classifier
                .classifyRule(check, YAML.readTree(check), docs.toString(),
                        YAML.readTree(docs.toString()))
                .stream().filter(r -> r.origin() == Origin.RATIONALE).toList();
    }


    @Test
    void aSingleSectionNumberAndACommaLeaveTheNextNumberAVersion() throws IOException
    {
        // Q11 fold A3 F1: "(§4.5.7, 3.3 p. 120)" in a rule citing SDTMIG 3.3 and 3.4 is page 120
        // of 3.3; a list after a section word belongs to it only when it ends in and / &, or
        // after a plural word. The expectations are written out by hand, not read through
        // another copy of the grammar.
        List<String> both = List.of("SDTMIG v3.3", "SDTMIG v3.4");
        String[][] cases =
        {
                {
                        "(§4.5.7, 3.3 p. 120)", "SDTMIG/3.3"
                },
                {
                        "DS Example 10, 3.3 p. 5", "SDTMIG/3.3"
                },
                {
                        "per assumption 4, 3.3 p. 7", "SDTMIG/3.3"
                },
                {
                        "§4.5.7, 3.4 p. 120", "SDTMIG/3.4"
                },
                {
                        "Figures 2.5.2 and 3.3 p. 9", "SDTMIG/3.4"
                },
                {
                        "Tables 3.1, 3.2 & 3.3 p. 5", "SDTMIG/3.4"
                },
                {
                        "Tables 3.1, 3.3 p. 5", "SDTMIG/3.4"
                },
                {
                        "section 3.3 p. 5", "SDTMIG/3.4"
                }
        };
        for (String[] c : cases)
        {
            List<Ref> pages = pagesCiting(both, c[0]);
            assertEquals(1, pages.size(), c[0] + ": " + pages);
            assertEquals(c[1], pages.get(0).documentKey(), c[0] + ": " + pages);
        }
        assertEquals(List.of("3.3"), SourceReferenceCensus.versionsBefore("(§4.5.7, 3.3 p. 120)"),
                "the census reads it alike");
        assertEquals(List.of(""), SourceReferenceCensus.versionsBefore("Tables 3.1, 3.3 p. 5"),
                "a plural word governs a comma list");
    }


    @Test
    void aSectionWordInsideAnotherWordLeavesTheNumberAVersion() throws IOException
    {
        // PACK Q final review R2-L1: "row", "table" and "step" end narrow, acceptable and midstep;
        // only a whole section word makes the next number a section. Written out by hand.
        List<String> both = List.of("SDTMIG v3.3", "SDTMIG v3.4");
        String[][] cases =
        {
                {
                        "the value is acceptable 3.3 p. 120", "SDTMIG/3.3"
                },
                {
                        "a narrow 3.3 p. 5", "SDTMIG/3.3"
                },
                {
                        "as a midstep 3.3 p. 7", "SDTMIG/3.3"
                },
                {
                        "the timetables 3.3 p. 9", "SDTMIG/3.3"
                },
                {
                        "per table 3.3 p. 5", "SDTMIG/3.4"
                },
                {
                        "(row 3.3 p. 5)", "SDTMIG/3.4"
                }
        };
        for (String[] c : cases)
        {
            List<Ref> pages = pagesCiting(both, c[0]);
            assertEquals(1, pages.size(), c[0] + ": " + pages);
            assertEquals(c[1], pages.get(0).documentKey(), c[0] + ": " + pages);
        }
        assertEquals(List.of("3.3"),
                SourceReferenceCensus.versionsBefore("the value is acceptable 3.3 p. 120"),
                "the census reads it alike");
        assertEquals(List.of("3.3"), SourceReferenceCensus.versionsBefore("a narrow 3.3 p. 5"),
                "the census reads it alike");
        assertEquals(List.of(""), SourceReferenceCensus.versionsBefore("(row 3.3 p. 5)"),
                "a whole section word still governs the number");
    }


    @Test
    void aLineListKeepsEveryLine() throws IOException
    {
        // Q11 fold A3 F3: COREJ-SDTM-0414's "p. 84:6, 84:9" and COREJ-SEND-1064's "p. 66:19 and
        // 66:25": one reference per page:line item, the document of the list's first item, the
        // authored list kept on each
        String list = "(3.3 p. 84:6, 84:9, 87:2–4 and 88:1–89:3; 3.4 p. 66:19 and 66:25)";
        List<Ref> pages = pagesCiting(List.of("SDTMIG v3.3", "SDTMIG v3.4"), list);
        assertEquals(
                List.of("p. 84:6", "p. 84:9", "p. 87:2–4", "p. 88:1–89:3", "p. 66:19", "p. 66:25"),
                pages.stream().map(Ref::locator).toList(), String.valueOf(pages));
        assertEquals(
                List.of("SDTMIG/3.3", "SDTMIG/3.3", "SDTMIG/3.3", "SDTMIG/3.3", "SDTMIG/3.4",
                        "SDTMIG/3.4"),
                pages.stream().map(Ref::documentKey).toList(), String.valueOf(pages));
        assertEquals("p. 84:6, 84:9, 87:2–4 and 88:1–89:3", pages.get(2).authoredLocator());
        assertEquals("p. 66:19 and 66:25", pages.get(5).authoredLocator());
        assertEquals(List.of("3.3", "3.3", "3.3", "3.3", "3.4", "3.4"),
                SourceReferenceCensus.versionsBefore(list), "the census pairs per line");
        for (Ref r : pages)
        {
            assertNull(SourceReferenceCensus.typed(r, vocabulary), String.valueOf(r));
        }
        assertEquals(List.of("p. 12:3", "p. 4"),
                pagesCiting(List.of("SDTMIG v3.4"), "p. 12:3, 4 rows; p. 4").stream()
                        .map(Ref::locator).toList(),
                "a number without a colon after a line is no line item");
    }


    @Test
    void aPageRangeOrListWithoutLinesKeepsEveryPage() throws IOException
    {
        // Q11 fold A2 L-d: an end page with no line part, and a page-only list (one reference
        // per page, as a workbook part's id list is)
        Ref range = pagesOf("SENDIG v3.1.1", "as 3.1 pp. 99–100 says").get(0);
        assertEquals("SENDIG/3.1", range.documentKey(), String.valueOf(range));
        assertEquals("p. 99–100", range.locator());
        assertEquals("pp. 99–100", range.authoredLocator());
        assertNull(SourceReferenceCensus.typed(range, vocabulary), "the census grammar holds it");
        assertEquals("p. 236–237",
                pagesOf("SENDIG v3.1.1", "table (§8.2.8 pp. 236–237: 22 fields").get(0).locator(),
                "a colon and a space after the end page is no line");
        String list = "(3.1 pp. 107, 108, 111–112; 3.0 p. 9, 3.1.1 p. 4) and (p. 63, 64).";
        List<Ref> pages = pagesOf("SENDIG v3.1.1", list);
        assertEquals(List.of("p. 107", "p. 108", "p. 111–112", "p. 9", "p. 4", "p. 63", "p. 64"),
                pages.stream().map(Ref::locator).toList(), String.valueOf(pages));
        assertEquals(
                List.of("SENDIG/3.1", "SENDIG/3.1", "SENDIG/3.1", "SENDIG/3.0", "SENDIG/3.1.1",
                        "SENDIG/3.1.1", "SENDIG/3.1.1"),
                pages.stream().map(Ref::documentKey).toList(), String.valueOf(pages));
        assertEquals("pp. 107, 108, 111–112", pages.get(1).authoredLocator(),
                "every page of a list keeps the list as authored");
        assertEquals(List.of("3.1", "3.1", "3.1", "3.0", "3.1.1", "", ""),
                SourceReferenceCensus.versionsBefore(list), "the census pairs per page");
        for (Ref r : pages)
        {
            assertNull(SourceReferenceCensus.typed(r, vocabulary), String.valueOf(r));
        }
    }


    @Test
    void aVersionNoCitedSeriesPublishesIsUnresolvedAndRegistered() throws IOException
    {
        Ref unknown = pagesOf("SENDIG v3.1.1", "as in 9.9 p. 45").get(0);
        assertEquals(Kind.UNRESOLVED, unknown.kind(), String.valueOf(unknown));
        assertEquals(SourceReferenceClassifier.PAGE_VERSION_UNKNOWN, unknown.reason());
        assertFalse(problems(plus(List.of(unknown)), register, vocabulary).isEmpty(),
                "an unregistered unresolved page reds");
    }


    @Test
    void aPageRangeEndingOnALaterPageKeepsBothPages() throws IOException
    {
        Ref range = pagesOf("SENDIG v3.1.1", "the rule CG0349 (3.1.1 p. 7:42-8:3)").get(0);
        assertEquals(Kind.PAGE, range.kind(), String.valueOf(range));
        assertEquals("p. 7:42–8:3", range.locator(), "page 7 line 42 to page 8 line 3");
        assertEquals("p. 7:42-8:3", range.authoredLocator(), "the authored text is kept");
        assertEquals("p. 214:38–216:22",
                pagesOf("SENDIG v3.1.1", "at 3.1.1 (pp. 214:38–216:22)").get(0).locator());
        assertNull(SourceReferenceCensus.typed(range, vocabulary), "the census grammar holds it");
    }


    @Test
    void aPageAfterAVersionThatNamesAnotherEditionReds()
    {
        Entry page = population.stream()
                .filter(e -> e.ref().kind() == Kind.PAGE && e.versionBefore() != null
                        && !e.versionBefore().isEmpty())
                .findFirst().orElseThrow(() -> new AssertionError("the corpus cites by version"));
        Entry other = new Entry(page.ruleId(), page.family(), page.ref(), "0.9");
        List<Entry> planted = new ArrayList<>(population);
        planted.set(planted.indexOf(page), other);
        assertTrue(
                problems(planted, register, vocabulary).stream()
                        .anyMatch(p -> p.contains("page reference after version 0.9 names")),
                "the census reads the version itself");
        List<Entry> mispaired = new ArrayList<>(population);
        mispaired.set(mispaired.indexOf(page), new Entry(page.ruleId(), page.family(), page.ref(),
                SourceReferenceCensus.MISPAIRED));
        assertTrue(problems(mispaired, register, vocabulary).stream()
                .anyMatch(p -> p.contains("do not pair")));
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
