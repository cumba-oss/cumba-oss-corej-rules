package net.cumba.corej.core.expr.convert;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import net.cumba.corej.core.expr.convert.SourceDocumentVocabulary.Document;
import net.cumba.corej.core.expr.convert.SourceDocumentVocabulary.IdColumn;
import org.jspecify.annotations.Nullable;

/**
 * Classifies every source reference of a rule into a typed {@link Ref}
 * ({@code PLAN-feature-rule-view-source-docs.md} RSD-C5), at corpus build, against the
 * {@link SourceDocumentVocabulary}.
 *
 * <p>
 * One reference per citation section part (the docs sidecar's {@code Citations}), per authority
 * reference (the check's {@code Standards[].Standards[].References[]}), per page locator of the
 * docs sidecar's top-level {@code Pages} and per Define-XML rule ({@code Sheet_Rule_Identifier}).
 * <b>Every kind is allowed only on its document kind and every locator must match a closed grammar,
 * matched whole:</b>
 * </p>
 * <ul>
 * <li>{@code SECTION} — a pdf (or html) part {@code \d+(\.\d+)*};</li>
 * <li>{@code NAMED_SECTION} — a pdf (or html) part that is one of the document's {@code domains},
 * matches its {@code appendixPattern}, or is one of its {@code namedSections};</li>
 * <li>{@code WORKBOOK_ROW} — an xlsx part matching one of the document's id columns (the column is
 * recorded); an xlsx part is a {@code ,}-separated id list, one reference per id;</li>
 * <li>{@code PAGE} — a locator of the sidecar's {@code Pages} ({@link #PAGE_LOCATOR}: {@code p. N},
 * {@code p. N–M}, {@code p. N:L}, {@code p. N:L–M}, {@code p. N:L–M:K}, {@code N} the 1-based page
 * index of the file of the edition the vocabulary records), on a pdf document that a citation under
 * the same reference key names;</li>
 * <li>{@code DOCUMENT} — an empty part, {@code —}, or one of the document's own aliases;</li>
 * <li>{@code NONE} — a document of kind {@code none} (an explicit "none" alias, the corpus's own
 * rules);</li>
 * <li>{@code UNRESOLVED} — anything else, kept with its authored text and a neutral reason.</li>
 * </ul>
 * <p>
 * Routing: a part is tried against its citation's document first; if nothing matches, a
 * {@code sectionPrefixes} prefix may route the rest to the named document. Joined citations split
 * {@code Document} and {@code Section} on {@code ;} and {@code |}: equal lengths pair positionally,
 * one document takes every part, and several documents with a different number of parts pair
 * nothing — each document yields a {@code DOCUMENT} reference with the reason "unpaired join".
 * Nothing is dropped and no authored string is rewritten; a reference with a reason belongs in the
 * exception register ({@code SourceReferenceCensusTest}).
 * </p>
 * <p>
 * ⚑ Coordinator call at P2 (recorded in the lane report): {@code SECTION} / {@code NAMED_SECTION}
 * are allowed on an html document too (CDASHIG 2.0, CDASH Model 1.0 exist only as web pages with
 * numbered headings).
 * </p>
 * <p>
 * <b>Pages.</b> A page locator is reference data a rule file carries apart from its citations: the
 * docs sidecar's top-level {@code Pages} maps a reference key of {@code Citations} to a list of
 * {@code {Document, Locators}}, {@code Document} the authored document of a citation under that
 * key. It is never a key inside a citation (the assembler re-joins citations into the rule, whose
 * citation keys the engine binds strictly). Each locator is one {@code PAGE} reference of origin
 * {@code CITATION}, carrying the document's first recorded edition (the data browser resolves a
 * page by edition). {@code Source.Rationale} is not read: the hand-written rationale is no
 * reference source (it left the rule files for the private rule catalog; its resolved pages were
 * lifted into {@code Pages}). {@link Origin#RATIONALE} stays, because bundles built before the lift
 * carry it and the data browser's reader names it.
 * </p>
 */
public final class SourceReferenceClassifier
{

    /** The reference kinds (RSD-C5). */
    public enum Kind
    {
        SECTION, NAMED_SECTION, WORKBOOK_ROW, PAGE, DOCUMENT, NONE, UNRESOLVED
    }


