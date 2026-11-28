package net.cumba.corej.core.census;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.cumba.corej.core.census.RouteCoverageCensus.Cover;
import net.cumba.corej.core.census.RouteCoverageCensus.Inputs;
import net.cumba.corej.core.census.RouteCoverageCensus.Kind;
import net.cumba.corej.core.census.RouteCoverageCensus.Legit;
import net.cumba.corej.core.census.RouteCoverageCensus.Result;
import net.cumba.corej.core.census.RouteCoverageCensus.Route;
import net.cumba.corej.core.census.RouteCoverageCensus.ScenarioIn;
import net.cumba.corej.core.census.RouteCoverageCensus.State;
import net.cumba.corej.core.census.RouteCoverageCensusTest.StubStore;
import net.cumba.corej.core.census.RouteScenarioWriter.Mode;
import net.cumba.corej.core.census.RouteScenarioWriter.Refused;
import net.cumba.corej.core.census.RouteScenarioWriter.Request;
import net.cumba.corej.core.census.RouteScenarioWriter.Written;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import org.junit.jupiter.api.Test;

/**
 * The route scenario writer ({@code PLAN-corej-route-coverage} section 3 (d) 2, phase P3): TOGGLE
 * and BUILD, completion minus every route column (K13), an unread {@code Any} member's PRESENT as a
 * BUILD with its group-mates absent (K20), no completion for a cursor rule, and the state-vector
 * check — on planted rules over a stub store, never the corpus.
 */
class RouteScenarioWriterTest
{

    private static final String SDTM = "SDTMIG 3.4";

    private static final String LIB = "#library standard=sdtmig version=3-4\n";

    /** AE: three Required identifiers, C / P / Q / Z Permissible, E and F Expected. */
    private static StubStore store()
    {
        return new StubStore().dataset(SDTM, "AE", "Events", "STUDYID", "Req", "USUBJID", "Req",
                "AETERM", "Req", "C", "Perm", "P", "Perm", "Q", "Perm", "Z", "Perm", "E", "Exp",
                "F", "Exp");
    }


    private static String text(String aId, String aExpect, String aPins, String aBlock)
    {
        return "#!RuleTest\n#test " + aId + " expect=" + aExpect + " domain=AE\n" + aPins + LIB
                + aBlock;
    }


    /** The writer over planted inputs: the census run first, as main runs it. */
    private static Written write(Request aReq, Rule aRule, StubStore aStore,
            Map<String, String> aTexts)
    {
        List<ScenarioIn> scenarios = new ArrayList<>();
        aTexts.forEach(
                (f, t) -> scenarios.add(new ScenarioIn("corej", f, RuleTestCdt.parse(t, f, null))));
        Inputs in = new Inputs(RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", aRule),
                scenarios, aStore, List.of());
        Result r = RouteCoverageCensus.run(in);
        Function<String, String> texts = aTexts::get;
        BiFunction<String, String, RuleTestScenario> parse = (t, f) -> RuleTestCdt.parse(t, f,
                null);
        return RouteScenarioWriter.write(aReq, in, r, texts, parse);
    }


    /** As {@link #write(Request, Rule, StubStore, Map)}, with a planted engine run. */
    private static Written write(Request aReq, Rule aRule, StubStore aStore,
            Map<String, String> aTexts, RouteScenarioWriter.Runner aRunner)
    {
        List<ScenarioIn> scenarios = new ArrayList<>();
        aTexts.forEach(
                (f, t) -> scenarios.add(new ScenarioIn("corej", f, RuleTestCdt.parse(t, f, null))));
        Inputs in = new Inputs(RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", aRule),
                scenarios, aStore, List.of());
        return RouteScenarioWriter.write(aReq, in, RouteCoverageCensus.run(in), aTexts::get,
                (t, f) -> RuleTestCdt.parse(t, f, null), aRunner);
    }

    // ---- TOGGLE --------------------------------------------------------------------------------

    private static final String TOGGLE_ID = "COREJ-SDTM-9970";

    private static Rule toggleRule() throws IOException
    {
        return RouteCoverageCensusTest.rule(TOGGLE_ID, "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "AETERM == \"bad\" and empty(C)", "");
    }


