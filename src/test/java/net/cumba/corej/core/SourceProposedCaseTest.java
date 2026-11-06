package net.cumba.corej.core;

import static net.cumba.corej.core.SourceProposedCase.AS_DESCRIBED;
import static net.cumba.corej.core.SourceProposedCase.CORRECTION;
import static net.cumba.corej.core.SourceProposedCase.MISSING_ROW;
import static net.cumba.corej.core.SourceProposedCase.OUT_OF_SCOPE;
import static net.cumba.corej.core.SourceProposedCase.SPLIT;
import static net.cumba.corej.core.SourceProposedCase.classify;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for the plan's one decision function ({@code plans/done/PLAN-source-proposed-block.md}
 * §4 item 8).
 *
 * <p>
 * <b>Synthetic ids on purpose.</b> The corpus scan that consumes this classifier ships in phase 3;
 * it cannot establish that the classifier is <em>right</em>, because whatever answer the classifier
 * gives is the answer the corpus census reports. So the edge cases are exercised here, on
 * hand-built nodes, <b>in both directions</b> — each trap gets a case that must classify one way
 * and a near-twin that must classify the other.
 * </p>
 */
class SourceProposedCaseTest
{

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private static JsonNode withSource(String id) throws IOException
    {
        return YAML.readTree("Core:\n  Id: \"" + id + "\"\nSource:\n  Domains: \"ALL\"\n");
    }


    private static JsonNode withoutSource(String id) throws IOException
    {
        return YAML.readTree("Core:\n  Id: \"" + id + "\"\n");
    }

    // ---------------------------------------------------------------- trap 1: the hyphen


    /**
     * ⭐ {@code -A} is minted, {@code A} is published. 85 corpus rules carry the published shape and
     * must not be read as splits; 54 carry the minted one.
     */
    @ParameterizedTest
    @CsvSource(
    {
            // minted sibling -> SPLIT
            "CDISC-AD0039-A, true", "FDA-SD2247-A, true", "CDISC-CG0014-B, true",
            "PMDA-AD0252-D, true", "FDA-SE2280-B, true",
            // published id ending in a letter -> NOT a sibling
            "PMDA-SD2247A, false", "FDA-SD0008C, false", "PMDA-AD0005B, false",
            "FDA-SD0063A, false", "CDISC-AD0537, false",
    })
    void onlyAHyphenatedSingleCapitalIsAMintedSibling(String id, boolean minted)
    {
        assertEquals(minted, SourceProposedCase.isMintedSibling(id), id);
    }


    /** A rule citing {@code PMDA Validation Rules <row>} under each of {@code standards}. */
    private static JsonNode pmdaCiting(String id, String row, boolean source, String... standards)
        throws IOException
    {
        StringBuilder y = new StringBuilder("Core:\n  Id: \"").append(id).append("\"\n");
        if (source)
        {
            y.append("Source:\n  Domains: \"ADSL, ADAMOTHER\"\n");
        }
        y.append("Standards:\n- Organization: \"PMDA\"\n  Standards:\n");
        for (String std : standards)
        {
            y.append("  - Name: \"").append(std).append("\"\n    Version: \"1.3\"\n")
                    .append("    References:\n    - Origin: \"PMDA Validation Rules\"\n")
                    .append("      Rule_Identifier:\n        Id: \"").append(row).append("\"\n");
        }
        return YAML.readTree(y.toString());
    }


