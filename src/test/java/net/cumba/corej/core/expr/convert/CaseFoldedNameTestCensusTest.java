package net.cumba.corej.core.expr.convert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.cumba.corej.core.expr.CheckExpressionParser;
import net.cumba.corej.core.expr.ast.Expr;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * CIT &#167;3, phase 3c of {@code PLAN-case-insensitive-templates} (2026-09-28): a rule tests a
 * column NAME as a string with the dataset side folded ({@code ends_with(upper(varname()), "FL")},
 * {@code upper(varname()) =~ /^ANL/}, {@code prefix(upper(varname()), 2) not in $x}). This census
 * walks every authored Check's AST and pins the folded name tests, the folded name memberships, the
 * deliberately unfolded rosters and the two-sidedness of exact-cell probes.
 *
 * <p>
 * ⚑ Until {@code PLAN-retire-check-lowering} (2026-10) this class was
 * {@code CaseFoldedNameTestLoweringTest} and also proved that the operator-leaf lowering
 * ({@code DualFormCheckNode}, the Java mirror of the Python {@code check_expr.py}) mapped a folded
 * subject to the same leaf as the unwrapped form; the lowering and its Python mirror (whose own
 * suite was {@code test_case_folded_name_tests.py}) were deleted with that plan, and the three
 * lowering cases went with them. The AST census — the live half — is unchanged.
 * </p>
 *
 * <p>
 * Review round 3 (2026-09-28) made the corpus census an AST walk with EXACT pins, as in the then
 * Python suite, and added the name MEMBERSHIP arm: a line-wrapped {@code varname() not in
 * $library_variables} in {@code CDISC-AD0509} / {@code AD0510} survived 3b and 3c beside a folded
 * {@code ends_with(upper(varname()), "SDT")} and fired on a conformant lowercase ADSL. Every name
 * test and every name membership / equality probe is folded bar exact rosters; a folded subject
 * meets literals in its own case; and an exact cell compared with a folded name list (or a folded
 * name compared with an exact cell list) is two-sided, so an all-lowercase study whose cell names a
 * column in the column's own spelling stays silent.
 * </p>
 */
class CaseFoldedNameTestCensusTest
{

    /** Name tests deliberately NOT folded, each for a reason its authority gives. */
    private static final Set<String> UNFOLDED = Set.of(
            // naming rules: the subject IS the letter case / characters of the name
            "CDISC-AD0014", "CDISC-AD0015", "CDISC-SEND-0030", "PMDA-AD0013",
            // SEND COREJ unit 2026-10-26: the COREJ twin of CDISC-SEND-0030 (SENDIG 4.2.1, variable
            // names in upper case: varname() =~ /.*[a-z]/)
            "COREJ-SEND-3310",
            // CDASHIG scenarios landing (meta PLAN-corej-engine-cdash-scenarios P5, 2026-11-05):
            // COREJ-CDASH-5949 folds its name test (upper(varname()) =~ /…_DASCAT$/); its unfolded
            // prefix(varname(), …) BUILDS the partner [DATESTCD]_DACAT name in the dataset's own
            // spelling for colref(...), a name construction, not a comparison
            "COREJ-CDASH-5949",
            // (CDISC-AD0018 / CDISC-AD0709 / PMDA-AD0018 left 2026-09-28: their carve-out tests
            // the LIBRARY name, var_name("LIBRARY") !~ /[a-z]/, which isName does not count)
            // no letter in the pattern: varname() !~ /[0-9]/
            "CDISC-AD0708");

    /** Unfolded name tests paired with their folded twin against the same exact cell list. */
    // + COREJ-SDTM-2183 (COREJ increment unit, 2026-10-26): the custom-domain prefix test written
    // as CDISC-CG0349 writes it - prefix(varname(), 2) and prefix(upper(varname()), 2), both not
    // in $domain_list (catalog sdtm/_GENERAL.md: "A name is compared as written and in upper
    // case").
    // + COREJ-SDTM-7229 / 7233 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R12,
    // landing lane LND-B23f, 2026-11-23): the SDTMIG 3.1.3 / 3.1.2 legs of 2183 carry its
    // two-sided prefix test.
    private static final Set<String> TWO_SIDED_NAME_TESTS = Set.of("CDISC-CG0349",
            "COREJ-SDTM-2183", "COREJ-SDTM-7229", "COREJ-SDTM-7233");

    /**
     * Name membership / equality probes deliberately NOT folded. Empty since 2026-09-28, when
     * PMDA-AD0018 compared {@code equalsIgnoreCase(varname(), var_name("LIBRARY"))}; since
     * {@code PLAN-library-template-label-resolution} that rule pairs the names through the library
     * resolution itself (a numbered column resolves to its template, {@code TRT01P} to
     * {@code TRTxxP}) and carries no name probe at all.
     */
    private static final Set<String> UNFOLDED_MEMBERSHIP = Set.of();

    /** Exact cells compared with a folded name-list binding and with its unfolded source. */
    private static final Set<String> TWO_SIDED_CELL_PROBES = Set.of("CDISC-CG0370", "FDA-SD0075",
            "PMDA-SD0075");

