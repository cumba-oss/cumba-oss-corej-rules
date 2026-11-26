package net.cumba.corej.core.ruletestsuites;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The proved state of a REWRITE decision binds the members, the texts file, the proof instrument
 * and the engine (RV-A3b MED-3; CL-A3 LOW-2), and the test's hash is the applier's: the applier
 * ({@code scripts/merge-per-domain-copies.py} {@code proof_state()}) compares the hash this test
 * prints with the one it computes, so the two must agree byte for byte.
 */
class RewriteProofStateTest
{

    /**
     * {@code proof_state(module, ["COREJ-SDTM-9911", "COREJ-SDTM-9912"], "t.yaml", "e1")} of the
     * applier over the module {@link #module} writes, computed by the applier itself (lane X1).
     */
    private static final String APPLIER_E1 = "425c5ba371072b388d1531a778f5df94c55f5046e5028cd4d200ef7afe2d02dc";

    /** The same with the engine {@code "e2"}. */
    private static final String APPLIER_E2 = "aabf8725f119c6ce3c6a73cbfdec81ecab7a6fd2ad9113567b19a161bec27035";

    @TempDir
    Path dir;

    private Path module() throws IOException
    {
        Path checks = Files.createDirectories(dir.resolve("rules-src/checks/COREJ"));
        Files.writeString(checks.resolve("COREJ-SDTM-9911.yaml"), "Check: a\n", UTF_8);
        Files.writeString(checks.resolve("COREJ-SDTM-9912.yaml"), "Check: b\n", UTF_8);
        Files.writeString(dir.resolve("t.yaml"), "Field_Edits: []\n", UTF_8);
        Path instrument = dir.resolve(RewriteEquivalenceProofTest.INSTRUMENT);
        Files.createDirectories(instrument.getParent());
        Files.writeString(instrument, "class RewriteEquivalenceProofTest {}\n", UTF_8);
        return dir;
    }


    /** The test's hash equals the applier's, for two engines. */
    @Test
    void theTestHashesTheStateAsTheApplierDoes() throws IOException
    {
        Path m = module();
        List<String> members = List.of("COREJ-SDTM-9911", "COREJ-SDTM-9912");
        assertEquals(APPLIER_E1, RewriteEquivalenceProofTest.stateHash(m, members, "t.yaml", "e1"));
        assertEquals(APPLIER_E2, RewriteEquivalenceProofTest.stateHash(m, members, "t.yaml", "e2"));
    }


    /**
     * LOW-2: a proof run by another version of the instrument is another state (before the fold a
     * log of a test without the lower-case member-name plants proved the same state).
     */
    @Test
    void anotherInstrumentIsAnotherState() throws IOException
    {
        Path m = module();
        List<String> members = List.of("COREJ-SDTM-9911", "COREJ-SDTM-9912");
        String before = RewriteEquivalenceProofTest.stateHash(m, members, "t.yaml", "e1");
        Files.writeString(m.resolve(RewriteEquivalenceProofTest.INSTRUMENT),
                "class RewriteEquivalenceProofTest { int planted; }\n", UTF_8);
        assertNotEquals(before, RewriteEquivalenceProofTest.stateHash(m, members, "t.yaml", "e1"));
    }


    /** The engine this test runs on names its commit (the jar's git.properties). */
    @Test
    void theEngineNamesItsCommit() throws IOException
    {
        String engine = RewriteEquivalenceProofTest.engineIdentity();
        assertTrue(engine.matches("[0-9a-f]{40}(-dirty)?"), engine);
    }
}
