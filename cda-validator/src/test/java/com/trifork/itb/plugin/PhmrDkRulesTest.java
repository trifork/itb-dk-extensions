package com.trifork.itb.plugin;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CONF-PHMR-DK-1 (UTF-8) and CONF-PHMR-DK-4/5 (patient CPR id) as ported in PhmrDkRules. */
class PhmrDkRulesTest {

    private static final String CPR_RULE = "CONF-PHMR-DK-4/CONF-PHMR-DK-5";
    private static final String INVALID_CPR =
            "Social security number conforms to neither social security replacement number or social security number";

    private static String document(String declaration, String ids) {
        return declaration
                + "<ClinicalDocument xmlns=\"urn:hl7-org:v3\"><recordTarget><patientRole>"
                + ids
                + "</patientRole></recordTarget></ClinicalDocument>";
    }

    private static String cpr(String extension) {
        return "<id root=\"1.2.208.176.1.2\" assigningAuthorityName=\"CPR\" extension=\""
                + extension
                + "\"/>";
    }

    private static List<Finding> validate(String extension) {
        return PhmrDkRules.validate(
                document("<?xml version=\"1.0\" encoding=\"UTF-8\"?>", cpr(extension))
                        .getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> descriptions(List<Finding> findings) {
        return findings.stream().map(f -> f.description).toList();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "0103660140", // an ordinary CPR number
                "2902640140", // 29 February in a leap year
                "6103661234", // replacement number: day + 60, serial within 0000-5999
                "9103665999", // replacement for the 31st, highest permitted serial
            })
    void validCprAndReplacementNumbersPass(String extension) {
        assertEquals(List.of(), descriptions(validate(extension)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "123", // too short
                "01036601401", // too long
                "01036601AB", // not only digits
                "", // empty extension
                "3002660140", // 30 February
                "2902660140", // 29 February outside a leap year
                "0113660140", // month 13
                "0000660140", // day 0
                "6003660140", // day 60 is neither a date nor a replacement day
                "9203660140", // day 92 is beyond the replacement range
                "8902660140", // replacement for 29 February outside a leap year
            })
    void invalidCprNumbersAreErrors(String extension) {
        List<Finding> findings = validate(extension);
        assertEquals(1, findings.size(), descriptions(findings).toString());
        Finding finding = findings.get(0);
        assertEquals(Finding.Level.ERROR, finding.level);
        assertEquals(CPR_RULE, finding.assertionId);
        assertEquals(INVALID_CPR, finding.description);
    }

    @ParameterizedTest
    @ValueSource(strings = {"6103666000", "9103669999"})
    void replacementSerialAbove5999IsAnError(String extension) {
        List<Finding> findings = validate(extension);
        assertEquals(1, findings.size(), descriptions(findings).toString());
        assertEquals(Finding.Level.ERROR, findings.get(0).level);
        assertEquals(CPR_RULE, findings.get(0).assertionId);
        assertTrue(findings.get(0).description.startsWith("Replacement Social security serial"));
    }

    @Test
    void anOrdinaryCprNumberMayUseAnySerial() {
        assertEquals(List.of(), descriptions(validate("0103669999")));
    }

    @Test
    void aMissingPatientIdIsAnError() {
        List<Finding> findings =
                PhmrDkRules.validate(
                        document("<?xml version=\"1.0\" encoding=\"UTF-8\"?>", "")
                                .getBytes(StandardCharsets.UTF_8));
        assertEquals(1, findings.size());
        assertEquals("CONF-PHMR-DK-5", findings.get(0).assertionId);
        assertEquals("The ID element shall be present", findings.get(0).description);
    }

    @Test
    void idsWithAnotherRootAreNotCprChecked() {
        String ids = "<id root=\"1.2.3.4\" extension=\"not-a-cpr\"/>";
        assertEquals(
                List.of(),
                descriptions(
                        PhmrDkRules.validate(
                                document("<?xml version=\"1.0\" encoding=\"UTF-8\"?>", ids)
                                        .getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void aCprRootWithAnotherAuthorityIsAWarning() {
        String ids = "<id root=\"1.2.208.176.1.2\" extension=\"0103660140\"/>";
        List<Finding> findings =
                PhmrDkRules.validate(
                        document("<?xml version=\"1.0\" encoding=\"UTF-8\"?>", ids)
                                .getBytes(StandardCharsets.UTF_8));
        assertEquals(1, findings.size());
        assertEquals(Finding.Level.WARNING, findings.get(0).level);
        assertEquals("CONF-PHMR-DK-5", findings.get(0).assertionId);
        assertTrue(findings.get(0).description.contains("differs from CPR"));
    }

    @Test
    void aDocumentThatIsNotDeclaredUtf8IsAnError() {
        Charset latin1 = StandardCharsets.ISO_8859_1;
        for (byte[] input :
                new byte[][] {
                    document("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>", cpr("0103660140"))
                            .getBytes(latin1),
                    // Without a declaration the encoding is not stated as UTF-8 either.
                    document("", cpr("0103660140")).getBytes(StandardCharsets.UTF_8)
                }) {
            List<Finding> findings = PhmrDkRules.validate(input);
            assertEquals(1, findings.size(), descriptions(findings).toString());
            assertEquals(Finding.Level.ERROR, findings.get(0).level);
            assertEquals("CONF-PHMR-DK-1", findings.get(0).assertionId);
        }
    }

    @Test
    void anUnparsableDocumentIsReportedNotThrown() {
        List<Finding> findings =
                PhmrDkRules.validate(
                        "<?xml version=\"1.0\" encoding=\"UTF-8\"?><ClinicalDocument"
                                .getBytes(StandardCharsets.UTF_8));
        assertTrue(
                findings.stream()
                        .anyMatch(
                                f ->
                                        f.level == Finding.Level.ERROR
                                                && "Custom schema".equals(f.assertionId)),
                descriptions(findings).toString());
    }
}
