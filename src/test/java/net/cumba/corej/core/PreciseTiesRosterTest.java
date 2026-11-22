package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * DT review M3 (PACK H fold; {@code PLAN-date-extreme-precision-tie}): the roster of the authored
 * bindings that carry {@code ties="precise"} — the copy checks, whose derivation copies the extreme
 * as precisely as it is known ({@code D130}) — and the ONE hull call beside them,
 * {@code CDISC-CG0143}'s earliest-record selector {@code $min_ic_hull_dsstdtc}, an ORDERING
 * question that keeps the default. A roster, not a count: a {@code ties="precise"} dropped from a
 * copy check reds here naming the binding (twelve of the twenty calls have no scenario that would
 * move), one added to an ordering binding reds here too, and so does a second hull call in a rule
 * that otherwise copies. A {@code ties=} anywhere else in a rule's executable text — its
 * {@code Check}, a {@code Match_Datasets} entry's {@code Filter}, any entry but {@code Bindings}
 * and the documentary ones — reds too (ENGINE FOLD LOW-4): the roster reads the bindings only, so a
 * tie mode authored inline would be invisible to it. Both corpora carry this test byte-identically.
 */
class PreciseTiesRosterTest
{

    /**
     * {@code (rule, binding)} → the number of {@code ties="precise"} in the binding's expression.
     */
    private static final Map<String, Integer> PRECISE = new TreeMap<>(
            Map.ofEntries(Map.entry("CDISC-CG0068 $min_ds_dsstdtc", 1),
                    Map.entry("CDISC-CG0143 $min_ic_dsstdtc", 1),
                    Map.entry("CDISC-CG0147 $max_ex_exstdtc", 1),
                    Map.entry("CDISC-CG0147 $max_ex_exendtc", 1),
                    Map.entry("CDISC-CG0148 $min_ex_exstdtc", 1),
                    Map.entry("CDISC-SEND-0305-A $min_ex_exstdtc", 1),
                    Map.entry("CDISC-SEND-0305-B $min_ex_exstdtc", 1),
                    Map.entry("CDISC-SEND-0305 $min_ex_exstdtc", 1),
                    Map.entry("CDISC-SEND-0305 $pool_min_exstdtc", 2),
                    Map.entry("CDISC-SEND-0305 $first_exstdtc", 1),
                    Map.entry("CDISC-SEND-0306-A $latest_exendtc", 1),
                    Map.entry("CDISC-SEND-0306-A $latest_exstdtc", 1),
                    Map.entry("CDISC-SEND-0306-B $latest_exendtc", 1),
                    Map.entry("CDISC-SEND-0306-B $latest_exstdtc", 1),
                    Map.entry("CDISC-SEND-0306 $latest_exendtc", 1),
                    Map.entry("CDISC-SEND-0306 $latest_exstdtc", 1),
                    Map.entry("CDISC-SEND-0306 $pool_latest_exendtc", 2),
                    Map.entry("CDISC-SEND-0306 $pool_latest_exstdtc", 2),
                    Map.entry("CDISC-SEND-0306 $last_exendtc", 1),
                    Map.entry("CDISC-SEND-0306 $last_exstdtc", 1),
                    // COREJ landing: the DM ports of CDISC-CG0148 / CG0147 (catalog DM.md,
                    // "kept the check and its bindings") carry the same precise ties.
                    Map.entry("COREJ-SDTM-1323 $min_ex_exstdtc", 1),
                    Map.entry("COREJ-SDTM-1324 $max_ex_exendtc", 1),
                    Map.entry("COREJ-SDTM-1324 $max_ex_exstdtc", 1),
                    // SEND COREJ unit (PLAN-corej-send-family phase 1, 2026-10-26): the EX
                    // reference-date ports of CDISC-SEND-0305 / 0306 (catalog send/DM.md
                    // Equivalences; first / earliest and last / latest dose bindings) carry the
                    // same precise ties.
                    Map.entry("COREJ-SEND-0609 $min_ex_exstdtc", 1),
                    Map.entry("COREJ-SEND-0610 $first_exstdtc", 1),
                    Map.entry("COREJ-SEND-0610 $min_ex_exstdtc", 1),
                    Map.entry("COREJ-SEND-0610 $pool_min_exstdtc", 2),
                    Map.entry("COREJ-SEND-0611 $max_ex_exendtc", 1),
                    Map.entry("COREJ-SEND-0611 $max_ex_exstdtc", 1),
                    Map.entry("COREJ-SEND-0612 $last_exendtc", 1),
                    Map.entry("COREJ-SEND-0612 $last_exstdtc", 1),
                    Map.entry("COREJ-SEND-0612 $max_ex_exendtc", 1),
                    Map.entry("COREJ-SEND-0612 $max_ex_exstdtc", 1),
                    Map.entry("COREJ-SEND-0612 $pool_max_exendtc", 2),
                    Map.entry("COREJ-SEND-0612 $pool_max_exstdtc", 2),
                    // W5-SEND-R B5 (landing 2026-11-22, FDA-SD1206 arm): 0611 / 0612 take the
                    // latest start of the EX records without a collected end, copied as precisely
                    // as the max / pool / last bindings beside them.
                    Map.entry("COREJ-SEND-0611 $open_ex_exstdtc", 1),
                    Map.entry("COREJ-SEND-0612 $open_ex_exstdtc", 1),
                    Map.entry("COREJ-SEND-0612 $pool_open_exstdtc", 2),
                    Map.entry("COREJ-SEND-0612 $last_open_exstdtc", 1),
                    // COREJ increment unit (PLAN-corej-coverage-increment phase 1, 2026-10-26):
                    // COREJ-SDTM-2199, the COREJ twin of CDISC-CG0143 (catalog sdtm/DM.md
                    // Equivalences: "the same check"), copies its precise first-consent date.
                    Map.entry("COREJ-SDTM-2199 $min_ic_dsstdtc", 1)));

