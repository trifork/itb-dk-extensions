package com.trifork.itb.preview;

import static org.junit.jupiter.api.Assertions.*;

import com.trifork.itb.preview.CdaAnnotator.Finding;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

class CdaAnnotatorTest {
    private static final String DOC =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<ClinicalDocument xmlns=\"urn:hl7-org:v3\">\n"
                    + "\t<id root=\"1\"/>\n"
                    + "\t<author>\n"
                    + "\t\t<time value=\"2020\"/>\n"
                    + "\t</author>\n"
                    + "\t<author nullFlavor=\"NI\"/>\n"
                    + "\t<custodian\n"
                    + "\t\t\tclassCode=\"X\"\n"
                    + "\t\t\tid=\"y\"><name>A</name><name>B</name></custodian>\n"
                    + "</ClinicalDocument>\n";

    private static Finding error(String location, String description) {
        return new Finding("error", description, location, null, null);
    }

    private static String annotate(String text, Finding... findings) throws Exception {
        return CdaAnnotator.annotate(text, List.of(findings));
    }

    /** Names, attributes and non-blank text only: what the annotation must never change. */
    private static String canonical(String xml) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document document =
                factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        var out = new StringBuilder();
        walk(document.getDocumentElement(), out);
        return out.toString();
    }

    private static void walk(Node node, StringBuilder out) {
        if (node.getNodeType() == Node.COMMENT_NODE) return;
        if (node.getNodeType() == Node.TEXT_NODE) {
            if (!node.getNodeValue().isBlank())
                out.append('"').append(node.getNodeValue().strip()).append('"');
            return;
        }
        out.append('<').append(node.getNodeName());
        var attributes = node.getAttributes();
        for (int i = 0; attributes != null && i < attributes.getLength(); i++) {
            out.append(' ').append(attributes.item(i));
        }
        out.append('>');
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling())
            walk(child, out);
        out.append("</").append(node.getNodeName()).append('>');
    }

    @Test
    void xpathFindingGetsItsOwnCommentLineAtTheElementsIndentation() throws Exception {
        String out = annotate(DOC, error("/ClinicalDocument[1]/author[2]", "Needs a REFB"));
        assertTrue(
                out.contains("\t<!-- ERROR Needs a REFB -->\n\t<author nullFlavor=\"NI\"/>"), out);
        assertEquals(canonical(DOC), canonical(out));
    }

    @Test
    void xsdPositionAfterTheEndOfAnElementPointsAtThatElement() throws Exception {
        // XML:7:26 is just after the "/>" of the second author, as the XSD reports an empty
        // element.
        String out = annotate(DOC, error("XML:7:26", "Not complete"));
        assertTrue(out.contains("\t<!-- ERROR Not complete -->\n\t<author nullFlavor"), out);
        // Just after an end tag is that element too, not the next one.
        out = annotate(DOC, error("contentToValidate:6:10", "Bad author"));
        assertTrue(out.contains("\t<!-- ERROR Bad author -->\n\t<author>\n"), out);
    }

    @Test
    void positionInsideAMultiLineStartTagCommentsBeforeTheWholeTag() throws Exception {
        String out = annotate(DOC, error("XML:9:14", "Bad attribute"));
        assertTrue(
                out.contains("\t<!-- ERROR Bad attribute -->\n\t<custodian\n\t\t\tclassCode"), out);
        assertEquals(canonical(DOC), canonical(out));
    }

    @Test
    void anElementThatSharesItsLineGetsAnInlineComment() throws Exception {
        String out =
                annotate(DOC, error("/ClinicalDocument[1]/custodian[1]/name[2]", "Second name"));
        assertTrue(out.contains("<name>A</name><!-- ERROR Second name --><name>B</name>"), out);
        assertEquals(canonical(DOC), canonical(out));
    }

    @Test
    void severalFindingsOnOneElementKeepTheirOrderAndRuleDetails() throws Exception {
        String out =
                annotate(
                        DOC,
                        new Finding(
                                "error",
                                "First",
                                "/ClinicalDocument[1]/id[1]",
                                "RULE-1",
                                "count(x) = 1"),
                        new Finding(
                                "warning",
                                "Second",
                                "/ClinicalDocument[1]/id[1]/@root",
                                null,
                                null));
        assertTrue(
                out.contains(
                        "\t<!-- ERROR [RULE-1] First | test: count(x) = 1 -->\n"
                                + "\t<!-- WARNING Second -->\n"
                                + "\t<id root=\"1\"/>"),
                out);
    }

    @Test
    void aPathThatMatchesNothingFallsBackToItsNearestExistingAncestor() throws Exception {
        String out =
                annotate(
                        DOC,
                        error(
                                "/ClinicalDocument[1]/author[1]/telecom[1]/@value",
                                "Missing telecom"));
        assertTrue(out.contains("\t<!-- ERROR Missing telecom -->\n\t<author>\n"), out);
    }

    @Test
    void stepsWithoutAnIndexOrWithAPrefixAreUnderstood() throws Exception {
        String out = annotate(DOC, error("/hl7:ClinicalDocument/hl7:id", "Prefixed"));
        assertTrue(out.contains("\t<!-- ERROR Prefixed -->\n\t<id root"), out);
    }

    @Test
    void findingsWithoutAUsableLocationAndMessagesGoInTheHeaderOnly() throws Exception {
        String out =
                annotate(
                        DOC,
                        error(null, "No location"),
                        error("/Other[1]", "Wrong root"),
                        error("XML:99:1", "Past the end"),
                        new Finding("info", "Validation target: X", null, "CDA-DK-RULESET", null));
        assertTrue(
                out.startsWith(
                        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!--\n  CDA validation findings"),
                out);
        assertTrue(out.contains("Errors: 3   Warnings: 0   Messages: 1"), out);
        assertTrue(out.contains("    - ERROR No location\n"), out);
        assertTrue(out.contains("    - ERROR Wrong root (location: /Other[1])\n"), out);
        assertTrue(out.contains("  INFO [CDA-DK-RULESET] Validation target: X\n"), out);
        assertEquals(1, out.split("<!--", -1).length - 1, "nothing is commented on an element");
    }

    @Test
    void gazelleFindingsAreLocatedFromThePathInTheirText() throws Exception {
        // Gazelle counts from 0 and writes an index only where siblings share a name.
        String out =
                annotate(
                        DOC,
                        new Finding(
                                "error",
                                "ERROR : Not verified (RMIM-1) [at /ClinicalDocument/author[1]]",
                                null,
                                "cdabasic-X",
                                null),
                        new Finding(
                                "warning",
                                "WARNING : Check [at /ClinicalDocument/id] now",
                                "",
                                null,
                                null),
                        new Finding(
                                "error",
                                "ERROR : Deeper [at /ClinicalDocument/custodian/name[1]]",
                                null,
                                null,
                                null));
        assertTrue(
                out.contains(
                        "\t<!-- ERROR [cdabasic-X] ERROR : Not verified (RMIM-1) [at /ClinicalDocument/author[1]] -->\n\t<author nullFlavor"),
                out);
        assertTrue(
                out.contains(
                        "\t<!-- WARNING WARNING : Check [at /ClinicalDocument/id] now -->\n\t<id root"),
                out);
        assertTrue(
                out.contains(
                        "<name>A</name><!-- ERROR ERROR : Deeper [at /ClinicalDocument/custodian/name[1]] --><name>B</name>"),
                out);
        assertFalse(out.contains("Not placed on an element"), out);
    }

    @Test
    void aLocationFieldWinsOverTheTextAndATextWithoutAPathIsUnplaced() throws Exception {
        String out =
                annotate(
                        DOC,
                        new Finding(
                                "error",
                                "Text says [at /ClinicalDocument/id]",
                                "/ClinicalDocument[1]/author[1]",
                                null,
                                null),
                        new Finding("error", "No path here", "nonsense", null, null));
        assertTrue(
                out.contains("\t<!-- ERROR Text says [at /ClinicalDocument/id] -->\n\t<author>"),
                out);
        assertTrue(out.contains("    - ERROR No path here (location: nonsense)"), out);
    }

    @Test
    void duplicatesAreAnnotatedOnce() throws Exception {
        String out =
                annotate(
                        DOC,
                        error("XML:7:26", "Same"),
                        error("contentToValidate:7:26", "Same"),
                        error("/ClinicalDocument[1]/author[2]", "Same"));
        assertEquals(1, out.split("<!-- ERROR Same -->", -1).length - 1, out);
        assertTrue(out.contains("Errors: 1   "), out);
    }

    @Test
    void commentTextCannotBreakOutOfTheComment() throws Exception {
        String out =
                annotate(
                        DOC,
                        error("/ClinicalDocument[1]/id[1]", "a -- b --> c\nnext\u0001 line---"));
        assertTrue(out.contains("<!-- ERROR a - - b - -> c next line- - - -->"), out);
        assertEquals(canonical(DOC), canonical(out));
    }

    @Test
    void headerAndRoundTripKeepTheDocumentIntact() throws Exception {
        String out =
                annotate(
                        DOC,
                        error("/ClinicalDocument[1]", "Root"),
                        error("/ClinicalDocument[1]/author[1]/time[1]", "Time"));
        assertEquals(canonical(DOC), canonical(out));
        // Removing exactly the inserted comments (and the line breaks added with them) restores the
        // text.
        String restored =
                out.replaceAll("(?s)\n<!--\n  CDA validation findings.*?\n-->", "")
                        .replaceAll("<!-- (ERROR|WARNING) [^\n]*? -->\n[ \t]*", "");
        assertEquals(DOC, restored);
    }

    @Test
    void windowsLineEndingsAreKept() throws Exception {
        String crlf = DOC.replace("\n", "\r\n");
        String out = annotate(crlf, error("XML:7:26", "Not complete"));
        assertTrue(out.contains("\t<!-- ERROR Not complete -->\r\n\t<author nullFlavor"), out);
        assertFalse(out.replace("\r\n", "").contains("\n"), "no bare line feeds are introduced");
        assertEquals(canonical(crlf), canonical(out));
    }

    @Test
    void theEncodingDeclarationBecomesUtf8AndTheTextSurvives() throws Exception {
        String latin = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n<a><b>æøå</b></a>\n";
        String decoded = CdaAnnotator.decode(latin.getBytes(StandardCharsets.ISO_8859_1));
        assertTrue(decoded.contains("æøå"));
        String out = annotate(decoded, error("/a[1]/b[1]", "Check"));
        assertTrue(out.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"), out);
        assertTrue(out.contains("<b>æøå</b>"), out);
    }

    @Test
    void decodeUnderstandsByteOrderMarksAndUtf16() {
        String xml = "<a>å</a>";
        assertEquals(xml, CdaAnnotator.decode(("﻿" + xml).getBytes(StandardCharsets.UTF_16BE)));
        assertEquals(xml, CdaAnnotator.decode(("﻿" + xml).getBytes(StandardCharsets.UTF_16LE)));
        assertEquals(
                xml,
                CdaAnnotator.decode(
                        new byte[] {
                            (byte) 0xEF,
                            (byte) 0xBB,
                            (byte) 0xBF,
                            '<',
                            'a',
                            '>',
                            (byte) 0xC3,
                            (byte) 0xA5,
                            '<',
                            '/',
                            'a',
                            '>'
                        }));
        assertEquals(xml, CdaAnnotator.decode(xml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void aDocumentWithoutADeclarationGetsTheHeaderFirst() throws Exception {
        String out = annotate("<a><b/></a>", error("/a[1]/b[1]", "Check"));
        assertTrue(out.startsWith("<!--\n  CDA validation findings"), out);
        assertTrue(out.endsWith("-->\n<a><!-- ERROR Check --><b/></a>"), out);
    }

    @Test
    void malformedXmlAndDoctypesAreRejected() {
        var broken =
                assertThrows(
                        CdaAnnotator.NotWellFormedException.class, () -> annotate("<a>\n<b></a>"));
        assertEquals(2, broken.line());
        assertThrows(
                CdaAnnotator.DoctypeNotAllowedException.class,
                () ->
                        annotate(
                                "<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><a>&x;</a>"));
    }

    @Test
    void moreThanTheLimitIsLeftOutAndSaid() throws Exception {
        var many = new java.util.ArrayList<Finding>();
        for (int i = 0; i < CdaAnnotator.MAX_FINDINGS + 3; i++) many.add(error("/a[1]", "n" + i));
        String out = CdaAnnotator.annotate("<a/>", many);
        assertTrue(out.contains("3 further findings were not annotated."), out.substring(0, 400));
    }

    @Test
    void findingsOnADensePublishedStyleDocumentLandOnTheirElements() throws Exception {
        // Many elements share a line here, as in documents written without indentation.
        String document;
        try (var input = getClass().getResourceAsStream("/cda/apd-v2.0.1.xml")) {
            document = CdaAnnotator.decode(input.readAllBytes());
        }
        String entity =
                "/ClinicalDocument[1]/component[1]/structuredBody[1]/component[1]/section[1]/entry[1]/encounter[1]/performer[1]/assignedEntity[1]";
        String out =
                annotate(
                        document,
                        error("/ClinicalDocument[1]/author[2]", "requester must be REFB"),
                        error(entity + "/telecom[1]", "Performer requires a telecom"),
                        error(entity, "Performer requires an address"));
        assertTrue(
                out.contains("<!-- ERROR requester must be REFB -->\n<author><assignedAuthor>"),
                out);
        assertTrue(
                out.contains(
                        "<assignedEntity><id root=\"1.2.208.176.1.1\" extension=\"123\"/>"
                                + "<addr/><!-- ERROR Performer requires a telecom --><telecom/>"),
                out);
        assertTrue(
                out.contains(
                        "<performer><!-- ERROR Performer requires an address --><assignedEntity>"),
                out);
        assertTrue(out.contains("Errors: 3   "), out);
        assertEquals(canonical(document), canonical(out));
    }
}
