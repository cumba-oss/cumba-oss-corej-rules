package net.cumba.corej.core.expr.convert;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.cumba.corej.authoring.CorpusLicenseText;
import net.cumba.corej.authoring.PackageExporter;
import net.cumba.corej.authoring.RulePackageConverter;
import net.cumba.corej.authoring.RulePackageConverter.ConversionReport;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.RulePackageManifest;

/**
 * The package <em>writer</em> of the corpus regeneration flow: writes the already-assembled
 * packages into the shipped {@code rules/} corpus with the authoritative {@code packages.json}
 * manifest, retires the stale legacy {@code packages.txt}, and prunes packages no longer in the
 * corpus ({@link RulePackagePruner}).
 *
 * <p>
 * ⭐ Since {@code PLAN-feature-rule-editor-packaging} P2 the file <em>texts</em> come from the
 * engine's {@code cumba-corej-authoring} module ({@link PackageExporter#tree}: the conversion, the
 * rule-id-map rows, the release trim, the manifest with its licence section), the implementation
 * the rule editor's package export runs too. This class reads the corpus's inputs off disk (the
 * id-map registers, {@code rules-src/LICENSE}) and writes the files ({@link #write}).
 * </p>
 *
 * <p>
 * Until {@code plans/done/PLAN-retire-corpus-transforms.md} phase 1 this class also drove the
 * legacy-to-expression {@code Check} conversion, stripped the derived {@code Rule_Type} /
 * {@code Sensitivity} fields, and rendered a markdown inventory of unconvertible leaves. All three
 * are retired: the authored corpus has been expression-form since the wave-43 flip (so the
 * conversion pass carries every {@code Check} through verbatim — see
 * {@link RulePackageConverter#convertCheck}), the assembler no longer writes a derived value into
 * the node (it validates the derivation instead — see {@code RuleStorageAssembler}), and with zero
 * unconvertible leaves the inventory had nothing to inventory.
 * </p>
 *
 * <h2>⚑ It reads no directory, and it has no {@code main}</h2>
 *
 * <p>
 * Until 2026-08-06 this class had both: it listed {@code rules-legacy/} off disk and re-read
 * {@code rules-src/checks}, which made {@code rules/} a <em>derivative of the Python-facing
 * corpus</em> and made "never run {@code RuleExprGenerator} standalone" a documented trap.
 * {@code RuleCorpusGenerator} — stage 0 of {@code scripts/regen-rules-corpus.sh} — now assembles
 * once from {@code rules-src/} and hands this class the canonical nodes directly, so
 * {@link #generate} is a pure function of its inputs and the standalone entry point no longer
 * exists to be misused.
 * </p>
 *
 * <p>
 * The output directory is no longer a constant: since
 * {@code plans/done/PLAN-rules-corpus-build-integration.md} the corpus is generated into
 * {@code target/rules/} by the build rather than committed under the module directory, so
 * {@link RuleCorpusGenerator} passes the destination in. {@link CorpusPaths#rules()} is where the
 * default comes from.
 * </p>
 */
public final class RuleExprGenerator
{

    /** The data corpus's licence file, relative to the module directory. */
    static final Path LICENSE = Path.of("rules-src", CorpusLicenseText.FILE);

    private RuleExprGenerator()
    {
    }


    /**
     * Writes the already-assembled packages as the shipped corpus, into the generated-corpus
     * directory {@link CorpusPaths#rules()} resolves.
     *
     * @param packages
     *            file name &rarr; serialised package JSON, in emission order
     * @param manifest
     *            the authoritative manifest to write beside the packages
     * @return the carry-through tally accumulated over every package
     * @throws IOException
     *             if a package cannot be processed or the output cannot be written
     */
    public static ConversionReport generate(Map<String, String> packages,
            RulePackageManifest manifest)
        throws IOException
    {
        return generate(packages, manifest, CorpusPaths.rules());
    }


