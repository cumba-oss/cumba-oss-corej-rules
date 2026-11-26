package net.cumba.corej.core.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import net.cumba.cdisc.metadata.store.standards.AdamDataStructureDetector;
import net.cumba.cdisc.metadata.store.standards.AdamStructures;
import net.cumba.cdisc.metadata.store.standards.LibraryVariableAttributes;
import net.cumba.corej.core.exec.MetadataProvider;
import net.cumba.corej.core.metadata.store.StoreMetadataProviderFactory;
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-engine-gap-adam-products-codelists-domain-wildcard} EGA-T6 (EG-CG-AR8-2 / -3) on OUR
 * metadata store, the store itself the oracle: every codelist-bound variable an inferred OCCDS
 * product publishes answers its codelist family through the engine's structure-keyed read; every
 * ADSL / BDS variable answers the same family whichever product is declared first (the full
 * population of the view-path / store-path agreement, EGA-D6); no two co-declarable products
 * describe one tier with an equally-labelled literal bound to different codelists (the in-tier
 * residual EGA-D6 states); and with {@code adam/adam-md-1-0} a device dataset keeps its parent
 * structure's types and Required variables.
 */
class AdamProductsCodelistRealStoreTest
{

    private static final String ADAMCT = "adamct-2025-09-26";

    private static final String SDTMCT = "sdtmct-2025-09-26";

    /** ADaMIG version → the OCCDS product its run infers (D10). */
    private static final Map<String, String> INFERRED_OCCDS = Map.of("1-1", "adam-occds-1-0", "1-2",
            "adam-occds-1-1", "1-3", "adam-occds-1-1");

    private static final List<String> CO_DECLARABLE = List.of("adamig-1-0", "adamig-1-1",
            "adamig-1-2", "adamig-1-3", "adam-occds-1-0", "adam-occds-1-1", "adam-adae-1-0",
            "adam-md-1-0", "adam-nca-1-0", "adam-poppk-1-0", "adam-tte-1-0");

    private static StoreMetadataProviderFactory factory()
    {
        return MetadataStoreFixture.factory().orElseThrow(() -> new IllegalStateException(
                "No metadata store: set CDISC_PICKLE_CACHE_DIR (or -Dcdisc.pickle.cache.dir) to a"
                        + " pickle cache directory — MetadataStoreFixture seeds the store from it."));
    }


    private static MetadataStore store() throws IOException
    {
        return MetadataStore.open(MetadataStoreFixture.storeFile()
                .orElseThrow(() -> new IllegalStateException("No metadata store")));
    }


    private static MetadataProvider adam(String aVersion, List<String> aProducts)
    {
        return factory().forAdam("adamig", aVersion, aProducts, List.of(ADAMCT), List.of(SDTMCT))
                .orElseThrow(() -> new AssertionError("no ADaMIG " + aVersion));
    }


    private static StoredProduct product(MetadataStore aStore, String aName)
    {
        return aStore.product("standards/adam/" + aName)
                .orElseThrow(() -> new AssertionError("the store lacks " + aName));
    }


    private static List<StoredVariable> variables(StoredDataStructure aStructure)
    {
        List<StoredVariable> out = new ArrayList<>();
        for (StoredVariableSet set : aStructure.variableSets())
        {
            out.addAll(set.variables());
        }
        return out;
    }


    /** A literal published name: no {@code --} prefix, no index marker, no stem. */
    private static boolean literal(@Nullable String aName)
    {
        return aName != null && !aName.isEmpty()
                && aName.equals(aName.toUpperCase(java.util.Locale.ROOT)) && !aName.startsWith("--")
                && !aName.contains("*");
    }


    private static Map<String, @Nullable String> family(Map<String, String> aRead)
    {
        Map<String, @Nullable String> out = new LinkedHashMap<>();
        for (String key : LibraryVariableAttributes.CODELIST_ATTRIBUTES)
        {
            out.put(key, aRead.get(key));
        }
        return out;
    }


    @Test
    void everyInferredOccdsCodelistVariableAnswersItsCodelist() throws IOException
    {
        int checked = 0;
        int resolved = 0;
        try (MetadataStore store = store())
        {
            for (Map.Entry<String, String> e : INFERRED_OCCDS.entrySet())
            {
                MetadataProvider p = adam(e.getKey(),
                        List.of("standards/adam/adamig-" + e.getKey()));
                String key = "standards/adam/" + e.getValue();
                for (StoredDataStructure ds : product(store, e.getValue()).dataStructures())
                {
                    String token = AdamStructures.structureTokenOf(key, ds);
                    String sub = AdamStructures.subClassOf(key, ds);
                    for (StoredVariable v : variables(ds))
                    {
                        List<String> ids = v.codelistIds();
                        if (!literal(v.name()) || ids == null || ids.isEmpty() || token == null)
                        {
                            continue;
                        }
                        Map<String, String> read = p.getVariableMetadata(null, List.of(token),
                                sub == null ? List.of() : List.of(sub), "ADAE", v.name());
                        String where = e.getValue() + "/" + ds.name() + "." + v.name() + " " + read;
                        assertNotNull(read.get("codelist"), where);
                        checked++;
                        if (read.get("codelist_extensible") != null)
                        {
                            assertEquals(ids.get(0), read.get("ccode"), where);
                            resolved++;
                        }
                    }
                }
            }
        }
        assertTrue(checked >= 30, "the population is not vacuous: " + checked);
        assertTrue(resolved >= checked / 2,
                resolved + " of " + checked + " resolve in the bound CT");
    }


