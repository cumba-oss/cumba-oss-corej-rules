package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import net.cumba.corej.core.expr.convert.RuleSourceBundleWriter;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.comments.CommentType;
import org.yaml.snakeyaml.events.CommentEvent;
import org.yaml.snakeyaml.events.Event;

/**
 * A rule file names no internal reference: no plan, review, ruling, lane, catalog file or meeting
 * of the authoring process (meta {@code PLAN-cleanup-rule-files-internal-references}, RFI-C6). A
 * rule file is user-visible — the data browser's Show Rule displays the check and docs text byte
 * for byte, comments included, from the rule-source bundle every release ships — so the criterion
 * is what a user can see, not what is secret.
 *
 * <h2>Three arms</h2>
 * <ul>
 * <li><b>Arm A, source</b> — the raw text, comments included, of every YAML under
 * {@code rules-src/checks}, {@code rules-src/docs} and {@code rules-define-src/checks}, the string
 * values of {@code rules-src/source-documents.yaml} and {@code rules-src/package-standards.json}
 * (YAML profile), {@code rule-guide/**}{@code /*.md} and {@code src/main/resources/dist/README.md}
 * (markdown profile), against the markers of {@code internal-reference-markers.tsv}. A Define-XML
 * check file carries exactly the two licence comment lines and no other comment
 * ({@link #defineCommentProblems}).</li>
 * <li><b>Arm B, release</b> — every file of the generated {@code target/rules-release} and
 * {@code target/rules-define}, the {@code .json.gz} bundles decompressed: what ships, whatever
 * produced it. Not vacuous by a second instrument: the rule ids a bundle carries equal, per family,
 * the union of the ids of the packaged {@code rules-*.json}, and, where the build's
 * {@code corpus.provenance} switch is on, the bundle manifest's {@code corpus.commit} is the corpus
 * {@code HEAD} (a stale tree reds; {@code dirty} is not asserted). With the switch off the manifest
 * must carry no {@code corpus} record at all, and freshness rests on the clean build that generates
 * the trees before the tests.</li>
 * <li><b>Arm C, key ban</b> — no check file carries {@code Source.Rationale} (the authoring
 * rationale lives in the private rule catalog).</li>
 * </ul>
 * <p>
 * ⛔ The marker list is a <b>floor</b>: it proves the absence of the listed shapes, never that a
 * text is free of authoring jargon. Each finding names its file, so the red lists every offending
 * file, not the first one. A false positive is an exact allow row of the marker file (its count
 * exact both ways, the number of rows pinned), never a loosened pattern.
 * </p>
 * <p>
 * The planted controls below (RFI-P1 to RFI-P11) run the same scanner on in-memory texts and
 * temporary trees: a corpus file is never sabotaged to prove the guard bites.
 * </p>
 */
class RuleFilesInternalReferenceGuardTest
{

    /** The marker file, module-relative. */
    static final Path MARKERS = Path.of("src", "test", "resources",
            "internal-reference-markers.tsv");

    /** The pinned number of allow rows (exact: a row added or dropped reds). */
    static final int ALLOW_ROWS = 3;

    /** Tree label of the authored source files. */
    static final String SOURCE = "source";

    /** Tree label of the generated release trees. */
    static final String RELEASE = "release";

    /**
     * Floors on the files the source walk reads, per subtree and family — set below the
     * measurement, not on it; they exist so a walk that reads nothing (a moved root, an emptied
     * family) can never report a clean corpus. A family directory without a floor reds as well.
     */
    static final Map<String, Integer> SOURCE_FLOORS = Map.ofEntries(Map.entry("checks/CDISC", 1700),
            Map.entry("checks/COREJ", 2600), Map.entry("checks/DRAFT", 25),
            Map.entry("checks/FDA", 750), Map.entry("checks/PMDA", 900),
            Map.entry("docs/CDISC", 1600), Map.entry("docs/COREJ", 2600),
            Map.entry("docs/DRAFT", 1), Map.entry("docs/FDA", 650), Map.entry("docs/PMDA", 800),
            Map.entry("define/CDISC", 200), Map.entry("define/PMDA", 150), Map.entry("guide", 25),
            Map.entry("readme", 1), Map.entry("values", 2));

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private static final String YAML_SUFFIX = ".yaml";

    private static final String RULES_SRC = "rules-src";

    private static final String DEFINE_SRC = "rules-define-src";

    private static final String CHECKS = "checks";

    private static final String NO_RULE = "-";

    private static final String TEXT = "text";

    private static final int REPORT_HITS_PER_FILE = 3;

    private static @Nullable Scan sourceScan;

    // ------------------------------------------------------------------
    // the marker file
    // ------------------------------------------------------------------

    /** The two profiles (section 3 of the plan). */
    enum Profile
    {
        /** Rule files, value files and every release-tree file. */
        YAML,
        /** {@code rule-guide/**}{@code /*.md} and the distribution README. */
        MARKDOWN
    }


    /**
     * One marker pattern.
     *
     * @param klass
     *            its class, {@code K1}..{@code K7}
     * @param id
     *            its id within the class
     * @param pattern
     *            the compiled pattern (Unicode classes, as the python readers see it)
     * @param profiles
     *            the profiles it runs in
     */
    record Marker(String klass, String id, Pattern pattern, Set<Profile> profiles)
    {
    }


    /**
     * An exemption by pointer alone (the corpus commit, which changes with every commit).
     *
     * @param klass
     *            the class it exempts
     * @param tree
     *            the tree label
     * @param file
     *            the file
     * @param pointer
     *            the JSON pointer
     */
    record ExemptPointer(String klass, String tree, String file, String pointer)
    {
    }


    /**
     * One allow row: a measured false positive, exact both ways.
     *
     * @param tree
     *            {@code source} or {@code release}
     * @param file
     *            the file
     * @param rule
     *            the rule id, or {@code -}
     * @param part
     *            the part ({@code text}, {@code value}, {@code packaged}, {@code check},
     *            {@code docs}, {@code checkTree}, {@code docsTree}, {@code meta})
     * @param pointer
     *            the line number or the JSON pointer
     * @param klass
     *            the marker class
     * @param matched
     *            the matched text
     * @param count
     *            the exact number of hits it allows
     */
    record AllowRow(String tree, String file, String rule, String part, String pointer,
            String klass, String matched, int count)
    {

        boolean allows(Hit aHit)
        {
            return tree.equals(aHit.tree()) && file.equals(aHit.file()) && rule.equals(aHit.rule())
                    && part.equals(aHit.part()) && pointer.equals(aHit.pointer())
                    && klass.equals(aHit.klass()) && matched.equals(aHit.matched());
        }
    }


    /**
     * The parsed marker file.
     *
     * @param markers
     *            the patterns
     * @param licence
     *            the licence lines, exempt by exact text
     * @param exempt
     *            the pointer exemptions
     * @param allow
     *            the allow rows
     */
    record Markers(List<Marker> markers, List<String> licence, List<ExemptPointer> exempt,
            List<AllowRow> allow)
    {
    }


    /**
     * One marker hit.
     *
     * @param tree
     *            {@code source} or {@code release}
     * @param file
     *            the file (module-relative, or {@code target/<tree>/...})
     * @param rule
     *            the rule id, or {@code -}
     * @param part
     *            which part of the file
     * @param pointer
     *            the 1-based line, or the JSON pointer of the leaf
     * @param klass
     *            the marker class
     * @param id
     *            the marker id
     * @param matched
     *            the matched text
     */
    record Hit(String tree, String file, String rule, String part, String pointer, String klass,
            String id, String matched)
    {
    }


