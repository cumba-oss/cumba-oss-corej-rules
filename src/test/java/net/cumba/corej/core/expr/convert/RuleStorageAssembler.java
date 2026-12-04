package net.cumba.corej.core.expr.convert;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.authoring.PackageAssembler;
import net.cumba.corej.authoring.PackageStandardsMap;
import net.cumba.corej.authoring.RuleFamily;
import net.cumba.corej.core.RulePackageManifest;
import net.cumba.corej.core.model.StandardRef;

/**
 * Offline developer tool — the <em>assemble</em> half of the split-storage migration
 * ({@code plans/done/PLAN-rule-storage-split.md}): reads the per-rule YAML under {@code rules-src/}
 * and rebuilds the combined JSON packages.
 *
 * <p>
 * ⭐ <b>Since {@code PLAN-rule-authoring-api} (2026-10-06) this class is the corpus-wide driver
 * only.</b> The per-rule half — the {@code Authorities} join, the {@code Sensitivity}
 * derive-and-validate gate, the reference keys shared with the docs sidecar — lives in the engine's
 * {@code cumba-corej-authoring} module ({@link AuthoredRuleAssembler}), where the rule editor runs
 * the same code: one implementation, two consumers, and this corpus's regeneration is the proof
 * that the lifted code assembles every rule byte-identically. ⛔ Do not re-grow a per-rule transform
 * here; it belongs in the engine module or nowhere.
 * </p>
 *
 * <p>
 * ⚑ <b>It writes nothing.</b> {@link #assemblePackage} returns the <em>canonical</em> node.
 * {@link RuleCorpusGenerator} is the driver: it hands that node to {@link RuleExprGenerator} to
 * produce the shipped {@code rules/} corpus.
 * </p>
 *
 * <p>
 * Packages are split by <strong>family</strong> as well as {@code (Standard, Version)}: one file
 * per {@code (family, standard, version)} tuple, named
 * {@code rules-<family>-<standard>-<version>.json} (see
 * {@code plans/done/PLAN-family-scoped-rule-packages.md}). The tuples are
 * <strong>auto-discovered</strong> from the corpus — every {@code (Name, Version)} a rule's
 * {@code Standards} block names, crossed with the rule's family ({@link RuleFamily#of} of its
 * {@code Core.Id}). An authoritative {@code packages.json} manifest ({@link RulePackageManifest})
 * is emitted alongside, so readers never parse file names. Each package's rule map is keyed by
 * {@code Core.Id} and sorted; family gates membership, {@code (Name, Version)} still selects the
 * standard tuple.
 * </p>
 *
 * <p>
 * ⭐ <b>Since {@code PLAN-feature-rule-editor-packaging} P2 the per-package half lives in the
 * engine's {@code cumba-corej-authoring} module too</b> ({@link PackageAssembler}: discovery, the
 * per-package assembly, the parked-rule filter and the {@code Standards} refusal), so the rule
 * editor's package export and this corpus share one implementation. This class reads the
 * {@code rules-src} tree into the rule map ({@link #loadTree}), prints the parked-rule line, and
 * keeps its members as delegating seams for the corpus tests that call them.
 * </p>
 *
 * <p>
 * Run it through {@code scripts/regen-rules-corpus.sh}, which drives {@link RuleCorpusGenerator} on
 * the test classpath ({@code scripts/lib/corpus-gen-env.sh}). There is deliberately no standalone
 * entry point here.
 * </p>
 */
public final class RuleStorageAssembler
{

    /**
     * The {@code Executability} value that parks a rule —
     * {@link AuthoredRuleAssembler#NOT_EXECUTABLE}.
     */
    private static final String NOT_EXECUTABLE = AuthoredRuleAssembler.NOT_EXECUTABLE;

    private static final Path SRC_DIR = Path.of("rules-src");

    /** The assembly over the loaded tree; every package member delegates to it. */
    private final PackageAssembler packages;

    /**
     * Loads the {@code rules-src/} corpus into memory.
     *
     * @throws IOException
     *             if the YAML cannot be read
     */
    public RuleStorageAssembler() throws IOException
    {
        this(SRC_DIR);
    }


