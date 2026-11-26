package net.cumba.corej.core.census;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.authoring.AuthoredRuleAssembler.StandardVersion;
import net.cumba.corej.core.census.ReachClassifier.Library;
import net.cumba.corej.core.exec.RuleSpecialiser;
import net.cumba.corej.core.model.Rule;
import org.jspecify.annotations.Nullable;

/**
 * The MESSAGE arm of the merge proof (meta {@code PLAN-bugfix-corej-rule-per-domain-copies} 7.2;
 * lane FD-A3, RV-A3b HIGH-1): arms 1 and 2 compare no message, so a survivor whose report prints a
 * {@code --X} placeholder literally passed every gate. For every survivor of the map, every package
 * it binds and every dataset of that package it reaches (arm 1's universe and membership), each
 * declared message template — {@code Outcome.Message}, {@code Outcome.Message_Folded}, each Check
 * level's message — is rendered as the report renders it: the rule specialised at the dataset
 * ({@link RuleSpecialiser}), its tokens resolved by the engine's own {@code MessageTokens} (called,
 * never re-implemented). The members' templates from the before tree are rendered at the same pair.
 *
 * <p>
 * A {@code --X} token left in a rendered survivor message (outside a double-quoted span) is
 * {@code PRINTED}: {@code NEW} when the survivor prints it MORE OFTEN than any member reaching that
 * pair printed it in the same field — none counts as zero — red; else {@code PRE-EXISTING} (listed,
 * not red). Occurrences are counted, never merely the token type (CL-A3 MED-1: the survivor of
 * COREJ-CDASH-2202 printed {@code --OBJ} twice where each member printed it once — the merge's
 * neutral text of {@code FAOBJ} / {@code SROBJ} — and a set of token types read it as
 * pre-existing). Every rendered pair is written to the TSV (survivor, package, dataset, field,
 * rendered survivor text, then {@code member=rendered} per member reaching the pair), the input of
 * the list-driven text sweep.
 * </p>
 *
 * <p>
 * An excess on a dataset the SDTM Model names (RELREC, POOLDEF, SUPPQUAL, ...) whose tokens the
 * survivor's Check reads on the package's other datasets is listed as {@code MODEL-DATASET}, not
 * red: the engine resolves no token there by design, and the members' spelled-out names printed
 * none ({@link #readsOffModel}).
 * </p>
 *
 * <p>
 * A survivor package that reaches NO dataset is red too (CL-A3 LOW-1): its messages were never
 * rendered, so the arm said nothing about them. The universe is {@link MessageTokenCensus#universe}
 * — the merge proof's datasets plus the concrete stand-in of each dataset-name pattern a scope
 * includes ({@code SUPP--} → {@code SUPPAE}, {@code SQAP--} → {@code SQAPMH}, {@code AP--} →
 * {@code APMH}) — so a {@code SUPP--} survivor is rendered rather than silently skipped.
 * </p>
 */
public final class MergeMessageArm
{

    private static final Method RESOLVE = resolver();

    private MergeMessageArm()
    {
    }

    /**
     * The arm's verdict: rendered pairs, NEW printed tokens (red), pre-existing ones (listed), the
     * tokens a survivor adds only on a dataset the SDTM Model names (listed: see {@link #run}).
     */
    public record Verdict(int pairs, List<String> printed, List<String> preExisting,
            List<String> modelOnly, List<String> rows)
    {
    }