    /** Measured 2026-09-28 (both corpora identical); exact, like the Python suite's pins. */
    // 2026-10-02 (rule round 2026-10-02): 112 -> 115 rules / 191 -> 197 sites, and membership
    // 48 -> 61 rules / 68 -> 114 sites - the round added upper() folds (CG0332/CG0333 prefix and
    // suffix, CG0425/CG9672/SD0029/SD9715 none, AD0746 upper(SRCDOM), the CG0013/SD0058 siblings
    // upper(varname()) membership). Re-derived from a run, not nudged.
    // 2026-10-03 (rule round 2026-10-02 c): membership sites 114 -> 135, rules unchanged at 61.
    // The CG0013 family's allowed = model OR IG adds one upper(varname()) membership to each of
    // CG0013, -A..-D and CG0351 (+6), and the PMDA-SD0058 ladder adds three to each of SD0058,
    // -A..-D (+15). Re-derived per rule against 43233244^.
    // 2026-10-04 (PLAN-library-template-label-resolution): name-test sites 197 -> 192 and
    // membership 61 -> 50 rules / 135 -> 124 sites, rules unchanged at 115. The 18 stem rules
    // CDISC-AD0503-AD0520 select their stem by var_name("LIBRARY") == "*SDT" (a LIBRARY-name
    // test, which this census does not count), so the eleven `upper(varname()) not in
    // $library_variables` memberships (-11 rules / -11 sites), the four
    // `upper(varname()) !~ /^TR(T|0[1-9]|[1-9][0-9])SDTF$/` exclusions of AD0513/14/19/20 and
    // AD0504's `not ends_with(upper(varname()), "DTM")` (-5 sites) are retired as structural;
    // the rules' own ends_with gates stay counted. Re-derived from a run, not nudged.
    // 2026-10-04 (same plan, round-2 ruling R2-3): name-test sites 192 -> 193, rules unchanged.
    // Each stem rule now judges every name its suffix matches through label_template(…,
    // stem="*TM"), which a DTM name matches too, so AD0504's own pre-plan scope test
    // `not ends_with(upper(varname()), "DTM")` (+1 site) is back. Re-derived from a run.
    // 2026-10-17 (rule round 2026-10-15-b batch 5 #7): 115 -> 116 rules / 193 -> 194 sites -
    // CDISC-SEND-0281 reads the whole TSVAL series through `upper(varname()) =~ /^TSVAL[0-9]*$/`.
    // Identity checked: with the pre-round SEND-0281 back the census is 115 / 193 again.
    // 2026-10-17 (rule round 2026-10-15-b batch 2, lane mints-b): 115 -> 116 rules, 193 -> 194
    // sites - the minted CDISC-AD9712 selects its ANLzzFL by `upper(varname()) =~
    // /^ANL[0-9]{2}FL$/`. Re-derived from a run.
    // 2026-10-17 (rule round 2026-10-15-b, owner 2026-10-16 batch 2): 115 -> 117 rules / 193 -> 195
    // sites — the two minted section-length rules CDISC-CG9691 (TS) and CDISC-CG9692 (CO) each
    // select their column series by `upper(varname()) =~ /^TSVAL[0-9]*$/` / `/^COVAL[0-9]*$/`
    // (one name-test site each). Re-derived from a run, not nudged.
    // 2026-10-17 round merge (edits-send +1, mints-b +1, mints-a +2): 119 rules / 197 sites.
    // 2026-10-17 (rule round 2026-10-15-b batch 9, lane fix9): 119 rules / 204 sites -> 120 / 218 -
    // PMDA-AD0252-E (the ADaMIG 1.0 split of PMDA-AD0252-B) carries thirteen `upper(varname()) =~`
    // name tests (+1 rule, +13 sites), and the un-parked CDISC-AD0493 repeats its name test at
    // the INFO level (+1 site). Re-derived from a run.
    // 120 / 219 -> 121 / 221 on 2026-10-26 (owner ruling on PACK J review RB5 #1): the minted SEND
    // sibling FDA-SD1011-A carries SD1011's two upper(varname()) =~ gates.
    // 148 -> 158, SEND COREJ unit (PLAN-corej-send-family phase 1, 2026-10-26): +10 COREJ-SEND
    // rules, itemised by a print run (REVIEW-SEND L3): 0331, 0342, 0343, 3331, 3340, 3601, 3602,
    // 3605, 3606, 3919 (no non-COREJ input changed).
    // 158 -> 159, COREJ increment unit (PLAN-corej-coverage-increment phase 1, 2026-10-26):
    // COREJ-SDTM-2183's prefix(upper(varname()), 2) (one rule, one site).
    // 159 -> 160 (PACK K rule round 2026-11-01 G4.4): CDISC-CG0013 exempts TS's TSVAL1 ... TSVALn
    // by upper(varname()) =~ /^TSVAL[0-9]+$/ (one rule, one site).
    // 160 -> 161 (round 2026-11-01 G11.3): COREJ-ADAM-0068 tests upper(varname()) against the
    // store-generated SHAPE and FORM patterns (one rule, two sites).
    // 161 -> 167 (round 2026-11-01 G12): COREJ-SDTM-2266 (Findings flag dispatch), 2267 / 2268 /
    // 2269 (duration dispatch), 2270 (the --DTC suffix test) and COREJ-SEND-3938 (TSVAL series).
    // 167 -> 168 (round 2026-11-01 close fold, BACKLOG L1): COREJ-SDTM-2295 (the COVAL series,
    // one upper(varname()) =~ site).
    // 168 -> 171 (2026-11-02, R-5.25 scope splits): FDA-SD1021-A, PMDA-SD1021-A (the parents'
    // COVAL / TSVAL name test, one site each) and PMDA-AD0026-A (the population-flag name test).
    // 171 -> 169 (2026-11-03, PLAN-cdisc-family-sheet-only): CDISC-CG9691 / CG9692 left the corpus
    // with the other CDISC-CG9xxx mints. Re-derived from the gate run.
    // 169 -> 166 on 2026-11-03 (PLAN-family-sheet-only-cleanup U1 + U2): sites of removed mints;
    // re-derived from the run.
    // 166 -> 168 (COREJ SDTM thin-domain increment, PLAN-corej-sdtm-thin-domain-increment phase B,
    // 2026-11-04):
    // the upper(varname()) name tests of the unit's new rules; re-derived from the run.
    // 168 -> 173 (COREJ-CDASH unit, meta PLAN-corej-cdash-family phase B, 2026-11-04): the
    // upper(varname()) name tests of COREJ-CDASH-4040, 4044, 4218, 4222, 4232; re-derived from the
    // run.
    // 173 -> 175 (CDASH collected dates, meta PLAN-corej-engine-cdash-dates-scenarios P5,
    // 2026-11-05): the upper(varname()) !~ /DAT$/ name tests of COREJ-CDASH-4005 and 4043;
    // re-derived from the run.
    // 175 -> 176 (CDASHIG scenarios, meta PLAN-corej-engine-cdash-scenarios P5, 2026-11-05): the
    // upper(varname()) =~ /^[A-Z][A-Z0-9]{0,7}_DASCAT$/ name test of COREJ-CDASH-5949; re-derived
    // from the run.
    // 176 -> 180 (meta PLAN-family-sheet-coverage U1 + U2, 2026-11-06): the upper(varname())
    // =~ name tests of CDISC-CG0002 (--DUR), CDISC-CG0238 (--ORRES) and CDISC-SEND-0313 (COVALn),
    // and the ends_with(varname(), "DTC", case_sensitive=false) test of CDISC-SEND-0069;
    // re-derived from the run.
    // 180 -> 183 (meta PLAN-family-sheet-coverage U2c + U5a, FOLD2 2026-11-06): the
    // upper(varname())
    // name tests of CDISC-SEND-0304-A, COREJ-SDTM-6217 and COREJ-SDTM-6218; re-derived from the run
    // (a per-rule census of the FOLD1 and FOLD2 trees, diffed).
    // 183 -> 184 (meta PACK L last corpus lane, R2 LOW-2, 2026-11-07): COREJ-SDTM-0056's name list
    // becomes the upper(varname()) =~ domain-prefix pattern (+1 rule, a name test now); re-derived
    // from the run.
    // 184 -> 191 (meta PLAN-corej-engine-pack-l-gaps P1-P3 consumers, PACK M D1, 2026-11-07): the
    // name tests of COREJ-CDASH-1877, 2439, 6172, 6173 (upper(varname()) =~ <prefix>_xxORRES),
    // 2202, 4511 and 4027 (prefix(upper(varname()), 2)); re-derived from the run.
    // 191 -> 192 (meta PLAN-corej-engine-pack-l-gaps P10b, PACK M D1, 2026-11-08): the name test of
    // COREJ-CDASH-6175 (upper(varname()) =~ /DAT$/, as COREJ-CDASH-4218); re-derived from the run.
    // 192 -> 196 (meta PLAN-corej-coverage-four-families U8, unit SDTM, 2026-11-13): the name tests
    // of the unit's new and widened COREJ-SDTM rules, each folded; re-derived from the run.
    // 196 -> 198 (meta PLAN-corej-coverage-four-families U8, unit A2b, 2026-11-13): the folded name
    // tests of two of the unit's new rules; re-derived from the run.
    // 198 -> 199 (meta PLAN-corej-coverage-four-families lane AP-FIX, 2026-11-13): the folded name
    // test of the new COREJ-SDTM-5619 (the AP-- twin of 2183); re-derived from the run.
    // 199 -> 201 (meta PLAN-corej-cdisc-grounded-ports W2-F part 2, landing 2026-11-21): the new
    // COREJ-SEND-7010 and 7011 (durations outside the domain entries), each folded; re-derived from
    // the run.
    // 201 -> 203 (meta PLAN-corej-cdisc-grounded-ports W5-SEND B1, landing 2026-11-22): the new
    // COREJ-SEND-7026 and 7027 (the COVALn / TSVALn admissions), each folded; re-derived from the
    // run.
    // 203 -> 204 (meta PLAN-corej-cdisc-grounded-ports W5-SEND-R B3, landing 2026-11-22): the
    // new COREJ-SEND-7089 folds its --NOMDY name test; re-derived from the run.
    // 204 -> 205 (meta PLAN-corej-cdisc-grounded-ports W5-SEND-R B4, landing 2026-11-22): the
    // new COREJ-SEND-7052 folds its --ORRESU name exclusion; re-derived from the run.
    // 205 -> 207 (meta PLAN-corej-cdisc-grounded-ports B2 W3-b, landing 2026-11-22): the new
    // COREJ-SDTM-7091 / 7092 carry 0124's four ends_with(upper(varname()), ...) name tests each.
    // 209 -> 210 (meta PLAN-corej-cdisc-grounded-ports B3 A2, landing 2026-11-22): the new
    // COREJ-ADAM-2013 folds its two zz-index name tests; re-derived from the run.
    // 210 -> 213 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R5, landing lane LND-B23d,
    // 2026-11-22): the new COREJ-SDTM-7156 / 7157 / 7158 fold their varname() name tests;
    // re-derived from the run.
    // 213 -> 214 (meta PLAN-corej-cdisc-grounded-ports B2 release batch P1, landing lane LND-B23f,
    // 2026-11-23): the new COREJ-SDTM-7216 folds its upper(varname()) name test; re-derived from
    // the run.
    // 214 -> 215 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R11, landing lane LND-B23f,
    // 2026-11-23): the new COREJ-SEND-7091 (7216's SENDIG twin) folds its upper(varname()) name
    // test; re-derived from the run.
    // 215 -> 219 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R12, landing lane LND-B23f,
    // 2026-11-23): the folded name tests of R12's new and widened rules (lane-measured
    // +4); re-derived from the run.
    // 219 -> 220 (meta PLAN-corej-cdisc-grounded-ports B3 release batch AR3, landing lane LND-B23h,
    // 2026-11-23): the new COREJ-ADAM-2036 folds its upper(varname()) imputation-flag name filter;
    // re-derived from the run.
    // 220 -> 221 (meta PLAN-corej-cdisc-grounded-ports B3 release batch AR5, landing lane LND-B23h,
    // 2026-11-23): the new COREJ-ADAM-2043 folds its y-index name tests; re-derived from the run.
    // 221 -> 241 (meta PLAN-corej-cdisc-grounded-ports B3 release batch AR1, landing lane LND-B23h,
    // 2026-11-23): the folded name tests of AR1's nine new COREJ-ADAM rules and the 22 FLAG-N
    // split siblings (lane-measured +20); re-derived from the run.
    // 241 -> 244 (meta PLAN-corej-cdisc-grounded-ports B3 release batch AR8, landing lane LND-B23i,
    // 2026-11-23): the new COREJ-ADAM-2052 / 2053 / 2058 fold their upper(varname()) name tests
    // (lane-measured +3); re-derived from the run.
    // 245 -> 236 (meta PLAN-bugfix-corej-rule-per-domain-copies A3, lane A3-FIN3, 2026-11-24): the
    // folded name tests of the members the per-domain copy merge removed (R-4.33, Q607); the
    // pre-merge tree minus the removed ids measures the same 236; re-derived from the run.
    // 236 -> 238 (meta PLAN-corej-adam-residuals U-ADAE2, rule round 2026-11-SA, lane SA-ADR): the
    // name folds of COREJ-ADAM-1209 (the ...ORGy index) and COREJ-ADAM-1217 (AOCCzzFL); re-derived
    // from the run.
    // 238 -> 240 (rule round 2026-11-SA, lane INT-1b): COREJ-ADAM-0108 and its ADaMIG 1.1 split
    // COREJ-ADAM-1180 keep a DTM-family name off their *TM leg by AD0504's
    // `not ends_with(varname(), "DTM", case_sensitive=false)` (one site each); re-derived from the
    // run.
    private static final int EXPECTED_FOLDED_RULES = 240; // 121 -> 148, COREJ landing 2026-10-26:
                                                          // +27, all COREJ rules (121 holds
                                                          // without COREJ, gate at cf1f77c8)

