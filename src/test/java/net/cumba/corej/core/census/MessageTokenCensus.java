package net.cumba.corej.core.census;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.authoring.AuthoredRuleAssembler.StandardVersion;
import net.cumba.corej.core.census.ReachClassifier.Library;
import net.cumba.corej.core.exec.DatasetIdentity;
import net.cumba.corej.core.exec.RuleSpecialiser;
import net.cumba.corej.core.exec.ScopeMatcher;
import net.cumba.corej.core.exec.ScopeVariableEntry;
import net.cumba.corej.core.gen.WildcardExpander;
import net.cumba.corej.core.model.Rule;
import net.cumba.datatable.study.DomainOfHead;
import org.jspecify.annotations.Nullable;

/**
 * The literal-placeholder census of the COREJ messages (rule round 2026-11-CG, lane X1): every
 * COREJ rule, every package it binds, every dataset of that package it reaches (the merge proof's
 * universe and Scope gate, {@link MergeEquivalenceArm#universe} /
 * {@link MergeEquivalenceArm#inScope}), every declared message template rendered as the report
 * renders it ({@link MergeMessageArm#rendered}: the rule specialised at the dataset, its tokens
 * resolved by the engine's own {@code MessageTokens}). A {@code --X} token left in a rendered text
 * is a literal placeholder the reader of the finding sees.
 *
 * <p>
 * One row per (rule, package, dataset, field) whose rendered text keeps a token, with the token
 * occurrence counts, the dataset kind (a dataset the SDTM Model names — RELREC, RELSUB, RELSPEC,
 * RELREF, POOLDEF, APRELSUB, SUPP--, SQ-- — records no name-slot reads by engine design, so its
 * message is never resolved) and whether the rule's {@code Requirements} can be met on the
 * dataset's IG variables.
 * </p>
 */
public final class MessageTokenCensus
{

    /** MessageTokens' token shape (MD-12), as {@link MergeMessageArm} reads it. */
    static final Pattern TOKEN = Pattern
            .compile("(?<![A-Za-z0-9_\\-])--[A-Z][A-Z0-9]{1,6}(?![A-Za-z0-9_\\-])");

    private MessageTokenCensus()
    {
    }

    /**
     * One rendered field keeping at least one token.
     *
     * @param id
     *            the rule
     * @param pkg
     *            the package ({@code name version})
     * @param dataset
     *            the dataset of the universe
     * @param kind
     *            {@code DOMAIN}, {@code MODEL} (a dataset the SDTM Model names), {@code SPONSOR},
     *            {@code ADAM}
     * @param field
     *            {@code Message}, {@code Message_Folded} or {@code Check.<level>}
     * @param tokens
     *            token → occurrence count in the rendered text
     * @param unread
     *            the tokens the rule's Check reads at a name slot on none of the non-model datasets
     *            of the package it reaches — a token the engine resolves nowhere
     * @param requirements
     *            {@code Y} when the Requirements can be met on the dataset's IG variables,
     *            {@code N} when they cannot, {@code ?} when the store does not list them
     * @param rendered
     *            the rendered text
     */
    public record Row(String id, String pkg, String dataset, String kind, String field,
            SortedMap<String, Integer> tokens, SortedSet<String> unread, String requirements,
            String rendered)
    {

        /** The row as a TSV line. */
        public String tsv()
        {
            StringBuilder t = new StringBuilder();
            tokens.forEach((k, v) -> t.append(t.isEmpty() ? "" : ",").append(k)
                    .append(v > 1 ? "x" + v : ""));
            return String.join("\t", id, pkg, dataset, kind, field, t,
                    unread.isEmpty() ? "-" : String.join(",", unread), requirements,
                    rendered.replace('\t', ' ').replace('\n', ' '));
        }
    }


    /**
     * The census result.
     *
     * @param pairs
     *            the (rule, package, dataset) pairs rendered
     * @param rows
     *            the rows keeping a token
     * @param unrendered
     *            the {@code rule@package} pairs that reached no dataset
     */
    public record Result(int pairs, List<Row> rows, List<String> unrendered)
    {
    }

