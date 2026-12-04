package net.cumba.corej.define.conformance.gen;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.TreeSet;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.LfOutput;
import net.cumba.corej.core.RulePackageManifest;
import net.cumba.corej.core.expr.convert.CorpusLicense;
import net.cumba.corej.core.expr.convert.RuleSourceBundleWriter;
import net.cumba.corej.core.expr.convert.SourceDocumentVocabulary;
import net.cumba.corej.define.conformance.rule.ConformanceRule;
import net.cumba.corej.define.conformance.rule.DefineRulePackage;
import net.cumba.corej.define.conformance.rule.DefineRulePackageManifest;
import net.cumba.corej.define.conformance.rule.RuleRepository;
import org.jspecify.annotations.Nullable;

/**
 * Offline developer tool — the Define-XML counterpart of
 * {@code net.cumba.corej.core.expr.convert.RuleCorpusGenerator}. Assembles the authored per-rule
 * YAML under {@code rules-define-src/checks/<FAMILY>/} into the shipped packages under
 * {@code rules-define/}, plus their {@code packages.json}.
 *
 * <pre>
 * rules-define-src/checks/&lt;FAMILY&gt;/&lt;Rule_Id&gt;.yaml
 *      │
 *      └── RuleRepository.parse ──&gt; ConformanceRule
 *            │
 *            └── group by (Rule_Set × each Applicable_Version)
 *                  │
 *                  └── rules-define/rules-define-&lt;family&gt;-&lt;version&gt;.json + packages.json
 * </pre>
 *
 * <p>
 * <b>The family is the rule's {@code Rule_Set} field</b>, a free string
 * (PLAN-define-families-from-packages): the packages and the manifest are keyed by it, so the set
 * of families the corpus publishes is whatever the authored rules say. The directory under
 * {@code checks/} is a convention this generator never reads; {@code DefineRuleFamilyLayoutTest}
 * guards that every file's {@code Rule_Set} equals its directory exactly, so a typo cannot mint a
 * family of its own, and this class refuses two keys that would share one package file name (a case
 * variant such as {@code "Pmda"} beside {@code "PMDA"}) as its own belt.
 * </p>
 *
 * <p>
 * <b>A rule is published once per version it declares.</b> 292 of the 409 authored rules apply to
 * both 2.0 and 2.1, so 409 sources become 701 package entries. That mirrors the CDISC data corpus,
 * where a rule ships in every standard/version package it applies to, and it is the reason exactly
 * one version may be loaded at a time.
 * </p>
 *
 * <p>
 * ⚠ Serialisation goes through {@link DefineRulePackage} and Jackson's own annotations, never a
 * hand-rolled writer and never a naming strategy. {@link ConformanceRule}'s fields are explicitly
 * named ({@code Rule_Id}, {@code Applicable_Versions}, …) while everything inside
 * {@code CheckDefinition} uses raw component names ({@code kind}, {@code className}, …); a uniform
 * renaming would break custom-check resolution silently, at evaluation time.
 * </p>
 *
 * <p>
 * ⚠ Enum values change spelling between source and package: the YAML's {@code Severity: "Error"}
 * serialises as {@code "ERROR"}, because {@code Severity} and {@code Requires} declare a
 * {@code @JsonCreator} but no {@code @JsonValue}. This round-trips only because those creators
 * upper-case before {@code valueOf}. So the package is <em>not</em> a verbatim echo of the YAML —
 * compare objects, not text.
 * </p>
 *
 * <p>
 * The <em>source</em> path resolves against the module base directory, so the working directory
 * must be the module root — the build's exec binding sets it, and
 * {@code scripts/regen-rules-define-corpus.sh} {@code cd}s there. The <em>output</em> directory is
 * {@link #target()}; it is {@code target/rules-define/} under the build, and nothing generated is
 * committed any more ({@code plans/done/PLAN-rules-corpus-build-integration.md}).
 * </p>
 */
public final class DefineRuleCorpusGenerator
{

    /** The authored source, module-relative. */
    public static final Path SOURCE = Path.of("rules-define-src", "checks");

    /** The licence file of the Define-XML corpus, copied into the generated tree. */
    public static final Path LICENSE = Path.of("rules-define-src", "LICENSE");