    /**
     * Loads an arbitrary {@code rules-src}-shaped directory. Package-private so a test can drive
     * the assembler over a synthetic two-rule corpus and observe the parked-rule skip end-to-end —
     * through {@link #discoverPackages()} and {@link #assemblePackage} both, which is the claim
     * that matters (the skip is in ONE place, {@link PackageAssembler}, and every output inherits
     * it).
     *
     * <p>
     * The packaging-time standards map (R6/R9) is resolved against the <b>module</b> base
     * directory, not {@code srcDir}: it describes the shipped corpus, so a synthetic fixture
     * directory in a test neither needs nor supplies one (it then declares nothing).
     * </p>
     *
     * @param srcDir
     *            a directory holding {@code checks/} and (optionally) {@code docs/}
     * @throws IOException
     *             if the YAML cannot be read
     */
    RuleStorageAssembler(Path srcDir) throws IOException
    {
        this(srcDir, PackageStandardsMap.loadOrEmpty(Path.of("")));
    }


    /**
     * Loads the module's {@code rules-src/} under a given standards map — the corpus generator's
     * form, which passes the <b>strict</b> map ({@link PackageStandardsMap#load}: the shipped
     * regeneration requires the file), so the package bodies and the manifest read one map.
     *
     * @param aStandards
     *            the packaging-time standards map
     * @throws IOException
     *             if the YAML cannot be read
     */
    RuleStorageAssembler(PackageStandardsMap aStandards) throws IOException
    {
        this(SRC_DIR, aStandards);
    }


    private RuleStorageAssembler(Path srcDir, PackageStandardsMap aStandards) throws IOException
    {
        this.packages = PackageAssembler.of(loadTree(srcDir.resolve("checks"), true),
                loadTree(srcDir.resolve("docs"), false), aStandards);
        printParkedRules(packages);
    }


    /**
     * Prints the rules {@link PackageAssembler} parked by {@code Executability: "Not Executable"} —
     * {@code Fix #159}, {@code plans/done/PLAN-not-executable-parks-a-rule.md}.
     *
     * <p>
     * <b>ONE place, deliberately.</b> The filter sits on the rule map rather than on the emission
     * path ({@link PackageAssembler}): {@link #discoverPackages()} never derives a
     * {@code (family, standard, version)} tuple from a parked rule and {@link #assemblePackage}
     * never selects one, so the rule reaches no package that {@code RuleCorpusGenerator} writes,
     * whether {@code rules/} or {@code rules-release/}.
     * </p>
     *
     * <p>
     * ⚠ <b>This does NOT make {@code RulePackageLoader.removeParkedRules} redundant, or the
     * reverse. Do not delete either as duplication.</b> A package that did not come out of this
     * tool (hand-authored, or handed to {@code RulePackageLoader.load} / {@code loadFromString}
     * from outside the shipped corpus) bypasses it, so a {@code Not Executable} rule can still
     * reach the engine; the loader-side skip is what stops it there. The editor's single-rule path
     * ({@code AuthoredRuleAssembler.assemble}) reports the same parking as an {@code INFO}
     * diagnostic and loads nothing.
     * </p>
     */
    private static void printParkedRules(PackageAssembler anAssembler)
    {
        if (!anAssembler.parkedRules().isEmpty())
        {
            System.out.printf(Locale.ROOT,
                    "[assemble] %d rule(s) parked by Executability: \"%s\","
                            + " omitted from BOTH corpora: %s%n",
                    anAssembler.parkedRules().size(), NOT_EXECUTABLE,
                    String.join(", ", anAssembler.parkedRules().keySet()));
        }
    }


    /**
     * EL2 ({@code PLAN-engine-limits-unowned}, catalog G-4, ruling R2): a {@code Standards} entry
     * missing its {@code Name} or {@code Version} names no package and fails the build here
     * ({@link PackageAssembler#requireCompleteStandards}).
     *
     * @param loaded
     *            the loaded {@code rules-src/checks} tree
     * @return {@code loaded}, unchanged
     * @throws IllegalStateException
     *             when any check holds an incomplete {@code Standards} entry
     */
    static Map<String, JsonNode> requireCompleteStandards(Map<String, JsonNode> loaded)
    {
        return PackageAssembler.requireCompleteStandards(loaded);
    }

