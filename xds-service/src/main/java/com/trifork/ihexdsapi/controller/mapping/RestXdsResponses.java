package com.trifork.ihexdsapi.controller.mapping;

import com.trifork.ihexdsapi.dgws.ItiException;
import com.trifork.ihexdsapi.service.BackendException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import org.openapitools.model.*;
import org.openapitools.model.Iti43Response;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.*;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.Code;
import org.openehealth.ipf.commons.ihe.xds.core.responses.QueryResponse;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

public final class RestXdsResponses {
    static final String UNFORMATTABLE =
            "The retrieved document could not be formatted as XML. Request it with"
                    + " includeFormattedResponse=false to receive the original bytes.";

    private RestXdsResponses() {}

    public static Iti18Response populateIti18Response(
            String patientId, QueryResponse queryResponse, Iti18Response iti18Response) {

        // Query parameters
        List<Iti18QueryResponse> queryResponses = new LinkedList<>();
        for (DocumentEntry documentEntry : queryResponse.getDocumentEntries()) {
            Iti18QueryResponse iti18QueryResponse = new Iti18QueryResponse();
            iti18QueryResponse.setPatientId(patientId);
            iti18QueryResponse.setDocumentId(documentEntry.getUniqueId());
            iti18QueryResponse.setRepositoryID(documentEntry.getRepositoryUniqueId());
            iti18QueryResponse.setHomeCommunityId(documentEntry.getHomeCommunityId());
            iti18QueryResponse.setDocumentType(displayName(documentEntry.getTypeCode()));
            iti18QueryResponse.setServiceStart(epochMillis(documentEntry.getServiceStartTime()));
            iti18QueryResponse.setServiceEnd(epochMillis(documentEntry.getServiceStopTime()));
            queryResponses.add(iti18QueryResponse);
        }

        List<RegistryError> errors = RegistryErrors.toRest(queryResponse.getErrors(), false);

        iti18Response.setQueryResponse(queryResponses);
        iti18Response.setErrors(errors);

        return iti18Response;
    }

    public static Iti18ResponseUnique populateUniqueIti18Response(
            QueryResponse queryResponse, Iti18ResponseUnique metaDataResponse) {

        // Set document data

        if (!queryResponse.getDocumentEntries().isEmpty()) {
            DocumentEntry entry = queryResponse.getDocumentEntries().get(0);

            populateDocumentEntry(entry, metaDataResponse);
        }

        List<RegistryError> errors = RegistryErrors.toRest(queryResponse.getErrors(), true);

        metaDataResponse.errors(errors);

        return metaDataResponse;
    }

    // Registry metadata is partly optional (XDS allows zero authors); absent values stay null.
    private static void populateDocumentEntry(
            DocumentEntry entry, Iti18ResponseUnique metaDataResponse) {
        Author author =
                entry.getAuthors() == null || entry.getAuthors().isEmpty()
                        ? null
                        : entry.getAuthors().getFirst();
        if (author != null) {
            metaDataResponse.setAuthorPerson(authorName(author.getAuthorPerson()));
            metaDataResponse.setAuthorInstitution(institutions(author));
        }
        var availability = entry.getAvailabilityStatus();
        if (availability != null)
            metaDataResponse.setAvailabilityStatus(
                    makeCodeObject(
                            availability.name(),
                            availability.getOpcode(),
                            availability.getQueryOpcode()));
        metaDataResponse.setClassCode(code(entry.getClassCode()));
        metaDataResponse.setComments(text(entry.getComments()));
        metaDataResponse.setConfidentialityCode(confidentiality(entry.getConfidentialityCodes()));
        metaDataResponse.setCreationTime(epochMillis(entry.getCreationTime()));
        if (entry.getDocumentAvailability() != null) {
            metaDataResponse.setAvailabilityStatus(
                    makeCodeObject(
                            entry.getDocumentAvailability().name(),
                            entry.getDocumentAvailability().getOpcode(),
                            entry.getDocumentAvailability().getFullQualified()));
        }

        metaDataResponse.setEntryUuid(entry.getEntryUuid());

        List<org.openapitools.model.Code> eventCode = new LinkedList<>();
        for (Code c : nonNull(entry.getEventCodeList())) eventCode.add(code(c));
        metaDataResponse.setEventCode(eventCode);

        if (entry.getExtraMetadata() != null) {
            String extraData = "";
            for (Map.Entry<String, java.util.List<String>> e :
                    entry.getExtraMetadata().entrySet()) {
                extraData =
                        "Key: "
                                + e.getKey()
                                + " Value: "
                                + Arrays.toString(nonNull(e.getValue()).toArray())
                                + "\n";
            }

            metaDataResponse.setExtraMetadata(extraData);
        }

        populateDocumentDetails(entry, metaDataResponse);
    }

