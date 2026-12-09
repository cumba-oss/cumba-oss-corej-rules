package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import org.junit.jupiter.api.Test;

/**
 * The authored split-storage corpus must validate against its own schemas —
 * {@code documentation/rule-check.schema.json} over {@code rules-src/checks/} and
 * {@code documentation/rule-doc.schema.json} over {@code rules-src/docs/}.
 *
 * <p>
 * ⭐ <b>Added 2026-09-21. Both schemas already existed and both were already correct; neither was
 * wired to anything.</b> {@code PLAN-rule-storage-split.md} produced three schemas and only
 * {@code rule-format.schema.json} ever got a test ({@link RuleFormatSchemaTest}), so for the other
 * two a corpus change could contradict its own published shape with nothing red. Measured at the
 * moment of wiring: <b>3435 of 3435</b> check files and <b>3096 of 3096</b> doc sidecars validated
 * clean, so this gate went in green — it pins a shape that already held, it does not repair one.
 * </p>
 *
 * <p>
 * ⚠ The schemas describe the <b>authored</b> corpus under {@code rules-src/}, not the assembled
 * {@code rules/} packages — that is {@link RuleFormatSchemaTest}'s beat, against a third schema.
 * The two layers are deliberately separate: the assembler is free to produce a shape the author
 * never types.
 * </p>
 */
class AuthoredCorpusSchemaTest
{

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    /**
     * Population floors. Measured 2026-09-21: <b>3435</b> files under {@code rules-src/checks/} and
     * <b>3096</b> under {@code rules-src/docs/}. These are FLOORS, so corpus growth never reds
     * them, and they sit ~13% below the measurement so an ordinary retirement wave does not either.
     * <p>
     * ⛔ Their job is the one this whole class would otherwise be missing: a walk that resolves the
     * wrong directory, or a glob that matches nothing, validates zero files and reports a clean
     * pass. "All files validate" over an empty set is true and worthless. Do not weaken these to
     * make a run go green — re-measure and say so, as the wiring commit did.
     */
    private static final int MIN_CHECK_FILES = 3000;

    /** @see #MIN_CHECK_FILES */
    private static final int MIN_DOC_FILES = 2700;

    /**
     * The schema file: under {@code documentation/} in the authoring repository, under
     * {@code schema/} in the published one, which tracks no {@code documentation/} tree. The FILE
     * decides, not the directory, so an untracked {@code documentation/} left in a published
     * checkout cannot route the lookup away from {@code schema/}.
     */
    static Path schemaFile(String aFileName)
    {
        Path base = Path.of(System.getProperty("projectBasedir"));
        Path internal = base.resolve("documentation").resolve(aFileName);
        return Files.isRegularFile(internal) ? internal : base.resolve("schema").resolve(aFileName);
    }


    private static Schema schema(String fileName) throws IOException
    {
        // documentation/ in the authoring repository, schema/ in the published one (the same
        // relocation rule-format.schema.json follows; check_oss_identity.py pins both pairs).
        Path schemaPath = schemaFile(fileName);
        if (!Files.isRegularFile(schemaPath))
        {
            throw new IllegalStateException(schemaPath + " not found — the schema gate cannot run "
                    + "without its schema, and a missing schema must never read as a pass.");
        }
        SchemaRegistry registry = SchemaRegistry
                .withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
        return registry.getSchema(Files.readString(schemaPath), InputFormat.JSON);
    }


