package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.cumba.corej.core.expr.OperandKind;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.expr.eval.BroadcastFold;
import net.cumba.corej.core.expr.eval.FoldCapability;
import net.cumba.corej.core.expr.typed.TypeExpectations;
import net.cumba.corej.core.model.CompiledBinding;
import org.junit.jupiter.api.Test;

/**
 * The MUSTs guidelines §4.4 sets for the generated {@code COREJ} family only
 * ({@code PLAN-requirements-doctrine} row 12; owner decisions D2 / D4 and {@code O2}, 2026-10-05):
 * <ul>
 * <li><b>R-4.28 (d)</b> (REQ-3d, D4) — a keyed ordinary join's dataset is declared in
 * {@code Requirements.Datasets} too;</li>
 * <li><b>R-7.8</b>'s {@code COREJ} clause (REQ-5, D2) — an OPERAND pair {@code X op DS.X} is gated
 * on BOTH sides in {@code Requirements.Variables.All}, and carries no {@code Check}-side
 * {@code var_exists("DS.X")}. This AST check reads only a pair with a DOTTED side
 * ({@code operandPair}); a plain column-vs-column leaf ({@code X op Y}, e.g. a generated
 * {@code LBSTNRLO > LBSTNRHI}) is the absent-true detector's — since 2026-10-25 ({@code SVY OQ12},
 * {@code PLAN-value-semantics-ruled-unbuilt} VS3) it folds each side with its column absent
 * ({@code AbsentTrueLeafDetector.Shape.COLUMN_PAIR}). ⚠ Until then this sentence claimed the AST
 * check covered the plain pairs the detector could not fold (D39a) — nothing did;</li>
 * <li><b>R-4.11</b> as a MUST (REQ-6, D2) — a column read only by POSITIVE leaves of the top-level
 * conjunction (FALSE on the absent column, the runner's own fold) is in {@code All}; KEYs, marker
 * templates and presence-tested names excluded;</li>
 * <li><b>R-4.31</b> (REQ-11, {@code O2}: <i>"COREJ only. We might have a corpus sweep in future but
 * not now."</i>) — an {@code All} / {@code Any} entry over a column the rule reads in a typed
 * position carries {@code :N} (numeric) / {@code :C} (character), and no suffix without one.</li>
 * </ul>
 *
 * <p>
 * The family is landed (main 2026-10-26), so the corpus assertion bites on every shipped
 * {@code COREJ} rule; its population is asserted as an exact set against the release manifests,
 * read independently of this lint's walk ({@code PLAN-corpus-lint-blind-spots} D-L7). The SYNTHETIC
 * planted rules stay: one per MUST broken, plus a clean one, run through the same decision on every
 * build, so a decision that stops seeing a shape reds here before the corpus can hide it.
 * </p>
 *
 * <p>
 * ⚠ An expansion-template rule (a Check naming {@code xx} / {@code y} / {@code *}) is compiled per
 * expansion only, so its specialised form carries no compiled Check: R-4.31 reads its typed
 * positions from the authored conditions ({@link AbsentTrueLeafDetector#compiledRoots}), the same
 * fallback the absent-true detector takes (LB1, catalog G-26 / DC-3).
 * </p>
 */
class CorejFamilyRequirementsLintTest
{

    static final String FAMILY = "COREJ-";

    /**
     * D-L2 — R-4.31 lines OWED to the rule round, keyed (rule id, the {@code All} / {@code Any}
     * entry as written), consulted for R-4.31 lines only (an R-4.11 / R-7.8 line of the same rule
     * still reds), and asserted both ways: an owed key that no longer violates reds as "drop it".
     * Surfaced by LB1 (the template fallback): each rule reads the column in a typed position its
     * gate does not declare. The round empties this roster: emptied 2026-11-01 (PACK K rule round
     * G10.1) - COREJ-ADAM-0242 / 0243 declare AVAL:N, 0705 TRTEMFL:C, 0707 ONTRTFL:C (and the
     * catalog generator now reads a template's concrete typed positions as this lint does).
     */
    static final Set<String> R431_OWED = Set.of();

    private static final Set<Expr.BinOp> COMPARISONS = Set.of(Expr.BinOp.EQ, Expr.BinOp.NEQ,
            Expr.BinOp.LT, Expr.BinOp.GT, Expr.BinOp.LE, Expr.BinOp.GE);