    private static String authorName(Person person) {
        if (person == null || person.getName() == null) return null;
        var name = person.getName();
        return name.getGivenName() + " " + name.getFamilyName() + ", " + name.getPrefix();
    }

    private static org.openapitools.model.Code institutions(Author author) {
        StringBuilder orgName = new StringBuilder();
        StringBuilder orgCodeScheme = new StringBuilder();
        StringBuilder orgCode = new StringBuilder();
        for (Organization o : nonNull(author.getAuthorInstitution())) {
            orgName.append(o.getOrganizationName()).append(",");
            orgCode.append(o.getIdNumber()).append(",");
            orgCodeScheme.append(Objects.toString(o.getAssigningAuthority(), "")).append(",");
        }
        return makeCodeObject(orgName.toString(), orgCode.toString(), orgCodeScheme.toString());
    }

    private static org.openapitools.model.Code confidentiality(List<Code> codes) {
        StringBuilder name = new StringBuilder();
        StringBuilder scheme = new StringBuilder();
        StringBuilder value = new StringBuilder();
        for (Code c : nonNull(codes)) {
            name.append(Objects.toString(displayName(c), ""));
            value.append(Objects.toString(c.getCode(), ""));
            scheme.append(Objects.toString(c.getSchemeName(), ""));
        }
        return makeCodeObject(name.toString(), value.toString(), scheme.toString());
    }

    private static void populateDocumentDetails(
            DocumentEntry entry, Iti18ResponseUnique metaDataResponse) {
        metaDataResponse.setFormatCode(code(entry.getFormatCode()));
        metaDataResponse.setHash(entry.getHash());
        metaDataResponse.setHealthCareFacilityType(code(entry.getHealthcareFacilityTypeCode()));
        metaDataResponse.setHomeComunity(entry.getHomeCommunityId());
        metaDataResponse.setLanguageCode(entry.getLanguageCode());

        var legalAuthenticator = entry.getLegalAuthenticator();
        if (legalAuthenticator != null && legalAuthenticator.getName() != null) {
            metaDataResponse.setLegalAuthenticator(
                    legalAuthenticator.getName().getGivenName()
                            + " "
                            + legalAuthenticator.getName().getFamilyName());
        }

        metaDataResponse.setLogicalUuid(entry.getLogicalUuid());
        metaDataResponse.setMimeType(entry.getMimeType());
        var type = entry.getType();
        if (type != null) {
            metaDataResponse.setObjectType(type.toString());
            metaDataResponse.setType(makeCodeObject(type.name(), type.name(), type.getUuid()));
        }
        metaDataResponse.setPracticeSettingCode(code(entry.getPracticeSettingCode()));
        metaDataResponse.setRepositoryUniqueId(entry.getRepositoryUniqueId());
        metaDataResponse.setHomeCommunityId(entry.getHomeCommunityId());
        metaDataResponse.setServiceStartTime(epochMillis(entry.getServiceStartTime()));
        metaDataResponse.setServiceStopTime(epochMillis(entry.getServiceStopTime()));
        if (entry.getSize() != null) metaDataResponse.setSize(entry.getSize().intValue());

        var patientId = entry.getPatientId();
        if (patientId != null) {
            var authority = patientId.getAssigningAuthority();
            metaDataResponse.setSourcePatientId(
                    makeCodeObject(
                            null,
                            patientId.getId(),
                            authority == null ? null : authority.getUniversalId()));
        }

        // Documents registered without source patient info (or parts of it) are still returned.
        Iti18ResponseUniqueSourcePatientInfo patientInfo =
                new Iti18ResponseUniqueSourcePatientInfo();
        var info = entry.getSourcePatientInfo();
        if (info != null) {
            if (info.getNames().hasNext()) {
                var name = info.getNames().next();
                patientInfo.setName(name.getGivenName() + " " + name.getFamilyName());
            }
            if (info.getGender() != null)
                patientInfo.setGender(
                        Iti18ResponseUniqueSourcePatientInfo.GenderEnum.fromValue(
                                info.getGender()));
            patientInfo.setBirthTime(epochMillis(info.getDateOfBirth()));
        }

        metaDataResponse.setSourcePatientInfo(patientInfo);
        metaDataResponse.setTitle(text(entry.getTitle()));
        metaDataResponse.setTypeCode(code(entry.getTypeCode()));
        metaDataResponse.setUniqueId(entry.getUniqueId());
        metaDataResponse.setUri(entry.getUri());
        var version = entry.getVersion();
        metaDataResponse.setVersion(version == null ? null : version.getVersionName());
    }

