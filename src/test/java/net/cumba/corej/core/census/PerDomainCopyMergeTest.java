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
import net.cumba.corej.core.SuppressFBWarnings;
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

    /** A store stand-in: every package defines eight domains with their classes. */
    private static final Library LIB = new Library()
    {

        private final Map<String, String> classes = Map.of("AE", "EVENTS", "CE", "EVENTS", "MH",
                "EVENTS", "CM", "INTERVENTIONS", "DM", "SPECIAL PURPOSE", "FA", "FINDINGS ABOUT",
                "BW", "FINDINGS", "TF", "FINDINGS");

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
    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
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


    /**
     * A3-FIN2: class membership is the engine's — a {@code FINDINGS} class scope reaches a
     * {@code FINDINGS ABOUT} dataset ({@code ScopeMatcher.describeClassMismatch}), so a Findings
     * About member joins a Findings class union exactly (its domain leaves the Exclude list) and
     * the union needs no added class; a {@code FINDINGS ABOUT} class scope does not reach a
     * Findings domain, so that union is still refused.
     */
    @Test
    void aFindingsAboutMemberJoinsAFindingsClassUnionAsTheEngineMatchesIt()
    {
        String general = "  Classes:\n    Include:\n    - \"FINDINGS\"\n  Domains:\n    Exclude:\n"
                + "    - \"FA\"\n    - \"TF\"\n";
        String generic = "not empty(--REASND) and --STAT != \"NOT DONE\"";
        Map<String, JsonNode> c = corpus(
                rule("COREJ-SDTM-9001", include("FA"),
                        "not empty(FAREASND) and FASTAT != \"NOT DONE\"", "", "3.4"),
                rule("COREJ-SDTM-9002", general, generic, "", "3.4"));
        Merged m = merge(c, "COREJ-SDTM-9001", "COREJ-SDTM-9002");
        assertEquals(
                "{\"Classes\":{\"Include\":[\"FINDINGS\"]},\"Domains\":{\"Exclude\":[\"TF\"]}}",
                m.legScopes().get("SDTMIG 3.4").toString());

        Map<String, JsonNode> reverse = corpus(
                rule("COREJ-SDTM-9001", include("BW"),
                        "not empty(BWREASND) and BWSTAT != \"NOT DONE\"", "", "3.4"),
                rule("COREJ-SDTM-9002", "  Classes:\n    Include:\n    - \"FINDINGS ABOUT\"\n",
                        generic, "", "3.4"));
        Refusal r = assertThrows(Refusal.class,
                () -> merge(reverse, "COREJ-SDTM-9001", "COREJ-SDTM-9002"));
        assertTrue(r.getMessage().contains("BW (class FINDINGS on our store)"), r.getMessage());
    }


    /**
     * A3-FIN2 (7.2 arm 1 on the full apply: COREJ-SDTM-0998 / 0999): a set whose members all have
     * the survivor's one domain keeps the survivor's own spelling — the neutral form turned
     * {@code upper(varname()) == "PRDECOD"} (a string at a non-name slot) into {@code "--DECOD"},
     * which no specialisation resolves, so the merged rule went silent on PR. A set of several
     * domains is neutralised as before.
     */
    @Test
    void aOneDomainSetKeepsItsOwnSpellingInTheCheck()
    {
        String check = "upper(varname()) == \"MHDECOD\" and not empty(MHDECOD)";
        Map<String, JsonNode> c = corpus(rule("COREJ-SDTM-9001", include("MH"), check, "", "3.4"),
                rule("COREJ-SDTM-9002", include("MH"), check, "", "3.2", "3.3"));
        Merged m = merge(c, "COREJ-SDTM-9001", "COREJ-SDTM-9002");
        assertTrue(m.fileText().contains("upper(varname()) == \\\"MHDECOD\\\"")
                || m.fileText().contains("upper(varname()) == \"MHDECOD\""), m.fileText());
        assertFalse(m.fileText().contains("\"--DECOD"), m.fileText());

        Merged two = merge(
                corpus(rule("COREJ-SDTM-9001", include("CE"), CE, "", "3.4"),
                        rule("COREJ-SDTM-9002", include("MH"), MH, "", "3.4")),
                "COREJ-SDTM-9001", "COREJ-SDTM-9002");
        assertTrue(two.fileText().contains("--REASND"), two.fileText());
    }


    /**
     * A3-FIN: a union the tool cannot form (a member domain outside the general member's class
     * scope, several general scopes) is decided by hand per package — the texts file's
     * {@code Scope_Union} — and its reach is the 7.2 arms' to prove; a package without a decided
     * scope is still refused, and a decided package no member binds is refused.
     */
    @Test
    void aUnionTheToolCannotFormIsTheDecidedScopeOfItsPackage()
    {
        String general = "  Classes:\n    Include:\n    - \"FINDINGS\"\n  Domains:\n    Exclude:\n"
                + "    - \"BW\"\n    - \"TF\"\n";
        Map<String, JsonNode> c = corpus(
                rule("COREJ-SDTM-9001", include("DM"),
                        "not empty(DMREASND) and DMSTAT != \"NOT DONE\"", "", "3.3", "3.4"),
                rule("COREJ-SDTM-9002", general, "not empty(--REASND) and --STAT != \"NOT DONE\"",
                        "", "3.3", "3.4"));
        JsonNode scope = read("Classes:\n  Include:\n  - \"FINDINGS\"\n  - \"SPECIAL PURPOSE\"\n"
                + "Domains:\n  Exclude:\n  - \"BW\"\n  - \"CO\"\n  - \"SE\"\n  - \"SM\"\n  - \"SV\"\n"
                + "  - \"TF\"\n");
        ObjectNode texts = YAML.createObjectNode();
        ObjectNode decided = texts.putObject("Scope_Union");
        decided.set("SDTMIG 3.4", scope.deepCopy());
        Request req = new Request("COREJ-SDTM:COREJ-SDTM-9001", "COREJ-SDTM-9001",
                List.of("COREJ-SDTM-9001", "COREJ-SDTM-9002"), "COREJ-SDTM-9001", texts);
        Refusal r = assertThrows(Refusal.class,
                () -> PerDomainCopyMerge.merge(req, c, PerDomainCopyMergeTest::store, "test"));
        assertTrue(r.getMessage().startsWith("SDTMIG 3.3: DM"),
                "a package without a decided scope is still the tool's: " + r.getMessage());

        decided.set("SDTMIG 3.3", scope.deepCopy());
        Merged m = PerDomainCopyMerge.merge(req, c, PerDomainCopyMergeTest::store, "test");
        assertEquals(scope.toString(), m.legScopes().get("SDTMIG 3.3").toString());
        assertEquals(scope.toString(), m.legScopes().get("SDTMIG 3.4").toString());

        decided.set("SDTMIG 3.2", scope.deepCopy());
        Refusal stale = assertThrows(Refusal.class,
                () -> PerDomainCopyMerge.merge(req, c, PerDomainCopyMergeTest::store, "test"));
        assertEquals("Scope_Union names SDTMIG 3.2, which no member binds", stale.getMessage());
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


    /**
     * A5-2's instrument gap: a survivor merged later itself (W1's chain 7220 → 0469 → 0379) is
     * followed to the id the after corpus authors — every member of the chain is compared with the
     * terminal survivor, and the middle id is not reported as a survivor gone from the after
     * corpus; a cycle in the map does not loop.
     */
    @Test
    void armOneFollowsAChainedSurvivorToTheAuthoredId()
    {
        Map<String, JsonNode> before = corpus(
                rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.3", "3.4"),
                rule("COREJ-SDTM-9002", include("CE"), CE, "", "3.2", "3.3", "3.4"));
        // 9002 merged into 9001, then 9001 itself into 9005: the after corpus authors 9005 only
        String terminal = merge(before, "COREJ-SDTM-9001", "COREJ-SDTM-9002").fileText()
                .replace("COREJ-SDTM-9001", "COREJ-SDTM-9005");
        Map<String, String> chain = Map.of("COREJ-SDTM-9002", "COREJ-SDTM-9001", "COREJ-SDTM-9001",
                "COREJ-SDTM-9005");
        MergeEquivalenceArm.Verdict v = MergeEquivalenceArm.run(before, corpus(read(terminal)),
                chain, Set.of(), PerDomainCopyMergeTest::store);
        assertEquals(List.of(), v.problems());
        assertEquals(5, v.pairs(), "MH@3.3, MH@3.4, CE@3.2, CE@3.3, CE@3.4 against 9005");

        // a cycle that never reaches an authored id ends, and reds as a survivor that is gone
        Map<String, String> cycle = Map.of("COREJ-SDTM-9002", "COREJ-SDTM-9003", "COREJ-SDTM-9003",
                "COREJ-SDTM-9002", "COREJ-SDTM-9001", "COREJ-SDTM-9005");
        List<String> looped = MergeEquivalenceArm
                .run(before, corpus(read(terminal)), cycle, Set.of(), PerDomainCopyMergeTest::store)
                .problems();
        assertTrue(
                looped.stream()
                        .anyMatch(p -> p.endsWith("the survivor is not in the after corpus")),
                looped.toString());
    }


    /**
     * FX-A: a hand fold ({@code class} FOLD) is no copy merge — the map leaves it out (and hands it
     * to the caller), so neither arm compares the folded rule with its survivor; a map without the
     * {@code class} column folds nothing.
     */
    @Test
    void aHandFoldRowIsNotAMergeRow(@TempDir Path aDir) throws IOException
    {
        Path tsv = aDir.resolve("merged-rule-ids.tsv");
        Files.writeString(tsv, "# a comment\nold_id\tsurvivor_id\tfamily\tset_key\tclass\n"
                + "COREJ-SDTM-9002\tCOREJ-SDTM-9001\tCOREJ-SDTM\tCOREJ-SDTM:COREJ-SDTM-9001\tUNION\n"
                + "COREJ-ADAM-0275\tCOREJ-ADAM-0309\tCOREJ-ADAM\tFOLD:COREJ-ADAM-0309\tFOLD\n");
        Map<String, String> folds = new TreeMap<>();
        assertEquals(Map.of("COREJ-SDTM-9002", "COREJ-SDTM-9001"),
                MergeEquivalenceArm.mapRows(tsv, folds));
        assertEquals(Map.of("COREJ-ADAM-0275", "COREJ-ADAM-0309"), folds);
        assertEquals(Map.of("COREJ-SDTM-9002", "COREJ-SDTM-9001"),
                MergeEquivalenceArm.mapRows(tsv));
        Path plain = aDir.resolve("plain.tsv");
        Files.writeString(plain, "old_id\tsurvivor_id\nCOREJ-ADAM-0275\tCOREJ-ADAM-0309\n");
        assertEquals(Map.of("COREJ-ADAM-0275", "COREJ-ADAM-0309"),
                MergeEquivalenceArm.mapRows(plain, folds));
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
    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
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
     * A3-FIN4: a Source list no member carries stays absent - the union of nothing is no list, and
     * an empty {@code Class: ""} / {@code Domain: ""} written into the survivor is a field none of
     * its members had (41 survivors of the A3 dry run: 12 SDTM without a class list, 29 ADaM
     * without a domain list), which the catalog generator then has to reproduce from nothing.
     */
    @Test
    void aSourceListNoMemberCarriesStaysAbsent() throws IOException
    {
        ObjectNode a = (ObjectNode) rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.4");
        a.putObject("Source").put("Domain", "MH").put("Variable", "MHSTAT");
        ObjectNode b = (ObjectNode) rule("COREJ-SDTM-9002", include("CE"), CE, "", "3.4");
        b.putObject("Source").put("Domain", "CE").put("Variable", "CESTAT");
        JsonNode back = AuthoredRuleAssembler
                .readYamlTree(merge(corpus(a, b), "COREJ-SDTM-9001", "COREJ-SDTM-9002").fileText());
        assertEquals("CE, MH", back.path("Source").path("Domain").asText());
        assertFalse(back.path("Source").has("Class"),
                "no member carries a class list: " + back.path("Source"));
        ObjectNode c = (ObjectNode) rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.4");
        c.putObject("Source").put("Class", "Events");
        ObjectNode d = (ObjectNode) rule("COREJ-SDTM-9002", include("CE"), CE, "", "3.4");
        d.putObject("Source").put("Class", "EVENTS");
        JsonNode back2 = AuthoredRuleAssembler
                .readYamlTree(merge(corpus(c, d), "COREJ-SDTM-9001", "COREJ-SDTM-9002").fileText());
        assertEquals("Events", back2.path("Source").path("Class").asText());
        assertFalse(back2.path("Source").has("Domain"),
                "no member carries a domain list: " + back2.path("Source"));
    }


    /** A3-FIN4: a Source key the merge adds lands in the generator's order, never appended. */
    @Test
    void aSourceKeyTheMergeAddsLandsInTheGeneratorsOrder() throws IOException
    {
        ObjectNode a = (ObjectNode) rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.4");
        a.putObject("Source").put("Domain", "MH").put("Plain_Text", "p").put("Severity", "s");
        ObjectNode b = (ObjectNode) rule("COREJ-SDTM-9002", include("CE"), CE, "", "3.4");
        b.putObject("Source").put("Domain", "CE").put("Plain_Text", "p").put("Severity", "s");
        ObjectNode texts = YAML.createObjectNode();
        texts.putObject("Source").put("Variable", "--STAT");
        Merged m = PerDomainCopyMerge.merge(new Request("COREJ-SDTM:COREJ-SDTM-9001",
                "COREJ-SDTM-9001", List.of("COREJ-SDTM-9001", "COREJ-SDTM-9002"), "COREJ-SDTM-9001",
                texts, "UNION"), corpus(a, b), PerDomainCopyMergeTest::store, "test");
        JsonNode back = AuthoredRuleAssembler.readYamlTree(m.fileText());
        List<String> keys = new java.util.ArrayList<>();
        back.path("Source").fieldNames().forEachRemaining(keys::add);
        assertEquals("[Domain, Variable, Plain_Text, Severity]", keys.toString(),
                "the decided Variable is written in the generator's order, not appended");
    }


    /**
     * RFI-C9a (meta {@code PLAN-cleanup-rule-files-internal-references}): the merge carries no
     * {@code Source.Rationale} - neither the {@code message_from} member's nor a decided text's.
     * The hand-written rationale lives in the private rule catalog; a rule file carrying it reds
     * {@code RuleFilesInternalReferenceGuardTest} (arm C).
     */
    @Test
    void theMergeCarriesNoRationale() throws IOException
    {
        ObjectNode a = (ObjectNode) rule("COREJ-SDTM-9001", include("MH"), MH, "", "3.4");
        a.putObject("Source").put("Domain", "MH").put("Plain_Text", "p");
        ObjectNode b = (ObjectNode) rule("COREJ-SDTM-9002", include("CE"), CE, "", "3.4");
        b.putObject("Source").put("Domain", "CE").put("Plain_Text", "p").put("Rationale",
                "a member's rationale");
        ObjectNode texts = YAML.createObjectNode();
        texts.putObject("Source").put("Rationale", "a decided rationale");
        Merged m = PerDomainCopyMerge.merge(new Request("COREJ-SDTM:COREJ-SDTM-9001",
                "COREJ-SDTM-9001", List.of("COREJ-SDTM-9001", "COREJ-SDTM-9002"), "COREJ-SDTM-9002",
                texts, "UNION"), corpus(a, b), PerDomainCopyMergeTest::store, "test");
        JsonNode back = AuthoredRuleAssembler.readYamlTree(m.fileText());
        assertFalse(back.path("Source").has("Rationale"), m.fileText());
        assertEquals("p", back.path("Source").path("Plain_Text").asText(), m.fileText());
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
                          Plain_Text: "The MH, CE and AE cells read the same."
                        Text_Review_Accepted:
                        - "Source.Plain_Text: [AE, CE, MH]"
                        - "Source.Plain_Text: [XX]"
                        """);
        Merged decided = PerDomainCopyMerge.merge(
                new Request("k", "COREJ-SDTM-9001", ids, "COREJ-SDTM-9001", texts), c, docs,
                PerDomainCopyMergeTest::store, "test");
        assertTrue(
                decided.fileText().contains("Raise an error when --REASND is populated and --STAT"),
                decided.fileText());
        assertEquals(List.of("Source.Plain_Text: [AE, CE, MH]"), decided.textAccepted());
        assertEquals(
                List.of("Text_Review_Accepted names no finding (stale): Source.Plain_Text: [XX]"),
                decided.textReview());
    }


    /**
     * A3-FIN2 (fix LOW): the text neutraliser rewrites a member's domain-prefixed name, never the
     * start of a rule id that happens to begin with the member's domain code — a CO member's
     * {@code COREJ-SEND-0961} or {@code CORE-000123} became {@code --REJ-SEND-0961} /
     * {@code --RE-000123}, an id no TEXT-REVIEW could recognise any more. A name followed by a
     * hyphen and another name is still neutralised.
     */
    @Test
    void theNeutralTextKeepsARuleIdThatStartsWithTheDomainCode()
    {
        assertEquals("The COREJ-SEND-0961 shape (CORE-000123); --SEQ repeats.", PerDomainCopyMerge
                .neutral("The COREJ-SEND-0961 shape (CORE-000123); COSEQ repeats.", "CO"));
        assertEquals("--STDTC-AEENDTC and --STDTC.",
                PerDomainCopyMerge.neutral("AESTDTC-AEENDTC and AESTDTC.", "AE"));
    }


    /**
     * CL-A3 LOW-4: the name of a dataset the SDTM Model names is no variable name of the member
     * whose domain code it starts with — {@code SUPPAE} of an SU member stays {@code SUPPAE}
     * (PROSE_WORDS held only SUPPQUAL and SUPP, so it read {@code --PPAE}), and so does
     * {@code APRELSUB} next to an AP-prefixed name; the member's own names are still neutralised
     * ({@code SUPRESP}, SU's pre-specified flag, is no SUPP dataset).
     */
    @Test
    void theNeutralTextKeepsTheNameOfADatasetTheModelNames()
    {
        assertEquals("--TRT and --PRESP are in SUPPAE and SUPPQUAL.",
                PerDomainCopyMerge.neutral("SUTRT and SUPRESP are in SUPPAE and SUPPQUAL.", "SU"));
        assertEquals("--SEQ is not linked by APRELSUB.",
                PerDomainCopyMerge.neutral("APSEQ is not linked by APRELSUB.", "AP"));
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


    /**
     * A3-PREP (A3-SDTM / A3-SEND / A3-CDASH: the near-copy ALIGN, R3 ALIGN and REWRITE arms): a
     * member's field takes another member's value re-prefixed to its own domain, a JSON null
     * removes a field (a severity ALIGN to Error), and the edited pair is then ONE census set.
     */
    @Test
    void anEditTakesAnotherMembersFieldAtItsOwnDomain()
    {
        JsonNode mh = rule("COREJ-SDTM-9901", include("MH"), MH, "", "3.4");
        ((ObjectNode) mh).set("Requirements", read("Variables:\n  All:\n  - \"MHREASND\"\n"));
        JsonNode ce = rule("COREJ-SDTM-9902", include("CE"), CE, "", "3.4");
        ((ObjectNode) ce).put("Severity", "Warning");
        Map<String, JsonNode> c = corpus(mh, ce);
        String edited = PerDomainCopyMerge.edit("COREJ-SDTM-9902",
                List.of(new PerDomainCopyMerge.Edit("COREJ-SDTM-9902", List.of("Requirements"),
                        null, "COREJ-SDTM-9901"),
                        new PerDomainCopyMerge.Edit("COREJ-SDTM-9902", List.of("Severity"),
                                com.fasterxml.jackson.databind.node.NullNode.getInstance(), null)),
                c);
        assertTrue(edited.contains("- \"CEREASND\""), edited);
        assertFalse(edited.contains("Severity:"), edited);
        assertTrue(
                PerDomainCopyCensus.census(c).sets().stream()
                        .noneMatch(x -> x.setClass() == PerDomainCopyCensus.SetClass.UNION),
                "the unedited pair is no UNION set: " + PerDomainCopyCensus.census(c).sets());
        Map<String, JsonNode> after = new TreeMap<>(c);
        after.put("COREJ-SDTM-9902", read(edited));
        assertEquals(List.of(PerDomainCopyCensus.SetClass.UNION), PerDomainCopyCensus.census(after)
                .sets().stream().map(PerDomainCopyCensus.CopySet::setClass).toList());
        assertThrows(PerDomainCopyMerge.Refusal.class,
                () -> PerDomainCopyMerge
                        .edit("COREJ-SDTM-9902",
                                List.of(new PerDomainCopyMerge.Edit("COREJ-SDTM-9902",
                                        List.of("Nope"), null, "COREJ-SDTM-9901")),
                                c),
                "a field the source member lacks");
    }


    /**
     * A3-FIN5: one dataset scope shared by every member keeps the members' written axis order. The
     * axes were collected in {@code SCOPE_COMBINE}'s iteration order - a {@code Set.of}, whose
     * order is drawn per JVM - so 3404, 7009, 7167, SEND 1217 and 3907 came back Classes-first in
     * one dry run and Domains-first in the next (the canonicaliser keeps a Scope's axes as
     * written).
     */
    @Test
    void aSharedScopeKeepsTheMembersWrittenAxisOrder()
    {
        for (String text : List.of(
                "Domains:\n  Exclude:\n  - \"FA\"\nClasses:\n  Include:\n  - \"FINDINGS\"\n",
                "Classes:\n  Include:\n  - \"FINDINGS\"\nDomains:\n  Exclude:\n  - \"FA\"\n"))
        {
            JsonNode s = read(text);
            assertEquals(s.toString(),
                    PerDomainCopyMerge
                            .unionScope("SDTMIG 3.4", List.of(s, s), PerDomainCopyMergeTest::store)
                            .toString(),
                    text);
        }
    }


    /**
     * A3-PREP (A3-SDTM / A3-SEND / A3-ADAM): the union arms the A1 applier refused — every domain
     * back (a general "ALL except" member beside the per-domain members of its exclusions) is the
     * sole marker {@code Include: ["ALL"]}; one dataset scope shared by every member is that scope;
     * an ADaM union of {@code Data_Structures} Includes is their union.
     */
    @Test
    void theUnionSpellsEveryDomainOneSharedScopeAndAStructureUnion()
    {
        JsonNode all = PerDomainCopyMerge
                .unionScope("SDTMIG 3.4",
                        List.of(read("Domains:\n  Exclude:\n  - \"DM\"\n"),
                                read("Domains:\n  Include:\n  - \"DM\"\n")),
                        PerDomainCopyMergeTest::store);
        assertEquals("{\"Domains\":{\"Include\":[\"ALL\"]}}", all.toString());
        JsonNode same = read(
                "Data_Structures:\n  Include:\n  - \"BDS\"\n  Exclude:\n  - \"MDBDS\"\n");
        assertEquals(same, PerDomainCopyMerge.unionScope("ADaMIG 1.3", List.of(same, same),
                PerDomainCopyMergeTest::store));
        JsonNode ds = PerDomainCopyMerge.unionScope("ADaMIG 1.3",
                List.of(read("Data_Structures:\n  Include:\n  - \"OCCDS\"\n"),
                        read("Data_Structures:\n  Include:\n  - \"BDS\"\n")),
                PerDomainCopyMergeTest::store);
        assertEquals("{\"Data_Structures\":{\"Include\":[\"BDS\",\"OCCDS\"]}}", ds.toString());
        JsonNode sub = PerDomainCopyMerge.unionScope("ADaMIG 1.2", List.of(read(
                "Data_Structures:\n  Include:\n  - \"BDS\"\nSubclasses:\n  Include:\n  - \"TTE\"\n"),
                read("Data_Structures:\n  Include:\n  - \"BDS\"\nSubclasses:\n  Include:\n  - \"NCA\"\n")),
                PerDomainCopyMergeTest::store);
        assertEquals(
                "{\"Data_Structures\":{\"Include\":[\"BDS\"]},\"Subclasses\":{\"Include\":[\"NCA\",\"TTE\"]}}",
                LegScopesSorted.of(sub));
        JsonNode excl = PerDomainCopyMerge.unionScope("SDTMIG 3.3",
                List.of(read("Domains:\n  Exclude:\n  - \"AG\"\n  - \"CM\"\n"),
                        read("Domains:\n  Exclude:\n  - \"CM\"\n  - \"EX\"\n")),
                PerDomainCopyMergeTest::store);
        assertEquals("{\"Domains\":{\"Exclude\":[\"CM\"]}}", excl.toString());
    }

    /** Sorted JSON text of a scope (axis order free). */
    private static final class LegScopesSorted
    {

        static String of(JsonNode aNode)
        {
            return net.cumba.corej.core.LegScopes.sortedText(aNode);
        }
    }

    /** A3-PREP: a decided map class (ALIGN / REWRITE) reaches the merge record's rows (MD-10). */
    @Test
    void theMapRowsCarryTheDecidedClass()
    {
        Map<String, JsonNode> c = corpus(rule("COREJ-SDTM-9901", include("MH"), MH, "", "3.4"),
                rule("COREJ-SDTM-9902", include("CE"), CE, "", "3.4"));
        Merged m = PerDomainCopyMerge.merge(new PerDomainCopyMerge.Request("K", "COREJ-SDTM-9901",
                List.of("COREJ-SDTM-9901", "COREJ-SDTM-9902"), "COREJ-SDTM-9901", null, "ALIGN"), c,
                PerDomainCopyMergeTest::store, "r");
        assertEquals("ALIGN", m.mapRows().get(0).get(7));
    }


    /**
     * A3-ADAM F1: ADaM classes stay one {@code ; } list in the members' order, and a text naming
     * one member's structure is TEXT-REVIEW.
     */
    @Test
    void adamClassesAndStructureWordsAreAdamShaped()
    {
        JsonNode a = read("Source:\n  Class: \"BASIC DATA STRUCTURE\"\n");
        JsonNode b = read(
                "Source:\n  Class: \"OCCURRENCE DATA STRUCTURE; BASIC DATA STRUCTURE\"\n");
        assertEquals("BASIC DATA STRUCTURE; OCCURRENCE DATA STRUCTURE",
                PerDomainCopyMerge.unionAdamClasses(List.of(a, b)));
        JsonNode bds = read("Scope:\n  Data_Structures:\n    Include:\n    - \"BDS\"\n");
        JsonNode occds = read("Scope:\n  Data_Structures:\n    Include:\n    - \"OCCDS\"\n");
        JsonNode survivor = read(
                "Description: \"Raise an error when a BDS dataset lacks PARAMCD.\"\n"
                        + "Source:\n  Class: \"BASIC DATA STRUCTURE\"\n");
        List<String> review = PerDomainCopyMerge.textReview(survivor, List.of(bds, occds),
                List.of("COREJ-ADAM-9901", "COREJ-ADAM-9902"));
        assertEquals(List.of("Description: [BDS]"), review);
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


    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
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


    /**
     * RV-A3b HIGH-1: a one-domain set keeps the survivor's own spelling in the Check, so its text
     * fields stay as written too — the report resolves a {@code --X} message token only where the
     * specialised Check read that template, and a literal-spelled Check reads none, so a
     * neutralised {@code --TRT} would print verbatim (SDTM 0469 / 0470 / 0379 / 0998). A set of two
     * domains still takes the neutral text.
     */
    @Test
    void aOneDomainSetKeepsItsTextAsWritten()
    {
        String check = "not empty(EXTRT) and EXTRT == \"X\"";
        JsonNode a = rule("COREJ-SDTM-9001", include("EX"), check, "", "3.4");
        JsonNode b = rule("COREJ-SDTM-9002", include("EX"), check, "", "3.2", "3.3");
        ((ObjectNode) a).put("Description",
                "Raise an error when EXTRT holds a dose and EXDOSE is empty.");
        ((ObjectNode) a.get("Outcome")).put("Message",
                "EXTRT contains a dose strength; see EXDOSE.");
        Merged m = merge(corpus(a, b), "COREJ-SDTM-9001", "COREJ-SDTM-9002");
        assertTrue(m.fileText().contains("EXTRT contains a dose strength; see EXDOSE."),
                m.fileText());
        assertTrue(m.fileText().contains("when EXTRT holds a dose and EXDOSE is empty"),
                m.fileText());
        assertFalse(m.fileText().contains("--TRT"), m.fileText());

        JsonNode c = rule("COREJ-SDTM-9001", include("CE"), CE, "", "3.4");
        ((ObjectNode) c.get("Outcome")).put("Message", "CEREASND is set while CESTAT is empty.");
        Merged two = merge(corpus(c, rule("COREJ-SDTM-9002", include("MH"), MH, "", "3.4")),
                "COREJ-SDTM-9001", "COREJ-SDTM-9002");
        assertTrue(two.fileText().contains("--REASND is set while --STAT is empty."),
                two.fileText());
    }


    /**
     * RV-A3b L2: the text neutraliser rewrites a member's variable name, never a prose word that
     * merely starts with the domain code — the standard ({@code SENDIG}@SE), the product
     * ({@code COREJ}@CO), the supplemental dataset ({@code SUPPQUAL}@SU).
     */
    @Test
    void theNeutralTextKeepsAProseWordThatStartsWithTheDomainCode()
    {
        assertEquals("--TESTCD per SENDIG 3.1 and SEND.",
                PerDomainCopyMerge.neutral("SETESTCD per SENDIG 3.1 and SEND.", "SE"));
        assertEquals("the COREJ rule reads --SEQ",
                PerDomainCopyMerge.neutral("the COREJ rule reads COSEQ", "CO"));
        assertEquals("SUPPQUAL holds --QNAM",
                PerDomainCopyMerge.neutral("SUPPQUAL holds SUQNAM", "SU"));
    }
}
