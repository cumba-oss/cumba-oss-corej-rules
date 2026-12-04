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
import java.util.regex.Matcher;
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
 * reference (the check's {@code Standards[].Standards[].References[]}), per page in
 * {@code Source.Rationale} ({@code p. N} / {@code pp. N} / {@code p. N–M} / {@code p. N:L(–L)} /
 * {@code p. N:L–M:K}, and each page of a list {@code pp. N, M, K–J}) and per Define-XML rule
 * ({@code Sheet_Rule_Identifier}). <b>Every kind is allowed only on its document kind and every
 * locator must match a closed grammar, matched whole:</b>
 * </p>
 * <ul>
 * <li>{@code SECTION} — a pdf (or html) part {@code \d+(\.\d+)*};</li>
 * <li>{@code NAMED_SECTION} — a pdf (or html) part that is one of the document's {@code domains},
 * matches its {@code appendixPattern}, or is one of its {@code namedSections};</li>
 * <li>{@code WORKBOOK_ROW} — an xlsx part matching one of the document's id columns (the column is
 * recorded); an xlsx part is a {@code ,}-separated id list, one reference per id;</li>
 * <li>{@code PAGE} — a {@code p. N[:L]} (or {@code pp.}) in a Rationale, {@code N} the 1-based page
 * index of the file of the edition the vocabulary records; a line range may end on a later page
 * ({@code p. 7:42-8:3}: page 7 line 42 to page 8 line 3, the locator {@code p. 7:42–8:3}); a page
 * range without lines keeps its end page ({@code pp. 101-102}: the locator {@code p. 101–102}); a
 * page-only list is one reference per page ({@code pp. 107, 108, 115–116}: {@code p. 107},
 * {@code p. 108}, {@code p. 115–116}), each with the whole list as its authored locator;</li>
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
 * ⚑ Coordinator calls at P2 (recorded in the lane report): {@code SECTION} / {@code NAMED_SECTION}
 * are allowed on an html document too (CDASHIG 2.0, CDASH Model 1.0 exist only as web pages with
 * numbered headings); a {@code PAGE} reference names no document of its own, so its document is the
 * one a {@code <name> <version>} just before it names, else the highest version of the rule's
 * single cited pdf series (the sweep's primary source), else it is unresolved.
 * </p>
 * <p>
 * ⚑ Q11 review H1-1 / M1-1: a bare {@code <version>} just before a page ({@code 3.1 p. 99},
 * {@code 3.3 (p. 113)}, the corpus's way of citing the same sentence in several editions) names
 * that version of the cited series — the series the rule's citations name, or a {@code <name>
 * <version>} earlier in the Rationale names — never the latest edition. One such document is the
 * page's; none ({@value #PAGE_VERSION_UNKNOWN}) or more than one ({@value #PAGE_VERSION_AMBIGUOUS})
 * leave it unresolved, for the register. A number after a section word ({@code section 2.1
 * (p. 6)}, {@code Table 3.2 p. 9}) is a section, not a version. {@code pp.} is a page as {@code p.}
 * is, so a name before it is seen.
 * </p>
 * <p>
 * ⚑ Q11 fold A2 (L-a, L-d): a section word governs a number list after it ({@code Figures 2.5.2 and
 * 2.5.8 (p. 9)}, {@code Tables 3.1, 3.2 & 3.3 p. 5}: figures and tables, never an edition). A page
 * list is read as the workbook id list is (one reference per element, the precedent of
 * {@code WORKBOOK_ROW}); its elements share the document of its first page. A number after a comma
 * that is followed by {@code .digit} or {@code :digit} ({@code p. 171, 3.4 p. 177}) is a version or
 * a line, never a page of the list.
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

    /** The reason of a page reference whose document cannot be told. */
    public static final String PAGE_WITHOUT_DOCUMENT = "page without document";

    /** The reason of a page after a version no cited series publishes as a pdf. */
    public static final String PAGE_VERSION_UNKNOWN = "page version not in the vocabulary";

    /** The reason of a page after a version more than one cited series publishes as a pdf. */
    public static final String PAGE_VERSION_AMBIGUOUS = "page version ambiguous";

    /** The empty-section mark of the corpus. */
    private static final String DASH = "—";

    private static final Pattern SECTION = Pattern.compile("\\d+(\\.\\d+)*");

    private static final Pattern JOIN = Pattern.compile("[;|]");

    /**
     * A page reference: {@code p.} or {@code pp.}, the page, then either an optional line, an
     * optional end line, which may name its own page ({@code 214:38–216:22}: groups 3 and 4), and a
     * list of further page:line items joined by a comma or {@code and} (group 5, {@link #LINE_ITEM}
     * each), or an optional end page (group 6) and a list of further pages or page ranges (group 7,
     * {@link #PAGE_ITEM} each).
     */
    public static final Pattern PAGE = Pattern
            .compile("pp?\\. ?(\\d+)(?::(\\d+)(?:[–-](?:(\\d+):)?(\\d+))?"
                    + "((?:(?:,|\\s+and)\\s*\\d+:\\d+(?:[–-](?:\\d+:)?\\d+)?)*)"
                    + "|(?:[–-](\\d+)(?!\\d|:\\d))?((?:,\\s*\\d+(?:[–-]\\d+)?(?!\\d|[.:]\\d))*))");

    /** One element of a page list (group 7 of {@link #PAGE}): a page and an optional end page. */
    public static final Pattern PAGE_ITEM = Pattern.compile("(\\d+)(?:[–-](\\d+))?");

    /**
     * One element of a line list (group 5 of {@link #PAGE}): a page, a line and an optional end
     * line, which may name its own page.
     */
    public static final Pattern LINE_ITEM = Pattern
            .compile("(\\d+):(\\d+)(?:[–-](?:(\\d+):)?(\\d+))?");

    /** A {@code <name> v<version>} or {@code <name> <version>} just before a page reference. */
    private static final Pattern NAMED_BEFORE = Pattern
            .compile("([A-Z][A-Za-z-]+) v?(\\d+(?:\\.\\d+)+)\\W{0,4}$");

    /** A {@code <name> v<version>} or {@code <name> <version>} anywhere. */
    private static final Pattern NAMED = Pattern.compile("([A-Z][A-Za-z-]+) v?(\\d+(?:\\.\\d+)+)");

    /**
     * A bare version just before a page reference ({@code 3.1 p.}, {@code 3.3 (p.},
     * {@code 3.2, p.}).
     */
    public static final Pattern VERSION_BEFORE = Pattern
            .compile("(?:^|[^\\w.])v?(\\d+(?:\\.\\d+)+)[\\s(,;]{1,4}$");

    /**
     * A word after which a dotted number is a section, table or figure, not a version. A number
     * list after the word belongs to it only when it ends in {@code and} or {@code &}
     * ({@code Tables 3.1, 3.2 and 3.3 p.}), or, after a plural word, also when it ends in a comma
     * ({@code Tables 3.1, 3.2 p.}); a single number and a comma ({@code §4.5.7, 3.3 p.}) closes the
     * section reference, so the next number is a version again (Q11 fold A3 F1). Only a whole word
     * counts: a letter before it ({@code narrow}, {@code acceptable}, {@code midstep}) leaves the
     * number a version (PACK Q final review R2-L1).
     */
    public static final Pattern SECTION_WORD = Pattern.compile(
            "(?i)(?<![A-Za-z])(?:(?:table|tables|section|sections|figure|figures|appendix|example"
                    + "|assumption" + "|chapter|item|step|row|§)\\s*v?"
                    + "(?:(?:[\\d.]+\\s*,\\s*)*[\\d.]+\\s*(?:and|&)\\s*)?"
                    + "|(?:tables|sections|figures)\\s*v?(?:[\\d.]+\\s*,\\s*)+)$");

    /** How far back a name or a version is looked for before a page reference. */
    public static final int LOOK_BACK = 48;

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
     * @return the references, in authored order: citations, authorities, Rationale pages
     */
    public List<Ref> classifyRule(String aCheckText, JsonNode aCheckTree,
            @Nullable String aDocsText, @Nullable JsonNode aDocsTree)
    {
        List<Ref> out = new ArrayList<>();
        List<Document> cited = new ArrayList<>();
        if (aDocsText != null && aDocsTree != null)
        {
            Map<String, Integer> lines = scalarLines(aDocsText);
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
                            leg.getKey(), line, out, cited);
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
        String rationale = aCheckTree.path("Source").path("Rationale").asText("");
        if (!rationale.isEmpty())
        {
            pages(aCheckText, rationale, checkLines.getOrDefault("/Source/Rationale", 1), cited,
                    out);
        }
        return out;
    }


    private void citation(String aDocument, String aSection, String aLeg, int aLine, List<Ref> aOut,
            List<Document> aCited)
    {
        List<String> docs = split(aDocument);
        List<String> parts = split(aSection);
        if (docs.size() > 1 && parts.size() != docs.size())
        {
            for (String d : docs)
            {
                Optional<Document> doc = vocabulary.byAlias(d);
                doc.ifPresent(aCited::add);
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
            aCited.add(doc.get());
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


    /** The page references of a Rationale, each on the line of the check text that holds it. */
    private void pages(String aCheckText, String aRationale, int aRationaleLine,
            List<Document> aCited, List<Ref> aOut)
    {
        String[] lines = aCheckText.split("\n", -1);
        int searchFrom = Math.max(0, aRationaleLine - 1);
        Matcher m = PAGE.matcher(aRationale);
        while (m.find())
        {
            String authored = m.group();
            PageDocument found = pageDocument(aRationale.substring(0, m.start()), aCited);
            Document doc = found.document();
            // a list may be folded over two lines of the YAML: then its first page's line
            int list = m.group(5) != null ? 5 : 7;
            String head = authored.substring(0, m.start(list) - m.start());
            int line = aRationaleLine;
            for (String needle : new String[]
            {
                    authored, head
            })
            {
                int at = lineOf(lines, searchFrom, needle);
                if (at >= 0)
                {
                    line = at + 1;
                    searchFrom = at;
                    break;
                }
            }
            List<String> locators = new ArrayList<>();
            locators.add(pageLocator(m));
            if (m.group(5) != null)
            {
                Matcher item = LINE_ITEM.matcher(m.group(5));
                while (item.find())
                {
                    locators.add(pageLocator(item));
                }
            }
            else
            {
                Matcher item = PAGE_ITEM.matcher(m.group(7));
                while (item.find())
                {
                    locators.add("p. " + item.group(1)
                            + (item.group(2) == null ? "" : "–" + item.group(2)));
                }
            }
            for (String locator : locators)
            {
                if (doc == null)
                {
                    aOut.add(new Ref(Kind.UNRESOLVED, Origin.RATIONALE, null, "", null, authored,
                            null, null, "check", line, null, found.reason()));
                    continue;
                }
                String edition = doc.editions().isEmpty() ? null : doc.editions().get(0).sha256();
                aOut.add(new Ref(Kind.PAGE, Origin.RATIONALE, doc.key(),
                        doc.aliases().isEmpty() ? "" : doc.aliases().get(0), locator, authored,
                        null, null, "check", line, edition, null));
            }
        }
    }


    /** The first line at or after {@code aFrom} that holds {@code aNeedle}, else -1. */
    private static int lineOf(String[] aLines, int aFrom, String aNeedle)
    {
        for (int i = aFrom; i < aLines.length; i++)
        {
            if (aLines[i].contains(aNeedle))
            {
                return i;
            }
        }
        return -1;
    }


    /**
     * The normalised locator of a page match's first page, or of a {@link #LINE_ITEM}:
     * {@code p. N}, {@code p. N–M}, {@code p. N:L}, {@code p. N:L–K} or {@code p. N:L–M:K}.
     */
    static String pageLocator(Matcher aPage)
    {
        StringBuilder sb = new StringBuilder("p. ").append(aPage.group(1));
        if (aPage.group(2) != null)
        {
            sb.append(':').append(aPage.group(2));
            if (aPage.group(4) != null)
            {
                sb.append('–');
                if (aPage.group(3) != null)
                {
                    sb.append(aPage.group(3)).append(':');
                }
                sb.append(aPage.group(4));
            }
        }
        else if (aPage.groupCount() >= 6 && aPage.group(6) != null)
        {
            sb.append('–').append(aPage.group(6));
        }
        return sb.toString();
    }


    /**
     * The version a page reference is directly preceded by ({@link #VERSION_BEFORE}), unless a
     * section word precedes the number ({@link #SECTION_WORD}).
     *
     * @param aBefore
     *            the Rationale text before the page reference
     * @return the version, {@code null} when none
     */
    public static @Nullable String versionBefore(String aBefore)
    {
        String tail = tail(aBefore);
        Matcher bare = VERSION_BEFORE.matcher(tail);
        if (!bare.find() || SECTION_WORD.matcher(tail.substring(0, bare.start(1))).find())
        {
            return null;
        }
        return bare.group(1);
    }


    private static String tail(String aBefore)
    {
        return aBefore.length() > LOOK_BACK ? aBefore.substring(aBefore.length() - LOOK_BACK)
                : aBefore;
    }

    /** A page reference's document, or why it has none. */
    private record PageDocument(@Nullable Document document, @Nullable String reason)
    {
    }

    /**
     * RSD-C5 PAGE: the named document just before; else the cited series' document of a bare
     * version just before (H1-1); else the rule's single cited pdf series.
     */
    private PageDocument pageDocument(String aBefore, List<Document> aCited)
    {
        Matcher named = NAMED_BEFORE.matcher(tail(aBefore));
        if (named.find())
        {
            Optional<Document> doc = vocabulary.byAlias(named.group(1) + " v" + named.group(2));
            if (doc.isPresent() && "pdf".equals(doc.get().kindLower()))
            {
                return new PageDocument(doc.get(), null);
            }
        }
        String version = versionBefore(aBefore);
        if (version != null)
        {
            return byVersion(version, aBefore, aCited);
        }
        Map<String, Document> latest = new HashMap<>();
        for (Document d : aCited)
        {
            if (!"pdf".equals(d.kindLower()))
            {
                continue;
            }
            latest.merge(series(d), d,
                    (a, b) -> compareVersions(a.version(), b.version()) >= 0 ? a : b);
        }
        return latest.size() == 1 ? new PageDocument(latest.values().iterator().next(), null)
                : new PageDocument(null, PAGE_WITHOUT_DOCUMENT);
    }


    /**
     * The pdf document of {@code aVersion} in the series the rule cites or the Rationale names
     * before the page: exactly one, else none with the reason.
     */
    private PageDocument byVersion(String aVersion, String aBefore, List<Document> aCited)
    {
        java.util.Set<String> series = new java.util.TreeSet<>();
        for (Document d : aCited)
        {
            if ("pdf".equals(d.kindLower()))
            {
                series.add(series(d));
            }
        }
        Matcher named = NAMED.matcher(aBefore);
        while (named.find())
        {
            vocabulary.byAlias(named.group(1) + " v" + named.group(2))
                    .filter(d -> "pdf".equals(d.kindLower())).ifPresent(d -> series.add(series(d)));
        }
        List<Document> hits = new ArrayList<>();
        for (String s : series)
        {
            vocabulary.byKey(s + "/" + aVersion).filter(d -> "pdf".equals(d.kindLower()))
                    .ifPresent(hits::add);
        }
        if (hits.size() == 1)
        {
            return new PageDocument(hits.get(0), null);
        }
        return new PageDocument(null,
                hits.isEmpty() ? PAGE_VERSION_UNKNOWN : PAGE_VERSION_AMBIGUOUS);
    }


    private static String series(Document aDoc)
    {
        return aDoc.key().substring(0, aDoc.key().indexOf('/'));
    }


    private static int compareVersions(String a, String b)
    {
        String[] x = a.split("\\.", -1);
        String[] y = b.split("\\.", -1);
        for (int i = 0; i < Math.max(x.length, y.length); i++)
        {
            int p = i < x.length && x[i].matches("\\d+") ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length && y[i].matches("\\d+") ? Integer.parseInt(y[i]) : 0;
            if (p != q)
            {
                return Integer.compare(p, q);
            }
        }
        return 0;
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
