package net.cumba.corej.core.ruletestsuites;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.cumba.corej.core.RulePackageLoader;
import net.cumba.corej.core.exec.DatasetResolver;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.RunEnvironment;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioScopeGate;
import net.cumba.corej.ruletest.cdt.ruletest.SidecarResolver;
import net.cumba.datatable.view.OverlayDataTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code PLAN-bugfix-split-member-row-identity} SRI-T6 (SRI-D7): the corpus's own readers of the
 * scope gate — the outcome dump and {@link AbstractRuleTestSuitesFactory#scenarioClass} — judge on
 * the resolver the runner judges ({@link ScenarioRunner#declaredResolver}, the {@code #define-xml}
 * sidecar's declarations included), so a {@code DOMAIN}-less {@code FACE} its sidecar declares
 * {@code FA} is in scope for both. Before, the dump judged without the Define and recorded
 * {@code "FACE not in Include [FA]"} for a scenario the runner — after the gate fix — runs.
 */
class DeclaredScopeAgreementTest
{

    private static final String DEFINE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <ODM ODMVersion="1.3.2" FileType="Snapshot" FileOID="DEF.SRI"
                 CreationDateTime="2026-11-23T00:00:00">
              <Study OID="S1">
                <MetaDataVersion OID="MDV.1" Name="SRI" DefineVersion="2.1.0">
                  <ItemGroupDef OID="IG.FACE" Name="FACE" Domain="FA" Repeating="Yes"
                                Purpose="Tabulation" SASDatasetName="FACE">
                    <ItemRef ItemOID="IT.STUDYID" OrderNumber="1" Mandatory="Yes"/>
                  </ItemGroupDef>
                  <ItemDef OID="IT.STUDYID" Name="STUDYID" DataType="text" Length="20"/>
                </MetaDataVersion>
              </Study>
            </ODM>
            """;

    private static final String TEXT = """
            #!RuleTest
            #test COREJ-XX0066 expect=violation domain=FACE
            #expectViolationCount 1
            #define-xml define.xml
            dataset FACE label="Findings About - CE"
            col STUDYID type=Char
            col USUBJID type=Char
            ---
            S1 | S1-01
            ---
            """;

    @Test
    void theDumpsScopeAgreesWithTheRunnersGate(@TempDir Path aDir) throws IOException
    {
        Files.writeString(aDir.resolve("define.xml"), DEFINE, StandardCharsets.UTF_8);
        Path file = aDir.resolve("s.cdt");
        Files.writeString(file, TEXT, StandardCharsets.UTF_8);
        Rule rule = RulePackageLoader.loadFromString("""
                {"rules":{"COREJ-XX0066":{"Core":{"Id":"COREJ-XX0066","Status":"Published",
                "Version":"1"},"Executability":"Fully Executable",
                "Scope":{"Domains":{"Include":["FA"]}},
                "Check":{"expression":"not empty(USUBJID)"},
                "Outcome":{"Message":"probe"}}}}
                """).getRules().get("COREJ-XX0066");
        assertNotNull(rule);
        RunEnvironment env = new RunEnvironment(AbstractRuleTestSuitesFactory.environment().store(),
                null, SidecarResolver.rootedAt(aDir));
        RuleTestScenario s = RuleTestCdt.parse(TEXT, file.toString(), null);
        OverlayDataTable primary = s.primaryTable();
        assertNotNull(primary);

        DatasetResolver.WithInventory declared = ScenarioRunner.declaredResolver(s, file, env);
        String dumpScope = ScenarioScopeGate.describeScopeMismatch(rule, s.getUseCase(), primary,
                AbstractRuleTestSuitesFactory.scenarioClass(s, primary, declared), declared);
        assertNull(dumpScope, "the dump judges the sidecar's declaration");
        assertTrue(ScenarioRunner.runText(rule, TEXT, file, env, null).scopeGate().inScope(),
                "and so does the runner");
        // the resolver-less reading is the one the dump made before (SRI-T6's red)
        assertEquals("FACE", net.cumba.corej.core.exec.DatasetIdentity.scopeBase(primary, null));
    }
}