    /**
     * Runs the arm.
     *
     * @param aBefore
     *            the before corpus (id to authored tree)
     * @param aAfter
     *            the after corpus
     * @param aMap
     *            old id to survivor id
     * @param aLibraries
     *            the store libraries per package
     * @return the verdict
     */
    public static Verdict run(Map<String, JsonNode> aBefore, Map<String, JsonNode> aAfter,
            Map<String, String> aMap, Function<String, Library> aLibraries)
    {
        Map<String, List<String>> members = new TreeMap<>();
        aMap.forEach((old, s) -> members
                .computeIfAbsent(finalSurvivor(s, aMap, aAfter), _ -> new ArrayList<>()).add(old));
        List<String> printed = new ArrayList<>();
        List<String> pre = new ArrayList<>();
        List<String> model = new ArrayList<>();
        List<String> rows = new ArrayList<>();
        int pairs = 0;
        for (Map.Entry<String, List<String>> e : members.entrySet())
        {
            String s = e.getKey();
            JsonNode after = aAfter.get(s);
            if (after == null)
            {
                printed.add(s + ": the survivor is not in the after corpus");
                continue;
            }
            List<String> ids = new ArrayList<>(e.getValue());
            if (aBefore.containsKey(s))
            {
                ids.add(0, s);
            }
            for (StandardVersion sv : AuthoredRuleAssembler.standardsOf(after))
            {
                String pkg = sv.name() + " " + sv.version();
                Rule sRule = MergeEquivalenceArm.load(after, sv, s);
                Map<String, Rule> old = new LinkedHashMap<>();
                for (String m : ids)
                {
                    JsonNode t = aBefore.get(m);
                    if (t != null && AuthoredRuleAssembler.standardsOf(t).contains(sv))
                    {
                        old.put(m, MergeEquivalenceArm.load(t, sv, m));
                    }
                }
                List<JsonNode> scopes = new ArrayList<>(
                        MergeEquivalenceArm.scopesAt(aBefore, ids, sv));
                scopes.add(AuthoredRuleAssembler.scopeOf(after, sv.name(), sv.version()));
                SortedMap<String, String> universe = MessageTokenCensus.universe(pkg, aLibraries,
                        scopes);
                int reached = 0;
                java.util.Set<String> readElsewhere = readsOffModel(sRule, universe, pkg);
                for (Map.Entry<String, String> d : universe.entrySet())
                {
                    if (!MergeEquivalenceArm.inScope(sRule, d.getKey(), d.getValue(), pkg))
                    {
                        continue;
                    }
                    pairs++;
                    reached++;
                    Map<String, String> sText = rendered(sRule, d.getKey());
                    Map<String, Map<String, String>> mText = new LinkedHashMap<>();
                    old.forEach((m, r) ->
                    {
                        if (MergeEquivalenceArm.inScope(r, d.getKey(), d.getValue(), pkg))
                        {
                            mText.put(m, rendered(r, d.getKey()));
                        }
                    });
                    for (Map.Entry<String, String> f : sText.entrySet())
                    {
                        StringBuilder row = new StringBuilder(s).append('\t').append(pkg)
                                .append('\t').append(d.getKey()).append('\t').append(f.getKey())
                                .append('\t').append(flat(f.getValue()));
                        List<SortedMap<String, Integer>> memberCounts = new ArrayList<>();
                        mText.forEach((m, t) ->
                        {
                            String v = t.get(f.getKey());
                            row.append('\t').append(m).append('=').append(v == null ? "" : flat(v));
                            if (v != null)
                            {
                                memberCounts.add(MessageTokenCensus.tokens(v));
                            }
                        });
                        rows.add(row.toString());
                        SortedMap<String, Integer> left = MessageTokenCensus.tokens(f.getValue());
                        if (left.isEmpty())
                        {
                            continue;
                        }
                        String where = s + "@" + pkg + "/" + d.getKey() + " " + f.getKey() + ": "
                                + left.keySet();
                        SortedMap<String, Integer> added = introduced(left, memberCounts);
                        if (added.isEmpty())
                        {
                            pre.add(where);
                        }
                        else if ("MODEL".equals(MessageTokenCensus.kindOf(pkg, d.getKey()))
                                && readElsewhere.containsAll(added.keySet()))
                        {
                            model.add(where + " — introduced " + added);
                        }
                        else
                        {
                            printed.add(where + " — introduced " + added + " — \""
                                    + flat(f.getValue()) + "\"");
                        }
                    }
                }
                if (reached == 0)
                {
                    printed.add(s + "@" + pkg
                            + ": the survivor renders no dataset of the package (LOW-1 floor)");
                }
            }
        }
        if (pairs == 0)
        {
            printed.add("no pair rendered: the arm went blind (reach floor)");
        }
        return new Verdict(pairs, printed, pre, model, rows);
    }


    /**
     * The names the rule's Check reads at a name slot on the non-model datasets of the package it
     * reaches: a token among them that a survivor adds on a dataset the SDTM Model names is the
     * engine's literal there (it records no reads on such a dataset, {@code RuleSpecialiser}), not
     * a text the survivor wrote — the members spelled the name out (SEND 1063 / 1064's
     * {@code LBDTC}) and the survivor's {@code --DTC} resolves on every domain it reaches.
     */
    static java.util.Set<String> readsOffModel(Rule aRule, Map<String, String> aUniverse,
            String aPackage)
    {
        java.util.Set<String> out = new TreeSet<>();
        aUniverse.forEach((ds, cls) ->
        {
            if (!"MODEL".equals(MessageTokenCensus.kindOf(aPackage, ds))
                    && MergeEquivalenceArm.inScope(aRule, ds, cls, aPackage))
            {
                Rule spec = RuleSpecialiser.specialise(aRule, null, ds);
                if (spec != null)
                {
                    out.addAll(spec.getNameSlotReads().keySet());
                }
            }
        });
        return out;
    }


    /**
     * The survivor a map row ends at: a survivor later merged itself (W1's chains 7220 → 0469 →
     * 0379, 7237 → 7236 → 0379) is followed to the id the after corpus authors, so its own members
     * are compared with the final survivor rather than reported as a survivor that is gone.
     */
    static String finalSurvivor(String aSurvivor, Map<String, String> aMap,
            Map<String, JsonNode> aAfter)
    {
        String s = aSurvivor;
        java.util.Set<String> seen = new java.util.HashSet<>();
        while (!aAfter.containsKey(s) && aMap.containsKey(s) && seen.add(s))
        {
            s = aMap.get(s);
        }
        return s;
    }


