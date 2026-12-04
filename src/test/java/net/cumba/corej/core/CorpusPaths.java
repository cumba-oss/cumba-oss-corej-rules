package net.cumba.corej.core;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import net.cumba.corej.authoring.RuleFamily;

/**
 * The one place that resolves where the <em>generated</em> rule corpora live.
 *
 * <h2>Why this exists</h2>
 *
 * <p>
 * Until {@code plans/done/PLAN-rules-corpus-build-integration.md} the generated corpus was
 * committed under the module directory and reached by three different anchoring styles at once — a
 * bare CWD-relative {@code Path.of("rules")} (which only works because this module overrides
 * surefire's {@code workingDirectory} back to the module basedir), {@code projectBasedir} plus a
 * relative segment, and {@code repoRoot} plus {@code lib/corej-rules/…}. Three styles meant three
 * things to update whenever the directory moved, and a partial migration is invisible locally: the
 * tests that were missed keep reading a stale copy still sitting on disk, and only a fresh clone or
 * CI reds.
 * </p>
 *
 * <p>
 * The corpus is now generated into {@code target/} during {@code process-test-classes} and is not
 * committed, so it moves for real. Every consumer resolves it here instead.
 * </p>
 *
 * <h2>Resolution order</h2>
 *
 * <ol>
 * <li>the {@code corpusDir} / {@code defineCorpusDir} system property, when the build sets it;
 * <li>otherwise {@code <projectBasedir>/target/<name>}, which is what the build would have set — so
 * an IDE run with no properties at all still finds the corpus the last Maven build produced.
 * </ol>
 *
 * <p>
 * ⚠ {@code projectBasedir} itself falls back to {@code "."}. That is correct <em>for this
 * module</em> and only for it: this module's pom pins surefire's {@code workingDirectory} to
 * {@code ${project.basedir}}, so the CWD and the module directory are the same thing here. A
 * consumer in another module must not copy that fallback.
 * </p>
 *
 * <p>
 * ⚠ Resolved through methods, not static finals. A static initialiser would capture the property at
 * class-load time, and surefire supplies it per fork.
 * </p>
 */
public final class CorpusPaths
{

    /** System property naming the generated CDISC rule corpus directory. */
    public static final String RULES_PROPERTY = "corpusDir";

    /** System property naming the generated Define-XML rule corpus directory. */
    public static final String DEFINE_RULES_PROPERTY = "defineCorpusDir";

    /** System property naming the release-scoped copy of the CDISC rule corpus. */
    public static final String RELEASE_RULES_PROPERTY = "releaseCorpusDir";

    /** Directory name of the generated CDISC rule corpus, under {@code target/}. */
    public static final String RULES_DIR_NAME = "rules";

    /** Directory name of the generated Define-XML rule corpus, under {@code target/}. */
    public static final String DEFINE_RULES_DIR_NAME = "rules-define";

    /** Directory name of the release-scoped CDISC rule corpus, under {@code target/}. */
    public static final String RELEASE_RULES_DIR_NAME = "rules-release";

    /** The rule family that is authored and tested here but never released. */
    public static final String UNRELEASED_FAMILY = "DRAFT";

    /**
     * {@code PLAN-engine-corpus-unowned-gaps} UG-6 (UG-D7): THE roster of rule families — the
     * released ones (COREJ ships, catalog {@code Q142}). Every hand-written family list of the
     * corpus tests reads this roster, and {@code CorpusFamilyRosterTest} requires the family
     * directories on disk ({@code rules-src/checks/*}, the scenario family directories) to equal
     * {@link #RELEASED_FAMILIES} ∪ {@link #UNRELEASED_FAMILIES}, the two disjoint — so a sixth
     * family reds there instead of being skipped by every gate, and the release split
     * ({@code RuleCorpusGenerator}) refuses a family in neither roster instead of shipping it. ⭐
     * Since {@code PLAN-feature-rule-editor-packaging} P2 (PK-C2) the roster lives in the engine's
     * {@code cumba-corej-authoring} module ({@link RuleFamily#RELEASED}, which the rule editor's
     * package export reads too); this constant re-exports it for the corpus tests.
     */
    public static final List<String> RELEASED_FAMILIES = RuleFamily.RELEASED;