    /**
     * A walk's hits and what it read.
     *
     * @param hits
     *            every marker hit, unjudged
     * @param population
     *            files read per subtree and family ({@link #SOURCE_FLOORS} keys)
     */
    record Scan(List<Hit> hits, Map<String, Integer> population)
    {
    }


    /**
     * The hits no exemption or allow row covers, and the allow rows that do not hold.
     *
     * @param unallowed
     *            the real hits
     * @param allowProblems
     *            stale or miscounted allow rows
     */
    record Verdict(List<Hit> unallowed, List<String> allowProblems)
    {

        boolean clean()
        {
            return unallowed.isEmpty() && allowProblems.isEmpty();
        }
    }

    /**
     * Reads the marker file.
     *
     * @param aFile
     *            the TSV
     * @return the markers
     * @throws IOException
     *             if it cannot be read
     */
    static Markers loadMarkers(Path aFile) throws IOException
    {
        return parseMarkers(Files.readString(aFile, StandardCharsets.UTF_8));
    }


    /**
     * Parses the marker file text; an unknown row kind, an unknown profile or a short row is an
     * error, never skipped.
     *
     * @param aText
     *            the TSV text
     * @return the markers
     */
    static Markers parseMarkers(String aText)
    {
        List<Marker> markers = new ArrayList<>();
        List<String> licence = new ArrayList<>();
        List<ExemptPointer> exempt = new ArrayList<>();
        List<AllowRow> allow = new ArrayList<>();
        for (String line : aText.split("\n", -1))
        {
            if (line.isBlank() || line.startsWith("#"))
            {
                continue;
            }
            String[] c = line.split("\t", -1);
            switch (c[0])
            {
            case "kind", "allow-header", "profile" ->
            {
                // the column header rows and the profile descriptions
            }
            case "class" ->
            {
                require(c, 5, line);
                Set<Profile> profiles = EnumSet.noneOf(Profile.class);
                for (String p : c[4].split(",", -1))
                {
                    profiles.add(Profile.valueOf(p.strip().toUpperCase(Locale.ROOT)));
                }
                markers.add(new Marker(c[1], c[2],
                        Pattern.compile(c[3], Pattern.UNICODE_CHARACTER_CLASS), profiles));
            }
            case "licence" ->
            {
                require(c, 4, line);
                licence.add(c[3]);
            }
            case "exempt-pointer" ->
            {
                require(c, 4, line);
                int hash = c[3].indexOf('#');
                if (hash < 0)
                {
                    throw new IllegalArgumentException("exempt-pointer without #pointer: " + line);
                }
                exempt.add(new ExemptPointer(c[1], c[2], c[3].substring(0, hash),
                        c[3].substring(hash + 1)));
            }
            case "allow" ->
            {
                require(c, 9, line);
                allow.add(new AllowRow(c[1], c[2], c[3], c[4], c[5], c[6], c[7],
                        Integer.parseInt(c[8])));
            }
            default -> throw new IllegalArgumentException("unknown marker row kind: " + line);
            }
        }
        return new Markers(List.copyOf(markers), List.copyOf(licence), List.copyOf(exempt),
                List.copyOf(allow));
    }


    private static void require(String[] aColumns, int aCount, String aLine)
    {
        if (aColumns.length < aCount)
        {
            throw new IllegalArgumentException("marker row with " + aColumns.length + " column(s), "
                    + aCount + " needed: " + aLine);
        }
    }

    // ------------------------------------------------------------------
    // the scanner
    // ------------------------------------------------------------------


    /**
     * The marker hits of one string.
     *
     * @param aMarkers
     *            the markers
     * @param aProfile
     *            the profile
     * @param aText
     *            the text (one line, or one leaf value)
     * @param aTree
     *            the tree label
     * @param aFile
     *            the file
     * @param aRule
     *            the rule id
     * @param aPart
     *            the part
     * @param aPointer
     *            the line or pointer
     * @param aOut
     *            receives the hits
     */
    static void scanString(Markers aMarkers, Profile aProfile, String aText, String aTree,
            String aFile, String aRule, String aPart, String aPointer, List<Hit> aOut)
    {
        for (Marker m : aMarkers.markers())
        {
            if (!m.profiles().contains(aProfile))
            {
                continue;
            }
            Matcher matcher = m.pattern().matcher(aText);
            while (matcher.find())
            {
                aOut.add(new Hit(aTree, aFile, aRule, aPart, aPointer, m.klass(), m.id(),
                        matcher.group()));
            }
        }
    }


    /**
     * The marker hits of a text, line by line (pointer = the 1-based line); in the YAML profile the
     * licence lines are exempt by exact text. In the markdown profile each pair of adjacent lines
     * is also scanned joined by a space, and a match that crosses the join is reported (pointer
     * {@code n+m}): prose wraps, so a marker split over two lines is still a marker.
     *
     * @param aMarkers
     *            the markers
     * @param aProfile
     *            the profile
     * @param aText
     *            the whole text
     * @param aTree
     *            the tree label
     * @param aFile
     *            the file
     * @param aRule
     *            the rule id
     * @param aPart
     *            the part
     * @param aOut
     *            receives the hits
     */
    static void scanLines(Markers aMarkers, Profile aProfile, String aText, String aTree,
            String aFile, String aRule, String aPart, List<Hit> aOut)
    {
        String[] lines = aText.split("\n", -1);
        for (int i = 0; i < lines.length; i++)
        {
            if (aProfile == Profile.YAML && aMarkers.licence().contains(lines[i]))
            {
                continue;
            }
            scanString(aMarkers, aProfile, lines[i], aTree, aFile, aRule, aPart,
                    String.valueOf(i + 1), aOut);
            if (aProfile == Profile.MARKDOWN && i + 1 < lines.length)
            {
                scanJoin(aMarkers, lines[i], lines[i + 1], aTree, aFile, aRule, aPart,
                        (i + 1) + "+" + (i + 2), aOut);
            }
        }
    }


    /**
     * The markdown-profile hits of two adjacent lines joined by a space that CROSS the join: start
     * in the first line and end in the second, so neither line alone holds them (a match inside one
     * line is that line's own hit, never reported twice).
     */
    private static void scanJoin(Markers aMarkers, String aFirst, String aSecond, String aTree,
            String aFile, String aRule, String aPart, String aPointer, List<Hit> aOut)
    {
        // the indentation of a wrapped list item or comment line is layout, not text: one space
        String first = aFirst.stripTrailing();
        String joined = first + " " + aSecond.stripLeading();
        int join = first.length();
        for (Marker m : aMarkers.markers())
        {
            if (!m.profiles().contains(Profile.MARKDOWN))
            {
                continue;
            }
            Matcher matcher = m.pattern().matcher(joined);
            while (matcher.find())
            {
                if (matcher.start() < join && matcher.end() > join + 1)
                {
                    aOut.add(new Hit(aTree, aFile, aRule, aPart, aPointer, m.klass(), m.id(),
                            matcher.group()));
                }
            }
        }
    }