    @Test
    void theLandedFamilyKeepsItsMusts() throws IOException
    {
        List<String> hits = new ArrayList<>();
        Set<String> walked = new TreeSet<>();
        Set<String> owedHit = new TreeSet<>();
        for (RequirementLintSupport.Shipped s : RequirementLintSupport.shipped().values())
        {
            if (s.id().startsWith(FAMILY))
            {
                walked.add(s.id());
                hits.addAll(violations(s));
                for (String[] line : r431Lines(s))
                {
                    if (R431_OWED.contains(line[0]))
                    {
                        owedHit.add(line[0]);
                    }
                }
            }
        }
        assertEquals(List.of(), hits, "a COREJ rule breaks a guidelines §4.4 COREJ MUST");
        // D-L2, both ways: every owed key still violates R-4.31; one that stopped is dropped
        List<String> stale = R431_OWED.stream().filter(k -> !owedHit.contains(k)).sorted()
                .map(k -> "drop it from R431_OWED, it no longer violates R-4.31: " + k).toList();
        assertEquals(List.of(), stale);
        // D-L7: the population is exactly the COREJ ids of the release manifests' packages, read
        // independently of the walk above (shipped = in a manifest package)
        assertEquals(releasedCorejIds(), walked,
                "the COREJ rules this lint walked differ from the released COREJ packages");
    }


    /** The COREJ rule ids of every package {@code packages.json} of the release tree lists. */
    static Set<String> releasedCorejIds() throws IOException
    {
        ObjectMapper mapper = new ObjectMapper();
        Path root = CorpusPaths.releaseRules();
        Set<String> ids = new TreeSet<>();
        for (JsonNode pkg : mapper.readTree(root.resolve("packages.json").toFile())
                .path("packages"))
        {
            if ("COREJ".equals(pkg.path("family").asText()))
            {
                mapper.readTree(root.resolve(pkg.path("file").asText()).toFile()).path("rules")
                        .fieldNames().forEachRemaining(id ->
                        {
                            if (id.startsWith(FAMILY))
                            {
                                ids.add(id);
                            }
                        });
            }
        }
        assertTrue(!ids.isEmpty(), "no COREJ package in " + root.resolve("packages.json"));
        return ids;
    }


    /**
     * The synthetic population: each MUST broken once reds exactly once; the clean rule is clean.
     */
    @Test
    void theSyntheticPopulationRedsEachMust()
    {
        String keys = ",\"All_Or_None\":[[\"USUBJID\",\"DM.USUBJID\"]]";
        String join = ",\"Match_Datasets\":[{\"Name\":\"DM\",\"Keys\":[\"USUBJID\"]}]";
        RequirementLintSupport.Shipped clean = rule("COREJ-T-OK",
                "{\"All\":[\"USUBJID\",\"AESEV:C\",\"AGE\",\"DM.AGE\"]" + keys + "}", "[\"DM\"]",
                join, "AESEV == \\\"SEVERE\\\" and AGE != DM.AGE");
        assertEquals(List.of(), violations(clean), "the clean planted rule");
        assertEquals(1,
                violations(rule("COREJ-T-3D",
                        "{\"All\":[\"USUBJID\",\"AESEV:C\",\"AGE\",\"DM.AGE\"]" + keys + "}", "",
                        join, "AESEV == \\\"SEVERE\\\" and AGE != DM.AGE")).size(),
                "R-4.28 (d)");
        assertEquals(1,
                violations(
                        rule("COREJ-T-5", "{\"All\":[\"USUBJID\",\"AESEV:C\",\"AGE\"]" + keys + "}",
                                "[\"DM\"]", join, "AESEV == \\\"SEVERE\\\" and AGE != DM.AGE"))
                                        .size(),
                "R-7.8 COREJ: one side ungated");
        assertEquals(1,
                violations(
                        rule("COREJ-T-6", "{\"All\":[\"USUBJID\",\"AGE\",\"DM.AGE\"]" + keys + "}",
                                "[\"DM\"]", join, "AESEV == \\\"SEVERE\\\" and AGE != DM.AGE"))
                                        .size(),
                "R-4.11 MUST: AESEV ungated");
        assertEquals(1,
                violations(rule("COREJ-T-11",
                        "{\"All\":[\"USUBJID\",\"AESEV\",\"AGE\",\"DM.AGE\"]" + keys + "}",
                        "[\"DM\"]", join, "AESEV == \\\"SEVERE\\\" and AGE != DM.AGE")).size(),
                "R-4.31: AESEV without :C");
        // LB1 (catalog G-26, DC-3): an expansion-template rule's specialised form has no compiled
        // Check, so its typed reads must come from the authored conditions — AVAL is read
        // numerically inside the arithmetic.
        String template = "R2AyLO != (AVAL / AyLO)";
        assertEquals(List.of(),
                violations(rule("COREJ-T-TPL", "{\"All\":[\"AVAL:N\"]}", "", "", template)),
                "R-4.31 on a template rule: AVAL gated :N where the template reads it numerically");
        assertEquals(1,
                violations(rule("COREJ-T-TPLB", "{\"All\":[\"AVAL\"]}", "", "", template)).size(),
                "R-4.31 on a template rule: AVAL without :N");
        // R431_OWED is consulted for R-4.31 lines only: an owed (id, entry) pair does not hide an
        // R-4.11 violation of the same rule. Since the roster was emptied (2026-11-01, round G10.1)
        // nothing is owed, so the former owed id shows both lines: R-4.11 (AESEV ungated) and
        // R-4.31 (AVAL without :N).
        assertEquals(2,
                violations(rule("COREJ-ADAM-0242", "{\"All\":[\"AVAL\"]}", "", "",
                        "AESEV == \\\"SEVERE\\\" and AVAL > 1")).size(),
                "R-4.11 and R-4.31 both visible once nothing is owed");
    }


