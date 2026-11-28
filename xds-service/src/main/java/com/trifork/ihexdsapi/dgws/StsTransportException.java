package com.trifork.ihexdsapi.dgws;

import com.trifork.ihexdsapi.service.BackendException;

/**
 * The STS could not be reached or answered with an HTTP error. Only the status code is kept: the
 * STS response body (which Spring includes in its exception messages) is discarded.
 */
public class StsTransportException extends BackendException {
    private static final long serialVersionUID = 1L;
    private final int httpStatus;

    /** An HTTP error status from the STS; the original exception is dropped with its body. */
    public StsTransportException(int status) {
        super("STS request failed (HTTP " + status + ").");
        this.httpStatus = status;
    }

    /** An unusable STS response; the original exception is dropped as it may hold the body. */
    public StsTransportException() {
        this((Throwable) null);
    }

    /** A transport failure without an HTTP response, such as a timeout or refused connection. */
    public StsTransportException(Throwable cause) {
        super("STS request failed.", cause);
        this.httpStatus = 0;
    }

    /** The STS HTTP status, or 0 when no HTTP response was received. */
    public int status() {
        return httpStatus;
    }
}
