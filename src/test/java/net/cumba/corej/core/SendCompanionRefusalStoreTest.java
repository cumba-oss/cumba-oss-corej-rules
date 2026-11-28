package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.cumba.cdisc.metadata.store.BaseIgView;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.corej.core.model.StandardRef;
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import net.cumba.corej.core.run.RunStandard;
import net.cumba.corej.core.run.StudyValidationException;
import org.junit.jupiter.api.Test;

/**
 * Owner ruling SEND (a), 2026-11-28 (rule round 2026-11-SA, lane MD-W2; review RV-SEND L-2): the
 * engine's SEND refusal is a LEXICAL rule (the version's leading letters name the product line), so
 * it is checked here against the STORE's own knowledge of which guides are companions. Every SEND
 * product of the seeded store's catalogue is walked through {@code BaseIgView.baseKeyFor}: a guide
 * the store composes with a base must be refused beside that base in either order and must run
 * alone; a guide the store composes with nothing runs alone. The population is the store's
 * catalogue, not a list here, so a companion the store learns later is walked too and reds this
 * test if the engine lets it pass beside its base.
 */
class SendCompanionRefusalStoreTest
{

    private static StandardRef primary(String id)
    {
        return new StandardRef(id, StandardRef.Role.PRIMARY);
    }


    @Test
    void everyCompanionTheStoreKnowsIsRefusedBesideItsBase() throws IOException
    {
        Path storeFile = MetadataStoreFixture.storeFile()
                .orElseThrow(() -> new AssertionError("no seeded metadata store: set "
                        + "CDISC_PICKLE_CACHE_DIR (or -Dcdisc.pickle.cache.dir) so "
                        + "MetadataStoreFixture seeds it; a skipped check reads like a clean one"));
        List<String> sendProducts = new ArrayList<>();
        List<String> companions = new ArrayList<>();
        try (MetadataStore store = MetadataStore.open(storeFile))
        {
            for (String key : store.productCatalogue())
            {
                if (key.startsWith("standards/sendig/"))
                {
                    sendProducts.add(key);
                }
            }
        }
        for (String key : sendProducts)
        {
            assertEquals(RunStandard.of(key), RunStandard.from(List.of(primary(key))),
                    key + " alone derives its own run standard");
            String base = BaseIgView.baseKeyFor(key);
            if (base == null)
            {
                continue;
            }
            companions.add(key);
            assertTrue(sendProducts.contains(base),
                    key + "'s base " + base + " is in the store's catalogue");
            assertThrows(StudyValidationException.class,
                    () -> RunStandard.from(List.of(primary(base), primary(key))),
                    base + " + " + key + " must be refused");
            assertThrows(StudyValidationException.class,
                    () -> RunStandard.from(List.of(primary(key), primary(base))),
                    key + " + " + base + " must be refused");
        }
        assertFalse(companions.isEmpty(), "the store's SEND catalogue " + sendProducts
                + " names no companion guide: the walk would prove nothing");
    }
}