    static List<String> violations(RequirementLintSupport.Shipped s)
    {
        List<String> out = new ArrayList<>();
        JsonNode body = s.body();
        Set<String> all = RequirementLintSupport.keys(RequirementLintSupport.entries(body, "All"));
        Set<String> datasets = RequirementLintSupport.keys(RequirementLintSupport.datasets(body));
        // R-4.28 (d)
        for (JsonNode entry : body.path("Match_Datasets"))
        {
            String name = entry.path("Name").asText("");
            boolean keyed = entry.path("Keys").size() > 0;
            if (keyed && !entry.path("Child").asBoolean(false) && !"RELREC".equalsIgnoreCase(name)
                    && !datasets.contains(name.toUpperCase(Locale.ROOT)))
            {
                out.add(s.id() + ": the keyed join " + name
                        + " is not declared in Requirements.Datasets (R-4.28 (d))");
            }
        }
        AbsentTrueLeafDetector.Probe probe = AbsentTrueLeafDetector.probe(s.rule());
        String checkText = body.path("Check").toString();
        Set<String> notPositive = new HashSet<>();
        Set<String> positive = new LinkedHashSet<>();
        Set<String> excluded = new HashSet<>();
        for (Expr root : AbsentTrueLeafDetector.compiledRoots(probe.spec()))
        {
            List<Expr> conjuncts = root instanceof Expr.And and ? and.parts() : List.of(root);
            for (AbsentTrueLeafDetector.Leaf leaf : RequirementLintSupport.leaves(root))
            {
                RequirementLintSupport.Presence p = RequirementLintSupport.presence(leaf);
                if (p != null)
                {
                    excluded.add(RequirementLintSupport
                            .key(AbsentTrueLeafDetector.written(p.name(), checkText)));
                    if (p.name().indexOf('.') > 0)
                    {
                        out.add(s.id() + ": a Check-side var_exists(\"" + p.name()
                                + "\") — a COREJ rule gates the joined column in All (R-7.8, D2)");
                    }
                    continue;
                }
                operandPair(leaf.expr(), all, checkText, s.id(), out);
                keys(leaf.expr(), excluded, checkText);
                Set<String> reads = FoldCapability.readColumnNames(leaf.expr());
                boolean topLevel = conjuncts.contains(leaf.expr()) || conjuncts.stream()
                        .anyMatch(c -> c instanceof Expr.Not n && n.inner() == leaf.expr());
                boolean isPositive = reads.size() == 1 && topLevel
                        && AbsentTrueLeafDetector.absentVerdict(leaf, reads.iterator().next(),
                                probe.ctx(), probe.expectations()) == BroadcastFold.Verdict.FALSE;
                for (String x : reads)
                {
                    String k = RequirementLintSupport
                            .key(AbsentTrueLeafDetector.written(x, checkText));
                    // an ADaM marker template or a glob (a lowercase marker, a `*`) is a wildcard
                    // pair template, excluded by REQ-6 — decided on the name AS READ, before the
                    // key
                    // upper-cases it (review round 1: the old upper-case test after key() was dead)
                    if (x.indexOf('*') >= 0 || !x.equals(x.toUpperCase(Locale.ROOT)))
                    {
                        excluded.add(k);
                    }
                    (isPositive ? positive : notPositive).add(k);
                }
            }
        }
        for (String k : positive)
        {
            if (!notPositive.contains(k) && !excluded.contains(k) && !all.contains(k))
            {
                out.add(s.id() + ": " + k + " is read only by positive top-level conjuncts and is"
                        + " not in Requirements.Variables.All (R-4.11, a MUST for COREJ)");
            }
        }
        for (String[] line : r431Lines(s, probe))
        {
            if (!R431_OWED.contains(line[0]))
            {
                out.add(line[1]);
            }
        }
        return out;
    }


