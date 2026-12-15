package com.trifork.ihexdsapi.service;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.CXiAssigningAuthority;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.DocumentEntry;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.LocalizedString;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.ReferenceId;

/**
 * How ITB's own uploads are recognised. The DDS registry answers only FindDocuments, GetDocuments
 * and FindDocumentsByReferenceId, and FindDocuments returns each entry's {@code comments} and
 * reference IDs, so ITB stamps both on the document entry (checked live on TEST1): a reference ID
 * {@value #REFERENCE_ID} whose authority is {@code xds.submission.source-id}, and a comment {@value
 * #COMMENT_PREFIX}&lt;upload time&gt;. The marker is registry metadata only; the document bytes are
 * untouched. It states where an upload came from, not proof: anyone can write the same fields.
 */
public final class ItbMarker {
    public static final String REFERENCE_ID = "itb-upload";
    public static final String COMMENT_PREFIX = "ITB upload ";

    /**
     * The type the registry was seen to accept; the IHE-defined order type is not meant for this.
     */
    static final String REFERENCE_TYPE = ReferenceId.ID_TYPE_CODE_ORDER;

    private ItbMarker() {}

    /** Stamps an entry that is about to be submitted. */
    static void stamp(DocumentEntry entry, String sourceId, Instant uploadedAt) {
        entry.setComments(new LocalizedString(COMMENT_PREFIX + uploadedAt));
        entry.getReferenceIdList()
                .add(
                        new ReferenceId(
                                REFERENCE_ID,
                                new CXiAssigningAuthority(null, sourceId, "ISO"),
                                REFERENCE_TYPE));
    }

    /** True when the entry carries ITB's reference ID for this source ID. */
    public static boolean isItb(DocumentEntry entry, String sourceId) {
        var wanted = normalise(sourceId);
        for (var reference : entry.getReferenceIdList()) {
            if (!REFERENCE_ID.equals(reference.getId())
                    || !REFERENCE_TYPE.equals(reference.getIdTypeCode())) continue;
            var authority = reference.getAssigningAuthority();
            String universal = authority == null ? null : authority.getUniversalId();
            // The authority is checked only when the registry returned one.
            if (universal == null || universal.isBlank() || wanted.equals(normalise(universal)))
                return true;
        }
        return false;
    }

    private static String normalise(String sourceId) {
        if (sourceId == null) return "";
        var trimmed = sourceId.trim();
        return trimmed.regionMatches(true, 0, "urn:oid:", 0, 8) ? trimmed.substring(8) : trimmed;
    }

    /**
     * When the entry was uploaded, from its comment; empty if it carries none or an unreadable one.
     */
    public static Optional<Instant> uploadedAt(DocumentEntry entry) {
        var comment = entry.getComments() == null ? null : entry.getComments().getValue();
        if (comment == null || !comment.startsWith(COMMENT_PREFIX)) return Optional.empty();
        try {
            return Optional.of(Instant.parse(comment.substring(COMMENT_PREFIX.length()).trim()));
        } catch (DateTimeParseException _) {
            return Optional.empty();
        }
    }
}
