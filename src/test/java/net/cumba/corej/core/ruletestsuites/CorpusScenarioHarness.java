package net.cumba.corej.core.ruletestsuites;

import java.io.IOException;
import java.nio.file.Path;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.RunEnvironment;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner.ScenarioEvaluation;
import net.cumba.corej.ruletest.cdt.ruletest.SidecarResolver;
import org.jspecify.annotations.Nullable;

/**
 * The corpus's scenario harness for test-scope tools outside this package — the route sensitivity
 * arms of {@code PLAN-corej-route-coverage} (section 3 (c), RC-C11): a scenario file, or a mutated
 * text of it, parsed with the corpus's confined sidecar resolver and evaluated exactly as the
 * factories evaluate it ({@link AbstractRuleTestSuitesFactory#environment()},
 * {@link ScenarioRunner#evaluate}). The rule is the caller's: it resolves it with the harness's own
 * selector ({@code ScenarioRuleSelector.resolveIn}).
 */
public final class CorpusScenarioHarness
{

    private CorpusScenarioHarness()
    {
    }


    /**
     * The corpus's run environment (its store, dictionaries, sidecar resolver and companions).
     *
     * @return the environment the factories run with
     */
    public static RunEnvironment environment()
    {
        return AbstractRuleTestSuitesFactory.environment();
    }


    /**
     * Parses a scenario text as the factories load a file.
     *
     * @param aText
     *            the {@code .cdt} text
     * @param aFile
     *            the file it is (or stands in for): the base its sidecars resolve against
     * @return the scenario
     */
    public static RuleTestScenario parse(String aText, Path aFile)
    {
        SidecarResolver sidecars = environment().sidecars();
        return RuleTestCdt.parse(aText, aFile.toString(),
                sidecars == null ? null : sidecars.includeResolver(aFile));
    }


    /**
     * Loads a scenario file as the factories load it.
     *
     * @param aFile
     *            the file
     * @return the scenario
     * @throws IOException
     *             when it cannot be read
     */
    public static RuleTestScenario load(Path aFile) throws IOException
    {
        return AbstractRuleTestSuitesFactory.load(aFile);
    }


    /**
     * Evaluates a scenario with a rule exactly as the factories do.
     *
     * @param aRule
     *            the rule
     * @param aScenario
     *            the scenario
     * @param aFile
     *            its file (the sidecar base)
     * @return the evaluation, or null when the scenario has no primary block
     */
    public static @Nullable ScenarioEvaluation evaluate(Rule aRule, RuleTestScenario aScenario,
            Path aFile)
    {
        var primary = aScenario.primaryTable();
        return primary == null ? null
                : ScenarioRunner.evaluate(aRule, aScenario, primary, aFile, environment(), null);
    }
}