    /**
     * Runs the census.
     *
     * @param aRules
     *            id → authored tree (COREJ)
     * @param aLibraries
     *            the store libraries per package
     * @return the result
     */
    public static Result run(Map<String, JsonNode> aRules, Function<String, Library> aLibraries)
    {
        List<Row> rows = new ArrayList<>();
        List<String> unrendered = new ArrayList<>();
        int pairs = 0;
        for (Map.Entry<String, JsonNode> e : aRules.entrySet())
        {
            String id = e.getKey();
            JsonNode tree = e.getValue();
            if (AuthoredRuleAssembler.isParked(tree))
            {
                continue;
            }
            for (StandardVersion sv : AuthoredRuleAssembler.standardsOf(tree))
            {
                String pkg = sv.name() + " " + sv.version();
                Rule rule = MergeEquivalenceArm.load(tree, sv, id);
                JsonNode scope = AuthoredRuleAssembler.scopeOf(tree, sv.name(), sv.version());
                SortedMap<String, String> universe = universe(pkg, aLibraries, List.of(scope));
                Library lib = pkg.toUpperCase(Locale.ROOT).startsWith("ADAM") ? null
                        : aLibraries.apply(pkg);
                List<String> reached = new ArrayList<>();
                SortedSet<String> readElsewhere = new TreeSet<>();
                for (Map.Entry<String, String> d : universe.entrySet())
                {
                    if (!MergeEquivalenceArm.inScope(rule, d.getKey(), d.getValue(), pkg))
                    {
                        continue;
                    }
                    reached.add(d.getKey());
                    if (!"MODEL".equals(kindOf(pkg, d.getKey())))
                    {
                        Rule spec = RuleSpecialiser.specialise(rule, null, d.getKey());
                        if (spec != null)
                        {
                            readElsewhere.addAll(spec.getNameSlotReads().keySet());
                        }
                    }
                }
                if (reached.isEmpty())
                {
                    unrendered.add(id + "@" + pkg);
                }
                for (String ds : reached)
                {
                    pairs++;
                    String kind = kindOf(pkg, ds);
                    String req = null;
                    for (Map.Entry<String, String> f : MergeMessageArm.rendered(rule, ds)
                            .entrySet())
                    {
                        SortedMap<String, Integer> tokens = tokens(f.getValue());
                        if (tokens.isEmpty())
                        {
                            continue;
                        }
                        if (req == null)
                        {
                            req = requirements(tree, lib, ds);
                        }
                        SortedSet<String> unread = new TreeSet<>(tokens.keySet());
                        unread.removeAll(readElsewhere);
                        rows.add(new Row(id, pkg, ds, kind, f.getKey(), tokens, unread, req,
                                f.getValue()));
                    }
                }
            }
        }
        return new Result(pairs, rows, unrendered);
    }

    /**
     * A dataset-name pattern of a Scope ({@code SUPP--}, {@code SQAP--}, {@code AP--}) → the
     * concrete dataset that stands for it (ScopeMatcher's strict {@code --} wildcard: SUPP plus two
     * characters, SQAP plus two, AP plus two).
     */
    static final Map<String, String> PATTERN_DATASETS = Map.of("SUPP--", "SUPPAE", "SQAP--",
            "SQAPMH", "AP--", "APMH");

    /**
     * The datasets of one package (name → class or structure): the merge proof's universe
     * ({@link MergeEquivalenceArm#universe}: the IG's datasets on our store, every explicit domain
     * the scopes name, the sponsor-defined stand-ins) plus, for each dataset-name pattern a scope
     * INCLUDES ({@link #PATTERN_DATASETS}), the concrete dataset that stands for it — a rule scoped
     * {@code SUPP--} otherwise reaches no dataset at all and is never rendered (CL-A3 LOW-1).
     */
    static SortedMap<String, String> universe(String aPackage, Function<String, Library> aLibraries,
            List<JsonNode> aScopes)
    {
        SortedMap<String, String> out = MergeEquivalenceArm.universe(aPackage, aLibraries,
                List.of(), aScopes);
        if (aPackage.toUpperCase(Locale.ROOT).startsWith("ADAM"))
        {
            return out;
        }
        for (JsonNode s : aScopes)
        {
            if (s == null)
            {
                continue;
            }
            s.path("Domains").path("Include").forEach(n ->
            {
                String d = PATTERN_DATASETS.get(n.asText().toUpperCase(Locale.ROOT));
                if (d != null)
                {
                    out.putIfAbsent(d, "");
                }
            });
        }
        return out;
    }


