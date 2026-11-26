package net.cumba.corej.core.census;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.census.PerDomainCopyCensus.Census;
import net.cumba.corej.core.census.PerDomainCopyCensus.CopySet;
import net.cumba.corej.core.census.PerDomainCopyCensus.SetClass;
import net.cumba.corej.core.census.ReachClassifier.Leg;
import net.cumba.corej.core.census.ReachClassifier.Library;
import net.cumba.corej.core.census.ReachClassifier.Reach;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The reach classifier (meta {@code PLAN-bugfix-corej-rule-per-domain-copies} 3.4): INERT only on
 * the store's reading, a general leg LIVE unless GROUNDED — on synthetic tables, and on the real
 * SDTM pilot against our metadata store.
 */
class ReachClassifierTest
{

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    /**
     * A synthetic library: SDTMIG 3.3 lacks XX; BW carries BWREASND; the Findings table --REASND.
     */
    private static Library lib(boolean aKnown, Set<String> aDomains, Map<String, Set<String>> aVars,
            Set<String> aFindingsTable)
    {
        return new Library()
        {

            @Override
            public boolean known()
            {
                return aKnown;
            }


            @Override
            public boolean defines(String aDomain)
            {
                return aDomains.contains(aDomain);
            }


            @Override
            public Set<String> variables(String aDomain)
            {
                return aVars.getOrDefault(aDomain, Set.of());
            }


            @Override
            public @Nullable String classOf(String aDomain)
            {
                return "Findings";
            }


            @Override
            public Set<String> classVariables(String aClass)
            {
                return aFindingsTable;
            }
        };
    }


    @Test
    void aDomainLegIsInertOnlyOnTheStoresReading()
    {
        Library l = lib(true, Set.of("BW", "CL"), Map.of("BW", Set.of("BWREASND")),
                Set.of("--STAT"));
        assertEquals(
                Reach.LIVE, ReachClassifier
                        .classifyDomainLeg("k", "SDTMIG 3.3", "BW", List.of("BWREASND"), l).reach(),
                "domain and variable exist");
        assertEquals(
                Reach.INERT, ReachClassifier
                        .classifyDomainLeg("k", "SDTMIG 3.3", "XX", List.of("XXREASND"), l).reach(),
                "the domain is absent at the version");
        assertEquals(
                Reach.INERT, ReachClassifier
                        .classifyDomainLeg("k", "SDTMIG 3.3", "CL", List.of("CLREASND"), l).reach(),
                "neither the IG table nor the class table");
        Library classHasIt = lib(true, Set.of("CL"), Map.of(), Set.of("--REASND"));
        assertEquals(Reach.LIVE,
                ReachClassifier
                        .classifyDomainLeg("k", "SDTMIG 3.3", "CL", List.of("CLREASND"), classHasIt)
                        .reach(),
                "a permissible class variable a sponsor may add: live");
        assertEquals(Reach.LIVE,
                ReachClassifier.classifyDomainLeg("k", "SDTMIG 3.3", "CL", List.of(), l).reach(),
                "no Requirements: INERT only where the domain is absent");
        assertEquals(Reach.LIVE,
                ReachClassifier.classifyDomainLeg("k", "SDTMIG 3.3", "XX", List.of(),
                        lib(false, Set.of(), Map.of(), Set.of())).reach(),
                "no store product: INERT cannot be shown");
    }


