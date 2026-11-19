package net.cumba.corej.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The rule-version register {@code registers/rule-versions.tsv} and the one normaliser that both
 * its guard ({@link RuleVersionRegisterTest}) and its writer
 * ({@code scripts/regen-rule-versions.sh} → {@link #main}) use (RV-8,
 * {@code PLAN-feature-finding-review-status}).
 *
 * <h2>What it enforces</h2> Owner ruling 2 (2026-11-03): <i>"rule id + version is immutable from
 * now on"</i> — bound to releases by the owner on 2026-11-19: <i>"only tags on the rule corpus
 * count as releases here"</i>; the data browser builds the corpus at HEAD under <i>"it's own
 * internal version. So it does not count as a rule release."</i> Every check under
 * {@code rules-src/checks/} has one row {@code id · Core.Version · sha256}, where the hash covers
 * the rule's <b>logic</b> — the parsed check YAML minus its editorial fields (below). Two
 * questions, kept apart:
 * <ul>
 * <li><b>Is a raise owed?</b> Only relative to the <b>last release</b> ({@link #lastRelease}: the
 * newest release tag merged into HEAD whose tree carries the register, read from the tag). A rule
 * that tag carries at version V and that still says V must have the tagged logic hash — else it is
 * a changed rule wearing a released version, and the data browser's review (RD-15) would carry a
 * reviewer's rating across it without the <i>RULE CHANGED — re-review</i> flag. A rule new since
 * the tag, or already raised above V with new logic, changes freely at its current version until
 * the next release. No tag carries the register ⇒ no raise is owed for anything
 * ({@link #compareToRelease}).</li>
 * <li><b>Does the committed register mirror the corpus?</b> Always: a new, gone or stale row is
 * re-seated in place by {@value #REGEN} ({@link #compare}).</li>
 * </ul>
 *
 * <h2>What counts as rule logic</h2> RV-8 (owner: <i>"agreed"</i>) excludes {@code Description},
 * {@code References} / citations and {@code Core.Status}. {@link #logicView} removes exactly:
 * <ul>
 * <li>{@code Core.Version} — the value under check, never its own input;</li>
 * <li>{@code Core.Status}, {@code Description} — named by RV-8;</li>
 * <li>every {@code Standards[].Standards[].References} list — the publisher citation (RV-8's
 * "References");</li>
 * <li>the top-level {@code Source} and {@code Source_Proposed} blocks — the authoring provenance:
 * the publisher's own rule text. No engine reader binds them ({@code BoundRuleKeys.RULE} omits
 * both, {@code RulePackageLoader.PROVENANCE_KEYS}) and the release trimmer drops them
 * ({@code ReleaseShapeTrimmer.DROPPED_KEYS}: <i>"no src/main consumer reads"</i>), so they are
 * citations under RV-8's editorial principle (RD-31, taken by precedent).</li>
 * </ul>
 * Everything else is logic, including {@code Outcome.Message} (the text a reviewer rates), the
 * {@code Standards} bindings themselves (which packages carry the rule), {@code Executability} (a
 * loader filter) and {@code ExecutabilityHint}. YAML comments, key order and scalar style (folded
 * {@code >-} or quoted) are not content: the hash is taken over a canonical JSON form with sorted
 * keys, so a reformatting moves nothing. Out of scope by ruling: {@code rules-src/docs/} (editorial
 * as a whole) and {@code rules-define-src/} (RV-14 (a)). An engine change that moves a rule's
 * verdicts without touching its YAML is not seen here: the register versions the rule, not the
 * engine.
 *
 * <h2>The writer cannot launder a change</h2> {@link #reseat} re-seats the corpus in place and
 * refuses — writing nothing, naming each rule and the tag — while any rule changed since the last
 * release at its released version, sits below its released version, or was raised above it with the
 * released logic (EG-D7, {@code PLAN-corej-engine-coverage-gaps}: such a raise makes the data
 * browser's review flag a rule that did not change as <i>RULE CHANGED</i>; an editorial-only edit
 * keeps its version). The tag's register is the baseline, never the committed one, so regenerating
 * is never a way to green the guard over an un-bumped change (memory <i>silent self-disarming
 * guards</i>; RD-30: the catalog does not derive the version from the register either). The lookup
 * never reads "cannot tell" as "no release": a shallow clone or a non-git directory fails. A first
 * seed ({@code --seed}) is refused once a register exists: re-seeding is a deliberate deletion
 * first.
 *
 * <h2>Where the register lives</h2> {@code registers/rule-versions.tsv} in this repository. The
 * published twin carries no {@code registers/} tree (its identity guard asserts that tree empty),
 * so there the same bytes live at the repository root, {@code rule-versions.tsv} —
 * {@link #registerPath} picks by the presence of the {@code registers/} directory, never by the
 * presence of the file, so a missing register is a failure and not a fallback.
 */
public final class RuleVersionRegister
{

    /** The register's directory in this repository. */
    static final Path REGISTERS_DIR = Path.of("registers");

    /** The register's file name, in {@link #REGISTERS_DIR} or at the twin's root. */
    static final String FILE_NAME = "rule-versions.tsv";

    /** The authored check half of the corpus. */
    static final Path CHECKS = Path.of("rules-src", "checks");

    /** The register's only header line. */
    static final String HEADER = "id\tversion\tsha256";

    /** The tool that re-seats the register, named in every failure message. */
    static final String REGEN = "scripts/regen-rule-versions.sh";

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private static final Pattern VERSION = Pattern.compile("[1-9]\\d{0,8}");

    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    /** Top-level editorial keys (RV-8 + RD-31). */
    private static final Set<String> EDITORIAL_TOP_LEVEL = Set.of("Description", "Source",
            "Source_Proposed");

    /** {@code Core} keys outside the hash: the version itself, and the status (RV-8). */
    private static final Set<String> EDITORIAL_CORE = Set.of("Status", "Version");

    private static final String CORE = "Core";

    private static final String STANDARDS = "Standards";

    private static final String REFERENCES = "References";

    private RuleVersionRegister()
    {
    }

    /** One register row. */
    public record Entry(String id, String version, String sha256)
    {
    }


    /** The authored corpus as the register sees it, with every rule that could not be read. */
    public record Corpus(SortedMap<String, Entry> entries, List<String> problems)
    {
    }


    /**
     * Why a rule disagrees with the committed register ({@link #compare}: {@link #NEW},
     * {@link #GONE}, {@link #STALE} — re-seated in place) or with the last release
     * ({@link #compareToRelease}: the {@link #REFUSED} kinds).
     */
    public enum Kind
    {
        /** The rule is not in the committed register. */
        NEW,
        /** The committed register names a rule no check file carries. */
        GONE,
        /** The committed register records another version or logic hash than the rule has. */
        STALE,
        /**
         * The logic hash moved since the last release while {@code Core.Version} is still the
         * released version.
         */
        CHANGED_WITHOUT_BUMP,
        /**
         * {@code Core.Version} was raised above the released version while the logic hash equals
         * the released one (EG-D7): a raise with no logic change, which the data browser would flag
         * as a changed rule.
         */
        RAISED_WITHOUT_CHANGE,
        /** {@code Core.Version} is below the version the last release carries. */
        LOWERED
    }


    /** One disagreement, with the message the guard prints. */
    public record Violation(Kind kind, String id, String message)
    {
    }

    /** The kinds {@link #compareToRelease} reports and {@link #reseat} refuses. */
    static final Set<Kind> REFUSED = Set.of(Kind.CHANGED_WITHOUT_BUMP, Kind.LOWERED,
            Kind.RAISED_WITHOUT_CHANGE);

    /**
     * The register file for a module directory: {@code registers/rule-versions.tsv} where the
     * {@code registers/} tree exists, else {@code rule-versions.tsv} at the root (the twin).
     */
    static Path registerPath(Path aModuleDir)
    {
        Path dir = aModuleDir.resolve(REGISTERS_DIR);
        return Files.isDirectory(dir) ? dir.resolve(FILE_NAME) : aModuleDir.resolve(FILE_NAME);
    }


    /** A copy of the rule with every editorial field removed — what the hash covers. */
    static JsonNode logicView(JsonNode aRule)
    {
        JsonNode copy = aRule.deepCopy();
        if (!(copy instanceof ObjectNode root))
        {
            return copy;
        }
        root.remove(EDITORIAL_TOP_LEVEL);
        if (root.get(CORE) instanceof ObjectNode core)
        {
            core.remove(EDITORIAL_CORE);
        }
        if (root.get(STANDARDS) instanceof ArrayNode organisations)
        {
            for (JsonNode organisation : organisations)
            {
                if (organisation.get(STANDARDS) instanceof ArrayNode standards)
                {
                    for (JsonNode standard : standards)
                    {
                        if (standard instanceof ObjectNode s)
                        {
                            s.remove(REFERENCES);
                        }
                    }
                }
            }
        }
        return root;
    }


    /** The canonical JSON text of a node: object keys sorted, arrays in order, no whitespace. */
    static String canonical(JsonNode aNode)
    {
        StringBuilder sb = new StringBuilder();
        appendCanonical(sb, aNode);
        return sb.toString();
    }


    private static void appendCanonical(StringBuilder aSb, JsonNode aNode)
    {
        if (aNode.isObject())
        {
            TreeSet<String> names = new TreeSet<>();
            aNode.fieldNames().forEachRemaining(names::add);
            aSb.append('{');
            boolean first = true;
            for (String name : names)
            {
                if (!first)
                {
                    aSb.append(',');
                }
                first = false;
                aSb.append(quote(name)).append(':');
                appendCanonical(aSb, aNode.get(name));
            }
            aSb.append('}');
        }
        else if (aNode.isArray())
        {
            aSb.append('[');
            Iterator<JsonNode> it = aNode.elements();
            while (it.hasNext())
            {
                appendCanonical(aSb, it.next());
                if (it.hasNext())
                {
                    aSb.append(',');
                }
            }
            aSb.append(']');
        }
        else
        {
            // TextNode / NumericNode / BooleanNode / NullNode: Jackson's own JSON rendering, which
            // keeps the type ("1" and 1 differ) and escapes text.
            aSb.append(aNode.toString());
        }
    }


    private static String quote(String aText)
    {
        return TextNode.valueOf(aText).toString();
    }


    /** The register hash of a parsed rule: SHA-256 over the canonical {@link #logicView}. */
    static String sha256(JsonNode aRule)
    {
        try
        {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest
                    .digest(canonical(logicView(aRule)).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException("SHA-256 is a required JDK algorithm", e);
        }
    }


    /** Parses one check YAML text. */
    static JsonNode parse(String aYaml)
    {
        try
        {
            return YAML.readTree(aYaml);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    /**
     * Reads every {@code rules-src/checks/<family>/*.yaml} under a module directory. A rule whose
     * {@code Core.Id} differs from its file name, whose id repeats, or whose {@code Core.Version}
     * is not a quoted positive integer is a problem, never a skipped row.
     */
    static Corpus scan(Path aModuleDir) throws IOException
    {
        Path checks = aModuleDir.resolve(CHECKS);
        SortedMap<String, Entry> entries = new TreeMap<>();
        List<String> problems = new ArrayList<>();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(checks))
        {
            files = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".yaml")).sorted().toList();
        }
        for (Path file : files)
        {
            String name = file.getFileName().toString();
            String stem = name.substring(0, name.length() - ".yaml".length());
            JsonNode rule;
            try
            {
                rule = YAML.readTree(Files.readString(file, StandardCharsets.UTF_8));
            }
            catch (IOException e)
            {
                problems.add(
                        checks.relativize(file) + ": not readable YAML (" + e.getMessage() + ")");
                continue;
            }
            JsonNode core = rule == null ? null : rule.get(CORE);
            JsonNode id = core == null ? null : core.get("Id");
            JsonNode version = core == null ? null : core.get("Version");
            if (id == null || !id.isTextual() || !stem.equals(id.asText()))
            {
                problems.add(checks.relativize(file) + ": Core.Id " + id
                        + " does not equal the file name");
                continue;
            }
            if (version == null || !version.isTextual()
                    || !VERSION.matcher(version.asText()).matches())
            {
                problems.add(stem + ": Core.Version " + version
                        + " is not a quoted positive integer (\"1\", \"2\", …)");
                continue;
            }
            Entry previous = entries.put(stem, new Entry(stem, version.asText(), sha256(rule)));
            if (previous != null)
            {
                problems.add(stem + ": two check files carry this id");
            }
        }
        return new Corpus(entries, problems);
    }


    /**
     * Reads a register strictly: the {@link #HEADER} line, then rows {@code id TAB version TAB
     * sha256}, ids strictly ascending. Any other line is an error, never ignored.
     */
    static SortedMap<String, Entry> read(List<String> aLines)
    {
        if (aLines.isEmpty() || !HEADER.equals(aLines.get(0)))
        {
            throw new IllegalArgumentException("the register must open with the header line '"
                    + HEADER.replace("\t", "\\t") + "'");
        }
        SortedMap<String, Entry> rows = new TreeMap<>();
        String last = null;
        for (int i = 1; i < aLines.size(); i++)
        {
            String line = aLines.get(i);
            String[] cells = line.split("\t", -1);
            if (cells.length != 3 || cells[0].isEmpty() || !VERSION.matcher(cells[1]).matches()
                    || !SHA256.matcher(cells[2]).matches())
            {
                throw new IllegalArgumentException("register line " + (i + 1)
                        + " is not 'id<TAB>positive version<TAB>64 lower-case hex': " + line);
            }
            if (last != null && last.compareTo(cells[0]) >= 0)
            {
                throw new IllegalArgumentException("register line " + (i + 1) + ": id " + cells[0]
                        + " is not after " + last + " (rows are sorted, ids unique)");
            }
            last = cells[0];
            rows.put(cells[0], new Entry(cells[0], cells[1], cells[2]));
        }
        return rows;
    }


    /** Reads the register file. */
    static SortedMap<String, Entry> read(Path aRegister) throws IOException
    {
        return read(Files.readAllLines(aRegister, StandardCharsets.UTF_8));
    }


    /** The register text of a set of rows: header, then one sorted row per rule, LF endings. */
    static String render(Map<String, Entry> aEntries)
    {
        StringBuilder sb = new StringBuilder(HEADER).append('\n');
        new TreeMap<>(aEntries).values().forEach(e -> sb.append(e.id()).append('\t')
                .append(e.version()).append('\t').append(e.sha256()).append('\n'));
        return sb.toString();
    }


    /**
     * Every row in which the committed register does not mirror the corpus, ordered by id: a rule
     * missing from it, a row whose rule is gone, a row with another version or hash. Each is
     * re-seated in place by {@value #REGEN}; whether the change behind it needed a version raise is
     * {@link #compareToRelease}'s question, not this one's.
     */
    static List<Violation> compare(Map<String, Entry> aCurrent, Map<String, Entry> aRegister)
    {
        TreeSet<String> ids = new TreeSet<>(aCurrent.keySet());
        ids.addAll(aRegister.keySet());
        List<Violation> out = new ArrayList<>();
        for (String id : ids)
        {
            Entry now = aCurrent.get(id);
            Entry was = aRegister.get(id);
            if (was == null)
            {
                out.add(new Violation(Kind.NEW, id, id + ": not in the register — a new rule enters"
                        + " it at its first version: re-seat with " + REGEN));
            }
            else if (now == null)
            {
                out.add(new Violation(Kind.GONE, id,
                        id + ": the register names it, but no"
                                + " rules-src/checks file carries it — re-seat with " + REGEN
                                + " (the row is dropped)"));
            }
            else if (!now.equals(was))
            {
                out.add(new Violation(Kind.STALE, id,
                        id + ": the register records version \"" + was.version() + "\" / sha256 "
                                + was.sha256().substring(0, 12) + "…, the rule is at \""
                                + now.version() + "\" / " + now.sha256().substring(0, 12)
                                + "… — re-seat with " + REGEN));
            }
        }
        return out;
    }


    /**
     * Every rule whose version disagrees with the last release, ordered by id. Only a rule the
     * release carries can disagree: at the released version its logic must be the released logic
     * ({@link Kind#CHANGED_WITHOUT_BUMP}); above it, the logic must differ from the released logic
     * ({@link Kind#RAISED_WITHOUT_CHANGE}, EG-D7); below it is {@link Kind#LOWERED}. A rule new
     * since the release, one already raised above it with new logic, and one gone since are free —
     * they change in place until the next release. No release ⇒ nothing.
     */
    static List<Violation> compareToRelease(Map<String, Entry> aCurrent, Baseline aRelease)
    {
        List<Violation> out = new ArrayList<>();
        String tag = aRelease.tag();
        if (tag == null)
        {
            return out;
        }
        for (Entry now : new TreeMap<>(aCurrent).values())
        {
            Entry rel = aRelease.rows().get(now.id());
            if (rel == null)
            {
                continue;
            }
            String id = now.id();
            int vNow = Integer.parseInt(now.version());
            int vRel = Integer.parseInt(rel.version());
            boolean sameLogic = now.sha256().equals(rel.sha256());
            if (vNow < vRel)
            {
                out.add(new Violation(Kind.LOWERED, id, id + ": Core.Version \"" + vNow
                        + "\" is below \"" + vRel + "\", the version " + tag + " released — a"
                        + " released rule version is never lowered (owner ruling 2: id + version is"
                        + " immutable); restore \"" + vRel + "\" or raise it"));
            }
            else if (vNow > vRel && sameLogic)
            {
                out.add(new Violation(Kind.RAISED_WITHOUT_CHANGE, id, id
                        + ": Core.Version raised \"" + vRel + "\" → \"" + vNow + "\" since " + tag
                        + " but the rule's logic is the logic " + tag + " released (its sha256"
                        + " equals the tagged register row's) — a version is raised only with a"
                        + " logic change (EG-D7); restore \"" + vRel + "\" (a COREJ rule: its"
                        + " catalog entry's `Rule version`, then regenerate). Editorial fields"
                        + " (Description, Core.Status, References, Source, Source_Proposed) do not"
                        + " count."));
            }
            else if (vNow == vRel && !sameLogic)
            {
                out.add(new Violation(Kind.CHANGED_WITHOUT_BUMP, id, id + ": the rule's logic"
                        + " changed since " + tag + " but Core.Version is still \"" + vNow
                        + "\", the version " + tag + " released — raise Core.Version to \""
                        + (vNow + 1) + "\" (a COREJ rule: raise its catalog entry's `Rule version`"
                        + " and regenerate), then re-seat the register with " + REGEN
                        + ". Editorial fields (Description, Core.Status, References, Source,"
                        + " Source_Proposed) do not count; everything else does."));
            }
        }
        return out;
    }


    /**
     * The register a regeneration writes: the current corpus, re-seated in place, provided no rule
     * disagrees with the last release ({@link #compareToRelease}) and every check file was read.
     * The committed register is no input: what an earlier unreleased commit recorded is not a
     * release.
     *
     * @throws IllegalStateException
     *             naming every rule of a {@link #REFUSED} kind and the release tag; nothing is
     *             written then
     */
    static SortedMap<String, Entry> reseat(Corpus aCurrent, Baseline aRelease)
    {
        List<String> refused = new ArrayList<>(aCurrent.problems());
        compareToRelease(aCurrent.entries(), aRelease).forEach(v -> refused.add(v.message()));
        if (!refused.isEmpty())
        {
            throw new IllegalStateException("refusing to re-seat the register (" + refused.size()
                    + " rule(s)) against " + aRelease.account() + "; nothing written:\n  "
                    + String.join("\n  ", refused));
        }
        return new TreeMap<>(aCurrent.entries());
    }

    /**
     * The last release as the version guard sees it: the newest release tag merged into HEAD whose
     * tree carries the register, and that tag's register rows — or no tag ({@code tag == null},
     * empty rows), when no release carries the register. {@code account} says which, for every
     * message.
     */
    public record Baseline(String tag, SortedMap<String, Entry> rows, String account)
    {

        /** No release carries the register: no raise is owed for anything. */
        static Baseline none(String aAccount)
        {
            return new Baseline(null, new TreeMap<>(), aAccount);
        }
    }

    /**
     * A release tag: what the corpus CI publishes a release from ({@code .gitea/workflows/main.yml}
     * {@code on.push.tags}), {@code vN.N.N} or {@code vN.N.N.N}. Any other tag is not a release.
     */
    static final Pattern RELEASE_TAG = Pattern
            .compile("v(\\d{1,9})\\.(\\d{1,9})\\.(\\d{1,9})(?:\\.(\\d{1,9}))?");

    /** Newest first: by version components, numerically; a fourth component is newer than none. */
    static final Comparator<String> NEWEST_RELEASE_FIRST = Comparator
            .comparing(RuleVersionRegister::releaseKey, RuleVersionRegister::compareKeys).reversed()
            .thenComparing(Comparator.naturalOrder());

    private static final long GIT_TIMEOUT_SECONDS = 120;

    private static long[] releaseKey(String aTag)
    {
        Matcher m = RELEASE_TAG.matcher(aTag);
        if (!m.matches())
        {
            throw new IllegalArgumentException("not a release tag: " + aTag);
        }
        long[] key = new long[4];
        for (int i = 0; i < 4; i++)
        {
            key[i] = m.group(i + 1) == null ? -1 : Long.parseLong(m.group(i + 1));
        }
        return key;
    }


    private static int compareKeys(long[] aLeft, long[] aRight)
    {
        return Arrays.compare(aLeft, aRight);
    }


    /** The last release of the module's repository ({@link #lastRelease(Path, Map)}). */
    static Baseline lastRelease(Path aModuleDir)
    {
        return lastRelease(aModuleDir, Map.of());
    }


    /**
     * Finds the last release offline, from the module's git repository (owner 2026-11-19: <i>"only
     * tags on the rule corpus count as releases"</i>; the data browser's in-repo build is no
     * release): of the {@link #RELEASE_TAG release tags} merged into HEAD, newest first by version,
     * the first whose tree carries the register at the module's register path — read from that tag,
     * never from the worktree. No such tag ⇒ {@link Baseline#none}.
     *
     * <p>
     * ⛔ It never reads "cannot tell" as "no release": outside a git checkout, in a shallow clone
     * (whose tags and history are partial — a default {@code actions/checkout} is one), or on any
     * git failure it throws. A full clone fetched with {@code --no-tags} still reads as "no
     * release"; the corpus CI checks out with {@code fetch-depth: 0}, which fetches every tag.
     *
     * @param aEnv
     *            extra environment for the git processes (tests isolate their repositories)
     * @throws IllegalStateException
     *             when the release cannot be determined
     */
    static Baseline lastRelease(Path aModuleDir, Map<String, String> aEnv)
    {
        Path dir = aModuleDir.toAbsolutePath();
        GitResult prefix = git(dir, aEnv, "rev-parse", "--show-prefix");
        if (prefix.exit() != 0)
        {
            throw new IllegalStateException(dir + " is not a git checkout (git: "
                    + prefix.err().strip() + ") — the rule-version guard reads the last release"
                    + " from the corpus repository's release tags; run it in a git clone");
        }
        String shallow = gitOk(dir, aEnv, "rev-parse", "--is-shallow-repository").strip();
        if (!"false".equals(shallow))
        {
            throw new IllegalStateException(dir + " is a shallow clone (--is-shallow-repository: "
                    + shallow + "): its tags and history are partial, so the last release cannot"
                    + " be told from \"no release\". Fetch the full history with its tags (CI:"
                    + " actions/checkout with fetch-depth: 0; locally: git fetch --unshallow"
                    + " --tags)");
        }
        String relative = prefix.out().strip()
                + dir.relativize(registerPath(dir)).toString().replace('\\', '/');
        List<String> tags = gitOk(dir, aEnv, "for-each-ref", "--merged", "HEAD",
                "--format=%(refname:strip=2)", "refs/tags").lines()
                        .filter(t -> RELEASE_TAG.matcher(t).matches()).sorted(NEWEST_RELEASE_FIRST)
                        .toList();
        for (String tag : tags)
        {
            String ref = "refs/tags/" + tag;
            String listed = gitOk(dir, aEnv, "ls-tree", "--full-tree", "--name-only", ref, "--",
                    relative).strip();
            if (listed.isEmpty())
            {
                continue;
            }
            String text = gitOk(dir, aEnv, "cat-file", "blob", ref + ":" + relative);
            try
            {
                return new Baseline(tag, read(text.lines().toList()),
                        "release " + tag + " (" + relative + " at that tag)");
            }
            catch (IllegalArgumentException e)
            {
                throw new IllegalStateException(relative + " at " + tag + ": " + e.getMessage(), e);
            }
        }
        return Baseline.none(tags.isEmpty()
                ? "no release (no release tag vN.N.N is merged into HEAD; no raise is owed)"
                : "no release (none of the " + tags.size() + " release tag(s) merged into HEAD,"
                        + " newest " + tags.get(0) + ", carries " + relative
                        + "; no raise is owed)");
    }

    private record GitResult(int exit, String out, String err)
    {
    }

    private static String gitOk(Path aDir, Map<String, String> aEnv, String... aArgs)
    {
        GitResult r = git(aDir, aEnv, aArgs);
        if (r.exit() != 0)
        {
            throw new IllegalStateException("git " + String.join(" ", aArgs) + " failed in " + aDir
                    + " (exit " + r.exit() + "): " + r.err().strip());
        }
        return r.out();
    }


    private static GitResult git(Path aDir, Map<String, String> aEnv, String... aArgs)
    {
        List<String> cmd = new ArrayList<>(List.of("git", "-C", aDir.toString()));
        cmd.addAll(List.of(aArgs));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().putAll(aEnv);
        try
        {
            Process p = pb.start();
            p.getOutputStream().close();
            CompletableFuture<byte[]> err = CompletableFuture
                    .supplyAsync(() -> readAll(p.getErrorStream()));
            byte[] out = p.getInputStream().readAllBytes();
            if (!p.waitFor(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            {
                p.destroyForcibly();
                throw new IllegalStateException("git " + String.join(" ", aArgs) + " in " + aDir
                        + " did not finish in " + GIT_TIMEOUT_SECONDS + " s");
            }
            return new GitResult(p.exitValue(), new String(out, StandardCharsets.UTF_8),
                    new String(err.join(), StandardCharsets.UTF_8));
        }
        catch (IOException e)
        {
            throw new IllegalStateException("cannot run git (" + e.getMessage() + ") — the"
                    + " rule-version guard reads the last release from the repository's tags", e);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while running git", e);
        }
    }


    private static byte[] readAll(InputStream aIn)
    {
        try (aIn)
        {
            return aIn.readAllBytes();
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    /** Counts of each kind, for the writer's summary line. */
    static Map<Kind, Integer> census(List<Violation> aViolations)
    {
        Map<Kind, Integer> counts = new EnumMap<>(Kind.class);
        aViolations.forEach(v -> counts.merge(v.kind(), 1, Integer::sum));
        return counts;
    }


    /**
     * Re-seats the register of the module in the working directory ({@value #REGEN}) against the
     * last release ({@link #lastRelease}). With {@code --seed}, writes the first register (refused
     * once one exists).
     */
    public static void main(String[] args) throws IOException
    {
        boolean seed = args.length == 1 && "--seed".equals(args[0]);
        if (args.length > 1 || (args.length == 1 && !seed))
        {
            throw new IllegalArgumentException("usage: RuleVersionRegister [--seed]");
        }
        Path module = Path.of("").toAbsolutePath();
        Path register = registerPath(module);
        Corpus corpus = scan(module);
        Baseline release = lastRelease(module);
        System.err.printf("[rule-versions] release baseline: %s%n", release.account());
        SortedMap<String, Entry> out;
        if (seed)
        {
            if (Files.exists(register))
            {
                throw new IllegalStateException(register + " exists: the register is seeded once."
                        + " Re-seeding adopts every un-bumped change; delete it deliberately first.");
            }
            out = reseat(corpus, release);
            System.err.printf("[rule-versions] seeded %d rules into %s%n", out.size(), register);
        }
        else
        {
            if (!Files.isRegularFile(register))
            {
                throw new IllegalStateException(
                        register + " is missing; the first register is" + " written with --seed");
            }
            SortedMap<String, Entry> before = read(register);
            Map<Kind, Integer> counts = census(compare(corpus.entries(), before));
            out = reseat(corpus, release);
            System.err.printf("[rule-versions] %d rules; re-seated in place: %s%n", out.size(),
                    counts);
        }
        if (out.isEmpty())
        {
            throw new IllegalStateException(
                    "no check under " + module.resolve(CHECKS) + " — wrong working directory?");
        }
        Files.writeString(register, render(out), StandardCharsets.UTF_8);
    }
}
