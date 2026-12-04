package net.cumba.corej.core.expr.convert;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import net.cumba.corej.core.LfOutput;
import net.cumba.corej.core.RuleContentHash;
import net.cumba.corej.core.RulePackageManifest;
import net.cumba.corej.core.expr.convert.SourceReferenceClassifier.Ref;
import net.cumba.corej.define.conformance.rule.DefineRulePackageManifest;
import org.jspecify.annotations.Nullable;

/**
 * Writes a generated corpus tree's <b>source bundle</b>, {@code <tree>/source/}
 * ({@code PLAN-feature-rule-view-source-docs.md} RSD-C3): the authored YAML of every shipped rule
 * and its documentation, as the corpus holds them at the generating commit, so a reader shows a
 * finding's rule byte for byte. The tree's packages are written first; the bundle is derived from
 * them, so its rule ids are exactly the packages' ids (no DRAFT, RSD-C16).
 *
 * <ul>
 * <li>{@code rule-source-<family>.json.gz} — one per family, keyed by the <b>full</b> rule id:
 * {@code family}, {@code coreVersion} (the check's {@code Core.Version}; {@code null} for a
 * Define-XML rule), {@code ruleHashes} (per package file placing the rule, {@link RuleContentHash}
 * of its entry there — the value the engine records as the report's {@code rule_hash} for a run
 * over that package), {@code ruleHash} (the one hash when every placement's entry is the same, else
 * {@code null}: measured 2026-12-03, 289 COREJ rules carry a per-package {@code Scope}),
 * {@code check} and {@code docs} (the YAML texts; {@code docs} {@code null} without a docs file)
 * and {@code checkTree} / {@code docsTree} (the parsed YAML, for a projection that needs no YAML
 * parser);</li>
 * <li>{@code references.json} — per rule id, its typed references
 * ({@link SourceReferenceClassifier}, each with its line in the check or docs text);</li>
 * <li>{@code documents.json} — the document vocabulary ({@link SourceDocumentVocabulary});</li>
 * <li>{@code MANIFEST.json} — the format version, the corpus provenance, the rule count per family
 * and the list of files.</li>
 * </ul>
 * <p>
 * ⛔ No file is named {@code rules-*.json} and none ends in {@code .yaml} / {@code .yml}: the engine
 * resolves packages through {@code packages.json} and its define loader walks {@code *.yaml}
 * recursively (RSD-F6). The directory is <b>deleted and recreated</b> on every write, so a file a
 * previous build left cannot survive. Test scope, like the generators that call it.
 * </p>
 */
public final class RuleSourceBundleWriter
{

    /** The bundle directory, inside a generated tree. */
    public static final String DIR = "source";

    /** The bundle manifest. */
    public static final String MANIFEST = "MANIFEST.json";

    /** The typed references. */
    public static final String REFERENCES = "references.json";

    /** The document vocabulary. */
    public static final String DOCUMENTS = "documents.json";

    /** The bundle format this writer produces. */
    public static final int FORMAT_VERSION = 1;

    /** The family name of the Define-XML bundle file. */
    public static final String DEFINE_FAMILY = "define";

    /** The system property that turns the provenance off (the OSS twin's release, RSD-Q4 (b)). */
    public static final String PROVENANCE_PROPERTY = "corpus.provenance";

    /** The system property naming the corpus artifact's version. */
    public static final String VERSION_PROPERTY = "corpus.version";

    /** The system property naming the build's {@code git.properties}. */
    public static final String GIT_PROPERTIES_PROPERTY = "corpus.gitProperties";

    /**
     * The system property that, when {@code true} or {@code false}, is recorded as the dirty flag
     * instead of the git properties' {@code git.dirty} (blank: not set).
     * {@code build_distribution.sh
     * --stack-version} rewrites the corpus pom before the build, so a tagged release's
     * {@code git.dirty} is {@code true} for the committed corpus; the script passes {@code false}
     * exactly when the tree was clean before that rewrite and is dirty only in {@code pom.xml}
     * since (PACK Q final review R2-H1).
     */
    public static final String DIRTY_PROPERTY = "corpus.dirty";

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private static final ObjectMapper PRETTY = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .defaultPrettyPrinter(LfOutput.prettyPrinter()).build();

