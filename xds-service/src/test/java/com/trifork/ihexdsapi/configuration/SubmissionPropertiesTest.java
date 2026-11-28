package com.trifork.ihexdsapi.configuration;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class SubmissionPropertiesTest {
    @Test
    void usesDocumentedPlaceholdersUntilTheOperatorConfiguresThem() {
        var defaults = SubmissionProperties.defaults();
        assertTrue(defaults.sourceId().startsWith("2.25."));
        assertEquals("22232009", defaults.facilityType().getCode());
        assertEquals("2.16.840.1.113883.6.96", defaults.facilityType().getSchemeName());
        assertEquals("001", defaults.classificationCode().getCode());
        assertEquals("1.2.208.184.100.9", defaults.classificationCode().getSchemeName());
        assertEquals("325431000016004", defaults.institution().getCode());
        assertEquals("1.2.208.176.1.1", defaults.institution().getSchemeName());
        assertNull(defaults.homeCommunityId("test2"));
        assertEquals("394802001", defaults.practiceSetting().getCode());
        assertEquals(defaults, new SubmissionProperties(" ", "", null));
    }

    @Test
    void bindsOperatorValues() {
        var bound =
                new Binder(
                                new MapConfigurationPropertySource(
                                        Map.of(
                                                "xds.submission.source-id", "1.2.3",
                                                "xds.submission.healthcare-facility-type-code",
                                                        "a^A^1.2",
                                                "xds.submission.practice-setting-code", "b^B^1.3",
                                                "xds.submission.class-code", "c^C^1.4",
                                                "xds.submission.author-institution", "d^D^1.5",
                                                "xds.submission.home-community-ids.test2",
                                                        "1.2.208.176.43210.8.20",
                                                "xds.submission.home-community-ids.test1", " ")))
                        .bind("xds.submission", SubmissionProperties.class)
                        .get();
        assertEquals("1.2.3", bound.sourceId());
        assertEquals("a", bound.facilityType().getCode());
        assertEquals("1.3", bound.practiceSetting().getSchemeName());
        assertEquals("c", bound.classificationCode().getCode());
        assertEquals("d", bound.institution().getCode());
        // A bare OID is carried in its urn:oid: form; a blank value means none.
        assertEquals("urn:oid:1.2.208.176.43210.8.20", bound.homeCommunityId("test2"));
        assertNull(bound.homeCommunityId("test1"));
    }

    @Test
    void rejectsMalformedValues() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new SubmissionProperties("not-an-oid", null, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new SubmissionProperties(null, "only-a-code", null));
        assertThrows(
                IllegalArgumentException.class, () -> new SubmissionProperties(null, null, "a^b^"));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new SubmissionProperties(
                                null, null, null, null, null, java.util.Map.of("t", "not-oid")));
    }
}
