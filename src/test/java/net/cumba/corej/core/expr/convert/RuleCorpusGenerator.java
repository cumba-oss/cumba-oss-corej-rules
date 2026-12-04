package net.cumba.corej.core.expr.convert;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.cumba.corej.authoring.AuthoringProvenance;
import net.cumba.corej.authoring.CorpusLicenseText;
import net.cumba.corej.authoring.PackageExporter;
import net.cumba.corej.authoring.PackageStandardsMap;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.RulePackageManifest;

/**
 * Offline developer tool — <b>stage 0</b> of {@code scripts/regen-rules-corpus.sh}, and the single
 * producer of both shipped corpora.
 *
 * <h2>Assemble once, emit one corpus</h2>
 *
 * <pre>
 * rules-src/{checks,docs}
 *      │
 *      └── RuleStorageAssembler                read the tree; assemble once (authoring's
 *            │                                   PackageAssembler):
 *            │                                   · Authorities join
 *            │                                   · Sensitivity derive-and-validate
 *            │                                   · Requirements materialisation
 *            │
 *            └── PackageExporter.corpus ──&gt; Trees(full, release)   (authoring: convert, id map,
 *                  │                                                 trim, manifest + licence)
 *                  ├── RuleExprGenerator.write ──&gt; rules/ + packages.json          (all families)
 *                  └── RuleExprGenerator.write ──&gt; rules-release/ + packages.json  (minus DRAFT)
 *                                                    + LICENSE beside both, source/ in the release
 * </pre>
 *
 * <p>
 * ⭐ Since {@code PLAN-feature-rule-editor-packaging} P2 this is a <b>thin driver</b>: discovery,
 * assembly, conversion, the release split and the manifest live in the engine's
 * {@code cumba-corej-authoring} module ({@code PackageAssembler}, {@code PackageExporter},
 * {@code PackageManifestBuilder}), which the rule editor's package export runs too. The driver
 * reads the corpus's inputs off disk — the tree, {@code package-standards.json}, the licence, the
 * id-map registers, the {@code corpus.provenance} switch — writes the two trees, copies the licence
 * file and writes the release tree's source bundle ({@link RuleSourceBundleWriter}, which stays
 * here: PK-C8).
 * </p>
 *
 * <p>
 * <b>⚑ Single-branch since wave 33.</b> This driver used to fan out: the same canonical node was
 * emitted twice, once through {@code applyLegacyDegradations} into the Python-facing
 * {@code rules-legacy/} corpus and once through {@link RuleExprGenerator} into {@code rules/}. That
 * branch, its five transforms and the corpus they wrote are gone with the Python parity lane
 * ({@code plans/done/PLAN-cut-rules-legacy.md}).
 * </p>
 *
 * <p>
 * ⚠ <b>Two safety constructs went with it, and their absence is not a regression.</b> The
 * {@code deepCopy()} guarding the native node existed only because {@code applyLegacyDegradations}
 * rewrote in place; with one branch there is nothing to protect it from, and nothing left that
 * could leak a degraded literal into {@code rules/}. Likewise the ordering constraint of the
 * pre-2026-08-06 {@code rules-src → rules-legacy → rules} chain, where {@link RuleExprGenerator}
 * read the Python-facing packages off disk and every transform applied for the fork reached the
 * Java corpus too. Both hazards are now structurally impossible rather than merely guarded.
 * </p>
 *
 * <p>
 * Test scope, like {@link RuleStorageAssembler}: {@code jackson-dataformat-yaml} is a test-scoped
 * dependency, so YAML never leaks into the engine jar. Test scope already sees main scope, which is
 * why this driver can call the main-scope converter directly.
 * </p>
 *
 * <p>
 * The <em>source</em> paths resolve against the working directory, which must be the module base
 * directory — the build's exec binding sets it, and {@code scripts/regen-rules-corpus.sh}
 * {@code cd}s there. The <em>output</em> directory is a parameter (see {@link #main}); it is
 * {@code target/rules/} under the build, and nothing generated is committed any more
 * ({@code plans/done/PLAN-rules-corpus-build-integration.md}).
 * </p>
 */
public final class RuleCorpusGenerator
{

    /** The licence file of the data corpus, copied into both generated trees. */
    static final Path LICENSE = Path.of("rules-src", "LICENSE");

    private RuleCorpusGenerator()
    {
    }


