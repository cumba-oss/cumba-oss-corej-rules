package net.cumba.corej.core.expr.convert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.cumba.corej.core.RulePackageManifest;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link RuleSourceBundleWriter#provenance()} (Q11 review L1-4): what the build's
 * {@code git.properties} does not say is unknown - a build without them records no commit and an
 * UNKNOWN dirty flag ({@code null}, not written), never {@code false}, which would claim a clean
 * tree.
 */
class RuleSourceBundleProvenanceTest
{

    /**
     * The provenance with the switch on (the test JVM carries the build's own switch, which the OSS
     * twin turns off) and {@code aGitProperties} as the build's git properties; both properties are
     * restored afterwards.
     */
    private static RulePackageManifest.Corpus provenanceFrom(Path aGitProperties) throws IOException
    {
        String switchBefore = System.getProperty(RuleSourceBundleWriter.PROVENANCE_PROPERTY);
        String gitBefore = System.getProperty(RuleSourceBundleWriter.GIT_PROPERTIES_PROPERTY);
        System.setProperty(RuleSourceBundleWriter.PROVENANCE_PROPERTY, "true");
        System.setProperty(RuleSourceBundleWriter.GIT_PROPERTIES_PROPERTY,
                aGitProperties.toString());
        try
        {
            RulePackageManifest.Corpus corpus = RuleSourceBundleWriter.provenance();
            assertNotNull(corpus, "the switch is on");
            return corpus;
        }
        finally
        {
            restore(RuleSourceBundleWriter.PROVENANCE_PROPERTY, switchBefore);
            restore(RuleSourceBundleWriter.GIT_PROPERTIES_PROPERTY, gitBefore);
        }
    }


    private static void restore(String aProperty, @Nullable String aBefore)
    {
        if (aBefore == null)
        {
            System.clearProperty(aProperty);
        }
        else
        {
            System.setProperty(aProperty, aBefore);
        }
    }


    @Test
    void withoutGitPropertiesTheTreeStateIsUnknown(@TempDir Path aDir) throws IOException
    {
        RulePackageManifest.Corpus corpus = provenanceFrom(aDir.resolve("missing.properties"));
        assertNull(corpus.commit());
        Object dirty = corpus.dirty();
        assertNull(dirty, "unknown, not false");
    }


    @Test
    void gitPropertiesSayWhetherTheTreeWasDirty(@TempDir Path aDir) throws IOException
    {
        Path git = aDir.resolve("git.properties");
        Files.writeString(git,
                "git.commit.id=0123456789abcdef0123456789abcdef01234567\n"
                        + "git.commit.time=2026-12-04T06\\:11\\:01Z\ngit.dirty=true\n",
                StandardCharsets.UTF_8);
        RulePackageManifest.Corpus dirty = provenanceFrom(git);
        Object isDirty = dirty.dirty();
        assertEquals("true", String.valueOf(isDirty));
        assertEquals("0123456789abcdef0123456789abcdef01234567", dirty.commit());
        assertEquals("2026-12-04T06:11:01Z", dirty.commitTime());

        Files.writeString(git,
                "git.commit.id=0123456789abcdef0123456789abcdef01234567\n" + "git.dirty=false\n",
                StandardCharsets.UTF_8);
        Object clean = provenanceFrom(git).dirty();
        assertEquals("false", String.valueOf(clean));

        Files.writeString(git, "git.commit.id=0123456789abcdef0123456789abcdef01234567\n",
                StandardCharsets.UTF_8);
        Object unknown = provenanceFrom(git).dirty();
        assertNull(unknown, "a git.properties without git.dirty says nothing about the tree");
    }
}
