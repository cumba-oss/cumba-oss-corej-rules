package net.cumba.corej.core.ruletestsuites;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.cumba.corej.core.exec.DatasetResolver;
import net.cumba.corej.core.metadata.CdiscDomainResolver;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner;
import net.cumba.datatable.view.OverlayDataTable;
import org.junit.jupiter.api.Test;

/**
 * The rules that read the evaluated dataset's own domain family ({@code domain="--"},
 * {@code PLAN-engine-gap-split-domain-family-seq} SDF-T6) and the split fixtures that keep the
 * harness's domain code exercised.
 *
 * <p>
 * The population is pinned exactly: a detection pattern that stops matching (a reworded spelling, a
 * moved tree) leaves an empty set and reds, and a new reader of the family must be added here with
 * its scenarios. For each reader, its scenario directory must hold at least one fixture with two or
 * more members of one split domain whose primary's file name is not its domain code: on that
 * fixture the harness hands the engine the product's code
 * ({@link ScenarioRunner#engineDomainOf(RuleTestScenario)}, FW-P1-1), so {@code --SEQ} resolves to
 * the column the members share. A fixture set renamed to the bare code would pass every scenario
 * and no longer test that path.
 * </p>
 */
class SplitFamilyScenarioRosterTest
{

    /** {@code domain="--"} as the YAML spells it: inside a quoted scalar or a folded block. */
    private static final Pattern OWN_FAMILY = Pattern.compile("domain\\s*=\\s*\\\\?\"--\\\\?\"");

    private static final Set<String> EXPECTED = Set.of("COREJ-SDTM-3403", "FDA-SD0006",
            "PMDA-SD0006", "CDISC-CG0077", "COREJ-SDTM-0143", "COREJ-SDTM-0144", "COREJ-SDTM-7256",
            "COREJ-SEND-7096");

    private static final Path BASE = Path.of(System.getProperty("projectBasedir"));

    private static final Path SUITES = BASE
            .resolve("src/test/resources/net/cumba/corej/core/ruletestsuites");

    @Test
    void theReadersOfTheOwnFamilyAreExactlyThePinnedSet() throws IOException
    {
        assertEquals(EXPECTED, readers());
    }


    @Test
    void everyReaderHasASplitFixtureWhosePrimaryIsNotNamedByItsCode() throws IOException
    {
        Set<String> readers = readers();
        assertFalse(readers.isEmpty(), "no rule reads domain=\"--\"");
        for (String id : readers)
        {
            Path dir = scenarioDir(id);
            assertTrue(Files.isDirectory(dir), id + ": no scenario directory " + dir);
            List<String> qualifying = new ArrayList<>();
            try (Stream<Path> walk = Files.list(dir))
            {
                for (Path f : walk.filter(p -> p.getFileName().toString().endsWith(".cdt")).sorted()
                        .toList())
                {
                    if (isSplitFixtureWithForeignName(RuleTestCdt.load(f)))
                    {
                        qualifying.add(f.getFileName().toString());
                    }
                }
            }
            assertFalse(qualifying.isEmpty(), id + ": no scenario under " + dir
                    + " runs a split member whose file name differs from its domain code");
        }
    }


    private static boolean isSplitFixtureWithForeignName(RuleTestScenario aScenario)
    {
        OverlayDataTable primary = aScenario.primaryTable();
        if (primary == null)
        {
            return false;
        }
        String code = ScenarioRunner.engineDomainOf(aScenario);
        if (code.isEmpty() || code.equalsIgnoreCase(aScenario.getDomain()))
        {
            return false;
        }
        DatasetResolver.WithInventory resolver = DatasetResolver.WithInventory
                .withDeclaredDomains(aScenario.resolver(), aScenario.getDefine());
        long members = aScenario.getDatasets().stream()
                .filter(d -> code.equalsIgnoreCase(CdiscDomainResolver.cdiscDomainOf(d, resolver)))
                .count();
        return members >= 2;
    }


    private static Set<String> readers() throws IOException
    {
        Set<String> ids = new TreeSet<>();
        for (String tree : List.of("rules-src/checks", "rules-define-src"))
        {
            Path root = BASE.resolve(tree);
            assertTrue(Files.isDirectory(root), "no rule tree " + root);
            try (Stream<Path> walk = Files.walk(root))
            {
                for (Path f : walk.filter(p -> p.getFileName().toString().endsWith(".yaml"))
                        .toList())
                {
                    if (OWN_FAMILY.matcher(Files.readString(f, StandardCharsets.UTF_8)).find())
                    {
                        String name = f.getFileName().toString();
                        ids.add(name.substring(0, name.length() - ".yaml".length()));
                    }
                }
            }
        }
        return ids;
    }


    private static Path scenarioDir(String aId)
    {
        String family = aId.substring(0, aId.indexOf('-')).toLowerCase(java.util.Locale.ROOT);
        return SUITES.resolve(family).resolve(aId);
    }
}
