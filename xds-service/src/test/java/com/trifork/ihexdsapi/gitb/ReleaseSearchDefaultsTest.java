package com.trifork.ihexdsapi.gitb;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ReleaseSearchDefaultsTest {
    @Test
    void everyReleaseNamesItsOwnVersionedFormatCode() {
        for (String release : ReleaseSearchDefaults.releases()) {
            var codes = ReleaseSearchDefaults.forRelease(release).orElseThrow();
            assertFalse(codes.typeCode().isBlank(), release);
            assertTrue(codes.formatCode().startsWith("urn:ad:dk:medcom:"), release);
            assertTrue(codes.formatCode().endsWith(":full"), release);
        }
    }

    @Test
    void anUnknownOrMissingReleaseHasNoDefaults() {
        assertTrue(ReleaseSearchDefaults.forRelease(null).isEmpty());
        assertTrue(ReleaseSearchDefaults.forRelease("").isEmpty());
        assertTrue(ReleaseSearchDefaults.forRelease("phmr").isEmpty());
    }
}