    /**
     * Writes the already-assembled packages as the shipped corpus, with the module's rule-id map
     * ({@link RuleIdMapPackaging#load()}: the register {@code merged-rule-ids.tsv}, its rows after
     * the id-map baseline) and the module's licence ({@link #license()}).
     *
     * <p>
     * The {@code exprDir} overload exists for {@code NativeCorpusRoundTripTest}, which regenerates
     * the whole native corpus into a {@code @TempDir} and compares it byte for byte with the one
     * the build generated. ⚑ The map and the licence are read HERE, not by each caller
     * ({@code PLAN-bugfix-corej-rule-per-domain-copies} 3.9): every reproduction of the corpus then
     * carries the same {@code ruleIdMap} and licence section, and a caller cannot forget them.
     * </p>
     *
     * @param packages
     *            file name &rarr; serialised package JSON, in emission order
     * @param manifest
     *            the authoritative manifest to write into {@code exprDir}
     * @param exprDir
     *            the output directory for the shipped packages
     * @return the carry-through tally accumulated over every package
     * @throws IOException
     *             if a package cannot be processed, the register or the licence cannot be read or
     *             the output cannot be written
     */
    public static ConversionReport generate(Map<String, String> packages,
            RulePackageManifest manifest, Path exprDir)
        throws IOException
    {
        return generate(packages, manifest, exprDir, RuleIdMapPackaging.load(), license());
    }


    /**
     * Writes the already-assembled packages as the shipped corpus. <b>Pure function of its
     * inputs</b> — no source directory is read, which is what lets the assembly stage hand this
     * writer its canonical nodes directly instead of routing them through a corpus on disk.
     *
     * @param packages
     *            file name &rarr; serialised package JSON, in emission order
     * @param manifest
     *            the authoritative manifest to write into {@code exprDir}
     * @param exprDir
     *            the output directory for the shipped packages
     * @param idMap
     *            the rule-id map: its shipped rows go into every package carrying their terminal
     *            survivor, and into {@code packages.json}
     * @param aLicense
     *            the licence section of {@code packages.json}
     * @return the carry-through tally accumulated over every package
     * @throws IOException
     *             if a package cannot be processed or the output cannot be written
     */
    public static ConversionReport generate(Map<String, String> packages,
            RulePackageManifest manifest, Path exprDir,
            net.cumba.corej.authoring.RuleIdMapPackaging idMap, CorpusLicenseText aLicense)
        throws IOException
    {
        // Completeness gate (inside PackageExporter.tree): every package the manifest declares
        // must actually have been assembled — a subset check, so an unrelated non-package entry
        // never trips it; a declared-but-missing package means assembly and conversion disagree.
        PackageExporter.Tree tree = PackageExporter.tree(packages, manifest, aLicense, idMap);
        write(tree, exprDir);
        return tree.report();
    }


    /**
     * The module's licence: {@code rules-src/LICENSE} parsed by {@link CorpusLicenseText#parse}
     * (PK-C2: the corpus's own file decides its licence section, never a constant of the jar).
     *
     * @return the licence
     * @throws IOException
     *             if the file cannot be read
     */
    static CorpusLicenseText license() throws IOException
    {
        return CorpusLicenseText.parse(
                Files.readString(CorpusPaths.moduleDir().resolve(LICENSE), StandardCharsets.UTF_8));
    }


    /**
     * Writes a generated tree into {@code exprDir}: every file as UTF-8, unchanged, in the tree's
     * order ({@code packages.json} last); then retires the legacy {@code packages.txt} and prunes
     * every package the manifest no longer declares, so the directory holds exactly the manifest
     * set.
     *
     * @param aTree
     *            the tree ({@link PackageExporter#tree}, {@link PackageExporter#corpus})
     * @param exprDir
     *            the output directory
     * @throws IOException
     *             if the output cannot be written
     */
    static void write(PackageExporter.Tree aTree, Path exprDir) throws IOException
    {
        Files.createDirectories(exprDir);
        for (Map.Entry<String, String> file : aTree.files().entrySet())
        {
            String name = file.getKey();
            Files.writeString(exprDir.resolve(name), file.getValue(), StandardCharsets.UTF_8);
            if (!RulePackageManifest.FILE_NAME.equals(name))
            {
                System.out.printf(Locale.ROOT, "[gen] %-36s -> %s/%s%n", name, exprDir, name);
            }
        }
        // Retire the stale legacy text manifest (D7): the typed packages.json replaces it.
        Files.deleteIfExists(exprDir.resolve("packages.txt"));
        // Prune any package no longer in the corpus (e.g. the pre-split
        // rules-<standard>-<version>.json names), so the directory holds exactly the manifest set.
        Set<String> keep = new LinkedHashSet<>();
        aTree.manifest().packages().forEach(e -> keep.add(e.file()));
        RulePackagePruner.pruneStalePackages(exprDir, keep);
    }

}
