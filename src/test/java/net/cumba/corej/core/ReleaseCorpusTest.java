package net.cumba.corej.core;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The release boundary: {@code target/rules-release/} is {@code target/rules/} minus the
 * {@link CorpusPaths#UNRELEASED_FAMILY} family, and it is the tree the assembly packs.
 *
 * <h2>Why the exclusion lives here and not in the assembler</h2>
 *
 * <p>
 * DRAFT rules are a <b>live authoring lane</b> — parked candidates to be revisited and promoted,
 * not abandoned ones. They must therefore keep being generated, schema-validated, lint-scanned and
 * executed by their {@code .cdt} scenarios and specs exactly like every other family. Some thirty
 * corpus tests reach the corpus through {@link CorpusPaths#rules()}; dropping DRAFT there would
 * have taken all of them off the drafts in a single edit, with nothing red — the drafts would rot
 * unwatched, which is precisely what keeping them is meant to prevent. So the full corpus stays
 * whole and the exclusion happens once, at the last step before the archive.
 * </p>
 *
 * <h2>⚠ What this class is defending against</h2>
 *
 * <p>
 * Two trees can drift, and an exclusion test can stop excluding anything. Both failure modes are
 * covered deliberately:
 * </p>
 * <ul>
 * <li>{@link #theReleaseTreeIsAByteIdenticalSubsetOfTheCorpus()} — a released package is not merely
 * <em>similar</em> to the validated one, it is the same bytes. The two trees are written from one
 * assembled node in one run, and this is what keeps that true.</li>
 * <li>{@link #theCorpusActuallyCarriesTheUnreleasedFamily()} — the non-vacuity half. If the DRAFT
 * family ever vanished from {@code rules-src/}, every assertion below would pass over nothing and
 * report a clean exclusion of an empty set. That must red instead, so that "we stopped shipping
 * drafts" can never quietly become "we stopped having drafts".</li>
 * </ul>
 */
class ReleaseCorpusTest
{

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * Floor on the packages the release tree must carry — 43 at the time of writing (2026-09-07):
     * 58 generated packages less the 15 of the DRAFT family. A floor, not an equality, so corpus
     * growth does not red it; it exists so a mis-resolved or half-written release tree cannot pass
     * as a clean one.
     */
    // 40 -> 30 (PLAN-retire-core-family phase 6). The release tree is the full 58 less DRAFT's
    // 15; CORE's 11 were all released, so 43 -> 32. Floor set below the measurement, not on it.
    private static final int MIN_RELEASE_PACKAGES = 30;

    private static final String UNRELEASED_PREFIX = CorpusPaths.UNRELEASED_FAMILY + "-";

    /** The coreJ-authored family, which ships (catalog {@code Q142}). */
    private static final String COREJ_FAMILY = "COREJ";

    /**
     * Floor on the {@code COREJ} packages the release tree must carry. ⭐ Policy, catalog
     * {@code Q142} (meta PLAN-corej-family-landing §2.3): the {@code COREJ} family ships — the
     * release tree is "all minus DRAFT", so nothing has to include it, and that is exactly why a
     * positive guard is owed: a family that silently stopped landing would leave every exclusion
     * assertion above green. The family targets twenty standard versions (ADaMIG 1.0 / 1.1 / 1.2 /
     * 1.3, SDTMIG 3.1.2 / 3.1.3 / 3.2 / 3.3 / 3.4, SENDIG 3.0 / 3.1 / 3.1.1, SENDIG-DART 1.1 / 1.2,
     * SENDIG-GENETOX 1.0, CDASHIG 1.1.1 / 2.0 / 2.1 / 2.2 / 2.3), one package each; a release
     * carrying fewer has lost a target. The count alone is blind to a swap (one target lost, any
     * other package gained), so {@link #REQUIRED_COREJ_PACKAGES} names the twenty.
     */
    // 5 -> 8, SEND COREJ unit (PLAN-corej-send-family §4.3, policy): + SENDIG 3.0 / 3.1 / 3.1.1,
    // one package each.
    // 8 -> 11, COREJ-CDASH unit (meta PLAN-corej-cdash-family phase B, policy): + CDASHIG 2.1 / 2.2
    // / 2.3,
    // one package each.
    // 11 -> 13, meta PLAN-family-sheet-coverage (FOLD3, review REV-C L1, policy): + ADaMIG 1.0 /
    // 1.1, one package each.
    // 13 -> 16, PACK L lane SUBIG (owner re-ruling of Q162, policy): + SENDIG-DART 1.1 / 1.2,
    // SENDIG-GENETOX 1.0, one package each.
    // 16 -> 18, meta PLAN-corej-coverage-four-families U8 unit SDTM (COV-D9 / COV-D10, policy): +
    // SDTMIG 3.1.2 / 3.1.3, one package each.
    // 18 -> 20, meta PLAN-corej-coverage-four-families U8 unit C1a (COV-D9 / COV-D10, policy): +
    // CDASHIG 2.0 / 1.1.1 (the unit's frozen forms already carry 23 CDASHIG 1.1.1 legs, so C1b's
    // package arrives here too), one package each.
    private static final int MIN_COREJ_PACKAGES = 20;

    /**
     * The twenty target packages by name, one per standard version the family targets (REVIEW-SEND
     * L5, 2026-10-26): a release that lost {@code rules-corej-sendig-3-0} and gained any other
     * {@code rules-corej-*} package keeps the count of {@link #MIN_COREJ_PACKAGES} and reds here.
     * Policy, like the floor: a new target version is added here when its package lands.
     */
    private static final Set<String> REQUIRED_COREJ_PACKAGES = Set.of("rules-corej-adamig-1-0.json",
            "rules-corej-adamig-1-1.json", "rules-corej-adamig-1-2.json",
            "rules-corej-adamig-1-3.json", "rules-corej-sdtmig-3-2.json",
            "rules-corej-sdtmig-3-3.json", "rules-corej-sdtmig-3-4.json",
            "rules-corej-sendig-3-0.json", "rules-corej-sendig-3-1.json",
            "rules-corej-sendig-3-1-1.json", "rules-corej-sendig-dart-1-1.json",
            "rules-corej-sendig-dart-1-2.json", "rules-corej-sendig-genetox-1-0.json",
            "rules-corej-cdashig-2-1.json", "rules-corej-cdashig-2-2.json",
            "rules-corej-cdashig-2-3.json", "rules-corej-sdtmig-3-1-2.json",
            "rules-corej-sdtmig-3-1-3.json", "rules-corej-cdashig-2-0.json",
            "rules-corej-cdashig-1-1-1.json");

    private static List<Path> packagesIn(Path aFolder) throws IOException
    {
        try (Stream<Path> files = Files.list(aFolder))
        {
            return files.filter(p ->
            {
                String n = p.getFileName().toString();
                return n.startsWith("rules-") && n.endsWith(".json");
            }).sorted().toList();
        }
    }


    private static Set<String> namesIn(Path aFolder) throws IOException
    {
        Set<String> names = new TreeSet<>();
        for (Path p : packagesIn(aFolder))
        {
            names.add(p.getFileName().toString());
        }
        return names;
    }


    /** The package files the folder's own {@code packages.json} declares, by family. */
    private static Set<String> manifestFiles(Path aFolder, boolean aUnreleasedOnly)
        throws IOException
    {
        Set<String> files = new TreeSet<>();
        for (RulePackageManifest.Entry e : RulePackageManifest.load(aFolder).packages())
        {
            if (CorpusPaths.UNRELEASED_FAMILY.equals(e.family()) == aUnreleasedOnly)
            {
                files.add(e.file());
            }
        }
        return files;
    }


    /**
     * ⭐ The non-vacuity guard. Every other test here asserts an absence; without a proven presence
     * on the other side they would all pass over an empty set.
     */
    @Test
    void theCorpusActuallyCarriesTheUnreleasedFamily() throws IOException
    {
        Set<String> unreleased = manifestFiles(CorpusPaths.rules(), true);
        assertFalse(unreleased.isEmpty(),
                "the full corpus at " + CorpusPaths.rules() + " declares no "
                        + CorpusPaths.UNRELEASED_FAMILY + " package at all. Either the family was"
                        + " deleted from rules-src/ — in which case say so deliberately and retire"
                        + " this whole lane — or the corpus did not generate. Until then, every"
                        + " exclusion assertion in this class would be checking nothing.");
    }


    /** No package file of the unreleased family may exist in the release tree. */
    @Test
    void theReleaseTreeCarriesNoUnreleasedPackage() throws IOException
    {
        List<String> leaked = new ArrayList<>();
        for (RulePackageManifest.Entry e : RulePackageManifest.load(CorpusPaths.releaseRules())
                .packages())
        {
            if (CorpusPaths.UNRELEASED_FAMILY.equals(e.family()))
            {
                leaked.add(e.file());
            }
        }
        assertTrue(leaked.isEmpty(), "the release corpus declares " + CorpusPaths.UNRELEASED_FAMILY
                + " packages, which must never be released: " + leaked);

        List<String> onDisk = namesIn(CorpusPaths.releaseRules()).stream()
                .filter(n -> n.startsWith("rules-"
                        + CorpusPaths.UNRELEASED_FAMILY.toLowerCase(java.util.Locale.ROOT) + "-"))
                .toList();
        assertTrue(onDisk.isEmpty(),
                "unreleased package files are sitting in " + CorpusPaths.releaseRules()
                        + " even though the manifest does not declare them — a stale tree the"
                        + " pruner did not clean: " + onDisk);
    }


    /**
     * Nor may a rule of the unreleased family reach a released package by any other route — a
     * mis-derived family on an entry, or a draft id authored into another family's folder.
     */
    @Test
    void noUnreleasedRuleIdReachesAReleasedPackage() throws IOException
    {
        List<String> leaked = new ArrayList<>();
        for (Path pkg : packagesIn(CorpusPaths.releaseRules()))
        {
            JsonNode rules = JSON.readTree(Files.readString(pkg, UTF_8)).path("rules");
            for (java.util.Map.Entry<String, JsonNode> rule : rules.properties())
            {
                if (rule.getKey().startsWith(UNRELEASED_PREFIX))
                {
                    leaked.add(pkg.getFileName() + " -> " + rule.getKey());
                }
            }
        }
        assertTrue(leaked.isEmpty(), "unpublished " + CorpusPaths.UNRELEASED_FAMILY
                + " rules reached the release" + " corpus: " + leaked);
    }


    /**
     * The release tree is exactly the corpus minus the unreleased family — neither a package fewer
     * (a released rule silently dropped) nor one more (a stale file the pruner missed).
     */
    @Test
    void theReleaseTreeIsTheCorpusMinusTheUnreleasedFamily() throws IOException
    {
        Set<String> expected = manifestFiles(CorpusPaths.rules(), false);
        assertEquals(expected, namesIn(CorpusPaths.releaseRules()),
                "the release tree must hold every non-" + CorpusPaths.UNRELEASED_FAMILY
                        + " package of the corpus and nothing else");
        assertEquals(expected, manifestFiles(CorpusPaths.releaseRules(), false),
                "the release manifest must declare exactly the files beside it — a manifest naming"
                        + " a package the archive does not carry makes every consumer fail at"
                        + " load, and one omitting a package hides it from rule selection");
        assertTrue(expected.size() >= MIN_RELEASE_PACKAGES,
                "the release corpus holds " + expected.size() + " packages, below the floor of "
                        + MIN_RELEASE_PACKAGES + " — a partial or mis-resolved tree, not a"
                        + " release");
    }


    /**
     * ⭐ The positive half of the boundary (catalog {@code Q142}): the {@code COREJ} family is
     * released — at least {@link #MIN_COREJ_PACKAGES} {@code rules-corej-*} packages, declared as
     * family {@code COREJ} by the release manifest, and every {@code COREJ} rule id of the full
     * corpus reaches a released package. An id that is generated but not released, or a release
     * tree without the family, reds here rather than shipping quietly without it.
     */
    @Test
    void theCorejFamilyIsReleased() throws IOException
    {
        assertEquals(List.of(),
                corejReleaseProblems(CorpusPaths.rules(), CorpusPaths.releaseRules()),
                "the " + COREJ_FAMILY + " family must ship (catalog Q142)");
    }


    /**
     * The planted control of {@link #theCorejFamilyIsReleased()}: a release tree that lost enough
     * {@code rules-corej-*} packages to fall one below {@link #MIN_COREJ_PACKAGES} (whatever the
     * current count — the floor is a policy, not the measured population), and a corpus carrying a
     * {@code COREJ} id no released package holds, each red — and the real trees pass, so a check
     * that reds everything fails too. The planted tree holds copies, not symbolic links (Windows
     * refuses links without a privilege).
     */
    @Test
    void theCorejReleaseCheckRedsAPlantedLoss(@TempDir Path aTemp) throws IOException
    {
        Path release = CorpusPaths.releaseRules();
        Path lost = Files.createDirectory(aTemp.resolve("release-below-the-floor"));
        long corejCount = packagesIn(release).stream()
                .filter(p -> p.getFileName().toString().startsWith(corejFilePrefix())).count();
        long toDrop = corejCount - MIN_COREJ_PACKAGES + 1;
        assertTrue(toDrop >= 1 && toDrop <= corejCount,
                "no " + corejFilePrefix() + "* package to drop (" + corejCount + " released)");
        String dropped = null;
        long droppedSoFar = 0;
        for (Path p : packagesIn(release))
        {
            String n = p.getFileName().toString();
            if (droppedSoFar < toDrop && n.startsWith(corejFilePrefix()))
            {
                dropped = n;
                droppedSoFar++;
                continue;
            }
            Files.copy(p, lost.resolve(n));
        }
        Files.copy(release.resolve("packages.json"), lost.resolve("packages.json"));
        String droppedName = dropped;
        List<String> lostProblems = corejReleaseProblems(CorpusPaths.rules(), lost);
        assertTrue(lostProblems.stream().anyMatch(p -> p.contains("below the floor")),
                "a release tree one " + COREJ_FAMILY + " package below the floor must red it: "
                        + lostProblems);
        assertTrue(lostProblems.stream().anyMatch(p -> p.contains(droppedName)),
                "the manifest still declaring the dropped " + droppedName + " must red: "
                        + lostProblems);

        Path full = Files.createDirectory(aTemp.resolve("full-with-an-unreleased-id"));
        Files.writeString(full.resolve(corejFilePrefix() + "planted.json"),
                "{\"rules\":{\"COREJ-PLANT-9999\":{}}}", UTF_8);
        List<String> idProblems = corejReleaseProblems(full, release);
        assertTrue(idProblems.stream().anyMatch(p -> p.contains("COREJ-PLANT-9999")),
                "a COREJ id that reaches no released package must red: " + idProblems);

        // The swap the count cannot see (REVIEW-SEND L5): one required target lost, another
        // rules-corej-* package gained, so the count stays at the floor. Only the name set reds.
        Path swapped = Files.createDirectory(aTemp.resolve("release-with-a-swapped-target"));
        String lostTarget = "rules-corej-sendig-3-0.json";
        for (Path p : packagesIn(release))
        {
            String n = p.getFileName().toString();
            Files.copy(p,
                    swapped.resolve(n.equals(lostTarget) ? corejFilePrefix() + "planted.json" : n));
        }
        Files.copy(release.resolve("packages.json"), swapped.resolve("packages.json"));
        List<String> swapProblems = corejReleaseProblems(CorpusPaths.rules(), swapped);
        assertTrue(swapProblems.stream().noneMatch(p -> p.contains("below the floor")),
                "the swap must keep the count at or above the floor, else this control proves"
                        + " nothing about the name set: " + swapProblems);
        assertTrue(
                swapProblems.stream()
                        .anyMatch(p -> p.startsWith("the release tree lacks the required")
                                && p.contains(lostTarget)),
                "a release that swapped " + lostTarget + " for another package must red: "
                        + swapProblems);
    }


    private static String corejFilePrefix()
    {
        return "rules-" + COREJ_FAMILY.toLowerCase(java.util.Locale.ROOT) + "-";
    }


    /**
     * Every way {@code aRelease} fails to ship the {@code COREJ} family of {@code aFull}: fewer
     * than {@link #MIN_COREJ_PACKAGES} {@code rules-corej-*} package files, one of the
     * {@link #REQUIRED_COREJ_PACKAGES} missing, a manifest that does not declare exactly those
     * files as family {@code COREJ}, no {@code COREJ} id released, or a {@code COREJ} id of the
     * full corpus that reaches no released package.
     */
    static List<String> corejReleaseProblems(Path aFull, Path aRelease) throws IOException
    {
        List<String> problems = new ArrayList<>();
        String filePrefix = corejFilePrefix();
        Set<String> declared = new TreeSet<>();
        for (RulePackageManifest.Entry e : RulePackageManifest.load(aRelease).packages())
        {
            if (COREJ_FAMILY.equals(e.family()))
            {
                declared.add(e.file());
            }
        }
        Set<String> onDisk = new TreeSet<>(
                namesIn(aRelease).stream().filter(n -> n.startsWith(filePrefix)).toList());
        if (onDisk.size() < MIN_COREJ_PACKAGES)
        {
            problems.add("the release tree carries " + onDisk.size() + " " + filePrefix
                    + "* packages, below the floor of " + MIN_COREJ_PACKAGES + ": " + onDisk);
        }
        Set<String> lacking = new TreeSet<>(REQUIRED_COREJ_PACKAGES);
        lacking.removeAll(onDisk);
        if (!lacking.isEmpty())
        {
            problems.add("the release tree lacks the required " + COREJ_FAMILY + " target"
                    + " package(s) " + lacking + "; it carries " + onDisk);
        }
        if (!onDisk.equals(declared))
        {
            problems.add("the release manifest declares " + declared + " as family " + COREJ_FAMILY
                    + " but the tree carries " + onDisk);
        }
        Set<String> released = corejIdsIn(aRelease);
        if (released.isEmpty())
        {
            problems.add("no " + COREJ_FAMILY + " rule id reaches the release tree");
        }
        Set<String> missing = new TreeSet<>(corejIdsIn(aFull));
        missing.removeAll(released);
        if (!missing.isEmpty())
        {
            problems.add(missing.size() + " " + COREJ_FAMILY
                    + " rule(s) of the corpus reach no released package: " + missing);
        }
        return problems;
    }


    private static Set<String> corejIdsIn(Path aFolder) throws IOException
    {
        Set<String> ids = new TreeSet<>();
        for (Path pkg : packagesIn(aFolder))
        {
            JsonNode rules = JSON.readTree(Files.readString(pkg, UTF_8)).path("rules");
            for (java.util.Map.Entry<String, JsonNode> rule : rules.properties())
            {
                if (rule.getKey().startsWith(COREJ_FAMILY + "-"))
                {
                    ids.add(rule.getKey());
                }
            }
        }
        return ids;
    }


    /**
     * Each CDASHIG package of the manifest declares its own CDASHIG product as the ONE standard it
     * binds — {@code cdashig/<v>} as the primary, no companion (meta
     * {@code PLAN-corej-cdash-family} T2 review L4): a run of a CDASHIG selection binds that
     * product from the metadata store, and a companion (an SDTMIG beside it) or the primary of
     * another version would bind metadata no CDASH check reads. Both trees, and 2.1 / 2.2 / 2.3
     * must each be there (a lost package reds here too; a later CDASHIG version is checked the same
     * way when it lands).
     */
    @Test
    void eachCdashigPackageDeclaresItsCdashigPrimaryAndNoCompanion() throws IOException
    {
        for (Path tree : List.of(CorpusPaths.rules(), CorpusPaths.releaseRules()))
        {
            assertEquals(List.of(), cdashigStandardsProblems(tree), "in " + tree);
        }
    }


    /**
     * The planted control of {@link #eachCdashigPackageDeclaresItsCdashigPrimaryAndNoCompanion}:
     * the release manifest with an SDTMIG companion added to one CDASHIG package, and with
     * another's primary pointing at the wrong version, reds on both packages — and the real
     * manifest passes.
     */
    @Test
    void theCdashigStandardsCheckRedsAPlantedCompanion(@TempDir Path aTemp) throws IOException
    {
        List<RulePackageManifest.Entry> planted = new ArrayList<>();
        int changed = 0;
        for (RulePackageManifest.Entry entry : RulePackageManifest.load(CorpusPaths.releaseRules())
                .packages())
        {
            RulePackageManifest.Entry e = entry;
            if ("CDASHIG".equals(e.standard()) && "2.3".equals(e.version()))
            {
                List<net.cumba.corej.core.model.StandardRef> refs = new ArrayList<>(e.standards());
                refs.add(new net.cumba.corej.core.model.StandardRef("sdtmig/3-4",
                        net.cumba.corej.core.model.StandardRef.Role.COMPANION));
                e = new RulePackageManifest.Entry(e.file(), e.family(), e.standard(), e.version(),
                        e.ruleCount(), refs);
                changed++;
            }
            else if ("CDASHIG".equals(e.standard()) && "2.1".equals(e.version()))
            {
                e = new RulePackageManifest.Entry(e.file(), e.family(), e.standard(), e.version(),
                        e.ruleCount(),
                        List.of(new net.cumba.corej.core.model.StandardRef("cdashig/2-2",
                                net.cumba.corej.core.model.StandardRef.Role.PRIMARY)));
                changed++;
            }
            planted.add(e);
        }
        assertEquals(2, changed, "the release manifest lacks the CDASHIG 2.1 / 2.3 packages");
        new RulePackageManifest(planted).writeTo(aTemp);
        List<String> problems = cdashigStandardsProblems(aTemp);
        assertTrue(problems.stream().anyMatch(p -> p.contains("rules-corej-cdashig-2-3.json")),
                "an SDTMIG companion on the 2.3 package must red: " + problems);
        assertTrue(problems.stream().anyMatch(p -> p.contains("rules-corej-cdashig-2-1.json")),
                "a 2.1 package binding cdashig/2-2 must red: " + problems);
    }


    private static List<String> cdashigStandardsProblems(Path aTree) throws IOException
    {
        List<String> problems = new ArrayList<>();
        Set<String> versions = new TreeSet<>();
        for (RulePackageManifest.Entry e : RulePackageManifest.load(aTree).packages())
        {
            if (!"CDASHIG".equals(e.standard()))
            {
                continue;
            }
            versions.add(e.version());
            List<net.cumba.corej.core.model.StandardRef> expected = List
                    .of(new net.cumba.corej.core.model.StandardRef(
                            "cdashig/" + e.version().replace('.', '-'),
                            net.cumba.corej.core.model.StandardRef.Role.PRIMARY));
            if (!expected.equals(e.standards()))
            {
                problems.add(e.file() + " declares " + e.standards() + ", expected " + expected);
            }
        }
        for (String v : List.of("2.1", "2.2", "2.3"))
        {
            if (!versions.contains(v))
            {
                problems.add("no CDASHIG " + v + " package in the manifest");
            }
        }
        return problems;
    }


    /**
     * ⭐ Byte identity, not equivalence: what ships is what the corpus tests validated. Both trees
     * are written from the same assembled node in the same generator run, so any difference here
     * means the release path re-derived something it should merely have copied.
     */
    @Test
    void theReleaseTreeIsAByteIdenticalSubsetOfTheCorpus() throws IOException
    {
        List<String> differing = new ArrayList<>();
        for (Path released : packagesIn(CorpusPaths.releaseRules()))
        {
            Path full = CorpusPaths.rules().resolve(released.getFileName().toString());
            if (!Files.isRegularFile(full))
            {
                differing.add(released.getFileName() + " (absent from the full corpus)");
            }
            else if (Files.mismatch(released, full) != -1L)
            {
                differing.add(released.getFileName().toString());
            }
        }
        assertTrue(differing.isEmpty(),
                "released packages differ from the corpus packages the tests validated: "
                        + differing);
    }

}
