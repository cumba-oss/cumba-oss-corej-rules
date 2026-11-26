package net.cumba.corej.core.census;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.census.PerDomainCopyCensus.Census;
import net.cumba.corej.core.census.PerDomainCopyCensus.CopySet;
import net.cumba.corej.core.census.PerDomainCopyCensus.SetClass;
import net.cumba.corej.core.expr.CheckExpressionParser;
import net.cumba.corej.core.expr.ExpressionException;
import net.cumba.corej.core.expr.ExpressionPrinter;
import net.cumba.corej.core.expr.OperandKind;
import net.cumba.corej.core.expr.ast.Expr;
import net.cumba.corej.core.expr.ast.Expr.BinOp;

/**
 * The census's spelling normal form of a {@code Check} expression (meta
 * {@code PLAN-bugfix-corej-rule-per-domain-copies} 3.2; RV-MRGb HIGH-1): two copies of one check
 * may be <em>spelled</em> differently — {@code COREJ-SDTM-0621} wrote
 * {@code not VSSTAT == "NOT DONE"} where its 40 siblings write {@code --STAT != "NOT DONE"} (A2
 * merged the 41 into {@code COREJ-SDTM-0153}) — and a textual key would leave such a copy out of
 * its set (and its domain firing after the merge).
 *
 * <p>
 * The expression is parsed and printed back ({@link ExpressionPrinter}, the inverse of the parser:
 * whitespace, redundant parentheses and the {@code !} / {@code &&} / {@code ||} synonyms fall away
 * — the engine compiles the same tree), after the {@link Rewrite}s the census takes
 * ({@link #TAKEN}). A rewrite is taken only when (a) it was <b>measured</b> to change the census
 * ({@link #main}: which members each one adds) and (b) the engine answers both spellings alike on
 * every scenario of every rule that carries the shape, planted columns included
 * ({@code CheckSpellingEquivalenceGuardTest}) — never by reading the operator table alone. The
 * specialisation signature ({@link PerDomainCopyCensus#signature}) prints through the same form, so
 * the merge proof (7.2 arm 1) compares the spelling-normal Check too; the guard is what makes that
 * blindness safe.
 * </p>
 */
public final class CheckSpelling
{

    /** A spelling rewrite. */
    public enum Rewrite
    {

        /** {@code not a == b} → {@code a != b}. */
        NOT_EQ,

        /** {@code not a != b} → {@code a == b}. */
        NOT_NEQ,

        /** {@code not a in L} → {@code a not in L}. */
        NOT_IN,

        /** {@code not a not in L} → {@code a in L}. */
        NOT_NOT_IN,

        /** {@code not a =~ /r/} → {@code a !~ /r/}. */
        NOT_MATCH,

        /** {@code not a !~ /r/} → {@code a =~ /r/}. */
        NOT_NMATCH,

        /** {@code not not x} → {@code x}. */
        DOUBLE_NOT,

        /**
         * The operands of {@code and} / {@code or} in one canonical order — by their printed text —
         * so {@code a and b} and {@code b and a} key alike, <b>only where every operand of that
         * {@code and} / {@code or} {@linkplain #cannotError cannot raise an ERROR}</b> (CL-MRG
         * MED-1, 2026-11-24). The engine's {@code and} / {@code or} skip the remaining operands
         * once the row mask is decided, and a skipped operand raises no ERROR
         * ({@code ExprCompiler.compileAnd} / {@code compileOr}): with an operand that can ERROR
         * (the column-type gate of {@code X == "Y"} on a numeric {@code X}, a regex, a date, a
         * join), the order decides ERROR against no ERROR — measured on the engine
         * ({@code CheckSpellingEquivalenceGuardTest}, probe {@link #AND_OR_ORDER_ANY}). ⚠ The
         * census applies it to the NEUTRAL text ({@code --X}, {@link PerDomainCopyCensus#spelled}):
         * ordered by the domain's own names, {@code AEX} / {@code DM.X} would sort differently from
         * {@code CEX} / {@code DM.X} and split one set (measured 2026-11-23, FD-MRG2).
         */
        AND_OR_ORDER,

