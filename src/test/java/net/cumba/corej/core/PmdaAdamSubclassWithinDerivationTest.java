package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Ties every executable PMDA ADaM rule's {@code Scope.Subclasses.Within} to the structures its
 * {@code Source.Domains} row names (EG-SCOPE-01, {@code PLAN-corej-engine-pack-l-gaps} §3.9, EP-Q3
 * (a), owner 2026-11-07). A row naming {@code ADAE} beside another structure, and no other
 * occurrence token ({@code OCCDS}, {@code MDOCCDS}), asks for the ADVERSE EVENT occurrence dataset
 * and the other structures whole: its rule carries exactly {@code Subclasses {Include: [ADVERSE
 * EVENT], Within: [OCCURRENCE DATA STRUCTURE]}}. Conversely no rule whose row does not ask for it
 * carries a {@code Within}. A row naming {@code ADAE} alone asks for the subclass everywhere:
 * {@code Subclasses {Include: [ADVERSE EVENT]}}, no {@code Within}.
 *
 * <p>
 * ⚠ The sibling {@link PmdaAdamStructureExcludeDerivationTest} reads {@code Data_Structures} only,
 * so it would neither red on a dropped {@code Within} nor on a stray one; this test is the guard
 * for the subclass block. A rule parked {@code Not Executable} is outside the population: the
 * loader parks it before any other pass (Fix #159), so its scope moves no verdict (§3.9, the six
 * parked base rules of group B, decided). A row naming {@code ADAE} beside {@code MDOCCDS} but not
 * {@code OCCDS} cannot be written with {@code Within} (the medical-device occurrence dataset IS an
 * occurrence dataset), so the derivation refuses it by name rather than guess; no row has that
 * shape today.
 * </p>
 */
class PmdaAdamSubclassWithinDerivationTest
{

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private static final Pattern SEPARATOR = Pattern.compile("[,;]");

    private static final String AE = "ADVERSE EVENT";

    private static final String OCCDS = "OCCURRENCE DATA STRUCTURE";

    /** The PMDA row tokens that name a structure (the sibling test's map, keys only). */
    private static final Set<String> STRUCTURE_TOKENS = Set.of("ADSL", "ADDL", "BDS", "ADNCA",
            "MDBDS", "OCCDS", "ADAE", "MDOCCDS", "ADAMOTHER");

    /** What a row asks of the subclass block. */
    enum Expected
    {
        /** {@code Include: [ADVERSE EVENT], Within: [OCCURRENCE DATA STRUCTURE]}. */
        AE_WITHIN_OCCDS,
        /** {@code Include: [ADVERSE EVENT]}, no {@code Within}. */
        AE_ONLY,
        /** No {@code Within}; the rest of the block is not this test's. */
        NO_WITHIN
    }

    /**
     * What the row asks of the subclass block.
     *
     * @param aSourceDomains
     *            the rule's {@code Source.Domains}
     * @return the expectation
     * @throws IllegalArgumentException
     *             for a row the {@code Within} key cannot express
     */
    static Expected derive(String aSourceDomains)
    {
        Set<String> tokens = new LinkedHashSet<>();
        for (String raw : SEPARATOR.splitAsStream(aSourceDomains == null ? "" : aSourceDomains)
                .toList())
        {
            String token = raw.strip();
            if (!token.isEmpty())
            {
                tokens.add(token);
            }
        }
        if (!tokens.contains("ADAE") || tokens.contains("OCCDS")
                || !STRUCTURE_TOKENS.containsAll(tokens))
        {
            return Expected.NO_WITHIN;
        }
        if (tokens.contains("MDOCCDS"))
        {
            throw new IllegalArgumentException("row [" + aSourceDomains + "] names ADAE and"
                    + " MDOCCDS without OCCDS: Within cannot express it (an MD occurrence dataset"
                    + " is an occurrence dataset) - decide this row's scope");
        }
        return tokens.size() == 1 ? Expected.AE_ONLY : Expected.AE_WITHIN_OCCDS;
    }


