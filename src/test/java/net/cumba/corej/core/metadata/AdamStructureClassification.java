package net.cumba.corej.core.metadata;

import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.standards.AdamStructures;
import org.jspecify.annotations.Nullable;

/**
 * The engine's own classification of a published ADaM data structure, for corpus lints that must
 * see the library exactly as {@link MetadataLibraryProvider} does
 * ({@code UnqualifiedJoinedReadLintTest}, {@code PLAN-unqualified-joined-column-gate}).
 *
 * <p>
 * ⭐ <b>Calls the authority, copies nothing.</b> The structure token and the subclass are decided by
 * three product-keyed maps in the metadata store's {@link AdamStructures}
 * ({@code ADAM_CLASS_ALIASES}, {@code STRUCTURE_CLASS_OVERRIDES}, {@code SUBCLASS_OVERRIDES}),
 * which the engine reads through its standards view. A copy of them would drift the moment an entry
 * is added there — which is how a first version of the lint came to copy two of the three and miss
 * {@code adam-adae-1-0}'s {@code ADVERSE EVENT} subclass. So this class calls
 * {@link AdamStructures#structureTokenOf} and {@link AdamStructures#subClassOf} directly, both
 * public; no engine API is widened for a test.
 * </p>
 */
public final class AdamStructureClassification
{

    private AdamStructureClassification()
    {
    }


    /**
     * The canonical structure token the engine maps {@code aStructure} onto, or {@code null} when
     * it maps to none ({@link AdamStructures#structureTokenOf}).
     *
     * @param aCacheKey
     *            the publishing product's {@code standards/...} key
     * @param aStructure
     *            the published structure
     * @return the token, or {@code null}
     */
    public static @Nullable String structureToken(String aCacheKey, StoredDataStructure aStructure)
    {
        return AdamStructures.structureTokenOf(aCacheKey, aStructure);
    }


    /**
     * The canonical subclass the engine reads for {@code aStructure} — its override when the
     * product publishes none ({@link AdamStructures#subClassOf}), else the published value — or
     * {@code null} for a base structure.
     *
     * @param aCacheKey
     *            the publishing product's {@code standards/...} key
     * @param aStructure
     *            the published structure
     * @return the subclass, or {@code null}
     */
    public static @Nullable String subClass(String aCacheKey, StoredDataStructure aStructure)
    {
        return AdamStructures.subClassOf(aCacheKey, aStructure);
    }
}