        /**
         * The operand order of EVERY {@code and} / {@code or}, error-capable operands included — ⛔
         * never taken: it changes ERROR outcomes (CL-MRG MED-1, measured with the guard's type
         * plants). Kept as the probe that reproduces that measurement
         * ({@code -Dcorej.spelling.probe=NOT_EQ,AND_OR_ORDER_ANY}) and for the near-miss report.
         */
        AND_OR_ORDER_ANY
    }

    /**
     * The rewrites the census takes: measured ({@link #main}, at the A1 snapshot) and proven equal
     * on the engine ({@code CheckSpellingEquivalenceGuardTest}): {@code NOT_EQ} over plain operands
     * (+1 member, {@code COREJ-SDTM-0621}; FD-MRG) and {@code AND_OR_ORDER} on the neutral text
     * over operands that cannot ERROR (+4 members, 0 lost: {@code 1532} / {@code 0659},
     * {@code 7025} / {@code 0259}…, CDASH {@code 3430} / {@code 3093}…; FD-MRG3, CL-MRG MED-1). ⛔
     * The unrestricted order ({@link Rewrite#AND_OR_ORDER_ANY}, FD-MRG2: +16 members) is NOT taken:
     * the guard's type plants measured it to move ERROR outcomes ({@code COREJ-CDASH-4212} under
     * {@code 3016}: 73 outcomes ERROR as written, none under the survivor's order), so its
     * error-capable groups ({@code 0393}… / {@code 0150}…, {@code 2953}… / {@code 0628}…,
     * {@code 6302}… / {@code 2702}, {@code 3575} / {@code 0653}…, CDASH {@code 4212} /
     * {@code 3016}) stay separate sets — the near-miss report lists them. Measured to change
     * nothing at the snapshot (so never taken: an unmeasured equivalence is a guess): the others.
     */
    public static final Set<Rewrite> TAKEN = Set
            .copyOf(EnumSet.of(Rewrite.NOT_EQ, Rewrite.AND_OR_ORDER));

    private CheckSpelling()
    {
    }


    /**
     * The spelling normal form of an expression text: parsed, rewritten, printed. A text the parser
     * refuses is returned unchanged (the census then keys it as written).
     *
     * @param aText
     *            the expression text
     * @param aRewrites
     *            the rewrites to apply
     * @return the normal form
     */
    public static String canonical(String aText, Set<Rewrite> aRewrites)
    {
        Expr parsed;
        try
        {
            parsed = CheckExpressionParser.parse(aText);
        }
        catch (ExpressionException | IllegalArgumentException e)
        {
            return aText;
        }
        return ExpressionPrinter.print(rewrite(parsed, aRewrites));
    }


    /**
     * The tree with the rewrites applied, bottom-up.
     *
     * @param aExpr
     *            the expression
     * @param aRewrites
     *            the rewrites to apply
     * @return the rewritten tree (the same instance where nothing applies)
     */
    public static Expr rewrite(Expr aExpr, Set<Rewrite> aRewrites)
    {
        return switch (aExpr)
        {
        case Expr.Not n -> negate(rewrite(n.inner(), aRewrites), aRewrites);
        case Expr.And a -> new Expr.And(ordered(all(a.parts(), aRewrites), aRewrites));
        case Expr.Or o -> new Expr.Or(ordered(all(o.parts(), aRewrites), aRewrites));
        case Expr.Binary b -> new Expr.Binary(b.op(), rewrite(b.left(), aRewrites),
                rewrite(b.right(), aRewrites));
        case Expr.Call c ->
        {
            Map<String, Expr> kw = new LinkedHashMap<>();
            c.kwargs().forEach((k, v) -> kw.put(k, rewrite(v, aRewrites)));
            yield new Expr.Call(c.name(), all(c.args(), aRewrites), kw);
        }
        case Expr.Ref r -> r;
        case Expr.Lit l -> l;
        };
    }


    /** Whether {@link #rewrite} changes anything in the tree. */
    static boolean applies(Expr aExpr, Set<Rewrite> aRewrites)
    {
        return !ExpressionPrinter.print(rewrite(aExpr, aRewrites))
                .equals(ExpressionPrinter.print(aExpr));
    }