    // 2026-10-17 (rule round 2026-10-15-b, lane cat-c): name-test sites 193 -> 200, rules unchanged
    // at 115 - the Q25 (d) INFO levels repeat their rule's `upper(varname()) =~` name test
    // (CDISC-AD0178 / AD0212, PMDA-AD0178 / 0212 / 0269 / 0272, +6) and PMDA-AD0059 gains
    // `upper(varname()) !~ /^[A-Z]{2}ELTM$/` (+1). Re-derived from a run.
    // 218 -> 217 at the rule round 2026-10-15-b close (fold item 17): PMDA-AD0252-E drops its
    // `upper(varname()) =~ /^A([1-9]|[1-9][0-9])IND$/` arm (AyIND is no ADaMIG 1.0 name).
    // Measured by run.
    // 217 -> 219 at the rule round PLAN-corpus-shipped-rule-defects (2026-10-25, item 1):
    // FDA-SD1011 / PMDA-SD1011 split their one `upper(varname()) =~` gate into two (the signed
    // ELTM / EVLINT / STINT / ENINT leg and the unsigned DUR / TD leg), +1 site each; the rule
    // count holds. Measured by run.
    // 267 -> 279, SEND COREJ unit (PLAN-corej-send-family phase 1, 2026-10-26): +12 sites, all
    // COREJ-SEND - one in each rule named above, three in 3340 (itemised, REVIEW-SEND L3).
    // 279 -> 280, COREJ increment unit 2026-10-26: COREJ-SDTM-2183 (+1 site).
    // 280 -> 281 (round 2026-11-01 G4.4): CDISC-CG0013's TSVALn exemption (+1 site).
    // 281 -> 283 (round 2026-11-01 G11.3): COREJ-ADAM-0068's two upper(varname()) =~ tests.
    // 283 -> 293 (round 2026-11-01 G12): the six rules above, +10 name-test sites (measured by
    // run).
    // 293 -> 294 (round 2026-11-01 close fold): COREJ-SDTM-2295 (+1 site; folded literals 294 +
    // 330 = 624).
    // 294 -> 297 (2026-11-02, R-5.25 scope splits): +1 site for each of the three rules above
    // (folded literals 297 + 330 = 627).
    // 297 -> 295 (2026-11-03): the two sites of CDISC-CG9691 / CG9692 (folded literals 295 + 326 =
    // 621).
    // 295 -> 292 on 2026-11-03 (PLAN-family-sheet-only-cleanup U1 + U2): sites of removed mints;
    // re-derived from the run.
    // 292 -> 294 (COREJ SDTM thin-domain increment, PLAN-corej-sdtm-thin-domain-increment phase B,
    // 2026-11-04):
    // sites of the unit's new rules; re-derived from the run.
    // 294 -> 299 (COREJ-CDASH unit, meta PLAN-corej-cdash-family phase B, 2026-11-04): one site in
    // each of COREJ-CDASH-4040, 4044, 4218, 4222, 4232 (folded literals 299 + 394 = 693);
    // re-derived
    // from the run.
    // 299 -> 301 (CDASH collected dates, meta PLAN-corej-engine-cdash-dates-scenarios P5,
    // 2026-11-05): one site in each of COREJ-CDASH-4005, 4043 (folded literals 301 + 395 = 696);
    // re-derived from the run.
    // 301 -> 302 (CDASHIG scenarios, meta PLAN-corej-engine-cdash-scenarios P5, 2026-11-05): the
    // one site of COREJ-CDASH-5949 (folded literals 302 + 395 = 697); re-derived from the run.
    // 302 -> 306 (meta PLAN-family-sheet-coverage U1 + U2, 2026-11-06): one site in each of
    // CDISC-CG0002, CDISC-CG0238, CDISC-SEND-0313, CDISC-SEND-0069 (folded literals 306 + 411 =
    // 717); re-derived from the run.
    // 306 -> 309 (meta PLAN-family-sheet-coverage U2c + U5a, FOLD2 2026-11-06): one site in each of
    // CDISC-SEND-0304-A, COREJ-SDTM-6217, COREJ-SDTM-6218 (folded literals 309 + 415 = 724);
    // re-derived from the run.
    // 309 -> 310 (meta PACK L last corpus lane, R2 LOW-2, 2026-11-07): COREJ-SDTM-0056's name list
    // becomes the upper(varname()) =~ domain-prefix pattern (+1 site); re-derived from the run.
    // 310 -> 317 (meta PLAN-corej-engine-pack-l-gaps P1-P3 consumers, PACK M D1, 2026-11-07): +7
    // sites of the seven rules above (folded literals 317 + 423 = 740); re-derived from the run.
    // 317 -> 318 (meta PLAN-corej-engine-pack-l-gaps P10b, PACK M D1, 2026-11-08): the one site of
    // COREJ-CDASH-6175 (folded literals 318 + 424 = 742); re-derived from the run.
    // 318 -> 323 (meta PLAN-corej-coverage-four-families U8, unit SDTM, 2026-11-13): the folded
    // name-test sites of the unit's new and widened rules (folded literals 323 + 445 = 768);
    // re-derived from the run.
    // 323 -> 325 (meta PLAN-corej-coverage-four-families U8, unit A2b, 2026-11-13): their sites
    // (folded literals 325 + 450 = 775); re-derived from the run.
    // 325 -> 326 (meta PLAN-corej-coverage-four-families lane AP-FIX, 2026-11-13): its site (folded
    // literals 326 + 451 = 777); re-derived from the run.
    // 326 -> 332 (meta PLAN-corej-cdisc-grounded-ports W2-F part 2, landing 2026-11-21): three
    // sites each of COREJ-SEND-7010 and 7011 (the name pattern, =~ /DUR$/, !~ /DUR$/; folded
    // literals 332 + 459 = 791); re-derived from the run.
    // 332 -> 336 (meta PLAN-corej-cdisc-grounded-ports W5-SEND B1, landing 2026-11-22): two sites
    // each of COREJ-SEND-7026 and 7027 (=~ /^COVAL…/, =~ /^TSVAL…/; folded literals 336 + 464 =
    // 800); re-derived from the run.
    // 336 -> 337 (meta PLAN-corej-cdisc-grounded-ports W5-SEND-R B6, landing 2026-11-22): one
    // folded name-test site of the widened COREJ-SEND-0342 (folded literals 337 + 465 = 802);
    // re-derived from the run.
    // 337 -> 338 (meta PLAN-corej-cdisc-grounded-ports W5-SEND-R B3, landing 2026-11-22): the
    // name-test site of the new COREJ-SEND-7089 (folded literals 338 + 466 = 804); re-derived
    // from the run.
    // 338 -> 339 (meta PLAN-corej-cdisc-grounded-ports W5-SEND-R B4, landing 2026-11-22): the
    // name-test site of the new COREJ-SEND-7052 (folded literals 339 + 466 = 805); re-derived
    // from the run.
    // 339 -> 347 (meta PLAN-corej-cdisc-grounded-ports B2 W3-b, landing 2026-11-22): the four
    // name-test sites of each of the new COREJ-SDTM-7091 / 7092 (folded literals 347 + 466 = 813).
    // 349 -> 351 (meta PLAN-corej-cdisc-grounded-ports B3 A2, landing 2026-11-22): the two
    // name-test sites of the new COREJ-ADAM-2013; re-derived from the run.
    // 351 -> 355 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R5, landing lane LND-B23d,
    // 2026-11-22): the folded name-test sites of the new COREJ-SDTM-7156 / 7157 / 7158; re-derived
    // from the run.
    // 355 -> 356 (meta PLAN-corej-cdisc-grounded-ports B2 release batch P1, landing lane LND-B23f,
    // 2026-11-23): the folded name-test site of the new COREJ-SDTM-7216; re-derived from the run.
    // 356 -> 357 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R11, landing lane LND-B23f,
    // 2026-11-23): the folded name-test site of the new COREJ-SEND-7091; re-derived from the run.
    // 357 -> 363 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R12, landing lane LND-B23f,
    // 2026-11-23): the folded name-test sites of R12's new and widened rules
    // (lane-measured +6); re-derived from the run.
    // 363 -> 364 (meta PLAN-corej-cdisc-grounded-ports B3 release batch AR3, landing lane LND-B23h,
    // 2026-11-23): the folded name-test site of the new COREJ-ADAM-2036; re-derived from the run.
    // 364 -> 366 (meta PLAN-corej-cdisc-grounded-ports B3 release batch AR5, landing lane LND-B23h,
    // 2026-11-23): the two folded name-test sites of the new COREJ-ADAM-2043; re-derived from
    // the run.
    // 366 -> 381 (meta PLAN-corej-cdisc-grounded-ports B3 release batch AR1, landing lane LND-B23h,
    // 2026-11-23): the folded name-test sites of AR1's new rules and split siblings (lane-measured
    // +15; folded literals 381 + 496 = 877); re-derived from the run.
    // 381 -> 390 (meta PLAN-corej-cdisc-grounded-ports B3 release batch AR8, landing lane LND-B23i,
    // 2026-11-23): the folded name-test sites of the new COREJ-ADAM-2052 / 2053 / 2058
    // (lane-measured +9; folded literals 390 + 496 = 886); re-derived from the run.
    // 391 -> 370 (A3, lane A3-FIN3, 2026-11-24): the removed members' sites, as the rule count
    // above (folded literals 370 + 469 = 839); re-derived from the run.
    // 370 -> 372 (meta PLAN-corej-adam-residuals U-ADAE2, lane SA-ADR): one site each of
    // COREJ-ADAM-1209 and 1217 (folded literals 372 + 469 = 841); re-derived from the run.
    // 372 -> 374 (rule round 2026-11-SA, lane INT-1b): the DTM exclusion of COREJ-ADAM-0108 and
    // 1180, one site each (folded literals 374 + 476 = 850); re-derived from the run.
    private static final int EXPECTED_FOLDED_SITES = 374; // 221 -> 267, COREJ landing 2026-10-26:
                                                          // +46 sites, all in COREJ rules