    /**
     * A distinct shipped package identity: {@code (family, standard Name, version)} — the corpus
     * tests' name of {@link PackageAssembler.Triple}.
     */
    public record Triple(String family, String standard, String version)
    {
    }

    /**
     * Every distinct {@code (family, standard, version)} tuple the corpus targets
     * ({@link PackageAssembler#discoverPackages}), sorted by the resulting package file name for a
     * deterministic emission order.
     *
     * @return the discovered package identities
     */
    public List<Triple> discoverPackages()
    {
        List<Triple> out = new ArrayList<>();
        for (PackageAssembler.Triple t : packages.discoverPackages())
        {
            out.add(new Triple(t.family(), t.standard(), t.version()));
        }
        return out;
    }


    /**
     * Assembles one family-scoped package ({@link PackageAssembler#assemblePackage}): every rule of
     * {@code family} whose {@code Standards} names {@code (name, version)}, keyed by
     * {@code Core.Id}, sorted, each as the package carries it (a {@code Standards} entry's own
     * {@code Scope} replaces the rule's {@code Scope} in the package that entry names, nowhere
     * else), the declared standards first.
     *
     * @param family
     *            the rule family (e.g. {@code CDISC}); gates membership
     * @param name
     *            standard name (e.g. {@code SDTMIG})
     * @param version
     *            standard version (e.g. {@code 3.3})
     * @return the package object {@code { "rules": { <Core.Id>: <rule> } }}
     */
    public ObjectNode assemblePackage(String family, String name, String version)
    {
        return packages.assemblePackage(family, name, version);
    }


    /**
     * The library standards a package at {@code (name, version)} declares, from
     * {@code rules-src/package-standards.json} (R6/R9).
     *
     * @param name
     *            the standard display name
     * @param version
     *            the package version
     * @return the declared standards, empty when the standard is unmapped
     */
    List<StandardRef> declaredStandards(String name, String version)
    {
        return packages.declaredStandards(name, version);
    }


    /**
     * The assembly itself, for the corpus generator's {@code PackageExporter.corpus} call.
     *
     * @return the assembler over the loaded tree
     */
    PackageAssembler packages()
    {
        return packages;
    }

    // ---- loading & helpers ----------------------------------------------


    /**
     * Reads every {@code *.yaml} under {@code dir} into the rule map: a check under its
     * {@code Core.Id} ({@link PackageAssembler#checkKey}), a docs sidecar under its {@code Core}
     * ({@link PackageAssembler#docKey}).
     */
    private static Map<String, JsonNode> loadTree(Path dir, boolean aChecks) throws IOException
    {
        Map<String, JsonNode> out = new HashMap<>();
        if (!Files.isDirectory(dir))
        {
            return out;
        }
        try (Stream<Path> files = Files.walk(dir))
        {
            files.filter(p -> p.toString().endsWith(".yaml")).forEach(p ->
            {
                try
                {
                    JsonNode node = AuthoredRuleAssembler
                            .readYamlTree(Files.readString(p, StandardCharsets.UTF_8));
                    out.put(aChecks ? PackageAssembler.checkKey(node)
                            : PackageAssembler.docKey(node), node);
                }
                catch (IOException e)
                {
                    throw new UncheckedIOException(e);
                }
            });
        }
        return out;
    }


    /**
     * Canonical package serialisation (indented JSON + trailing LF;
     * {@link PackageAssembler#serialize}). Shared by the generator and the tests.
     */
    static String serialize(ObjectNode pkg) throws JsonProcessingException
    {
        return PackageAssembler.serialize(pkg);
    }


    /**
     * {@code (CDISC, SDTMIG, 3.4) -> rules-cdisc-sdtmig-3-4.json},
     * {@code (CDISC, SENDIG-DART, 1.2) -> rules-cdisc-sendig-dart-1-2.json}
     * ({@link PackageAssembler#packageFileName}). Each axis is encoded via
     * {@link RulePackageManifest#enc} — the same encoding the manifest records, so the two never
     * drift.
     */
    public static String packageFileName(String family, String name, String version)
    {
        return PackageAssembler.packageFileName(family, name, version);
    }


    /** Read-only view of the loaded check files (parked rules dropped), for tests. */
    Map<String, JsonNode> checks()
    {
        return packages.checks();
    }
}
