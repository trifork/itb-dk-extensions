package com.trifork.ihexdsapi.uploads;

import com.trifork.ihexdsapi.service.ItbUploads;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.openapitools.model.CredentialInfoResponse;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A self-contained page, and the JSON it uses, for finding what ITB submitted and deprecating it.
 * Served only on the dedicated uploads port (see {@link UploadsAccessFilter}); it is not part of
 * the REST API or its OpenAPI contract.
 */
@RestController
@RequestMapping("/xds-uploads")
public class UploadsController {
    private static final String CSP =
            "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self';"
                    + " base-uri 'none'; form-action 'none'; frame-ancestors 'none'";

    /** A lookup; times are ISO-8601 instants and either end may be empty. */
    public record FindRequest(
            String registryId, String credentialId, String patientId, String from, String to) {}

    /** A deprecation of chosen documents inside a lookup's patient and range. */
    public record DeprecateRequest(
            String registryId,
            String credentialId,
            String writerCredentialId,
            String patientId,
            String from,
            String to,
            List<String> entryUuids) {}

    private final ItbUploads uploads;

    public UploadsController(ItbUploads uploads) {
        this.uploads = uploads;
    }

    /** The page's relative links need the trailing slash. */
    @GetMapping("")
    public ResponseEntity<Void> slash() {
        return ResponseEntity.status(HttpStatus.PERMANENT_REDIRECT)
                .header("Location", UploadsAccessFilter.PREFIX + "/")
                .build();
    }

    @GetMapping("/")
    public ResponseEntity<byte[]> page() {
        return asset("index.html", MediaType.TEXT_HTML);
    }

    @GetMapping("/app.js")
    public ResponseEntity<byte[]> script() {
        return asset("app.js", MediaType.parseMediaType("text/javascript;charset=UTF-8"));
    }

    @GetMapping("/app.css")
    public ResponseEntity<byte[]> style() {
        return asset("app.css", MediaType.parseMediaType("text/css;charset=UTF-8"));
    }

    @GetMapping("/api/options")
    public ResponseEntity<Map<String, Object>> options() {
        return json(
                Map.of(
                        "registries",
                        uploads.registries().stream()
                                .map(r -> Map.of("id", r.id(), "name", r.name()))
                                .toList(),
                        "identities",
                        uploads.identities().stream().map(UploadsController::identity).toList(),
                        "limits",
                        Map.of("documents", ItbUploads.MAX_DOCUMENTS)));
    }

    @PostMapping(value = "/api/find", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ItbUploads.Found> find(@RequestBody FindRequest request) {
        return json(
                uploads.find(
                        new ItbUploads.Query(
                                request.registryId(),
                                request.credentialId(),
                                request.patientId(),
                                instant(request.from()),
                                instant(request.to()))));
    }

    @PostMapping(value = "/api/deprecate", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<ItbUploads.Outcome>> deprecate(
            @RequestBody DeprecateRequest request) {
        return json(
                uploads.deprecate(
                        new ItbUploads.Query(
                                request.registryId(),
                                request.credentialId(),
                                request.writerCredentialId(),
                                request.patientId(),
                                instant(request.from()),
                                instant(request.to())),
                        request.entryUuids() == null
                                ? null
                                : new LinkedHashSet<>(request.entryUuids())));
    }

    @ExceptionHandler(ItbUploads.Rejected.class)
    public ResponseEntity<Map<String, String>> rejected(ItbUploads.Rejected rejected) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("error", rejected.getMessage()));
    }

    private static Map<String, String> identity(CredentialInfoResponse credential) {
        var kind = credential.getCertificateKind();
        var type = credential.getCredentialType();
        var until = credential.getValidUntil();
        return Map.of(
                "id", credential.getId(),
                "name", credential.getDisplayName() == null ? "" : credential.getDisplayName(),
                "kind", kind == null ? "" : kind,
                "type", type == null ? "" : type.getValue(),
                "validUntil", until == null ? "" : until);
    }

    private static Instant instant(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Instant.parse(value.trim());
        } catch (DateTimeParseException _) {
            throw new ItbUploads.Rejected("Enter the time span as dates and times.");
        }
    }

    private static <T> ResponseEntity<T> json(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Content-Type-Options", "nosniff")
                .body(body);
    }

    private static ResponseEntity<byte[]> asset(String name, MediaType type) {
        try (var in = new ClassPathResource("uploads/" + name).getInputStream()) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .contentType(type)
                    .header("Content-Security-Policy", CSP)
                    .header("X-Content-Type-Options", "nosniff")
                    .header("Referrer-Policy", "no-referrer")
                    .body(in.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
