package com.trifork.ihexdsapi.dgws;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import org.junit.jupiter.api.Test;
import org.xmlunit.builder.DiffBuilder;

class HsuidHeaderBuilderTest {
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "sor,440081000016006",
        "skskode,6620151",
        "ynumber,123456"
    })
    void sendsConfiguredOrganisationWithItsDeclaredScheme(String scheme, String identifier)
            throws Exception {
        var org =
                new com.trifork.ihexdsapi.configuration.HsuidOrganisationProperties(
                        identifier, scheme);
        var context =
                new DgwsClientInfo(
                        null,
                        "0101019999",
                        "3001749995",
                        "FT001",
                        org.identifier(),
                        org.nameFormat(),
                        false);
        var header = HsuidHeaderBuilder.build(context, Clock.systemUTC());
        var xpath = javax.xml.xpath.XPathFactory.newInstance().newXPath();
        String path = "//*[local-name()='Attribute'][@Name='nsi:OrgUsingID']";
        assertEquals(identifier, xpath.evaluate("string(" + path + "/*)", header));
        assertEquals("nsi:" + scheme, xpath.evaluate("string(" + path + "/@NameFormat)", header));
        assertEquals("1", xpath.evaluate("count(" + path + ")", header));
    }

    @Test
    void matchesTheFormerHsuidLibraryWireHeader() throws Exception {
        var context =
                new DgwsClientInfo(
                        null, "0101019999", "3001749995", "FT001", "123456789012345", true);
        var actual =
                HsuidHeaderBuilder.build(
                        context,
                        Clock.fixed(Instant.parse("2026-01-02T03:04:05.123Z"), ZoneOffset.UTC));
        try (var expected = getClass().getResourceAsStream("/hsuid/header.xml")) {
            var diff =
                    DiffBuilder.compare(expected)
                            .withTest(actual)
                            .ignoreWhitespace()
                            .checkForSimilar()
                            .build();
            assertFalse(diff.hasDifferences(), diff::toString);
        }
    }

    @Test
    void sendsConfiguredSystemAttributesAndDefaultsBlankValues() throws Exception {
        var context =
                new DgwsClientInfo(
                        null,
                        "0101019999",
                        "3001749995",
                        "FT001",
                        "123456789012345",
                        "nsi:sor",
                        false,
                        new HsuidSystem("Owner A/S", "Bench", " 2.3 ", "Region Test"));
        var header = HsuidHeaderBuilder.build(context, Clock.systemUTC());
        var xpath = javax.xml.xpath.XPathFactory.newInstance().newXPath();
        String attribute = "string(//*[local-name()='Attribute'][@Name='nsi:%s']/*)";
        assertEquals("Owner A/S", xpath.evaluate(attribute.formatted("SystemOwnerName"), header));
        assertEquals("Bench", xpath.evaluate(attribute.formatted("SystemName"), header));
        assertEquals("2.3", xpath.evaluate(attribute.formatted("SystemVersion"), header));
        assertEquals(
                "Region Test", xpath.evaluate(attribute.formatted("OrgResponsibleName"), header));

        assertEquals(HsuidSystem.DEFAULT, new HsuidSystem(null, " ", "", null));
        assertEquals(
                HsuidSystem.DEFAULT,
                new DgwsClientInfo(null, "c", "p", null, "o", "nsi:sor", false, null)
                        .getHsuidSystem());
    }

    @Test
    void omitsAbsentAuthorisationAndDoesNotClaimConsentOverride() throws Exception {
        var context =
                new DgwsClientInfo(
                        null, "0101019999", "3001749995", null, "123456789012345", false);
        var header = HsuidHeaderBuilder.build(context, Clock.systemUTC());
        var xpath = javax.xml.xpath.XPathFactory.newInstance().newXPath();
        assertEquals(
                "0",
                xpath.evaluate(
                        "count(//*[local-name()='Attribute'][@Name='nsi:ConsentOverride' or"
                                + " @Name='nsi:ResponsibleUserAuthorizationCode'])",
                        header));
        assertEquals(
                "0101019999",
                xpath.evaluate(
                        "string(//*[local-name()='Attribute'][@Name='nsi:ResponsibleUserCivilRegistrationNumber']/*)",
                        header));
    }
}