    /**
     * The tokens a survivor text prints more often than every member text of the same field and
     * pair did (MED-1): token → the survivor's count minus the largest member count. A token no
     * member printed counts from zero, so with no member text at all every token is introduced.
     *
     * @param aSurvivor
     *            the survivor text's token counts
     * @param aMembers
     *            each member text's token counts
     * @return the introduced tokens with their excess, empty when the survivor adds none
     */
    static SortedMap<String, Integer> introduced(Map<String, Integer> aSurvivor,
            List<? extends Map<String, Integer>> aMembers)
    {
        SortedMap<String, Integer> out = new TreeMap<>();
        aSurvivor.forEach((token, count) ->
        {
            int most = 0;
            for (Map<String, Integer> m : aMembers)
            {
                most = Math.max(most, m.getOrDefault(token, 0));
            }
            if (count > most)
            {
                out.put(token, count - most);
            }
        });
        return out;
    }


    /** The rendered templates of a rule at a dataset, by field. */
    static Map<String, String> rendered(Rule aRule, String aDataset)
    {
        Rule spec = RuleSpecialiser.specialise(aRule, null, aDataset);
        Map<String, String> out = new LinkedHashMap<>();
        if (spec.getOutcome() != null)
        {
            put(out, "Message", spec, spec.getOutcome().getMessage());
            put(out, "Message_Folded", spec, spec.getOutcome().getMessageFolded());
        }
        if (spec.getCheckLevels() != null)
        {
            new TreeMap<>(spec.getCheckLevels())
                    .forEach((level, check) -> put(out, "Check." + level, spec, check.message()));
        }
        return out;
    }


    private static void put(Map<String, String> aOut, String aField, Rule aRule,
            @Nullable String aTemplate)
    {
        if (aTemplate != null)
        {
            aOut.put(aField, resolve(aRule, aTemplate));
        }
    }


    /** The engine's MessageTokens.resolve(Rule, String), package-private there, by reflection. */
    static String resolve(Rule aRule, String aTemplate)
    {
        try
        {
            Object r = RESOLVE.invoke(null, aRule, aTemplate);
            return r == null ? "" : r.toString();
        }
        catch (IllegalAccessException | InvocationTargetException e)
        {
            throw new IllegalStateException("MessageTokens.resolve failed", e);
        }
    }


    private static Method resolver()
    {
        try
        {
            Method m = Class.forName("net.cumba.corej.core.report.MessageTokens")
                    .getDeclaredMethod("resolve", Rule.class, String.class);
            m.setAccessible(true);
            return m;
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException("the engine's MessageTokens.resolve is not reachable",
                    e);
        }
    }


    private static String flat(String aText)
    {
        return aText.replace('\t', ' ').replace('\n', ' ');
    }


    /**
     * Runs the arm on two module trees; the map is the after tree's
     * {@code registers/rule-inventory/merged-rule-ids.tsv}.
     *
     * @param args
     *            {@code <before module dir> <after module dir> <rendered.tsv>}
     * @throws IOException
     *             when a tree cannot be read or the TSV written
     */
    public static void main(String[] args) throws IOException
    {
        Path before = Path.of(args[0]);
        Path after = Path.of(args[1]);
        Map<String, String> map = MergeEquivalenceArm.mapRows(after.resolve("registers")
                .resolve("rule-inventory").resolve("merged-rule-ids.tsv"));
        Verdict v = run(PerDomainCopyCensus.readCorpus(before),
                PerDomainCopyCensus.readCorpus(after), map, PerDomainCopyMerge.lazyLibraries());
        // LF on every platform (PlatformLineEndingGuardTest)
        Files.writeString(Path.of(args[2]),
                v.rows().isEmpty() ? "" : String.join("\n", v.rows()) + "\n",
                StandardCharsets.UTF_8);
        System.out.println("[merge-arm-msg] survivors " + new TreeSet<>(map.values()).size()
                + ", pairs rendered " + v.pairs() + ", rows " + v.rows().size() + ", PRINTED NEW "
                + v.printed().size() + ", PRINTED PRE-EXISTING " + v.preExisting().size()
                + ", MODEL-DATASET " + v.modelOnly().size());
        v.printed().forEach(p -> System.out.println("  NEW " + p));
        v.preExisting().forEach(p -> System.out.println("  PRE-EXISTING " + p));
        v.modelOnly().forEach(p -> System.out.println("  MODEL-DATASET " + p));
        if (!v.printed().isEmpty())
        {
            System.exit(1);
        }
    }
}