    /**
     * Rebuilds the generated corpus from {@code rules-src/}, in <b>two</b> scopes.
     *
     * <p>
     * ⭐ <b>The full corpus and the release corpus.</b> {@code rules/} holds every family and is
     * what the test suite reads; {@code rules-release/} holds the same packages minus
     * {@link CorpusPaths#UNRELEASED_FAMILY}, and is what the assembly packs. Both are written from
     * the <em>same</em> assembled nodes in the same run, so the released package bytes are the very
     * bytes the corpus tests validated — the release tree is a subset, never a re-derivation. See
     * {@link CorpusPaths#releaseRules()} for why the exclusion sits here and not in the assembler.
     * </p>
     *
     * @param args
     *            optionally the full-corpus output directory, then the release-corpus output
     *            directory. When absent the destinations come from {@link CorpusPaths#rules()} and
     *            {@link CorpusPaths#releaseRules()} — the {@code corpusDir} /
     *            {@code releaseCorpusDir} system properties, else {@code <module>/target/rules} and
     *            {@code <module>/target/rules-release}. The build passes both explicitly (see this
     *            module's pom); {@code scripts/regen-rules-corpus.sh} passes neither, and gets the
     *            same defaults.
     * @throws IOException
     *             if the source corpus cannot be read or the output cannot be written
     */
    public static void main(String[] args) throws IOException
    {
        Path outputDir = args.length > 0 && !args[0].isBlank() ? Path.of(args[0])
                : CorpusPaths.rules();
        Path releaseDir = args.length > 1 && !args[1].isBlank() ? Path.of(args[1])
                : CorpusPaths.releaseRules();

        // ⛔ PLAN-rule-authoring-api (2026-10-06): the per-rule assembly now ships in the engine's
        // cumba-corej-authoring jar, so the corpus bytes DEPEND ON THAT JAR. A stale installed
        // engine can assemble a different corpus from the same YAML, silently — exactly the hazard
        // scripts/lib/corpus-gen-env.sh retired its guard for on 2026-09-08 ("IF ENGINE-DERIVED
        // CONTENT EVER RE-ENTERS THE PACKAGE, THIS REASONING DIES WITH IT"). So: the commit the
        // assembler was built from is printed on every run (the status file records which jar
        // produced each byte-identical result), and -Dcorej.authoring.expectedCommit=<sha> makes a
        // mismatch refuse to start — BEFORE the first file is written.
        AuthoringProvenance.requireExpectedCommitIfConfigured();
        System.out.printf(Locale.ROOT, "[assemble] cumba-corej-authoring built from commit %s%n",
                AuthoringProvenance.describe());

        // R9 — the ADaMIG->SDTMIG pairing (and every package's primary product) is DATA read here
        // at packaging time, not a table compiled into the engine. The STRICT map: the shipped
        // regeneration requires the file (a synthetic fixture directory reads the tolerant one).
        // The package bodies and the manifest read this one map, so they cannot disagree.
        PackageStandardsMap standardsMap = PackageStandardsMap.load(Path.of(""));
        RuleStorageAssembler assembler = new RuleStorageAssembler(standardsMap);
        // PK-C2: the licence section is the corpus's own LICENSE, parsed by the one parser
        CorpusLicenseText license = CorpusLicenseText
                .parse(Files.readString(LICENSE, StandardCharsets.UTF_8));
        // PLAN-feature-rule-view-source-docs RSD-C17: the corpus build's provenance rides every
        // manifest it writes (off only where the build says so: the OSS twin's release, RSD-Q4 (b))
        RulePackageManifest.Corpus corpus = RuleSourceBundleWriter.provenance();
        System.out.printf(Locale.ROOT, "[assemble] corpus provenance %s%n", corpus);

        // One assembly, two trees: the release tree is the full tree's packages minus the
        // unreleased families — a subset of the same texts, never a re-derivation, so the released
        // bytes are the very bytes the corpus tests validated. UG-6 (UG-D7): a family in neither
        // roster fails the generation, never ships by default.
        PackageExporter.Trees trees = PackageExporter.corpus(assembler.packages(), license, corpus,
                RuleIdMapPackaging.load());
        for (RulePackageManifest.Entry e : trees.full().manifest().packages())
        {
            System.out.printf(Locale.ROOT, "[assemble] %-34s %d rules%n", e.file(), e.ruleCount());
        }
        System.out.printf(Locale.ROOT, "[assemble] %d packages%n",
                trees.full().manifest().packages().size());

        RuleExprGenerator.write(trees.full(), outputDir);
        System.out.printf(Locale.ROOT, "[gen] %s%n", trees.full().report());
        System.out.printf(Locale.ROOT, "[release] %d of %d packages (%s excluded)%n",
                trees.release().manifest().packages().size(),
                trees.full().manifest().packages().size(), CorpusPaths.UNRELEASED_FAMILY);
        RuleExprGenerator.write(trees.release(), releaseDir);
        // the licence file ships beside every generated manifest
        CorpusLicense.copyFile(LICENSE, outputDir);
        CorpusLicense.copyFile(LICENSE, releaseDir);
        System.out.printf(Locale.ROOT, "[release] %s%n", trees.release().report());
        // RSD-C3: the release tree's source bundle, after its packages (it is derived from them)
        RuleSourceBundleWriter.Summary bundle = RuleSourceBundleWriter.writeData(releaseDir,
                Path.of("rules-src"), SourceDocumentVocabulary.load(), corpus);
        System.out.printf(Locale.ROOT, "[source] %s: %s rules, %d references%n",
                releaseDir.resolve(RuleSourceBundleWriter.DIR), bundle.counts(),
                bundle.references());
    }

}