    /** Every {@code <FAMILY>/<Core.Id>.yaml} under the given {@code rules-src} subtree. */
    private static List<Path> authored(String subtree) throws IOException
    {
        Path root = Path.of(System.getProperty("projectBasedir"), "rules-src", subtree);
        try (Stream<Path> files = Files.walk(root))
        {
            return files.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".yaml")).sorted().toList();
        }
    }


    private static void assertSubtreeValidates(String subtree, String schemaFile, int floor)
        throws IOException
    {
        Schema schema = schema(schemaFile);
        List<Path> files = authored(subtree);

        assertTrue(files.size() >= floor,
                "only " + files.size() + " file(s) found under rules-src/" + subtree
                        + ", below the floor of " + floor + " — the corpus was not walked, so a"
                        + " clean result below would mean nothing");

        List<String> failures = new ArrayList<>();
        for (Path file : files)
        {
            JsonNode root = YAML.readTree(Files.readString(file));
            for (com.networknt.schema.Error error : schema.validate(root))
            {
                failures.add(file.getFileName() + ": " + error);
            }
        }
        assertTrue(failures.isEmpty(), failures.size() + " schema violation(s) in rules-src/"
                + subtree + " against " + schemaFile + ":\n" + String.join("\n", failures));
    }


    @Test
    void everyAuthoredCheckFileValidates() throws IOException
    {
        assertSubtreeValidates("checks", "rule-check.schema.json", MIN_CHECK_FILES);
    }


    @Test
    void everyAuthoredDocSidecarValidates() throws IOException
    {
        assertSubtreeValidates("docs", "rule-doc.schema.json", MIN_DOC_FILES);
    }


    /**
     * ⭐ The schemas must REJECT something, or the two tests above are a tautology: a schema that
     * requires nothing validates every file ever written, and 3435-of-3435 would prove only that
     * the files parse as YAML. Each required key is probed by its absence.
     */
    @Test
    void theSchemasRejectAFileMissingItsRequiredKeys() throws IOException
    {
        // ⚠ The two schemas spell Core differently and the difference is easy to get wrong: in a
        // CHECK file it is an object with a required Id, in a DOC sidecar it is a plain string.
        // This probe was written with a string first and the gate caught it.
        Schema check = schema("rule-check.schema.json");
        assertTrue(check
                .validate(
                        YAML.readTree("Core:\n  Id: \"T-0001\"\nCheck:\n  expression: \"a > b\"\n"))
                .isEmpty(), "a minimal well-formed check file is valid");
        assertFalse(check.validate(YAML.readTree("Check:\n  expression: \"a > b\"\n")).isEmpty(),
                "a check file with no Core is not a check file");
        assertFalse(check.validate(YAML.readTree("Core:\n  Id: \"T-0001\"\n")).isEmpty(),
                "a check file with no Check is not a check file");
        assertFalse(check.validate(YAML.readTree("Core: \"T-0001\"\nCheck:\n  expression: \"a\"\n"))
                .isEmpty(), "a check file whose Core is a bare string is not a check file");

        Schema doc = schema("rule-doc.schema.json");
        assertTrue(doc.validate(YAML.readTree("Core: \"T-0001\"\nCitations: {}\n")).isEmpty(),
                "a minimal well-formed doc sidecar is valid");
        assertFalse(doc.validate(YAML.readTree("Citations: {}\n")).isEmpty(),
                "a doc sidecar with no Core is not a doc sidecar");
        assertFalse(doc.validate(YAML.readTree("Core: \"T-0001\"\n")).isEmpty(),
                "a doc sidecar with no Citations is not a doc sidecar");
    }

    /** A reference key of the planted sidecars below. */
    private static final String KEY = "CDISC|SDTMIG|3.4||CG0001|1";

    /** A well-formed sidecar with a top-level {@code Pages} under {@link #KEY}. */
    private static final String PAGES_FILE = "Core: \"T-0001\"\nCitations:\n  \"" + KEY
            + "\":\n  - Document: \"SDTMIG v3.4\"\n    Section: \"4.1\"\nPages:\n  \"" + KEY
            + "\":\n  - Document: \"SDTMIG v3.4\"\n    Locators: [\"p. 12\", \"p. 12–13\","
            + " \"p. 12:3\", \"p. 12:3–9\", \"p. 12:40–13:2\"]\n";

    /**
     * RFI-P12 (meta PLAN-cleanup-rule-files-internal-references, RFI-C9): page locators live in a
     * top-level {@code Pages}, never inside a citation (the engine binds a citation's keys
     * strictly, so a {@code Pages} there would be a load error in the rule editor); a locator
     * outside the pattern, a top-level {@code Page} and any other root key are refused - the
     * sidecar root is closed to {@code Core}, {@code Citations}, {@code Pages}.
     */
    @Test
    void theDocSchemaKeepsPagesAtTheTopLevelAndClosesTheRest() throws IOException
    {
        Schema doc = schema("rule-doc.schema.json");
        assertTrue(doc.validate(YAML.readTree(PAGES_FILE)).isEmpty(),
                "the control sidecar validates: " + doc.validate(YAML.readTree(PAGES_FILE)));
        List<String> accepted = new ArrayList<>();
        for (String key : List.of("Pages", "Page"))
        {
            JsonNode root = YAML.readTree(PAGES_FILE);
            ((com.fasterxml.jackson.databind.node.ObjectNode) root.path("Citations").path(KEY)
                    .get(0)).putArray(key).add("p. 12");
            if (doc.validate(root).isEmpty())
            {
                accepted.add("a citation carrying " + key);
            }
        }
        for (String locator : List.of("pp. 12", "p. 12-13", "p.12", "page 12", "p. 12, 13",
                "p. 12:", "12"))
        {
            JsonNode root = YAML.readTree(PAGES_FILE);
            ((com.fasterxml.jackson.databind.node.ArrayNode) root.path("Pages").path(KEY).get(0)
                    .path("Locators")).add(locator);
            if (doc.validate(root).isEmpty())
            {
                accepted.add("the locator " + locator);
            }
        }
        for (String rootKey : List.of("Page", "Rationale", "Source"))
        {
            JsonNode root = YAML.readTree(PAGES_FILE);
            ((com.fasterxml.jackson.databind.node.ObjectNode) root).put(rootKey, "x");
            if (doc.validate(root).isEmpty())
            {
                accepted.add("a root key " + rootKey);
            }
        }
        for (String broken : List.of("Pages:\n  k:\n  - Locators: [\"p. 1\"]\n",
                "Pages:\n  k:\n  - Document: \"SDTMIG v3.4\"\n",
                "Pages:\n  k:\n  - Document: \"SDTMIG v3.4\"\n    Locators: []\n",
                "Pages:\n  k:\n  - Document: \"SDTMIG v3.4\"\n    Locators: [\"p. 1\"]\n    Note: x\n"))
        {
            if (doc.validate(YAML.readTree("Core: \"T-0001\"\nCitations: {}\n" + broken)).isEmpty())
            {
                accepted.add("the Pages entry " + broken.replace("\n", " / "));
            }
        }
        assertEquals(List.of(), accepted, "the docs schema accepted what it must refuse");
    }

    /**
     * A rule whose SDTMIG 3.2 leg carries the {@code Scope} {@code %s} (the text after
     * {@code Scope:}) and whose SDTMIG 3.3 leg carries none.
     */
    private static final String LEG_SCOPE_FILE = """
            Core: {Id: "T-0001", Status: "Published", Version: "1"}
            Standards:
              - Organization: CDISC
                Standards:
                  - Name: SDTMIG
                    Version: "3.2"
                    Scope:%s
                  - Name: SDTMIG
                    Version: "3.3"
            Scope: {Domains: {Include: [AE, MH]}}
            Check: {expression: "a > b"}
            """;

    /**
     * Meta {@code PLAN-bugfix-corej-rule-per-domain-copies} 3.11 (phase A1): a {@code Standards}
     * entry may carry its own {@code Scope} — the rule's {@code Scope} definition, so a non-mapping
     * is refused here as it is by the assembler. Red before A1: {@code standard} was closed to
     * {@code Name} / {@code Version} / {@code Substandard} / {@code References}.
     */
    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
    @Test
    void aStandardsEntryMayCarryItsOwnScopeAndOnlyAMapping() throws IOException
    {
        Schema check = schema("rule-check.schema.json");
        assertTrue(check
                .validate(YAML.readTree(LEG_SCOPE_FILE.formatted(" {Domains: {Include: [AE]}}")))
                .isEmpty(), "a leg Scope mapping validates");
        assertFalse(check.validate(YAML.readTree(LEG_SCOPE_FILE.formatted(" AE"))).isEmpty(),
                "a leg Scope that is not a mapping is refused");
    }


    /**
     * An EMPTY leg {@code Scope} ({@code Scope:} with no value, the leaf the general template
     * writes) validates, and the engine reads it as ABSENT, as every other empty template field
     * (meta {@code PLAN-bugfix-corej-rule-per-domain-copies}, FX-TPL / RV-SYNC3 item 5): no leg
     * {@code Scope}, and the leg's package carries the rule's {@code Scope}. That is what the
     * schema's {@code object|null} for the leg {@code Scope} means; a scalar stays refused by both
     * ({@link #aStandardsEntryMayCarryItsOwnScopeAndOnlyAMapping}).
     */
    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
    @Test
    void anEmptyLegScopeValidatesAndIsAbsent() throws IOException
    {
        Schema check = schema("rule-check.schema.json");
        for (String empty : List.of("", " ~", " null"))
        {
            JsonNode rule = YAML.readTree(LEG_SCOPE_FILE.formatted(empty));
            assertTrue(
                    rule.at("/Standards/0/Standards/0").has("Scope")
                            && rule.at("/Standards/0/Standards/0/Scope").isNull(),
                    "'" + empty + "'");
            assertTrue(check.validate(rule).isEmpty(),
                    "an empty leg Scope validates: '" + empty + "'");
            assertFalse(AuthoredRuleAssembler.hasLegScope(rule), "no leg Scope: '" + empty + "'");
            assertEquals(rule.get("Scope"), AuthoredRuleAssembler.scopeOf(rule, "SDTMIG", "3.2"),
                    "the 3.2 package carries the rule's Scope: '" + empty + "'");
        }
    }


    /**
     * ⭐ The schema-side negative control ({@code PLAN-rule-unknown-keys-gate} &#167;7.3, review
     * C1): one unknown key planted under every closed object of the authored format must be
     * rejected, and the clean twin validates — so a closure that quietly reopened reds here.
     */
    @Test
    void everyClosedObjectRejectsAnUnknownKey() throws IOException
    {
        Schema check = schema("rule-check.schema.json");
        String clean = """
                Core: {Id: "T-0001", Status: "Published", Version: "1"}
                ExecutabilityHint: {Category: "Library", Detail: "d"}
                Standards:
                  - Organization: CDISC
                    Standards:
                      - Name: SDTMIG
                        Version: "3.4"
                        Scope: {Domains: {Include: [AE, CM]}, Datasets: {Include: [AE]}}
                        References:
                          - Origin: o
                            Rule_Identifier: {Id: CG0001, Version: "1"}
                Scope: {Domains: {Include: [AE]}, Datasets: {Include: [AE]}}
                Requirements: {Variables: {All: [AESEQ]}, Datasets: [DM]}
                Bindings: [{name: "$n", expression: "record_count()"}]
                Match_Datasets: [{Name: DM, Keys: [USUBJID, {left: A, right: B}]}]
                Grouping: {Variables: [USUBJID]}
                wildcards: {xx: {min: 1, max: 9}}
                Expansion: [{token: "&V&", over: shared_variables, with: ADSL}]
                Outcome: {Message: m, Output_Variables: [AESEQ]}
                Check: {ERROR: {expression: "a > b", Message: e}}
                """;
        assertTrue(check.validate(YAML.readTree(clean)).isEmpty(),
                "the control file validates: " + check.validate(YAML.readTree(clean)));
        List<String> closed = List.of("", "/Core", "/ExecutabilityHint", "/Standards/0",
                "/Standards/0/Standards/0", "/Standards/0/Standards/0/References/0",
                "/Standards/0/Standards/0/References/0/Rule_Identifier",
                // meta PLAN-bugfix-corej-rule-per-domain-copies 3.11: a leg's own Scope is the
                // rule's Scope definition, closed the same way
                "/Standards/0/Standards/0/Scope", "/Standards/0/Standards/0/Scope/Datasets",
                "/Scope", "/Scope/Datasets", "/Requirements", "/Requirements/Variables",
                "/Bindings/0", "/Match_Datasets/0", "/Match_Datasets/0/Keys/1", "/Grouping",
                "/wildcards/xx", "/Expansion/0", "/Outcome", "/Check", "/Check/ERROR");
        List<String> accepted = new ArrayList<>();
        for (String pointer : closed)
        {
            JsonNode root = YAML.readTree(clean);
            ((com.fasterxml.jackson.databind.node.ObjectNode) root.at(pointer)).put("Xplant", 1);
            List<com.networknt.schema.Error> errors = check.validate(root);
            if (errors.stream().noneMatch(e -> e.toString().contains("Xplant")))
            {
                accepted.add(pointer + " -> " + errors);
            }
        }
        assertTrue(accepted.isEmpty(), "closed objects that accepted a planted key: " + accepted);
    }

    /**
     * The authored-only root keys of a check file: the assembler turns {@code Standards} into the
     * package's {@code Authorities} and keeps {@code Source} / {@code Source_Proposed} on the doc
     * side, so no model property binds them.
     */
    private static final Set<String> AUTHORED_ONLY_ROOT_KEYS = Set.of("Standards", "Source",
            "Source_Proposed");

    /**
     * The keys a schema declares for a rule object, read from the schema file itself.
     *
     * @param aSchemaFile
     *            the schema file name
     * @param aPointer
     *            the JSON pointer of the rule object's {@code properties} block
     * @return the declared keys, sorted
     */
    private static Set<String> declaredKeys(String aSchemaFile, String aPointer) throws IOException
    {
        JsonNode properties = new ObjectMapper().readTree(Files.readString(schemaFile(aSchemaFile)))
                .at(aPointer);
        Set<String> keys = new TreeSet<>();
        properties.fieldNames().forEachRemaining(keys::add);
        return keys;
    }


    /**
     * ⭐ Both schemas may declare at the rule's root only what the model binds
     * ({@link BoundRuleKeys#RULE}; the check schema also the three authored-only keys) — review RB6
     * #1 (PACK J J-b): {@code PLAN-language-retirements} R1 made {@code Grouping_Variables} a load
     * error, but both schemas still declared it, so the schema gates above accepted a rule the
     * loader refuses and the rule editor, which completes keys from the schema, offered it. The
     * retirement was invisible to every schema test because a schema is free to declare MORE than
     * the corpus uses. The floors keep a walk of an empty block from passing.
     */
    @Test
    void theSchemasDeclareOnlyRootKeysTheModelBinds() throws IOException
    {
        Set<String> boundOrAuthored = new TreeSet<>(BoundRuleKeys.RULE);
        boundOrAuthored.addAll(AUTHORED_ONLY_ROOT_KEYS);
        Set<String> check = declaredKeys("rule-check.schema.json", "/properties");
        Set<String> assembled = declaredKeys("rule-format.schema.json", "/$defs/rule/properties");
        assertTrue(check.size() >= 20 && check.contains("Check"),
                "the check schema's root properties were not read: " + check);
        assertTrue(assembled.size() >= 20 && assembled.contains("Check"),
                "the package schema's rule properties were not read: " + assembled);

        Set<String> unboundCheck = new TreeSet<>(check);
        unboundCheck.removeAll(boundOrAuthored);
        Set<String> unboundAssembled = new TreeSet<>(assembled);
        unboundAssembled.removeAll(BoundRuleKeys.RULE);
        assertTrue(unboundCheck.isEmpty(), "rule-check.schema.json declares root key(s) no model "
                + "property binds (a load error, or a key the loader ignores): " + unboundCheck);
        assertTrue(unboundAssembled.isEmpty(), "rule-format.schema.json declares rule key(s) no "
                + "model property binds: " + unboundAssembled);
    }
}
