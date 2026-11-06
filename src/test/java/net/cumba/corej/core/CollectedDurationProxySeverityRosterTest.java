package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * PACK L rule round R, item O-1035 (b) (owner, 2026-11-06), pinned at the round close (review-1
 * L3): the nine SDTM {@code --DUR} rules that report a collected duration beside complete start and
 * end dates read the IG's "used only if collected on the CRF and not derived" cell, which no record
 * decides (a duration collected beside collected dates is allowed). They were moved from ERROR to
 * WARNING, labelled <i>Possible Overreporting</i> (the Q125 precedent: a known over-report is
 * released at WARNING). Nothing else pins the move: a regenerated entry that loses either field
 * would change no scenario verdict.
 *
 * <p>
 * The roster is named rule by rule ({@link #ROSTER}), never counted: a count is blind to one rule
 * swapped for another. Each rule's top-level {@code Severity} and {@code Source.Severity} are
 * {@code Warning} and its {@code Executability} is {@code Partially Executable - Possible
 * Overreporting}. {@link #plantedControlsAreFlagged()} is the sensitivity arm.
 * </p>
 */
class CollectedDurationProxySeverityRosterTest
{

    private static final Path COREJ_CHECKS = Path.of("rules-src", "checks", "COREJ");

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    /** The O-1035 family: AE, then the per-domain twins, BE and HO (round R agenda G-FIX #5). */
    static final List<String> ROSTER = List.of("COREJ-SDTM-0087", "COREJ-SDTM-0405",
            "COREJ-SDTM-0490", "COREJ-SDTM-0570", "COREJ-SDTM-0929", "COREJ-SDTM-1023",
            "COREJ-SDTM-1100", "COREJ-SDTM-3705", "COREJ-SDTM-3718");

    static final String WARNING = "Warning";

    static final String OVERREPORTING = "Partially Executable - Possible Overreporting";

    /** The defect a rule document carries, or {@code null} when it is at the O-1035 (b) rung. */
    static String defectOf(Map<String, Object> aDoc)
    {
        StringBuilder sb = new StringBuilder();
        if (!WARNING.equals(aDoc.get("Severity")))
        {
            sb.append("Severity=").append(aDoc.get("Severity")).append(' ');
        }
        Object source = aDoc.get("Source");
        Object sourceSeverity = source instanceof Map<?, ?> m ? m.get("Severity") : null;
        if (!WARNING.equals(sourceSeverity))
        {
            sb.append("Source.Severity=").append(sourceSeverity).append(' ');
        }
        if (!OVERREPORTING.equals(aDoc.get("Executability")))
        {
            sb.append("Executability=").append(aDoc.get("Executability")).append(' ');
        }
        return sb.isEmpty() ? null : sb.toString().strip();
    }


    @Test
    @SuppressWarnings("unchecked")
    void theNineDurationRulesAreWarningsLabelledPossibleOverreporting() throws IOException
    {
        Map<String, String> defects = new TreeMap<>();
        for (String id : ROSTER)
        {
            Path p = COREJ_CHECKS.resolve(id + ".yaml");
            assertTrue(Files.isRegularFile(p), id + ": no rule file at " + p);
            Map<String, Object> doc = YAML.readValue(p.toFile(), Map.class);
            Object core = doc.get("Core");
            assertEquals(id, core instanceof Map<?, ?> c ? c.get("Id") : null, p + ": Core.Id");
            String d = defectOf(doc);
            if (d != null)
            {
                defects.put(id, d);
            }
        }
        assertEquals(Map.of(), defects, "O-1035 (b): the --DUR duration-proxy rules are WARNING,"
                + " labelled Possible Overreporting");
    }


    /** The sensitivity arm: each planted defect is flagged, and the conforming shape is not. */
    @Test
    void plantedControlsAreFlagged()
    {
        Map<String, Object> source = Map.of("Severity", WARNING);
        Map<String, Object> ok = Map.of("Severity", WARNING, "Executability", OVERREPORTING,
                "Source", source);
        assertEquals(null, defectOf(ok));
        assertNotNull(defectOf(
                Map.of("Severity", "Error", "Executability", OVERREPORTING, "Source", source)),
                "top-level ERROR: must be flagged");
        assertNotNull(defectOf(Map.of("Severity", WARNING, "Executability", OVERREPORTING, "Source",
                Map.of("Severity", "Error"))), "Source ERROR: must be flagged");
        assertNotNull(defectOf(
                Map.of("Severity", WARNING, "Executability", "Fully Executable", "Source", source)),
                "label lost: must be flagged");
        assertNotNull(defectOf(Map.of("Executability", OVERREPORTING, "Source", source)),
                "no Severity: must be flagged");
    }
}
