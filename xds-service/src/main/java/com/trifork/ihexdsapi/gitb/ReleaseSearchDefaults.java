package com.trifork.ihexdsapi.gitb;

import java.util.Map;
import java.util.Optional;

/**
 * The XDS type and format code each CDA release is registered with, so its "fetch from XDS" search
 * can start with them selected. Keyed by the exact release ID. Type codes are those documents are
 * registered with in DDS (the referral form is PRF, as in its CDA header; MedCom's XDS metadata
 * value set lists PFR, which DDS does not recognise); format codes follow the MedCom format code
 * system. A release missing here simply has nothing preselected.
 *
 * @see <a href="https://medcomfhir.dk/ig/xdsmetadata/">MedCom XDS metadata</a>
 */
final class ReleaseSearchDefaults {
    record Codes(String typeCode, String formatCode) {}

    private static final Map<String, Codes> BY_RELEASE =
            Map.ofEntries(
                    entry("apd.v2.0.1", "39289-4", "urn:ad:dk:medcom:apd-v2.0.1:full"),
                    entry("cpd.v2.0.0", "81215-6", "urn:ad:dk:medcom:cpd-v2.0:full"),
                    entry("pdc.v2.0", "PDC", "urn:ad:dk:medcom:pdc-v2.0:full"),
                    entry("pdc.v3.0.0", "PDC", "urn:ad:dk:medcom:pdc-v3.0:full"),
                    entry("phad.v1.0.1", "103140-0", "urn:ad:dk:medcom:phad-v1.0:full"),
                    entry("phmr.v1.3", "53576-5", "urn:ad:dk:medcom:phmr-v1.3:full"),
                    entry("phmr.v2.1.0", "53576-5", "urn:ad:dk:medcom:phmr-v2.1:full"),
                    entry("pmr.v2.0.0", "PMR", "urn:ad:dk:medcom:pmr-v1.0:full"),
                    entry("prf.v3.0.0", "PRF", "urn:ad:dk:medcom:prf-v1.0:full"),
                    entry("pscr.v2.0.0", "PSCR", "urn:ad:dk:medcom:pscr-v1.0:full"),
                    entry("qfdd.v1.2", "74468-0", "urn:ad:dk:medcom:qfdd-v1.2:full"),
                    entry("qrd.v1.3.2", "74465-6", "urn:ad:dk:medcom:qrd-v1.3:full"));

    private ReleaseSearchDefaults() {}

    private static Map.Entry<String, Codes> entry(String release, String type, String format) {
        return Map.entry(release, new Codes(type, format));
    }

    static Optional<Codes> forRelease(String release) {
        return Optional.ofNullable(release == null ? null : BY_RELEASE.get(release));
    }

    static java.util.Set<String> releases() {
        return BY_RELEASE.keySet();
    }
}
