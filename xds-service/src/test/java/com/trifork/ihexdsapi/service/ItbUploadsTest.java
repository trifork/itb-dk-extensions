package com.trifork.ihexdsapi.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.trifork.ihexdsapi.configuration.SubmissionProperties;
import com.trifork.ihexdsapi.dgws.CredentialService;
import com.trifork.ihexdsapi.dgws.DgwsClientInfo;
import com.trifork.ihexdsapi.dgws.DgwsService;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.openapitools.model.Iti18QueryParameter;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.AvailabilityStatus;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.Code;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.DocumentEntry;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.LocalizedString;
import org.openehealth.ipf.commons.ihe.xds.core.requests.RegisterDocumentSet;
import org.openehealth.ipf.commons.ihe.xds.core.responses.ErrorCode;
import org.openehealth.ipf.commons.ihe.xds.core.responses.ErrorInfo;
import org.openehealth.ipf.commons.ihe.xds.core.responses.QueryResponse;
import org.openehealth.ipf.commons.ihe.xds.core.responses.Response;
import org.openehealth.ipf.commons.ihe.xds.core.responses.Severity;
import org.openehealth.ipf.commons.ihe.xds.core.responses.Status;

class ItbUploadsTest {
    private static final String ITB = SubmissionProperties.defaults().sourceId();
    private static final String CPR = "0103660140";
    private static final Instant T0 = Instant.parse("2026-12-15T10:00:00Z");

    private final DgwsService dgws = mock(DgwsService.class);
    private final Iti18Service search = mock(Iti18Service.class);
    private final Iti57Service update = mock(Iti57Service.class);
    private final DgwsClientInfo reader = mock(DgwsClientInfo.class);
    private final DgwsClientInfo writer = mock(DgwsClientInfo.class);

    private ItbUploads uploads() throws Exception {
        var target =
                new RegistryRouting.Target(
                        "test2",
                        "DDS TEST2",
                        dgws,
                        search,
                        mock(Iti43Service.class),
                        false,
                        mock(Iti41Service.class),
                        update);
        when(dgws.getHealthCareProfessionalClientInfo(eq(CPR), eq("me"), any())).thenReturn(reader);
        when(dgws.getStamkortClientInfo(eq(CPR), eq("system"), any())).thenReturn(writer);
        return new ItbUploads(
                mock(CredentialService.class),
                new RegistryRouting(List.of(target)),
                SubmissionProperties.defaults());
    }

    private static ItbUploads.Query query(Instant from, Instant to) {
        return new ItbUploads.Query("test2", "me", "system", CPR, from, to);
    }

    private static DocumentEntry document(String uuid, boolean itb, Instant at) {
        var entry = new DocumentEntry();
        entry.setEntryUuid(uuid);
        entry.setUniqueId("unique-" + uuid);
        entry.setTitle(new LocalizedString("Title " + uuid));
        entry.setTypeCode(new Code("74468-0", new LocalizedString("QFDD"), "2.16.1"));
        entry.setAvailabilityStatus(AvailabilityStatus.APPROVED);
        if (itb) ItbMarker.stamp(entry, ITB, at);
        return entry;
    }

    private static QueryResponse found(DocumentEntry... entries) {
        var response = new QueryResponse();
        response.getDocumentEntries().addAll(List.of(entries));
        return response;
    }

    private void registry(QueryResponse response) throws Exception {
        when(search.queryForDocument(any(Iti18QueryParameter.class), eq(reader)))
                .thenReturn(response);
    }

    @Test
    void listsOnlyMarkedUploadsInsideTheTimeSpanNewestFirst() throws Exception {
        var ops = uploads();
        registry(
                found(
                        document("old", true, T0.minusSeconds(7200)),
                        document("plain", false, T0),
                        document("mine", true, T0),
                        document("newer", true, T0.plusSeconds(60)),
                        document("late", true, T0.plusSeconds(86400))));
        var result = ops.find(query(T0.minusSeconds(3600), T0.plusSeconds(3600)));
        assertEquals(
                List.of("newer", "mine"),
                result.documents().stream().map(ItbUploads.Document::entryUuid).toList());
        assertFalse(result.truncated());
        assertEquals(T0.toString(), result.documents().get(1).uploadedAt());
    }

