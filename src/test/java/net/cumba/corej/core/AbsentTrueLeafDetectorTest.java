package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import net.cumba.corej.core.exec.DatasetResolver;
import net.cumba.corej.core.exec.RuleExecutionResult;
import net.cumba.corej.core.exec.RuleExecutionStatus;
import net.cumba.corej.core.exec.RuleRunner;
import net.cumba.corej.core.model.Rule;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.report.Severity;
import net.cumba.datatable.testkit.MockTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link AbsentTrueLeafDetector}'s own proof ({@code PLAN-requirements-doctrine} row 8): the
 * per-leaf fold agrees with the runner, the five planted controls of the plan classify as stated,
 * and the census over the shipped corpus is written to {@code target/atl-census.tsv} so its
 * population is auditable.
 *
 * <h2>Why the runner-agreement test exists</h2>
 * {@link net.cumba.corej.core.expr.eval.BroadcastFold} is written for whole Checks; the detector
 * folds ONE leaf. The plan's §9 risk *"using the fold API off its intended grain"* is answered by
 * measurement, not by argument: every shape below is run through {@link RuleRunner} as
 * {@code <leaf> and ZZROW == "a"} on a two-row table with the leaf's column absent (the rule does
 * not declare {@code Message_Folded}, so the runner evaluates the absent column per row as its type
 * default — Q6) — exactly one finding iff the leaf is absent-true — and the detector must say the
 * same. ({@code AbsentColumnTypeDefaultTest} in the engine is the fixture shape followed.)
 */
class AbsentTrueLeafDetectorTest
{

    /** A two-row table: the row sibling column only; every other column is absent. */
    private static IDataTable rows()
    {
        return MockTable.of().name("LB").col("ZZROW", "a", "b").build();
    }


