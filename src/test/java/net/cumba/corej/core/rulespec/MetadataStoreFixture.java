package net.cumba.corej.core.rulespec;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreWriter;
import net.cumba.cdisc.metadata.store.pickle.LocalPickleSource;
import net.cumba.cdisc.metadata.store.seed.PickleStoreSeeder;
import net.cumba.cdisc.metadata.store.seed.StoreSeedOptions;
import net.cumba.corej.core.metadata.store.StoreMetadataProviderFactory;
import org.jspecify.annotations.Nullable;

/**
 * The unified metadata store this module's tests read library metadata from — seeded ONCE per JVM
 * from the Python-engine pickle corpus located by {@link PickleCacheLocator} (cache plan step 8g:
 * this module no longer reads pickles directly; {@code PickleStoreSeeder} is the one remaining
 * pickle consumer, and it runs here, at the fixture boundary).
 *
 * <p>
 * Gating is unchanged from the pickle era: when {@link PickleCacheLocator} resolves no directory,
 * {@link #storeFile()} / {@link #factory()} answer empty and callers keep their existing
 * disposition — {@code assumeTrue} skips for the cache-gated tests, a loud failure for
 * {@code LibraryProviderGuardTest}. A directory that resolves but cannot be seeded is an
 * {@link UncheckedIOException}, never a silent skip: a half-readable corpus and an absent one must
 * not look alike in a test log.
 * </p>
 *
 * <p>
 * The store is written to {@code target/metadata-store/store.zip}. A second JVM (another Maven
 * invocation, a rulespec lane after the corpus gate) finds the previous seed and re-seeds it
 * incrementally — plan §5.2 carries already-present CT packages forward without re-reading their
 * pickles, so only the first seed of a clean tree pays for the full corpus read. {@code mvn clean}
 * discards it.
 * </p>
 *
 * <p>
 * ⭐ <b>The published CT roster carries the TS examples' versions</b>
 * ({@code PLAN-corej-engine-gaps-send} G-33, owner ruling GS3 (a′) 2026-10-23: either seeder's
 * enumeration IS the store's published roster, and a package the store was not seeded with reads
 * unpublished). The pickle corpus starts at {@code sdtmct-2014-09-26}; the SDTMIG TS examples cite
 * {@code 2011-06-10} (and {@code 2018-12-21}, which the corpus holds), so a rule on
 * {@code valid_codelist_dates} — {@code CDISC-CG0289}, the landing's {@code COREJ-SDTM-1434} —
 * would report the IG's own example against a store seeded from the pickles alone. A clean seed
 * therefore starts from a baseline manifest that enumerates {@link #PUBLISHED_TS_EXAMPLE_PACKAGES}
 * (holding nothing); the seeder unions the baseline's enumeration with the source's
 * ({@code SeedRun.publishedUnion}) and records the id as published-but-absent. Package ids only —
 * no CDISC content enters the fixture ({@code cdisc-library-access.md}).
 * </p>
 */
public final class MetadataStoreFixture
{

    /**
     * CT package ids the TS examples of the IGs cite and the pickle corpus does not hold, listed in
     * the seeded store's published roster (G-33). Ids only.
     */
    public static final List<String> PUBLISHED_TS_EXAMPLE_PACKAGES = List.of("sdtmct-2011-06-10");

    /** Seed target, relative to the module root (the surefire working directory). */
    private static final Path STORE_FILE = Path.of("target", "metadata-store", "store.zip")
            .toAbsolutePath();

    /** Guards the one-time seeding; private, so no other code can contend on it. */
    private static final Object LOCK = new Object();

    private static boolean initialised;

    private static @Nullable Path storeFile;

    private static @Nullable StoreMetadataProviderFactory factory;

    private MetadataStoreFixture()
    {
    }


    /**
     * Whether the store's published roster already lists {@link #PUBLISHED_TS_EXAMPLE_PACKAGES}; a
     * store that does not open (unreadable, another format) does not.
     */
    private static boolean enumeratesTsExamplePackages(Path aStore)
    {
        try (MetadataStore store = MetadataStore.open(aStore))
        {
            return store.publishedCtPackages().containsAll(PUBLISHED_TS_EXAMPLE_PACKAGES);
        }
        catch (IOException | RuntimeException e)
        {
            // Unreadable or another format: the seeder would re-acquire everything without it,
            // and with it the baseline's enumeration - so start over from the baseline instead.
            return false;
        }
    }


    /**
     * The seeded store file.
     *
     * @return the store zip, or empty when {@link PickleCacheLocator} resolves no pickle corpus to
     *         seed from (callers then skip or fail exactly as they did when the pickle cache itself
     *         was absent)
     */
    public static Optional<Path> storeFile()
    {
        synchronized (LOCK)
        {
            init();
            return Optional.ofNullable(storeFile);
        }
    }


    /**
     * A factory over the seeded store, opened once and shared — the store is read-only after
     * seeding, so one instance serves every test in the JVM.
     *
     * @return the factory, or empty when no pickle corpus resolved (see {@link #storeFile()})
     */
    public static Optional<StoreMetadataProviderFactory> factory()
    {
        synchronized (LOCK)
        {
            init();
            return Optional.ofNullable(factory);
        }
    }


    private static void init()
    {
        if (initialised)
        {
            return;
        }
        initialised = true;
        Optional<Path> pickles = PickleCacheLocator.locate();
        if (pickles.isEmpty())
        {
            return;
        }
        try
        {
            Files.createDirectories(STORE_FILE.getParent());
            if (Files.isRegularFile(STORE_FILE) && !enumeratesTsExamplePackages(STORE_FILE))
            {
                // A store seeded before G-33 (a tree not cleaned since) lacks the ids, and an
                // incremental re-seed only carries an enumeration forward — start over once.
                Files.delete(STORE_FILE);
            }
            if (!Files.isRegularFile(STORE_FILE))
            {
                // G-33: a baseline that holds nothing and enumerates the TS examples' packages as
                // published; the seed below unions it with the pickle corpus's enumeration. A
                // re-seed over the previous store carries the enumeration forward by itself.
                new MetadataStoreWriter().publishedCtPackages(PUBLISHED_TS_EXAMPLE_PACKAGES)
                        .productCatalogue(List.of()).write(STORE_FILE);
            }
            new PickleStoreSeeder(new LocalPickleSource(pickles.get()))
                    .seed(StoreSeedOptions.of(STORE_FILE));
            factory = StoreMetadataProviderFactory.open(STORE_FILE);
            storeFile = STORE_FILE;
        }
        catch (IOException e)
        {
            throw new UncheckedIOException("The pickle corpus at " + pickles.get() + " resolved "
                    + "but could not be seeded into a metadata store at " + STORE_FILE + " — "
                    + "failing loudly rather than skipping, because a broken corpus and an "
                    + "absent one must not produce the same green run.", e);
        }
    }
}