    // 2026-10-16 (PLAN-ct-class-exemption-data-rules C9): +4 rules — FDA/PMDA-CT2001 / -CT2002
    // exempt RS clinical classifications by `upper(varname()) == "RSSTRESC" / "RSTESTCD" /
    // "RSTEST"` (3 sites each, +12 below).
    // 2026-10-17 (rule round 2026-10-15-b, batch 1 #6): 54 -> 55 — FDA-CT2002-A, the SEND split
    // sibling of FDA-CT2002, carries the parent's RS exemption (+4 sites below).
    // 2026-10-17 (rule round 2026-10-15-b batch 2, lane mints-b): 54 -> 59, the minted ADaM
    // rules anchored on their variable - CDISC-AD9705 (`== "DTYPE"`), AD9709 (`== "ARELTM"`),
    // AD9710 (`== "ABLFL"`), AD9708 (`in ["AVISIT", "ATPT"]`), AD9711 (`in` the 17 population
    // flags); one site each (+5 below).
    // 2026-10-17 (rule round 2026-10-15-b, owner 2026-10-16 batch 1 #1b): 54 -> 55 rules / 144 ->
    // 148
    // sites — the minted SDTM membership rule CDISC-CG9707 carries FDA-CT2001's
    // clinical-classification
    // exemption, i.e. the four `upper(varname()) == "RSCAT" / "RSSTRESC" / "RSTESTCD" / "RSTEST"`
    // name tests (+4 sites, one rule). Re-derived from a run, not nudged.
    // 2026-10-17 round merge (mints-b +5, mints-a +1): 60 rules / 153 sites.
    // 2026-10-17 (rule round 2026-10-15-b batch 9, lane fix9): 61 / 157 -> 63 / 159 -
    // PMDA-AD0252-E's
    // `upper(varname()) in [...]` and CDISC-AD9708-A's `upper(varname()) == "AVISIT"` (+1 rule,
    // +1 site each). Re-derived from a run.
    // 63 -> 64 rules / 159 -> 160 sites at the rule round 2026-10-15-b close (fold item 19):
    // PMDA-AD0059 judges ARELTM by `upper(varname()) == "ARELTM"` (one rule, one site). Measured
    // by run.
    // 184 -> 204, SEND COREJ unit (PLAN-corej-send-family phase 1, 2026-10-26): +20
    // COREJ-SEND rules, itemised by a print run (REVIEW-SEND L3): 0613, 0614, 0633, 0634, 0635,
    // 0641, 0666, 0726, 0732, 2136, 2142, 2143, 3001, 3002, 3003, 3009, 3305, 3601, 3605, 3919.
    // 204 -> 206, COREJ increment unit (PLAN-corej-coverage-increment phase 1, 2026-10-26):
    // COREJ-ADAM-0670 (upper(varname()) in [PARAM, AVAL, AVALC]) and COREJ-SDTM-2183
    // (upper(varname()) not in its exemption list).
    // 206 -> 208 (round 2026-11-01 G12): COREJ-SDTM-2267 and COREJ-SDTM-2294.
    // 208 -> 207 (2026-11-03, PLAN-cdisc-family-sheet-only): CDISC-CG9707 left the corpus.
    // 207 -> 208 and sites 326 -> 330 the same day (PLAN-family-sheet-only-cleanup U0):
    // CDISC-CG9707
    // came back as CDISC-CG0011 under its sheet row, with its four RS exemption sites (folded
    // literals 295 + 330 = 625); re-derived from the run.
    // 208 -> 202 on 2026-11-03 (PLAN-family-sheet-only-cleanup U1 + U2): sites of removed mints;
    // re-derived from the run.
    // 202 -> 243 on 2026-11-03 (COREJ SDTM gap increment (PLAN-corej-sdtm-gap-increment phase B,
    // 2026-11-03)): the
    // upper(varname()) memberships of the unit's new rules; re-derived from the run.
    // 243 -> 268 (COREJ SDTM thin-domain increment, PLAN-corej-sdtm-thin-domain-increment phase B,
    // 2026-11-04):
    // the upper(varname()) memberships of the unit's new rules; re-derived from the run.
    // 268 -> 269 (CDASH collected dates, meta PLAN-corej-engine-cdash-dates-scenarios P5,
    // 2026-11-05): COREJ-CDASH-4005's upper(varname()) not in upper($ig_fields); re-derived from
    // the run.
    // 269 -> 272 (PACK L rule round R, 2026-11-06): the round's general SDTM entries (+2 rules,
    // landing 42668eef9) and
    // COREJ-CDASH-4254 (+1, lane Q) fold both sides of their name membership; re-derived from the
    // run.
    // 272 -> 274 (PACK L rule round R close-review M3, 2026-11-06): COREJ-SDTM-3862 and its 3.2 leg
    // 3895 fold both sides of their
    // (dataset, variable) exclusion pairs; re-derived from the run.
    // 274 -> 277 (meta PLAN-family-sheet-coverage U5a + U6a, FOLD2 2026-11-06): the name
    // memberships
    // of COREJ-SDTM-6209, COREJ-SDTM-6217 and COREJ-ADAM-0901; re-derived from the run.
    // 277 -> 276 (meta PACK L last corpus lane, R2 LOW-2, 2026-11-07): COREJ-SDTM-0056's name list
    // becomes the upper(varname()) =~ domain-prefix pattern (-1 rule, no membership any more);
    // re-derived from the run.
    // 276 -> 279 (meta PLAN-corej-engine-pack-l-gaps P1-P3 consumers, PACK M D1, 2026-11-07): the
    // name memberships of COREJ-CDASH-2202, 4511 (substring(upper(varname()), 3) against the CDASH
    // Model roots) and 4027 (against the domain field list); re-derived from the run.
    // 279 -> 280 (meta PLAN-corej-engine-pack-l-gaps P10, PACK M D1, 2026-11-08): PMDA-CT2003-A's
    // upper(varname()) == "PARAMCD" reporting leg; re-derived from the run.
    // 280 -> 298 (meta PLAN-corej-coverage-four-families U8, unit SDTM, 2026-11-13): the folded
    // memberships of the unit's new and widened COREJ-SDTM rules; re-derived from the run.
    // 298 -> 299 (meta PLAN-corej-coverage-four-families U8, unit S31, 2026-11-13): the folded
    // membership of the unit's new rule; re-derived from the run.
    // 299 -> 300 (meta PLAN-corej-coverage-four-families U8, unit A1, 2026-11-13): the folded
    // membership of a rule of the unit; re-derived from the run.
    // 300 -> 303 (meta PLAN-corej-coverage-four-families U8, unit A2b, 2026-11-13): the folded
    // memberships of three of the unit's new rules; re-derived from the run.
    // 303 -> 304 (meta PLAN-corej-coverage-four-families lane AP-FIX, 2026-11-13): the folded
    // membership of the new COREJ-SDTM-5619; re-derived from the run.
    // 304 -> 305 (meta PLAN-corej-define-xml-authority round close, 2026-11-19): the new
    // COREJ-ADAM-1196's upper(varname()) == "PARAMCD" reporting leg, PMDA-CT2003-A's shape (D15);
    // re-derived from the run.
    // 305 -> 310 (meta PLAN-corej-cdisc-grounded-ports W5-DEF part 2, landing 2026-11-21): the
    // folded name memberships of the new COREJ-SDTM-7000 (DVTERM), 7001 (CMTRT), 7007 (the ten AE
    // Y/N names), COREJ-SEND-7000 (AGE, AGEU) and 7001 (SESTDTC); re-derived from the run.
    // 310 -> 312 (meta PLAN-corej-cdisc-grounded-ports W2-F part 2, landing 2026-11-21): the folded
    // name memberships of the new COREJ-SEND-7010 and 7011 (the domain entries' names they leave
    // out); re-derived from the run.
    // 312 -> 314 (meta PLAN-corej-cdisc-grounded-ports W5-SEND B1, landing 2026-11-22): the folded
    // name memberships of the new COREJ-SEND-7026 and 7027 (the SENDIG table, the CO list, at 3.0
    // DMDTC / DMDY); re-derived from the run.
    // 314 -> 315 (meta PLAN-corej-cdisc-grounded-ports W5-SEND-R B6, landing 2026-11-22): the
    // widened COREJ-SEND-0342 now carries a folded name membership; re-derived from the run.
    // 315 -> 316 (meta PLAN-corej-cdisc-grounded-ports W5-SEND-R B3, landing 2026-11-22): the
    // widened COREJ-SEND-3606 adds the upper(varname()) == "VISITDY" probe; re-derived from the
    // run.
    // 327 -> 329 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R5, landing lane LND-B23d,
    // 2026-11-22): the folded membership tests of R5 (7156-7158 and the widened 2267); re-derived
    // from the run.
    // 329 -> 331 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R4, landing lane LND-B23e,
    // 2026-11-23): the folded membership tests of the new COREJ-SDTM-7146 (SE) and 7147 (SV), two
    // upper(varname()) not in lists each; re-derived from the run.
    // 331 -> 335 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R1, landing lane LND-B23e,
    // 2026-11-23): the folded membership tests of the new COREJ-SDTM-7117-7120 (the DM lists);
    // re-derived from the run.
    // 335 -> 339 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R12, landing lane LND-B23f,
    // 2026-11-23): the folded membership tests of R12's new and widened rules
    // (lane-measured +4); re-derived from the run.
    // 339 -> 343 (meta PLAN-corej-cdisc-grounded-ports B3 release batch AR1, landing lane LND-B23h,
    // 2026-11-23): the folded membership tests of AR1's new rules (lane-measured +4); re-derived
    // from the run.
    // 344 -> 326 (meta PLAN-bugfix-corej-rule-per-domain-copies A3, lane A3-FIN3, 2026-11-24): the
    // folded memberships of the members the per-domain copy merge removed (R-4.33, Q607: the
    // pre-merge tree minus the removed ids measures 327) and COREJ-CDASH-2202's decided REWRITE
    // (3.7, proof-gated): its membership now tests substring(upper(varname()), 3), outside this
    // census's shape (-1); re-derived from the run.
    // 326 -> 333 (meta PLAN-corej-sdtm-companion-igs, round 2026-11-SA lane SA-CIG): the
    // folded membership tests of the new SDTMIG-MD rules, one site each (folded literals
    // 370 + 476 = 846); re-derived from the run.
    private static final int EXPECTED_FOLDED_MEMBERSHIP_RULES = 333; // 64 -> 184, COREJ landing
                                                                     // 2026-10-25 (COREJ folds;
                                                                     // every literal in the fold's
                                                                     // case)

