package com.trifork.ihexdsapi.controller;

import com.trifork.ihexdsapi.controller.exception.BadRequestException;
import com.trifork.ihexdsapi.controller.exception.ResourceNotFoundException;
import com.trifork.ihexdsapi.service.BackendException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.xml.ws.WebServiceException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.openapitools.model.BasicError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

/**
 * REST error mapping. Client mistakes are 400 with their validation message; backend failures are
 * 502 and unexpected failures 500, both with fixed messages. Exception messages from libraries can
 * quote STS/SOAP bodies or document content, so they are never returned or logged: logs record the
 * exception types and request path only.
 */
@ControllerAdvice
public class ErrorController {
    private static final Logger LOGGER = LoggerFactory.getLogger(ErrorController.class);
    private static final String BAD_REQUEST = "Bad Request";
    private static final String UNKNOWN_PATIENT = "ID does not exists";
    private static final int GENERIC_CODE = 1000;
    static final String BACKEND_FAILURE =
            "The XDS registry or repository request failed. Retry later; if the problem persists,"
                    + " ask the operator to check the service diagnostics.";
    static final String INTERNAL_FAILURE =
            "The request could not be processed because of an internal error. The failure has"
                    + " been logged.";
    static final String UNREADABLE_BODY = "The request body could not be read.";
    static final String INVALID_PARAMETER = "A request parameter has an invalid value.";

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<BasicError> handleBadRequest(
            BadRequestException e, HttpServletRequest request) {
        var error = e.getError();
        error.setPath(request.getRequestURI());

        return ResponseEntity.badRequest().body(error);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<BasicError> handleBadRequest(
            ResourceNotFoundException e, HttpServletRequest request) {
        var error = e.getError();
        error.setPath(request.getRequestURI());

        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<BasicError> handleMethodArgumentNotValidException(
            MethodArgumentNotValidException e, HttpServletRequest request) {
        String message;
        var fieldError = e.getBindingResult().getFieldError();
        if (fieldError != null) {
            message = fieldError.getField() + " " + fieldError.getDefaultMessage();
        } else {
            var globalError = e.getBindingResult().getGlobalError();
            String global = globalError == null ? null : globalError.getDefaultMessage();
            message = global != null ? global : BAD_REQUEST;
        }
        return error(HttpStatus.BAD_REQUEST, message, request);
    }

    /** Request validation in this service reports user-facing messages as this type. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<BasicError> handleInvalidRequest(
            IllegalArgumentException e, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, e.getMessage(), request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<BasicError> handleUnreadableBody(
            HttpMessageNotReadableException e, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, UNREADABLE_BODY, request);
    }

    @ExceptionHandler(TypeMismatchException.class)
    public ResponseEntity<BasicError> handleTypeMismatch(
            TypeMismatchException e, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, INVALID_PARAMETER, request);
    }

    /** Messages of this type are written by this service and exclude backend bodies. */
    @ExceptionHandler(BackendException.class)
    public ResponseEntity<BasicError> handleBackendFailure(
            BackendException e, HttpServletRequest request) {
        log("Backend failure", e, request);
        return error(HttpStatus.BAD_GATEWAY, e.getMessage(), request);
    }

    /** SOAP faults and CXF transport errors; CXF messages can quote HTTP response bodies. */
    @ExceptionHandler(WebServiceException.class)
    public ResponseEntity<BasicError> handleSoapFailure(
            WebServiceException e, HttpServletRequest request) {
        log("XDS SOAP failure", e, request);
        return error(HttpStatus.BAD_GATEWAY, BACKEND_FAILURE, request);
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<BasicError> handleRuntimeErrors(
            RuntimeException e, HttpServletRequest request) {
        if (UNKNOWN_PATIENT.equals(e.getMessage())) {
            // Published mapping for the DDS internal_error_minlog fault (unknown patient).
            return error(HttpStatus.BAD_REQUEST, "Patient-" + UNKNOWN_PATIENT, request);
        }
        if (e instanceof ErrorResponse response && response.getStatusCode().is4xxClientError()) {
            HttpStatusCode status = response.getStatusCode();
            return error(status, reason(status), request);
        }
        log("Unexpected failure", e, request);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, INTERNAL_FAILURE, request);
    }

    private static ResponseEntity<BasicError> error(
            HttpStatusCode status, String message, HttpServletRequest request) {
        BasicError error = new BasicError();
        error.setError(message);
        error.setPath(request.getRequestURI());
        error.setErrorCode(GENERIC_CODE);
        error.setStatus(status.value());
        error.setStatusText(reason(status));
        error.setTimestamp(OffsetDateTime.now(java.time.ZoneId.systemDefault()));
        return ResponseEntity.status(status).body(error);
    }

    private static String reason(HttpStatusCode status) {
        var resolved = HttpStatus.resolve(status.value());
        return resolved == null ? BAD_REQUEST : resolved.getReasonPhrase();
    }

    private static void log(String event, Throwable e, HttpServletRequest request) {
        if (LOGGER.isWarnEnabled())
            LOGGER.warn("{} on {}: {}", event, request.getRequestURI(), causeTypes(e));
    }

    /** Exception class names only: messages and stack traces can contain sensitive content. */
    static String causeTypes(Throwable e) {
        List<String> types = new ArrayList<>();
        for (Throwable t = e; t != null && types.size() < 10; t = t.getCause())
            types.add(t.getClass().getName());
        return String.join(" <- ", types);
    }
}