    /**
     * The measurement (RV-MRGb HIGH-1: "by measuring, never by guessing"): the census of a module's
     * {@code rules-src} keyed as written, printed only, printed with each rewrite alone and with
     * all of them — per configuration the sets and the members of the merge classes, and every
     * member a configuration adds to the as-written census, with its set; plus, per rewrite, the
     * Published COREJ Checks it applies to at all.
     *
     * With {@code --near-miss <out.tsv> [module dir]} it writes only the near-miss report
     * ({@link #nearMissTsv}) — what {@code scripts/gen-per-domain-copy-census.sh} runs beside the
     * census, so a new error-capable order variant is visible (CL-MRG2).
     *
     * @param args
     *            {@code [module dir]} (default: {@link CorpusPaths#moduleDir()}), or
     *            {@code --near-miss <out.tsv> [module dir]}
     * @throws IOException
     *             when the corpus cannot be read
     */
    public static void main(String[] args) throws IOException
    {
        if (args.length > 0 && "--near-miss".equals(args[0]))
        {
            if (args.length < 2)
            {
                throw new IllegalArgumentException("--near-miss <out.tsv> [module dir]");
            }
            Path module = args.length > 2 ? Path.of(args[2]) : CorpusPaths.moduleDir();
            List<NearMiss> groups = nearMissGroups(PerDomainCopyCensus.readCorpus(module));
            Path out = Path.of(args[1]);
            if (out.getParent() != null)
            {
                Files.createDirectories(out.getParent());
            }
            Files.writeString(out, nearMissTsv(groups), StandardCharsets.UTF_8);
            System.out.println("[check-spelling] near-miss groups: " + groups.size() + " ("
                    + groups.stream().filter(NearMiss::orderOnly).count()
                    + " differ only in an and / or operand order) -> " + out);
            return;
        }
        Path module = args.length > 0 ? Path.of(args[0]) : CorpusPaths.moduleDir();
        SortedMap<String, JsonNode> corpus = PerDomainCopyCensus.readCorpus(module);
        Map<String, Set<Rewrite>> configs = new LinkedHashMap<>();
        configs.put("PRINT", EnumSet.noneOf(Rewrite.class));
        for (Rewrite r : Rewrite.values())
        {
            configs.put("PRINT+" + r, EnumSet.of(r));
        }
        configs.put("PRINT+ALL", safe());
        configs.put("TAKEN", TAKEN);
        Map<String, String> base = membership(PerDomainCopyCensus.census(corpus, null));
        System.out.println("[check-spelling] AS-WRITTEN: "
                + summary(PerDomainCopyCensus.census(corpus, null)));
        for (Map.Entry<String, Set<Rewrite>> c : configs.entrySet())
        {
            Census census = PerDomainCopyCensus.census(corpus, c.getValue());
            Map<String, String> now = membership(census);
            SortedMap<String, String> added = new TreeMap<>();
            now.forEach((id, set) ->
            {
                if (!set.equals(base.get(id)))
                {
                    added.put(id, base.getOrDefault(id, "-") + " -> " + set);
                }
            });
            Set<String> lost = new TreeSet<>(base.keySet());
            lost.removeAll(now.keySet());
            System.out.println("[check-spelling] " + c.getKey() + ": " + summary(census)
                    + ", members moved/added " + added.size() + ", lost " + lost.size());
            added.forEach((id, how) -> System.out.println("    + " + id + "  " + how));
            lost.forEach(id -> System.out.println("    - " + id));
        }
        nearMisses(corpus);
        for (Rewrite r : Rewrite.values())
        {
            List<String> hits = new ArrayList<>();
            corpus.forEach((id, tree) ->
            {
                if (PerDomainCopyCensus.familyOf(id) != null
                        && "Published".equals(tree.path("Core").path("Status").asText())
                        && checkTexts(tree.path("Check")).stream().anyMatch(t -> appliesTo(t, r)))
                {
                    hits.add(id);
                }
            });
            System.out.println("[check-spelling] " + r + " applies to " + hits.size()
                    + " Published COREJ Check(s): " + hits);
        }
    }

    /**
     * A near-miss group: members of one family that agree on every compared field but the Check,
     * whose neutral Checks differ in print but carry the same bag of names, literals and functions.
     *
     * @param family
     *            the COREJ family
     * @param spellings
     *            each printed neutral Check (all rewrites but the unrestricted order applied) → its
     *            member ids, sorted
     */
    public record NearMiss(String family, SortedMap<String, List<String>> spellings)
    {

