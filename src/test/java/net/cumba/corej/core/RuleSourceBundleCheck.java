package net.cumba.corej.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import net.cumba.corej.core.expr.convert.RuleSourceBundleWriter;

/**
 * The checks a generated tree's source bundle must pass
 * ({@code PLAN-feature-rule-view-source-docs.md} RSD-C3, RSD-C16, RSD-C17, section 5.1), as a list
 * of problems so a test can run them on the generated tree (none) and on a planted copy (some):
 * <ul>
 * <li>{@code source/} holds exactly the files {@code MANIFEST.json} lists (and the manifest); none
 * is named {@code rules-*.json} or ends in {@code .yaml} / {@code .yml};</li>
 * <li>per family, the bundle's rule ids equal the tree's package ids of that family, both
 * directions, compared whole — so no unreleased family;</li>
 * <li>every rule's {@code ruleHashes} are {@link RuleContentHash} of its entry in each package
 * placing it, and its {@code ruleHash} is their one value when they agree ({@code null}
 * otherwise);</li>
 * <li>every rule's {@code check} / {@code docs} text is its authored file, byte for byte
 * ({@code docs} {@code null} exactly when there is no docs file); its {@code checkTree} /
 * {@code docsTree} are those texts parsed ({@code docsTree} {@code null} without docs); its
 * {@code family} is the family of the packages placing it; its {@code coreVersion} is the check's
 * {@code Core.Version} ({@code null} for a Define-XML rule) (Q11 review L1-3);</li>
 * <li>{@code references.json} is keyed by exactly the bundle's ids; every reference's line lies in
 * its text;</li>
 * <li>the bundle's provenance equals the tree's {@code packages.json}'s.</li>
 * </ul>
 */
public final class RuleSourceBundleCheck
{

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final ObjectMapper YAML = new ObjectMapper(
            new com.fasterxml.jackson.dataformat.yaml.YAMLFactory());

    private RuleSourceBundleCheck()
    {
    }


