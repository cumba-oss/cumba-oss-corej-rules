package net.cumba.corej.define.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import javax.xml.parsers.ParserConfigurationException;
import net.cumba.cdisc.define.DefineDomIo;
import net.cumba.corej.core.SuppressFBWarnings;
import net.cumba.corej.define.conformance.eval.DocumentContext;
import net.cumba.corej.define.conformance.eval.RuleEvaluator;
import net.cumba.corej.define.conformance.eval.RuleResult;
import net.cumba.corej.define.conformance.library.LibraryProvider;
import net.cumba.corej.define.conformance.report.ConformanceFinding;
import net.cumba.corej.define.conformance.report.ExecutionStatus;
import net.cumba.corej.define.conformance.rule.ConformanceRule;
import net.cumba.corej.define.conformance.rule.RuleRepository;
import net.cumba.corej.define.conformance.tree.ElementNodeBuilder;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.xml.sax.SAXException;

/**
 * {@code DEFINE-XML-9002} (minted, rule round 2026-10-15-b batch 2; sheet issue #345): the
 * {@code def:CommentDef} a SEND variable's {@code ItemDef} references does not merely copy the
 * SENDIG's CDISC Notes for the variable (SENDIG 3.1.1 section 3.2.2 rules out a comment that only
 * repeats the CDISC Notes). The kind {@code library_variable_description_copied} compares the
 * comment's English text with the Library description, whitespace collapsed, letter case kept; the
 * rule's {@code when:} holds it to a SEND define (SDTMIG has no such sentence).
 *
 * <p>
 * The cases bind {@link Notes}, a small library serving exactly the descriptions named here, keyed
 * by standard and version; {@link DefineXml9002RealStoreTest} runs the rule against the metadata
 * store.
 * </p>
 */
class DefineXml9002RuleTest
{

    private static final String ID = "DEFINE-XML-9002";

    /** The metadata store's SENDIG 3.1.1 description of {@code BW.BWSTRESC}. */
    private static final String BWSTRESC_NOTES = "Contains the result value for all findings,"
            + " copied or derived from BWORRES in a standard format or standard units. BWSTRESC"
            + " should store all results or findings in character format; if results are numeric,"
            + " they should also be submitted in numeric format in BWSTRESN.";

    /** The metadata store's SDTMIG 3.4 description of {@code AE.AETERM}. */
    private static final String AETERM_NOTES = "Verbatim name of the event.";

    private static ConformanceRule rule()
    {
        List<ConformanceRule> matches = RuleRepository.loadDirectory(TestRules.CDISC).stream()
                .filter(r -> ID.equals(r.ruleId())).toList();
        assertEquals(1, matches.size(), ID + ".yaml present");
        return matches.get(0);
    }


