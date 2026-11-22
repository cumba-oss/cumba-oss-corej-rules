package net.cumba.corej.core.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.corej.core.exec.MetadataProvider;
import net.cumba.corej.core.metadata.store.StoreMetadataProviderFactory;
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.testkit.MockTable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-engine-gap-model-column-order-supp-relrec} MCO-T6 over the <b>real</b> seeded store
 * ({@link MetadataStoreFixture}) and the production provider factory: the model walk
 * ({@code get_model_column_order}, algorithm A) of a SUPP-- dataset, of an {@code SQAP--} dataset,
 * of a RELREC carrying a stray {@code DOMAIN} cell and of APRELSUB is the table of the IG's
 * <b>linked</b> SDTM model product — read here from the store's own product, not through the view.
 *
 * <p>
 * Before the plan the SUPP-- walk was the IG's SUPPQUAL table (the model's Relationship class has
 * no class variables at any version), the RELREC with {@code DOMAIN=X} walked a domain {@code X}
 * (nothing: every model-walk rule SKIPPED), and APRELSUB walked RELSUB's table with the Associated
 * Persons variables placed (RELSUB's {@code POOLID} included).
 * </p>
 */
class RelationshipDatasetModelWalkRealStoreTest
{

    /** Every SDTM-family IG the walk-reading rules bind, {@code "<standard> <version>"}. */
    private static final List<String> PACKAGES = List.of("sdtmig 3-1-2", "sdtmig 3-1-3",
            "sdtmig 3-2", "sdtmig 3-3", "sdtmig 3-4", "sendig 3-0", "sendig 3-1", "sendig 3-1-1",
            "sendig genetox-1-0", "sendig dart-1-1", "sendig dart-1-2", "sendig ar-1-0");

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


    private static MetadataProvider provider(String aPackage)
    {
        String[] parts = aPackage.split(" ", -1);
        return factory().forSdtm(parts[0], parts[1], List.of()).orElseThrow(
                () -> new AssertionError("the seeded store lacks the IG product " + aPackage));
    }


    /** The linked SDTM model product of an IG ({@code modelHref /mdr/sdtm/1-4} → 1-4). */
    private static StoredProduct linkedModel(MetadataStore aStore, String aPackage)
    {
        String[] parts = aPackage.split(" ", -1);
        StoredProduct ig = aStore.product("standards/" + parts[0] + "/" + parts[1])
                .orElseThrow(() -> new AssertionError("no IG product " + aPackage));
        String href = ig.modelHref();
        assertNotNull(href, aPackage + " links no model");
        String key = "models/sdtm/" + href.substring(href.lastIndexOf('/') + 1);
        return aStore.product(key).orElseThrow(() -> new AssertionError("no model " + key));
    }


    /** The model product's own table of {@code aDataset}, in ordinal order; null when absent. */
    private static @Nullable List<String> modelTable(StoredProduct aModel, String aDataset)
    {
        for (StoredDataset ds : aModel.datasets())
        {
            if (aDataset.equals(ds.name()))
            {
                List<StoredVariable> vars = new ArrayList<>(ds.variables());
                vars.sort(Comparator.comparingInt(v -> ordinal(v.ordinal())));
                return vars.stream().map(v -> v.name().toUpperCase(Locale.ROOT)).toList();
            }
        }
        return null;
    }


    private static int ordinal(@Nullable String aOrdinal)
    {
        try
        {
            return aOrdinal == null ? Integer.MAX_VALUE : Integer.parseInt(aOrdinal.strip());
        }
        catch (NumberFormatException e)
        {
            return Integer.MAX_VALUE;
        }
    }


    private static IDataTable dataset(String aName, @Nullable String aDomainCell)
    {
        MockTable t = MockTable.of().name(aName);
        if (aDomainCell != null)
        {
            t.col("DOMAIN", aDomainCell);
        }
        return t.col("STUDYID", "S1").build();
    }


    private static List<String> walk(MetadataProvider aProvider, IDataTable aTable)
    {
        List<String> walk = aProvider.getStandardModelVariables(aTable, null);
        assertNotNull(walk, "the provider answers no walk for " + aTable.getMetaData().getName());
        return walk;
    }


    @Test
    void aSupplementWalksTheLinkedModelsSuppQual() throws IOException
    {
        try (MetadataStore store = store())
        {
            for (String pkg : PACKAGES)
            {
                List<String> expected = modelTable(linkedModel(store, pkg), "SUPPQUAL");
                assertNotNull(expected, pkg + ": the linked model has a SUPPQUAL dataset");
                assertEquals(expected, walk(provider(pkg), dataset("SUPPAE", null)), pkg);
            }
        }
    }


    /**
     * An {@code SQAP--} walk is the linked model's SUPPQUAL without the variables only applicable
     * to study subjects (SDTMIG-AP 1.0 §2.1): {@code SPDEVID} and {@code POOLID} (MCO-D13).
     */
    @Test
    void anApSupplementWalksTheModelsSuppQualWithoutSpdevidOrPoolid() throws IOException
    {
        try (MetadataStore store = store())
        {
            List<String> expected = new ArrayList<>(Objects
                    .requireNonNull(modelTable(linkedModel(store, "sdtmig 3-4"), "SUPPQUAL")));
            assertTrue(expected.remove("SPDEVID"), "SDTM 2.0 SUPPQUAL lists SPDEVID");
            assertTrue(expected.remove("POOLID"), "SDTM 2.0 SUPPQUAL lists POOLID");
            assertEquals(expected, walk(provider("sdtmig 3-4"), dataset("SQAPAE", null)));
        }
    }


    @Test
    void aRelrecWithAStrayDomainCellWalksTheLinkedModelsRelrec() throws IOException
    {
        try (MetadataStore store = store())
        {
            for (String pkg : PACKAGES)
            {
                List<String> expected = modelTable(linkedModel(store, pkg), "RELREC");
                assertNotNull(expected, pkg + ": the linked model has a RELREC dataset");
                assertEquals(expected, walk(provider(pkg), dataset("RELREC", "X")), pkg);
            }
        }
    }


    @Test
    void aprelsubWalksTheLinkedModelsAprelsub() throws IOException
    {
        try (MetadataStore store = store())
        {
            for (String pkg : List.of("sdtmig 3-2", "sdtmig 3-3", "sdtmig 3-4"))
            {
                List<String> expected = modelTable(linkedModel(store, pkg), "APRELSUB");
                assertNotNull(expected, pkg + ": the linked model has an APRELSUB dataset");
                assertEquals(expected, walk(provider(pkg), dataset("APRELSUB", null)), pkg);
            }
        }
    }
}
