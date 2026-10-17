package net.cumba.corej.define.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.cumba.corej.core.rulespec.MetadataStoreFixture;
import net.cumba.corej.core.run.DefineStoreBinding;
import net.cumba.corej.define.conformance.eval.RuleResult;
import net.cumba.corej.define.conformance.rule.ConformanceRule;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code DEFINE-XML-9002} against the REAL CDISC Notes: the metadata store bound through
 * {@link DefineStoreBinding}, as a validation run binds it. The rule runs ALONE.
 *
 * <p>
 * The two fixtures ({@code send-notes-copy-20.xml}: Define-XML 2.0, SEND-IG 3.1 on MetaDataVersion;
 * {@code -21.xml}: Define-XML 2.1, SENDIG 3.1.1 through def:StandardOID) give each BW variable a
 * comment: BWTESTCD's copies its Notes verbatim and BWSTRESC's re-wraps them over lines with a
 * doubled space (both fire), BWORRES's changes the first letter's case and BWSTRESN's is the
 * sponsor's own text (silent), and the sponsor variable BWANCD shares BWTESTCD's comment but has no
 * Notes to copy (silent). The Notes of these four variables are the same in SENDIG 3.1 and 3.1.1
 * (read from the store), so both fixtures give the same two findings.
 * </p>
 */
class DefineXml9002RealStoreTest
{

    private static final @Nullable Path STORE = MetadataStoreFixture.storeFile().orElse(null);

    private static final String ID = "DEFINE-XML-9002";

    private static final String DEFINE_20 = "send-notes-copy-20.xml";

    private static final String DEFINE_21 = "send-notes-copy-21.xml";

    private static final String BWTESTCD = ID
            + " /ItemGroupDef[@OID='IG.BW']/ItemRef[1] = BWTESTCD";

    private static final String BWSTRESC = ID
            + " /ItemGroupDef[@OID='IG.BW']/ItemRef[3] = BWSTRESC";

    @TempDir
    Path tempDir;

    private static Path store()
    {
        assumeTrue(STORE != null, "no metadata store seeded: export CDISC_PICKLE_CACHE_DIR"
                + " (the real-library oracle needs the pickle corpus)");
        return STORE;
    }


    private static ConformanceRule rule()
    {
        List<ConformanceRule> matches = TestRules.load(TestRules.CDISC).stream()
                .filter(r -> ID.equals(r.ruleId())).toList();
        assertEquals(1, matches.size(), ID + ".yaml present");
        return matches.get(0);
    }


    /** The rule's finding lines; the binding is closed after the run, its basis line kept. */
    private static List<String> run(Path aDefine, String aVersion, List<String> aBasis)
    {
        try (DefineStoreBinding binding = DefineStoreBinding.resolve(aDefine, List.of(), store()))
        {
            assertTrue(binding.libraryProvider().isPresent(), binding.libraryBasis());
            Map<String, RuleResult> results = RealStoreDefineRun.evaluate(aDefine, aVersion,
                    binding, Map.of(ID, rule()));
            RealStoreDefineRun.dump("define-xml-9002-" + aDefine.getFileName(), results);
            RealStoreDefineRun.assertAllExecuted(results);
            aBasis.add(binding.libraryBasis());
            aBasis.addAll(binding.missedProducts());
            return RealStoreDefineRun.findingLines(results);
        }
    }


    @Test
    void define21ReportsTheTwoCopiesOfTheStoresNotes()
    {
        List<String> basis = new ArrayList<>();
        assertEquals(List.of(BWTESTCD, BWSTRESC),
                run(RealStoreDefineRun.fixture(DEFINE_21), "2.1", basis));
        assertEquals(1, basis.size(), "no product missed: " + basis);
        assertFalse(basis.get(0).contains("products not held"), basis.get(0));
    }


    @Test
    void define20ReadsTheStandardFromMetaDataVersion()
    {
        List<String> basis = new ArrayList<>();
        assertEquals(List.of(BWTESTCD, BWSTRESC),
                run(RealStoreDefineRun.fixture(DEFINE_20), "2.0", basis));
        assertEquals(1, basis.size(), "no product missed: " + basis);
    }


    @Test
    void theNotesOfTheDeclaredVersionAreCompared()
    {
        // SENDIG 3.0 publishes BWTESTCD's Notes alike but BWSTRESC's otherwise ("for all findings
        // or derived from ... stored in numeric format"), so only BWTESTCD's copy is one there
        Path define = RealStoreDefineRun.variant(DEFINE_21, tempDir, "Version=\"3.1.1\"",
                "Version=\"3.0\"");
        try (DefineStoreBinding binding = DefineStoreBinding.resolve(define, List.of(), store()))
        {
            Optional<String> notes = binding.libraryProvider().orElseThrow()
                    .variableDescription("SENDIG", "3.0", "BW", "BWSTRESC");
            assertTrue(notes.isPresent() && notes.get().contains("for all findings or derived"),
                    "the store's SENDIG 3.0 BWSTRESC Notes: " + notes);
        }
        assertEquals(List.of(BWTESTCD), run(define, "2.1", new ArrayList<>()));
    }


    @Test
    void aSendigDart12DefineHasNoNotesToCopy()
    {
        // the pinned gap: the store's SENDIG-DART 1.2 carries no variable descriptions, so the
        // rule is inert there (it executes and reports nothing)
        Path define = RealStoreDefineRun.variant(DEFINE_21, tempDir,
                "Name=\"SENDIG\" Type=\"IG\" Version=\"3.1.1\"",
                "Name=\"SENDIG-DART\" Type=\"IG\" Version=\"1.2\"");
        assertEquals(List.of(), run(define, "2.1", new ArrayList<>()));
    }


    @Test
    void anSdtmDefineLooksNothingUp()
    {
        // the when: guard drops every ItemRef of an SDTM define, so nothing is compared and
        // nothing is looked up
        Path define = RealStoreDefineRun.variant(DEFINE_21, tempDir,
                "Name=\"SENDIG\" Type=\"IG\" Version=\"3.1.1\"",
                "Name=\"SDTMIG\" Type=\"IG\" Version=\"3.4\"");
        List<String> basis = new ArrayList<>();
        assertEquals(List.of(), run(define, "2.1", basis));
        assertEquals(1, basis.size(), "no product missed: " + basis);
        assertFalse(basis.get(0).contains("products not held"), basis.get(0));
    }
}
