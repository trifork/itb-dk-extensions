package com.trifork.ihexdsapi.service;

import com.trifork.ihexdsapi.configuration.SubmissionProperties;
import com.trifork.ihexdsapi.dgws.CredentialInfo;
import com.trifork.ihexdsapi.dgws.CredentialService;
import com.trifork.ihexdsapi.dgws.DgwsSecurityException;
import com.trifork.ihexdsapi.dgws.ItiException;
import com.trifork.ihexdsapi.gitb.WriteOutcome;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import org.openapitools.model.HealthcareProfessionalContext;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.AvailabilityStatus;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.Code;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.DocumentEntry;
import org.openehealth.ipf.commons.ihe.xds.core.responses.QueryResponse;
import org.openehealth.ipf.commons.ihe.xds.core.responses.Severity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Finds what ITB submitted to a registry and deprecates it. "From ITB" means the document entry
 * carries {@link ItbMarker}'s reference ID, whose authority is {@code xds.submission.source-id}
 * when the registry returns one; nothing else is ever listed or deprecated. A request names
 * registry, identity and patient only: the registry endpoints and the source ID are the operator's,
 * and a deprecation re-reads the registry instead of trusting the entry UUIDs the caller sends.
 */
@Service
public class ItbUploads {
    /** Documents one lookup returns; more is reported, never silently cut. */
    public static final int MAX_DOCUMENTS = 500;

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger(ItbUploads.class);
    private static final String FIND_STEP = "DDS lookup of ITB uploads (ITI-18)";
    private static final String DEPRECATE_STEP = "DDS deprecation (ITI-57)";

    /**
     * One lookup: where, for which patient and upload-time range. A lookup is signed with {@code
     * credentialId}, an employee identity; a deprecation is signed with {@code writerCredentialId},
     * the identity DROS accepts for writes (a system identity: DROS refuses an employee certificate
     * that is not whitelisted).
     */
    public record Query(
            String registryId,
            String credentialId,
            String writerCredentialId,
            String patientId,
            Instant from,
            Instant to) {
        public Query(
                String registryId,
                String credentialId,
                String patientId,
                Instant from,
                Instant to) {
            this(registryId, credentialId, null, patientId, from, to);
        }
    }

    /** One of ITB's uploads: a registry document entry that carries ITB's marker. */
    public record Document(
            String entryUuid,
            String uniqueId,
            String title,
            String type,
            String typeCode,
            String typeScheme,
            String status,
            String uploadedAt) {
        boolean approved() {
            return AvailabilityStatus.APPROVED.name().equals(status);
        }
    }

    /** The lookup, newest upload first, with whether more exist than are shown. */
    public record Found(List<Document> documents, boolean truncated) {}

    /** What happened to one document a caller asked to deprecate. */
    public record Outcome(
            String entryUuid, String uniqueId, boolean ok, String message, List<String> warnings) {}