    private DefineRuleCorpusGenerator()
    {
    }


    /**
     * The generated corpus. <b>No longer a module-relative constant</b>: since
     * {@code plans/done/PLAN-rules-corpus-build-integration.md} the corpus is generated into
     * {@code target/rules-define/} by the build rather than committed under the module directory.
     * {@link CorpusPaths#defineRules()} is the single place that resolves it, and this accessor
     * exists so the round-trip and equivalence tests keep one name for the destination.
     *
     * @return the generated Define-XML corpus directory
     */
    public static Path target()
    {
        return CorpusPaths.defineRules();
    }


    /**
     * Rebuilds the generated Define-XML corpus from {@code rules-define-src/}.
     *
     * @param args
     *            optionally the output directory; otherwise {@link #target()}
     * @throws IOException
     *             if the source cannot be read or the output cannot be written
     */
    public static void main(String[] args) throws IOException
    {
        Path target = args.length > 0 && !args[0].isBlank() ? Path.of(args[0]) : target();

        Files.createDirectories(target);
        // PLAN-feature-rule-view-source-docs RSD-C17: the corpus build's provenance, as the data
        // corpus records it
        RulePackageManifest.Corpus corpus = RuleSourceBundleWriter.provenance();
        Result result = generate(RuleRepository.loadDirectory(SOURCE), corpus);
        for (Map.Entry<String, String> file : result.files().entrySet())
        {
            Files.writeString(target.resolve(file.getKey()), file.getValue(),
                    StandardCharsets.UTF_8);
        }
        Files.writeString(target.resolve(DefineRulePackageManifest.FILE_NAME), result.manifest(),
                StandardCharsets.UTF_8);
        CorpusLicense.copyFile(LICENSE, target);
        System.out.println(
                "[define-gen] " + result.files().size() + " package(s), " + result.placements()
                        + " placements from " + result.sourceCount() + " authored rules");
        // RSD-C3: the source bundle, after the packages it is derived from (RSD-F26)
        RuleSourceBundleWriter.Summary bundle = RuleSourceBundleWriter.writeDefine(target, SOURCE,
                SourceDocumentVocabulary.load(), corpus);
        System.out.println("[define-gen] " + target.resolve(RuleSourceBundleWriter.DIR) + ": "
                + bundle.counts() + " rules, " + bundle.references() + " references");
    }

    /**
     * The generated corpus as text, so a test can produce it into a temp directory and compare
     * against the committed bytes without the generator ever writing to the source tree.
     *
     * @param files
     *            package file name &rarr; serialized JSON, in ascending file-name order
     * @param manifest
     *            the serialized {@code packages.json}
     * @param sourceCount
     *            how many authored rules were read
     * @param placements
     *            how many (rule, package) placements resulted
     */
    public record Result(SequencedMap<String, String> files, String manifest, int sourceCount,
            int placements)
    {
    }

    /**
     * {@link #generate(List, RulePackageManifest.Corpus)} without corpus provenance.
     *
     * @param aAuthored
     *            the authored rules
     * @return the corpus text
     * @throws IOException
     *             if a package cannot be serialised
     */
    public static Result generate(List<ConformanceRule> aAuthored) throws IOException
    {
        return generate(aAuthored, null);
    }


    /**
     * Pure assembly: authored rules in, corpus text out. No filesystem writes.
     *
     * @param aAuthored
     *            the authored rules
     * @param aCorpus
     *            the corpus build's provenance for {@code packages.json}, or {@code null} for none
     * @return the corpus text
     * @throws IOException
     *             if a package cannot be serialised
     */
    public static Result generate(List<ConformanceRule> aAuthored,
            RulePackageManifest.@Nullable Corpus aCorpus)
        throws IOException
    {
        // Absent, not null. The CDISC corpus emits no nulls at all, and an absent field
        // deserializes to null anyway, so this keeps the two corpora stylistically identical
        // and the packaged rule a close mirror of its authored YAML.
        // Built through JsonMapper.builder() rather than the setters: both
        // ObjectMapper.setSerializationInclusion and the builder's serializationInclusion
        // shorthand are deprecated in Jackson 2.22, and this project builds with -Xlint:all
        // under maven.compiler.failOnWarning=true.
        // defaultPropertyInclusion(Value) is what the shorthand delegates to; Value.construct
        // (NON_NULL, NON_NULL) reproduces its value/content pair exactly.
        ObjectMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT)
                .defaultPrettyPrinter(LfOutput.prettyPrinter())
                .defaultPropertyInclusion(JsonInclude.Value.construct(JsonInclude.Include.NON_NULL,
                        JsonInclude.Include.NON_NULL))
                .build();