    /** The dataset kind of a universe member. */
    static String kindOf(String aPackage, String aDataset)
    {
        if (aPackage.toUpperCase(Locale.ROOT).startsWith("ADAM"))
        {
            return "ADAM";
        }
        if (MergeEquivalenceArm.SPONSOR.containsKey(aDataset))
        {
            return "SPONSOR";
        }
        return DomainOfHead.namedByTheModel(aDataset) ? "MODEL" : "DOMAIN";
    }


    /**
     * Whether the rule's {@code Requirements.Variables} can be met on the dataset's IG variables:
     * {@code N} when an {@code All} name, or every name of an {@code Any} group, is not among them
     * — the bind-time gate then withholds the rule there. A name is parsed as the gate parses it
     * ({@link ScopeVariableEntry#parse}: the {@code :type} tag dropped) and its {@code --} resolved
     * with the engine's variable prefix ({@link DatasetIdentity#variableWildcardPrefix}: the
     * dataset's own code, {@code ""} on a SUPP / SQ dataset).
     *
     * <p>
     * A QUALIFIED entry ({@code DM.RFSTDTC}, {@code SUPP--.QVAL}) counts as met (RV-X1 MED-1). The
     * gate decides it against the foreign dataset of the study in hand
     * ({@code ScopeMatcher.describeVariablesMismatch}: met when that dataset exists and carries the
     * variable), which no dataset name can tell; met is the answer that never invents an {@code N}
     * — a rule is withheld here only by a name of the dataset itself. Before, the entry was looked
     * up among the dataset's own variables and answered {@code N} everywhere. {@code None} /
     * {@code All_Or_None} are not read: they can only withhold more, so leaving them out errs
     * toward {@code Y} too.
     * </p>
     *
     * <p>
     * {@code ?} when the store does not list the dataset's variables.
     * </p>
     */
    static String requirements(JsonNode aTree, Library aLib, String aDataset)
    {
        JsonNode vars = aTree.path("Requirements").path("Variables");
        if (vars.isMissingNode() || vars.isEmpty())
        {
            return "Y";
        }
        if (aLib == null || !aLib.known() || !aLib.defines(aDataset))
        {
            return "?";
        }
        return requirements(aTree, aLib.variables(aDataset), aDataset);
    }


    /**
     * {@link #requirements(JsonNode, Library, String)} on a given variable set instead of the
     * store's — the ONE gate implementation the absent-name message census (the dataset's store
     * variables minus a name, {@code PLAN-corej-absent-column-message-instrument} section 2 (a))
     * and the route census (an {@code Any} member's absence, {@code PLAN-corej-route-coverage}
     * RC-C15) decide with, so no second copy of the gate can drift. Same reading: {@code Y} /
     * {@code N}, a qualified entry met, {@code None} / {@code All_Or_None} not read.
     *
     * @param aTree
     *            the authored rule
     * @param aVariables
     *            the variables the dataset carries (as the store names them)
     * @param aDataset
     *            the dataset, for the {@code --} prefix
     * @return {@code Y} or {@code N}
     */
    static String requirements(JsonNode aTree, java.util.Set<String> aVariables, String aDataset)
    {
        JsonNode vars = aTree.path("Requirements").path("Variables");
        if (vars.isMissingNode() || vars.isEmpty())
        {
            return "Y";
        }
        java.util.Set<String> have = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        have.addAll(aVariables);
        String prefix = gatePrefix(aVariables, aDataset);
        for (JsonNode n : vars.path("All"))
        {
            if (!met(n.asText(), have, prefix))
            {
                return "N";
            }
        }
        JsonNode any = vars.path("Any");
        List<JsonNode> groups = new ArrayList<>();
        if (!any.isEmpty() && any.get(0).isArray())
        {
            any.forEach(groups::add);
        }
        else if (!any.isEmpty())
        {
            groups.add(any);
        }
        for (JsonNode g : groups)
        {
            boolean ok = false;
            for (JsonNode n : g)
            {
                ok |= met(n.asText(), have, prefix);
            }
            if (!ok)
            {
                return "N";
            }
        }
        return "Y";
    }


