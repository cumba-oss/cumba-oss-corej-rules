package net.cumba.corej.core.census;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import net.cumba.corej.authoring.AssembledRule;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.authoring.AuthoredRuleAssembler.StandardVersion;
import net.cumba.corej.core.census.PerDomainCopyMerge.Merged;
import net.cumba.corej.core.census.PerDomainCopyMerge.Refusal;
import net.cumba.corej.core.census.PerDomainCopyMerge.Request;
import net.cumba.corej.core.census.ReachClassifier.Library;
import net.cumba.corej.core.model.Rule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The applier's rule half ({@link PerDomainCopyMerge}) and the merge proof's arm 1
 * ({@link MergeEquivalenceArm}) on synthetic rules (meta
 * {@code PLAN-bugfix-corej-rule-per-domain-copies} 5.1, 7.2): the per-version union lands per leg
 * through the canonicaliser, the refusals hold (a leg-scoped former, a domain outside the class),
 * and arm 1 is green on a correct merge and red on both planted bad merges — the {@code 0034}
 * string-literal shape and a dropped {@code Exclude}.
 */
class PerDomainCopyMergeTest
{

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    /** A store stand-in: every package defines seven domains with their classes. */
    private static final Library LIB = new Library()
    {

        private final Map<String, String> classes = Map.of("AE", "EVENTS", "CE", "EVENTS", "MH",
                "EVENTS", "CM", "INTERVENTIONS", "DM", "SPECIAL PURPOSE", "BW", "FINDINGS", "TF",
                "FINDINGS");

        @Override
        public boolean known()
        {
            return true;
        }


        @Override
        public boolean defines(String aDomain)
        {
            return classes.containsKey(aDomain);
        }


        @Override
        public Set<String> variables(String aDomain)
        {
            return Set.of();
        }


        @Override
        public String classOf(String aDomain)
        {
            return classes.get(aDomain);
        }


        @Override
        public Set<String> classVariables(String aClass)
        {
            return Set.of();
        }


        @Override
        public Set<String> domains()
        {
            return classes.keySet();
        }
    };

    /** Every package of the stand-in store is the same library; a package is always named. */
    private static Library store(String aPackage)
    {
        assertFalse(aPackage.isBlank(), "the merge asks the store for a named package");
        return LIB;
    }