    private static <T> List<T> nonNull(List<T> values) {
        return values == null ? List.of() : values.stream().filter(Objects::nonNull).toList();
    }

    private static Long epochMillis(Timestamp timestamp) {
        return timestamp == null || timestamp.getDateTime() == null
                ? null
                : timestamp.getDateTime().toInstant().toEpochMilli();
    }

    private static String text(LocalizedString value) {
        return value == null ? null : value.getValue();
    }

    private static String displayName(Code code) {
        return code == null ? null : text(code.getDisplayName());
    }

    private static org.openapitools.model.Code code(Code code) {
        return code == null
                ? null
                : makeCodeObject(displayName(code), code.getCode(), code.getSchemeName());
    }

    private static org.openapitools.model.Code makeCodeObject(
            String name, String code, String codeScheme) {
        org.openapitools.model.Code c = new org.openapitools.model.Code();
        c.setName(name);
        c.setScheme(codeScheme);
        c.setCode(code);
        return c;
    }

    public static Iti43Response retrieval(
            com.trifork.ihexdsapi.service.RetrievedBytes result, boolean formatted)
            throws ItiException {
        if (result.bytes() == null)
            throw new ItiException(
                    1000,
                    "Failed to retrieve document",
                    RegistryErrors.toRest(result.errors(), false));
        var response = new Iti43Response();
        response.setResponseBase64(result.bytes());
        if (formatted) response.setResponse(formatted(result.bytes()));
        return response;
    }

    // The bytes come from the repository: a parse failure is backend content, not a client error.
    // Parser messages can quote document content, so they are deliberately not propagated.
    static String formatted(byte[] bytes) {
        try {
            return formatXML(bytes);
        } catch (TransformerException
                | SAXException
                | IOException
                | ParserConfigurationException
                | XPathExpressionException _) {
            throw new BackendException(UNFORMATTABLE);
        }
    }

    private static String formatXML(byte[] bytes)
            throws TransformerException,
                    SAXException,
                    IOException,
                    ParserConfigurationException,
                    XPathExpressionException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Document xmlDocument;
        try (java.io.InputStream stream = new ByteArrayInputStream(bytes)) {
            var builder = factory.newDocumentBuilder();
            // The default handler prints parse errors (with document excerpts) to stderr.
            builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
            xmlDocument = builder.parse(stream);
        }

        XPath xPath = XPathFactory.newInstance().newXPath();
        NodeList nodeList =
                (NodeList)
                        xPath.evaluate(
                                "//text()[normalize-space()='']",
                                xmlDocument,
                                XPathConstants.NODESET);

        for (int i = 0; i < nodeList.getLength(); ++i) {
            Node node = nodeList.item(i);
            node.getParentNode().removeChild(node);
        }

        TransformerFactory transformerFactory = TransformerFactory.newDefaultInstance();
        transformerFactory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "");
        transformerFactory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        Transformer transformer = transformerFactory.newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "4");

        StringWriter stringWriter = new StringWriter();
        StreamResult streamResult = new StreamResult(stringWriter);

        transformer.transform(new DOMSource(xmlDocument), streamResult);
        return stringWriter.toString();
    }
}
