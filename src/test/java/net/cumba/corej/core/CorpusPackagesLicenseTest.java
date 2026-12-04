package net.cumba.corej.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.cumba.corej.authoring.CorpusLicenseText;
import net.cumba.corej.core.expr.convert.CorpusLicense;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Every generated corpus tree — {@code target/rules}, {@code target/rules-release} (what the data
 * archive ships) and {@code target/rules-define} — carries the licence: its {@code packages.json}
 * holds the {@code license} section ({@link CorpusLicense}) and a {@code LICENSE} file sits beside
 * it, byte-identical to the source tree's ({@code rules-src/LICENSE},
 * {@code rules-define-src/LICENSE}).
 *
 * <p>
 * ⚠ The manifest is read <b>raw</b> ({@code readTree}): both manifest records ignore unknown keys,
 * so a check through them could never go red ({@link #theRecordsCannotSeeTheSection}).
 * </p>
 */
class CorpusPackagesLicenseTest
{

    @Test
    void everyGeneratedTreeCarriesTheLicense() throws IOException
    {
        Path module = CorpusPaths.moduleDir();
        Path dataLicense = module.resolve("rules-src").resolve(CorpusLicense.FILE);
        Path defineLicense = module.resolve("rules-define-src").resolve(CorpusLicense.FILE);
        assertTree(CorpusPaths.rules(), dataLicense);
        assertTree(CorpusPaths.releaseRules(), dataLicense);
        assertTree(CorpusPaths.defineRules(), defineLicense);
    }


    /**
     * PK-C2 ({@code PLAN-feature-rule-editor-packaging}, RV-Q42-Q43 M5): the generators write the
     * licence section parsed from the corpus's own {@code LICENSE} by the authoring module's one
     * parser, while the define generator and this guard read {@link CorpusLicense}'s constants — so
     * the constants must state exactly what both source trees' {@code LICENSE} files say.
     */
    @Test
    void theConstantsAreWhatTheLicenseFilesSay() throws IOException
    {
        Path module = CorpusPaths.moduleDir();
        for (String tree : new String[]
        {
                "rules-src", "rules-define-src"
        })
        {
            CorpusLicenseText parsed = CorpusLicenseText.parse(Files.readString(
                    module.resolve(tree).resolve(CorpusLicense.FILE), StandardCharsets.UTF_8));
            assertEquals(CorpusLicense.COPYRIGHT, parsed.copyright(), tree + "/LICENSE line 1");
            assertEquals(CorpusLicense.SPDX, parsed.spdx(), tree + "/LICENSE line 5");
        }
    }


    /** The planted control of the section check: absent, altered and present. */
    @Test
    void theSectionCheckSeesAnAbsentOrAlteredSection()
    {
        String plain = "{\n  \"generatedFrom\" : \"rules-src\",\n  \"packages\" : [ ]\n}\n";
        assertFalse(CorpusLicense.carriesLicense(plain));
        String licensed = CorpusLicense.withLicense(plain);
        assertTrue(CorpusLicense.carriesLicense(licensed));
        assertTrue(licensed.startsWith("{\n  \"license\" : {"), licensed);
        assertEquals(licensed, CorpusLicense.withLicense(licensed), "idempotent");
        assertFalse(CorpusLicense.carriesLicense(licensed.replace("AGPL-3.0-only", "MIT")));
    }


    /** Why the guard reads the raw file: the lenient record loads the manifest either way. */
    @Test
    void theRecordsCannotSeeTheSection(@TempDir Path aDir) throws IOException
    {
        String plain = "{\n  \"generatedFrom\" : \"rules-src\",\n  \"packages\" : [ ]\n}\n";
        Path manifest = aDir.resolve(RulePackageManifest.FILE_NAME);
        Files.writeString(manifest, plain, StandardCharsets.UTF_8);
        RulePackageManifest without = RulePackageManifest.load(aDir);
        CorpusLicense.addTo(manifest);
        assertEquals(without, RulePackageManifest.load(aDir));
        assertTrue(
                CorpusLicense.carriesLicense(Files.readString(manifest, StandardCharsets.UTF_8)));
    }


    private static void assertTree(Path aTree, Path aSourceLicense) throws IOException
    {
        Path manifest = aTree.resolve(RulePackageManifest.FILE_NAME);
        assertTrue(Files.isRegularFile(manifest), "no " + manifest
                + " — the corpus is generated in process-test-classes; was it built?");
        assertTrue(CorpusLicense.carriesLicense(Files.readString(manifest, StandardCharsets.UTF_8)),
                manifest + " lacks the license section " + CorpusLicense.section());
        Path license = aTree.resolve(CorpusLicense.FILE);
        assertTrue(Files.isRegularFile(license), "no " + license);
        assertArrayEquals(Files.readAllBytes(aSourceLicense), Files.readAllBytes(license),
                license + " differs from " + aSourceLicense);
    }
}
