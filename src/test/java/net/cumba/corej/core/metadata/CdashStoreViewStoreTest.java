package net.cumba.corej.core.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.Presence;
import net.cumba.cdisc.metadata.store.StoredField;
import net.cumba.cdisc.metadata.store.standards.CdashDomain;
import net.cumba.cdisc.metadata.store.standards.StandardsMetadata;
import net.cumba.cdisc.metadata.store.standards.StandardsRequest;
import net.cumba.cdisc.metadata.store.standards.StoreStandardsView;
import net.cumba.corej.core.exec.LibraryRead;
import net.cumba.corej.core.exec.MetadataProvider;
import net.cumba.corej.core.metadata.store.StoreMetadataProviderFactory;
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-corej-engine-cdash-metadata} C-3 / C-6 on the <b>real</b> seeded metadata store: the
 * CDASH mode of the standards view and the CDASH provider over every stored CDASHIG — AE 2.3's
 * fields in ordinal order with CDASHIG's own cores, a 2.1 field whose codelist is a C-code only
 * resolving through the bound SDTM CT, the scenario-only domains per version (the P0 census: 2.3
 * 11, 2.2 9, 2.1 7, 2.0 5, 1.1.1 CO) reporting no field table, and the scenario rosters. The
 * synthetic rows are the store module's and the engine's; these are the ones the IG fixes.
 */
class CdashStoreViewStoreTest
{

    /** Per stored CDASHIG version: the domains with no domain-level field (P0 (4) census). */
    private static final Map<String, Set<String>> SCENARIO_ONLY = scenarioOnly();

    /** Per stored CDASHIG version: scenarios, and the domains they specialise (P0 census). */
    private static final Map<String, List<Integer>> SCENARIOS = Map.of("1-1-1", List.of(9, 4),
            "2-0", List.of(21, 10), "2-1", List.of(19, 11), "2-2", List.of(23, 13), "2-3",
            List.of(26, 15));

    private static Map<String, Set<String>> scenarioOnly()
    {
        Map<String, Set<String>> m = new LinkedHashMap<>();
        m.put("1-1-1", Set.of("CO"));
        m.put("2-0", Set.of("EG", "LB", "MI", "PC", "PE"));
        m.put("2-1", Set.of("EG", "LB", "MB", "MI", "MS", "PC", "PE"));
        m.put("2-2", Set.of("DM", "DS", "EG", "LB", "MB", "MI", "MS", "PC", "PE"));
        m.put("2-3", Set.of("DM", "DS", "EG", "GF", "LB", "MB", "MI", "MS", "PC", "PE", "SA"));
        return m;
    }


    private static StoreMetadataProviderFactory factory()
    {
        return MetadataStoreFixture.factory().orElseThrow(
                () -> new IllegalStateException("No metadata store: set CDISC_PICKLE_CACHE_DIR"));
    }


    private static StoreStandardsView view(MetadataStore aStore, String aVersion)
    {
        return StandardsMetadata
                .bind(aStore, StandardsRequest.cdash("cdashig", aVersion, List.of(), List.of()))
                .orElseThrow(() -> new AssertionError("the store holds no cdashig/" + aVersion))
                .view();
    }