    /** R-7.8 COREJ clause: {@code X op DS.X} is gated on both sides. */
    private static void operandPair(Expr e, Set<String> all, String checkText, String id,
            List<String> out)
    {
        if (e instanceof Expr.Binary b && COMPARISONS.contains(b.op())
                && b.left() instanceof Expr.Ref l && b.right() instanceof Expr.Ref r && isColumn(l)
                && isColumn(r)
                && (l.kind() == OperandKind.DOTTED_REF || r.kind() == OperandKind.DOTTED_REF))
        {
            for (Expr.Ref side : List.of(l, r))
            {
                String k = RequirementLintSupport
                        .key(AbsentTrueLeafDetector.written(side.name(), checkText));
                if (!all.contains(k))
                {
                    out.add(id + ": the OPERAND " + k + " of a column-vs-column comparison is not"
                            + " in Requirements.Variables.All (R-7.8, a MUST for COREJ)");
                }
            }
        }
    }


    private static boolean isColumn(Expr.Ref r)
    {
        return r.kind() == OperandKind.COLUMN || r.kind() == OperandKind.WILDCARD_COLUMN
                || r.kind() == OperandKind.DOTTED_REF;
    }


    /** The KEY columns of a call: unique-set members and {@code keys=} entries. */
    private static void keys(Expr e, Set<String> excluded, String checkText)
    {
        if (e instanceof Expr.Call c)
        {
            if (c.name().contains("unique_set") || c.name().contains("unique_relationship"))
            {
                FoldCapability.referencedColumnNames(c).forEach(n -> excluded.add(
                        RequirementLintSupport.key(AbsentTrueLeafDetector.written(n, checkText))));
            }
            Expr k = c.kwargs().get("keys");
            if (k != null)
            {
                FoldCapability.referencedColumnNames(k).forEach(n -> excluded.add(
                        RequirementLintSupport.key(AbsentTrueLeafDetector.written(n, checkText))));
            }
        }
    }


    /** The R-4.31 lines of a rule, each with its D-L2 key (id TAB entry as written). */
    static List<String[]> r431Lines(RequirementLintSupport.Shipped s)
    {
        return r431Lines(s, AbsentTrueLeafDetector.probe(s.rule()));
    }


    /**
     * R-4.31: a typed read carries its suffix; a suffix carries a typed read. A rule with no
     * compiled Check (an expansion template) also takes the expectations of its authored conditions
     * (LB1).
     */
    private static List<String[]> r431Lines(RequirementLintSupport.Shipped s,
            AbsentTrueLeafDetector.Probe probe)
    {
        List<String[]> out = new ArrayList<>();
        TypeExpectations t = probe.expectations();
        TypeExpectations authored = null;
        if (probe.spec().getCheckExpr() == null && probe.spec().getCheckLevelExprs() == null)
        {
            Map<String, Expr> bindings = new LinkedHashMap<>();
            for (CompiledBinding b : probe.spec().bindingOrder())
            {
                bindings.put(b.name(), b.expression());
            }
            authored = TypeExpectations.of(AbsentTrueLeafDetector.compiledRoots(probe.spec()),
                    bindings);
        }
        for (String facet : List.of("All", "Any"))
        {
            for (String entry : RequirementLintSupport.entries(s.body(), facet))
            {
                String e = entry.trim();
                String name = AbsentTrueLeafDetector
                        .specialised(e.contains(":") ? e.substring(0, e.lastIndexOf(':')) : e);
                String suffix = e.contains(":")
                        ? e.substring(e.lastIndexOf(':') + 1).toUpperCase(Locale.ROOT)
                        : "";
                Set<TypeExpectations.Expectation> x = EnumSet
                        .noneOf(TypeExpectations.Expectation.class);
                x.addAll(t.expectationsOf(name));
                if (authored != null)
                {
                    x.addAll(authored.expectationsOf(name));
                }
                boolean numeric = x.contains(TypeExpectations.Expectation.NUMERIC);
                boolean character = !numeric && x.contains(TypeExpectations.Expectation.CHARACTER);
                String want = numeric ? "N" : character ? "C" : "";
                String have = suffix.startsWith("N") ? "N" : suffix.startsWith("C") ? "C" : "";
                if (!want.equals(have))
                {
                    out.add(new String[]
                    {
                            s.id() + "\t" + e,
                            s.id() + ": " + e + " — the rule reads " + name
                                    + (want.isEmpty() ? " in no typed position" : " as " + want)
                                    + " (R-4.31, a MUST for COREJ)"
                    });
                }
            }
        }
        return out;
    }


    private static RequirementLintSupport.Shipped rule(String id, String variables, String datasets,
            String join, String check)
    {
        return RequirementLintSupport.synthetic(id, "{\"Core\":{\"Id\":\"" + id + "\"},"
                + "\"Sensitivity\":\"Record\",\"Requirements\":{\"Variables\":" + variables
                + (datasets.isEmpty() ? "" : ",\"Datasets\":" + datasets) + "}" + join
                + ",\"Check\":{\"expression\":\"" + check
                + "\"},\"Outcome\":{\"Message\":\"m\",\"Output_Variables\":[\"USUBJID\"]}}");
    }
}