        /**
         * Whether the spellings differ only in the operand order of an {@code and} / {@code or}
         * ({@link Rewrite#AND_OR_ORDER_ANY} keys them alike): an order the census refuses because
         * an operand can ERROR (CL-MRG MED-1) — decided by hand (A3), never keyed alike.
         *
         * @return whether the group is an error-capable order variant
         */
        public boolean orderOnly()
        {
            Set<Rewrite> any = EnumSet.allOf(Rewrite.class);
            Set<String> keyed = new TreeSet<>();
            spellings.keySet().forEach(t -> keyed.add(canonical(t, any)));
            return keyed.size() == 1;
        }
    }

    /**
     * The near-miss report as TSV: {@code family}, {@code order_only}, {@code spelling},
     * {@code ids} — one row per spelling of a group, groups numbered in their order.
     *
     * @param aGroups
     *            the groups ({@link #nearMissGroups})
     * @return the TSV text
     */
    public static String nearMissTsv(List<NearMiss> aGroups)
    {
        StringBuilder out = new StringBuilder("group\tfamily\torder_only\tspelling\tids\n");
        int n = 0;
        for (NearMiss g : aGroups)
        {
            n++;
            for (Map.Entry<String, List<String>> e : g.spellings().entrySet())
            {
                out.append(n).append('\t').append(g.family()).append('\t').append(g.orderOnly())
                        .append('\t').append(e.getKey().replace('\t', ' ')).append('\t')
                        .append(String.join(",", e.getValue())).append('\n');
            }
        }
        return out.toString();
    }


    private static void nearMisses(Map<String, JsonNode> aCorpus)
    {
        List<NearMiss> groups = nearMissGroups(aCorpus);
        for (NearMiss g : groups)
        {
            System.out.println("[check-spelling] NEAR-MISS (same fields, same token bag, "
                    + g.spellings().size() + " spellings" + (g.orderOnly() ? ", order only" : "")
                    + "):");
            g.spellings().forEach((text, ids) -> System.out.println("    " + ids + "  " + text));
        }
        System.out.println("[check-spelling] near-miss groups: " + groups.size());
    }


    /**
     * The spellings no rewrite names yet: members of one family that agree on every compared field
     * but the Check, whose neutral Checks (all rewrites applied) differ in print but carry the same
     * bag of names, literals and functions — a reordering or a spelling the census would miss.
     *
     * @param aCorpus
     *            id → authored tree
     * @return the groups of two or more spellings, in key order
     */
    public static List<NearMiss> nearMissGroups(Map<String, JsonNode> aCorpus)
    {
        Map<String, Map<String, List<String>>> groups = new TreeMap<>();
        aCorpus.forEach((id, tree) ->
        {
            String family = PerDomainCopyCensus.familyOf(id);
            if (family == null || !"Published".equals(tree.path("Core").path("Status").asText()))
            {
                return;
            }
            PerDomainCopyCensus.Member m = PerDomainCopyCensus.Member.of(id, family, tree, safe());
            com.fasterxml.jackson.databind.node.ObjectNode view = PerDomainCopyCensus
                    .comparedView(m.neutral());
            JsonNode check = view.remove("Check");
            List<String> texts = checkTexts(check == null ? view.objectNode() : check);
            if (texts.isEmpty())
            {
                return;
            }
            List<String> printed = new ArrayList<>();
            List<String> bag = new ArrayList<>();
            for (String t : texts)
            {
                try
                {
                    Expr e = rewrite(CheckExpressionParser.parse(t), safe());
                    printed.add(ExpressionPrinter.print(e));
                    tokens(e, bag);
                }
                catch (ExpressionException | IllegalArgumentException x)
                {
                    printed.add(t);
                    bag.add(t);
                }
            }
            bag.sort(null);
            String key = family + "|" + net.cumba.corej.core.LegScopes.sortedText(view) + "|" + bag;
            groups.computeIfAbsent(key, _ -> new TreeMap<>())
                    .computeIfAbsent(String.join(" ;; ", printed), _ -> new ArrayList<>()).add(id);
        });
        List<NearMiss> out = new ArrayList<>();
        groups.forEach((key, g) ->
        {
            if (g.size() >= 2)
            {
                SortedMap<String, List<String>> sorted = new TreeMap<>();
                g.forEach((text, ids) -> sorted.put(text, ids.stream().sorted().toList()));
                out.add(new NearMiss(key.substring(0, key.indexOf('|')), sorted));
            }
        });
        return out;
    }


