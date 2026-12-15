package com.trifork.ihexdsapi.service;

import com.trifork.ihexdsapi.configuration.SubmissionProperties;
import com.trifork.ihexdsapi.xds.Codes;
import jakarta.activation.DataHandler;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.apache.cxf.attachment.ByteDataSource;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.*;
import org.openehealth.ipf.commons.ihe.xds.core.requests.ProvideAndRegisterDocumentSet;
import org.openehealth.ipf.commons.ihe.xds.core.requests.RegisterDocumentSet;

/** Builds the ITI-41 and ITI-57 payloads from a CDA header and operator configuration. */
public final class Submissions {
    private Submissions() {}

    public static ProvideAndRegisterDocumentSet provide(
            byte[] document,
            DocumentMetadata cda,
            Code formatCode,
            SubmissionProperties properties) {
        return provide(document, cda, formatCode, properties, null);
    }

    /**
     * As above, naming the registry's community. DROS flags a document entry or submission set
     * without one, so it is set whenever the operator has configured it for the route.
     */
    public static ProvideAndRegisterDocumentSet provide(
            byte[] document,
            DocumentMetadata cda,
            Code formatCode,
            SubmissionProperties properties,
            String homeCommunityId) {
        var entry = new DocumentEntry();
        entry.assignEntryUuid();
        entry.setUniqueId(cda.uniqueId());
        entry.setPatientId(cpr(cda.patientId()));
        entry.setSourcePatientId(cpr(cda.patientId()));
        entry.setAvailabilityStatus(AvailabilityStatus.APPROVED);
        entry.setType(DocumentEntryType.STABLE);
        entry.setMimeType(cda.mimeType());
        entry.setLanguageCode(cda.languageCode());
        if (!cda.title().isEmpty()) entry.setTitle(new LocalizedString(cda.title()));
        entry.setTypeCode(typeCode(cda));
        // The class code is its own value set (DK_IHE_ClassCode_DE), not a copy of the type code.
        entry.setClassCode(named(properties.classificationCode()));
        entry.setFormatCode(named(formatCode));
        entry.setHealthcareFacilityTypeCode(named(properties.facilityType()));
        entry.setPracticeSettingCode(named(properties.practiceSetting()));
        // DROS compares the display name with the CDA's, so none is invented when it has none.
        entry.getConfidentialityCodes()
                .add(
                        new Code(
                                cda.confidentialityCode(),
                                cda.confidentialityName().isEmpty()
                                        ? null
                                        : new LocalizedString(cda.confidentialityName()),
                                cda.confidentialityScheme()));
        entry.setCreationTime(
                cda.creationTime().isEmpty()
                        ? Timestamp.now()
                        : Timestamp.fromHL7(cda.creationTime()));
        // DROS compares these with the CDA header (documentationOf/serviceEvent).
        if (!cda.serviceStart().isEmpty())
            entry.setServiceStartTime(Timestamp.fromHL7(cda.serviceStart()));
        if (!cda.serviceStop().isEmpty())
            entry.setServiceStopTime(Timestamp.fromHL7(cda.serviceStop()));
        for (var event : cda.eventCodes())
            entry.getEventCodeList()
                    .add(
                            named(
                                    new Code(
                                            event.code(),
                                            event.displayName().isEmpty()
                                                    ? null
                                                    : new LocalizedString(event.displayName()),
                                            event.scheme())));
        ItbMarker.stamp(entry, properties.sourceId(), java.time.Instant.now());
        entry.setSize((long) document.length);
        entry.setHash(sha1(document));
        entry.setSourcePatientInfo(sourcePatientInfo(cda));
        var author = new Author();
        if (!cda.authorFamilyName().isEmpty())
            author.setAuthorPerson(
                    new Person(
                            null,
                            new XcnName(
                                    cda.authorFamilyName(),
                                    cda.authorGivenName(),
                                    joined(cda.authorFurtherGivenNames()),
                                    null,
                                    null,
                                    null)));
        author.getAuthorInstitution().add(institution(cda, properties));
        entry.getAuthors().add(author);
        if (homeCommunityId != null && !homeCommunityId.isBlank())
            entry.setHomeCommunityId(homeCommunityId);
        var submission =
                submissionSet(
                        cda.patientId(),
                        typeCode(cda),
                        properties,
                        "ITB document submission",
                        homeCommunityId);
        var attachment =
                new Document(entry, new DataHandler(new ByteDataSource(document, cda.mimeType())));
        var member = new Association();
        member.assignEntryUuid();
        member.setAssociationType(AssociationType.HAS_MEMBER);
        member.setLabel(AssociationLabel.ORIGINAL);
        member.setSourceUuid(submission.getEntryUuid());
        member.setTargetUuid(entry.getEntryUuid());
        return ProvideAndRegisterDocumentSet.builderWith(submission)
                .withDocument(attachment)
                .withAssociation(member)
                .build();
    }

