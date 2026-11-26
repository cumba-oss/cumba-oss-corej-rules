package net.cumba.corej.core.expr.convert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.cumba.corej.core.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * EL2 ({@code PLAN-engine-limits-unowned}, catalog G-4, ruling R2): the packaging refuses a
 * {@code Standards} entry with a {@code Name} but no {@code Version} (or the reverse) instead of
 * silently dropping the rule's membership of that package. Before EL2 the half-specified entry
 * vanished: the rule landed in the complete entry's package only and nothing said so.
 */
class RuleStorageAssemblerStandardsTest
{

    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
    private static void writeCheck(Path checksDir, String id, String standards) throws IOException
    {
        Files.writeString(checksDir.resolve(id + ".yaml"), """
                Core:
                  Id: %s
                  Status: Published
                  Version: "1"
                Executability: "Fully Executable"
                Sensitivity: "Record"
                Standards:
                  - Organization: "CDISC"
                    Standards:
                %s
                Scope:
                  Domains:
                    Include:
                      - AE
                Check:
                  expression: 'empty(AETERM)'
                Outcome:
                  Message: "AETERM must not be empty"
                """.formatted(id, standards), StandardCharsets.UTF_8);
    }


    private static Path corpus(Path root, String standards) throws IOException
    {
        Path checks = Files.createDirectories(root.resolve("checks"));
        Files.createDirectories(root.resolve("docs"));
        writeCheck(checks, "CDISC-ZZ0001", standards);
        return root;
    }