    /** Where a reference was authored. */
    public enum Origin
    {
        CITATION, AUTHORITY, RATIONALE, DEFINE
    }

    /** The reason of an unpaired join. */
    public static final String UNPAIRED = "unpaired join";

    /** The reason of a document spelling no document lists. */
    public static final String UNKNOWN_ALIAS = "unknown alias";

    /** The reason of a locator no grammar of its document matches. */
    public static final String NOT_IN_GRAMMAR = "id not in grammar";

    /** The reason of a {@code Pages} entry whose document no citation under its key names. */
    public static final String PAGE_NOT_CITED = "page document not cited under its key";

    /** The empty-section mark of the corpus. */
    private static final String DASH = "—";

    private static final Pattern SECTION = Pattern.compile("\\d+(\\.\\d+)*");

    private static final Pattern JOIN = Pattern.compile("[;|]");

    /**
     * A page locator of a sidecar's {@code Pages}: a page, an optional line, an optional end line
     * that may name its own page, or a page range ({@code p. N}, {@code p. N–M}, {@code p. N:L},
     * {@code p. N:L–M}, {@code p. N:L–M:K}); the docs schema's locator pattern is the same.
     */
    public static final Pattern PAGE_LOCATOR = Pattern
            .compile("p\\. \\d+(?::\\d+(?:–(?:\\d+:)?\\d+)?|–\\d+)?");

    private final SourceDocumentVocabulary vocabulary;

    /**
     * A classifier over one vocabulary.
     *
     * @param aVocabulary
     *            the vocabulary
     */
    public SourceReferenceClassifier(SourceDocumentVocabulary aVocabulary)
    {
        vocabulary = aVocabulary;
    }

    /**
     * One typed reference.
     *
     * @param kind
     *            the kind
     * @param origin
     *            where it was authored
     * @param documentKey
     *            the vocabulary key, {@code null} when unresolved to a document
     * @param authoredDocument
     *            the document as authored (a citation's part, an authority's
     *            {@code Origin Version}, the define rule's {@code Rule_Set})
     * @param locator
     *            the normalised locator (section, id, page), {@code null} for a whole document
     * @param authoredLocator
     *            the locator as authored ({@code ""} when none)
     * @param idColumn
     *            a workbook row's id column header
     * @param standardLeg
     *            the citation's standard leg, e.g. {@code CDISC|ADaMIG|1.3||CR1|1}
     * @param part
     *            {@code check} or {@code docs}: which text {@code line} indexes
     * @param line
     *            the 1-based line in that text
     * @param editionSha256
     *            a page reference's edition, when the vocabulary records one
     * @param reason
     *            why it belongs in the exception register, {@code null} when it does not
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Ref(@JsonProperty("kind") Kind kind, @JsonProperty("origin") Origin origin,
            @JsonProperty("documentKey") @Nullable String documentKey,
            @JsonProperty("authoredDocument") String authoredDocument,
            @JsonProperty("locator") @Nullable String locator,
            @JsonProperty("authoredLocator") String authoredLocator,
            @JsonProperty("idColumn") @Nullable String idColumn,
            @JsonProperty("standardLeg") @Nullable String standardLeg,
            @JsonProperty("part") String part, @JsonProperty("line") int line,
            @JsonProperty("editionSha256") @Nullable String editionSha256,
            @JsonProperty("reason") @Nullable String reason)
    {
    }

    // ------------------------------------------------------------------
    // a data rule
    // ------------------------------------------------------------------

    /**
     * Every reference of a data rule.
     *
     * @param aCheckText
     *            the authored check YAML
     * @param aCheckTree
     *            its parsed tree
     * @param aDocsText
     *            the authored docs YAML, {@code null} when the rule has none
     * @param aDocsTree
     *            its parsed tree
     * @return the references, in authored order: citations, authorities, pages
     */
    public List<Ref> classifyRule(String aCheckText, JsonNode aCheckTree,
            @Nullable String aDocsText, @Nullable JsonNode aDocsTree)
    {
        List<Ref> out = new ArrayList<>();
        List<Ref> pages = new ArrayList<>();
        if (aDocsText != null && aDocsTree != null)
        {
            Map<String, Integer> lines = scalarLines(aDocsText);
            pages(aDocsTree, lines, pages);
            JsonNode citations = aDocsTree.path("Citations");
            for (Map.Entry<String, JsonNode> leg : citations.properties())
            {
                int i = 0;
                for (JsonNode c : leg.getValue())
                {
                    String base = "/Citations/" + leg.getKey() + "/" + i;
                    int line = lines.getOrDefault(base + "/Section",
                            lines.getOrDefault(base + "/Document", 1));
                    citation(c.path("Document").asText(""), c.path("Section").asText(""),
                            leg.getKey(), line, out);
                    i++;
                }
            }
        }
        Map<String, Integer> checkLines = scalarLines(aCheckText);
        JsonNode orgs = aCheckTree.path("Standards");
        for (int o = 0; o < orgs.size(); o++)
        {
            JsonNode standards = orgs.get(o).path("Standards");
            for (int s = 0; s < standards.size(); s++)
            {
                JsonNode refs = standards.get(s).path("References");
                for (int r = 0; r < refs.size(); r++)
                {
                    JsonNode ref = refs.get(r);
                    String path = "/Standards/" + o + "/Standards/" + s + "/References/" + r;
                    int line = checkLines.getOrDefault(path + "/Rule_Identifier/Id",
                            checkLines.getOrDefault(path + "/Origin", 1));
                    authority(ref.path("Origin").asText("") + " " + ref.path("Version").asText(""),
                            ref.path("Rule_Identifier").path("Id").asText(""), line, out);
                }
            }
        }
        out.addAll(pages);
        return out;
    }


