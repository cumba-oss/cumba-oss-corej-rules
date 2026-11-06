package net.cumba.corej.core;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;

/**
 * The total taxonomy of {@code plans/done/PLAN-source-proposed-block.md} §0.1: which of the five
 * cases a rule falls into, and therefore whether it owes a {@code Source_Proposed} block.
 *
 * <p>
 * <b>Total and disjoint.</b> Every rule in {@code rules-src/checks/**} lands in exactly one case.
 * Measured by run at HEAD {@code 59a74dee1} (plan §3.1): {@code AS_DESCRIBED} 3 158 + {@code SPLIT}
 * 76 + {@code MISSING_ROW} 9 + {@code CORRECTION} 25 + {@code OUT_OF_SCOPE} 536 = <b>3 804</b>, the
 * whole corpus, with all three pairwise intersections of the seeded cases empty.
 * </p>
 *
 * <p>
 * <b>This is the plan's ONE decision function.</b> Phase 1 ships it with the unit tests below;
 * phase 3 ships the corpus assertions that consume it ({@code SourceProposedGuardTest}). Splitting
 * it that way is deliberate: a classifier that is only ever exercised by the corpus scan cannot be
 * shown to be right about the edge cases, because the corpus contains whichever answer it gives.
 * </p>
 *
 * <h2>⛔ Three traps this classifier is built around, each measured in the corpus</h2>
 * <ol>
 * <li><b>A published {@code nnnnA} id is NOT a minted sibling.</b> {@code -A} (hyphen, one capital)
 * is coreJ's minted-sibling suffix; {@code A} welded straight onto the digits is an id the
 * authority itself publishes. <b>85 corpus rules</b> carry the published shape — {@code
 * FDA-SD0008C}, {@code PMDA-SD2247A}, {@code PMDA-AD0005B} … — against 54 that carry the minted
 * one. Reading the published shape as a split would put 85 rules into a seeding population they do
 * not belong to.</li>
 * <li><b>A dotted {@code CDISC-SEND-0243.1} is NOT a sibling either.</b> <b>38 corpus rules</b>
 * carry a {@code .1} tail; it is a SENDIG rule-id fragment, not a coreJ suffix. ⚠ The register
 * spells this id with a hyphen ({@code CDISC-SEND-0243-1}) and is <em>wrong</em> — the corpus
 * filename and {@code Core.Id} both use the dot.</li>
 * <li>⭐ <b>{@code Core.Status} is deliberately NOT consulted.</b> It disagrees with the {@code
 * DRAFT-} id prefix on <b>three</b> rules (plan §3.1 finding {@code P0-F3}): {@code DRAFT-110004}
 * is {@code Status: "Published"}, while {@code CDISC-AD0898} and {@code PMDA-AD0304} were
 * {@code Status: "Draft"} in sheet-bearing families <em>and both carry a verbatim {@code
 * Source}</em> (both {@code Published} since the PACK L rule round, 2026-11-05). The ruled figure
 * is <b>31</b> DRAFT rules, which is the id-prefix count (the {@code Core.Status} count is 32) — so
 * the <b>prefix is the key</b>. Classifying on status would strip two rules with real sheet rows of
 * their obligations and hand one draft an obligation it cannot meet.</li>
 * </ol>
 */
public enum SourceProposedCase
{

    /** Implemented as the sheet row describes it: verbatim {@code Source}, no proposal owed. */
    AS_DESCRIBED,

    /**
     * One sheet row expressed as several rules. Each child carries the parent's verbatim row as its
     * {@code Source} and its own precised row as {@code Source_Proposed}. ⛔ <b>No sheet issue is
     * filed for a split</b> (owner ruling G, 2026-08-25) — a split is a coreJ implementation
     * detail, not an ask of the authority — so {@code Sheet_Issue} is optional here and required
     * everywhere else.
     */
    SPLIT,

    /** A minted rule in the {@code 9###} band: the catalogue publishes no row for it at all. */
    MISSING_ROW,

    /**
     * The sheet row is wrong and a register entry already carries a written correction proposal.
     */
    CORRECTION,

    /** {@code CORE} and {@code DRAFT}: no sheet exists, so no row can be proposed (ruling F). */
    OUT_OF_SCOPE;

