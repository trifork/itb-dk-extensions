package com.trifork.itb.preview;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.Semaphore;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Returns a CDA with validation findings added as XML comments (see {@link CdaAnnotator}). The
 * caller supplies the document and the findings it already has, so nothing is validated again and
 * the copy matches the report the user is looking at. Nothing is stored or logged.
 *
 * <p>Request: JSON with the document as {@code xml} (Base64 of the original bytes) or {@code text}
 * (already decoded), {@code findings} (objects with {@code level}, {@code description}, {@code
 * location}, {@code assertionId}, {@code test}) and an optional {@code fileName}.
 */
@RestController
public final class CdaAnnotateController {
    static final int MAX_REQUEST_BYTES = 24 * 1024 * 1024;
    private static final String NO_STORE = "no-store";
    private static final String CACHE_CONTROL = "Cache-Control";
    private static final String CONTENT_TYPE = "Content-Type";
    private static final String PLAIN = "text/plain;charset=UTF-8";
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Semaphore slots;

    public CdaAnnotateController() {
        this(new Semaphore(2));
    }

    CdaAnnotateController(Semaphore slots) {
        this.slots = slots;
    }

    @PostMapping(value = "/cda-dk/annotate", consumes = "application/json")
    public ResponseEntity<?> annotate(HttpServletRequest request) throws IOException {
        // Read the bounded body first: a slow upload must not hold a slot.
        if (request.getContentLengthLong() > MAX_REQUEST_BYTES) return tooLarge();
        byte[] body = request.getInputStream().readNBytes(MAX_REQUEST_BYTES + 1);
        if (body.length > MAX_REQUEST_BYTES) return tooLarge();
        if (!slots.tryAcquire()) return error(429, "Annotation is busy. Please try again shortly.");
        try {
            return annotate(body);
        } finally {
            slots.release();
        }
    }

    private static ResponseEntity<?> annotate(byte[] body) {
        JsonNode json;
        try {
            json = JSON.readTree(body);
        } catch (IOException _) {
            return error(400, "The request is not valid JSON.");
        }
        if (json == null || !json.isObject())
            return error(400, "The request must be a JSON object.");
        String xml = text(json, "xml");
        String decoded = text(json, "text");
        if (xml == null == (decoded == null)) {
            return error(
                    400, "Give the document as either \"xml\" (Base64) or \"text\", not both.");
        }
        String document;
        if (xml != null) {
            byte[] bytes;
            try {
                bytes = Base64.getMimeDecoder().decode(xml);
            } catch (IllegalArgumentException _) {
                return error(400, "The document is not valid Base64.");
            }
            if (bytes.length > CdaPreviewController.MAX_BYTES) return tooLarge();
            document = CdaAnnotator.decode(bytes);
        } else {
            if (decoded.length() > CdaPreviewController.MAX_BYTES) return tooLarge();
            document = decoded;
        }
        if (document.isBlank()) return error(400, "The document is empty.");
        try {
            String annotated = CdaAnnotator.annotate(document, findings(json.get("findings")));
            return ResponseEntity.ok()
                    .header(CONTENT_TYPE, "application/xml;charset=UTF-8")
                    .header(
                            "Content-Disposition",
                            "attachment; filename=\"" + fileName(text(json, "fileName")) + "\"")
                    .header(CACHE_CONTROL, NO_STORE)
                    .header("X-Content-Type-Options", "nosniff")
                    .header("Content-Security-Policy", "default-src 'none'; sandbox")
                    .body(annotated.getBytes(StandardCharsets.UTF_8));
        } catch (CdaAnnotator.DoctypeNotAllowedException _) {
            return error(
                    400,
                    "Annotation does not accept DOCTYPE declarations. External DTDs and entities are disabled.");
        } catch (CdaAnnotator.NotWellFormedException e) {
            return error(
                    422,
                    e.line() > 0
                            ? "The document is not well-formed XML (line "
                                    + e.line()
                                    + ", column "
                                    + e.column()
                                    + "), so findings cannot be placed on its elements. The validation report lists them."
                            : "The document is not well-formed XML, so findings cannot be placed on its elements. The validation report lists them.");
        }
    }

    private static String text(JsonNode json, String field) {
        JsonNode value = json.get(field);
        return value != null && value.isTextual() ? value.asText() : null;
    }

    private static List<CdaAnnotator.Finding> findings(JsonNode array) {
        var findings = new ArrayList<CdaAnnotator.Finding>();
        if (array == null || !array.isArray()) return findings;
        for (JsonNode item : array) {
            if (!item.isObject()) continue;
            findings.add(
                    new CdaAnnotator.Finding(
                            text(item, "level"),
                            text(item, "description"),
                            text(item, "location"),
                            text(item, "assertionId"),
                            text(item, "test")));
        }
        return findings;
    }

    /** A download name made only of safe characters: the report's name, or "cda", plus a suffix. */
    static String fileName(String requested) {
        String name = requested == null ? "" : requested.replaceAll("(?i)\\.xml$", "");
        name = name.replaceAll("[^A-Za-z0-9._-]", "_");
        name = name.replaceAll("^[._]+", "");
        if (name.isEmpty()) name = "cda";
        if (name.length() > 80) name = name.substring(0, 80);
        return name + "-annotated.xml";
    }

    private static ResponseEntity<String> tooLarge() {
        return error(413, "Annotation supports CDA documents up to 10 MiB.");
    }

    private static ResponseEntity<String> error(int status, String message) {
        return ResponseEntity.status(status)
                .header(CONTENT_TYPE, PLAIN)
                .header(CACHE_CONTROL, NO_STORE)
                .body(message);
    }
}
