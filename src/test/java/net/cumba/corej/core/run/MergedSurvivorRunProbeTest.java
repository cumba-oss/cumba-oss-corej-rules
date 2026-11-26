package net.cumba.corej.core.run;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link MergedSurvivorRunProbe} on a merged survivor packaged the way the corpus packages it
 * ({@link AuthoredRuleAssembler#rebuildRule(JsonNode, JsonNode, String, String)} per package, then
 * the released shape): its SENDIG 3.1.1 and SENDIG-DART 1.1 variants differ in {@code Scope} alone,
 * so a combined run keeps one rule (RV-MRGb MED-2); a variant that differs beyond {@code Scope}
 * (the planted control) runs twice.
 */
class MergedSurvivorRunProbeTest
{

    private static final ObjectMapper YAML = new ObjectMapper(
            new com.fasterxml.jackson.dataformat.yaml.YAMLFactory());

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String SURVIVOR = """
            Core:
              Id: "COREJ-SEND-9001"
              Status: "Published"
              Version: "1"
            Description: "Raise an error when --REASND is populated and --STAT is not 'NOT DONE'."
            Executability: "Fully Executable"
            Scope:
              Classes:
                Include:
                - "FINDINGS"
            Requirements:
              Variables:
                All:
                - "--REASND"
            Check:
              expression: >-
                not empty(--REASND) and --STAT != "NOT DONE"
            Outcome:
              Message: "--REASND is populated but --STAT is not 'NOT DONE'."
            Standards:
            - Organization: "COREJ"
              Standards:
              - Name: "SENDIG"
                Version: "3.1.1"
                References:
                - Origin: "COREJ Conformance Rules"
                  Rule_Identifier:
                    Id: "COREJ-SEND-9001"
                    Version: "1"
                  Version: "1.0"
              - Name: "SENDIG-DART"
                Version: "1.1"
                Scope:
                  Domains:
                    Include:
                    - "FM"
                    - "IC"
                References:
                - Origin: "COREJ Conformance Rules"
                  Rule_Identifier:
                    Id: "COREJ-SEND-9002"
                    Version: "1"
                  Version: "1.0"
            """;

    private static Path pack(Path aDir, String aFile, String aStandard, JsonNode aRule)
        throws IOException
    {
        ObjectNode root = JSON.createObjectNode();
        root.putArray("standards").addObject().put("id", aStandard).put("role", "primary");
        ObjectNode rules = JSON.createObjectNode();
        rules.set("COREJ-SEND-9001", aRule);
        root.set("rules", rules);
        Path p = aDir.resolve(aFile);
        Files.writeString(p, JSON.writeValueAsString(root), UTF_8);
        return p;
    }


    private static JsonNode packaged(JsonNode aCheck, String aName, String aVersion)
    {
        return AuthoredRuleAssembler.packagedRuleNode(
                AuthoredRuleAssembler.rebuildRule(aCheck, null, aName, aVersion),
                "COREJ-SEND-9001");
    }


    @Test
    void aSurvivorsPackageVariantsAreOneRuleInACombinedRun(@TempDir Path aDir) throws IOException
    {
        JsonNode check = YAML.readTree(SURVIVOR);
        JsonNode sendig = packaged(check, "SENDIG", "3.1.1");
        JsonNode dart = packaged(check, "SENDIG-DART", "1.1");
        assertFalse(sendig.path("Scope").equals(dart.path("Scope")), "the legs carry two scopes");
        List<Path> both = List.of(
                pack(aDir, "rules-corej-sendig-3-1-1.json", "sendig/3-1-1", sendig),
                pack(aDir, "rules-corej-sendig-dart-1-1.json", "sendig/dart-1-1", dart));
        MergedSurvivorRunProbe.Verdict v = MergedSurvivorRunProbe.probe(both, "COREJ-SEND-9001");
        assertEquals(new MergedSurvivorRunProbe.Verdict(2, 1, 1), v);
        assertTrue(v.scopeOnly());

        // the planted control: a variant that differs beyond Scope runs twice
        ObjectNode other = dart.deepCopy();
        other.put("Executability", "Partially Executable");
        List<Path> different = List.of(both.getFirst(),
                pack(aDir, "rules-corej-sendig-dart-1-1.json", "sendig/dart-1-1", other));
        MergedSurvivorRunProbe.Verdict d = MergedSurvivorRunProbe.probe(different,
                "COREJ-SEND-9001");
        assertEquals(2, d.kept(), d.toString());
        assertFalse(d.scopeOnly());
    }
}