    /** Moves one document from Approved to Deprecated; no document is sent. */
    public static RegisterDocumentSet deprecate(
            String patientId, String entryUuid, Code contentType, SubmissionProperties properties) {
        return deprecate(patientId, entryUuid, contentType, properties, null);
    }

    public static RegisterDocumentSet deprecate(
            String patientId,
            String entryUuid,
            Code contentType,
            SubmissionProperties properties,
            String homeCommunityId) {
        var submission =
                submissionSet(
                        patientId, contentType, properties, "ITB deprecation", homeCommunityId);
        var status = new Association();
        status.assignEntryUuid();
        status.setAssociationType(AssociationType.UPDATE_AVAILABILITY_STATUS);
        status.setSourceUuid(submission.getEntryUuid());
        status.setTargetUuid(entryUuid);
        status.setOriginalStatus(AvailabilityStatus.APPROVED);
        status.setNewStatus(AvailabilityStatus.DEPRECATED);
        return RegisterDocumentSet.builderWith(submission).withAssociation(status).build();
    }

    private static SubmissionSet submissionSet(
            String patientId,
            Code contentType,
            SubmissionProperties properties,
            String title,
            String homeCommunityId) {
        var set = new SubmissionSet();
        if (homeCommunityId != null && !homeCommunityId.isBlank())
            set.setHomeCommunityId(homeCommunityId);
        set.assignEntryUuid();
        set.setUniqueId(DocumentMetadata.newOid());
        set.setSourceId(properties.sourceId());
        set.setPatientId(cpr(patientId));
        set.setSubmissionTime(Timestamp.now());
        set.setContentTypeCode(named(contentType));
        set.setTitle(new LocalizedString(title));
        set.setAvailabilityStatus(AvailabilityStatus.APPROVED);
        return set;
    }

    /**
     * The institution DROS looks up in SOR: the CDA's own author organisation when it names one
     * (DROS compares it with the header), otherwise the operator's test institution.
     */
    private static Organization institution(DocumentMetadata cda, SubmissionProperties properties) {
        var configured = properties.institution();
        boolean own = !cda.authorOrganisationId().isEmpty();
        String name = own ? cda.authorOrganisationName() : configured.getDisplayName().getValue();
        return new Organization(
                name == null || name.isBlank() ? null : name,
                own ? cda.authorOrganisationId() : configured.getCode(),
                new AssigningAuthority(DocumentMetadata.SOR_OID));
    }

    /**
     * DROS requires source patient info. The name comes from the CDA (DROS compares it with the
     * header); birth date and sex follow from the CPR number, so any test CPR yields a consistent
     * value.
     */
    private static PatientInfo sourcePatientInfo(DocumentMetadata cda) {
        var info = new PatientInfo();
        if (!cda.patientFamilyName().isEmpty() || !cda.patientGivenName().isEmpty())
            info.getNames()
                    .add(
                            new XpnName(
                                    cda.patientFamilyName(),
                                    cda.patientGivenName(),
                                    joined(cda.patientFurtherGivenNames()),
                                    null,
                                    null,
                                    null));
        String birth = Cpr.birthDate(cda.patientId());
        if (birth != null) info.setDateOfBirth(birth);
        info.setGender(Cpr.gender(cda.patientId()));
        return info;
    }

    /** Further given names as one HL7 "second and further given names" value; null when none. */
    private static String joined(java.util.List<String> names) {
        return names.isEmpty() ? null : String.join(" ", names);
    }

    private static Code typeCode(DocumentMetadata cda) {
        return named(
                new Code(
                        cda.typeCode(),
                        cda.typeDisplayName().isEmpty()
                                ? null
                                : new LocalizedString(cda.typeDisplayName()),
                        cda.typeScheme()));
    }

    /**
     * DROS requires a display name on every coded value, even when the source gave none. As the
     * original ihe-xds-api did, a missing name falls back to the code itself.
     */
    static Code named(Code code) {
        if (code.getDisplayName() != null
                && code.getDisplayName().getValue() != null
                && !code.getDisplayName().getValue().isBlank()) return code;
        return new Code(code.getCode(), new LocalizedString(code.getCode()), code.getSchemeName());
    }

    private static Identifiable cpr(String id) {
        return new Identifiable(id, new AssigningAuthority(Codes.DK_CPR_CLASSIFICAION_OID));
    }

    // XDS defines DocumentEntry.hash as a SHA-1 digest; it is an integrity check, not a security
    // control.
    @SuppressWarnings("java:S4790")
    private static String sha1(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