    /**
     * Every rewrite but {@link Rewrite#AND_OR_ORDER_ANY}: the near-miss report must still show the
     * order groups the census refuses (an error-capable operand order, CL-MRG MED-1).
     */
    private static Set<Rewrite> safe()
    {
        Set<Rewrite> out = EnumSet.allOf(Rewrite.class);
        out.remove(Rewrite.AND_OR_ORDER_ANY);
        return out;
    }


    private static void tokens(Expr aExpr, List<String> aOut)
    {
        switch (aExpr)
        {
        case Expr.Not n -> tokens(n.inner(), aOut);
        case Expr.And a -> a.parts().forEach(p -> tokens(p, aOut));
        case Expr.Or o -> o.parts().forEach(p -> tokens(p, aOut));
        case Expr.Binary b ->
        {
            tokens(b.left(), aOut);
            tokens(b.right(), aOut);
        }
        case Expr.Call c ->
        {
            aOut.add("f:" + c.name());
            c.args().forEach(x -> tokens(x, aOut));
            c.kwargs().forEach((k, v) ->
            {
                aOut.add("k:" + k);
                tokens(v, aOut);
            });
        }
        case Expr.Ref r -> aOut.add("r:" + r.name());
        case Expr.Lit l -> aOut.add("l:" + l.value());
        }
    }


    /** id → the set key + class of its merge-class set (UNION / SEV-SPLIT / REWRITE / LSF). */
    private static Map<String, String> membership(Census aCensus)
    {
        Map<String, String> out = new TreeMap<>();
        for (CopySet s : aCensus.sets())
        {
            if (s.setClass() == SetClass.NEAR || s.setClass() == SetClass.VERSION_CHECK)
            {
                continue;
            }
            s.ids().forEach(id -> out.put(id, s.key() + " " + s.setClass().label()));
        }
        return out;
    }


    private static String summary(Census aCensus)
    {
        Map<String, Integer> byClass = new TreeMap<>();
        int members = 0;
        for (CopySet s : aCensus.sets())
        {
            byClass.merge(s.setClass().label(), 1, Integer::sum);
            if (s.setClass() != SetClass.NEAR && s.setClass() != SetClass.VERSION_CHECK)
            {
                members += s.ids().size();
            }
        }
        return aCensus.sets().size() + " sets " + byClass + ", merge-class members " + members;
    }


    private static List<String> checkTexts(JsonNode aCheck)
    {
        List<String> out = new ArrayList<>();
        if (aCheck.isObject())
        {
            aCheck.properties().forEach(e ->
            {
                if ("expression".equals(e.getKey()) && e.getValue().isTextual())
                {
                    out.add(e.getValue().asText());
                }
                else
                {
                    out.addAll(checkTexts(e.getValue()));
                }
            });
        }
        return out;
    }


    private static boolean appliesTo(String aText, Rewrite aRewrite)
    {
        try
        {
            return applies(CheckExpressionParser.parse(aText), EnumSet.of(aRewrite));
        }
        catch (ExpressionException | IllegalArgumentException e)
        {
            return false;
        }
    }


    private static List<Expr> all(List<Expr> aParts, Set<Rewrite> aRewrites)
    {
        List<Expr> out = new ArrayList<>(aParts.size());
        aParts.forEach(p -> out.add(rewrite(p, aRewrites)));
        return out;
    }


    private static List<Expr> ordered(List<Expr> aParts, Set<Rewrite> aRewrites)
    {
        boolean any = aRewrites.contains(Rewrite.AND_OR_ORDER_ANY);
        if (!any && !(aRewrites.contains(Rewrite.AND_OR_ORDER)
                && aParts.stream().allMatch(CheckSpelling::cannotError)))
        {
            return aParts;
        }
        List<Expr> out = new ArrayList<>(aParts);
        out.sort(java.util.Comparator.comparing(ExpressionPrinter::print));
        return out;
    }


