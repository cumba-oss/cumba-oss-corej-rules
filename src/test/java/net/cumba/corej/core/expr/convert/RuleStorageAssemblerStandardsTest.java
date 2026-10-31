package net.cumba.corej.core.expr.convert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
        assertEquals(
                "a Standards entry needs both Name and Version — it names no package"
                        + " otherwise and the rule would silently leave it: CDISC-ZZ0001:"
                        + " Standards[0].Standards[1] has Name \"SDTMIG\" and Version (none)",
                e.getMessage());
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
