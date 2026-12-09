package net.cumba.corej.core.expr.convert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.cumba.corej.core.CorpusPaths;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link RuleIdMapPackaging}, the corpus's file loader of the rule-id map: the two register files
 * of a tree read and handed to the authoring module's parser
 * ({@link net.cumba.corej.authoring.RuleIdMapPackaging#parse}). The parsing, the marker's form
 * checks, the shipped-row selection and the writing are that module's, and so are their tests
 * ({@code cumba-corej-authoring}'s {@code RuleIdMapPackagingTest}, since
 * {@code PLAN-feature-rule-editor-packaging} P2); this class pins only what is file-specific: an
 * absent file, the module's own registers, and that the files load as their texts parse.
 */
class RuleIdMapPackagingTest
{

    private static final String HEADER = "old_id\tsurvivor_id\tfamily\told_scope\told_legs\tset_key"
            + "\tround\tclass\n";

    private static final String ROW = "T-0002\tT-0001\tT\t{\"Domains\":{\"Include\":[\"CL\"]}}"
            + "\tSDTMIG 3.4\tT:T-0001\tr\tUNION\n";

    /** No register file (a synthetic fixture tree, the OSS twin): the empty map, marker or not. */
    @Test
    void anAbsentRegisterIsTheEmptyMap(@TempDir Path aDir) throws IOException
    {
        assertTrue(RuleIdMapPackaging
                .load(aDir.resolve("absent.tsv"), aDir.resolve("absent-baseline.tsv")).isEmpty());
        Path marker = write(aDir, "marker.tsv", "key\tvalue\nbaseline\tv1.0.0\n");
        assertTrue(RuleIdMapPackaging.load(aDir.resolve("absent.tsv"), marker).isEmpty());
    }


    /** A register with rows and no marker file fails the load: never a silent default. */
    @Test
    void aRegisterWithoutItsMarkerFailsTheLoad(@TempDir Path aDir) throws IOException
    {
        Path register = write(aDir, "merged-rule-ids.tsv", HEADER + ROW);
        assertThrows(IOException.class,
                () -> RuleIdMapPackaging.load(register, aDir.resolve("absent-baseline.tsv")));
    }


    /** The files load as their texts parse: a placed baseline ships the later row. */
    @Test
    void theFilesLoadAsTheirTextsParse(@TempDir Path aDir) throws IOException
    {
        Path register = write(aDir, "merged-rule-ids.tsv", HEADER + ROW);
        Path marker = write(aDir, "marker.tsv", "# a comment\nkey\tvalue\nbaseline\tv1.0.0\n");
        net.cumba.corej.authoring.RuleIdMapPackaging loaded = RuleIdMapPackaging.load(register,
                marker);
        assertEquals(List.of("T-0002"), loaded.oldIds());
        assertEquals(net.cumba.corej.authoring.RuleIdMapPackaging
                .parse(HEADER + ROW, "# a comment\nkey\tvalue\nbaseline\tv1.0.0\n")
                .rowsFor(List.of("T-0001")), loaded.rowsFor(List.of("T-0001")));
        assertFalse(loaded.rowsFor(List.of("T-0001")).isEmpty());
    }


    /**
     * The module's own registers load ({@code baseline none} today: recorded, nothing shipped). The
     * OSS twin carries no register: there the map is empty (PK-C9), and this class travels
     * byte-identical, so it asserts whichever case the module is.
     */
    @Test
    void theModuleRegistersLoad() throws IOException
    {
        Path module = CorpusPaths.moduleDir();
        net.cumba.corej.authoring.RuleIdMapPackaging loaded = RuleIdMapPackaging.load();
        if (!Files.isRegularFile(module.resolve(RuleIdMapPackaging.REGISTER)))
        {
            assertTrue(loaded.recordedIds().isEmpty(), "no register, nothing recorded");
            assertTrue(loaded.oldIds().isEmpty(), "no register, nothing shipped");
            return;
        }
        assertEquals(loaded.recordedIds(),
                net.cumba.corej.authoring.RuleIdMapPackaging.parse(
                        Files.readString(module.resolve(RuleIdMapPackaging.REGISTER),
                                StandardCharsets.UTF_8),
                        Files.readString(module.resolve(RuleIdMapPackaging.BASELINE),
                                StandardCharsets.UTF_8))
                        .recordedIds());
        assertFalse(loaded.recordedIds().isEmpty(), "the register records the merged ids");
    }


    private static Path write(Path aDir, String aName, String aText) throws IOException
    {
        Path p = aDir.resolve(aName);
        Files.writeString(p, aText, StandardCharsets.UTF_8);
        return p;
    }
}
