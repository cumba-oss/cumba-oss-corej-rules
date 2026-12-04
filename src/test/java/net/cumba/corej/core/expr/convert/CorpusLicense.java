package net.cumba.corej.core.expr.convert;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.cumba.corej.authoring.CorpusLicenseText;

/**
 * The licence section of a generated {@code packages.json} — the data corpus's
 * ({@code target/rules}, {@code target/rules-release}) and the Define-XML corpus's
 * ({@code target/rules-define}): a top-level {@code "license"} object naming the copyright holder,
 * the SPDX identifier and the licence file that ships beside the manifest.
 *
 * <p>
 * ⚠ It lives <b>only</b> in {@code packages.json}. Every engine refuses an unknown top-level key in
 * a {@code rules-*.json} / {@code rules-define-*.json} package, while both manifest records read
 * with unknown keys ignored, so the section rides on the one file the engine resolves every package
 * through. For the same reason it is injected into the serialised manifest (a JSON tree edit),
 * never as a component of the manifest records, and its guard reads the raw file: a record would
 * drop the section on read and on write alike.
 * </p>
 *
 * <p>
 * ⭐ Since {@code PLAN-feature-rule-editor-packaging} P2 the section is built by the engine's
 * {@code cumba-corej-authoring} module ({@link CorpusLicenseText}), whose values the generators
 * parse from the corpus's own {@code rules-src/LICENSE} (PK-C2). The two constants stay here as the
 * corpus's statement of its licence, and {@code CorpusPackagesLicenseTest} pins them against that
 * parse; the methods delegate to a {@link CorpusLicenseText} of the constants.
 * </p>
 */
public final class CorpusLicense
{

    /** The top-level key of the section. */
    public static final String KEY = CorpusLicenseText.KEY;

    /** The copyright statement. */
    public static final String COPYRIGHT = "Copyright (C) 2025-2026 P-300.com";

    /** The SPDX identifier of the corpus licence. */
    public static final String SPDX = "AGPL-3.0-only";

    /** The licence file shipped beside the manifest. */
    public static final String FILE = CorpusLicenseText.FILE;

    /** The licence of the two constants. */
    private static final CorpusLicenseText TEXT = new CorpusLicenseText(COPYRIGHT, SPDX);

    private CorpusLicense()
    {
    }


    /** The section itself: {@code {"copyright": …, "spdx": …, "file": "LICENSE"}}. */
    public static ObjectNode section()
    {
        return TEXT.section();
    }


    /**
     * {@code aManifestJson} with the section as its first key, every other key kept in order; a
     * section already present is replaced. Serialised as the manifest writers do (indented, one
     * trailing newline).
     *
     * @param aManifestJson
     *            a serialised manifest (a JSON object)
     * @return the manifest text with the section
     */
    public static String withLicense(String aManifestJson)
    {
        return TEXT.withLicense(aManifestJson);
    }


    /**
     * Rewrites {@code aManifest} in place with the section ({@link #withLicense}).
     *
     * @param aManifest
     *            a {@code packages.json}
     * @throws IOException
     *             if it cannot be read or written
     */
    public static void addTo(Path aManifest) throws IOException
    {
        Files.writeString(aManifest,
                withLicense(Files.readString(aManifest, StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8);
    }


    /**
     * Whether the raw manifest text carries exactly the section ({@code readTree}, never the
     * manifest records, which ignore unknown keys).
     *
     * @param aManifestJson
     *            a manifest's raw text
     * @return {@code true} when the {@code license} object equals {@link #section()}
     */
    public static boolean carriesLicense(String aManifestJson)
    {
        return TEXT.carriesLicense(aManifestJson);
    }


    /**
     * Copies the licence file into a generated corpus tree.
     *
     * @param aLicense
     *            the source licence file ({@code rules-src/LICENSE} or
     *            {@code rules-define-src/LICENSE})
     * @param aTree
     *            the generated tree ({@code target/rules}, …)
     * @throws IOException
     *             if the copy fails
     */
    public static void copyFile(Path aLicense, Path aTree) throws IOException
    {
        Files.copy(aLicense, aTree.resolve(FILE), StandardCopyOption.REPLACE_EXISTING);
    }
}
