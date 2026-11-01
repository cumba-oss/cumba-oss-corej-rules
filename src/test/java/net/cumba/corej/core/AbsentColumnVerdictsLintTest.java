package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Corpus lint for <b>R-4.11b</b>'s missing half — the register that holds the VERDICT taken for
 * every (rule, column) pair the absent-column census raises, and the argument for it
 * ({@code registers/derivation/absent-column-verdicts.tsv}).
 *
 * <h2>Why this register has to exist</h2> R-4.11b's {@code unless} clause lets a leaf stay
 * unguarded when "the leaf's absent-column verdict is argued correct in the rule's <b>review
 * record</b>" — and this repository has no per-rule review record. Measured 2026-09-11:
 * {@code CDISC-CG0086}, {@code CORE-000018} and {@code FDA-SD0065} appear in no review artefact
 * anywhere under {@code documentation/}. Their Type 1 arguments existed only inside a plan file
 * that is deleted from view the moment it is archived. A MUST whose escape hatch has nowhere to be
 * written is a MUST that is not enforced, and this file is the hatch.
 *
 * <h2>⛔ Why the completeness assertion is inverted</h2> The obvious lint — "every row here names a
 * live rule" — is an <b>allowlist</b>, and an allowlist detector is blind by default: it passes
 * over whatever it has stopped matching, so the register rots while still looking authoritative. So
 * the load-bearing assertion runs the other way: every census-shaped pair in the <b>shipped</b>
 * corpus must be either in the register or on the baseline, and a new one reddens the build.
 *
 * <h2>⭐ Why it reads the shipped corpus, not {@code rules-src}</h2> The shipped expression is the
 * only one that can flood, and the two differ. Until 2026-09-28 this test mirrored a Python census
 * ({@code scripts/permissible-absent-flood-census.py}, retired by
 * {@code PLAN-cdisc-library-access-cleanup} because it read the CDISC Library pickle corpus
 * directly); that script emitted one row per (rule, column) pair and knew nothing about twin groups
 * or rulings, so before this file a regeneration dropped every verdict on the floor. This test is
 * now the ONE implementation of the absent-column census, and the register is its decisions file.
 *
 * <h2>What the detector deliberately does NOT do</h2> It does not restrict to columns the standard
 * marks <b>Permissible</b>, which is what the retired census did. That restriction needs the CDISC
 * library metadata, an input this repository neither ships nor generates — a lint that needs it
 * goes <b>vacuous</b> on any host without one, which is the exact failure mode this class exists to
 * prevent. Dropping the restriction only widens the population (524 pairs against the census's 95
 * for SDTMIG 3.4, measured before its retirement), and widening is the safe direction: every census
 * pair is inside it.
 *
 * <h2>⭐⭐ The detector is COMPUTED, not a regex (2026-10-07)</h2> R-4.11b names no privileged
 * operator set — every predicate a blank value satisfies floods the same way. Until 2026-09-12 this
 * class matched only {@code empty(}, then {@code X != "literal"} too (F24); every other shape
 * ({@code X != <number>}, {@code not in}, {@code func(X…) != literal}, a negated function, a dotted
 * read) was invisible by construction (OD {@code D-10}). Since {@code PLAN-requirements-doctrine}
 * row 8 the population is {@link AbsentTrueLeafDetector}'s: every single-column leaf folded with
 * its column absent through the engine's own {@code BroadcastFold}, split into a FLOOD half and an
 * MF-DISCHARGED half (a live {@code Message_Folded} trigger of a rule declaring the key), each with
 * its own baseline. The two regexes survive only as the oracle of
 * {@link #theComputedDetectorCoversTheRetiredRegexes()}. ⛔ Out of reach by design:
 * {@code X != OTHERVAR} (a two-column leaf does not fold, D39a — the OPERAND pairs are
 * {@code CorejFamilyRequirementsLintTest}'s AST check).
 *
 * <h2>⛔⛔ {@code Sensitivity: "Dataset"} rules are OUT OF SCOPE — owner ruling, 2026-09-18</h2>
 * R-4.11b asks a question about <b>row locations</b>: with the column absent, does the leaf paint
 * every record? A dataset-sensitivity rule has no row locations — {@code RuleRunner}'s
 * {@code rowBased} is {@code rule.getSensitivity() == Sensitivity.RECORD &&…}, so anything else
 * collapses to one finding per dataset — and the question therefore does not arise:
 *
 * <blockquote>"{@code Sensitivity: "Dataset"} means no flood is possible and the one message that
 * comes out is exactly the one we need. […] But the Types are only of relevance for a
 * {@code Sensitivity: "Record"} rule."</blockquote>
 *
 * So these rules leave the flood <b>population</b> entirely (filtered out of {@link #openPairs()})
 * rather than being ruled Type 1 one by one. ⛔ Recording them as Type 1 would put an answer in the
 * register to a question the rule never posed, and PLAN-absent-true-leaf-shapes §4 is explicit that
 * "a fabricated Type 1 argument is worse than a visible backlog".
 *
 * <p>
 * ⚠ The exclusion keys on the <b>declared</b> {@code Sensitivity} field, not on the effective one.
 * {@code RulePackageLoader} DERIVES the field for every rule that omits it
 * ({@code RuleClassifier.deriveSensitivity}), so a rule that derives to {@code Dataset} stays in
 * the population. That is the safe direction — it over-reports rather than going blind — and it is
 * the same disposition as this class's deliberate refusal to restrict to Permissible columns.
 * Measured 2026-09-18: 42 rules declare the field and <b>all 42 declare {@code "Dataset"}</b>;
 * {@link #onlyDatasetSensitivityIsDeclared()} is the tripwire that reds if a {@code Group} or
 * {@code Study} value ever appears, because those collapse too and nobody has ruled on them.
 * </p>
 *
 * <h2>⚑ What this exclusion gives up, and where it went instead</h2> A dataset rule can still be
 * <b>wrong</b> because of a leaf that is vacuously true — {@code F15}'s dead {@code empty(ECSTAT)}
 * is the precedent — and that is a correctness defect, not a flood defect. Once dataset rules leave
 * this population nothing here looks at them again, so the owner's condition for the ruling was
 * that the dead-leaf class keep an instrument of its own: {@link DeadAbsentTrueLeafLintTest}.
 */
class AbsentColumnVerdictsLintTest
{

    private static final Path VERDICTS = Path.of("registers", "derivation",
            "absent-column-verdicts.tsv");

    /**
     * The FLOOD half's baseline: open absent-true pairs whose absence reports once per record and
     * which carry no verdict yet. ⭐ Split 2026-10-07 ({@code PLAN-requirements-doctrine} row 8,
     * PR3) from the one baseline it was: the 349 of its 351 pairs that fold today under a live
     * {@code Message_Folded} trigger moved to {@link #MF_BASELINE}; the 2 that stayed
     * ({@code CDISC-SEND-0105.1} / {@code SPECIES}, {@code -0106.1} / {@code STRAIN}) left at the
     * review round 1 fold — their only siblings are {@code $}-bindings, so they report once per
     * dataset. {@link DeadAbsentTrueLeafLintTest} reads both files.
     */
    private static final Path BASELINE = Path.of("registers", "derivation",
            "absent-column-verdicts-baseline.txt");

    /**
     * The MF-DISCHARGED half's baseline (PR3): pairs whose column is a live {@code Message_Folded}
     * trigger of a rule declaring the key — they fold today, their verdict is UNRULED. ⛔ Not to be
     * read as "ruled 2-1"; it shrinks only by ruling, like the flood half.
     */
    private static final Path MF_BASELINE = Path.of("registers", "derivation",
            "absent-column-verdicts-baseline-mf-discharged.txt");

    /** R-4.11e's baseline: GATED absent-true pairs without a verdict row (9b, owner O8). */
    private static final Path GATED_BASELINE = Path.of("registers", "derivation",
            "absent-column-verdicts-baseline-gated.txt");

    /** The departures register — read for 9a's override rows and its {@code type} vocabulary. */
    private static final Path EXCEPTIONS = Path.of("registers", "derivation",
            "absent-column-exceptions.tsv");

    /** The parentage register — read for the guarded-sister parents (R-4.11b (e)). */
    private static final Path PARENTAGE = Path.of("registers", "derivation",
            "minted-rule-parentage.tsv");

    /** {@code absent-column-exceptions.tsv}'s {@code type} vocabulary (its header, line 29). */
    private static final Set<String> EXCEPTION_TYPES = Set.of("over-ride", "out-of-scope",
            "pending");

    /**
     * The flood baseline's ceiling (MED-1): its size at the 2026-10-07 regeneration. ⭐ 94 -> 109 on
     * 2026-10-25 ({@code PLAN-value-semantics-ruled-unbuilt} VS3, {@code SVY OQ12}): the detector
     * reaches the column-vs-column comparison ({@link AbsentTrueLeafDetector.Shape#COLUMN_PAIR}),
     * and the 17 open pairs it surfaced join the baseline unruled — {@code CDISC-CG0174} x14,
     * {@code CDISC-AD0720} {@code ADSL.TRTSEQP}, {@code CDISC-AD0897} {@code ADSL.TRTSEQA},
     * {@code FDA-SD9747} {@code PC.PCTEST} — because VS-Q5 (b) (owner 2026-10-24) moves no verdict
     * in that plan: the separate rule round rules them. ⭐ 109 -> 343 on 2026-11-01
     * ({@code PLAN-absent-column-referential-targets} I1 / I5): the 234 open
     * {@link AbsentTrueLeafDetector.Shape#REFERENTIAL_TARGET} / {@code REFERENTIAL_FILTER} pairs of
     * the widening join the baseline unruled; the same round lands their rows and lowers the
     * ceiling again: 343 -> 109 the same day, all 277 referential pairs ruled. ⭐ 109 -> 92 the same
     * day (VS3, the plan's table 2c): the 17 column-pair pairs of 2026-10-25 are ruled. 92 -> 88
     * (round review B-M1): zero slack, the measured size of the flood baseline.
     */
    private static final int FLOOD_CEILING = 88;

    /** The mf-discharged baseline's ceiling: 349 + the per-leaf-guard pairs (HIGH-1). */
    private static final int MF_CEILING = 355;

    /**
     * The gated baseline's ceiling. ⭐ 315 -> 319 on 2026-10-17 (rule round 2026-10-15-b, catalog
     * corpus task T10): the version-split siblings CDISC-CG0232-A..0235-A inherit their parents'
     * unruled gated pairs (--STRTPT / --ENRTPT), so the four pairs join the baseline beside the
     * parents' rather than being ruled here. ⭐ 319 -> 346 on 2026-10-25
     * ({@code PLAN-value-semantics-ruled-unbuilt} VS3): the 41 gated column-pair pairs the widened
     * detector surfaced (listed in the baseline's own header) join it unruled, for the same VS-Q5
     * (b) reason as {@link #FLOOD_CEILING}'s 17. ⭐ 346 -> 389 on 2026-11-01
     * ({@code PLAN-absent-column-referential-targets} I1 / I5): the 43 gated referential pairs join
     * unruled, for {@link #FLOOD_CEILING}'s reason; 389 -> 346 the same day, all ruled.
     */
    private static final int GATED_CEILING = 346;

    /**
     * ⛔ The EXACT roster of the SUBJECT 2-2 verdicts ruled before D1 (owner 2026-10-05) whose
     * argument does not rest on an authority's "present in dataset" condition (review round 1,
     * MED-5; roles backfilled 2026-10-07). D1's SUBJECT default is 2-1; 2-2 for a SUBJECT is the
     * authority's out-of-scope clause. These 11 are earlier rulings, not re-decided here; any OTHER
     * SUBJECT 2-2 must cite the clause, and the roster shrinks only by a ruling (owner 2026-10-07:
     * FDA/PMDA-SD0024 --DTC left it for 2-1, an --ENDTC without --DTC is a finding).
     */
    private static final List<String> SUBJECT_2_2_PREDATES_D1 = List.of("FDA-SD1339\tEPOCH",
            // the SDTMIG 3.1.2 / 3.1.3 / 3.2 split sibling of FDA-SD1339 (PACK J review RB5 #2,
            // 2026-10-26) inherits its parent's ruling; no new ruling
            "FDA-SD1339-A\tEPOCH", "PMDA-SD1339\tEPOCH", "FDA-SD1361\tARMCD", "PMDA-SD1361\tARMCD",
            "FDA-SD1362\tACTARMCD", "PMDA-SD1362\tACTARMCD", "FDA-SE2308\tPCELTM",
            "FDA-SE2308-A\tVISITDY", "FDA-SE2308-A\tPCNOMDY", "CDISC-CG0521\tARMCD",
            "CDISC-CG0522\tACTARMCD");

    /** The authority wording a SUBJECT 2-2 argument rests on (the CDISC-CG0086 shape). */
    private static final String PRESENT_IN_DATASET = "present in dataset";

    /**
     * {@code Q122-L} (owner 2026-10-21, catalog Q174): an explicit IG licence to OMIT the column
     * (*"… or omit CMCLAS"*) is the authority for a SUBJECT 2-2 beside "present in dataset".
     */
    private static final Pattern LICENCE_TO_OMIT = Pattern
            .compile("\\bor omit [A-Z][A-Z0-9]{1,7}\\b");

    /**
     * LB-Q2 (owner 2026-10-31, {@code PLAN-corpus-lint-blind-spots} LB2c, catalog DC-12): the
     * AUTHORITY-SOURCED fields of a rule — the publisher's own sheet text in {@code Source} (never
     * {@code Source_Proposed}, which is ours) and the publisher's {@code Cited_Guidance} in the
     * docs side-car. A SUBJECT 2-2 argument may quote ANY span found verbatim there; a span found
     * only in generator-written or our own text (a COREJ {@code Plain_Text}, any COREJ / DRAFT
     * field) never counts — so COREJ and DRAFT have no authority field and stay on the D1 override
     * or {@code Q122-L}.
     */
    static final Map<String, List<String>> AUTHORITY_SOURCE_FIELDS = Map.of("CDISC",
            List.of("Rule", "Condition", "Condition_Failure",
                    "Natural_Language_Rule_Failure_Criteria", "Rule_Failure_Criteria"),
            "FDA", List.of("FDA_Validator_Rule_Message", "FDA_Validator_Rule_Description"), "PMDA",
            List.of("Message", "Description"));

    /** A quoted span of an argument: straight or typographic double quotes. */
    private static final Pattern QUOTED_SPAN = Pattern
            .compile("\"([^\"]+)\"|\u201c([^\u201d]+)\u201d");

    /**
     * Joins the authority fields: NOT whitespace (terminal review LOW-3), so a quoted span can
     * never straddle the end of one field and the start of the next once whitespace is collapsed.
     */
    private static final String FIELD_SEPARATOR = "\u241e";

    /** A quote shorter than this many words is too weak to stand as an authority's wording. */
    private static final int MIN_QUOTED_WORDS = 4;

    /** The marker an owner override of D1 carries in an exception row's reason (R-4.11b (a)). */
    private static final String D1_OVERRIDE = "D1-override";

    /**
     * ⛔ The EXACT roster of SUBJECT Type 1 verdicts ruled before D1 (owner 2026-10-05) without an
     * owner override on file (9a's baseline, owner O8): the {@code PCCALCN} supplemental qualifier
     * of the two BLQ rules, Type 1 since 2026-09-29. It shrinks only by a ruling (an override row,
     * or a re-derived verdict); a pair leaving it without one reds.
     */
    private static final List<String> PREDATES_D1 = List.of("CDISC-SEND-0330\tPCCALCN",
            "FDA-SE2234\tPCCALCN");

    /** {@code empty(X)} — the archetype of a leaf that is TRUE on an all-missing column. */
    private static final Pattern EMPTY = Pattern
            .compile("\\bempty\\(\\s*(--?[A-Za-z0-9_]+|[A-Za-z][A-Za-z0-9_]*)\\s*\\)");

    /**
     * {@code X != "literal"} — R-4.11b's "any other predicate a blank value satisfies", widened to
     * 2026-09-12 (F24). ⚑ Corrected 2026-10-07 (gap S8): this said "by R-5.21 a missing value IS
     * {@code ""}", which R-5.21's own 2026-09-18 correction retired — an ABSENT character column
     * reads as {@code ""} (D34 #3, D76) and by R-5.22 a negative leaf therefore <b>fires</b> on it,
     * so this shape floods exactly as {@code empty(X)} does. ⚑ Since 2026-10-07 this pattern and
     * {@link #EMPTY} are the RETIRED detectors, kept as the oracle of
     * {@link #theComputedDetectorCoversTheRetiredRegexes()}.
     *
     * <p>
     * Two deliberate exclusions are baked into the pattern itself. The literal must be
     * <b>non-empty</b> ({@code [^\"]+}): {@code X != ""} is FALSE on a missing value and suppresses
     * rather than floods — the {@code not empty(X)} of this shape. And the lookbehind
     * {@code (?<![\w.$-])} rejects mid-token tails: without it {@code --OCCUR != "N"} is counted
     * under the name {@code OCCUR}, {@code DM.RACE != "…"} under {@code RACE} and
     * {@code $file_format != "…"} under {@code file_format} — misnamed pairs whose truncated
     * spelling also defeats the {@code var_exists("--X")} guard check below. ⚠ That tail artefact
     * is how F24's original census arrived at "57 pairs across 55 rules"; the honest population on
     * the same corpus is 12.
     * </p>
     */
    private static final Pattern NEQ_LITERAL = Pattern
            .compile("(?<![\\w.$-])((?:--?)?[A-Za-z][A-Za-z0-9_]*)\\s*!=\\s*\"[^\"]+\"");

    /**
     * The verdict vocabulary. ⚑ {@code 0} (OUT OF SCOPE — a dataset-sensitivity sister, owner
     * ruling 2026-09-18) is RETIRED 2026-10-07 ({@code PLAN-requirements-doctrine} PR11): every
     * verdict-0 row was a retired sister's, its checking branch ran over an empty population, and
     * the one candidate left, the kept sister {@code CDISC-SEND-9438}, gates {@code FXRESCAT} — a 0
     * row would red at once — and is guarded by its parentage row and
     * {@link MintedParentageLintTest} (its parent's 2-1 row named it as the discharging sister
     * until rule round 2026-10-15-b batch 5 #5 moved that row to {@code Message_Folded}). Unclear
     * or hard means remove (2026-09-19 ruling); the {@code ATL ruling} itself stays enforced by
     * {@link #datasetSensitivityRulesLeaveTheFloodPopulation()}.
     */
    private static final Set<String> VERDICTS_ALLOWED = Set.of("1", "2-1", "2-2", "2-1'");

    /**
     * ⭐ {@code parked} was added 2026-09-18 (review round 1, F3) and is the only status whose rule
     * is NOT in the shipped corpus. It records a rule that was ruled here and later taken out of
     * the corpus without being retired — {@code CDISC-CG0328}, parked as an R-5.26 duplicate of
     * {@code CDISC-CG0329} by owner ruling D-8 with {@code Executability: "Not Executable"}, its
     * verdict carried on by the twin's own rows. Before it existed such a row was SKIPPED by
     * {@link #everyVerdictStillAgreesWithTheShippedCorpus()}'s join, silently: two rows sat there
     * with a {@code 2-1 / shipped} verdict and a sister-id claim that nothing verified, and only a
     * floor with 136 rows of slack stood between that and a register-wide collapse. {@code parked}
     * makes the state explicit, and it is checked in BOTH directions — the rule must really be
     * absent from the corpus, and its authored yaml must really say
     * {@code Executability: "Not Executable"} — so it cannot become the escape hatch
     * {@code verdict 0} is guarded against becoming.
     */
    private static final Set<String> STATUS_ALLOWED = Set.of("shipped", "ruled", "parked");

    /**
     * The register's width. ⭐ 8 -> 9 on 2026-10-07 ({@code PLAN-requirements-doctrine} row 7, owner
     * O3): the {@code role} column was APPENDED as the last one, so every positional reader keeps
     * its indexes — {@code scripts/gen-message-folded.py} reads {@code r[3]} / {@code r[4]},
     * {@link DeadAbsentTrueLeafLintTest} {@code c[0]} / {@code c[1]}.
     */
    private static final int COLUMNS = 9;

    /** Index of the {@code role} column (the 9th, last). */
    private static final int ROLE = 8;

    /**
     * The roles of guidelines §4.4's decision procedure: what the column is FOR in the rule.
     * Exactly one per row, read from the rule's intent, never defaulted — a row without one is an
     * undecided pair (the plan's §9 risk *"the role backfill invents judgements"*).
     */
    private static final Set<String> ROLES_ALLOWED = Set.of("SUBJECT", "TRIGGER", "EXEMPTION",
            "OPERAND", "KEY");

    /** @see #STATUS_ALLOWED */
    private static final String PARKED = "parked";

    /**
     * The authored {@code Executability} value that keeps a rule out of the generated corpus, and
     * therefore the ONLY evidence a {@code parked} row's claim rests on. ⛔ Read as a PARSED
     * top-level field (review round 2, F13): the test used to be a {@code contains} on the file's
     * text, which a comment — or {@code ExecutabilityHint.Detail} quoting the line, which these
     * very files do — satisfies just as well as the field itself.
     */
    private static final String PARKED_EXECUTABILITY = "Not Executable";

    /** Jackson with the YAML backend, for reading the authored rule's own fields. */
    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    /**
     * A rule id occurring inside column 7. ⭐ That cell is <b>prose containing ids</b>, not a field:
     * measured 2026-09-15, 60 of the 95 {@code 2-1} rows decorate the sister with the minting item,
     * a second sister or the split that produced it — {@code FDA-SD9725 (M4)},
     * {@code rides FDA-SD9726 (M7)}, {@code CDISC-CG0328-A / CDISC-CG0329-A (R-5.25) +
     * CDISC-CG9676}. So a {@code 2-1} row is checked by <b>extracting</b> the ids and requiring at
     * least one to resolve, where a {@code 2-1'} resolves the whole cell. Non-id tokens the pattern
     * also matches ({@code R-5.25}) simply fail to resolve and cost nothing.
     *
     * <p>
     * ⛔ <b>KNOWN LIMIT, measured not assumed</b>: at-least-one means a cell naming several ids is
     * only as strong as its strongest one. Proven 2026-09-15 by neuter-and-watch — killing
     * {@code CORE-009708} in {@code CORE-000027-A / -B (R-5.25) + CORE-009708} leaves this lint
     * GREEN, because the split sibling still resolves. Requiring ALL of them would red on
     * {@code R-5.25} and every other non-id token, which needs the register to separate the sister
     * from its decoration — a column change, not a lint change. The strong case (a cell whose only
     * id is dead) does red, and that is the one that leaves the pair unreported.
     * </p>
     */
    private static final Pattern SISTER_ID = Pattern.compile("[A-Z]+-[A-Z0-9.-]+");

    /**
     * Rows are well-formed, every id resolves, and the two columns that cannot be derived — the
     * argument, and the sister/reporter a 2-1 or 2-1' discharge rests on — are actually filled in
     * <b>and still name a live rule</b>.
     *
     * @throws IOException
     *             when the register or the authored corpus cannot be read
     */
    @Test
    void everyVerdictRowIsWellFormedAndResolves() throws IOException
    {
        Set<String> ids = authoredRuleIds();
        assertTrue(ids.size() > 3000, "the authored corpus was not read; found " + ids.size());

        List<String[]> rows = rows(VERDICTS);
        List<String> bad = new ArrayList<>();
        int sistersChecked = 0;
        for (String[] c : rows)
        {
            String where = c[0] + " / " + (c.length > 1 ? c[1] : "?");
            if (c.length != COLUMNS)
            {
                bad.add(where + ": " + c.length + " columns, expected " + COLUMNS);
                continue;
            }
            if (!ids.contains(c[0]))
            {
                bad.add(where + ": names a rule that does not exist");
            }
            if (!VERDICTS_ALLOWED.contains(c[3]))
            {
                bad.add(where + ": verdict '" + c[3] + "' is not one of " + VERDICTS_ALLOWED);
            }
            if (!STATUS_ALLOWED.contains(c[4]))
            {
                bad.add(where + ": status '" + c[4] + "' is not one of " + STATUS_ALLOWED);
            }
            if (!ROLES_ALLOWED.contains(c[ROLE]))
            {
                bad.add(where + ": role '" + c[ROLE] + "' is not one of " + ROLES_ALLOWED
                        + ". The role is read from the rule's intent, per row (guidelines §4.4) —"
                        + " a missing one is an undecided pair, not a default");
            }
            if (c[7].isBlank())
            {
                bad.add(where + ": no argument. R-4.11b requires the absent-column verdict to be"
                        + " ARGUED, and this column is the only place that argument survives the"
                        + " plan's archive");
            }
            if (("2-1".equals(c[3]) || "2-1'".equals(c[3])) && (c[6].isBlank() || "-".equals(c[6])))
            {
                bad.add(where + ": a " + c[3] + " verdict must name its "
                        + ("2-1".equals(c[3]) ? "sister" : "existing reporter")
                        + " in column 7. \"the corpus already reports it\" without an id is not a"
                        + " discharge");
            }
            // ⛔ The guard that pays for Q3 being a DERIVATION rather than a ruling (guidelines
            // §4.4). A 2-1' says "gate it, because something else already reports this absence" —
            // a claim about the corpus at one moment in time. Retire that reporter and the 2-1'
            // silently becomes an UNREPORTED absence, with the gate still in place suppressing the
            // flood that at least used to be visible. So the reporter is named by id, and the id
            // has to keep resolving.
            else if ("2-1'".equals(c[3]) && reporters(c[6]).isEmpty())
            {
                bad.add(where + ": a 2-1' cell names no reporter id ('" + c[6] + "') — a ' / '"
                        + " list must name at least one, and every one must resolve");
            }
            else if ("2-1'".equals(c[3]) && !reporters(c[6]).stream().allMatch(ids::contains))
            {
                bad.add(where + ": the discharge names '" + c[6] + "', which is not a live rule."
                        + " A 2-1' is a claim that something ELSE reports this absence; if that"
                        + " rule is gone the claim has expired and the column is now unreported"
                        + " behind a gate. Re-derive Q3: either name the rule that reports it"
                        + " today, or the verdict becomes 2-1 and a sister is owed.");
            }
            // ⛔⛔ The same guard for 2-1, added 2026-09-15 (ledger G10). It was exempt on the
            // premise that "the sister is not minted yet and its id is a placeholder by design" —
            // that premise EXPIRED as the board minted them, and the exemption meant column 7 was
            // checked for non-blankness alone. Proven by neuter-and-watch while executing S12: a
            // sister id replaced with a bogus FDA-SE9999-A left this lint GREEN, while the
            // register's own header said the column was checked. A retired or parked sister turns
            // a gated pair into a silently unreported absence — exactly what the 2-1' branch above
            // exists to catch, one verdict over. ⚠ The cell is prose, so the ids are EXTRACTED
            // (see SISTER_ID) and one must resolve; requiring the whole cell would red on 60 of
            // the 95 rows for their decoration rather than for a dangling id.
            else if ("2-1".equals(c[3]) && c[6].contains("Message_Folded"))
            {
                // P7 (PLAN-message-folded-corpus-alignment): a 2-1 discharged by the rule's OWN
                // Outcome.Message_Folded — the parent reads X ungated and reports its absence once
                // itself. everyVerdictStillAgreesWithTheShippedCorpus checks the key and the gate.
                sistersChecked++;
            }
            else if ("2-1".equals(c[3]))
            {
                sistersChecked++;
                List<String> named = SISTER_ID.matcher(c[6]).results().map(MatchResult::group)
                        .toList();
                if (named.stream().noneMatch(ids::contains))
                {
                    bad.add(where + ": column 7 is '" + c[6] + "', which names no live rule"
                            + (named.isEmpty() ? " (no id-shaped token at all)"
                                    : " — found " + named + ", none of which resolves")
                            + ". A 2-1 is discharged by a MINTED dataset-sensitivity sister"
                            + " (R-4.11c); if it was never minted, or was later retired or parked,"
                            + " the gate stands with nothing reporting the absence. Name the sister"
                            + " that exists today, or re-derive the verdict.");
                }
            }
        }
        assertEquals(List.of(), bad,
                "absent-column verdict register is malformed:\n" + String.join("\n", bad));
        // ⛔ The non-vacuity floor for the sister-id check above — without it a regressed
        // pattern or a changed verdict spelling makes the branch match nothing and the register
        // goes back to being checked for non-blankness, green either way. 95 of 163 rows were 2-1
        // on 2026-09-15. Lower it only alongside a ruling that moves rows off 2-1; a silent drop
        // is the guard disarming itself.
        // 95 -> 91 on 2026-09-18 (PLAN-unplanned-visit-cascade): the four FDA/PMDA-SD1017/SD1018
        // SVUPDES 2-1 rows were retired WITH their mechanism (gate and sister both absorbed into
        // the parents' cascade); their rows are kept as a comment block in the register.
        // 91 -> 81 on 2026-09-19 (PLAN-retire-core-family phase 6): 10 of the 19 retired
        // CORE-family rows carried verdict 2-1. ⚑ The rows are kept as a comment block in the
        // register, exactly as the 2026-09-18 SVUPDES four were, so what they said is recoverable.
        // ⛔ CORRECTED 2026-09-19 (review round 1): this was landed as 80, one BELOW its own stated
        // derivation. 91 - 10 = 81, and the register measures 81 rows with verdict 2-1 today. A
        // floor one under the truth in the class whose sibling comment insists it "is exact rather
        // than slack" buys a free silent loss — the exact erosion the ledger-G10 paragraph above
        // records having already happened once here.
        assertTrue(sistersChecked >= 81, "only " + sistersChecked + " '2-1' row(s) had their sister"
                + " id checked; 81 exist today (91 on 2026-09-18). Fix the check, never the floor.");
        // ⚑ 126 needs nothing: the register holds 155 data rows after the retirement.
        assertTrue(rows.size() >= 126, "the verdict register collapsed to " + rows.size()
                + " row(s); it held 126 after ALL 40 census rows and all 5 Any-carriers were ruled (2026-09-11). A register that loses rows"
                + " silently is worse than none, because it still looks authoritative.");
    }


    /**
     * ⛔ The inverted assertion, and the reason this class is not an allowlist: every unguarded
     * absent-true leaf in the shipped corpus must be accounted for — ruled in the register, or
     * explicitly parked on a baseline. A newly authored rule with the flooding shape, or a rule
     * that loses a gate it was ruled to have, fails here instead of disappearing.
     *
     * <p>
     * ⭐ <b>The population is COMPUTED since 2026-10-07</b> ({@code PLAN-requirements-doctrine} row
     * 8): {@link AbsentTrueLeafDetector} folds every single-column leaf with its column absent
     * through the engine's own {@code BroadcastFold}, so every shape a blank value satisfies is in
     * — {@code X != 5}, {@code not in}, {@code f(X) != "lit"}, a negated function, a dotted read —
     * where the two regexes it replaces saw {@code empty(X)} and {@code X != "lit"} only (they
     * survive as the oracle of {@link #theComputedDetectorCoversTheRetiredRegexes()}). And it is
     * split in two halves, each with its own baseline:
     * </p>
     * <ul>
     * <li><b>mf-discharged</b> — the column is a live {@code Message_Folded} trigger of a rule
     * declaring the key, so its absence reports once per dataset ({@link #MF_BASELINE}: the 349
     * {@code empty(X)} pairs that fold today with their verdict unruled, PR3 — ⛔ not "ruled
     * 2-1");</li>
     * <li><b>flood</b> — every other pair: the absence reports once per record ({@link #BASELINE};
     * a pair may also be discharged by an exception row of {@code absent-column-exceptions.tsv}).
     * </li>
     * </ul>
     *
     * @throws IOException
     *             when the shipped corpus or the register cannot be read
     */
    @Test
    void everyFloodShapedPairInTheShippedCorpusIsAccountedFor() throws IOException
    {
        Map<String, String[]> register = registerByPair();
        Set<String> exceptions = exceptionPairs();
        Set<String> floodBaseline = baseline(BASELINE);
        Set<String> mfBaseline = baseline(MF_BASELINE);
        // ⛔ CEILINGS (review round 1, MED-1): a baseline only shrinks by ruling. A NEW rule with
        // the
        // shape must be ruled, not parked — so a regeneration that GROWS a file needs this visible
        // bump, in the commit that does it, naming the pairs.
        assertTrue(floodBaseline.size() <= FLOOD_CEILING && mfBaseline.size() <= MF_CEILING,
                "a baseline grew: flood " + floodBaseline.size() + " (ceiling " + FLOOD_CEILING
                        + "), mf-discharged " + mfBaseline.size() + " (ceiling " + MF_CEILING
                        + "). Rule the new pair (a register row with its role) instead of parking"
                        + " it; a ceiling moves only in a commit that says why.");
        List<AbsentTrueLeafDetector.Pair> open = openPairs();
        Set<String> flood = new LinkedHashSet<>();
        Set<String> mf = new LinkedHashSet<>();
        Map<AbsentTrueLeafDetector.Shape, Integer> byShape = new java.util.EnumMap<>(
                AbsentTrueLeafDetector.Shape.class);
        int dotted = 0;
        for (AbsentTrueLeafDetector.Pair p : open)
        {
            (p.mfDischarged() ? mf : flood).add(p.key());
            byShape.merge(p.shape(), 1, Integer::sum);
            dotted += p.dotted() ? 1 : 0;
        }

        // ⛔⛔ THE PER-SHAPE FLOORS, re-derived 2026-10-07 for the computed detector, never deleted.
        // Their claim is about the DETECTOR — "this shape has not silently un-widened" — and a
        // population floor cannot see it: the empty() share alone clears any total. History of the
        // floors they replace: the `!= "literal"` floor was 12 (F24, 2026-09-12) -> 6 (2026-09-18,
        // the dataset-sensitivity ruling; 2026-10-07 the retired sisters took the unfiltered six);
        // the population floor 450 -> 439 -> 435 -> 424 -> 360, each lowering beside a ruling that
        // gated pairs. Measured 2026-10-07 at cumba-corej-rules 30377ef0 over 3 396 shipped rules:
        // 545 open pairs; re-measured at the review round 1 fold (per-leaf guards, a row-level
        // sibling reads ANOTHER column): 549 — 481 empty-family, 52 calls, 7 `!= "lit"`, 3
        // `!= num`, 3 `not in`, 3 other binary; 54 dotted; 114 flood, 435 mf-discharged. Every
        // floor sits ON its measurement:
        // lower one only in the commit that rules a pair out of the population, naming the pair.
        // ⚑ 481 -> 469 (rule round 2026-10-15-b, catalog queue T13 co-population ground): the
        // Requirements.Variables.All gate on CDISC-AD0377 / AD0380 / AD0412 / AD0425 / AD0427 /
        // AD0431 / AD0433 / AD0445 / AD0448 / AD0450 / AD0452 / AD0466 / AD0470 / AD0474 / AD0478
        // / AD0484 / AD0486 / AD0490 took their secondary-column empty() pairs out of the open
        // population (2-2 rows in the register).
        // ⚑ 469 -> 466 (same round, catalog queue T13-T15): PMDA-AD0247 reads empty(AVAL) only (its
        // STARTDT / ADT / ADTM empty() leaves are gone), PMDA-AD0012 and PMDA-AD1011 test presence
        // (var_exists) in place of their empty(*FL) / empty(*) leaves; PMDA-AD0263 / AD0264 gate
        // *DT / *TM.
        // ⭐ Re-measured at the rule round 2026-10-15-b close (2026-10-17, fold item 22), every
        // floor
        // re-seated ON the measured value of a run at the round's final head - EMPTY 466 -> 489,
        // NEQ_STRING 7 -> 20, CALL / NEQ_NUMBER / NOT_IN / OTHER_BINARY / dotted unchanged
        // (52 / 3 / 3 / 3 / 52), flood 114 -> 167, mf-discharged 393 -> 403, gated 350 -> 364.
        // The lanes lowered floors for their own removals while the merged round's other edits
        // raised the populations; the values are the test's own counts, not derived by arithmetic.
        // ⚑ 489 -> 487 (2026-10-25, rule round PLAN-corpus-shipped-rule-defects item 6):
        // CDISC-SEND-0337 parked (Not Executable), its empty(--STINT) / empty(--ENINT) pairs left
        // the shipped population. 487 -> 482 the same day (item 7): CDISC-SEND-0258.1 parked,
        // its five empty() pairs (RDOMAIN, IDVAR, IDVARVAL, USUBJID, POOLID) left. 482 -> 477
        // (owner 2026-10-25, Q-d): CDISC-SEND-0258 parked like -0258.1, the same five pairs left.
        assertShapeFloor(byShape, AbsentTrueLeafDetector.Shape.EMPTY, 477);
        // ⚑ CALL 52 -> 51 (2026-10-26, PACK J review RB5 #3): FDA-SE2326-A parked as the D-18
        // duplicate of FDA-SE2326; its not is_complete_date_part(TSVAL) pair left the shipped
        // population.
        assertShapeFloor(byShape, AbsentTrueLeafDetector.Shape.CALL, 51);
        assertShapeFloor(byShape, AbsentTrueLeafDetector.Shape.NEQ_STRING, 20);
        assertShapeFloor(byShape, AbsentTrueLeafDetector.Shape.NEQ_NUMBER, 3);
        assertShapeFloor(byShape, AbsentTrueLeafDetector.Shape.NOT_IN, 3);
        assertShapeFloor(byShape, AbsentTrueLeafDetector.Shape.OTHER_BINARY, 3);
        // ⚑ COLUMN_PAIR (PLAN-value-semantics-ruled-unbuilt VS3, 2026-10-25): the column-vs-column
        // reach, measured ON its value at cumba-corej-rules e9ff7a0e — CDISC-CG0174 x14,
        // CDISC-AD0720, CDISC-AD0897, FDA-SD9747.
        // ⚑ COLUMN_PAIR 17 -> 16 (2026-11-01, PACK K rule round VS3): FDA-SD9747 PC.PCTEST is gated
        // now (2-1'); the 16 verdict-1 pairs (CDISC-CG0174 x14, AD0720, AD0897) stay open, ruled.
        assertShapeFloor(byShape, AbsentTrueLeafDetector.Shape.COLUMN_PAIR, 16);
        // ⚑ The dotted floor (plan row 8: "with the 53 dotted mode-A pairs as its floor") — the
        // census context does not evaluate a dotted read, so this is the reach the stand-in rename
        // buys and the one most easily lost. 53 at the rebase, 54 by run (CDISC-CG0033 SV.VISIT,
        // which the rebase's mode A did not count). 54 -> 52 on 2026-10-17 (round 2026-10-15-b,
        // batch 1 #3): FDA-SD0079 / PMDA-SD0079 DM.ARM, ruled out of the population by an
        // in-Check var_exists("DM.ARM") gate (verdict 2-2, recorded as a comment in the register).
        assertTrue(dotted >= 52, "only " + dotted + " dotted absent-true pair(s); 52 on 2026-10-17."
                + " The dotted stand-in fold has stopped matching — fix the detector, never the"
                + " floor.");
        // ⚑ mf-discharged 435 -> 431 on 2026-10-17 (rule round 2026-10-15-b, catalog T12 R-49): the
        // grade leaf left CDISC-AD0401 / AD0402 and PMDA-AD0401 / AD0402 (empty(ATOXGRL) /
        // empty(ATOXGRH), each Message_Folded-discharged) — ADaMIG populates the descriptor even
        // when the grade is null, so the four pairs are ruled out of the population, not lost.
        // mf-discharged 435 -> 428 on 2026-10-17 (rule round 2026-10-15-b, batch 1 #8): the seven
        // AGETXT pairs CDISC-CG0433 / CG0434, FDA-SD1121 / SD1121-A / SD2021, PMDA-SD1121 / SD2021
        // were ruled Type 1 (role EXEMPTION, Keep_Row_Findings) and left the open population.
        // mf-discharged 428 -> 418 the same day (batch 1 #12): the ten SVUPDES / ECSTAT pairs
        // (CDISC-CG0100 / CG0213 / CG0215 / CG0462 / CG0655 / CG0657, FDA/PMDA-SD1017 / SD1018)
        // ruled Type 1 (role EXEMPTION, Keep_Row_Findings) left the open population.
        // ⚑ mf-discharged 435 -> 417 (rule round 2026-10-15-b, catalog queue T13): the 18 gated
        // co-population pairs named at the EMPTY floor above left the mf-discharged half; 417 ->
        // 414
        // with the T13-T15 edits named there (PMDA-AD0247 / AD0012 / AD1011 / AD0263 / AD0264).
        // ⚑ mf-discharged 403 -> 401 (2026-10-25, rule round PLAN-corpus-shipped-rule-defects item
        // 6):
        // CDISC-SEND-0337 parked (Not Executable); its --STINT / --ENINT pairs left the shipped
        // population and the baseline. 401 -> 396 the same day (item 7): CDISC-SEND-0258.1 parked,
        // its five pairs left. 396 -> 391 (owner 2026-10-25, Q-d): CDISC-SEND-0258 parked, its
        // five pairs left.
        assertTrue(flood.size() >= 167 && mf.size() >= 391, "the flood / mf-discharged halves"
                + " collapsed to " + flood.size() + " / " + mf.size()
                + " (114 / 435 at the review round 1 fold, 2026-10-07; 167 / 403 re-measured at the"
                + " rule round 2026-10-15-b close, 2026-10-17; mf 391 after the 2026-10-25 parks of"
                + " CDISC-SEND-0337, -0258.1 and -0258):"
                + " the detector or the Message_Folded trigger test has stopped matching. (Was"
                + " target/rules generated?)");

        List<String> unaccounted = new ArrayList<>();
        for (String pair : flood)
        {
            if (!register.containsKey(pair) && !exceptions.contains(pair)
                    && !floodBaseline.contains(pair))
            {
                unaccounted.add("flood:         " + pair);
            }
        }
        for (String pair : mf)
        {
            if (!register.containsKey(pair) && !mfBaseline.contains(pair))
            {
                unaccounted.add("mf-discharged: " + pair);
            }
        }
        assertEquals(List.of(), unaccounted,
                "a rule in the shipped corpus conjoins an UNGUARDED leaf that is true on an absent"
                        + " column, and no verdict has been taken for it. Rule it against the"
                        + " absent-column decision procedure (CORE-RULES-AUTHORING-GUIDELINES.md"
                        + " §4.4: the column's ROLE decides) and add a row to " + VERDICTS
                        + ", or park it on " + BASELINE + " (flood) / " + MF_BASELINE
                        + " (mf-discharged) — regenerated from target/atl-census.tsv, never"
                        + " hand-edited:\n" + String.join("\n", unaccounted));

        List<String> stale = new ArrayList<>();
        for (String pair : floodBaseline)
        {
            if (!flood.contains(pair) && !register.containsKey(pair))
            {
                stale.add(BASELINE.getFileName() + ": " + pair
                        + (mf.contains(pair) ? " (now mf-discharged: move it)" : ""));
            }
        }
        for (String pair : mfBaseline)
        {
            if (!mf.contains(pair) && !register.containsKey(pair))
            {
                stale.add(MF_BASELINE.getFileName() + ": " + pair
                        + (flood.contains(pair)
                                ? " (now FLOOD-shaped: the rule lost its key or the"
                                        + " column stopped being a live trigger)"
                                : ""));
            }
        }
        assertEquals(List.of(), stale,
                "baseline entries no longer in their half of the population and carrying no verdict"
                        + " either. Something gated them, respelled them or moved them between the"
                        + " halves without recording WHY, which is how a decision becomes"
                        + " indistinguishable from an accident — add the row, then drop the"
                        + " baseline line:\n" + String.join("\n", stale));
    }


    private static void assertShapeFloor(Map<AbsentTrueLeafDetector.Shape, Integer> byShape,
            AbsentTrueLeafDetector.Shape shape, int floor)
    {
        int n = byShape.getOrDefault(shape, 0);
        assertTrue(n >= floor, "only " + n + " open " + shape + " absent-true pair(s); " + floor
                + " on 2026-10-07. Either the detector has stopped matching this shape — fix the"
                + " detector, never the floor — or a ruling gated / respelled one, in which case"
                + " lower it in the SAME commit, naming the pair that left.");
    }


    /**
     * ⭐ The non-vacuity control of the widening (plan row 8): the computed population CONTAINS the
     * population of the two regexes it replaced ({@link #EMPTY} ∪ {@link #NEQ_LITERAL}, under the
     * same gate / guard / compound / dataset-sensitivity filters). Measured 2026-10-07: 451 regex
     * pairs, all inside the computed ones but the two named below — after the detector learned the
     * ADaM marker templates (49 regex pairs it first missed: an ADaM template rule has no compiled
     * Check, so its parsed form is folded through the absent stand-in). A regex pair the computed
     * detector does not see is a class it has gone blind to. ⚠ The oracle's guard test is per CHECK
     * (a {@code var_exists(X)} in another disjunct counts) while the detector's is per LEAF since
     * review round 1 (HIGH-1): the oracle shares the blind spot the detector lost, so it can only
     * under-report and the containment stays a valid lower bound.
     *
     * @throws IOException
     *             when the shipped corpus cannot be read
     */
    @Test
    void theComputedDetectorCoversTheRetiredRegexes() throws IOException
    {
        Set<String> computed = new LinkedHashSet<>();
        openPairs().forEach(p -> computed.add(p.key()));
        Set<String> regex = new LinkedHashSet<>(retiredRegexPairs(EMPTY, false).keySet());
        regex.addAll(retiredRegexPairs(NEQ_LITERAL, true).keySet());
        // ⚑ 451 -> 449 (2026-10-17, rule round 2026-10-15-b, catalog queue T14): PMDA-AD0012 and
        // PMDA-AD1011 left the empty() shape for a column-level presence test.
        assertTrue(regex.size() >= 449, "the retired-regex oracle found only " + regex.size()
                + " pairs (449 on 2026-10-17)");
        List<String> missed = new ArrayList<>(regex);
        missed.removeAll(computed);
        // ⚑ The oracle's compound test is TEXTUAL (" and " / " or "), so it still counts a Check
        // whose only siblings are $-bindings; the detector does not (review round 1 fold). Exactly
        // these two, pinned as a roster so a third cannot hide behind them.
        // + COREJ-SEND-0622 / 0624 (SEND COREJ unit, 2026-10-26), the SENDIG 3.0 ports of
        // CDISC-SEND-0105 / 0106 - not of the .1 pair above, which binds SENDIG 3.1 / 3.1.1 (and
        // DART / GENETOX) only (corrected by REVIEW-SEND L1). Their Check is empty(X) and
        // empty($ts_x): the only sibling is a $-binding, so the oracle's textual compound test
        // counts it and the detector does not. COREJ-SEND-0621 / 0623 (the 3.1 / 3.1.1 ports of
        // the .1 pair, with a TX binding the same way) are census pairs because their
        // Requirements gate SETCD.
        List<String> pins = List.of("CDISC-SEND-0105.1\tSPECIES", "CDISC-SEND-0106.1\tSTRAIN",
                "COREJ-SEND-0622\tSPECIES", "COREJ-SEND-0624\tSTRAIN");
        assertTrue(missed.containsAll(pins), "a pinned oracle-only pair is no longer missed — the"
                + " allowance is stale, drop it: " + pins + " vs " + missed);
        missed.removeAll(pins);
        assertEquals(List.of(), missed,
                "pairs the retired regexes see and the computed detector does not:\n"
                        + String.join("\n", missed));
    }


    /**
     * ⛔⛔ The owner's 2026-09-18 ruling, made checkable: every leaf inside a
     * {@code Sensitivity: "Dataset"} rule LEAVES the flood population, and this proves the
     * exclusion is actually excluding something rather than sitting there inert — or, since the
     * 2026-10-07 sister retirement, that there is nothing to exclude.
     *
     * <p>
     * ⚠ Its shape matters. Asserting "no pair in the population is dataset-sensitivity" would pass
     * <b>vacuously</b> the day the detector stops matching anything at all. So the assertion is a
     * DIFFERENCE: the census's open pairs are taken with and without the exclusion, and the pairs
     * only the unfiltered set holds are the exclusion's work.
     * </p>
     *
     * @throws IOException
     *             when the shipped corpus cannot be read
     */
    @Test
    void datasetSensitivityRulesLeaveTheFloodPopulation() throws IOException
    {
        AbsentTrueLeafDetector.Census census = census();
        List<String> excluded = new ArrayList<>();
        for (AbsentTrueLeafDetector.Pair p : census.pairs())
        {
            if (p.open() && census.datasetSensitivityRules().contains(p.rule()))
            {
                excluded.add(p.key());
            }
        }
        // ⛔ Non-vacuity floor history: 11 pairs left the population on 2026-09-18 (five empty()
        // and six != "literal", all inside the dataset-sensitivity sisters); 11 -> 0 on 2026-10-07
        // (PLAN-message-folded-corpus-alignment): those were the retired sisters. Pinned EXACTLY:
        // a pair reappearing here means a dataset-sensitivity rule with a flood-shaped leaf was
        // authored again. ⚑ Since the computed detector (2026-10-07, plan row 8) the kept sister
        // CDISC-SEND-9438 is still 0: its Check is the bare `empty(FXRESCAT)` (a bare leaf keeps
        // its broadcast verdict). Its non-vacuity rests on onlyDatasetSensitivityIsDeclared.
        assertEquals(List.of(), excluded,
                "the dataset-sensitivity exclusion removed " + excluded.size()
                        + " pair(s) from the flood population; 0 since 2026-10-07 (the retired"
                        + " sisters). A guarded sister is allowed again where the fold cannot"
                        + " express the report (owner N1, R-4.11b (e)) — rule its pairs here"
                        + " deliberately:\n" + String.join("\n", excluded));
        assertTrue(census.datasetSensitivityRules().size() >= 9,
                "only " + census.datasetSensitivityRules().size()
                        + " dataset-sensitivity rule(s) seen;"
                        + " 9 on 2026-10-07 — the exclusion's population went dark");
    }


    /**
     * R-4.11e — every GATED absent-true pair is registered too (plan row 8, 9b): a column in
     * {@code Requirements.Variables.All} / {@code Any} — or delivered by a supplemental dataset the
     * rule declares in {@code Requirements.Datasets} (9c) — whose leaf is true on its absence has a
     * verdict row with its role, or sits on {@link #GATED_BASELINE} (315 pairs on 2026-10-07, owner
     * O8: "baseline"). The one structural exception is the parent of a guarded sister (R-4.11b
     * (e)): its gated SUBJECT is reported by the sister's parentage row. A gated SUBJECT without a
     * row is a gate nobody argued — the {@code COREJ-SDTM-0002} defect (catalog Q88).
     *
     * @throws IOException
     *             when the shipped corpus or a register cannot be read
     */
    @Test
    void everyGatedAbsentTruePairIsRegistered() throws IOException
    {
        Set<String> gatedBaseline = baseline(GATED_BASELINE);
        assertTrue(gatedBaseline.size() <= GATED_CEILING, "the gated baseline grew to "
                + gatedBaseline.size() + " (ceiling " + GATED_CEILING + "): rule the new gate");
        Set<String> sisterParents = sisterParents();
        AbsentTrueLeafDetector.Census census = census();
        Set<String> gated = new LinkedHashSet<>();
        for (AbsentTrueLeafDetector.Pair p : census.pairs())
        {
            if ((p.gated() || p.datasetGated()) && !p.guarded()
                    && !census.datasetSensitivityRules().contains(p.rule()))
            {
                gated.add(p.key());
            }
        }
        List<String> problems = unregisteredGatedPairs(gated, registerByPair().keySet(),
                gatedBaseline, sisterParents);
        assertEquals(List.of(), problems, "R-4.11e: a gated pair whose leaf is true on the"
                + " column's absence carries no verdict row (with its role). A NEW rule's"
                + " gate is RULED — role first, a row in " + VERDICTS + " — never parked:" + " "
                + GATED_BASELINE + " holds only the pairs found when the rule was"
                + " written down (2026-10-07) and is capped:\n" + String.join("\n", problems));
        // Measured 2026-10-07 (confirmation look): 353 gated pairs, 36 with a verdict row, 2 the
        // gated SUBJECT of a guarded-sister parent, 315 baselined. 351 / 34 since the same day's
        // rule round: FDA/PMDA-SD0024 --DTC left the gate (2-2 -> 2-1, owner ruling).
        // 350 on 2026-10-17 (rule round 2026-10-15-b): six gated pairs left by ruling -
        // CDISC-CG0193
        // / FDA-SD1263 / PMDA-SD1263 MBMETHOD (batch 4 Q3, ungated, verdict 1), CDISC-CG0169 COVAL
        // (batch 4 Q4, the leaf is no longer absent-true) and FDA/PMDA-SD1342 RFXSTDTC (batch 5 #9,
        // ungated, 2-1 Message_Folded); measured 350.
        // 364: re-measured at the rule round 2026-10-15-b close (fold item 22), on the measured
        // value of a run at the round's final head.
        assertTrue(gated.size() >= 364, "only " + gated.size() + " gated absent-true pair(s);"
                + " 364 at the rule round 2026-10-15-b close (2026-10-17) — the gated half of the"
                + " detector went dark");
    }


    /**
     * The R-4.11e decision, separated from the corpus so its planted control can drive it: every
     * gated pair is a register row, a baseline line, or the gated SUBJECT of a guarded-sister
     * parent; and every baseline line is still a gated pair without a row (else it is stale).
     */
    static List<String> unregisteredGatedPairs(Set<String> gated, Set<String> registered,
            Set<String> baseline, Set<String> sisterParents)
    {
        List<String> out = new ArrayList<>();
        for (String pair : gated)
        {
            String rule = pair.substring(0, pair.indexOf('\t'));
            if (!registered.contains(pair) && !baseline.contains(pair)
                    && !sisterParents.contains(rule))
            {
                out.add("unregistered: " + pair);
            }
        }
        for (String pair : baseline)
        {
            if (!gated.contains(pair) || registered.contains(pair))
            {
                out.add("stale baseline line: " + pair);
            }
        }
        return out;
    }


    /**
     * ⭐ The cross-domain {@code filter=} reach (PACK J review RB5 #6, fold lane fdet, 2026-10-26):
     * the detector folds the filter leaves of every {@code domain=} call a Check reaches, and the
     * shipped corpus carries exactly these pairs from it — a ROSTER, not a count, so a re-keyed or
     * respelled pair reds as well as a lost one (a count pin is blind to a re-key). Measured ON the
     * census at the widening: 2 pairs over the 76 rules whose bindings filter another domain, both
     * gated and registered (2-1'). A pair joining or leaving the roster is ruled in the register
     * and named here in the same commit.
     *
     * @throws IOException
     *             when the shipped corpus cannot be read
     */
    @Test
    void theCrossDomainFilterReachIsTheRoster() throws IOException
    {
        Set<String> reached = new LinkedHashSet<>();
        Map<String, JsonNode> shipped = shippedRules();
        for (Map.Entry<String, net.cumba.corej.core.model.Rule> e : AbsentTrueLeafDetector
                .shippedRules().entrySet())
        {
            JsonNode body = shipped.get(e.getKey());
            if (body == null)
            {
                continue;
            }
            net.cumba.corej.core.model.Rule spec = AbsentTrueLeafDetector.probe(e.getValue())
                    .spec();
            Set<String> gates = AbsentTrueLeafDetector.writtenGates(body);
            for (net.cumba.corej.core.expr.ast.Expr root : AbsentTrueLeafDetector
                    .compiledRoots(spec))
            {
                AbsentTrueLeafDetector.foreignFilterPairs(e.getValue(), root, spec, gates, body)
                        .forEach(p -> reached.add(p.key()));
            }
        }
        // + the three COREJ pairs of the landing (PLAN-corej-family-landing phase 1, 2026-10-26;
        // verdict rows
        // from catalog FIX-JB G: 0004 SE.ETCD 2-1', 0311 DS.DSSCAT 2-2, 1176 CE.CEOCCUR 1).
        assertEquals(
                Set.of("CDISC-SEND-0167-A\tDS.DSUSCHFL", "CDISC-CG9693\tSE.ETCD",
                        "COREJ-SDTM-0004\tSE.ETCD", "COREJ-SDTM-0311\tDS.DSSCAT",
                        "COREJ-SDTM-1176\tCE.CEOCCUR",
                        // SEND COREJ unit 2026-10-26: its verdict row is in the register
                        "COREJ-SEND-1069\tBW.BWORRES"),
                reached,
                "the cross-domain filter= reach of AbsentTrueLeafDetector moved: rule the new pair"
                        + " in " + VERDICTS + " and update this roster, or fix the detector if a"
                        + " pair was lost");
    }


    /**
     * ⭐ The referential reach ({@code PLAN-absent-column-referential-targets} I1, 2026-11-01; made
     * a ROSTER by the round review B-M2): the {@code REFERENTIAL_TARGET} /
     * {@code REFERENTIAL_FILTER} pairs the detector raises are EXACTLY the register rows whose
     * argument names a referential kind — a re-keyed, lost or new pair reds here, which a count
     * floor cannot see (a re-key conserves every count). The two sets were equal at the widening:
     * 277 pairs (256 targets, 21 filter conjuncts). A pair joining or leaving is ruled in
     * {@link #VERDICTS} in the same commit.
     *
     * @throws IOException
     *             when the shipped corpus or the register cannot be read
     */
    @Test
    void theReferentialReachIsTheRegisterRoster() throws IOException
    {
        Set<String> raised = new java.util.TreeSet<>();
        for (AbsentTrueLeafDetector.Pair p : census().pairs())
        {
            if (p.shape() == AbsentTrueLeafDetector.Shape.REFERENTIAL_TARGET
                    || p.shape() == AbsentTrueLeafDetector.Shape.REFERENTIAL_FILTER)
            {
                raised.add(p.key() + "\t" + p.shape());
            }
        }
        Set<String> registered = new java.util.TreeSet<>();
        List<String> unclassified = new ArrayList<>();
        for (String[] c : rows(VERDICTS))
        {
            if (c.length != COLUMNS)
            {
                continue;
            }
            String kind = referentialKind(c[7]);
            if (kind != null)
            {
                registered.add(c[0] + "\t" + c[1] + "\t" + kind);
            }
            else if (c[7].toLowerCase(java.util.Locale.ROOT).contains("referential")
                    && !REFERENTIAL_PROSE_ONLY.contains(c[0] + "\t" + c[1]))
            {
                unclassified.add(c[0] + " / " + c[1]);
            }
        }
        assertEquals(List.of(), unclassified, "a register row's argument mentions 'referential'"
                + " without naming its kind (REFERENTIAL_TARGET / REFERENTIAL_FILTER): name the kind,"
                + " or add the pair to REFERENTIAL_PROSE_ONLY with its reason");
        Set<String> unregistered = new java.util.TreeSet<>(raised);
        unregistered.removeAll(registered);
        Set<String> stale = new java.util.TreeSet<>(registered);
        stale.removeAll(raised);
        assertEquals("", rosterDiff(unregistered, stale), "the referential roster moved");
    }

    /**
     * The register rows whose argument mentions "referential" only through the plan's name —
     * {@code PLAN-absent-column-referential-targets} table 2c, VS3's {@code COLUMN_PAIR} rows
     * (round confirmation look LOW-2): a column-vs-column comparison, not a referential kind. An
     * exact roster, so a referential row whose prose lost its kind token reds instead of slipping
     * out of the roster above.
     */
    static final Set<String> REFERENTIAL_PROSE_ONLY = Set.of("FDA-SD9747\tPC.PCTEST",
            "CDISC-CG0174\tAE.AETERM", "CDISC-CG0174\tBE.BETERM", "CDISC-CG0174\tCE.CETERM",
            "CDISC-CG0174\tDS.DSTERM", "CDISC-CG0174\tDV.DVTERM", "CDISC-CG0174\tHO.HOTERM",
            "CDISC-CG0174\tMH.MHTERM", "CDISC-CG0174\tAG.AGTRT", "CDISC-CG0174\tCM.CMTRT",
            "CDISC-CG0174\tEC.ECTRT", "CDISC-CG0174\tEX.EXTRT", "CDISC-CG0174\tML.MLTRT",
            "CDISC-CG0174\tPR.PRTRT", "CDISC-CG0174\tSU.SUTRT", "CDISC-AD0720\tADSL.TRTSEQP",
            "CDISC-AD0897\tADSL.TRTSEQA");

    /** The referential kind a register argument names first, or null. */
    static @Nullable String referentialKind(String argument)
    {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("REFERENTIAL_(TARGET|FILTER)")
                .matcher(argument);
        return m.find() ? "REFERENTIAL_" + m.group(1) : null;
    }


    /** The roster diff, empty when both sides agree. */
    static String rosterDiff(Set<String> unregistered, Set<String> stale)
    {
        return unregistered.isEmpty() && stale.isEmpty() ? ""
                : "raised but not registered: " + unregistered
                        + "; registered but no longer raised: " + stale;
    }


    /**
     * Every verdict-1 register row is still raised by the detector (round review B-M2): a Type 1
     * argument for a pair the census no longer reaches argues nothing — the rule was respelled or
     * gated and the row is history. Parked rows are judged by
     * {@link #everyVerdictStillAgreesWithTheShippedCorpus}.
     *
     * @throws IOException
     *             when the shipped corpus or the register cannot be read
     */
    @Test
    void everyTypeOneRowIsStillRaised() throws IOException
    {
        Set<String> raised = new java.util.HashSet<>();
        census().pairs().forEach(p -> raised.add(p.key()));
        List<String> unraised = new ArrayList<>();
        for (String[] c : rows(VERDICTS))
        {
            if (c.length == COLUMNS && "1".equals(c[3]) && !PARKED.equals(c[4])
                    && !raised.contains(c[0] + "\t" + c[1]))
            {
                unraised.add(c[0] + " / " + c[1]);
            }
        }
        assertEquals(List.of(), unraised,
                "verdict-1 rows whose pair the detector no longer raises");
    }


    /**
     * The planted control of R-4.11e: an unregistered gated pair reds, a registered one does not.
     */
    @Test
    void thePlantedControlRedsAnUnregisteredGatedPair()
    {
        Set<String> gated = Set.of("COREJ-SDTM-0002\tACTARMUD", "R\tX");
        assertEquals(List.of("unregistered: COREJ-SDTM-0002\tACTARMUD"),
                unregisteredGatedPairs(gated, Set.of("R\tX"), Set.of(), Set.of()));
        assertEquals(List.of(), unregisteredGatedPairs(gated, Set.of("R\tX"),
                Set.of("COREJ-SDTM-0002\tACTARMUD"), Set.of()), "baselined");
        assertEquals(List.of(),
                unregisteredGatedPairs(gated, Set.of("R\tX"), Set.of(), Set.of("COREJ-SDTM-0002")),
                "a guarded-sister parent");
        assertEquals(List.of("stale baseline line: GONE\tY"), unregisteredGatedPairs(gated,
                Set.of("R\tX", "COREJ-SDTM-0002\tACTARMUD"), Set.of("GONE\tY"), Set.of()));
    }


    /**
     * R-4.11b, the role table (review round 1, MED-5): a SUBJECT gated alone (2-2) is the
     * authority's out-of-scope clause — its argument cites "present in dataset" — or one of the
     * {@link #SUBJECT_2_2_PREDATES_D1} rulings.
     *
     * @throws IOException
     *             when the register cannot be read
     */
    @Test
    void aSubjectGatedAloneCitesItsAuthority() throws IOException
    {
        Map<String, Path> files = authoredRuleFiles();
        assertEquals(List.of(),
                subject22WithoutAuthority(rows(VERDICTS), rows(EXCEPTIONS),
                        id -> authorityText(files.get(id))),
                "a SUBJECT carries 2-2 (gate alone) without the authority's \"present in dataset\""
                        + " clause: D1's SUBJECT default is 2-1 (guidelines §4.4, the role table)");
    }


    /**
     * The MED-5 decision; {@link #SUBJECT_2_2_PREDATES_D1} is an exact roster. A SUBJECT 2-2 is
     * authorised by the authority's "present in dataset" clause, by an IG licence to omit the
     * column ({@link #LICENCE_TO_OMIT}, {@code Q122-L}), or by an owner override of D1 in the 2-2
     * direction — an {@code over-ride} row in {@code absent-column-exceptions.tsv} marked
     * {@code D1-override} ({@code Q111}; catalog Q175), read exactly as
     * {@link #subjectType1WithoutOverride} reads them.
     */
    static List<String> subject22WithoutAuthority(List<String[]> verdicts,
            List<String[]> exceptions)
    {
        return subject22WithoutAuthority(verdicts, exceptions, id -> "");
    }


    /**
     * As above, and (LB-Q2) a 2-2 argument quoting a span found verbatim in one of the rule's
     * authority-sourced fields ({@code authority}: rule id → those fields' text) is authorised.
     */
    static List<String> subject22WithoutAuthority(List<String[]> verdicts,
            List<String[]> exceptions, Function<String, String> authority)
    {
        Set<String> overridden = d1Overrides(exceptions);
        List<String> offenders = new ArrayList<>();
        for (String[] c : verdicts)
        {
            if (c.length == COLUMNS && "2-2".equals(c[3]) && "SUBJECT".equals(c[ROLE])
                    && !c[7].contains(PRESENT_IN_DATASET) && !LICENCE_TO_OMIT.matcher(c[7]).find()
                    && !quotesItsAuthority(c[7], authority.apply(c[0]))
                    && !overridden.contains(c[0] + "\t" + c[1]))
            {
                offenders.add(c[0] + "\t" + c[1]);
            }
        }
        List<String> out = new ArrayList<>();
        offenders.stream().filter(p -> !SUBJECT_2_2_PREDATES_D1.contains(p)).forEach(out::add);
        SUBJECT_2_2_PREDATES_D1.stream().filter(p -> !offenders.contains(p)).forEach(
                p -> out.add("no longer an uncited SUBJECT 2-2 — drop it from the roster: " + p));
        return out;
    }


    /**
     * LB-Q2: whether {@code argument} quotes a span of at least {@link #MIN_QUOTED_WORDS} words
     * that occurs verbatim (whitespace collapsed) in {@code authorityText}.
     */
    static boolean quotesItsAuthority(String argument, String authorityText)
    {
        String haystack = collapse(authorityText);
        if (haystack.isEmpty())
        {
            return false;
        }
        Matcher m = QUOTED_SPAN.matcher(argument);
        while (m.find())
        {
            String span = collapse(m.group(1) != null ? m.group(1) : m.group(2));
            if (span.split(" ").length >= MIN_QUOTED_WORDS && haystack.contains(span))
            {
                return true;
            }
        }
        return false;
    }


    private static String collapse(String s)
    {
        return s.replaceAll("\\s+", " ").strip();
    }


    /**
     * The authority-sourced text of an authored rule ({@link #AUTHORITY_SOURCE_FIELDS}): its
     * family's {@code Source} sheet fields and its docs side-car's {@code Cited_Guidance}; empty
     * for a family with none (COREJ, DRAFT) or a rule without a file.
     */
    static String authorityText(@Nullable Path checkFile)
    {
        if (checkFile == null)
        {
            return "";
        }
        try
        {
            String family = checkFile.getParent().getFileName().toString();
            Path docs = Path.of("rules-src", "docs", family).resolve(checkFile.getFileName());
            return authorityText(family, Files.readString(checkFile, StandardCharsets.UTF_8),
                    Files.isRegularFile(docs) ? Files.readString(docs, StandardCharsets.UTF_8)
                            : "");
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    /** {@link #authorityText(Path)} over the texts of a rule file and its docs side-car. */
    static String authorityText(String family, String checkYaml, String docsYaml) throws IOException
    {
        List<String> fields = AUTHORITY_SOURCE_FIELDS.get(family);
        if (fields == null)
        {
            return "";
        }
        StringBuilder out = new StringBuilder();
        JsonNode source = YAML.readTree(checkYaml).path("Source");
        for (String f : fields)
        {
            if (source.path(f).isTextual())
            {
                out.append(source.path(f).asText()).append(FIELD_SEPARATOR);
            }
        }
        if (!docsYaml.isBlank())
        {
            for (JsonNode citations : YAML.readTree(docsYaml).path("Citations"))
            {
                for (JsonNode c : citations)
                {
                    out.append(c.path("Cited_Guidance").asText("")).append(FIELD_SEPARATOR);
                }
            }
        }
        return out.toString();
    }


    /**
     * LB-Q2 controls: a verbatim authority quote authorises a SUBJECT 2-2; the same span found only
     * in generator-written text, a span absent from every authority field, or a too-short quote
     * does not.
     */
    @Test
    void aVerbatimAuthorityQuoteAuthorisesASubject22() throws IOException
    {
        String span = "When TRTP and TRTPN are present, TRTPN is required";
        String cdisc = "Core:\n  Id: \"CDISC-X\"\nSource:\n  Condition: \"" + span + ".\"\n";
        String corej = "Core:\n  Id: \"COREJ-X\"\nSource:\n  Plain_Text: \"" + span + ".\"\n";
        String proposed = "Core:\n  Id: \"CDISC-Y\"\nSource_Proposed:\n  Condition: \"" + span
                + ".\"\n";
        String straddle = "Core:\n  Id: \"CDISC-Z\"\nSource:\n  Rule: \"the end of one\"\n"
                + "  Condition: \"the start of the other\"\n";
        Map<String, String> authority = Map.of("CDISC-Z", authorityText("CDISC", straddle, ""),
                "CDISC-X", authorityText("CDISC", cdisc, ""), "COREJ-X",
                authorityText("COREJ", corej, ""), "CDISC-Y", authorityText("CDISC", proposed, ""));
        List<String[]> rows = new ArrayList<>();
        for (String[] r : List.of(new String[]
        {
                "CDISC-X", "TRTPN", "the sheet: \"" + span + "\""
        }, new String[]
        {
                "COREJ-X", "TRTPN", "the entry: \"" + span + "\""
        }, new String[]
        {
                "CDISC-Y", "TRTPN", "proposed: \"" + span + "\""
        }, new String[]
        {
                "CDISC-X", "TRTP", "the sheet: \"when TRTP is absent nothing applies\""
        }, new String[]
        {
                "CDISC-X", "TRTA", "the sheet: \"TRTPN is required\""
        }, new String[]
        {
                "CDISC-Z", "TRTPN", "two fields: \"the end of one the start of the other\""
        }))
        {
            rows.add(new String[]
            {
                    r[0], r[1], r[0], "2-2", "shipped", "d", "-", r[2], "SUBJECT"
            });
        }
        List<String> roster = new ArrayList<>(SUBJECT_2_2_PREDATES_D1);
        List<String> offenders = subject22WithoutAuthority(rows, List.of(),
                id -> authority.getOrDefault(id, ""));
        roster.forEach(p -> offenders
                .remove("no longer an uncited SUBJECT 2-2 — drop it from the roster: " + p));
        assertEquals(List.of("COREJ-X\tTRTPN", "CDISC-Y\tTRTPN", "CDISC-X\tTRTP", "CDISC-X\tTRTA",
                "CDISC-Z\tTRTPN"), offenders);
    }


    /** The planted control of MED-5, both ways, and the exact roster. */
    @Test
    void thePlantedControlRedsAnUncitedSubject22()
    {
        List<String[]> roster = new ArrayList<>();
        for (String pair : SUBJECT_2_2_PREDATES_D1)
        {
            String[] t = pair.split("\t", -1);
            roster.add(new String[]
            {
                    t[0], t[1], t[0], "2-2", "shipped", "d", "-", "a", "SUBJECT"
            });
        }
        List<String[]> rows = new ArrayList<>(roster);
        rows.add(new String[]
        {
                "R", "X", "R", "2-2", "shipped", "d", "-", "argued", "SUBJECT"
        });
        rows.add(new String[]
        {
                "R", "Y", "R", "2-2", "shipped", "d", "-",
                "the sheet Condition says Y present in dataset", "SUBJECT"
        });
        rows.add(new String[]
        {
                "R", "Z", "R", "2-2", "shipped", "d", "-", "a", "TRIGGER"
        });
        rows.add(new String[]
        {
                "R", "L", "R", "2-2", "shipped", "d", "-",
                "the IG cell reads 'Record the class or omit LCLAS'", "SUBJECT"
        });
        rows.add(new String[]
        {
                "R", "M", "R", "2-2", "shipped", "d", "-", "argued, or omit the value", "SUBJECT"
        });
        rows.add(new String[]
        {
                "R", "O", "R", "2-2", "shipped", "d", "-", "argued", "SUBJECT"
        });
        String[] override =
        {
                "R", "O", "2-1", "2-2", "over-ride", "2026-10-21", "D1-override. Owner …"
        };
        String[] notAnOverride =
        {
                "R", "X", "2-1", "2-2", "over-ride", "2026-10-21", "argued"
        };
        // Q122-L: "or omit LCLAS" licenses R/L; "or omit the value" names no column, so R/M reds;
        // Q111: R/O has a D1-override exception row, R/X's exception row is not marked one.
        assertEquals(List.of("R\tX", "R\tM"),
                subject22WithoutAuthority(rows, List.of(override, notAnOverride)));
        assertEquals(List.of("R\tX", "R\tM", "R\tO"), subject22WithoutAuthority(rows, List.of()),
                "without its exception row the owner-overridden pair reds");
        assertEquals(1,
                subject22WithoutAuthority(roster.subList(1, roster.size()), List.of()).size(),
                "a roster pair that disappears reds too (exact roster)");
    }


    /**
     * R-4.11b (c) — the partial gate (review round 1, LOW): the detector marks exactly the
     * {@code CDISC-SEND-0330} / {@code PCCALCN} pair dataset-gated (its population, 2026-10-07),
     * and a Type 1 beside such a gate must name it.
     *
     * @throws IOException
     *             when the shipped corpus cannot be read
     */
    @Test
    void theSupplementalDatasetGateIsPartial() throws IOException
    {
        List<String> gated = census().pairs().stream()
                .filter(AbsentTrueLeafDetector.Pair::datasetGated)
                .map(AbsentTrueLeafDetector.Pair::key).toList();
        assertEquals(List.of("CDISC-SEND-0330\tPCCALCN"), gated,
                "the R-4.11b (c) population moved — re-derive it deliberately");
        assertTrue(argumentNamesThePartialGate("since 2026-09-30 Requirements.Datasets [SUPPPC]"));
        assertTrue(!argumentNamesThePartialGate("With no SUPPPC dataset at all PCCALCN is absent"),
                "the pre-2026-09-30 argument (gap C7) must red");
        String check = "PCSTRESC == \"BLQ\" and empty(PCCALCN)";
        String req = ",\"Requirements\":{\"Variables\":{\"All\":[\"PCSTRESC\"]},"
                + "\"Datasets\":[\"SUPPPC\"]}";
        List<AbsentTrueLeafDetector.Pair> pairs = AbsentTrueLeafDetector.pairs(
                AbsentTrueLeafDetectorTest.rule("T-9C", check, req, ""),
                AbsentTrueLeafDetectorTest.body(check, req, ""));
        assertTrue(pairs.stream().anyMatch(p -> "PCCALCN".equals(p.column()) && p.datasetGated()),
                pairs.toString());
    }


    /** Whether a Type 1 argument describes the partial {@code Requirements.Datasets} gate. */
    static boolean argumentNamesThePartialGate(String argument)
    {
        return argument.contains("Requirements.Datasets");
    }


    /**
     * R-4.11b (a) — a Type 1 verdict on a SUBJECT is an owner override of D1 (plan row 8, 9a,
     * review LOW-6): the row's pair has an {@code over-ride} row in
     * {@code absent-column-exceptions.tsv} whose reason carries {@code D1-override}; and every
     * exception row's {@code type} is one of its vocabulary, which nothing validated before.
     *
     * @throws IOException
     *             when a register cannot be read
     */
    @Test
    void aSubjectType1IsAnOwnerOverride() throws IOException
    {
        List<String[]> exceptions = rows(EXCEPTIONS);
        List<String> badType = new ArrayList<>();
        for (String[] c : exceptions)
        {
            if (c.length < 7 || !EXCEPTION_TYPES.contains(c[4]))
            {
                badType.add(c[0] + " / " + (c.length > 1 ? c[1] : "?") + ": type '"
                        + (c.length > 4 ? c[4] : "") + "' is not one of " + EXCEPTION_TYPES);
            }
        }
        assertEquals(List.of(), badType, "absent-column-exceptions.tsv rows with an unknown type");
        assertTrue(exceptions.size() >= 15,
                "only " + exceptions.size() + " exception row(s); 15" + " live on 2026-10-07");
        assertEquals(List.of(), subjectType1WithoutOverride(rows(VERDICTS), exceptions),
                "R-4.11b (a): a SUBJECT carries verdict 1 without an owner override. D1's default"
                        + " for a SUBJECT is 2-1 (owner 2026-10-05); a Type 1 needs an over-ride"
                        + " row in " + EXCEPTIONS + " marked D1-override, with the owner's words");
    }


    /**
     * The 9a decision. ⛔ {@link #PREDATES_D1} is an EXACT roster: a listed pair that stops being a
     * SUBJECT Type 1 without an override reds too, so the list can only shrink by a ruling.
     */
    static List<String> subjectType1WithoutOverride(List<String[]> verdicts,
            List<String[]> exceptions)
    {
        Set<String> overridden = d1Overrides(exceptions);
        List<String> offenders = new ArrayList<>();
        for (String[] c : verdicts)
        {
            if (c.length == COLUMNS && "1".equals(c[3]) && "SUBJECT".equals(c[ROLE])
                    && !overridden.contains(c[0] + "\t" + c[1]))
            {
                offenders.add(c[0] + "\t" + c[1]);
            }
        }
        List<String> out = new ArrayList<>();
        for (String pair : offenders)
        {
            if (!PREDATES_D1.contains(pair))
            {
                out.add(pair);
            }
        }
        for (String pair : PREDATES_D1)
        {
            if (!offenders.contains(pair))
            {
                out.add("no longer a SUBJECT Type 1 without an override — drop it from"
                        + " PREDATES_D1: " + pair);
            }
        }
        return out;
    }


    /** The planted control of 9a. */
    @Test
    void thePlantedControlRedsAnUnoverriddenSubjectType1()
    {
        String[] subject =
        {
                "R", "X", "R", "1", "shipped", "2026-10-07", "-", "argued", "SUBJECT"
        };
        String[] exemption =
        {
                "R", "Y", "R", "1", "shipped", "2026-10-07", "-", "argued", "EXEMPTION"
        };
        List<String[]> base = new ArrayList<>();
        for (String pair : PREDATES_D1)
        {
            String[] t = pair.split("\t", -1);
            base.add(new String[]
            {
                    t[0], t[1], t[0], "1", "shipped", "d", "-", "a", "SUBJECT"
            });
        }
        List<String[]> rows = new ArrayList<>(base);
        rows.add(subject);
        rows.add(exemption);
        assertEquals(List.of("R\tX"), subjectType1WithoutOverride(rows, List.of()));
        String[] override =
        {
                "R", "X", "2-1", "1", "over-ride", "2026-10-07", "⭐ OWNER RULING, D1-override: …"
        };
        assertEquals(List.of(), subjectType1WithoutOverride(rows, List.<String[]> of(override)));
        assertEquals(1, subjectType1WithoutOverride(base.subList(1, base.size()), List.of()).size(),
                "a PREDATES_D1 pair that disappears reds too (exact roster)");
    }


    /**
     * ⚠ The tripwire behind {@link #datasetSensitivityRulesLeaveTheFloodPopulation()}'s premise.
     * The ruling is about {@code Dataset}, and the exclusion matches that one string — but
     * {@code RuleRunner}'s {@code rowBased} is {@code == Sensitivity.RECORD}, so {@code Group} and
     * {@code Study} collapse exactly the same way and would deserve the same treatment. Nobody has
     * ruled on them because the corpus has none: measured 2026-09-18, 42 rules declare
     * {@code Sensitivity} and all 42 declare {@code "Dataset"}. The day one does not, this reds and
     * the decision gets taken deliberately instead of the rule quietly staying in a population it
     * does not belong to.
     *
     * <p>
     * ⛔⛔ {@code "Record"} is EXPLICITLY ALLOWED here, and that is not a loosening — corrected
     * 2026-09-18 (review round 1, F2). {@code Sensitivity.RECORD} is a legal enum member
     * ({@code net.cumba.corej.core.model.Sensitivity}) and {@code RulePackageLoader}'s
     * {@code deriveOmittedFields} honours an authored value over the derivation (it only LOGS the
     * disagreement), so declaring {@code Sensitivity: "Record"} on a new rule is the natural and
     * desirable thing to do — it pins the field instead of leaving it to be inferred. The first
     * shape of this test asserted the declared set was exactly {@code {Dataset}}, so that benign
     * declaration reddened, and its message told the reader to "decide whether the new value joins"
     * the exclusion. ⛔ For {@code Record} that is exactly backwards: joining it would take every
     * record-level rule out of the flood population and blind this whole class. A test whose
     * failure message points at the wrong repair is worse than no test.
     * </p>
     *
     * @throws IOException
     *             when the shipped corpus cannot be read
     */
    @Test
    void onlyDatasetSensitivityIsDeclared() throws IOException
    {
        Set<String> declared = new LinkedHashSet<>();
        int carriers = 0;
        for (JsonNode rule : shippedRules().values())
        {
            String value = rule.path("Sensitivity").asText("");
            if (!value.isEmpty())
            {
                carriers++;
                declared.add(value);
            }
        }
        Set<String> collapsing = new LinkedHashSet<>(declared);
        collapsing.removeAll(HARMLESS_SENSITIVITIES);
        assertEquals(Set.of(), collapsing,
                "a Sensitivity value other than \"Dataset\", \"Record\" or \"Study\" is declared in the"
                        + " shipped corpus: " + collapsing + ". RuleRunner's rowBased is"
                        + " `== Sensitivity.RECORD`, so Group and Study collapse to one finding"
                        + " per dataset exactly as Dataset does, and R-4.11b's question does not"
                        + " arise for them either — but the 2026-09-18 ruling names Dataset alone"
                        + " and isDatasetSensitivity matches that one string, so such a rule is"
                        + " sitting in a flood population it does not belong to. Take the ruling"
                        + " for the new value deliberately; do not widen the match silently."
                        + " ⛔ \"Record\" is NOT this red and must NEVER join the exclusion:"
                        + " record-level rules ARE the flood population, and excluding them"
                        + " would blind this class completely.");
        // 42 -> 37 on 2026-09-19 (PLAN-retire-core-family phase 6), measured exactly 37 — this
        // floor sat ON its population, so it had zero headroom.
        // 37 -> 9 on 2026-10-07 (PLAN-message-folded-corpus-alignment): the retired absent-column
        // sisters declared it; the nine left are the conditional TV presence set and kin.
        assertTrue(carriers >= 9, "only " + carriers + " rule(s) declare Sensitivity; 37 did"
                + " 2026-09-18, 9 on 2026-10-07. A collapse here makes the exclusion inert with"
                + " nothing else red.");
    }


    /**
     * ⭐ The assertion that makes a verdict load-bearing rather than prose: the register must still
     * agree with the corpus.
     *
     * <ul>
     * <li>A <b>Type 1</b> pair must still be <b>ungated</b> — gating it would delete the findings
     * the argument says are real, and the argument would sit there looking like it still
     * applied.</li>
     * <li>A gated verdict marked {@code shipped} must still <b>carry its gate</b>.</li>
     * <li>A gated verdict marked {@code ruled} must still be <b>ungated</b> — once executed the row
     * moves to {@code shipped}, so a mismatch means the execution happened and the register was not
     * updated.</li>
     * </ul>
     *
     * @throws IOException
     *             when the shipped corpus or the register cannot be read
     */
    @Test
    void everyVerdictStillAgreesWithTheShippedCorpus() throws IOException
    {
        Map<String, Set<String>> gates = gatesByRule();
        Map<String, Set<String>> packages = packagesByRule();
        Map<String, Path> authored = authoredRuleFiles();
        Map<String, JsonNode> shipped = shippedRules();
        List<String> drift = new ArrayList<>();
        List<String> unjoinable = new ArrayList<>();
        Set<String> datasetGated = supplementalDatasetRules(shipped);
        int checked = 0;
        int parkedChecked = 0;
        for (String[] c : rows(VERDICTS))
        {
            if (c.length != COLUMNS)
            {
                continue;
            }
            // ⛔⛔ THE LOUD SKIP (review round 1, F3). This branch used to be
            // `|| !gates.containsKey(c[0])` on the line above — a silent `continue` for any row
            // whose rule is not in the shipped corpus. Measured 2026-09-18: TWO of the 178 rows
            // were being skipped by it (CDISC-CG0328 / TEENRL and / TEDUR), so their
            // `2-1 / shipped` verdict and their sister-id claim were unverified and nothing said
            // so. A row that cannot be joined is now named, not skipped, and the only way past
            // this check is the `parked` status with its own two-way evidence below.
            if (!gates.containsKey(c[0]))
            {
                if (!PARKED.equals(c[4]))
                {
                    unjoinable.add(c[0] + " / " + c[1] + " (" + c[3] + ", " + c[4] + "): names a"
                            + " rule that is NOT in the shipped corpus, so every corpus claim in"
                            + " this row — the gate, the verdict, the sister — is unverifiable."
                            + " If the rule was parked or superseded rather than retired, set"
                            + " status '" + PARKED + "' and say in the argument column which rule"
                            + " carries the verdict now; if it was retired, the row is history and"
                            + " belongs with the rule that replaced it. ⛔ Do not delete the row"
                            + " to silence this: R-4.11b's escape hatch is this register, and a"
                            + " deleted argument is an unargued leaf.");
                }
                else
                {
                    parkedChecked++;
                    Path yaml = authored.get(c[0]);
                    // ⛔⛔ THE PARSED FIELD, not a substring (review round 2, F13b). This test was
                    // `readString(yaml).contains("Executability: \"Not Executable\"")`, which a
                    // YAML COMMENT satisfies — and so does any prose field that quotes the line,
                    // ExecutabilityHint.Detail being the obvious candidate in exactly these
                    // files. The evidence for a parked row is that the corpus generator SEES the
                    // field, so it is read the way the generator does: the parsed top-level value,
                    // as isDatasetSensitivity already reads Sensitivity off the shipped rule.
                    if (yaml == null || !PARKED_EXECUTABILITY.equals(executabilityOf(yaml)))
                    {
                        unjoinable.add(c[0] + " / " + c[1] + ": status '" + PARKED + "' claims the"
                                + " rule is deliberately out of the shipped corpus, but its"
                                + " authored yaml declares no top-level Executability: \""
                                + PARKED_EXECUTABILITY + "\" field (parsed, so a comment or a"
                                + " prose field quoting that line does not count). Either the"
                                + " parking was never authored (the rule is missing from the"
                                + " corpus for some OTHER reason, which is a defect) or this"
                                + " status is being used as an escape hatch for a row that cannot"
                                + " be verified.");
                    }
                    // ⛔ The OTHER stated obligation of a parked row, unasserted until 2026-09-18
                    // (review round 2, F13a): this register's header and the `unjoinable` message
                    // above both require a parked row to "say in the argument column which rule
                    // carries the verdict now", and nothing checked it — the two rows on file do
                    // name CDISC-CG0329, so it was a hole rather than a defect. A parked row is a
                    // 2-1 discharge whose own rule is gone, so if the carrier is gone too the
                    // absence is reported by nothing at all: the same expiry the 2-1/2-1' branches
                    // in everyVerdictRowIsWellFormedAndResolves exist to catch, one status over.
                    // ⚠ Same KNOWN LIMIT as the sister check, and for the same reason: column 8 is
                    // prose, so the ids are EXTRACTED and at least one must resolve — requiring
                    // all of them would red on R-5.26, D-8 and every other id-shaped token. The
                    // row's OWN id does not count (both rows quote it), and the carrier must be
                    // in the SHIPPED corpus, not merely authored: an authored-but-parked carrier
                    // reports nothing either.
                    List<String> carriers = SISTER_ID.matcher(c[7]).results()
                            .map(MatchResult::group).filter(id -> !id.equals(c[0]))
                            .filter(gates::containsKey).toList();
                    if (carriers.isEmpty())
                    {
                        unjoinable.add(c[0] + " / " + c[1] + ": status '" + PARKED + "', but its"
                                + " argument column names no OTHER rule that is in the shipped"
                                + " corpus, so nothing on file says which rule carries the verdict"
                                + " now. A parked row's whole claim is that the verdict survives"
                                + " on a twin (CDISC-CG0329 for the CDISC-CG0328 rows); without a"
                                + " live carrier the pair is gated with nothing reporting it and"
                                + " the row is history, not a discharge. Name the carrying rule in"
                                + " column 8, or re-derive the verdict.");
                    }
                }
                continue;
            }
            if (PARKED.equals(c[4]))
            {
                drift.add(c[0] + " / " + c[1] + ": status '" + PARKED + "', but the rule is BACK"
                        + " in the shipped corpus — the row's claims are checkable again and the"
                        + " status must return to 'shipped' or 'ruled' once re-derived.");
            }
            checked++;
            boolean gated = gates.get(c[0]).contains(c[1]);
            String where = c[0] + " / " + c[1] + " (" + c[3] + ", " + c[4] + ")";
            // ⚑ The verdict-0 branch (a dataset-sensitivity sister's row) is retired with its
            // vocabulary entry, 2026-10-07 (PR11, see VERDICTS_ALLOWED).
            if ("1".equals(c[3]) && gated)
            {
                drift.add(where + ": ruled Type 1 — no guard — but the corpus now GATES it. Either"
                        + " the gate is wrong and deletes true findings, or the verdict changed and"
                        + " nobody said so. The argument on file is: " + c[7]);
            }
            else if ("1".equals(c[3]) && datasetGated.contains(c[0])
                    && !argumentNamesThePartialGate(c[7]))
            {
                // R-4.11b (c), 2026-10-07: a supplemental dataset in Requirements.Datasets is a
                // PARTIAL gate for a column it delivers — it skips the study without the dataset,
                // not the record without the qualifier — so a Type 1 can stand beside it, but its
                // argument must say how (the CDISC-SEND-0330 row said "no SUPPPC at all fires"
                // for a year after the gate made that false: gap C7).
                drift.add(where + ": ruled Type 1, and the rule declares a supplemental dataset in"
                        + " Requirements.Datasets (a partial gate, R-4.11b (c)) — but the argument"
                        + " never mentions Requirements.Datasets, so it cannot be describing the"
                        + " shipped rule. The argument on file is: " + c[7]);
            }
            else if ("2-1".equals(c[3]) && c[6].contains("Message_Folded"))
            {
                // P7: the absence is discharged by the parent's own Message_Folded — the gate on
                // X is GONE by design and the rule declares the key (reports the absence itself).
                if (gated)
                {
                    drift.add(where + ": discharged by Message_Folded, but the corpus still GATES"
                            + " the column — the parent must read it ungated to report its absence");
                }
                JsonNode r = shipped.get(c[0]);
                if (r == null || !r.path("Outcome").path("Message_Folded").isTextual())
                {
                    drift.add(where + ": discharged by Message_Folded, but the shipped rule"
                            + " declares no Outcome.Message_Folded");
                }
            }
            else if (!"1".equals(c[3]) && "shipped".equals(c[4]) && !gated)
            {
                drift.add(where + ": recorded as shipped, but the gate is GONE from the corpus");
            }
            else if (!"1".equals(c[3]) && "ruled".equals(c[4]) && gated)
            {
                drift.add(where + ": recorded as not yet executed, but the corpus already carries"
                        + " the gate — move the row to status 'shipped'");
            }
        }
        // ⛔ The package condition (guidelines §4.4, owner 2026-09-11). A 2-1' discharge says "gate
        // it, something else already reports this absence" — and a rule ships into MANY packages,
        // ten in FDA-SD0029's case. A reporter present in only some of them leaves the rest gated
        // with NOTHING reporting, which is strictly worse than the flood it replaced: silent
        // instead of noisy. "Same family" is not a proxy for this; the package set is.
        for (String[] c : rows(VERDICTS))
        {
            if (c.length != COLUMNS || !"2-1'".equals(c[3]) || !packages.containsKey(c[0]))
            {
                continue;
            }
            Set<String> hole = reporterHole(packages.get(c[0]), c[6], packages);
            if (!hole.isEmpty())
            {
                drift.add(c[0] + " / " + c[1] + ": discharged onto " + c[6]
                        + ", which is NOT released into " + hole
                        + " — the gate lands there with nothing reporting the absence");
            }
        }
        assertEquals(List.of(), unjoinable,
                "a verdict row cannot be joined to the shipped corpus, so nothing in it is"
                        + " checked:\n" + String.join("\n", unjoinable));

        // ⛔⛔ ORDER, CORRECTED 2026-09-18 (review round 2, F8): `drift` is asserted BEFORE the
        // three non-vacuity floors, and F3's fix is what made that necessary. Scenario: R-5.26
        // un-parks CDISC-CG0328 and it re-enters the shipped corpus. The loop then takes the
        // `drift` branch for its two rows, `checked` becomes 178 and `parkedChecked` 0 — so with
        // the floors first the only red was "only 0 'parked' row(s) had their parking VERIFIED …
        // Fix the check, never the floor", pointing the reader at the check while drift's accurate
        // diagnosis ("the rule is BACK in the shipped corpus") sat unreachable behind it. That is
        // F2's own lesson — a test whose failure message points at the wrong repair is worse than
        // no test — re-introduced by F3 inside one review cycle, and the same ordering defect
        // F5/F7 fixed in the sibling lint and one file over.
        // ⚑ REACHABILITY, checked rather than assumed (F7's question): the floors behind `drift`
        // still fire for the vacuity cases they were written for. An empty register, a moved or
        // truncated file and a register whose rows all fail the length check produce NO drift
        // entries at all — nothing is compared, so nothing can disagree — and a broken join is
        // named by `unjoinable` above, which is asserted first. Proven on this tree by raising
        // each floor above its live value in turn and watching it red with drift empty.
        assertEquals(List.of(), drift, "the verdict register no longer describes the corpus:\n"
                + String.join("\n", drift));

        // ⚑ ORDER: the named-row list above comes BEFORE these floors, and the floors behind it
        // are not redundant. `unjoinable` IS the sharp diagnosis for a broken join — it names the
        // rows rather than a number — but it is empty when nothing was read at all (an empty
        // register, a moved file), and that is what the floors catch.
        // ⛔⛔ 40 -> 176 on 2026-09-18 (review round 1, F3). The floor was set at 46 on
        // 2026-09-11 and never raised while the register grew to 178 rows, so a join regression
        // that stopped matching 130 rows passed — and it already had an occupant: the two
        // CDISC-CG0328 rows were being skipped in silence. 176 is the exact count today (178 rows
        // minus the two `parked` ones, which are counted separately below), and it is exact rather
        // than slack because the `unjoinable` assertion above now guarantees the two numbers move
        // together: no row can leave this count without being named. A legitimate retirement
        // therefore moves the register, this floor and the parked list in one visible commit.
        // 176 -> 172 on 2026-09-18 (PLAN-unplanned-visit-cascade): four rows retired to a comment
        // block with their mechanism, see the register.
        // 172 -> 153 on 2026-09-19 (PLAN-retire-core-family phase 6): the register lost its 19
        // CORE-family rows, 174 data rows -> 155.
        // ⛔ CORRECTED 2026-09-19 (review round 1): landed as 150 over row arithmetic of
        // "173 -> 154", which is off by one at BOTH ends. Measured: the register held 174 data
        // rows before phase 6 (174 - 2 parked = the 172 above) and holds 155 after, so the exact
        // count is 155 - 2 = 153. Three rows of slack is not "exact rather than slack", and the
        // paragraph above is explicit that exactness is what makes the unjoinable assertion and
        // this floor move together — at 150 a row could leave without being named after all.
        // 153 -> 173 on 2026-09-22 (PLAN-join-shadowed-comparison-rules phase 4): the register
        // gained 20 rows, 155 data rows -> 175, and none of the 20 is `parked`, so the exact count
        // is 175 - 2 = 173. ⚑ Raised deliberately and in the same commit as the rows, because the
        // paragraph above is explicit that exactness is what makes `unjoinable` and this floor move
        // together — leaving it at 153 would buy 20 rows of free silent loss.
        // ⭐ These are the register's FIRST ADaM rows: it held 155 and `grep -c '^CDISC-AD'`
        // returned 0, so its shape, vocabulary and census were entirely SDTM until now.
        // 173 -> 168 on 2026-10-07 (PLAN-message-folded-corpus-alignment phase 2): the 42
        // R-4.11c sisters' rows left with the sisters (their claim is the parent's
        // Outcome.Message_Folded now), the SEND-9438 row stays, FDA/PMDA-SD0026 / --ORRESU joined
        // (the hoisted gate of a sister parent): 175 data rows -> 170, none parked, so the exact
        // count is 170 - 2 = 168 — exact, for the reason the paragraph above gives.
        assertTrue(checked >= 168, "only " + checked + " register row(s) could be matched against"
                + " a shipped rule; 168 of the 170 rows do today (the other two are" + " status '"
                + PARKED + "'). The join has stopped working — a vacuous pass here"
                + " is exactly what this assertion is for.");
        // Non-vacuity floor for the parked branch: 2 rows carried it on 2026-09-18 (CDISC-CG0328
        // / TEENRL and / TEDUR). A drop means the status stopped being recognised and those rows
        // went back to being skipped — which is the defect F3 found, returning by the back door.
        assertTrue(parkedChecked >= 2, "only " + parkedChecked + " '" + PARKED + "' row(s) had"
                + " their parking VERIFIED against the authored yaml; 2 did 2026-09-18. ⚠ If a"
                + " parked rule has RETURNED to the shipped corpus this is not the red to read —"
                + " the `drift` assertion above names it and says so; this floor means the parked"
                + " branch itself stopped running. Fix the check, never the floor.");
        // ⚑ The verdict-0 branch's floor (11 -> 0 on 2026-10-07) is retired with the branch
        // (PR11): it pinned a population that no longer exists.
    }


    /**
     * @param aLeafPattern
     *            {@link #EMPTY} or {@link #NEQ_LITERAL}; group 1 is the column
     * @param aNegativeLeaf
     *            {@code true} for {@link #NEQ_LITERAL}, whose R-5.23 opt-out differs
     * @return {@code <ruleId>\t<column>} for every unguarded absent-true leaf in a compound Check
     * @throws IOException
     *             when the shipped corpus cannot be read
     */
    private static Map<String, String> retiredRegexPairs(Pattern aLeafPattern,
            boolean aNegativeLeaf)
        throws IOException
    {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> e : shippedRules().entrySet())
        {
            // ⛔⛔ THE POPULATION EXCLUSION (owner ruling 2026-09-18) — see the class javadoc.
            // A Sensitivity: "Dataset" rule has no row locations, so R-4.11b's question does not
            // arise for any leaf inside it. It is excluded from the POPULATION, deliberately and
            // visibly here, rather than being filtered out further down inside a predicate where
            // the next reader would have to reconstruct why.
            if (isDatasetSensitivity(e.getValue()))
            {
                continue;
            }
            JsonNode check = e.getValue().get("Check");
            if (check == null || !check.isObject())
            {
                continue;
            }
            // ⚠⚠ A Check has TWO shapes and reading only the first is a silent blind spot. A plain
            // Check maps "expression" to a string; a LEVEL-KEYED one (ERROR:/INFO:, the
            // partial-date-precision family — 10 rules today) maps each severity to an OBJECT
            // carrying its own "expression". A textual-values-only read appends nothing for the
            // second shape, so every leaf inside a level map would be invisible here. Measured
            // 2026-09-11: 0 pairs are missed today, because no level-mapped rule currently has an
            // unguarded empty() leaf — which is luck, not safety, and exactly the kind of
            // not-yet-live hole that becomes live the first time someone adds a level to a rule
            // that has one.
            StringBuilder sb = new StringBuilder();
            check.forEach(v ->
            {
                if (v.isTextual())
                {
                    sb.append(v.asText()).append(" ; ");
                }
                else if (v.isObject() && v.path("expression").isTextual())
                {
                    sb.append(v.path("expression").asText()).append(" ; ");
                }
            });
            String expr = sb.toString();
            // A BARE absent-true leaf keeps its broadcast verdict and already reports once per
            // dataset. It is a SIBLING LEAF that folds the verdict into the row path — that fold
            // is the flood, and the leaf alone is not.
            //
            // ⚠⚠ THE COMBINATOR IS IRRELEVANT, and this test used to key on " and " alone
            // (widened 2026-09-13, finding G6). The mechanism is BroadcastFold, which decides the
            // WHOLE expression, not one leaf: a Check that is nothing but an absent-true leaf
            // folds to a decided dataset verdict on an absent column and emits ONE finding, while
            // any sibling leaf the fold cannot decide leaves the expression UNKNOWN, drops it to
            // row dispatch, and the absent-true leaf then paints every row. A disjunction does
            // that exactly as a conjunction does.
            //
            // Worked case, and the reason this is not theoretical: FDA-SE2281 shipped as
            // "empty(PCNOMDY) or empty(PCELTM) or empty(PCTPTREF)" —
            // ungated, with no " and " anywhere — so it could flood on an absent PCELTM while
            // being structurally INVISIBLE here. It was gated by the top-level-or board's wave 2
            // (bb60dc85) as a side effect of splitting it, not because this lint ever saw it;
            // FDA-SE2307 is the same story. A rule could flood today through a shape neither this
            // lint nor the census could see.
            //
            // ⭐ Measured 2026-09-13 over the shipped corpus: widening " and " to "compound"
            // adds ZERO pairs — the population is 435 either way — because the or-shaped carriers
            // were all split and gated first. So this is armour, not a population change, and the
            // floor below is deliberately unmoved. Same disposition as the level-keyed-Check note
            // above: nothing is missed today, and that is luck rather than safety.
            if (!expr.contains(" and ") && !expr.contains(" or "))
            {
                continue;
            }
            Set<String> gate = gatesOf(e.getValue());
            Matcher m = aLeafPattern.matcher(expr);
            while (m.find())
            {
                String v = m.group(1);
                // The polarity exclusion, once per shape. `not empty(X)` is FALSE on an absent
                // column (R-5.22), so it suppresses rather than floods. The mirror for the
                // negative shape is `not (X != "lit")` ≡ X == "lit", which is FALSE on a missing
                // value (the literal is non-empty), so it suppresses too — excluded deliberately.
                // Both spellings are checked because the negated leaf needs its parenthesis
                // (`not X != "lit"` does not parse as a leaf negation); measured 2026-09-12,
                // `not (` occurs before neither shape in the shipped corpus, so this is armour,
                // not a live population change.
                if ((m.start() >= 4 && expr.startsWith("not ", m.start() - 4))
                        || (m.start() >= 5 && expr.startsWith("not (", m.start() - 5)))
                {
                    continue;
                }
                if (gate.contains(v) || expr.contains("var_exists(\"" + v + "\")")
                        || expr.contains("var_exists(" + v + ")"))
                {
                    continue;
                }
                // R-5.23's opt-out, for the negative shape only: a `not empty(X)` conjunct makes
                // the WHOLE conjunction false on a missing X, so `not empty(X) and X != "lit"`
                // cannot flood and authoring exactly that is the rule book's prescribed way to
                // say "skip blank cells". empty(X) needs no analogue — conjoining it with
                // not empty(X) would be a contradiction, not a guard. Measured 2026-09-12: every
                // such pair in the shipped corpus is ALSO gated or var_exists-guarded, so this
                // skip changes nothing today; it exists so tomorrow's honestly-guarded rule is
                // not parked as a false positive.
                if (aNegativeLeaf && expr.contains("not empty(" + v + ")"))
                {
                    continue;
                }
                out.put(e.getKey() + "\t" + v, expr);
            }
        }
        return out;
    }


    /**
     * The reporter ids of a 2-1' column 7 ({@code PLAN-absent-column-referential-targets} AC-P6):
     * one id, or a {@code " / "}-separated list where the rule ships into packages no single
     * reporter covers (an FDA rule released into SDTMIG and SENDIG packages:
     * {@code FDA-SD0056 / FDA-SE0056}).
     */
    static List<String> reporters(String cell)
    {
        return java.util.Arrays.stream(cell.split(" / ")).map(String::trim)
                .filter(t -> !t.isEmpty()).toList();
    }


    /**
     * The package condition of a 2-1' discharge (guidelines §4.4, owner 2026-09-11; AC-P6): the
     * packages of the rule that NO named reporter is released into. With a reporter list the
     * reporters' packages are taken TOGETHER — each package of the rule must be covered by one of
     * them — and an id that is released nowhere (unresolved, retired) covers nothing.
     */
    static Set<String> reporterHole(Set<String> rulePackages, String cell,
            Map<String, Set<String>> packages)
    {
        Set<String> hole = new LinkedHashSet<>(rulePackages);
        for (String id : reporters(cell))
        {
            hole.removeAll(packages.getOrDefault(id, Set.of()));
        }
        return hole;
    }


    /**
     * The planted controls of the reporter-list package condition (AC-P6, table-2 row I9): a list
     * whose union misses one of the rule's packages reds, an id in the list released nowhere covers
     * nothing, a single id keeps today's check, and the real {@code FDA-SD0064} (shipped into the
     * FDA SDTMIG and SENDIG packages) is covered by {@code FDA-SD0056 / FDA-SE0056} together while
     * neither id alone covers it. Red before the widening, which looked the whole cell up as one
     * id.
     *
     * @throws IOException
     *             when the shipped corpus cannot be read
     */
    @Test
    void aReporterListCoversThePackagesTogether() throws IOException
    {
        Map<String, Set<String>> planted = Map.of("R", Set.of("p1", "p2", "p3"), "A",
                Set.of("p1", "p2"), "B", Set.of("p3"), "C", Set.of("p2"));
        assertEquals(Set.of(), reporterHole(planted.get("R"), "A / B", planted));
        assertEquals(Set.of("p3"), reporterHole(planted.get("R"), "A / C", planted),
                "the union misses p3");
        assertEquals(Set.of("p3"), reporterHole(planted.get("R"), "A / GONE", planted),
                "an id released nowhere covers nothing");
        assertEquals(Set.of("p3"), reporterHole(planted.get("R"), "A", planted), "a single id");
        assertEquals(List.of("FDA-SD0056", "FDA-SE0056"), reporters("FDA-SD0056 / FDA-SE0056"));
        // round review B-L2: a separator alone or an empty cell names no reporter, whatever the
        // packages (everyVerdictRowIsWellFormedAndResolves reds on an empty list)
        assertEquals(List.of(), reporters(" / "));
        assertEquals(List.of(), reporters(""));
        Map<String, Set<String>> packages = packagesByRule();
        Set<String> sd0064 = packages.get("FDA-SD0064");
        assertTrue(
                sd0064 != null && sd0064.stream().anyMatch(p -> p.contains("sendig"))
                        && sd0064.stream().anyMatch(p -> p.contains("sdtmig")),
                "FDA-SD0064 " + sd0064);
        assertEquals(Set.of(), reporterHole(sd0064, "FDA-SD0056 / FDA-SE0056", packages));
        assertTrue(
                !reporterHole(sd0064, "FDA-SD0056", packages).isEmpty()
                        && !reporterHole(sd0064, "FDA-SE0056", packages).isEmpty(),
                "neither reporter alone covers FDA-SD0064");
    }


    /** @return rule id → the set of shipped package files it appears in. */
    private static Map<String, Set<String>> packagesByRule() throws IOException
    {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        ObjectMapper mapper = new ObjectMapper();
        try (Stream<Path> s = Files.list(CorpusPaths.rules()))
        {
            for (Path p : s.filter(p -> p.getFileName().toString().endsWith(".json")).sorted()
                    .toList())
            {
                String name = p.getFileName().toString();
                if (name.equals("packages.json"))
                {
                    continue;
                }
                Map<String, JsonNode> here = new LinkedHashMap<>();
                collect(mapper.readTree(p.toFile()), here);
                for (String id : here.keySet())
                {
                    out.computeIfAbsent(id, _ -> new LinkedHashSet<>()).add(name);
                }
            }
        }
        return out;
    }

    /**
     * The {@code Sensitivity} value that takes a rule out of R-4.11b's population (owner ruling
     * 2026-09-18, class javadoc).
     */
    private static final String DATASET_SENSITIVITY = "Dataset";

    /**
     * The declared {@code Sensitivity} values {@link #onlyDatasetSensitivityIsDeclared()} accepts
     * without a new ruling: {@code "Dataset"}, which the 2026-09-18 ruling excludes from the
     * population, and {@code "Record"}, which IS the population. {@code Group} collapses like
     * {@code Dataset} under {@code RuleRunner}'s {@code rowBased} and nobody has ruled on it — see
     * that test's javadoc.
     *
     * <p>
     * ⭐ {@code "Study"} admitted 2026-10-17 (owner 2026-10-16, rule round 2026-10-15-b batch 2,
     * {@code R-SEND-L1-0009}: <i>"admit Study"</i>): {@code CDISC-SEND-9450} reports one fact per
     * study (no Define-XML supplied, {@code not define_available()}); its Check reads no column, so
     * corpus generation cannot derive the field and it must be authored. A study-sensitivity rule
     * collapses to one finding like {@code Dataset}, so R-4.11b's per-record question does not
     * arise for it either; with no column operand it has no absent-true leaf to place in or out of
     * the flood population, which is why {@link #isDatasetSensitivity} was left matching
     * {@code "Dataset"} alone.
     * </p>
     */
    private static final Set<String> HARMLESS_SENSITIVITIES = Set.of(DATASET_SENSITIVITY, "Record",
            "Study");

    /**
     * @param aRule
     *            a shipped rule body
     * @return whether the rule DECLARES {@code Sensitivity: "Dataset"}. Declared, not derived — see
     *         the class javadoc for why the derived value is deliberately not consulted here.
     */
    private static boolean isDatasetSensitivity(JsonNode aRule)
    {
        return DATASET_SENSITIVITY.equals(aRule.path("Sensitivity").asText(""));
    }


    /**
     * @param aYaml
     *            an authored rule file under {@code rules-src/checks}
     * @return its top-level {@code Executability} value, or {@code ""} when the field is absent. ⛔
     *         Parsed, not grepped — see {@link #PARKED_EXECUTABILITY}.
     * @throws IOException
     *             when the authored rule cannot be read or is not YAML
     */
    private static String executabilityOf(Path aYaml) throws IOException
    {
        return YAML.readTree(aYaml.toFile()).path("Executability").asText("");
    }


    private static Map<String, Set<String>> gatesByRule() throws IOException
    {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> e : shippedRules().entrySet())
        {
            out.put(e.getKey(), gatesOf(e.getValue()));
        }
        return out;
    }


    /**
     * The planted control of the G-25 suffix (catalog Q174, BOOKKEEPING B-1b): a typed gate entry
     * ({@code "X:N"}, R-4.31) gates its column, in {@code All} and inside a nested {@code Any}
     * group, so an {@code empty(X)} leaf behind it counts as gated; {@code All_Or_None} stays no
     * gate.
     *
     * @throws IOException
     *             never: the rule is a literal
     */
    @Test
    void aTypeTaggedGateEntryGatesItsColumn() throws IOException
    {
        JsonNode rule = new ObjectMapper().readTree("{\"Requirements\":{\"Variables\":{"
                + "\"All\":[\"X:N\",\"W\"],\"Any\":[[\"Y:C\",\"Z\"]],"
                + "\"All_Or_None\":[\"V:N\"]}}}");
        assertEquals(Set.of("X", "W", "Y", "Z"), gatesOf(rule));
    }


    /**
     * The (rule, column) pairs of the {@code over-ride} exception rows marked {@code D1-override}.
     */
    private static Set<String> d1Overrides(List<String[]> exceptions)
    {
        Set<String> overridden = new LinkedHashSet<>();
        for (String[] c : exceptions)
        {
            if (c.length >= 7 && "over-ride".equals(c[4]) && c[6].contains(D1_OVERRIDE))
            {
                overridden.add(c[0] + "\t" + c[1]);
            }
        }
        return overridden;
    }


    /**
     * The gate columns of a rule, {@code Requirements.Variables.All} / {@code Any}, each entry
     * without its R-4.31 type tag ({@code "X:N"} gates {@code X}; catalog G-25 / Q174).
     */
    static Set<String> gatesOf(JsonNode rule)
    {
        Set<String> gate = new LinkedHashSet<>();
        JsonNode req = rule.path("Requirements").path("Variables");
        // ⛔ `All_Or_None` (PLAN-join-key-pairing, 2026-09-25) is deliberately NOT a gate here: a
        // group is satisfied — the rule RUNS — when every member is absent, so a member read by a
        // positive `empty(X)` leaf floods on exactly that study. Only `All`/`Any` keep the leaf
        // from seeing absence. A future carrier read that way needs its own verdict, not a gate.
        for (String key : List.of("All", "Any"))
        {
            for (JsonNode n : req.path(key))
            {
                if (n.isArray())
                {
                    // A nested `Any` group (the facet is an AND of ORs since
                    // PLAN-any-variable-sets): every entry of every group is a gate column.
                    // ⚠ `asText()` on an ArrayNode returns "", which would silently drop
                    // the whole group and mis-diagnose the register as drifted.
                    for (JsonNode member : n)
                    {
                        gate.add(gateColumn(member.asText()));
                    }
                }
                else
                {
                    gate.add(gateColumn(n.asText()));
                }
            }
        }
        return gate;
    }


    /**
     * A gate entry's column: {@code AVAL:N} gates {@code AVAL}
     * ({@code PLAN-bugfix-engine-leftovers} EB3 — the tag is stripped by the gate's own parser, as
     * {@code FoldCapability} strips it).
     */
    private static String gateColumn(String entry)
    {
        return net.cumba.corej.core.exec.ScopeVariableEntry.withoutTypeTag(entry.trim());
    }

    // ---- PLAN-present-empty-column-fold row 35: the Type 1 lint (D9) ---------------------------


    /**
     * {@code PLAN-present-empty-column-fold} row 35 (owner D9): a shipped rule that declares
     * {@code Outcome.Message_Folded} — the opt-in for the present-but-empty collapse — must carry
     * {@code Outcome.Keep_Row_Findings} on every column this register gives verdict {@code 1} (Type
     * 1: the rule WANTS one finding per record on that column), or the collapse would fold away the
     * per-row findings the verdict argued for. ⚠ Vacuous at birth — no shipped rule opts in;
     * {@code PLAN-message-folded-corpus-alignment} writes the key — so
     * {@link #thePlantedControlRedsTheType1Lint} is the lint's proof, not this green.
     *
     * @throws IOException
     *             when the register or the shipped corpus cannot be read
     */
    @Test
    void anOptedInRuleKeepsRowFindingsOnEveryType1Column() throws IOException
    {
        List<String[]> rows = rows(VERDICTS);
        assertTrue(rows.stream().anyMatch(r -> "1".equals(r[3])), "no Type 1 row: nothing to lint");
        assertEquals(List.of(), type1Offenders(shippedRules(), rows));
    }


    /**
     * The planted control: a rule declaring {@code Message_Folded} without
     * {@code Keep_Row_Findings} on a Type 1 column must red the lint; the same rule with the entry
     * (case-insensitively, as written) must not.
     *
     * @throws IOException
     *             when the register cannot be read
     */
    @Test
    void thePlantedControlRedsTheType1Lint() throws IOException
    {
        List<String[]> rows = rows(VERDICTS);
        String[] type1 = rows.stream().filter(r -> "1".equals(r[3])).findFirst().orElseThrow();
        ObjectMapper mapper = new ObjectMapper();
        com.fasterxml.jackson.databind.node.ObjectNode rule = mapper.createObjectNode();
        rule.putObject("Core").put("Id", type1[0]);
        rule.putObject("Check").put("expression", "empty(" + type1[1] + ")");
        com.fasterxml.jackson.databind.node.ObjectNode outcome = rule.putObject("Outcome");
        outcome.put("Message", "m").put("Message_Folded", "folded");
        List<String> offenders = type1Offenders(Map.of(type1[0], rule), rows);
        assertEquals(1, offenders.size(), "the control must red: " + offenders);
        assertTrue(
                offenders.getFirst().contains(type1[0]) && offenders.getFirst().contains(type1[1]),
                offenders.getFirst());
        outcome.putArray("Keep_Row_Findings").add(type1[1].toLowerCase(java.util.Locale.ROOT));
        assertEquals(List.of(), type1Offenders(Map.of(type1[0], rule), rows),
                "with the entry (compared case-insensitively) the lint is satisfied");
        outcome.remove("Message_Folded");
        outcome.remove("Keep_Row_Findings");
        assertEquals(List.of(), type1Offenders(Map.of(type1[0], rule), rows),
                "a rule that does not opt in owes nothing");
    }


    /**
     * The Type 1 lint: for every verdict-1 row whose rule declares {@code Message_Folded}, the
     * row's column must be in the rule's {@code Keep_Row_Findings} (compared as written,
     * case-insensitive).
     */
    static List<String> type1Offenders(Map<String, JsonNode> rules, List<String[]> rows)
    {
        List<String> out = new ArrayList<>();
        for (String[] row : rows)
        {
            if (!"1".equals(row[3]))
            {
                continue;
            }
            JsonNode rule = rules.get(row[0]);
            if (rule == null)
            {
                continue;
            }
            JsonNode outcome = rule.path("Outcome");
            if (!outcome.path("Message_Folded").isTextual())
            {
                continue;
            }
            boolean kept = false;
            for (JsonNode entry : outcome.path("Keep_Row_Findings"))
            {
                if (entry.isTextual() && entry.asText().trim().equalsIgnoreCase(row[1]))
                {
                    kept = true;
                }
            }
            if (!kept)
            {
                out.add(row[0] + ": declares Message_Folded but " + row[1]
                        + " is a Type 1 column (verdict 1: one finding per record) — add it to"
                        + " Outcome.Keep_Row_Findings, or re-derive the verdict");
            }
        }
        return out;
    }

    /** The census, computed once per test class (it loads every shipped package). */
    private static AbsentTrueLeafDetector.@Nullable Census cachedCensus;

    private static synchronized AbsentTrueLeafDetector.Census census() throws IOException
    {
        if (cachedCensus == null)
        {
            cachedCensus = AbsentTrueLeafDetector.census();
        }
        return cachedCensus;
    }


    /** The open pairs — ungated, unguarded — of every rule that is not dataset-sensitivity. */
    private static List<AbsentTrueLeafDetector.Pair> openPairs() throws IOException
    {
        AbsentTrueLeafDetector.Census census = census();
        return census.pairs().stream().filter(AbsentTrueLeafDetector.Pair::open)
                .filter(p -> !census.datasetSensitivityRules().contains(p.rule())).toList();
    }


    /** {@code <rule>\t<column>} of every live exception row. */
    private static Set<String> exceptionPairs() throws IOException
    {
        Set<String> out = new LinkedHashSet<>();
        for (String[] c : rows(EXCEPTIONS))
        {
            if (c.length >= 2)
            {
                out.add(c[0] + "\t" + c[1]);
            }
        }
        return out;
    }


    /** The parents of the absent-column sisters on file (R-4.11b (e)). */
    private static Set<String> sisterParents() throws IOException
    {
        Set<String> out = new LinkedHashSet<>();
        for (String[] c : rows(PARENTAGE))
        {
            if (c.length > 2 && "absent-column-sister".equals(c[2]))
            {
                out.add(c[1]);
            }
        }
        return out;
    }


    /** The shipped rules declaring a supplemental dataset in {@code Requirements.Datasets}. */
    private static Set<String> supplementalDatasetRules(Map<String, JsonNode> shipped)
    {
        Set<String> out = new LinkedHashSet<>();
        shipped.forEach((id, rule) ->
        {
            if (AbsentTrueLeafDetector.declaresSupplementalDataset(rule))
            {
                out.add(id);
            }
        });
        return out;
    }


    private static Map<String, JsonNode> shippedRules() throws IOException
    {
        Map<String, JsonNode> rules = new LinkedHashMap<>();
        ObjectMapper mapper = new ObjectMapper();
        try (Stream<Path> s = Files.list(CorpusPaths.rules()))
        {
            for (Path p : s.filter(p -> p.getFileName().toString().endsWith(".json")).sorted()
                    .toList())
            {
                if (p.getFileName().toString().equals("packages.json"))
                {
                    continue;
                }
                collect(mapper.readTree(p.toFile()), rules);
            }
        }
        return rules;
    }


    private static void collect(JsonNode node, Map<String, JsonNode> out)
    {
        if (node.isObject())
        {
            JsonNode id = node.path("Core").path("Id");
            if (id.isTextual())
            {
                out.putIfAbsent(id.asText(), node);
            }
            node.forEach(child -> collect(child, out));
        }
        else if (node.isArray())
        {
            node.forEach(child -> collect(child, out));
        }
    }


    private static Map<String, String[]> registerByPair() throws IOException
    {
        Map<String, String[]> out = new LinkedHashMap<>();
        for (String[] c : rows(VERDICTS))
        {
            if (c.length >= 2)
            {
                out.put(c[0] + "\t" + c[1], c);
            }
        }
        return out;
    }


    private static Set<String> baseline(Path file) throws IOException
    {
        Set<String> out = new LinkedHashSet<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8))
        {
            if (!line.isBlank() && !line.startsWith("#"))
            {
                out.add(line.trim());
            }
        }
        return out;
    }


    private static List<String[]> rows(Path tsv) throws IOException
    {
        List<String[]> out = new ArrayList<>();
        for (String line : Files.readAllLines(tsv, StandardCharsets.UTF_8))
        {
            if (!line.isBlank() && !line.startsWith("#"))
            {
                out.add(line.split("\t", -1));
            }
        }
        return out;
    }


    private static Set<String> authoredRuleIds() throws IOException
    {
        return authoredRuleFiles().keySet();
    }


    /** @return rule id → its authored yaml, for every rule under {@code rules-src/checks}. */
    private static Map<String, Path> authoredRuleFiles() throws IOException
    {
        Map<String, Path> files = new LinkedHashMap<>();
        try (Stream<Path> s = Files.walk(Path.of("rules-src", "checks")))
        {
            s.filter(p -> p.toString().endsWith(".yaml"))
                    .forEach(p -> files.put(p.getFileName().toString().replace(".yaml", ""), p));
        }
        return files;
    }

}