    /** A synthetic Record rule through the loader, so its Check is compiled as in the corpus. */
    static Rule rule(String id, String check, String requirements, String outcomeExtra)
    {
        String json = "{\"rules\":{\"R\":{\"Core\":{\"Id\":\"" + id + "\"},"
                + "\"Sensitivity\":\"Record\"" + requirements + ",\"Check\":{\"expression\":\""
                + esc(check) + "\"},\"Outcome\":{\"Message\":\"m\"" + outcomeExtra
                + ",\"Output_Variables\":[\"USUBJID\"]}}}}";
        try
        {
            Rule r = RulePackageLoader.loadFromString(json).getRules().get("R");
            assertTrue(r != null && r.getLoadError() == null,
                    () -> check + " → " + (r == null ? "no rule" : r.getLoadError()));
            return r;
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    /** The shipped-body twin of {@link #rule} the detector reads its gates from. */
    static JsonNode body(String check, String requirements, String outcomeExtra)
    {
        try
        {
            return new ObjectMapper().readTree("{\"Core\":{\"Id\":\"T\"}" + requirements
                    + ",\"Check\":{\"expression\":\"" + esc(check)
                    + "\"},\"Outcome\":{\"Message\":\"m\"" + outcomeExtra + "}}");
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    private static String esc(String s)
    {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }


    /**
     * The runner's own answer on an absent column, one shape at a time, against the detector's. ⚠
     * The second column is the expected answer, written down from the rulings (R-5.22, D34 #3/#4,
     * D76), so a disagreement between engine and detector cannot pass by both being wrong the same
     * way.
     */
    @ParameterizedTest(name = "{0} → absent-true {1}")
    @CsvSource(delimiter = '|', value =
    {
            "empty(LBORRES)|true", "not empty(LBORRES)|false", "LBORRES != 'X'|true",
            "LBORRES == 'X'|false", "LBSTRESN != 5|true", "LBSTRESN > 5|false",
            "LBORRES not in ['A', 'B']|true", "LBORRES in ['A', 'B']|false",
            "not is_complete_date_part(LBDTC)|true", "upper(LBORRES) != 'X'|true",
            "LBORRES !~ /^X/|true", "LBORRES =~ /^X/|false",
    })
    void theLeafFoldAgreesWithTheRunner(String leaf, boolean expected)
    {
        String check = leaf.replace('\'', '"') + " and ZZROW == \"a\"";
        Rule r = rule("T-ATL-RUN", check, "", "");
        RuleExecutionResult result = RuleRunner.execute(r, rows(), resolver(), "LB", null, null,
                null, 50, null, null, null, Set.of(), Set.of(), Severity.INFO);
        assertEquals(RuleExecutionStatus.EXECUTED, result.getStatus(),
                () -> check + ": " + result.getStatusMessage());
        boolean runnerFires = result.getViolationCount() == 1;
        List<AbsentTrueLeafDetector.Pair> pairs = AbsentTrueLeafDetector.pairs(r,
                body(check, "", ""));
        boolean detectorSays = pairs.stream().anyMatch(p -> !p.column().equals("ZZROW"));
        assertEquals(expected, runnerFires,
                () -> check + ": the runner fired " + result.getViolationCount() + " time(s)");
        assertEquals(runnerFires, detectorSays,
                () -> check + ": runner " + runnerFires + " but detector " + pairs);
    }


    private static DatasetResolver resolver()
    {
        return name -> null;
    }


    /**
     * The plan's five planted controls (row 8), each classified as the working definition says.
     */
    @Test
    void thePlantedControlsClassifyAsDefined()
    {
        // 1. plain empty(X) on a Message_Folded rule: a live trigger -> mf-discharged
        assertPair("empty(LBORRES) and ZZROW == \"a\"", "", ",\"Message_Folded\":\"f\"", "LBORRES",
                false, true);
        // 2. plain X != "lit": never a trigger -> flood, even on a rule with the key
        assertPair("LBORRES != \"X\" and ZZROW == \"a\"", "", ",\"Message_Folded\":\"f\"",
                "LBORRES", false, false);
        // 3. dotted DS.X: never a trigger -> flood
        assertPair("empty(DM.RFSTDTC) and ZZROW == \"a\"", "", "", "DM.RFSTDTC", true, false);
        // 4. a Keep_Row_Findings column is not a trigger -> flood (its verdict is Type 1)
        assertPair("empty(LBSTAT) and empty(LBORRES) and ZZROW == \"a\"", "",
                ",\"Message_Folded\":\"f\",\"Keep_Row_Findings\":[\"LBSTAT\"]", "LBSTAT", false,
                false);
        // 6. an ADaM marker template on a rule with the key: compiled per expansion only, folded
        // through the parsed form and the stand-in -> mf-discharged (CDISC-AD0377's shape)
        assertPair("not empty(TRTxxP) and empty(TRTxxPN)", "", ",\"Message_Folded\":\"f\"",
                "TRTxxPN", false, true);
        // 5. empty(X) on a rule WITHOUT the key -> flood (CDISC-SEND-0105.1 / SPECIES shape)
        assertPair("empty(LBORRES) and ZZROW == \"a\"", "", "", "LBORRES", false, false);
        // 7. a guard in ANOTHER disjunct guards nothing (review round 1, HIGH-1: guards are per
        // leaf, among its And-ancestors only) -> flood
        assertPair("(var_exists(\"LBORRES\") and LBORRES == \"0\" or empty(LBORRES))"
                + " and ZZROW == \"a\"", "", "", "LBORRES", false, false);
    }


    /**
     * The confirmation look's controls (MED-1, MED-2): a per-record sibling the column census does
     * not list still makes the absent leaf a flood; a scalar binding does not; a CONDITIONAL
     * absence branch guards nothing, a bare one does.
     */
    @Test
    void siblingsAndAbsenceBranchesClassifyAsDefined()
    {
        String grouped = ",\"Bindings\":[{\"name\":\"$grouped\",\"expression\":"
                + "\"record_count(group=[USUBJID])\"}]";
        assertOpen("$grouped > 1 and empty(LBORRES)", grouped, "LBORRES", true);
        assertOpen("not is_unique_set([USUBJID, LBORRES]) and LBORRES != \"v\"", "", "LBORRES",
                true);
        String first = ",\"Bindings\":[{\"name\":\"$first\",\"expression\":"
                + "\"read_value(TSVAL, domain=TS, filter=(TSPARMCD == \\\"X\\\"), mode=\\\"FIRST\\\")\"}]";
        assertOpen("$first == \"\" and empty(LBORRES)", first, "LBORRES", false);
        assertOpen("(not var_exists(\"LBSTAT\") and ZZROW == \"a\") or (empty(LBSTAT) and"
                + " ZZOTHER == \"b\")", "", "LBSTAT", true);
        assertOpen("AESER != \"N\" and (not var_exists(\"LBSTAT\") or LBSTAT != \"Y\")", "",
                "LBSTAT", false);
    }


    /**
     * T2 round 1 M1 (meta {@code PLAN-corej-sdtm-thin-domain-increment}): a leaf reading
     * {@code model_qualifier_label} folds against the census's stand-in Library
     * ({@link AbsentTrueLeafDetector#CENSUS_LABELS}) and decides like any comparison — the
     * COREJ-SDTM-3417 shape with FATEST absent is {@code MIS != "label"}, absent-true, while the
     * positive form stays silent. Before, the fold met no provider and the leaf read UNKNOWN: both
     * cases came out "no pair".
     */
    @Test
    void aModelQualifierLabelLeafFoldsAgainstTheCensusLibrary()
    {
        String gate = ",\"Requirements\":{\"Variables\":{\"All\":[\"FATESTCD\"]}}";
        assertOpen("FATEST != model_qualifier_label(FATESTCD) and ZZROW == \"a\"", gate, "FATEST",
                true);
        assertOpen("FATEST == model_qualifier_label(FATESTCD) and ZZROW == \"a\"", gate, "FATEST",
                false);
    }


    /**
     * Meta {@code PLAN-engine-model-qualifier-fragment} G-414 (FQ-D14): a leaf reading the reverse,
     * {@code model_qualifier_name}, folds against the same stand-in — the converse arm of FA-013
     * with FATESTCD absent is {@code "" != "CENSUSQ"}, absent-true, the positive form silent.
     * Without the stand-in's reverse the fold met the interface default (UNSERVABLE) and the leaf
     * read UNKNOWN: "no pair".
     */
    @Test
    void aModelQualifierNameLeafFoldsAgainstTheCensusLibrary()
    {
        String gate = ",\"Requirements\":{\"Variables\":{\"All\":[\"FATEST\"]}}";
        assertOpen("FATESTCD != model_qualifier_name(FATEST) and ZZROW == \"a\"", gate, "FATESTCD",
                true);
        assertOpen("FATESTCD == model_qualifier_name(FATEST) and ZZROW == \"a\"", gate, "FATESTCD",
                false);
    }


    private static void assertOpen(String check, String extra, String column, boolean open)
    {
        List<AbsentTrueLeafDetector.Pair> pairs = AbsentTrueLeafDetector
                .pairs(rule("T-ATL-SIB", check, extra, ""), body(check, extra, ""));
        assertEquals(open, pairs.stream().anyMatch(p -> p.column().equals(column) && p.open()),
                () -> check + " → " + pairs);
    }


    /**
     * The dotted half of the runner agreement (review round 1): {@code DM} present, its
     * {@code RFSTDTC} absent, read through a declared keyed join — the runner reads the absent
     * dotted column as its type default, and the detector's stand-in fold must say the same.
     */
    @ParameterizedTest(name = "{0} → absent-true {1}")
    @CsvSource(delimiter = '|', value =
    {
            "empty(DM.RFSTDTC)|true", "not empty(DM.RFSTDTC)|false", "DM.RFSTDTC != 'X'|true",
            "DM.RFSTDTC == 'X'|false"
    })
    void aDottedLeafAgreesWithTheRunner(String leaf, boolean expected)
    {
        String check = leaf.replace('\'', '"') + " and ZZROW == \"a\"";
        String req = ",\"Requirements\":{\"Variables\":{\"All\":[\"USUBJID\"],"
                + "\"All_Or_None\":[[\"USUBJID\",\"DM.USUBJID\"]]}},"
                + "\"Match_Datasets\":[{\"Name\":\"DM\",\"Keys\":[\"USUBJID\"]}]";
        Rule r = rule("T-ATL-DOT", check, req, "");
        IDataTable lb = MockTable.of().name("LB").col("USUBJID", "S1", "S2").col("ZZROW", "a", "b")
                .build();
        IDataTable dm = MockTable.of().name("DM").col("USUBJID", "S1", "S2").build();
        DatasetResolver resolver = new DatasetResolver.WithInventory()
        {

            @Override
            public @org.jspecify.annotations.Nullable IDataTable resolve(String name)
            {
                return "DM".equalsIgnoreCase(name) ? dm : "LB".equalsIgnoreCase(name) ? lb : null;
            }


            @Override
            public Set<String> availableDatasets()
            {
                return Set.of("LB", "DM");
            }
        };
        RuleExecutionResult result = RuleRunner.execute(r, lb, resolver, "LB", null, null, null, 50,
                null, null, null, Set.of(), Set.of(), Severity.INFO);
        assertEquals(RuleExecutionStatus.EXECUTED, result.getStatus(),
                () -> check + ": " + result.getStatusMessage());
        boolean runnerFires = result.getViolationCount() == 1;
        boolean detectorSays = AbsentTrueLeafDetector.pairs(r, body(check, req, "")).stream()
                .anyMatch(p -> "DM.RFSTDTC".equals(p.column()));
        assertEquals(expected, runnerFires,
                () -> check + ": the runner fired " + result.getViolationCount() + " time(s)");
        assertEquals(runnerFires, detectorSays, check);
    }


    /**
     * {@code SVY OQ12} / VS-Q6 ({@code PLAN-value-semantics-ruled-unbuilt} VS3): a column-vs-column
     * comparison is attributed to each column whose absence makes it true for a populated value of
     * the other — run through {@link RuleRunner} with the absent column missing from a two-row
     * table and the other column populated on both rows, exactly one finding iff the leaf is
     * absent-true for that column, and the detector must say the same. The expected column is
     * written down from the rulings (VS-Q6: {@code !=} both sides, an order comparison its LOW
     * side, {@code ==} neither), so engine and detector cannot agree by being wrong the same way.
     *
     * <p>
     * ⚑ Measured 2026-10-25 (lane j7): the LOW-side clause holds where the absent column reads a
     * {@code MissingValue} — a numeric expectation reads {@code MIS}, which orders below every
     * value (D34 #5). A character column absent reads its NVE constant {@code ""} (TR §E), a
     * present blank, and the {@code date} family never orders a blank: {@code date("") < date(Y)}
     * is false on every row, so a date-family order comparison is absent-true on NEITHER side. The
     * rows below pin the runner's answer, and the detector follows the runner.
     * </p>
     */
    @ParameterizedTest(name = "{0}, {1} absent → absent-true {4}")
    @CsvSource(delimiter = '|', value =
    {
            "LBORRES != LBSTRESC|LBORRES|LBSTRESC|X|true",
            "LBSTRESC != LBORRES|LBORRES|LBSTRESC|X|true",
            "LBORRES == LBSTRESC|LBORRES|LBSTRESC|X|false",
            "LBSTRESC == LBORRES|LBORRES|LBSTRESC|X|false",
            "LBSTNRLO > LBSTNRHI|LBSTNRHI|LBSTNRLO|5|true",
            "LBSTNRLO > LBSTNRHI|LBSTNRLO|LBSTNRHI|5|false",
            "LBSTNRLO <= LBSTNRHI|LBSTNRLO|LBSTNRHI|5|true",
            "LBSTNRLO <= LBSTNRHI|LBSTNRHI|LBSTNRLO|5|false",
            "date(LBDTC) < date(LBENDTC)|LBDTC|LBENDTC|2012-06-15|false",
            "date(LBDTC) < date(LBENDTC)|LBENDTC|LBDTC|2012-06-15|false",
            "date(LBDTC) >= LBENDTC|LBENDTC|LBDTC|2012-06-15|false",
            "date(LBDTC) >= LBENDTC|LBDTC|LBENDTC|2012-06-15|false",
            "date(latest_possible(LBDTC)) >= earliest_possible(LBENDTC)|LBENDTC|LBDTC|2012-06-15|true",
            "date(latest_possible(LBDTC)) >= earliest_possible(LBENDTC)|LBDTC|LBENDTC|2012-06-15|false",
    })
    void aColumnPairLeafAgreesWithTheRunner(String leaf, String absent, String present,
            String value, boolean expected)
    {
        String check = leaf + " and ZZROW == \"a\"";
        Rule r = rule("T-ATL-PAIR", check, "", "");
        MockTable table = MockTable.of().name("LB").col("ZZROW", "a", "b");
        if ("5".equals(value))
        {
            table.colDouble(present, 5.0, 5.0);
        }
        else
        {
            table.col(present, value, value);
        }
        RuleExecutionResult result = RuleRunner.execute(r, table.build(), resolver(), "LB", null,
                null, null, 50, null, null, null, Set.of(), Set.of(), Severity.INFO);
        assertEquals(RuleExecutionStatus.EXECUTED, result.getStatus(),
                () -> check + ": " + result.getStatusMessage());
        boolean runnerFires = result.getViolationCount() == 1;
        List<AbsentTrueLeafDetector.Pair> pairs = AbsentTrueLeafDetector.pairs(r,
                body(check, "", ""));
        boolean detectorSays = pairs.stream().anyMatch(p -> p.column().equals(absent)
                && p.shape() == AbsentTrueLeafDetector.Shape.COLUMN_PAIR);
        assertEquals(expected, runnerFires,
                () -> check + ": the runner fired " + result.getViolationCount() + " time(s)");
        assertEquals(runnerFires, detectorSays,
                () -> check + ": runner " + runnerFires + " but detector " + pairs);
    }


    /**
     * The column-pair controls besides the runner agreement: a pair is open unless its column is
     * gated or guarded FOR THAT LEAF; a dotted side keeps its dotted name; a call over two columns
     * and a glob side are not column pairs.
     */
    @Test
    void columnPairsAreGatedGuardedAndScopedAsDefined()
    {
        assertPair("LBORRES != LBSTRESC and ZZROW == \"a\"", "", "", "LBSTRESC", false, false);
        assertOpen("not empty(LBORRES) and LBORRES != LBSTRESC", "", "LBORRES", false);
        assertOpen("not empty(LBORRES) and LBORRES != LBSTRESC", "", "LBSTRESC", true);
        assertOpen("var_exists(\"LBSTRESC\") and LBORRES != LBSTRESC", "", "LBSTRESC", false);
        assertOpen("(var_exists(\"LBSTRESC\") and ZZROW == \"a\") or LBORRES != LBSTRESC", "",
                "LBSTRESC", true);
        String gated = ",\"Requirements\":{\"Variables\":{\"All\":[\"LBSTRESC\"]}}";
        List<AbsentTrueLeafDetector.Pair> g = AbsentTrueLeafDetector.pairs(
                rule("T-ATL-PG", "LBORRES != LBSTRESC", gated, ""),
                body("LBORRES != LBSTRESC", gated, ""));
        assertTrue(
                g.stream()
                        .anyMatch(p -> p.column().equals("LBSTRESC") && p.gated()
                                && p.shape() == AbsentTrueLeafDetector.Shape.COLUMN_PAIR),
                g.toString());
        assertTrue(g.stream().anyMatch(p -> p.column().equals("LBORRES") && p.open()),
                g.toString());
        String req = ",\"Requirements\":{\"Variables\":{\"All\":[\"USUBJID\"],"
                + "\"All_Or_None\":[[\"USUBJID\",\"DM.USUBJID\"]]}},"
                + "\"Match_Datasets\":[{\"Name\":\"DM\",\"Keys\":[\"USUBJID\"]}]";
        assertPair("LBORRES != DM.RFSTDTC", req, "", "DM.RFSTDTC", true, false);
        assertPair("LBORRES != DM.RFSTDTC", req, "", "LBORRES", false, false);
        // a sibling conjunct its absence decides FALSE guards it as not empty(X) does
        assertOpen("not empty(earliest_possible(LBENDTC)) and date(latest_possible(LBDTC)) >="
                + " earliest_possible(LBENDTC) and ZZROW == \"a\"", "", "LBENDTC", false);
        assertOpen("date(latest_possible(LBDTC)) >= earliest_possible(LBENDTC) and ZZROW == \"a\"",
                "", "LBENDTC", true);
        assertOpen(
                "(not empty(earliest_possible(LBENDTC)) or ZZROW == \"b\") and"
                        + " date(latest_possible(LBDTC)) >= earliest_possible(LBENDTC)",
                "", "LBENDTC", true);
        for (String notAPair : List.of("concat(LBORRES, LBSTRESC) != \"X\" and ZZROW == \"a\"",
                "LBORRES == LBSTRESC and ZZROW == \"a\""))
        {
            List<AbsentTrueLeafDetector.Pair> pairs = AbsentTrueLeafDetector
                    .pairs(rule("T-ATL-NP", notAPair, "", ""), body(notAPair, "", ""));
            assertTrue(
                    pairs.stream()
                            .noneMatch(p -> p.shape() == AbsentTrueLeafDetector.Shape.COLUMN_PAIR),
                    () -> notAPair + " → " + pairs);
        }
    }


    /** The exclusions: a gate, a {@code var_exists} guard, the {@code not empty(X)} opt-out. */
    @Test
    void gatedAndGuardedPairsAreMarked()
    {
        List<AbsentTrueLeafDetector.Pair> gated = AbsentTrueLeafDetector.pairs(
                rule("T", "empty(LBORRES) and ZZROW == \"a\"",
                        ",\"Requirements\":{\"Variables\":{\"All\":[\"LBORRES\"]}}", ""),
                body("empty(LBORRES) and ZZROW == \"a\"",
                        ",\"Requirements\":{\"Variables\":{\"All\":[\"LBORRES\"]}}", ""));
        assertTrue(gated.stream().noneMatch(p -> p.column().equals("LBORRES") && p.open()),
                gated.toString());
        String guarded = "not empty(LBORRES) and LBORRES != \"X\" and ZZROW == \"a\"";
        List<AbsentTrueLeafDetector.Pair> g = AbsentTrueLeafDetector
                .pairs(rule("T", guarded, "", ""), body(guarded, "", ""));
        assertTrue(g.stream().noneMatch(p -> p.column().equals("LBORRES") && p.open()),
                g.toString());
        String bare = "empty(LBORRES)";
        assertEquals(List.of(),
                AbsentTrueLeafDetector.pairs(rule("T", bare, "", ""), body(bare, "", "")),
                "a bare leaf keeps its broadcast verdict: one finding, never a flood");
    }


    private static void assertPair(String check, String requirements, String outcome, String column,
            boolean dotted, boolean mfDischarged)
    {
        List<AbsentTrueLeafDetector.Pair> pairs = AbsentTrueLeafDetector.pairs(
                rule("T-ATL-CTL", check, requirements, outcome),
                body(check, requirements, outcome));
        AbsentTrueLeafDetector.Pair p = pairs.stream().filter(x -> x.column().equals(column))
                .findFirst().orElseThrow(
                        () -> new AssertionError(check + ": no pair " + column + " in " + pairs));
        assertTrue(p.open(), p.toString());
        assertEquals(dotted, p.dotted(), p.toString());
        assertEquals(mfDischarged, p.mfDischarged(), check + " → " + p);
    }


    /** The binding of the cross-domain filter controls: {@code distinct} over {@code DS}. */
    private static String dsBinding(String filter)
    {
        return ",\"Bindings\":[{\"name\":\"$b\",\"expression\":\"distinct(USUBJID, domain=\\\"DS\\\","
                + " filter=(" + esc(filter) + "))\"}]";
    }


    /**
     * The cross-domain {@code filter=} half of the runner agreement (PACK J review RB5 #6): a
     * {@code DS} without the leaf's column, read through {@code distinct(USUBJID, domain="DS",
     * filter=(<leaf>))} by {@code USUBJID in $b} on a two-subject {@code DD} — the runner keeps
     * every DS record (both DD records fire) exactly when the filter leaf is absent-true, and the
     * detector's stand-in fold on the filter's own table must say the same. The expected column is
     * written down from the rulings (R-5.22, D34 #3/#4, D76), as in the plain half.
     */
    @ParameterizedTest(name = "filter=({0}) → absent-true {1}")
    @CsvSource(delimiter = '|', value =
    {
            "empty(DSUSCHFL)|true", "not empty(DSUSCHFL)|false", "DSUSCHFL != 'Y'|true",
            "DSUSCHFL == 'Y'|false", "DSUSCHFL not in ['Y']|true", "DSSTRESN != 5|true",
            "DSSTRESN > 5|false", "empty(DSUSCHFL) and DSDECOD == 'DEATH'|true",
            "not empty(DSUSCHFL) and DSDECOD == 'DEATH'|false"
    })
    void aCrossDomainFilterLeafAgreesWithTheRunner(String leaf, boolean expected)
    {
        String bindings = dsBinding(leaf.replace('\'', '"'));
        String check = "USUBJID in $b";
        Rule r = rule("T-ATL-FILTER", check, bindings, "");
        IDataTable dd = MockTable.of().name("DD").col("USUBJID", "S1", "S2").build();
        IDataTable ds = MockTable.of().name("DS").col("USUBJID", "S1", "S2")
                .col("DSDECOD", "DEATH", "DEATH").build();
        RuleExecutionResult result = RuleRunner.execute(r, dd, n -> "DS".equals(n) ? ds : null,
                "DD", null, null, null, 50, null, null, null, Set.of(), Set.of(), Severity.INFO);
        assertEquals(RuleExecutionStatus.EXECUTED, result.getStatus(),
                () -> leaf + ": " + result.getStatusMessage());
        boolean runnerFloods = result.getViolationCount() == 2;
        assertEquals(expected, runnerFloods,
                () -> leaf + ": the runner fired " + result.getViolationCount() + " time(s)");
        List<AbsentTrueLeafDetector.Pair> pairs = AbsentTrueLeafDetector.pairs(r,
                body(check, bindings, ""));
        boolean detectorSays = pairs.stream()
                .anyMatch(p -> p.column().startsWith("DS.DS") && !p.column().equals("DS.DSDECOD"));
        assertEquals(runnerFloods, detectorSays,
                () -> leaf + ": runner " + runnerFloods + " but detector " + pairs);
    }


    /**
     * ⭐ The planted control of the widening (PACK J review RB5 #6): {@code CDISC-SEND-0167-A}'s
     * shape — a filter-ONLY absent-true leaf, the Check reading the binding per record — is a pair
     * named {@code <domain>.<column>}, dotted, never mf-discharged, gated by a qualified
     * {@code Requirements} entry; a guard inside the filter guards it; and a root decided once per
     * dataset ({@code count($b) > 0}) is no flood. Red on the detector before the widening, which
     * walked no binding expression.
     */
    @Test
    void aCrossDomainFilterLeafIsAPair()
    {
        String bindings = dsBinding("empty(DSUSCHFL)");
        assertPair("USUBJID in $b", bindings, "", "DS.DSUSCHFL", true, false);
        assertPair("USUBJID in $b", bindings, ",\"Message_Folded\":\"f\"", "DS.DSUSCHFL", true,
                false);
        String gatedReq = bindings + ",\"Requirements\":{\"Variables\":{\"All\":[\"USUBJID\","
                + "\"DS.DSUSCHFL\"]}}";
        AbsentTrueLeafDetector.Pair gated = AbsentTrueLeafDetector
                .pairs(rule("T-ATL-FG", "USUBJID in $b", gatedReq, ""),
                        body("USUBJID in $b", gatedReq, ""))
                .stream().filter(p -> p.column().equals("DS.DSUSCHFL")).findFirst()
                .orElseThrow(() -> new AssertionError("the gated filter pair went unseen"));
        assertTrue(gated.gated() && !gated.open(), gated.toString());
        assertOpen("USUBJID in $b", dsBinding("not empty(DSUSCHFL) and DSUSCHFL != \"Y\""),
                "DS.DSUSCHFL", false);
        assertOpen("count($b) > 0", bindings, "DS.DSUSCHFL", false);
        // the filter's own domain names the pair, whatever the primary reads
        assertOpen("USUBJID in $b",
                ",\"Bindings\":[{\"name\":\"$b\",\"expression\":"
                        + "\"distinct(USUBJID, domain=\\\"EX\\\", filter=(EXDOSE != 0))\"}]",
                "EX.EXDOSE", true);
    }


    /** A binding {@code $b} of {@code <call>} (the call text as authored). */
    private static String binding(String call)
    {
        return ",\"Bindings\":[{\"name\":\"$b\",\"expression\":\"" + esc(call) + "\"}]";
    }


    /** The referential pairs ({@code REFERENTIAL_*} shapes) of a synthetic rule. */
    private static List<AbsentTrueLeafDetector.Pair> referential(String check, String extra)
    {
        return AbsentTrueLeafDetector
                .pairs(rule("T-ATL-REF", check, extra, ""), body(check, extra, "")).stream()
                .filter(p -> p.shape() == AbsentTrueLeafDetector.Shape.REFERENTIAL_TARGET
                        || p.shape() == AbsentTrueLeafDetector.Shape.REFERENTIAL_FILTER)
                .toList();
    }


    /**
     * ⭐ The runner half of the referential widening ({@code PLAN-absent-column-referential-targets}
     * I1, I2): a two-record {@code TE} reads {@code $b = distinct(ETCD, domain="SE"[, filter=…])}
     * from an {@code SE} WITHOUT the binding's column — the runner fires on both TE records exactly
     * when the consumer reads the binding negatively ({@code not in}, or {@code in} under a
     * {@code not}), and the detector raises {@code SE.<column>} exactly then. The expected column
     * is written down from the rulings (AC-P3, R-5.22: a positive consumer is false on the
     * absence), so the runner and the detector cannot agree by both being wrong. Red before the
     * widening (the detector raised nothing for a target column or an absent-false filter leaf).
     */
    @ParameterizedTest(name = "{0} over {1} → floods {2}")
    @CsvSource(delimiter = '|', value =
    {
            "ETCD not in $b|distinct(ETCD, domain='SE')|true|SE.ETCD",
            "ETCD in $b|distinct(ETCD, domain='SE')|false|SE.ETCD",
            "not (ETCD in $b)|distinct(ETCD, domain='SE')|true|SE.ETCD",
            "ETCD not in $b|distinct(USUBJID, domain='SE', filter=(SEUPDES == 'X'))|true|SE.SEUPDES",
            "ETCD in $b|distinct(USUBJID, domain='SE', filter=(SEUPDES == 'X'))|false|SE.SEUPDES",
            "ETCD not in $b|distinct(USUBJID, domain='SE', filter=(not empty(SEUPDES)))|true|SE.SEUPDES",
    })
    void aReferentialPairAgreesWithTheRunner(String check, String call, boolean expected,
            String column)
    {
        String extra = binding(call.replace('\'', '"'));
        Rule r = rule("T-ATL-REFRUN", check, extra, "");
        IDataTable te = MockTable.of().name("TE").col("ETCD", "A", "B").build();
        IDataTable se = MockTable.of().name("SE").col("USUBJID", "S1", "S2").build();
        RuleExecutionResult result = RuleRunner.execute(r, te, n -> "SE".equals(n) ? se : null,
                "TE", null, null, null, 50, null, null, null, Set.of(), Set.of(), Severity.INFO);
        assertEquals(RuleExecutionStatus.EXECUTED, result.getStatus(),
                () -> check + ": " + result.getStatusMessage());
        boolean runnerFloods = result.getViolationCount() == 2;
        assertEquals(expected, runnerFloods,
                () -> check + ": the runner fired " + result.getViolationCount() + " time(s)");
        List<AbsentTrueLeafDetector.Pair> pairs = referential(check, extra);
        assertEquals(runnerFloods, pairs.stream().anyMatch(p -> p.column().equals(column)),
                () -> check + ": runner " + runnerFloods + " but detector " + pairs);
    }


    /**
     * The referential pair kinds as defined (I1, I2, I10): a tuple target raises one pair per
     * column; a positive filter conjunct is a {@code REFERENTIAL_FILTER} pair, a target that is
     * also filtered stays one {@code REFERENTIAL_TARGET} pair, a filter alternative inside an
     * {@code or} raises nothing; a gated target is still raised (the lint, not the detector,
     * accepts a gate); a binding over the rule's own scoped dataset raises nothing (AC-P7), a
     * foreign one on the same rule still does.
     */
    @Test
    void referentialPairsClassifyAsDefined()
    {
        assertEquals(List.of("SV.USUBJID", "SV.VISIT", "SV.VISITNUM"),
                referential("tuple(USUBJID, VISIT, VISITNUM) not in $b",
                        binding("distinct([USUBJID, VISIT, VISITNUM], domain=\"SV\")")).stream()
                                .map(AbsentTrueLeafDetector.Pair::column).toList());
        List<AbsentTrueLeafDetector.Pair> filtered = referential("USUBJID not in $b",
                binding("distinct(USUBJID, domain=\"DS\", filter=(DSDECOD == \"DEATH\""
                        + " and not empty(USUBJID)))"));
        assertEquals(List.of("DS.USUBJID:REFERENTIAL_TARGET", "DS.DSDECOD:REFERENTIAL_FILTER"),
                filtered.stream().map(p -> p.column() + ":" + p.shape()).toList());
        assertTrue(filtered.stream().allMatch(p -> p.dotted() && p.open() && !p.mfDischarged()),
                filtered.toString());
        assertEquals(List.of("DS.USUBJID"),
                referential("USUBJID not in $b",
                        binding("distinct(USUBJID, domain=\"DS\", filter=(DSDECOD == \"DEATH\""
                                + " or DSTERM == \"DEATH\"))")).stream()
                                        .map(AbsentTrueLeafDetector.Pair::column).toList());
        String gatedReq = binding("distinct(ETCD, domain=\"SE\")")
                + ",\"Requirements\":{\"Variables\":{\"All\":[\"ETCD\",\"SE.ETCD\"]}}";
        List<AbsentTrueLeafDetector.Pair> gated = referential("ETCD not in $b", gatedReq);
        assertTrue(gated.size() == 1 && gated.get(0).gated() && !gated.get(0).open(),
                gated.toString());
        String own = ",\"Scope\":{\"Domains\":{\"Include\":[\"AE\"]}}";
        assertEquals(List.of(),
                referential("USUBJID not in $b",
                        binding("distinct(USUBJID, domain=\"AE\", filter=(AEOUT == \"FATAL\"))")
                                + own),
                "a binding over the rule's own scoped dataset (FDA-SD9749's shape, AC-P7)");
        assertEquals(List.of("DM.USUBJID"),
                referential("USUBJID not in $b", binding("distinct(USUBJID, domain=\"DM\")") + own)
                        .stream().map(AbsentTrueLeafDetector.Pair::column).toList());
    }


    /** Writes the shipped corpus census to {@code target/atl-census.tsv} (auditable population). */
    @Test
    void theCensusIsWritten() throws IOException
    {
        AbsentTrueLeafDetector.Census census = AbsentTrueLeafDetector.census();
        assertTrue(census.rules() > 3000, "only " + census.rules() + " shipped rules visited");
        StringBuilder sb = new StringBuilder(
                "rule\tcolumn\tshape\tdotted\tgated\tdatasetGated\tguarded\tmfDischarged"
                        + "\tdatasetSensitivity\n");
        for (AbsentTrueLeafDetector.Pair p : census.pairs())
        {
            sb.append(p.rule()).append('\t').append(p.column()).append('\t').append(p.shape())
                    .append('\t').append(p.dotted()).append('\t').append(p.gated()).append('\t')
                    .append(p.datasetGated()).append('\t').append(p.guarded()).append('\t')
                    .append(p.mfDischarged()).append('\t')
                    .append(census.datasetSensitivityRules().contains(p.rule())).append('\n');
        }
        Path out = CorpusPaths.moduleDir().resolve("target").resolve("atl-census.tsv");
        Files.createDirectories(out.getParent());
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
    }


    /**
     * PACK J review RB4 #5: the detector reads the compiler's marker roster instead of a
     * transcribed list, and every marker of that roster has a family sample, so a marker the
     * compiler gains cannot silently probe as the plain route. The roster must not be empty (a
     * blinded accessor would pass the loop vacuously).
     */
    @Test
    void everyCompilerMarkerHasAFamilySample()
    {
        Set<String> markers = net.cumba.corej.core.expr.eval.ExprCompiler.comparisonMarkers();
        assertTrue(markers.containsAll(Set.of("num", "date", "time", "duration")),
                markers.toString());
        for (String marker : markers)
        {
            assertTrue(AbsentTrueLeafDetector.sampleFor(marker) != null,
                    "marker " + marker + " has no populated sample in AbsentTrueLeafDetector");
        }
        assertEquals(null, AbsentTrueLeafDetector.sampleFor("upper"), "a non-marker routes plain");
        // PLAN-corej-engine-cdash-dates-scenarios C-13: a side read with format= takes a value of
        // that format, the other side keeps the family's ISO sample
        net.cumba.corej.core.expr.ast.Expr.Binary collected = (net.cumba.corej.core.expr.ast.Expr.Binary) net.cumba.corej.core.expr.CheckExpressionParser
                .parse("date(MBENDAT, format=\"DD-MON-YYYY HH:MM\") < date(MBSTDTC)");
        assertEquals("15-JUN-2012 10:30",
                AbsentTrueLeafDetector.collectedSample(collected, "MBENDAT"));
        assertEquals(null, AbsentTrueLeafDetector.collectedSample(collected, "MBSTDTC"));
        assertEquals("15-JUN-2012", AbsentTrueLeafDetector.sampleForFormat("DD-MON-YYYY"));
        assertEquals("10:30:45", AbsentTrueLeafDetector.sampleForFormat("HH:MM:SS"));
    }
}
