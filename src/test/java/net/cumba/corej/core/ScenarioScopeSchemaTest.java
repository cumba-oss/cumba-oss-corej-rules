package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-corej-engine-cdash-scenarios} C-5 — both closed Scope schemas take the
 * {@code Scenarios} key ({@code documentation/rule-check.schema.json}, which the authored corpus
 * validates against, and {@code documentation/rule-format.schema.json}, the packaged form): a list
 * of {@code {Domain, Scenario}} entries, a domain code and an exact scenario name. Before C-5 both
 * rejected the key ({@code additionalProperties: false}), so no scenario-scoped rule could be
 * authored. The rule-check schema also refuses the malformed entries the loader refuses, one step
 * earlier.
 */
class ScenarioScopeSchemaTest
{

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static Schema schema(String aFileName) throws IOException
    {
        Path schemaPath = AuthoredCorpusSchemaTest.schemaFile(aFileName);
        if (!Files.isRegularFile(schemaPath))
        {
            throw new IllegalStateException(schemaPath + " not found");
        }
        return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                .getSchema(Files.readString(schemaPath), InputFormat.JSON);
    }


    /** An authored check (the rule-check shape) with the given Scope.Scenarios value. */
    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
    private static JsonNode authored(String aScenarios) throws IOException
    {
        return MAPPER.readTree("""
                {"Core":{"Id":"COREJ-CDASH-9999","Status":"Published","Version":"1"},
                 "Scope":{"Domains":{"Include":["EG"]},"Scenarios":%s},
                 "Check":{"expression":"not empty(EGAENO)"},
                 "Outcome":{"Message":"m"}}""".formatted(aScenarios));
    }


    @Test
    void theAuthoredSchemaTakesTheKey_andRefusesAMalformedEntry() throws IOException
    {
        Schema check = schema("rule-check.schema.json");
        JsonNode inv = authored("[{\"Domain\":\"EG\",\"Scenario\":"
                + "\"Central Reading with Investigator Assessment\"}]");
        assertTrue(check.validate(inv).isEmpty(), () -> String.valueOf(check.validate(inv)));
        assertTrue(
                check.validate(authored("[{\"Domain\":\"VS\",\"Scenario\":"
                        + "\"VS - Implementation Options: HorizontalGeneric\"}]")).isEmpty(),
                "a ':' in a name needs no escaping (DS-D2)");
        for (String bad : new String[]
        {
                "[]", "[{\"Domain\":\"EG\"}]", "[{\"Domain\":\"eg\",\"Scenario\":\"x\"}]",
                "[{\"Domain\":\"EG\",\"Scenario\":\"\"}]",
                "[{\"Domain\":\"EG\",\"Scenario\":\"x\",\"Senario\":\"x\"}]", "\"EG\""
        })
        {
            assertFalse(check.validate(authored(bad)).isEmpty(), bad);
        }
    }


    @Test
    void thePackagedSchemaTakesTheKey() throws IOException
    {
        Schema format = schema("rule-format.schema.json");
        JsonNode pkg = MAPPER.readTree("""
                {"rules":{"T-0001":{"Scope":{"Scenarios":[{"Domain":"LB",
                  "Scenario":"Central Processing"}]},"Check":{"expression":"a > b"}}}}""");
        assertTrue(format.validate(pkg).isEmpty(), () -> String.valueOf(format.validate(pkg)));
        JsonNode stray = MAPPER.readTree("""
                {"rules":{"T-0001":{"Scope":{"Scenario":[]},"Check":{"expression":"a > b"}}}}""");
        assertFalse(format.validate(stray).isEmpty(), "Scope stays closed: a misspelt key fails");
    }
}
