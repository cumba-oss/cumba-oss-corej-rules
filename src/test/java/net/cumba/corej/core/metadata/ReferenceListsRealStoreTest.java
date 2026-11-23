package net.cumba.corej.core.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.ReferenceListState;
import net.cumba.cdisc.metadata.store.StoreProvenance;
import net.cumba.cdisc.metadata.store.StoredCodelist;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredReferenceLists;
import net.cumba.cdisc.metadata.store.StoredTerm;
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-feature-store-iso3166-countries} ISO-T10 (ISO-D17 oracle 3) on OUR metadata store:
 * the fixture store carries the ISO 3166-1 alpha-3 reference list every seed writes (E17), and the
 * list equals, exactly, the CDISC COUNTRY codelist (C66786) of the newest held CT package of every
 * CT family that carries it; each older held package carrying C66786 differs from the list by its
 * pinned diff only ({@link #PINNED_DIFFS}, empty when written: 51 packages measured, one set). A
 * later ISO change that the older packages froze out is recorded there, never made unsatisfiable
 * (RV-P56 LOW-1). The C66786 copy is the oracle, never the source: the list is compiled from
 * Unicode CLDR (ISO-D1), so the two agree only if both are right.
 */
class ReferenceListsRealStoreTest
{

    /** The CDISC COUNTRY codelist. */
    private static final String COUNTRY_CONCEPT = "C66786";

    /** Held CT packages carrying C66786 when written (8 SDTM CT + 43 SEND CT): a floor. */
    private static final int MIN_PACKAGES_WITH_COUNTRY = 51;

    /**
     * Older held packages whose C66786 differs from the shipped list, by package id: {@code +X} a
     * code the list has and the package lacks, {@code -X} the reverse. Empty when written.
     */
    private static final Map<String, Set<String>> PINNED_DIFFS = Map.of();

    private static MetadataStore store() throws IOException
    {
        return MetadataStore.open(MetadataStoreFixture.storeFile()
                .orElseThrow(() -> new IllegalStateException("No metadata store: set"
                        + " CDISC_PICKLE_CACHE_DIR (or -Dcdisc.pickle.cache.dir) to a pickle cache"
                        + " directory — MetadataStoreFixture seeds the store from it.")));
    }


    /** The C66786 submission values of a package, or empty when the package carries none. */
    private static Optional<Set<String>> country(StoredCtPackage aPackage)
    {
        for (StoredCodelist codelist : aPackage.codelists())
        {
            if (COUNTRY_CONCEPT.equals(codelist.conceptId()))
            {
                Set<String> values = new TreeSet<>();
                for (StoredTerm term : codelist.terms())
                {
                    String value = term.submissionValue();
                    if (value != null)
                    {
                        values.add(value);
                    }
                }
                return Optional.of(values);
            }
        }
        return Optional.empty();
    }


    /** The family of a CT package id: its token before the first {@code -} ({@code sdtmct}). */
    private static String family(String aPackageId)
    {
        int dash = aPackageId.indexOf('-');
        return dash < 0 ? aPackageId : aPackageId.substring(0, dash);
    }


    /**
     * {@code +X} for a list code the package lacks, {@code -X} for a package value the list lacks.
     */
    static Set<String> diff(List<String> aList, Set<String> aPackage)
    {
        Set<String> out = new TreeSet<>();
        for (String code : aList)
        {
            if (!aPackage.contains(code))
            {
                out.add("+" + code);
            }
        }
        for (String value : aPackage)
        {
            if (!aList.contains(value))
            {
                out.add("-" + value);
            }
        }
        return out;
    }


    private static List<String> shippedCodes(MetadataStore aStore)
    {
        StoredReferenceLists lists = aStore.referenceLists();
        assertEquals(ReferenceListState.SEEDED, lists.state(),
                "the fixture store carries no reference-lists part: is the store jar of this build"
                        + " on the class path (MetadataStoreFixture re-seeds with it)?");
        List<String> codes = lists.codes(StoredReferenceLists.ISO3166_1_ALPHA3);
        assertEquals(249, codes.size(), "ISO 3166-1 alpha-3 assigns 249 code elements");
        return codes;
    }


    @Test
    void theListEqualsTheNewestCountryCodelistOfEveryFamilyAndOlderOnesByTheirPinnedDiff()
        throws IOException
    {
        try (MetadataStore store = store())
        {
            List<String> codes = shippedCodes(store);
            Map<String, TreeMap<String, Set<String>>> byFamily = new TreeMap<>();
            for (String id : store.heldCtPackageIds())
            {
                StoredCtPackage pkg = store.ctPackage(id).orElseThrow(
                        () -> new AssertionError("held package " + id + " unreadable"));
                country(pkg).ifPresent(values -> byFamily
                        .computeIfAbsent(family(id), f -> new TreeMap<>()).put(id, values));
            }
            int carrying = byFamily.values().stream().mapToInt(Map::size).sum();
            assertTrue(carrying >= MIN_PACKAGES_WITH_COUNTRY,
                    "only " + carrying
                            + " held CT packages carry C66786; the oracle needs at least "
                            + MIN_PACKAGES_WITH_COUNTRY + " (" + byFamily.keySet() + ")");
            assertEquals(Set.of("sdtmct", "sendct"), byFamily.keySet(),
                    "the CT families carrying C66786");
            List<String> mismatches = new ArrayList<>();
            for (Map.Entry<String, TreeMap<String, Set<String>>> e : byFamily.entrySet())
            {
                String newest = e.getValue().lastKey();
                Set<String> newestDiff = diff(codes, e.getValue().get(newest));
                if (!newestDiff.isEmpty())
                {
                    mismatches.add("newest " + newest + " (exact): " + newestDiff);
                }
                for (Map.Entry<String, Set<String>> older : e.getValue().headMap(newest).entrySet())
                {
                    Set<String> got = diff(codes, older.getValue());
                    Set<String> pinned = PINNED_DIFFS.getOrDefault(older.getKey(), Set.of());
                    if (!got.equals(pinned))
                    {
                        mismatches.add(older.getKey() + ": " + got + " (pinned " + pinned + ")");
                    }
                }
            }
            assertEquals(List.of(), mismatches,
                    "the shipped ISO 3166-1 alpha-3 list against C66786");
            for (String pinned : PINNED_DIFFS.keySet())
            {
                assertTrue(byFamily.values().stream().anyMatch(m -> m.containsKey(pinned)),
                        "a stale pinned diff for " + pinned + ", which carries no C66786 any more");
            }
        }
    }


    @Test
    void thePerPackageComparisonSeesAPlantedExtraAndAMissingCode() throws IOException
    {
        try (MetadataStore store = store())
        {
            List<String> codes = shippedCodes(store);
            Set<String> planted = new TreeSet<>(codes);
            planted.add("XKX");
            assertEquals(Set.of("-XKX"), diff(codes, planted), "a planted extra package value");
            planted.remove("XKX");
            planted.remove("ABW");
            assertEquals(Set.of("+ABW"), diff(codes, planted), "a code the package lacks");
            assertNotEquals(Set.of(), diff(codes, planted));
        }
    }


    @Test
    void theProvenanceLineNamesTheCldrEdition() throws IOException
    {
        try (MetadataStore store = store())
        {
            List<StoreProvenance> lines = store.manifest().provenance().stream()
                    .filter(p -> "store-reference-lists".equals(p.source())).toList();
            assertEquals(1, lines.size(), "one store-reference-lists provenance line: " + lines);
            String ref = lines.get(0).ref();
            assertTrue(ref.matches("sha256:[0-9a-f]{64} lists:ISO3166-1-ALPHA3@cldr-49"),
                    "the provenance ref names the resource digest and the CLDR edition: " + ref);
            StoredReferenceLists.Entry entry = store.referenceLists()
                    .entry(StoredReferenceLists.ISO3166_1_ALPHA3)
                    .orElseThrow(() -> new AssertionError("no ISO3166-1-ALPHA3 entry"));
            assertEquals("cldr-49", entry.edition());
            assertEquals("Unicode-3.0", entry.licence());
            assertFalse(entry.codes().contains("XKX"), "XK is user-assigned, not an ISO code");
        }
    }
}