    /**
     * The twenty calls the plan's §4.2 names, plus three since 2026-10-17 and three COREJ calls
     * since 2026-10-25 (the DM ports 1323 / 1324): the -B arms CDISC-SEND-0305-B / 0306-B copy
     * their -A siblings' bindings (owner batch 11 #42 (b) by precedent).
     */
    // 26 -> 41, SEND COREJ unit 2026-10-26: the 15 calls of COREJ-SEND-0609 - 0612 in the roster.
    // 41 -> 42, COREJ increment unit 2026-10-26: COREJ-SDTM-2199 $min_ic_dsstdtc (CG0143's twin).
    // 42 -> 47, W5-SEND-R B5 2026-11-22: the open-record bindings of 0611 / 0612 (1 + 1 + 2 + 1).
    private static final int EXPECTED_PRECISE_CALLS = 47; // 23 -> 26, COREJ landing 2026-10-25
                                                          // (1323 / 1324)

    /**
     * The date-extreme calls WITHOUT {@code ties=} in a rule that also carries a precise one:
     * CG0143's earliest-record selector keeps the hull (an ordering question, functions.md
     * {@code max_date} **Ties**).
     */
    // Renamed 2026-10-17 (rule round 2026-10-15-b, batch 5 #4): the selector now ranges over the
    // informed-consent records only (filter=DSDECOD), so $min_ds_dsstdtc became
    // $min_ic_hull_dsstdtc.
    // + COREJ-SDTM-2199 (COREJ increment unit, 2026-10-26): CG0143's COREJ twin keeps the same
    // hull selector beside its precise copy.
    private static final Map<String, Integer> HULL_BESIDE_PRECISE = Map
            .of("CDISC-CG0143 $min_ic_hull_dsstdtc", 1, "COREJ-SDTM-2199 $min_ic_hull_dsstdtc", 1);