    /**
     * Whether evaluating {@code aExpr} can never raise an ERROR, so its place in an {@code and} /
     * {@code or} cannot decide one (CL-MRG MED-1): {@code empty(X)} / {@code is_missing(X)} of a
     * plain column ({@code Primitives.empty}: no type gate; an absent column folds to a constant),
     * {@code var_exists("X")} (a metadata read), {@code not} of such, and {@code and} / {@code or}
     * of such only. Everything else — a comparison (the column-type gate), a regex, a date, a
     * {@code num()}, a dotted or {@code $} read, any other call — is taken to be able to ERROR. An
     * allow-list on purpose: a kind joins it only with a measurement on the engine.
     *
     * @param aExpr
     *            the expression (an operand of an {@code and} / {@code or})
     * @return whether it cannot ERROR
     */
    static boolean cannotError(Expr aExpr)
    {
        return switch (aExpr)
        {
        case Expr.Not n -> cannotError(n.inner());
        case Expr.And a -> a.parts().stream().allMatch(CheckSpelling::cannotError);
        case Expr.Or o -> o.parts().stream().allMatch(CheckSpelling::cannotError);
        case Expr.Call c -> c.args().size() == 1 && c.kwargs().isEmpty() && switch (c.name())
        {
        case "empty", "is_missing" -> plainColumn(c.args().get(0));
        case "var_exists" -> c.args().get(0) instanceof Expr.Lit l
                && l.kind() == Expr.LitKind.STRING;
        default -> false;
        };
        default -> false;
        };
    }


    /**
     * A plain column read: an authored name or a {@code --} name, never {@code $}, dotted, a
     * {@code ${…}} template or a {@code *} / {@code **} wildcard. ⚠ The classifier puts the
     * wildcard test first ({@code OperandClassifier}), so a self-domain dotted read on the census's
     * neutral text ({@code SV.SVX} in an SV rule becomes {@code SV.--X}) is a
     * {@code WILDCARD_COLUMN} — the name is read too (CL-MRG2 NIT).
     */
    static boolean plainColumn(Expr aExpr)
    {
        return aExpr instanceof Expr.Ref r
                && (r.kind() == OperandKind.COLUMN || r.kind() == OperandKind.WILDCARD_COLUMN)
                && !r.name().contains(".") && !r.name().contains("${") && !r.name().contains("*");
    }


    /**
     * An operand a negation rewrite may flip across (CL-MRG LOW-3): a plain column
     * ({@link #plainColumn}) or a string / number literal. ⛔ Not a {@code $} binding, a dotted read
     * or a call: {@code upper(X) == "A"} on an operand that resolves to NO vector answers the empty
     * mask for {@code ==} and {@code !=} alike ({@code ExprCompiler.compileFoldEquality}), so
     * {@code not upper(X) == "A"} fires every row where {@code upper(X) != "A"} fires none; the
     * plain path negates per row ({@code Primitives.equality}), so there the two agree.
     */
    private static boolean plainOperand(Expr aExpr)
    {
        return plainColumn(aExpr) || (aExpr instanceof Expr.Lit l
                && (l.kind() == Expr.LitKind.STRING || l.kind() == Expr.LitKind.NUMBER));
    }


    private static Expr negate(Expr aInner, Set<Rewrite> aRewrites)
    {
        if (aInner instanceof Expr.Not inner && aRewrites.contains(Rewrite.DOUBLE_NOT))
        {
            return inner.inner();
        }
        if (aInner instanceof Expr.Binary b && plainOperand(b.left()) && plainOperand(b.right()))
        {
            BinOp flipped = switch (b.op())
            {
            case EQ -> aRewrites.contains(Rewrite.NOT_EQ) ? BinOp.NEQ : null;
            case NEQ -> aRewrites.contains(Rewrite.NOT_NEQ) ? BinOp.EQ : null;
            case IN -> aRewrites.contains(Rewrite.NOT_IN) ? BinOp.NOT_IN : null;
            case NOT_IN -> aRewrites.contains(Rewrite.NOT_NOT_IN) ? BinOp.IN : null;
            case MATCH -> aRewrites.contains(Rewrite.NOT_MATCH) ? BinOp.NMATCH : null;
            case NMATCH -> aRewrites.contains(Rewrite.NOT_NMATCH) ? BinOp.MATCH : null;
            default -> null;
            };
            if (flipped != null)
            {
                return new Expr.Binary(flipped, b.left(), b.right());
            }
        }
        return new Expr.Not(aInner);
    }
}