    private void citation(String aDocument, String aSection, String aLeg, int aLine, List<Ref> aOut)
    {
        List<String> docs = split(aDocument);
        List<String> parts = split(aSection);
        if (docs.size() > 1 && parts.size() != docs.size())
        {
            for (String d : docs)
            {
                Optional<Document> doc = vocabulary.byAlias(d);
                aOut.add(new Ref(doc.isPresent() ? Kind.DOCUMENT : Kind.UNRESOLVED, Origin.CITATION,
                        doc.map(Document::key).orElse(null), d, null, aSection, null, aLeg, "docs",
                        aLine, null, UNPAIRED));
            }
            return;
        }
        for (int i = 0; i < parts.size(); i++)
        {
            String d = docs.size() == 1 ? docs.get(0) : docs.get(i);
            Optional<Document> doc = vocabulary.byAlias(d);
            if (doc.isEmpty())
            {
                aOut.add(new Ref(Kind.UNRESOLVED, Origin.CITATION, null, d, null, parts.get(i),
                        null, aLeg, "docs", aLine, null, UNKNOWN_ALIAS));
                continue;
            }
            part(doc.get(), d, parts.get(i), Origin.CITATION, aLeg, "docs", aLine, aOut);
        }
    }


    private void authority(String aOriginVersion, String aId, int aLine, List<Ref> aOut)
    {
        Optional<Document> doc = vocabulary.byAlias(aOriginVersion);
        if (doc.isEmpty())
        {
            aOut.add(new Ref(Kind.UNRESOLVED, Origin.AUTHORITY, null, aOriginVersion, null, aId,
                    null, null, "check", aLine, null, UNKNOWN_ALIAS));
            return;
        }
        part(doc.get(), aOriginVersion, aId, Origin.AUTHORITY, null, "check", aLine, aOut);
    }


    /** One section part against one document, routing by prefix when nothing matches. */
    private void part(Document aDoc, String aAuthoredDoc, String aPart, Origin aOrigin,
            @Nullable String aLeg, String aText, int aLine, List<Ref> aOut)
    {
        String kind = aDoc.kindLower();
        if ("none".equals(kind))
        {
            aOut.add(new Ref(Kind.NONE, aOrigin, aDoc.key(), aAuthoredDoc, null, aPart, null, aLeg,
                    aText, aLine, null, null));
            return;
        }
        if (aPart.isEmpty() || DASH.equals(aPart) || aDoc.aliases().contains(aPart))
        {
            aOut.add(new Ref(Kind.DOCUMENT, aOrigin, aDoc.key(), aAuthoredDoc, null, aPart, null,
                    aLeg, aText, aLine, null, null));
            return;
        }
        if ("xlsx".equals(kind))
        {
            for (String token : aPart.split(",", -1))
            {
                String id = token.strip();
                Ref ref = workbookRow(aDoc, aAuthoredDoc, id, aOrigin, aLeg, aText, aLine);
                aOut.add(ref != null ? ref
                        : routed(aDoc, aAuthoredDoc, id, aOrigin, aLeg, aText, aLine));
            }
            return;
        }
        Ref ref = section(aDoc, aAuthoredDoc, aPart, aOrigin, aLeg, aText, aLine);
        aOut.add(
                ref != null ? ref : routed(aDoc, aAuthoredDoc, aPart, aOrigin, aLeg, aText, aLine));
    }


