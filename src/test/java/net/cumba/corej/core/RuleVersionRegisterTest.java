package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
import net.cumba.corej.core.RuleVersionRegister.Corpus;
import net.cumba.corej.core.RuleVersionRegister.Entry;
import net.cumba.corej.core.RuleVersionRegister.Kind;
import net.cumba.corej.core.RuleVersionRegister.Violation;
import org.junit.jupiter.api.Test;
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
 * The red cases, each a self-test below on a fixture and, against the real corpus, a planted
 * control of the lane that built it: a changed rule at an unchanged version; a raised version the
 * register does not record; a raised version whose logic did not change (EG-D7,
 * {@code PLAN-corej-engine-coverage-gaps}); a lowered version; a rule missing from the register; a
 * register row whose rule is gone. An editorial edit (Description, Status, References, Source)
 * stays green.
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


    @Test
    void anUnchangedRulePasses()
    {
        assertEquals(List.of(), RuleVersionRegister.compare(rows(new Entry("R-1", "1", H1)),
                rows(new Entry("R-1", "1", H1))));
    }


    @Test
    void aChangedRuleAtTheSameVersionIsRedAndNamesTheRule()
    {
        List<Violation> v = RuleVersionRegister.compare(rows(new Entry("R-1", "2", H2)),
                rows(new Entry("R-1", "2", H1)));
        assertEquals(1, v.size());
        assertEquals(Kind.CHANGED_WITHOUT_BUMP, v.get(0).kind());
        assertTrue(v.get(0).message().startsWith("R-1: "), v.get(0).message());
        assertTrue(v.get(0).message().contains("raise Core.Version to \"3\""), v.get(0).message());
    }


    @Test
    void aRaisedVersionTheRegisterDoesNotRecordIsRed()
    {
        // a raise with a logic change: the register is re-seated with it
        List<Violation> v = RuleVersionRegister.compare(rows(new Entry("R-1", "2", H2)),
                rows(new Entry("R-1", "1", H1)));
        assertEquals(List.of(Kind.BUMP_NOT_REGISTERED), kinds(v));
        assertTrue(v.get(0).message().contains(RuleVersionRegister.REGEN), v.get(0).message());
    }


    /**
     * EG-D7: a raised {@code Core.Version} whose logic hash equals the register row's is its own
     * kind, not {@link Kind#BUMP_NOT_REGISTERED} — the data browser would flag a rule that did not
     * change as <i>RULE CHANGED</i>. The message names the rule and the version to restore.
     */
    @Test
    void aRaisedVersionAtAnEqualShaIsRaisedWithoutChange()
    {
        List<Violation> v = RuleVersionRegister.compare(rows(new Entry("R-1", "2", H1)),
                rows(new Entry("R-1", "1", H1)));
        assertEquals(List.of(Kind.RAISED_WITHOUT_CHANGE), kinds(v));
        assertTrue(v.get(0).message().startsWith("R-1: "), v.get(0).message());
        assertTrue(v.get(0).message().contains("restore \"1\""), v.get(0).message());
    }


    @Test
    void aLoweredVersionIsRed()
    {
        assertEquals(List.of(Kind.LOWERED), kinds(RuleVersionRegister
                .compare(rows(new Entry("R-1", "1", H1)), rows(new Entry("R-1", "2", H1)))));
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


    @Test
    void versionsCompareAsNumbersNotText()
    {
        // "10" > "9" numerically; as text it would read as lowered
        assertEquals(List.of(Kind.BUMP_NOT_REGISTERED), kinds(RuleVersionRegister
                .compare(rows(new Entry("R-1", "10", H2)), rows(new Entry("R-1", "9", H1)))));
    }


    /**
     * ⛔ The writer adopts a raise, a new rule and a deletion — and refuses an un-bumped change, a
     * lowered version and a raise with no logic change (EG-D7).
     */
    @Test
    void theWriterCannotLaunderAnUnbumpedChange()
    {
        SortedMap<String, Entry> register = rows(new Entry("R-1", "1", H1),
                new Entry("R-2", "1", H1), new Entry("R-3", "1", H1));
        Corpus adoptable = new Corpus(rows(new Entry("R-1", "2", H2), new Entry("R-2", "1", H1),
                new Entry("R-4", "1", H2)), List.of());
        assertEquals(adoptable.entries(), RuleVersionRegister.reseat(adoptable, register));

        Corpus unbumped = new Corpus(rows(new Entry("R-1", "1", H2), new Entry("R-2", "1", H1),
                new Entry("R-3", "1", H1)), List.of());
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> RuleVersionRegister.reseat(unbumped, register));
        assertTrue(e.getMessage().contains("R-1: the rule's logic changed"), e.getMessage());

        Corpus lowered = new Corpus(rows(new Entry("R-1", "1", H1), new Entry("R-2", "1", H1),
                new Entry("R-3", "1", H1)), List.of());
        assertThrows(IllegalStateException.class,
                () -> RuleVersionRegister.reseat(lowered, rows(new Entry("R-1", "2", H1),
                        new Entry("R-2", "1", H1), new Entry("R-3", "1", H1))));

        // EG-D7 negative control: a version raised on an unchanged rule is refused, named per rule
        Corpus raisedUnchanged = new Corpus(rows(new Entry("R-1", "2", H1),
                new Entry("R-2", "1", H1), new Entry("R-3", "2", H1)), List.of());
        IllegalStateException raised = assertThrows(IllegalStateException.class,
                () -> RuleVersionRegister.reseat(raisedUnchanged, register));
        assertTrue(raised.getMessage().contains("(2 rule(s))"), raised.getMessage());
        assertTrue(raised.getMessage().contains("R-1: Core.Version raised"), raised.getMessage());
        assertTrue(raised.getMessage().contains("R-3: Core.Version raised"), raised.getMessage());
        assertEquals(List.of(Kind.RAISED_WITHOUT_CHANGE, Kind.RAISED_WITHOUT_CHANGE),
                kinds(RuleVersionRegister.compare(raisedUnchanged.entries(), register)));

        Corpus unreadable = new Corpus(rows(new Entry("R-1", "1", H1)), List.of("R-9: broken"));
        assertThrows(IllegalStateException.class,
                () -> RuleVersionRegister.reseat(unreadable, Map.of()));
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
        List<Violation> violations = RuleVersionRegister.compare(corpus.entries(), register);
        assertTrue(violations.isEmpty(), () -> violations.size() + " rule(s) disagree with "
                + RuleVersionRegister.registerPath(MODULE) + ":\n  "
                + violations.stream().map(Violation::message).collect(Collectors.joining("\n  ")));
    }
}