    /** A rule of one scope at the given SDTMIG versions; {@code aLegs} is spliced into each leg. */
    private static JsonNode rule(String aId, String aScope, String aCheck, String aLegs,
            String... aVersions)
    {
        StringBuilder legs = new StringBuilder();
        for (String v : aVersions)
        {
            legs.append("  - Name: \"SDTMIG\"\n    Version: \"").append(v).append("\"\n")
                    .append(aLegs);
        }
        String text = """
                Core:
                  Id: "%s"
                  Status: "Published"
                  Version: "1"
                Description: "Raise an error when the fixture holds."
                Executability: "Fully Executable"
                Scope:
                %sCheck:
                  expression: >-
                    %s
                Outcome:
                  Message: "The fixture holds."
                Standards:
                - Organization: "COREJ"
                  Standards:
                %s""".formatted(aId, aScope, aCheck, legs);
        try
        {
            return YAML.readTree(text);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    private static String include(String... aDomains)
    {
        return "  Domains:\n    Include:\n" + List.of(aDomains).stream()
                .map(d -> "    - \"" + d + "\"\n").collect(Collectors.joining());
    }


    private static Map<String, JsonNode> corpus(JsonNode... aRules)
    {
        Map<String, JsonNode> m = new TreeMap<>();
        for (JsonNode r : aRules)
        {
            m.put(r.path("Core").path("Id").asText(), r);
        }
        return m;
    }


    private static Merged merge(Map<String, JsonNode> aCorpus, String... aIds)
    {
        return PerDomainCopyMerge.merge(
                new Request("COREJ-SDTM:" + aIds[0], aIds[0], List.of(aIds), aIds[0]), aCorpus,
                PerDomainCopyMergeTest::store, "test");
    }

    private static final String MH = "not empty(MHREASND) and MHSTAT != \"NOT DONE\"";

    private static final String CE = "not empty(CEREASND) and CESTAT != \"NOT DONE\"";

    @Test
    void theUnionLandsPerVersionThroughTheCanonicaliser() throws IOException
    {
        Map<String, JsonNode> c = corpus(
                rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.3", "3.4"),
                rule("COREJ-SDTM-9002", include("CE"), CE, "", "3.2", "3.3", "3.4"));
        Merged m = merge(c, "COREJ-SDTM-9001", "COREJ-SDTM-9002");
        assertEquals(
                "{SDTMIG 3.2=[\"CE\"], SDTMIG 3.3=[\"CE\",\"MH\"], SDTMIG 3.4=[\"CE\",\"MH\"]}",
                m.legScopes().entrySet().stream()
                        .map(e -> e.getKey() + "=" + e.getValue().path("Domains").path("Include"))
                        .collect(Collectors.joining(", ", "{", "}")),
                "MH stays out of 3.2, where no member bound it: only ids move");
        JsonNode back = AuthoredRuleAssembler.readYamlTree(m.fileText());
        assertEquals("[\"CE\",\"MH\"]",
                back.path("Scope").path("Domains").path("Include").toString(),
                "the default is the most frequent leg scope (the canonicaliser's normal form)");
        assertTrue(m.fileText().contains("not empty(--REASND) and --STAT != \"NOT DONE\""),
                m.fileText());
        assertTrue(m.fileText().startsWith("# Copyright"), "written through canonicalFile");
        assertEquals(List.of("COREJ-SDTM-9002"), m.removed());
        assertEquals("[COREJ-SDTM-9002, COREJ-SDTM-9001, COREJ-SDTM, {\"Domains\":{\"Include\":"
                + "[\"CE\"]}}, SDTMIG 3.2,SDTMIG 3.3,SDTMIG 3.4, COREJ-SDTM:COREJ-SDTM-9001, test,"
                + " UNION]", m.mapRows().get(0).toString());
    }


    @Test
    void aLegScopedFormerIsRefused()
    {
        Map<String, JsonNode> c = corpus(rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.4"),
                rule("COREJ-SDTM-9002", include("CE"), CE,
                        "    Scope:\n" + include("CE").replace("  Domains", "      Domains")
                                .replace("    Include", "        Include")
                                .replace("    - ", "        - "),
                        "3.4"));
        Refusal r = assertThrows(Refusal.class,
                () -> merge(c, "COREJ-SDTM-9001", "COREJ-SDTM-9002"));
        assertTrue(r.getMessage().startsWith("LEG-SCOPED-FORMER: COREJ-SDTM-9002"), r.getMessage());
    }


    @Test
    void aClassUnionLosesOnlyTheIncludedExcludesAndRefusesADomainOutsideTheClass()
    {
        String general = "  Classes:\n    Include:\n    - \"FINDINGS\"\n  Domains:\n    Exclude:\n"
                + "    - \"BW\"\n    - \"TF\"\n";
        String bw = "not empty(BWREASND) and BWSTAT != \"NOT DONE\"";
        String generic = "not empty(--REASND) and --STAT != \"NOT DONE\"";
        Map<String, JsonNode> c = corpus(rule("COREJ-SDTM-9001", include("BW"), bw, "", "3.4"),
                rule("COREJ-SDTM-9002", general, generic, "", "3.4"));
        Merged m = merge(c, "COREJ-SDTM-9001", "COREJ-SDTM-9002");
        assertEquals(
                "{\"Classes\":{\"Include\":[\"FINDINGS\"]},\"Domains\":{\"Exclude\":[\"TF\"]}}",
                m.legScopes().get("SDTMIG 3.4").toString());

        Map<String, JsonNode> out = corpus(
                rule("COREJ-SDTM-9001", include("DM"),
                        "not empty(DMREASND) and DMSTAT != \"NOT DONE\"", "", "3.4"),
                rule("COREJ-SDTM-9002", general, generic, "", "3.4"));
        Refusal r = assertThrows(Refusal.class,
                () -> merge(out, "COREJ-SDTM-9001", "COREJ-SDTM-9002"));
        assertTrue(r.getMessage().contains("DM (class SPECIAL PURPOSE"), r.getMessage());
    }


    @Test
    void armOneIsGreenOnACorrectMergeAndRedOnBothPlantedBadMerges()
    {
        Map<String, JsonNode> before = corpus(
                rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.3", "3.4"),
                rule("COREJ-SDTM-9002", include("CE"), CE, "", "3.2", "3.3", "3.4"));
        Merged good = merge(before, "COREJ-SDTM-9001", "COREJ-SDTM-9002");
        Map<String, String> map = Map.of("COREJ-SDTM-9002", "COREJ-SDTM-9001");
        Map<String, JsonNode> after = corpus(read(good.fileText()));
        MergeEquivalenceArm.Verdict green = MergeEquivalenceArm.run(before, after, map, Set.of(),
                PerDomainCopyMergeTest::store);
        assertEquals(List.of(), green.problems());
        assertEquals(5, green.pairs(), "MH@3.3, MH@3.4, CE@3.2, CE@3.3, CE@3.4");

        // planted bad merge 1 — the 0034 string-literal shape: a name inside a string literal is
        // no name slot, so the neutralised survivor never matches it again
        Map<String, JsonNode> lit = corpus(
                rule("COREJ-SDTM-9003", include("AE"), "upper(varname()) in [\"AEUSCHFL\"]", "",
                        "3.4"),
                rule("COREJ-SDTM-9004", include("CM"), "upper(varname()) in [\"CMUSCHFL\"]", "",
                        "3.4"));
        Merged bad = merge(lit, "COREJ-SDTM-9003", "COREJ-SDTM-9004");
        MergeEquivalenceArm.Verdict red = MergeEquivalenceArm.run(lit, corpus(read(bad.fileText())),
                Map.of("COREJ-SDTM-9004", "COREJ-SDTM-9003"), Set.of(),
                PerDomainCopyMergeTest::store);
        assertTrue(
                red.problems().stream()
                        .anyMatch(p -> p.startsWith("CHANGED COREJ-SDTM-9003@SDTMIG 3.4/AE")),
                red.problems().toString());
        assertTrue(
                red.problems().stream()
                        .anyMatch(p -> p.startsWith("CHANGED COREJ-SDTM-9004@SDTMIG 3.4/CM")),
                red.problems().toString());

        // planted bad merge 2 — a dropped Exclude: the survivor reaches TF, which no member did
        String general = "  Classes:\n    Include:\n    - \"FINDINGS\"\n  Domains:\n    Exclude:\n"
                + "    - \"BW\"\n    - \"TF\"\n";
        String generic = "not empty(--REASND) and --STAT != \"NOT DONE\"";
        Map<String, JsonNode> cls = corpus(
                rule("COREJ-SDTM-9001", include("BW"),
                        "not empty(BWREASND) and BWSTAT != \"NOT DONE\"", "", "3.4"),
                rule("COREJ-SDTM-9002", general, generic, "", "3.4"));
        Merged ok = merge(cls, "COREJ-SDTM-9001", "COREJ-SDTM-9002");
        Map<String, String> map2 = Map.of("COREJ-SDTM-9002", "COREJ-SDTM-9001");
        assertEquals(List.of(), MergeEquivalenceArm.run(cls, corpus(read(ok.fileText())), map2,
                Set.of(), PerDomainCopyMergeTest::store).problems());
        String dropped = ok.fileText().replace("    - \"TF\"\n", "");
        MergeEquivalenceArm.Verdict red2 = MergeEquivalenceArm.run(cls, corpus(read(dropped)), map2,
                Set.of(), PerDomainCopyMergeTest::store);
        assertEquals(List.of("GAINED COREJ-SDTM-9001@SDTMIG 3.4/TF: no member reached it and no"
                + " widening is listed"), red2.problems());
        assertEquals(List.of(),
                MergeEquivalenceArm.run(cls, corpus(read(dropped)), map2,
                        Set.of("COREJ-SDTM-9001|SDTMIG 3.4|TF"), PerDomainCopyMergeTest::store)
                        .problems(),
                "a listed widening is allowed");
    }


    private static JsonNode read(String aText)
    {
        try
        {
            return AuthoredRuleAssembler.readYamlTree(aText);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    /** RV-MRGa L1 a / d: a lost reach, a dropped leg and an unmapped deletion each red arm 1. */
    @Test
    void armOneRedsALostReachADroppedLegAndAnUnmappedDeletion()
    {
        Map<String, JsonNode> before = corpus(
                rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.3", "3.4"),
                rule("COREJ-SDTM-9002", include("CE"), CE, "", "3.2", "3.3", "3.4"));
        Merged good = merge(before, "COREJ-SDTM-9001", "COREJ-SDTM-9002");
        Map<String, String> map = Map.of("COREJ-SDTM-9002", "COREJ-SDTM-9001");
        // the default Scope (3.3, 3.4) loses MH: MH@3.3 and MH@3.4 are lost
        String lost = good.fileText().replaceFirst(
                "(?s)(Scope:\n  Domains:\n    Include:\n" + "    - \"CE\"\n)    - \"MH\"\n", "$1");
        List<String> red = MergeEquivalenceArm
                .run(before, corpus(read(lost)), map, Set.of(), PerDomainCopyMergeTest::store)
                .problems();
        assertEquals(
                List.of("LOST COREJ-SDTM-9001@SDTMIG 3.3/MH: COREJ-SDTM-9001 does not reach it",
                        "LOST COREJ-SDTM-9001@SDTMIG 3.4/MH: COREJ-SDTM-9001 does not reach it"),
                red);
        // the 3.2 leg dropped: the survivor does not bind a package a member bound
        ObjectNode noLeg = (ObjectNode) read(good.fileText());
        ((ArrayNode) noLeg.path("Standards").path(0).path("Standards")).remove(0);
        List<String> unbound = MergeEquivalenceArm
                .run(before, corpus(noLeg), map, Set.of(), PerDomainCopyMergeTest::store)
                .problems();
        assertEquals(List
                .of("COREJ-SDTM-9001: does not bind SDTMIG 3.2 (member COREJ-SDTM-9002" + " did)"),
                unbound);
        // the deleted member without a map row is compared nowhere — it reds
        List<String> unmapped = MergeEquivalenceArm.run(before, corpus(read(good.fileText())),
                Map.of(), Set.of(), PerDomainCopyMergeTest::store).problems();
        assertTrue(unmapped.stream().anyMatch(p -> p.startsWith("DELETED COREJ-SDTM-9002")),
                unmapped.toString());
    }


    /** RV-MRGa L1 b: a set compared on no pair reds the floor, whatever the other sets did. */
    @Test
    void aSetComparedOnNoPairRedsTheFloorPerSet()
    {
        String relationship = "  Classes:\n    Include:\n    - \"RELATIONSHIP\"\n";
        String generic = "not empty(--REASND)";
        Map<String, JsonNode> before = corpus(rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.4"),
                rule("COREJ-SDTM-9002", include("CE"), CE, "", "3.4"),
                rule("COREJ-SDTM-9003", relationship, generic, "", "3.4"),
                rule("COREJ-SDTM-9004", relationship, generic, "", "3.4"));
        Map<String, JsonNode> after = corpus(
                read(merge(before, "COREJ-SDTM-9001", "COREJ-SDTM-9002").fileText()),
                before.get("COREJ-SDTM-9003"));
        List<String> p = MergeEquivalenceArm
                .run(before, after,
                        Map.of("COREJ-SDTM-9002", "COREJ-SDTM-9001", "COREJ-SDTM-9004",
                                "COREJ-SDTM-9003"),
                        Set.of(), PerDomainCopyMergeTest::store)
                .problems();
        assertEquals(List.of("COREJ-SDTM-9003: no (member × package × dataset) pair compared — the"
                + " arm is blind to this set (reach floor per set)"), p);
    }


    /** RV-MRGa L1 b: the ADaM universe is the engine's structure tokens, device structures too. */
    @Test
    void theAdamUniverseIsTheEnginesStructureTokens()
    {
        assertEquals("SUBJECT LEVEL ANALYSIS DATASET", MergeEquivalenceArm.ADAM.get("ADSL"));
        assertTrue(MergeEquivalenceArm.ADAM.containsValue("MEDICAL DEVICE BASIC DATA STRUCTURE"));
        assertTrue(
                MergeEquivalenceArm.ADAM.containsValue("MEDICAL DEVICE OCCURRENCE DATA STRUCTURE"));
        String device = MergeEquivalenceArm.ADAM.entrySet().stream()
                .filter(e -> e.getValue().equals("MEDICAL DEVICE BASIC DATA STRUCTURE"))
                .map(Map.Entry::getKey).findFirst().orElseThrow();
        Rule bds = adam("  Data_Structures:\n    Include:\n    - \"BASIC DATA STRUCTURE\"\n");
        assertTrue(MergeEquivalenceArm.inScope(bds, device, MergeEquivalenceArm.ADAM.get(device),
                "ADaMIG 1.1"), "a medical-device BDS dataset is a BDS dataset");
        assertFalse(MergeEquivalenceArm.inScope(bds, "ADSL", MergeEquivalenceArm.ADAM.get("ADSL"),
                "ADaMIG 1.1"));
        Rule adsl = adam(
                "  Data_Structures:\n    Include:\n    - \"SUBJECT LEVEL ANALYSIS DATASET\"\n");
        assertTrue(MergeEquivalenceArm.inScope(adsl, "ADSL", MergeEquivalenceArm.ADAM.get("ADSL"),
                "ADaMIG 1.1"), "an ADSL-scoped rule is compared on ADSL");
    }


    /** RV-MRGa L1 c: the other compared fields are compared — a changed one reds arm 1. */
    @Test
    void armOneComparesTheOtherFields()
    {
        String krf = "Outcome:\n  Message: \"The fixture holds.\"\n  Keep_Row_Findings:\n  - \"%s\"\n";
        Map<String, JsonNode> before = corpus(
                withOutcome(rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.4"),
                        krf.formatted("MHSTAT")),
                withOutcome(rule("COREJ-SDTM-9002", include("CE"), CE, "", "3.4"),
                        krf.formatted("CESTAT")));
        Merged good = merge(before, "COREJ-SDTM-9001", "COREJ-SDTM-9002");
        assertTrue(good.fileText().contains("- \"--STAT\""), good.fileText());
        Map<String, String> map = Map.of("COREJ-SDTM-9002", "COREJ-SDTM-9001");
        assertEquals(List.of(), MergeEquivalenceArm.run(before, corpus(read(good.fileText())), map,
                Set.of(), PerDomainCopyMergeTest::store).problems());
        String changed = good.fileText().replace("- \"--STAT\"", "- \"--REASND\"");
        List<String> red = MergeEquivalenceArm
                .run(before, corpus(read(changed)), map, Set.of(), PerDomainCopyMergeTest::store)
                .problems();
        assertEquals(2, red.size(), red.toString());
        assertTrue(red.stream().allMatch(p -> p.startsWith("CHANGED") && p.contains("REASND\"]")),
                red.toString());
    }


    /** RV-MRGb MED-2: the survivor's package scope, read three independent ways, must agree. */
    @Test
    void theCrossCheckRedsAPackageThatShipsAnotherScope(@TempDir Path aDir) throws IOException
    {
        Map<String, JsonNode> before = corpus(
                rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.3", "3.4"),
                rule("COREJ-SDTM-9002", include("CE"), CE, "", "3.2", "3.3", "3.4"));
        JsonNode survivor = read(merge(before, "COREJ-SDTM-9001", "COREJ-SDTM-9002").fileText());
        StandardVersion v32 = new StandardVersion("SDTMIG", "3.2");
        assertEquals(null, MergeEquivalenceArm.crossCheck(survivor, v32, null));
        Files.writeString(aDir.resolve("rules-corej-sdtmig-3-2.json"),
                "{\"rules\":{\"COREJ-SDTM-9001\":{\"Scope\":{\"Domains\":{\"Include\":[\"CE\"]}}}}}");
        assertEquals(null, MergeEquivalenceArm.crossCheck(survivor, v32, aDir));
        Files.writeString(aDir.resolve("rules-corej-sdtmig-3-2.json"),
                "{\"rules\":{\"COREJ-SDTM-9001\":"
                        + "{\"Scope\":{\"Domains\":{\"Include\":[\"CE\",\"MH\"]}}}}}");
        String red = MergeEquivalenceArm.crossCheck(survivor, v32, aDir);
        assertTrue(red != null && red.contains("ships"), String.valueOf(red));
        assertTrue(MergeEquivalenceArm
                .crossCheck(survivor, new StandardVersion("SDTMIG", "3.1.2"), aDir)
                .startsWith("no raw leg"));
    }


    /** RV-MRGb MED-1: one coherent Source list each, never two lists pasted together. */
    @Test
    void theSourceListsAreOneCoherentList()
    {
        List<JsonNode> two = List.of(source("BW", "Findings"),
                source("ALL except BW, TF", "INTERVENTIONS, EVENTS, FINDINGS"));
        assertEquals("ALL except TF", PerDomainCopyMerge.unionDomains(two));
        assertEquals("Interventions, Events, Findings", PerDomainCopyMerge.unionClasses(two));
        List<JsonNode> three = List.of(source("BW", "Findings"), source("TF", "Findings"),
                source("ALL except BW, TF", "INTERVENTIONS, EVENTS, FINDINGS"));
        assertEquals("ALL", PerDomainCopyMerge.unionDomains(three));
        assertEquals("CE, MH", PerDomainCopyMerge
                .unionDomains(List.of(source("MH", "Events"), source("CE", "Events"))));
    }


    /**
     * RV-MRGb MED-1: the decided text replaces the neutralised one, and TEXT-REVIEW flags what
     * speaks for one member — a bare code, one domain's cell wording — unless accepted.
     */
    @Test
    void theDecidedTextReplacesTheNeutralTextAndTextReviewFlagsOneDomainsWording()
        throws IOException
    {
        Map<String, JsonNode> c = corpus(withDescription(
                rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.4"),
                "Raise an error when MHREASND is populated on the MH record.",
                "MHREASND describes why data for a prespecified condition was not collected."),
                rule("COREJ-SDTM-9002", include("CE"), CE, "", "3.4"),
                rule("COREJ-SDTM-9003", include("AE"), CE.replace("CE", "AE"), "", "3.4"));
        Map<String, JsonNode> docs = Map.of("COREJ-SDTM-9001",
                cited("Describes the reason why data for a pre-specified condition"
                        + " was not collected. Used in conjunction with MHSTAT when value is NOT DONE."),
                "COREJ-SDTM-9002",
                cited("Describes the reason clinical event data was not collected."
                        + " Used in conjunction with CESTAT when value is NOT DONE."),
                "COREJ-SDTM-9003",
                cited("Reason not done. Used in conjunction with AESTAT when value"
                        + " is NOT DONE."));
        List<String> ids = List.of("COREJ-SDTM-9001", "COREJ-SDTM-9002", "COREJ-SDTM-9003");
        Merged raw = PerDomainCopyMerge.merge(
                new Request("k", "COREJ-SDTM-9001", ids, "COREJ-SDTM-9001"), c, docs,
                PerDomainCopyMergeTest::store, "test");
        assertTrue(raw.textReview().contains("Description: [MH]"), raw.textReview().toString());
        assertTrue(raw.textReview().stream()
                .anyMatch(r -> r.startsWith("Outcome.Message: one domain's cell wording")
                        && r.contains("prespecified condition") && r.contains("COREJ-SDTM-9001")),
                raw.textReview().toString());
        JsonNode texts = YAML.readTree(
                """
                        Description: "Raise an error when --REASND is populated and --STAT is not 'NOT DONE'."
                        Outcome:
                          Message: "--REASND is populated but --STAT is not 'NOT DONE'."
                        Source:
                          Rationale: "The MH, CE and AE cells read the same."
                        Text_Review_Accepted:
                        - "Source.Rationale: [AE, CE, MH]"
                        - "Source.Rationale: [XX]"
                        """);
        Merged decided = PerDomainCopyMerge.merge(
                new Request("k", "COREJ-SDTM-9001", ids, "COREJ-SDTM-9001", texts), c, docs,
                PerDomainCopyMergeTest::store, "test");
        assertTrue(
                decided.fileText().contains("Raise an error when --REASND is populated and --STAT"),
                decided.fileText());
        assertEquals(List.of("Source.Rationale: [AE, CE, MH]"), decided.textAccepted());
        assertEquals(
                List.of("Text_Review_Accepted names no finding (stale): Source.Rationale: [XX]"),
                decided.textReview());
    }


    /**
     * RV-MRGa NIT: legs are keyed on Name + Substandard + Version (the citation key); a leg's
     * References are ordered by the entry they name, so the catalog generator can reproduce them.
     */
    @Test
    void legsKeyOnTheSubstandardAndReferencesFollowTheEntryId()
    {
        JsonNode a = rule("COREJ-SDTM-9001", include("MH"), MH,
                "    References:\n    - Origin: \"COREJ Conformance Rules\"\n      Rule_Identifier:\n"
                        + "        Id: \"COREJ-SDTM-8000\"\n        Version: \"1\"\n"
                        + "      Version: \"1.0\"\n",
                "3.4");
        JsonNode b = rule("COREJ-SDTM-9002", include("CE"), CE,
                "    References:\n    - Origin: \"COREJ Conformance Rules\"\n      Rule_Identifier:\n"
                        + "        Id: \"COREJ-SDTM-0100\"\n        Version: \"1\"\n"
                        + "      Version: \"1.0\"\n",
                "3.4");
        ArrayNode legs = PerDomainCopyMerge.mergedStandards(List.of(a, b),
                Map.of("SDTMIG 3.4", a.path("Scope")));
        assertEquals("[\"COREJ-SDTM-0100\",\"COREJ-SDTM-8000\"]",
                legs.path(0).path("Standards").path(0).path("References").findValuesAsText("Id")
                        .stream().map(x -> "\"" + x + "\"")
                        .collect(Collectors.joining(",", "[", "]")));
        ((ObjectNode) b.path("Standards").path(0).path("Standards").path(0)).put("Substandard",
                "X");
        ArrayNode split = PerDomainCopyMerge.mergedStandards(List.of(a, b),
                Map.of("SDTMIG 3.4", a.path("Scope")));
        assertEquals(2, split.path(0).path("Standards").size(), split.toString());
    }


    private static JsonNode withOutcome(JsonNode aRule, String aOutcome)
    {
        ObjectNode r = (ObjectNode) aRule;
        r.set("Outcome", read(aOutcome).path("Outcome"));
        return r;
    }


    private static JsonNode withDescription(JsonNode aRule, String aDescription, String aMessage)
    {
        ObjectNode r = (ObjectNode) aRule;
        r.put("Description", aDescription);
        ((ObjectNode) r.path("Outcome")).put("Message", aMessage);
        return r;
    }


    private static JsonNode source(String aDomain, String aClass)
    {
        ObjectNode t = YAML.createObjectNode();
        t.putObject("Source").put("Domain", aDomain).put("Class", aClass);
        return t;
    }


    private static JsonNode cited(String aGuidance)
    {
        ObjectNode d = YAML.createObjectNode();
        d.putObject("Citations").putArray("COREJ|SDTMIG|3.4||X|1").addObject().put("Cited_Guidance",
                aGuidance);
        return d;
    }


    private static Rule adam(String aScope)
    {
        String text = """
                Core:
                  Id: "COREJ-ADAM-9001"
                  Status: "Published"
                  Version: "1"
                Description: "Raise an error when the fixture holds."
                Executability: "Fully Executable"
                Scope:
                %sCheck:
                  expression: >-
                    not empty(STUDYID)
                Outcome:
                  Message: "The fixture holds."
                Standards:
                - Organization: "COREJ"
                  Standards:
                  - Name: "ADaMIG"
                    Version: "1.1"
                """.formatted(aScope);
        AssembledRule a = AuthoredRuleAssembler.assemble(text, null, List.of(),
                new StandardVersion("ADaMIG", "1.1"));
        assertFalse(a.hasErrors(), a.toString());
        return a.rule();
    }
}
