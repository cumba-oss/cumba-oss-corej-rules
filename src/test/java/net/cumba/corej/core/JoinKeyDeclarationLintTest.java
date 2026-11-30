package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.cumba.corej.core.model.MatchDataset;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.VariableRequirement;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The join-key authoring gate, ARMED: every keyed {@code Match_Datasets} entry of the authored
 * corpus declares its key columns in {@code Requirements.Variables}, so a study missing a key
 * <b>skips</b> the rule instead of fanning out (a key column on one side only leaves the key with a
 * WARNING, owner ruling {@code REG-Q3}) or reaching the no-key-column execution error (every key
 * absent on both sides, {@code JKM R7}'s all-absent half).
 *
 * <p>
 * Source: {@code PLAN-join-key-authoring-gate} (meta repo) — owner rulings §6 Q1 (all keyed
 * entries), Q2 as amended (the PAIRING gate: one {@code All_Or_None} group per key column), Q3 (arm
 * this ratchet at the end), Q5 (expansion templates), Q6 (self-joins take their group like any
 * other entry) and Q9 (the first key is also bare in {@code All}). The owner's original wording,
 * <i>"make it mandatory … for now only on new and edited rules"</i>, described the period before a
 * ratchet existed; the sweep made every entry comply, which is what makes this check non-vacuous.
 * </p>
 *
 * <h2>The shape rules — no named exemption list</h2>
 * <table>
 * <caption>required declaration per key column</caption>
 * <tr>
 * <th>entry shape</th>
 * <th>required</th>
 * </tr>
 * <tr>
 * <td>ordinary ({@code Name: DS}) — single- or multi-key, any {@code Join_Type}, self-joins
 * included</td>
 * <td>an {@code All_Or_None} group holding the bare key and {@code DS.KEY} (a sided key:
 * {@code LEFT} and {@code DS.RIGHT}), whose every member is a side of THAT key; plus the entry's
 * <b>first</b> key bare in {@code All}</td>
 * </tr>
 * <tr>
 * <td>{@code Child: true} (SUPP--, CO, SQ--, RELREC primaries)</td>
 * <td>every key bare in {@code All}; nothing on the parent side, which is resolved per row — and no
 * group naming the key, unless an ordinary entry of the same rule keys on it too. The corpus shape
 * is {@code [STUDYID, USUBJID, IDVAR, IDVARVAL]} (FU-6 of {@code PLAN-merge-followups}): the
 * engine's subject key is the declared keys minus the pointer, so {@code STUDYID} joins it only
 * when declared, and a pooled package is unique per {@code (STUDYID, USUBJID)} only — every corpus
 * Child entry keys {@code STUDYID} ({@link #everyKeyedJoinDeclaresItsKey()})</td>
 * </tr>
 * <tr>
 * <td>expansion template ({@code &}-token name or key)</td>
 * <td>the first key bare in {@code All} when it is not a token; token keys and the {@code &DOM&.}
 * half are exempt BY CONSTRUCTION — loader gate R6 bars an expansion token from
 * {@code Requirements.Variables}</td>
 * </tr>
 * </table>
 *
 * <p>
 * ⚑ A group may carry the same bare key paired with SEVERAL joined datasets ({@code FDA-SD9749}
 * joins DM and AE on {@code USUBJID}: {@code [USUBJID, DM.USUBJID, AE.USUBJID]}). Two separate
 * groups would repeat {@code USUBJID} across groups, which the loader reports as a WARNING (its
 * ruling D4) and {@code CrossCorpusDerivationTest} holds the shipped corpus to zero warnings; the
 * merged group is presence-equivalent, because all-or-none is transitive through the shared bare
 * member.
 * </p>
 *
 * <p>
 * ⛔ <b>It is a corpus lint, not a loader gate, on purpose.</b> The plan scoped out any engine
 * change, and a loader gate would also reject every external rule set that pre-dates the ruling.
 * The corpus lint is what stops THIS corpus drifting back, which is what the ruling asked for.
 * </p>
 *
 * <p>
 * ⭐ <b>Non-vacuity, twice.</b> The population is pinned by EXACT counts per shape (a check that
 * examined nothing would pass every per-entry assertion), and
 * {@link #eachShapeRedsWhenItsDeclarationIsRemoved()} runs the checker over a well-formed and a
 * sabotaged rule of every shape on every build, so a checker that stopped seeing violations reds
 * itself.
 * </p>
 */
class JoinKeyDeclarationLintTest
{

    /** The authored view — the surface a rule author edits. */
    private static final Path CHECKS_DIR = Path.of("rules-src", "checks");

    /**
     * Keyed {@code Match_Datasets} entries in the authored corpus, per shape. Measured 2026-09-25
     * (PLAN-join-key-authoring-gate phase 0: 209 keyed entries in 202 rule files). ⚠ EXACT, not a
     * floor: a new keyed rule moves one of these, and the failure asks you to confirm it was
     * authored with its declarations — which this test then checks.
     */
    // ⭐ 197 stays 197 on 2026-09-30 (PLAN-rprfdy-offset-tp-join phase 4) — a count a RE-KEY
    // conserves proves nothing on its own, so the IDENTITIES were re-derived: exactly the three
    // SJ entries of CDISC-SEND-0401/0402/0403 (Keys [USUBJID, RPHASE]) left and exactly their
    // three DM entries (Keys [USUBJID]) arrived (D-SJ / C2).
    // 197 -> 199 on 2026-10-11 (PLAN-join-key-one-side-absent-drop QK17, owner 2026-10-11):
    // CDISC-SEND-0204-A and 0205-A,
    // the non-pooled split siblings, keep their parents' DS join on [STUDYID, USUBJID] with its
    // declarations (one All_Or_None group per key, the first key bare in All).
    // 199 -> 200 on 2026-10-17 (rule round 2026-10-15-b, owner ruling Q47 (a)): CDISC-AD0256-A,
    // the ADaMIG 1.0 / 1.1 arm of CDISC-AD0256, declares its parent's STUDYID + USUBJID ADSL key.
    // 199 -> 197 on 2026-10-17 (rule round 2026-10-15-b R4): CDISC-SEND-0202 / 0203 un-parked
    // without their stand-in EX join on [STUDYID, USUBJID] — exactly those two entries left (the
    // rules now read EX through domain= calls; nothing arrived).
    // 198 -> 200 on 2026-10-17 (rule round 2026-10-15-b, owner batch 11 #42 (b) by precedent):
    // CDISC-SEND-0204-B and 0205-B keep their -A siblings' DS join on [STUDYID, USUBJID] with its
    // declarations (one All_Or_None group per key, the first key bare in All).
    // 321 -> 383, SEND COREJ unit (PLAN-corej-send-family phase 1, 2026-10-26): +62 COREJ-SEND
    // keyed Match_Datasets entries, each declares its key (the violation list stayed empty).
    // Itemised from rules-src (REVIEW-SEND L3): 51 rules - 0034, 0035, 0062, 0063, 0345, 0346,
    // 0715-0718, 0916, 0945, 0946, 0953, 0961-0964, 1065, 1066, 1223-1226, 1538, 1539, 1616,
    // 1617, 1824, 1825, 1917, 1918, 2122-2125, 2147-2150, 2188, 2189, 2418, 2419, 2431, 2459,
    // 2714, 2743, 2778, 3926, 3934 - one entry each, two in 0346, 0716, 0718, 0953, 0963, 1224,
    // 1226, 2123, 2125, 2148, 2150.
    // 383 -> 386, COREJ increment unit (PLAN-corej-coverage-increment phase 1, 2026-10-26): the
    // keyed DM joins of COREJ-SDTM-2067 [STUDYID, USUBJID], 2199 [USUBJID] and 2251 [USUBJID],
    // each declares its key (the violation list stayed empty).
    // 386 -> 392 (PACK K rule round 2026-11-01 G11.2): COREJ-SDTM-1108 / 0817 / 1039 / 1541 / 0654
    // /
    // 0873 join DM on USUBJID, each declaring its key bare (USUBJID) and in the All_Or_None group.
    // 392 -> 394 (PACK K rule round 2026-11-01 G12.13): COREJ-SEND-3936 / 3937 join DS on USUBJID,
    // each declaring its key (the violation list stayed empty).
    // 394 -> 389 (PLAN-family-sheet-only-cleanup U3, 2026-11-03): the keyed entries of the removed
    // FDA mints (FDA-SD9741 / 9742 / 9745 / 9747 / 9749 ...) left with them; re-derived from the
    // run.
    // 389 -> 418 (COREJ SDTM gap increment (PLAN-corej-sdtm-gap-increment phase B, 2026-11-03)):
    // the keyed entries of the unit's
    // new rules, each declaring its key (the violation list stayed empty); re-derived from the run.
    // 418 -> 430 (COREJ SDTM thin-domain increment, PLAN-corej-sdtm-thin-domain-increment phase B,
    // 2026-11-04):
    // the keyed entries of the unit's new rules, each declaring its key (the violation list stayed
    // empty); re-derived from the run.
    // 430 -> 439 (PACK L rule round R, 2026-11-06): +5 keyed entries of the round's new SDTM
    // entries (COREJ-SDTM-3875 RS -> TR,
    // 3876..3879 SE), +4 of COREJ-SDTM-3707..3710 (re-hosted on BE, the sided RELSPEC key, E10-R1),
    // each
    // declaring its key (the violation list stayed empty); re-derived from the run.
    // 439 -> 442 (meta PLAN-family-sheet-coverage U2, lane u2a, 2026-11-06): the DM match of
    // CDISC-SEND-0071.1 / -0071.1-A and the DS match of CDISC-SEND-0320, each declaring its
    // keys (the violation list stayed empty); re-derived from the run.
    // 442 -> 448 (meta PLAN-family-sheet-coverage U5a + FOLD2, 2026-11-06): the keyed entries of
    // COREJ-SDTM-6202 .. 6205 and 6216 (the SDTMIG 3.2 AG legs) and the DS match of
    // CDISC-SEND-0320-A, each declaring its keys (the violation list stayed empty); re-derived from
    // the run.
    // 448 -> 453 (meta PLAN-corej-coverage-four-families U8, unit SEND, 2026-11-13): the keyed
    // entries of the unit's new COREJ-SEND-40xx SENDIG-DART / GENETOX rules, each declaring its
    // keys (the violation list stayed empty); re-derived from the run.
    // 453 -> 454 (meta PLAN-corej-coverage-four-families U8, unit SDTM, 2026-11-13): the keyed
    // entry of the unit's new and rewritten COREJ-SDTM rules, declaring its keys (the violation
    // list stayed empty); re-derived from the run.
    // 454 -> 455 (meta PLAN-corej-coverage-four-families U8, unit A1, 2026-11-13): the keyed entry
    // of the unit's new rule COREJ-ADAM-1182 (ADSL on USUBJID), declaring its keys (the violation
    // list stayed empty);
    // re-derived from the run.
    // 455 -> 469 (meta PLAN-corej-coverage-four-families U8, unit A2b, 2026-11-13): the keyed
    // entries of the unit's new COREJ-ADAM rules, each declaring its keys (the violation list
    // stayed empty); re-derived from the run.
    // 469 -> 485 (meta PLAN-corej-cdisc-grounded-ports, B1 round close, 2026-11-22): the keyed
    // entries of the block's new / widened SEND rules COREJ-SEND-4146, 7014, 7015, 7017, 7018,
    // 7019,
    // 7028, 7030, 7034..7039, 7086, 7087 (one each), each declaring its keys (the violation list
    // stayed empty); re-derived from the run.
    // 485 -> 487 (meta PLAN-corej-cdisc-grounded-ports B2 W5-SDTM S1, landing lane LND-B23b,
    // 2026-11-22): the keyed SE entries of COREJ-SDTM-7021 and 7022 (one each), each declaring its
    // keys (the violation list stayed empty); re-derived from the run.
    // 487 -> 489 (meta PLAN-corej-cdisc-grounded-ports B2 W5-SDTM S3, landing lane LND-B23b,
    // 2026-11-22): the keyed DM entries of COREJ-SDTM-7051 and 7052 (USUBJID, one each), each
    // declaring its keys (the violation list stayed empty); re-derived from the run.
    // 489 -> 491 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R5, landing lane LND-B23d,
    // 2026-11-22): the keyed entries of COREJ-SDTM-7159 and 7161, each declaring USUBJID (the
    // violation list stayed empty); re-derived from the run.
    // 491 -> 494 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R2, landing lane LND-B23e,
    // 2026-11-23): the keyed DM entries of COREJ-SDTM-7124, 7125 and 7126, each declaring USUBJID
    // (the violation list stayed empty); re-derived from the run.
    // 494 -> 495 (meta PLAN-corej-cdisc-grounded-ports B3 release batch AR4, landing lane LND-B23g,
    // 2026-11-23): the keyed entry of COREJ-ADAM-2042 (its AE join); re-derived from the run.
    // 495 -> 496 (meta PLAN-corej-cdisc-grounded-ports B3 unit W4-ADAM, landing lane LND-B23g,
    // 2026-11-23): the keyed DM entry of COREJ-ADAM-2070; COREJ-ADAM-0003, 0004, 0013 and 0070 are
    // re-keyed to [STUDYID, USUBJID], which conserves the count; re-derived from the run.
    // 496 -> 497 (meta PLAN-corej-cdisc-grounded-ports B3 release batch AR5, landing lane LND-B23h,
    // 2026-11-23): the keyed DM entry of COREJ-ADAM-2044; re-derived from the run.
    // 497 -> 322 (meta PLAN-bugfix-corej-rule-per-domain-copies A3, lane A3-FIN3, 2026-11-24): the
    // keyed entries of the members the per-domain copy merge removed (R-4.33, Q607) leave with
    // them, each survivor keeps its own (the violation list stayed empty); the pre-merge tree
    // minus the removed ids measures the same 322; re-derived from the run.
    // 322 -> 321 (rule round 2026-11-CG worklist 1.1, lane W1, 2026-11-26): the keyed DM entry of
    // COREJ-ADAM-2070 leaves with its merge into COREJ-ADAM-2044, which keeps its own (R-4.33,
    // Q607); re-derived from the run.
    // 321 -> 322 (rule round 2026-11-SA, lane SA-CIG): the keyed DR entry of COREJ-SDTM-4221
    // [USUBJID, SPDEVID], declaring its keys
    // 322 -> 324 (rule round 2026-11-SA, landing lane LND-W2b, unit IB): the keyed DM entries of
    // the new COREJ-SDTM-7256 and COREJ-SEND-7096 [USUBJID], each declaring its key (USUBJID in
    // All, All_Or_None [USUBJID, DM.USUBJID]); re-derived from the run.
    private static final int EXPECTED_ORDINARY = 324; // 200 -> 321, COREJ landing 2026-10-25: 121
                                                      // COREJ keyed entries, each declares its key

    // 11 -> 10 on 2026-10-17 (rule round 2026-10-15-b, batch 4, owner 2026-10-16): FDA-SD1143 was
    // turned to its PMDA twin's AE-primary direction and carries no Child AE join any more.
    private static final int EXPECTED_CHILD = 10;

    private static final int EXPECTED_TEMPLATE = 1;

    private static final Pattern TYPE_TAG = Pattern.compile(":(N|C|NUM|CHAR)$",
            Pattern.CASE_INSENSITIVE);

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    /** Per-shape counts and every violation found, for one rule or the whole corpus. */
    static final class Census
    {

        int ordinary;

        int child;

        int template;

        final List<String> violations = new ArrayList<>();

        /** Child entries whose keys omit {@code STUDYID} (FU-6) — a census, not a violation. */
        final List<String> childWithoutStudyid = new ArrayList<>();

        void add(Census other)
        {
            ordinary += other.ordinary;
            child += other.child;
            template += other.template;
            violations.addAll(other.violations);
            childWithoutStudyid.addAll(other.childWithoutStudyid);
        }
    }

    @Test
    void everyKeyedJoinDeclaresItsKey() throws IOException
    {
        Census all = checkTree(CHECKS_DIR);
        assertTrue(all.violations.isEmpty(), all.violations.size()
                + " keyed Match_Datasets declaration(s) missing — every key"
                + " column of a keyed join is declared (PLAN-join-key-authoring-gate; the"
                + " rule-guide page authoring/joins.md, 'Declare the key — required for every"
                + " keyed join'):\n  " + String.join("\n  ", all.violations));
        assertEquals(EXPECTED_ORDINARY, all.ordinary,
                "ordinary keyed entries — a new keyed rule? confirm it declares its key, then move"
                        + " the pin");
        assertEquals(EXPECTED_CHILD, all.child, "Child: true keyed entries");
        // FU-6 (PLAN-merge-followups, owner 2026-10-06): a Child entry's subject key is its keys
        // minus the pointer, so one keyed [USUBJID, IDVAR, IDVARVAL] pairs a pooled package's
        // records across studies. A re-key conserves EXPECTED_CHILD, so the identities are checked
        // here, not the count.
        assertTrue(all.childWithoutStudyid.isEmpty(),
                all.childWithoutStudyid.size()
                        + " Child: true entr(y/ies) without STUDYID in Keys — the subject key would"
                        + " pair records of different studies:\n  "
                        + String.join("\n  ", all.childWithoutStudyid));
        assertEquals(EXPECTED_TEMPLATE, all.template, "expansion-template keyed entries");
    }


    @Test
    void eachShapeRedsWhenItsDeclarationIsRemoved()
    {
        String single = """
                Core: {Id: "T-SINGLE"}
                Requirements:
                  Variables:
                    All: ["USUBJID"]
                    All_Or_None: [["USUBJID", "DM.USUBJID"]]
                Match_Datasets:
                - Name: "DM"
                  Keys: ["USUBJID"]
                """;
        assertClean(single);
        assertRedNaming(single.replace("    All: [\"USUBJID\"]\n", ""), "T-SINGLE", "USUBJID",
                "first key");
        assertRedNaming(single.replace("    All_Or_None: [[\"USUBJID\", \"DM.USUBJID\"]]\n", ""),
                "T-SINGLE", "DM.USUBJID", "no All_Or_None group");

        String multi = """
                Core: {Id: "T-MULTI"}
                Requirements:
                  Variables:
                    All: ["VISITNUM:N"]
                    All_Or_None: [["VISITNUM", "TV.VISITNUM"], ["VISIT", "TV.VISIT"], ["VISITDY", "TV.VISITDY"]]
                Match_Datasets:
                - Name: "TV"
                  Keys: ["VISITNUM", "VISIT", "VISITDY"]
                """;
        assertClean(multi);
        assertRedNaming(multi.replace(", [\"VISITDY\", \"TV.VISITDY\"]", ""), "T-MULTI",
                "TV.VISITDY", "no All_Or_None group");
        assertRedNaming(multi.replace("[\"VISIT\", \"TV.VISIT\"]", "[\"VISIT\", \"TV.VISITDY\"]"),
                "T-MULTI", "TV.VISIT", "no All_Or_None group");
        assertRedNaming(
                multi.replace("[\"VISITNUM\", \"TV.VISITNUM\"]",
                        "[\"VISITNUM\", \"TV.VISITNUM\", \"SV.EPOCH\"]"),
                "T-MULTI", "SV.EPOCH", "not a side of key VISITNUM");

        String sided = """
                Core: {Id: "T-SIDED"}
                Requirements:
                  Variables:
                    All: ["VISITDY"]
                    All_Or_None: [["VISITDY", "TV.TVSTRL"]]
                Match_Datasets:
                - Name: "TV"
                  Keys: [{left: "VISITDY", right: "TVSTRL"}]
                """;
        assertClean(sided);
        assertRedNaming(sided.replace("\"TV.TVSTRL\"]]", "\"TV.VISITDY\"]]"), "T-SIDED",
                "TV.TVSTRL", "no All_Or_None group");

        String merged = """
                Core: {Id: "T-TWO-JOINS"}
                Requirements:
                  Variables:
                    All: ["USUBJID"]
                    All_Or_None: [["USUBJID", "DM.USUBJID", "AE.USUBJID"]]
                Match_Datasets:
                - Name: "DM"
                  Keys: ["USUBJID"]
                - Name: "AE"
                  Keys: ["USUBJID"]
                """;
        assertClean(merged);
        assertRedNaming(merged.replace(", \"AE.USUBJID\"", ""), "T-TWO-JOINS", "AE.USUBJID",
                "no All_Or_None group");

        // PLAN-rprfdy-offset-tp-join C1: a QUALIFIED key — TP joins on [DM.RPATHCD, RPHASE], the
        // record side of the first component being the row's bound DM record. Its declaration is
        // the same shape as any key's: DM.RPATHCD bare in All (it is the first key) and one group
        // holding DM.RPATHCD and TP.RPATHCD (MatchDataset.getRightKeys() answers the unqualified
        // name, so the loader's gate and this lint agree without a special arm). No corpus rule
        // carries the shape yet; the fixture is what keeps the two from disagreeing about it.
        String qualified = """
                Core: {Id: "T-QUALIFIED"}
                Requirements:
                  Variables:
                    All: ["USUBJID", "DM.RPATHCD", "RPHASE"]
                    All_Or_None: [["USUBJID", "DM.USUBJID"], ["DM.RPATHCD", "TP.RPATHCD"], ["RPHASE", "TP.RPHASE"]]
                Match_Datasets:
                - Name: "DM"
                  Keys: ["USUBJID"]
                - Name: "TP"
                  Keys: ["DM.RPATHCD", "RPHASE"]
                """;
        assertClean(qualified);
        assertRedNaming(qualified.replace(", [\"DM.RPATHCD\", \"TP.RPATHCD\"]", ""), "T-QUALIFIED",
                "DM.RPATHCD", "no All_Or_None group");
        assertRedNaming(
                qualified.replace("All: [\"USUBJID\", \"DM.RPATHCD\", \"RPHASE\"]",
                        "All: [\"USUBJID\", \"RPHASE\"]"),
                "T-QUALIFIED", "DM.RPATHCD", "first key");
        assertRedNaming(
                qualified.replace("[\"DM.RPATHCD\", \"TP.RPATHCD\"]",
                        "[\"DM.RPATHCD\", \"TP.RPATHCD\", \"SJ.RPATHCD\"]"),
                "T-QUALIFIED", "SJ.RPATHCD", "not a side of key DM.RPATHCD");

        // The corpus Child shape since FU-6 (PLAN-merge-followups): STUDYID first in Keys, every
        // key bare in All.
        String child = """
                Core: {Id: "T-CHILD"}
                Requirements:
                  Variables:
                    All: ["QNAM", "STUDYID", "USUBJID", "IDVAR", "IDVARVAL"]
                Match_Datasets:
                - Name: "SUPP--"
                  Child: true
                  Keys: ["STUDYID", "USUBJID", "IDVAR", "IDVARVAL"]
                """;
        assertClean(child);
        assertTrue(check(parse(child)).childWithoutStudyid.isEmpty(), "STUDYID-keyed Child entry");
        assertRedNaming(
                child.replace("All: [\"QNAM\", \"STUDYID\", \"USUBJID\", \"IDVAR\", \"IDVARVAL\"]",
                        "All: [\"QNAM\", \"STUDYID\", \"USUBJID\", \"IDVAR\"]"),
                "T-CHILD", "IDVARVAL", "Child key");
        // STUDYID in Keys but not declared in All: the same Child-key violation.
        assertRedNaming(
                child.replace("All: [\"QNAM\", \"STUDYID\", \"USUBJID\", \"IDVAR\", \"IDVARVAL\"]",
                        "All: [\"QNAM\", \"USUBJID\", \"IDVAR\", \"IDVARVAL\"]"),
                "T-CHILD", "STUDYID", "Child key");
        assertRedNaming(
                child.replace(
                        "    All: [\"QNAM\", \"STUDYID\", \"USUBJID\", \"IDVAR\", \"IDVARVAL\"]\n",
                        "    All: [\"QNAM\", \"STUDYID\", \"USUBJID\", \"IDVAR\", \"IDVARVAL\"]\n"
                                + "    All_Or_None: [[\"IDVAR\", \"AE.IDVAR\"]]\n"),
                "T-CHILD", "IDVAR", "named by an All_Or_None group");
        // The pre-FU-6 shape [USUBJID, IDVAR, IDVARVAL] is still a well-declared entry (the lint
        // judges declarations), but the STUDYID census sees it: the corpus test reds on it.
        String childNoStudyid = child
                .replace("All: [\"QNAM\", \"STUDYID\", \"USUBJID\", \"IDVAR\", \"IDVARVAL\"]",
                        "All: [\"QNAM\", \"USUBJID\", \"IDVAR\", \"IDVARVAL\"]")
                .replace("Keys: [\"STUDYID\", \"USUBJID\", \"IDVAR\", \"IDVARVAL\"]",
                        "Keys: [\"USUBJID\", \"IDVAR\", \"IDVARVAL\"]");
        assertClean(childNoStudyid);
        assertEquals(List.of("T-CHILD Match_Datasets 'SUPP--'"),
                check(parse(childNoStudyid)).childWithoutStudyid, "the STUDYID census");
        // A keyless Child entry runs on the engine's default keys [USUBJID, IDVAR, IDVARVAL] — no
        // STUDYID: the census counts it, never skips it (pack-1 review 1b LOW-2).
        String childKeyless = childNoStudyid
                .replace("  Keys: [\"USUBJID\", \"IDVAR\", \"IDVARVAL\"]\n", "");
        assertEquals(List.of("T-CHILD Match_Datasets 'SUPP--' (default Child keys)"),
                check(parse(childKeyless)).childWithoutStudyid, "a keyless Child entry");
        assertEquals(1, check(parse(childKeyless)).child, "counted as a Child entry");

        // The exception (review round 2, M1): a Child key that ALSO keys an ordinary entry of the
        // same rule is legitimately named by that entry's group.
        String childAndDm = """
                Core: {Id: "T-CHILD-DM"}
                Requirements:
                  Variables:
                    All: ["QNAM", "STUDYID", "USUBJID", "IDVAR", "IDVARVAL"]
                    All_Or_None: [["USUBJID", "DM.USUBJID"]]
                Match_Datasets:
                - Name: "SUPP--"
                  Child: true
                  Keys: ["STUDYID", "USUBJID", "IDVAR", "IDVARVAL"]
                - Name: "DM"
                  Keys: ["USUBJID"]
                """;
        assertClean(childAndDm);
        assertRedNaming(childAndDm.replace("- Name: \"DM\"\n  Keys: [\"USUBJID\"]\n", ""),
                "T-CHILD-DM", "USUBJID", "named by an All_Or_None group");

        // ...and an expansion template sharing the key does NOT license the group (review round 3,
        // T1): a template carries no key group, so it is not an ordinary entry.
        String childAndTemplate = """
                Core: {Id: "T-CHILD-TPL"}
                Requirements:
                  Variables:
                    All: ["QNAM", "STUDYID", "USUBJID", "IDVAR", "IDVARVAL"]
                    All_Or_None: [["USUBJID", "XX.USUBJID"]]
                Match_Datasets:
                - Name: "SUPP--"
                  Child: true
                  Keys: ["STUDYID", "USUBJID", "IDVAR", "IDVARVAL"]
                - Name: "&DOM&"
                  Keys: ["STUDYID", "USUBJID", "&DOM&SEQ"]
                """;
        assertRedNaming(childAndTemplate, "T-CHILD-TPL", "USUBJID",
                "named by an All_Or_None group");

        // Round 5, F1: a NAMELESS ordinary entry is exempt and inert
        // (RuleRunner.buildJoinedDatasets
        // skips it), so it licenses nothing — and, F2 a, it is not judged itself (control).
        String childAndInert = """
                Core: {Id: "T-CHILD-INERT"}
                Requirements:
                  Variables:
                    All: ["QNAM", "STUDYID", "USUBJID", "IDVAR", "IDVARVAL"]
                    All_Or_None: [["USUBJID", "FOO.BAR"]]
                Match_Datasets:
                - Name: "SUPP--"
                  Child: true
                  Keys: ["STUDYID", "USUBJID", "IDVAR", "IDVARVAL"]
                - Keys: ["USUBJID"]
                """;
        assertRedNaming(childAndInert, "T-CHILD-INERT", "USUBJID", "named by an All_Or_None group");
        assertClean(childAndInert.replace("    All_Or_None: [[\"USUBJID\", \"FOO.BAR\"]]\n", ""));

        // Round 5, F2 b (the reviewer's input, agreed with the loader): a token on the RIGHT side
        // makes the entry an expansion template too, so it licenses nothing whatever its name.
        String childAndRightTemplate = """
                Core: {Id: "T-CHILD-RTPL"}
                Requirements:
                  Variables:
                    All: ["QNAM", "STUDYID", "USUBJID", "IDVAR", "IDVARVAL"]
                    All_Or_None: [["USUBJID", "DM.USUBJID"]]
                Match_Datasets:
                - Name: "SUPP--"
                  Child: true
                  Keys: ["STUDYID", "USUBJID", "IDVAR", "IDVARVAL"]
                - Name: "DM"
                  Keys: [{left: "USUBJID", right: "&K&"}]
                """;
        assertRedNaming(childAndRightTemplate, "T-CHILD-RTPL", "USUBJID",
                "named by an All_Or_None group");

        String template = """
                Core: {Id: "T-TEMPLATE"}
                Requirements:
                  Variables:
                    All: ["STUDYID"]
                Match_Datasets:
                - Name: "&DOM&"
                  Keys: ["STUDYID", "USUBJID", "&DOM&SEQ"]
                """;
        assertClean(template);
        assertRedNaming(template.replace("    All: [\"STUDYID\"]\n", ""), "T-TEMPLATE", "STUDYID",
                "first key");
    }


    @Test
    void aRuleFileTheAssemblerWouldNotReadIsReported(@TempDir Path aDir) throws IOException
    {
        String yaml = """
                Core: {Id: "T-FILE"}
                Requirements:
                  Variables:
                    All: ["USUBJID"]
                    All_Or_None: [["USUBJID", "DM.USUBJID"]]
                Match_Datasets:
                - Name: "DM"
                  Keys: ["USUBJID"]
                """;
        Files.writeString(aDir.resolve("T-FILE.yaml"), yaml);
        Census clean = checkTree(aDir);
        assertTrue(clean.violations.isEmpty(), clean.violations::toString);
        assertEquals(1, clean.ordinary);
        Files.writeString(aDir.resolve("T-STRAY.yml"), yaml.replace("T-FILE", "T-STRAY"));
        Files.writeString(aDir.resolve("T-STRAY2.json"), "{}");
        Census red = checkTree(aDir);
        assertEquals(2, red.violations.size(), red.violations::toString);
        assertTrue(red.violations.stream().anyMatch(v -> v.contains("T-STRAY.yml")),
                red.violations::toString);
        assertTrue(red.violations.stream().anyMatch(v -> v.contains("T-STRAY2.json")),
                red.violations::toString);
    }


    /**
     * Every regular file under {@code aDir}: a {@code .yaml} rule is checked, and ANY other file is
     * a violation. ⚑ The corpus assembler reads {@code .yaml} only ({@code RuleStorageAssembler}),
     * so a rule saved as {@code .yml} or {@code .json} would be neither shipped nor linted —
     * silently; a walk filtered to {@code .yaml} would be blind to exactly that file (review round
     * 1, F5).
     */
    static Census checkTree(Path aDir) throws IOException
    {
        Census all = new Census();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(aDir))
        {
            files = walk.filter(Files::isRegularFile).sorted().toList();
        }
        for (Path file : files)
        {
            if (file.getFileName().toString().endsWith(".yaml"))
            {
                all.add(check(read(file)));
            }
            else
            {
                all.violations.add(file + ": not a .yaml file — the corpus assembler reads .yaml"
                        + " only, so this rule would be neither shipped nor checked here");
            }
        }
        return all;
    }


    private static void assertClean(String yaml)
    {
        Census c = check(parse(yaml));
        assertTrue(c.violations.isEmpty(),
                () -> "well-formed fixture flagged: " + c.violations + "\n" + yaml);
        assertTrue(c.ordinary + c.child + c.template > 0,
                () -> "fixture was not recognised as a keyed rule:\n" + yaml);
    }


    private static void assertRedNaming(String yaml, String ruleId, String name, String what)
    {
        Census c = check(parse(yaml));
        assertTrue(
                c.violations.stream()
                        .anyMatch(v -> v.contains(ruleId) && v.contains(name) && v.contains(what)),
                () -> "sabotage was not reported naming " + ruleId + " / " + name + " / '" + what
                        + "': " + c.violations + "\n" + yaml);
    }


    /**
     * The check for one rule. Package-visible so the sabotage test and any later caller share ONE
     * definition of the shape rules.
     */
    static Census check(Rule rule)
    {
        Census c = new Census();
        List<MatchDataset> joins = rule.getMatchDatasets();
        if (joins == null)
        {
            return c;
        }
        String id = rule.getCore() != null && rule.getCore().getId() != null
                ? rule.getCore().getId()
                : String.valueOf(rule.getId());
        VariableRequirement vars = rule.getRequirements() == null ? null
                : rule.getRequirements().getVariables();
        Set<String> all = folded(vars == null ? null : vars.getAll());
        List<Set<String>> groups = new ArrayList<>();
        if (vars != null && vars.getAllOrNoneGroups() != null)
        {
            vars.getAllOrNoneGroups().forEach(g -> groups.add(folded(g)));
        }
        for (MatchDataset md : joins)
        {
            List<String> left = md.getKeys();
            List<String> right = md.getRightKeys();
            if (Boolean.TRUE.equals(md.getChild()) && (left == null || left.isEmpty()))
            {
                // A keyless Child entry runs on the engine's default keys
                // (ChildEntries.CANONICAL_CHILD_KEYS = [USUBJID, IDVAR, IDVARVAL]), which have no
                // STUDYID: the census counts it as such, never skips it (pack-1 review 1b LOW-2).
                // Nothing is declared, so the bare-in-All rules have nothing to judge.
                c.child++;
                c.childWithoutStudyid
                        .add(id + " Match_Datasets '" + md.getName() + "' (default Child keys)");
                continue;
            }
            if (left == null || right == null || left.isEmpty())
            {
                continue;
            }
            String name = String.valueOf(md.getName());
            String where = id + " Match_Datasets '" + name + "'";
            boolean template = name.startsWith("&") || Stream.concat(left.stream(), right.stream())
                    .anyMatch(k -> k.startsWith("&"));
            if (template)
            {
                c.template++;
                String first = left.get(0);
                if (!first.startsWith("&") && !all.contains(fold(first)))
                {
                    c.violations.add(where + ": first key " + first
                            + " is not bare in Requirements.Variables.All (Q5/Q9)");
                }
                continue;
            }
            if (Boolean.TRUE.equals(md.getChild()))
            {
                c.child++;
                if (left.stream().noneMatch(k -> "STUDYID".equals(fold(k))))
                {
                    c.childWithoutStudyid.add(where);
                }
                for (String k : left)
                {
                    if (!all.contains(fold(k)))
                    {
                        c.violations.add(where + ": Child key " + k
                                + " is not bare in Requirements.Variables.All (Q2 amendment rule 2)");
                    }
                    // A Child entry's parent is resolved per row and has no nameable side, so a
                    // group naming the key pairs it with nothing the ruling allows (Q2 amendment
                    // rule 2). Exempt only when the same bare key also keys an ordinary entry of
                    // this rule, whose group legitimately names it.
                    if (groups.stream().anyMatch(g -> g.contains(fold(k)))
                            && !keysAnOrdinaryEntry(joins, k))
                    {
                        c.violations.add(where + ": Child key " + k
                                + " is named by an All_Or_None group — a Child key is declared bare"
                                + " in All only (Q2 amendment rule 2)");
                    }
                }
                continue;
            }
            if (md.getName() == null)
            {
                // An ORDINARY entry without a name has no NAME.RIGHT side to declare against and
                // is inert at run time (RuleRunner.buildJoinedDatasets skips it) — exempt, as the
                // loader twin exempts it (review round 5, F2 a). A nameless Child entry was judged
                // above: the child pre-merger joins on it.
                continue;
            }
            c.ordinary++;
            if (!all.contains(fold(left.get(0))))
            {
                c.violations.add(where + ": first key " + left.get(0)
                        + " is not bare in Requirements.Variables.All (Q9)");
            }
            for (int i = 0; i < left.size(); i++)
            {
                String bare = fold(left.get(i));
                String joined = fold(name + "." + right.get(i));
                Set<String> sides = sidesOf(joins, left.get(i));
                Set<String> group = groups.stream()
                        .filter(g -> g.contains(bare) && g.contains(joined)).findFirst()
                        .orElse(null);
                if (group == null)
                {
                    c.violations.add(where + ": key " + left.get(i)
                            + " has no All_Or_None group holding both " + left.get(i) + " and "
                            + name + "." + right.get(i));
                    continue;
                }
                for (String member : group)
                {
                    if (!sides.contains(member))
                    {
                        c.violations.add(where + ": the All_Or_None group of key " + left.get(i)
                                + " carries " + member + ", which is not a side of key "
                                + left.get(i));
                    }
                }
            }
        }
        return c;
    }


    /**
     * The legal members of a key's group: the bare key, and {@code NAME.RIGHT} for every ordinary
     * entry of the rule that joins on that bare key.
     */
    private static Set<String> sidesOf(List<MatchDataset> joins, String bareKey)
    {
        Set<String> sides = new LinkedHashSet<>();
        sides.add(fold(bareKey));
        for (MatchDataset md : joins)
        {
            List<String> left = md.getKeys();
            List<String> right = md.getRightKeys();
            // ORDINARY entries only, as keysAnOrdinaryEntry and the loader twin
            // (RulePackageLoader.joinSidesOf) read it: neither a Child entry nor an expansion
            // template (an &-token name or key) contributes a `NAME.RIGHT` side — a template's
            // name is a token, not a dataset (PLAN-rule-unknown-keys-gate review round 4, G2).
            if (left == null || right == null || md.getName() == null
                    || Boolean.TRUE.equals(md.getChild())
                    || String.valueOf(md.getName()).startsWith("&")
                    || left.stream().anyMatch(k -> k.startsWith("&"))
                    || right.stream().anyMatch(k -> k.startsWith("&")))
            {
                continue;
            }
            for (int i = 0; i < Math.min(left.size(), right.size()); i++)
            {
                if (fold(left.get(i)).equals(fold(bareKey)))
                {
                    sides.add(fold(md.getName() + "." + right.get(i)));
                }
            }
        }
        return sides;
    }


    private static boolean keysAnOrdinaryEntry(List<MatchDataset> joins, String bareKey)
    {
        for (MatchDataset md : joins)
        {
            List<String> left = md.getKeys();
            List<String> right = md.getRightKeys();
            // ORDINARY only (review round 3, T1): neither a Child entry nor an expansion template
            // (an &-token name or key — on EITHER side, the loader's isExpansionTemplateEntry
            // predicate, round 5 F2 b) carries a key group, so neither licenses one; nor does a
            // NAMELESS ordinary entry, which is exempt and inert (round 5, F1).
            if (left == null || md.getName() == null || Boolean.TRUE.equals(md.getChild())
                    || String.valueOf(md.getName()).startsWith("&")
                    || left.stream().anyMatch(k -> k.startsWith("&"))
                    || (right != null && right.stream().anyMatch(k -> k.startsWith("&"))))
            {
                continue;
            }
            if (left.stream().anyMatch(k -> fold(k).equals(fold(bareKey))))
            {
                return true;
            }
        }
        return false;
    }


    private static Set<String> folded(@Nullable List<String> entries)
    {
        Set<String> out = new LinkedHashSet<>();
        if (entries != null)
        {
            entries.forEach(e -> out.add(fold(e)));
        }
        return out;
    }


    private static String fold(String entry)
    {
        return TYPE_TAG.matcher(entry.trim()).replaceFirst("").toUpperCase(Locale.ROOT);
    }


    private static Rule read(Path file)
    {
        try
        {
            return YAML.readValue(file.toFile(), Rule.class);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException("cannot read " + file, e);
        }
    }


    private static Rule parse(String yaml)
    {
        try
        {
            return YAML.readValue(yaml, Rule.class);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }
}