    /**
     * The variable prefix a leading {@code --} resolves with, as the engine's requirements gate has
     * it ({@link DatasetIdentity#variableWildcardPrefix} on the table): the dataset's code,
     * {@code ""} on a SUPP / SQ dataset — and on an associated-persons dataset ({@code APMH}, an
     * {@code AP} code of four characters or more carrying {@code APID}) the parent's suffix
     * ({@code MH}), which the engine reads from the table and a bare name cannot tell (WR-FIX (j):
     * {@code --DY} on APMH is {@code MHDY}).
     *
     * @param aVariables
     *            the variables the dataset carries
     * @param aDataset
     *            the dataset (domain code)
     * @return the prefix, never null
     */
    static String gatePrefix(java.util.Set<String> aVariables, @Nullable String aDataset)
    {
        String prefix = DatasetIdentity.variableWildcardPrefix(null, aDataset);
        if (prefix == null)
        {
            return "";
        }
        String ds = prefix.toUpperCase(Locale.ROOT);
        boolean apid = aVariables.stream().anyMatch("APID"::equalsIgnoreCase);
        return ds.length() >= 4 && ds.startsWith("AP") && apid ? prefix.substring(2) : prefix;
    }


    /**
     * One Requirements entry against the dataset's variables (qualified: met, see above): a literal
     * is a name lookup ignoring case; a pattern entry — a {@code *} / {@code ?} glob, a {@code /…/}
     * regex, or the wildcard markers ({@code xx}, {@code zz}, {@code y}, {@code w}: {@code AyIND})
     * — is met when at least one variable matches it, exactly as the engine's gate compiles it
     * ({@code ScopeMatcher.scopeEntryPattern}: {@link ScopeMatcher#scopePattern}, else
     * {@link WildcardExpander#scopeVariableWildcardPattern}; WR-FIX (d), COREJ-ADAM-0650).
     */
    private static boolean met(String aEntry, java.util.Set<String> aHave, String aPrefix)
    {
        ScopeVariableEntry e = ScopeVariableEntry.parse(aEntry);
        if (e.isQualified())
        {
            return true;
        }
        String name = e.variable();
        String resolved = name.startsWith("--") ? aPrefix + name.substring(2) : name;
        Pattern pattern = ScopeMatcher.scopePattern(resolved);
        if (pattern == null)
        {
            pattern = WildcardExpander.scopeVariableWildcardPattern(resolved);
        }
        if (pattern != null)
        {
            Pattern p = pattern;
            return aHave.stream().anyMatch(v -> p.matcher(v).matches());
        }
        return aHave.contains(resolved);
    }


    /**
     * The {@code --X} tokens a rendered text prints literally, with their occurrence counts.
     *
     * <p>
     * A token inside a closed double-quoted span is <b>not</b> counted, on purpose: the engine's
     * {@code MessageTokens} never substitutes there (a quoted {@code "--STDTC"} talks about the
     * placeholder itself), so it is deliberate literal text, not an unrendered placeholder. An
     * <b>unterminated</b> quote (an odd quote count) is counted after its last quote, though:
     * {@code MessageTokens} toggles at every quote and so leaves the whole tail unsubstituted, and
     * the reader sees those tokens as printed placeholders (RV-R-3 LOW-8 — before, the census hid
     * the tail as quoted).
     * </p>
     */
    static SortedMap<String, Integer> tokens(String aText)
    {
        SortedMap<String, Integer> out = new TreeMap<>();
        String[] spans = aText.split("\"", -1);
        for (int i = 0; i < spans.length; i++)
        {
            // even spans are outside the quotes; the last span is outside or unterminated
            if (i % 2 != 0 && i < spans.length - 1)
            {
                continue;
            }
            Matcher m = TOKEN.matcher(spans[i]);
            while (m.find())
            {
                out.merge(m.group(), 1, Integer::sum);
            }
        }
        return out;
    }


    /**
     * Runs the census on a module tree.
     *
     * @param args
     *            {@code <module dir> <rows.tsv>}
     * @throws IOException
     *             when the tree cannot be read or the TSV written
     */
    public static void main(String[] args) throws IOException
    {
        Result r = run(PerDomainCopyCensus.readCorpus(Path.of(args[0])),
                PerDomainCopyMerge.lazyLibraries());
        List<String> lines = new ArrayList<>();
        r.rows().forEach(row -> lines.add(row.tsv()));
        // LF on every platform (PlatformLineEndingGuardTest)
        Files.writeString(Path.of(args[1]), lines.isEmpty() ? "" : String.join("\n", lines) + "\n",
                StandardCharsets.UTF_8);
        System.out.println("[msg-token-census] pairs " + r.pairs() + ", rows " + r.rows().size()
                + ", unrendered " + r.unrendered().size());
        r.unrendered().forEach(u -> System.out.println("  UNRENDERED " + u));
    }
}
