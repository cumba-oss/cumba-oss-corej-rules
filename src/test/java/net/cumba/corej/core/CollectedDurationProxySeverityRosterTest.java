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
 * The nine SDTM {@code --DUR} rules that report a collected duration beside complete start and end
 * dates, pinned rule by rule at their owner-ruled rung.
 *
 * <p>
 * History: PACK L rule round R, item O-1035 (b) (owner, 2026-11-06) released them as a declared
 * over-report at WARNING, labelled <i>Possible Overreporting</i>: they guessed "derived" from two
 * complete dates. ⚑ Superseded 2026-11-13 by catalog {@code Q601} (owner: <i>"a is agreed, it
 * matches the IG. severity ERROR and only on Derived is agreed as well."</i>; meta
 * PLAN-corej-coverage-four-families unit RS-K9F1, landed by U8 unit SDTM): the nine now read the
 * submitted Define-XML / VLM origin {@code Derived} beside {@code CDISC-CG0002}, at ERROR, Rule
 * version 2, labelled <i>Possible Underreporting</i> (a duration whose origin is not declared is
 * not judged). Nothing else pins the rung: a regenerated entry that loses either field would change
 * no scenario verdict.
 * </p>
 *
 * <p>
 * The roster is named rule by rule ({@link #ROSTER}), never counted: a count is blind to one rule
 * swapped for another. Each rule carries no top-level {@code Severity} (the generator writes ERROR
 * as the default), its {@code Source.Severity} is {@code Error} and its {@code Executability} is
 * {@code Partially Executable - Possible Underreporting}. {@link #plantedControlsAreFlagged()} is
 * the sensitivity arm.
 * </p>
 */
class CollectedDurationProxySeverityRosterTest
{

    private static final Path COREJ_CHECKS = Path.of("rules-src", "checks", "COREJ");

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    /**
     * The O-1035 / Q601 family: AE, then the per-domain twins, BE and HO (round R agenda G-FIX #5).
     */
    static final List<String> ROSTER = List.of("COREJ-SDTM-0087", "COREJ-SDTM-0405",
            "COREJ-SDTM-0490", "COREJ-SDTM-0570", "COREJ-SDTM-0929", "COREJ-SDTM-1023",
            "COREJ-SDTM-1100", "COREJ-SDTM-3705", "COREJ-SDTM-3718");

    static final String ERROR = "Error";

    static final String UNDERREPORTING = "Partially Executable - Possible Underreporting";

    /** The defect a rule document carries, or {@code null} when it is at the Q601 rung. */
    static String defectOf(Map<String, Object> aDoc)
    {
        StringBuilder sb = new StringBuilder();
        if (aDoc.get("Severity") != null)
        {
            sb.append("Severity=").append(aDoc.get("Severity")).append(' ');
        }
        Object source = aDoc.get("Source");
        Object sourceSeverity = source instanceof Map<?, ?> m ? m.get("Severity") : null;
        if (!ERROR.equals(sourceSeverity))
        {
            sb.append("Source.Severity=").append(sourceSeverity).append(' ');
        }
        if (!UNDERREPORTING.equals(aDoc.get("Executability")))
        {
            sb.append("Executability=").append(aDoc.get("Executability")).append(' ');
        }
        return sb.isEmpty() ? null : sb.toString().strip();
    }


    @Test
    @SuppressWarnings("unchecked")
    void theNineDurationRulesAreErrorsLabelledPossibleUnderreporting() throws IOException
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
        assertEquals(Map.of(), defects, "Q601: the --DUR origin rules are ERROR (no top-level"
                + " Severity), labelled Possible Underreporting");
    }


    /** The sensitivity arm: each planted defect is flagged, and the conforming shape is not. */
    @Test
    void plantedControlsAreFlagged()
    {
        Map<String, Object> source = Map.of("Severity", ERROR);
        Map<String, Object> ok = Map.of("Executability", UNDERREPORTING, "Source", source);
        assertEquals(null, defectOf(ok));
        assertNotNull(
                defectOf(Map.of("Severity", "Warning", "Executability", UNDERREPORTING, "Source",
                        source)),
                "top-level WARNING (the superseded O-1035 (b) rung): must be flagged");
        assertNotNull(defectOf(
                Map.of("Executability", UNDERREPORTING, "Source", Map.of("Severity", "Warning"))),
                "Source WARNING: must be flagged");
        assertNotNull(defectOf(Map.of("Executability",
                "Partially Executable - Possible Overreporting", "Source", source)),
                "the old Overreporting label: must be flagged");
        assertNotNull(defectOf(Map.of("Executability", "Fully Executable", "Source", source)),
                "label lost: must be flagged");
        assertNotNull(defectOf(Map.of("Executability", UNDERREPORTING)),
                "no Source.Severity: must be" + " flagged");
    }
}