    @Test
    void asksOnlyForApprovedDocumentsOfThePatientAndNoSubmissionSetQuery() throws Exception {
        var ops = uploads();
        registry(found());
        ops.find(query(null, null));
        var sent = org.mockito.ArgumentCaptor.forClass(Iti18QueryParameter.class);
        verify(search).queryForDocument(sent.capture(), eq(reader));
        assertEquals(CPR, sent.getValue().getPatientId());
        assertEquals("Approved", sent.getValue().getAvailabilityStatus());
        verifyNoMoreInteractions(search);
    }

    @Test
    void anUploadWithNoReadableTimeIsShownOnlyWhenNoTimeSpanWasAsked() throws Exception {
        var ops = uploads();
        var odd = document("odd", true, T0);
        odd.setComments(new LocalizedString("ITB upload yesterday"));
        registry(found(odd));
        assertEquals(1, ops.find(query(null, null)).documents().size());
        assertEquals(0, ops.find(query(T0.minusSeconds(60), null)).documents().size());
    }

    @Test
    void aRegistryErrorStopsTheListingInsteadOfShowingAPartialOne() throws Exception {
        var ops = uploads();
        var failed = found();
        failed.getErrors()
                .add(
                        new ErrorInfo(
                                ErrorCode.REGISTRY_ERROR,
                                "echoed CPR",
                                Severity.ERROR,
                                null,
                                null));
        registry(failed);
        var rejected = assertThrows(ItbUploads.Rejected.class, () -> ops.find(query(null, null)));
        assertTrue(rejected.getMessage().contains("XDSRegistryError"));
        assertFalse(rejected.getMessage().contains("echoed CPR"));
    }

    @Test
    void registryWarningsDoNotStopTheListing() throws Exception {
        var ops = uploads();
        var response = found(document("mine", true, T0));
        response.getErrors()
                .add(
                        new ErrorInfo(
                                ErrorCode.UNKNOWN_STORED_QUERY, "x", Severity.WARNING, null, null));
        registry(response);
        assertEquals(1, ops.find(query(null, null)).documents().size());
    }

    @Test
    void rejectsBadInputBeforeAnyRegistryCall() throws Exception {
        var ops = uploads();
        assertThrows(
                ItbUploads.Rejected.class,
                () -> ops.find(new ItbUploads.Query("test2", "me", "12", null, null)));
        assertThrows(
                ItbUploads.Rejected.class,
                () -> ops.find(new ItbUploads.Query("nope", "me", CPR, null, null)));
        assertThrows(
                ItbUploads.Rejected.class,
                () -> ops.find(new ItbUploads.Query("test2", " ", CPR, null, null)));
        assertThrows(ItbUploads.Rejected.class, () -> ops.find(query(T0, T0.minusSeconds(1))));
        verifyNoInteractions(search);
    }

    @Test
    void aRegistryWithoutDeprecationIsNotOffered() {
        var readOnly =
                new RegistryRouting.Target(
                        "ro", "Read only", dgws, search, mock(Iti43Service.class));
        var ops =
                new ItbUploads(
                        mock(CredentialService.class),
                        new RegistryRouting(List.of(readOnly)),
                        SubmissionProperties.defaults());
        assertTrue(ops.registries().isEmpty());
        assertThrows(
                ItbUploads.Rejected.class,
                () -> ops.find(new ItbUploads.Query("ro", "me", CPR, null, null)));
    }

