package net.cumba.corej.core.expr.convert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.cumba.corej.authoring.CorpusLicenseText;
import net.cumba.corej.authoring.RuleFamily;
import net.cumba.corej.authoring.RuleTemplates;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The rule editor's general template ({@code RuleTemplates} of the authoring API,
 * PLAN-feature-rule-editor-add-rule-action test 2) against this corpus: (a) it names exactly the
 * fields the two schemas declare, the set derived here from the schema files by rule R, never from
 * a hand list; (b) {@link RuleCanonicalizer} keeps its key order (the template is canonical by
 * construction); (c) its header, made from this corpus's own {@code LICENSE} (the authoring jar
 * carries no licence text: PK-C2), is {@link RuleFileHeader#HEADER} and the first two lines of
 * every rule file; (d) every rule id of each family passes that family's grammar, and a COREJ id
 * takes no suffix. A schema that grows a field reds (a) until the template names it; the one
 * exception is {@link #DOCS_NOT_TEMPLATED}, held exact both ways.
 *
 * <p>
 * Rule R: recurse through declared {@code properties}, through {@code $ref}, through {@code allOf},
 * through an array's {@code items} as a one-element list, and through the union of the object
 * variants of {@code anyOf} / {@code oneOf}; stop at a free-keyed map ({@code additionalProperties}
 * given as a schema, {@code patternProperties}), at a {@code $ref} already being expanded, and at
 * scalars.
 * </p>
 */
class RuleTemplateSchemaTest
{

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    /** The families' checks and docs: the population (d) and (c) walk. */
    private static final Path CHECKS = Path.of("rules-src", "checks");

    private static final Path DOCS = Path.of("rules-src", "docs");

    /** The corpus licence the template's header is made from. */
    private static final Path LICENSE = Path.of("rules-src", CorpusLicenseText.FILE);

    /** Floor of the walk, so a wrong directory cannot pass over nothing. */
    private static final int MIN_CHECK_FILES = 3000;

    /**
     * The docs schema's top-level keys a new rule's template does not carry: {@code Pages} holds
     * page locators attached to citations the rule already has, so an empty sidecar has none to
     * name. Exact both ways: the schema must declare each, and the template must name none.
     */
    private static final Set<String> DOCS_NOT_TEMPLATED = Set.of("Pages");

    /** One id per family, the plan's fixtures. */
    private static final List<String> IDS = List.of("COREJ-SDTM-0001", "CDISC-CG0001", "FDA-SD0001",
            "PMDA-AD0001", "DRAFT-000001");

    /**
     * The schema file: under {@code documentation/} in the authoring repository, under
     * {@code schema/} in the published one (as {@code AuthoredCorpusSchemaTest} resolves it).
     */
    static Path schemaFile(String aFileName)
    {
        Path base = Path.of(System.getProperty("projectBasedir", "."));
        Path internal = base.resolve("documentation").resolve(aFileName);
        return Files.isRegularFile(internal) ? internal : base.resolve("schema").resolve(aFileName);
    }

    // ---- (a) the field set ---------------------------------------------------------------------


    @Test
    void theTemplateNamesExactlyTheSchemasFields() throws IOException
    {
        JsonNode check = JSON.readTree(schemaFile("rule-check.schema.json").toFile());
        JsonNode doc = JSON.readTree(schemaFile("rule-doc.schema.json").toFile());
        Set<String> checkFields = schemaPaths(check);
        assertTrue(checkFields.size() > 100, "rule R walked the check schema: " + checkFields);
        assertTrue(
                checkFields.contains("Check.expression")
                        && checkFields.contains("Check.INFO.Message")
                        && checkFields.contains(
                                "Standards[].Standards[].References[].Rule_Identifier.Id"),
                "the union of Check's variants and the authority tree: " + checkFields);
        Set<String> docFields = schemaPaths(doc);
        assertTrue(docFields.containsAll(DOCS_NOT_TEMPLATED),
                "the docs schema declares " + DOCS_NOT_TEMPLATED + ": " + docFields);
        Set<String> templatedDocFields = new TreeSet<>(docFields);
        templatedDocFields.removeAll(DOCS_NOT_TEMPLATED);
        for (String id : IDS)
        {
            assertEquals(checkFields, templatePaths(RuleTemplates.general(id, license())), id);
            assertEquals(templatedDocFields,
                    templatePaths(RuleTemplates.generalDocs(id, license())), id);
        }
    }


    /** Rule R's paths of a schema: {@code a.b} for a field, {@code a[]} for a list's element. */
    static Set<String> schemaPaths(JsonNode aRoot)
    {
        Set<String> out = new TreeSet<>();
        Map<String, Object> fields = fields(aRoot, aRoot, new ArrayList<>());
        if (fields != null)
        {
            paths(fields, "", out);
        }
        return out;
    }


    /**
     * The object fields of a schema node under rule R, in order: a field maps to {@code null} (a
     * leaf), to its own field map, or to a one-element list holding its element's field map.
     * {@code null} when the node is no object with declared fields.
     */
    private static @Nullable Map<String, Object> fields(JsonNode aRoot, JsonNode aNode,
            List<String> aStack)
    {
        if (aNode.has("$ref"))
        {
            String name = def(aNode);
            if (aStack.contains(name))
            {
                return null;
            }
            List<String> deeper = new ArrayList<>(aStack);
            deeper.add(name);
            return fields(aRoot, aRoot.path("$defs").path(name), deeper);
        }
        Map<String, Object> out = new TreeMap<>();
        boolean any = false;
        for (JsonNode sub : aNode.path("allOf"))
        {
            Map<String, Object> f = fields(aRoot, sub, aStack);
            if (f != null)
            {
                any = true;
                f.forEach(out::putIfAbsent);
            }
        }
        if (aNode.path("additionalProperties").isObject() || aNode.has("patternProperties"))
        {
            // a free-keyed map: its keys are the author's
            return any && !out.isEmpty() ? out : null;
        }
        for (Map.Entry<String, JsonNode> p : aNode.path("properties").properties())
        {
            any = true;
            out.putIfAbsent(p.getKey(), value(aRoot, p.getValue(), aStack));
        }
        for (String combinator : List.of("anyOf", "oneOf"))
        {
            for (JsonNode sub : aNode.path(combinator))
            {
                Map<String, Object> f = fields(aRoot, sub, aStack);
                if (f != null && !f.isEmpty())
                {
                    any = true;
                    f.forEach(out::putIfAbsent);
                }
            }
        }
        return any && !out.isEmpty() ? out : null;
    }


    private static @Nullable Object value(JsonNode aRoot, JsonNode aNode, List<String> aStack)
    {
        Map<String, Object> f = fields(aRoot, aNode, aStack);
        if (f != null)
        {
            return f;
        }
        Map<String, Object> element = items(aRoot, aNode, aStack);
        return element == null ? null : List.of(element);
    }


    /** The field map of an array's element (through {@code $ref} and the combinators), or null. */
    private static @Nullable Map<String, Object> items(JsonNode aRoot, JsonNode aNode,
            List<String> aStack)
    {
        if (aNode.has("$ref"))
        {
            String name = def(aNode);
            if (aStack.contains(name))
            {
                return null;
            }
            List<String> deeper = new ArrayList<>(aStack);
            deeper.add(name);
            return items(aRoot, aRoot.path("$defs").path(name), deeper);
        }
        if (aNode.path("items").isObject())
        {
            return value(aRoot, aNode.get("items"), aStack) instanceof Map<?, ?> m ? cast(m) : null;
        }
        for (String combinator : List.of("anyOf", "oneOf"))
        {
            for (JsonNode sub : aNode.path(combinator))
            {
                Map<String, Object> element = items(aRoot, sub, aStack);
                if (element != null)
                {
                    return element;
                }
            }
        }
        return null;
    }


    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> aMap)
    {
        return (Map<String, Object>) aMap;
    }


    private static String def(JsonNode aRef)
    {
        String ref = aRef.get("$ref").asText();
        return ref.substring(ref.lastIndexOf('/') + 1);
    }


    private static void paths(Map<String, Object> aFields, String aPrefix, Set<String> aOut)
    {
        for (Map.Entry<String, Object> f : aFields.entrySet())
        {
            String path = aPrefix + f.getKey();
            if (f.getValue() instanceof Map<?, ?> m)
            {
                aOut.add(path);
                paths(cast(m), path + ".", aOut);
            }
            else if (f.getValue() instanceof List<?> l)
            {
                aOut.add(path + "[]");
                paths(cast((Map<?, ?>) l.get(0)), path + "[].", aOut);
            }
            else
            {
                aOut.add(path);
            }
        }
    }


    /** The same paths of a YAML text: every key, a list's elements as {@code []}. */
    static Set<String> templatePaths(String aText) throws IOException
    {
        Set<String> out = new TreeSet<>();
        nodePaths(YAML.readTree(aText), "", out);
        return out;
    }


    private static void nodePaths(JsonNode aNode, String aPrefix, Set<String> aOut)
    {
        for (Map.Entry<String, JsonNode> e : aNode.properties())
        {
            String path = aPrefix + e.getKey();
            JsonNode v = e.getValue();
            if (v.isObject())
            {
                aOut.add(path);
                nodePaths(v, path + ".", aOut);
            }
            else if (v.isArray())
            {
                aOut.add(path + "[]");
                for (JsonNode element : v)
                {
                    nodePaths(element, path + "[].", aOut);
                }
            }
            else
            {
                aOut.add(path);
            }
        }
    }

    // ---- (b) canonical order -------------------------------------------------------------------


    @Test
    void theCanonicalizerKeepsTheTemplatesOrder() throws IOException
    {
        for (String id : IDS)
        {
            String template = RuleTemplates.general(id, license());
            List<String> warnings = new ArrayList<>();
            Set<String> unknown = new LinkedHashSet<>();
            String canonical = RuleCanonicalizer.canonicalize(template, warnings, unknown);
            assertEquals(Set.of(), unknown, id + ": every top-level key is in TOP_ORDER");
            assertEquals(List.of(), warnings, id);
            assertTrue(canonical.startsWith(RuleFileHeader.HEADER), id);
            assertEquals(order(YAML.readTree(template)), order(YAML.readTree(canonical)), id);
            assertEquals(YAML.readTree(template), YAML.readTree(canonical), id);
        }
    }


    /** Every mapping's key order, depth first: what canonicalisation must not move. */
    private static List<String> order(JsonNode aNode)
    {
        List<String> out = new ArrayList<>();
        order(aNode, "", out);
        return out;
    }


    private static void order(JsonNode aNode, String aPrefix, List<String> aOut)
    {
        if (aNode.isObject())
        {
            for (Map.Entry<String, JsonNode> e : aNode.properties())
            {
                aOut.add(aPrefix + e.getKey());
                order(e.getValue(), aPrefix + e.getKey() + ".", aOut);
            }
        }
        else if (aNode.isArray())
        {
            for (JsonNode element : aNode)
            {
                order(element, aPrefix + "[].", aOut);
            }
        }
    }

    // ---- (c) the header ------------------------------------------------------------------------


    /** This corpus's licence, parsed from {@code rules-src/LICENSE} by the authoring parser. */
    static CorpusLicenseText license() throws IOException
    {
        return CorpusLicenseText.parse(Files.readString(LICENSE, StandardCharsets.UTF_8));
    }


    @Test
    void theHeaderIsTheCorpusHeader() throws IOException
    {
        String header = license().ruleFileHeader();
        assertEquals(RuleFileHeader.HEADER, header);
        for (String id : IDS)
        {
            assertTrue(RuleTemplates.general(id, license()).startsWith(header), id);
            assertTrue(RuleTemplates.generalDocs(id, license()).startsWith(header), id);
        }
        List<Path> files = yamlFiles(CHECKS);
        files.addAll(yamlFiles(DOCS));
        assertTrue(files.size() >= 2 * MIN_CHECK_FILES * 9 / 10, "walked " + files.size());
        List<String> without = new ArrayList<>();
        for (Path f : files)
        {
            if (!Files.readString(f, StandardCharsets.UTF_8).startsWith(header))
            {
                without.add(f.toString());
            }
        }
        assertEquals(List.of(), without);
    }

    // ---- (d) the id grammars -------------------------------------------------------------------


    @Test
    void everyRuleIdPassesItsFamilysGrammar() throws IOException
    {
        List<Path> files = yamlFiles(CHECKS);
        assertTrue(files.size() >= MIN_CHECK_FILES, "walked " + files.size());
        Map<String, Integer> perFamily = new TreeMap<>();
        List<String> refused = new ArrayList<>();
        for (Path f : files)
        {
            String name = f.getFileName().toString();
            String id = name.substring(0, name.length() - ".yaml".length());
            String family = f.getParent().getFileName().toString();
            assertEquals(family, RuleFamily.of(id), f.toString());
            perFamily.merge(family, 1, Integer::sum);
            String problem = RuleTemplates.idProblem(id);
            if (problem != null)
            {
                refused.add(id + ": " + problem);
            }
        }
        assertEquals(List.of(), refused);
        assertEquals(new TreeSet<>(RuleTemplates.FAMILIES), perFamily.keySet(),
                "every family has rules and is a directory: " + perFamily);
        assertNotNull(RuleTemplates.idProblem("COREJ-SDTM-0001-A"));
        assertNotNull(RuleTemplates.idProblem("COREJ-SDTM-0001A"));
        assertNull(RuleTemplates.idProblem("COREJ-SDTM-0001"));
    }


    private static List<Path> yamlFiles(Path aRoot) throws IOException
    {
        assertTrue(Files.isDirectory(aRoot), "corpus not found at " + aRoot.toAbsolutePath());
        List<Path> out = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(aRoot))
        {
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".yaml")).sorted()
                    .forEach(out::add);
        }
        return out;
    }
}