    private RuleSourceBundleWriter()
    {
    }


    /**
     * The bundle file of a family.
     *
     * @param aFamily
     *            the family, as the packages name it
     * @return {@code rule-source-<family lower-case>.json.gz}
     */
    public static String familyFile(String aFamily)
    {
        return "rule-source-" + aFamily.toLowerCase(Locale.ROOT) + ".json.gz";
    }


    /**
     * The corpus build's provenance (RSD-C17) from the system properties the build passes:
     * {@value #PROVENANCE_PROPERTY} ({@code true} unless {@code false}),
     * {@value #VERSION_PROPERTY}, {@value #GIT_PROPERTIES_PROPERTY} (default
     * {@code target/classes/git.properties}) and {@value #DIRTY_PROPERTY} (overrides
     * {@code git.dirty} when set). What the git properties do not say (no checkout) is
     * {@code null}: the commit, its time and the dirty flag, which is then unknown rather than
     * {@code false}.
     *
     * @return the provenance, {@code null} when turned off
     * @throws IOException
     *             if the git properties exist but cannot be read
     * @throws IllegalArgumentException
     *             if {@value #DIRTY_PROPERTY} is set to anything but {@code true} or {@code false}
     */
    public static RulePackageManifest.@Nullable Corpus provenance() throws IOException
    {
        if ("false".equalsIgnoreCase(System.getProperty(PROVENANCE_PROPERTY, "true").strip()))
        {
            return null;
        }
        Path git = Path.of(System.getProperty(GIT_PROPERTIES_PROPERTY,
                Path.of("target", "classes", "git.properties").toString()));
        Properties p = new Properties();
        if (Files.isRegularFile(git))
        {
            try (InputStream in = Files.newInputStream(git))
            {
                p.load(in);
            }
        }
        String version = blankToNull(System.getProperty(VERSION_PROPERTY));
        // Q11 review L1-4: without git.properties (or its git.dirty) the tree state is UNKNOWN -
        // null, not written - never false, which would claim a clean tree
        String dirty = blankToNull(System.getProperty(DIRTY_PROPERTY));
        if (dirty != null && !"true".equalsIgnoreCase(dirty) && !"false".equalsIgnoreCase(dirty))
        {
            // Boolean.valueOf would read it as false: a clean tree nobody vouched for
            throw new IllegalArgumentException(
                    DIRTY_PROPERTY + " must be true or false (or blank), not '" + dirty + "'");
        }
        if (dirty == null)
        {
            dirty = blankToNull(p.getProperty("git.dirty"));
        }
        return new RulePackageManifest.Corpus(blankToNull(p.getProperty("git.commit.id")), version,
                blankToNull(p.getProperty("git.commit.time")),
                dirty == null ? null : Boolean.valueOf(dirty));
    }


    private static @Nullable String blankToNull(@Nullable String aText)
    {
        return aText == null || aText.isBlank() || aText.startsWith("${") ? null : aText.strip();
    }

    /**
     * What a write produced.
     *
     * @param counts
     *            rules per family file
     * @param references
     *            references in all
     * @param files
     *            the files written, sorted
     */
    public record Summary(Map<String, Integer> counts, int references, List<String> files)
    {
    }