    private @Nullable Ref workbookRow(Document aDoc, String aAuthoredDoc, String aId,
            Origin aOrigin, @Nullable String aLeg, String aText, int aLine)
    {
        for (IdColumn column : aDoc.idColumns())
        {
            if (column.matches(aId))
            {
                return new Ref(Kind.WORKBOOK_ROW, aOrigin, aDoc.key(), aAuthoredDoc, aId, aId,
                        column.header(), aLeg, aText, aLine, null, null);
            }
        }
        return null;
    }


    private static @Nullable Ref section(Document aDoc, String aAuthoredDoc, String aPart,
            Origin aOrigin, @Nullable String aLeg, String aText, int aLine)
    {
        String kind = aDoc.kindLower();
        if (!"pdf".equals(kind) && !"html".equals(kind))
        {
            return null;
        }
        if (SECTION.matcher(aPart).matches())
        {
            return new Ref(Kind.SECTION, aOrigin, aDoc.key(), aAuthoredDoc, aPart, aPart, null,
                    aLeg, aText, aLine, null, null);
        }
        if (aDoc.domains().contains(aPart) || aDoc.isAppendix(aPart)
                || aDoc.namedSections().contains(aPart))
        {
            return new Ref(Kind.NAMED_SECTION, aOrigin, aDoc.key(), aAuthoredDoc, aPart, aPart,
                    null, aLeg, aText, aLine, null, null);
        }
        return null;
    }


    /** A part that names another document by a {@code sectionPrefixes} prefix, else unresolved. */
    private Ref routed(Document aDoc, String aAuthoredDoc, String aPart, Origin aOrigin,
            @Nullable String aLeg, String aText, int aLine)
    {
        int space = aPart.indexOf(' ');
        if (space > 0)
        {
            String target = vocabulary.sectionPrefixes().get(aPart.substring(0, space));
            Optional<Document> other = target == null ? Optional.empty() : vocabulary.byKey(target);
            if (other.isPresent())
            {
                String rest = aPart.substring(space + 1).strip();
                Ref ref = "xlsx".equals(other.get().kindLower())
                        ? workbookRow(other.get(), aAuthoredDoc, rest, aOrigin, aLeg, aText, aLine)
                        : section(other.get(), aAuthoredDoc, rest, aOrigin, aLeg, aText, aLine);
                if (ref != null)
                {
                    return new Ref(ref.kind(), ref.origin(), ref.documentKey(), aAuthoredDoc,
                            ref.locator(), aPart, ref.idColumn(), aLeg, aText, aLine, null, null);
                }
            }
        }
        return new Ref(Kind.UNRESOLVED, aOrigin, aDoc.key(), aAuthoredDoc, null, aPart, null, aLeg,
                aText, aLine, null, NOT_IN_GRAMMAR);
    }