    /** A request that cannot be served; the message is safe to show. */
    public static final class Rejected extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public Rejected(String message) {
            super(message);
        }
    }

    private final CredentialService credentials;
    private final RegistryRouting routing;
    private final SubmissionProperties submission;
    private final String role;
    private final String authorizationCode;
    private final ReentrantLock deprecating = new ReentrantLock();

    public ItbUploads(
            CredentialService credentials,
            RegistryRouting routing,
            SubmissionProperties submission) {
        this(credentials, routing, submission, "Læge", "");
    }

    @Autowired
    public ItbUploads(
            CredentialService credentials,
            RegistryRouting routing,
            SubmissionProperties submission,
            @Value("${XDS_ROLE:Læge}") String role,
            @Value("${XDS_AUTHORIZATION_CODE:}") String authorizationCode) {
        this.credentials = credentials;
        this.routing = routing;
        this.submission = submission;
        this.role = role;
        this.authorizationCode = authorizationCode;
    }

    /** Registries ITB can both look up and deprecate in. */
    public List<RegistryRouting.Choice> registries() {
        return routing.choices().stream()
                .filter(choice -> choice.canDeprecate() && !choice.stamkort())
                .toList();
    }

    public List<org.openapitools.model.CredentialInfoResponse> identities() {
        return credentials.populateResponses(null, null);
    }

    /**
     * The patient's Approved documents that carry ITB's marker, uploaded inside the range. The DDS
     * registry supports only FindDocuments, GetDocuments and FindDocumentsByReferenceId, and
     * FindDocumentsByReferenceId draws XDSUnknownStoredQuery from some of the registries behind
     * DDS, so FindDocuments is used and the marker is checked here.
     */
    public Found find(Query query) {
        return find(target(query), query);
    }

    private Found find(RegistryRouting.Target target, Query query) {
        if (CredentialInfo.SYSTEM.equals(credentials.getType(query.credentialId())))
            throw new Rejected(
                    "A lookup needs an employee identity (MOCES): DDS refuses a system identity"
                            + " such as FOCES for searches. Look up as an employee identity and use"
                            + " the system identity only to deprecate.");
        try {
            var identity = target.authenticate(query.patientId(), query.credentialId(), context());
            var plain =
                    new org.openapitools.model.Iti18QueryParameter()
                            .patientId(query.patientId())
                            .availabilityStatus("Approved")
                            .documentType(List.of("STABLE", "ON-DEMAND"));
            var response = target.search().queryForDocument(plain, identity);
            failOnErrors(response);
            var mine = new ArrayList<Document>();
            for (var entry : response.getDocumentEntries()) {
                if (entry.getEntryUuid() == null || !ItbMarker.isItb(entry, submission.sourceId()))
                    continue;
                var uploaded = ItbMarker.uploadedAt(entry);
                if (within(uploaded.orElse(null), query)) mine.add(document(entry, uploaded));
            }
            mine.sort(Comparator.comparing(Document::uploadedAt).reversed());
            boolean truncated = mine.size() > MAX_DOCUMENTS;
            return new Found(
                    List.copyOf(mine.subList(0, Math.min(mine.size(), MAX_DOCUMENTS))), truncated);
        } catch (Rejected rejected) {
            throw rejected;
        } catch (DgwsSecurityException | ItiException | RuntimeException e) {
            if (LOGGER.isWarnEnabled())
                LOGGER.warn("{} failed; exception chain: {}", FIND_STEP, WriteOutcome.trace(e));
            throw new Rejected(WriteOutcome.describe(FIND_STEP, e));
        }
    }

    /**
     * Deprecates the chosen documents. Each must still be an Approved document of an ITB submission
     * set for this patient and range; anything else is refused individually, and the rest carry on.
     */
    public List<Outcome> deprecate(Query query, Set<String> entryUuids) {
        if (entryUuids == null || entryUuids.isEmpty())
            throw new Rejected("Choose at least one document to deprecate.");
        if (entryUuids.size() > MAX_DOCUMENTS)
            throw new Rejected("Deprecate at most " + MAX_DOCUMENTS + " documents at a time.");
        if (query.writerCredentialId() == null || query.writerCredentialId().isBlank())
            throw new Rejected("Choose the identity to deprecate with.");
        if (!deprecating.tryLock())
            throw new Rejected("A deprecation is already running. Try again when it has finished.");
        try {
            var target = target(query);
            var known = new HashMap<String, Document>();
            for (var document : find(target, query).documents())
                known.put(document.entryUuid(), document);
            var outcomes = new ArrayList<Outcome>();
            for (var uuid : entryUuids) {
                var document = known.get(uuid);
                if (document == null)
                    outcomes.add(
                            refused(uuid, "", "Not an ITB upload for this patient and time span."));
                else if (!document.approved())
                    outcomes.add(
                            refused(
                                    uuid,
                                    document.uniqueId(),
                                    "Already "
                                            + document.status().toLowerCase(java.util.Locale.ROOT)
                                            + "."));
                else outcomes.add(deprecateOne(target, query, document));
            }
            return outcomes;
        } finally {
            deprecating.unlock();
        }
    }

    private static Outcome refused(String entryUuid, String uniqueId, String message) {
        return new Outcome(entryUuid, uniqueId, false, message, List.of());
    }

    private Outcome deprecateOne(RegistryRouting.Target target, Query query, Document document) {
        try {
            var identity =
                    target.authenticateWriter(
                            query.patientId(), query.writerCredentialId(), context());
            var response =
                    target.update()
                            .update(
                                    Submissions.deprecate(
                                            query.patientId(),
                                            document.entryUuid(),
                                            new Code(
                                                    document.typeCode(),
                                                    null,
                                                    document.typeScheme()),
                                            submission,
                                            submission.homeCommunityId(target.id())),
                                    identity);
            var outcome = WriteOutcome.of(DEPRECATE_STEP, response);
            return new Outcome(
                    document.entryUuid(),
                    document.uniqueId(),
                    outcome.ok(),
                    outcome.message(),
                    outcome.warnings());
        } catch (DgwsSecurityException | RuntimeException e) {
            if (LOGGER.isWarnEnabled())
                LOGGER.warn(
                        "{} failed; exception chain: {}", DEPRECATE_STEP, WriteOutcome.trace(e));
            return new Outcome(
                    document.entryUuid(),
                    document.uniqueId(),
                    false,
                    WriteOutcome.describe(DEPRECATE_STEP, e),
                    List.of());
        }
    }

    private RegistryRouting.Target target(Query query) {
        if (!Cpr.isValid(query.patientId()))
            throw new Rejected("Enter a ten-digit test CPR, without spaces or a hyphen.");
        if (query.credentialId() == null || query.credentialId().isBlank())
            throw new Rejected("Choose a configured signing identity.");
        if (query.from() != null && query.to() != null && query.from().isAfter(query.to()))
            throw new Rejected("The start of the time span is after its end.");
        RegistryRouting.Target target;
        try {
            target = routing.target(query.registryId());
        } catch (RuntimeException _) {
            throw new Rejected("Choose a configured registry.");
        }
        if (target.update() == null || target.stamkort())
            throw new Rejected(
                    "Deprecation (ITI-57) is not enabled for this registry. Choose a DDS registry"
                            + " with an ITI-57 endpoint.");
        return target;
    }

    private HealthcareProfessionalContext context() {
        var context = new HealthcareProfessionalContext().role(role).consentOverride(false);
        if (!authorizationCode.isBlank()) context.authorizationCode(authorizationCode);
        return context;
    }

    private static void failOnErrors(QueryResponse response) {
        var codes = new LinkedHashSet<String>();
        for (var finding : response.getErrors())
            if (finding.getSeverity() != Severity.WARNING)
                codes.add(
                        finding.getErrorCode() == null ? "?" : finding.getErrorCode().getOpcode());
        // The registry's own prose is withheld: on a query it can echo patient context.
        if (!codes.isEmpty())
            throw new Rejected(
                    "DDS answered with registry error(s) "
                            + String.join(", ", codes)
                            + ". Nothing was listed because the result may be incomplete.");
    }

    private static Document document(DocumentEntry entry, Optional<Instant> uploaded) {
        var type = entry.getTypeCode();
        var status = entry.getAvailabilityStatus();
        return new Document(
                entry.getEntryUuid(),
                entry.getUniqueId(),
                entry.getTitle() == null ? "" : entry.getTitle().getValue(),
                type == null || type.getDisplayName() == null
                        ? ""
                        : type.getDisplayName().getValue(),
                type == null ? "" : type.getCode(),
                type == null ? "" : type.getSchemeName(),
                status == null ? "UNKNOWN" : status.name(),
                uploaded.map(Instant::toString).orElse(""));
    }

    /** An upload with no readable time is shown only when no time span was asked for. */
    private static boolean within(Instant uploaded, Query query) {
        if (uploaded == null) return query.from() == null && query.to() == null;
        return (query.from() == null || !uploaded.isBefore(query.from()))
                && (query.to() == null || !uploaded.isAfter(query.to()));
    }
}