    /**
     * The marker hits of every string leaf of a JSON / YAML tree (YAML profile), each at its JSON
     * pointer.
     *
     * @param aMarkers
     *            the markers
     * @param aNode
     *            the node
     * @param aPointer
     *            its pointer
     * @param aTree
     *            the tree label
     * @param aFile
     *            the file
     * @param aRule
     *            the rule id
     * @param aPart
     *            the part
     * @param aOut
     *            receives the hits
     */
    static void scanLeaves(Markers aMarkers, JsonNode aNode, String aPointer, String aTree,
            String aFile, String aRule, String aPart, List<Hit> aOut)
    {
        if (aNode.isObject())
        {
            aNode.properties()
                    .forEach(e -> scanLeaves(aMarkers, e.getValue(),
                            aPointer + "/" + e.getKey().replace("~", "~0").replace("/", "~1"),
                            aTree, aFile, aRule, aPart, aOut));
        }
        else if (aNode.isArray())
        {
            for (int i = 0; i < aNode.size(); i++)
            {
                scanLeaves(aMarkers, aNode.get(i), aPointer + "/" + i, aTree, aFile, aRule, aPart,
                        aOut);
            }
        }
        else if (aNode.isTextual())
        {
            scanString(aMarkers, Profile.YAML, aNode.asText(), aTree, aFile, aRule, aPart, aPointer,
                    aOut);
        }
    }


    /**
     * Judges hits: drops the pointer exemptions, applies the allow rows of the tree (each exact
     * both ways; a row matching nothing is stale).
     *
     * @param aMarkers
     *            the markers
     * @param aTree
     *            the tree label whose allow rows apply
     * @param aHits
     *            the hits
     * @return the verdict
     */
    static Verdict judge(Markers aMarkers, String aTree, List<Hit> aHits)
    {
        List<Hit> left = new ArrayList<>();
        for (Hit h : aHits)
        {
            boolean exempt = aMarkers.exempt().stream()
                    .anyMatch(e -> e.klass().equals(h.klass()) && e.tree().equals(h.tree())
                            && e.file().equals(h.file()) && e.pointer().equals(h.pointer()));
            if (!exempt)
            {
                left.add(h);
            }
        }
        List<String> problems = new ArrayList<>();
        List<Hit> unallowed = new ArrayList<>(left);
        for (AllowRow row : aMarkers.allow())
        {
            if (!row.tree().equals(aTree))
            {
                continue;
            }
            long n = left.stream().filter(row::allows).count();
            if (n != row.count())
            {
                problems.add((n == 0 ? "stale allow row (matches nothing): "
                        : "allow row matches " + n + " hit(s), not " + row.count() + ": ") + row);
            }
            unallowed.removeIf(row::allows);
        }
        return new Verdict(unallowed, problems);
    }

    // ------------------------------------------------------------------
    // arm A: the source walk
    // ------------------------------------------------------------------


