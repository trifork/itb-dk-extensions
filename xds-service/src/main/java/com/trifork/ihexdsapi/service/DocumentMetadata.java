package com.trifork.ihexdsapi.service;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * XDS metadata for one document to be stored. A CDA states most of it in its header ({@link
 * #parse}); any other file gets it from the person uploading ({@link #forFile}). Parsing never
 * echoes document content in its messages, so a rejected document cannot leak patient data into a
 * report.
 */
public record DocumentMetadata(
        String uniqueId,
        String patientId,
        String title,
        String typeCode,
        String typeScheme,
        String typeDisplayName,
        String confidentialityCode,
        String confidentialityScheme,
        String confidentialityName,
        String languageCode,
        String creationTime,
        String authorFamilyName,
        String authorGivenName,
        String mimeType,
        String patientFamilyName,
        String patientGivenName,
        String authorOrganisationId,
        String authorOrganisationName,
        List<String> authorFurtherGivenNames,
        List<String> patientFurtherGivenNames,
        String serviceStart,
        String serviceStop,
        List<Coded> eventCodes) {
    /** A code from the CDA header: value, code system and display name (each may be empty). */
    public record Coded(String code, String scheme, String displayName) {}

    public static final String HL7 = "urn:hl7-org:v3";
    public static final String CPR_OID = "1.2.208.176.1.2";
    public static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final String DEFAULT_CONFIDENTIALITY_SCHEME = "2.16.840.1.113883.5.25";
    private static final int MAX_ID_LENGTH = 128;
    private static final int MAX_TITLE_LENGTH = 256;
    private static final String DEFAULT_AUTHOR = "ITB upload test";

    /** SOR, the Danish health-organisation register; DROS looks the author institution up in it. */
    public static final String SOR_OID = "1.2.208.176.1.1";

    private static final java.util.regex.Pattern MEDIA_TYPE =
            java.util.regex.Pattern.compile("[A-Za-z0-9][\\w.+-]*/[A-Za-z0-9][\\w.+-]*");
    private static final String CODE = "code";
    private static final String EXTENSION = "extension";
    private static final java.util.regex.Pattern CPR = java.util.regex.Pattern.compile("\\d{10}");
    private static final String CODE_SYSTEM = "codeSystem";
    private static final String GIVEN = "given";
    private static final String DISPLAY_NAME = "displayName";
    private static final String VALUE = "value";

    /**
     * True when the bytes are a CDA, or are clearly meant to be one (XML naming a ClinicalDocument)
     * even if it is broken, so a faulty CDA gets CDA diagnostics instead of being stored as a file.
     */
    public static boolean looksLikeCda(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return false;
        try {
            root(bytes);
            return true;
        } catch (IllegalArgumentException _) {
            int head = Math.min(bytes.length, 4096);
            String start = new String(bytes, 0, head, java.nio.charset.StandardCharsets.UTF_8);
            return start.stripLeading().startsWith("<") && start.contains("ClinicalDocument");
        }
    }

    /** A new globally unique OID under the 2.25 (UUID) arc. */
    public static String newOid() {
        var uuid = java.util.UUID.randomUUID();
        var bytes =
                java.nio.ByteBuffer.allocate(16)
                        .putLong(uuid.getMostSignificantBits())
                        .putLong(uuid.getLeastSignificantBits());
        return "2.25." + new java.math.BigInteger(1, bytes.array());
    }

    /**
     * As {@link #forFile(byte[], String, String, String, String, String, String, String)} with the
     * default author.
     */
    public static DocumentMetadata forFile(
            byte[] content,
            String patientId,
            String title,
            String mimeType,
            String typeCode,
            String typeScheme,
            String typeDisplayName) {
        return forFile(
                content, patientId, title, mimeType, typeCode, typeScheme, typeDisplayName, null);
    }

    /**
     * Metadata for a file that is not a CDA. The document ID is generated, so it can be uploaded
     * again; everything the file cannot say is supplied by the caller.
     */
    public static DocumentMetadata forFile(
            byte[] content,
            String patientId,
            String title,
            String mimeType,
            String typeCode,
            String typeScheme,
            String typeDisplayName,
            String author) {
        if (content == null || content.length == 0 || content.length > MAX_BYTES)
            throw new IllegalArgumentException("The document is empty or larger than 10 MiB.");
        if (patientId == null || !CPR.matcher(patientId).matches())
            throw new IllegalArgumentException(
                    "Enter a ten-digit test CPR, without spaces or a hyphen.");
        if (mimeType == null || !MEDIA_TYPE.matcher(mimeType.trim()).matches())
            throw new IllegalArgumentException("Enter a media type such as application/pdf.");
        if (typeCode == null || typeCode.isBlank() || typeScheme == null || typeScheme.isBlank())
            throw new IllegalArgumentException("Choose the document type code.");
        String who = author == null || author.isBlank() ? DEFAULT_AUTHOR : author.trim();
        if (who.length() > MAX_TITLE_LENGTH)
            throw new IllegalArgumentException("The author is longer than 256 characters.");
        String label = title == null ? "" : title.trim();
        if (label.length() > MAX_TITLE_LENGTH)
            throw new IllegalArgumentException("The title is longer than 256 characters.");
        return new DocumentMetadata(
                newOid(),
                patientId,
                label.isEmpty() ? "Uploaded document" : label,
                typeCode,
                typeScheme,
                typeDisplayName == null ? "" : typeDisplayName,
                "N",
                DEFAULT_CONFIDENTIALITY_SCHEME,
                "",
                "da-DK",
                "",
                familyName(who),
                givenName(who),
                mimeType.trim(),
                "",
                "",
                "",
                "",
                List.of(),
                List.of(),
                "",
                "",
                List.of());
    }

    // DROS wants both a given and a family name on an author. Split at the last space; a single
    // word is taken as the family name and given the neutral given name "ITB".
    private static String familyName(String who) {
        int cut = who.lastIndexOf(' ');
        return cut < 0 ? who : who.substring(cut + 1);
    }

    private static String givenName(String who) {
        int cut = who.lastIndexOf(' ');
        return cut < 0 ? "ITB" : who.substring(0, cut).trim();
    }

    private static final java.util.regex.Pattern UUID_TEXT =
            java.util.regex.Pattern.compile(
                    "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /** The first {@code id} start tag, which in a CDA is {@code ClinicalDocument/id}. */
    private static final java.util.regex.Pattern DOCUMENT_ID_TAG =
            java.util.regex.Pattern.compile("<((?:[A-Za-z_][\\w.-]*:)?id)(\\s[^>]*?)?(/?)>");

    private static final java.util.regex.Pattern EXTENSION_ATTRIBUTE =
            java.util.regex.Pattern.compile("\\sextension\\s*=\\s*(\"[^\"]*\"|'[^']*')");

    /** A new random document ID: a lower-case UUID. */
    public static String newDocumentUuid() {
        return java.util.UUID.randomUUID().toString();
    }

    /** Whether the text is a UUID in the canonical lower-case form, as a document ID must be. */
    public static boolean isDocumentUuid(String text) {
        return text != null && UUID_TEXT.matcher(text).matches();
    }

    /**
     * A copy of the CDA whose document id (ClinicalDocument/id) keeps its root and has {@code
     * extension} as its extension, so the XDS unique ID becomes {@code root^extension}. Only that
     * start tag changes: every other byte, and the encoding, stay as they were.
     *
     * @throws IllegalArgumentException if {@code extension} is not a UUID or the id cannot be found
     */
    public static byte[] withDocumentIdExtension(byte[] xml, String extension) {
        if (!isDocumentUuid(extension))
            throw new IllegalArgumentException(
                    "The new document ID must be a lower-case UUID, for example "
                            + newDocumentUuid()
                            + ".");
        // ISO-8859-1 maps every byte to one char, so the replacement cannot disturb other bytes.
        String text = new String(xml, java.nio.charset.StandardCharsets.ISO_8859_1);
        var tag = DOCUMENT_ID_TAG.matcher(text);
        if (!tag.find())
            throw new IllegalArgumentException(
                    "The CDA document id could not be replaced. Nothing was uploaded.");
        String attributes = tag.group(2) == null ? "" : tag.group(2);
        var existing = EXTENSION_ATTRIBUTE.matcher(attributes);
        String changed =
                existing.find()
                        ? existing.replaceFirst(" extension=\"" + extension + "\"")
                        : attributes + " extension=\"" + extension + "\"";
        String rebuilt = "<" + tag.group(1) + changed + tag.group(3) + ">";
        String result = text.substring(0, tag.start()) + rebuilt + text.substring(tag.end());
        byte[] bytes = result.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        // Read it back: a replaced tag that is not the document id (for example one inside a
        // comment) must never be uploaded as if it were.
        String expected = parse(xml).uniqueId();
        String root =
                expected.contains("^") ? expected.substring(0, expected.indexOf('^')) : expected;
        if (!parse(bytes).uniqueId().equals(root + "^" + extension))
            throw new IllegalArgumentException(
                    "The CDA document id could not be replaced. Nothing was uploaded.");
        return bytes;
    }

    /** Reads the header of a CDA; throws {@link IllegalArgumentException} with a safe message. */
    public static DocumentMetadata parse(byte[] xml) {
        if (xml == null || xml.length == 0 || xml.length > MAX_BYTES)
            throw new IllegalArgumentException("The document is empty or larger than 10 MiB.");
        Element root = root(xml);
        Element id = child(root, "id");
        String idRoot = attr(id, "root");
        if (idRoot.isEmpty())
            throw new IllegalArgumentException("The CDA has no document id (ClinicalDocument/id).");
        String extension = attr(id, EXTENSION);
        String uniqueId = extension.isEmpty() ? idRoot : idRoot + "^" + extension;
        if (uniqueId.length() > MAX_ID_LENGTH)
            throw new IllegalArgumentException(
                    "The CDA document id is longer than 128 characters.");
        String patient = cpr(root);
        Element code = child(root, "code");
        if (attr(code, CODE).isEmpty() || attr(code, CODE_SYSTEM).isEmpty())
            throw new IllegalArgumentException(
                    "The CDA has no document type code with a code system (ClinicalDocument/code).");
        Element confidentiality = child(root, "confidentialityCode");
        boolean stated = !attr(confidentiality, CODE).isEmpty();
        Element person = child(child(child(root, "author"), "assignedAuthor"), "assignedPerson");
        Element name = child(person, "name");
        String language = attr(child(root, "languageCode"), CODE);
        Element patientName =
                child(child(child(child(root, "recordTarget"), "patientRole"), "patient"), "name");
        Element organisation =
                child(child(child(root, "author"), "assignedAuthor"), "representedOrganization");
        Element serviceEvent =
                child(child(child(root, "documentationOf"), "serviceEvent"), "effectiveTime");
        return new DocumentMetadata(
                uniqueId,
                patient,
                text(child(root, "title")),
                attr(code, CODE),
                attr(code, CODE_SYSTEM),
                attr(code, DISPLAY_NAME),
                stated ? attr(confidentiality, CODE) : "N",
                stated && !attr(confidentiality, CODE_SYSTEM).isEmpty()
                        ? attr(confidentiality, CODE_SYSTEM)
                        : DEFAULT_CONFIDENTIALITY_SCHEME,
                stated ? attr(confidentiality, DISPLAY_NAME) : "",
                language.isEmpty() ? "da-DK" : language,
                attr(child(root, "effectiveTime"), VALUE),
                text(child(name, "family")),
                text(child(name, GIVEN)),
                "text/xml",
                text(child(patientName, "family")),
                text(child(patientName, GIVEN)),
                sorId(organisation),
                text(child(organisation, "name")),
                furtherTexts(name, GIVEN),
                furtherTexts(patientName, GIVEN),
                attr(child(serviceEvent, "low"), VALUE),
                attr(child(serviceEvent, "high"), VALUE),
                eventCodes(root));
    }

    private static Element root(byte[] xml) {
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
            Element root = builder.parse(new ByteArrayInputStream(xml)).getDocumentElement();
            if (!"ClinicalDocument".equals(root.getLocalName())
                    || !HL7.equals(root.getNamespaceURI()))
                throw new IllegalArgumentException("Not a CDA document");
            return root;
        } catch (Exception _) {
            throw new IllegalArgumentException(
                    "The document is not well-formed CDA XML (ClinicalDocument in urn:hl7-org:v3).");
        }
    }

    private static String cpr(Element root) {
        for (Node n = firstChild(child(child(root, "recordTarget"), "patientRole"));
                n != null;
                n = n.getNextSibling()) {
            if (n instanceof Element e
                    && "id".equals(e.getLocalName())
                    && CPR_OID.equals(e.getAttribute("root"))
                    && CPR.matcher(e.getAttribute(EXTENSION)).matches())
                return e.getAttribute(EXTENSION);
        }
        throw new IllegalArgumentException(
                "The CDA has no ten-digit CPR (recordTarget/patientRole/id with root "
                        + CPR_OID
                        + ").");
    }

    private static String sorId(Element organisation) {
        if (organisation == null) return "";
        for (Node n = organisation.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element e
                    && "id".equals(e.getLocalName())
                    && SOR_OID.equals(e.getAttribute("root")))
                return e.getAttribute(EXTENSION).trim();
        return "";
    }

    private static Node firstChild(Element parent) {
        return parent == null ? null : parent.getFirstChild();
    }

    private static Element child(Element parent, String localName) {
        if (parent == null) return null;
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element e && localName.equals(e.getLocalName())) return e;
        return null;
    }

    /** The texts of every child with this name after the first one (further given names). */
    private static List<String> furtherTexts(Element parent, String localName) {
        var texts = new ArrayList<String>();
        if (parent != null)
            for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
                if (n instanceof Element e && localName.equals(e.getLocalName()))
                    texts.add(e.getTextContent().trim());
        return texts.isEmpty() ? List.of() : List.copyOf(texts.subList(1, texts.size()));
    }

    /**
     * The codes of {@code documentationOf/serviceEvent/code}, which DROS compares with
     * eventCodeList.
     */
    private static List<Coded> eventCodes(Element root) {
        var codes = new ArrayList<Coded>();
        for (Node d = root.getFirstChild(); d != null; d = d.getNextSibling())
            if (d instanceof Element doc && "documentationOf".equals(doc.getLocalName())) {
                Element code = child(child(doc, "serviceEvent"), "code");
                if (code != null && !attr(code, CODE).isEmpty())
                    codes.add(
                            new Coded(
                                    attr(code, CODE),
                                    attr(code, CODE_SYSTEM),
                                    attr(code, DISPLAY_NAME)));
            }
        return List.copyOf(codes);
    }

    private static String attr(Element element, String name) {
        return element == null ? "" : element.getAttribute(name).trim();
    }

    private static String text(Element element) {
        return element == null ? "" : element.getTextContent().trim();
    }
}
