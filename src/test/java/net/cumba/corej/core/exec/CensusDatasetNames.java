package net.cumba.corej.core.exec;

import java.util.Locale;
import net.cumba.datatable.testkit.MockTable;

/**
 * The engine's dataset-name resolution for the corpus censuses (test scope, twinned): a
 * {@code domain=} literal carrying {@code --} resolved at a dataset exactly as the run resolves it
 * ({@link DatasetIdentity#resolveDatasetWildcard}: {@code SUPP--} on AE is SUPPAE, on APMH SQAPMH,
 * on a SUPP / SQAP primary the parent prefix of Fix #33) — so the route census and the read surface
 * cannot drift from the engine (FOLD-CENFIX L1). The census knows a dataset by its name only: the
 * stand-in table carries that name and a DOMAIN cell of the same value.
 */
public final class CensusDatasetNames
{

    private CensusDatasetNames()
    {
    }


    /**
     * The dataset a {@code domain=} literal names at an evaluated dataset.
     *
     * @param aLiteral
     *            the authored literal ({@code SUPP--}, {@code DM})
     * @param aDataset
     *            the evaluated dataset's name (its domain code)
     * @return the resolved dataset name, upper case
     */
    public static String resolve(String aLiteral, String aDataset)
    {
        String ds = aDataset.toUpperCase(Locale.ROOT);
        net.cumba.datatable.IDataTable t = MockTable.of().name(ds).col("DOMAIN", ds).build();
        String r = DatasetIdentity.resolveDatasetWildcard(aLiteral, t);
        return (r == null ? aLiteral : r).toUpperCase(Locale.ROOT);
    }
}