    @Test
    void everyStoredVersionBindsInCdashMode_scenarioOnlyDomainsAndScenarioRosters()
        throws IOException
    {
        try (MetadataStore store = MetadataStore.open(MetadataStoreFixture.storeFile()
                .orElseThrow(() -> new IllegalStateException("No metadata store"))))
        {
            for (Map.Entry<String, Set<String>> e : SCENARIO_ONLY.entrySet())
            {
                StoreStandardsView view = view(store, e.getKey());
                assertTrue(view.hasCdashProduct() && !view.hasSdtmProduct(), e.getKey());
                assertEquals(null, view.sdtmModelProduct(),
                        "the CDASH model is never served as the SDTM model (look L7)");
                Set<String> noTable = new TreeSet<>();
                int scenarios = 0;
                Set<String> specialised = new TreeSet<>();
                for (CdashDomain d : view.cdashDomains())
                {
                    if (!d.hasFieldTable())
                    {
                        noTable.add(d.code());
                    }
                    scenarios += d.scenarios().size();
                    if (!d.scenarios().isEmpty())
                    {
                        specialised.add(d.code());
                    }
                }
                assertEquals(new TreeSet<>(e.getValue()), noTable,
                        "cdashig " + e.getKey() + ": the domains with no domain-level field");
                assertEquals(SCENARIOS.get(e.getKey()), List.of(scenarios, specialised.size()),
                        "cdashig " + e.getKey() + ": scenarios, and the domains they specialise");
            }
            // C-3b on the real store: the SDTM binding refuses every CDASH IG it holds
            for (String version : SCENARIO_ONLY.keySet())
            {
                assertTrue(StandardsMetadata
                        .bind(store, StandardsRequest.sdtm("cdashig", version, List.of()))
                        .isEmpty(), "cdashig/" + version + " is no SDTM-family product");
            }
        }
    }


    @Test
    void ae23ListsItsFieldsInOrdinalOrderWithCdashigsOwnCores()
    {
        MetadataProvider p = factory().forCdash("cdashig", "2-3", List.of(), List.of())
                .orElseThrow();
        List<String> order = p.getColumnOrder("AE");
        assertEquals(55, order.size(), order.toString());
        assertEquals(List.of("STUDYID", "SITEID", "SUBJID", "AEYN", "AECAT"), order.subList(0, 5));
        assertEquals("O", p.getVariableMetadata("AE", "AEYN").get("core"));
        assertEquals("NY", p.getVariableMetadata("AE", "AEYN").get("codelist"),
                "2.3 prints the short name");
        List<String> hr = p.getColumnOrderOfCores("AE", Set.of("HR"));
        assertEquals(List.of("STUDYID", "SITEID", "SUBJID"), hr.subList(0, 3));
        Set<String> cores = new TreeSet<>();
        for (String name : order)
        {
            cores.add(p.getVariableMetadata("AE", name).get("core"));
        }
        assertEquals(Set.of("HR", "O", "R/C"), cores, "never Req / Exp / Perm (Q361)");
        assertTrue(p.libraryReadRefusal(LibraryRead.DOMAIN_FIELDS, "DM") != null,
                "DM 2.3 has no domain field table");
        assertEquals(List.of(), p.getColumnOrder("DM"));
    }


    @Test
    void a21CcodeOnlyCodelistResolvesThroughTheBoundSdtmct()
    {
        StoreMetadataProviderFactory factory = factory();
        String sdtmct = factory.publishedCtPackages().stream()
                .filter(id -> id.startsWith("sdtmct-") && factory.presence(id) == Presence.PRESENT)
                .max(String::compareTo).orElseThrow();
        MetadataProvider p = factory.forCdash("cdashig", "2-1", List.of(), List.of(sdtmct))
                .orElseThrow();
        assertEquals("NY", p.getVariableMetadata("AE", "AEYN").get("codelist"),
                "CDASHIG 2.1 names AEYN's codelist by C66742 only; " + sdtmct + " resolves it");
        MetadataProvider unbound = factory.forCdash("cdashig", "2-1", List.of(), List.of())
                .orElseThrow();
        assertEquals("C66742", unbound.getVariableMetadata("AE", "AEYN").get("codelist"),
                "no CT bound: the raw C-code (bound CT only, never a self-picked package)");
        assertNotNull(p.getCodelist("NY").orElse(null));
        assertFalse(p.isLibraryUnavailable());
    }


    @Test
    void aStoredFieldCarriesTheVerbatimCore()
    {
        // the field records the view reads: an AE 2.3 R/C field exists and keeps its spelling
        try (MetadataStore store = MetadataStore.open(MetadataStoreFixture.storeFile()
                .orElseThrow(() -> new IllegalStateException("No metadata store"))))
        {
            CdashDomain ae = view(store, "2-3").cdashDomain("AE").orElseThrow();
            assertTrue(ae.fields().stream().map(StoredField::core).anyMatch("R/C"::equals));
        }
        catch (IOException e)
        {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