        // (family, version) -> rules. TreeSet on the key pair keeps the output order stable
        // regardless of the order the source directory happened to be walked in.
        SequencedMap<String, List<ConformanceRule>> buckets = new LinkedHashMap<>();
        SequencedMap<String, Key> keys = new LinkedHashMap<>();
        for (Key key : orderedKeys(aAuthored))
        {
            keys.put(key.id(), key);
            buckets.put(key.id(), new ArrayList<>());
        }
        int placements = 0;
        for (ConformanceRule rule : aAuthored)
        {
            for (String version : rule.applicableVersions())
            {
                buckets.get(new Key(rule.ruleSet(), version).id()).add(rule);
                placements++;
            }
        }

        SequencedMap<String, String> files = new LinkedHashMap<>();
        List<DefineRulePackageManifest.Entry> entries = new ArrayList<>();
        for (Map.Entry<String, List<ConformanceRule>> bucket : buckets.entrySet())
        {
            Key key = keys.get(bucket.getKey());
            String name = DefineRulePackageManifest.packageFileName(key.family(), key.version());
            if (files.containsKey(name))
            {
                // Two keys, one file: the second put would silently overwrite the first package.
                // With string families this is reachable through a case variant ("Pmda" beside
                // "PMDA"); the layout test reds first, this is the generator's own belt.
                throw new IllegalStateException("two package keys map to the same file " + name
                        + ": " + key.id() + " and another family/version differing only in case");
            }
            DefineRulePackage pkg = DefineRulePackage.of(key.family(), key.version(),
                    bucket.getValue());
            files.put(name, mapper.writeValueAsString(pkg) + "\n");
            entries.add(new DefineRulePackageManifest.Entry(name, key.family(), key.version(),
                    bucket.getValue().size()));
        }
        // the licence section rides on the manifest only — never in a package, which every
        // engine reads strictly (CorpusLicense)
        String manifest = CorpusLicense.withLicense(mapper.writeValueAsString(
                new DefineRulePackageManifest("rules-define-src", entries, defineCorpus(aCorpus)))
                + "\n");
        return new Result(files, manifest, aAuthored.size(), placements);
    }


    /** The data corpus' provenance record in the Define-XML manifest's own shape. */
    private static DefineRulePackageManifest.@Nullable Corpus defineCorpus(
            RulePackageManifest.@Nullable Corpus aCorpus)
    {
        return aCorpus == null ? null
                : new DefineRulePackageManifest.Corpus(aCorpus.commit(), aCorpus.version(),
                        aCorpus.commitTime(), aCorpus.dirty());
    }


    /** Every {@code (family, version)} the corpus declares, family-major then version-ascending. */
    private static List<Key> orderedKeys(List<ConformanceRule> aAuthored)
    {
        // Family-major by the string's natural order, then version — the order the enum's name()
        // gave, so the generated manifest keeps its byte order.
        TreeSet<Key> keys = new TreeSet<>(
                Comparator.comparing(Key::family).thenComparing(Key::version));
        for (ConformanceRule rule : aAuthored)
        {
            for (String version : rule.applicableVersions())
            {
                keys.add(new Key(rule.ruleSet(), version));
            }
        }
        return List.copyOf(keys);
    }

    /** A package key. {@code id()} is its stable map key. */
    private record Key(String family, String version)
    {

        Key
        {
            if (family == null || family.isBlank())
            {
                // The authored corpus is manifest-resolved, so every rule must say its family;
                // a rule without one has no package to go to.
                throw new IllegalStateException(
                        "an authored rule has no Rule_Set — every rule under rules-define-src/"
                                + " must name its family");
            }
        }


        String id()
        {
            return family + "/" + version;
        }
    }

}
