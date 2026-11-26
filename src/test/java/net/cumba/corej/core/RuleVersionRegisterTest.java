package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.cumba.corej.core.RuleVersionRegister.Baseline;
import net.cumba.corej.core.RuleVersionRegister.Corpus;
import net.cumba.corej.core.RuleVersionRegister.Entry;
import net.cumba.corej.core.RuleVersionRegister.Kind;
import net.cumba.corej.core.RuleVersionRegister.Violation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The rule-version guard (RV-8, {@code PLAN-feature-finding-review-status} P2): every check under
 * {@code rules-src/checks/} sits in the register {@code registers/rule-versions.tsv} at its
 * {@code Core.Version} with the hash of its logic, so a rule whose logic changed without a version
 * raise is red, naming the rule and saying <i>"raise Core.Version"</i>. What counts as logic, why
 * the writer cannot launder a change, and where the twin keeps the register:
 * {@link RuleVersionRegister}.
 *
 * <p>
 * Two halves (owner 2026-11-19: <i>"only tags on the rule corpus count as releases"</i>). The raise
 * is owed relative to the <b>last release</b> — the newest release tag merged into HEAD whose tree
 * carries the register ({@link RuleVersionRegister#lastRelease}): red for a rule changed since that
 * tag at the version the tag released, a version below the released one, and a raise whose logic
 * equals the released logic (EG-D7, {@code PLAN-corej-engine-coverage-gaps}); a rule new or already
 * raised since the tag may change again at its version. No tag carrying the register ⇒ no raise is
 * owed. Independently the committed register mirrors the corpus: a missing, gone or stale row is
 * red until {@code scripts/regen-rule-versions.sh} re-seats it in place. An editorial edit
 * (Description, Status, References, Source) stays green. A shallow or non-git checkout fails rather
 * than read as "no release".
 */
class RuleVersionRegisterTest
{

    /**
     * ⛔ Armed 2026-11-06 in the commit that seeded the register — PACK L row V, from the first
     * stable corpus that round R's S1 reset left (7 102 rules, every one at {@code "1"}; owner
     * 2026-11-04: <i>"let's build the check at the end of the lane before the next release"</i>).
     * {@link #armingAndRegisterAgree} keeps the two halves together: an armed guard cannot lose its
     * register, and a register cannot exist unarmed. Never set this back to {@code false} to quiet
     * the guard — raise the rule's version.
     */
    static final boolean ARMED = true;

    /**
     * Non-vacuity floor: the authored check half held 6 739 files when the guard was built
     * (2026-11-06). A scan that reads fewer than this has read the wrong directory — fix the path,
     * never the floor.
     */
    private static final int MIN_RULES = 6_000;

    /** The five families the scan must reach; one missing means a walk that stopped short. */
    private static final List<String> FAMILIES = List.of("CDISC", "COREJ", "DRAFT", "FDA", "PMDA");

    private static final Path MODULE = Path.of("");

    private static final String BASE = """
            # Copyright (C) 2025-2026 P-300.com
            # SPDX-License-Identifier: AGPL-3.0-only
            Core:
              Id: "CDISC-XX0001"
              Status: "Published"
              Version: "1"
            Description: "Raise an error when AESER is populated but AESEV is missing"
            Executability: "Fully Executable"
            Scope:
              Domains:
                Include:
                - "AE"
            Check:
              expression: >-
                not empty(AESER) and empty(AESEV)
            Outcome:
              Message: "AESER is populated, but AESEV is missing"
            Source:
              Rule: "AESEV is not populated"
            Standards:
            - Organization: "CDISC"
              Standards:
              - Name: "SDTMIG"
                Version: "3.4"
                References:
                - Origin: "SDTMIG Conformance Rules"
                  Rule_Identifier:
                    Id: "CG0001"
                    Version: "1"
                  Version: "2.0"
            """;

    private static String hashOf(String aYaml)
    {
        return RuleVersionRegister.sha256(RuleVersionRegister.parse(aYaml));
    }


    private static String edit(String aFrom, String aTo)
    {
        assertEquals(1, BASE.split(Pattern.quote(aFrom), -1).length - 1,
                () -> "fixture edit must apply exactly once: " + aFrom);
        return BASE.replace(aFrom, aTo);
    }

    // ---------------------------------------------------------------------------------------
    // The normaliser
    // ---------------------------------------------------------------------------------------


    /** Editorial edits and pure reformatting: {@code {case, from, to}} on {@link #BASE}. */
    static Stream<Arguments> editorialEdits()
    {
        return Stream.of(
                Arguments.of("Description", "when AESER is populated but AESEV is missing\"",
                        "reworded entirely\""),
                Arguments.of("Core.Status", "Status: \"Published\"", "Status: \"Draft\""),
                Arguments.of("Core.Version", "  Version: \"1\"\nDescription",
                        "  Version: \"7\"\nDescription"),
                Arguments.of("References: citation id", "Id: \"CG0001\"", "Id: \"CG9999\""),
                Arguments.of("References: publisher rule version and document version",
                        "        Version: \"1\"\n      Version: \"2.0\"",
                        "        Version: \"3\"\n      Version: \"5.0\""),
                Arguments.of("Source", "Rule: \"AESEV is not populated\"",
                        "Rule: \"a different publisher sentence\""),
                Arguments.of("Source_Proposed added", "Standards:\n-",
                        "Source_Proposed:\n  Rule: \"proposed\"\nStandards:\n-"),
                Arguments.of("a comment line", "AGPL-3.0-only\n", "AGPL-3.0-only\n# a note\n"),
                Arguments.of("folded vs quoted scalar",
                        "expression: >-\n    not empty(AESER) and empty(AESEV)",
                        "expression: \"not empty(AESER) and empty(AESEV)\""),
                Arguments.of("key order",
                        "Executability: \"Fully Executable\"\nScope:\n  Domains:\n"
                                + "    Include:\n    - \"AE\"\n",
                        "Scope:\n  Domains:\n    Include:\n    - \"AE\"\nExecutability: \"Fully Executable\"\n"));
    }


    /** Editorial edits and pure reformatting keep the hash (RV-8's list + RD-31). */
    @ParameterizedTest(name = "{0}")
    @MethodSource("editorialEdits")
    void editorialEditsKeepTheHash(String aCase, String aFrom, String aTo)
    {
        String edited = edit(aFrom, aTo);
        assertNotEquals(BASE, edited, "the edit must change the text");
        assertEquals(hashOf(BASE), hashOf(edited),
                aCase + " is editorial and must not move the hash");
    }


    /** Logic edits: {@code {case, from, to}} on {@link #BASE}. */
    static Stream<Arguments> logicEdits()
    {
        return Stream.of(Arguments.of("Check expression", "and empty(AESEV)", "and empty(AESEVX)"),
                Arguments.of("Scope", "- \"AE\"", "- \"CM\""),
                Arguments.of("Outcome.Message",
                        "Message: \"AESER is populated, but AESEV is missing\"",
                        "Message: \"AESEV is missing\""),
                Arguments.of("Executability", "Executability: \"Fully Executable\"",
                        "Executability: \"Partially Executable\""),
                Arguments.of("Severity added", "Executability:",
                        "Severity: \"Warning\"\nExecutability:"),
                Arguments.of("Requirements added", "Check:",
                        "Requirements:\n  Variables:\n    All:\n    - \"AESER\"\nCheck:"),
                Arguments.of("bound standard version", "    Version: \"3.4\"",
                        "    Version: \"3.3\""),
                Arguments.of("bound standard version typed", "    Version: \"3.4\"",
                        "    Version: 3.4"),
                // a per-version (leg) Scope is rule logic: it changes what that version's
                // package reaches (meta PLAN-bugfix-corej-rule-per-domain-copies 3.11)
                Arguments.of("leg Scope", "    Version: \"3.4\"\n",
                        "    Version: \"3.4\"\n    Scope:\n      Domains:\n        Include:\n"
                                + "        - \"CM\"\n"),
                Arguments.of("Organization", "Organization: \"CDISC\"", "Organization: \"FDA\""),
                Arguments.of("Core.Id", "Id: \"CDISC-XX0001\"", "Id: \"CDISC-XX0002\""));
    }


    /** Logic edits move the hash. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("logicEdits")
    void logicEditsMoveTheHash(String aCase, String aFrom, String aTo)
    {
        assertNotEquals(hashOf(BASE), hashOf(edit(aFrom, aTo)),
                aCase + " is rule logic and must move the hash");
    }


    /** The view removes exactly the editorial fields, nothing else at the same depth. */
    @Test
    void logicViewRemovesExactlyTheEditorialFields()
    {
        JsonNode view = RuleVersionRegister.logicView(RuleVersionRegister.parse(BASE));
        assertEquals(
                new TreeSet<>(
                        List.of("Check", "Core", "Executability", "Outcome", "Scope", "Standards")),
                names(view));
        assertEquals(new TreeSet<>(List.of("Id")), names(view.get("Core")));
        assertEquals(new TreeSet<>(List.of("Name", "Version")),
                names(view.get("Standards").get(0).get("Standards").get(0)));
        assertEquals(new TreeSet<>(List.of("Organization", "Standards")),
                names(view.get("Standards").get(0)));
    }


    private static Set<String> names(JsonNode aNode)
    {
        TreeSet<String> out = new TreeSet<>();
        aNode.fieldNames().forEachRemaining(out::add);
        return out;
    }

    // ---------------------------------------------------------------------------------------
    // The comparison and the writer
    // ---------------------------------------------------------------------------------------

    private static final String H1 = "a".repeat(64);

    private static final String H2 = "b".repeat(64);

    private static SortedMap<String, Entry> rows(Entry... aEntries)
    {
        SortedMap<String, Entry> m = new TreeMap<>();
        for (Entry e : aEntries)
        {
            m.put(e.id(), e);
        }
        return m;
    }

    private static final String H3 = "c".repeat(64);

    private static final String TAG = "v0.8.0";

    /** A release baseline: the register as the release tag {@link #TAG} carries it. */
    private static Baseline released(Entry... aEntries)
    {
        return new Baseline(TAG, rows(aEntries), TAG + " (test)");
    }

    private static final Baseline NO_RELEASE = Baseline.none("no release tag (test)");

    // ---- the committed register mirrors the corpus (re-seated in place) -------------------

    @Test
    void anUnchangedRulePasses()
    {
        assertEquals(List.of(), RuleVersionRegister.compare(rows(new Entry("R-1", "1", H1)),
                rows(new Entry("R-1", "1", H1))));
    }


    /**
     * The committed register is the corpus as it stands: any row whose version or hash differs from
     * the rule is stale and is re-seated, whatever the release says — never a refusal on its own.
     */
    @Test
    void aRowThatDiffersFromItsRuleIsStaleAndNamesTheScript()
    {
        for (Entry now : List.of(new Entry("R-1", "1", H2), new Entry("R-1", "2", H1),
                new Entry("R-1", "2", H2), new Entry("R-1", "1", H1)))
        {
            List<Violation> v = RuleVersionRegister.compare(rows(now),
                    rows(new Entry("R-1", "2", H1)));
            if (now.equals(new Entry("R-1", "2", H1)))
            {
                assertEquals(List.of(), v);
                continue;
            }
            assertEquals(List.of(Kind.STALE), kinds(v), now::toString);
            assertTrue(v.get(0).message().startsWith("R-1: "), v.get(0).message());
            assertTrue(v.get(0).message().contains(RuleVersionRegister.REGEN), v.get(0).message());
        }
    }


    @Test
    void aNewRuleMustEnterTheRegister()
    {
        assertEquals(List.of(Kind.NEW),
                kinds(RuleVersionRegister.compare(
                        rows(new Entry("R-1", "1", H1), new Entry("R-2", "1", H2)),
                        rows(new Entry("R-1", "1", H1)))));
    }


    @Test
    void aRowWhoseRuleIsGoneIsRed()
    {
        assertEquals(List.of(Kind.GONE),
                kinds(RuleVersionRegister.compare(rows(new Entry("R-1", "1", H1)),
                        rows(new Entry("R-1", "1", H1), new Entry("R-2", "1", H2)))));
    }

    // ---- the raise is owed relative to the LAST RELEASE TAG (owner 2026-11-19) -------------


    @Test
    void aRuleUnchangedSinceTheReleasePasses()
    {
        assertEquals(List.of(), RuleVersionRegister.compareToRelease(
                rows(new Entry("R-1", "2", H1)), released(new Entry("R-1", "2", H1))));
    }


    /** Changed since the tag at the version the tag released: red, naming rule, tag and remedy. */
    @Test
    void aRuleChangedSinceTheReleaseAtTheReleasedVersionIsRed()
    {
        List<Violation> v = RuleVersionRegister.compareToRelease(rows(new Entry("R-1", "2", H2)),
                released(new Entry("R-1", "2", H1)));
        assertEquals(List.of(Kind.CHANGED_WITHOUT_BUMP), kinds(v));
        String m = v.get(0).message();
        assertTrue(m.startsWith("R-1: "), m);
        assertTrue(m.contains("since " + TAG), m);
        assertTrue(m.contains("raise Core.Version to \"3\""), m);
    }


    /**
     * A rule already raised above its released version may change again at that version (the owner:
     * the data browser's in-repo version is not a release); so may a rule new since the tag.
     */
    @Test
    void aRuleRaisedOrNewSinceTheReleaseMayChangeAgainAtItsVersion()
    {
        Baseline release = released(new Entry("R-1", "1", H1));
        assertEquals(List.of(), RuleVersionRegister.compareToRelease(
                rows(new Entry("R-1", "2", H2), new Entry("R-2", "1", H3)), release));
        assertEquals(List.of(), RuleVersionRegister.compareToRelease(
                rows(new Entry("R-1", "2", H3), new Entry("R-2", "1", H1)), release));
    }


    /** EG-D7 relative to the tag: a raise whose logic equals the released logic is refused. */
    @Test
    void aRaiseWhoseLogicEqualsTheReleasedLogicIsRaisedWithoutChange()
    {
        List<Violation> v = RuleVersionRegister.compareToRelease(rows(new Entry("R-1", "3", H1)),
                released(new Entry("R-1", "2", H1)));
        assertEquals(List.of(Kind.RAISED_WITHOUT_CHANGE), kinds(v));
        String m = v.get(0).message();
        assertTrue(m.startsWith("R-1: "), m);
        assertTrue(m.contains(TAG), m);
        assertTrue(m.contains("restore \"2\""), m);
    }


    @Test
    void aVersionBelowTheReleasedOneIsLoweredAndBetweenUnreleasedOnesIsNot()
    {
        List<Violation> v = RuleVersionRegister.compareToRelease(rows(new Entry("R-1", "1", H2)),
                released(new Entry("R-1", "2", H1)));
        assertEquals(List.of(Kind.LOWERED), kinds(v));
        assertTrue(v.get(0).message().contains(TAG), v.get(0).message());
        // 1 released, 3 in an unreleased commit, now 2 with new logic: no release was lowered
        assertEquals(List.of(), RuleVersionRegister.compareToRelease(
                rows(new Entry("R-1", "2", H3)), released(new Entry("R-1", "1", H1))));
    }


    @Test
    void aRuleGoneSinceTheReleaseIsNoReleaseViolation()
    {
        assertEquals(List.of(),
                RuleVersionRegister.compareToRelease(rows(new Entry("R-1", "1", H1)),
                        released(new Entry("R-1", "1", H1), new Entry("R-2", "1", H2))));
    }


    @Test
    void versionsCompareAsNumbersNotText()
    {
        // "10" > "9" numerically; as text it would read as lowered
        assertEquals(List.of(), RuleVersionRegister.compareToRelease(
                rows(new Entry("R-1", "10", H2)), released(new Entry("R-1", "9", H1))));
        assertEquals(List.of(Kind.LOWERED),
                kinds(RuleVersionRegister.compareToRelease(rows(new Entry("R-1", "9", H2)),
                        released(new Entry("R-1", "10", H1)))));
    }


    /** No tag carries the register: nothing is released, so no raise is owed for anything. */
    @Test
    void withoutAReleaseNoRaiseIsOwed()
    {
        assertEquals(List.of(), RuleVersionRegister.compareToRelease(
                rows(new Entry("R-1", "1", H2), new Entry("R-2", "5", H1)), NO_RELEASE));
    }


    /**
     * ⛔ The writer re-seats in place what the release allows — and refuses, naming the tag, a rule
     * changed since the release at its released version, a version below the released one, and a
     * raise whose logic equals the released logic (EG-D7). The committed register is not an input:
     * an earlier unreleased raise is the version the rule carries now.
     */
    @Test
    void theWriterCannotLaunderAChangeSinceTheRelease()
    {
        Baseline release = released(new Entry("R-1", "1", H1), new Entry("R-2", "1", H1),
                new Entry("R-3", "1", H1));
        Corpus adoptable = new Corpus(rows(new Entry("R-1", "2", H2), new Entry("R-2", "1", H1),
                new Entry("R-4", "1", H2)), List.of());
        assertEquals(adoptable.entries(), RuleVersionRegister.reseat(adoptable, release));
        // R-1 changes again at its raised version, R-4 (new since the tag) changes again
        Corpus again = new Corpus(rows(new Entry("R-1", "2", H3), new Entry("R-2", "1", H1),
                new Entry("R-4", "1", H3)), List.of());
        assertEquals(again.entries(), RuleVersionRegister.reseat(again, release));

        Corpus unbumped = new Corpus(rows(new Entry("R-1", "1", H2), new Entry("R-2", "1", H1),
                new Entry("R-3", "1", H1)), List.of());
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> RuleVersionRegister.reseat(unbumped, release));
        assertTrue(e.getMessage().contains("R-1: the rule's logic changed since " + TAG),
                e.getMessage());

        Corpus lowered = new Corpus(rows(new Entry("R-1", "1", H2)), List.of());
        assertThrows(IllegalStateException.class,
                () -> RuleVersionRegister.reseat(lowered, released(new Entry("R-1", "2", H1))));

        // EG-D7 negative control: a version raised on a rule unchanged since the tag, per rule
        Corpus raisedUnchanged = new Corpus(rows(new Entry("R-1", "2", H1),
                new Entry("R-2", "1", H1), new Entry("R-3", "2", H1)), List.of());
        IllegalStateException raised = assertThrows(IllegalStateException.class,
                () -> RuleVersionRegister.reseat(raisedUnchanged, release));
        assertTrue(raised.getMessage().contains("(2 rule(s))"), raised.getMessage());
        assertTrue(raised.getMessage().contains("R-1: Core.Version raised"), raised.getMessage());
        assertTrue(raised.getMessage().contains("R-3: Core.Version raised"), raised.getMessage());

        // no release: everything is re-seated in place, an "unbumped" change included
        assertEquals(unbumped.entries(), RuleVersionRegister.reseat(unbumped, NO_RELEASE));

        Corpus unreadable = new Corpus(rows(new Entry("R-1", "1", H1)), List.of("R-9: broken"));
        assertThrows(IllegalStateException.class,
                () -> RuleVersionRegister.reseat(unreadable, NO_RELEASE));
    }

    // ---- finding the last release: a real git repository, offline -------------------------

    @TempDir
    Path tmp;

    /** Runs git in a test repository, isolated from the user's and the system's git config. */
    private static String git(Path aDir, String... aArgs) throws IOException, InterruptedException
    {
        List<String> cmd = new ArrayList<>(List.of("git", "-C", aDir.toString(), "-c",
                "user.name=t", "-c", "user.email=t@example.invalid", "-c", "commit.gpgsign=false",
                "-c", "tag.gpgsign=false", "-c", "init.defaultBranch=main"));
        cmd.addAll(List.of(aArgs));
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        pb.environment().putAll(isolatedGit(aDir));
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, p.waitFor(), () -> String.join(" ", aArgs) + ": " + out);
        return out;
    }


    /** The git environment of a test repository: no global/system config, no repo above it. */
    private static Map<String, String> isolatedGit(Path aDir)
    {
        return Map.of("GIT_CONFIG_GLOBAL", "/dev/null", "GIT_CONFIG_NOSYSTEM", "1",
                "GIT_CEILING_DIRECTORIES", aDir.toAbsolutePath().getParent().toString());
    }


    private static Baseline lastRelease(Path aModule)
    {
        return RuleVersionRegister.lastRelease(aModule, isolatedGit(aModule));
    }


    private static Path commitRegister(Path aRepo, Path aRelative, Entry... aEntries)
        throws IOException, InterruptedException
    {
        Path file = aRepo.resolve(aRelative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, RuleVersionRegister.render(rows(aEntries)), StandardCharsets.UTF_8);
        git(aRepo, "add", "-A");
        git(aRepo, "commit", "-q", "-m", "register");
        return file;
    }


    /**
     * The baseline is the newest RELEASE tag ({@code vN.N.N[.N]}, by version) merged into HEAD
     * whose tree carries the register — read from the tag, never from the worktree; a tag without
     * the register, a non-release tag and a tag off HEAD's history are passed over.
     */
    @Test
    void theLastReleaseIsTheNewestReleaseTagThatCarriesTheRegister()
        throws IOException, InterruptedException
    {
        Path repo = Files.createDirectories(tmp.resolve("corpus"));
        git(repo, "init", "-q");
        Files.createDirectories(repo.resolve("registers"));
        Files.writeString(repo.resolve("README.md"), "corpus\n");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "first");
        Baseline none = lastRelease(repo);
        assertNull(none.tag(), "no tag at all");
        assertEquals(Map.of(), none.rows());

        git(repo, "tag", "v0.1.0");
        Path register = Path.of("registers", RuleVersionRegister.FILE_NAME);
        commitRegister(repo, register, new Entry("R-1", "1", H1));
        Baseline beforeRegister = lastRelease(repo);
        assertNull(beforeRegister.tag(), "v0.1.0 predates the register: " + beforeRegister);
        assertTrue(beforeRegister.account().contains("v0.1.0"), beforeRegister.account());

        git(repo, "tag", "-a", "-m", "release", "v0.10.0"); // annotated, R-1 at H1
        commitRegister(repo, register, new Entry("R-1", "2", H2));
        git(repo, "tag", "v0.9.0"); // created later, older version: R-1 at "2"
        commitRegister(repo, register, new Entry("R-1", "3", H3));
        git(repo, "tag", "nightly"); // not a release tag
        git(repo, "checkout", "-q", "-b", "side");
        commitRegister(repo, register, new Entry("R-1", "4", H1));
        git(repo, "tag", "v1.0.0"); // not merged into main's HEAD
        git(repo, "checkout", "-q", "main");
        Files.writeString(repo.resolve(register), "garbage in the worktree\n");

        Baseline release = lastRelease(repo);
        assertEquals("v0.10.0", release.tag(), release.account());
        assertEquals(rows(new Entry("R-1", "1", H1)), release.rows());
        assertTrue(release.account().contains("v0.10.0"), release.account());
    }


    /** The twin keeps the register at its root; the tagged copy is read from the same place. */
    @Test
    void theTwinsRootRegisterIsReadFromTheTag() throws IOException, InterruptedException
    {
        Path repo = Files.createDirectories(tmp.resolve("twin"));
        git(repo, "init", "-q");
        commitRegister(repo, Path.of(RuleVersionRegister.FILE_NAME), new Entry("R-1", "2", H2));
        git(repo, "tag", "v0.7.1");
        assertEquals(rows(new Entry("R-1", "2", H2)), lastRelease(repo).rows());
    }


    /** A shallow clone cannot tell "no release" from "tags not fetched": it fails, loudly. */
    @Test
    void aShallowCloneFailsInsteadOfReadingAsNoRelease() throws IOException, InterruptedException
    {
        Path origin = Files.createDirectories(tmp.resolve("origin"));
        git(origin, "init", "-q");
        commitRegister(origin, Path.of("registers", RuleVersionRegister.FILE_NAME),
                new Entry("R-1", "1", H1));
        git(origin, "tag", "v0.1.0");
        commitRegister(origin, Path.of("registers", RuleVersionRegister.FILE_NAME),
                new Entry("R-1", "2", H2));
        Path shallow = tmp.resolve("shallow");
        git(tmp, "clone", "-q", "--depth", "1", "--no-tags", origin.toUri().toString(),
                shallow.toString());
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> lastRelease(shallow));
        assertTrue(e.getMessage().contains("shallow"), e.getMessage());
        assertTrue(e.getMessage().contains("fetch-depth: 0"), e.getMessage());
    }


    /** Outside a git checkout there is no way to know the release: fail, never "no release". */
    @Test
    void outsideAGitCheckoutItFails() throws IOException
    {
        Path plain = Files.createDirectories(tmp.resolve("plain"));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> lastRelease(plain));
        assertTrue(e.getMessage().contains("not a git checkout"), e.getMessage());
    }


    @Test
    void theRegisterRoundTripsAndIsReadStrictly()
    {
        SortedMap<String, Entry> m = rows(new Entry("B-1", "1", H1), new Entry("A-1", "12", H2));
        String text = RuleVersionRegister.render(m);
        assertEquals(RuleVersionRegister.HEADER + "\nA-1\t12\t" + H2 + "\nB-1\t1\t" + H1 + "\n",
                text);
        assertEquals(m, RuleVersionRegister.read(List.of(text.split("\n"))));

        for (List<String> bad : List.of(List.<String> of(), List.of("id\tversion"),
                List.of(RuleVersionRegister.HEADER, "B-1\t1\t" + H1, "A-1\t1\t" + H1),
                List.of(RuleVersionRegister.HEADER, "A-1\t1\t" + H1, "A-1\t2\t" + H1),
                List.of(RuleVersionRegister.HEADER, "A-1\t0\t" + H1),
                List.of(RuleVersionRegister.HEADER, "A-1\t\"1\"\t" + H1),
                List.of(RuleVersionRegister.HEADER, "A-1\t1\t" + H1.toUpperCase(Locale.ROOT)),
                List.of(RuleVersionRegister.HEADER, "A-1\t1\t" + H1 + "\textra"),
                List.of(RuleVersionRegister.HEADER, "")))
        {
            assertThrows(IllegalArgumentException.class, () -> RuleVersionRegister.read(bad),
                    () -> "accepted a malformed register: " + bad);
        }
    }


    private static List<Kind> kinds(List<Violation> aViolations)
    {
        return aViolations.stream().map(Violation::kind).toList();
    }

    // ---------------------------------------------------------------------------------------
    // The real corpus
    // ---------------------------------------------------------------------------------------


    /** The scan reads every family, every file, and finds nothing it cannot version. */
    @Test
    void theScanReachesTheWholeCheckCorpus() throws IOException
    {
        Corpus corpus = RuleVersionRegister.scan(MODULE);
        assertEquals(List.of(), corpus.problems(), "check files the register cannot version");
        long files;
        try (var walk = Files.walk(MODULE.resolve(RuleVersionRegister.CHECKS)))
        {
            files = walk.filter(p -> p.toString().endsWith(".yaml")).count();
        }
        assertEquals(files, corpus.entries().size(), "every check file is one register row");
        assertTrue(corpus.entries().size() >= MIN_RULES,
                () -> "the scan read " + corpus.entries().size() + " rules, floor " + MIN_RULES);
        Map<String, Long> perFamily = corpus.entries().keySet().stream()
                .collect(Collectors.groupingBy(id -> id.substring(0, id.indexOf('-')), TreeMap::new,
                        Collectors.counting()));
        assertEquals(FAMILIES, List.copyOf(perFamily.keySet()), "families reached: " + perFamily);
    }


    /**
     * Arming and the register travel together: armed ⇔ the register file exists. The path is the
     * {@code registers/} one here and the root one in the published twin.
     */
    @Test
    void armingAndRegisterAgree()
    {
        Path register = RuleVersionRegister.registerPath(MODULE);
        assertEquals(ARMED, Files.isRegularFile(register), () -> ARMED
                ? register + " is missing but the guard is armed — the register is never deleted"
                        + " to quiet the guard; re-seat it with " + RuleVersionRegister.REGEN
                : register + " exists but the guard is not armed — set ARMED in the commit that"
                        + " seeds the register");
    }


    /** ⭐ The guard. */
    @Test
    void corpusMatchesRegister() throws IOException
    {
        assumeTrue(ARMED, "RV-8 rule-version guard NOT ARMED: the register is seeded from the first"
                + " stable corpus at PACK L row V (after round R's S1 reset)");
        Corpus corpus = RuleVersionRegister.scan(MODULE);
        assertEquals(List.of(), corpus.problems(), "check files the register cannot version");
        SortedMap<String, Entry> register = RuleVersionRegister
                .read(RuleVersionRegister.registerPath(MODULE));
        assertTrue(register.size() >= MIN_RULES,
                () -> "the register holds " + register.size() + " rows, floor " + MIN_RULES);
        // the raise owed since the last release first: it is the actionable half
        Baseline release = RuleVersionRegister.lastRelease(MODULE);
        System.out.println("[rule-versions] release baseline: " + release.account());
        List<Violation> sinceRelease = RuleVersionRegister.compareToRelease(corpus.entries(),
                release);
        assertTrue(sinceRelease.isEmpty(),
                () -> sinceRelease.size() + " rule(s) changed against " + release.account()
                        + ":\n  " + sinceRelease.stream().map(Violation::message)
                                .collect(Collectors.joining("\n  ")));
        List<Violation> stale = RuleVersionRegister.compare(corpus.entries(), register);
        assertTrue(stale.isEmpty(), () -> stale.size() + " rule(s) disagree with "
                + RuleVersionRegister.registerPath(MODULE) + ":\n  "
                + stale.stream().map(Violation::message).collect(Collectors.joining("\n  ")));
    }
}
