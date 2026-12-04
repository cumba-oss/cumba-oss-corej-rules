package net.cumba.corej.core.expr.convert;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The source-document vocabulary {@code rules-src/source-documents.yaml}
 * ({@code PLAN-feature-rule-view-source-docs.md} RSD-C4): one entry per document a rule cites,
 * every {@code Document} / {@code Origin} spelling the corpus uses as an alias of exactly one key,
 * and per document the grammar its references are classified against
 * ({@link SourceReferenceClassifier}).
 *
 * <p>
 * The reader is <b>strict</b>: an unknown key anywhere fails the load, so the file holds the
 * allow-listed fields and nothing else (names, versions, hashes, page counts, id grammars, codes
 * and URLs — never document text).
 * </p>
 *
 * @param formatVersion
 *            the file's format version ({@value #FORMAT_VERSION})
 * @param sectionPrefixes
 *            a prefix in a section part that names another document, e.g. {@code TCG} → the FDA
 *            Study Data Technical Conformance Guide
 * @param defineRuleSets
 *            a Define-XML rule's {@code Rule_Set} → the key of the workbook its
 *            {@code Sheet_Rule_Identifier} is a row of
 * @param documents
 *            the documents
 */
public record SourceDocumentVocabulary(@JsonProperty("formatVersion") int formatVersion,
        @JsonProperty("sectionPrefixes") Map<String, String> sectionPrefixes,
        @JsonProperty("defineRuleSets") Map<String, String> defineRuleSets,
        @JsonProperty("documents") List<Document> documents)
{

    /** The vocabulary file, module-relative. */
    public static final Path FILE = Path.of("rules-src", "source-documents.yaml");

    /** The format version this reader understands. */
    public static final int FORMAT_VERSION = 1;

    /** The document kinds; {@code none} is a document that is no external document. */
    public static final List<String> KINDS = List.of("pdf", "xlsx", "html", "none");

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);

    public SourceDocumentVocabulary
    {
        sectionPrefixes = sectionPrefixes == null ? Map.of() : Map.copyOf(sectionPrefixes);
        defineRuleSets = defineRuleSets == null ? Map.of() : Map.copyOf(defineRuleSets);
        documents = documents == null ? List.of() : List.copyOf(documents);
    }


    /**
     * Reads the vocabulary.
     *
     * @param aFile
     *            the YAML file
     * @return the vocabulary
     * @throws IOException
     *             if it cannot be read, carries an unknown key, or is of another format version
     */
    public static SourceDocumentVocabulary load(Path aFile) throws IOException
    {
        SourceDocumentVocabulary v = YAML.readValue(aFile.toFile(), SourceDocumentVocabulary.class);
        if (v.formatVersion() != FORMAT_VERSION)
        {
            throw new IOException(aFile + ": format version " + v.formatVersion()
                    + ", this reader understands " + FORMAT_VERSION);
        }
        return v;
    }


    /** Reads {@link #FILE} against the module directory (the working directory of the build). */
    public static SourceDocumentVocabulary load() throws IOException
    {
        return load(FILE);
    }


    /**
     * The document an authored spelling names, matched whole (trimmed, case kept).
     *
     * @param aAlias
     *            a {@code Document} part or an authority's {@code Origin + " " + Version}
     * @return the document, empty for a spelling no document lists
     */
    public Optional<Document> byAlias(String aAlias)
    {
        String wanted = aAlias.strip();
        return documents.stream().filter(d -> d.aliases().contains(wanted)).findFirst();
    }


    /**
     * The document of a key.
     *
     * @param aKey
     *            the key
     * @return the document, empty for an unknown key
     */
    public Optional<Document> byKey(String aKey)
    {
        return documents.stream().filter(d -> d.key().equals(aKey)).findFirst();
    }


    /**
     * Every alias → the keys that list it, in file order; an injective vocabulary has one key per
     * alias.
     *
     * @return alias → keys
     */
    public Map<String, List<String>> aliasOwners()
    {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (Document d : documents)
        {
            for (String a : d.aliases())
            {
                out.computeIfAbsent(a, _ -> new java.util.ArrayList<>()).add(d.key());
            }
        }
        return out;
    }

    /**
     * One document.
     *
     * @param key
     *            the stable key, e.g. {@code SDTMIG/3.4}
     * @param publisher
     *            CDISC, FDA, PMDA (P-300 for the two {@code none} documents)
     * @param title
     *            the document's public name
     * @param version
     *            its version
     * @param kind
     *            one of {@link #KINDS}
     * @param landingPage
     *            the publisher's public page, https; {@code null} for a {@code none} document
     * @param aliases
     *            every spelling the corpus uses for it
     * @param editions
     *            the editions known by hash (the ones the corpus's page references index)
     * @param appendixPattern
     *            a pdf's appendix grammar (anchored)
     * @param domains
     *            the domain codes a pdf is cited with
     * @param namedSections
     *            the named headings a pdf is cited with
     * @param sheets
     *            an xlsx's sheets and their id columns
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Document(@JsonProperty("key") String key,
            @JsonProperty("publisher") String publisher, @JsonProperty("title") String title,
            @JsonProperty("version") String version, @JsonProperty("kind") String kind,
            @JsonProperty("landingPage") @Nullable String landingPage,
            @JsonProperty("aliases") List<String> aliases,
            @JsonProperty("editions") List<Edition> editions,
            @JsonProperty("appendixPattern") @Nullable String appendixPattern,
            @JsonProperty("domains") List<String> domains,
            @JsonProperty("namedSections") List<String> namedSections,
            @JsonProperty("sheets") List<Sheet> sheets)
    {

        public Document
        {
            aliases = aliases == null ? List.of() : List.copyOf(aliases);
            editions = editions == null ? List.of() : List.copyOf(editions);
            domains = domains == null ? List.of() : List.copyOf(domains);
            namedSections = namedSections == null ? List.of() : List.copyOf(namedSections);
            sheets = sheets == null ? List.of() : List.copyOf(sheets);
        }


        /** Whether a pdf's appendix grammar matches a part whole. */
        boolean isAppendix(String aPart)
        {
            return appendixPattern != null
                    && Pattern.compile(appendixPattern).matcher(aPart).matches();
        }


        /** The id columns of all sheets, in file order. */
        List<IdColumn> idColumns()
        {
            return sheets.stream().flatMap(s -> s.idColumns().stream()).toList();
        }


        /** {@code kind}, lower-cased. */
        String kindLower()
        {
            return kind.toLowerCase(Locale.ROOT);
        }
    }


    /**
     * An edition known by its hash.
     *
     * @param sha256
     *            the file's SHA-256, lower-case hex
     * @param pages
     *            its page count, when known
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Edition(@JsonProperty("sha256") String sha256,
            @JsonProperty("pages") @Nullable Integer pages)
    {
    }


    /**
     * A workbook sheet.
     *
     * @param name
     *            the sheet's name
     * @param idColumns
     *            its id columns
     */
    public record Sheet(@JsonProperty("name") String name,
            @JsonProperty("idColumns") List<IdColumn> idColumns)
    {

        public Sheet
        {
            idColumns = idColumns == null ? List.of() : List.copyOf(idColumns);
        }
    }


    /**
     * An id column of a sheet.
     *
     * @param header
     *            the column's header text
     * @param role
     *            "rule" for the publisher's own rule ids, "publisher" for the ids of the rules
     *            another publisher wrote that the rows implement
     * @param idPattern
     *            the id grammar, matched whole
     * @param multiValued
     *            whether a cell may hold several ids
     * @param separator
     *            the separator of a multi-valued cell
     */
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    public record IdColumn(@JsonProperty("header") String header, @JsonProperty("role") String role,
            @JsonProperty("idPattern") String idPattern,
            @JsonProperty("multiValued") boolean multiValued,
            @JsonProperty("separator") @Nullable String separator)
    {

        /** Whether the grammar matches an id whole. */
        boolean matches(String aId)
        {
            return Pattern.compile(idPattern).matcher(aId).matches();
        }
    }
}