    /**
     * A TOGGLE differs from its source in exactly the target state: the member added, the source's
     * pins and notes dropped, the route clause written with {@code predicted OWED}, a missing
     * Expected column completed — and the file passes the census's own state check.
     */
    @Test
    void aToggleFlipsTheTargetOnlyStripsThePinsAndCompletesTheMandatoryColumns() throws IOException
    {
        String src = "corej/" + TOGGLE_ID + "/" + TOGGLE_ID + "-invalid-AE.cdt";
        Map<String, String> texts = new TreeMap<>();
        texts.put(src,
                text(TOGGLE_ID, "violation",
                        "#expectViolationCount 1\n#expectViolationAt row=1\n#note \"bad term\"\n",
                        RouteCoverageCensusTest.block("AE",
                                List.of("STUDYID", "USUBJID", "AETERM", "F"), "S | 1 | bad | f")));
        Written w = write(new Request(TOGGLE_ID, Kind.COL, "C", State.PRESENT, null, null, null),
                toggleRule(), store(), texts);
        assertEquals(Mode.TOGGLE, w.mode());
        assertEquals(src, w.source());
        assertEquals(TOGGLE_ID + "-route_present_C-AE.cdt", w.name());
        assertTrue(w.text().contains("col C type=Char"), w.text());
        assertTrue(w.text().contains("col E type=Char"),
                "the Expected E is completed: " + w.text());
        assertFalse(w.text().contains("#expectViolation"),
                "pins are the derivation's: " + w.text());
        assertFalse(w.text().contains("bad term"), "the source's note is dropped");
        assertTrue(w.text().contains("#note \"route: PRESENT C (subject C, COL); source " + src
                + " pins 1 at rows 1; predicted OWED\""), w.text());
        assertTrue(w.worksheet().contains("#expectViolationAt row=1"), w.worksheet());
    }


