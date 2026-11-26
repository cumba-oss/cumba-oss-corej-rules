package net.cumba.corej.core.expr.convert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import net.cumba.corej.authoring.AssembledRule;
import net.cumba.corej.authoring.AuthoredRuleAssembler;
import net.cumba.corej.authoring.PackageStandardsMap;
import net.cumba.corej.authoring.RuleFamily;
import net.cumba.corej.core.CorpusPaths;
import net.cumba.corej.core.RulePackageLoader;
import net.cumba.corej.core.RulePackageManifest;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.core.model.StandardRef;
import org.junit.jupiter.api.Test;

/**
 * The editor's composition, proven against the gate's corpus ({@code PLAN-rule-authoring-api} phase
 * 1 gate (b), pre-go review M1): for <b>every</b> authored rule and <b>every</b> package it appears
 * in, {@link AuthoredRuleAssembler#assemble} over the rule's own two files and the package's
 * declared standards yields exactly the node the generated {@code target/rules/<package>.json}
 * holds under {@code rules.<id>} — compared as serialised text, so a key order the generator does
 * not write is a mismatch ({@link JsonNode#equals} ignores key order) — and the rule it loads
 * carries the same {@code loadError} and {@code loadWarning} as the gate's loaded rule.
 *
 * <p>
 * Why this is not redundant with the byte-identical regeneration: that gate runs the corpus loop
 * ({@code RuleStorageAssembler}); the editor never does. It calls {@code assemble} on one rule with
 * the files and the standards it resolved itself, and this test is what proves that single-rule
 * path composes the same bytes — the "one implementation, two consumers" claim measured on all
 * consumers.
 * </p>
 */
class AuthoredRuleCompositionTest
{

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * Per-family floors of rule×package entries compared, so a walk that silently loses one family
     * (its packages, its check directory) cannot pass on the others' count. Measured 2026-10-06
     * (CDISC 4847, FDA 4583, PMDA 3392, DRAFT 84) and rounded down; a family absent from the
     * manifest fails too.
     */
    // FDA 4_500 -> 4_400 on 2026-10-07 (PLAN-message-folded-corpus-alignment phase 2): the 17 FDA
    // R-4.11c sisters retired, 4 464 FDA rule x package entries measured (CDISC 4 809, PMDA 3 334,
    // DRAFT 83 stay above their floors).
    // DRAFT 80 -> 75 on 2026-10-17 (rule round 2026-10-15-b, catalog queue): five DRAFT rules
    // parked (DRAFT-900030 / 900031 / 900037 / 900038 / 900041), 78 DRAFT entries measured.
    // PMDA 3_300 -> 3_297 on 2026-10-17 (rule round 2026-10-15-b, lane cat-c): the catalog-queue
    // parks and version drops of PMDA-AD rules; 3 297 PMDA entries measured.
    // PMDA 3_297 -> 3_289 the same day (batch 9 #23, lane fix9): PMDA-AD1025 / AD1026 parked, four
    // ADaMIG packages each; 3 289 PMDA entries measured.
    // PMDA 3_288 -> 3_286 at the rule round 2026-10-15-b close (fold items 24 / 29): PMDA-AD0295B /
    // AD0296B leave the ADaMIG 1.1 package (batch 10 #41). 3 286 PMDA entries measured.
    // COREJ 2_500 added 2026-10-26 (meta PLAN-corej-family-landing §2.4, phase 1): the landed
    // COREJ family's rule×package entries over its five rules-corej-* packages, rounded down to
    // the hundred like the other families' floors.
    // COREJ 2_500 -> 4_600 on 2026-10-26 (meta PLAN-corej-send-family §4.3 "re-derive upward",
    // REVIEW-SEND L4): + the three rules-corej-sendig-* packages, 4 656 COREJ entries measured,
    // rounded down to the hundred - so the SEND unit vanishing from this walk reds the floor.
    // COREJ 4_600 -> 5_200 on 2026-10-26 (meta PLAN-corej-coverage-increment §4.3, phase 1, a
    // policy floor re-derived upward): + the 568 rule×package entries of the increment's 263
    // rules (4 656 + 568 = 5 224 measured), rounded down to the hundred.
    // Increment review fold (2026-10-26): +15 entries - COREJ-ADAM-0780..0785 (ADaMIG 1.2, 1.3),
    // 0786 / 0787 (1.3), COREJ-SDTM-2262's SDTMIG 3.3 leg - 5 239 measured; the floor stays.
    // COREJ 5_200 -> 5_300 on 2026-10-27 (meta PLAN-corej-named-gaps-increment phase 1, a policy
    // floor re-derived upward): + the 63 rule×package entries of the unit's 55 rules
    // (COREJ-ADAM-0800..0807 in ADaMIG 1.2 + 1.3, 0808..0854 in 1.3; 5 239 + 63 = 5 302 measured),
    // rounded down to the hundred.
    // PMDA 3_286 -> 3_281 (PACK K rule round 2026-11-01 G3.4): PMDA-SD2248-A parked, five SDTMIG
    // PMDA packages; the G3.1 / G3.2 version splits move none. 3 281 PMDA entries measured.
    // DRAFT 75 -> 69 (same round, G9.3): DRAFT-110004 drops its seven SENDIG bindings (SENDIG
    // defines no --DY / --STDY in Events / Interventions). 69 DRAFT entries measured.
    // COREJ 5_300 -> 5_200 (same round, G10.2): COREJ-SDTM-0029 / 0060 / 0077 withdrawn (-6
    // entries, 5 297 measured), rounded down to the hundred like the other floors.
    // COREJ 5_200 -> 6_100 on 2026-11-03 (meta PLAN-corej-sdtm-gap-increment phase B, a policy
    // floor re-derived upward): + the rule×package entries of the unit's 346 rules
    // (COREJ-SDTM-2500..3249 in SDTMIG 3.2 / 3.3 / 3.4, one per bound version), rounded down to
    // the hundred.
    // COREJ 6_100 -> 6_500 on 2026-11-04 (meta PLAN-corej-sdtm-thin-domain-increment phase B, a
    // policy floor re-derived upward): + the 421 rule×package entries of the unit's 200 rules
    // (COREJ-SDTM-3250..3743, one per bound SDTMIG version; after the landing fold), rounded
    // down to the hundred.
    // COREJ 6_500 -> 7_400 on 2026-11-04 (meta PLAN-corej-cdash-family phase B, a policy floor
    // re-derived upward): + the 855 rule×package entries of the unit's 336 COREJ-CDASH rules (one
    // per bound CDASHIG version: 2.1 248, 2.2 287, 2.3 320); 7 415 measured, rounded down to the
    // hundred.
    // COREJ 7_400 -> 11_500 on 2026-11-13 (meta PLAN-corej-coverage-four-families U8, after its
    // last landing unit, COV-D10: a policy floor re-derived upward): + the rule×package entries of
    // the plan's new and widened COREJ rules in its four new packages and the widened ones, rounded
    // down to the hundred.
    // COREJ 11_500 -> 8_000 on 2026-11-24 (meta PLAN-bugfix-corej-rule-per-domain-copies A3, lane
    // A3-FIN3; the floor's policy, measured after the merge): the A3 merge removes 1711 COREJ ids
    // into 369 survivors (R-4.33, Q607) - 8079 rule×package entries measured on the applied tree:
    // 7807 (the pre-merge tree without the removed ids, lane probe p1) + 272 the survivors' union
    // legs add (a survivor ships in every package a member shipped in), rounded down to the
    // hundred.
    private static final Map<String, Integer> MIN_PER_FAMILY = Map.of("CDISC", 4_800, "FDA", 4_400,
            "PMDA", 3_281, "DRAFT", 69, "COREJ", 8_000);

