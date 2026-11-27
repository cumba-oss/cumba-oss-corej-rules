package net.cumba.corej.core.census;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.util.List;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.core.exec.EvaluationContext;
import net.cumba.corej.core.exec.RuleSpecialiser;
import net.cumba.corej.core.expr.CheckExpressionParser;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.expr.eval.BroadcastFold;
import net.cumba.corej.core.expr.eval.BroadcastFold.Verdict;
import net.cumba.corej.core.model.CheckConditionAll;
import net.cumba.corej.core.model.CheckConditionExpression;
import net.cumba.corej.core.model.CheckConditionNot;
import net.cumba.corej.core.model.Rule;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.testkit.MockTable;
import org.junit.jupiter.api.Test;

/**
 * The shared presence fold ({@code PLAN-corej-absent-column-message-instrument} section 2 (c),
 * {@code PLAN-corej-route-coverage} I5 / RC-C15): the roots with the {@code checkConditions()}
 * fallback, the library-gate stand-in, the refused stand-in-less table, the masked verdict.
 */
class PresenceFoldTest
{

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    /** A loaded, specialised synthetic rule with the given Check block, at dataset AE. */
    private static Rule rule(String aCheck) throws IOException
    {
        var tree = YAML.readTree("""
                Core:
                  Id: "COREJ-SDTM-9998"
                  Status: "Published"
                  Version: "1"
                Description: "synthetic"
                Severity: "Warning"
                Executability: "Fully Executable"
                Scope:
                  Domains:
                    Include:
                    - "ALL"
                """ + aCheck + """
                Outcome:
                  Message: "synthetic"
                Standards:
                - Organization: "COREJ"
                  Standards:
                  - Name: "SDTMIG"
                    Version: "3.4"
                    References:
                    - Origin: "COREJ Conformance Rules"
                      Rule_Identifier:
                        Id: "COREJ-SDTM-9998"
                        Version: "1"
                      Version: "1.0"
                """);
        Rule r = MergeEquivalenceArm.load(tree, AuthoredRuleAssembler.standardsOf(tree).getFirst(),
                "COREJ-SDTM-9998");
        return RuleSpecialiser.specialise(r, null, "AE");
    }


    private static IDataTable table(String... aColumns)
    {
        MockTable t = PresenceFold.table("AE", 2);
        for (String c : aColumns)
        {
            t.col(c, "a", "b");
        }
        return t.build();
    }


    /**
     * CL-TS MED-2 / RV-RC M2 (the K9 shape): {@code define_available() and not empty(C)} with C
     * present folds UNKNOWN with the stand-in — and FALSE without it, the provider-less census
     * context deciding the gate: the stand-in is load-bearing.
     */
    @Test
    void theLibraryGateStandInKeepsTheBranchUndecided() throws IOException
    {
        Rule spec = rule(
                "Check:\n  expression: >-\n    define_available() and not empty(AETERM)\n");
        EvaluationContext ctx = PresenceFold.context(spec, table("AETERM"), "AE");
        Expr root = PresenceFold.roots(spec).getFirst();
        assertEquals(Verdict.UNKNOWN, PresenceFold.fold(root, ctx, false));
        assertEquals(Verdict.FALSE, BroadcastFold.fold(root, ctx, false, false),
                "without the stand-in the gate folds FALSE (the instrument would be blind)");
        assertEquals(List.of(Verdict.UNKNOWN), PresenceFold.fold(spec, table("AETERM"), "AE"));
        Expr negated = CheckExpressionParser.parse("not library_available() or empty(AETERM)");
        assertEquals(Verdict.UNKNOWN, PresenceFold.fold(negated, ctx, false),
                "the stand-in is undecidable in either polarity");
    }


    /**
     * A leaf reading a {@code $}-binding stays UNKNOWN (the census context computes no binding; the
     * engine would refuse the operand); the constants fold to their values.
     */
    @Test
    void aBindingLeafStaysUndecidedAndTheConstantsDecide() throws IOException
    {
        Rule spec = rule("Check:\n  expression: >-\n    not empty(AETERM)\n");
        EvaluationContext ctx = PresenceFold.context(spec, table("AETERM"), "AE");
        Expr bound = CheckExpressionParser.parse("$valid == \"Y\" and not empty(AESCAT)");
        assertTrue(PresenceFold.readsBinding(bound));
        assertFalse(PresenceFold.readsBinding(CheckExpressionParser.parse("AETERM in [\"A\"]")));
        assertTrue(PresenceFold.readsBinding(CheckExpressionParser.parse("AETERM in [$a, \"B\"]")));
        assertEquals(Verdict.FALSE, PresenceFold.fold(bound, ctx, false),
                "the absent AESCAT still decides the conjunction");
        assertEquals(Verdict.UNKNOWN, PresenceFold.fold(
                CheckExpressionParser.parse("$valid == \"Y\" or not empty(AESCAT)"), ctx, false));
        assertEquals(Verdict.TRUE, PresenceFold.fold(PresenceFold.constant(true), ctx, false));
        assertEquals(Verdict.FALSE, PresenceFold.fold(PresenceFold.constant(false), ctx, false));
    }


