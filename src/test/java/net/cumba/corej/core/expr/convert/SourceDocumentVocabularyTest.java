package net.cumba.corej.core.expr.convert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.expr.convert.SourceDocumentVocabulary.Document;
import net.cumba.corej.core.expr.convert.SourceDocumentVocabulary.IdColumn;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The source-document vocabulary {@code rules-src/source-documents.yaml}
 * ({@code PLAN-feature-rule-view-source-docs.md} RSD-C4, section 5.1 row 13): the aliases the
 * shipped corpus uses equal the aliases declared, each maps to exactly one key; only the
 * allow-listed fields (an unknown key fails the load); the id grammars compile, match whole and
 * never the empty string; the landing pages are https; the kinds are the four known ones.
 */
class SourceDocumentVocabularyTest
{

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    @Test
    void theAliasesUsedAreTheAliasesDeclaredAndEachNamesOneKey() throws IOException
    {
        SourceDocumentVocabulary v = SourceDocumentVocabulary.load();
        Set<String> declared = new TreeSet<>();
        v.aliasOwners().forEach((alias, keys) ->
        {
            assertEquals(1, keys.size(), () -> alias + " -> " + keys);
            declared.add(alias);
        });
        SourceReferenceClassifier classifier = new SourceReferenceClassifier(v);
        List<SourceReferenceCensus.Entry> population = SourceReferenceCensus.population(
                CorpusPaths.releaseRules(), CorpusPaths.defineRules(), Path.of("rules-src"),
                Path.of("rules-define-src", "checks"), classifier);
        Set<String> used = new TreeSet<>();
        for (SourceReferenceCensus.Entry e : population)
        {
            if (e.ref().origin() != SourceReferenceClassifier.Origin.DEFINE
                    && e.ref().origin() != SourceReferenceClassifier.Origin.RATIONALE
                    && e.ref().documentKey() != null)
            {
                used.add(e.ref().authoredDocument());
            }
        }
        Set<String> unused = new TreeSet<>(declared);
        unused.removeAll(used);
        assertEquals(Set.of(), unused, "declared aliases no shipped reference uses");
    }


    @Test
    void theFileHoldsOnlyTheAllowListedFields() throws IOException
    {
        Set<String> top = Set.of("formatVersion", "sectionPrefixes", "defineRuleSets", "documents");
        Set<String> doc = Set.of("key", "publisher", "title", "version", "kind", "landingPage",
                "aliases", "editions", "appendixPattern", "domains", "namedSections", "sheets");
        JsonNode root = YAML.readTree(SourceDocumentVocabulary.FILE.toFile());
        root.fieldNames().forEachRemaining(k -> assertTrue(top.contains(k), k));
        for (JsonNode d : root.path("documents"))
        {
            d.fieldNames()
                    .forEachRemaining(k -> assertTrue(doc.contains(k), d.path("key") + ": " + k));
        }
    }


    @Test
    void anUnknownKeyFailsTheLoad(@TempDir Path aTemp) throws IOException
    {
        Path planted = aTemp.resolve("source-documents.yaml");
        Files.writeString(planted,
                Files.readString(SourceDocumentVocabulary.FILE, StandardCharsets.UTF_8)
                        .replace("  kind: pdf\n", "  kind: pdf\n  text: some document text\n"),
                StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> SourceDocumentVocabulary.load(planted));
    }


    @Test
    void everyDocumentIsWellFormed() throws IOException
    {
        SourceDocumentVocabulary v = SourceDocumentVocabulary.load();
        assertEquals(SourceDocumentVocabulary.FORMAT_VERSION, v.formatVersion());
        Set<String> keys = new TreeSet<>();
        List<String> problems = new ArrayList<>();
        for (Document d : v.documents())
        {
            if (!keys.add(d.key()))
            {
                problems.add("duplicate key " + d.key());
            }
            if (!SourceDocumentVocabulary.KINDS.contains(d.kind()))
            {
                problems.add(d.key() + ": kind " + d.kind());
            }
            if (!"none".equals(d.kind())
                    && (d.landingPage() == null || !d.landingPage().startsWith("https://")))
            {
                problems.add(d.key() + ": landing page " + d.landingPage());
            }
            if ("xlsx".equals(d.kind()) == d.sheets().isEmpty())
            {
                problems.add(d.key() + ": sheets on a " + d.kind());
            }
            d.editions().forEach(e ->
            {
                if (!e.sha256().matches("[0-9a-f]{64}"))
                {
                    problems.add(d.key() + ": edition " + e.sha256());
                }
            });
            if (d.appendixPattern() != null)
            {
                Pattern.compile(d.appendixPattern());
            }
            for (IdColumn c : d.idColumns())
            {
                Pattern p = Pattern.compile(c.idPattern());
                if (p.matcher("").matches())
                {
                    problems.add(d.key() + ": " + c.header() + " matches the empty id");
                }
                if (!Set.of("rule", "publisher").contains(c.role()))
                {
                    problems.add(d.key() + ": role " + c.role());
                }
            }
        }
        v.sectionPrefixes().values().forEach(k -> assertTrue(keys.contains(k), "prefix -> " + k));
        v.defineRuleSets().values().forEach(k -> assertTrue(keys.contains(k), "rule set -> " + k));
        assertEquals(List.of(), problems);
    }


    @Test
    void anIdIsMatchedWholeNeverByPrefixOrInfix() throws IOException
    {
        IdColumn cg = SourceDocumentVocabulary.load().byKey("SDTM-CR/2.0").orElseThrow().idColumns()
                .get(0);
        assertTrue(cg.matches("CG0464"));
        assertFalse(cg.matches("CG04641"), "a longer id");
        assertFalse(cg.matches("XCG0464"), "an infix");
        assertFalse(cg.matches("CG0464 "), "a trailing blank");
    }
}
