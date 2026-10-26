package net.cumba.corej.core.ruletestsuites;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner;
import net.cumba.datatable.impl.support.OverlayDataTable;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * The phase-2 instrument of {@code PLAN-corej-case-insensitive-compare}: every rule that folds case
 * ({@code upper(} / {@code lower(} / {@code equalsIgnoreCase} in its base text, the population file
 * {@code -Dcorej.ci.population}) is run on every scenario of the rule and on planted variants of
 * each scenario's primary table, and the <b>whole finding rows</b> are written to a report
 * ({@code -Dcorej.ci.report}). The instrument is run twice — the BASE text on the engine before the
 * plan (the folded {@code upper(X)} vectors) and the REWRITTEN text on the plan's engine (the
 * recognised shapes, {@code case_sensitive=false}, the CI-Q7 respellings) — and the two reports are
 * compared: any difference outside the CI-Q2 sensitivity arm is a failure. The plants: per column a
 * genuine missing on every row, missing and {@code ""} alternating, the column removed, {@code ""},
 * lower-case text, the 1:n mapping {@code ß}, {@code İ}, {@code ﬁ}; and the CI-Q2 sensitivity arm —
 * every column {@code straße} / {@code STRASSE} by column parity, so an {@code equalsIgnoreCase}
 * between two columns MOVES (the planted control of the instrument). Opt-in, the plan's instrument
 * rather than a permanent gate ({@code -Dcorej.ci.packages}: the generated packages of the tree
 * under test).
 *
 * <p>
 * PACK J review RB4 #2: a population rule with no scenario directory is listed in the report
 * ({@code NO SCENARIOS}) and FAILS the run when it ships (a rewritten rule nothing exercises would
 * otherwise drop out of the comparison silently; the parked CDISC / PMDA-AD0041 – 0043 ship in no
 * package and are only listed); every non-primary table of a scenario is planted once (each
 * character column {@code straße}, e.g. a {@code TA.EPOCH} a fold compares against); and a plant
 * the table refuses is counted and reported ({@code REFUSED}), never dropped.
 * </p>
 */
@EnabledIfSystemProperty(named = CaseInsensitiveCompareDifferentialTest.PACKAGES_PROPERTY,
        matches = ".+")
class CaseInsensitiveCompareDifferentialTest
{

    static final String PACKAGES_PROPERTY = "corej.ci.packages";

    private static final Path RESOURCE_BASE = Path.of(System.getProperty("projectBasedir"))
            .resolve("src/test/resources/net/cumba/corej/core/ruletestsuites");

    private static final List<AbstractRuleTestSuitesFactory> FACTORIES = List.of(
            new RuleTestSuitesCdiscFactoryTest(), new RuleTestSuitesFdaFactoryTest(),
            new RuleTestSuitesPmdaFactoryTest(), new RuleTestSuitesDraftFactoryTest());

    private static final List<String> PLANTED_TEXT = List.of("", "mild", "straße", "İ", "ﬁle",
            "unscheduled visit");

    /** The CI-Q2 sensitivity arm's label. */
    static final String SENSITIVITY = "CI-Q2-sensitivity";

    @Test
    void reportEveryScenarioAndEveryPlant() throws IOException
    {
        Path packages = Path.of(System.getProperty(PACKAGES_PROPERTY));
        Set<String> population = new TreeSet<>(Files.readAllLines(
                Path.of(Objects.requireNonNull(System.getProperty("corej.ci.population"))), UTF_8));
        population.removeIf(String::isBlank);
        StringBuilder report = new StringBuilder();
        Set<String> seen = new TreeSet<>();
        int[] counts = new int[3]; // scenarios, plants, refused plants
        Set<String> shipped = new TreeSet<>();
        for (AbstractRuleTestSuitesFactory factory : FACTORIES)
        {
            String family = factory.family();
            Map<String, Map<String, Rule>> loaded = AbstractRuleTestSuitesFactory
                    .loadFamily(packages, family);
            loaded.values().forEach(pkg -> shipped.addAll(pkg.keySet()));
            for (String coreId : population)
            {
                Path ruleDir = RESOURCE_BASE.resolve(family).resolve(coreId);
                if (!Files.isDirectory(ruleDir))
                {
                    continue;
                }
                seen.add(coreId);
                for (Path file : scenarios(ruleDir))
                {
                    run(file, loaded, report, counts);
                }
            }
        }
        Set<String> noScenarios = new TreeSet<>(population);
        noScenarios.removeAll(seen);
        Set<String> shippedWithout = new TreeSet<>(noScenarios);
        shippedWithout.retainAll(shipped);
        for (String coreId : noScenarios)
        {
            report.append("== ").append(coreId).append(" NO SCENARIOS")
                    .append(shipped.contains(coreId) ? " (shipped)" : " (ships in no package)")
                    .append('\n');
        }
        String summary = "[ci-differential] rules=" + seen.size() + " of " + population.size()
                + " scenarios=" + counts[0] + " plants=" + counts[1] + " refused=" + counts[2]
                + " no-scenarios=" + noScenarios;
        System.out.println(summary);
        Files.writeString(Path.of(System.getProperty("corej.ci.report")), summary + "\n" + report,
                UTF_8);
        assertTrue(counts[1] > 10 * counts[0], "the plants ran: " + summary);
        assertTrue(shippedWithout.isEmpty(), "shipped population rules no scenario exercises, so"
                + " the differential cannot compare them: " + shippedWithout);
    }


    private static List<Path> scenarios(Path ruleDir) throws IOException
    {
        try (Stream<Path> walk = Files.walk(ruleDir))
        {
            return walk.filter(p -> p.getFileName().toString().endsWith(".cdt"))
                    .filter(AbstractRuleTestSuitesFactory::hasShebang).sorted().toList();
        }
    }


    private static void run(Path file, Map<String, Map<String, Rule>> packages,
            StringBuilder report, int[] counts)
        throws IOException
    {
        counts[0]++;
        String rel = RESOURCE_BASE.relativize(file).toString().replace('\\', '/');
        RuleTestScenario s = RuleTestCdt.load(file);
        Rule rule = AbstractRuleTestSuitesFactory.resolveIn(packages, s);
        OverlayDataTable primary = s.primaryTable();
        if (rule == null || primary == null)
        {
            report.append("== ").append(rel).append(" UNRESOLVED\n");
            return;
        }
        if (rule.getLoadError() != null)
        {
            report.append("== ").append(rel).append(" LOAD ERROR ").append(rule.getLoadError())
                    .append('\n');
            return;
        }
        report.append("== ").append(rel).append('\n').append(outcome(file, s, rule, primary));
        int columns = primary.getMetaData().getColumnCount();
        for (int col = 0; col < columns; col++)
        {
            String name = primary.getMetaData().getColumn(col).getName();
            plant(file, s, rule, primary, rel + " " + name + "=MIS",
                    t -> fill(t, name, true, MissingValue.MIS), report, counts);
            plant(file, s, rule, primary, rel + " " + name + "=MIS|\"\"", t -> alternate(t, name),
                    report, counts);
            plant(file, s, rule, primary, rel + " " + name + " removed", t -> t.removeColumn(name),
                    report, counts);
            for (String text : PLANTED_TEXT)
            {
                plant(file, s, rule, primary, rel + " " + name + "=\"" + text + "\"",
                        t -> fill(t, name, false, text), report, counts);
            }
        }
        plant(file, s, rule, primary, rel + " " + SENSITIVITY,
                CaseInsensitiveCompareDifferentialTest::parity, report, counts);
        for (OverlayDataTable reference : s.getDatasets())
        {
            if (reference != primary)
            {
                plantReference(file, s, rule, primary, reference, rel, report, counts);
            }
        }
    }


    /**
     * One plant of a non-primary table (RB4 #2): every character column {@code straße}, the 1:n
     * fold, with the primary table as declared — the side a fold reads through a join or a
     * {@code domain=} call.
     */
    private static void plantReference(Path file, RuleTestScenario s, Rule rule,
            OverlayDataTable primary, OverlayDataTable reference, String rel, StringBuilder report,
            int[] counts)
    {
        OverlayDataTable planted = new OverlayDataTable(reference);
        boolean any = false;
        for (int col = 0; col < planted.getMetaData().getColumnCount(); col++)
        {
            if (planted.getMetaData().getColumn(col).getType() == DataValueType.STRING)
            {
                fill(planted, planted.getMetaData().getColumn(col).getName(), false, "straße");
                any = true;
            }
        }
        if (!any)
        {
            return;
        }
        RuleTestScenario variant = s.toBuilder().clearDatasets()
                .datasets(s.getDatasets().stream().map(t -> t == reference ? planted : t).toList())
                .build();
        counts[1]++;
        report.append("== ").append(rel).append(" reference ")
                .append(reference.getMetaData().getName()).append("=\"straße\"\n")
                .append(outcome(file, variant, rule, primary));
    }


    private static void plant(Path file, RuleTestScenario s, Rule rule, OverlayDataTable primary,
            String label, Consumer<OverlayDataTable> mutation, StringBuilder report, int[] counts)
    {
        OverlayDataTable planted = new OverlayDataTable(primary);
        try
        {
            mutation.accept(planted);
        }
        catch (RuntimeException e)
        {
            // a plant the column does not take: counted and reported, never dropped (RB4 #2)
            counts[2]++;
            report.append("== ").append(label).append(" REFUSED ")
                    .append(e.getClass().getSimpleName()).append('\n');
            return;
        }
        counts[1]++;
        report.append("== ").append(label).append('\n').append(outcome(file, s, rule, planted));
    }


    private static void fill(OverlayDataTable t, String column, boolean missing, Object value)
    {
        for (long row = 0; row < t.getRowCount(); row++)
        {
            t.setValue(row, column, missing ? MissingValue.MIS : value);
        }
    }


    private static void alternate(OverlayDataTable t, String column)
    {
        for (long row = 0; row < t.getRowCount(); row++)
        {
            t.setValue(row, column, row % 2 == 0 ? MissingValue.MIS : "");
        }
    }


    /** The sensitivity arm: every character column straße / STRASSE by column parity. */
    private static void parity(OverlayDataTable t)
    {
        int columns = t.getMetaData().getColumnCount();
        for (int col = 0; col < columns; col++)
        {
            if (t.getMetaData().getColumn(col).getType() != DataValueType.STRING)
            {
                continue;
            }
            String name = t.getMetaData().getColumn(col).getName();
            fill(t, name, false, col % 2 == 0 ? "straße" : "STRASSE");
        }
    }


    private static String outcome(Path file, RuleTestScenario s, Rule rule,
            OverlayDataTable primary)
    {
        try
        {
            ScenarioRunner.@Nullable EvalOutcome o = AbstractRuleTestSuitesFactory
                    .evaluateScenario(file, s, rule, primary);
            return DynamicColumnRespellingDifferentialTest.render(o);
        }
        catch (RuntimeException | AssertionError e)
        {
            return "THROWS " + e.getClass().getSimpleName() + ": " + e.getMessage() + "\n";
        }
    }
}