    /**
     * Arm A's walk over a module (the corpus, or a planted tree).
     *
     * @param aMarkers
     *            the markers
     * @param aModule
     *            the module root
     * @return the hits and the population read
     * @throws IOException
     *             if a file cannot be read
     */
    static Scan scanSource(Markers aMarkers, Path aModule) throws IOException
    {
        List<Hit> hits = new ArrayList<>();
        Map<String, Integer> population = new TreeMap<>();
        for (String sub : List.of(CHECKS, "docs"))
        {
            for (Path family : directories(aModule.resolve(RULES_SRC).resolve(sub)))
            {
                List<Path> files = yamlFiles(family);
                population.put(sub + "/" + family.getFileName(), files.size());
                for (Path f : files)
                {
                    scanLines(aMarkers, Profile.YAML, Files.readString(f, StandardCharsets.UTF_8),
                            SOURCE, rel(aModule, f), ruleOf(f), TEXT, hits);
                }
            }
        }
        for (Path family : directories(aModule.resolve(DEFINE_SRC).resolve(CHECKS)))
        {
            List<Path> files = yamlFiles(family);
            population.put("define/" + family.getFileName(), files.size());
            for (Path f : files)
            {
                scanLines(aMarkers, Profile.YAML, Files.readString(f, StandardCharsets.UTF_8),
                        SOURCE, rel(aModule, f), ruleOf(f), TEXT, hits);
            }
        }
        int values = 0;
        for (String name : List.of("source-documents.yaml", "package-standards.json"))
        {
            Path f = aModule.resolve(RULES_SRC).resolve(name);
            if (Files.isRegularFile(f))
            {
                values++;
                JsonNode tree = (name.endsWith(YAML_SUFFIX) ? YAML : JSON)
                        .readTree(Files.readString(f, StandardCharsets.UTF_8));
                scanLeaves(aMarkers, tree, "", SOURCE, rel(aModule, f), NO_RULE, "value", hits);
            }
        }
        population.put("values", values);
        List<Path> guide = new ArrayList<>();
        Path guideRoot = aModule.resolve("rule-guide");
        if (Files.isDirectory(guideRoot))
        {
            try (Stream<Path> walk = Files.walk(guideRoot))
            {
                walk.filter(
                        p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".md"))
                        .sorted().forEach(guide::add);
            }
        }
        population.put("guide", guide.size());
        Path readme = aModule.resolve(Path.of("src", "main", "resources", "dist", "README.md"));
        population.put("readme", Files.isRegularFile(readme) ? 1 : 0);
        if (Files.isRegularFile(readme))
        {
            guide.add(readme);
        }
        for (Path f : guide)
        {
            scanLines(aMarkers, Profile.MARKDOWN, Files.readString(f, StandardCharsets.UTF_8),
                    SOURCE, rel(aModule, f), NO_RULE, TEXT, hits);
        }
        return new Scan(hits, population);
    }


    /**
     * Arm A's non-vacuity: every subtree and family read at least its floor, and no family
     * directory was read that has no floor.
     *
     * @param aPopulation
     *            what the walk read
     * @param aFloors
     *            the floors
     * @return the problems
     */
    static List<String> populationProblems(Map<String, Integer> aPopulation,
            Map<String, Integer> aFloors)
    {
        List<String> out = new ArrayList<>();
        new TreeMap<>(aFloors).forEach((k, floor) ->
        {
            int n = aPopulation.getOrDefault(k, 0);
            if (n < floor)
            {
                out.add(k + ": " + n + " file(s) read, below the floor of " + floor);
            }
        });
        for (String k : aPopulation.keySet())
        {
            if (!aFloors.containsKey(k))
            {
                out.add(k + ": read but has no floor (a new family needs one)");
            }
        }
        return out;
    }


    /**
     * RFI-D6: the comment lines of a Define-XML check file are exactly the two licence lines (the
     * YAML parser's own comment events, so a {@code #} inside a quoted value is no comment and a
     * trailing comment is one).
     *
     * @param aText
     *            the file text
     * @param aLicence
     *            the licence lines
     * @return each comment beyond the licence lines (empty when exactly the licence lines)
     */
    static List<String> defineCommentProblems(String aText, List<String> aLicence)
    {
        LoaderOptions options = new LoaderOptions();
        options.setProcessComments(true);
        List<String> comments = new ArrayList<>();
        for (Event event : new Yaml(options).parse(new StringReader(aText)))
        {
            if (event instanceof CommentEvent c && c.getCommentType() != CommentType.BLANK_LINE)
            {
                comments.add("#" + c.getValue());
            }
        }
        if (comments.equals(aLicence))
        {
            return List.of();
        }
        List<String> extra = new ArrayList<>(comments);
        aLicence.forEach(extra::remove);
        if (extra.isEmpty())
        {
            extra.add("the licence lines are not exactly " + aLicence + ": " + comments);
        }
        return extra;
    }


    /**
     * Arm C: whether a check file carries {@code Source.Rationale}.
     *
     * @param aText
     *            the check YAML
     * @return true when it does
     * @throws IOException
     *             if it does not parse
     */
    static boolean carriesSourceRationale(String aText) throws IOException
    {
        JsonNode tree = YAML.readTree(aText);
        return tree != null && tree.path("Source").has("Rationale");
    }

    // ------------------------------------------------------------------
    // arm B: the release trees
    // ------------------------------------------------------------------


    /**
     * Arm B's walk over one generated tree: every file, the {@code .json.gz} bundles decompressed
     * (their {@code check} / {@code docs} texts line by line, their parsed trees and other keys
     * leaf by leaf), every {@code .json} leaf by leaf, any other file line by line.
     *
     * @param aMarkers
     *            the markers
     * @param aRoot
     *            the tree root
     * @param aLabel
     *            its label, {@code target/<dir>}
     * @return the hits
     * @throws IOException
     *             if a file cannot be read
     */
    static List<Hit> scanReleaseTree(Markers aMarkers, Path aRoot, String aLabel) throws IOException
    {
        List<Hit> hits = new ArrayList<>();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(aRoot))
        {
            files = walk.filter(Files::isRegularFile).sorted().toList();
        }
        for (Path f : files)
        {
            String file = aLabel + "/" + aRoot.relativize(f).toString().replace('\\', '/');
            String name = f.getFileName().toString();
            if (name.endsWith(".json.gz"))
            {
                JsonNode bundle = readGzip(f);
                for (Map.Entry<String, JsonNode> e : bundle.properties())
                {
                    String rule = e.getKey();
                    for (Map.Entry<String, JsonNode> part : e.getValue().properties())
                    {
                        String key = part.getKey();
                        JsonNode v = part.getValue();
                        if (("check".equals(key) || "docs".equals(key)) && v.isTextual())
                        {
                            scanLines(aMarkers, Profile.YAML, v.asText(), RELEASE, file, rule, key,
                                    hits);
                        }
                        else
                        {
                            scanLeaves(aMarkers, v, "", RELEASE, file, rule,
                                    "checkTree".equals(key) || "docsTree".equals(key) ? key
                                            : "meta",
                                    hits);
                        }
                    }
                }
            }
            else if (name.endsWith(".json"))
            {
                JsonNode root = JSON.readTree(f.toFile());
                JsonNode rules = root.path("rules");
                boolean byRule = "references.json".equals(name);
                for (Map.Entry<String, JsonNode> e : root.properties())
                {
                    String pointer = "/" + e.getKey().replace("~", "~0").replace("/", "~1");
                    if (e.getValue() == rules && rules.isObject())
                    {
                        rules.properties()
                                .forEach(r -> scanLeaves(aMarkers, r.getValue(),
                                        pointer + "/" + r.getKey(), RELEASE, file, r.getKey(),
                                        "packaged", hits));
                    }
                    else
                    {
                        scanLeaves(aMarkers, e.getValue(), pointer, RELEASE, file,
                                byRule ? e.getKey() : NO_RULE, "packaged", hits);
                    }
                }
            }
            else
            {
                scanLines(aMarkers, Profile.YAML, Files.readString(f, StandardCharsets.UTF_8),
                        RELEASE, file, NO_RULE, TEXT, hits);
            }
        }
        return hits;
    }


    /**
     * Arm B's population, by an instrument independent of the bundle writer: per family, the rule
     * ids of the bundle {@code source/rule-source-<family>.json.gz} equal the union of the ids of
     * the packaged {@code rules-<family>-*.json}; and, with the provenance switch on, the bundle
     * manifest was built from {@code aHead} (switched off, it carries no {@code corpus} record).
     *
     * @param aRoot
     *            the tree root
     * @param aLabel
     *            its label
     * @param aHead
     *            the corpus commit the tree must be built from
     * @param aProvenance
     *            whether the generators stamped the corpus provenance (the build's
     *            {@code corpus.provenance} switch)
     * @return the problems
     * @throws IOException
     *             if a file cannot be read
     */
    static List<String> releasePopulationProblems(Path aRoot, String aLabel, String aHead,
            boolean aProvenance)
        throws IOException
    {
        List<String> out = new ArrayList<>();
        Map<String, Set<String>> packaged = new TreeMap<>();
        try (Stream<Path> list = Files.list(aRoot))
        {
            for (Path p : list.sorted().toList())
            {
                String n = p.getFileName().toString();
                String[] parts = n.split("-", 3);
                if (n.startsWith("rules-") && n.endsWith(".json") && parts.length == 3)
                {
                    JSON.readTree(p.toFile()).path("rules").fieldNames().forEachRemaining(
                            id -> packaged.computeIfAbsent(parts[1], f -> new TreeSet<>()).add(id));
                }
            }
        }
        Map<String, Set<String>> bundled = new TreeMap<>();
        Path source = aRoot.resolve("source");
        if (Files.isDirectory(source))
        {
            try (Stream<Path> list = Files.list(source))
            {
                for (Path p : list.sorted().toList())
                {
                    String n = p.getFileName().toString();
                    if (n.startsWith("rule-source-") && n.endsWith(".json.gz"))
                    {
                        Set<String> ids = new TreeSet<>();
                        readGzip(p).fieldNames().forEachRemaining(ids::add);
                        bundled.put(n.substring("rule-source-".length(),
                                n.length() - ".json.gz".length()), ids);
                    }
                }
            }
        }
        if (packaged.isEmpty() || packaged.values().stream().mapToInt(Set::size).sum() == 0)
        {
            out.add(aLabel + ": no packaged rule read - the tree was not walked");
        }
        if (!packaged.keySet().equals(bundled.keySet()))
        {
            out.add(aLabel + ": bundle families " + bundled.keySet() + " are not the packaged ones "
                    + packaged.keySet());
        }
        packaged.forEach((family, ids) ->
        {
            Set<String> b = bundled.getOrDefault(family, Set.of());
            if (!ids.equals(b))
            {
                Set<String> missing = new TreeSet<>(ids);
                missing.removeAll(b);
                Set<String> surplus = new TreeSet<>(b);
                surplus.removeAll(ids);
                out.add(aLabel + " " + family + ": bundle ids differ from the packaged ids - "
                        + missing.size() + " not bundled " + first(missing) + ", " + surplus.size()
                        + " bundled only " + first(surplus));
            }
        });
        Path manifest = source.resolve("MANIFEST.json");
        JsonNode corpus = Files.isRegularFile(manifest)
                ? JSON.readTree(manifest.toFile()).path("corpus")
                : JSON.missingNode();
        String commit = corpus.path("commit").asText("");
        if (!aProvenance)
        {
            if (!corpus.isMissingNode())
            {
                out.add(aLabel + ": source/MANIFEST.json carries a corpus record " + corpus
                        + " with the provenance switch off");
            }
        }
        else if (!aHead.equals(commit))
        {
            out.add(aLabel + ": source/MANIFEST.json corpus.commit '" + commit
                    + "' is not the corpus HEAD '" + aHead + "' - a stale tree; regenerate it");
        }
        return out;
    }


    private static String first(Set<String> aIds)
    {
        return aIds.stream().limit(5).toList().toString();
    }


    private static JsonNode readGzip(Path aFile) throws IOException
    {
        try (InputStream in = new GZIPInputStream(Files.newInputStream(aFile)))
        {
            return JSON.readTree(in);
        }
    }


    /**
     * The corpus {@code HEAD} commit, from git itself (not from the build's own
     * {@code git.properties}, which the bundle writer reads too).
     *
     * @param aModule
     *            the module root
     * @return the full commit id
     * @throws IOException
     *             if git cannot tell
     */
    static String gitHead(Path aModule) throws IOException
    {
        Process git = new ProcessBuilder("git", "-C", aModule.toAbsolutePath().toString(),
                "rev-parse", "HEAD").redirectErrorStream(true).start();
        try
        {
            if (!git.waitFor(60, TimeUnit.SECONDS))
            {
                git.destroyForcibly();
                throw new IOException("git rev-parse HEAD did not finish within 60 s");
            }
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            git.destroyForcibly();
            throw new IOException("interrupted waiting for git rev-parse HEAD", e);
        }
        String out = new String(git.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                .strip();
        if (git.exitValue() != 0 || !out.matches("[0-9a-f]{40}"))
        {
            throw new IOException("the corpus HEAD is unknown (git rev-parse HEAD: rc "
                    + git.exitValue() + ", " + out + ") - arm B needs a git checkout");
        }
        return out;
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------


    private static List<Path> directories(Path aRoot) throws IOException
    {
        if (!Files.isDirectory(aRoot))
        {
            return List.of();
        }
        try (Stream<Path> list = Files.list(aRoot))
        {
            return list.filter(Files::isDirectory).sorted().toList();
        }
    }


    private static List<Path> yamlFiles(Path aRoot) throws IOException
    {
        try (Stream<Path> walk = Files.walk(aRoot))
        {
            return walk.filter(
                    p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(YAML_SUFFIX))
                    .sorted().toList();
        }
    }


    private static String rel(Path aModule, Path aFile)
    {
        return aModule.relativize(aFile).toString().replace('\\', '/');
    }


    private static String ruleOf(Path aFile)
    {
        String n = aFile.getFileName().toString();
        return n.substring(0, n.length() - YAML_SUFFIX.length());
    }


    /**
     * The offending files of a verdict, one line each (every file, never only the first), and the
     * full hit list written to {@code target/internal-reference-guard/<aName>.tsv}.
     */
    private static String report(String aName, Verdict aVerdict) throws IOException
    {
        Map<String, List<Hit>> byFile = new TreeMap<>();
        aVerdict.unallowed()
                .forEach(h -> byFile.computeIfAbsent(h.file(), f -> new ArrayList<>()).add(h));
        Path dir = CorpusPaths.moduleDir().resolve(Path.of("target", "internal-reference-guard"));
        Files.createDirectories(dir);
        StringBuilder tsv = new StringBuilder(
                "tree\tfile\trule\tpart\tpointer\tclass\tid\tmatched\n");
        aVerdict.unallowed().forEach(h -> tsv.append(String.join("\t", h.tree(), h.file(), h.rule(),
                h.part(), h.pointer(), h.klass(), h.id(), h.matched())).append('\n'));
        Files.writeString(dir.resolve(aName + ".tsv"), tsv.toString(), StandardCharsets.UTF_8);
        Files.writeString(dir.resolve(aName + "-files.txt"),
                byFile.isEmpty() ? "" : String.join("\n", byFile.keySet()) + "\n",
                StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        sb.append(byFile.size()).append(" file(s) with ").append(aVerdict.unallowed().size())
                .append(" internal-reference marker hit(s) (full list: ")
                .append(dir.resolve(aName + ".tsv")).append(')');
        aVerdict.allowProblems().forEach(p -> sb.append("\n  ").append(p));
        byFile.forEach((file, hits) ->
        {
            sb.append("\n  ").append(file).append(" (").append(hits.size()).append("):");
            hits.stream().limit(REPORT_HITS_PER_FILE)
                    .forEach(h -> sb.append(' ').append(h.klass()).append('/').append(h.id())
                            .append(" '").append(h.matched()).append("' @").append(h.part())
                            .append(':').append(h.pointer()).append(';'));
        });
        return sb.toString();
    }


    private static synchronized Scan corpusSource() throws IOException
    {
        if (sourceScan == null)
        {
            sourceScan = scanSource(loadMarkers(CorpusPaths.moduleDir().resolve(MARKERS)),
                    CorpusPaths.moduleDir());
        }
        return sourceScan;
    }

    // ------------------------------------------------------------------
    // the corpus arms
    // ------------------------------------------------------------------


    @Test
    void theMarkerFileHasItsPinnedShape() throws IOException
    {
        Markers m = loadMarkers(CorpusPaths.moduleDir().resolve(MARKERS));
        assertEquals(ALLOW_ROWS, m.allow().size(),
                "the allow-row count is pinned: a row added or dropped is a decision, not drift");
        assertEquals(
                List.of("# Copyright (C) 2025-2026 P-300.com",
                        "# SPDX-License-Identifier: AGPL-3.0-only"),
                m.licence(),
                "the licence lines, exactly as AuthoredRuleLicenseHeaderTest requires them");
        Set<String> classes = new TreeSet<>();
        m.markers().forEach(k -> classes.add(k.klass()));
        assertEquals(Set.of("K1", "K2", "K3", "K4", "K5", "K6", "K7"), classes,
                "every marker class of the plan's section 3 carries patterns");
        assertTrue(
                m.markers().stream().anyMatch(k -> k.profiles().contains(Profile.MARKDOWN)) && m
                        .markers().stream().anyMatch(k -> !k.profiles().contains(Profile.MARKDOWN)),
                "both profiles are in use");
    }


    /** Arm A, non-vacuity: the walk read every family at its floor. */
    @Test
    void armAReadsEveryFamilyAtItsFloor() throws IOException
    {
        List<String> problems = populationProblems(corpusSource().population(), SOURCE_FLOORS);
        assertEquals(List.of(), problems, "population " + corpusSource().population());
    }


    /** Arm A: no source file names an internal reference. */
    @Test
    void armANoSourceFileNamesAnInternalReference() throws IOException
    {
        Markers m = loadMarkers(CorpusPaths.moduleDir().resolve(MARKERS));
        Verdict v = judge(m, SOURCE, corpusSource().hits());
        String report = report("source", v);
        assertTrue(v.clean(), report);
    }


    /** Arm A, RFI-D6: a Define-XML check file carries exactly the two licence comment lines. */
    @Test
    void armADefineCheckFilesCarryOnlyTheLicenceComments() throws IOException
    {
        Markers m = loadMarkers(CorpusPaths.moduleDir().resolve(MARKERS));
        List<String> offenders = new ArrayList<>();
        int read = 0;
        for (Path family : directories(CorpusPaths.moduleDir().resolve(DEFINE_SRC).resolve(CHECKS)))
        {
            for (Path f : yamlFiles(family))
            {
                read++;
                List<String> extra = defineCommentProblems(
                        Files.readString(f, StandardCharsets.UTF_8), m.licence());
                if (!extra.isEmpty())
                {
                    offenders.add(rel(CorpusPaths.moduleDir(), f) + " (" + extra.size() + "): "
                            + extra.get(0));
                }
            }
        }
        assertTrue(read >= SOURCE_FLOORS.get("define/CDISC") + SOURCE_FLOORS.get("define/PMDA"),
                "only " + read + " define check file(s) read");
        assertTrue(offenders.isEmpty(), offenders.size() + " Define-XML check file(s) carry a"
                + " comment beyond the licence lines:\n  " + String.join("\n  ", offenders));
    }


    /** Arm C: no check file carries {@code Source.Rationale}. */
    @Test
    void armCNoCheckFileCarriesSourceRationale() throws IOException
    {
        List<String> offenders = new ArrayList<>();
        int read = 0;
        List<Path> roots = new ArrayList<>(
                directories(CorpusPaths.moduleDir().resolve(RULES_SRC).resolve(CHECKS)));
        roots.addAll(directories(CorpusPaths.moduleDir().resolve(DEFINE_SRC).resolve(CHECKS)));
        for (Path family : roots)
        {
            for (Path f : yamlFiles(family))
            {
                read++;
                if (carriesSourceRationale(Files.readString(f, StandardCharsets.UTF_8)))
                {
                    offenders.add(rel(CorpusPaths.moduleDir(), f));
                }
            }
        }
        int floor = SOURCE_FLOORS.entrySet().stream()
                .filter(e -> e.getKey().startsWith("checks/") || e.getKey().startsWith("define/"))
                .mapToInt(Map.Entry::getValue).sum();
        assertTrue(read >= floor, "only " + read + " check file(s) read, floor " + floor);
        assertTrue(offenders.isEmpty(),
                offenders.size() + " check file(s) carry Source.Rationale"
                        + " (it belongs to the catalog's rationale record):\n  "
                        + String.join("\n  ", offenders));
    }


    /**
     * Arm B: the generated release trees name no internal reference, and they are the trees of this
     * commit.
     */
    @Test
    void armBTheReleaseTreesNameNoInternalReference() throws IOException
    {
        Markers m = loadMarkers(CorpusPaths.moduleDir().resolve(MARKERS));
        String head = gitHead(CorpusPaths.moduleDir());
        String property = System.getProperty(RuleSourceBundleWriter.PROVENANCE_PROPERTY);
        assertTrue(property != null && !property.isBlank(), "Surefire must pass the generators' "
                + RuleSourceBundleWriter.PROVENANCE_PROPERTY + " switch");
        // the generators' own reading: on unless "false" (RuleSourceBundleWriter.provenance())
        boolean provenance = !"false".equalsIgnoreCase(property.strip());
        Map<String, Path> trees = new LinkedHashMap<>();
        trees.put("target/" + CorpusPaths.RELEASE_RULES_DIR_NAME, CorpusPaths.releaseRules());
        trees.put("target/" + CorpusPaths.DEFINE_RULES_DIR_NAME, CorpusPaths.defineRules());
        List<Hit> hits = new ArrayList<>();
        List<String> population = new ArrayList<>();
        for (Map.Entry<String, Path> t : trees.entrySet())
        {
            assertTrue(Files.isDirectory(t.getValue()),
                    t.getValue() + " does not exist - arm B scans the generated trees");
            hits.addAll(scanReleaseTree(m, t.getValue(), t.getKey()));
            population
                    .addAll(releasePopulationProblems(t.getValue(), t.getKey(), head, provenance));
        }
        assertEquals(List.of(), population, "arm B's population");
        Verdict v = judge(m, RELEASE, hits);
        String report = report("release", v);
        assertTrue(v.clean(), report);
    }

    // ------------------------------------------------------------------
    // planted controls (RFI-C7): permanent unit arms on the same scanner
    // ------------------------------------------------------------------


    private static Markers markers() throws IOException
    {
        return loadMarkers(CorpusPaths.moduleDir().resolve(MARKERS));
    }


    private static List<Hit> yamlHits(Markers aMarkers, String aText)
    {
        List<Hit> out = new ArrayList<>();
        scanLines(aMarkers, Profile.YAML, aText, SOURCE, "x.yaml", "X-1", TEXT, out);
        return out;
    }


    private static List<Hit> markdownHits(Markers aMarkers, String aText)
    {
        List<Hit> out = new ArrayList<>();
        scanLines(aMarkers, Profile.MARKDOWN, aText, SOURCE, "x.md", NO_RULE, TEXT, out);
        return out;
    }

    private static final String LICENCE_HEADER = "# Copyright (C) 2025-2026 P-300.com\n"
            + "# SPDX-License-Identifier: AGPL-3.0-only\n";

    /** RFI-P1: a Message naming a ruling reds. */
    @Test
    void p1AMessageNamingARulingReds() throws IOException
    {
        Markers m = markers();
        List<Hit> hits = yamlHits(m, LICENCE_HEADER + "Outcome:\n  Message: \"Reported for"
                + " information, not as an error (owner ruling Q25 (d)): 'N' belongs to it\"\n");
        Set<String> ids = new TreeSet<>();
        hits.forEach(h -> ids.add(h.id()));
        assertTrue(ids.containsAll(Set.of("owner", "ruling", "qid")), String.valueOf(hits));
        assertTrue(hits.stream().allMatch(h -> "4".equals(h.pointer())), "the Message line");
        assertFalse(judge(m, SOURCE, hits).clean());
    }


    /** RFI-P2: a define check text whose only marker sits in a {@code #} comment reds. */
    @Test
    void p2AMarkerInAYamlCommentReds() throws IOException
    {
        Markers m = markers();
        String text = LICENCE_HEADER + "Rule_Id: \"DEFINE-XML-0001\"\n"
                + "# see review-batch-a WARN 2\nMessage: \"The value is not valid\"\n";
        List<Hit> hits = yamlHits(m, text);
        assertEquals(List.of("4"), hits.stream().map(Hit::pointer).distinct().toList(),
                String.valueOf(hits));
        assertFalse(judge(m, SOURCE, hits).clean());
        assertEquals(List.of(), yamlHits(m, LICENCE_HEADER + "Message: \"The value\"\n"));
    }


    /** RFI-P3: arm C sees {@code Source.Rationale}, and only that key. */
    @Test
    void p3ASourceRationaleKeyReds() throws IOException
    {
        assertTrue(carriesSourceRationale("Core:\n  Id: \"X-1\"\nSource: {Rationale: \"x\"}\n"));
        assertTrue(carriesSourceRationale(LICENCE_HEADER
                + "Core:\n  Id: \"X-1\"\nSource:\n  Plain_Text: p\n  Rationale: \"\"\n"));
        assertFalse(carriesSourceRationale(
                "Core:\n  Id: \"X-1\"\nSource:\n  Plain_Text: \"the Rationale of it\"\n"));
        assertFalse(carriesSourceRationale("Core:\n  Id: \"X-1\"\nRationale: x\n"),
                "a root key of that name is the schema's business, not arm C's");
    }


    /** A release tree fixture: one family, one rule, a packaged file, a bundle and a manifest. */
    private static void writeTree(Path aRoot, String aBundleCheck, List<String> aBundleIds,
            List<String> aPackagedIds, @Nullable String aCommit)
        throws IOException
    {
        Files.createDirectories(aRoot.resolve("source"));
        ObjectNode pkg = JSON.createObjectNode();
        pkg.putObject("standards");
        ObjectNode rules = JSON.createObjectNode();
        pkg.set("rules", rules);
        aPackagedIds.forEach(id -> rules.putObject(id).put("Description", "A clean description."));
        Files.writeString(aRoot.resolve("rules-cdisc-sdtmig-3-4.json"), pkg.toString(),
                StandardCharsets.UTF_8);
        ObjectNode packages = JSON.createObjectNode();
        if (aCommit != null)
        {
            packages.putObject("corpus").put("commit", aCommit).put("dirty", false);
        }
        Files.writeString(aRoot.resolve("packages.json"), packages.toString(),
                StandardCharsets.UTF_8);
        ObjectNode bundle = JSON.createObjectNode();
        for (String id : aBundleIds)
        {
            ObjectNode e = bundle.putObject(id);
            e.put("family", "CDISC").put("check", aBundleCheck).put("docs",
                    "Core: \"" + id + "\"\n");
            e.putObject("checkTree").putObject("Core").put("Id", id);
        }
        try (OutputStream out = new GZIPOutputStream(Files
                .newOutputStream(aRoot.resolve("source").resolve("rule-source-cdisc.json.gz"))))
        {
            out.write(bundle.toString().getBytes(StandardCharsets.UTF_8));
        }
        ObjectNode manifest = JSON.createObjectNode();
        if (aCommit != null)
        {
            manifest.putObject("corpus").put("commit", aCommit).put("dirty", true);
        }
        Files.writeString(aRoot.resolve("source").resolve("MANIFEST.json"), manifest.toString(),
                StandardCharsets.UTF_8);
    }

    private static final String COMMIT = "de0a2e31459bf68a9df47f0a88cf8a47a364edb5";

    private static final String TREE = "target/rules-release";

    /** RFI-P4: arm B decompresses a bundle and reds on a marker in its check text. */
    @Test
    void p4AMarkerInsideAGzipBundleReds(@TempDir Path aTmp) throws IOException
    {
        Markers m = markers();
        writeTree(aTmp, LICENCE_HEADER + "Core:\n  Id: \"X-1\"\n# from PLAN-x\n", List.of("X-1"),
                List.of("X-1"), COMMIT);
        List<Hit> hits = scanReleaseTree(m, aTmp, TREE);
        assertEquals(List.of(new Hit(RELEASE, TREE + "/source/rule-source-cdisc.json.gz", "X-1",
                "check", "5", "K1", "plan", "PLAN-x")), judge(m, RELEASE, hits).unallowed());
        assertEquals(List.of(), releasePopulationProblems(aTmp, TREE, COMMIT, true));
    }


    /** RFI-P5: an allow row matching nothing is stale and reds; a miscounted one reds. */
    @Test
    void p5AStaleOrMiscountedAllowRowReds() throws IOException
    {
        Markers base = markers();
        List<Hit> hits = new ArrayList<>();
        scanString(base, Profile.YAML, "see https://x.example/review-services/a", SOURCE,
                "rules-src/source-documents.yaml", NO_RULE, "value", "/documents/1/landingPage",
                hits);
        AllowRow exact = new AllowRow(SOURCE, "rules-src/source-documents.yaml", NO_RULE, "value",
                "/documents/1/landingPage", "K6", "review-services", 1);
        Markers one = new Markers(base.markers(), base.licence(), base.exempt(), List.of(exact));
        assertTrue(judge(one, SOURCE, hits).clean(), "the exact row allows the hit");
        Markers stale = new Markers(base.markers(), base.licence(), base.exempt(),
                List.of(exact, new AllowRow(SOURCE, "rules-src/gone.yaml", NO_RULE, "value", "/a",
                        "K6", "review-services", 1)));
        Verdict s = judge(stale, SOURCE, hits);
        assertTrue(s.unallowed().isEmpty());
        assertEquals(1, s.allowProblems().size(), s.allowProblems().toString());
        assertTrue(s.allowProblems().get(0).startsWith("stale allow row"));
        Markers twice = new Markers(base.markers(), base.licence(), base.exempt(),
                List.of(new AllowRow(SOURCE, "rules-src/source-documents.yaml", NO_RULE, "value",
                        "/documents/1/landingPage", "K6", "review-services", 2)));
        assertFalse(judge(twice, SOURCE, hits).clean(), "a count is exact both ways");
        assertTrue(
                judge(base, RELEASE, List.of()).allowProblems().size() == base.allow().stream()
                        .filter(r -> RELEASE.equals(r.tree())).count(),
                "every release row of the marker file is stale on an empty scan");
    }


    /** RFI-P6: an empty or missing root reds the population. */
    @Test
    void p6AnEmptyRootRedsThePopulation(@TempDir Path aTmp) throws IOException
    {
        Markers m = markers();
        Files.createDirectories(aTmp.resolve(RULES_SRC).resolve(CHECKS).resolve("CDISC"));
        Scan scan = scanSource(m, aTmp);
        List<String> problems = populationProblems(scan.population(), SOURCE_FLOORS);
        assertTrue(problems.stream().anyMatch(p -> p.startsWith("checks/CDISC: 0 file(s)")),
                problems.toString());
        assertEquals(SOURCE_FLOORS.size(), problems.size(), "every floor reds: " + problems);
        assertTrue(populationProblems(Map.of("checks/NEW", 9), Map.of()).get(0)
                .contains("has no floor"));
        Files.createDirectories(aTmp.resolve("empty"));
        assertFalse(releasePopulationProblems(aTmp.resolve("empty"), TREE, COMMIT, true).isEmpty());
    }


    /**
     * RFI-P7: the false-positive shapes stay green — review wording, the PMDA authority sentence,
     * the IG's catalog name, the licence lines, instrument and charset names, an authority date and
     * an interval example.
     */
    @Test
    void p7TheFalsePositiveShapesStayGreen() throws IOException
    {
        Markers m = markers();
        List<String> clean = List.of("The finding is surfaced for review.",
                "the reviewer decides whether the value is acceptable",
                "Note: Refer to the data standards catalog by the relevant Regulatory Agency for"
                        + " the versions accepted.",
                "the supplier-provided catalog name of the dictionary",
                "# SPDX-License-Identifier: AGPL-3.0-only",
                "Any version 2018-02-05 or earlier is accepted.",
                "the SF-36 and the PHQ-9 / GAD-7 questionnaires, encoded in UTF-8",
                "the codelist-meta command prints it", "a duration such as PT2H/2020-04-10T10:00");
        for (String text : clean)
        {
            List<Hit> y = new ArrayList<>();
            scanString(m, Profile.YAML, text, SOURCE, "x.yaml", "X-1", TEXT, "1", y);
            assertEquals(List.of(), y, "YAML profile: " + text);
            assertEquals(List.of(), markdownHits(m, text), "markdown profile: " + text);
        }
        assertEquals(List.of(), yamlHits(m, LICENCE_HEADER), "the licence lines, exempt by text");
    }


    /** RFI-P8 (RFI-D6): a define check text with one non-licence comment reds. */
    @Test
    void p8ADefineCommentBeyondTheLicenceReds() throws IOException
    {
        List<String> licence = markers().licence();
        String body = "Rule_Id: \"DEFINE-XML-0001\"\nMessage: \"a # is no comment in a value\"\n";
        assertEquals(List.of(), defineCommentProblems(LICENCE_HEADER + body, licence));
        assertEquals(List.of("# uses the when-deref shape"), defineCommentProblems(
                LICENCE_HEADER + "# uses the when-deref shape\n" + body, licence));
        assertEquals(List.of("# twin note"),
                defineCommentProblems(LICENCE_HEADER + "Rule_Id: \"DEFINE-XML-0001\" # twin note\n",
                        licence),
                "a trailing comment is a comment");
        assertFalse(defineCommentProblems(body, licence).isEmpty(), "no licence lines");
        assertFalse(
                defineCommentProblems(LICENCE_HEADER + LICENCE_HEADER + body, licence).isEmpty(),
                "doubled licence lines");
    }


    /**
     * T2 fold L3: the markdown profile scans adjacent-line joins — a marker wrapped over two lines
     * reds once, a marker inside one line is not reported a second time from the join.
     */
    @Test
    void markdownProfileReadsAMarkerWrappedOverTwoLines() throws IOException
    {
        Markers m = markers();
        List<Hit> wrapped = markdownHits(m, "the fix came with PACK\nW in December");
        assertEquals(List.of("1+2"), wrapped.stream().map(Hit::pointer).toList(),
                "PACK / W wrapped: " + wrapped);
        List<Hit> indented = markdownHits(m, "- decided in PACK\n  W in December");
        assertEquals(List.of("1+2"), indented.stream().map(Hit::pointer).toList(),
                "PACK / W wrapped onto an indented list line: " + indented);
        assertEquals(List.of(), markdownHits(m, "PACK\nand more"), "no marker across the join");
        List<Hit> inLine = markdownHits(m, "Decided in PLAN-x.\nNext line.");
        assertEquals(List.of("1"), inLine.stream().map(Hit::pointer).toList(),
                "a one-line hit is reported once: " + inLine);
    }


    /** RFI-P9: the markdown profile — page links green, plan names red, in HTML comments too. */
    @Test
    void p9TheMarkdownProfile() throws IOException
    {
        Markers m = markers();
        assertEquals(List.of(), markdownHits(m, "See [the joins page](other-page.md) and x.tsv."));
        assertFalse(markdownHits(m, "Decided in PLAN-x.").isEmpty(), "prose");
        assertFalse(markdownHits(m, "<!-- Grounded: PLAN-x -->").isEmpty(),
                "an HTML comment (RFI-D5 (h2))");
        assertFalse(markdownHits(m, "<!--\nGrounded:\n PLAN-x\n-->").isEmpty(),
                "a multi-line HTML comment");
        assertFalse(markdownHits(m, "[x](../plans/foo.md)").isEmpty(), "a link into plans/");
        assertFalse(yamlHits(m, "see other-page.md").isEmpty(),
                "the YAML profile keeps K2's files");
        assertEquals(List.of(), markdownHits(m, "checked 2026-10-05 by"),
                "no dated-note pattern in markdown");
        assertFalse(yamlHits(m, "checked 2026-10-05 by").isEmpty(), "the YAML profile has it");
    }


    /**
     * RFI-P10 and every marker row: one planted positive per pattern, and each pattern hits its own
     * sample — a pattern that matches nothing (a dead regex, a typo) reds here, and so does a
     * marker row with no planted positive.
     */
    @Test
    void p10EveryMarkerHitsItsPlantedPositive() throws IOException
    {
        Map<String, String> samples = Map.ofEntries(Map.entry("plan", "PLAN-cleanup"),
                Map.entry("plans-dir", "plans/x"), Map.entry("pack", "PACK K rule round"),
                Map.entry("handoff", "HANDOFF-3"), Map.entry("blueprint", "BLUEPRINT-oss"),
                Map.entry("file-md-tsv", "decisions in RULED.md"),
                Map.entry("folder", "see findings/x"), Map.entry("lessons", "LESSONS 57"),
                Map.entry("handover", "the HANDOVER block"), Map.entry("owner", "the owner said"),
                Map.entry("ruling", "by ruling"), Map.entry("ruled", "as ruled"),
                Map.entry("qid", "(Q25)"), Map.entry("dog-id", "D-TA-2 and D-12"),
                Map.entry("prefixed-qdcg", "RFI-Q3"), Map.entry("short-id", "DCE-1"),
                Map.entry("batch", "batch 3 #12"), Map.entry("authoring-rule-id", "(R-4.11)"),
                Map.entry("rv", "RV-B2"), Map.entry("fix", "FIX-A"),
                Map.entry("sev-id", "review MED-2"),
                Map.entry("rule-round", "Rule round 2026-10-12"), Map.entry("lane", "lane F1"),
                Map.entry("sweep", "the sweeps"), Map.entry("fix-pass", "fix-pass"),
                Map.entry("coordinator", "the coordinator"), Map.entry("meta", "the meta repo"),
                Map.entry("catalog", "catalog entry"), Map.entry("corpus-queue", "corpus queue"),
                Map.entry("hash", "precedent f8396a4f"), Map.entry("review-file", "review-batch-a"),
                Map.entry("review-finding", "Review finding"), Map.entry("minted", "MINTED"),
                Map.entry("precedent", "Precedent"), Map.entry("disagreement", "DISAGREEMENT"),
                Map.entry("dated-note", "checked 2026-10-05 by"));
        Markers m = markers();
        Set<String> ids = new TreeSet<>();
        List<String> missed = new ArrayList<>();
        for (Marker k : m.markers())
        {
            ids.add(k.id());
            String sample = samples.get(k.id());
            if (sample == null)
            {
                missed.add(k.id() + ": no planted positive");
                continue;
            }
            Profile p = k.profiles().contains(Profile.YAML) ? Profile.YAML : Profile.MARKDOWN;
            List<Hit> hits = new ArrayList<>();
            scanString(m, p, sample, SOURCE, "x.yaml", "X-1", TEXT, "1", hits);
            if (hits.stream().noneMatch(h -> h.id().equals(k.id())))
            {
                missed.add(k.id() + ": does not hit '" + sample + "' (" + hits + ")");
            }
        }
        assertEquals(List.of(), missed);
        assertEquals(samples.keySet(), ids, "a planted positive without a marker row");
    }


    /**
     * RFI-P11: arm B's population — a manifest of another commit reds, bundle ids that differ from
     * the packaged ids red, and a tree whose only commit hash is {@code /corpus/commit} is green;
     * with the provenance switch off a corpus record reds and a tree without one is green.
     */
    @Test
    void p11ArmBPopulationAndTheCommitPointer(@TempDir Path aTmp) throws IOException
    {
        Markers m = markers();
        String clean = LICENCE_HEADER + "Core:\n  Id: \"X-1\"\n";
        Path good = aTmp.resolve("good");
        writeTree(good, clean, List.of("X-1"), List.of("X-1"), COMMIT);
        assertEquals(List.of(), releasePopulationProblems(good, TREE, COMMIT, true));
        List<Hit> hits = scanReleaseTree(m, good, TREE);
        assertTrue(hits.stream().anyMatch(h -> "K5".equals(h.klass())),
                "the commit is a K5 hit before the exemption: " + hits);
        assertTrue(judge(m, RELEASE, hits).unallowed().isEmpty(),
                "only /corpus/commit carries a hash: " + judge(m, RELEASE, hits).unallowed());
        assertTrue(releasePopulationProblems(good, TREE, "0".repeat(40), true).stream()
                .anyMatch(p -> p.contains("is not the corpus HEAD")), "a stale tree reds");
        assertTrue(
                releasePopulationProblems(good, TREE, COMMIT, false).stream()
                        .anyMatch(p -> p.contains("with the provenance switch off")),
                "switched off, a corpus record reds");
        Path unstamped = aTmp.resolve("unstamped");
        writeTree(unstamped, clean, List.of("X-1"), List.of("X-1"), null);
        assertEquals(List.of(), releasePopulationProblems(unstamped, TREE, COMMIT, false),
                "switched off, a tree without a corpus record is green");
        assertTrue(
                releasePopulationProblems(unstamped, TREE, COMMIT, true).stream()
                        .anyMatch(p -> p.contains("is not the corpus HEAD")),
                "switched on, a tree without a corpus record reds");
        Path skewed = aTmp.resolve("skewed");
        writeTree(skewed, clean, List.of("X-1"), List.of("X-1", "X-2"), COMMIT);
        assertTrue(releasePopulationProblems(skewed, TREE, COMMIT, true).stream()
                .anyMatch(p -> p.contains("bundle ids differ")), "a rule packaged but not bundled");
        Path hashed = aTmp.resolve("hashed");
        writeTree(hashed, clean + "# precedent f8396a4f\n", List.of("X-1"), List.of("X-1"), COMMIT);
        assertTrue(
                judge(m, RELEASE, scanReleaseTree(m, hashed, TREE)).unallowed().stream()
                        .anyMatch(h -> "f8396a4f".equals(h.matched())),
                "a hash anywhere but /corpus/commit reds");
    }


    /** The marker file's own grammar: an unknown row kind is an error, never skipped. */
    @Test
    void anUnknownMarkerRowKindIsAnError()
    {
        assertEquals(1, parseMarkers("# c\nclass\tK1\tplan\t\\bPLAN-\tyaml\n").markers().size());
        assertThrows(IllegalArgumentException.class,
                () -> parseMarkers("clas\tK1\tplan\t\\bPLAN-\tyaml\n"), "a misspelt row kind");
        assertThrows(IllegalArgumentException.class,
                () -> parseMarkers("class\tK1\tplan\t\\bPLAN-\tyml\n"), "an unknown profile");
    }
}