    // 2026-10-15 (rule round 2026-10-15, FDA/PMDA-SD1076): membership sites 124 -> 128, rules
    // unchanged. Each SD1076 now tests `upper(varname()) not in` the three core-filtered IG lists
    // ($ig_req / $ig_exp / $ig_perm) instead of one $library_order: +2 sites per rule.
    // 2026-10-16 (PLAN-ct-class-exemption-data-rules C9): 128 -> 140, the 12 RS exemption sites.
    // 2026-10-16 (PACK H fold PH-1, owner ruling (a)): 140 -> 144 — each of the four rules gains
    // the value-blind `upper(varname()) == "RSCAT"` disjunct (+1 site each, rules unchanged).
    // 2026-10-17 (rule round 2026-10-15-b, batch 1 #6): 144 -> 148 — FDA-CT2002-A's four RS
    // exemption sites (RSCAT / RSSTRESC / RSTESTCD / RSTEST), copied with the split.
    // 2026-10-17 (rule round 2026-10-15-b batch 2): 144 -> 149, the five ADaM anchors above.
    // 296 -> 326, SEND COREJ unit (PLAN-corej-send-family phase 1, 2026-10-26): +30
    // sites, all COREJ-SEND - one in each rule named above, three each in 3001 / 3002 / 3003,
    // five in 3305 (itemised, REVIEW-SEND L3; folded literals checked: 279 + 326 = 605).
    // 326 -> 328, COREJ increment unit 2026-10-26: one site each in COREJ-ADAM-0670 and
    // COREJ-SDTM-2183 (folded literals checked: 280 + 328 = 608; 281 + 328 = 609 after G4.4; 283 +
    // 328 =
    // 611 after G11.3). 328 -> 330 (round 2026-11-01 G12): COREJ-SDTM-2267's
    // upper(varname()) in [...] and COREJ-SDTM-2294's upper(ds_name()) not in (folded literals 293
    // +
    // 330 = 623).
    // 330 -> 326 (2026-11-03): CDISC-CG9707's four RS exemption sites went with it (folded
    // literals 295 + 326 = 621). Re-derived from the gate run.
    // 330 -> 324 on 2026-11-03 (PLAN-family-sheet-only-cleanup U1 + U2): sites of removed mints;
    // re-derived from the run.
    // 324 -> 365 on 2026-11-03 (COREJ SDTM gap increment (PLAN-corej-sdtm-gap-increment phase B,
    // 2026-11-03)): sites of the
    // unit's new rules (folded literals 292 + 365 = 657); re-derived from the run.
    // 365 -> 394 (COREJ SDTM thin-domain increment, PLAN-corej-sdtm-thin-domain-increment phase B,
    // 2026-11-04):
    // sites of the unit's new rules (folded literals 294 + 394 = 688); re-derived from the run.
    // 394 -> 395 (CDASH collected dates, meta PLAN-corej-engine-cdash-dates-scenarios P5,
    // 2026-11-05): the one site of COREJ-CDASH-4005 (folded literals 301 + 395 = 696);
    // re-derived from the run.
    // 395 -> 411 (PACK L rule round R, 2026-11-06): +15 sites of the round's general SDTM entries,
    // +1 of COREJ-CDASH-4254
    // (folded literals 302 + 411 = 713); re-derived from the run.
    // 411 -> 417 (PACK L rule round R close-review M3, 2026-11-06): the exclusion-pair sites of
    // 3862 / 3895; re-derived from the run.
    // 417 -> 421 (meta PLAN-family-sheet-coverage U5a + U6a, FOLD2 2026-11-06): two sites of
    // COREJ-SDTM-6209, one each of COREJ-SDTM-6217 and COREJ-ADAM-0901 (folded literals 309 + 421 =
    // 730); re-derived from the run.
    // 421 -> 420 (meta PACK L last corpus lane, R2 LOW-2, 2026-11-07): COREJ-SDTM-0056's name list
    // becomes the upper(varname()) =~ domain-prefix pattern (-1 site); re-derived from the run.
    // 420 -> 423 (meta PLAN-corej-engine-pack-l-gaps P1-P3 consumers, PACK M D1, 2026-11-07): +3
    // sites of the three rules above (folded literals 317 + 423 = 740); re-derived from the run.
    // 423 -> 424 (meta PLAN-corej-engine-pack-l-gaps P10, PACK M D1, 2026-11-08): the one site of
    // PMDA-CT2003-A (folded literals 317 + 424 = 741); re-derived from the run.
    // 424 -> 445 (meta PLAN-corej-coverage-four-families U8, unit SDTM, 2026-11-13): the folded
    // membership sites of the unit's new and widened rules (folded literals 323 + 445 = 768);
    // re-derived from the run.
    // 445 -> 446 (meta PLAN-corej-coverage-four-families U8, unit S31, 2026-11-13): its one site
    // (folded literals 323 + 446 = 769); re-derived from the run.
    // 446 -> 447 (meta PLAN-corej-coverage-four-families U8, unit A1, 2026-11-13): its one site
    // (folded literals 323 + 447 = 770); re-derived from the run.
    // 447 -> 450 (meta PLAN-corej-coverage-four-families U8, unit A2b, 2026-11-13): their sites
    // (folded literals 325 + 450 = 775); re-derived from the run.
    // 450 -> 451 (meta PLAN-corej-coverage-four-families lane AP-FIX, 2026-11-13): its one site
    // (folded literals 326 + 451 = 777); re-derived from the run.
    // 451 -> 452 (meta PLAN-corej-define-xml-authority round close, 2026-11-19): COREJ-ADAM-1196's
    // one site (folded literals 326 + 452 = 778); re-derived from the run.
    // 452 -> 457 (meta PLAN-corej-cdisc-grounded-ports W5-DEF part 2, landing 2026-11-21): one site
    // each of COREJ-SDTM-7000, 7001, 7007, COREJ-SEND-7000 and 7001 (folded literals 326 + 457 =
    // 783); re-derived from the run.
    // 457 -> 459 (meta PLAN-corej-cdisc-grounded-ports W2-F part 2, landing 2026-11-21): one site
    // each of COREJ-SEND-7010 and 7011 (folded literals 332 + 459 = 791); re-derived from the run.
    // 459 -> 464 (meta PLAN-corej-cdisc-grounded-ports W5-SEND B1, landing 2026-11-22): two sites
    // of COREJ-SEND-7026, three of 7027 (folded literals 336 + 464 = 800); re-derived from the run.
    // 464 -> 465 (meta PLAN-corej-cdisc-grounded-ports W5-SEND-R B6, landing 2026-11-22): one site
    // of the widened COREJ-SEND-0342 (folded literals 337 + 465 = 802); re-derived from the run.
    // 465 -> 466 (meta PLAN-corej-cdisc-grounded-ports W5-SEND-R B3, landing 2026-11-22): the
    // VISITDY probe of the widened COREJ-SEND-3606 (folded literals 338 + 466 = 804); re-derived
    // from the run.
    // 477 -> 480 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R5, landing lane LND-B23d,
    // 2026-11-22): the folded membership sites of R5; re-derived from the run.
    // 480 -> 484 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R4, landing lane LND-B23e,
    // 2026-11-23): two sites each of COREJ-SDTM-7146 and 7147; re-derived from the run.
    // 484 -> 488 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R1, landing lane LND-B23e,
    // 2026-11-23): one site each of COREJ-SDTM-7117-7120; re-derived from the run.
    // 488 -> 492 (meta PLAN-corej-cdisc-grounded-ports B2 release batch R12, landing lane LND-B23f,
    // 2026-11-23): the folded membership sites of R12's new and widened rules
    // (lane-measured +4); re-derived from the run.
    // 492 -> 496 (meta PLAN-corej-cdisc-grounded-ports B3 release batch AR1, landing lane LND-B23h,
    // 2026-11-23): the folded membership sites of AR1's new rules (lane-measured +4); re-derived
    // from the run.
    // 502 -> 469 (A3, lane A3-FIN3, 2026-11-24): as the rule count above (470 without the removed
    // ids' sites, -1 the 2202 REWRITE); re-derived from the run.
    // 469 -> 476 (meta PLAN-corej-sdtm-companion-igs, round 2026-11-SA lane SA-CIG): as the
    // rule count above, +7 sites (folded literals 370 + 476 = 846); re-derived from the run.
    private static final int EXPECTED_FOLDED_MEMBERSHIP_SITES = 476; // 160 -> 296, COREJ landing
                                                                     // 2026-10-25 (COREJ folds;
                                                                     // every literal in the fold's
                                                                     // case)