    /**
     * ⭐ A PMDA {@code SD} / {@code CT} {@code -letter} id whose every PMDA citation sits under
     * ADaMIG carries the {@code ADaM Rules} tab's OWN published row (the ADaM-scoped siblings of
     * meta PLAN-family-sheet-coverage U3): it narrows nothing, so it is {@code AS_DESCRIBED}, not a
     * split owing a proposal. Every neighbour of that shape stays {@code SPLIT}: the same id once
     * it also cites the row under SDTMIG, without a Source, or in another family.
     */
    @Test
    void anAdamTabSiblingCarriesItsOwnRowAndIsNotASplit() throws IOException
    {
        assertEquals(AS_DESCRIBED,
                classify(pmdaCiting("PMDA-SD0037-A", "SD0037", true, "ADaMIG"), "PMDA-SD0037-A"));
        assertEquals(AS_DESCRIBED, classify(
                pmdaCiting("PMDA-CT2004-A", "CT2004", true, "ADaMIG", "ADaMIG"), "PMDA-CT2004-A"));
        assertEquals(SPLIT, classify(
                pmdaCiting("PMDA-SD0037-A", "SD0037", true, "ADaMIG", "SDTMIG"), "PMDA-SD0037-A"));
        assertEquals(SPLIT,
                classify(pmdaCiting("PMDA-SD0037-A", "SD0037", true, "SDTMIG"), "PMDA-SD0037-A"));
        assertEquals(SPLIT,
                classify(pmdaCiting("PMDA-SD0037-A", "SD0037", false, "ADaMIG"), "PMDA-SD0037-A"));
        assertEquals(SPLIT,
                classify(pmdaCiting("PMDA-AD0256-A", "AD0256", true, "ADaMIG"), "PMDA-AD0256-A"));
        assertEquals(SPLIT,
                classify(pmdaCiting("FDA-SD0037-A", "SD0037", true, "ADaMIG"), "FDA-SD0037-A"));
        assertEquals(SPLIT, classify(withSource("PMDA-SD0037-A"), "PMDA-SD0037-A"));
    }


    @Test
    void aPublishedLetterSuffixedIdIsClassifiedByItsRowNotByItsSuffix() throws IOException
    {
        // PMDA-SD2247A is PMDA's own published id. Its near-twin FDA-SD2247-A is minted here.
        assertEquals(AS_DESCRIBED, classify(withSource("PMDA-SD2247A"), "PMDA-SD2247A"));
        assertEquals(SPLIT, classify(withoutSource("FDA-SD2247-A"), "FDA-SD2247-A"));
    }


    @Test
    void theParentOfASiblingIsItsIdLessTheSuffixAndNullOtherwise()
    {
        assertEquals("CDISC-AD0039", SourceProposedCase.parentOf("CDISC-AD0039-A"));
        assertEquals("FDA-SE2280", SourceProposedCase.parentOf("FDA-SE2280-B"));
        assertNull(SourceProposedCase.parentOf("PMDA-SD2247A"));
        assertNull(SourceProposedCase.parentOf("CDISC-SEND-0243.1"));
    }

    // ---------------------------------------------------------------- trap 2: the dot