    @Test
    void aHalfSpecifiedStandardsEntryFailsTheBuildNamingTheRuleAndTheEntry(@TempDir Path aRoot)
    {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new RuleStorageAssembler(corpus(aRoot, """
                              - Name: "SDTMIG"
                                Version: "3.4"
                              - Name: "SDTMIG"
                        """)));
        assertEquals("a Standards entry needs both Name and Version, and a TIG entry its leg in"
                + " Substandard — it names no package otherwise and the rule would silently"
                + " leave it: CDISC-ZZ0001: Standards[0].Standards[1] has Name \"SDTMIG\""
                + " and Version (none)", e.getMessage());
    }


    /**
     * {@code PLAN-engine-tig-standard-runs} TX-D7 / TX-G6: a TIG binding names its leg — without
     * one (or with an unknown one) the rule has no package and the build fails naming it.
     */
    @Test
    void aTigBindingWithoutALegFailsTheBuildNamingTheRule(@TempDir Path aRoot)
    {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new RuleStorageAssembler(corpus(aRoot, """
                              - Name: "TIG"
                                Version: "1.0"
                        """)));
        assertTrue(e.getMessage().endsWith("CDISC-ZZ0001: Standards[0].Standards[0] has Name"
                + " \"TIG\" and Version \"1.0\" but no TIG leg in its Substandard (SDTM, SEND,"
                + " CDASH or ADaM)"), e.getMessage());
    }


    /**
     * {@code PLAN-engine-tig-standard-runs} X-35 (CL-M5): an SDTM-leg and a SEND-leg TIG rule land
     * in <b>disjoint</b> per-leg packages ({@code TIG-SDTM} / {@code TIG-SEND}, PN-C11) — the
     * regeneration's empty-diff gate cannot see this, every shipped draft being an SDTM-leg rule.
     * Before P3 both were members of the one {@code (TIG, 1.0)} package.
     */
    @Test
    void tigRulesOfTwoLegsLandInDisjointPerLegPackages(@TempDir Path aRoot) throws IOException
    {
        Path checks = Files.createDirectories(aRoot.resolve("checks"));
        Files.createDirectories(aRoot.resolve("docs"));
        writeCheck(checks, "CDISC-ZZ0001", """
                      - Name: "TIG"
                        Substandard: "SDTM"
                        Version: "1.0"
                """);
        writeCheck(checks, "CDISC-ZZ0002", """
                      - Name: "TIG"
                        Substandard: "SEND"
                        Version: "1.0"
                """);
        RuleStorageAssembler assembler = new RuleStorageAssembler(aRoot);
        assertEquals(
                List.of(new RuleStorageAssembler.Triple("CDISC", "TIG-SDTM", "1.0"),
                        new RuleStorageAssembler.Triple("CDISC", "TIG-SEND", "1.0")),
                assembler.discoverPackages());
        assertEquals("rules-cdisc-tig-sdtm-1-0.json",
                RuleStorageAssembler.packageFileName("CDISC", "TIG-SDTM", "1.0"));
        assertEquals(List.of("CDISC-ZZ0001"), ruleIds(assembler, "TIG-SDTM"));
        assertEquals(List.of("CDISC-ZZ0002"), ruleIds(assembler, "TIG-SEND"));
    }


    private static List<String> ruleIds(RuleStorageAssembler aAssembler, String aStandard)
    {
        List<String> out = new java.util.ArrayList<>();
        aAssembler.assemblePackage("CDISC", aStandard, "1.0").path("rules").fieldNames()
                .forEachRemaining(out::add);
        return out;
    }


    /**
     * Meta {@code PLAN-bugfix-corej-rule-per-domain-copies} 3.11 (phase A1): a {@code Standards}
     * entry's own {@code Scope} replaces the rule's {@code Scope} in the package that entry names,
     * and only there — so one rule id can carry a check whose reach differs by version (the SDTM
     * {@code --REASND} pilot keeps MH out at SDTMIG 3.2). Red before A1: the assembler called the
     * package-blind {@code rebuildRule(check, doc)}, which refuses a leg-scoped rule.
     */
    @Test
    void aLegScopeReplacesTheRulesScopeInItsOwnPackageOnly(@TempDir Path aRoot) throws IOException
    {
        RuleStorageAssembler assembler = new RuleStorageAssembler(corpus(aRoot, """
                      - Name: "SDTMIG"
                        Version: "3.2"
                        Scope:
                          Domains:
                            Include:
                              - AE
                              - CM
                      - Name: "SDTMIG"
                        Version: "3.3"
                """));
        com.fasterxml.jackson.databind.JsonNode v32 = assembler
                .assemblePackage("CDISC", "SDTMIG", "3.2").path("rules").path("CDISC-ZZ0001");
        com.fasterxml.jackson.databind.JsonNode v33 = assembler
                .assemblePackage("CDISC", "SDTMIG", "3.3").path("rules").path("CDISC-ZZ0001");
        assertEquals("[\"AE\",\"CM\"]",
                v32.path("Scope").path("Domains").path("Include").toString());
        assertEquals("[\"AE\"]", v33.path("Scope").path("Domains").path("Include").toString());
        assertTrue(v32.path("Authorities").findValues("Scope").isEmpty(),
                "a leg Scope never travels into Authorities: " + v32.path("Authorities"));
        assertEquals(v32.path("Check"), v33.path("Check"), "only the Scope differs per package");
    }


    /**
     * One package, one {@code Scope}: two entries naming the same package must agree on its
     * effective {@code Scope}, else the build fails naming the rule — never a silent pick.
     */
    @Test
    void twoEntriesNamingOnePackageWithDifferentScopesFailTheAssembly(@TempDir Path aRoot)
        throws IOException
    {
        RuleStorageAssembler assembler = new RuleStorageAssembler(corpus(aRoot, """
                      - Name: "SDTMIG"
                        Version: "3.4"
                        Scope:
                          Domains:
                            Include:
                              - CM
                      - Name: "SDTMIG"
                        Version: "3.4"
                """));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> assembler.assemblePackage("CDISC", "SDTMIG", "3.4"));
        assertTrue(e.getMessage().contains("CDISC-ZZ0001"), e.getMessage());
    }


    @Test
    void completeEntriesAssembleAsBefore(@TempDir Path aRoot) throws IOException
    {
        RuleStorageAssembler assembler = new RuleStorageAssembler(corpus(aRoot, """
                      - Name: "SDTMIG"
                        Version: "3.4"
                      - Name: "SDTMIG"
                        Version: "3.3"
                """));
        assertEquals(
                List.of(new RuleStorageAssembler.Triple("CDISC", "SDTMIG", "3.3"),
                        new RuleStorageAssembler.Triple("CDISC", "SDTMIG", "3.4")),
                assembler.discoverPackages());
    }
}