    /**
     * Writes {@code <aReleaseDir>/source/} for the data corpus.
     *
     * @param aReleaseDir
     *            a generated data tree, its packages and {@code packages.json} already written
     * @param aSrcRoot
     *            {@code rules-src}
     * @param aVocabulary
     *            the document vocabulary
     * @param aCorpus
     *            the provenance, or {@code null}
     * @return what was written
     * @throws IOException
     *             if a package or an authored file cannot be read, or the bundle cannot be written
     */
    public static Summary writeData(Path aReleaseDir, Path aSrcRoot,
            SourceDocumentVocabulary aVocabulary, RulePackageManifest.@Nullable Corpus aCorpus)
        throws IOException
    {
        List<String[]> packages = new ArrayList<>();
        for (RulePackageManifest.Entry e : RulePackageManifest.load(aReleaseDir).packages())
        {
            packages.add(new String[]
            {
                    e.file(), e.family()
            });
        }
        SourceReferenceClassifier classifier = new SourceReferenceClassifier(aVocabulary);
        return write(aReleaseDir, packages, false, aVocabulary, aCorpus, (family, id) ->
        {
            Path check = aSrcRoot.resolve("checks").resolve(family).resolve(id + ".yaml");
            Path docs = aSrcRoot.resolve("docs").resolve(family).resolve(id + ".yaml");
            String checkText = Files.readString(check, StandardCharsets.UTF_8);
            String docsText = Files.isRegularFile(docs)
                    ? Files.readString(docs, StandardCharsets.UTF_8)
                    : null;
            JsonNode checkTree = YAML.readTree(checkText);
            JsonNode docsTree = docsText == null ? null : YAML.readTree(docsText);
            JsonNode version = checkTree.path("Core").path("Version");
            return new Authored(checkText, docsText, checkTree, docsTree,
                    version.isMissingNode() || version.isNull() ? null : version.asText(),
                    classifier.classifyRule(checkText, checkTree, docsText, docsTree));
        });
    }


    /**
     * Writes {@code <aDefineDir>/source/} for the Define-XML corpus: one family file
     * ({@value #DEFINE_FAMILY}), every rule's one {@code WORKBOOK_ROW} reference.
     *
     * @param aDefineDir
     *            the generated Define-XML tree, its packages and {@code packages.json} written
     * @param aChecksRoot
     *            {@code rules-define-src/checks}
     * @param aVocabulary
     *            the document vocabulary
     * @param aCorpus
     *            the provenance, or {@code null}
     * @return what was written
     * @throws IOException
     *             if a package or an authored file cannot be read, or the bundle cannot be written
     */
    public static Summary writeDefine(Path aDefineDir, Path aChecksRoot,
            SourceDocumentVocabulary aVocabulary, RulePackageManifest.@Nullable Corpus aCorpus)
        throws IOException
    {
        List<String[]> packages = new ArrayList<>();
        for (DefineRulePackageManifest.Entry e : DefineRulePackageManifest.load(aDefineDir)
                .packages())
        {
            packages.add(new String[]
            {
                    e.file(), e.family()
            });
        }
        SourceReferenceClassifier classifier = new SourceReferenceClassifier(aVocabulary);
        return write(aDefineDir, packages, true, aVocabulary, aCorpus, (family, id) ->
        {
            String text = Files.readString(aChecksRoot.resolve(family).resolve(id + ".yaml"),
                    StandardCharsets.UTF_8);
            JsonNode tree = YAML.readTree(text);
            return new Authored(text, null, tree, null, null,
                    List.of(classifier.classifyDefineRule(text, tree)));
        });
    }

    /** One rule's authored texts, trees and references. */
    private record Authored(String check, @Nullable String docs, JsonNode checkTree,
            @Nullable JsonNode docsTree, @Nullable String coreVersion, List<Ref> references)
    {
    }


    /** Reads one rule's authored source. */
    @FunctionalInterface
    private interface Reader
    {

        Authored read(String aFamily, String aId) throws IOException;
    }