    /**
     * The {@code correction} population: the rules a register entry already carries a written
     * {@code Correction proposal} for.
     *
     * <p>
     * ⛔ <b>Enumerated, not derived, and that is the ruled boundary</b> (open question 3, confirmed
     * 2026-08-26). Membership is decided by a human having written a proposal in the register — it
     * is not inferrable from the rule. The systematic {@code Check}-vs-{@code Source} discovery
     * hunt that would grow this population is deliberately a separate effort, so on the day this
     * plan lands a rule is a {@code CORRECTION} <em>only</em> if it is named here.
     * </p>
     *
     * <p>
     * Re-derived by run 2026-08-26: 42 non-empty {@code Correction proposal} cells − 12 reading
     * <i>"Nothing to ask"</i> / <i>"Send nothing"</i> / <i>"No sheet author exists"</i> = 30 rows
     * naming 31 distinct ids − <b>2</b> {@code CORE} (ruling F: {@code CORE-000579},
     * {@code CORE-009706}) = 29 − <b>7</b> (ruling J: {@code FDA-SD1135}, {@code FDA-SD1340},
     * {@code PMDA-SD1340}, {@code FDA-SD1029}, {@code PMDA-SD1029}, {@code FDA-SD1023},
     * {@code CDISC-SEND-0103}) = 22 + <b>3</b> found only once the extraction was widened past the
     * {@code Correction proposal} column header ({@code CDISC-AD0794}, {@code CDISC-SEND-0293},
     * {@code PMDA-SD1086}) = <b>25</b>.
     * </p>
     *
     * <p>
     * ⭐ <b>26 since 2026-10-03</b>: {@code CDISC-CG0022}, sheet issue #286 (rule round 2026-10-03,
     * owner: <i>"accept a LNKGRP that RELREC relates to a LNKID in another domain. and file a sheet
     * issue"</i>). The register entry carries the written correction proposal.
     * </p>
     *
     * <p>
     * ⭐ <b>29 since 2026-11-01</b> (PACK K rule round): {@code CDISC-CG0013} (sheet issue #459,
     * TS's TSVALn continuation exempted per TS Assumption 4), {@code PMDA-AD0339} /
     * {@code PMDA-AD0137} (#460 / #461, Scope BDS / MDBDS does not reach the sheet's ADAMOTHER); 30
     * with {@code CDISC-CG0227} (#465, MH excluded: MHENRF is anchored on RFSTDTC); 32 with
     * {@code FDA-SD1263} / {@code PMDA-SD1263} (#466 / #467, SDTMIG 3.4 names the organism
     * identification MCORGIDN); 34 with {@code FDA-SD1109} / {@code PMDA-SD1109} (#487 / #488,
     * 2026-11-02: SDTMIG 3.4 EX assumption c requires EX only for studies with protocol-specified
     * study treatment). Each register entry carries the written correction proposal.
     * </p>
     *
     * <p>
     * ⚠ This derivation read <i>"= 29"</i> above a {@code Set.of} holding 22, and then 25, for two
     * review cycles — the retracted pre-ruling-J arithmetic left in the <b>shipped class
     * javadoc</b>, which is the first thing the next reader trusts. Restated in full so each step
     * is checkable rather than merely arriving at the right total.
     * </p>
     */
    public static final Set<String> CORRECTION_RULES = Set.of("CDISC-AD0167", "CDISC-AD0222",
            "CDISC-AD0346", "CDISC-AD0552", "CDISC-AD0565", "CDISC-AD0566", "CDISC-AD0567",
            "CDISC-AD0568", "CDISC-AD0569", "CDISC-AD0583", "CDISC-AD0587", "CDISC-AD0749",
            "CDISC-AD0794", "CDISC-CG0013", "CDISC-CG0022", "CDISC-CG0227", "CDISC-CG0348",
            "CDISC-CG0625", "CDISC-CG0634", "CDISC-CG0637", "CDISC-CG0647", "CDISC-SEND-0293",
            "FDA-SD1109", "FDA-SD1263", "PMDA-AD0137", "PMDA-AD0201", "PMDA-AD0339", "PMDA-AD0482",
            "PMDA-AD0483", "PMDA-AD0484", "PMDA-AD0485", "PMDA-SD1086", "PMDA-SD1109",
            "PMDA-SD1263");

    /** The lowest numeric tail that counts as a coreJ-minted id rather than a published one. */
    public static final int MINTED_BAND_FLOOR = 9000;