    private static final Set<String> PREDICATES = Set.of("ends_with", "starts_with", "contains",
            "does_not_contain", "prefix_matches", "suffix_matches");

    private static final Set<Expr.BinOp> MEMBERSHIP = Set.of(Expr.BinOp.IN, Expr.BinOp.NOT_IN,
            Expr.BinOp.EQ, Expr.BinOp.NEQ);

    private static final Pattern REGEX_ESCAPE = Pattern.compile("\\\\.");

    private static final Pattern FOLDED_LIST_BINDING = Pattern
            .compile("\\s*upper\\((\\$\\w+)\\)\\s*");

    /** Per rule: the census of its Check (every level). */
    private static final Map<String, Census> CORPUS = new TreeMap<>();

    private static final Map<String, JsonNode> CHECKS = new TreeMap<>();

    /**
     * A name-test or membership site: the fold ({@code upper}/{@code lower}) or null, and the
     * comparison node.
     */
    private record Site(@Nullable String fold, Expr node)
    {

    }


    /** One comparison of an exact operand with a name-list binding. */
    private record CellProbe(Expr.BinOp op, Expr left, String list)
    {

    }


    private static final class Census
    {

        final List<Site> tests = new ArrayList<>();

        final List<Site> members = new ArrayList<>();

        final List<CellProbe> foldedCellProbes = new ArrayList<>();