    private static JsonNode rule(String aId, String aScope, String aCheck, String... aVersions)
    {
        StringBuilder legs = new StringBuilder();
        for (String v : aVersions)
        {
            legs.append("  - Name: \"SDTMIG\"\n    Version: \"").append(v).append("\"\n");
        }
        try
        {
            return YAML.readTree("""
                    Core:
                      Id: "%s"
                      Status: "Published"
                      Version: "1"
                    Description: "Raise an error when the fixture holds."
                    Executability: "Fully Executable"
                    Scope:
                    %sRequirements:
                      Variables:
                        All:
                        - "--REASND"
                    Check:
                      expression: >-
                        %s
                    Outcome:
                      Message: "The fixture holds."
                    Standards:
                    - Organization: "COREJ"
                      Standards:
                    %s""".formatted(aId, aScope, aCheck, legs));
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    private static String domains(String aDomain)
    {
        return "  Domains:\n    Include:\n    - \"" + aDomain + "\"\n";
    }


    @Test
    void theSingleScopeUnionGainsTheMissingVersions()
    {
        JsonNode bw = rule("COREJ-SDTM-9901", domains("BW"), "not empty(--REASND)", "3.4");
        JsonNode cl = rule("COREJ-SDTM-9902", domains("CL"), "not empty(--REASND)", "3.3", "3.4");
        Map<String, JsonNode> rules = new TreeMap<>(
                Map.of("COREJ-SDTM-9901", bw, "COREJ-SDTM-9902", cl));
        Census c = PerDomainCopyCensus.census(rules);
        CopySet set = c.sets().getFirst();
        assertEquals(SetClass.UNION, set.setClass(), c.toString());
        Function<String, Library> libs = _ -> lib(true, Set.of("BW", "CL"),
                Map.of("BW", Set.of("BWREASND")), Set.of());
        List<Leg> gained = ReachClassifier.gainedUnderSingleScopeUnion(set, rules, libs, Map.of());
        assertEquals(1, gained.size(), gained.toString());
        assertEquals("SDTMIG 3.3", gained.getFirst().pkg());
        assertEquals("BW", gained.getFirst().dataset());
        assertEquals(Reach.LIVE, gained.getFirst().reach());
    }


    @Test
    void aGeneralLegIsLiveUnlessGrounded()
    {
        String cls = "  Classes:\n    Include:\n    - \"FINDINGS\"\n";
        JsonNode general = rule("COREJ-SDTM-9901", cls, "not empty(--REASND)", "3.4");
        JsonNode bw = rule("COREJ-SDTM-9902", domains("BW"), "not empty(--REASND)", "3.3");
        Map<String, JsonNode> rules = new TreeMap<>(
                Map.of("COREJ-SDTM-9901", general, "COREJ-SDTM-9902", bw));
        CopySet set = PerDomainCopyCensus.census(rules).sets().getFirst();
        Function<String, Library> libs = _ -> lib(true, Set.of("BW"), Map.of(), Set.of());
        Leg carried = ReachClassifier.gainedUnderSingleScopeUnion(set, rules, libs, Map.of())
                .stream().filter(Leg::general).findFirst().orElseThrow();
        assertEquals(Reach.LIVE, carried.reach(), carried.toString());
        Leg grounded = ReachClassifier
                .gainedUnderSingleScopeUnion(set, rules, libs,
                        Map.of(set.key() + "|SDTMIG 3.3|" + carried.dataset(),
                                "SDTM v2.0 Findings table"))
                .stream().filter(Leg::general).findFirst().orElseThrow();
        assertEquals(Reach.GROUNDED, grounded.reach());
    }


    /**
     * The real pilot against our metadata store: a single-Scope union would carry MH to SDTMIG 3.2
     * — the leg the plan keeps out (0153's Rationale) — which the store cannot call INERT.
     */
    @Test
    void theSdtmPilotOnTheStore() throws IOException
    {
        Map<String, JsonNode> rules = PerDomainCopyCensus.readCorpus(CorpusPaths.moduleDir());
        CopySet pilot = PerDomainCopyCensus.census(rules).sets().stream()
                .filter(s -> s.setClass() == SetClass.UNION && s.ids().contains("COREJ-SDTM-0153"))
                .findFirst().orElseThrow();
        List<Leg> gained = ReachClassifier.gainedUnderSingleScopeUnion(pilot, rules,
                ReachClassifier.storeLibraries(), Map.of());
        Leg mh32 = gained.stream()
                .filter(l -> l.pkg().equals("SDTMIG 3.2") && l.dataset().equals("MH")).findFirst()
                .orElseThrow(() -> new AssertionError("MH at 3.2 not gained: " + gained));
        assertNotEquals(Reach.INERT, mh32.reach(), mh32.toString());
        assertTrue(gained.stream().noneMatch(l -> l.why().startsWith("no store product")),
                "the store was not read for some SDTMIG package: " + gained);
    }
}