    /**
     * The problems of one tree's bundle.
     *
     * @param aTree
     *            the generated tree ({@code rules-release} or {@code rules-define})
     * @param aSourceOf
     *            (family, id) → the authored check and docs files; the docs path may not exist
     * @param aDefine
     *            whether the tree is the Define-XML corpus (one {@code define} family file)
     * @return the problems, empty for a sound bundle
     * @throws IOException
     *             if the tree cannot be read
     */
    public static List<String> problems(Path aTree, SourceFiles aSourceOf, boolean aDefine)
        throws IOException
    {
        List<String> out = new ArrayList<>();
        Path dir = aTree.resolve(RuleSourceBundleWriter.DIR);
        if (!Files.isDirectory(dir))
        {
            out.add(dir + " does not exist");
            return out;
        }
        JsonNode manifest = JSON.readTree(dir.resolve(RuleSourceBundleWriter.MANIFEST).toFile());
        if (manifest.path("formatVersion").asInt() != RuleSourceBundleWriter.FORMAT_VERSION)
        {
            out.add("MANIFEST.json format version " + manifest.path("formatVersion"));
        }
        Set<String> listed = new TreeSet<>();
        manifest.path("files").forEach(f -> listed.add(f.asText()));
        listed.add(RuleSourceBundleWriter.MANIFEST);
        Set<String> onDisk = new TreeSet<>();
        try (Stream<Path> s = Files.walk(dir))
        {
            s.filter(Files::isRegularFile).forEach(p -> onDisk.add(dir.relativize(p).toString()));
        }
        if (!listed.equals(onDisk))
        {
            out.add("source/ holds " + onDisk + " but MANIFEST.json lists " + listed);
        }
        for (String f : onDisk)
        {
            String name = Path.of(f).getFileName().toString();
            if ((name.startsWith("rules-") && name.endsWith(".json")) || name.endsWith(".yaml")
                    || name.endsWith(".yml"))
            {
                out.add("source/" + f + " is named like a package or authored YAML");
            }
        }

        // the packages: id -> family, id -> hashes
        Map<String, String> familyOf = new TreeMap<>();
        Map<String, Map<String, String>> hashesOf = new TreeMap<>();
        JsonNode packages = JSON.readTree(aTree.resolve("packages.json").toFile());
        for (JsonNode e : packages.path("packages"))
        {
            Map<String, String> h = RuleContentHash
                    .ofPackage(Files.readAllBytes(aTree.resolve(e.path("file").asText())));
            for (Map.Entry<String, String> r : h.entrySet())
            {
                familyOf.put(r.getKey(), e.path("family").asText());
                hashesOf.computeIfAbsent(r.getKey(), _ -> new TreeMap<>())
                        .put(e.path("file").asText(), r.getValue());
            }
        }
        JsonNode corpus = packages.path("corpus");
        if (!corpus.equals(manifest.path("corpus")))
        {
            out.add("MANIFEST.json corpus " + manifest.path("corpus") + " is not packages.json's "
                    + corpus);
        }

        Map<String, JsonNode> bundle = new TreeMap<>();
        Map<String, Set<String>> idsByFile = new TreeMap<>();
        for (String f : onDisk)
        {
            if (!f.endsWith(".json.gz"))
            {
                continue;
            }
            if (!isGzip(dir.resolve(f)))
            {
                out.add("source/" + f + " is not a gzip file");
                continue;
            }
            try (InputStream in = new GZIPInputStream(Files.newInputStream(dir.resolve(f))))
            {
                JsonNode root = JSON.readTree(in);
                for (Map.Entry<String, JsonNode> r : root.properties())
                {
                    bundle.put(r.getKey(), r.getValue());
                    idsByFile.computeIfAbsent(f, _ -> new TreeSet<>()).add(r.getKey());
                }
            }
        }
        // per family file: exactly the packages' ids of that family
        Map<String, Set<String>> expected = new TreeMap<>();
        familyOf.forEach((id,
                fam) -> expected.computeIfAbsent(
                        RuleSourceBundleWriter
                                .familyFile(aDefine ? RuleSourceBundleWriter.DEFINE_FAMILY : fam),
                        _ -> new TreeSet<>()).add(id));
        if (!expected.equals(idsByFile))
        {
            for (String f : new TreeSet<>(union(expected.keySet(), idsByFile.keySet())))
            {
                Set<String> want = expected.getOrDefault(f, Set.of());
                Set<String> got = idsByFile.getOrDefault(f, Set.of());
                if (!want.equals(got))
                {
                    out.add(f + ": bundle ids differ from the package ids - missing "
                            + minus(want, got) + ", extra " + minus(got, want));
                }
            }
        }
        JsonNode counts = manifest.path("families");
        idsByFile.forEach((f, ids) ->
        {
            if (counts.path(f).asInt(-1) != ids.size())
            {
                out.add("MANIFEST.json counts " + counts.path(f) + " rules for " + f + ", it holds "
                        + ids.size());
            }
        });

        JsonNode references = JSON
                .readTree(dir.resolve(RuleSourceBundleWriter.REFERENCES).toFile());
        Set<String> refIds = new TreeSet<>();
        references.properties().forEach(e -> refIds.add(e.getKey()));
        if (!refIds.equals(bundle.keySet()))
        {
            out.add("references.json ids differ from the bundle's: missing "
                    + minus(bundle.keySet(), refIds) + ", extra " + minus(refIds, bundle.keySet()));
        }
        for (Map.Entry<String, JsonNode> r : bundle.entrySet())
        {
            String id = r.getKey();
            JsonNode entry = r.getValue();
            Map<String, String> hashes = hashesOf.getOrDefault(id, Map.of());
            Map<String, String> bundledHashes = new TreeMap<>();
            entry.path("ruleHashes").properties()
                    .forEach(h -> bundledHashes.put(h.getKey(), h.getValue().asText()));
            Set<String> distinct = new TreeSet<>(hashes.values());
            JsonNode one = entry.path("ruleHash");
            if (!hashes.equals(bundledHashes)
                    || (distinct.size() == 1 ? !distinct.contains(one.asText()) : !one.isNull()))
            {
                out.add(id + ": ruleHash " + one + " / ruleHashes " + bundledHashes
                        + " are not its package entries' hashes " + hashes);
            }
            String family = entry.path("family").asText();
            if (!family.equals(familyOf.get(id)))
            {
                out.add(id + ": the bundle's family " + family + " is not its packages' "
                        + familyOf.get(id));
            }
            Path[] files = aSourceOf.of(family, id);
            String check = Files.isRegularFile(files[0])
                    ? Files.readString(files[0], StandardCharsets.UTF_8)
                    : null;
            if (check == null || !check.equals(entry.path("check").asText(null)))
            {
                out.add(id + ": the bundle's check is not the authored " + files[0]);
            }
            String docs = files[1] != null && Files.isRegularFile(files[1])
                    ? Files.readString(files[1], StandardCharsets.UTF_8)
                    : null;
            JsonNode docsNode = entry.path("docs");
            String bundled = docsNode.isNull() || docsNode.isMissingNode() ? null
                    : docsNode.asText();
            if (docs == null ? bundled != null : !docs.equals(bundled))
            {
                out.add(id + ": the bundle's docs is not the authored " + files[1]);
            }
            if (check != null)
            {
                JsonNode checkTree = YAML.readTree(check);
                if (!checkTree.equals(entry.path("checkTree")))
                {
                    out.add(id + ": the bundle's checkTree is not its check parsed");
                }
                JsonNode version = checkTree.path("Core").path("Version");
                String want = aDefine || version.isMissingNode() || version.isNull() ? null
                        : version.asText();
                JsonNode got = entry.path("coreVersion");
                if (!java.util.Objects.equals(want,
                        got.isNull() || got.isMissingNode() ? null : got.asText()))
                {
                    out.add(id + ": the bundle's coreVersion " + got + " is not the check's "
                            + want);
                }
            }
            JsonNode docsTree = entry.path("docsTree");
            if (docs == null ? !docsTree.isNull() : !YAML.readTree(docs).equals(docsTree))
            {
                out.add(id + ": the bundle's docsTree is not its docs parsed");
            }
            int checkLines = check == null ? 0 : check.split("\n", -1).length;
            int docsLines = docs == null ? 0 : docs.split("\n", -1).length;
            for (JsonNode ref : references.path(id))
            {
                int line = ref.path("line").asInt();
                int max = "docs".equals(ref.path("part").asText()) ? docsLines : checkLines;
                if (line < 1 || line > max)
                {
                    out.add(id + ": reference line " + line + " outside its "
                            + ref.path("part").asText() + " text (" + max + " lines): " + ref);
                }
            }
        }
        return out;
    }