    /**
     * ⭐ The authority-family {@code 9###} band is <b>exactly the rows the authorities publish</b>:
     * FDA {@code SD9999}, PMDA {@code SD9999}, PMDA {@code AD9999} and its minted sibling {@code
     * PMDA-AD9999-A} (owner ruling A, 2026-08-25: their {@code Source} blocks are the published
     * rows). A positive roster (meta PLAN-family-sheet-only-cleanup review M7), asserted against
     * the corpus by {@code SourceProposedGuardTest.theMintedBandHoldsOnlyThePublishedRows}: a new
     * {@code 9###} mint in a publisher family reds it, as does a published row leaving.
     *
     * <p>
     * ⚑ History. Until 2026-11-03 the band also held the coreJ mints — the dataset-presence rules
     * the catalogue genuinely publishes no row for ({@code MISSING_ROW_RULES}, last {@code
     * FDA-SD9713} / {@code PMDA-SD9713}) and the 32 single-variable splits of the generic
     * <i>"required variables cannot be null"</i> rows ({@code GENERIC_ROW_SPLITS}: FDA / PMDA
     * {@code SD0002}, SDTMIG {@code CG0014}, SEND {@code SEND12}; owner ruling I, 2026-08-26).
     * Owner D4 (2026-11-03) moved every mint with a sheet home to that row — the splits took {@code
     * <row>-<letter>} names, which {@link #isMintedSibling} classes — and the homeless left their
     * families, so both rosters emptied and were removed (review M6). A mint that is not a sibling
     * now has no place in a publisher family (memory {@code cdisc-family-sheet-conformance-only}:
     * new rule ideas go to {@code COREJ}).
     * </p>
     */
    public static final Set<String> PUBLISHED_BAND_ROWS = Set.of("FDA-SD9999", "PMDA-SD9999",
            "PMDA-AD9999", "PMDA-AD9999-A");

    /**
     * The ids of {@code corpusIds} that break {@link #PUBLISHED_BAND_ROWS} in either direction,
     * sorted: an in-scope id in the {@code 9###} band that is not a published row ({@code "minted:
     * <id>"}), and a published row the corpus no longer carries ({@code "missing: <id>"}).
     * Out-of-scope families ({@code CORE}, {@code COREJ}, {@code DRAFT}) are not a publisher's
     * band.
     *
     * @param corpusIds
     *            every {@code Core.Id} of the authored corpus
     * @return the violations, empty when the band is exactly the published rows
     */
    public static java.util.List<String> bandViolations(java.util.Collection<String> corpusIds)
    {
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        Set<String> seen = new java.util.HashSet<>();
        for (String id : corpusIds)
        {
            if (!isOutOfScope(id) && numericTail(id) >= MINTED_BAND_FLOOR)
            {
                seen.add(id);
                if (!PUBLISHED_BAND_ROWS.contains(id))
                {
                    out.add("minted: " + id);
                }
            }
        }
        for (String id : PUBLISHED_BAND_ROWS)
        {
            if (!seen.contains(id))
            {
                out.add("missing: " + id);
            }
        }
        return java.util.List.copyOf(out);
    }


    /**
     * Classifies one rule. {@code rule} is the parsed {@code rules-src} node; {@code id} is its
     * {@code Core.Id}, which is identical to the filename stem on all 3 804 corpus files (verified
     * by run — zero differ, zero repeat).
     *
     * @param rule
     *            the parsed rule node, read only for the presence of a {@code Source} block
     * @param id
     *            the rule's {@code Core.Id}
     * @return the one case it falls into
     */
    public static SourceProposedCase classify(JsonNode rule, String id)
    {
        if (isOutOfScope(id))
        {
            return OUT_OF_SCOPE;
        }
        if (isMintedSibling(id) && !isAdamTabSibling(rule, id))
        {
            return SPLIT;
        }
        // MISSING_ROW is the minted band MINUS the ids whose rows the authority does publish
        // (PUBLISHED_BAND_ROWS — owner ruling A, 2026-08-25, which WITHDREW the ruling that had
        // called their Source blocks fabricated). Carrying a Source is what excludes them, so this
        // test is never a name list. Since 2026-11-03 the corpus holds no MISSING_ROW rule
        // (bandViolations); the case stays for the classifier's totality.
        if (numericTail(id) >= MINTED_BAND_FLOOR && !rule.hasNonNull("Source"))
        {
            return MISSING_ROW;
        }
        if (CORRECTION_RULES.contains(id))
        {
            return CORRECTION;
        }
        return AS_DESCRIBED;
    }


