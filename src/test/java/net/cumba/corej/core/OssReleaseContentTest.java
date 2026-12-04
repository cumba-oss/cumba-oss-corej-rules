package net.cumba.corej.core;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import net.cumba.corej.core.expr.convert.RuleSourceBundleWriter;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * What this repository's corpus release leaves out, on purpose (owner ruling RSD-Q4 (b),
 * 2026-11-18: <i>"the public release does not need this, the OSS tools do not have these
 * links"</i>).
 *
 * <p>
 * The build writes the source bundle ({@code source/}, {@link RuleSourceBundleWriter}) into
 * {@code target/rules-release/} and {@code target/rules-define/} exactly as the internal corpus
 * does, so the census and the bundle checks run here too; but
 * </p>
 * <ul>
 * <li>the two assemblies ({@code src/assembly/dist.xml}, {@code src/assembly/rules-define.xml}) do
 * not include {@code source/}: applying each descriptor's includes to its generated tree selects no
 * file under {@code source/}, while the tree holds the bundle (so the exclusion is real, not an
 * absent directory);</li>
 * <li>the pom sets {@code corpus.provenance} to {@code false}, so no generated
 * {@code packages.json} and no {@code source/MANIFEST.json} carries a {@code corpus} key.</li>
 * </ul>
 * <p>
 * The internal twin pins the other side (bundle shipped, key present). Switching this release over
 * is the two includes and the property, and this class goes with them.
 * </p>
 */
class OssReleaseContentTest
{

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String CORPUS_KEY = "corpus";

    /**
     * Neither assembly ships {@code source/}: the files each descriptor's includes select from its
     * generated tree hold the packages and none of the bundle.
     */
    @Test
    void theReleaseZipsCarryNoSourceBundle()
        throws IOException, ParserConfigurationException, SAXException
    {
        assertReleaseExcludesSource("dist.xml", CorpusPaths.releaseRules(), "rules-release");
        assertReleaseExcludesSource("rules-define.xml", CorpusPaths.defineRules(), "rules-define");
    }


    /** No manifest the build writes carries the corpus provenance. */
    @Test
    void noGeneratedManifestCarriesTheCorpusProvenance() throws IOException
    {
        for (Path tree : List.of(CorpusPaths.rules(), CorpusPaths.releaseRules(),
                CorpusPaths.defineRules()))
        {
            JsonNode packages = JSON.readTree(tree.resolve("packages.json").toFile());
            assertTrue(packages.isObject() && packages.size() > 0,
                    tree + "/packages.json is empty");
            assertFalse(packages.has(CORPUS_KEY), tree + "/packages.json carries a corpus key");
        }
        for (Path tree : List.of(CorpusPaths.releaseRules(), CorpusPaths.defineRules()))
        {
            Path manifest = tree.resolve(RuleSourceBundleWriter.DIR)
                    .resolve(RuleSourceBundleWriter.MANIFEST);
            assertTrue(Files.isRegularFile(manifest), "the build writes " + manifest);
            assertFalse(JSON.readTree(manifest.toFile()).has(CORPUS_KEY),
                    manifest + " carries a corpus key");
        }
    }


    /** The switch itself: the pom turns the provenance off. */
    @Test
    void thePomTurnsTheProvenanceOff() throws IOException
    {
        String pom = Files.readString(CorpusPaths.moduleDir().resolve("pom.xml"), UTF_8);
        assertTrue(
                pom.contains("<" + RuleSourceBundleWriter.PROVENANCE_PROPERTY + ">false</"
                        + RuleSourceBundleWriter.PROVENANCE_PROPERTY + ">"),
                "pom.xml must set corpus.provenance to false (RSD-Q4 (b))");
    }


    private static void assertReleaseExcludesSource(String aDescriptor, Path aTree, String aDirName)
        throws IOException, ParserConfigurationException, SAXException
    {
        assertTrue(
                Files.isRegularFile(aTree.resolve(RuleSourceBundleWriter.DIR)
                        .resolve(RuleSourceBundleWriter.MANIFEST)),
                aTree + " holds no source bundle: the exclusion would be checking nothing");
        List<String> includes = includesOf(
                CorpusPaths.moduleDir().resolve("src").resolve("assembly").resolve(aDescriptor),
                "target/" + aDirName);
        assertFalse(includes.isEmpty(), aDescriptor + ": no fileSet over target/" + aDirName);
        List<PathMatcher> matchers = new ArrayList<>();
        for (String include : includes)
        {
            matchers.add(FileSystems.getDefault().getPathMatcher("glob:" + include));
        }
        Set<String> selected = new TreeSet<>();
        try (Stream<Path> files = Files.walk(aTree))
        {
            files.filter(Files::isRegularFile).map(aTree::relativize)
                    .filter(rel -> matchers.stream().anyMatch(m -> m.matches(rel)))
                    .forEach(rel -> selected.add(rel.toString().replace('\\', '/')));
        }
        assertTrue(selected.contains("packages.json"), aDescriptor + " selects " + selected);
        assertTrue(selected.size() > 2, aDescriptor + " selects no package: " + selected);
        List<String> source = selected.stream()
                .filter(p -> p.startsWith(RuleSourceBundleWriter.DIR + "/")).toList();
        assertEquals(List.of(), source, aDescriptor + " ships the source bundle");
        for (String include : includes)
        {
            assertFalse(include.contains(RuleSourceBundleWriter.DIR),
                    aDescriptor + " names " + include);
        }
    }


    private static List<String> includesOf(Path aDescriptor, String aDirectorySuffix)
        throws IOException, ParserConfigurationException, SAXException
    {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setNamespaceAware(true);
        Document document = factory.newDocumentBuilder().parse(aDescriptor.toFile());
        List<String> includes = new ArrayList<>();
        NodeList fileSets = document.getElementsByTagNameNS("*", "fileSet");
        for (int i = 0; i < fileSets.getLength(); i++)
        {
            Element fileSet = (Element) fileSets.item(i);
            NodeList directory = fileSet.getElementsByTagNameNS("*", "directory");
            if (directory.getLength() == 1
                    && directory.item(0).getTextContent().strip().endsWith(aDirectorySuffix))
            {
                NodeList include = fileSet.getElementsByTagNameNS("*", "include");
                for (int j = 0; j < include.getLength(); j++)
                {
                    includes.add(include.item(j).getTextContent().strip());
                }
            }
        }
        return includes;
    }
}
