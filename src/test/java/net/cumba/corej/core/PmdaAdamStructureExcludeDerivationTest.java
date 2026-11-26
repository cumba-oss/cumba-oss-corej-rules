package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Ties every PMDA ADaM rule's {@code Scope.Data_Structures.Exclude} to the structures its
 * {@code Source.Domains} row names (owner ruling 2026-11-07, the PMDA ADaM rules scoped to every
 * domain). A PMDA row lists the ADaM structures the rule applies to; a rule authored with
 * {@code Domains.Include [ALL]} reaches every dataset, so it excludes exactly the structures its
 * row does not name. The list is derived, never chosen: this test recomputes it from the row and
 * compares, so a dropped, added or reordered entry, or a row edited without its list, reds here.
 *
 * <p>
 * The PMDA token map: {@code ADSL} → {@code SUBJECT LEVEL ANALYSIS DATASET}; {@code ADDL} →
 * {@code DEVICE LEVEL ANALYSIS DATASET}; {@code BDS} / {@code ADNCA} / {@code MDBDS} →
 * {@code BASIC DATA STRUCTURE}; {@code OCCDS} / {@code ADAE} / {@code MDOCCDS} →
 * {@code OCCURRENCE DATA STRUCTURE}; {@code ADAMOTHER} → {@code ADAM OTHER}, which also covers
 * {@code REFERENCE DATA STRUCTURE}: PMDA's vocabulary has no reference class, so a row naming
 * ADAMOTHER covers a reference dataset. {@code ADAM OTHER} itself is never excluded. A medical
 * device specialisation is covered by its base (the engine's is-a), so it is never listed.
 * </p>
 *
 * <p>
 * A row holding a token outside the map ({@code ALL}, {@code GLOBAL}, {@code UNRECOGNIZED}) names
 * no structure set, so its rule carries no {@code Data_Structures.Exclude}. The derivation itself
 * is checked on planted rows on every build, so a derivation that stops seeing an entry reds before
 * the corpus can hide it.
 * </p>
 */
class PmdaAdamStructureExcludeDerivationTest
{

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    /** A PMDA row separates its tokens with commas (a few with semicolons). */
    private static final Pattern SEPARATOR = Pattern.compile("[,;]");

    /** The excludable structures, in the order the lists are written. */
    private static final List<String> EXCLUDABLE = List.of("SUBJECT LEVEL ANALYSIS DATASET",
            "BASIC DATA STRUCTURE", "OCCURRENCE DATA STRUCTURE", "DEVICE LEVEL ANALYSIS DATASET",
            "REFERENCE DATA STRUCTURE");

    /** PMDA row token → the structures it covers. */
    private static final Map<String, List<String>> TOKENS = Map.of("ADSL",
            List.of("SUBJECT LEVEL ANALYSIS DATASET"), "ADDL",
            List.of("DEVICE LEVEL ANALYSIS DATASET"), "BDS", List.of("BASIC DATA STRUCTURE"),
            "ADNCA", List.of("BASIC DATA STRUCTURE"), "MDBDS", List.of("BASIC DATA STRUCTURE"),
            "OCCDS", List.of("OCCURRENCE DATA STRUCTURE"), "ADAE",
            List.of("OCCURRENCE DATA STRUCTURE"), "MDOCCDS", List.of("OCCURRENCE DATA STRUCTURE"),
            "ADAMOTHER", List.of("ADAM OTHER", "REFERENCE DATA STRUCTURE"));

    /**
     * The Exclude list a PMDA row implies, or {@code null} when the row names no structure set.
     *
     * @param aSourceDomains
     *            the rule's {@code Source.Domains}
     * @return the derived list (possibly empty), or {@code null}
     */
    static List<String> derive(String aSourceDomains)
    {
        Set<String> covered = new LinkedHashSet<>();
        int tokens = 0;
        for (String raw : SEPARATOR.splitAsStream(aSourceDomains == null ? "" : aSourceDomains)
                .toList())
        {
            String token = raw.strip();
            if (token.isEmpty())
            {
                continue;
            }
            List<String> structures = TOKENS.get(token);
            if (structures == null)
            {
                return null;
            }
            covered.addAll(structures);
            tokens++;
        }
        if (tokens == 0)
        {
            return null;
        }
        List<String> exclude = new ArrayList<>();
        for (String structure : EXCLUDABLE)
        {
            if (!covered.contains(structure))
            {
                exclude.add(structure);
            }
        }
        return exclude;
    }


    /**
     * The authored {@code Data_Structures.Exclude}, or {@code null} when absent.
     *
     * @param aRule
     *            the rule
     * @return the list, or {@code null}
     */
    static List<String> authoredExclude(JsonNode aRule)
    {
        JsonNode exclude = aRule.path("Scope").path("Data_Structures").path("Exclude");
        if (!exclude.isArray())
        {
            return null;
        }
        List<String> out = new ArrayList<>();
        exclude.forEach(n -> out.add(n.asText()));
        return out;
    }


    /**
     * Whether the rule is a PMDA ADaM rule scoped to every domain.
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
        boolean all = false;
        for (JsonNode domain : aRule.path("Scope").path("Domains").path("Include"))
        {
            all |= "ALL".equals(domain.asText());
        }
        return adam && all;
    }


    /**
     * The mismatch message for one rule, or {@code null} when it agrees with its row.
     *
     * @param aRule
     *            the rule
     * @return the message, or {@code null}
     */
    static String mismatch(JsonNode aRule)
    {
        String row = aRule.path("Source").path("Domains").asText(null);
        List<String> expected = derive(row);
        List<String> actual = authoredExclude(aRule);
        boolean agrees = (expected == null || expected.isEmpty())
                ? (actual == null || actual.isEmpty())
                : expected.equals(actual);
        return agrees ? null
                : aRule.path("Core").path("Id").asText() + ": Source.Domains [" + row
                        + "] implies Data_Structures.Exclude " + expected + " but the rule has "
                        + actual;
    }


    @Test
    void everyPmdaAdamAllDomainRuleExcludesExactlyWhatItsRowDoesNotName() throws IOException
    {
        Path dir = CorpusPaths.moduleDir().resolve("rules-src/checks/PMDA");
        List<String> mismatches = new ArrayList<>();
        int population = 0;
        int withExclude = 0;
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
                LegScopes.refuse(rule, "PmdaAdamStructureExcludeDerivationTest");
                population++;
                if (authoredExclude(rule) != null)
                {
                    withExclude++;
                }
                String message = mismatch(rule);
                if (message != null)
                {
                    mismatches.add(message);
                }
            }
        }
        assertTrue(population > 0, "no PMDA ADaM rule scoped to every domain under " + dir);
        assertTrue(withExclude > 0, "no PMDA ADaM rule carries a Data_Structures.Exclude under "
                + dir + ": the population this test guards is gone");
        assertEquals(List.of(), mismatches, mismatches.size() + " rule(s) disagree with their row");
    }


    @Test
    void theDerivationSeesEveryEntry() throws IOException
    {
        assertEquals(List.of("SUBJECT LEVEL ANALYSIS DATASET", "DEVICE LEVEL ANALYSIS DATASET"),
                derive("BDS, OCCDS, ADAMOTHER"));
        assertEquals(
                List.of("BASIC DATA STRUCTURE", "OCCURRENCE DATA STRUCTURE",
                        "DEVICE LEVEL ANALYSIS DATASET", "REFERENCE DATA STRUCTURE"),
                derive("ADSL"));
        assertEquals(List.of(),
                derive("ADSL, ADDL, BDS, ADNCA, MDBDS, OCCDS, ADAE, MDOCCDS, ADAMOTHER"));
        assertNull(derive("ALL"));
        assertNull(derive("ADSL, GLOBAL"));

        JsonNode agreeing = YAML.readTree("""
                Core: {Id: PLANTED-1}
                Scope:
                  Domains: {Include: [ALL]}
                  Data_Structures:
                    Exclude: [SUBJECT LEVEL ANALYSIS DATASET, DEVICE LEVEL ANALYSIS DATASET]
                Source: {Domains: "BDS, OCCDS, ADAMOTHER"}
                Standards: [{Organization: PMDA, Standards: [{Name: ADaMIG, Version: "1.1"}]}]
                """);
        assertTrue(inPopulation(agreeing));
        assertNull(mismatch(agreeing));

        JsonNode dropped = YAML.readTree("""
                Core: {Id: PLANTED-2}
                Scope:
                  Domains: {Include: [ALL]}
                  Data_Structures:
                    Exclude: [SUBJECT LEVEL ANALYSIS DATASET]
                Source: {Domains: "BDS, OCCDS, ADAMOTHER"}
                Standards: [{Organization: PMDA, Standards: [{Name: ADaMIG, Version: "1.1"}]}]
                """);
        assertNotNull(mismatch(dropped), "a dropped entry must be reported");

        JsonNode missing = YAML.readTree("""
                Core: {Id: PLANTED-3}
                Scope:
                  Domains: {Include: [ALL]}
                Source: {Domains: "ADSL, ADAMOTHER"}
                Standards: [{Organization: PMDA, Standards: [{Name: ADaMIG, Version: "1.1"}]}]
                """);
        assertNotNull(mismatch(missing), "a missing list must be reported");

        JsonNode unmapped = YAML.readTree("""
                Core: {Id: PLANTED-4}
                Scope:
                  Domains: {Include: [ALL]}
                  Data_Structures:
                    Exclude: [BASIC DATA STRUCTURE]
                Source: {Domains: "ALL"}
                Standards: [{Organization: PMDA, Standards: [{Name: ADaMIG, Version: "1.1"}]}]
                """);
        assertNotNull(mismatch(unmapped),
                "a list on a row naming no structure set must be reported");
    }
}
