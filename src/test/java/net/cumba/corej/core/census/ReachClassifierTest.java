package net.cumba.corej.core.census;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import net.cumba.corej.core.SuppressFBWarnings;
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
 * the store's reading, a general leg LIVE unless GROUNDED — on synthetic tables, and on a real live
 * SDTM set against our metadata store ({@link #aLiveSetOnTheStore}).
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


            @Override
            public Map<String, String> modelVariables(String aDomain, String aClass)
            {
                Map<String, String> out = new TreeMap<>();
                if ("FINDINGS".equals(aClass))
                {
                    aFindingsTable
                            .forEach(v -> out.put(v.startsWith("--") ? aDomain + v.substring(2) : v,
                                    "Record Qualifier"));
                }
                return out;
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


    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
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
     * A real set against our metadata store: a single-Scope union would carry PE to SDTMIG 3.2 —
     * the leg its member keeps out (COREJ-SDTM-0816's Rationale: SDTMIG 3.2's VISITDY cell has no
     * integer sentence) — which the store cannot call INERT. ⚑ MOVED by A2 (lane MRG-A2,
     * 2026-11-24): until then it read the SDTM --REASND pilot's MH at 3.2, which A2 merged into one
     * rule (COREJ-SDTM-0153, MH out of its 3.2 leg), so no census set holds it any more; the same
     * shape — a version the member deliberately does not bind — on a live set. ⚑ MOVED again by A3
     * (meta PLAN-bugfix-corej-rule-per-domain-copies, lane A3-FIN3, 2026-11-24): A3 merged the 0816
     * set and every other UNION set; the arm now reads the kept SEV-SPLIT pair COREJ-SDTM-0660 (the
     * A3 survivor of the VISIT set, whose SDTMIG 3.3 leg keeps MB out: no member bound MB there) /
     * 3593 (TV at 3.4, ERROR) - a single-Scope union would carry MB to SDTMIG 3.3, which the store
     * calls LIVE (the domain and every required variable exist there), never INERT.
     */
    @Test
    void aLiveSetOnTheStore() throws IOException
    {
        Map<String, JsonNode> rules = PerDomainCopyCensus.readCorpus(CorpusPaths.moduleDir());
        CopySet set = PerDomainCopyCensus.census(rules).sets().stream().filter(
                s -> s.setClass() == SetClass.SEV_SPLIT && s.ids().contains("COREJ-SDTM-0660"))
                .findFirst().orElseThrow(() -> new AssertionError("no SEV-SPLIT set holds 0660"));
        List<Leg> gained = ReachClassifier.gainedUnderSingleScopeUnion(set, rules,
                ReachClassifier.storeLibraries(), Map.of());
        Leg mb33 = gained.stream()
                .filter(l -> l.pkg().equals("SDTMIG 3.3") && l.dataset().equals("MB")).findFirst()
                .orElseThrow(() -> new AssertionError("MB at 3.3 not gained: " + gained));
        assertNotEquals(Reach.INERT, mb33.reach(), mb33.toString());
        assertTrue(gained.stream().noneMatch(l -> l.why().startsWith("no store product")),
                "the store was not read for some SDTMIG package: " + gained);
    }


    /**
     * The store library serves a variable's core designation (the arm-B question of
     * {@code PLAN-corej-absent-column-message-instrument} section 2 (a); the route census's
     * {@code Library.core}, {@code PLAN-corej-route-coverage} RC-C6): SDTMIG {@code Req} /
     * {@code Perm}, CDASHIG {@code O}; null for a name the dataset does not define.
     */
    @Test
    void theStoreServesTheCoreDesignation()
    {
        Library sdtm = ReachClassifier.storeLibraries().apply("SDTMIG 3.4");
        assertEquals("Req", sdtm.core("AE", "AETERM"));
        assertEquals("Perm", sdtm.core("AE", "AESCAT"));
        assertNull(sdtm.core("AE", "AENOSUCH"));
        assertEquals("O",
                ReachClassifier.storeLibraries().apply("CDASHIG 2.3").core("AE", "AECAT"));
    }


    /**
     * The store library serves the SDTM model's walk of an observation class at a dataset
     * ({@code Library.modelVariables}, added for the route census's §2.5 model rule,
     * {@code PLAN-corej-route-coverage} RC-C17): roles as the model names them, the
     * {@code GENERAL OBSERVATIONS} walk the Identifiers and Timing; nothing for an unknown class or
     * an ADaM package — and {@link Library#classVariables} answers nothing on the store, which is
     * why the method exists beside it.
     */
    @Test
    void theStoreServesTheModelWalkOfAClassAtADataset()
    {
        Library send = ReachClassifier.storeLibraries().apply("SENDIG 3.1.1");
        assertEquals("Variable Qualifier",
                send.modelVariables("EX", "INTERVENTIONS").get("EXPRESP"));
        assertTrue(send.modelVariables("EX", "NO SUCH CLASS").isEmpty());
        Library sdtm = ReachClassifier.storeLibraries().apply("SDTMIG 3.4");
        assertEquals("Timing", sdtm.modelVariables("VS", "GENERAL OBSERVATIONS").get("VSSTDTC"));
        assertEquals("Identifier",
                sdtm.modelVariables("VS", "GENERAL OBSERVATIONS").get("USUBJID"));
        assertTrue(sdtm.classVariables("Findings").isEmpty());
        assertTrue(ReachClassifier.storeLibraries().apply("ADAMIG 1.3")
                .modelVariables("ADSL", "GENERAL OBSERVATIONS").isEmpty(), "no ADaM walk");
    }


    /**
     * RV-RC1 M2: on the store, a leg whose Requirements name a model variable the IG table lacks —
     * a Timing variable SDTMIG 3.4 section 2.5 lets any general-observation dataset carry — is LIVE
     * (it read INERT while the classifier asked the empty {@link Library#classVariables}); a
     * qualifier of another class stays INERT.
     */
    @Test
    void aModelTimingVariableTheIgTableLacksKeepsTheLegLiveOnTheStore()
    {
        Library sdtm = ReachClassifier.storeLibraries().apply("SDTMIG 3.4");
        assertTrue(!sdtm.variables("VS").contains("VSSTDTC"), "VS does not define VSSTDTC");
        assertEquals(Reach.LIVE, ReachClassifier
                .classifyDomainLeg("k", "SDTMIG 3.4", "VS", List.of("VSSTDTC"), sdtm).reach());
        assertEquals(
                Reach.INERT, ReachClassifier
                        .classifyDomainLeg("k", "SDTMIG 3.4", "VS", List.of("VSSER"), sdtm).reach(),
                "an Events qualifier is no Findings addition");
    }


    /**
     * XL-CENFIX L-2: a scenario-only CDASH domain's merged cores count DISTINCT scenarios — a field
     * listed twice as HR in one scenario and missing from the other is not HR in every scenario.
     */
    @org.junit.jupiter.api.Test
    void aScenarioFieldListedTwiceInOneScenarioIsNotHrInEveryScenario()
    {
        net.cumba.cdisc.metadata.store.StoredField hr = net.cumba.cdisc.metadata.store.StoredField
                .builder().name("EGPOS").core("HR").build();
        net.cumba.cdisc.metadata.store.StoredField id = net.cumba.cdisc.metadata.store.StoredField
                .builder().name("STUDYID").core("HR").build();
        net.cumba.cdisc.metadata.store.standards.CdashDomain eg = new net.cumba.cdisc.metadata.store.standards.CdashDomain(
                "EG", "ECG", "Findings", java.util.List.of(),
                java.util.List.of(
                        new net.cumba.cdisc.metadata.store.StoredScenario("Central", "EG", "EG",
                                "1", java.util.List.of(id, hr, hr)),
                        new net.cumba.cdisc.metadata.store.StoredScenario("Local", "EG", "EG", "2",
                                java.util.List.of(id))));
        java.util.Map<String, String> m = ReachClassifier
                .mergeScenarioCores(net.cumba.corej.core.exec.CdashScenarioRoster
                        .of("CDASHIG 2-1", java.util.List.of(eg)).domain("EG").orElseThrow());
        org.junit.jupiter.api.Assertions.assertEquals("HR", m.get("STUDYID"));
        org.junit.jupiter.api.Assertions.assertEquals("O", m.get("EGPOS"),
                "HR in one of two scenarios only");
    }
}