        final Set<CellProbe> plainProbes = new java.util.HashSet<>();

    }

    /**
     * A DATA-side name source: {@code varname()} or {@code var_name(level)} for any level but
     * LIBRARY. {@code var_name("LIBRARY")} is the name the standard publishes, in the standard's
     * own spelling (a template keeps its lower-case index, TRTxxP), so testing it is no data-name
     * test and needs no fold.
     */
    private static boolean isName(Expr e)
    {
        return e instanceof Expr.Call c && (("varname".equals(c.name()) && c.args().isEmpty())
                || ("var_name".equals(c.name()) && !isLibraryName(c)));
    }


    private static boolean isLibraryName(Expr.Call c)
    {
        return c.args().size() == 1 && c.args().get(0) instanceof Expr.Lit l
                && l.kind() == Expr.LitKind.STRING
                && "LIBRARY".equalsIgnoreCase((String) l.value());
    }


    private static @Nullable String foldOf(Expr e)
    {
        return e instanceof Expr.Call c && ("upper".equals(c.name()) || "lower".equals(c.name()))
                && c.args().size() == 1 && isName(c.args().get(0)) ? c.name() : null;
    }


    /** Whether a comparing function is written {@code case_sensitive=false} (CI-Q6 (a)). */
    private static boolean caseInsensitive(Expr.Call c)
    {
        return c.kwargs().get("case_sensitive") instanceof Expr.Lit l
                && l.kind() == Expr.LitKind.BOOL && Boolean.FALSE.equals(l.value());
    }


    private static boolean isNameOrFolded(Expr e)
    {
        return isName(e) || foldOf(e) != null;
    }


    /** {@code e} with every fold of a name source replaced by the bare name source. */
    private static Expr stripFold(Expr e)
    {
        if (foldOf(e) != null)
        {
            return ((Expr.Call) e).args().get(0);
        }
        return switch (e)
        {
        case Expr.And a -> new Expr.And(
                a.parts().stream().map(CaseFoldedNameTestCensusTest::stripFold).toList());
        case Expr.Or o -> new Expr.Or(
                o.parts().stream().map(CaseFoldedNameTestCensusTest::stripFold).toList());
        case Expr.Not n -> new Expr.Not(stripFold(n.inner()));
        case Expr.Binary b -> new Expr.Binary(b.op(), stripFold(b.left()), stripFold(b.right()));
        case Expr.Call c ->
        {
            Map<String, Expr> kwargs = new LinkedHashMap<>();
            c.kwargs().forEach((k, v) -> kwargs.put(k, stripFold(v)));
            yield new Expr.Call(c.name(),
                    c.args().stream().map(CaseFoldedNameTestCensusTest::stripFold).toList(),
                    kwargs);
        }
        default -> e;
        };
    }


    private static void walk(Expr e, @Nullable Expr parent, Census out,
            Map<String, String> foldedLists)
    {
        switch (e)
        {
        case Expr.And a -> a.parts().forEach(p -> walk(p, null, out, foldedLists));
        case Expr.Or o -> o.parts().forEach(p -> walk(p, null, out, foldedLists));
        case Expr.Not n -> walk(n.inner(), null, out, foldedLists);
        case Expr.Binary b ->
        {
            if ((b.op() == Expr.BinOp.MATCH || b.op() == Expr.BinOp.NMATCH)
                    && isNameOrFolded(b.left()))
            {
                out.tests.add(new Site(foldOf(b.left()), b));
            }
            if (MEMBERSHIP.contains(b.op()))
            {
                membership(b, out);
            }
            if ((b.op() == Expr.BinOp.IN || b.op() == Expr.BinOp.NOT_IN)
                    && b.right() instanceof Expr.Ref r)
            {
                String source = foldedLists.get(r.name());
                boolean foldedLeft = b.left() instanceof Expr.Call c
                        && ("upper".equals(c.name()) || "lower".equals(c.name()));
                if (source != null && !foldedLeft)
                {
                    out.foldedCellProbes.add(new CellProbe(b.op(), b.left(), source));
                }
                out.plainProbes.add(new CellProbe(b.op(), b.left(), r.name()));
            }
            walk(b.left(), b, out, foldedLists);
            walk(b.right(), b, out, foldedLists);
        }
        case Expr.Call c ->
        {
            if (!c.args().isEmpty() && isNameOrFolded(c.args().get(0)))
            {
                if (PREDICATES.contains(c.name()))
                {
                    // PLAN-corej-case-insensitive-compare CI-Q6 (a): the fold of a comparing
                    // function is its case_sensitive=false — ends_with(varname(), "FL",
                    // case_sensitive=false) is the folded name test ends_with(upper(varname()),
                    // "FL") was
                    String fold = foldOf(c.args().get(0));
                    out.tests.add(
                            new Site(fold != null ? fold : caseInsensitive(c) ? "upper" : null, c));
                }
                else if ("prefix".equals(c.name()) || "suffix".equals(c.name()))
                {
                    out.tests.add(new Site(foldOf(c.args().get(0)), parent != null ? parent : c));
                }
            }
            c.args().forEach(a -> walk(a, null, out, foldedLists));
            c.kwargs().values().forEach(a -> walk(a, null, out, foldedLists));
        }
        case Expr.Lit l when l.kind() == Expr.LitKind.LIST -> ((List<?>) l.value())
                .forEach(i -> walk((Expr) i, null, out, foldedLists));
        default ->
        {
            // a leaf: nothing to census
        }
        }
    }


    private static void membership(Expr.Binary b, Census out)
    {
        List<Expr> sides = Stream.of(b.left(), b.right())
                .filter(CaseFoldedNameTestCensusTest::isNameOrFolded).toList();
        if (sides.isEmpty())
        {
            return;
        }
        String fold = null;
        for (Expr side : sides)
        {
            fold = foldOf(side);
            if (fold == null)
            {
                break;
            }
        }
        out.members.add(new Site(fold, b));
    }


    private static List<String> literalTexts(Expr e)
    {
        if (e instanceof Expr.Lit l && l.kind() == Expr.LitKind.STRING)
        {
            return List.of((String) l.value());
        }
        if (e instanceof Expr.Lit l && l.kind() == Expr.LitKind.REGEX)
        {
            return List.of(REGEX_ESCAPE.matcher((String) l.value()).replaceAll(""));
        }
        if (e instanceof Expr.Lit l && l.kind() == Expr.LitKind.LIST)
        {
            List<String> out = new ArrayList<>();
            ((List<?>) l.value()).forEach(i -> out.addAll(literalTexts((Expr) i)));
            return out;
        }
        return List.of();
    }


    /** Literals of a folded comparison whose letters are not in the fold's case. */
    private static List<String> caseMismatches(String fold, Expr node)
    {
        Pattern bad = Pattern.compile("upper".equals(fold) ? "[a-z]" : "[A-Z]");
        List<Expr> operands = switch (node)
        {
        case Expr.Binary b -> List.of(b.left(), b.right());
        case Expr.Call c -> c.args().subList(1, c.args().size());
        default -> List.of();
        };
        return operands.stream().flatMap(o -> literalTexts(o).stream())
                .filter(t -> bad.matcher(t).find()).toList();
    }


    private static List<String> expressions(@Nullable JsonNode checkNode)
    {
        if (checkNode == null || !checkNode.isObject())
        {
            return List.of();
        }
        if (checkNode.has("expression"))
        {
            return List.of(checkNode.get("expression").asText());
        }
        List<String> out = new ArrayList<>();
        for (Iterator<JsonNode> levels = checkNode.elements(); levels.hasNext();)
        {
            JsonNode level = levels.next();
            if (level.isObject() && level.has("expression"))
            {
                out.add(level.get("expression").asText());
            }
        }
        return out;
    }


    private static Census census(List<String> expressions, Map<String, String> bindings)
    {
        Map<String, String> foldedLists = new LinkedHashMap<>();
        bindings.forEach((name, text) ->
        {
            Matcher m = FOLDED_LIST_BINDING.matcher(text);
            if (m.matches())
            {
                foldedLists.put(name, m.group(1));
            }
        });
        Census c = new Census();
        for (String x : expressions)
        {
            walk(CheckExpressionParser.parse(x), null, c, foldedLists);
        }
        return c;
    }