    @Test
    void everyRuleComposesToItsPackagedNodeInEveryPackage() throws IOException
    {
        Path srcDir = CorpusPaths.moduleDir().resolve("rules-src");
        Map<String, Path> checks = files(srcDir.resolve("checks"));
        Map<String, Path> docs = files(srcDir.resolve("docs"));
        PackageStandardsMap standards = PackageStandardsMap.load(CorpusPaths.moduleDir());
        RulePackageManifest manifest = RulePackageManifest.load(CorpusPaths.rules());

        int compared = 0;
        Map<String, Integer> perFamily = new TreeMap<>();
        List<String> mismatches = new ArrayList<>();
        for (RulePackageManifest.Entry e : manifest.packages())
        {
            JsonNode packaged = JSON.readTree(
                    Files.readString(CorpusPaths.rules(e.file()), StandardCharsets.UTF_8));
            Map<String, Rule> loaded = RulePackageLoader.load(CorpusPaths.rules(e.file()))
                    .getRules();
            List<StandardRef> declared = standards.forPackage(e.standard(), e.version());
            for (Map.Entry<String, JsonNode> entry : packaged.get("rules").properties())
            {
                String id = entry.getKey();
                Path check = checks.get(id);
                assertNotNull(check, id + " is packaged in " + e.file() + " but has no check file");
                assertEquals(e.family(), RuleFamily.of(id), "family of " + id);
                Path doc = docs.get(id);
                // the package's view (meta PLAN-bugfix-corej-rule-per-domain-copies 3.11): a leg's
                // own Scope is the rule's Scope in that leg's package, as RuleStorageAssembler
                // assembles it (MRG-A2: the rule's own view composed the default Scope into every
                // package of a merged survivor); byte-equal to the own view for a rule without one
                AssembledRule r = AuthoredRuleAssembler.assemble(
                        Files.readString(check, StandardCharsets.UTF_8),
                        doc == null ? null : Files.readString(doc, StandardCharsets.UTF_8),
                        declared,
                        new AuthoredRuleAssembler.StandardVersion(e.standard(), e.version()));
                String packagedText = JSON.writeValueAsString(entry.getValue());
                String editorText = JSON.writeValueAsString(r.packagedNode());
                if (!packagedText.equals(editorText))
                {
                    mismatches.add(e.file() + " " + id + ": packaged node differs");
                }
                Rule gate = loaded.get(id);
                Rule editor = r.rule();
                if (gate == null || editor == null)
                {
                    mismatches.add(e.file() + " " + id + ": loaded on one side only (gate="
                            + (gate != null) + ", editor=" + (editor != null) + ")");
                }
                else if (!String.valueOf(gate.getLoadError())
                        .equals(String.valueOf(editor.getLoadError())))
                {
                    mismatches.add(e.file() + " " + id + ": loadError differs\n  gate:   "
                            + gate.getLoadError() + "\n  editor: " + editor.getLoadError());
                }
                else if (!String.valueOf(gate.getLoadWarning())
                        .equals(String.valueOf(editor.getLoadWarning())))
                {
                    mismatches.add(e.file() + " " + id + ": loadWarning differs\n  gate:   "
                            + gate.getLoadWarning() + "\n  editor: " + editor.getLoadWarning());
                }
                compared++;
                perFamily.merge(e.family(), 1, Integer::sum);
            }
        }
        for (Map.Entry<String, Integer> floor : MIN_PER_FAMILY.entrySet())
        {
            int seen = perFamily.getOrDefault(floor.getKey(), 0);
            assertTrue(seen >= floor.getValue(),
                    floor.getKey() + ": compared " + seen + " rule×package entries, floor "
                            + floor.getValue() + " (all: " + perFamily + ")");
        }
        assertEquals(List.of(), mismatches, mismatches.size() + " mismatch(es) of " + compared);
    }