    @Test
    void everyAdslAndBdsVariableAnswersAlikeInBothDeclarationOrders() throws IOException
    {
        int compared = 0;
        try (MetadataStore store = store())
        {
            for (Map.Entry<String, String> e : INFERRED_OCCDS.entrySet())
            {
                String ig = "standards/adam/adamig-" + e.getKey();
                MetadataProvider viewPath = adam(e.getKey(), List.of(ig));
                MetadataProvider storePath = adam(e.getKey(),
                        List.of("standards/adam/" + e.getValue(), ig));
                for (StoredDataStructure ds : product(store, "adamig-" + e.getKey())
                        .dataStructures())
                {
                    String token = AdamStructures.structureTokenOf(ig, ds);
                    if ((!AdamDataStructureDetector.ADSL.equals(token)
                            && !AdamDataStructureDetector.BDS.equals(token))
                            || AdamStructures.subClassOf(ig, ds) != null)
                    {
                        continue;
                    }
                    for (StoredVariable v : variables(ds))
                    {
                        if (!literal(v.name()))
                        {
                            continue;
                        }
                        List<String> tokens = List.of(Objects.requireNonNull(token));
                        assertEquals(
                                family(viewPath.getVariableMetadata(null, tokens, List.of(), "ADXX",
                                        v.name())),
                                family(storePath.getVariableMetadata(null, tokens, List.of(),
                                        "ADXX", v.name())),
                                "adamig-" + e.getKey() + " " + ds.name() + "." + v.name());
                        compared++;
                    }
                }
            }
        }
        assertTrue(compared >= 300, "the population is not vacuous: " + compared);
    }


    @Test
    void noTierPairsAnEqualLabelWithDifferentCodelists() throws IOException
    {
        List<String> clashes = new ArrayList<>();
        int pairs = 0;
        try (MetadataStore store = store())
        {
            List<Object[]> structures = new ArrayList<>();
            for (String name : CO_DECLARABLE)
            {
                String key = "standards/adam/" + name;
                for (StoredDataStructure ds : product(store, name).dataStructures())
                {
                    structures.add(new Object[]
                    {
                            name, ds, AdamStructures.structureTokenOf(key, ds),
                            AdamStructures.subClassOf(key, ds)
                    });
                }
            }
            for (int i = 0; i < structures.size(); i++)
            {
                for (int j = i + 1; j < structures.size(); j++)
                {
                    Object[] a = structures.get(i);
                    Object[] b = structures.get(j);
                    if (a[0].equals(b[0]) || a[2] == null || !a[2].equals(b[2])
                            || !Objects.equals(a[3], b[3])
                            || !coDeclarable((String) a[0], (String) b[0]))
                    {
                        continue;
                    }
                    pairs++;
                    Map<String, StoredVariable> byName = new LinkedHashMap<>();
                    for (StoredVariable v : variables((StoredDataStructure) b[1]))
                    {
                        byName.putIfAbsent(String.valueOf(v.name()), v);
                    }
                    for (StoredVariable v : variables((StoredDataStructure) a[1]))
                    {
                        StoredVariable w = byName.get(String.valueOf(v.name()));
                        if (w != null && literal(v.name()) && Objects.equals(v.label(), w.label())
                                && !Objects.equals(ids(v), ids(w)))
                        {
                            clashes.add(a[0] + "/" + ((StoredDataStructure) a[1]).name() + " vs "
                                    + b[0] + "/" + ((StoredDataStructure) b[1]).name() + " "
                                    + v.name());
                        }
                    }
                }
            }
        }
        assertTrue(pairs > 0, "co-declarable structures share a tier somewhere");
        assertEquals(List.of(), clashes,
                "an equally-labelled literal with other codelists would be decided by declaration"
                        + " order inside one tier (EGA-D6's residual)");
    }


    /**
     * A run binds one ADaMIG and at most one OCCDS version: two of either are never co-declared.
     */
    private static boolean coDeclarable(String aProduct, String bProduct)
    {
        for (String family : List.of("adamig-", "adam-occds-"))
        {
            if (aProduct.startsWith(family) && bProduct.startsWith(family))
            {
                return false;
            }
        }
        return true;
    }


    private static List<String> ids(StoredVariable aVariable)
    {
        return aVariable.codelistIds() == null ? List.of() : aVariable.codelistIds();
    }


    @Test
    void aDeviceDatasetKeepsItsParentStructure()
    {
        MetadataProvider md = adam("1-3",
                List.of("standards/adam/adamig-1-3", "standards/adam/adam-md-1-0"));
        List<String> mdoccds = AdamDataStructureDetector
                .structureSet(AdamDataStructureDetector.MEDICAL_DEVICE_OCCDS);
        List<String> mdbds = AdamDataStructureDetector
                .structureSet(AdamDataStructureDetector.MEDICAL_DEVICE_BDS);
        assertEquals("Num", md.getVariableMetadata(null, mdoccds, List.of(), "ADDE", "ASTDT")
                .get("simpleDatatype"), "ADDE ASTDT");
        assertEquals("Num", md.getVariableMetadata(null, mdbds, List.of(), "ADDV", "AVAL")
                .get("simpleDatatype"), "ADDV AVAL");
        MetadataProvider plain = adam("1-3", List.of("standards/adam/adamig-1-3"));
        assertEquals("Num", plain.getVariableMetadata(null, mdbds, List.of(), "ADDV", "AVAL")
                .get("simpleDatatype"), "without MD: the BDS token answers, as before");
        assertEquals("Cond",
                md.getVariableMetadata(null, mdbds, List.of(), "ADDV", "USUBJID").get("core"),
                "the MD table governs USUBJID");
        assertEquals("Req",
                plain.getVariableMetadata(null, mdbds, List.of(), "ADDV", "USUBJID").get("core"),
                "without MD: BDS's USUBJID, as before");
    }
}
