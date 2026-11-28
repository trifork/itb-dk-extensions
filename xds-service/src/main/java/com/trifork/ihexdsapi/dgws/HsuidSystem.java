package com.trifork.ihexdsapi.dgws;

/**
 * HSUID 1.1 calling-system attributes: {@code SystemOwnerName}, {@code SystemName}, {@code
 * SystemVersion} and {@code OrgResponsibleName}. Blank values fall back to the test-bench defaults.
 */
public record HsuidSystem(
        String ownerName, String name, String version, String responsibleOrganisation) {
    private static final String TEST_SYSTEM = "Test";
    private static final String TEST_VERSION = "1.0";
    private static final String TEST_ORGANISATION = "TestOrg";
    public static final HsuidSystem DEFAULT =
            new HsuidSystem(TEST_SYSTEM, TEST_SYSTEM, TEST_VERSION, TEST_ORGANISATION);

    public HsuidSystem {
        ownerName = orDefault(ownerName, TEST_SYSTEM);
        name = orDefault(name, TEST_SYSTEM);
        version = orDefault(version, TEST_VERSION);
        responsibleOrganisation = orDefault(responsibleOrganisation, TEST_ORGANISATION);
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.strip();
    }
}