    /** Whether the node is a list of exactly these strings. */
    private static boolean isExactly(JsonNode aNode, String... aValues)
    {
        if (!aNode.isArray() || aNode.size() != aValues.length)
        {
            return false;
        }
        for (int i = 0; i < aValues.length; i++)
        {
            if (!aValues[i].equals(aNode.get(i).asText()))
            {
                return false;
            }
        }
        return true;
    }


    /**
     * Whether the rule is an executable PMDA ADaM rule.
     *
     * @param aRule
     *            the rule
     * @return {@code true} when in the population
     */
    static boolean inPopulation(JsonNode aRule)
    {
        boolean adam = false;
        for (JsonNode org : aRule.path("Standards"))
        {
            for (JsonNode standard : org.path("Standards"))
            {
                adam |= standard.path("Name").asText().startsWith("ADaM");
            }
        }
        return adam && !"Not Executable".equals(aRule.path("Executability").asText());
    }


    /**
     * The mismatch message for one rule, or {@code null} when its subclass block agrees with its
     * row.
     *
     * @param aRule
     *            the rule
     * @return the message, or {@code null}
     */
    static String mismatch(JsonNode aRule)
    {
        String row = aRule.path("Source").path("Domains").asText(null);
        JsonNode subclasses = aRule.path("Scope").path("Subclasses");
        boolean noExclude = subclasses.path("Exclude").isMissingNode();
        boolean noWithin = subclasses.path("Within").isMissingNode();
        Expected expected = derive(row);
        boolean agrees = switch (expected)
        {
        case AE_WITHIN_OCCDS -> isExactly(subclasses.path("Include"), AE) && noExclude
                && isExactly(subclasses.path("Within"), OCCDS);
        case AE_ONLY -> isExactly(subclasses.path("Include"), AE) && noExclude && noWithin;
        case NO_WITHIN -> noWithin;
        };
        return agrees ? null
                : aRule.path("Core").path("Id").asText() + ": Source.Domains [" + row + "] asks "
                        + expected + " but Scope.Subclasses is " + subclasses;
    }


    @Test
    void everyExecutablePmdaAdamRulesSubclassBlockFollowsItsRow() throws IOException
    {
        Path dir = CorpusPaths.moduleDir().resolve("rules-src/checks/PMDA");
        List<String> mismatches = new ArrayList<>();
        int population = 0;
        int withinRules = 0;
        int aeOnlyRules = 0;
        try (Stream<Path> files = Files.list(dir))
        {
            for (Path file : files.filter(f -> f.toString().endsWith(".yaml")).sorted().toList())
            {
                JsonNode rule = YAML.readTree(file.toFile());
                if (!inPopulation(rule))
                {
                    continue;
                }
                // A PMDA rule is one sheet row with one Scope (MD-1: publisher families never
                // merge), so this derivation reads the rule's Scope only — and refuses a
                // per-version
                // (leg) Scope loudly rather than reading its default (meta
                // PLAN-bugfix-corej-rule-per-domain-copies 3.11).
                LegScopes.refuse(rule, "PmdaAdamSubclassWithinDerivationTest");
                population++;
                Expected expected = derive(rule.path("Source").path("Domains").asText(null));
                withinRules += expected == Expected.AE_WITHIN_OCCDS ? 1 : 0;
                aeOnlyRules += expected == Expected.AE_ONLY ? 1 : 0;
                String message = mismatch(rule);
                if (message != null)
                {
                    mismatches.add(message);
                }
            }
        }
        assertTrue(population > 0, "no executable PMDA ADaM rule under " + dir);
        assertTrue(withinRules > 0, "no executable PMDA ADaM rule's row names ADAE beside another"
                + " structure under " + dir + ": the population this test guards is gone");
        assertTrue(aeOnlyRules > 0, "no executable PMDA ADaM rule's row names ADAE alone under "
                + dir + ": the AE-only population is gone");
        assertEquals(List.of(), mismatches, mismatches.size() + " rule(s) disagree with their row");
    }


