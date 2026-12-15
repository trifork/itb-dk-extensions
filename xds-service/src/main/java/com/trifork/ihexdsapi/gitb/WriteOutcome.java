package com.trifork.ihexdsapi.gitb;

import com.trifork.ihexdsapi.dgws.StsTransportException;
import java.util.ArrayList;
import java.util.List;
import org.openehealth.ipf.commons.ihe.xds.core.responses.Response;

/**
 * The registry's answer to an ITI-41 or ITI-57 in the wording the GITB steps use, for other
 * adapters that report writes. Wording is curated; a failure carries the registry's own text for
 * the rejected field only, bounded, as the session log does.
 *
 * @param ok true when the registry carried the change out
 * @param message the failure text when not ok; otherwise empty
 * @param warnings registry warnings on a successful write
 */
public record WriteOutcome(boolean ok, String message, List<String> warnings) {
    public static WriteOutcome of(String operation, Response response) {
        try {
            XdsErrors.checkWrite(operation, response);
            return new WriteOutcome(true, "", XdsErrors.warnings(response));
        } catch (XdsFailure failure) {
            return new WriteOutcome(false, failure.getMessage(), List.of());
        }
    }

    /**
     * The STS's HTTP status when the failure came from the token service; a number, nothing else.
     */
    private static String stsStatus(Throwable cause) {
        for (Throwable e = cause; e != null; e = e.getCause())
            if (e instanceof StsTransportException sts)
                return " The security token service answered HTTP " + sts.status() + ".";
        return "";
    }

    /**
     * The exception chain as class names (and an STS HTTP status), for service diagnostics.
     * Messages are left out: they can carry patient context or security material.
     */
    public static String trace(Throwable error) {
        var names = new ArrayList<String>();
        for (Throwable e = error; e != null && names.size() < 8; e = e.getCause())
            names.add(
                    e instanceof StsTransportException sts
                            ? e.getClass().getName() + "(HTTP " + sts.status() + ")"
                            : e.getClass().getName());
        return String.join(" <- ", names);
    }

    /** A curated explanation of a failed call; never the SOAP envelope or token material. */
    public static String describe(String operation, Throwable cause) {
        // The fault code and text only (bounded), as the GITB steps append them.
        return XdsErrors.failure(operation, cause).getMessage()
                + stsStatus(cause)
                + SoapFaultDiagnostics.describe(cause, "");
    }
}