    /**
     * UG-6: the families authored and tested here but never released (UG-D7) — re-exported from
     * {@link RuleFamily#UNRELEASED} (PK-C2).
     */
    public static final List<String> UNRELEASED_FAMILIES = RuleFamily.UNRELEASED;

    /**
     * UG-6: the publisher families — the released families minus our own {@code COREJ}; the scope
     * of the provenance registers (owner LB-Q1: COREJ and DRAFT are named exclusions there).
     */
    public static final List<String> PUBLISHER_FAMILIES = List.of("CDISC", "FDA", "PMDA");

    /**
     * UG-6: every family, released and unreleased, sorted by name.
     *
     * @return {@code CDISC, COREJ, DRAFT, FDA, PMDA}
     */
    public static List<String> families()
    {
        return Stream.concat(RELEASED_FAMILIES.stream(), UNRELEASED_FAMILIES.stream()).sorted()
                .toList();
    }


    /**
     * UG-6: {@link #families()} lower-cased — the scenario family directory names.
     *
     * @return {@code cdisc, corej, draft, fda, pmda}
     */
    public static List<String> scenarioFamilies()
    {
        return families().stream().map(f -> f.toLowerCase(Locale.ROOT)).toList();
    }


    private CorpusPaths()
    {
    }


    /**
     * The module base directory.
     *
     * @return {@code projectBasedir} when surefire supplies it, else the working directory
     */
    public static Path moduleDir()
    {
        return Path.of(System.getProperty("projectBasedir", "."));
    }


    /**
     * The generated CDISC rule corpus directory — {@code packages.json} plus the per-package
     * {@code rules-<family>-<standard>-<version>.json} files.
     *
     * @return the corpus root
     */
    public static Path rules()
    {
        return resolve(RULES_PROPERTY, RULES_DIR_NAME);
    }


    /**
     * One file inside the generated CDISC rule corpus.
     *
     * @param aFile
     *            the file name, e.g. {@code rules-sdtmig-3-4.json}
     * @return the resolved path
     */
    public static Path rules(String aFile)
    {
        return rules().resolve(aFile);
    }


    /**
     * The <b>release-scoped</b> CDISC rule corpus — {@link #rules()} minus every package of the
     * {@link #UNRELEASED_FAMILY}. This is the tree the assembly packs into the release archive
     * (under the archive-internal name {@code rules/}, unchanged for consumers); {@link #rules()}
     * is the full corpus the test suite reads.
     *
     * <p>
     * ⭐ <b>Two trees, and the full one is the default on purpose.</b> The DRAFT family is a live
     * authoring lane: its rules are generated, schema-validated, lint-scanned and executed by their
     * {@code .cdt} scenarios and specs exactly like any other family, and every corpus test reads
     * {@link #rules()} to keep it that way. Excluding DRAFT from {@link #rules()} instead would
     * have taken 30-odd corpus lints off the drafts in one move, silently — the drafts would rot
     * unwatched, which is the opposite of why they are kept. So the exclusion happens once, at the
     * release boundary, and is asserted there by {@code ReleaseCorpusTest}.
     * </p>
     *
     * @return the release corpus root
     */
    public static Path releaseRules()
    {
        return resolve(RELEASE_RULES_PROPERTY, RELEASE_RULES_DIR_NAME);
    }


    /**
     * The generated Define-XML rule corpus directory.
     *
     * @return the corpus root
     */
    public static Path defineRules()
    {
        return resolve(DEFINE_RULES_PROPERTY, DEFINE_RULES_DIR_NAME);
    }


    private static Path resolve(String aProperty, String aName)
    {
        String explicit = System.getProperty(aProperty);
        if (explicit != null && !explicit.isBlank())
        {
            return Path.of(explicit);
        }
        return moduleDir().resolve("target").resolve(aName);
    }

}
