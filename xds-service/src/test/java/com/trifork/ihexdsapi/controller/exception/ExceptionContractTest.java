package com.trifork.ihexdsapi.controller.exception;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.trifork.ihexdsapi.controller.ErrorController;
import java.io.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ExceptionContractTest {
    @Test
    void translationPreservesCauseAndSerializesTheSameRestError() throws Exception {
        var cause = new IOException("fixture upstream failure");
        var original =
                BadRequestException.createException(
                        BadRequestException.ERROR_CODE.GENERIC,
                        "Unable to retrieve",
                        List.of("registry detail"),
                        cause);
        original.getError().setPath("/v1/iti43");
        assertSame(cause, original.getCause());
        var restored = roundTrip(original, BadRequestException.class);
        var json = new ObjectMapper().registerModule(new JavaTimeModule());
        assertEquals(json.valueToTree(original.getError()), json.valueToTree(restored.getError()));
        assertEquals(cause.getClass(), restored.getCause().getClass());
        assertEquals(cause.getMessage(), restored.getCause().getMessage());
        var response =
                new ErrorController()
                        .handleBadRequest(
                                restored, new MockHttpServletRequest("POST", "/v1/iti43"));
        assertEquals(400, response.getStatusCode().value());
        assertEquals("Unable to retrieve", response.getBody().getError());
    }

    @Test
    void notFoundErrorRetainsItsDetailsAcrossSerialization() throws Exception {
        var original =
                ResourceNotFoundException.createException("fixture missing", List.of("detail"));
        var restored = roundTrip(original, ResourceNotFoundException.class);
        assertEquals(original.getError(), restored.getError());
    }

    @Test
    void serviceExceptionRetainsMessageCauseAndRegistryDetails() throws Exception {
        var cause = new IOException("fixture cause");
        var error = new org.openapitools.model.RegistryError().codeContext("fixture detail");
        var original =
                new com.trifork.ihexdsapi.dgws.ItiException(
                        cause, 1000, "fixture failure", List.of(error));
        var restored = roundTrip(original, com.trifork.ihexdsapi.dgws.ItiException.class);
        assertEquals("fixture failure", restored.getMessage());
        assertEquals("fixture cause", restored.getCause().getMessage());
        assertEquals(List.of(error), restored.getOtherErrors());
    }

    @Test
    void objectLevelValidationReturnsAUsefulBadRequest() throws Exception {
        var binding =
                new org.springframework.validation.BeanPropertyBindingResult(
                        new Object(), "request");
        binding.addError(
                new org.springframework.validation.ObjectError("request", "Inconsistent query"));
        var method =
                com.trifork.ihexdsapi.controller.IheXdsController.class.getMethod(
                        "v1Iti18Post", org.openapitools.model.Iti18Request.class);
        var exception =
                new org.springframework.web.bind.MethodArgumentNotValidException(
                        new org.springframework.core.MethodParameter(method, 0), binding);
        var response =
                new ErrorController()
                        .handleMethodArgumentNotValidException(
                                exception, new MockHttpServletRequest("POST", "/v1/iti18"));
        assertEquals(400, response.getStatusCode().value());
        assertEquals("Inconsistent query", response.getBody().getError());
    }

    @Test
    void unknownServiceErrorCodesFallBackToGeneric() {
        assertEquals(
                BadRequestException.ERROR_CODE.GENERIC, BadRequestException.ERROR_CODE.fromInt(42));
        assertEquals(
                BadRequestException.ERROR_CODE.INVALID_KEY,
                BadRequestException.ERROR_CODE.fromInt(2));
        var error =
                BadRequestException.createException(
                        BadRequestException.ERROR_CODE.fromInt(0), "fixture");
        assertEquals(1000, error.getError().getErrorCode());
        assertEquals(
                1000,
                BadRequestException.createException(null, "fixture").getError().getErrorCode());
    }

    @Test
    void registryErrorsWithoutAKnownCodeAreStillMapped() {
        var info =
                new org.openehealth.ipf.commons.ihe.xds.core.responses.ErrorInfo(
                        null,
                        "fixture context",
                        org.openehealth.ipf.commons.ihe.xds.core.responses.Severity.WARNING,
                        null,
                        null);
        var mapped =
                com.trifork.ihexdsapi.controller.mapping.RegistryErrors.toRest(List.of(info), true);
        assertNull(mapped.getFirst().getErrorCode());
        assertEquals("fixture context", mapped.getFirst().getCodeContext());
        assertTrue(
                com.trifork.ihexdsapi.controller.mapping.RegistryErrors.toRest(null, false)
                        .isEmpty());
    }

    @Test
    void validationErrorsRemainBadRequestsWithTheirMessage() {
        var response =
                new ErrorController()
                        .handleInvalidRequest(
                                new IllegalArgumentException("Choose a configured XDS registry ID"),
                                request());
        assertEquals(400, response.getStatusCode().value());
        assertEquals("Choose a configured XDS registry ID", response.getBody().getError());
        var minlog =
                new ErrorController()
                        .handleRuntimeErrors(
                                new IllegalStateException("ID does not exists"), request());
        assertEquals(400, minlog.getStatusCode().value());
        assertEquals("Patient-ID does not exists", minlog.getBody().getError());
        var unreadable =
                new ErrorController()
                        .handleUnreadableBody(
                                new org.springframework.http.converter
                                        .HttpMessageNotReadableException(
                                        "private detail",
                                        new org.springframework.mock.http.MockHttpInputMessage(
                                                new byte[0])),
                                request());
        assertEquals(400, unreadable.getStatusCode().value());
        assertFalse(unreadable.getBody().getError().contains("private"));
        var mismatch =
                new ErrorController()
                        .handleTypeMismatch(
                                new org.springframework.beans.TypeMismatchException(
                                        "private-value", Integer.class),
                                request());
        assertEquals(400, mismatch.getStatusCode().value());
        assertFalse(mismatch.getBody().getError().contains("private"));
        var status =
                new ErrorController()
                        .handleRuntimeErrors(
                                new org.springframework.web.server.ResponseStatusException(
                                        org.springframework.http.HttpStatus.METHOD_NOT_ALLOWED,
                                        "private reason"),
                                request());
        assertEquals(405, status.getStatusCode().value());
        assertEquals("Method Not Allowed", status.getBody().getError());
    }

    @Test
    void unexpectedAndBackendFailuresHideTheirMessages() {
        var internal =
                new ErrorController()
                        .handleRuntimeErrors(new NullPointerException("private-marker"), request());
        assertEquals(500, internal.getStatusCode().value());
        assertEquals(500, internal.getBody().getStatus());
        assertEquals("Internal Server Error", internal.getBody().getStatusText());
        assertFalse(internal.getBody().getError().contains("private-marker"));
        var soap =
                new ErrorController()
                        .handleSoapFailure(
                                new jakarta.xml.ws.WebServiceException(
                                        "Incoming portion of HTTP response: private-marker"),
                                request());
        assertEquals(502, soap.getStatusCode().value());
        assertFalse(soap.getBody().getError().contains("private-marker"));
        var backend =
                new ErrorController()
                        .handleBackendFailure(
                                new com.trifork.ihexdsapi.service.BackendException(
                                        "The retrieved document exceeds the 10 MiB limit."),
                                request());
        assertEquals(502, backend.getStatusCode().value());
        assertEquals("Bad Gateway", backend.getBody().getStatusText());
        assertEquals(
                "The retrieved document exceeds the 10 MiB limit.", backend.getBody().getError());
    }

    private static MockHttpServletRequest request() {
        return new MockHttpServletRequest("POST", "/v1/iti18");
    }

    private static <T> T roundTrip(T value, Class<T> type) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var output = new ObjectOutputStream(bytes)) {
            output.writeObject(value);
        }
        try (var input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return type.cast(input.readObject());
        }
    }
}
