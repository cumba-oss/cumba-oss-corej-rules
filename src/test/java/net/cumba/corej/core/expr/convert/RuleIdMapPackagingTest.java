package net.cumba.corej.core.expr.convert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.cumba.corej.core.RuleIdMap;
import net.cumba.corej.core.RulePackageLoader;
import net.cumba.corej.core.RulePackageManifest;
import net.cumba.corej.core.model.RuleIdMapRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link RuleIdMapPackaging}: the register {@code merged-rule-ids.tsv} written into the generated
 * packages and {@code packages.json} ({@code PLAN-bugfix-corej-rule-per-domain-copies} 3.9) — only
 * its rows after the id-map baseline (owner 2026-11-24: no mapping until the first release after
 * the id freeze; the record kept, not shipped), and never a {@code ruleIndex}. The corpus-wide
 * drift arm is {@code PerDomainCopyCensusTest#theMapRegisterIsConsistent}; this class pins what the
 * real register does not hold yet (a baseline placed, a chain, a package without a survivor) and
 * that the engine reads what is written.
 */
class RuleIdMapPackagingTest
{

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String HEADER = "old_id\tsurvivor_id\tfamily\told_scope\told_legs\tset_key"
            + "\tround\tclass\n";

    private static final String MANIFEST = "{\n  \"license\" : { },\n  \"generatedFrom\" : \"rules-src\",\n"
            + "  \"packages\" : [ ]\n}\n";

    private static Path register(Path aDir, String... someRows) throws IOException
    {
        Path p = aDir.resolve("merged-rule-ids.tsv");
        Files.writeString(p, HEADER + String.join("\n", someRows) + "\n", StandardCharsets.UTF_8);
        return p;
    }


    /** The marker: its header, a {@code baseline} row and one {@code unshipped} row per id. */
    private static Path baseline(Path aDir, String aValue, String... someUnshipped)
        throws IOException
    {
        StringBuilder text = new StringBuilder("# a comment\nkey\tvalue\nbaseline\t");
        text.append(aValue).append('\n');
        for (String id : someUnshipped)
        {
            text.append("unshipped\t").append(id).append('\n');
        }
        return marker(aDir, text.toString());
    }


    private static Path marker(Path aDir, String aText) throws IOException
    {
        Path p = aDir.resolve("merged-rule-ids-baseline.tsv");
        Files.writeString(p, aText, StandardCharsets.UTF_8);
        return p;
    }


    private static String row(String anOld, String aSurvivor, String aDomain)
    {
        return anOld + "\t" + aSurvivor + "\tT\t{\"Domains\":{\"Include\":[\"" + aDomain
                + "\"]}}\tSDTMIG 3.4\tT:" + aSurvivor + "\tr\tUNION";
    }


    private static String pkg(String... someIds)
    {
        StringBuilder rules = new StringBuilder();
        for (String id : someIds)
        {
            rules.append(rules.isEmpty() ? "" : ",").append("\"").append(id)
                    .append("\":{\"Core\":{\"Id\":\"").append(id).append("\"}}");
        }
        return "{\"rules\":{" + rules + "},\"standards\":[]}";
    }


    /**
     * Before the baseline release ({@code baseline none}, the state of the corpus today) the record
     * is read whole and NOTHING ships: no package key, the manifest untouched byte for byte, no
     * {@code ruleIndex}.
     */
    @Test
    void beforeTheBaselineNoRowShips(@TempDir Path aDir) throws IOException
    {
        RuleIdMapPackaging map = RuleIdMapPackaging.load(
                register(aDir, row("T-0002", "T-0001", "CL"), row("T-0003", "T-0001", "BW")),
                baseline(aDir, RuleIdMapPackaging.NO_BASELINE));
        assertTrue(map.isEmpty(), "no row ships before the baseline");
        assertEquals(List.of(), map.oldIds());
        assertEquals(List.of("T-0002", "T-0003"), map.recordedIds(), "the record is read whole");
        assertNull(map.row("T-0002"), "an unshipped row is not handed out");
        JsonNode survivor = JSON.readTree(pkg("T-0001"));
        assertSame(survivor, map.addTo(survivor), "the survivor's package gets no ruleIdMap");
        Path manifest = aDir.resolve(RulePackageManifest.FILE_NAME);
        Files.writeString(manifest, MANIFEST, StandardCharsets.UTF_8);
        map.addToManifest(manifest, Map.of("rules-a.json", List.of("T-0001")));
        assertEquals(MANIFEST, Files.readString(manifest, StandardCharsets.UTF_8),
                "the manifest is left as written: no ruleIdMap, no ruleIndex");
    }


    /** A chain a → b → c: both rows go to c's package, the survivor column stays the direct one. */
    @Test
    void aChainEndsInItsTerminalSurvivorsPackages(@TempDir Path aDir) throws IOException
    {
        RuleIdMapPackaging map = RuleIdMapPackaging.load(
                register(aDir, row("T-0003", "T-0002", "BW"), row("T-0002", "T-0001", "CL")),
                baseline(aDir, "v1.0.0"));
        assertEquals("T-0001", map.terminal("T-0003"));
        JsonNode input = JSON.readTree(pkg("T-0001", "T-0009"));
        JsonNode survivorPackage = map.addTo(input);
        List<String> keys = new ArrayList<>(fieldNames(input));
        keys.add(RuleIdMapPackaging.MAP_KEY);
        assertEquals(keys, fieldNames(survivorPackage),
                "the map stands after the package's own keys");
        JsonNode rows = survivorPackage.path("ruleIdMap");
        assertEquals(List.of("T-0002", "T-0003"), fieldNames(rows), "rows in id order");
        assertEquals(
                JSON.readTree("{\"survivor\":\"T-0002\",\"class\":\"UNION\","
                        + "\"scope\":{\"Domains\":{\"Include\":[\"BW\"]}}}"),
                rows.path("T-0003"), "the register row verbatim");
        JsonNode other = JSON.readTree(pkg("T-0009"));
        assertSame(other, map.addTo(other), "a package carrying no survivor is not touched");
    }


    /**
     * A hand fold (record class {@code FOLD}, CL-1 LOW-2) ships as {@code ALIGN}, a class the
     * engine accepts; every other class ships as written; {@code packagedClasses} reports the
     * packaged class of every recorded row, shipped or not.
     */
    @Test
    void aHandFoldShipsAsAlign(@TempDir Path aDir) throws IOException
    {
        String fold = "T-0003\tT-0001\tT\t{\"Domains\":{\"Include\":[\"BW\"]}}\tSDTMIG 3.4"
                + "\tFOLD:T-0001\tr\tFOLD";
        RuleIdMapPackaging map = RuleIdMapPackaging.load(
                register(aDir, row("T-0002", "T-0001", "CL"), fold), baseline(aDir, "v1.0.0"));
        assertEquals(
                RuleIdMapPackaging.FOLD_PACKAGED_AS, map.addTo(JSON.readTree(pkg("T-0001")))
                        .path("ruleIdMap").path("T-0003").path("class").asText(),
                "the hand fold's row carries the engine class");
        assertTrue(RuleIdMap.MAP_CLASSES.contains(RuleIdMapPackaging.FOLD_PACKAGED_AS),
                "the packaged class is one the engine accepts");
        assertFalse(RuleIdMap.MAP_CLASSES.contains(RuleIdMapPackaging.FOLD),
                "FOLD is a record class only: the engine refuses it");
        assertEquals(Map.of("T-0002", "UNION", "T-0003", "ALIGN"), map.packagedClasses());
        RuleIdMapPackaging none = RuleIdMapPackaging.load(register(aDir, fold),
                baseline(aDir, RuleIdMapPackaging.NO_BASELINE));
        assertEquals(Map.of("T-0003", "ALIGN"), none.packagedClasses(),
                "an unshipped row's packaged class is reported too");
    }


    /**
     * After the baseline only the rows the register gained since ship (the first move after the
     * baseline release); the manifest carries them as {@code ruleIdMap} and never a
     * {@code ruleIndex}; a re-run writes the same bytes.
     */
    @Test
    void afterTheBaselineOnlyTheLaterRowsShip(@TempDir Path aDir) throws IOException
    {
        RuleIdMapPackaging map = RuleIdMapPackaging
                .load(register(aDir, row("T-0002", "T-0001", "CL"), row("T-0005", "T-0004", "LB"),
                        row("T-0007", "T-0001", "VS")), baseline(aDir, "v1.0.0", "T-0002"));
        assertEquals(List.of("T-0005", "T-0007"), map.oldIds(), "the rows after the baseline");
        assertEquals(List.of("T-0002", "T-0005", "T-0007"), map.recordedIds());
        assertEquals(List.of("T-0007"),
                fieldNames(map.addTo(JSON.readTree(pkg("T-0001"))).path("ruleIdMap")),
                "the unshipped T-0002 stays out of its survivor's package");
        Path manifest = aDir.resolve(RulePackageManifest.FILE_NAME);
        Files.writeString(manifest, MANIFEST, StandardCharsets.UTF_8);
        Map<String, List<String>> files = new LinkedHashMap<>();
        files.put("rules-b.json", List.of("T-0001", "T-0009"));
        files.put("rules-a.json", List.of("T-0001"));
        map.addToManifest(manifest, files);
        String once = Files.readString(manifest, StandardCharsets.UTF_8);
        JsonNode root = JSON.readTree(once);
        assertEquals(List.of("license", "generatedFrom", "packages", "ruleIdMap"), fieldNames(root),
                "no ruleIndex (owner 2026-11-24)");
        assertEquals(List.of("T-0007"), fieldNames(root.path("ruleIdMap")),
                "T-0005's survivor is in no package of this tree, T-0002 is unshipped");
        map.addToManifest(manifest, files);
        assertEquals(once, Files.readString(manifest, StandardCharsets.UTF_8), "idempotent");
        RulePackageManifest read = RulePackageManifest.load(aDir);
        assertEquals("T-0001", read.ruleIdMap().get("T-0007").getSurvivor(),
                "the engine's manifest record reads the row");
    }


    /**
     * What the writer puts into a package the engine loads, and the package row equals the manifest
     * row ({@code RuleIdMap.forRun}'s check), so a merged tree runs.
     */
    @Test
    void theEngineLoadsTheWrittenRows(@TempDir Path aDir) throws IOException
    {
        RuleIdMapPackaging map = RuleIdMapPackaging
                .load(register(aDir, row("T-0002", "T-0001", "CL")), baseline(aDir, "v1.0.0"));
        Path pkgFile = aDir.resolve("rules-t.json");
        Files.writeString(pkgFile, JSON.writeValueAsString(map.addTo(JSON.readTree(pkg("T-0001")))),
                StandardCharsets.UTF_8);
        Map<String, RuleIdMapRow> rows = RulePackageLoader.loadRuleIdMap(pkgFile);
        assertEquals(List.of("T-0002"), List.copyOf(rows.keySet()));
        RuleIdMapRow packaged = rows.get("T-0002");
        assertEquals("UNION", packaged.getMapClass());
        assertEquals("Domains CL", RuleIdMap.scopeText(packaged), "the scope the engine reads");
        RuleIdMap run = RuleIdMap.forRun(rows, Map.of(pkgFile.getFileName().toString(), rows));
        assertEquals("T-0001", run.survivorOf("T-0002"));
    }


    /** A register row the writer cannot carry fails the load, it is never skipped. */
    @Test
    void aMalformedRegisterFailsTheLoad(@TempDir Path aDir) throws IOException
    {
        Path none = baseline(aDir, RuleIdMapPackaging.NO_BASELINE);
        Path twice = register(aDir, row("T-0002", "T-0001", "CL"), row("T-0002", "T-0003", "BW"));
        assertTrue(assertThrows(IOException.class, () -> RuleIdMapPackaging.load(twice, none))
                .getMessage().contains("mapped twice"));
        Path notObject = register(aDir, "T-0002\tT-0001\tT\t[\"CL\"]\tSDTMIG 3.4\tk\tr\tUNION");
        assertTrue(assertThrows(IOException.class, () -> RuleIdMapPackaging.load(notObject, none))
                .getMessage().contains("no JSON object"));
        Path shortRow = register(aDir, "T-0002\tT-0001");
        assertThrows(IOException.class, () -> RuleIdMapPackaging.load(shortRow, none));
        assertTrue(RuleIdMapPackaging
                .load(aDir.resolve("absent.tsv"), aDir.resolve("absent-baseline.tsv")).isEmpty(),
                "a tree without a register (a fixture, the OSS twin) has an empty map");
        assertFalse(RuleIdMapPackaging
                .load(register(aDir, row("T-0002", "T-0001", "CL")), baseline(aDir, "v1.0.0"))
                .isEmpty());
    }


    /**
     * The baseline marker is never defaulted: missing, malformed or inconsistent fails the load.
     */
    @Test
    void aMalformedBaselineFailsTheLoad(@TempDir Path aDir) throws IOException
    {
        Path reg = register(aDir, row("T-0002", "T-0001", "CL"), row("T-0005", "T-0001", "LB"));
        assertTrue(loads(reg, baseline(aDir, "v1", "T-0002")), "the control: a placed baseline");
        assertTrue(loads(reg, baseline(aDir, RuleIdMapPackaging.NO_BASELINE)),
                "the control: no baseline yet");
        Map<String, String> refused = new LinkedHashMap<>();
        refused.put("missing", null);
        refused.put("no header", "baseline\tnone\n");
        refused.put("no baseline row", "key\tvalue\n");
        refused.put("two baseline rows", "key\tvalue\nbaseline\tv1\nbaseline\tv2\n");
        refused.put("none lists ids", "key\tvalue\nbaseline\tnone\nunshipped\tT-0002\n");
        refused.put("an id not recorded", "key\tvalue\nbaseline\tv1\nunshipped\tT-0099\n");
        refused.put("an id listed twice",
                "key\tvalue\nbaseline\tv1\nunshipped\tT-0002\nunshipped\tT-0002\n");
        refused.put("an unknown key", "key\tvalue\nbaseline\tv1\nshipped\tT-0002\n");
        refused.put("an empty value", "key\tvalue\nbaseline\t\n");
        refused.put("none with a trailing space", "key\tvalue\nbaseline\tnone \n");
        refused.put("a tag with a leading space", "key\tvalue\nbaseline\t v1\n");
        refused.put("a value that is no tag", "key\tvalue\nbaseline\trelease-1\n");
        refused.put("a tag without its v", "key\tvalue\nbaseline\t1.0.0\n");
        refused.put("an unshipped id with a trailing space",
                "key\tvalue\nbaseline\tv1\nunshipped\tT-0002 \n");
        List<String> accepted = new ArrayList<>();
        int n = 0;
        for (Map.Entry<String, String> e : refused.entrySet())
        {
            Path m = aDir.resolve("baseline-" + n + ".tsv");
            n++;
            if (e.getValue() != null)
            {
                Files.writeString(m, e.getValue(), StandardCharsets.UTF_8);
            }
            if (loads(reg, m))
            {
                accepted.add(e.getKey());
            }
        }
        assertEquals(List.of(), accepted, "malformed baseline markers the load accepted");
        Path chain = register(aDir, row("T-0002", "T-0001", "CL"), row("T-0005", "T-0002", "LB"));
        assertTrue(
                assertThrows(IOException.class,
                        () -> RuleIdMapPackaging.load(chain, baseline(aDir, "v1", "T-0002")))
                                .getMessage().contains("removed before the baseline"),
                "a shipped row cannot name an id removed before the baseline");
    }


    private static boolean loads(Path aRegister, Path aBaseline)
    {
        try
        {
            RuleIdMapPackaging.load(aRegister, aBaseline);
            return true;
        }
        catch (IOException x)
        {
            return false;
        }
    }


    private static List<String> fieldNames(JsonNode aNode)
    {
        List<String> out = new ArrayList<>();
        aNode.fieldNames().forEachRemaining(out::add);
        return out;
    }

}