    private static final Pattern EXTREME_CALL = Pattern
            .compile("\\b(?:min_date|max_date|earliest_date|latest_date)\\(");

    private static final Pattern PRECISE_TIES = Pattern.compile("ties=\"precise\"");

    /** Any tie mode, spelled with or without blanks around the {@code =}. */
    private static final Pattern ANY_TIES = Pattern.compile("\\bties\\s*=");

    /**
     * The top-level entries that hold prose or identity, never an expression — every other entry
     * but {@code Bindings} is scanned for an inline {@code ties=}.
     */
    private static final java.util.Set<String> DOCUMENTARY = java.util.Set.of("Core", "Description",
            "Executability", "ExecutabilityHint", "Outcome", "Source", "Source_Proposed",
            "Standards");

    @Test
    void everyPreciseTieIsOnTheRosterAndTheRosterIsComplete() throws IOException
    {
        Map<String, Integer> found = new TreeMap<>();
        Map<String, Integer> hullCallsBesidePrecise = new TreeMap<>();
        Map<String, Integer> tiesOutsideBindings = new TreeMap<>();
        int checksScanned = 0;
        List<Path> files;
        try (Stream<Path> walk = Files.walk(Path.of("rules-src", "checks")))
        {
            files = walk.filter(p -> p.toString().endsWith(".yaml")).sorted().toList();
        }
        assertTrue(files.size() > 500, "the authored corpus: " + files.size());
        Yaml yaml = new Yaml();
        for (Path file : files)
        {
            Map<String, Object> rule = yaml.load(Files.readString(file, StandardCharsets.UTF_8));
            String id = String.valueOf(((Map<?, ?>) rule.get("Core")).get("Id"));
            for (Map.Entry<String, Object> entry : rule.entrySet())
            {
                if (!"Bindings".equals(entry.getKey()) && !DOCUMENTARY.contains(entry.getKey()))
                {
                    int inline = count(ANY_TIES.matcher(String.valueOf(entry.getValue())));
                    if (inline > 0)
                    {
                        tiesOutsideBindings.merge(id + " " + entry.getKey(), inline, Integer::sum);
                    }
                    checksScanned += "Check".equals(entry.getKey()) ? 1 : 0;
                }
            }
            Object bindings = rule.get("Bindings");
            if (!(bindings instanceof List<?> list))
            {
                continue;
            }
            boolean anyPrecise = false;
            Map<String, Integer> hullCalls = new TreeMap<>();
            for (Object b : list)
            {
                Map<?, ?> binding = (Map<?, ?>) b;
                String name = String.valueOf(binding.get("name"));
                String expression = String.valueOf(binding.get("expression"));
                int precise = count(PRECISE_TIES.matcher(expression));
                int extremes = count(EXTREME_CALL.matcher(expression));
                if (precise > 0)
                {
                    found.put(id + " " + name, precise);
                    anyPrecise = true;
                }
                if (extremes > precise)
                {
                    hullCalls.put(id + " " + name, extremes - precise);
                }
            }
            if (anyPrecise)
            {
                hullCallsBesidePrecise.putAll(hullCalls);
            }
        }
        assertEquals(files.size(), checksScanned, "every rule's Check was scanned");
        assertEquals(Map.of(), tiesOutsideBindings,
                "a ties= outside Bindings (rule entry -> occurrences): the roster cannot see it");
        assertEquals(PRECISE, found, "the ties=\"precise\" roster (rule binding -> calls)");
        assertEquals(EXPECTED_PRECISE_CALLS,
                found.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(HULL_BESIDE_PRECISE, hullCallsBesidePrecise,
                "the hull calls in a rule that also copies precisely: CG0143's selector and its"
                        + " COREJ twin's");
    }


    private static int count(Matcher m)
    {
        int n = 0;
        while (m.find())
        {
            n++;
        }
        return n;
    }
}
