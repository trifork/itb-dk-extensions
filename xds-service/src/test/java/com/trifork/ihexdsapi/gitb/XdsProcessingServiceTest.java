package com.trifork.ihexdsapi.gitb;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.gitb.core.AnyContent;
import com.gitb.ps.*;
import com.gitb.tr.TestResultType;
import com.trifork.ihexdsapi.service.DocumentMetadata;
import jakarta.xml.ws.Endpoint;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;

class XdsProcessingServiceTest {
    private GitbXdsAccess access;
    private XdsProcessingService service;
    private String session;
    private String rows;
    private java.util.Set<String> itbEntries;
    private byte[] document;
    private JsonNode lastSearch, lastRetrieve;
    private com.trifork.ihexdsapi.service.SubmitRequest lastSubmit;
    private com.trifork.ihexdsapi.service.DeprecateRequest lastDeprecate;
    private org.openehealth.ipf.commons.ihe.xds.core.responses.Response writeResponse;
    private int status;
    private int searchCalls;
    private boolean withMimeSufficient;
    private boolean withReleaseCodes;
    private long delay;
    private String error;
    private String errorBody;
    private String identities;
    private List<com.trifork.ihexdsapi.service.RegistryRouting.Choice> registryChoices;
    private MutableClock clock;

    @BeforeEach
    void setup() {
        registryChoices =
                List.of(
                        new com.trifork.ihexdsapi.service.RegistryRouting.Choice(
                                "default", "Configured XDS registry"));
        status = 200;
        delay = 0;
        error = "";
        errorBody = "sensitive-STStoken-DO-NOT-REPORT";
        identities =
                "[{\"id\":\"professional-1\",\"displayName\":\"Test professional\",\"credentialType\":\"HEALTHCAREPROFESSIONAL\",\"certificateKind\":\"MOCES\",\"validFrom\":\"2025-01-01T00:00:00Z\",\"validUntil\":\"2028-01-01T00:00:00Z\"}]";
        document =
                "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\r\n<ClinicalDocument xmlns=\"urn:hl7-org:v3\">\r\n<!-- æøå -->\r\n</ClinicalDocument>"
                        .getBytes(StandardCharsets.ISO_8859_1);
        itbEntries = java.util.Set.of();
        rows =
                "[{\"patientId\":\"2512489996\",\"documentId\":\"doc-1\",\"repositoryID\":\"repo-1\",\"documentType\":\"PHMR\",\"serviceStart\":1704067200000}]";
        clock = new MutableClock();
        lastSubmit = null;
        lastDeprecate = null;
        withMimeSufficient = false;
        withReleaseCodes = false;
        writeResponse =
                new org.openehealth.ipf.commons.ihe.xds.core.responses.Response(
                        org.openehealth.ipf.commons.ihe.xds.core.responses.Status.SUCCESS);
        var operations =
                new com.trifork.ihexdsapi.service.XdsOperations() {
                    public java.util.List<com.trifork.ihexdsapi.service.RegistryRouting.Choice>
                            registries() {
                        return registryChoices;
                    }

                    private void before(String operation)
                            throws com.trifork.ihexdsapi.dgws.DgwsSecurityException {
                        if (delay > 0) {
                            try {
                                new java.util.concurrent.CountDownLatch(1)
                                        .await(delay, java.util.concurrent.TimeUnit.MILLISECONDS);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException(e);
                            }
                        }
                        if (status == 403)
                            throw new com.trifork.ihexdsapi.dgws.DgwsSecurityException(
                                    1000, errorBody);
                        if (status != 200) {
                            if (operation.equals("search")
                                    && errorBody.contains("SoapFault: Ingen aktive registries\""))
                                throw new org.apache.cxf.binding.soap.SoapFault(
                                        "Ingen aktive registries",
                                        org.apache.cxf.binding.soap.SoapFault.FAULT_CODE_SERVER);
                            if (errorBody.contains(
                                    "XDSUnavailableCommunity , UNAVAILABLE_COMMUNITY")) return;
                            throw new IllegalStateException(errorBody);
                        }
                    }

                    public java.util.List<org.openapitools.model.CredentialInfoResponse>
                            identities() {
                        try {
                            before("identities");
                            return java.util.Arrays.asList(
                                    GitbXdsAccess.JSON.readValue(
                                            identities,
                                            org.openapitools.model.CredentialInfoResponse[].class));
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    }

                    public java.util.List<org.openapitools.model.Code> codes(boolean format) {
                        var codes = new java.util.ArrayList<org.openapitools.model.Code>();
                        codes.add(
                                new org.openapitools.model.Code()
                                        .code("code-1")
                                        .name("Test, with comma")
                                        .scheme("scheme-1"));
                        codes.add(
                                new org.openapitools.model.Code()
                                        .code("code-2")
                                        .name("Second code")
                                        .scheme("scheme-2"));
                        if (withReleaseCodes)
                            codes.add(
                                    format
                                            ? new org.openapitools.model.Code()
                                                    .code("urn:ad:dk:medcom:qfdd-v1.2:full")
                                                    .name("QFDD 1.2 format")
                                                    .scheme("1.2.208.184.100.10")
                                            : new org.openapitools.model.Code()
                                                    .code("74468-0")
                                                    .name("Questionnaire Form Definition Document")
                                                    .scheme("2.16.840.1.113883.6.1"));
                        if (format && withMimeSufficient)
                            codes.add(
                                    new org.openapitools.model.Code()
                                            .code("urn:ihe:iti:xds:2017:mimeTypeSufficient")
                                            .name("IHE media type is sufficient")
                                            .scheme("1.3.6.1.4.1.19376.1.2.3"));
                        return codes;
                    }

                    public org.openehealth.ipf.commons.ihe.xds.core.responses.QueryResponse search(
                            org.openapitools.model.Iti18Request request)
                            throws com.trifork.ihexdsapi.dgws.DgwsSecurityException {
                        searchCalls++;
                        lastSearch = GitbXdsAccess.JSON.valueToTree(request);
                        before("search");
                        return FixtureData.search("{\"queryResponse\":" + rows + error + "}");
                    }

                    @Override
                    public boolean isItbUpload(
                            org.openehealth.ipf.commons.ihe.xds.core.metadata.DocumentEntry entry) {
                        return entry.getEntryUuid() != null
                                && itbEntries.contains(entry.getEntryUuid());
                    }

                    public com.trifork.ihexdsapi.service.SubmissionResult submit(
                            com.trifork.ihexdsapi.service.SubmitRequest request) {
                        lastSubmit = request;
                        return new com.trifork.ihexdsapi.service.SubmissionResult(
                                writeResponse,
                                "urn:uuid:entry-1",
                                "74468-0",
                                "2.16.840.1.113883.6.1");
                    }

                    public org.openehealth.ipf.commons.ihe.xds.core.responses.Response deprecate(
                            com.trifork.ihexdsapi.service.DeprecateRequest request) {
                        lastDeprecate = request;
                        return writeResponse;
                    }

                    public com.trifork.ihexdsapi.service.RetrievedBytes retrieve(
                            org.openapitools.model.Iti43Request request)
                            throws com.trifork.ihexdsapi.dgws.DgwsSecurityException {
                        lastRetrieve = GitbXdsAccess.JSON.valueToTree(request);
                        before("retrieve");
                        var errors =
                                status == 400
                                        ? java.util.List.of(
                                                FixtureData.error(
                                                        org.openehealth.ipf.commons.ihe.xds.core
                                                                .responses.ErrorCode
                                                                .UNAVAILABLE_COMMUNITY,
                                                        "private-repository",
                                                        false))
                                        : java.util.List
                                                .<org.openehealth.ipf.commons.ihe.xds.core.responses
                                                                .ErrorInfo>
                                                        of();
                        return new com.trifork.ihexdsapi.service.RetrievedBytes(
                                status == 200 ? document : null, errors);
                    }
                };
        access = new GitbXdsAccess(operations, Duration.ofMillis(500));
        service = new XdsProcessingService(access, "Læge", "test-auth", clock);
        session = service.beginTransaction(new BeginTransactionRequest()).getSessionId();
    }

    @AfterEach
    void stop() {
        access.close();
    }

    @Test
    void theModuleDefinitionTellsWhereTheUploadsPageIsOpened() {
        var announced =
                new XdsProcessingService(
                                access,
                                "Læge",
                                "test-auth",
                                clock,
                                " https://itb.example/xds-uploads/ ")
                        .getModuleDefinition(new com.gitb.ps.Void())
                        .getModule();

        assertEquals("XdsConnector", announced.getId());
        assertEquals("XdsConnector", announced.getMetadata().getName());
        assertTrue(
                announced
                        .getMetadata()
                        .getDescription()
                        .startsWith("ITB uploads page: https://itb.example/xds-uploads/. "));
    }

    @Test
    void theModuleDefinitionAnnouncesNoPageThatIsSwitchedOff() {
        var description =
                service.getModuleDefinition(new com.gitb.ps.Void())
                        .getModule()
                        .getMetadata()
                        .getDescription();

        assertFalse(description.contains("uploads page"), description);
    }

    private ProcessResponse call(String operation, String... inputs) {
        return callFor(service, session, operation, inputs);
    }

    private static ProcessResponse callFor(
            ProcessingService target, String session, String operation, String... inputs) {
        var r = new ProcessRequest();
        r.setSessionId(session);
        r.setOperation(operation);
        for (int i = 0; i < inputs.length; i += 2)
            r.getInput().add(XdsProcessingService.value(inputs[i], "string", inputs[i + 1]));
        return target.process(r);
    }

    private static AnyContent output(ProcessResponse r, String key) {
        return r.getOutput().stream()
                .filter(i -> key.equals(i.getName()))
                .findFirst()
                .orElseThrow();
    }

    private ProcessResponse search() {
        call("choices");
        return call("search", "patientId", "2512489996", "professional", "professional-1");
    }

    private static String handle(ProcessResponse r) {
        return output(r, "documents").getItem().get(0).getValue();
    }

    private static void failure(ProcessResponse response, String code) {
        assertEquals(TestResultType.FAILURE, response.getReport().getResult());
        assertTrue(
                response.getOutput().stream()
                        .allMatch(
                                i ->
                                        Set.of("errorCode", "errorMessage", "retrievedDocumentLog")
                                                .contains(i.getName())));
        assertEquals(code, output(response, "errorCode").getValue());
        assertFalse(output(response, "errorMessage").getValue().contains("sensitive-STStoken"));
        var bar =
                (com.gitb.tr.BAR)
                        response.getReport()
                                .getReports()
                                .getInfoOrWarningOrError()
                                .get(0)
                                .getValue();
        assertEquals(bar.getDescription(), output(response, "errorMessage").getValue());
        assertEquals(code, bar.getAssertionID());
        assertFalse(bar.getDescription().contains("sensitive-STStoken"));
    }

    @Test
    void stamkortFormUsesSystemIdentityAndFixedSearchValues() {
        registryChoices =
                List.of(
                        new com.trifork.ihexdsapi.service.RegistryRouting.Choice("dds", "DDS"),
                        new com.trifork.ihexdsapi.service.RegistryRouting.Choice(
                                "sfsk", "Stamkort", true));
        identities =
                """
                [{"id":"expired","displayName":"Old system","credentialType":"SYSTEM","validUntil":"2000-01-01T00:00:00Z"},
                 {"id":"system","displayName":"Test system","credentialType":"SYSTEM","certificateKind":"FOCES","validUntil":"2099-01-01T00:00:00Z"}]
                """;
        call("choices");
        failure(call("queryChoices", "registry", "unknown"), "XDS-INPUT");
        var form = call("queryChoices", "registry", "Stamkort");
        assertEquals("true", output(form, "stamkort").getValue());
        assertTrue(output(form, "defaultProfessional").getValue().contains("Test system"));
        assertEquals(1, output(form, "formatLabels").getItem().size());
        var found =
                call(
                        "search",
                        "registry",
                        "Stamkort",
                        "patientId",
                        "2512489996",
                        "professional",
                        "system",
                        "entryTypes",
                        "STABLE",
                        "typeCode",
                        "wrong",
                        "uniqueId",
                        "wrong",
                        "startFromDate",
                        "invalid");
        assertEquals(TestResultType.SUCCESS, found.getReport().getResult());
        var query = lastSearch.path("queryParameters");
        assertEquals("ON-DEMAND", query.path("documentType").get(0).asText());
        assertEquals(1, query.path("documentType").size());
        assertEquals("PDC", query.path("typeCode").path("code").asText());
        assertEquals("1.2.208.184.100.1", query.path("typeCode").path("codeScheme").asText());
        assertTrue(
                query.path("serviceStartFrom").isMissingNode()
                        || query.path("serviceStartFrom").isNull());
        call("retrieve", "document", handle(found), "registry", "dds", "professional", "expired");
        assertEquals("sfsk", lastRetrieve.path("registryId").asText());
        assertEquals("system", lastRetrieve.path("credentialId").asText());
        failure(
                call(
                        "search",
                        "registry",
                        "Stamkort",
                        "patientId",
                        "2512489996",
                        "professional",
                        "system",
                        "formatCode",
                        "code-1"),
                "XDS-INPUT");
        var dds = call("queryChoices", "registry", "DDS");
        assertEquals("false", output(dds, "stamkort").getValue());
        assertEquals("", output(dds, "defaultProfessional").getValue());
        failure(
                call(
                        "search",
                        "registry",
                        "DDS",
                        "patientId",
                        "2512489996",
                        "professional",
                        "system"),
                "XDS-IDENTITY-TYPE");
    }

    @Test
    void stamkortPrefersFirstCurrentFocesWithoutHidingOtherIdentities() {
        registryChoices =
                List.of(
                        new com.trifork.ihexdsapi.service.RegistryRouting.Choice("dds", "DDS"),
                        new com.trifork.ihexdsapi.service.RegistryRouting.Choice(
                                "sfsk", "Stamkort", true));
        identities =
                """
                [{"id":"employee","displayName":"Employee","credentialType":"HEALTHCAREPROFESSIONAL","certificateKind":"MOCES"},
                 {"id":"voces","displayName":"Organisation","credentialType":"SYSTEM","certificateKind":"VOCES"},
                 {"id":"expired","displayName":"Expired FOCES","credentialType":"SYSTEM","certificateKind":"FOCES","validUntil":"2000-01-01T00:00:00Z"},
                 {"id":"future","displayName":"Future FOCES","credentialType":"SYSTEM","certificateKind":"FOCES","validFrom":"2099-01-01T00:00:00Z"},
                 {"id":"foces","displayName":"Preferred, system","credentialType":"SYSTEM","certificateKind":"FOCES"},
                 {"id":"second","displayName":"Preferred, system","credentialType":"SYSTEM","certificateKind":"FOCES"}]
                """;
        call("choices");
        var form = call("queryChoices", "registry", "Stamkort");
        String preferred = output(form, "defaultProfessional").getValue();
        assertEquals("FOCES — Preferred; system — expiry unknown — system identity", preferred);
        assertEquals(6, output(form, "professionalLabels").getItem().size());
        var result =
                call(
                        "search",
                        "registry",
                        "Stamkort",
                        "patientId",
                        "2512489996",
                        "professional",
                        preferred);
        assertEquals(TestResultType.SUCCESS, result.getReport().getResult());
        assertEquals("foces", lastSearch.path("credentialId").asText());
        assertEquals(
                "MOCES — Employee — expiry unknown",
                output(call("queryChoices", "registry", "DDS"), "defaultProfessional").getValue());

        // Without a current FOCES, retain the first current system identity as fallback.
        identities =
                identities.replace(
                        "\"certificateKind\":\"FOCES\"", "\"certificateKind\":\"SYSTEM\"");
        call("choices");
        assertTrue(
                output(call("queryChoices", "registry", "Stamkort"), "defaultProfessional")
                        .getValue()
                        .startsWith("VOCES — Organisation"));
    }

    @Test
    void stamkortWithoutCurrentSystemIdentityLeavesSelectionToUser() {
        registryChoices =
                List.of(
                        new com.trifork.ihexdsapi.service.RegistryRouting.Choice(
                                "sfsk", "Stamkort", true));
        identities =
                """
                [{"id":"employee","displayName":"Employee","credentialType":"HEALTHCAREPROFESSIONAL","certificateKind":"MOCES"},
                 {"id":"expired","displayName":"Expired FOCES","credentialType":"SYSTEM","certificateKind":"FOCES","validUntil":"2000-01-01T00:00:00Z"},
                 {"id":"future","displayName":"Future FOCES","credentialType":"SYSTEM","certificateKind":"FOCES","validFrom":"2099-01-01T00:00:00Z"}]
                """;
        call("choices");
        var form = call("queryChoices", "registry", "Stamkort");
        assertEquals("", output(form, "defaultProfessional").getValue());
        assertEquals(3, output(form, "professionalLabels").getItem().size());
    }

    @Test
    void ddsDefaultsToFirstCurrentMocesAndLeavesInvalidCertificatesUnselected() {
        identities =
                """
                [{"id":"system","displayName":"System","credentialType":"SYSTEM","certificateKind":"FOCES"},
                 {"id":"expired","displayName":"Expired employee","credentialType":"HEALTHCAREPROFESSIONAL","certificateKind":"MOCES","validUntil":"2000-01-01T00:00:00Z"},
                 {"id":"future","displayName":"Future employee","credentialType":"HEALTHCAREPROFESSIONAL","certificateKind":"MOCES","validFrom":"2099-01-01T00:00:00Z"},
                 {"id":"employee","displayName":"Current employee","credentialType":"HEALTHCAREPROFESSIONAL","certificateKind":"MOCES","validUntil":"2028-01-01T00:00:00Z"},
                 {"id":"second","displayName":"Second employee","credentialType":"HEALTHCAREPROFESSIONAL","certificateKind":"MOCES","validUntil":"2028-01-01T00:00:00Z"}]
                """;
        call("choices");
        var form = call("queryChoices", "registry", "default");
        String preferred = output(form, "defaultProfessional").getValue();
        assertEquals("MOCES — Current employee — expires 2028-01-01", preferred);
        assertEquals(5, output(form, "professionalLabels").getItem().size());
        var result = call("search", "patientId", "2512489996", "professional", preferred);
        assertEquals(TestResultType.SUCCESS, result.getReport().getResult());
        assertEquals("employee", lastSearch.path("credentialId").asText());
        identities = identities.replace("2028-01-01", "2000-01-01");
        call("choices");
        assertEquals(
                "",
                output(call("queryChoices", "registry", "default"), "defaultProfessional")
                        .getValue());
    }

    @Test
    void selectedRegistrySurvivesFilteringAndCannotBeOverriddenDuringRetrieval() {
        registryChoices =
                List.of(
                        new com.trifork.ihexdsapi.service.RegistryRouting.Choice(
                                "one", "DDS, TEST"),
                        new com.trifork.ihexdsapi.service.RegistryRouting.Choice(
                                "two", "DDS, TEST"));
        var choices = call("choices");
        assertEquals("2", output(choices, "registryCount").getValue());
        var labels = output(choices, "registryLabels").getItem();
        assertNotEquals(labels.getFirst().getValue(), labels.getLast().getValue());
        assertFalse(labels.getLast().getValue().contains(","));
        for (String invalid : List.of("", "https://untrusted.invalid/registry")) {
            failure(
                    call(
                            "search",
                            "registry",
                            invalid,
                            "patientId",
                            "2512489996",
                            "professional",
                            "professional-1"),
                    "XDS-INPUT");
        }
        assertEquals(0, searchCalls);
        var found =
                call(
                        "search",
                        "registry",
                        labels.getLast().getValue(),
                        "patientId",
                        "2512489996",
                        "professional",
                        "professional-1");
        assertEquals("two", lastSearch.path("registryId").asText());
        var filtered = call("filter");
        assertEquals(TestResultType.SUCCESS, filtered.getReport().getResult());
        var retrieved = call("retrieve", "document", handle(found), "registry", "one");
        assertEquals(TestResultType.SUCCESS, retrieved.getReport().getResult());
        assertEquals("two", lastRetrieve.path("registryId").asText());
        assertTrue(
                retrieved.getReport().getContext().getItem().stream()
                        .anyMatch(
                                i ->
                                        "Registry".equals(i.getName())
                                                && labels.getLast()
                                                        .getValue()
                                                        .equals(i.getValue())));
        call(
                "search",
                "registry",
                "one",
                "patientId",
                "2512489996",
                "professional",
                "professional-1");
        assertEquals("one", lastSearch.path("registryId").asText());
        failure(call("retrieve", "document", handle(found)), "XDS-SELECTION");
    }

    @Test
    void reportDatesUseTheInjectedClock() {
        clock.now = Instant.parse("2031-05-06T07:08:09Z");
        assertEquals(
                Instant.parse("2031-05-06T07:08:09Z"),
                call("choices").getReport().getDate().toGregorianCalendar().toInstant());
        registryChoices = List.of();
        assertEquals(
                Instant.parse("2031-05-06T07:08:09Z"),
                call("choices").getReport().getDate().toGregorianCalendar().toInstant());
    }

    @Test
    void invalidRegistryCatalogueFailsBeforeSearching() {
        registryChoices = List.of();
        failure(call("choices"), "XDS-RESPONSE");
        registryChoices =
                List.of(
                        new com.trifork.ihexdsapi.service.RegistryRouting.Choice("same", "One"),
                        new com.trifork.ihexdsapi.service.RegistryRouting.Choice("same", "Two"));
        failure(call("choices"), "XDS-RESPONSE");
        assertEquals(0, searchCalls);
    }

    @Test
    void roundTripPreservesBytesAndSearchContext() {
        var choices = call("choices");
        var details = choices.getReport().getContext().getItem();
        assertTrue(
                details.stream()
                        .anyMatch(
                                i ->
                                        i.getValue()
                                                .contains(
                                                        "MOCES — Test professional — expires 2028-01-01")));
        assertTrue(details.stream().anyMatch(i -> i.getValue().equals("Læge")));
        assertTrue(
                details.stream().anyMatch(i -> i.getValue().contains("code-1; scheme: scheme-1")));
        assertTrue(
                details.stream()
                        .anyMatch(i -> i.getValue().contains("No patient search has run yet")));
        assertFalse(details.stream().anyMatch(i -> i.getValue().contains("professional-1")));
        assertEquals(
                "Test; with comma (code-1; scheme: scheme-1)",
                output(choices, "typeLabels").getItem().get(1).getValue());
        var found =
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        "professional-1",
                        "typeCode",
                        output(choices, "typeCodes").getItem().get(1).getValue(),
                        "startFromDate",
                        "2026-01-01T00:00:00Z",
                        "endToDate",
                        "2026-02-01T00:00:00Z");
        assertEquals(TestResultType.SUCCESS, found.getReport().getResult());
        assertEquals("Approved", lastSearch.at("/queryParameters/availabilityStatus").asText());
        assertEquals("STABLE", lastSearch.at("/queryParameters/documentType/0").asText());
        assertEquals("ON-DEMAND", lastSearch.at("/queryParameters/documentType/1").asText());
        assertEquals("scheme-1", lastSearch.at("/queryParameters/typeCode/codeScheme").asText());
        assertEquals("20260101000000", lastSearch.at("/queryParameters/startFromDtm").asText());
        assertFalse(lastSearch.at("/context/consentOverride").asBoolean());
        assertEquals("Læge", lastSearch.at("/context/role").asText());
        var retrieved = call("retrieve", "document", handle(found));
        assertEquals(TestResultType.SUCCESS, retrieved.getReport().getResult());
        assertArrayEquals(
                document, Base64.getDecoder().decode(output(retrieved, "document").getValue()));
        assertEquals("binary", output(retrieved, "document").getType());
        assertTrue(output(retrieved, "retrievedDocumentLog").getValue().contains("<!-- æøå -->"));
        assertArrayEquals(document, reportAttachment(retrieved));
        assertEquals(lastSearch.get("context"), lastRetrieve.get("context"));
        assertEquals("professional-1", lastRetrieve.path("credentialId").asText());
        assertEquals("repo-1", lastRetrieve.at("/queryParameters/repositoryId").asText());
        assertEquals(
                "false", lastRetrieve.at("/queryParameters/includeFormattedResponse").asText());
        assertEquals("2512489996", lastRetrieve.at("/queryParameters/patientId").asText());
        failure(call("retrieve", "document", handle(found)), "XDS-SELECTION");
    }