    @Test
    void deprecatesOnlyApprovedItbDocumentsAndRefusesTheRestIndividually() throws Exception {
        var ops = uploads();
        var deprecated = document("b", true, T0);
        // A registry that ignores the Approved filter: the entry must still be refused.
        deprecated.setAvailabilityStatus(AvailabilityStatus.DEPRECATED);
        registry(found(document("a", true, T0), deprecated));
        when(update.update(any(), eq(writer))).thenReturn(new Response(Status.SUCCESS));

        var outcomes = ops.deprecate(query(null, null), Set.of("a", "b", "foreign"));

        assertEquals(3, outcomes.size());
        var byUuid = new java.util.HashMap<String, ItbUploads.Outcome>();
        outcomes.forEach(o -> byUuid.put(o.entryUuid(), o));
        assertTrue(byUuid.get("a").ok());
        assertFalse(byUuid.get("b").ok());
        assertTrue(byUuid.get("b").message().contains("deprecated"));
        assertFalse(byUuid.get("foreign").ok());
        assertTrue(byUuid.get("foreign").message().contains("Not an ITB upload"));
        var sent = org.mockito.ArgumentCaptor.forClass(RegisterDocumentSet.class);
        verify(update, times(1)).update(sent.capture(), eq(writer));
        var association = sent.getValue().getAssociations().getFirst();
        assertEquals("a", association.getTargetUuid());
        assertEquals(AvailabilityStatus.DEPRECATED, association.getNewStatus());
        assertEquals("74468-0", sent.getValue().getSubmissionSet().getContentTypeCode().getCode());
    }

    @Test
    void aRefusedDeprecationIsReportedAndTheNextOneStillRuns() throws Exception {
        var ops = uploads();
        registry(found(document("a", true, T0), document("b", true, T0)));
        var refused = new Response(Status.FAILURE);
        refused.getErrors()
                .add(
                        new ErrorInfo(
                                ErrorCode.REGISTRY_ERROR, "bad field", Severity.ERROR, null, null));
        when(update.update(any(), eq(writer)))
                .thenReturn(refused)
                .thenReturn(new Response(Status.SUCCESS));
        var outcomes =
                ops.deprecate(query(null, null), new java.util.LinkedHashSet<>(List.of("a", "b")));
        assertFalse(outcomes.get(0).ok());
        assertTrue(outcomes.get(1).ok());
    }

    @Test
    void aSystemIdentityCannotLookUpBecauseDdsRefusesItForSearches() throws Exception {
        var credentials = mock(CredentialService.class);
        when(credentials.getType("system")).thenReturn("SYSTEM");
        var target =
                new RegistryRouting.Target(
                        "test2",
                        "DDS TEST2",
                        dgws,
                        search,
                        mock(Iti43Service.class),
                        false,
                        mock(Iti41Service.class),
                        update);
        var ops =
                new ItbUploads(
                        credentials,
                        new RegistryRouting(List.of(target)),
                        SubmissionProperties.defaults());
        var rejected =
                assertThrows(
                        ItbUploads.Rejected.class,
                        () ->
                                ops.find(
                                        new ItbUploads.Query(
                                                "test2", "system", "system", CPR, null, null)));
        assertTrue(rejected.getMessage().contains("employee identity"));
        verifyNoInteractions(search);
    }

    @Test
    void aDeprecationNeedsTheWriterIdentityAndLookupsDoNotUseIt() throws Exception {
        var ops = uploads();
        registry(found(document("a", true, T0)));
        assertThrows(
                ItbUploads.Rejected.class,
                () ->
                        ops.deprecate(
                                new ItbUploads.Query("test2", "me", CPR, null, null), Set.of("a")));
        when(update.update(any(), eq(writer))).thenReturn(new Response(Status.SUCCESS));
        assertTrue(ops.deprecate(query(null, null), Set.of("a")).getFirst().ok());
        // The employee identity reads, the system identity writes: never the other way round.
        verify(dgws, never()).getStamkortClientInfo(eq(CPR), eq("me"), any());
    }

    @Test
    void anEmptyOrOversizedChoiceIsRejected() throws Exception {
        var ops = uploads();
        assertThrows(ItbUploads.Rejected.class, () -> ops.deprecate(query(null, null), Set.of()));
        assertThrows(ItbUploads.Rejected.class, () -> ops.deprecate(query(null, null), null));
        var many = new java.util.HashSet<String>();
        for (int i = 0; i <= ItbUploads.MAX_DOCUMENTS; i++) many.add("d" + i);
        assertThrows(ItbUploads.Rejected.class, () -> ops.deprecate(query(null, null), many));
    }
}