    /**
     * K13 (RV-MFX2 H2): completion never sets a route column present — a source lacking another
     * route's mandatory column, or a target ABSENT that is mandatory on the source's dataset, is
     * refused rather than written.
     */
    @Test
    void k13_completionThatWouldFlipARouteIsRefused() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9971", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "AETERM == \"bad\" and empty(C) and empty(F)", "");
        String src = "corej/COREJ-SDTM-9971/COREJ-SDTM-9971-invalid-AE.cdt";
        Map<String, String> texts = Map.of(src,
                text("COREJ-SDTM-9971", "violation", "", RouteCoverageCensusTest.block("AE",
                        List.of("STUDYID", "USUBJID", "AETERM", "E"), "S | 1 | bad | e")));
        Refused r = assertThrows(Refused.class, () -> write(
                new Request("COREJ-SDTM-9971", Kind.COL, "C", State.PRESENT, src, null, null), rule,
                store(), texts));
        assertTrue(r.getMessage().contains("would set the route column F present"), r.getMessage());
        // the target ABSENT mandatory on the source's dataset (Expected E in AE), legitimate only
        // on CM: completion would re-add it
        StubStore store = store().dataset(SDTM, "CM", "Interventions", "STUDYID", "Req", "USUBJID",
                "Req", "CMTRT", "Req", "E", "Perm");
        Rule two = RouteCoverageCensusTest.rule("COREJ-SDTM-9972", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE", "CM"), "",
                "not empty(E) and STUDYID == \"S\"", "");
        String src2 = "corej/COREJ-SDTM-9972/COREJ-SDTM-9972-valid-AE.cdt";
        Map<String, String> texts2 = Map.of(src2,
                text("COREJ-SDTM-9972", "violation", "", RouteCoverageCensusTest.block("AE",
                        List.of("STUDYID", "USUBJID", "AETERM", "E", "F"), "S | 1 | t | e | f")));
        Refused r2 = assertThrows(Refused.class, () -> write(
                new Request("COREJ-SDTM-9972", Kind.COL, "E", State.ABSENT, src2, null, null), two,
                store, texts2));
        assertTrue(r2.getMessage().contains("would re-add the target E"), r2.getMessage());
    }


    /**
     * K20 (RV-RC M1): an unread {@code Any} member's PRESENT is always a BUILD with every other
     * member of its groups absent — even where a source in the other state exists (P absent, Q
     * present: its TOGGLE would carry two members, and P would have no state).
     */
    @Test
    void k20_anUnreadAnyMembersPresentIsABuildWithItsGroupMatesAbsent() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9973", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    Any:\n    - \"P\"\n    - \"Q\"\n",
                "not var_exists(\"Z\")", "");
        String src = "corej/COREJ-SDTM-9973/COREJ-SDTM-9973-valid-AE.cdt";
        Map<String, String> texts = Map.of(src,
                text("COREJ-SDTM-9973", "violation", "",
                        RouteCoverageCensusTest.block("AE",
                                List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "Q"),
                                "S | 1 | t | e | f | q")));
        Written w = write(
                new Request("COREJ-SDTM-9973", Kind.ANY, "P", State.PRESENT, null, null, null),
                rule, store(), texts);
        assertEquals(Mode.BUILD, w.mode());
        assertNull(w.source());
        assertTrue(w.text().contains("col P type=Char"), w.text());
        assertFalse(w.text().contains("col Q "), "its group-mate absent: " + w.text());
        assertFalse(w.text().contains("col Z "), "the other subject absent (not mandatory)");
        assertTrue(w.text().contains("col STUDYID type=Char"), "completed: " + w.text());
        assertTrue(w.text().contains("#library standard=sdtmig version=3-4"), w.text());
        assertFalse(w.text().contains(PresenceFold.STAND_IN), "the BUILD seed column is gone");
    }


    /**
     * RV-RCW2 M4, BUILD: the written file passes the rule's gate — a non-mandatory {@code All} name
     * is added, and one member of an {@code Any} group no route state puts present.
     */
    @Test
    void m4_aBuildAddsTheAllNamesAndAMemberOfEveryUnmetAnyGroup() throws IOException
    {
        Rule all = RouteCoverageCensusTest.rule("COREJ-SDTM-9976", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    All:\n    - \"Z\"\n",
                "not empty(C) and STUDYID == \"S\"", "");
        Written w = write(
                new Request("COREJ-SDTM-9976", Kind.COL, "C", State.PRESENT, null, null, null), all,
                store(), Map.of());
        assertEquals(Mode.BUILD, w.mode());
        assertTrue(w.text().contains("col Z type=Char"), "the All name: " + w.text());
        Rule any = RouteCoverageCensusTest.rule("COREJ-SDTM-9977", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    Any:\n    - \"P\"\n    - \"Q\"\n",
                "not empty(C) and STUDYID == \"S\"", "");
        Written w2 = write(
                new Request("COREJ-SDTM-9977", Kind.COL, "C", State.PRESENT, null, null, null), any,
                store(), Map.of());
        assertTrue(w2.text().contains("col P type=Char"),
                "a member of the unmet group: " + w2.text());
        assertEquals(java.util.Set.of("ANY|P"), w2.mates());
        assertTrue(w2.worksheet().contains("gate mates put present [ANY|P]"), w2.worksheet());
        assertNull(RouteScenarioWriter.gateProblem(all, w.text(), "AE"));
        String lacking = "#!RuleTest\n#test COREJ-SDTM-9976 expect=noViolation domain=AE\n"
                + "dataset AE\ncol C type=Char\n---\nx\n---\n";
        String why = RouteScenarioWriter.gateProblem(all, lacking, "AE");
        assertNotNull(why);
        assertTrue(why.contains("would skip at the rule's gate"), why);
    }


    /**
     * CL-RCW2 M4-residual: a BUILD for a rule whose gate types a name numeric
     * ({@code All: [AVAL:N]}) writes it as a numeric column with a numeric value — a character
     * {@code X} fails the engine's type gate and the rule skips — and the state check runs the
     * written file through the engine itself, refusing a file it does not execute.
     */
    @Test
    void m4_aTypedGateEntryIsWrittenWithItsTypeAndTheEngineRunsTheFile() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9954", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    All:\n    - \"AVAL:N\"\n",
                "not empty(C) and STUDYID == \"S\"", "");
        Written w = write(
                new Request("COREJ-SDTM-9954", Kind.COL, "C", State.PRESENT, null, null, null),
                rule, store(), Map.of());
        assertEquals(Mode.BUILD, w.mode());
        assertTrue(w.text().contains("col AVAL type=Num"),
                "typed as the gate demands: " + w.text());
        Refused r = assertThrows(Refused.class, () -> write(
                new Request("COREJ-SDTM-9954", Kind.COL, "C", State.PRESENT, null, null, null),
                rule, store(), Map.of(), (rl, s, rel) -> null));
        assertTrue(r.getMessage().contains("the engine does not run the rule"), r.getMessage());
    }


    /**
     * RV-RCW2 M4, TOGGLE: an ANY member's ABSENT toggled from a source where it is its group's only
     * present member gets a group-mate (the one other change, named) — and a source needing none is
     * preferred.
     */
    @Test
    void m4_anAnyAbsentToggleGetsAGroupMate() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9978", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    Any:\n    - \"P\"\n    - \"Q\"\n",
                "AETERM == \"bad\" and empty(P)", "");
        String src = "corej/COREJ-SDTM-9978/COREJ-SDTM-9978-valid-AE.cdt";
        Map<String, String> texts = Map.of(src,
                text("COREJ-SDTM-9978", "noViolation", "",
                        RouteCoverageCensusTest.block("AE",
                                List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "P"),
                                "S | 1 | bad | e | f | p")));
        Written w = write(
                new Request("COREJ-SDTM-9978", Kind.ANY, "P", State.ABSENT, null, null, null), rule,
                store(), texts);
        assertEquals(Mode.TOGGLE, w.mode());
        assertFalse(w.text().contains("col P "), w.text());
        assertTrue(w.text().contains("col Q type=Char"), "the group-mate: " + w.text());
        assertEquals(java.util.Set.of("ANY|Q"), w.mates());
        String both = "corej/COREJ-SDTM-9978/COREJ-SDTM-9978-z-AE.cdt";
        Map<String, String> two = new TreeMap<>(texts);
        two.put(both,
                text("COREJ-SDTM-9978", "noViolation", "",
                        RouteCoverageCensusTest.block("AE",
                                List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "P", "Q"),
                                "S | 1 | bad | e | f | p | q")));
        Written w2 = write(
                new Request("COREJ-SDTM-9978", Kind.ANY, "P", State.ABSENT, null, null, null), rule,
                store(), two);
        assertEquals(both, w2.source(), "the source that needs no mate, though later by name");
        assertEquals(java.util.Set.of(), w2.mates());
    }


    /**
     * RV-RCW2 L7: a DEMANDED-TARGET route's TOGGLE source is taken only on a (dataset, package)
     * where the demand saw the state fire.
     */
    @Test
    void l7_aTargetToggleIsTakenOnAFiringDataset() throws IOException
    {
        StubStore store = store().dataset(SDTM, "CM", "Interventions", "STUDYID", "Req", "USUBJID",
                "Req", "CMTRT", "Req", "E", "Exp");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9979", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE", "CM"), "",
                "not var_exists(E) and var_exists(AETERM) or var_exists(E) and STUDYID == \"x\"",
                "");
        String cm = "corej/COREJ-SDTM-9979/COREJ-SDTM-9979-a-CM.cdt";
        String ae = "corej/COREJ-SDTM-9979/COREJ-SDTM-9979-b-AE.cdt";
        Map<String, String> texts = new TreeMap<>();
        texts.put(cm,
                "#!RuleTest\n#test COREJ-SDTM-9979 expect=noViolation domain=CM\n" + LIB
                        + RouteCoverageCensusTest.block("CM",
                                List.of("STUDYID", "USUBJID", "CMTRT", "E"), "S | 1 | t | e"));
        texts.put(ae, text("COREJ-SDTM-9979", "noViolation", "", RouteCoverageCensusTest.block("AE",
                List.of("STUDYID", "USUBJID", "AETERM", "E", "F"), "S | 1 | t | e | f")));
        Written w = write(
                new Request("COREJ-SDTM-9979", Kind.COL, "E", State.ABSENT, null, null, null), rule,
                store, texts);
        assertEquals(ae, w.source(), "the firing dataset, not the first file");
    }


    /**
     * A rule that reads the variable cursor gets no completion: an added column is an evaluation.
     */
    @Test
    void aCursorRuleIsNotCompleted() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9974", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "AETERM == \"bad\" and empty(C) and var_label(\"AETERM\") == \"x\"", "");
        assertTrue(RouteScenarioWriter.scansNames(rule));
        assertFalse(RouteScenarioWriter.scansNames(toggleRule()));
        String src = "corej/COREJ-SDTM-9974/COREJ-SDTM-9974-invalid-AE.cdt";
        Map<String, String> texts = Map.of(src,
                text("COREJ-SDTM-9974", "violation", "", RouteCoverageCensusTest.block("AE",
                        List.of("STUDYID", "USUBJID", "AETERM", "F"), "S | 1 | bad | f")));
        Written w = write(
                new Request("COREJ-SDTM-9974", Kind.COL, "C", State.PRESENT, src, null, null), rule,
                store(), texts);
        assertTrue(w.text().contains("col C type=Char"), w.text());
        assertFalse(w.text().contains("col E "), "no completion for a cursor rule: " + w.text());
    }


    /**
     * The state-vector check: the target must be realised and counting, every other subject in a
     * legitimate state and — a TOGGLE — in the source's state.
     */
    @Test
    void theStateVectorCheckNamesEveryDifference()
    {
        Route route = new Route("R-1", Kind.COL, "C", State.PRESENT, "C",
                RouteCoverageCensus.Demand.DEMANDED, RouteCoverageCensus.Coverage.UNCOVERED);
        Written w = new Written(Mode.TOGGLE, "R-1-route_present_C-AE.cdt", "corej", "", "",
                "corej/R-1/src-AE.cdt", "AE", "sdtmig-3-4", java.util.Set.of(), java.util.Set.of());
        String rel = "corej/R-1/R-1-route_present_C-AE.cdt";
        Cover target = new Cover("R-1", Kind.COL, "C", State.PRESENT, rel, "sdtmig-3-4", "AE",
                Legit.LEGIT, true, "noViolation");
        Cover xNow = new Cover("R-1", Kind.COL, "X", State.ABSENT, rel, "sdtmig-3-4", "AE",
                Legit.LEGIT, true, "noViolation");
        Cover xSource = new Cover("R-1", Kind.COL, "X", State.PRESENT, "corej/R-1/src-AE.cdt",
                "sdtmig-3-4", "AE", Legit.LEGIT, true, "noViolation");
        assertEquals(List.of(), RouteScenarioWriter.vectorProblems(
                route, w, List
                        .of(target,
                                new Cover("R-1", Kind.COL, "X", State.PRESENT, rel, "sdtmig-3-4",
                                        "AE", Legit.LEGIT, true, "noViolation")),
                List.of(xSource), rel));
        List<String> flipped = RouteScenarioWriter.vectorProblems(route, w, List.of(target, xNow),
                List.of(xSource), rel);
        assertTrue(flipped.stream().anyMatch(p -> p.contains("another subject changed state")),
                flipped.toString());
        Cover masked = new Cover("R-1", Kind.COL, "C", State.PRESENT, rel, "sdtmig-3-4", "AE",
                Legit.LEGIT, false, "noViolation");
        assertTrue(RouteScenarioWriter.vectorProblems(route, w, List.of(masked), List.of(), rel)
                .stream().anyMatch(p -> p.contains("is not realised live")));
        Cover illegit = new Cover("R-1", Kind.COL, "X", State.ABSENT, rel, "sdtmig-3-4", "AE",
                Legit.REQUIRED, true, "noViolation");
        assertTrue(RouteScenarioWriter
                .vectorProblems(route, w, List.of(target, illegit), List.of(), rel).stream()
                .anyMatch(p -> p.contains("illegitimate shape")));
    }


    /** The route clause names the source's pins as the plan's clause reads: n at rows r,…. */
    @Test
    void theRouteClauseSummarisesTheSourcePins()
    {
        assertEquals("2 at rows 2,3", RouteScenarioWriter.pinSummary("#expectViolationCount 2\n"
                + "#expectViolationAt row=2 ETCD=TRT01\n#expectViolationAt row=3 ETCD=REC\n"));
        assertEquals("1", RouteScenarioWriter.pinSummary("#expectViolationCount 1\n"));
        assertEquals("0", RouteScenarioWriter.pinSummary("#test X expect=noViolation domain=AE\n"));
    }


    /** Names: the subject's concrete spelling at the dataset; a wildcard's first expansion. */
    @Test
    void namesUseTheConcreteSpelling()
    {
        assertEquals("TRT01A", RouteScenarioWriter.concrete("TRTxxA"));
        assertEquals("TR01PG1", RouteScenarioWriter.concrete("TRxxPGy"));
        assertNull(RouteScenarioWriter.concrete("*FL"));
        Request req = new Request("R-1", Kind.DOT, "DM.ARMCD", State.ABSENT, null, null, null);
        RouteCoverageCensus.Subject dot = new RouteCoverageCensus.Subject("R-1", Kind.DOT,
                "DM.ARMCD", List.of("DM.ARMCD"), java.util.Set.of(), List.of());
        assertEquals("R-1-route_absent_DM_ARMCD-AE.cdt",
                RouteScenarioWriter.name(req, dot, List.of("DM.ARMCD"), "AE"));
        RouteCoverageCensus.Subject aon = new RouteCoverageCensus.Subject("R-1", Kind.AON,
                "STUDYID+DM.STUDYID", List.of("STUDYID", "DM.STUDYID"), java.util.Set.of(),
                List.of());
        assertEquals("R-1-route_present_aon_STUDYID-AE.cdt",
                RouteScenarioWriter.name(new Request("R-1", Kind.AON, "STUDYID+DM.STUDYID",
                        State.PRESENT, null, null, null), aon, List.of("STUDYID", "DM.STUDYID"),
                        "AE"));
    }


    /**
     * FOLD-RCW2b: a PRESENT drop of a block's only column keeps one unread filler column, in the
     * file and in its mutation alike, so the subject stays the one difference — and never a filler
     * a root, a binding, a wildcard or the gate names (the gate's verdict with and without it must
     * agree); a bare {@code *} subject has no unread filler at all.
     */
    @Test
    void aDropOfTheOnlyColumnKeepsAnUnreadFillerThatNeverMovesTheGate() throws IOException
    {
        String t = "#!RuleTest\n#test COREJ-SDTM-9958 expect=violation domain=AE\n" + LIB
                + "dataset AE\ncol C type=Char\n---\nx\ny\n---\n";
        Rule plain = RouteCoverageCensusTest.rule("COREJ-SDTM-9958", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not var_exists(\"C\")", "");
        RouteSensitivity.Filled f = RouteSensitivity.keepAColumn(t, plain, Kind.COL, List.of("C"),
                "AE");
        assertNull(f.failure(), f.toString());
        assertEquals("#!RuleTest\n#test COREJ-SDTM-9958 expect=violation domain=AE\n" + LIB
                + "dataset AE\ncol C type=Char\ncol ZZRCFILL type=Char\n---\nx | X\ny | X\n---\n",
                f.own());
        assertEquals("#!RuleTest\n#test COREJ-SDTM-9958 expect=violation domain=AE\n" + LIB
                + "dataset AE\ncol ZZRCFILL type=Char\n---\nX\nX\n---\n", f.mutated());
        assertTrue(RouteSensitivity
                .noColumn(Objects.requireNonNull(CdtText.drop(t, "AE", n -> n.equals("C"))), "AE"));
        Rule reads = RouteCoverageCensusTest.rule("COREJ-SDTM-9957", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "not var_exists(\"C\") and not empty(ZZRCFILL)", "");
        assertEquals(RouteSensitivity.Unmeasured.FILLER_READ,
                RouteSensitivity.keepAColumn(t, reads, Kind.COL, List.of("C"), "AE").failure(),
                "a filler the Check reads would be an added evaluation");
        Rule gate = RouteCoverageCensusTest.rule("COREJ-SDTM-9956", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    Any:\n    - \"C\"\n    - \"ZZRCFILL\"\n",
                "not var_exists(\"C\")", "");
        assertEquals(RouteSensitivity.Unmeasured.FILLER_READ,
                RouteSensitivity.keepAColumn(t, gate, Kind.COL, List.of("C"), "AE").failure(),
                "a filler the gate names would make it pass where the mutation alone fails");
        assertEquals(RouteSensitivity.Unmeasured.PAT_STAR,
                RouteSensitivity.keepAColumn(t, plain, Kind.PAT, List.of("*"), "AE").failure());
    }


    /**
     * CL-RCW2 M1-a / M3-a: an ABSENT subject is added with the constant, a distinct value per row,
     * blank and each literal the Check compares against (a {@code :N} entry numeric); a bare
     * {@code *} template's concrete columns are the stems whose {@code N} sibling the file has.
     */
    @Test
    void theAbsentVariantsAndTheStarStemsAreConcrete() throws IOException
    {
        String t = "#!RuleTest\n#test COREJ-SDTM-9953 expect=violation domain=AE\n" + LIB
                + "dataset AE\ncol AVISIT type=Char\ncol AVISITN type=Num\ncol STUDYID type=Char\n"
                + "---\nV1 | 1 | S\nV2 | 2 | S\n---\n";
        Rule ne = RouteCoverageCensusTest.rule("COREJ-SDTM-9953", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    All:\n    - \"AVISITN:N\"\n",
                "C != \"Y\" and AVISITN != 7", "");
        List<String> v = RouteSensitivity.absentVariants(t, ne, List.of("C"), "AE", "AE");
        assertEquals(4, v.size(), v.toString());
        assertTrue(v.get(0).contains("col C type=Char\n---\nV1 | 1 | S | X\nV2 | 2 | S | X\n"),
                v.get(0));
        assertTrue(v.get(1).contains("V1 | 1 | S | X1\nV2 | 2 | S | X2\n"), v.get(1));
        assertTrue(v.get(2).contains("V1 | 1 | S | \n"), v.get(2));
        assertTrue(v.get(3).contains("V1 | 1 | S | Y\n"), "the Check's literal: " + v.get(3));
        assertEquals(java.util.Set.of("AVISITN"), RouteSensitivity.numericNames(ne, "AE"));
        Rule star = RouteCoverageCensusTest.rule("COREJ-SDTM-9952", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "var_exists(\"*N\") and not var_exists(\"*\")", "");
        assertEquals(List.of("AVISIT"), RouteSensitivity.stems(t, "AE", star));
    }


    /**
     * CL2-RCW2 L1: a mutation that throws measures nothing — the report-only criteria are compared
     * on every variant that runs, as I8 is; I8-CONSTANT on the constant alone, so a thrown constant
     * leaves it unmeasured (NOT-RUN), never "unchanged".
     */
    @Test
    void l1_aThrownVariantMeasuresNothing()
    {
        Function<RouteSensitivity.Criterion, String> own = c -> "EXECUTED n=1";
        Function<RouteSensitivity.Criterion, String> moved = c -> "EXECUTED n=0";
        Function<RouteSensitivity.Criterion, String> same = c -> "EXECUTED n=1";
        Map<RouteSensitivity.Criterion, Boolean> thrownFirst = RouteSensitivity.compare(own,
                List.of(() -> null, () -> moved));
        assertEquals(
                Map.of(RouteSensitivity.Criterion.LENIENT, true, RouteSensitivity.Criterion.SUBJECT,
                        true, RouteSensitivity.Criterion.I8, true),
                thrownFirst, "I8-CONSTANT is unmeasured: its constant threw");
        assertEquals(RouteSensitivity.Verdict.NOT_RUN, RouteSensitivity.verdict(0,
                thrownFirst.get(RouteSensitivity.Criterion.I8_CONSTANT)));
        Map<RouteSensitivity.Criterion, Boolean> later = RouteSensitivity.compare(own,
                List.of(() -> same, () -> moved));
        assertEquals(true, later.get(RouteSensitivity.Criterion.LENIENT),
                "the report-only criteria see every variant, as I8 does");
        assertEquals(false, later.get(RouteSensitivity.Criterion.I8_CONSTANT));
        assertEquals(Map.of(), RouteSensitivity.compare(own, List.of(() -> null)),
                "nothing ran: nothing measured");
        assertEquals(RouteSensitivity.Verdict.INSENSITIVE_ONLY, RouteSensitivity.verdict(1, false));
        assertEquals(RouteSensitivity.Verdict.SENSITIVE, RouteSensitivity.verdict(2, true));
    }


    /**
     * CL2-RCW2 L3: an engine run that executed with an execution error is refused unless the
     * written file declares {@code executionError} (hand-built through the runner seam: the corpus
     * harness produced no EXECUTED ERRORED run for a written file).
     */
    @Test
    void l3_anUndeclaredExecutionErrorIsRefused() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9951", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner.EvalOutcome errored = new net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner.EvalOutcome(
                false, true, true, List.of(), 0, false, null, null);
        Refused r = assertThrows(Refused.class, () -> write(
                new Request("COREJ-SDTM-9951", Kind.COL, "C", State.PRESENT, null, null, null),
                rule, store(), Map.of(), (rl, s, rel) -> errored));
        assertTrue(r.getMessage().contains("an execution error the file does not declare"),
                r.getMessage());
    }


    /**
     * The sensitivity mutation (RouteSensitivity, RC-C11 / I8): PRESENT drops the members (a
     * wildcard name every column it matches, a qualified one in its block), ABSENT adds them
     * non-blank, a PAT ABSENT has no name to add; the slice of a reopened route.
     */
    @Test
    void theSensitivityMutationDropsPresentAndAddsAbsent()
    {
        String t = "#!RuleTest\n#test R-1 expect=noViolation domain=ADSL\ndataset ADSL\n"
                + "col TRT01A type=Char\ncol TRT02A type=Char\ncol AGE type=Num\n---\na | b | 1\n---\n"
                + "dataset DM\ncol ARMCD type=Char\n---\nA\n---\n";
        assertEquals("#!RuleTest\n#test R-1 expect=noViolation domain=ADSL\ndataset ADSL\n"
                + "col AGE type=Num\n---\n1\n---\ndataset DM\ncol ARMCD type=Char\n---\nA\n---\n",
                RouteSensitivity.mutate(t, Kind.PAT, List.of("TRTxxA"), State.PRESENT, "ADSL"));
        assertEquals("#!RuleTest\n#test R-1 expect=noViolation domain=ADSL\ndataset ADSL\n"
                + "col TRT01A type=Char\ncol TRT02A type=Char\ncol AGE type=Num\n---\na | b | 1\n---\n"
                + "dataset DM\n---\n\n---\n",
                RouteSensitivity.mutate(t, Kind.DOT, List.of("DM.ARMCD"), State.PRESENT, "ADSL"));
        String added = RouteSensitivity.mutate(t, Kind.COL, List.of("SEX"), State.ABSENT, "ADSL");
        assertNotNull(added);
        assertTrue(added.contains("col SEX type=Char\n---\na | b | 1 | X\n"), added);
        assertNull(RouteSensitivity.mutate(t, Kind.PAT, List.of("TRTxxP"), State.ABSENT, "ADSL"));
        assertNull(RouteSensitivity.mutate(t, Kind.COL, List.of("SEX"), State.PRESENT, "ADSL"),
                "nothing to drop");
        assertEquals("R1", RouteSensitivity.slice("R-1|COL|X|PRESENT"));
        assertEquals("R1", RouteSensitivity.slice("R-1|ANY|X|ABSENT"));
        assertEquals("LATER", RouteSensitivity.slice("R-1|COL|X|ABSENT"));
        assertEquals("NO-PRIMARY", RouteSensitivity.outcome(null, java.util.Set.of()));
    }


    /** The text edits keep every other byte: a quoted cell stays one cell, the . row stays. */
    @Test
    void theTextEditsKeepEveryOtherLine()
    {
        String t = "#!RuleTest\n#test R-1 expect=noViolation domain=AE\ndataset AE\n"
                + "col A type=Char\ncol B type=Char\n---\n\"x|y\" | b\n.\n# a comment\n---\n";
        String dropped = CdtText.drop(t, "AE", n -> n.equals("B"));
        assertNotNull(dropped);
        assertEquals("#!RuleTest\n#test R-1 expect=noViolation domain=AE\ndataset AE\n"
                + "col A type=Char\n---\n\"x|y\"\n.\n# a comment\n---\n", dropped);
        String added = CdtText.add(t, "AE", "col C type=Char", "c");
        assertEquals("#!RuleTest\n#test R-1 expect=noViolation domain=AE\ndataset AE\n"
                + "col A type=Char\ncol B type=Char\ncol C type=Char\n---\n\"x|y\" | b | c\n.\n"
                + "# a comment\n---\n", added);
        assertNull(CdtText.add(t, "AE", "col a type=Char", "c"), "already there");
        assertNull(CdtText.drop(t, "DM", n -> true), "no such block");
        assertEquals("AE", CdtText.primary(t));
        String set = CdtText.set(t, "AE", "B", "z", List.of(1));
        assertNotNull(set);
        assertTrue(set.contains("\"x|y\" | z\n"), set);
        assertNull(CdtText.set(t, "AE", "B", "z", List.of(3)), "row out of range");
    }
}