    /**
     * ⚠ {@code CDISC-SEND-0243.1} is a SENDIG id fragment, not a coreJ suffix — 38 corpus rules
     * carry the shape. The register spells it {@code CDISC-SEND-0243-1} and is <b>wrong</b>; that
     * hyphenated spelling exists in no corpus file, so reading the register's spelling as a sibling
     * would invent a split that has no rule.
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "CDISC-SEND-0243.1", "CDISC-SEND-0240.1", "CDISC-SEND-0353.1"
    })
    void aDottedSendIdIsNotASibling(String id) throws IOException
    {
        assertFalse(SourceProposedCase.isMintedSibling(id), id);
        assertEquals(AS_DESCRIBED, classify(withSource(id), id));
        // and the tail it yields cannot reach the minted band, which is the only use of the value
        assertTrue(SourceProposedCase.numericTail(id) < SourceProposedCase.MINTED_BAND_FLOOR, id);
    }

    // ---------------------------------------------------------------- trap 3: Core.Status


    /**
     * ⭐⭐ {@code Core.Status} is NOT consulted, and these three rules are why (plan §3.1 finding
     * {@code P0-F3}). The prefix count is 31 — the ruled figure; the {@code Core.Status} count is
     * 32. Classifying on status would take two rules that carry real published rows out of scope
     * and pull one draft in.
     */
    @Test
    void coreStatusIsIgnoredWhereItDisagreesWithTheIdPrefix() throws IOException
    {
        // Status: "Draft" but in a sheet-bearing family AND carrying a verbatim Source.
        JsonNode ad0898 = YAML.readTree("Core:\n  Id: \"CDISC-AD0898\"\n  Status: \"Draft\"\n"
                + "Source:\n  Class: \"ALL\"\n");
        assertEquals(AS_DESCRIBED, classify(ad0898, "CDISC-AD0898"));
        JsonNode pmdaAd0304 = YAML.readTree("Core:\n  Id: \"PMDA-AD0304\"\n  Status: \"Draft\"\n"
                + "Source:\n  Message: \"m\"\n");
        assertEquals(AS_DESCRIBED, classify(pmdaAd0304, "PMDA-AD0304"));

        // DRAFT- prefixed but Status: "Published" — still out of scope, because no sheet exists.
        JsonNode draft = YAML.readTree("Core:\n  Id: \"DRAFT-110004\"\n  Status: \"Published\"\n");
        assertEquals(OUT_OF_SCOPE, classify(draft, "DRAFT-110004"));
    }

    // ---------------------------------------------------------------- the minted band


    /**
     * ⛔ The three published {@code 9999}s are the reason the band test reads the {@code Source} and
     * not a name list. Owner ruling A (2026-08-25) WITHDREW the ruling that had called their
     * {@code Source} blocks fabricated: {@code UNRECOGNIZED} occurs in two workbooks in exactly
     * those cells, and {@code SD9999} / {@code AD9999} are published ids. They keep their
     * {@code Source}, owe no proposal and get no entry — which falls out of "has a Source" without
     * anyone maintaining an exception list.
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "FDA-SD9999", "PMDA-SD9999", "PMDA-AD9999"
    })
    void aBandIdThatCarriesAPublishedRowIsNotMissingItsRow(String id) throws IOException
    {
        assertTrue(SourceProposedCase.numericTail(id) >= SourceProposedCase.MINTED_BAND_FLOOR, id);
        assertEquals(AS_DESCRIBED, classify(withSource(id), id));
    }


    /**
     * A band id without a {@code Source} is a MISSING_ROW — the classifier's case for a mint the
     * catalogue publishes no row for. Synthetic ids: since 2026-11-03 the corpus holds none (the
     * last, {@code FDA-SD9713} / {@code PMDA-SD9713}, left their families with meta
     * PLAN-family-sheet-only-cleanup U3), which {@code SourceProposedGuardTest} asserts through
     * {@link SourceProposedCase#bandViolations}.
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "FDA-SD9001", "PMDA-SD9713"
    })
    void aBandIdWithNoPublishedRowIsAMissingRow(String id) throws IOException
    {
        assertEquals(MISSING_ROW, classify(withoutSource(id), id));
    }


    /**
     * ⛔⛔ The single-variable splits of a generic <i>"required variables cannot be null"</i> row are
     * <b>splits</b>, not missing rows (owner ruling I, 2026-08-26 — the ruling that stopped 32
     * escalations against rows that exist). Since 2026-11-03 they carry {@code <row>-<letter>}
     * names (FDA / PMDA {@code SD0002-A} …, {@code CDISC-SEND-0012-B} …), so the sibling suffix
     * classes them and names the row they split; the near-twin in the band ({@code FDA-SD9701},
     * their old spelling) would now be a missing row.
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "FDA-SD0002-A", "FDA-SD0002-K", "FDA-SD0002-M", "PMDA-SD0002-A", "PMDA-SD0002-K",
            "CDISC-SEND-0012-B", "CDISC-SEND-0012-G"
    })
    void aGenericRowSplitIsASplitAndNamesItsRow(String id) throws IOException
    {
        assertEquals(SPLIT, classify(withoutSource(id), id));
        assertEquals(id.substring(0, id.length() - 2), SourceProposedCase.parentOf(id));
        assertEquals(MISSING_ROW, classify(withoutSource("FDA-SD9701"), "FDA-SD9701"));
    }


    /**
     * The positive band guard (meta PLAN-family-sheet-only-cleanup review M7), both directions on
     * synthetic populations — the planted controls of the corpus assertion: a new mint and a lost
     * published row each red it; the published rows alone, plus out-of-scope band ids and ordinary
     * ids, are clean.
     */
    @Test
    void theBandGuardSeesANewMintAndALostPublishedRow()
    {
        java.util.List<String> clean = new java.util.ArrayList<>(
                SourceProposedCase.PUBLISHED_BAND_ROWS);
        clean.addAll(java.util.List.of("CORE-009706", "COREJ-SDTM-9990", "DRAFT-900026",
                "FDA-SD0002-A", "PMDA-SD2247A", "CDISC-SEND-0243.1"));
        assertEquals(java.util.List.of(), SourceProposedCase.bandViolations(clean));

        java.util.List<String> minted = new java.util.ArrayList<>(clean);
        minted.add("FDA-SD9701");
        minted.add("CDISC-CG9670");
        assertEquals(java.util.List.of("minted: CDISC-CG9670", "minted: FDA-SD9701"),
                SourceProposedCase.bandViolations(minted));

        java.util.List<String> lost = new java.util.ArrayList<>(clean);
        lost.remove("PMDA-AD9999-A");
        assertEquals(java.util.List.of("missing: PMDA-AD9999-A"),
                SourceProposedCase.bandViolations(lost));
    }


