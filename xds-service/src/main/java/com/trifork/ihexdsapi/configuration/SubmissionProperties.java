package com.trifork.ihexdsapi.configuration;

import java.util.LinkedHashMap;
import java.util.Map;
import org.openehealth.ipf.commons.ihe.xds.core.metadata.Code;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Operator-owned XDS metadata for ITI-41 submissions that a CDA cannot supply itself. Codes use the
 * form {@code code^display name^scheme OID}. A request can never override these values.
 */
@ConfigurationProperties(prefix = "xds.submission")
public record SubmissionProperties(
        String sourceId,
        String healthcareFacilityTypeCode,
        String practiceSettingCode,
        String classCode,
        String authorInstitution,
        Map<String, String> homeCommunityIds) {
    private static final String OID_PREFIX = "urn:oid:";
    static final String PLACEHOLDER_SOURCE = "2.25.171864120331415867290573429584325617453";
    // The Danish value sets DROS validates against: a numeric SNOMED facility type, a DK_IHE
    // class code of at most three characters, and an author institution that is a SOR code of
    // type SI or OE. Examples taken from the NSP DROS user guide (section 5) and XDS validation.
    static final String PLACEHOLDER_FACILITY = "22232009^hospital^2.16.840.1.113883.6.96";
    static final String PLACEHOLDER_PRACTICE = "394802001^General medicine^2.16.840.1.113883.6.96";
    static final String PLACEHOLDER_CLASS = "001^Klinisk rapport^1.2.208.184.100.9";
    static final String PLACEHOLDER_INSTITUTION =
            "325431000016004^MedCom - Testbrug^1.2.208.176.1.1";

    public SubmissionProperties(
            String sourceId, String healthcareFacilityTypeCode, String practiceSettingCode) {
        this(sourceId, healthcareFacilityTypeCode, practiceSettingCode, null, null, null);
    }

    @ConstructorBinding
    public SubmissionProperties {
        sourceId = blank(sourceId) ? PLACEHOLDER_SOURCE : sourceId.trim();
        healthcareFacilityTypeCode =
                blank(healthcareFacilityTypeCode)
                        ? PLACEHOLDER_FACILITY
                        : healthcareFacilityTypeCode.trim();
        practiceSettingCode =
                blank(practiceSettingCode) ? PLACEHOLDER_PRACTICE : practiceSettingCode.trim();
        if (!isOid(sourceId))
            throw new IllegalArgumentException("xds.submission.source-id must be an OID");
        classCode = blank(classCode) ? PLACEHOLDER_CLASS : classCode.trim();
        authorInstitution =
                blank(authorInstitution) ? PLACEHOLDER_INSTITUTION : authorInstitution.trim();
        code(healthcareFacilityTypeCode);
        code(practiceSettingCode);
        code(classCode);
        code(authorInstitution);
        var ids = new LinkedHashMap<String, String>();
        if (homeCommunityIds != null)
            homeCommunityIds.forEach(
                    (registry, id) -> {
                        if (!blank(id)) ids.put(registry, homeCommunity(id));
                    });
        homeCommunityIds = Map.copyOf(ids);
    }

    public static SubmissionProperties defaults() {
        return new SubmissionProperties(null, null, null, null, null, null);
    }

    /** Normalises a community ID to the {@code urn:oid:} form XDS carries. */
    private static String homeCommunity(String value) {
        String id = value.trim();
        String oid = id.startsWith(OID_PREFIX) ? id.substring(OID_PREFIX.length()) : id;
        if (!isOid(oid))
            throw new IllegalArgumentException(
                    "xds.submission.home-community-ids values must be OIDs");
        return OID_PREFIX + oid;
    }

    private static boolean isOid(String value) {
        var parts = value.split("\\.", -1);
        return parts.length > 1
                && java.util.Arrays.stream(parts)
                        .allMatch(
                                part ->
                                        !part.isEmpty()
                                                && part.chars().allMatch(Character::isDigit));
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static Code code(String value) {
        var parts = value.split("\\^", -1);
        if (parts.length != 3 || parts[0].isBlank() || parts[2].isBlank())
            throw new IllegalArgumentException(
                    "XDS submission codes must use the form code^display name^scheme OID");
        return Code.parse(value);
    }

    public Code facilityType() {
        return code(healthcareFacilityTypeCode);
    }

    public Code practiceSetting() {
        return code(practiceSettingCode);
    }

    public Code classificationCode() {
        return code(classCode);
    }

    /** The SOR code (code), unit name and scheme every submitted document names as its author. */
    public Code institution() {
        return code(authorInstitution);
    }

    /** The community ID DDS expects for this registry, or null when none is configured. */
    public String homeCommunityId(String registryId) {
        return registryId == null ? null : homeCommunityIds.get(registryId);
    }
}