    private static Summary write(Path aTree, List<String[]> aPackages, boolean aDefine,
            SourceDocumentVocabulary aVocabulary, RulePackageManifest.@Nullable Corpus aCorpus,
            Reader aReader)
        throws IOException
    {
        // id -> family, id -> (package file -> hash): a rule's entry may differ per package (a
        // per-standard-version Scope), and the engine records the hash of the package it loaded
        TreeMap<String, String> familyOf = new TreeMap<>();
        TreeMap<String, TreeMap<String, String>> hashOf = new TreeMap<>();
        for (String[] p : aPackages)
        {
            Map<String, String> hashes = RuleContentHash
                    .ofPackage(Files.readAllBytes(aTree.resolve(p[0])));
            for (Map.Entry<String, String> h : hashes.entrySet())
            {
                hashOf.computeIfAbsent(h.getKey(), _ -> new TreeMap<>()).put(p[0], h.getValue());
                String fam = familyOf.putIfAbsent(h.getKey(), p[1]);
                if (fam != null && !fam.equals(p[1]))
                {
                    throw new IllegalStateException(
                            "rule " + h.getKey() + " is in families " + fam + " and " + p[1]);
                }
            }
        }
        Path dir = aTree.resolve(DIR);
        deleteTree(dir);
        Files.createDirectories(dir);

        TreeMap<String, ObjectNode> byFamilyFile = new TreeMap<>();
        TreeMap<String, Integer> counts = new TreeMap<>();
        ObjectNode references = JSON.createObjectNode();
        int refCount = 0;
        for (Map.Entry<String, String> e : familyOf.entrySet())
        {
            String id = e.getKey();
            String family = e.getValue();
            Authored a = aReader.read(family, id);
            String file = aDefine ? familyFile(DEFINE_FAMILY) : familyFile(family);
            ObjectNode entry = byFamilyFile.computeIfAbsent(file, _ -> JSON.createObjectNode())
                    .putObject(id);
            entry.put("family", family);
            entry.put("coreVersion", a.coreVersion());
            TreeMap<String, String> byPackage = hashOf.get(id);
            entry.put("ruleHash",
                    new java.util.TreeSet<>(byPackage.values()).size() == 1
                            ? byPackage.firstEntry().getValue()
                            : null);
            ObjectNode hashes = entry.putObject("ruleHashes");
            byPackage.forEach(hashes::put);
            entry.put("check", a.check());
            entry.put("docs", a.docs());
            entry.set("checkTree", a.checkTree());
            entry.set("docsTree",
                    a.docsTree() == null ? JsonNodeFactory.instance.nullNode() : a.docsTree());
            counts.merge(file, 1, Integer::sum);
            ArrayNode refs = references.putArray(id);
            for (Ref r : a.references())
            {
                refs.add(JSON.valueToTree(r));
                refCount++;
            }
        }
        List<String> files = new ArrayList<>();
        for (Map.Entry<String, ObjectNode> f : byFamilyFile.entrySet())
        {
            try (OutputStream out = new GZIPOutputStream(
                    Files.newOutputStream(dir.resolve(f.getKey()))))
            {
                out.write(JSON.writeValueAsBytes(f.getValue()));
                out.write('\n');
            }
            files.add(f.getKey());
        }
        Files.writeString(dir.resolve(REFERENCES), JSON.writeValueAsString(references) + "\n",
                StandardCharsets.UTF_8);
        files.add(REFERENCES);
        ObjectNode documents = JSON.createObjectNode();
        documents.put("formatVersion", aVocabulary.formatVersion());
        documents.set("documents", JSON.valueToTree(aVocabulary.documents()));
        Files.writeString(dir.resolve(DOCUMENTS), PRETTY.writeValueAsString(documents) + "\n",
                StandardCharsets.UTF_8);
        files.add(DOCUMENTS);
        files.sort(Comparator.naturalOrder());

        ObjectNode manifest = JSON.createObjectNode();
        manifest.put("formatVersion", FORMAT_VERSION);
        if (aCorpus != null)
        {
            manifest.set("corpus", JSON.valueToTree(aCorpus));
        }
        ObjectNode countNode = manifest.putObject("families");
        counts.forEach(countNode::put);
        manifest.put("references", refCount);
        ArrayNode fileNode = manifest.putArray("files");
        files.forEach(fileNode::add);
        Files.writeString(dir.resolve(MANIFEST), PRETTY.writeValueAsString(manifest) + "\n",
                StandardCharsets.UTF_8);
        List<String> all = new ArrayList<>(files);
        all.add(MANIFEST);
        all.sort(Comparator.naturalOrder());
        return new Summary(Map.copyOf(counts), refCount, List.copyOf(all));
    }


    private static void deleteTree(Path aDir) throws IOException
    {
        if (!Files.exists(aDir))
        {
            return;
        }
        try (Stream<Path> s = Files.walk(aDir))
        {
            for (Path p : s.sorted(Comparator.reverseOrder()).toList())
            {
                Files.delete(p);
            }
        }
    }
}
