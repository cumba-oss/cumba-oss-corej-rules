package net.cumba.corej.core.ruletestsuites;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.cumba.corej.core.RulePackageLoader;
import net.cumba.corej.core.SuppressFBWarnings;
import net.cumba.corej.core.model.Rule;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestCdt;
import net.cumba.corej.ruletest.cdt.ruletest.RuleTestScenario;
import net.cumba.corej.ruletest.cdt.ruletest.RunEnvironment;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner;
import net.cumba.corej.ruletest.cdt.ruletest.ScenarioRunner.ScenarioRunResult;
import net.cumba.corej.ruletest.cdt.ruletest.SidecarResolver;
import net.cumba.datatable.view.OverlayDataTable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code PLAN-bugfix-split-member-row-identity} SRI-T6 (SRI-D7): the corpus's own readers of the
 * scope gate — the outcome dump ({@link AbstractRuleTestSuitesFactory#dumpScope}, the very call
 * {@code runScenario} records) and the helper the corpus tests cite
 * ({@link AbstractRuleTestSuitesFactory#scopeMismatch}, behind {@code describeScopeMismatch}) —
 * answer what {@link ScenarioRunner}'s gate answers on the same file: a {@code DOMAIN}-less
 * {@code FACE} its {@code #define-xml} sidecar declares {@code FA} is in scope for all three, the
 * same member without the sidecar is out of scope for all three with one message, and an unreadable
 * sidecar is the runner's {@code SIDECAR} stop. Before, the dump judged without the Define and
 * recorded {@code "FACE not in Include [FA]"} for a scenario the runner runs; reverting the
 * factory's reading to {@code aScenario.resolver()} turns the first case red (the planted control,
 * FX-P64).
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

    private static final String BODY = """
            dataset FACE label="Findings About - CE"
            col STUDYID type=Char
            col USUBJID type=Char
            ---
            S1 | S1-01
            ---
            """;

    private static final String BY_DOMAIN = "{\"Domains\":{\"Include\":[\"FA\"]}}";

    private static final String HEAD = """
            #!RuleTest
            #test COREJ-XX0066 expect=violation domain=FACE
            #expectViolationCount 1
            """;

    @Test
    void theDumpAndTheHelperJudgeTheSidecarsDeclarationAsTheRunnerDoes(@TempDir Path aDir)
        throws IOException
    {
        Files.writeString(aDir.resolve("define.xml"), DEFINE, StandardCharsets.UTF_8);
        Judged j = judge(aDir, HEAD + "#define-xml define.xml\n" + BODY, BY_DOMAIN);
        assertTrue(j.runner().scopeGate().inScope(), "the runner runs the declared FACE");
        // red under the planted control (the factory reading aScenario.resolver()):
        // "FACE not in Include [FA]"
        assertNull(j.dump(), "the dump judges the sidecar's declaration");
        assertNull(j.helper(), "and so does describeScopeMismatch, fed the same file");
        // the resolver-less reading is the one the dump made before (SRI-T6's red)
        assertEquals("FACE",
                net.cumba.corej.core.exec.DatasetIdentity.scopeBase(j.primary(), null));
    }


    @Test
    void withoutTheSidecarAllThreeSayOutOfScopeWithOneMessage(@TempDir Path aDir) throws IOException
    {
        Judged j = judge(aDir, HEAD + BODY, BY_DOMAIN);
        assertFalse(j.runner().scopeGate().inScope(), "no Define: FACE is its own name");
        assertNotNull(j.dump());
        assertEquals(j.runner().scopeGate().mismatch(), j.dump());
        assertEquals(j.dump(), j.helper());
    }


    @Test
    void anUnreadableSidecarIsTheRunnersSidecarStopInTheDump(@TempDir Path aDir) throws IOException
    {
        Judged j = judge(aDir, HEAD + "#define-xml missing.xml\n" + BODY, BY_DOMAIN);
        assertEquals("SIDECAR", j.runner().code(), j.runner().detail());
        String dump = j.dump();
        assertNotNull(dump);
        assertTrue(dump.startsWith("SIDECAR: "), dump);
    }


    /**
     * The class leg: the dump's class is placed on the declared resolver too (FINDINGS ABOUT, the
     * built-in map's FA row), so a rule excluding that class is out of scope for the dump as for
     * the runner; on the scenario's own resolver nothing places {@code FACE} and the rule would
     * run.
     */
    @Test
    void theDumpsClassIsTheRunnersClassOnTheDeclaredMember(@TempDir Path aDir) throws IOException
    {
        Files.writeString(aDir.resolve("define.xml"), DEFINE, StandardCharsets.UTF_8);
        Judged j = judge(aDir,
                "#!RuleTest\n#test COREJ-XX0066 expect=skipped domain=FACE\n"
                        + "#define-xml define.xml\n" + BODY,
                "{\"Classes\":{\"Exclude\":[\"FINDINGS ABOUT\"]}}");
        assertFalse(j.runner().scopeGate().inScope(), String.valueOf(j.runner().scopeGate()));
        assertNotNull(j.dump(), "the dump classes the declared FACE as the runner does");
        assertEquals(j.runner().scopeGate().mismatch(), j.dump());
        assertEquals(j.dump(), j.helper());
    }


    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
    private static Judged judge(Path aDir, String aText, String aScope) throws IOException
    {
        Path file = aDir.resolve("s.cdt");
        Files.writeString(file, aText, StandardCharsets.UTF_8);
        Rule rule = RulePackageLoader.loadFromString("""
                {"rules":{"COREJ-XX0066":{"Core":{"Id":"COREJ-XX0066","Status":"Published",
                "Version":"1"},"Executability":"Fully Executable",
                "Scope":%s,
                "Check":{"expression":"not empty(USUBJID)"},
                "Outcome":{"Message":"probe"}}}}
                """.formatted(aScope)).getRules().get("COREJ-XX0066");
        assertNotNull(rule);
        RunEnvironment env = new RunEnvironment(AbstractRuleTestSuitesFactory.environment().store(),
                null, SidecarResolver.rootedAt(aDir));
        RuleTestScenario s = RuleTestCdt.parse(aText, file.toString(), null);
        OverlayDataTable primary = s.primaryTable();
        assertNotNull(primary);
        String dump = AbstractRuleTestSuitesFactory.dumpScope(rule, s, primary, file, env);
        String helper = dump != null && dump.startsWith("SIDECAR: ") ? null
                : AbstractRuleTestSuitesFactory.scopeMismatch(rule, null, s, primary, file, env);
        return new Judged(primary, dump, helper,
                ScenarioRunner.runText(rule, aText, file, env, null));
    }

    private record Judged(OverlayDataTable primary, @Nullable String dump, @Nullable String helper,
            ScenarioRunResult runner)
    {
    }
}