    @Test
    void partialDateBoundsPreserveTheirPrecisionInAllFourFields() {
        call("choices");
        var result =
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        "professional-1",
                        "startFromDate",
                        "2026",
                        "startToDate",
                        "2026-10",
                        "endFromDate",
                        "2026-10-25",
                        "endToDate",
                        "2026-10-25T02");
        assertEquals(TestResultType.SUCCESS, result.getReport().getResult());
        assertEquals("2026", lastSearch.at("/queryParameters/startFromDtm").asText());
        assertEquals("202610", lastSearch.at("/queryParameters/startToDtm").asText());
        assertEquals("20261025", lastSearch.at("/queryParameters/endFromDtm").asText());
        assertEquals("2026102502", lastSearch.at("/queryParameters/endToDtm").asText());
        assertTrue(lastSearch.at("/queryParameters/startFromDate").isNull());
    }

    @Test
    void entryTypesRespectSelectionsAndRejectUnrecognisedOrEmptyValues() {
        var choices = call("choices");
        var labels =
                output(choices, "entryTypeLabels").getItem().stream()
                        .map(AnyContent::getValue)
                        .toList();
        assertEquals(String.join(",", labels), output(choices, "defaultEntryTypes").getValue());
        for (int i = 0; i < labels.size(); i++) {
            var found =
                    call(
                            "search",
                            "patientId",
                            "2512489996",
                            "professional",
                            "professional-1",
                            "entryTypes",
                            labels.get(i));
            assertEquals(TestResultType.SUCCESS, found.getReport().getResult());
            assertEquals(
                    List.of(i == 0 ? "STABLE" : "ON-DEMAND"),
                    GitbXdsAccess.JSON.convertValue(
                            lastSearch.at("/queryParameters/documentType"), List.class));
        }
        for (String invalid : List.of("", "Any", "unknown", labels.get(0) + ",unknown")) {
            lastSearch = null;
            failure(
                    call(
                            "search",
                            "patientId",
                            "2512489996",
                            "professional",
                            "professional-1",
                            "entryTypes",
                            invalid),
                    "XDS-INPUT");
            assertNull(lastSearch);
        }
        var found =
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        "professional-1",
                        "entryTypes",
                        String.join(",", labels));
        assertEquals(TestResultType.SUCCESS, found.getReport().getResult());
        assertEquals(2, lastSearch.at("/queryParameters/documentType").size());
    }

    @Test
    void retrievalUsesSavedCommunityEvenWhenInteractionTriesToOverrideIt() {
        rows =
                rows.replace(
                        "\"repositoryID\":",
                        "\"homeCommunityId\":\"urn:oid:1.2.3.6\",\"repositoryID\":");
        var found = search();
        var retrieved =
                call("retrieve", "document", handle(found), "homeCommunityId", "urn:oid:9.9");
        assertEquals(TestResultType.SUCCESS, retrieved.getReport().getResult());
        assertEquals(
                "urn:oid:1.2.3.6", lastRetrieve.at("/queryParameters/homeCommunityId").asText());
        assertArrayEquals(
                document, Base64.getDecoder().decode(output(retrieved, "document").getValue()));
    }

    @Test
    void multipleCodesUseArraysAndKeepTypeAndFormatSeparate() {
        var choices = call("choices");
        String types =
                output(choices, "typeCodes").getItem().get(1).getValue()
                        + ","
                        + output(choices, "typeCodes").getItem().get(2).getValue();
        String formats =
                output(choices, "formatCodes").getItem().get(1).getValue()
                        + ","
                        + output(choices, "formatCodes").getItem().get(2).getValue();
        var response =
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        "professional-1",
                        "typeCode",
                        types,
                        "formatCode",
                        formats);
        assertEquals(TestResultType.SUCCESS, response.getReport().getResult());
        for (String field : List.of("type", "format")) {
            assertFalse(lastSearch.path("queryParameters").hasNonNull(field + "Code"));
            assertEquals(2, lastSearch.at("/queryParameters/" + field + "Codes").size());
            assertEquals(
                    "code-1", lastSearch.at("/queryParameters/" + field + "Codes/0/code").asText());
            assertEquals(
                    "scheme-2",
                    lastSearch.at("/queryParameters/" + field + "Codes/1/codeScheme").asText());
        }
        lastSearch = null;
        for (String invalid : List.of("any," + types, types + ",unknown", types + ",")) {
            failure(
                    call(
                            "search",
                            "patientId",
                            "2512489996",
                            "professional",
                            "professional-1",
                            "typeCode",
                            invalid),
                    "XDS-INPUT");
            assertNull(lastSearch);
        }
        failure(
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        "professional-1",
                        "formatCode",
                        types),
                "XDS-INPUT");
        assertNull(lastSearch);
        String first = output(choices, "typeCodes").getItem().get(1).getValue();
        call(
                "search",
                "patientId",
                "2512489996",
                "professional",
                "professional-1",
                "typeCode",
                first + "," + first);
        assertTrue(lastSearch.path("queryParameters").hasNonNull("typeCode"));
        call(
                "search",
                "patientId",
                "2512489996",
                "professional",
                "professional-1",
                "typeCode",
                "any",
                "formatCode",
                "");
        assertFalse(lastSearch.path("queryParameters").hasNonNull("typeCode"));
        assertFalse(lastSearch.path("queryParameters").hasNonNull("formatCode"));
    }

    @Test
    void readableSelectionsResolveToTheOriginalBackendValues() {
        var choices = call("choices");
        String professional = output(choices, "professionalLabels").getItem().get(0).getValue();
        String type = output(choices, "typeLabels").getItem().get(1).getValue();
        String format = output(choices, "formatLabels").getItem().get(2).getValue();
        var found =
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        professional,
                        "typeCode",
                        type,
                        "formatCode",
                        format);
        assertEquals(TestResultType.SUCCESS, found.getReport().getResult());
        assertEquals("professional-1", lastSearch.path("credentialId").asText());
        assertEquals("code-1", lastSearch.at("/queryParameters/typeCode/code").asText());
        assertEquals("scheme-2", lastSearch.at("/queryParameters/formatCode/codeScheme").asText());
        String selectedDocument = output(found, "documentLabels").getItem().get(0).getValue();
        assertEquals(
                TestResultType.SUCCESS,
                call("retrieve", "document", selectedDocument).getReport().getResult());
        assertEquals("doc-1", lastRetrieve.at("/queryParameters/documentId").asText());
        failure(call("retrieve", "document", selectedDocument), "XDS-SELECTION");
    }

    @Test
    void readableMultipleCodesAndAnyRetainSearchSemantics() {
        var choices = call("choices");
        String selected =
                String.join(
                        ",",
                        output(choices, "typeLabels").getItem().subList(1, 3).stream()
                                .map(AnyContent::getValue)
                                .toList());
        var result =
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        "professional-1",
                        "typeCode",
                        selected);
        assertEquals(TestResultType.SUCCESS, result.getReport().getResult());
        assertEquals("ON-DEMAND", lastSearch.at("/queryParameters/documentType/1").asText());
        assertEquals(2, lastSearch.at("/queryParameters/typeCodes").size());
        assertEquals("code-1", lastSearch.at("/queryParameters/typeCodes/0/code").asText());
        lastSearch = null;
        failure(
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        "professional-1",
                        "typeCode",
                        "Any," + selected),
                "XDS-INPUT");
        assertNull(lastSearch);
        call(
                "search",
                "patientId",
                "2512489996",
                "professional",
                "professional-1",
                "typeCode",
                "Any",
                "formatCode",
                "Any");
        assertFalse(lastSearch.path("queryParameters").hasNonNull("typeCode"));
        assertFalse(lastSearch.path("queryParameters").hasNonNull("formatCode"));
    }

    @Test
    void duplicateIdentityLabelsRemainDistinctAndTamperedLabelsAreRejected() {
        identities = identities.replace("Test professional", "Test, professional");
        identities =
                identities.substring(0, identities.length() - 1)
                        + ","
                        + identities.substring(1).replace("professional-1", "professional-2");
        var choices = call("choices");
        var labels = output(choices, "professionalLabels").getItem();
        String first = labels.get(0).getValue(), second = labels.get(1).getValue();
        assertTrue(first.contains("Test; professional"));
        assertEquals(first + " [2]", second);
        call("search", "patientId", "2512489996", "professional", second);
        assertEquals("professional-2", lastSearch.path("credentialId").asText());
        lastSearch = null;
        failure(
                call("search", "patientId", "2512489996", "professional", first + " changed"),
                "XDS-INPUT");
        failure(
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        first,
                        "typeCode",
                        "Invented code (injected)"),
                "XDS-INPUT");
        assertNull(lastSearch);
    }

    @Test
    void documentPayloadCanExceedMetadataLengthLimit() {
        document =
                ("<ClinicalDocument xmlns='urn:hl7-org:v3'><!--"
                                + "x".repeat(20000)
                                + "--></ClinicalDocument>")
                        .getBytes(StandardCharsets.UTF_8);
        String handle = handle(search());
        var result = call("retrieve", "document", handle);
        assertEquals(TestResultType.SUCCESS, result.getReport().getResult());
        assertArrayEquals(
                document, Base64.getDecoder().decode(output(result, "document").getValue()));
    }

    @Test
    void aLookupOfAnyDocumentReturnsANonCdaButTheReleaseTestsStillRejectIt() {
        document = "Plain text, not a CDA".getBytes(StandardCharsets.UTF_8);
        String handle = handle(search());
        // The CDA release tests keep the CDA check: the bytes are kept but the step fails.
        failure(call("retrieve", "document", handle), "XDS-CONTENT");
        handle = handle(search());
        var result = call("retrieve", "document", handle, "anyDocument", "true");
        assertEquals(TestResultType.SUCCESS, result.getReport().getResult());
        assertArrayEquals(
                document, Base64.getDecoder().decode(output(result, "document").getValue()));
        assertEquals("false", output(result, "documentIsCda").getValue());
        assertEquals("text/plain", output(result, "document").getMimeType());
        // An empty document is still refused.
        document = new byte[0];
        failure(
                call("retrieve", "document", handle(search()), "anyDocument", "true"),
                "XDS-CONTENT");
    }

    @Test
    void aLookupOfACdaReportsItAsOneSoTheViewerCanRenderIt() {
        document = "<ClinicalDocument xmlns='urn:hl7-org:v3'/>".getBytes(StandardCharsets.UTF_8);
        var result = call("retrieve", "document", handle(search()), "anyDocument", "true");
        assertEquals("true", output(result, "documentIsCda").getValue());
        assertEquals("application/xml", output(result, "document").getMimeType());
    }

    @Test
    void aReleaseTestStartsItsSearchWithItsOwnTypeAndFormatCodeSelected() {
        withReleaseCodes = true;
        call("choices");
        var qfdd = call("queryChoices", "release", "qfdd.v1.2");
        assertEquals(
                "Questionnaire Form Definition Document (74468-0; scheme: 2.16.840.1.113883.6.1)",
                output(qfdd, "defaultTypeLabels").getValue());
        assertEquals(
                "QFDD 1.2 format (urn:ad:dk:medcom:qfdd-v1.2:full; scheme: 1.2.208.184.100.10)",
                output(qfdd, "defaultFormatLabels").getValue());
        // Every preselected label must be one the form actually offers.
        assertTrue(
                output(qfdd, "formatLabels").getItem().stream()
                        .anyMatch(
                                i ->
                                        i.getValue()
                                                .equals(
                                                        output(qfdd, "defaultFormatLabels")
                                                                .getValue())));
        // The general-purpose search, an unknown release and a release whose codes are not offered
        // preselect nothing.
        for (var other : List.of("", "invented.v1", "apd.v2.0.1")) {
            var form = call("queryChoices", "release", other);
            assertEquals("", output(form, "defaultTypeLabels").getValue(), other);
            assertEquals("", output(form, "defaultFormatLabels").getValue(), other);
            assertEquals("Any", output(form, "defaultStamkortFormat").getValue(), other);
        }
        assertEquals("", output(call("queryChoices"), "defaultTypeLabels").getValue());
    }

    @Test
    void noResultsAndUniqueIdFilter() {
        call("choices");
        var result =
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        "professional-1",
                        "uniqueId",
                        "not-present");
        assertEquals("0", output(result, "count").getValue());
        assertTrue(output(result, "documents").getItem().isEmpty());
        assertEquals(TestResultType.SUCCESS, result.getReport().getResult());
        assertFalse(lastSearch.path("queryParameters").hasNonNull("uniqueId"));
    }

    @Test
    void allResultsRemainExplicitChoices() {
        rows =
                rows.substring(0, rows.length() - 1)
                        + ","
                        + rows.substring(1).replace("doc-1", "doc-2");
        var result = search();
        assertEquals("2", output(result, "count").getValue());
        assertNull(lastRetrieve);
        assertEquals(2, output(result, "documentLabels").getItem().size());
    }

    @Test
    void searchMarksDocumentsUploadedViaItbAndCountsThem() {
        rows =
                rows.substring(0, rows.length() - 1)
                        + ","
                        + rows.substring(1).replace("doc-1", "doc-2");
        rows =
                rows.replace(
                        "\"documentId\":\"doc-1\"",
                        "\"entryUuid\":\"urn:uuid:one\",\"documentId\":\"doc-1\"");
        rows =
                rows.replace(
                        "\"documentId\":\"doc-2\"",
                        "\"entryUuid\":\"urn:uuid:two\",\"documentId\":\"doc-2\"");
        itbEntries = java.util.Set.of("urn:uuid:two");
        var result = search();
        var labels = output(result, "documentLabels").getItem();
        assertEquals(2, labels.size());
        assertFalse(labels.get(0).getValue().contains("ITB upload"));
        assertTrue(labels.get(1).getValue().endsWith("| ITB upload"));
        assertTrue(output(result, "summary").getValue().endsWith("Uploaded via ITB: 1 of 2."));
    }

    @Test
    void searchLabelsNothingWhenNoEntryCarriesTheMarker() {
        var result = search();
        assertFalse(output(result, "documentLabels").getItem().get(0).getValue().contains("ITB"));
        assertTrue(output(result, "summary").getValue().endsWith("Uploaded via ITB: 0 of 1."));
    }

    private ProcessResponse searchThreeRepositories() {
        String row = rows.substring(1, rows.length() - 1);
        rows =
                "["
                        + row.replace("repo-1", "1.2.208.176.43210.8.1.30")
                        + ","
                        + row.replace("doc-1", "doc-2")
                                .replace("repo-1", "1.2.208.176.43210.8.1.29")
                        + ","
                        + row.replace("doc-1", "doc-3").replace("repo-1", "2.999.1")
                        + "]";
        return search();
    }

    @Test
    void repositoryFilteringIncludesExcludesAndRestoresWithoutSearchingAgain() {
        var found = searchThreeRepositories();
        var repos = output(found, "repositoryLabels").getItem();
        assertTrue(repos.get(0).getValue().contains("KIH Repository · TEST1 / PRODTEST"));
        assertTrue(repos.get(2).getValue().contains("2.999.1"));
        String selection = repos.get(0).getValue() + "," + repos.get(2).getValue();
        var only =
                call(
                        "filter",
                        "repositoryMode",
                        "Only selected repositories",
                        "repositories",
                        selection);
        assertEquals("2", output(only, "count").getValue());
        assertTrue(
                output(only, "summary")
                        .getValue()
                        .contains(
                                "Included repositories: KIH Repository · TEST1 / PRODTEST; 2.999.1."));
        assertTrue(
                output(only, "summary")
                        .getValue()
                        .contains("Excluded repositories: KIH Repository · TEST2."));
        assertEquals(
                output(found, "documents").getItem().get(2).getValue(),
                output(only, "documents").getItem().get(1).getValue());
        var excluded =
                call(
                        "filter",
                        "repositoryMode",
                        "Exclude selected repositories",
                        "repositories",
                        selection);
        assertEquals("1", output(excluded, "count").getValue());
        assertTrue(
                output(excluded, "summary")
                        .getValue()
                        .contains("Included repositories: KIH Repository · TEST2."));
        assertTrue(
                output(excluded, "summary")
                        .getValue()
                        .contains(
                                "Excluded repositories: KIH Repository · TEST1 / PRODTEST; 2.999.1."));
        assertEquals(output(found, "documents").getItem().get(1).getValue(), handle(excluded));
        failure(call("retrieve", "document", handle(found)), "XDS-SELECTION");
        failure(
                call(
                        "retrieve",
                        "document",
                        output(found, "documentLabels").getItem().get(0).getValue()),
                "XDS-SELECTION");
        assertNull(lastRetrieve);
        String all = String.join(",", repos.stream().map(AnyContent::getValue).toList());
        var empty =
                call(
                        "filter",
                        "repositoryMode",
                        "Exclude selected repositories",
                        "repositories",
                        all);
        assertEquals("0", output(empty, "count").getValue());
        assertTrue(output(empty, "summary").getValue().contains("Included repositories: None."));
        assertEquals(3, output(empty, "repositoryLabels").getItem().size());
        for (String mode :
                List.of(
                        "All repositories",
                        "Only selected repositories",
                        "Exclude selected repositories")) {
            assertEquals(
                    "3",
                    output(call("filter", "repositoryMode", mode, "repositories", ""), "count")
                            .getValue());
        }
        assertEquals(
                "3",
                output(
                                call(
                                        "filter",
                                        "repositoryMode",
                                        "All repositories",
                                        "repositories",
                                        all),
                                "count")
                        .getValue());
        assertEquals(1, searchCalls);
        assertEquals(
                TestResultType.SUCCESS,
                call(
                                "retrieve",
                                "document",
                                output(found, "documentLabels").getItem().get(2).getValue())
                        .getReport()
                        .getResult());
        assertEquals("doc-3", lastRetrieve.at("/queryParameters/documentId").asText());
        assertEquals("2.999.1", lastRetrieve.at("/queryParameters/repositoryId").asText());
    }

    @Test
    void repositorySelectionsAreBoundToCurrentSearchAndRejectTampering() {
        failure(call("filter"), "XDS-SELECTION");
        var found = searchThreeRepositories();
        String repository = output(found, "repositories").getItem().get(0).getValue();
        assertEquals(
                "1",
                output(
                                call(
                                        "filter",
                                        "repositoryMode",
                                        "Only selected repositories",
                                        "repositories",
                                        repository),
                                "count")
                        .getValue());
        for (String invalid : List.of("1.2.208.176.43210.8.1.30", repository + ",", "invented")) {
            failure(
                    call(
                            "filter",
                            "repositoryMode",
                            "Only selected repositories",
                            "repositories",
                            invalid),
                    "XDS-INPUT");
            failure(call("retrieve", "document", handle(found)), "XDS-SELECTION");
        }
        failure(call("filter", "repositoryMode", "invalid"), "XDS-INPUT");
        String other = service.beginTransaction(new BeginTransactionRequest()).getSessionId();
        callFor(service, other, "choices");
        callFor(
                service,
                other,
                "search",
                "patientId",
                "2512489996",
                "professional",
                "professional-1");
        failure(callFor(service, other, "filter", "repositories", repository), "XDS-INPUT");
        search();
        failure(call("filter", "repositories", repository), "XDS-INPUT");
        assertNull(lastRetrieve);
    }

    private static byte[] reportAttachment(ProcessResponse response) {
        var attachment =
                response.getReport().getContext().getItem().stream()
                        .filter(i -> "retrieved-document".equals(i.getName()))
                        .findFirst()
                        .orElseThrow();
        return Base64.getDecoder().decode(attachment.getValue());
    }

    private static void assertSummaryOnly(ProcessResponse response, String expected) {
        var items = response.getReport().getContext().getItem();
        assertEquals(2, items.size());
        assertEquals("Registry", items.getLast().getName());
        assertEquals("Configured XDS registry", items.getLast().getValue());
        assertEquals("Results", items.getFirst().getName());
        assertEquals(expected, items.getFirst().getValue());
    }

    @Test
    void compactLabelsStayDistinctAndOnlySelectedMetadataIsReported() {
        String id = "1.2.208.184^same-long-prefix-unique-document-";
        String row =
                rows.substring(1, rows.length() - 1)
                        .replace("repo-1", "1.2.208.176.43210.8.1.30")
                        .replace("\"PHMR\"", "\"Personal Health Monitoring Report\"");
        rows = "[" + row.replace("doc-1", id + "1") + "," + row.replace("doc-1", id + "2") + "]";
        var found = search();
        var labels = output(found, "documentLabels").getItem();
        assertNotEquals(labels.get(0).getValue(), labels.get(1).getValue());
        assertTrue(labels.get(0).getValue().startsWith("#1 | " + id.substring(0, 17) + "… | "));
        assertTrue(labels.get(1).getValue().startsWith("#2 | " + id.substring(0, 17) + "… | "));
        for (var label : labels) {
            assertTrue(label.getValue().length() < 120);
            assertTrue(
                    label.getValue()
                            .contains(
                                    "KIH Repository · TEST1 / PRODTEST | PHMR | 2024-01-01 00:00 UTC"));
            assertFalse(label.getValue().contains(","));
        }
        assertSummaryOnly(
                found,
                "Showing 2 of 2 fetched documents. All repositories. Uploaded via ITB: 0 of 2.");
        var filtered = call("filter", "repositoryMode", "All repositories");
        assertSummaryOnly(
                filtered,
                "Showing 2 of 2 fetched documents. All repositories. Uploaded via ITB: 0 of 2.");
        var retrieved = call("retrieve", "document", labels.get(1).getValue());
        assertEquals(TestResultType.SUCCESS, retrieved.getReport().getResult());
        assertEquals(3, retrieved.getReport().getContext().getItem().size());
        var selected = retrieved.getReport().getContext().getItem().getFirst();
        assertEquals("Selected document", selected.getName());
        assertTrue(selected.getValue().contains(id + "2"));
        assertFalse(selected.getValue().contains(id + "1"));
        assertTrue(selected.getValue().contains("2024-01-01T00:00:00Z"));
        assertTrue(selected.getValue().contains("1.2.208.176.43210.8.1.30"));
        assertEquals(id + "2", lastRetrieve.at("/queryParameters/documentId").asText());
    }

    @Test
    void handlesCannotCrossSessionsOrSearches() {
        String handle = handle(search());
        String other = service.beginTransaction(new BeginTransactionRequest()).getSessionId();
        failure(callFor(service, other, "retrieve", "document", handle), "XDS-SELECTION");
        search();
        failure(call("retrieve", "document", handle), "XDS-SELECTION");
    }

    @Test
    void invalidSearchAlsoInvalidatesHandles() {
        String handle = handle(search());
        failure(call("search", "patientId", "bad", "professional", "professional-1"), "XDS-INPUT");
        failure(call("retrieve", "document", handle), "XDS-SELECTION");
    }

    @Test
    void inputValidation() {
        call("choices");
        failure(
                call("search", "patientId", "2512489996", "professional", "unconfigured"),
                "XDS-INPUT");
        failure(
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        "professional-1",
                        "typeCode",
                        "arbitrary"),
                "XDS-INPUT");
        failure(
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        "professional-1",
                        "startFromDate",
                        "2026-02-29"),
                "XDS-INPUT");
        failure(
                call(
                        "search",
                        "patientId",
                        "2512489996",
                        "professional",
                        "professional-1",
                        "startFromDate",
                        "2026-02-01T00:00:00Z",
                        "startToDate",
                        "2026-01-01T00:00:00Z"),
                "XDS-INPUT");
        assertNull(lastSearch);
    }

    @Test
    void expiredAndEndedTransactions() {
        search();
        clock.now = clock.now.plus(Duration.ofMinutes(31));
        failure(call("search"), "XDS-EXPIRED");
        session = service.beginTransaction(new BeginTransactionRequest()).getSessionId();
        var end = new BasicRequest();
        end.setSessionId(session);
        service.endTransaction(end);
        failure(call("choices"), "XDS-EXPIRED");
    }

    @Test
    void upstreamErrorsAreNotCdaFailures() {
        call("choices");
        status = 403;
        failure(
                call("search", "patientId", "2512489996", "professional", "professional-1"),
                "XDS-ACCESS");
        status = 400;
        var badRequest =
                call("search", "patientId", "2512489996", "professional", "professional-1");
        failure(badRequest, "XDS-BACKEND");
        assertFalse(output(badRequest, "errorMessage").getValue().contains("HTTP"));
        status = 500;
        failure(call("choices"), "XDS-BACKEND");
        status = 200;
        call("choices");
        error = ",\"errors\":[{\"severity\":\"ERROR\",\"codeContext\":\"sensitive-STStoken\"}]";
        failure(
                call("search", "patientId", "2512489996", "professional", "professional-1"),
                "XDS-REGISTRY");
    }

    @Test
    void timeoutIsReported() {
        delay = 1000;
        failure(call("choices"), "XDS-TIMEOUT");
    }

    @Test
    void partialSearchErrorsExplainWhyDocumentsAreNotOffered() {
        error =
                ",\"errors\":[{\"severity\":\"ERROR\",\"errorCode\":\"XDSRegistryMetadataError , REGISTRY_METADATA_ERROR\",\"codeContext\":\"sensitive-STStoken\"},"
                        + "{\"severity\":\"ERROR\",\"codeContext\":\"urn:dk:nsi:Information Withheld due to Extraction Error\"},"
                        + "{\"severity\":\"WARNING\",\"codeContext\":\"urn:dk:nsi:Consent Filter Applied\"}]";
        var result = search();
        failure(result, "XDS-REGISTRY");
        String message = output(result, "errorMessage").getValue();
        assertTrue(message.contains("1 document(s) and 2 registry error(s)"));
        assertTrue(message.contains("invalid registry metadata"));
        assertTrue(message.contains("information withheld due to an extraction error"));
        assertTrue(message.contains("results may be incomplete"));
        assertFalse(message.contains("CDA validation has not run")); // TDL adds this once.
        rows = "[]";
        assertTrue(output(search(), "errorMessage").getValue().contains("0 document(s)"));
    }

    @Test
    void warningOnlySearchStillOffersDocuments() {
        error = ",\"errors\":[{\"severity\":\"WARNING\",\"codeContext\":\"sensitive-STStoken\"}]";
        var result = search();
        assertEquals(TestResultType.SUCCESS, result.getReport().getResult());
        assertNotNull(handle(result));
    }

    @Test
    void noActiveRegistriesHasAnActionableSafeMessage() {
        call("choices");
        status = 400;
        errorBody =
                "{\"error\":\"org.apache.cxf.binding.soap.SoapFault: Ingen aktive registries\",\"otherError\":[\"sensitive-STStoken\"]}";
        var response = call("search", "patientId", "2512489996", "professional", "professional-1");
        failure(response, "XDS-NO-ACTIVE-REGISTRIES");
        assertTrue(output(response, "errorMessage").getValue().contains("Type code: Any"));
        assertTrue(output(response, "errorMessage").getValue().contains("no active registries"));
        status = 403;
        failure(
                call("search", "patientId", "2512489996", "professional", "professional-1"),
                "XDS-ACCESS");
        status = 400;
        failure(call("choices"), "XDS-BACKEND");
    }

    @Test
    void unknownBackendFaultsRemainRedacted() {
        call("choices");
        status = 400;
        for (String body :
                List.of(
                        "{\"error\":\"org.apache.cxf.binding.soap.SoapFault: Ingen aktive registries sensitive-STStoken\"}",
                        "{\"error\":\"sensitive-STStoken\"}",
                        "null",
                        "<html>sensitive-STStoken</html>")) {
            errorBody = body;
            failure(
                    call("search", "patientId", "2512489996", "professional", "professional-1"),
                    "XDS-BACKEND");
        }
    }

    @Test
    void retrievalGatewayErrorReachesReportAndLogOutputWithoutBackendContext() {
        rows = rows.replace("repo-1", "1.2.208.176.43210.8.1.30");
        String selected = handle(search());
        status = 400;
        errorBody =
                "{\"error_code\":1000,\"error\":\"Failed to retrieve document sensitive-STStoken\","
                        + "\"otherError\":[\"Responding gateway identified by Repository Unique Id: private-repository could not be contacted., XDSUnavailableCommunity , UNAVAILABLE_COMMUNITY, ERROR, null\"]}";
        var response = call("retrieve", "document", selected);
        failure(response, "XDS-REGISTRY");
        String message = output(response, "errorMessage").getValue();
        assertTrue(message.contains("ITI-43) failed."));
        assertTrue(message.contains("XDSUnavailableCommunity"));
        assertTrue(message.contains("gateway is unavailable"));
        assertTrue(message.contains("Retry later"));
        assertTrue(
                message.contains(
                        "Selected repository: 1.2.208.176.43210.8.1.30 (KIH Repository, TEST1 / PRODTEST)."));
        assertEquals(
                "1.2.208.176.43210.8.1.30",
                lastRetrieve.at("/queryParameters/repositoryId").asText());
        assertFalse(message.contains("private-repository"));
        assertEquals(
                "No retrieved document bytes are available.",
                output(response, "retrievedDocumentLog").getValue());
        var metadata = response.getReport().getContext().getItem();
        assertEquals(2, metadata.size());
        assertEquals("Configured XDS registry", metadata.getLast().getValue());
        assertEquals("Selected document", metadata.getFirst().getName());
        assertTrue(metadata.getFirst().getValue().contains("Unique ID: doc-1"));
    }

    @Test
    void retrievalFailuresIdentifyOnlyTheSavedRepositoryWithSafeUnknownFallbacks() {
        for (String repository :
                List.of("2.999.1", "private-repository", "1.2.3\nERROR injected")) {
            rows =
                    "[{\"patientId\":\"2512489996\",\"documentId\":\"doc-1\",\"repositoryID\":"
                            + GitbXdsAccess.JSON.valueToTree(repository)
                            + "}]";
            status = 200;
            String selected = handle(search());
            status = 400;
            errorBody = "{\"error\":\"sensitive-STStoken repository 1.2.208.176.43210.8.1.30\"}";
            var response = call("retrieve", "document", selected);
            failure(response, "XDS-BACKEND");
            String message = output(response, "errorMessage").getValue();
            assertFalse(message.contains("KIH"));
            assertFalse(message.contains("1.2.208.176.43210.8.1.30"));
            assertFalse(message.contains("private-repository"));
            assertFalse(message.contains("ERROR injected"));
            assertEquals(repository, lastRetrieve.at("/queryParameters/repositoryId").asText());
            assertTrue(
                    message.contains(
                            repository.equals("2.999.1")
                                    ? "Selected repository: 2.999.1 (name/environment unknown)."
                                    : "Selected repository: unrecognised repository identifier"));
        }
    }

    @Test
    void rejectsWrongPatientAndIncompleteMetadata() {
        rows = rows.replace("2512489996", "9999999999");
        failure(search(), "XDS-RESPONSE");
        rows = "[{}]";
        failure(search(), "XDS-RESPONSE");
    }

    @Test
    void rejectsNonCdaMalformedXmlAndExternalEntities() {
        for (String content :
                List.of(
                        "<html/>",
                        "<ClinicalDocument",
                        "<!DOCTYPE x [<!ENTITY secret SYSTEM 'file:///etc/passwd'>]><ClinicalDocument xmlns='urn:hl7-org:v3'>&secret;</ClinicalDocument>")) {
            String handle = handle(search());
            document = content.getBytes(StandardCharsets.UTF_8);
            var response = call("retrieve", "document", handle);
            failure(response, "XDS-CONTENT");
            assertTrue(output(response, "retrievedDocumentLog").getValue().contains(content));
            assertArrayEquals(document, reportAttachment(response));
        }
    }

    @Test
    void previewIsBoundedWhileOriginalAttachmentRemainsComplete() {
        document = ("<html>" + "x".repeat(100000) + "</html>").getBytes(StandardCharsets.UTF_8);
        var response = call("retrieve", "document", handle(search()));
        failure(response, "XDS-CONTENT");
        String preview = output(response, "retrievedDocumentLog").getValue();
        assertTrue(preview.contains("Preview truncated"));
        assertTrue(preview.length() < DocumentPreview.LIMIT + 1000);
        assertArrayEquals(document, reportAttachment(response));
        assertTrue(
                DocumentPreview.format(
                                "<?xml version='1.0'?><html>æøå</html>"
                                        .getBytes(StandardCharsets.UTF_16))
                        .contains("æøå"));
    }

    @Test
    void soapContractPublishesAndRoundTrips() throws Exception {
        int port;
        try (var socket = new java.net.ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        Endpoint endpoint = Endpoint.publish("http://127.0.0.1:" + port + "/processing", service);
        try {
            var soap =
                    new ProcessingServiceService(
                                    URI.create("http://127.0.0.1:" + port + "/processing?wsdl")
                                            .toURL())
                            .getProcessingServicePort();
            String id = soap.beginTransaction(new BeginTransactionRequest()).getSessionId();
            assertNotNull(soap.getModuleDefinition(new com.gitb.ps.Void()));
            var choices = callFor(soap, id, "choices");
            assertEquals(TestResultType.SUCCESS, choices.getReport().getResult());
            assertEquals(
                    "professional-1", output(choices, "professionals").getItem().get(0).getValue());
            var found =
                    callFor(
                            soap,
                            id,
                            "search",
                            "patientId",
                            "2512489996",
                            "professional",
                            "professional-1");
            var retrieved = callFor(soap, id, "retrieve", "document", handle(found));
            assertArrayEquals(
                    document, Base64.getDecoder().decode(output(retrieved, "document").getValue()));
            found =
                    callFor(
                            soap,
                            id,
                            "search",
                            "patientId",
                            "2512489996",
                            "professional",
                            "professional-1");
            document = "<html>bad\u0000content</html>".getBytes(StandardCharsets.UTF_8);
            retrieved = callFor(soap, id, "retrieve", "document", handle(found));
            failure(retrieved, "XDS-CONTENT");
            assertTrue(
                    output(retrieved, "retrievedDocumentLog")
                            .getValue()
                            .contains("bad\\u0000content"));
            assertArrayEquals(document, reportAttachment(retrieved));
        } finally {
            endpoint.stop();
        }
    }

    private static final String CPR = "0103660140";
    private static final String CDA_ID = "1.2.3.4.5^1c04299e";

    private static String cda(String patientId, String documentId) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<ClinicalDocument xmlns=\"urn:hl7-org:v3\">"
                + "<id root=\"1.2.3.4.5\" extension=\""
                + documentId
                + "\"/>"
                + "<code code=\"74468-0\" codeSystem=\"2.16.840.1.113883.6.1\"/>"
                + "<title>Test form</title><effectiveTime value=\"20250513120000+0200\"/>"
                + "<recordTarget><patientRole><id root=\"1.2.208.176.1.2\" extension=\""
                + patientId
                + "\"/>"
                + "</patientRole></recordTarget></ClinicalDocument>";
    }

    private static String base64(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private void writableRegistry(boolean submit, boolean deprecate) {
        registryChoices =
                List.of(
                        new com.trifork.ihexdsapi.service.RegistryRouting.Choice(
                                "default", "Configured XDS registry", false, submit, deprecate));
    }

    /** Runs choices, queryChoices and prepareUpload for a pasted CDA; returns the form labels. */
    private ProcessResponse prepared(String xml) {
        call("choices");
        call("queryChoices", "registry", "Configured XDS registry");
        return call("prepareUpload", "documentText", xml);
    }

    private ProcessResponse submitFirstFormat(ProcessResponse prepared) {
        return call(
                "submit",
                "registry",
                "Configured XDS registry",
                "professional",
                "professional-1",
                "formatCode",
                output(prepared, "uploadFormatLabels").getItem().get(0).getValue());
    }

    @Test
    void uploadedCdaIsSubmittedFromItsOwnHeaderAndLaterDeprecated() {
        writableRegistry(true, true);
        var ready = prepared(cda(CPR, "1c04299e"));
        assertEquals(TestResultType.SUCCESS, ready.getReport().getResult());
        assertPreparedFields(ready);
        var done = submitFirstFormat(ready);
        assertEquals(TestResultType.SUCCESS, done.getReport().getResult());
        assertEquals(CDA_ID, output(done, "submittedUniqueId").getValue());
        assertEquals("urn:uuid:entry-1", output(done, "submittedEntryUuid").getValue());
        assertEquals("none", output(done, "submittedWarnings").getValue());
        assertUploadReport(done);
        assertSubmittedRequest();
        var gone = call("deprecate");
        assertEquals(TestResultType.SUCCESS, gone.getReport().getResult());
        assertEquals(CDA_ID, output(gone, "deprecatedUniqueId").getValue());
        assertEquals("urn:uuid:entry-1", output(gone, "deprecatedEntryUuid").getValue());
        assertEquals("none", output(gone, "deprecatedWarnings").getValue());
        assertEquals(CPR, lastDeprecate.patientId());
        assertEquals("urn:uuid:entry-1", lastDeprecate.entryUuid());
        assertEquals("74468-0", lastDeprecate.typeCode());
        assertEquals("2.16.840.1.113883.6.1", lastDeprecate.typeScheme());
        // Deprecating again needs a new upload, and no search is ever needed.
        failure(call("deprecate"), "XDS-STATE");
        assertEquals(0, searchCalls);
    }

    private ProcessResponse submitReplacingTheId(ProcessResponse prepared, String newId) {
        return call(
                "submit",
                "registry",
                "Configured XDS registry",
                "professional",
                "professional-1",
                "formatCode",
                output(prepared, "uploadFormatLabels").getItem().get(0).getValue(),
                "scrambleId",
                "replace",
                "newDocumentId",
                newId);
    }

    @Test
    void everyPreparedUploadSuggestsItsOwnRandomUuid() {
        writableRegistry(true, true);
        String first = output(prepared(cda(CPR, "1c04299e")), "uploadSuggestedId").getValue();
        String second = output(prepared(cda(CPR, "1c04299e")), "uploadSuggestedId").getValue();

        assertTrue(DocumentMetadata.isDocumentUuid(first), first);
        assertTrue(DocumentMetadata.isDocumentUuid(second), second);
        assertNotEquals(first, second);
    }

    @Test
    void aReplacedDocumentIdIsUploadedAndLaterDeprecatedUnderTheNewId() {
        writableRegistry(true, true);
        String newId = "5b0e1f0a-7c11-4f55-9a1e-2d3c4b5a6978";
        var done = submitReplacingTheId(prepared(cda(CPR, "1c04299e")), newId);

        assertEquals(TestResultType.SUCCESS, done.getReport().getResult());
        assertEquals("1.2.3.4.5^" + newId, output(done, "submittedUniqueId").getValue());
        assertEquals("1.2.3.4.5^" + newId, lastSubmit.metadata().uniqueId());
        assertEquals(cda(CPR, newId), new String(lastSubmit.document(), StandardCharsets.UTF_8));
        assertTrue(
                done.getReport().getContext().getItem().stream()
                        .anyMatch(
                                i ->
                                        "Document ID replaced".equals(i.getName())
                                                && i.getValue().contains("1.2.3.4.5^1c04299e")));
        assertEquals(
                "1.2.3.4.5^" + newId, output(call("deprecate"), "deprecatedUniqueId").getValue());
    }

    @Test
    void aBlankSuggestionGetsAFreshUuidAndABadOneStopsTheUpload() {
        writableRegistry(true, true);
        var done = submitReplacingTheId(prepared(cda(CPR, "1c04299e")), "");
        String uniqueId = output(done, "submittedUniqueId").getValue();
        assertTrue(DocumentMetadata.isDocumentUuid(uniqueId.substring("1.2.3.4.5^".length())));

        lastSubmit = null;
        var refused = submitReplacingTheId(prepared(cda(CPR, "1c04299e")), "not-a-uuid");
        failure(refused, "XDS-INPUT");
        assertNull(lastSubmit);
    }

    @Test
    void keepingTheFilesOwnIdAndFilesThatAreNotCdasAreNotRewritten() {
        writableRegistry(true, true);
        var kept =
                call(
                        "submit",
                        "registry",
                        "Configured XDS registry",
                        "professional",
                        "professional-1",
                        "formatCode",
                        output(prepared(cda(CPR, "1c04299e")), "uploadFormatLabels")
                                .getItem()
                                .get(0)
                                .getValue(),
                        "scrambleId",
                        "keep",
                        "newDocumentId",
                        "5b0e1f0a-7c11-4f55-9a1e-2d3c4b5a6978");
        assertEquals(CDA_ID, output(kept, "submittedUniqueId").getValue());
        assertEquals(
                cda(CPR, "1c04299e"), new String(lastSubmit.document(), StandardCharsets.UTF_8));
    }

    @Test
    void anyOtherFileIsStoredAsItIsOnceItsMetadataIsGiven() {
        writableRegistry(true, true);
        call("choices");
        call("queryChoices", "registry", "Configured XDS registry");
        byte[] pdf = "%PDF-1.7 test".getBytes(StandardCharsets.UTF_8);
        var prepared = call("prepareUpload", "document", Base64.getEncoder().encodeToString(pdf));
        assertEquals(TestResultType.SUCCESS, prepared.getReport().getResult());
        assertEquals("false", output(prepared, "uploadIsCda").getValue());
        assertEquals("application/pdf", output(prepared, "uploadMimeDetected").getValue());
        assertEquals("-", output(prepared, "uploadPatient").getValue());
        assertEquals("13 bytes", output(prepared, "uploadSize").getValue());
        String type = output(prepared, "uploadTypeLabels").getItem().get(0).getValue();
        String format = output(prepared, "uploadFormatLabels").getItem().get(0).getValue();
        // Not described yet: nothing can be sent.
        failure(
                call(
                        "submit",
                        "registry",
                        "Configured XDS registry",
                        "professional",
                        "professional-1",
                        "formatCode",
                        format),
                "XDS-STATE");
        var described =
                call(
                        "describeUpload",
                        "patientId",
                        CPR,
                        "title",
                        "Scan",
                        "mimeType",
                        "application/pdf",
                        "typeCode",
                        type);
        assertEquals(TestResultType.SUCCESS, described.getReport().getResult());
        assertEquals(CPR, output(described, "uploadPatient").getValue());
        assertTrue(output(described, "uploadId").getValue().startsWith("2.25."));
        assertEquals("Scan", output(described, "uploadTitle").getValue());
        assertEquals("ITB upload test", output(described, "uploadAuthor").getValue());
        assertEquals("-", output(prepared, "uploadAuthor").getValue());
        assertEquals("application/pdf", output(described, "uploadMime").getValue());
        var done =
                call(
                        "submit",
                        "registry",
                        "Configured XDS registry",
                        "professional",
                        "professional-1",
                        "formatCode",
                        format);
        assertEquals(TestResultType.SUCCESS, done.getReport().getResult());
        assertArrayEquals(pdf, lastSubmit.document());
        assertEquals("application/pdf", lastSubmit.metadata().mimeType());
        assertEquals(CPR, lastSubmit.metadata().patientId());
        assertEquals(
                output(described, "uploadId").getValue(),
                output(done, "submittedUniqueId").getValue());
        // It can still be deprecated like any other upload.
        assertEquals(TestResultType.SUCCESS, call("deprecate").getReport().getResult());
    }

    @Test
    void aFileThatIsNotACdaDefaultsToIhesMediaTypeSufficientFormat() {
        withMimeSufficient = true;
        writableRegistry(true, true);
        call("choices");
        call("queryChoices", "registry", "Configured XDS registry");
        var prepared = call("prepareUpload", "documentText", "{\"resourceType\":\"Bundle\"}");
        assertEquals("application/fhir+json", output(prepared, "uploadMimeDetected").getValue());
        String type = output(prepared, "uploadTypeLabels").getItem().get(0).getValue();
        var described =
                call(
                        "describeUpload",
                        "patientId",
                        CPR,
                        "mimeType",
                        "application/fhir+json",
                        "typeCode",
                        type);
        assertTrue(
                output(described, "uploadFormatDefault").getValue().contains("mimeTypeSufficient"),
                output(described, "uploadFormatDefault").getValue());
        // A CDA keeps the format chosen from its own type, never the media-type code.
        var cda = call("prepareUpload", "documentText", cda(CPR, "1c04299e"));
        assertEquals("", output(cda, "uploadFormatDefault").getValue());
    }

    @Test
    void aFileThatIsNotACdaNeedsAValidDescription() {
        writableRegistry(true, true);
        call("choices");
        call("queryChoices", "registry", "Configured XDS registry");
        failure(call("describeUpload", "patientId", CPR), "XDS-STATE");
        var prepared = call("prepareUpload", "documentText", "just some text");
        assertEquals("text/plain", output(prepared, "uploadMimeDetected").getValue());
        String type = output(prepared, "uploadTypeLabels").getItem().get(0).getValue();
        failure(
                call(
                        "describeUpload",
                        "patientId",
                        "12345",
                        "mimeType",
                        "text/plain",
                        "typeCode",
                        type),
                "XDS-INPUT");
        failure(
                call(
                        "describeUpload",
                        "patientId",
                        CPR,
                        "mimeType",
                        "not a type",
                        "typeCode",
                        type),
                "XDS-INPUT");
        failure(
                call(
                        "describeUpload",
                        "patientId",
                        CPR,
                        "mimeType",
                        "text/plain",
                        "typeCode",
                        "nope"),
                "XDS-INPUT");
        failure(
                call(
                        "describeUpload",
                        "patientId",
                        CPR,
                        "mimeType",
                        "text/plain",
                        "typeCode",
                        type,
                        "title",
                        "x".repeat(300)),
                "XDS-INPUT");
        assertNull(lastSubmit);
    }

    private static void assertPreparedFields(ProcessResponse ready) {
        assertEquals(CPR, output(ready, "patientId").getValue());
        assertTrue(output(ready, "uploadSummary").getValue().contains(CDA_ID));
        assertEquals(CDA_ID, output(ready, "uploadId").getValue());
        assertEquals(CPR, output(ready, "uploadPatient").getValue());
        assertEquals(
                "74468-0 (scheme 2.16.840.1.113883.6.1)", output(ready, "uploadType").getValue());
        assertEquals("Test form", output(ready, "uploadTitle").getValue());
        assertEquals("20250513120000+0200", output(ready, "uploadCreated").getValue());
        assertTrue(output(ready, "uploadSize").getValue().endsWith(" bytes"));
    }

    private void assertSubmittedRequest() {
        assertEquals("default", lastSubmit.registryId());
        assertEquals("professional-1", lastSubmit.credentialId());
        assertEquals("code-1", lastSubmit.formatCode());
        assertEquals(Boolean.FALSE, lastSubmit.context().getConsentOverride());
        assertEquals(
                cda(CPR, "1c04299e"), new String(lastSubmit.document(), StandardCharsets.UTF_8));
    }

    @Test
    void uploadAcceptsUploadedFilesAndPastedTextAndRejectsEverythingElse() {
        writableRegistry(true, true);
        call("choices");
        call("queryChoices", "registry", "Configured XDS registry");
        var file = call("prepareUpload", "document", base64(cda(CPR, "from-file")));
        assertTrue(output(file, "uploadSummary").getValue().contains("1.2.3.4.5^from-file"));
        failure(call("prepareUpload"), "XDS-INPUT");
        failure(call("prepareUpload", "document", "***not base64***"), "XDS-INPUT");
        failure(
                call("prepareUpload", "documentText", "<ClinicalDocument xmlns=\"urn:hl7-org:v3\""),
                "XDS-CONTENT");
        failure(call("prepareUpload", "documentText", cda("12345", "x")), "XDS-CONTENT");
        failure(
                call(
                        "prepareUpload",
                        "documentText",
                        "<!DOCTYPE a [<!ENTITY e \"x\">]><ClinicalDocument xmlns=\"urn:hl7-org:v3\"/>"),
                "XDS-CONTENT");
        failure(
                submitFirstFormat(file),
                "XDS-STATE"); // a rejected document clears the prepared one
    }

    @Test
    void submitNeedsAPreparedCdaAnEnabledRegistryAndAConfiguredFormat() {
        writableRegistry(true, true);
        call("choices");
        failure(call("submit"), "XDS-STATE");
        writableRegistry(false, false);
        var ready = prepared(cda(CPR, "1c04299e"));
        failure(submitFirstFormat(ready), "XDS-INPUT");
        assertNull(lastSubmit);
        writableRegistry(true, true);
        ready = prepared(cda(CPR, "1c04299e"));
        failure(
                call(
                        "submit",
                        "registry",
                        "Configured XDS registry",
                        "professional",
                        "professional-1",
                        "formatCode",
                        "not a listed format"),
                "XDS-INPUT");
        failure(
                call(
                        "submit",
                        "registry",
                        "Configured XDS registry",
                        "professional",
                        "someone-else",
                        "formatCode",
                        output(ready, "uploadFormatLabels").getItem().get(0).getValue()),
                "XDS-INPUT");
        assertNull(lastSubmit);
    }

    @Test
    void registryWarningsOnASuccessfulUploadAreShownNotHidden() {
        writableRegistry(true, true);
        writeResponse
                .getErrors()
                .add(
                        FixtureData.error(
                                org.openehealth.ipf.commons.ihe.xds.core.responses.ErrorCode
                                        .REGISTRY_METADATA_ERROR,
                                "classCode\nis   advisory",
                                true));
        var done = submitFirstFormat(prepared(cda(CPR, "1c04299e")));
        assertEquals(TestResultType.SUCCESS, done.getReport().getResult());
        String warnings = output(done, "submittedWarnings").getValue();
        assertTrue(warnings.contains("XDSRegistryMetadataError"), warnings);
        assertTrue(warnings.contains("classCode is advisory"), warnings);
        assertTrue(output(call("deprecate"), "deprecatedWarnings").getValue().contains("advisory"));
    }

    @Test
    void registryRejectionIsReportedAndLeavesNothingToDeprecate() {
        writableRegistry(true, true);
        writeResponse =
                new org.openehealth.ipf.commons.ihe.xds.core.responses.Response(
                        org.openehealth.ipf.commons.ihe.xds.core.responses.Status.FAILURE);
        writeResponse
                .getErrors()
                .add(
                        FixtureData.error(
                                org.openehealth.ipf.commons.ihe.xds.core.responses.ErrorCode
                                        .DOCUMENT_UNIQUE_ID_ERROR,
                                "private-context",
                                false));
        var failed = submitFirstFormat(prepared(cda(CPR, "1c04299e")));
        failure(failed, "XDS-REGISTRY");
        assertTrue(output(failed, "errorMessage").getValue().contains("The change was not made."));
        // Uploads show the registry's own wording, flattened; searches and retrievals never do.
        assertTrue(
                output(failed, "errorMessage")
                        .getValue()
                        .contains("Registry detail: private-context."));
        failure(call("deprecate"), "XDS-STATE");
        // A failure status without a usable error must still stop the flow.
        writeResponse.getErrors().clear();
        failure(submitFirstFormat(prepared(cda(CPR, "1c04299e"))), "XDS-REGISTRY");
    }

    @Test
    void deprecationNeedsAnUploadAndARegistryThatAllowsIt() {
        failure(call("deprecate"), "XDS-STATE");
        writableRegistry(true, false);
        submitFirstFormat(prepared(cda(CPR, "1c04299e")));
        assertNotNull(lastSubmit);
        failure(call("deprecate"), "XDS-INPUT");
        assertNull(lastDeprecate);
        assertEquals(0, searchCalls);
    }

    private static void assertUploadReport(ProcessResponse done) {
        var shown = new java.util.LinkedHashMap<String, String>();
        done.getReport()
                .getContext()
                .getItem()
                .forEach(item -> shown.put(item.getName(), item.getValue()));
        assertEquals(CPR, shown.get("Patient"));
        assertEquals("urn:uuid:entry-1", shown.get("Entry UUID"));
        assertTrue(shown.get("Signed as").contains("Test professional"));
        assertEquals("Success. Warnings: none", shown.get("Registry response"));
    }

    @Test
    void uploadsDefaultToACurrentSystemIdentityAndAcceptEitherKind() {
        writableRegistry(true, true);
        identities =
                "[{\"id\":\"professional-1\",\"displayName\":\"Test professional\",\"credentialType\":\"HEALTHCAREPROFESSIONAL\",\"certificateKind\":\"MOCES\",\"validFrom\":\"2025-01-01T00:00:00Z\",\"validUntil\":\"2028-01-01T00:00:00Z\"},"
                        + "{\"id\":\"service-1\",\"displayName\":\"NSP service\",\"credentialType\":\"SYSTEM\",\"certificateKind\":\"FOCES\",\"validFrom\":\"2025-01-01T00:00:00Z\",\"validUntil\":\"2028-01-01T00:00:00Z\"},"
                        + "{\"id\":\"old-service\",\"displayName\":\"Old service\",\"credentialType\":\"SYSTEM\",\"certificateKind\":\"FOCES\",\"validFrom\":\"2020-01-01T00:00:00Z\",\"validUntil\":\"2024-01-01T00:00:00Z\"}]";
        call("choices");
        var choices = call("queryChoices", "registry", "Configured XDS registry");
        String writer = output(choices, "defaultWriter").getValue();
        assertTrue(writer.contains("NSP service"), writer);
        assertTrue(output(choices, "defaultProfessional").getValue().contains("Test professional"));
        var ready = call("prepareUpload", "documentText", cda(CPR, "1c04299e"));
        String format = output(ready, "uploadFormatLabels").getItem().get(0).getValue();
        assertEquals(
                TestResultType.SUCCESS,
                call(
                                "submit",
                                "registry",
                                "Configured XDS registry",
                                "professional",
                                writer,
                                "formatCode",
                                format)
                        .getReport()
                        .getResult());
        assertEquals("service-1", lastSubmit.credentialId());
        // An expired certificate is still refused, whatever its kind.
        String expired =
                output(choices, "professionalLabels").getItem().stream()
                        .map(AnyContent::getValue)
                        .filter(label -> label.contains("Old service"))
                        .findFirst()
                        .orElseThrow();
        call("prepareUpload", "documentText", cda(CPR, "other"));
        failure(
                call(
                        "submit",
                        "registry",
                        "Configured XDS registry",
                        "professional",
                        expired,
                        "formatCode",
                        format),
                "XDS-CERTIFICATE-EXPIRED");
    }

    private static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        public Clock withZone(ZoneId zone) {
            return this;
        }

        public Instant instant() {
            return now;
        }
    }
}