    @ParameterizedTest
    @CsvSource(
    {
            "FDA-SD9701, 9701", "CDISC-SEND-0012-G, 12", "FDA-SD0008C, 8", "FDA-SD2247-A, 2247",
            "CDISC-AD0039, 39", "PMDA-SD2247A, 2247"
    })
    void theNumericTailReadsPastBothSuffixShapes(String id, int tail)
    {
        assertEquals(tail, SourceProposedCase.numericTail(id), id);
    }


    /** A rule just below the band floor is an ordinary published rule, not a minted one. */
    @Test
    void theBandFloorIsExclusiveBelow() throws IOException
    {
        assertEquals(AS_DESCRIBED, classify(withoutSource("FDA-SD8999"), "FDA-SD8999"));
        assertEquals(MISSING_ROW, classify(withoutSource("FDA-SD9000"), "FDA-SD9000"));
    }

    // ---------------------------------------------------------------- out of scope, and precedence


    @ParameterizedTest
    @ValueSource(strings =
    {
            "CORE-000097", "CORE-009706", "CORE-000505-A", "DRAFT-900026", "DRAFT-110004"
    })
    void coreAndDraftAreOutOfScopeWhateverElseTheyLookLike(String id) throws IOException
    {
        assertEquals(OUT_OF_SCOPE, classify(withoutSource(id), id));
    }


    /**
     * ⭐ Precedence is load-bearing, not incidental. {@code CORE-000505-A} is BOTH a minted sibling
     * and a {@code CORE} rule, and {@code CORE-009706} is BOTH in the band and named by a register
     * correction proposal — ruling F puts {@code CORE} first in both cases, which is what removes
     * 536 rules "in one sentence" and is why the 9 {@code CORE} siblings and 6 {@code CORE-0097xx}
     * band members never reach the seeding population.
     */
    @Test
    void outOfScopeOutranksEveryOtherCase() throws IOException
    {
        assertTrue(SourceProposedCase.isMintedSibling("CORE-000505-A"));
        assertEquals(OUT_OF_SCOPE, classify(withoutSource("CORE-000505-A"), "CORE-000505-A"));

        assertTrue(
                SourceProposedCase.CORRECTION_RULES.stream()
                        .noneMatch(SourceProposedCase::isOutOfScope),
                "ruling F: no CORE/DRAFT id may be seeded");
        assertEquals(OUT_OF_SCOPE, classify(withoutSource("CORE-009706"), "CORE-009706"));
    }


