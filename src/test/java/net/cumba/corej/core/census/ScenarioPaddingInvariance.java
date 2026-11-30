package net.cumba.corej.core.census;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.cumba.corej.core.exec.DatasetResolver;
import net.cumba.corej.core.exec.Violation;
import net.cumba.corej.core.metadata.CdiscDomainResolver;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.RunEnvironment;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner.EvalOutcome;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner.ScenarioEvaluation;
import net.cumba.corej.ruletest.cdt.ruletest.SidecarResolver;
import net.cumba.datatable.view.OverlayDataTable;
import org.jspecify.annotations.Nullable;

/**
 * The padding harness ({@code PLAN-corej-minimal-fixture-req-column-scan} section 2 (d), OD-3,
 * RV-MFX2 M7): for a scenario with missing columns its rule does not read — the census's N names
 * ({@link ScenarioReqColumnCensus}), of a class-N block and of a class-R block alike — a padded
 * copy of the scenario carries those columns, and original and copy run through the corpus's own
 * scenario runner ({@link ScenarioRunner#evaluate}); their <b>finding rows</b> must be identical.
 *
 * <ul>
 * <li><b>The pad list is a parameter</b> (default: the census's unread names), so a control can
 * force a column the read surface does see into it (CL-A M3).</li>
 * <li><b>Pad values are non-blank</b> (M7 (i), F7: an absent column is a dataset-level constant
 * whose value is the read's default, so a column padded with blanks reads like the absent one under
 * the fold and could reveal no read): for each variable the most frequent non-blank value the
 * corpus's own {@code -igex} stamps carry for that name at that standard and version
 * ({@link #fromStamps}), else a non-blank literal of the variable's likely type.</li>
 * <li><b>What a finding row is:</b> its row, its values, its severity, its group key and the
 * columns it names, plus the run's own facts (executed, errored, the violation count, the reason it
 * did not run, the stop) — never the record-identity decoration a padded {@code USUBJID} or
 * {@code --SEQ} would fill in ({@code usubjid}, {@code seq}, {@code keys}): those come from the
 * dataset's keys, not from the rule's logic.</li>
 * <li><b>The per-build sample</b> (M7 (ii), CL-A L1 / L2): the rules are split into {@code k}
 * strata by {@code sha256(rule id) mod k}; a commit samples one stratum
 * ({@code sha256(commit id) mod k}) and in it one eligible file per rule, the rule's files sorted
 * canonically and indexed by {@code sha256(commit id | rule id)} modulo their count. A missing or
 * empty commit id fails loudly ({@link #commitId}) — never a fixed seed.</li>
 * </ul>
 *
 * <p>
 * What it proves: for each padded file, that no finding depends on the presence of a column the
 * read surface calls unread; across the corpus, that the read surface misses no read the data
 * exercises. What it cannot prove: other values of the padded columns, rows or datasets the
 * scenario does not hold, anything after a rule changes.
 * </p>
 */
public final class ScenarioPaddingInvariance
{

    /**
     * One pad: the {@code .cdt} column type and the cell text.
     *
     * @param type
     *            the {@code col} type token ({@code Char}, {@code Num}, {@code Date}, …)
     * @param value
     *            the cell text, non-blank, never a missing-value sentinel
     */
    public record Pad(String type, String value)
    {
    }


    /** The pad value source: (standard, variable) → its pad. */
    @FunctionalInterface
    public interface PadValues
    {

        /**
         * The pad of a variable.
         *
         * @param aStandard
         *            the {@code standard version} the block was resolved at (the census's), or
         *            {@code -}
         * @param aVariable
         *            the variable (upper case)
         * @return the pad, never blank
         */
        Pad pad(String aStandard, String aVariable);
    }


