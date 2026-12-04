package net.cumba.corej.core.expr.convert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
     * twin turns off), {@code aGitProperties} as the build's git properties and no dirty override
     * (a {@code -Dcorpus.dirty} on the mvn command line reaches the test JVM too); the properties
     * are restored afterwards.
     */
    private static RulePackageManifest.Corpus provenanceFrom(Path aGitProperties) throws IOException
    {
        return provenanceFrom(aGitProperties, null);
    }


    /**
     * {@link #provenanceFrom(Path)} with {@code aDirtyOverride} as the
     * {@value RuleSourceBundleWriter#DIRTY_PROPERTY} property ({@code null}: not set).
     */
    private static RulePackageManifest.Corpus provenanceFrom(Path aGitProperties,
            @Nullable String aDirtyOverride)
        throws IOException
    {
        String switchBefore = System.getProperty(RuleSourceBundleWriter.PROVENANCE_PROPERTY);
        String gitBefore = System.getProperty(RuleSourceBundleWriter.GIT_PROPERTIES_PROPERTY);
        String dirtyBefore = System.getProperty(RuleSourceBundleWriter.DIRTY_PROPERTY);
        System.setProperty(RuleSourceBundleWriter.PROVENANCE_PROPERTY, "true");
        System.setProperty(RuleSourceBundleWriter.GIT_PROPERTIES_PROPERTY,
                aGitProperties.toString());
        restore(RuleSourceBundleWriter.DIRTY_PROPERTY, aDirtyOverride);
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
            restore(RuleSourceBundleWriter.DIRTY_PROPERTY, dirtyBefore);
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


    /**
     * PACK Q final review R2-H1: {@code build_distribution.sh --stack-version} rewrites the corpus
     * pom before the build, so a tagged release's {@code git.properties} says
     * {@code git.dirty=true} although the corpus is the committed tree. The script then passes
     * {@code corpus.dirty=false}, which the provenance records instead; without it (or blank, the
     * pom's default) {@code git.dirty} still decides, and anything but true / false is refused
     * rather than read as {@code false}.
     */
    @Test
    void theBuildCanOverrideTheDirtyFlagOfItsGitProperties(@TempDir Path aDir) throws IOException
    {
        Path git = aDir.resolve("git.properties");
        Files.writeString(git,
                "git.commit.id=0123456789abcdef0123456789abcdef01234567\n" + "git.dirty=true\n",
                StandardCharsets.UTF_8);
        RulePackageManifest.Corpus overridden = provenanceFrom(git, "false");
        assertEquals("false", String.valueOf(overridden.dirty()));
        assertEquals("0123456789abcdef0123456789abcdef01234567", overridden.commit());
        Object forced = provenanceFrom(git, "TRUE").dirty();
        assertEquals("true", String.valueOf(forced));

        Object blank = provenanceFrom(git, " ").dirty();
        assertEquals("true", String.valueOf(blank), "a blank override leaves git.dirty");
        Object unset = provenanceFrom(git, "${corpus.dirty}").dirty();
        assertEquals("true", String.valueOf(unset), "an unfiltered override leaves git.dirty");
        Object none = provenanceFrom(git).dirty();
        assertEquals("true", String.valueOf(none), "no override leaves git.dirty");

        assertThrows(IllegalArgumentException.class, () -> provenanceFrom(git, "no"));
    }
}