    /**
     * A split child keeps its case whether or not it has been given the parent's row yet: 36 of the
     * 45 carry a {@code Source} today and 9 do not, and phase 3b restores 7 of the 9 by tool.
     */
    @Test
    void aSplitIsASplitWithOrWithoutARestoredSource() throws IOException
    {
        assertEquals(SPLIT, classify(withSource("CDISC-AD0039-A"), "CDISC-AD0039-A"));
        assertEquals(SPLIT, classify(withoutSource("CDISC-CG0285-A"), "CDISC-CG0285-A"));
    }

    // ---------------------------------------------------------------- the correction population


    /**
     * ⭐ 26 — 29 less the seven ruling J removed, plus three whose proposal sits in a Status cell
     * (25), plus {@code CDISC-CG0022} (sheet issue #286, rule round 2026-10-03); 29 since
     * 2026-11-01 with {@code CDISC-CG0013}, {@code PMDA-AD0339}, {@code PMDA-AD0137} (#459 - #461,
     * PACK K rule round); 30 with {@code CDISC-CG0227} (#465); 32 with {@code FDA-SD1263} /
     * {@code PMDA-SD1263} (#466 / #467). owner ruling J removed the seven rules whose register
     * entry raised a <em>question</em> rather than naming a corrected cell, each measured against
     * its own {@code Source} and found to implement it. Membership is <b>rule-first</b>: an entry
     * existing does not put a rule in this population; the rule must actually diverge from its row.
     */
    @Test
    void theCorrectionPopulationIsThirtyFourNamedRulesAndNoneOverlapsAnotherCase()
        throws IOException
    {
        assertEquals(34, SourceProposedCase.CORRECTION_RULES.size());
        for (String id : SourceProposedCase.CORRECTION_RULES)
        {
            assertFalse(SourceProposedCase.isMintedSibling(id), id + " would classify as SPLIT");
            assertTrue(SourceProposedCase.numericTail(id) < SourceProposedCase.MINTED_BAND_FLOOR,
                    id + " would classify as MISSING_ROW");
            assertEquals(CORRECTION, classify(withSource(id), id), id);
        }
    }


    /**
     * ⚠ The one shape the enumeration cannot express, stated so it is a known limit rather than a
     * surprise: a rule whose sheet row is wrong but which <em>no</em> register entry has a written
     * proposal for classifies {@code AS_DESCRIBED}. That is the ruled boundary (open question 3) —
     * the discovery hunt that would find such rules is a separate effort, and the population grows
     * when it runs, not before.
     */
    @Test
    void anUnreportedSheetDefectClassifiesAsDescribed() throws IOException
    {
        assertEquals(AS_DESCRIBED, classify(withSource("CDISC-CG0001"), "CDISC-CG0001"));
    }


    /**
     * ⛔ The seven ruling-J removals, pinned BY NAME so the population cannot drift back.
     *
     * <p>
     * Six implement their sheet row outright; {@code PMDA-SD1029} fails the test in the other
     * direction (it asserts <em>less</em> than its row) and is out because {@code Source_Proposed}
     * records a row we wish were different, not a rule we know is incomplete.
     * </p>
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "FDA-SD1135", "FDA-SD1340", "PMDA-SD1340", "FDA-SD1029", "PMDA-SD1029", "FDA-SD1023",
            "CDISC-SEND-0103"
    })
    void aRuleThatAlreadyImplementsItsSheetRowIsNotACorrection(String id) throws IOException
    {
        assertFalse(SourceProposedCase.CORRECTION_RULES.contains(id), id);
        assertEquals(AS_DESCRIBED, classify(withSource(id), id));
    }
}
