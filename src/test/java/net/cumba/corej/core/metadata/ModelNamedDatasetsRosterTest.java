package net.cumba.corej.core.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import net.cumba.datatable.study.DomainOfHead;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-engine-gap-model-column-order-supp-relrec} MCO-T7 — the roster guard of
 * {@link DomainOfHead#MODEL_NAMED_DATASETS}, the datasets whose {@code DOMAIN} cell never
 * re-identifies them. The oracle is recomputed per SDTM model version from the real seeded store:
 * per version, the model's top-level datasets whose table lists no {@code DOMAIN} variable.
 *
 * <ol>
 * <li>(b) the union over every version, SUPPQUAL aside (the {@code SUPP} prefix family), is exactly
 * the constant — a planted extra name or a dropped one reds it;</li>
 * <li>(c) version stability: no version that defines a name of the constant gives it a
 * {@code DOMAIN} variable (the runtime set is version-free, so it must be exact for every
 * version);</li>
 * <li>(d) every Relationship- or Associated-Persons-class dataset of every version is in the
 * constant, is SUPPQUAL, or lists {@code DOMAIN} (today exactly DR, a domain);</li>
 * <li>(e) non-vacuity: every version is present and lists RELREC without {@code DOMAIN}.</li>
 * </ol>
 */
class ModelNamedDatasetsRosterTest
{

    /** The SDTM model versions the store seeds, oldest first. */
    private static final List<String> VERSIONS = List.of("1-2", "1-3", "1-4", "1-5", "1-6", "1-7",
            "1-8", "2-0", "2-1");

    private static final String SUPPQUAL = "SUPPQUAL";

    private static Map<String, StoredProduct> models() throws IOException
    {
        Map<String, StoredProduct> out = new LinkedHashMap<>();
        try (MetadataStore store = MetadataStore.open(MetadataStoreFixture.storeFile()
                .orElseThrow(() -> new IllegalStateException("No metadata store: set"
                        + " CDISC_PICKLE_CACHE_DIR (or -Dcdisc.pickle.cache.dir) to a pickle"
                        + " cache directory — MetadataStoreFixture seeds the store from it."))))
        {
            for (String v : VERSIONS)
            {
                out.put(v, store.product("models/sdtm/" + v)
                        .orElseThrow(() -> new AssertionError("the store lacks SDTM " + v)));
            }
        }
        return out;
    }


    private static boolean listsDomain(StoredDataset aDataset)
    {
        return aDataset.variables().stream().anyMatch(v -> "DOMAIN".equalsIgnoreCase(v.name()));
    }


    private static String upper(String aName)
    {
        return aName.toUpperCase(Locale.ROOT);
    }


    /** (a) per version: the model's top-level datasets without a DOMAIN variable. */
    private static Set<String> withoutDomain(StoredProduct aModel)
    {
        Set<String> out = new TreeSet<>();
        for (StoredDataset ds : aModel.datasets())
        {
            if (!listsDomain(ds))
            {
                out.add(upper(ds.name()));
            }
        }
        return out;
    }


    @Test
    void theConstantIsTheUnionOfEveryVersionsDomainlessModelDatasets() throws IOException
    {
        Set<String> union = new TreeSet<>();
        for (Map.Entry<String, StoredProduct> e : models().entrySet())
        {
            Set<String> a = withoutDomain(e.getValue());
            assertTrue(a.contains("RELREC") && a.contains(SUPPQUAL),
                    "(e) SDTM " + e.getKey() + " lists RELREC and SUPPQUAL without DOMAIN: " + a);
            union.addAll(a);
        }
        union.remove(SUPPQUAL);
        assertEquals(new TreeSet<>(DomainOfHead.MODEL_NAMED_DATASETS), union, "(b)");
    }


    @Test
    void noVersionGivesAModelNamedDatasetADomainVariable() throws IOException
    {
        List<String> offenders = new ArrayList<>();
        for (Map.Entry<String, StoredProduct> e : models().entrySet())
        {
            for (StoredDataset ds : e.getValue().datasets())
            {
                boolean named = DomainOfHead.MODEL_NAMED_DATASETS.contains(upper(ds.name()))
                        || SUPPQUAL.equals(upper(ds.name()));
                if (named && listsDomain(ds))
                {
                    offenders.add(e.getKey() + " " + ds.name());
                }
            }
        }
        assertEquals(List.of(), offenders, "(c) version stability");
    }


    @Test
    void everyRelationshipOrAssociatedPersonsDatasetIsModelNamedOrADomain() throws IOException
    {
        Set<String> domains = new TreeSet<>();
        for (Map.Entry<String, StoredProduct> e : models().entrySet())
        {
            StoredProduct model = e.getValue();
            Map<String, StoredDataset> top = new LinkedHashMap<>();
            for (StoredDataset ds : model.datasets())
            {
                top.put(upper(ds.name()), ds);
            }
            for (StoredClass c : model.classes())
            {
                String cls = upper(c.name());
                if (!cls.startsWith("RELATIONSHIP") && !cls.startsWith("ASSOCIATED PERSONS"))
                {
                    continue;
                }
                for (StoredDataset member : c.datasets())
                {
                    String name = upper(member.name());
                    if (DomainOfHead.MODEL_NAMED_DATASETS.contains(name) || SUPPQUAL.equals(name))
                    {
                        continue;
                    }
                    StoredDataset table = top.getOrDefault(name, member);
                    assertTrue(listsDomain(table), "(d) SDTM " + e.getKey() + " " + c.name()
                            + " dataset " + name + " is neither Model-named nor lists DOMAIN");
                    domains.add(name);
                }
            }
        }
        assertEquals(Set.of("DR"), domains, "(d) the Relationship-class domains today");
    }
}
