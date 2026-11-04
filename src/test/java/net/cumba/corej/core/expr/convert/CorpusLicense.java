package net.cumba.corej.core.expr.convert;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Map;
import net.cumba.corej.core.LfOutput;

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
 */
public final class CorpusLicense
{

    /** The top-level key of the section. */
    public static final String KEY = "license";

    /** The copyright statement. */
    public static final String COPYRIGHT = "Copyright (C) 2025-2026 P-300.com";

    /** The SPDX identifier of the corpus licence. */
    public static final String SPDX = "AGPL-3.0-only";

    /** The licence file shipped beside the manifest. */
    public static final String FILE = "LICENSE";

    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .defaultPrettyPrinter(LfOutput.prettyPrinter()).build();

    private CorpusLicense()
    {
    }


    /** The section itself: {@code {"copyright": …, "spdx": …, "file": "LICENSE"}}. */
    public static ObjectNode section()
    {
        ObjectNode s = JSON.createObjectNode();
        s.put("copyright", COPYRIGHT);
        s.put("spdx", SPDX);
        s.put("file", FILE);
        return s;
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
        try
        {
            JsonNode root = JSON.readTree(aManifestJson);
            if (!(root instanceof ObjectNode obj))
            {
                throw new IllegalArgumentException("a manifest is a JSON object");
            }
            ObjectNode out = JSON.createObjectNode();
            out.set(KEY, section());
            for (Iterator<Map.Entry<String, JsonNode>> it = obj.fields(); it.hasNext();)
            {
                Map.Entry<String, JsonNode> e = it.next();
                if (!KEY.equals(e.getKey()))
                {
                    out.set(e.getKey(), e.getValue());
                }
            }
            return JSON.writeValueAsString(out) + "\n";
        }
        catch (JsonProcessingException e)
        {
            throw new UncheckedIOException(e);
        }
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
        try
        {
            return section().equals(JSON.readTree(aManifestJson).get(KEY));
        }
        catch (JsonProcessingException e)
        {
            return false;
        }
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
        Files.copy(aLicense, aTree.resolve(FILE),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
}