    private static boolean isGzip(Path aFile) throws IOException
    {
        try (InputStream in = Files.newInputStream(aFile))
        {
            return in.read() == 0x1f && in.read() == 0x8b;
        }
    }


    private static Set<String> union(Set<String> a, Set<String> b)
    {
        Set<String> u = new TreeSet<>(a);
        u.addAll(b);
        return u;
    }


    private static Set<String> minus(Set<String> a, Set<String> b)
    {
        Set<String> d = new TreeSet<>(a);
        d.removeAll(b);
        return d;
    }

    /** Where a rule's authored files are: {check, docs (may not exist, or {@code null})}. */
    @FunctionalInterface
    public interface SourceFiles
    {

        /**
         * The authored files of one rule.
         *
         * @param aFamily
         *            the rule's family
         * @param aId
         *            its full id
         * @return {check file, docs file (may not exist, or {@code null})}
         */
        Path[] of(String aFamily, String aId);
    }

    /** The data corpus' authored files under {@code rules-src}. */
    public static SourceFiles dataSource(Path aSrcRoot)
    {
        return (fam, id) -> new Path[]
        {
                aSrcRoot.resolve("checks").resolve(fam).resolve(id + ".yaml"),
                aSrcRoot.resolve("docs").resolve(fam).resolve(id + ".yaml")
        };
    }


    /** The Define-XML corpus' authored files under {@code rules-define-src/checks}. */
    public static SourceFiles defineSource(Path aChecksRoot)
    {
        return (fam, id) -> new Path[]
        {
                aChecksRoot.resolve(fam).resolve(id + ".yaml"), null
        };
    }
}