    @Test
    void theDerivationSeesEveryShape() throws IOException
    {
        assertEquals(Expected.AE_WITHIN_OCCDS, derive("ADSL, BDS, ADAE, ADAMOTHER"));
        assertEquals(Expected.AE_WITHIN_OCCDS, derive("ADAE, ADAMOTHER"));
        assertEquals(Expected.AE_ONLY, derive("ADAE"));
        assertEquals(Expected.NO_WITHIN, derive("OCCDS, ADAE, MDOCCDS, ADAMOTHER"));
        assertEquals(Expected.NO_WITHIN, derive("BDS, ADAMOTHER"));
        assertEquals(Expected.NO_WITHIN, derive("ADAE, GLOBAL"));
        assertEquals(Expected.NO_WITHIN, derive(null));
        assertThrows(IllegalArgumentException.class, () -> derive("ADAE, MDOCCDS, ADSL"));

        JsonNode agreeing = YAML.readTree("""
                Core: {Id: PLANTED-1}
                Executability: Fully Executable
                Scope:
                  Domains: {Include: [ALL]}
                  Subclasses:
                    Include: [ADVERSE EVENT]
                    Within: [OCCURRENCE DATA STRUCTURE]
                Source: {Domains: "ADSL, BDS, ADAE, ADAMOTHER"}
                Standards: [{Organization: PMDA, Standards: [{Name: ADaMIG, Version: "1.1"}]}]
                """);
        assertTrue(inPopulation(agreeing));
        assertNull(mismatch(agreeing));

        JsonNode withinRemoved = YAML.readTree("""
                Core: {Id: PLANTED-2}
                Executability: Fully Executable
                Scope:
                  Domains: {Include: [ALL]}
                  Subclasses:
                    Include: [ADVERSE EVENT]
                Source: {Domains: "ADSL, BDS, ADAE, ADAMOTHER"}
                Standards: [{Organization: PMDA, Standards: [{Name: ADaMIG, Version: "1.1"}]}]
                """);
        assertNotNull(mismatch(withinRemoved), "a removed Within must be reported");

        JsonNode blockRemoved = YAML.readTree("""
                Core: {Id: PLANTED-3}
                Executability: Fully Executable
                Scope:
                  Domains: {Include: [ALL]}
                Source: {Domains: "ADAE, ADAMOTHER"}
                Standards: [{Organization: PMDA, Standards: [{Name: ADaMIG, Version: "1.1"}]}]
                """);
        assertNotNull(mismatch(blockRemoved), "a missing subclass block must be reported");

        JsonNode strayWithin = YAML.readTree("""
                Core: {Id: PLANTED-4}
                Executability: Fully Executable
                Scope:
                  Domains: {Include: [ALL]}
                  Subclasses:
                    Include: [ADVERSE EVENT]
                    Within: [OCCURRENCE DATA STRUCTURE]
                Source: {Domains: "BDS, ADAMOTHER"}
                Standards: [{Organization: PMDA, Standards: [{Name: ADaMIG, Version: "1.1"}]}]
                """);
        assertNotNull(mismatch(strayWithin), "a Within on a row without ADAE must be reported");

        JsonNode withinOnAeAlone = YAML.readTree("""
                Core: {Id: PLANTED-5}
                Executability: Fully Executable
                Scope:
                  Data_Structures: {Include: [OCCURRENCE DATA STRUCTURE]}
                  Subclasses:
                    Include: [ADVERSE EVENT]
                    Within: [OCCURRENCE DATA STRUCTURE]
                Source: {Domains: "ADAE"}
                Standards: [{Organization: PMDA, Standards: [{Name: ADaMIG, Version: "1.1"}]}]
                """);
        assertNotNull(mismatch(withinOnAeAlone), "an ADAE-alone row takes no Within");

        JsonNode parked = YAML.readTree("""
                Core: {Id: PLANTED-6}
                Executability: Not Executable
                Scope:
                  Data_Structures: {Include: [OCCURRENCE DATA STRUCTURE]}
                Source: {Domains: "ADAE, ADAMOTHER"}
                Standards: [{Organization: PMDA, Standards: [{Name: ADaMIG, Version: "1.0"}]}]
                """);
        assertFalse(inPopulation(parked), "a parked rule is outside the population");
    }
}
