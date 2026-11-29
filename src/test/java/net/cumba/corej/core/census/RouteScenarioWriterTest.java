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
                (t, f) -> RuleTestCdt.parse(t, f, null));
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
        assertTrue(RouteScenarioWriter
                .declaredProblems("R-1", new Written(Mode.BUILD, "n", "corej", "", "", null, "AE",
                        "sdtmig-3-4", Set.of(), Set.of(),
                        Map.of("COL|P", RouteScenarioWriter.Declared.PRESENT), Map.of(), List.of()),
                        List.of(new Cover("R-1", Kind.COL, "P", State.PRESENT, "f", "sdtmig-3-4",
                                "AE", Legit.LEGIT, false, "noViolation")),
                        k -> false, k -> true)
                .stream().anyMatch(p -> p.contains("is masked")));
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
        assertEquals(List.of("1", "1"), column(w.text(), "AE", "AESEQ"));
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
}