    /** The stand-in replaces every gate under And / Or / Not and nothing else. */
    @Test
    void theStandInReplacesGatesOnly()
    {
        Expr e = CheckExpressionParser.parse(
                "not define_available() and (dictionary_available(\"MEDDRA\") or empty(AETERM))");
        Expr s = PresenceFold.standIn(e);
        String text = s.toString();
        assertFalse(text.contains("define_available") || text.contains("dictionary_available"),
                text);
        assertTrue(text.contains("AETERM") && text.contains(PresenceFold.STAND_IN), text);
        assertEquals(s, PresenceFold.standIn(e, x -> false));
        Expr also = PresenceFold.standIn(CheckExpressionParser.parse("empty(AETERM) or empty(X)"),
                x -> x.toString().contains("AETERM"));
        assertFalse(also.toString().contains("AETERM"), also.toString());
    }


    /** A table without the stand-in column is refused with a named failure, never folded. */
    @Test
    void aTableWithoutTheStandInIsRefused() throws IOException
    {
        Rule spec = rule("Check:\n  expression: >-\n    not empty(AETERM)\n");
        IDataTable bare = MockTable.of().name("AE").col("AETERM", "a").build();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PresenceFold.context(spec, bare, "AE"));
        assertTrue(e.getMessage().contains(PresenceFold.STAND_IN), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> PresenceFold.table("AE", 0));
    }


    /** An absent column decides its leaf by its own operator (D111); a present one does not. */
    @Test
    void anAbsentColumnDecidesAPresentOneDoesNot() throws IOException
    {
        Rule spec = rule("Check:\n  expression: >-\n    not empty(AESCAT) and AESCAT != \"X\"\n");
        assertEquals(List.of(Verdict.FALSE), PresenceFold.fold(spec, table("AETERM"), "AE"));
        assertEquals(List.of(Verdict.UNKNOWN),
                PresenceFold.fold(spec, table("AETERM", "AESCAT"), "AE"));
    }


    /** The roots: one per level of a level-keyed Check, in level order. */
    @Test
    void aLevelKeyedCheckHasOneRootPerLevel() throws IOException
    {
        Rule spec = rule("""
                Check:
                  WARNING:
                    expression: >-
                      not empty(AESCAT)
                  INFO:
                    expression: >-
                      not empty(AETERM)
                """);
        assertEquals(2, PresenceFold.roots(spec).size());
        assertEquals(List.of(Verdict.FALSE, Verdict.UNKNOWN),
                PresenceFold.fold(spec, table("AETERM"), "AE"));
    }


    /**
     * RV-RC M3 (the K19 shape): a rule with no compiled Check folds the authored expression leaves
     * of {@code checkConditions()}, nested forms walked; a rule with no condition has no root.
     */
    @Test
    void anUncompiledRuleFallsBackToTheAuthoredLeaves()
    {
        Expr a = CheckExpressionParser.parse("empty(A)");
        Expr b = CheckExpressionParser.parse("empty(B)");
        Rule r = new Rule();
        r.setCheck(new CheckConditionAll(List.of(new CheckConditionExpression(a, "empty(A)"),
                new CheckConditionNot(new CheckConditionExpression(b, "empty(B)")))));
        assertEquals(List.of(a, b), PresenceFold.roots(r));
        assertEquals(List.of(), PresenceFold.roots(new Rule()));
    }


    /**
     * Masked iff every variant folds the same definite value root by root; no root at all is live
     * (RV-RC M3); variants with different root counts are refused.
     */
    @Test
    void maskedNeedsTheSameDefiniteValueOnEveryRoot()
    {
        assertTrue(PresenceFold.masked(List.of(List.of(Verdict.FALSE, Verdict.TRUE),
                List.of(Verdict.FALSE, Verdict.TRUE))));
        assertFalse(PresenceFold.masked(List.of(List.of(Verdict.FALSE, Verdict.UNKNOWN),
                List.of(Verdict.FALSE, Verdict.UNKNOWN))));
        assertFalse(PresenceFold.masked(List.of(List.of(Verdict.FALSE), List.of(Verdict.TRUE))));
        assertFalse(PresenceFold.masked(List.of(List.of(), List.of())), "zero roots is live");
        assertFalse(PresenceFold.masked(List.of()));
        assertThrows(IllegalArgumentException.class, () -> PresenceFold
                .masked(List.of(List.of(Verdict.FALSE), List.of(Verdict.FALSE, Verdict.FALSE))));
    }


    /** {@code --} resolves to the prefix, upper-cased. */
    @Test
    void aTemplatedNameResolvesToThePrefix()
    {
        assertEquals("AESCAT", PresenceFold.resolved("--scat", "AE"));
        assertEquals("DOMAIN", PresenceFold.resolved(" DOMAIN ", "AE"));
    }
}