    /**
     * The page references of a sidecar's top-level {@code Pages}: one per locator, each on the line
     * that holds it, typed {@code PAGE} only on a pdf document a citation under the same key names
     * and with a locator {@link #PAGE_LOCATOR} matches whole.
     */
    private void pages(JsonNode aDocsTree, Map<String, Integer> aLines, List<Ref> aOut)
    {
        JsonNode citations = aDocsTree.path("Citations");
        for (Map.Entry<String, JsonNode> leg : aDocsTree.path("Pages").properties())
        {
            List<String> citedHere = new ArrayList<>();
            citations.path(leg.getKey()).forEach(c -> citedHere.add(c.path("Document").asText("")));
            int i = 0;
            for (JsonNode entry : leg.getValue())
            {
                String base = "/Pages/" + leg.getKey() + "/" + i;
                String authored = entry.path("Document").asText("");
                Optional<Document> doc = Optional.empty();
                for (String part : split(authored))
                {
                    doc = vocabulary.byAlias(part);
                    if (doc.isPresent())
                    {
                        break;
                    }
                }
                int j = 0;
                for (JsonNode l : entry.path("Locators"))
                {
                    String locator = l.asText("");
                    int line = aLines.getOrDefault(base + "/Locators/" + j,
                            aLines.getOrDefault(base + "/Document", 1));
                    String reason = doc.isEmpty() ? UNKNOWN_ALIAS
                            : !citedHere.contains(authored) ? PAGE_NOT_CITED
                                    : !"pdf".equals(doc.get().kindLower())
                                            || !PAGE_LOCATOR.matcher(locator).matches()
                                                    ? NOT_IN_GRAMMAR
                                                    : null;
                    if (reason != null)
                    {
                        aOut.add(new Ref(Kind.UNRESOLVED, Origin.CITATION,
                                doc.map(Document::key).orElse(null), authored, null, locator, null,
                                leg.getKey(), "docs", line, null, reason));
                    }
                    else
                    {
                        Document d = doc.get();
                        aOut.add(new Ref(Kind.PAGE, Origin.CITATION, d.key(), authored, locator,
                                locator, null, leg.getKey(), "docs", line,
                                d.editions().isEmpty() ? null : d.editions().get(0).sha256(),
                                null));
                    }
                    j++;
                }
                i++;
            }
        }
    }

    // ------------------------------------------------------------------
    // a Define-XML rule
    // ------------------------------------------------------------------


    /**
     * The one reference of a Define-XML rule: its {@code Sheet_Rule_Identifier} as a row of the
     * workbook its {@code Rule_Set} names ({@code defineRuleSets}).
     *
     * @param aText
     *            the authored rule YAML
     * @param aTree
     *            its parsed tree
     * @return the reference
     */
    public Ref classifyDefineRule(String aText, JsonNode aTree)
    {
        String ruleSet = aTree.path("Rule_Set").asText("");
        String id = aTree.path("Sheet_Rule_Identifier").asText("");
        int line = scalarLines(aText).getOrDefault("/Sheet_Rule_Identifier", 1);
        String key = vocabulary.defineRuleSets().get(ruleSet);
        Optional<Document> doc = key == null ? Optional.empty() : vocabulary.byKey(key);
        if (doc.isEmpty())
        {
            return new Ref(Kind.UNRESOLVED, Origin.DEFINE, null, ruleSet, null, id, null, null,
                    "check", line, null, UNKNOWN_ALIAS);
        }
        Ref row = workbookRow(doc.get(), ruleSet, id, Origin.DEFINE, null, "check", line);
        return row != null ? row
                : new Ref(Kind.UNRESOLVED, Origin.DEFINE, doc.get().key(), ruleSet, null, id, null,
                        null, "check", line, null, NOT_IN_GRAMMAR);
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------


    private static List<String> split(String aText)
    {
        List<String> out = new ArrayList<>();
        for (String s : JOIN.split(aText, -1))
        {
            out.add(s.strip());
        }
        return out;
    }


    /**
     * The 1-based line of every scalar value of a YAML text, keyed by its JSON pointer
     * ({@code /Citations/<leg>/0/Section}).
     *
     * @param aYaml
     *            the YAML text
     * @return pointer → line
     */
    static Map<String, Integer> scalarLines(String aYaml)
    {
        Map<String, Integer> out = new HashMap<>();
        try (JsonParser p = new YAMLFactory().createParser(aYaml))
        {
            for (JsonToken t = p.nextToken(); t != null; t = p.nextToken())
            {
                if (t.isScalarValue())
                {
                    out.put(pointer(p), p.currentTokenLocation().getLineNr());
                }
            }
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
        return out;
    }


    /** The pointer of the current scalar, from the parser's own context chain. */
    private static String pointer(JsonParser aParser)
    {
        List<String> parts = new ArrayList<>();
        for (com.fasterxml.jackson.core.JsonStreamContext c = aParser.getParsingContext(); c != null
                && !c.inRoot(); c = c.getParent())
        {
            parts.add(0, c.inArray() ? String.valueOf(c.getCurrentIndex()) : c.getCurrentName());
        }
        return "/" + String.join("/", parts);
    }
}