    /**
     * The outcome of one padded run.
     *
     * @param path
     *            the scenario
     * @param pads
     *            dataset → (variable → pad), what was padded
     * @param original
     *            the original run's canonical findings
     * @param padded
     *            the padded run's canonical findings
     */
    public record Comparison(String path, Map<String, Map<String, Pad>> pads, String original,
            String padded)
    {

        /** Whether the finding rows are identical. */
        public boolean identical()
        {
            return original.equals(padded);
        }
    }

    private static final Pattern DECLARATION = Pattern
            .compile("^#library(?:-ref)?\\s+standard=(\\S+)\\s+version=(\\S+)");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private static final Pattern SENTINEL = Pattern.compile("\\.[A-Z_]?");

    private ScenarioPaddingInvariance()
    {
    }

    // ---- pad values ---------------------------------------------------------------------------


    /**
     * The pad values the corpus's own {@code -igex} stamps carry: per {@code standard version} and
     * variable the most frequent non-blank, unquoted, non-sentinel cell (ties: the smallest text),
     * with the column type that variable is most often declared with; a variable no stamp of that
     * version carries falls back to the stamps of every version, then to a literal by name
     * ({@link #literal}).
     *
     * @param aRoot
     *            the suites root
     * @return the source
     */
    public static PadValues fromStamps(Path aRoot)
    {
        Map<String, Map<String, Map<String, Integer>>> values = new HashMap<>();
        Map<String, Map<String, Map<String, Integer>>> types = new HashMap<>();
        List<Path> stamps;
        try (Stream<Path> walk = Files.walk(aRoot))
        {
            stamps = walk.filter(Files::isRegularFile).filter(p ->
            {
                String n = p.getFileName().toString();
                return n.endsWith(".cdt") && n.contains("-igex");
            }).sorted().toList();
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
        for (Path p : stamps)
        {
            try
            {
                scanStamp(Files.readAllLines(p, StandardCharsets.UTF_8), values, types);
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
        }
        Map<String, Map<String, Pad>> best = new HashMap<>();
        values.forEach((std, vars) -> vars.forEach((var, counts) ->
        {
            String value = mostFrequent(counts);
            String type = mostFrequent(types.get(std).get(var));
            best.computeIfAbsent(std, k -> new HashMap<>()).put(var, new Pad(type, value));
        }));
        return (aStandard, aVariable) ->
        {
            String var = aVariable.toUpperCase(Locale.ROOT);
            Pad p = best.getOrDefault(key(aStandard), Map.of()).get(var);
            if (p == null)
            {
                p = best.getOrDefault("*", Map.of()).get(var);
            }
            return p != null ? p : literal(var);
        };
    }


    private static String key(String aStandard)
    {
        return aStandard.toLowerCase(Locale.ROOT).replace(' ', '-');
    }


    private static String mostFrequent(Map<String, Integer> aCounts)
    {
        String best = null;
        int n = -1;
        for (Map.Entry<String, Integer> e : new TreeMap<>(aCounts).entrySet())
        {
            if (e.getValue() > n)
            {
                best = e.getKey();
                n = e.getValue();
            }
        }
        return best == null ? "" : best;
    }


    private static void scanStamp(List<String> aLines,
            Map<String, Map<String, Map<String, Integer>>> aValues,
            Map<String, Map<String, Map<String, Integer>>> aTypes)
    {
        String std = null;
        List<String> cols = new ArrayList<>();
        List<String> colTypes = new ArrayList<>();
        int state = 0; // 0 outside, 1 header, 2 data
        for (String raw : aLines)
        {
            String line = raw.trim();
            Matcher m = DECLARATION.matcher(line);
            if (std == null && m.find())
            {
                std = (m.group(1) + "-" + m.group(2)).toLowerCase(Locale.ROOT);
                continue;
            }
            if (line.startsWith("dataset "))
            {
                cols.clear();
                colTypes.clear();
                state = 1;
                continue;
            }
            if (state == 1 && line.startsWith("col "))
            {
                String[] parts = WHITESPACE.split(line, -1);
                cols.add(parts[1].toUpperCase(Locale.ROOT));
                String type = "Char";
                for (String part : parts)
                {
                    if (part.startsWith("type="))
                    {
                        type = part.substring(5);
                    }
                }
                colTypes.add(type);
                continue;
            }
            if ("---".equals(line))
            {
                state = state == 1 ? 2 : 0;
                continue;
            }
            if (state != 2 || line.isEmpty() || line.startsWith("#") || ".".equals(line))
            {
                continue;
            }
            String[] cells = line.split("\\|", -1);
            if (cells.length != cols.size())
            {
                continue;
            }
            for (int i = 0; i < cells.length; i++)
            {
                String cell = cells[i].trim();
                if (cell.isEmpty() || cell.indexOf('"') >= 0 || SENTINEL.matcher(cell).matches())
                {
                    continue;
                }
                for (String k : new String[]
                {
                        std == null ? "-" : std, "*"
                })
                {
                    aValues.computeIfAbsent(k, x -> new HashMap<>())
                            .computeIfAbsent(cols.get(i), x -> new HashMap<>())
                            .merge(cell, 1, Integer::sum);
                    aTypes.computeIfAbsent(k, x -> new HashMap<>())
                            .computeIfAbsent(cols.get(i), x -> new HashMap<>())
                            .merge(colTypes.get(i), 1, Integer::sum);
                }
            }
        }
    }


    /**
     * A non-blank literal for a variable no stamp carries, by its name's likely type: an ISO date
     * for a {@code DTC}, a numeric date / time / datetime for an ADaM {@code DT} / {@code TM} /
     * {@code DTM}, a number for a {@code SEQ} / {@code DY} / {@code N} / {@code NUM} / {@code FN},
     * else {@code X}.
     *
     * @param aVariable
     *            the variable (upper case)
     * @return the pad
     */
    public static Pad literal(String aVariable)
    {
        String v = aVariable.toUpperCase(Locale.ROOT);
        if (v.endsWith("DTC"))
        {
            return new Pad("Char", "2020-01-01");
        }
        if (v.endsWith("DTM"))
        {
            return new Pad("DateTime", "2020-01-01T12:00:00");
        }
        if (v.endsWith("DT"))
        {
            return new Pad("Date", "2020-01-01");
        }
        if (v.endsWith("TM"))
        {
            return new Pad("Time", "12:00:00");
        }
        if (v.endsWith("SEQ") || v.endsWith("DY") || v.endsWith("NUM") || v.endsWith("FN")
                || (v.length() > 2 && v.endsWith("N")))
        {
            return new Pad("Num", "1");
        }
        return new Pad("Char", "X");
    }

    // ---- the padded copy ----------------------------------------------------------------------


    /**
     * The scenario text with the given columns added: per padded block one {@code col} line per pad
     * before the block's {@code ---}, and the pad's value appended to every data row (an
     * all-missing {@code .} row stays all-missing).
     *
     * @param aText
     *            the {@code .cdt} text
     * @param aPads
     *            dataset (upper case) → variable → pad
     * @return the padded text
     */
    public static String padded(String aText, Map<String, Map<String, Pad>> aPads)
    {
        String[] lines = aText.split("\n", -1);
        StringBuilder out = new StringBuilder(aText.length() + 256);
        Map<String, Pad> current = null;
        int state = 0; // 0 outside, 1 header, 2 data
        for (int i = 0; i < lines.length; i++)
        {
            String raw = lines[i];
            String eol = raw.endsWith("\r") ? "\r" : "";
            String line = raw.trim();
            String emit = raw;
            if (line.startsWith("dataset "))
            {
                String name = WHITESPACE.split(line.substring(8).trim(), -1)[0]
                        .toUpperCase(Locale.ROOT);
                current = aPads.get(name);
                state = 1;
            }
            else if ("---".equals(line) && state == 1)
            {
                if (current != null)
                {
                    for (Map.Entry<String, Pad> p : current.entrySet())
                    {
                        out.append("col ").append(p.getKey()).append(" type=")
                                .append(p.getValue().type()).append(eol).append('\n');
                    }
                }
                state = 2;
            }
            else if ("---".equals(line) && state == 2)
            {
                state = 0;
            }
            else if (state == 2 && current != null && !line.isEmpty() && !line.startsWith("#")
                    && !".".equals(line))
            {
                StringBuilder row = new StringBuilder(
                        raw.substring(0, raw.length() - eol.length()));
                for (Pad p : current.values())
                {
                    row.append(" | ").append(p.value());
                }
                emit = row.append(eol).toString();
            }
            out.append(emit);
            if (i < lines.length - 1)
            {
                out.append('\n');
            }
        }
        return out.toString();
    }

    // ---- the run ------------------------------------------------------------------------------


    /**
     * Runs the original and the padded scenario through the corpus's scenario runner and compares
     * their finding rows. The padded text is parsed with the ORIGINAL file's sidecar resolver (its
     * sidecars resolve beside the original) and written to {@code aEvidenceDir} when given.
     *
     * @param aRule
     *            the rule the harness runs for the scenario
     * @param aFile
     *            the scenario file
     * @param aRelative
     *            its path relative to the suites root
     * @param aPads
     *            dataset → variable → pad
     * @param aEnvironment
     *            the run environment
     * @param aEvidenceDir
     *            where the padded copy is written, or {@code null}
     * @return the comparison
     * @throws IOException
     *             when a file cannot be read or written
     */
    public static Comparison compare(Rule aRule, Path aFile, String aRelative,
            Map<String, Map<String, Pad>> aPads, RunEnvironment aEnvironment,
            @Nullable Path aEvidenceDir)
        throws IOException
    {
        String text = Files.readString(aFile, StandardCharsets.UTF_8);
        SidecarResolver sidecars = aEnvironment.sidecars();
        RuleTestScenario original = RuleTestCdt.parse(text, aFile.toString(),
                sidecars == null ? null : sidecars.includeResolver(aFile));
        Map<String, Map<String, Pad>> pads = engineDomains(original, aFile, aEnvironment, aPads);
        String padded = padded(text, pads);
        if (aEvidenceDir != null)
        {
            Path copy = aEvidenceDir.resolve(aRelative);
            Files.createDirectories(copy.getParent());
            Files.writeString(copy, padded, StandardCharsets.UTF_8);
        }
        RuleTestScenario copy = RuleTestCdt.parse(padded, aFile.toString(),
                sidecars == null ? null : sidecars.includeResolver(aFile));
        return new Comparison(aRelative, pads, findings(aRule, original, aFile, aEnvironment),
                findings(aRule, copy, aFile, aEnvironment));
    }


    /**
     * The pads with every {@code DOMAIN} pad set to the domain code the ENGINE is handed for its
     * dataset — {@link CdiscDomainResolver#cdiscDomainOf} on the run's declared resolver
     * ({@link ScenarioRunner#declaredResolver}, a {@code #define-xml} sidecar included): a
     * {@code DOMAIN}-less split member the Define declares {@code LB} is {@code LB}, never its file
     * name {@code LBCH}, which would re-domain the dataset and every {@code --} name with it
     * (MFX-P2 full padding run: COREJ-SDTM-3403). A scenario whose Define cannot be read keeps the
     * census's code.
     */
    static Map<String, Map<String, Pad>> engineDomains(RuleTestScenario aScenario, Path aFile,
            RunEnvironment aEnvironment, Map<String, Map<String, Pad>> aPads)
    {
        if (aPads.values().stream().noneMatch(m -> m.containsKey("DOMAIN")))
        {
            return aPads;
        }
        DatasetResolver resolver;
        try
        {
            resolver = ScenarioRunner.declaredResolver(aScenario, aFile, aEnvironment);
        }
        catch (UncheckedIOException e)
        {
            return aPads;
        }
        Map<String, Map<String, Pad>> out = new LinkedHashMap<>();
        aPads.forEach((ds, pads) ->
        {
            Map<String, Pad> copy = new LinkedHashMap<>(pads);
            if (copy.containsKey("DOMAIN"))
            {
                for (OverlayDataTable t : aScenario.getDatasets())
                {
                    String n = t.getMetaData().getName();
                    String code = n == null || !n.equalsIgnoreCase(ds) ? ""
                            : CdiscDomainResolver.cdiscDomainOf(t, resolver);
                    if (!code.isEmpty())
                    {
                        copy.put("DOMAIN", new Pad("Char", code.toUpperCase(Locale.ROOT)));
                    }
                }
            }
            out.put(ds, copy);
        });
        return out;
    }


    /**
     * The canonical finding rows of one run.
     *
     * @param aRule
     *            the rule
     * @param aScenario
     *            the parsed scenario
     * @param aFile
     *            its file
     * @param aEnvironment
     *            the run environment
     * @return the canonical text
     */
    static String findings(Rule aRule, RuleTestScenario aScenario, Path aFile,
            RunEnvironment aEnvironment)
    {
        if (aScenario.primaryTable() == null)
        {
            return "NO-PRIMARY";
        }
        ScenarioEvaluation e;
        try
        {
            e = ScenarioRunner.evaluate(aRule, aScenario, aScenario.primaryTable(), aFile,
                    aEnvironment, null);
        }
        catch (RuntimeException ex)
        {
            return "THROWN " + ex.getClass().getSimpleName() + ": " + ex.getMessage();
        }
        StringBuilder sb = new StringBuilder();
        sb.append("scope=").append(e.scopeGate().inScope()).append(' ')
                .append(e.scopeGate().mismatch()).append('\n');
        if (e.stop() != null)
        {
            sb.append("stop=").append(e.stop().code()).append(' ').append(e.stop().detail())
                    .append('\n');
        }
        EvalOutcome o = e.outcome();
        if (o != null)
        {
            sb.append("executed=").append(o.executed()).append(" errored=").append(o.errored())
                    .append(" violated=").append(o.violated()).append(" total=")
                    .append(o.totalCount()).append(" notExecuted=").append(o.notExecutedReason())
                    .append('\n');
            List<String> rows = new ArrayList<>();
            for (Violation v : o.violations())
            {
                rows.add(row(v));
            }
            Collections.sort(rows);
            rows.forEach(r -> sb.append(r).append('\n'));
        }
        return sb.toString();
    }


    /** One finding row: row, values, severity, group key, named columns. */
    static String row(Violation aViolation)
    {
        return aViolation.getRow() + "|" + new TreeMap<>(aViolation.getValues()) + "|"
                + aViolation.getLevel() + "|" + aViolation.getGroupKey() + "|"
                + aViolation.getNamedColumns();
    }

    // ---- the per-build sample -----------------------------------------------------------------


    /**
     * The corpus build's commit id, from its {@code git.properties}.
     *
     * @param aGitProperties
     *            the file ({@code target/classes/git.properties})
     * @return the id
     * @throws IllegalStateException
     *             when the file is missing or carries no (or an empty) {@code git.commit.id} —
     *             never a fixed seed (C13)
     */
    public static String commitId(Path aGitProperties)
    {
        Properties p = new Properties();
        try (var in = Files.newInputStream(aGitProperties))
        {
            p.load(in);
        }
        catch (IOException e)
        {
            throw new IllegalStateException("the padding sample needs the corpus build's commit id,"
                    + " but " + aGitProperties + " cannot be read (" + e.getMessage() + ")", e);
        }
        String id = p.getProperty("git.commit.id", "").trim();
        if (id.isEmpty())
        {
            throw new IllegalStateException("the padding sample needs the corpus build's commit id,"
                    + " but " + aGitProperties + " carries no git.commit.id — the sample never"
                    + " falls back to a fixed seed");
        }
        return id;
    }


    /**
     * {@code sha256(text) mod n}.
     *
     * @param aText
     *            the text
     * @param aModulus
     *            the modulus, positive
     * @return the residue
     */
    static int hashMod(String aText, int aModulus)
    {
        try
        {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest(aText.getBytes(StandardCharsets.UTF_8));
            return new BigInteger(1, h).mod(BigInteger.valueOf(aModulus)).intValue();
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException(e);
        }
    }


    /**
     * The per-build sample: the stratum the commit picks and, per rule of it, one eligible file.
     *
     * @param aEligible
     *            rule id → its eligible files (any order; sorted canonically here)
     * @param aCommitId
     *            the commit id ({@link #commitId})
     * @param aStrata
     *            {@code k}
     * @return rule id → the sampled file, sorted by rule
     */
    public static SortedMap<String, String> sample(Map<String, List<String>> aEligible,
            String aCommitId, int aStrata)
    {
        int stratum = hashMod(aCommitId, aStrata);
        SortedMap<String, String> out = new TreeMap<>();
        for (Map.Entry<String, List<String>> e : new TreeMap<>(aEligible).entrySet())
        {
            if (e.getValue().isEmpty() || hashMod(e.getKey(), aStrata) != stratum)
            {
                continue;
            }
            List<String> files = new ArrayList<>(e.getValue());
            Collections.sort(files);
            out.put(e.getKey(), files.get(hashMod(aCommitId + "|" + e.getKey(), files.size())));
        }
        return out;
    }


    /**
     * The size of a stratum: the number of rules with eligible files in it (the pinned sample
     * size).
     *
     * @param aEligible
     *            rule id → its eligible files
     * @param aStratum
     *            the stratum
     * @param aStrata
     *            {@code k}
     * @return the count
     */
    public static int stratumSize(Map<String, List<String>> aEligible, int aStratum, int aStrata)
    {
        int n = 0;
        for (Map.Entry<String, List<String>> e : aEligible.entrySet())
        {
            if (!e.getValue().isEmpty() && hashMod(e.getKey(), aStrata) == aStratum)
            {
                n++;
            }
        }
        return n;
    }


    /**
     * The pad of one name: {@code DOMAIN} carries the block's own domain code and a SUPP / SQ
     * block's {@code RDOMAIN} its parent's — the engine resolves the dataset's domain (and so every
     * {@code --} prefix) from the {@code DOMAIN} cell, so the corpus's most frequent value
     * ({@code DM}) would re-domain the dataset (SA-MFX P0 pilot: FDA-SD2013, FDA-SE2354); every
     * other name its sourced value.
     */
    static Pad identityPad(ScenarioReqColumnCensus.Block aBlock, String aName, PadValues aValues)
    {
        if ("DOMAIN".equals(aName))
        {
            return new Pad("Char", aBlock.code());
        }
        if ("RDOMAIN".equals(aName))
        {
            String ds = aBlock.dataset();
            String parent = ds.startsWith("SUPP") ? ds.substring(4)
                    : ds.startsWith("SQ") ? ds.substring(2) : ds;
            return new Pad("Char", parent.isEmpty() ? "XX" : parent);
        }
        return aValues.pad(aBlock.standard(), aName);
    }


    /**
     * The pads of one census block: its unread names (every gap), each with its value.
     *
     * @param aBlock
     *            the block
     * @param aValues
     *            the pad value source
     * @return variable → pad, in name order; empty when the block has no unread name
     */
    public static Map<String, Pad> pads(ScenarioReqColumnCensus.Block aBlock, PadValues aValues)
    {
        Map<String, Pad> out = new LinkedHashMap<>();
        for (ScenarioReqColumnCensus.Gap g : aBlock.gaps())
        {
            for (String n : g.unread())
            {
                if (ScenarioReqColumnCensus.namePattern(n) == null)
                {
                    out.putIfAbsent(n, identityPad(aBlock, n, aValues));
                }
            }
        }
        return out;
    }
}