    /**
     * Sensitivity of the comparison itself: a check text mutated in one field must NOT compose to
     * the packaged node. (A comparison that cannot go red proves nothing.)
     */
    @Test
    void aMutatedCheckDoesNotCompose() throws IOException
    {
        Path srcDir = CorpusPaths.moduleDir().resolve("rules-src");
        Path check = files(srcDir.resolve("checks")).get("CDISC-CG0006");
        assertNotNull(check);
        String text = Files.readString(check, StandardCharsets.UTF_8);
        String mutated = text.replace("Executability: \"Fully Executable\"",
                "Executability: \"Partially Executable - Possible Overreporting\"");
        assertFalse(mutated.equals(text), "the mutation must land");
        RulePackageManifest manifest = RulePackageManifest.load(CorpusPaths.rules());
        RulePackageManifest.Entry pkg = manifest
                .packages().stream().filter(e -> "CDISC".equals(e.family())
                        && "SDTMIG".equals(e.standard()) && "3.4".equals(e.version()))
                .findFirst().orElseThrow();
        JsonNode packaged = JSON
                .readTree(Files.readString(CorpusPaths.rules(pkg.file()), StandardCharsets.UTF_8))
                .get("rules").get("CDISC-CG0006");
        AssembledRule r = AuthoredRuleAssembler.assemble(mutated, null, List.of());
        assertFalse(
                JSON.writeValueAsString(packaged).equals(JSON.writeValueAsString(r.packagedNode())),
                "a mutated Executability must differ");
    }


    /**
     * Sensitivity of the text comparison: the same members in another order are equal to
     * {@link JsonNode#equals} but not to the serialised-text comparison the main test runs.
     */
    @Test
    void aReorderedNodeIsAMismatch() throws IOException
    {
        RulePackageManifest manifest = RulePackageManifest.load(CorpusPaths.rules());
        RulePackageManifest.Entry pkg = manifest
                .packages().stream().filter(e -> "CDISC".equals(e.family())
                        && "SDTMIG".equals(e.standard()) && "3.4".equals(e.version()))
                .findFirst().orElseThrow();
        JsonNode packaged = JSON
                .readTree(Files.readString(CorpusPaths.rules(pkg.file()), StandardCharsets.UTF_8))
                .get("rules").get("CDISC-CG0006");
        List<String> names = new ArrayList<>();
        packaged.fieldNames().forEachRemaining(names::add);
        assertTrue(names.size() > 1, "premise: the node has members to reorder");
        ObjectNode reversed = JSON.createObjectNode();
        for (int i = names.size() - 1; i >= 0; i--)
        {
            reversed.set(names.get(i), packaged.get(names.get(i)));
        }
        assertEquals(packaged, reversed, "JsonNode.equals ignores the order");
        assertFalse(JSON.writeValueAsString(packaged).equals(JSON.writeValueAsString(reversed)),
                "the serialised text sees the order");
    }


    private static Map<String, Path> files(Path aDir) throws IOException
    {
        Map<String, Path> out = new HashMap<>();
        if (!Files.isDirectory(aDir))
        {
            return out;
        }
        try (Stream<Path> walk = Files.walk(aDir))
        {
            for (Path p : walk.filter(p -> p.toString().endsWith(".yaml")).toList())
            {
                String name = p.getFileName().toString();
                out.put(name.substring(0, name.length() - ".yaml".length()), p);
            }
        }
        return out;
    }
}