    /**
     * {@code CORE}, {@code COREJ} and {@code DRAFT} publish no sheet. ⚠ By id prefix — see trap 3
     * in the class doc. ({@code COREJ}: meta PLAN-corej-family-landing §2.4 — the coreJ family is
     * authored in the rule catalog, not proposed to a publisher's sheet; counted as
     * {@code as-described} it would pollute the catalog {@code Q141} census.)
     */
    public static boolean isOutOfScope(String id)
    {
        return id.startsWith("CORE-") || id.startsWith("COREJ-") || id.startsWith("DRAFT-");
    }


    /**
     * ⭐ An ADaM-tab sibling (meta PLAN-family-sheet-coverage U3, 2026-11-06): a PMDA {@code SD} /
     * {@code CT} {@code -letter} id that carries a {@code Source} and cites its row under ADaMIG
     * only. The PMDA {@code ADaM Rules} tab lists 22 {@code SD} / {@code CT} rows of its own; the
     * {@code -letter} only keeps the id apart from the SDTMIG carrier of the {@code SDTM Rules}
     * row. Such a rule carries its OWN published row verbatim and narrows nothing, so it is
     * {@link #AS_DESCRIBED}: a proposal would equal its Source, which
     * {@code SourceProposedGuardTest.noAdoptedProposalIsStillCarried} reads as adopted. Its Source
     * is guarded against the ADaM tab by {@code ShippedSourceBlockMatchesWorkbookTest}. A sibling
     * that narrows the SAME row (also citing it under SDTMIG, or an {@code AD} id) stays
     * {@link #SPLIT}. Mirrored by {@code scripts/gen-source-proposed-manifest.py}.
     */
    public static boolean isAdamTabSibling(JsonNode rule, String id)
    {
        if (!(id.startsWith("PMDA-SD") || id.startsWith("PMDA-CT")) || !rule.hasNonNull("Source"))
        {
            return false;
        }
        boolean cited = false;
        for (JsonNode authority : rule.path("Standards"))
        {
            for (JsonNode std : authority.path("Standards"))
            {
                for (JsonNode ref : std.path("References"))
                {
                    if ("PMDA Validation Rules".equals(ref.path("Origin").asText()))
                    {
                        if (!"ADaMIG".equals(std.path("Name").asText()))
                        {
                            return false;
                        }
                        cited = true;
                    }
                }
            }
        }
        return cited;
    }


    /**
     * A coreJ-minted sibling: {@code -} followed by exactly one capital at the end of the id.
     *
     * <p>
     * ⚠ The hyphen is the whole distinction (trap 1). {@code PMDA-SD2247A} is published by PMDA and
     * is not a sibling; {@code FDA-SD2247-A} is minted here and is.
     * </p>
     */
    public static boolean isMintedSibling(String id)
    {
        int n = id.length();
        return n >= 3 && id.charAt(n - 2) == '-' && id.charAt(n - 1) >= 'A'
                && id.charAt(n - 1) <= 'Z';
    }


    /**
     * The row a split was split out of: the parent rule's {@code Core.Id} for a minted {@code -A}
     * sibling, {@code null} for every other id (the generic-row splits took sibling names
     * 2026-11-03, see {@link #PUBLISHED_BAND_ROWS}).
     */
    public static String parentOf(String id)
    {
        return isMintedSibling(id) ? id.substring(0, id.length() - 2) : null;
    }


    /**
     * The id's numeric tail, or {@code -1} when it does not end in one.
     *
     * <p>
     * Reads back from the end over the sibling suffix ({@code -A}) and a published letter suffix
     * ({@code C} in {@code FDA-SD0008C}), then over the digits. ⚠ A dotted {@code
     * CDISC-SEND-0243.1} therefore yields {@code 1}, not {@code 243} — harmless, because the only
     * question asked of this value is whether it reaches {@link #MINTED_BAND_FLOOR}, and {@code 1}
     * does not. Trap 2.
     * </p>
     */
    public static int numericTail(String id)
    {
        int end = id.length();
        if (isMintedSibling(id))
        {
            end -= 2;
        }
        if (end > 0 && id.charAt(end - 1) >= 'A' && id.charAt(end - 1) <= 'Z')
        {
            end--;
        }
        int start = end;
        while (start > 0 && Character.isDigit(id.charAt(start - 1)))
        {
            start--;
        }
        return start == end ? -1 : Integer.parseInt(id.substring(start, end));
    }
}
