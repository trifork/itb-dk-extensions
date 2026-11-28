package com.trifork.ihexdsapi.service;

/**
 * An STS/XDS backend failure or unusable backend content. The message is written by this service
 * and is safe to return to clients; it never contains backend HTTP/SOAP bodies or tokens. REST
 * reports it as 502 Bad Gateway.
 */
public class BackendException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public BackendException(String message) {
        super(message);
    }

    public BackendException(String message, Throwable cause) {
        super(message, cause);
    }
}
