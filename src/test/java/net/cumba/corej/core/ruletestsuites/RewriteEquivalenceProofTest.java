package net.cumba.corej.core.ruletestsuites;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.census.PerDomainCopyCensus;
import net.cumba.corej.core.exec.RuleSpecialiser;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner;
import net.cumba.datatable.view.OverlayDataTable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The scenario equivalence proof of a decided REWRITE (meta
 * {@code PLAN-bugfix-corej-rule-per-domain-copies} 3.7, A3): for every member of every decision of
 * {@code per-domain-copy-decisions.tsv} with {@code rewrite} {@code CHECK}, the member's packaged
 * rule and the same rule under the rewritten domain-neutral Check (its texts file's
 * {@code Field_Edits} Check value) answer alike on each of the member's own scenarios and on its
 * adversarial plants: the {@code DOMAIN} column wrong on EVERY row (a dataset whose name is not its
 * DOMAIN — what {@code ds_domain()} would read as the scope base) and lower-cased on every row, and
 * the dataset (member) NAME lower-cased — once with {@code DOMAIN} the member's own upper-case code
 * on every row ({@code ae.csv} with {@code DOMAIN="AE"}: Scope matching upper-cases the name,
 * {@code ds_name()} reads it raw — RV-A3a HIGH-1), once with {@code DOMAIN} as written. A
 * difference names the member, scenario and plant. An instrument, run BEFORE the apply
 * ({@code -Dcorej.rewrite.proof=true}). After the apply a member that {@link #MERGED_IDS} records
 * as merged is skipped and printed ({@code [rewrite-proof] <id> merged into <survivor> ...}): its
 * rules-src file and packaged rule are gone, its proof is the recorded run the decision's
 * {@code Rewrite_Proof} names, and its decision prints {@code state <set_key> applied ...} with no
 * hash (an applied set has no state to prove; the applier skips it before reading a proof). The
 * survivor is still compared, over every scenario re-homed to it, so a decided Check that no longer
 * answers as the shipped survivor does still goes red. Each compared member prints one
 * {@code [rewrite-proof] <id> ...} line, and each decision one
 * {@code [rewrite-proof] state <set_key> <sha256>} line — the hash of the proved state: every
 * member's {@code rules-src} text, the decision's texts file, this test's own source and the engine
 * it ran on ({@link #stateHash}), so the applier refuses a proof of another state (RV-A3b MED-3)
 * and one made by another version of this instrument or on another engine (CL-A3 LOW-2). The lines
 * are also written to {@code target/rewrite-proof/rewrite-proof.log} with the sentinel
 * {@code rewrite-proof.rc} beside it ({@code 0} only when nothing differs) — the record a
 * decision's {@code Rewrite_Proof} run names once copied to
 * {@code registers/rule-inventory/per-domain-copy-runs/}.
 *
 * <p>
 * Listed movements, each counted on the summary line and never a difference: the
 * {@code dataset_name} value a {@code ds_name()} rewrite adds, the skip reason naming the untyped
 * {@code DOMAIN} (R-4.31), and — for a rewrite with domain-neutral {@code Bindings} and {@code --}
 * names ({@code PLAN-feature-corej-own-domain-in-cross-dataset-filters}, rule round 2026-11-SA) —
 * renamed or added {@code $}-binding values with every row and column value equal, and, under the
 * {@code DOMAIN=XX} plant only, the SKIP of a {@code --} requirement resolved against the planted
 * code ({@code (resolved XX…)}: the wildcard prefix follows the {@code DOMAIN} cell, as every
 * per-domain merge's does). A member-RENAME plant (review RV-OD2 M2) runs each scenario under a
 * name that does not carry the domain, DOMAIN as written: a rewrite that reads the domain from the
 * name while its {@code --} names follow the DOMAIN cell differs there.
 * </p>
 */
class RewriteEquivalenceProofTest
{

    static final String PROPERTY = "corej.rewrite.proof";

    /** The value a ds_name() read adds to a finding's values (see {@link #compare}). */
    private static final java.util.regex.Pattern DATASET_NAME = java.util.regex.Pattern
            .compile("(, )?dataset_name=[^,}]*(, )?");

    private static int valueOnly;

    /**
     * Outcomes whose only difference is the skip reason naming the decided untyped {@code DOMAIN}
     * (the ride-along Requirements edit, R-4.31 — A3-FIN3's listed movement).
     */
    private static int untypedOnly;

    /**
     * Outcomes whose only difference is the {@code $}-binding values a finding reports (OD,
     * {@code PLAN-feature-corej-own-domain-in-cross-dataset-filters}): a rewrite whose
     * {@code Bindings} are domain-neutral renames the members' bindings ({@code $tr_links} →
     * {@code $links}) and reports the new dataset-level ones ({@code $domain=TR}). Taken only when
     * the verdict, the rows and every non-{@code $} value are equal and each row's member {@code $}
     * values are still among the rewritten row's ({@link #bindingsRenamedOnly}).
     */
    private static int bindingRenamed;

    /**
     * Outcomes of the {@code DOMAIN=XX} plant whose only difference is that the rewrite's
     * {@code --} names resolve against the planted {@code DOMAIN} (OD): the rewritten rule is
     * SKIPPED by a {@code Requirements.Variables} entry spelled {@code --} — the variable wildcard
     * prefix follows the {@code DOMAIN} cell, as every per-domain merge's {@code --} spelling does
     * (R-4.33), while the member named its own literal columns ({@link #wildcardFollowsPlant}).
     */
    private static int wildcardPlant;

    /**
     * Outcomes whose only difference is a SKIP reason naming the rewrite's {@code --} spelling of
     * the member's own variable (OD): the same SKIPPED verdict, the reason's {@code --X (resolved
     * Y)} read as {@code Y} and a bare {@code --X} as the member's code + {@code X}
     * ({@link #wildcardSkipReasonOnly}) — the R-4.31 movement's shape for a {@code --} name.
     */
    private static int wildcardReason;

    /** One {@code $}-binding entry of a rendered finding's values. */
    private static final java.util.regex.Pattern BINDING_VALUE = java.util.regex.Pattern
            .compile("(, )?\\$[A-Za-z0-9_]+=([^,}]*)");

    /** The label suffix of the plant that writes another domain code into every row. */
    private static final String XX_PLANT = " [DOMAIN=XX on every row]";

    private static final Path RESOURCE_BASE = Path.of(System.getProperty("projectBasedir"))
            .resolve("src/test/resources/net/cumba/corej/core/ruletestsuites/corej");

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    @Test
    void eachRewrittenMemberAnswersAsItsOwnCheckDid() throws IOException
    {
        assumeTrue(Boolean.getBoolean(PROPERTY), "an instrument: -D" + PROPERTY + "=true");
        Path module = CorpusPaths.moduleDir();
        Map<String, JsonNode> rewritten = new TreeMap<>();
        Map<String, List<JsonNode>> edits = new TreeMap<>();
        Map<String, String> states = new TreeMap<>();
        Map<String, String> merged = mergedIds(module);
        List<String> skipped = new ArrayList<>();
        List<String> header = null;
        for (String line : Files.readAllLines(
                module.resolve("registers/rule-inventory/per-domain-copy-decisions.tsv"), UTF_8))
        {
            List<String> c = List.of(line.split("\t", -1));
            if (header == null)
            {
                header = c;
                continue;
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 0; i < header.size() && i < c.size(); i++)
            {
                row.put(header.get(i), c.get(i));
            }
            if (!"CHECK".equals(row.getOrDefault("rewrite", "-")))
            {
                continue;
            }
            JsonNode texts = YAML.readTree(module.resolve(row.get("texts")).toFile());
            JsonNode check = null;
            List<JsonNode> valueEdits = new ArrayList<>();
            for (JsonNode e : texts.path("Field_Edits"))
            {
                if ("Check".equals(e.path("field").asText()) && e.has("value"))
                {
                    check = e.get("value");
                }
                if (e.has("value"))
                {
                    valueEdits.add(e); // Bindings / Sensitivity / Outcome.Output_Variables ride
                                       // along
                }
            }
            assertTrue(check != null, row.get("set_key") + ": a REWRITE without a Check value");
            List<String> members = List.of(row.get("members").split(",", -1));
            int gone = 0;
            for (String id : members)
            {
                String survivor = merged.get(id);
                if (survivor != null)
                {
                    // merged away by the apply: its rules-src file and packaged rule are gone and
                    // its scenarios live on under the survivor, which is compared; its own proof
                    // is the recorded run the decision names
                    skipped.add("[rewrite-proof] " + id + " merged into " + survivor + " ("
                            + MERGED_IDS + ") - skipped, its proof is the recorded run");
                    gone++;
                    continue;
                }
                rewritten.put(id, check);
                edits.put(id, valueEdits);
            }
            // the proved state binds every member's rules-src text: once the record marks a member
            // merged the decision is applied and there is no state left to prove (the applier
            // skips an applied set before it reads a proof), so none is printed
            states.put(row.get("set_key"),
                    gone > 0 ? "applied - " + gone + " of " + members.size() + " members merged ("
                            + MERGED_IDS + "), no state"
                            : stateHash(module, members, row.get("texts"), engineIdentity()));
        }
        assumeTrue(!rewritten.isEmpty(), "no REWRITE decision");
        SortedMap<String, JsonNode> corpus = PerDomainCopyCensus.readCorpus(module);
        Path work = module.resolve("target").resolve("rewrite-proof");
        Path base = clean(work.resolve("base"));
        Path after = clean(work.resolve("after"));
        try (Stream<Path> s = Files.list(CorpusPaths.rules()))
        {
            for (Path pkg : s.filter(p -> p.getFileName().toString().startsWith("rules-corej-")
                    && p.getFileName().toString().endsWith(".json")).sorted().toList())
            {
                ObjectNode root = (ObjectNode) JSON.readTree(pkg.toFile());
                ObjectNode keepBase = JSON.createObjectNode();
                ObjectNode keepAfter = JSON.createObjectNode();
                root.get("rules").properties().forEach(e ->
                {
                    JsonNode check = rewritten.get(e.getKey());
                    if (check != null)
                    {
                        ObjectNode copy = ((ObjectNode) e.getValue()).deepCopy();
                        for (JsonNode edit : edits.get(e.getKey()))
                        {
                            set(copy, edit.path("field").asText(), edit.get("value"));
                        }
                        copy.set("Check", check);
                        keepBase.set(e.getKey(), e.getValue());
                        keepAfter.set(e.getKey(), copy);
                    }
                });
                if (!keepBase.isEmpty())
                {
                    write(root, keepBase, base.resolve(pkg.getFileName().toString()));
                    write(root, keepAfter, after.resolve(pkg.getFileName().toString()));
                }
            }
        }
        Map<String, Map<String, Rule>> before = AbstractRuleTestSuitesFactory.loadFamily(base,
                "corej");
        Map<String, Map<String, Rule>> under = AbstractRuleTestSuitesFactory.loadFamily(after,
                "corej");
        List<String> differences = new ArrayList<>();
        List<String> log = new ArrayList<>();
        Files.deleteIfExists(work.resolve("rewrite-proof.rc"));
        int compared = 0;
        for (String id : rewritten.keySet())
        {
            Path dir = RESOURCE_BASE.resolve(id);
            List<Path> files = Files.isDirectory(dir) ? scenarios(dir) : List.of();
            String domain = corpus.containsKey(id)
                    ? PerDomainCopyCensus.singleDomain(corpus.get(id))
                    : null;
            int mine = 0;
            for (Path file : files)
            {
                RuleTestScenario s = RuleTestCdt.load(file);
                Rule a = RuleSpecialiser.specialise(
                        AbstractRuleTestSuitesFactory.resolveIn(before, s), null, domain);
                Rule b = RuleSpecialiser.specialise(
                        AbstractRuleTestSuitesFactory.resolveIn(under, s), null, domain);
                OverlayDataTable primary = s.primaryTable();
                String rel = id + " " + RESOURCE_BASE.relativize(file);
                if (a == null || b == null || primary == null)
                {
                    differences.add(rel + ": unresolved");
                    continue;
                }
                mine += compare(differences, rel, file, s, a, b, primary, null, domain);
                if (primary.getMetaData().getColumnIndex("DOMAIN") >= 0)
                {
                    mine += compare(differences, rel + " [DOMAIN=XX on every row]", file, s, a, b,
                            primary, t -> fill(t, "DOMAIN", "XX"), domain);
                    mine += compare(differences, rel + " [DOMAIN lower-cased]", file, s, a, b,
                            primary, t -> fill(t, "DOMAIN", domain == null ? "xx"
                                    : domain.toLowerCase(java.util.Locale.ROOT)),
                            domain);
                }
                String name = primary.getMetaData().getName();
                if (name != null && !name.equals(name.toLowerCase(java.util.Locale.ROOT)))
                {
                    // RV-A3a HIGH-1: a member named in lower case (a library member named after its
                    // file, ae.csv) is in its domain's scope - Scope matching upper-cases the name
                    // -
                    // while ds_name() answers it raw
                    String lower = name.toLowerCase(java.util.Locale.ROOT);
                    if (domain != null && primary.getMetaData().getColumnIndex("DOMAIN") >= 0)
                    {
                        mine += compare(differences, rel + " [member name lower-cased, DOMAIN="
                                + domain + " on every row]", file, s, a, b, primary, t ->
                                {
                                    t.setTableName(lower);
                                    fill(t, "DOMAIN", domain);
                                }, domain);
                    }
                    mine += compare(differences, rel + " [member name lower-cased]", file, s, a, b,
                            primary, t -> t.setTableName(lower), domain);
                }
                if (name != null && domain != null
                        && primary.getMetaData().getColumnIndex("DOMAIN") >= 0)
                {
                    // review RV-OD2 M2: a member whose NAME does not carry its domain, DOMAIN as
                    // written - the scope admits it as a split by its base (RESPONSE with DOMAIN =
                    // TR); a rewrite reading the domain from the name (prefix(ds_name(), 2)) while
                    // its -- names follow the DOMAIN cell diverges here, and no other plant renames
                    String renamed = "QZ" + name.toUpperCase(java.util.Locale.ROOT) + "X";
                    mine += compare(differences, rel + " [member renamed " + renamed + "]", file, s,
                            a, b, primary, t -> t.setTableName(renamed), domain);
                }
            }
            compared += mine;
            log.add("[rewrite-proof] " + id + " scenarios " + files.size() + ", compared outcomes "
                    + mine);
            if (files.isEmpty())
            {
                differences.add(id + ": no scenario exercises it — nothing proves the rewrite");
            }
        }
        List<String> lines = new ArrayList<>(log);
        lines.addAll(skipped);
        lines.add("[rewrite-proof] engine " + engineIdentity());
        states.forEach((k, h) -> lines.add("[rewrite-proof] state " + k + " " + h));
        lines.add("[rewrite-proof] members " + rewritten.size() + " (merged, skipped "
                + skipped.size() + "), compared " + compared + ", differences " + differences.size()
                + "; report-value movement (dataset_name added," + " verdict equal) on " + valueOnly
                + " outcomes; skip reason naming the untyped DOMAIN (R-4.31) on " + untypedOnly
                + " outcomes; renamed or added $-binding values (rows and column values equal) on "
                + bindingRenamed + " outcomes; -- names resolved against the planted DOMAIN=XX on "
                + wildcardPlant + " outcomes; a skip reason naming the -- spelling of the member's"
                + " own variable on " + wildcardReason + " outcomes");
        lines.forEach(System.out::println);
        Files.writeString(work.resolve("rewrite-proof.log"), String.join("\n", lines) + "\n",
                UTF_8);
        Path rc = work.resolve("rewrite-proof.rc");
        Path tmp = work.resolve("rewrite-proof.rc.tmp");
        Files.writeString(tmp, (compared > 0 && differences.isEmpty() ? "0" : "1") + "\n", UTF_8);
        Files.move(tmp, rc, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        assertTrue(compared > 0, "nothing compared");
        assertEquals(List.of(), differences);
    }

    /** This instrument's source, module-relative: the proved state binds it (CL-A3 LOW-2). */
    static final String INSTRUMENT = "src/test/java/net/cumba/corej/core/ruletestsuites/"
            + "RewriteEquivalenceProofTest.java";

    /** The record of merged ids (module-relative): {@code old_id} → {@code survivor_id}. */
    static final String MERGED_IDS = "registers/rule-inventory/merged-rule-ids.tsv";

    /**
     * The members the apply merged away: {@code old_id} → {@code survivor_id} of
     * {@link #MERGED_IDS}, read by its header (empty when the file is absent - before any apply).
     */
    static Map<String, String> mergedIds(Path aModule) throws IOException
    {
        Map<String, String> out = new TreeMap<>();
        Path file = aModule.resolve(MERGED_IDS);
        if (!Files.isRegularFile(file))
        {
            return out;
        }
        List<String> lines = Files.readAllLines(file, UTF_8);
        List<String> header = lines.isEmpty() ? List.of() : List.of(lines.get(0).split("\t", -1));
        int old = header.indexOf("old_id");
        int survivor = header.indexOf("survivor_id");
        assertTrue(old >= 0 && survivor >= 0, MERGED_IDS + ": no old_id / survivor_id column");
        for (String line : lines.subList(1, lines.size()))
        {
            List<String> c = List.of(line.split("\t", -1));
            if (c.size() > Math.max(old, survivor) && !c.get(old).isBlank())
            {
                out.put(c.get(old).strip(), c.get(survivor).strip());
            }
        }
        return out;
    }


    /**
     * The proved state of one decision (RV-A3b MED-3, CL-A3 LOW-2): SHA-256 over, for each member
     * in the order given, {@code <id>\n} + its {@code rules-src/checks/COREJ/<id>.yaml} bytes +
     * {@code \n}, then {@code texts\n} + the decision's texts file bytes, then {@code instrument\n}
     * + this test's source ({@link #INSTRUMENT}) + {@code \n}, then {@code engine\n} + the engine
     * identity ({@link #engineIdentity}) — the same bytes the applier's {@code proof_state()}
     * hashes, so an edit of a member, of the decided Check or of this instrument after the run, or
     * a run on another engine, refuses the set.
     */
    static String stateHash(Path aModule, List<String> aMembers, String aTexts, String aEngine)
        throws IOException
    {
        java.security.MessageDigest sha;
        try
        {
            sha = java.security.MessageDigest.getInstance("SHA-256");
        }
        catch (java.security.NoSuchAlgorithmException e)
        {
            throw new IllegalStateException(e);
        }
        for (String id : aMembers)
        {
            sha.update((id + "\n").getBytes(UTF_8));
            sha.update(
                    Files.readAllBytes(aModule.resolve("rules-src/checks/COREJ/" + id + ".yaml")));
            sha.update("\n".getBytes(UTF_8));
        }
        sha.update("texts\n".getBytes(UTF_8));
        sha.update(Files.readAllBytes(aModule.resolve(aTexts)));
        sha.update("instrument\n".getBytes(UTF_8));
        sha.update(Files.readAllBytes(aModule.resolve(INSTRUMENT)));
        sha.update("\n".getBytes(UTF_8));
        sha.update("engine\n".getBytes(UTF_8));
        sha.update(aEngine.getBytes(UTF_8));
        return java.util.HexFormat.of().formatHex(sha.digest());
    }


    /**
     * The engine this run executes on (CL-A3 LOW-2): {@code git.commit.id} of the
     * {@code git.properties} beside the engine's classes (the cumba-corej-core jar or classes
     * directory holding {@link net.cumba.corej.core.exec.RuleSpecialiser}), {@code -dirty} appended
     * for a build of a dirty tree — what the applier's {@code engine_identity()} reads from the
     * classpath file. Fails when the engine names no commit: such a proof could not be bound.
     */
    static String engineIdentity() throws IOException
    {
        java.net.URL location = RuleSpecialiser.class.getProtectionDomain().getCodeSource()
                .getLocation();
        java.util.Properties props = new java.util.Properties();
        try
        {
            Path p = Path.of(location.toURI());
            if (Files.isDirectory(p))
            {
                Path f = p.resolve("git.properties");
                if (Files.isRegularFile(f))
                {
                    try (java.io.Reader r = Files.newBufferedReader(f, UTF_8))
                    {
                        props.load(r);
                    }
                }
            }
            else
            {
                try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(p.toFile()))
                {
                    java.util.zip.ZipEntry e = z.getEntry("git.properties");
                    if (e != null)
                    {
                        try (java.io.InputStream in = z.getInputStream(e);
                                java.io.Reader reader = new java.io.InputStreamReader(in, UTF_8))
                        {
                            props.load(reader);
                        }
                    }
                }
            }
        }
        catch (java.net.URISyntaxException e)
        {
            throw new IOException("the engine location " + location + " is no path", e);
        }
        String commit = props.getProperty("git.commit.id", "").strip();
        assertTrue(!commit.isEmpty(),
                location + ": no git.commit.id - the proof cannot name its engine");
        return commit
                + ("true".equals(props.getProperty("git.dirty", "false").strip()) ? "-dirty" : "");
    }


    private static int compare(List<String> aDifferences, String aLabel, Path aFile,
            RuleTestScenario aScenario, Rule aBase, Rule aRewritten, OverlayDataTable aPrimary,
            @Nullable Consumer<OverlayDataTable> aPlant, @Nullable String aDomain)
    {
        OverlayDataTable table = aPrimary;
        if (aPlant != null)
        {
            table = new OverlayDataTable(aPrimary);
            aPlant.accept(table);
        }
        String x = outcome(aFile, aScenario, aBase, table);
        String y = outcome(aFile, aScenario, aRewritten, table);
        if (!x.equals(y))
        {
            if (x.replace("variable DOMAIN:C not present", "variable DOMAIN not present").equals(y))
            {
                // FD-A3: the same SKIPPED verdict, its reason naming the decided untyped DOMAIN
                // requirement (R-4.31, the listed A3-FIN3 movement)
                untypedOnly++;
                return 1;
            }
            if (x.equals(DATASET_NAME.matcher(y).replaceAll("")))
            {
                // the verdict, its rows and its named columns are equal: a ds_name() rewrite only
                // adds the
                // dataset_name value it read to each finding - a listed report-value movement
                valueOnly++;
                return 1;
            }
            if (bindingsRenamedOnly(x, y))
            {
                bindingRenamed++;
                return 1;
            }
            if (aLabel.endsWith(XX_PLANT) && wildcardFollowsPlant(y))
            {
                wildcardPlant++;
                return 1;
            }
            if (wildcardSkipReasonOnly(x, y, aDomain))
            {
                wildcardReason++;
                return 1;
            }
            aDifferences.add(aLabel + ":\n  as written " + x + "  rewritten  " + y);
        }
        return 1;
    }


    /**
     * Whether two rendered outcomes differ only in their {@code $}-binding values
     * ({@link #bindingRenamed}): with every {@code $name=value} entry removed they are equal, line
     * by line, and each line's member {@code $} values (a multiset) are contained in the rewritten
     * line's — a renamed binding keeps reporting its value, a new one only adds.
     */
    static boolean bindingsRenamedOnly(String aWritten, String aRewritten)
    {
        String[] written = aWritten.split("\n", -1);
        String[] rewritten = aRewritten.split("\n", -1);
        if (aWritten.equals(aRewritten) || written.length != rewritten.length)
        {
            return false;
        }
        for (int i = 0; i < written.length; i++)
        {
            if (!withoutBindings(written[i]).equals(withoutBindings(rewritten[i])))
            {
                return false;
            }
            List<String> left = new ArrayList<>(bindingValues(rewritten[i]));
            for (String value : bindingValues(written[i]))
            {
                if (!left.remove(value))
                {
                    return false;
                }
            }
        }
        return true;
    }


    /**
     * Whether a rewritten outcome is the SKIP of a {@code --}-spelled requirement
     * ({@link #wildcardPlant}).
     */
    static boolean wildcardFollowsPlant(String aRewritten)
    {
        String state = aRewritten.lines().findFirst().orElse("");
        return state.startsWith("state executed=false errored=false violated=false count=0")
                && state.contains("reason=SKIPPED: Rule skipped — ")
                && state.contains("Requirements.Variables") && state.contains("--")
                // review RV-OD2 L1: the -- name resolved against the PLANTED code, nothing wider
                && state.contains("(resolved XX");
    }


    /**
     * Whether two rendered outcomes are the same SKIP whose reasons differ only in the rewrite's
     * {@code --} spelling of the member's variable ({@link #wildcardReason}).
     */
    static boolean wildcardSkipReasonOnly(String aWritten, String aRewritten,
            @Nullable String aDomain)
    {
        String skipped = "state executed=false errored=false violated=false count=0";
        if (aDomain == null || !aWritten.startsWith(skipped) || !aRewritten.startsWith(skipped))
        {
            return false;
        }
        // the resolved name as the scope matches it: a lower-cased DOMAIN resolves --X to "rsX",
        // which the case-insensitive column lookup reads as the member's RSX
        java.util.regex.Matcher resolved = java.util.regex.Pattern
                .compile("--([A-Za-z0-9_]+) \\(resolved ([A-Za-z0-9_]+)\\)").matcher(aRewritten);
        StringBuilder sb = new StringBuilder();
        while (resolved.find())
        {
            resolved.appendReplacement(sb, java.util.regex.Matcher
                    .quoteReplacement(resolved.group(2).toUpperCase(java.util.Locale.ROOT)));
        }
        resolved.appendTail(sb);
        String read = sb.toString().replaceAll("--([A-Za-z0-9_]+)",
                java.util.regex.Matcher.quoteReplacement(aDomain) + "$1");
        return read.equals(aWritten);
    }


    private static String withoutBindings(String aLine)
    {
        return BINDING_VALUE.matcher(aLine).replaceAll("").replace("{, ", "{");
    }


    private static List<String> bindingValues(String aLine)
    {
        List<String> out = new ArrayList<>();
        java.util.regex.Matcher m = BINDING_VALUE.matcher(aLine);
        while (m.find())
        {
            out.add(m.group(2));
        }
        return out;
    }


    private static String outcome(Path aFile, RuleTestScenario aScenario, Rule aRule,
            OverlayDataTable aPrimary)
    {
        try
        {
            ScenarioRunner.@Nullable EvalOutcome o = AbstractRuleTestSuitesFactory
                    .evaluateScenario(aFile, aScenario, aRule, aPrimary);
            return DynamicColumnRespellingDifferentialTest.render(o);
        }
        catch (RuntimeException | AssertionError e)
        {
            return "THROWS " + e.getClass().getSimpleName() + ": " + e.getMessage() + "\n";
        }
    }


    /** Sets a dotted path of a packaged rule (a JSON null removes the field). */
    private static void set(ObjectNode aRule, String aPath, JsonNode aValue)
    {
        String[] keys = aPath.split("\\.", -1);
        ObjectNode n = aRule;
        for (int i = 0; i < keys.length - 1; i++)
        {
            n = n.get(keys[i]) instanceof ObjectNode o ? o : n.putObject(keys[i]);
        }
        if (aValue == null || aValue.isNull())
        {
            n.remove(keys[keys.length - 1]);
        }
        else
        {
            n.set(keys[keys.length - 1], aValue.deepCopy());
        }
    }


    private static void fill(OverlayDataTable aTable, String aColumn, Object aValue)
    {
        for (long row = 0; row < aTable.getRowCount(); row++)
        {
            aTable.setValue(row, aColumn, aValue);
        }
    }


    private static void write(ObjectNode aRoot, ObjectNode aRules, Path aOut) throws IOException
    {
        ObjectNode copy = aRoot.deepCopy();
        copy.set("rules", aRules);
        Files.writeString(aOut, JSON.writeValueAsString(copy), UTF_8);
    }


    private static List<Path> scenarios(Path aDir) throws IOException
    {
        try (Stream<Path> walk = Files.walk(aDir))
        {
            return walk.filter(p -> p.getFileName().toString().endsWith(".cdt"))
                    .filter(AbstractRuleTestSuitesFactory::hasShebang).sorted().toList();
        }
    }


    private static Path clean(Path aDir) throws IOException
    {
        Files.createDirectories(aDir);
        try (Stream<Path> old = Files.list(aDir))
        {
            for (Path p : old.toList())
            {
                Files.delete(p);
            }
        }
        return aDir;
    }
}