    @BeforeAll
    static void readCorpus() throws IOException
    {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(Path.of("rules-src", "checks")))
        {
            files = walk.filter(p -> p.toString().endsWith(".yaml")).sorted().toList();
        }
        assertTrue(files.size() > 3400, "void run: rules-src/checks not found");
        for (Path file : files)
        {
            JsonNode rule = RuleCanonicalizer.YAML_READ.readTree(file.toFile());
            String id = file.getFileName().toString().replaceFirst("\\.yaml$", "");
            Map<String, String> bindings = new LinkedHashMap<>();
            JsonNode b = rule.get("Bindings");
            if (b != null && b.isArray())
            {
                b.forEach(
                        n -> bindings.put(n.path("name").asText(), n.path("expression").asText()));
            }
            CORPUS.put(id, census(expressions(rule.get("Check")), bindings));
            CHECKS.put(id, rule.get("Check"));
        }
    }


    @Test
    void unfoldedNameTestsAreExactlyTheRoster()
    {
        Set<String> unfolded = new TreeSet<>();
        Set<String> twoSided = new TreeSet<>();
        CORPUS.forEach((id, c) ->
        {
            Set<Expr> foldedKeys = new java.util.HashSet<>();
            c.tests.stream().filter(s -> s.fold() != null)
                    .forEach(s -> foldedKeys.add(stripFold(s.node())));
            c.tests.stream().filter(s -> s.fold() == null)
                    .forEach(s -> (foldedKeys.contains(s.node()) ? twoSided : unfolded).add(id));
        });
        assertEquals(new TreeSet<>(TWO_SIDED_NAME_TESTS), twoSided,
                "an unfolded name test paired with its folded twin against the same exact cell"
                        + " list is two-sided; pin it in TWO_SIDED_NAME_TESTS");
        assertEquals(new TreeSet<>(UNFOLDED), unfolded,
                "a name test on varname() / var_name(...) compares the dataset's own spelling;"
                        + " fold it with upper(...) (CIT 3) unless its authority is the letter case"
                        + " of the name, and then add it to UNFOLDED with the reason");
    }


    @Test
    void foldedNameTestPopulationIsPinned()
    {
        int rules = 0;
        int sites = 0;
        for (Census c : CORPUS.values())
        {
            long n = c.tests.stream().filter(s -> s.fold() != null).count();
            rules += n > 0 ? 1 : 0;
            sites += (int) n;
        }
        assertEquals(List.of(EXPECTED_FOLDED_RULES, EXPECTED_FOLDED_SITES), List.of(rules, sites));
    }


    @Test
    void unfoldedNameMembershipIsExactlyTheRoster()
    {
        Set<String> unfolded = new TreeSet<>();
        CORPUS.forEach((id, c) ->
        {
            if (c.members.stream().anyMatch(s -> s.fold() == null))
            {
                unfolded.add(id);
            }
        });
        assertEquals(new TreeSet<>(UNFOLDED_MEMBERSHIP), unfolded,
                "a varname() / var_name(...) compared with in / not in / == / != compares the"
                        + " dataset's own spelling; fold it with upper(...) (CIT 3: upper(X) in <set>"
                        + " is the case-insensitive membership) or pin it in UNFOLDED_MEMBERSHIP");
    }


    @Test
    void foldedMembershipPopulationIsPinned()
    {
        int rules = 0;
        int sites = 0;
        for (Census c : CORPUS.values())
        {
            long n = c.members.stream().filter(s -> s.fold() != null).count();
            rules += n > 0 ? 1 : 0;
            sites += (int) n;
        }
        assertEquals(List.of(EXPECTED_FOLDED_MEMBERSHIP_RULES, EXPECTED_FOLDED_MEMBERSHIP_SITES),
                List.of(rules, sites));
    }


    @Test
    void foldedLiteralsAreInTheCaseOfTheFold()
    {
        List<String> bad = new ArrayList<>();
        int checked = 0;
        for (Map.Entry<String, Census> e : CORPUS.entrySet())
        {
            List<Site> folded = new ArrayList<>(e.getValue().tests);
            folded.addAll(e.getValue().members);
            for (Site s : folded)
            {
                if (s.fold() != null)
                {
                    checked++;
                    caseMismatches(s.fold(), s.node()).forEach(t -> bad.add(e.getKey() + ": " + t));
                }
            }
        }
        assertEquals(List.of(), bad, "a folded name is compared with a literal that has letters in"
                + " the other case, so the comparison can never hold");
        assertEquals(EXPECTED_FOLDED_SITES + EXPECTED_FOLDED_MEMBERSHIP_SITES, checked);
    }


    @Test
    void cellProbesOnFoldedNameListsAreTwoSided()
    {
        Map<String, List<CellProbe>> unpaired = new TreeMap<>();
        Set<String> found = new TreeSet<>();
        CORPUS.forEach((id, c) ->
        {
            if (!c.foldedCellProbes.isEmpty())
            {
                found.add(id);
                List<CellProbe> missing = c.foldedCellProbes.stream()
                        .filter(p -> !c.plainProbes.contains(p)).toList();
                if (!missing.isEmpty())
                {
                    unpaired.put(id, missing);
                }
            }
        });
        assertEquals(Map.of(), unpaired, "an exact cell is compared with upper($x) only; compare"
                + " it with $x as well, or an all-lowercase study (cell and column alike) fires");
        assertEquals(new TreeSet<>(TWO_SIDED_CELL_PROBES), found);
    }


    @Test
    void theDetectorsFireOnTheDefectsTheyExistFor()
    {
        // CDISC-AD0509 as phase 3c left it: a folded name test beside an unfolded membership
        Census ad0509 = census(List.of("ends_with(upper(varname()), \"SDT\") and not contains("
                + "var_label(\"DATA\"), \"Start Date\") and varname() not in $library_variables"),
                Map.of());
        assertEquals(1, ad0509.members.size());
        assertNull(ad0509.members.get(0).fold());
        // a fold against a literal of the other case
        Census lower = census(List.of("ends_with(lower(varname()), \"FL\")"), Map.of());
        assertEquals(List.of("FL"),
                caseMismatches(lower.tests.get(0).fold(), lower.tests.get(0).node()));
        Census escaped = census(List.of("upper(varname()) =~ /^ANL\\d\\dFL$/"), Map.of());
        assertEquals(List.of(), caseMismatches("upper", escaped.tests.get(0).node()),
                "an escape is no letter");
        // a one-sided cell probe, and its two-sided repair
        Map<String, String> bindings = Map.of("$v", "distinct(IDVAR)", "$v_upper", "upper($v)");
        Census one = census(List.of("IDVAR not in $v_upper"), bindings);
        assertEquals(1, one.foldedCellProbes.size());
        assertFalse(one.plainProbes.contains(one.foldedCellProbes.get(0)));
        Census two = census(List.of("IDVAR not in $v and IDVAR not in $v_upper"), bindings);
        assertTrue(two.plainProbes.contains(two.foldedCellProbes.get(0)));
        // a bare name test against ANOTHER list is not two-sided
        Census mixed = census(
                List.of("prefix(varname(), 2) not in $a and prefix(upper(varname()), 2) not in $b"),
                Map.of());
        Expr folded = mixed.tests.stream().filter(s -> s.fold() != null).findFirst().orElseThrow()
                .node();
        Expr bare = mixed.tests.stream().filter(s -> s.fold() == null).findFirst().orElseThrow()
                .node();
        assertNotEquals(stripFold(folded), bare);
        // a LIBRARY-name test (CDISC-AD0018 after 2026-09-28) is no data-name test; the data-name
        // spellings of the same leaf are still found, unfolded
        assertEquals(0, census(List.of("var_name(\"LIBRARY\") !~ /[a-z]/"), Map.of()).tests.size());
        for (String dataName : List.of("varname() !~ /[a-z]/", "var_name(\"DATA\") !~ /[a-z]/",
                "var_name(\"DEFINE\") =~ /[a-z]/"))
        {
            Census c = census(List.of(dataName), Map.of());
            assertEquals(1, c.tests.size(), dataName);
            assertNull(c.tests.get(0).fold(), dataName);
        }
        Census probe = census(List.of("varname() == var_name(\"LIBRARY\")"), Map.of());
        assertEquals(1, probe.members.size());
        assertNull(probe.members.get(0).fold(), "the data side is still an unfolded probe");
    }
}