    /**
     * The planted control: the corpus rule with its {@code when:} block removed, read into memory -
     * the corpus file is never edited.
     */
    private static ConformanceRule withoutTheSendGuard()
    {
        try
        {
            String yaml = Files.readString(TestRules.CDISC.resolve(ID + ".yaml"),
                    StandardCharsets.UTF_8);
            int when = yaml.indexOf("  when:\n");
            assertNotEquals(-1, when, "the rule carries a when: block");
            String control = yaml.substring(0, when);
            return RuleRepository.parse(control, ID + " control");
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    private static RuleResult run(String aXml, String aVersion)
    {
        return run(aXml, aVersion, rule(), new Notes());
    }


    private static RuleResult run(String aXml, String aVersion, ConformanceRule aRule,
            @Nullable LibraryProvider aLibrary)
    {
        try (InputStream in = new ByteArrayInputStream(aXml.getBytes(StandardCharsets.UTF_8)))
        {
            Document document = DefineDomIo.parse(in);
            DocumentContext context = new DocumentContext(ElementNodeBuilder.build(document),
                    aVersion, null, null, List.of(), aLibrary);
            return new RuleEvaluator().evaluate(aRule, context);
        }
        catch (IOException | ParserConfigurationException | SAXException e)
        {
            throw new IllegalStateException(e);
        }
    }


    private static List<String> messages(RuleResult aResult)
    {
        assertEquals(ExecutionStatus.EXECUTED, aResult.status());
        return aResult.findings().stream().map(ConformanceFinding::getMessage).toList();
    }


    private static String message(String aVariable)
    {
        return "The comment of variable [" + aVariable + "] only copies the SENDIG's CDISC Notes"
                + " for the variable; a comment communicates the sponsor's own information.";
    }


    private static String text(String aText)
    {
        return "<Description><TranslatedText xml:lang=\"en\">" + aText
                + "</TranslatedText></Description>";
    }


    /** An ItemDef of {@code aDataset}.{@code aName} referencing comment {@code aCommentOid}. */
    private static String item(String aDataset, String aName, @Nullable String aCommentOid)
    {
        return "<ItemDef OID=\"IT." + aDataset + "." + aName + "\" Name=\"" + aName
                + "\" DataType=\"text\" Length=\"200\""
                + (aCommentOid == null ? "" : " def:CommentOID=\"" + aCommentOid + "\"") + ">"
                + text(aName) + "</ItemDef>";
    }


    private static String comment(String aOid, String aText)
    {
        return "<def:CommentDef OID=\"" + aOid + "\">" + text(aText) + "</def:CommentDef>";
    }


    /**
     * A Define-XML 2.1 document: one ItemGroupDef {@code aDataset} governed by def:StandardOID
     * {@code STD.IG} ({@code aStandard} {@code aVersion}), an ItemRef to each of {@code aNames}.
     */
    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
    private static String define21(String aStandard, String aVersion, String aDataset,
            List<String> aNames, String aItemDefs, String aComments)
    {
        StringBuilder refs = new StringBuilder(128);
        for (String name : aNames)
        {
            refs.append("<ItemRef ItemOID=\"IT.").append(aDataset).append('.').append(name)
                    .append("\" Mandatory=\"No\"/>");
        }
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <ODM xmlns="http://www.cdisc.org/ns/odm/v1.3"
                     xmlns:def="http://www.cdisc.org/ns/def/v2.1"
                     FileOID="F.9002" FileType="Snapshot" ODMVersion="1.3.2"
                     CreationDateTime="2026-10-17T10:00:00">
                  <Study OID="ST.9002">
                    <GlobalVariables>
                      <StudyName>S</StudyName>
                      <StudyDescription>S</StudyDescription>
                      <ProtocolName>S</ProtocolName>
                    </GlobalVariables>
                    <MetaDataVersion OID="MDV.1" Name="M" def:DefineVersion="2.1.0">
                      <def:Standards>
                        <def:Standard OID="STD.IG" Name="%s" Type="IG" Version="%s" Status="Final"/>
                      </def:Standards>
                      <ItemGroupDef OID="IG.%s" Name="%s" Repeating="Yes" Domain="%s" def:Structure="x" def:StandardOID="STD.IG">
                        <Description><TranslatedText xml:lang="en">%s</TranslatedText></Description>
                        %s
                      </ItemGroupDef>
                      %s
                      %s
                    </MetaDataVersion>
                  </Study>
                </ODM>
                """
                .formatted(aStandard, aVersion, aDataset, aDataset, aDataset, aDataset, refs,
                        aItemDefs, aComments);
    }


    private static String bw21(String aStandard, String aVersion, String aComment)
    {
        return define21(aStandard, aVersion, "BW", List.of("BWSTRESC"),
                item("BW", "BWSTRESC", "COM.1"), comment("COM.1", aComment));
    }


    @Test
    void aCommentCopyingTheNotesFires()
    {
        assertEquals(List.of(message("BWSTRESC")),
                messages(run(bw21("SENDIG", "3.1.1", BWSTRESC_NOTES), "2.1")));
    }


    @Test
    void aCopyWithOtherLineBreaksAndSpacesStillFires()
    {
        // whitespace is collapsed before the comparison: a copy re-wrapped by an editor is a copy
        String rewrapped = BWSTRESC_NOTES.replace(" in a standard", "\n   in  a standard")
                .replace("; if", "; if");
        assertEquals(List.of(message("BWSTRESC")),
                messages(run(bw21("SENDIG", "3.1.1", rewrapped), "2.1")));
    }


    @Test
    void theSponsorsOwnCommentAndACaseChangedCopyDoNotFire()
    {
        // letter case is kept: a comparison that ignored it would report the second comment
        assertEquals(List.of(), messages(
                run(bw21("SENDIG", "3.1.1", "Body weights were standardised to grams."), "2.1")));
        assertEquals(List.of(), messages(
                run(bw21("SENDIG", "3.1.1", BWSTRESC_NOTES.toUpperCase(Locale.ROOT)), "2.1")));
    }


    @Test
    void theNotesAreReadForTheVersionTheDefineDeclares()
    {
        // SENDIG 3.0 publishes other Notes for BWSTRESC, so the 3.1.1 text copies nothing there
        assertEquals(List.of(), messages(run(bw21("SENDIG", "3.0", BWSTRESC_NOTES), "2.1")));
    }


    @Test
    void aVariableWithoutACommentOrWithoutNotesDoesNotFire()
    {
        String xml = define21("SENDIG", "3.1.1", "BW", List.of("BWSTRESC", "BWXNOTE"),
                item("BW", "BWSTRESC", null) + item("BW", "BWXNOTE", "COM.1"),
                comment("COM.1", BWSTRESC_NOTES));
        assertEquals(List.of(), messages(run(xml, "2.1")),
                "BWSTRESC has no comment; the sponsor variable BWXNOTE has no Notes to copy");
    }


    @Test
    void anSdtmDefineIsOutOfScopeAndTheGuardIsWhatHoldsItThere()
    {
        String xml = define21("SDTMIG", "3.4", "AE", List.of("AETERM"),
                item("AE", "AETERM", "COM.1"), comment("COM.1", AETERM_NOTES));
        assertEquals(List.of(), messages(run(xml, "2.1")), "not a SEND define");
        // the planted control: without the when: block the kind reads SDTMIG too and fires
        assertEquals(List.of(message("AETERM")),
                messages(run(xml, "2.1", withoutTheSendGuard(), new Notes())));
    }


    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE",
            justification = "LF-terminated fixture text: the document must be byte-identical on every platform, so %n (the platform separator) would be wrong")
    @Test
    void aDefine20NamesTheStandardOnMetaDataVersion()
    {
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <ODM xmlns="http://www.cdisc.org/ns/odm/v1.3"
                     xmlns:def="http://www.cdisc.org/ns/def/v2.0"
                     FileOID="F.9002" FileType="Snapshot" ODMVersion="1.3.2"
                     CreationDateTime="2026-10-17T10:00:00">
                  <Study OID="ST.9002">
                    <GlobalVariables>
                      <StudyName>S</StudyName>
                      <StudyDescription>S</StudyDescription>
                      <ProtocolName>S</ProtocolName>
                    </GlobalVariables>
                    <MetaDataVersion OID="MDV.1" Name="M" def:DefineVersion="2.0.0"
                                     def:StandardName="SEND-IG" def:StandardVersion="3.1.1">
                      <ItemGroupDef OID="IG.BW" Name="BW" Repeating="Yes" Domain="BW" def:Structure="x">
                        <ItemRef ItemOID="IT.BW.BWSTRESC" Mandatory="No"/>
                      </ItemGroupDef>
                      %s
                      %s
                    </MetaDataVersion>
                  </Study>
                </ODM>
                """
                .formatted(item("BW", "BWSTRESC", "COM.1"), comment("COM.1", BWSTRESC_NOTES));
        assertEquals(List.of(message("BWSTRESC")), messages(run(xml, "2.0")));
    }


    @Test
    void withoutALibraryTheRuleIsSkipped()
    {
        RuleResult result = run(bw21("SENDIG", "3.1.1", BWSTRESC_NOTES), "2.1", rule(), null);
        assertEquals(ExecutionStatus.SKIPPED_MISSING_LIBRARY, result.status());
        assertEquals(List.of(), result.findings());
    }

    /**
     * The library these cases bind: exactly the descriptions named here, keyed by the
     * hyphen-stripped standard name and the version, so the Notes are served only for the version
     * the define declares. The values are the metadata store's descriptions for those variables
     * (SENDIG 3.0's BWSTRESC reads "for all findings or derived from").
     */
    private static final class Notes implements LibraryProvider
    {

        private static final Map<String, String> DESCRIPTIONS = Map.of("SENDIG|3.1.1|BW|BWSTRESC",
                BWSTRESC_NOTES, "SENDIG|3.0|BW|BWSTRESC",
                "Contains the result value for all findings or derived from BWORRES in a standard"
                        + " format or standard units. BWSTRESC should store all results or"
                        + " findings in character format; if results are numeric, they should"
                        + " also be stored in numeric format in BWSTRESN.",
                "SDTMIG|3.4|AE|AETERM", AETERM_NOTES);

        @Override
        public Optional<String> datasetLabel(String aStandardName, String aStandardVersion,
                String aDatasetName)
        {
            return Optional.empty();
        }


        @Override
        public Optional<String> variableLabel(String aStandardName, String aStandardVersion,
                String aDatasetName, String aVariableName)
        {
            return Optional.empty();
        }


        @Override
        public Optional<String> variableCodelistCCode(String aStandardName, String aStandardVersion,
                String aDatasetName, String aVariableName)
        {
            return Optional.empty();
        }


        @Override
        public Optional<String> qualifierVariableLabel(String aStandardName,
                String aStandardVersion, String aFragment)
        {
            return Optional.empty();
        }


        @Override
        public Optional<String> variableDescription(String aStandardName, String aStandardVersion,
                String aDatasetName, String aVariableName)
        {
            return Optional.ofNullable(
                    DESCRIPTIONS.get(aStandardName.replace("-", "").toUpperCase(Locale.ROOT) + "|"
                            + aStandardVersion + "|" + aDatasetName + "|" + aVariableName));
        }
    }

}
