package net.cumba.corej.core.census;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner;
import org.jspecify.annotations.Nullable;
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
        // the sensitivity pre-check (WR-FIX2 (bb)) has its own cases; these planted rules are
        // not built to fire
        return RouteScenarioWriter.write(aReq, in, r, texts, parse, RouteScenarioWriter.CORPUS,
                false);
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
                (t, f) -> RuleTestCdt.parse(t, f, null), aRunner, false);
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
        assertEquals(Set.of("ANY|P"), w2.mates());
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
        // AVAL defined for the stub AE: the gate adds only a name the target version defines
        StubStore withAval = store().dataset(SDTM, "AE", "Events", "AVAL", "Perm");
        Written w = write(
                new Request("COREJ-SDTM-9954", Kind.COL, "C", State.PRESENT, null, null, null),
                rule, withAval, Map.of());
        assertEquals(Mode.BUILD, w.mode());
        assertTrue(w.text().contains("col AVAL type=Num"),
                "typed as the gate demands: " + w.text());
        Refused r = assertThrows(Refused.class, () -> write(
                new Request("COREJ-SDTM-9954", Kind.COL, "C", State.PRESENT, null, null, null),
                rule, withAval, Map.of(), (rl, s, rel) -> null));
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
        assertEquals(Set.of("ANY|Q"), w.mates());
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
        assertEquals(Set.of(), w2.mates());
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
     * A rule that reads the variable cursor gets no completion: an added column is an evaluation
     * (plan B section 3 (d) 2, RC-C9; WR-FIX5 (vvv) restores it after WR-FIX4 (ooo) broke it).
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
                "corej/R-1/src-AE.cdt", "AE", "sdtmig-3-4", Set.of(), Set.of());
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
                "DM.ARMCD", List.of("DM.ARMCD"), Set.of(), List.of());
        assertEquals("R-1-route_absent_DM_ARMCD-AE.cdt",
                RouteScenarioWriter.name(req, dot, List.of("DM.ARMCD"), "AE"));
        RouteCoverageCensus.Subject aon = new RouteCoverageCensus.Subject("R-1", Kind.AON,
                "STUDYID+DM.STUDYID", List.of("STUDYID", "DM.STUDYID"), Set.of(), List.of());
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
        assertEquals(Set.of("AVISITN"), RouteSensitivity.numericNames(ne, "AE"));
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
        ScenarioRunner.EvalOutcome errored = new ScenarioRunner.EvalOutcome(false, true, true,
                List.of(), 0, false, null, null);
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
        assertEquals("NO-PRIMARY", RouteSensitivity.outcome(null, Set.of()));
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

    // ---- WR-FIX (round 2026-11-SA): the writer defects of the P4 batches
    // -------------------------

    /** An AE base of two subjects: a foreign block keyed to it must carry exactly 1 and 2. */
    private static final String TWO_SUBJECTS = "#library-ref standard=sdtmig version=3-4\n"
            + RouteCoverageCensusTest.block("AE", List.of("STUDYID", "USUBJID", "AETERM", "E", "F"),
                    "S | 1 | t | e | f", "S | 2 | t | e | f", "S | 2 | u | e | f");

    /** The writer over planted inputs at any packages and store. */
    private static Written writeAt(Request aReq,
            Map<String, Map<String, Map<String, Rule>>> aPackages, RouteCoverageCensus.Store aStore,
            Map<String, String> aTexts)
    {
        List<ScenarioIn> scenarios = new ArrayList<>();
        aTexts.forEach(
                (f, t) -> scenarios.add(new ScenarioIn("corej", f, RuleTestCdt.parse(t, f, null))));
        Inputs in = new Inputs(aPackages, scenarios, aStore, List.of());
        return RouteScenarioWriter.write(aReq, in, RouteCoverageCensus.run(in), aTexts::get,
                (t, f) -> RuleTestCdt.parse(t, f, null), RouteScenarioWriter.CORPUS, false);
    }


    /** A stub store serving data types ({@code DS.VAR} → type). */
    private static RouteCoverageCensus.Store typed(StubStore aStore, Map<String, String> aTypes)
    {
        return new RouteCoverageCensus.Store()
        {

            @Override
            public ReachClassifier.Library library(String aPackageName)
            {
                return aStore.library(aPackageName);
            }


            @Override
            public @Nullable List<String> adamRequired(String aPackageName, String aStructure)
            {
                return aStore.adamRequired(aPackageName, aStructure);
            }


            @Override
            public @Nullable String dataType(String aPackageName, String aDataset, String aVariable)
            {
                return aTypes.get(aDataset + "." + aVariable);
            }
        };
    }


    /** The cells of one column of a block, in row order. */
    private static List<String> column(String aText, String aBlock, String aColumn)
    {
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, aBlock);
        assertNotNull(b, aBlock + " block in " + aText);
        int i = CdtText.columns(lines, b).indexOf(aColumn);
        assertTrue(i >= 0, aColumn + " in " + aText);
        return b.rows().stream().map(r -> CdtText.cells(lines.get(r)).get(i)).toList();
    }


    private static Request build(String aRule, Kind aKind, String aSubject, State aState,
            List<RouteScenarioWriter.With> aWith, @Nullable String aPkg, @Nullable String aDataset,
            List<String> aBlocks, @Nullable String aDefine)
    {
        return new Request(aRule, aKind, aSubject, aState, null, null, null, aWith, aPkg, aDataset,
                null, aBlocks, aDefine);
    }


    /**
     * WR-FIX (a) — P4-9 run 1: a store-list BUILD filled DOMAIN with {@code X}, so the engine and
     * the census resolved {@code --Q} as {@code XQ} and the target was never realised. DOMAIN is
     * the dataset's domain code.
     */
    @Test
    void a_aBuildsDomainCellIsTheDomainCodeNeverX() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "DOMAIN", "Req", "AEQ", "Perm");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9940", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(--Q) and STUDYID == \"S\"",
                "");
        Written w = write(
                new Request("COREJ-SDTM-9940", Kind.COL, "--Q", State.PRESENT, null, null, null),
                rule, st, Map.of());
        assertEquals(Mode.BUILD, w.mode());
        assertEquals(List.of("AE", "AE"), column(w.text(), "AE", "DOMAIN"), w.text());
        assertTrue(w.text().contains("col AEQ type=Char"), w.text());
    }


    /**
     * WR-FIX (a) / (l): the domain code of a split is its parent's, an associated-persons code is
     * itself, a Model-named data set has none; RDOMAIN is the supplemental's parent, and a
     * relationship block relates the primary's domain.
     */
    @Test
    void a_l_theDomainCodesOfSplitsSupplementalsAndRelationships()
    {
        StubStore st = store().dataset(SDTM, "LB", "Findings", "STUDYID", "Req");
        Inputs in = new Inputs(Map.of(), List.of(), st, List.of());
        RouteCoverageCensus.Legitimacy legit = new RouteCoverageCensus.Legitimacy(in.store(),
                in.exceptions(), in.supplement());
        assertEquals("LB", RouteScenarioWriter.domainCode(legit, "sdtmig-3-4", "LBCH"));
        assertEquals("LB", RouteScenarioWriter.domainCode(legit, "sdtmig-3-4", "LB"));
        assertEquals("APMH", RouteScenarioWriter.domainCode(legit, "sdtmig-3-4", "APMH"));
        assertNull(RouteScenarioWriter.domainCode(legit, "sdtmig-3-4", "SUPPAE"));
        assertNull(RouteScenarioWriter.domainCode(legit, "sdtmig-3-4", "RELREC"));
        assertNull(RouteScenarioWriter.domainCode(legit, "adamig-1-3", "ADSL"));
        assertEquals("LB",
                RouteScenarioWriter.rdomainCode(legit, "sdtmig-3-4", "SUPPLBCH", null, null));
        assertEquals("APMH",
                RouteScenarioWriter.rdomainCode(legit, "sdtmig-3-4", "SQAPMH", null, null));
        assertEquals("LB",
                RouteScenarioWriter.rdomainCode(legit, "sdtmig-3-4", "RELREC", "LB", null));
        assertEquals("AE",
                RouteScenarioWriter.rdomainCode(legit, "sdtmig-3-4", "RELREC", null, "AE"));
        assertEquals("DM",
                RouteScenarioWriter.rdomainCode(legit, "sdtmig-3-4", "RELREC", null, null));
    }


    /**
     * WR-FIX (l) — P4-3 SEND-0314: a SUPP-- BUILD from the store list wrote RDOMAIN {@code X}, so
     * the engine's scope base read {@code SUPPX} and the rule never ran on {@code SUPPAE}.
     */
    @Test
    void l_aSupplementalBuildsRdomainIsItsParent() throws IOException
    {
        StubStore st = store().dataset(SDTM, "SUPPQUAL", "Relationship", "STUDYID", "Req",
                "RDOMAIN", "Req", "USUBJID", "Req", "IDVAR", "Exp", "IDVARVAL", "Exp", "QNAM",
                "Req", "QLABEL", "Req", "QVAL", "Req", "QORIG", "Req", "QEVAL", "Exp");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9947", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("SUPPAE"), "",
                "QVAL == \"bad\" and not empty(QEVAL)", "");
        Written w = write(
                new Request("COREJ-SDTM-9947", Kind.COL, "QEVAL", State.PRESENT, null, null, null),
                rule, st, Map.of());
        assertEquals(List.of("AE", "AE"), column(w.text(), "SUPPAE", "RDOMAIN"), w.text());
    }


    /**
     * WR-FIX (b) / (o): a BUILD declares co-subjects (plan 3 (d) 1, "the rest as the deriver
     * states") — the target C is live only while P is present, so without the declaration it is
     * refused; PRESENT and PRESENT-but-EMPTY are written, recorded and proved by the state check.
     */
    @Test
    void b_o_aBuildDeclaresCoSubjectsAndTheCheckProvesThem() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9941", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "var_exists(\"P\") and AETERM == \"bad\" and empty(C)", "");
        Refused masked = assertThrows(Refused.class, () -> write(
                new Request("COREJ-SDTM-9941", Kind.COL, "C", State.PRESENT, null, null, null),
                rule, store(), Map.of()));
        assertTrue(masked.getMessage().contains("is not realised live"), masked.getMessage());
        Written w = writeAt(build("COREJ-SDTM-9941", Kind.COL, "C", State.PRESENT,
                List.of(RouteScenarioWriter.With.parse("P=PRESENT")), null, null, List.of(), null),
                RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), store(), Map.of());
        assertEquals(Mode.BUILD, w.mode());
        assertEquals(List.of("X", "X"), column(w.text(), "AE", "P"));
        assertEquals(Map.of("COL|P", RouteScenarioWriter.Declared.PRESENT), w.declared());
        assertTrue(w.worksheet().contains("COL|P=PRESENT (declared)"), w.worksheet());
        Written empty = writeAt(build("COREJ-SDTM-9941", Kind.COL, "C", State.PRESENT,
                List.of(RouteScenarioWriter.With.parse("P=EMPTY")), null, null, List.of(), null),
                RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), store(), Map.of());
        assertEquals(List.of("", ""), column(empty.text(), "AE", "P"), empty.text());
        Refused none = assertThrows(Refused.class,
                () -> writeAt(
                        build("COREJ-SDTM-9941", Kind.COL, "C", State.PRESENT,
                                List.of(RouteScenarioWriter.With.parse("NOPE=PRESENT")), null, null,
                                List.of(), null),
                        RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), store(),
                        Map.of()));
        assertTrue(none.getMessage().contains("no route subject"), none.getMessage());
        assertTrue(
                RouteScenarioWriter
                        .declaredProblems("R-1",
                                new Written(Mode.BUILD, "n", "corej", "", "", null, "AE",
                                        "sdtmig-3-4", Set.of(), Set.of(),
                                        Map.of("COL|P", RouteScenarioWriter.Declared.EMPTY),
                                        Map.of(), List.of()),
                                List.of(new Cover("R-1", Kind.COL, "P", State.PRESENT, "f",
                                        "sdtmig-3-4", "AE", Legit.LEGIT, true, "noViolation")),
                                k -> false, k -> false)
                        .stream().anyMatch(p -> p.contains("non-blank cell")),
                "a declared EMPTY whose cells are filled is refused (review finding 3)");
        // WR-FIX2 (aa), coordinator: only the TARGET must be live; a declared co-subject that the
        // Check masks (var_exists(A) and not var_exists(B)) is realised and legitimate, not refused
        assertEquals(List.of(),
                RouteScenarioWriter.declaredProblems("R-1", new Written(Mode.BUILD, "n", "corej",
                        "", "", null, "AE", "sdtmig-3-4", Set.of(), Set.of(),
                        Map.of("COL|P", RouteScenarioWriter.Declared.PRESENT), Map.of(), List.of()),
                        List.of(new Cover("R-1", Kind.COL, "P", State.PRESENT, "f", "sdtmig-3-4",
                                "AE", Legit.LEGIT, false, "noViolation")),
                        k -> false, k -> true));
        assertTrue(RouteScenarioWriter
                .declaredProblems("R-1", new Written(Mode.BUILD, "n", "corej", "", "", null, "AE",
                        "sdtmig-3-4", Set.of(), Set.of(),
                        Map.of("COL|P", RouteScenarioWriter.Declared.PRESENT), Map.of(), List.of()),
                        List.of(new Cover("R-1", Kind.COL, "P", State.PRESENT, "f", "sdtmig-3-4",
                                "AE", Legit.UNDEFINED, true, "noViolation")),
                        k -> false, k -> true)
                .stream().anyMatch(p -> p.contains("illegitimate")), "legitimacy is still proved");
    }


    /**
     * WR-FIX (c) / (i): a BUILD keeps the base's own {@code #library-ref} (re-set to the target
     * version; the parser refused it beside a second {@code #library} line) and drops the columns
     * of a base of ANOTHER version that the target does not define, listed; an exact-version base
     * is kept as printed.
     */
    @Test
    void c_i_aBaseKeepsItsLibraryRefAndAnOtherVersionBaseLosesItsUndefinedColumns()
        throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9942", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        String body = RouteCoverageCensusTest.block("AE",
                List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "WWW"), "S | 1 | t | e | f | w");
        Written other = write(
                new Request("COREJ-SDTM-9942", Kind.COL, "C", State.PRESENT, null,
                        "#library-ref standard=sdtmig version=3-2\n#runLevel Info\n" + body, null),
                rule, store(), Map.of());
        assertTrue(other.text().contains("#library-ref standard=sdtmig version=3-4\n"),
                other.text());
        assertTrue(other.text().contains("#runLevel Info"), other.text());
        assertFalse(other.text().contains("#library standard"), other.text());
        assertFalse(other.text().contains("col WWW "), other.text());
        assertEquals(List.of("AE.WWW"), other.dropped());
        assertTrue(other.worksheet().contains("AE.WWW"), other.worksheet());
        Written exact = write(
                new Request("COREJ-SDTM-9942", Kind.COL, "C", State.PRESENT, null,
                        "#library-ref standard=sdtmig version=3-4\n" + body, null),
                rule, store(), Map.of());
        assertTrue(exact.text().contains("col WWW "), "kept as printed: " + exact.text());
        assertEquals(List.of(), exact.dropped());
    }


    /**
     * WR-FIX (d) — P4-1 COREJ-ADAM-0650: the gate check expands a wildcard {@code All} entry
     * ({@code AyIND}) as the engine's gate does; (j) — P4-3 COREJ-SDTM-5622: on an
     * associated-persons dataset {@code --DY} is the parent's {@code MHDY} (APID present).
     */
    @Test
    void d_j_theGateCheckExpandsWildcardsAndResolvesAnApDatasetsPrefix() throws IOException
    {
        Rule y = RouteCoverageCensusTest.rule("COREJ-SDTM-9943", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    All:\n    - \"AyIND\"\n", "not empty(C)", "");
        String t = "#!RuleTest\n#test COREJ-SDTM-9943 expect=noViolation domain=AE\ndataset AE\n"
                + "col A1IND type=Char\ncol C type=Char\n---\nx | y\n---\n";
        assertNull(RouteScenarioWriter.gateProblem(y, t, "AE"));
        assertEquals("N", MessageTokenCensus.requirements(RouteCoverageCensus.gateTree(y),
                Set.of("C"), "AE"));
        Rule ap = RouteCoverageCensusTest.rule("COREJ-SDTM-9944", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("APMH"),
                "Requirements:\n  Variables:\n    Any:\n    - \"--DY\"\n    - \"VISITNUM\"\n",
                "not empty(C)", "");
        assertEquals("Y", MessageTokenCensus.requirements(RouteCoverageCensus.gateTree(ap),
                Set.of("APID", "MHDY"), "APMH"));
        assertEquals(
                "N", MessageTokenCensus.requirements(RouteCoverageCensus.gateTree(ap),
                        Set.of("MHDY"), "APMH"),
                "without APID the engine keeps APMH as the prefix");
    }


    /**
     * WR-FIX (e) — P4-1 COREJ-CDASH-2202: a BUILD without a base writes the library header the
     * rule's executing sources use ({@code #library-ref}: the store library bound), never a
     * hermetic {@code #library} line of its own.
     */
    @Test
    void e_aBuildWritesTheHeaderFormOfTheRulesSources() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9945", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        String src = "corej/COREJ-SDTM-9945/COREJ-SDTM-9945-a-AE.cdt";
        Map<String, String> texts = Map.of(src,
                "#!RuleTest\n#test COREJ-SDTM-9945 expect=noViolation domain=AE\n"
                        + "#library-ref standard=sdtmig version=3-4\n"
                        + RouteCoverageCensusTest.block("AE",
                                List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "C"),
                                "S | 1 | t | e | f | c"));
        Written w = write(
                new Request("COREJ-SDTM-9945", Kind.COL, "C", State.ABSENT, null, null, null), rule,
                store(), texts);
        assertEquals(Mode.TOGGLE, w.mode(), "the other state's source: a TOGGLE keeps its header");
        Rule two = RouteCoverageCensusTest.rule("COREJ-SDTM-9945", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        Written b = write(
                new Request("COREJ-SDTM-9945", Kind.COL, "C", State.PRESENT, null, null, null), two,
                store(), texts);
        assertEquals(Mode.BUILD, b.mode());
        assertTrue(b.text().contains("#library-ref standard=sdtmig version=3-4\n"), b.text());
        assertFalse(b.text().contains("#library standard"), b.text());
    }


    /**
     * WR-FIX (n) — P4-7: the package key is split before its version, never at its first hyphen,
     * and spelled as each directive spells it in the corpus ({@code #library-ref standard=sendig
     * version=dart-1-1}, {@code #library standard=sendig-dart version=1-1}); the old BUILD wrote
     * {@code #library standard=sendig version=dart-1-1}, a spelling no corpus file uses.
     */
    @Test
    void n_aBuildsHeaderSplitsThePackageKeyBeforeItsVersion() throws IOException
    {
        assertEquals(List.of("sendig-dart", "1-1"),
                List.of(RouteScenarioWriter.standardVersion("sendig-dart-1-1")));
        assertEquals(List.of("sdtmig", "3-1-2"),
                List.of(RouteScenarioWriter.standardVersion("sdtmig-3-1-2")));
        StubStore st = new StubStore().dataset("SENDIG-DART 1.1", "DM", "Special Purpose",
                "STUDYID", "Req", "USUBJID", "Req", "C", "Perm");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SEND-9948", "SENDIG-DART", "1.1",
                RouteCoverageCensusTest.domains("DM"), "", "not empty(C) and STUDYID == \"S\"", "");
        Written w = writeAt(
                new Request("COREJ-SEND-9948", Kind.COL, "C", State.PRESENT, null, null, null),
                RouteCoverageCensusTest.packages("corej", "sendig-dart-1-1", rule), st, Map.of());
        assertTrue(w.text().contains("#library-ref standard=sendig version=dart-1-1\n"), w.text());
        assertEquals("#library standard=sendig-dart version=1-1",
                RouteScenarioWriter.libraryLine("sendig-dart-1-1", false));
        assertEquals("sendig-dart-1-1", RouteScenarioWriter.packageKeyOf("sendig", "dart-1-1"));
    }


    /**
     * WR-FIX (f) — P4-1: added and completed cells are typed by the store's data type at the target
     * version (Num {@code 1}, an ISO date, a flag {@code Y}, else {@code X}).
     */
    @Test
    void f_addedAndCompletedCellsAreTypedByTheStore() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "AESEQ", "Req", "AESTDTC", "Exp",
                "AEOFL", "Exp");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9949", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        Written w = writeAt(
                new Request("COREJ-SDTM-9949", Kind.COL, "C", State.PRESENT, null, null, null),
                RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule),
                typed(st, Map.of("AE.AESEQ", "Num", "AE.AESTDTC", "Char", "AE.AEOFL", "Char")),
                Map.of());
        assertTrue(w.text().contains("col AESEQ type=Num"), w.text());
        assertEquals(List.of("1", "2"), column(w.text(), "AE", "AESEQ"),
                "numbered per subject (WR-FIX2 (gg))");
        assertEquals(List.of("2020-01-01", "2020-01-01"), column(w.text(), "AE", "AESTDTC"));
        assertEquals(List.of("Y", "Y"), column(w.text(), "AE", "AEOFL"));
        assertEquals(List.of("X", "X"), column(w.text(), "AE", "E"));
    }


    /**
     * WR-FIX (g) — P4-4 COREJ-SEND-3926: an All_Or_None PRESENT on a foreign dataset adds that
     * dataset's block (completed from the store here: no base directory), its USUBJID carrying the
     * primary's subjects so the join is live.
     */
    @Test
    void g_aForeignAonPresentAddsTheForeignBlockKeyedToThePrimary() throws IOException
    {
        StubStore st = store().dataset(SDTM, "PM", "Findings", "STUDYID", "Req", "USUBJID", "Req",
                "PMTESTCD", "Req", "PMSPID", "Perm");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9946", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    All_Or_None:\n    - - \"PM.USUBJID\"\n"
                        + "      - \"PM.PMSPID\"\n",
                "AETERM == \"bad\"", "");
        Written w = write(new Request("COREJ-SDTM-9946", Kind.AON, "PM.USUBJID+PM.PMSPID",
                State.PRESENT, null, TWO_SUBJECTS, null), rule, st, Map.of());
        assertEquals(List.of("1", "2"), column(w.text(), "PM", "USUBJID"), w.text());
        assertTrue(w.text().contains("col PMSPID type=Char"), w.text());
        assertTrue(w.text().contains("col PMTESTCD type=Char"), "completed: " + w.text());
    }


    /**
     * WR-FIX (h) — P4-4 COREJ-SEND-3027: a BUILD carries a Define-XML of the target version —
     * generated with the key sequence given, run through the engine beside the file; a fixture of
     * another version is refused, never grafted on.
     */
    @Test
    void h_aBuildCarriesADefineXmlOfTheTargetVersionOnly() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9939", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        Written w = writeAt(
                build("COREJ-SDTM-9939", Kind.COL, "C", State.PRESENT, List.of(), null, null,
                        List.of(), "generate:STUDYID,USUBJID,AETERM"),
                RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), store(), Map.of());
        assertEquals(1, w.sidecars().size());
        String file = w.sidecars().keySet().iterator().next();
        assertTrue(w.text().contains("#define-xml " + file + "\n"), w.text());
        String xml = w.sidecars().get(file);
        assertTrue(xml.contains("StandardName=\"SDTMIG\" StandardVersion=\"3.4\""), xml);
        assertTrue(
                xml.contains("IT.AE.AETERM\" OrderNumber=\"3\" Mandatory=\"No\" KeySequence=\"3\""),
                xml);
        java.nio.file.Path other = java.nio.file.Files.createTempFile("wrfix-", ".xml");
        try
        {
            java.nio.file.Files.writeString(other,
                    xml.replace("StandardVersion=\"3.4\"", "StandardVersion=\"3.2\""));
            Refused r = assertThrows(Refused.class,
                    () -> writeAt(
                            build("COREJ-SDTM-9939", Kind.COL, "C", State.PRESENT, List.of(), null,
                                    null, List.of(), other.toString()),
                            RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), store(),
                            Map.of()));
            assertTrue(r.getMessage().contains("never grafted on"), r.getMessage());
        }
        finally
        {
            java.nio.file.Files.deleteIfExists(other);
        }
    }


    /**
     * WR-FIX (k) — P4-3 COREJ-SDTM-7159: a BUILD names the subject's concrete spelling at the
     * FILE's dataset (the base's CE), never at the dataset the demand placed it on (AE).
     */
    @Test
    void k_aBuildIsNamedAtTheFilesDataset() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "AEDTC", "Perm").dataset(SDTM, "CE",
                "Events", "STUDYID", "Req", "USUBJID", "Req", "CETERM", "Req", "CEDTC", "Perm");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9938", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE", "CE"), "",
                "not empty(--DTC) and STUDYID == \"S\"", "");
        Written w = write(new Request("COREJ-SDTM-9938", Kind.COL, "--DTC", State.ABSENT, null,
                RouteCoverageCensusTest.block("CE", List.of("STUDYID", "USUBJID", "CETERM"),
                        "S | 1 | t"),
                null), rule, st, Map.of());
        assertEquals("COREJ-SDTM-9938-route_absent_CEDTC-CE.cdt", w.name());
    }


    /**
     * WR-FIX (p) — P4-6: the gate completion adds only a name the target version defines; an
     * undefined {@code All} name is a refusal, not an added column.
     */
    @Test
    void p_theGateNeverAddsAnUndefinedColumn() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9937", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    All:\n    - \"WWW\"\n",
                "not empty(C) and STUDYID == \"S\"", "");
        Refused r = assertThrows(Refused.class,
                () -> write(
                        new Request("COREJ-SDTM-9937", Kind.COL, "C", State.PRESENT, null, null,
                                null),
                        rule, store(), Map.of(),
                        (rl, s, rel) -> new ScenarioRunner.EvalOutcome(false, true, false,
                                List.of(), 0, false, null, null)));
        assertTrue(r.getMessage().contains("All name WWW is not defined"), r.getMessage());
    }


    /**
     * WR-FIX (q) — P4-5 CDISC-AD0353: a BUILD realises a wildcard {@code All} name at its first
     * expansion ({@code AyIND} → {@code A1IND}); before, it was skipped and the gate unmet.
     */
    @Test
    void q_aBuildRealisesAWildcardGateNameConcretely() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "A1IND", "Perm");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9936", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    All:\n    - \"AyIND\"\n",
                "not empty(C) and STUDYID == \"S\"", "");
        Written w = write(
                new Request("COREJ-SDTM-9936", Kind.COL, "C", State.PRESENT, null, null, null),
                rule, st, Map.of());
        assertTrue(w.text().contains("col A1IND type=Char"), w.text());
    }


    /**
     * WR-FIX (s) — P4-8 PMDA-SD1017: a BUILD may name its package (one the rule binds) and its
     * dataset, and add a foreign block keyed to the primary.
     */
    @Test
    void s_aBuildNamesItsPackageDatasetAndBlocks() throws IOException
    {
        StubStore st = store().dataset("SDTMIG 3.2", "AE", "Events", "STUDYID", "Req", "USUBJID",
                "Req", "AETERM", "Req", "C", "Perm").dataset(SDTM, "DM", "Special Purpose",
                        "STUDYID", "Req", "USUBJID", "Req", "ARMCD", "Req");
        st.dataset("SDTMIG 3.2", "DM", "Special Purpose", "STUDYID", "Req", "USUBJID", "Req",
                "ARMCD", "Req");
        String id = "COREJ-SDTM-9935";
        Rule r34 = RouteCoverageCensusTest.rule(id, "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        Rule r32 = RouteCoverageCensusTest.rule(id, "SDTMIG", "3.2",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        Map<String, Map<String, Map<String, Rule>>> packages = new TreeMap<>();
        Map<String, Map<String, Rule>> pk = new TreeMap<>();
        pk.put("sdtmig-3-4", Map.of(id, r34));
        pk.put("sdtmig-3-2", Map.of(id, r32));
        packages.put("corej", pk);
        Written w = writeAt(build(id, Kind.COL, "C", State.PRESENT, List.of(), "sdtmig-3-2", "AE",
                List.of("DM"), null), packages, st, Map.of());
        assertEquals("sdtmig-3-2", w.pkgKey());
        assertTrue(w.text().contains(" standard=sdtmig version=3-2\n"), w.text());
        assertEquals(column(w.text(), "AE", "USUBJID").stream().distinct().toList(),
                column(w.text(), "DM", "USUBJID"), w.text());
        Written two = writeAt(new Request(id, Kind.COL, "C", State.PRESENT, null,
                TWO_SUBJECTS.replace("version=3-4", "version=3-2"), null, List.of(), "sdtmig-3-2",
                null, null, List.of("DM"), null), packages, st, Map.of());
        assertEquals(List.of("1", "2"), column(two.text(), "DM", "USUBJID"), two.text());
        Refused unbound = assertThrows(Refused.class,
                () -> writeAt(build(id, Kind.COL, "C", State.PRESENT, List.of(), "sdtmig-3-3", "AE",
                        List.of(), null), packages, st, Map.of()));
        assertTrue(unbound.getMessage().contains("not in package sdtmig-3-3"),
                unbound.getMessage());
    }


    /**
     * WR-FIX (g) — P4-4 COREJ-SEND-3926 / P4-8 PMDA-SD1017: a qualified name the gate guarantees
     * ({@code EX.USUBJID}) adds its block, keyed to the primary; before, the BUILD wrote the
     * primary alone and the engine skipped ("dataset EX not available").
     */
    @Test
    void g_aQualifiedGateNameAddsItsBlock() throws IOException
    {
        StubStore st = store().dataset(SDTM, "EX", "Interventions", "STUDYID", "Req", "USUBJID",
                "Req", "EXTRT", "Req", "EXSTDTC", "Exp");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9934", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    All:\n    - \"EX.USUBJID\"\n    - \"EX.EXSTDTC\"\n",
                "not empty(C) and STUDYID == \"S\"", "");
        Written w = write(new Request("COREJ-SDTM-9934", Kind.COL, "C", State.PRESENT, null,
                TWO_SUBJECTS, null), rule, st, Map.of());
        assertEquals(List.of("1", "2"), column(w.text(), "EX", "USUBJID"), w.text());
        assertTrue(w.text().contains("col EXSTDTC type=Char"), w.text());
    }


    /**
     * Review of WR-FIX, finding 1: a store-list BUILD holds only its seed column until completion,
     * so a foreign block taken from a base was keyed to nothing and kept the base's own subjects.
     * The primary's key columns now come first, and the block carries the primary's subjects.
     */
    @Test
    void g_aForeignBaseBlockIsKeyedToTheStoreListPrimary() throws IOException
    {
        StubStore st = store().dataset(SDTM, "DM", "Special Purpose", "STUDYID", "Req", "USUBJID",
                "Req", "ARMCD", "Req");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9933", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        java.nio.file.Path bases = java.nio.file.Files.createTempDirectory("wrfix-bases-");
        try
        {
            java.nio.file.Files.writeString(bases.resolve("DM-3.4.body"),
                    "#library-ref standard=sdtmig version=3-4\n" + RouteCoverageCensusTest.block(
                            "DM", List.of("STUDYID", "USUBJID", "ARMCD"), "IG | 01-701 | A"));
            Written w = writeAt(
                    new Request("COREJ-SDTM-9933", Kind.COL, "C", State.PRESENT, null, null, null,
                            List.of(), null, null, bases, List.of("DM"), null),
                    RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), st, Map.of());
            assertEquals(column(w.text(), "AE", "USUBJID").stream().distinct().toList(),
                    column(w.text(), "DM", "USUBJID"), w.text());
            assertFalse(column(w.text(), "DM", "USUBJID").contains("01-701"), w.text());
            assertEquals(List.of("A"), column(w.text(), "DM", "ARMCD"), "the base's cells kept");
            assertTrue(w.worksheet().contains("DM from base DM-3.4.body, keys [STUDYID, USUBJID]"),
                    w.worksheet());
        }
        finally
        {
            try (var walk = java.nio.file.Files.walk(bases))
            {
                for (java.nio.file.Path f : walk.sorted(java.util.Comparator.reverseOrder())
                        .toList())
                {
                    java.nio.file.Files.deleteIfExists(f);
                }
            }
        }
    }

    // ---- WR-FIX2: repeated rows, ISO durations, set cells, multi-block drops -------------------


    /** A BUILD request carrying WR-FIX2 edits. */
    private static Request edited(String aRule, Kind aKind, String aSubject, State aState,
            @Nullable String aBase, List<RouteScenarioWriter.With> aWith, List<String> aBlocks,
            RouteScenarioWriter.Edits aEdits)
    {
        return new Request(aRule, aKind, aSubject, aState, null, aBase, null, aWith, null, null,
                null, aBlocks, null, aEdits);
    }


    private static RouteScenarioWriter.Edits edits(List<String> aRepeats, List<String> aAddRows,
            List<String> aSets, List<String> aCt)
    {
        return new RouteScenarioWriter.Edits(aRepeats, aAddRows, aSets, aCt);
    }

    /** An AE base with a sequence and two subjects. */
    private static final String SEQ_BASE = "#library-ref standard=sdtmig version=3-4\n"
            + RouteCoverageCensusTest.block("AE",
                    List.of("STUDYID", "USUBJID", "AESEQ", "AETERM", "E", "F"),
                    "S | 1 | 1 | t | e | f", "S | 2 | 1 | u | e | f");

    /**
     * WR-FIX2 (t) - P4-2 1137 / 2141 / 2283, P4-6's uniqueness routes: a repeated base row shares
     * the rule's other keys (verbatim copy, the dataset's own --SEQ renumbered), so a
     * {@code not is_unique_set} rule's subject can be decisive; the state check runs on the result.
     */
    @Test
    void t_aRepeatedRowSharesTheOtherKeys() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "AESEQ", "Req");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9932", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "not empty(C) and not is_unique_set([USUBJID, AETERM])", "");
        Written w = writeAt(
                edited("COREJ-SDTM-9932", Kind.COL, "C", State.PRESENT, SEQ_BASE, List.of(),
                        List.of(), edits(List.of("1:2"), List.of(), List.of(), List.of())),
                RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), st, Map.of());
        assertEquals(List.of("1", "1", "1", "2"), column(w.text(), "AE", "USUBJID"), w.text());
        assertEquals(List.of("t", "t", "t", "u"), column(w.text(), "AE", "AETERM"));
        assertEquals(List.of("1", "2", "3", "1"), column(w.text(), "AE", "AESEQ"),
                "the copies' AESEQ renumbered past the block's highest");
        assertTrue(w.worksheet().contains("repeated AE row 1 x2"), w.worksheet());
        Refused r = assertThrows(Refused.class,
                () -> writeAt(
                        edited("COREJ-SDTM-9932", Kind.COL, "C", State.PRESENT, SEQ_BASE, List.of(),
                                List.of(), edits(List.of("3"), List.of(), List.of(), List.of())),
                        RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), st,
                        Map.of()));
        assertTrue(r.getMessage().contains("has 2 data rows"), r.getMessage());
    }


    /**
     * WR-FIX2 (u) - P4-2 0577 CEELTM: ISO 8601 durations and times get a value of the IG's format,
     * never the filler X (an X duration makes the leaf unevaluable).
     */
    @Test
    void u_durationsAndTimesAreTypedByTheIgFormat() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "AEELTM", "Exp", "AEDUR", "Exp",
                "AEEVLINT", "Exp", "AESTTIM", "Exp");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9931", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        Written w = write(
                new Request("COREJ-SDTM-9931", Kind.COL, "C", State.PRESENT, null, null, null),
                rule, st, Map.of());
        assertEquals(List.of("PT1H", "PT1H"), column(w.text(), "AE", "AEELTM"), w.text());
        assertEquals(List.of("P1D", "P1D"), column(w.text(), "AE", "AEDUR"));
        assertEquals(List.of("-P1D", "-P1D"), column(w.text(), "AE", "AEEVLINT"));
        assertEquals(List.of("10:00", "10:00"), column(w.text(), "AE", "AESTTIM"));
    }


    /** A typed stub store that also serves one codelist (AE.AEPRESP: NY, terms Y / N). */
    private static RouteCoverageCensus.Store codelisted(StubStore aStore)
    {
        RouteCoverageCensus.Store base = typed(aStore, Map.of());
        return new RouteCoverageCensus.Store()
        {

            @Override
            public ReachClassifier.Library library(String aPackageName)
            {
                return base.library(aPackageName);
            }


            @Override
            public @Nullable List<String> adamRequired(String aPackageName, String aStructure)
            {
                return base.adamRequired(aPackageName, aStructure);
            }


            @Override
            public @Nullable Map<String, Set<String>> codelistTerms(String aPackageName,
                    String aDataset, String aVariable, List<String> aCtPackages)
            {
                return "AEPRESP".equals(aVariable)
                        ? Map.of("C66742", aCtPackages.isEmpty() ? Set.of() : Set.of("Y", "N"))
                        : Map.of();
            }
        };
    }


    /**
     * WR-FIX2 (v) / (x) / (y) - P4-6 CG0404 (CEPRESP filler X), P4-8 SD0065 (a keyed SV block),
     * AD0221 & co. (one constant value): --set gives a non-target cell, per row or every row, on
     * the primary or a block; a codelisted column takes a term of the bound CT only; the target and
     * a missing route column are refused; --add-row copies row 1 with the given cells.
     */
    @Test
    void v_x_y_setCellsAndAddRows() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "AEPRESP", "Perm", "AESEQ", "Req")
                .dataset(SDTM, "DM", "Special Purpose", "STUDYID", "Req", "USUBJID", "Req", "ARMCD",
                        "Req");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9930", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "var_exists(\"P\") and AETERM == \"bad\" and empty(C)", "");
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        List<RouteScenarioWriter.With> withP = List.of(RouteScenarioWriter.With.parse("P=PRESENT"));
        String ct = "sdtmct-2025-03-28";
        Written w = writeAt(edited("COREJ-SDTM-9930", Kind.COL, "C", State.PRESENT, SEQ_BASE, withP,
                List.of("DM"),
                edits(List.of(), List.of("AE:AETERM=bad"),
                        List.of("AEPRESP=Y", "P@1=a", "P@2=b", "DM.ARMCD@2=B"), List.of(ct))),
                pk, codelisted(st), Map.of());
        assertEquals(List.of("Y", "Y", "Y"), column(w.text(), "AE", "AEPRESP"), w.text());
        assertEquals(List.of("a", "b", "X"), column(w.text(), "AE", "P"),
                "a declared co-subject's values vary per row, its state stays PRESENT");
        assertEquals(List.of("t", "u", "bad"), column(w.text(), "AE", "AETERM"));
        assertEquals(List.of("1", "1", "2"), column(w.text(), "AE", "AESEQ"),
                "the added row's AESEQ renumbered");
        assertEquals("B", column(w.text(), "DM", "ARMCD").get(1), w.text());
        assertTrue(w.text().contains(" ct=" + ct), "the CT is bound in the header: " + w.text());
        assertTrue(w.worksheet().contains("set AE.AEPRESP (every row) = \"Y\""), w.worksheet());
        for (String[] bad : new String[][]
        {
                {
                        "AEPRESP=MAYBE", ct, "is no term of"
                },
                {
                        "AEPRESP=Y", "", "bind a CT package"
                },
                {
                        "ZZQ=x", ct, "is not defined for AE"
                }
        })
        {
            List<String> cts = bad[1].isEmpty() ? List.of() : List.of(bad[1]);
            Refused r = assertThrows(Refused.class,
                    () -> writeAt(
                            edited("COREJ-SDTM-9930", Kind.COL, "C", State.PRESENT, SEQ_BASE, withP,
                                    List.of(), edits(List.of(), List.of(), List.of(bad[0]), cts)),
                            pk, codelisted(st), Map.of()));
            assertTrue(r.getMessage().contains(bad[2]), bad[0] + ": " + r.getMessage());
        }
    }


    /**
     * WR-FIX2 (w) / (z) - P4-6 CG0549 on LB-3.4 (Index 62 of 62), P4-8 / P4-9 on AE-3.4 at
     * sdtmig-3-1-2 (Index 43 of 41): a base of another version with several blocks drops the
     * undefined columns of each without indexing past the text; and an EMPTY declaration on a
     * column the base carries blanks it (it was refused as "carries a non-blank cell").
     */
    @Test
    void w_z_anOtherVersionBaseWithBlocksDropsEachAndEmptyBlanksABaseColumn() throws IOException
    {
        StubStore st = store().dataset(SDTM, "DM", "Special Purpose", "STUDYID", "Req", "USUBJID",
                "Req", "ARMCD", "Req");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9929", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "var_exists(\"P\") and AETERM == \"bad\" and empty(C)", "");
        String base = "#library-ref standard=sdtmig version=3-2\n"
                + RouteCoverageCensusTest.block("AE",
                        List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "WWW", "P"),
                        "S | 1 | t | e | f | w | p", "S | 2 | t | e | f | w | p")
                + RouteCoverageCensusTest.block("DM", List.of("STUDYID", "USUBJID", "ARMCD", "VVV"),
                        "S | 1 | A | v", "S | 2 | B | v");
        Written w = writeAt(
                edited("COREJ-SDTM-9929", Kind.COL, "C", State.PRESENT, base,
                        List.of(RouteScenarioWriter.With.parse("P=EMPTY")), List.of(),
                        edits(List.of(), List.of(), List.of(), List.of())),
                RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), st, Map.of());
        assertEquals(List.of("AE.WWW", "DM.VVV"), w.dropped(), w.text());
        assertEquals(List.of("", ""), column(w.text(), "AE", "P"), w.text());
    }


    /**
     * A planted engine run: the first n calls answer {@code aFirst}, every later one
     * {@code aLater}.
     */
    private static RouteScenarioWriter.Runner planted(int aFirst, ScenarioRunner.EvalOutcome aOwn,
            ScenarioRunner.EvalOutcome aLater)
    {
        int[] calls =
        {
                0
        };
        return (rl, sc, rel) -> calls[0]++ < aFirst ? aOwn : aLater;
    }


    /**
     * WR-FIX2 (bb), coordinator 08:36:21Z: a PRESENT file passes the sensitivity pre-check only
     * when some candidate mutation changes the run's I8 outcome, else NO-SENSITIVITY; only the
     * boolean leaves the writer - no finding, count or row is printed, stored or returned.
     */
    @Test
    // System.out / System.err are saved and restored, never closed
    @SuppressWarnings("PMD.CloseResource")
    void bb_thePreCheckRefusesAnInsensitiveFileAndLeaksNoFinding() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9928", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        ScenarioRunner.EvalOutcome quiet = new ScenarioRunner.EvalOutcome(false, true, false,
                List.of(), 0, false, null, null);
        net.cumba.corej.core.exec.Violation found = new net.cumba.corej.core.exec.Violation(4711,
                Map.of());
        ScenarioRunner.EvalOutcome fires = new ScenarioRunner.EvalOutcome(true, true, false,
                List.of(found), 1, false, null, null);
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        Request req = acceptingStudyid("COREJ-SDTM-9928");
        java.io.PrintStream out = System.out;
        java.io.PrintStream err = System.err;
        java.io.ByteArrayOutputStream seen = new java.io.ByteArrayOutputStream();
        Written w;
        Refused r;
        try (java.io.PrintStream capture = new java.io.PrintStream(seen, true,
                java.nio.charset.StandardCharsets.UTF_8))
        {
            System.setOut(capture);
            System.setErr(capture);
            Inputs in = new Inputs(pk, List.of(), store(), List.of());
            Result census = RouteCoverageCensus.run(in);
            // the state check's run and the pre-check's own run answer quiet, the mutation fires
            w = RouteScenarioWriter.write(req, in, census, Map.<String, String> of()::get,
                    (t, f) -> RuleTestCdt.parse(t, f, null), planted(2, quiet, fires), true);
            r = assertThrows(Refused.class,
                    () -> RouteScenarioWriter.write(req, in, census, Map.<String, String> of()::get,
                            (t, f) -> RuleTestCdt.parse(t, f, null), planted(1000, quiet, quiet),
                            true));
        }
        finally
        {
            System.setOut(out);
            System.setErr(err);
        }
        assertTrue(w.worksheet().contains("sensitivity pre-check: differs\n"), w.worksheet());
        assertTrue(r.getMessage().startsWith("NO-SENSITIVITY"), r.getMessage());
        for (String leak : List.of(w.text(), w.worksheet(), r.getMessage(),
                seen.toString(java.nio.charset.StandardCharsets.UTF_8)))
        {
            assertFalse(leak.contains("4711"), "a finding row leaked: " + leak);
            assertFalse(leak.matches("(?s).*\\bn=\\d.*|.*level=.*"), "a count leaked: " + leak);
        }
    }


    /**
     * WR-FIX2 (cc) - batch 7 0351 RPHASE / 0367 PYSTAT / 0253.1 RELTYPE: a completed codelisted
     * column takes a term of the bound CT, never X; a BUILD whose file binds none takes the CT the
     * corpus binds and says so in its header. (dd): a SUPP-- BUILD on a parent the package does not
     * define moves to one it defines.
     */
    @Test
    void cc_dd_codelistedCellsTakeATermAndSuppPicksADefinedParent() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "AEPRESP", "Exp");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9927", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        String src = "corej/COREJ-SDTM-9927/COREJ-SDTM-9927-a-AE.cdt";
        Map<String, String> texts = Map.of(src,
                "#!RuleTest\n#test COREJ-SDTM-9927 expect=noViolation domain=AE\n"
                        + "#library-ref standard=sdtmig version=3-4 ct=sdtmct-2025-03-28\n"
                        + RouteCoverageCensusTest.block("AE",
                                List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "C"),
                                "S | 1 | t | e | f | c"));
        Written w = writeAt(
                new Request("COREJ-SDTM-9927", Kind.COL, "C", State.PRESENT, null, null, null),
                RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), codelisted(st),
                texts);
        assertEquals(List.of("N", "N"), column(w.text(), "AE", "AEPRESP"),
                "the first term of the bound NY list, never X: " + w.text());
        assertTrue(w.text().contains("ct=sdtmct-2025-03-28"), w.text());
        StubStore send = new StubStore()
                .dataset("SENDIG 3.1.1", "MI", "Findings", "STUDYID", "Req", "USUBJID", "Req")
                .dataset("SENDIG 3.1.1", "SUPPQUAL", "Relationship", "STUDYID", "Req", "RDOMAIN",
                        "Req", "USUBJID", "Req", "QNAM", "Req", "QVAL", "Req", "C", "Perm");
        StringBuilder notes = new StringBuilder();
        Inputs in = new Inputs(Map.of(), List.of(), send, List.of());
        RouteCoverageCensus.Legitimacy legit = new RouteCoverageCensus.Legitimacy(in.store(),
                in.exceptions(), in.supplement());
        assertEquals("SUPPMI",
                RouteScenarioWriter.suppParent(legit, "sendig-3-1-1", "SUPPAE", notes),
                "SENDIG has no AE");
        assertEquals("SUPPMI",
                RouteScenarioWriter.suppParent(legit, "sendig-3-1-1", "SUPPMI", notes));
        assertTrue(notes.toString().contains("SUPP parent AE is not defined"), notes.toString());
    }


    /**
     * WR-FIX2 (gg) - D-4 MA / MI / OM: a --SEQ the writer left 1 on every row is numbered per
     * subject; and identical filler rows (D-3: 0323 SUPPAE, 3264, 2719, 7159) are made distinct.
     */
    @Test
    void gg_sequencesRunPerSubjectAndFillerRowsAreDistinct()
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "AESEQ", "Req");
        Inputs in = new Inputs(Map.of(), List.of(), st, List.of());
        RouteCoverageCensus.Legitimacy legit = new RouteCoverageCensus.Legitimacy(in.store(),
                in.exceptions(), in.supplement());
        String t = "dataset AE\ncol USUBJID type=Char\ncol AESEQ type=Num\ncol AETERM type=Char\n"
                + "---\n1 | 1 | X\n1 | 1 | X\n2 | 1 | X\n---\n";
        StringBuilder notes = new StringBuilder();
        String seq = RouteScenarioWriter.sequences(t, legit, "sdtmig-3-4", notes);
        assertEquals(List.of("1", "2", "1"), column(seq, "AE", "AESEQ"), seq);
        String two = "dataset AE\ncol USUBJID type=Char\ncol AETERM type=Char\n---\n1 | X\n1 | X\n"
                + "---\n";
        assertEquals(List.of("X", "X2"), column(
                RouteScenarioWriter.distinctRows(two, "AE", Set.of(), notes), "AE", "AETERM"));
        assertEquals(two, RouteScenarioWriter.distinctRows(two, "AE", Set.of("AETERM"), notes),
                "a route column is never changed");
    }


    /**
     * WR-FIX2 (ff) - D-4 COREJ-SEND-0925 & co.: in SEND a record names a subject or a pool, never
     * both and never neither.
     */
    @Test
    void ff_aSendRecordIsASubjectsOrAPools()
    {
        String t = "dataset BG\ncol USUBJID type=Char\ncol POOLID type=Char\n---\n1 | P1\n | \n"
                + "---\n";
        StringBuilder notes = new StringBuilder();
        String subjects = RouteScenarioWriter.pools(t, "BG", "sendig-3-1-1", List.of("BGSTRESC"),
                notes);
        assertEquals(List.of("1", "X"), column(subjects, "BG", "USUBJID"), subjects);
        assertEquals(List.of("", ""), column(subjects, "BG", "POOLID"));
        String pooled = RouteScenarioWriter.pools(t, "BG", "sendig-3-1-1", List.of("POOLID"),
                notes);
        assertEquals(List.of("", "X"), column(pooled, "BG", "USUBJID"), pooled);
        assertEquals(List.of("P1", ""), column(pooled, "BG", "POOLID"),
                "each record by its own cells: the populated pool stays a pool (WR-FIX4 (nnn))");
        assertEquals(t, RouteScenarioWriter.pools(t, "BG", "sdtmig-3-4", List.of(), notes),
                "SDTM untouched");
    }


    /**
     * WR-FIX2 (ii) - D-4 4149, D-3 2668 & co.: the worksheet's state vector is the written file's;
     * a default ABSENT the gate required is recorded PRESENT, a contradicted target is refused.
     */
    @Test
    void ii_theRecordedVectorIsTheWrittenFiles()
    {
        RouteCoverageCensus.Subject c = new RouteCoverageCensus.Subject("R-1", Kind.COL, "C",
                List.of("C"), Set.of(), List.of());
        RouteCoverageCensus.Subject p = new RouteCoverageCensus.Subject("R-1", Kind.COL, "P",
                List.of("P"), Set.of(), List.of());
        String t = "dataset AE\ncol C type=Char\ncol P type=Char\n---\nx | y\n---\n";
        Map<String, String> states = new TreeMap<>(
                Map.of("COL|C", "PRESENT (target)", "COL|P", "ABSENT (default)"));
        RouteScenarioWriter.reconcile(states, t, List.of(c, p), c, "AE", "AE", Set.of());
        assertEquals("PRESENT (gate / completion required)", states.get("COL|P"));
        Map<String, String> wrong = new TreeMap<>(Map.of("COL|C", "ABSENT (target)"));
        Refused r = assertThrows(Refused.class,
                () -> RouteScenarioWriter.reconcile(wrong, t, List.of(c), c, "AE", "AE", Set.of()));
        assertTrue(r.getMessage().contains("the written file has it PRESENT"), r.getMessage());
    }


    /**
     * WR-FIX2 (jj) - D-4 0922 / 1235 / 1243: a BUILD byte-identical, apart from notes, to one of
     * the rule's scenarios adds no evidence and is refused.
     */
    @Test
    void jj_aBuildIdenticalToAnExistingScenarioIsRefused() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9926", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        Written first = writeAt(
                new Request("COREJ-SDTM-9926", Kind.COL, "C", State.PRESENT, null, SEQ_BASE, null),
                pk, store(), Map.of());
        String src = "corej/COREJ-SDTM-9926/COREJ-SDTM-9926-same-AE.cdt";
        String copy = first.text().replace("#note \"", "#note \"another note; ");
        Refused r = assertThrows(Refused.class,
                () -> writeAt(
                        new Request("COREJ-SDTM-9926", Kind.COL, "C", State.PRESENT, null, SEQ_BASE,
                                null),
                        pk, store(),
                        Map.of(src, copy.replace("expect=noViolation", "expect=violation"))));
        assertTrue(r.getMessage().startsWith("DUPLICATE") && r.getMessage().contains(src),
                r.getMessage());
    }


    /**
     * WR-FIX2 (mm) - D-1 ADMH 0685 & co.: an ADaM Required {@code --X} names the SDTM prefix the
     * dataset carries ({@code MHSEQ}), else it is omitted - a literal {@code --} is never written;
     * (nn): the gate prefers the dataset's own prefix's member.
     */
    @Test
    void mm_nn_adamDashNamesResolveAndTheGatePrefersTheOwnPrefix() throws IOException
    {
        StubStore st = new StubStore().adam("ADAMIG 1.3", "OCCURRENCE DATA STRUCTURE", "STUDYID",
                "USUBJID", "--SEQ", "--TERM");
        Inputs in = new Inputs(Map.of(), List.of(), st, List.of());
        RouteCoverageCensus.Legitimacy legit = new RouteCoverageCensus.Legitimacy(in.store(),
                in.exceptions(), in.supplement());
        assertEquals(Set.of("STUDYID", "USUBJID", "MHSEQ", "MHTERM"), RouteScenarioWriter
                .mandatory(legit, "ADAMIG 1.3", "ADMH", "OCCURRENCE DATA STRUCTURE"));
        assertEquals(Set.of("STUDYID", "USUBJID"), RouteScenarioWriter.mandatory(legit,
                "ADAMIG 1.3", "ADXOCC", "OCCURRENCE DATA STRUCTURE"), "no prefix: omitted");
        assertEquals("MH", RouteScenarioWriter.adamSdtmPrefix("ADMH"));
        assertNull(RouteScenarioWriter.adamSdtmPrefix("ADSL"));
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9925", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    Any:\n    - \"MHSEV\"\n    - \"AESEV\"\n",
                "not empty(C) and STUDYID == \"S\"", "");
        StubStore sev = store().dataset(SDTM, "AE", "Events", "AESEV", "Perm", "MHSEV", "Perm");
        Written w = write(
                new Request("COREJ-SDTM-9925", Kind.COL, "C", State.PRESENT, null, null, null),
                rule, sev, Map.of());
        assertTrue(w.text().contains("col AESEV ") && !w.text().contains("col MHSEV "), w.text());
    }


    /**
     * WR-FIX2 (oo) - D-2 6608 / 6609, D-3 2702: the worksheet carries the compiled scope of the
     * package rule; (ll) - D-4 7040: a store-list block carries the class= its sources write; (h)
     * refinement - D-3 4811: a generated Define-XML keys the dataset with the store's IG keys.
     */
    @Test
    void oo_ll_h_scopeClassAndDefineKeys() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9924", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        String src = "corej/COREJ-SDTM-9924/COREJ-SDTM-9924-a-AE.cdt";
        Map<String, String> texts = Map.of(src,
                "#!RuleTest\n#test COREJ-SDTM-9924 expect=noViolation domain=AE\n" + LIB
                        + RouteCoverageCensusTest
                                .block("AE", List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "C"),
                                        "S | 1 | t | e | f | c")
                                .replace("dataset AE\n", "dataset AE class=EVENTS\n"));
        RouteCoverageCensus.Store keyed = new RouteCoverageCensus.Store()
        {

            @Override
            public ReachClassifier.Library library(String aPackageName)
            {
                return store().library(aPackageName);
            }


            @Override
            public @Nullable List<String> adamRequired(String aPackageName, String aStructure)
            {
                return null;
            }


            @Override
            public List<String> keyVariables(String aPackageName, String aDataset)
            {
                return List.of("STUDYID", "USUBJID", "AETERM");
            }
        };
        Written w = writeAt(
                new Request("COREJ-SDTM-9924", Kind.COL, "C", State.PRESENT, null, null, null,
                        List.of(), null, null, null, List.of(), "generate"),
                RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), keyed, texts);
        assertTrue(w.worksheet().contains("scope (compiled, sdtmig-3-4) "), w.worksheet());
        assertTrue(w.text().contains("dataset AE class=EVENTS\n"), w.text());
        String xml = w.sidecars().values().iterator().next();
        assertTrue(
                xml.contains("IT.AE.AETERM\" OrderNumber=\"3\" Mandatory=\"No\" KeySequence=\"3\""),
                xml);
    }


    /**
     * WR-FIX2 (kk) - D-4 3933: an All_Or_None subject is never mutated by drop (a partial group
     * proves the gate, not the Check), and a set that only flips the run to a skip does not count.
     */
    @Test
    void kk_aSetMustKeepTheExecutionStateAndAnAonIsNeverDropped() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9923", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        ScenarioRunner.EvalOutcome quiet = new ScenarioRunner.EvalOutcome(false, true, false,
                List.of(), 0, false, null, null);
        ScenarioRunner.EvalOutcome skipped = new ScenarioRunner.EvalOutcome(false, false, false,
                List.of(), 0, false, "skipped", null);
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        Inputs in = new Inputs(pk, List.of(), store(), List.of());
        Result census = RouteCoverageCensus.run(in);
        Refused r = assertThrows(Refused.class,
                () -> RouteScenarioWriter.write(acceptingStudyid("COREJ-SDTM-9923"), in, census,
                        Map.<String, String> of()::get, (t, f) -> RuleTestCdt.parse(t, f, null),
                        planted(2, quiet, skipped), true));
        assertTrue(r.getMessage().startsWith("NO-SENSITIVITY"),
                "a set that only skips the rule proves nothing: " + r.getMessage());
    }


    /**
     * WR-FIX2 (w) / (z) alone: six drops in the first block shift the later block past the text.
     */
    @Test
    void w_z_dropsInAnEarlierBlockNeverIndexPastTheText() throws IOException
    {
        StubStore st = store().dataset(SDTM, "DM", "Special Purpose", "STUDYID", "Req", "USUBJID",
                "Req", "ARMCD", "Req");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9922", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        String base = "#library-ref standard=sdtmig version=3-2\n"
                + RouteCoverageCensusTest.block("AE",
                        List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "WW1", "WW2", "WW3",
                                "WW4", "WW5", "WW6"),
                        "S | 1 | t | e | f | 1 | 2 | 3 | 4 | 5 | 6")
                + RouteCoverageCensusTest.block("DM", List.of("STUDYID", "USUBJID", "ARMCD", "VVV"),
                        "S | 1 | A | v");
        Written w = write(
                new Request("COREJ-SDTM-9922", Kind.COL, "C", State.PRESENT, null, base, null),
                rule, st, Map.of());
        assertEquals(List.of("AE.WW1", "AE.WW2", "AE.WW3", "AE.WW4", "AE.WW5", "AE.WW6", "DM.VVV"),
                w.dropped(), w.text());
    }


    /**
     * WR-FIX2 acceptance (P4-9 DRAFT-900001..4): value= fills the target's column when the base
     * already carries it empty; --set stays refused on the target.
     */
    @Test
    void value_fillsTheTargetsBaseColumn() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9921", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        String base = "#library-ref standard=sdtmig version=3-4\n" + RouteCoverageCensusTest.block(
                "AE", List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "C"),
                "S | 1 | t | e | f | ", "S | 2 | t | e | f | ");
        Written w = write(new Request("COREJ-SDTM-9921", Kind.COL, "C", State.PRESENT, null, base,
                "10017947"), rule, store(), Map.of());
        assertEquals(List.of("10017947", "10017947"), column(w.text(), "AE", "C"), w.text());
    }

    // ---- WR-FIX3: ADaM and CDASH codelists, the CT choice -------------------------------------


    /**
     * WR-FIX3 (coordinator): the store's ADaM structure variables and CDASH domain fields carry
     * their codelistIds (the library provider serves SDTMIG / SENDIG only) - ADaMIG 1.3 ADSL.AGEU
     * is C66781 (Age Unit), CDASHIG 2.1 DM.SEX C66731.
     */
    @Test
    void wrfix3_adamAndCdashVariablesResolveTheirCodelists()
    {
        RouteCoverageCensus.Store real = RouteCoverageCensus.storeView();
        Map<String, Set<String>> ageu = real.codelistTerms("ADAMIG 1.3", "ADSL", "AGEU",
                List.of("sdtmct-2025-03-28"));
        assertNotNull(ageu);
        assertTrue(ageu.containsKey("C66781") && ageu.get("C66781").contains("YEARS"),
                String.valueOf(ageu));
        Map<String, Set<String>> sex = real.codelistTerms("CDASHIG 2.1", "DM", "SEX",
                List.of("sdtmct-2025-03-28"));
        assertNotNull(sex);
        assertTrue(sex.containsKey("C66731") && sex.get("C66731").contains("M"),
                String.valueOf(sex));
        assertTrue(real.ctPackages().stream().anyMatch(c -> c.startsWith("adamct-")),
                "the store holds adamct packages");
    }


    /**
     * WR-FIX3: a file that binds no CT takes one package per CT family of its standard - ADaM
     * sdtmct + adamct, CDASH cdashct + sdtmct - the rule's sources' version, else the family's most
     * frequent, else the newest the store holds; the reason is recorded.
     */
    @Test
    void wrfix3_theCtChoiceCoversEveryFamilyOfTheStandard()
    {
        StubStore st = store();
        RouteCoverageCensus.Store held = new RouteCoverageCensus.Store()
        {

            @Override
            public ReachClassifier.Library library(String aPackageName)
            {
                return st.library(aPackageName);
            }


            @Override
            public @Nullable List<String> adamRequired(String aPackageName, String aStructure)
            {
                return null;
            }


            @Override
            public List<String> ctPackages()
            {
                return List.of("sdtmct-2024-03-29", "sdtmct-2025-03-28", "adamct-2024-09-27",
                        "adamct-2025-03-28", "cdashct-2025-03-28", "sendct-2025-09-26");
            }
        };
        Inputs in = new Inputs(Map.of(), List.of(), held, List.of());
        List<String> why = new ArrayList<>();
        assertEquals(List.of("sdtmct-2025-03-28", "adamct-2025-03-28"),
                RouteScenarioWriter.corpusCt(in, "R-1", "corej", "adamig-1-3", why));
        assertTrue(why.stream().allMatch(w -> w.contains("the newest the store holds")),
                why.toString());
        assertEquals(List.of("cdashct-2025-03-28", "sdtmct-2025-03-28"),
                RouteScenarioWriter.corpusCt(in, "R-1", "corej", "cdashig-2-1", new ArrayList<>()));
        assertEquals(List.of("sendct-2025-09-26"), RouteScenarioWriter.corpusCt(in, "R-1", "corej",
                "sendig-3-1-1", new ArrayList<>()));
    }


    /**
     * WR-FIX3 end to end: a store-list ADSL BUILD completes AGEU with a C66781 term, never X, and
     * binds the CT it took (sdtmct + adamct) in its header, recorded in the worksheet.
     */
    @Test
    void wrfix3_anAdslBuildsAgeuTakesAnAgeUnitTerm() throws IOException
    {
        RouteCoverageCensus.Store real = RouteCoverageCensus.storeView();
        StubStore st = new StubStore().adam("ADAMIG 1.3", "SUBJECT LEVEL ANALYSIS DATASET",
                "STUDYID", "USUBJID", "AGEU");
        RouteCoverageCensus.Store hybrid = new RouteCoverageCensus.Store()
        {

            @Override
            public ReachClassifier.Library library(String aPackageName)
            {
                return st.library(aPackageName);
            }


            @Override
            public @Nullable List<String> adamRequired(String aPackageName, String aStructure)
            {
                return st.adamRequired(aPackageName, aStructure);
            }


            @Override
            public @Nullable Map<String, Set<String>> codelistTerms(String aPackageName,
                    String aDataset, String aVariable, List<String> aCtPackages)
            {
                return real.codelistTerms(aPackageName, aDataset, aVariable, aCtPackages);
            }


            @Override
            public List<String> ctPackages()
            {
                return real.ctPackages();
            }
        };
        Rule rule = RouteCoverageCensusTest.rule("COREJ-ADAM-9920", "ADaMIG", "1.3",
                RouteCoverageCensusTest.domains("ADSL"), "", "not empty(C) and STUDYID == \"S\"",
                "");
        Written w = writeAt(
                new Request("COREJ-ADAM-9920", Kind.COL, "C", State.PRESENT, null, null, null),
                RouteCoverageCensusTest.packages("corej", "adamig-1-3", rule), hybrid, Map.of());
        assertTrue(Set.of("DAYS", "HOURS", "MONTHS", "WEEKS", "YEARS")
                .contains(column(w.text(), "ADSL", "AGEU").getFirst()), w.text());
        assertTrue(w.text().contains(" ct=sdtmct-") && w.text().contains(" ct=adamct-"), w.text());
        assertTrue(w.worksheet().contains("CT bound for codelisted cells [sdtmct-"), w.worksheet());
    }


    /** WR-FIX3 end to end: a store-list CDASH DM BUILD completes SEX (HR) with a C66731 term. */
    @Test
    void wrfix3_aCdashBuildsCodelistedFieldTakesATerm() throws IOException
    {
        RouteCoverageCensus.Store real = RouteCoverageCensus.storeView();
        StubStore st = new StubStore().dataset("CDASHIG 2.1", "DM", "Special Purpose", "STUDYID",
                "HR", "SUBJID", "HR", "SEX", "HR", "C", "O");
        RouteCoverageCensus.Store hybrid = new RouteCoverageCensus.Store()
        {

            @Override
            public ReachClassifier.Library library(String aPackageName)
            {
                return st.library(aPackageName);
            }


            @Override
            public @Nullable List<String> adamRequired(String aPackageName, String aStructure)
            {
                return null;
            }


            @Override
            public @Nullable Map<String, Set<String>> codelistTerms(String aPackageName,
                    String aDataset, String aVariable, List<String> aCtPackages)
            {
                return real.codelistTerms(aPackageName, aDataset, aVariable, aCtPackages);
            }


            @Override
            public List<String> ctPackages()
            {
                return real.ctPackages();
            }
        };
        Rule rule = RouteCoverageCensusTest.rule("COREJ-CDASH-9919", "CDASHIG", "2.1",
                RouteCoverageCensusTest.domains("DM"), "", "not empty(C) and STUDYID == \"S\"", "");
        Written w = writeAt(
                new Request("COREJ-CDASH-9919", Kind.COL, "C", State.PRESENT, null, null, null),
                RouteCoverageCensusTest.packages("corej", "cdashig-2-1", rule), hybrid, Map.of());
        String sex = column(w.text(), "DM", "SEX").getFirst();
        assertNotEquals("X", sex, w.text());
        List<String> bound = RouteScenarioWriter.ctOf(w.text());
        assertTrue(bound.stream().anyMatch(c -> c.startsWith("cdashct-")), w.text());
        Map<String, Set<String>> terms = real.codelistTerms("CDASHIG 2.1", "DM", "SEX", bound);
        assertNotNull(terms);
        assertTrue(terms.get("C66731").contains(sex), sex + " is a C66731 term of " + bound);
    }

    // ---- WR-FIX4 --------------------------------------------------------------------------------


    /**
     * WR-FIX4 (yy) / (zz) - FDA-SD1309..1312 STUDYID on TS-3.2 (target row 23, trigger row 41 of
     * 65): the pre-check's fixed cap of 80 runs never reached a late row and read NO-SENSITIVITY;
     * every row is tried now, the own run's finding rows first.
     */
    @Test
    void yy_zz_aLateFiringRowIsReachedByThePreCheck() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9918", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "AETERM == \"R\" and $n_t >= 1",
                "Bindings:\n- name: \"$n_t\"\n  expression: \"record_count(group=[STUDYID],"
                        + " filter=(AETERM == \\\"T\\\"))\"\n");
        String[] rows = new String[30];
        for (int r = 0; r < 30; r++)
        {
            rows[r] = "S | " + (r + 1) + " | " + (r == 28 ? "T" : r == 29 ? "R" : "o") + " | e | f";
        }
        String base = "#library-ref standard=sdtmig version=3-4\n" + RouteCoverageCensusTest
                .block("AE", List.of("STUDYID", "USUBJID", "AETERM", "E", "F"), rows);
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        Inputs in = new Inputs(pk, List.of(), store(), List.of());
        Written w = RouteScenarioWriter.write(
                new Request("COREJ-SDTM-9918", Kind.COL, "STUDYID", State.PRESENT, null, base,
                        null),
                in, RouteCoverageCensus.run(in), Map.<String, String> of()::get,
                (t, f) -> RuleTestCdt.parse(t, f, null));
        assertTrue(w.worksheet().contains("sensitivity pre-check: differs"), w.worksheet());
        assertEquals(List.of(28, 29, 3, 0),
                RouteScenarioWriter.rowOrder(30, Set.of(29L), Set.of(3)).subList(0, 4),
                "the finding row (as record and as index), the edited row, the rest");
    }


    /**
     * WR-FIX4 (ww) - FDA-SD1259 SETCD (one long value), COREJ-SEND-3935 (a blank pool row): a
     * target cell takes a value or a blank while the target stays PRESENT; an ABSENT target is
     * never added by --set.
     */
    @Test
    void ww_aSetOnTheTargetKeepsItsState() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9917", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        Written w = writeAt(
                edited("COREJ-SDTM-9917", Kind.COL, "C", State.PRESENT, SEQ_BASE, List.of(),
                        List.of(),
                        edits(List.of(), List.of(), List.of("C@1=LONGERTHAN8", "C@2="), List.of())),
                pk, store(), Map.of());
        assertEquals(List.of("LONGERTHAN8", ""), column(w.text(), "AE", "C"), w.text());
        assertTrue(w.worksheet().contains("set target AE.C @ row 1"), w.worksheet());
        Refused r = assertThrows(Refused.class, () -> writeAt(
                edited("COREJ-SDTM-9917", Kind.COL, "C", State.ABSENT, SEQ_BASE, List.of(),
                        List.of(), edits(List.of(), List.of(), List.of("C@1=x"), List.of())),
                pk, store(), Map.of()));
        assertTrue(r.getMessage().contains("is ABSENT in the file"), r.getMessage());
    }


    /**
     * WR-FIX4 (xx) - DRAFT-900039 EOSSTT, COREJ-CDASH-0801 & co.: a BUILD whose header is a
     * hermetic #library binds the CT of a codelisted --set by switching to #library-ref; it was
     * refused ("--ct binds a package only on a #library-ref header").
     */
    @Test
    void xx_aLibraryHeaderBecomesALibraryRefToBindTheCt() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "AEPRESP", "Perm");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9916", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        String src = "corej/COREJ-SDTM-9916/COREJ-SDTM-9916-a-AE.cdt";
        Map<String, String> texts = Map.of(src,
                "#!RuleTest\n#test COREJ-SDTM-9916 expect=noViolation domain=AE\n" + LIB
                        + RouteCoverageCensusTest.block("AE",
                                List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "C"),
                                "S | 1 | t | e | f | c"));
        Written w = writeAt(
                edited("COREJ-SDTM-9916", Kind.COL, "C", State.PRESENT, null, List.of(), List.of(),
                        edits(List.of(), List.of(), List.of("AEPRESP=Y"),
                                List.of("sdtmct-2025-03-28"))),
                RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), codelisted(st),
                texts);
        assertTrue(
                w.text().contains("#library-ref standard=sdtmig version=3-4 ct=sdtmct-2025-03-28"),
                w.text());
        assertFalse(w.text().contains("#library standard"), w.text());
        assertTrue(w.worksheet().contains("header switched to #library-ref"), w.worksheet());
    }


    /**
     * WR-FIX4 (ccc) - COREJ-SEND-3933 / 3934: value=<member>=<v> gives one member of a multi-member
     * target its value and leaves the keyed member alone.
     */
    @Test
    void ccc_aPerMemberValueLeavesTheOtherMembersAlone() throws IOException
    {
        StubStore st = store().dataset(SDTM, "PM", "Findings", "STUDYID", "Req", "USUBJID", "Req",
                "PMTESTCD", "Req", "PMSPID", "Perm");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9915", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    All_Or_None:\n    - - \"PM.USUBJID\"\n"
                        + "      - \"PM.PMSPID\"\n",
                "AETERM == \"bad\"", "");
        Written w = write(new Request("COREJ-SDTM-9915", Kind.AON, "PM.USUBJID+PM.PMSPID",
                State.PRESENT, null, TWO_SUBJECTS, "PM.PMSPID=MASS 1"), rule, st, Map.of());
        assertEquals(List.of("MASS 1", "MASS 1"), column(w.text(), "PM", "PMSPID"), w.text());
        assertEquals(List.of("1", "2"), column(w.text(), "PM", "USUBJID"), "keyed, untouched");
    }


    /**
     * WR-FIX4 (bbb) - AD0325: an ADaM BDS variable's type comes from the product when the provider
     * serves none (APERIOD is Num), so a TOGGLE flip and a BUILD type it alike.
     */
    @Test
    void bbb_anAdamBdsVariableIsTypedByTheProduct()
    {
        assertEquals("Num",
                RouteCoverageCensus.storeView().dataType("ADAMIG 1.3", "ADLB", "APERIOD"));
        // the BUILD path's Typer reads the same channel (CDISC-AD0325 / AD0326 built Char X)
        assertEquals("Num",
                RouteCoverageCensus.storeView().dataType("ADAMIG 1.1", "ADLBC", "APERIOD"));
        assertEquals("Num",
                RouteCoverageCensus.storeView().dataType("ADAMIG 1.1", "ADLBC", "ASPER"));
    }


    /**
     * WR-FIX4 (aaa), RV-WRFIX4 H-2 - CDISC-CG0262 TSVAL1, COREJ-CDASH-6621 IEORRES,
     * COREJ-CDASH-0823 DM.RFICDAT: a column the IG text permits is legitimate in the writer when
     * the command cites it and the citation verifies (the column a word of the cited lines, a
     * numbered overflow by its root; the dataset named by the lines or their section; the package's
     * own IG at its version); the row carries the cited lines as its quote; a substring, a stem,
     * another dataset's page or another document is refused; an uncited undefined column stays
     * refused.
     */
    @Test
    void aaa_aCitedColumnIsLegitimateWhenItsCitationVerifies() throws IOException
    {
        java.nio.file.Path docs = java.nio.file.Files.createTempDirectory("wrfix-docs-");
        String before = System.getProperty("cdisc.docs.dir");
        try
        {
            java.nio.file.Path layer = docs.resolve("text-layers/SDTMIG");
            java.nio.file.Files.createDirectories(layer);
            java.nio.file.Files.writeString(layer.resolve("3.4.tsv"),
                    "10\t1\tText over 200 characters can be added to\n10\t2\tcolumns AEZZ1-AEZZn.\n"
                            + "10\t3\tCDISC SDTMIG v3.4 Page 10\n10\t4\tLBSTRESN is numeric.\n"
                            + "11\t1\tA collected WWW may be added.\n12\t1\tVSTPT may be added.\n");
            java.nio.file.Files.writeString(layer.resolve("3.4.sections.tsv"),
                    "section\ttitle\tpage\tline\tend_page\tend_line\n"
                            + "6.2.1\t6.2.1 Adverse Events (AE)\t10\t1\t11\t9\n"
                            + "6.3.1\t6.3.1 Vital Signs (VS)\t12\t1\t12\t9\n");
            System.setProperty("cdisc.docs.dir", docs.toString());
            Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9914", "SDTMIG", "3.4",
                    RouteCoverageCensusTest.domains("AE"), "",
                    "var_exists(\"WWW\") and AETERM == \"bad\" and empty(C)", "");
            var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
            Written w = writeAt(
                    edited("COREJ-SDTM-9914", Kind.COL, "C", State.PRESENT, SEQ_BASE,
                            List.of(RouteScenarioWriter.With.parse("WWW=PRESENT")), List.of(),
                            new RouteScenarioWriter.Edits(List.of(), List.of(),
                                    List.of("AEZZ1@1=more"), List.of(), Map.of("AE.AEZZ1",
                                            "SDTMIG/3.4:10:1-2", "AE.WWW", "SDTMIG/3.4:11:1"))),
                    pk, store(), Map.of());
            assertEquals(List.of("more", "X"), column(w.text(), "AE", "AEZZ1"), w.text());
            assertFalse(w.text().contains("cites"), "the census never reads a note: " + w.text());
            assertTrue(w.worksheet().contains("cited AE.WWW (SDTMIG/3.4:11:1)"), w.worksheet());
            assertEquals(
                    "f\tAE.AEZZ1\tSDTMIG/3.4\t10:1-2\tText over 200 characters can be added"
                            + " to columns AEZZ1-AEZZn.",
                    RouteScenarioWriter
                            .verifyCite("f", "AE.AEZZ1", "SDTMIG/3.4:10:1-2", "SDTMIG 3.4").tsv());
            Map<String, String> bad = new java.util.LinkedHashMap<>();
            bad.put("AE.QQQ=SDTMIG/3.4:10:1-2", "does not name QQQ");
            bad.put("AE.AGE=SDTMIG/3.4:10:3", "does not name AGE as a word"); // "Page 10"
            bad.put("AE.LBSTRES1=SDTMIG/3.4:10:4", "does not name LBSTRES1"); // a stem only
            bad.put("AE.VSTPT=SDTMIG/3.4:12:1", "name [AE]"); // a VS page
            bad.put("AE.WWW=Define-XML/2.1:11:1", "is not SDTMIG 3.4's IG or model document");
            bad.forEach((c, why) ->
            {
                String[] cr = c.split("=", 2);
                Refused r = assertThrows(Refused.class,
                        () -> RouteScenarioWriter.verifyCite("f", cr[0], cr[1], "SDTMIG 3.4"));
                assertTrue(r.getMessage().contains(why), c + ": " + r.getMessage());
            });
            Refused version = assertThrows(Refused.class, () -> RouteScenarioWriter.verifyCite("f",
                    "AE.WWW", "SDTMIG/3.4:11:1", "SDTMIG 3.2"));
            assertTrue(version.getMessage().contains("[SDTM/1.4, SDTMIG/3.2]"),
                    version.getMessage());
            Refused uncited = assertThrows(Refused.class,
                    () -> writeAt(
                            edited("COREJ-SDTM-9914", Kind.COL, "C", State.PRESENT, SEQ_BASE,
                                    List.of(RouteScenarioWriter.With.parse("WWW=PRESENT")),
                                    List.of(), edits(List.of(), List.of(), List.of(), List.of())),
                            pk, store(), Map.of()));
            assertTrue(uncited.getMessage().contains("illegitimate"), uncited.getMessage());
        }
        finally
        {
            if (before == null)
            {
                System.clearProperty("cdisc.docs.dir");
            }
            else
            {
                System.setProperty("cdisc.docs.dir", before);
            }
        }
    }


    /**
     * WR-FIX4 (aaa), RV-WRFIX4 H-1, census side: a column the register cites for a file reads
     * PRESENT legitimate there; a note claiming the citation is never read (UNDEFINED stays).
     */
    @Test
    void aaa_theCensusTrustsTheRegisterNeverTheNote() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9913", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "WWW == \"bad\" and STUDYID == \"S\"",
                "");
        String f = "corej/COREJ-SDTM-9913/COREJ-SDTM-9913-a-AE.cdt";
        String t = "#!RuleTest\n#test COREJ-SDTM-9913 expect=noViolation domain=AE\n"
                + "#note \"route: PRESENT WWW (subject WWW, COL); source BUILD pins 0; predicted OWED;"
                + " cites AE.WWW=SDTMIG/3.4:11:1\"\n" + LIB
                + RouteCoverageCensusTest.block("AE",
                        List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "WWW"),
                        "S | 1 | t | e | f | w");
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        List<ScenarioIn> one = List.of(new ScenarioIn("corej", f, RuleTestCdt.parse(t, f, null)));
        Function<List<RouteCoverageCensus.CitedColumn>, Legit> legit = rows -> RouteCoverageCensus
                .run(new Inputs(pk, one, store(), List.of(), List.of(), rows)).covers().stream()
                .filter(c -> c.subject().equals("WWW")).findFirst().orElseThrow().legit();
        assertEquals(Legit.UNDEFINED, legit.apply(List.of()), "the note alone is not read");
        assertEquals(Legit.LEGIT,
                legit.apply(List
                        .of(RouteCoverageCensus.CitedColumn.parse(f, "AE.WWW", "SDTMIG/3.4:11:1")
                                .withQuote("A collected WWW may be added."))));
        assertEquals(
                Legit.UNDEFINED, legit.apply(List.of(RouteCoverageCensus.CitedColumn
                        .parse("corej/other.cdt", "AE.WWW", "SDTMIG/3.4:11:1"))),
                "another file's row");
    }


    /**
     * WR-FIX4 (eee) / (hhh) - COREJ-SEND-0305 (RELREC's dataset-level RELTYPE rows),
     * CDISC-SEND-0262.1 (POOLDEF carries both): a data set the SDTM Model names keeps its printed
     * subjects and pools; only a subject-level SEND domain is made exclusive per record.
     */
    @Test
    void eee_hhh_aModelNamedDatasetKeepsItsSubjectsAndPools()
    {
        String relrec = "dataset RELREC\ncol USUBJID type=Char\ncol POOLID type=Char\n---\n | \n"
                + "---\n";
        StringBuilder notes = new StringBuilder();
        assertEquals(relrec, RouteScenarioWriter.pools(relrec, "RELREC", "sendig-3-1-1",
                List.of("USUBJID"), notes));
        String pooldef = "dataset POOLDEF\ncol USUBJID type=Char\ncol POOLID type=Char\n---\n"
                + "1 | P1\n---\n";
        assertEquals(pooldef, RouteScenarioWriter.pools(pooldef, "POOLDEF", "sendig-3-1-1",
                List.of("POOLID"), notes));
    }


    /**
     * WR-FIX4 (fff) - D-1b COREJ-ADAM-0648 / 0652 on ADDATES: an ADaM-MD structure the store lists
     * no Required variables for takes its base structure's, so USUBJID is mandatory there as on
     * ADLB (it was declared ABSENT by default).
     */
    @Test
    void fff_anAdamMdStructureTakesItsBaseStructuresRequiredList()
    {
        StubStore st = new StubStore().adam("ADAMIG 1.3", "BASIC DATA STRUCTURE", "STUDYID",
                "USUBJID", "PARAMCD");
        Inputs in = new Inputs(Map.of(), List.of(), st, List.of());
        RouteCoverageCensus.Legitimacy legit = new RouteCoverageCensus.Legitimacy(in.store(),
                in.exceptions(), in.supplement());
        assertEquals(Set.of("STUDYID", "USUBJID", "PARAMCD"), RouteScenarioWriter.mandatory(legit,
                "ADAMIG 1.3", "ADDATES", "MEDICAL DEVICE BASIC DATA STRUCTURE"));
    }


    /**
     * WR-FIX4 (bbb) - FDA-SD1453 DISEQ; (iii) - CDISC-SEND-0367 PYSTAT; dates - SEND-0401: a
     * completed --SEQ is numeric even where the store serves no type, a completed --STAT is blank
     * (never NOT DONE beside a result), a completed date is the file's own date.
     */
    @Test
    void bbb_iii_aCompletedSeqIsNumericStatIsBlankAndDatesAgree() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "AESEQ", "Req", "AESTAT", "Exp",
                "AESTDTC", "Exp");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9912", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        String base = "#library-ref standard=sdtmig version=3-4\n" + RouteCoverageCensusTest.block(
                "AE", List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "AEENDTC"),
                "S | 1 | t | e | f | 2008-05-01", "S | 1 | u | e | f | 2008-05-02");
        Written w = write(
                new Request("COREJ-SDTM-9912", Kind.COL, "C", State.PRESENT, null, base, null),
                rule, st, Map.of());
        assertTrue(w.text().contains("col AESEQ type=Num"), w.text());
        assertEquals(List.of("1", "2"), column(w.text(), "AE", "AESEQ"));
        assertEquals(List.of("", ""), column(w.text(), "AE", "AESTAT"));
        assertEquals(List.of("2008-05-01", "2008-05-01"), column(w.text(), "AE", "AESTDTC"));
    }


    /**
     * WR-FIX4 (kkk) - COREJ-SEND-1801 (VSTPT / VSELTM dropped), 1232, 7084: a BUILD on an IG base
     * keeps a co-subject column the base prints; it is dropped only when the route declares it
     * ABSENT.
     */
    @Test
    void kkk_anIgBaseKeepsTheColumnsItPrints() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9911", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "not empty(C) and STUDYID == \"S\" and P != \"z\"", "");
        String base = "#library-ref standard=sdtmig version=3-4\n" + RouteCoverageCensusTest.block(
                "AE", List.of("STUDYID", "USUBJID", "AETERM", "E", "F", "P"),
                "S | 1 | t | e | f | p");
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        Written kept = write(
                new Request("COREJ-SDTM-9911", Kind.COL, "C", State.PRESENT, null, base, null),
                rule, store(), Map.of());
        assertEquals(List.of("p"), column(kept.text(), "AE", "P"), kept.text());
        assertTrue(kept.worksheet().contains("COL|P=PRESENT (the IG base prints it)"),
                kept.worksheet());
        Written dropped = writeAt(edited("COREJ-SDTM-9911", Kind.COL, "C", State.PRESENT, base,
                List.of(RouteScenarioWriter.With.parse("P=ABSENT")), List.of(),
                edits(List.of(), List.of(), List.of(), List.of())), pk, store(), Map.of());
        assertFalse(dropped.text().contains("col P "), dropped.text());
    }


    /**
     * WR-FIX4 (hhh) widened - SEND-0168: on a subject-level SEND domain carrying only USUBJID, a
     * blank one is filled (every record names a subject or a pool).
     */
    @Test
    void hhh_aSendRecordWithOnlyUsubjidNamesItsSubject()
    {
        String fw = "dataset FW\ncol USUBJID type=Char\ncol FWORRES type=Char\n---\n | 1\n2 | 2\n---\n";
        assertEquals(List.of("X", "2"), column(RouteScenarioWriter.pools(fw, "FW", "sendig-3-1-1",
                List.of("FWORRES"), new StringBuilder()), "FW", "USUBJID"));
    }


    /**
     * WR-FIX4 (lll) - CG0536 EPOCH, SEND-0083 BGTPTNUM: a completed column the rule groups by gets
     * varied values, not one constant that makes every group one.
     */
    @Test
    void lll_aCompletedGroupColumnGetsVariedValues() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9910", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and $n > 1",
                "Bindings:\n- name: \"$n\"\n  expression: \"record_count(group=[STUDYID, E])\"\n");
        Written w = write(
                new Request("COREJ-SDTM-9910", Kind.COL, "C", State.PRESENT, null, null, null),
                rule, store(), Map.of());
        assertEquals(List.of("X1", "X2"), column(w.text(), "AE", "E"), w.text());
        // an ungrouped one is not varied by (lll) (the duplicate-row repair may still tell the two
        // rows apart through it)
        assertEquals(List.of("X", "X2"), column(w.text(), "AE", "F"), "an ungrouped one stays");
    }


    /**
     * WR-FIX4 (mmm), WR-FIX5 (vvv) - COREJ-ADAM-0019 (one-column ADSL files): a cursor rule's BUILD
     * carries the dataset's identifiers and nothing else (RC-C9).
     */
    @Test
    void mmm_aCursorBuildCarriesTheIdentifiers() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "DOMAIN", "Req", "AESEQ", "Req");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9909", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "not empty(C) and var_label(\"C\") == \"x\"", "");
        Written w = write(
                new Request("COREJ-SDTM-9909", Kind.COL, "C", State.PRESENT, null, null, null),
                rule, st, Map.of());
        for (String id : List.of("STUDYID", "DOMAIN", "USUBJID", "AESEQ"))
        {
            assertTrue(w.text().contains("col " + id + " "), id + ": " + w.text());
        }
        // WR-FIX5 (vvv) / RC-C9: nothing beyond the identifiers
        assertFalse(w.text().contains("col E "), w.text());
    }


    /**
     * WR-FIX4 (jjj), RV-WRFIX4 M-5 - SDTMIG 3.3 p300 l76-84, COREJ-SDTM-2187 / 2517 / 2521: on an
     * RS row whose RSCAT names a Clinical Classification instrument, RSTESTCD takes a term of THAT
     * instrument's Test Code list (APCH101 under APACHE II), though RSTESTCD's own IG codelist
     * C96782 lacks it; another instrument's code is refused, a row whose RSCAT is no instrument
     * keeps the IG codelist, and RSTESTCD / RSTEST must name one item.
     */
    @Test
    void jjj_anRsClinicalClassificationTestCodeIsBoundByItsInstrument() throws IOException
    {
        RouteCoverageCensus.Store real = RouteCoverageCensus.storeView();
        StubStore st = new StubStore().dataset("SDTMIG 3.3", "RS", "Findings", "STUDYID", "Req",
                "USUBJID", "Req", "RSTESTCD", "Req", "RSTEST", "Req", "RSCAT", "Exp", "C", "Perm");
        RouteCoverageCensus.Store hybrid = new RouteCoverageCensus.Store()
        {

            @Override
            public ReachClassifier.Library library(String aPackageName)
            {
                return st.library(aPackageName);
            }


            @Override
            public @Nullable List<String> adamRequired(String aPackageName, String aStructure)
            {
                return null;
            }


            @Override
            public @Nullable Map<String, Set<String>> codelistTerms(String aPackageName,
                    String aDataset, String aVariable, List<String> aCtPackages)
            {
                return real.codelistTerms(aPackageName, aDataset, aVariable, aCtPackages);
            }


            @Override
            public Map<String, String> instrumentTerms(String aPackageName,
                    List<String> aCtPackages, String aQrsClass, String aRole, String aCategory)
            {
                return real.instrumentTerms(aPackageName, aCtPackages, aQrsClass, aRole, aCategory);
            }
        };
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9908", "SDTMIG", "3.3",
                RouteCoverageCensusTest.domains("RS"), "", "not empty(C) and STUDYID == \"S\"", "");
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-3", rule);
        String base = "#library-ref standard=sdtmig version=3-3\n" + RouteCoverageCensusTest.block(
                "RS", List.of("STUDYID", "USUBJID", "RSTESTCD", "RSTEST", "RSCAT"),
                "S | 1 | X | X | APACHE II", "S | 1 | X | X | OTHER",
                "S | 1 | X | APCH1-Arterial pH | APACHE II");
        Function<String, Written> set = a -> writeAt(
                edited("COREJ-SDTM-9908", Kind.COL, "C", State.PRESENT, base, List.of(), List.of(),
                        edits(List.of(), List.of(), List.of(a), List.of("sdtmct-2025-03-28"))),
                pk, hybrid, Map.of());
        assertEquals("APCH101",
                column(set.apply("RSTESTCD@1=APCH101").text(), "RS", "RSTESTCD").getFirst());
        Refused other = assertThrows(Refused.class, () -> set.apply("RSTESTCD@1=ECOG101"));
        assertTrue(other.getMessage().contains("APACHE II Test Code list"), other.getMessage());
        Refused ig = assertThrows(Refused.class, () -> set.apply("RSTESTCD@2=APCH101"));
        assertTrue(ig.getMessage().contains("is no term of [C96782]"), ig.getMessage());
        Refused pair = assertThrows(Refused.class, () -> set.apply("RSTESTCD@3=APCH101"));
        assertTrue(pair.getMessage().contains("name different items"), pair.getMessage());
        // LF-WRFIX4 L-5: the matching pair passes (APCH1 Arterial pH's code on row 3)
        String code = real
                .instrumentTerms("SDTMIG 3.3", List.of("sdtmct-2025-03-28"),
                        "Clinical Classification", "Test Code", "APACHE II")
                .entrySet().stream()
                .filter(e -> e.getValue()
                        .equals(real
                                .instrumentTerms("SDTMIG 3.3", List.of("sdtmct-2025-03-28"),
                                        "Clinical Classification", "Test Name", "APACHE II")
                                .get("APCH1-Arterial pH")))
                .map(Map.Entry::getKey).findFirst().orElseThrow();
        assertEquals(code, column(set.apply("RSTESTCD@3=" + code).text(), "RS", "RSTESTCD").get(2));
    }


    /**
     * WR-FIX4 (nnn) - COREJ-SEND-0314 / 0323 POOLID: value= fills every target cell; the SEND
     * subject/pool repair never blanks the pool it gave row 1.
     */
    @Test
    void nnn_valueFillsEveryTargetCell()
    {
        String t = "dataset BG\ncol USUBJID type=Char\ncol POOLID type=Char\n---\n | POOL01\n"
                + " | POOL01\n---\n";
        String out = RouteScenarioWriter.pools(t, "BG", "sendig-3-1-1", List.of("POOLID"),
                new StringBuilder());
        assertEquals(List.of("POOL01", "POOL01"), column(out, "BG", "POOLID"), out);
        assertEquals(List.of("", ""), column(out, "BG", "USUBJID"));
    }


    /**
     * WR-FIX4 (ooo) - ScenarioReqColumnGuardTest (c)2/(c)3, COREJ-SDTM-0021 EG files: a BUILD on an
     * IG base completes the base's secondary DM block to its Required / Expected columns, typed by
     * the store, one cell per row; the DM rows keep their subjects.
     */
    @Test
    void ooo_aSecondaryBlockIsCompletedToItsRequiredAndExpectedColumns() throws IOException
    {
        StubStore st = store().dataset(SDTM, "DM", "Special-Purpose", "STUDYID", "Req", "DOMAIN",
                "Req", "USUBJID", "Req", "SEX", "Req", "AGE", "Exp", "RFSTDTC", "Exp", "BRTHDTC",
                "Perm");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9907", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        String base = "#library-ref standard=sdtmig version=3-4\n"
                + RouteCoverageCensusTest.block("AE",
                        List.of("STUDYID", "USUBJID", "AETERM", "E", "F"), "S | 1 | t | e | f",
                        "S | 2 | t | e | f")
                + RouteCoverageCensusTest.block("DM", List.of("STUDYID", "USUBJID", "RFSTDTC"),
                        "S | 1 | 2020-01-01", "S | 2 | 2020-01-02");
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        Written w = writeAt(
                edited("COREJ-SDTM-9907", Kind.COL, "C", State.PRESENT, base, List.of(), List.of(),
                        edits(List.of(), List.of(), List.of(), List.of())),
                pk, typed(st, Map.of("DM.AGE", "Num")), Map.of());
        for (String c : List.of("DOMAIN", "SEX", "AGE"))
        {
            assertEquals(2, column(w.text(), "DM", c).size(), c + ": " + w.text());
        }
        assertTrue(w.text().contains("col AGE type=Num"), w.text());
        assertEquals(List.of("1", "2"), column(w.text(), "DM", "USUBJID"));
        assertFalse(w.text().contains("col BRTHDTC "), "a Perm column is not demanded");
    }


    /**
     * WR-FIX4 (ooo) ADaM - COREJ-ADAM-0162 / 0326 (ADLB toggles lacking PARAM), 1182 (an ADSL
     * sidecar lacking AGE ... TRTxxP): a block named by its data takes the structure its columns
     * show, and a secondary ADSL is completed to its Required list, a period template as period 01.
     */
    @Test
    void ooo_adamBlocksAreCompletedToTheirStructuresRequiredList() throws IOException
    {
        StubStore st = new StubStore().adam("ADAMIG 1.3", "SUBJECT LEVEL ANALYSIS DATASET",
                "STUDYID", "USUBJID", "AGE", "TRTxxP").adam("ADAMIG 1.3", "BASIC DATA STRUCTURE",
                        "STUDYID", "USUBJID", "PARAM", "PARAMCD");
        Inputs in = new Inputs(Map.of(), List.of(), st, List.of());
        RouteCoverageCensus.Legitimacy legit = new RouteCoverageCensus.Legitimacy(in.store(),
                in.exceptions(), in.supplement());
        String text = RouteCoverageCensusTest.block("ADLB",
                List.of("STUDYID", "USUBJID", "PARAMCD", "AVAL"), "S | 1 | ALT | 1")
                + RouteCoverageCensusTest.block("ADSL", List.of("STUDYID", "USUBJID"), "S | 1");
        assertEquals("BASIC DATA STRUCTURE",
                RouteScenarioWriter.adamStructure(text, "ADLB", "ADLB"));
        assertTrue(
                RouteScenarioWriter
                        .mandatory(legit, "ADAMIG 1.3", "ADLB",
                                RouteScenarioWriter.adamStructure(text, "ADLB", "ADLB"))
                        .contains("PARAM"));
        Rule rule = RouteCoverageCensusTest.rule("COREJ-ADAM-9906", "ADaMIG", "1.3",
                RouteCoverageCensusTest.domains("ADLB"), "", "not empty(C)", "");
        String out = RouteScenarioWriter.completeOthers(text, in, legit, rule, "COREJ-ADAM-9906",
                "ADLB", "adamig-1-3", Set.of(), new StringBuilder());
        assertEquals(List.of("1"), column(out, "ADSL", "USUBJID"), out);
        assertEquals(1, column(out, "ADSL", "AGE").size(), out);
        assertEquals(1, column(out, "ADSL", "TRT01P").size(), out);
        assertFalse(column(out, "ADLB", "STUDYID").isEmpty(), "the primary is complete()'s");
    }


    /**
     * WR-FIX4 (ooo) TOGGLE: a toggled file is a new file - its secondary blocks are completed
     * though its source (a frozen minimal file) stays as it is.
     */
    @Test
    void ooo_aToggleCompletesItsSecondaryBlocks() throws IOException
    {
        StubStore st = store().dataset(SDTM, "DM", "Special-Purpose", "STUDYID", "Req", "USUBJID",
                "Req", "SEX", "Req");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9905", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "AETERM == \"bad\" and empty(C)", "");
        String src = "corej/COREJ-SDTM-9905/COREJ-SDTM-9905-invalid-AE.cdt";
        String srcText = text("COREJ-SDTM-9905", "violation", "", RouteCoverageCensusTest.block(
                "AE", List.of("STUDYID", "USUBJID", "AETERM", "E", "F"), "S | 1 | bad | e | f")
                + RouteCoverageCensusTest.block("DM", List.of("STUDYID", "USUBJID"), "S | 1"));
        Written w = write(
                new Request("COREJ-SDTM-9905", Kind.COL, "C", State.PRESENT, src, null, null), rule,
                st, Map.of(src, srcText));
        assertEquals(1, column(w.text(), "DM", "SEX").size(), w.text());
        assertFalse(srcText.contains("col SEX "), "the source stays");
    }


    /**
     * RV-WRFIX4 H-3: a SEND primary with subjects and no POOLID (BW) keys a --block CO on its
     * subjects only - no filler pool on either block, every CO record names exactly one of USUBJID
     * / POOLID.
     */
    @Test
    void h3_aSubjectPrimaryKeysItsChildOnSubjectsOnly() throws IOException
    {
        StubStore st = new StubStore()
                .dataset("SENDIG 3.1.1", "BW", "Findings", "STUDYID", "Req", "DOMAIN", "Req",
                        "USUBJID", "Req", "POOLID", "Perm", "BWTESTCD", "Req", "C", "Perm")
                .dataset("SENDIG 3.1.1", "CO", "Special Purpose", "STUDYID", "Req", "DOMAIN", "Req",
                        "USUBJID", "Exp", "POOLID", "Perm", "COVAL", "Req");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SEND-9904", "SENDIG", "3.1.1",
                RouteCoverageCensusTest.domains("BW"), "", "not empty(C) and STUDYID == \"S\"", "");
        Written w = writeAt(
                edited("COREJ-SEND-9904", Kind.COL, "C", State.PRESENT, null, List.of(),
                        List.of("CO"), edits(List.of(), List.of(), List.of(), List.of())),
                RouteCoverageCensusTest.packages("corej", "sendig-3-1-1", rule), st, Map.of());
        assertFalse(w.text().contains("col POOLID "), w.text());
        assertTrue(column(w.text(), "CO", "USUBJID").stream().noneMatch(String::isEmpty), w.text());
    }


    /** RV-WRFIX4 L-8: the exactly-one repair never refills a target cell the route needs blank. */
    @Test
    void l8_theRepairHonoursTheTarget()
    {
        String fw = "dataset FW\ncol USUBJID type=Char\ncol FWORRES type=Char\n---\n | 1\n2 | 2\n---\n";
        assertEquals(List.of("", "2"), column(RouteScenarioWriter.pools(fw, "FW", "sendig-3-1-1",
                List.of("USUBJID"), new StringBuilder()), "FW", "USUBJID"));
        String both = "dataset BG\ncol USUBJID type=Char\ncol POOLID type=Char\n---\n | \n---\n";
        assertEquals(List.of(""), column(RouteScenarioWriter.pools(both, "BG", "sendig-3-1-1",
                List.of("USUBJID"), new StringBuilder()), "BG", "USUBJID"));
    }


    /**
     * RV-WRFIX4 M-4: varied values keep the column's format (ISO dates, ISO durations, Y / N flags)
     * and a varied join key is spread to the block that copied its one filler tuple.
     */
    @Test
    void m4_variedValuesKeepTheirFormatAndTheirJoins()
    {
        RouteScenarioWriter.Typer t = new RouteScenarioWriter.Typer(Set.of(), n -> null, false,
                "LB", null, n -> null);
        assertEquals(List.of("2020-01-01", "2020-01-02"), t.varied("LBDTC", 2));
        assertEquals(List.of("PT1H", "PT2H"), t.varied("LBELTM", 2));
        assertEquals(List.of("P1D", "P2D"), t.varied("LBDUR", 2));
        assertEquals(List.of("Y", ""), t.varied("LBDRVFL", 2), "a Y-or-null flag (LF L-2)");
        assertEquals(List.of("X1", "X2"), t.varied("LBCAT", 2));
        String text = RouteCoverageCensusTest.block("LB", List.of("USUBJID", "VISIT"), "1 | V1",
                "1 | V2")
                + RouteCoverageCensusTest.block("SV", List.of("USUBJID", "VISIT"), "1 | X");
        String out = RouteScenarioWriter.spreadKey(text, "LB", "VISIT", "X",
                new java.util.LinkedHashSet<>(List.of("V1", "V2")), Set.of("SV"));
        assertEquals(List.of("V1", "V2"), column(out, "SV", "VISIT"), out);
    }


    /**
     * RV-WRFIX4 L-6: the pre-check reads UNKNOWN (never NONE) when its per-row value cut or its run
     * budget ends before a verdict, and NONE only when every candidate was run - over a runner
     * whose outcome never moves.
     */
    @Test
    void l6_aCutOrABudgetReadsUnknownNeverNone() throws IOException
    {
        ScenarioRunner.EvalOutcome same = new ScenarioRunner.EvalOutcome(false, true, false,
                List.of(), 0, false, null, null,
                net.cumba.corej.ruletest.cdt.ruletest.ViolationLocationCheck.SequenceColumn.NONE);
        java.util.concurrent.atomic.AtomicInteger runs = new java.util.concurrent.atomic.AtomicInteger();
        RouteScenarioWriter.Runner still = (r, s, f) ->
        {
            runs.incrementAndGet();
            return same;
        };
        BiFunction<String, Integer, RouteScenarioWriter.Sensitivity> run = (aCheck, aRows) ->
        {
            try
            {
                Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9903", "SDTMIG", "3.4",
                        RouteCoverageCensusTest.domains("AE"), "", aCheck, "");
                // a negative count: as many rows, each with its own C value (other rows' values are
                // candidates, so a row then has more than MAX_PER_ROW of them)
                String[] rows = new String[Math.abs(aRows)];
                for (int i = 0; i < rows.length; i++)
                {
                    rows[i] = "S | 1 | t | " + (aRows < 0 ? "v" + i : "v");
                }
                String base = "#library-ref standard=sdtmig version=3-4\n" + RouteCoverageCensusTest
                        .block("AE", List.of("STUDYID", "USUBJID", "AETERM", "C"), rows);
                Inputs in = new Inputs(
                        RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule), List.of(),
                        store(), List.of());
                Request req = new Request("COREJ-SDTM-9903", Kind.COL, "C", State.PRESENT, null,
                        base, null);
                BiFunction<String, String, RuleTestScenario> parse = (t, f) -> RuleTestCdt.parse(t,
                        f, null);
                Written w = RouteScenarioWriter.write(req, in, RouteCoverageCensus.run(in),
                        Map.<String, String> of()::get, parse, still, false);
                runs.set(0);
                return RouteScenarioWriter.sensitivity(req, w, RouteScenarioWriter.subject(in, req),
                        in, parse, still);
            }
            catch (IOException e)
            {
                throw new java.io.UncheckedIOException(e);
            }
        };
        assertEquals(RouteScenarioWriter.Sensitivity.NONE, run.apply("C == \"a\"", 1),
                "every candidate run: NONE");
        assertEquals(RouteScenarioWriter.Sensitivity.UNKNOWN,
                run.apply("C == \"a\"", -(RouteScenarioWriter.MAX_PER_ROW + 2)), "the per-row cut");
        assertTrue(runs.get() < RouteScenarioWriter.MAX_MUTATIONS, "the cut, not the budget");
        assertEquals(RouteScenarioWriter.Sensitivity.UNKNOWN,
                run.apply("C == \"a\"", RouteScenarioWriter.MAX_MUTATIONS / 2 + 1), "the budget");
        assertTrue(runs.get() >= RouteScenarioWriter.MAX_MUTATIONS, "the budget ran out: " + runs);
    }


    /**
     * LF-WRFIX4 H-1 - FDA-SD1205 DOT DM.RFXSTDTC ABSENT (and SD1202..1207, BE.BETERM, --TRT,
     * HO.HOTERM): completing a secondary block never re-adds the qualified target the route needs
     * ABSENT, nor a qualified route column of that block; the rest of the block is completed.
     */
    @Test
    void lf_h1_aDotAbsentTargetStaysAbsentInItsSecondaryBlock() throws IOException
    {
        StubStore st = store().dataset(SDTM, "DM", "Special Purpose", "STUDYID", "Req", "USUBJID",
                "Req", "RFXSTDTC", "Exp", "RFXENDTC", "Exp", "SEX", "Req");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9902", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "AETERM == \"bad\" and empty(DM.RFXSTDTC) and empty(DM.RFXENDTC)", "");
        Inputs in = new Inputs(RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule),
                List.of(), st, List.of());
        RouteCoverageCensus.Legitimacy legit = new RouteCoverageCensus.Legitimacy(in.store(),
                in.exceptions(), in.supplement());
        String text = RouteCoverageCensusTest.block("AE", List.of("STUDYID", "USUBJID", "AETERM"),
                "S | 1 | bad")
                + RouteCoverageCensusTest.block("DM", List.of("STUDYID", "USUBJID"), "S | 1");
        Request req = new Request("COREJ-SDTM-9902", Kind.DOT, "DM.RFXSTDTC", State.ABSENT, null,
                null, null);
        String out = RouteScenarioWriter.completeOthers(text, in, legit, rule, "COREJ-SDTM-9902",
                "AE", "sdtmig-3-4", RouteScenarioWriter.untouchable(req, rule),
                new StringBuilder());
        assertFalse(columnsIn(out, "DM").contains("RFXSTDTC"), "the target: " + out);
        assertFalse(columnsIn(out, "DM").contains("RFXENDTC"), "a qualified route column: " + out);
        assertTrue(columnsIn(out, "DM").contains("SEX"), "the rest is completed: " + out);
        assertTrue(RouteScenarioWriter.declaredAbsent(req).contains("DM.RFXSTDTC"));
    }


    /**
     * LF-WRFIX4 M-1 - FDA-SD0005-invalid-pool-LB (LBSEQ 1,1 fires the pool branch): a --SEQ the
     * rule reads keeps its values; an unread one is numbered per subject.
     */
    @Test
    void lf_m1_aReadSeqKeepsItsValues()
    {
        Inputs in = new Inputs(Map.of(), List.of(), store().dataset(SDTM, "LB", "Findings",
                "STUDYID", "Req", "USUBJID", "Req", "LBSEQ", "Req"), List.of());
        RouteCoverageCensus.Legitimacy legit = new RouteCoverageCensus.Legitimacy(in.store(),
                in.exceptions(), in.supplement());
        String t = RouteCoverageCensusTest.block("LB", List.of("USUBJID", "LBSEQ"), "1 | 1",
                "1 | 1");
        assertEquals(List.of("1", "1"), column(RouteScenarioWriter.sequences(t, legit, "sdtmig-3-4",
                new StringBuilder(), "LB", Set.of("LBSEQ")), "LB", "LBSEQ"));
        assertEquals(List.of("1", "2"), column(RouteScenarioWriter.sequences(t, legit, "sdtmig-3-4",
                new StringBuilder(), "LB", Set.of()), "LB", "LBSEQ"));
    }


    /** The planted store with the real store's provider, types and terms (the M-3 oracle). */
    private static RouteCoverageCensus.Store withRealProvider(StubStore aStore)
    {
        RouteCoverageCensus.Store real = RouteCoverageCensus.storeView();
        return new RouteCoverageCensus.Store()
        {

            @Override
            public ReachClassifier.Library library(String aPackageName)
            {
                return aStore.library(aPackageName);
            }


            @Override
            public @Nullable List<String> adamRequired(String aPackageName, String aStructure)
            {
                return real.adamRequired(aPackageName, aStructure);
            }


            @Override
            public @Nullable String dataType(String aPackageName, String aDataset, String aVariable)
            {
                return real.dataType(aPackageName, aDataset, aVariable);
            }


            @Override
            public Optional<net.cumba.corej.core.exec.MetadataProvider> provider(
                    net.cumba.corej.ruletest.cdt.ruletest.LibraryRef aRef)
            {
                return real.provider(aRef);
            }
        };
    }


    /**
     * Plan A's census over a written file: every missing name of every block, minus the route's.
     */
    private static List<String> reqGaps(Written aW, Inputs aIn, Set<String> aRouteOwn)
    {
        String rel = aW.family() + "/X/" + aW.name();
        List<String> out = new ArrayList<>();
        for (ScenarioReqColumnCensus.Block b : new ScenarioReqColumnCensus(
                f -> aIn.packages().get(f), ref -> aIn.store().provider(ref)).blocks(rel,
                        aW.family(), RuleTestCdt.parse(aW.text(), rel, null)))
        {
            assertNull(b.uncheckable(), b.dataset() + " is checkable: " + b);
            b.gaps().forEach(g -> g.missing().stream()
                    .filter(n -> !aRouteOwn.contains(b.dataset() + "." + n)
                            && !(b.primary() && aRouteOwn.contains(n)))
                    .forEach(n -> out.add(b.dataset() + "." + n + " " + g.kind())));
        }
        return out;
    }


    /**
     * LF-WRFIX4 M-3: plan A's own census, run over the writer's output, finds no Required /
     * Expected gap in any block - the primary AE, and the IG base's minimal DM (COREJ-SDTM-0021 EG
     * files).
     */
    @Test
    void lf_m3_planAsCensusFindsNoGapInAnSdtmBuild() throws IOException
    {
        StubStore st = store().dataset(SDTM, "DM", "Special Purpose", "STUDYID", "Req", "USUBJID",
                "Req");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9901", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        String base = "#library-ref standard=sdtmig version=3-4\n"
                + RouteCoverageCensusTest.block("AE",
                        List.of("STUDYID", "USUBJID", "AETERM", "E", "F"), "S | 1 | t | e | f")
                + RouteCoverageCensusTest.block("DM", List.of("STUDYID", "USUBJID"), "S | 1");
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        RouteCoverageCensus.Store store = withRealProvider(st);
        Written w = writeAt(edited("COREJ-SDTM-9901", Kind.COL, "C", State.PRESENT, base, List.of(),
                List.of(), edits(List.of(), List.of(), List.of(), List.of())), pk, store, Map.of());
        assertEquals(List.of(),
                reqGaps(w, new Inputs(pk, List.of(), store, List.of()), Set.of("C")), w.text());
        assertTrue(w.worksheet().contains("completed by plan A's census"), w.worksheet());
    }


    /**
     * LF-WRFIX4 M-3, ADaM subclass: a BDS time-to-event block (CNSR) is completed to what the
     * census's own structure and subclass detection require - not only the writer's BDS heuristic.
     */
    @Test
    void lf_m3_planAsCensusFindsNoGapInAnAdamTteBuild() throws IOException
    {
        StubStore st = new StubStore().dataset("ADAMIG 1.3", "ADTTE", "BASIC DATA STRUCTURE",
                "STUDYID", "Req", "USUBJID", "Req", "PARAMCD", "Req", "C", "Perm");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-ADAM-9900", "ADaMIG", "1.3",
                RouteCoverageCensusTest.domains("ADTTE"), "", "not empty(C) and STUDYID == \"S\"",
                "");
        String base = "#library-ref standard=adamig version=1-3\n" + RouteCoverageCensusTest.block(
                "ADTTE", List.of("STUDYID", "USUBJID", "PARAMCD", "AVAL", "CNSR"),
                "S | 1 | TTDEATH | 10 | 0");
        var pk = RouteCoverageCensusTest.packages("corej", "adamig-1-3", rule);
        RouteCoverageCensus.Store store = withRealProvider(st);
        Written w = writeAt(edited("COREJ-ADAM-9900", Kind.COL, "C", State.PRESENT, base, List.of(),
                List.of(), edits(List.of(), List.of(), List.of(), List.of())), pk, store, Map.of());
        assertEquals(List.of(),
                reqGaps(w, new Inputs(pk, List.of(), store, List.of()), Set.of("C")), w.text());
    }


    /**
     * LF-WRFIX4 M-2: a citation matches case-sensitively - English prose ("should be", "the age")
     * names no dataset BE and no column AGE (BE.TSVAL1=SDTMIG/3.4:56:53-54 was accepted).
     */
    @Test
    void lf_m2_proseNamesNoDatasetAndNoColumn() throws IOException
    {
        java.nio.file.Path docs = java.nio.file.Files.createTempDirectory("wrfix-docs-");
        String before = System.getProperty("cdisc.docs.dir");
        try
        {
            java.nio.file.Path layer = docs.resolve("text-layers/SDTMIG");
            java.nio.file.Files.createDirectories(layer);
            java.nio.file.Files.writeString(layer.resolve("3.4.tsv"),
                    "56\t53\ttext should be stored in TSVAL1 \n56\t54\tto TSVALn. \n"
                            + "57\t1\tthe age of the subject in the DM domain\n");
            System.setProperty("cdisc.docs.dir", docs.toString());
            Refused be = assertThrows(Refused.class, () -> RouteScenarioWriter.verifyCite("f",
                    "BE.TSVAL1", "SDTMIG/3.4:56:53-54", "SDTMIG 3.4"));
            assertTrue(be.getMessage().contains("name [BE]"), be.getMessage());
            Refused age = assertThrows(Refused.class, () -> RouteScenarioWriter.verifyCite("f",
                    "DM.AGE", "SDTMIG/3.4:57:1", "SDTMIG 3.4"));
            assertTrue(age.getMessage().contains("does not name AGE"), age.getMessage());
        }
        finally
        {
            if (before == null)
            {
                System.clearProperty("cdisc.docs.dir");
            }
            else
            {
                System.setProperty("cdisc.docs.dir", before);
            }
        }
    }


    /**
     * LF-WRFIX4 L-2 / L-3: a Y-or-null flag varies Y / blank, an NY-listed flag Y / N; a varied
     * --STDTC never ends after its --ENDTC; a base block that is not keyed to the primary is never
     * spread.
     */
    @Test
    void lf_l2_l3_flagsDatesAndSpreads()
    {
        RouteScenarioWriter.Typer t = new RouteScenarioWriter.Typer(Set.of(), n -> null, false,
                "LB", null, n -> null);
        assertEquals(List.of("Y", "", "Y"), t.varied("LBBLFL", 3));
        String text = RouteCoverageCensusTest.block("AE", List.of("USUBJID", "AESTDTC", "AEENDTC"),
                "1 | 2020-01-01 | 2020-01-01", "1 | 2020-01-03 | 2020-01-01");
        assertEquals(List.of("2020-01-01", "2020-01-03"),
                column(RouteScenarioWriter.startBeforeEnd(text, "AE", "AESTDTC"), "AE", "AEENDTC"));
        String two = RouteCoverageCensusTest.block("LB", List.of("USUBJID", "EPOCH"), "1 | A",
                "1 | B")
                + RouteCoverageCensusTest.block("SE", List.of("USUBJID", "EPOCH"), "1 | X");
        assertEquals(List.of("X"),
                column(RouteScenarioWriter.spreadKey(two, "LB", "EPOCH", "X",
                        new java.util.LinkedHashSet<>(List.of("A", "B")), Set.of()), "SE", "EPOCH"),
                "SE is a base block, not keyed by the BUILD");
    }


    private static List<String> columnsIn(String aText, String aBlock)
    {
        List<String> lines = CdtText.lines(aText);
        CdtText.Block b = CdtText.block(lines, aBlock);
        return b == null ? List.of() : CdtText.columns(lines, b);
    }


    /**
     * XL-WRFIX4 MED-1 - CDISC-SEND-0401 SJ.SJSTDTC on SJ: the primary's qualified member by its
     * bare name.
     */
    @Test
    void xl_med1_aQualifiedMemberOfThePrimaryIsOwnedByItsBareName()
    {
        Set<String> own = RouteScenarioWriter.ownNames(List.of("SJ.SJSTDTC", "DM.RPATHCD"), "SJ",
                "SJ");
        assertTrue(own.contains("SJSTDTC") && own.contains("SJ.SJSTDTC"), own.toString());
        assertTrue(own.contains("DM.RPATHCD") && !own.contains("RPATHCD"), own.toString());
    }


    /** XL-WRFIX4 LOW-1: a --SEQ the compiled rule reads (a None-listed name) keeps its values. */
    @Test
    void xl_low1_aSeqTheReadSurfaceReadsKeepsItsValues() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9898", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("LB"),
                "Requirements:\n  Variables:\n    None:\n    - \"LBSEQ\"\n",
                "not empty(C) and STUDYID == \"S\"", "");
        Inputs in = new Inputs(Map.of(), List.of(), store().dataset(SDTM, "LB", "Findings",
                "STUDYID", "Req", "USUBJID", "Req", "LBSEQ", "Req"), List.of());
        RouteCoverageCensus.Legitimacy legit = new RouteCoverageCensus.Legitimacy(in.store(),
                in.exceptions(), in.supplement());
        String t = RouteCoverageCensusTest.block("LB", List.of("USUBJID", "LBSEQ"), "1 | 1",
                "1 | 1");
        assertEquals(List.of("1", "1"), column(
                RouteScenarioWriter.sequences(t, legit, "sdtmig-3-4", new StringBuilder(), "LB",
                        Set.of(), RouteScenarioWriter.surface(rule, legit, "sdtmig-3-4", "LB")),
                "LB", "LBSEQ"));
    }


    /**
     * XL-WRFIX4 LOW-2 / LOW-3 / H-1 through plan A's census pass: a file the census cannot read
     * refuses the write; a template target (TRTxxP) owns its expansion; a DOT ABSENT target is
     * never added back; the rest of the block is completed.
     */
    @Test
    void xl_completeByCensusRefusesUnreadableKeepsTemplatesAndDotTargets() throws IOException
    {
        RouteCoverageCensus.Store store = withRealProvider(store());
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9897", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and STUDYID == \"S\"", "");
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        Inputs in = new Inputs(pk, List.of(), store, List.of());
        RouteCoverageCensus.Legitimacy legit = new RouteCoverageCensus.Legitimacy(store,
                in.exceptions(), in.supplement());
        String head = "#!RuleTest\n#test COREJ-SDTM-9897 expect=noViolation domain=AE\n"
                + "#library-ref standard=sdtmig version=3-4\n";
        Request dot = new Request("COREJ-SDTM-9897", Kind.DOT, "DM.RFXSTDTC", State.ABSENT, null,
                null, null);
        Refused unreadable = assertThrows(Refused.class,
                () -> RouteScenarioWriter.completeByCensus(head + "#library-include nowhere.cdt\n",
                        RouteCoverageCensusTest.block("AE", List.of("STUDYID"), "S"), in, legit,
                        rule, dot, "corej", "sdtmig-3-4", "AE", List.of("C"), "AE",
                        new StringBuilder()));
        assertTrue(unreadable.getMessage().contains("cannot read the written file"),
                unreadable.getMessage());
        String body = RouteCoverageCensusTest.block("AE",
                List.of("STUDYID", "DOMAIN", "USUBJID", "AESEQ", "AETERM", "C"),
                "S | AE | 1 | 1 | t | c")
                + RouteCoverageCensusTest.block("DM", List.of("STUDYID", "DOMAIN", "USUBJID"),
                        "S | DM | 1");
        String out = RouteScenarioWriter.completeByCensus(head, body, in, legit, rule, dot, "corej",
                "sdtmig-3-4", "AE", List.of("C"), "AE", new StringBuilder());
        assertFalse(columnsIn(out, "DM").contains("RFXSTDTC"), out);
        assertTrue(columnsIn(out, "DM").contains("SEX") && columnsIn(out, "AE").contains("AEDECOD"),
                out);
        Rule adam = RouteCoverageCensusTest.rule("COREJ-ADAM-9896", "ADaMIG", "1.3",
                RouteCoverageCensusTest.domains("ADSL"), "", "not empty(TRTxxP)", "");
        var apk = RouteCoverageCensusTest.packages("corej", "adamig-1-3", adam);
        Inputs ain = new Inputs(apk, List.of(), store, List.of());
        String adsl = RouteScenarioWriter.completeByCensus(
                "#!RuleTest\n#test COREJ-ADAM-9896 expect=noViolation domain=ADSL\n"
                        + "#library-ref standard=adamig version=1-3\n",
                RouteCoverageCensusTest.block("ADSL", List.of("STUDYID", "USUBJID"), "S | 1"), ain,
                legit, adam,
                new Request("COREJ-ADAM-9896", Kind.PAT, "TRTxxP", State.ABSENT, null, null, null),
                "corej", "adamig-1-3", "ADSL", List.of("TRTxxP"), "", new StringBuilder());
        assertFalse(columnsIn(adsl, "ADSL").contains("TRT01P"), "the template target: " + adsl);
        assertTrue(columnsIn(adsl, "ADSL").contains("AGE"), adsl);
    }


    /**
     * XL-WRFIX4 LOW-4 - COREJ-SEND-7096 (LBHE beside LBCH, --CAT read through domain="--"): a
     * column the rule reads unqualified at a secondary block's prefix is not completed there.
     */
    @Test
    void xl_low4_aSplitSiblingsReadColumnIsNotCompleted() throws IOException
    {
        StubStore st = store().dataset(SDTM, "LBCH", "Findings", "STUDYID", "Req", "USUBJID", "Req",
                "LBCAT", "Exp", "LBSPEC", "Exp").dataset(SDTM, "LBHE", "Findings", "STUDYID", "Req",
                        "USUBJID", "Req", "LBCAT", "Exp", "LBSPEC", "Exp");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9895", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("LBCH"), "", "LBCAT == \"x\"", "");
        Inputs in = new Inputs(RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule),
                List.of(), st, List.of());
        RouteCoverageCensus.Legitimacy legit = new RouteCoverageCensus.Legitimacy(in.store(),
                in.exceptions(), in.supplement());
        String text = RouteCoverageCensusTest.block("LBCH", List.of("STUDYID", "USUBJID", "LBCAT"),
                "S | 1 | x")
                + RouteCoverageCensusTest.block("LBHE", List.of("STUDYID", "USUBJID"), "S | 1");
        String out = RouteScenarioWriter.completeOthers(text, in, legit, rule, "COREJ-SDTM-9895",
                "LBCH", "sdtmig-3-4", Set.of(), new StringBuilder());
        assertFalse(columnsIn(out, "LBHE").contains("LBCAT"), out);
        assertTrue(columnsIn(out, "LBHE").contains("LBSPEC"), out);
    }


    /**
     * WR-FIX5 (2) - COREJ-SEND-3324 / 3325 (upper(--CAT) == upper(DOMAIN)): the pre-check tries the
     * row's peer values and the filler for the member, so a Check comparing two columns is measured
     * (it read NO-SENSITIVITY).
     */
    @Test
    void fx5_2_aPeerValueIsACandidate() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "DOMAIN", "Req", "AECAT", "Perm");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9894", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "not empty(AECAT) and upper(AECAT) == upper(DOMAIN)", "");
        String base = "#library-ref standard=sdtmig version=3-4\n" + RouteCoverageCensusTest.block(
                "AE", List.of("STUDYID", "DOMAIN", "USUBJID", "AETERM", "AECAT", "E", "F"),
                "S | AE | 1 | t | OTHER | e | f", "S | AE | 2 | t | OTHER | e | f");
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        Inputs in = new Inputs(pk, List.of(), st, List.of());
        Written w = RouteScenarioWriter.write(
                new Request("COREJ-SDTM-9894", Kind.COL, "DOMAIN", State.PRESENT, null, base, null),
                in, RouteCoverageCensus.run(in), Map.<String, String> of()::get,
                (t, f) -> RuleTestCdt.parse(t, f, null));
        assertTrue(w.worksheet().contains("sensitivity pre-check: differs"), w.worksheet());
    }


    /**
     * WR-FIX5 (sss) - COREJ-SDTM-7020 (DM.RFSTDTC added, the rule skipped every file): completion
     * never adds a column the rule lists in Variables.None.
     */
    @Test
    void fx5_sss_aNoneListedColumnIsNeverCompleted() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9893", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"),
                "Requirements:\n  Variables:\n    None:\n    - \"E\"\n",
                "not empty(C) and STUDYID == \"S\"", "");
        Written w = write(
                new Request("COREJ-SDTM-9893", Kind.COL, "C", State.PRESENT, null, null, null),
                rule, store(), Map.of());
        assertFalse(columnsIn(w.text(), "AE").contains("E"), w.text());
        assertTrue(columnsIn(w.text(), "AE").contains("F"), "the rest is completed: " + w.text());
    }


    /**
     * WR-FIX5 (vvv) - COREJ-ADAM-1003 (completed DESEQ fired), COREJ-SDTM-0121 / 0123 (18 AE
     * columns added): a cursor rule's file is completed in no block, plan A's census pass included;
     * the writer emits the plan A admission rows (MINIMAL-BY-DESIGN, RC-C9) instead.
     */
    @Test
    void fx5_vvv_aCursorRuleIsCompletedNowhereAndAdmitted() throws IOException
    {
        RouteCoverageCensus.Store store = withRealProvider(store());
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9892", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "AETERM == \"bad\" and empty(C) and var_label(\"AETERM\") == \"x\"", "");
        String base = "#library-ref standard=sdtmig version=3-4\n"
                + RouteCoverageCensusTest.block("AE", List.of("STUDYID", "USUBJID", "AETERM", "C"),
                        "S | 1 | bad | c")
                + RouteCoverageCensusTest.block("DM", List.of("STUDYID", "USUBJID"), "S | 1");
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        Written w = writeAt(edited("COREJ-SDTM-9892", Kind.COL, "C", State.PRESENT, base, List.of(),
                List.of(), edits(List.of(), List.of(), List.of(), List.of())), pk, store, Map.of());
        assertFalse(columnsIn(w.text(), "AE").contains("AEDECOD"), w.text());
        assertFalse(columnsIn(w.text(), "DM").contains("SEX"), w.text());
        List<String> rows = RouteScenarioWriter.admissionRows(w.text(),
                new Inputs(pk, List.of(), store, List.of()), rule, "COREJ-SDTM-9892", "corej",
                "corej/COREJ-SDTM-9892/" + w.name());
        assertFalse(rows.isEmpty(), "admission rows");
        assertTrue(rows.stream()
                .allMatch(r -> r.contains("\tMINIMAL-BY-DESIGN\tRC-C9: COREJ-SDTM-9892")
                        && r.startsWith("COREJ-SDTM-9892 corej hand ")),
                rows.toString());
        assertTrue(rows.stream().anyMatch(r -> r.contains("|DM|")), rows.toString());
    }


    /**
     * WR-FIX5 (ttt) - COREJ-SDTM-3265 (a realistic CP shape the IG bases lack): a TOGGLE named by
     * source= takes --set on its output; a BUILD declaration (--ct) stays refused on it.
     */
    @Test
    void fx5_ttt_aToggleTakesTheValueEdits() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9891", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "AETERM == \"bad\" and empty(C)", "");
        String src = "corej/COREJ-SDTM-9891/COREJ-SDTM-9891-invalid-AE.cdt";
        Map<String, String> texts = Map.of(src,
                text("COREJ-SDTM-9891", "violation", "",
                        RouteCoverageCensusTest.block("AE",
                                List.of("STUDYID", "USUBJID", "AETERM", "E", "F"),
                                "S | 1 | bad | e | f", "S | 2 | bad | e | f")));
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-4", rule);
        Request toggle = new Request("COREJ-SDTM-9891", Kind.COL, "C", State.PRESENT, src, null,
                null, List.of(), null, null, null, List.of(), null,
                edits(List.of(), List.of(), List.of("F@2=g"), List.of()));
        Written w = writeAt(toggle, pk, store(), texts);
        assertEquals(RouteScenarioWriter.Mode.TOGGLE, w.mode(), w.worksheet());
        assertEquals(List.of("f", "g"), column(w.text(), "AE", "F"), w.text());
        Refused ct = assertThrows(Refused.class,
                () -> writeAt(
                        new Request("COREJ-SDTM-9891", Kind.COL, "C", State.PRESENT, src, null,
                                null, List.of(), null, null, null, List.of(), null, edits(List.of(),
                                        List.of(), List.of(), List.of("sdtmct-2025-03-28"))),
                        pk, store(), texts));
        assertTrue(ct.getMessage().contains("BUILD declarations"), ct.getMessage());
    }


    /**
     * WR-FIX5 (1) / (uuu) - COREJ-SDTM-2187 (a paired RSTESTCD / RSTEST set), the ECOG row refused
     * "RSTEST not in C96781": RS test code and name are checked on the final text, so RSCAT set in
     * the same command, in any order, binds the instrument and the pair is checked together.
     */
    @Test
    void fx5_1_aPairedRsSetIsCheckedOnTheFinalText() throws IOException
    {
        RouteCoverageCensus.Store real = RouteCoverageCensus.storeView();
        StubStore st = new StubStore().dataset("SDTMIG 3.3", "RS", "Findings", "STUDYID", "Req",
                "USUBJID", "Req", "RSTESTCD", "Req", "RSTEST", "Req", "RSCAT", "Exp", "C", "Perm");
        RouteCoverageCensus.Store hybrid = new RouteCoverageCensus.Store()
        {

            @Override
            public ReachClassifier.Library library(String aPackageName)
            {
                return st.library(aPackageName);
            }


            @Override
            public @Nullable List<String> adamRequired(String aPackageName, String aStructure)
            {
                return null;
            }


            @Override
            public @Nullable Map<String, Set<String>> codelistTerms(String aPackageName,
                    String aDataset, String aVariable, List<String> aCtPackages)
            {
                return real.codelistTerms(aPackageName, aDataset, aVariable, aCtPackages);
            }


            @Override
            public Map<String, String> instrumentTerms(String aPackageName,
                    List<String> aCtPackages, String aQrsClass, String aRole, String aCategory)
            {
                return real.instrumentTerms(aPackageName, aCtPackages, aQrsClass, aRole, aCategory);
            }
        };
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9890", "SDTMIG", "3.3",
                RouteCoverageCensusTest.domains("RS"), "", "not empty(C) and STUDYID == \"S\"", "");
        var pk = RouteCoverageCensusTest.packages("corej", "sdtmig-3-3", rule);
        String base = "#library-ref standard=sdtmig version=3-3\n" + RouteCoverageCensusTest.block(
                "RS", List.of("STUDYID", "USUBJID", "RSTESTCD", "RSTEST", "RSCAT"),
                "S | 1 | X | X | OTHER");
        Written w = writeAt(
                edited("COREJ-SDTM-9890", Kind.COL, "C", State.PRESENT, base, List.of(), List.of(),
                        edits(List.of(), List.of(),
                                List.of("RSTEST@1=ECOG1-Performance Status", "RSTESTCD@1=ECOG101",
                                        "RSCAT@1=ECOG"),
                                List.of("sdtmct-2025-03-28"))),
                pk, hybrid, Map.of());
        assertEquals(List.of("ECOG101"), column(w.text(), "RS", "RSTESTCD"), w.text());
        assertEquals(List.of("ECOG1-Performance Status"), column(w.text(), "RS", "RSTEST"));
    }


    /**
     * WR-FIX5 (5) - CDISC-CG0019 fired on a generated Define keyed STUDYID / USUBJID only: where
     * the store serves no key structure, every block is keyed STUDYID, USUBJID (or POOLID) and its
     * own --SEQ, as far as it carries them (the fallback branch).
     */
    @Test
    void fx5_5_aGeneratedDefineKeysEachBlockNaturally()
    {
        Inputs in = new Inputs(Map.of(), List.of(), store(), List.of());
        String text = RouteCoverageCensusTest.block("AE",
                List.of("STUDYID", "USUBJID", "AESEQ", "AETERM"), "S | 1 | 1 | t", "S | 1 | 2 | t")
                + RouteCoverageCensusTest.block("DM", List.of("STUDYID", "USUBJID"), "S | 1");
        String xml = RouteScenarioWriter.define("generate", text, "sdtmig-3-4", "AE",
                new StringBuilder(), in);
        assertTrue(
                xml.contains("IT.AE.AESEQ\" OrderNumber=\"3\" Mandatory=\"No\" KeySequence=\"3\""),
                xml);
        assertTrue(
                xml.contains(
                        "IT.DM.USUBJID\" OrderNumber=\"2\" Mandatory=\"No\" KeySequence=\"2\""),
                xml);
        assertFalse(xml.contains("IT.AE.AETERM\" OrderNumber=\"4\" Mandatory=\"No\" KeySequence"),
                xml);
    }


    /** WR-FIX5 (6): an unbound Char column the CT and the IG example leave open is realistic. */
    @Test
    void fx5_6_anUnboundCharColumnIsRealistic()
    {
        RouteScenarioWriter.Typer t = new RouteScenarioWriter.Typer(Set.of(), n -> null, false,
                "AE", null, n -> null);
        assertEquals("HEADACHE", t.cell("AETERM"));
        assertEquals("PREDOSE", t.cell("AETPT"));
        assertEquals("001", t.cell("SITEID"));
        assertEquals("X", t.cell("ZZZ"), "a name the table does not know keeps the filler");
    }


    /** The full writer (state check, fill check, sensitivity pre-check) over planted inputs. */
    private static Written writeFull(Request aReq, Rule aRule, StubStore aStore, String aPkg)
    {
        Inputs in = new Inputs(RouteCoverageCensusTest.packages("corej", aPkg, aRule), List.of(),
                aStore, List.of());
        return RouteScenarioWriter.write(aReq, in, RouteCoverageCensus.run(in),
                Map.<String, String> of()::get, (t, f) -> RuleTestCdt.parse(t, f, null));
    }


    /**
     * WR-FIX5 (rrr) - COREJ-ADAM-1003 (a completed DESEQ matched by a cursor): a column the cursor
     * reads whose values are the writer's own fill refuses the write until accepted.
     */
    @Test
    void fx5_rrr_aCursorReadFillIsRefusedUnlessAccepted() throws IOException
    {
        StubStore st = store().dataset(SDTM, "AE", "Events", "AESEQ", "Req");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9889", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "AETERM == \"bad\" and empty(C) and var_label(\"AETERM\") != \"zzz\"", "");
        String base = "#library-ref standard=sdtmig version=3-4\n" + RouteCoverageCensusTest
                .block("AE", List.of("STUDYID", "USUBJID", "AETERM", "C"), "S | 1 | bad | c");
        Refused r = assertThrows(Refused.class,
                () -> writeFull(
                        edited("COREJ-SDTM-9889", Kind.COL, "C", State.PRESENT, base, List.of(),
                                List.of(), edits(List.of(), List.of(), List.of(), List.of())),
                        rule, st, "sdtmig-3-4"));
        assertTrue(r.getMessage().startsWith("FILL-DECIDES") && r.getMessage().contains("AE.AESEQ"),
                r.getMessage());
        Written w = writeFull(
                edited("COREJ-SDTM-9889", Kind.COL, "C", State.PRESENT, base, List.of(), List.of(),
                        new RouteScenarioWriter.Edits(List.of(), List.of(), List.of(), List.of(),
                                Map.of(), Map.of("AE.AESEQ", "an identifier, any value"))),
                rule, st, "sdtmig-3-4");
        assertTrue(
                w.worksheet().contains(
                        "AE.AESEQ (the writer's fill, rows [1]) - accepted: an identifier"),
                w.worksheet());
        assertTrue(w.text().contains("; fill accepted: AE.AESEQ"),
                "the #note records it: " + w.text());
        Refused stale = assertThrows(Refused.class, () -> writeFull(
                edited("COREJ-SDTM-9889", Kind.COL, "C", State.PRESENT, base, List.of(), List.of(),
                        new RouteScenarioWriter.Edits(List.of(), List.of(), List.of(), List.of(),
                                Map.of(),
                                Map.of("AE.AESEQ", "an identifier", "AE.NOPE", "a typo"))),
                rule, st, "sdtmig-3-4"));
        assertTrue(stale.getMessage().contains("AE.NOPE"), stale.getMessage());
        Refused empty = assertThrows(Refused.class,
                () -> writeFull(
                        edited("COREJ-SDTM-9889", Kind.COL, "C", State.PRESENT, base, List.of(),
                                List.of(),
                                new RouteScenarioWriter.Edits(List.of(), List.of(), List.of(),
                                        List.of(), Map.of(), Map.of("AE.AESEQ", " "))),
                        rule, st, "sdtmig-3-4"));
        assertTrue(empty.getMessage().contains("names its reason"), empty.getMessage());
    }


    /**
     * WR-FIX5 (rrr) - COREJ-CDASH-0823 (CMSTDAT / DM.RFICDAT dates the writer filled): a completed
     * column the Check compares is refused until an edit authors it.
     */
    @Test
    void fx5_rrr_aCheckReadCompletionIsRefusedUnlessAuthored() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9888", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and E == \"e\"", "");
        String base = "#library-ref standard=sdtmig version=3-4\n" + RouteCoverageCensusTest.block(
                "AE", List.of("STUDYID", "USUBJID", "AETERM", "C", "F"), "S | 1 | t | c | f");
        Refused r = assertThrows(Refused.class,
                () -> writeFull(
                        edited("COREJ-SDTM-9888", Kind.COL, "C", State.PRESENT, base, List.of(),
                                List.of(), edits(List.of(), List.of(), List.of(), List.of())),
                        rule, store(), "sdtmig-3-4"));
        assertTrue(r.getMessage().contains("AE.E"), r.getMessage());
        Written w = writeFull(
                edited("COREJ-SDTM-9888", Kind.COL, "C", State.PRESENT, base, List.of(), List.of(),
                        edits(List.of(), List.of(), List.of("E=e"), List.of())),
                rule, store(), "sdtmig-3-4");
        assertTrue(w.worksheet().contains("AE.E (the writer's fill) - authored by an edit"),
                w.worksheet());
    }


    /**
     * A store-list BUILD of C PRESENT whose Check reads the filled STUDYID, accepted (WR-FIX5
     * (rrr)) so the test measures what it names.
     */
    private static Request acceptingStudyid(String aRule)
    {
        return new Request(aRule, Kind.COL, "C", State.PRESENT, null, null, null, List.of(), null,
                null, null, List.of(), null, new RouteScenarioWriter.Edits(List.of(), List.of(),
                        List.of(), List.of(), Map.of(), Map.of("AE.STUDYID", "the test's filler")));
    }


    /**
     * FOLD-WRFIX5 M-3 - a partial edit of a read fill column: --set E@1 authors row 1 only, so the
     * write stays refused for row 2 (the Check decides on the writer's E there).
     */
    @Test
    void fold5_m3_aPartialEditLeavesTheOtherRowsFill() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9887", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "", "not empty(C) and E == \"e\"", "");
        String base = "#library-ref standard=sdtmig version=3-4\n" + RouteCoverageCensusTest.block(
                "AE", List.of("STUDYID", "USUBJID", "AETERM", "C", "F"), "S | 1 | t | c | f",
                "S | 2 | t | c | f");
        Refused r = assertThrows(Refused.class, () -> writeFull(
                edited("COREJ-SDTM-9887", Kind.COL, "C", State.PRESENT, base, List.of(), List.of(),
                        edits(List.of(), List.of(), List.of("E@1=e"), List.of())),
                rule, store(), "sdtmig-3-4"));
        assertTrue(r.getMessage().contains("AE.E rows [2]"), r.getMessage());
    }


    /**
     * FOLD-WRFIX5 M-2: a column the Check reads through a pattern (TRTxxP -> the completed TRT01P)
     * is a read fill like any other.
     */
    @Test
    void fold5_m2_aPatternReadFillIsRefused() throws IOException
    {
        StubStore st = new StubStore().adam("ADAMIG 1.3", "SUBJECT LEVEL ANALYSIS DATASET",
                "STUDYID", "USUBJID", "TRTxxP").dataset("ADAMIG 1.3", "ADSL",
                        "SUBJECT LEVEL ANALYSIS DATASET", "STUDYID", "Req", "USUBJID", "Req", "C",
                        "Perm");
        Rule rule = RouteCoverageCensusTest.rule("COREJ-ADAM-9886", "ADaMIG", "1.3",
                RouteCoverageCensusTest.domains("ADSL"), "",
                "not empty(C) and TRTxxP == \"PLACEBO\"", "");
        String base = "#library-ref standard=adamig version=1-3\n" + RouteCoverageCensusTest
                .block("ADSL", List.of("STUDYID", "USUBJID", "C"), "S | 1 | c");
        Refused r = assertThrows(Refused.class,
                () -> writeFull(
                        edited("COREJ-ADAM-9886", Kind.COL, "C", State.PRESENT, base, List.of(),
                                List.of(), edits(List.of(), List.of(), List.of(), List.of())),
                        rule, st, "adamig-1-3"));
        assertTrue(r.getMessage().contains("ADSL.TRT01P"), r.getMessage());
    }


    /**
     * FOLD-WRFIX5 M-5 - CDISC-CG0019 ($define_key_variables): a generated Define's KeySequence is
     * the writer's fill where the Check reads the Define keys - refused until authored or accepted.
     */
    @Test
    void fold5_m5_generatedDefineKeysAreAFillWhereTheCheckReadsThem() throws IOException
    {
        Rule rule = RouteCoverageCensusTest.rule("COREJ-SDTM-9885", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("AE"), "",
                "not empty(C) and not empty($define_key_variables)",
                "Bindings:\n- name: \"$define_key_variables\"\n  expression: \"define_key_variables()\"\n");
        assertTrue(RouteScenarioWriter.readsDefineKeys(rule));
        Request req = new Request("COREJ-SDTM-9885", Kind.COL, "C", State.PRESENT, null, SEQ_BASE,
                null, List.of(), null, null, null, List.of(), "generate",
                edits(List.of(), List.of(), List.of(), List.of()));
        Refused r = assertThrows(Refused.class, () -> writeFull(req, rule, store(), "sdtmig-3-4"));
        assertTrue(r.getMessage().contains("AE.KEYSEQUENCE"), r.getMessage());
    }


    /**
     * FOLD-WRFIX5 - CDISC-SEND-0114 (find_vars("/^COVAL[0-9]+$/")), CDISC-CG0562
     * (get_dataset_filtered_variables): a rule whose Check or bindings enumerate or filter variable
     * names is a name-scan rule (no completion, RC-C9) - decided from plan A's read surface tables,
     * not a hand list.
     */
    @Test
    void fold5_scansNamesFollowsTheReadSurface() throws IOException
    {
        Rule findVars = RouteCoverageCensusTest.rule("COREJ-SEND-9884", "SENDIG", "3.1.1",
                RouteCoverageCensusTest.domains("CO"), "", "not is_unique_set([USUBJID, $c])",
                "Bindings:\n- name: \"$c\"\n  expression: \"find_vars(\\\"/^COVAL[0-9]+$/\\\")\"\n");
        Rule filtered = RouteCoverageCensusTest.rule("COREJ-SDTM-9883", "SDTMIG", "3.4",
                RouteCoverageCensusTest.domains("LB"), "", "not is_unique_set([USUBJID, $t])",
                "Bindings:\n- name: \"$t\"\n  expression: \"get_dataset_filtered_variables("
                        + "key_name=\\\"role\\\", key_value=\\\"Timing\\\")\"\n");
        assertTrue(RouteScenarioWriter.scansNames(findVars), "find_vars");
        assertTrue(RouteScenarioWriter.scansNames(filtered), "get_dataset_filtered_variables");
        assertFalse(RouteScenarioWriter.scansNames(toggleRule()), "a plain Check");
    }


    /**
     * LF-WRFIX5 LOW-4 - FOLD-WRFIX5 M-5's restriction branch: a store key structure is kept,
     * restricted to the columns the block carries (AESTDTC absent), never swapped for the fallback.
     */
    @Test
    void lf5_aStoreKeyIsRestrictedToThePresentColumns()
    {
        StubStore st = store();
        RouteCoverageCensus.Store keyed = new RouteCoverageCensus.Store()
        {

            @Override
            public ReachClassifier.Library library(String aPackageName)
            {
                return st.library(aPackageName);
            }


            @Override
            public @Nullable List<String> adamRequired(String aPackageName, String aStructure)
            {
                return null;
            }


            @Override
            public List<String> keyVariables(String aPackageName, String aDataset)
            {
                return List.of("STUDYID", "USUBJID", "AETERM", "AESTDTC");
            }
        };
        Inputs in = new Inputs(Map.of(), List.of(), keyed, List.of());
        assertEquals(List.of("STUDYID", "USUBJID", "AETERM"), RouteScenarioWriter.naturalKeys(in,
                "sdtmig-3-4", "AE", List.of("STUDYID", "USUBJID", "AESEQ", "AETERM")));
    }


    /**
     * LF-WRFIX5 LOW-1: a read that carries only a pattern source survives as a Check read - a ${}
     * name and a computed find_vars argument (COMPUTED), a foreign -- name (WILDCARD); a message
     * fill does not.
     */
    @Test
    void lf5_patternOnlySourcesAreCheckReads()
    {
        for (RuleReadSurface.Source src : List.of(RuleReadSurface.Source.COMPUTED,
                RuleReadSurface.Source.WILDCARD))
        {
            assertEquals(Set.of(src), RouteScenarioWriter.checkReads(Set.of(src)), src.name());
        }
        assertEquals(Set.of(),
                RouteScenarioWriter.checkReads(Set.of(RuleReadSurface.Source.MESSAGE)));
    }
}
