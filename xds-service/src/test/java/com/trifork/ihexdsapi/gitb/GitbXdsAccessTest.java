package com.trifork.ihexdsapi.gitb;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.trifork.ihexdsapi.service.XdsOperations;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class GitbXdsAccessTest {
    @Test
    void unavailableDiagnosticsPreserveTypedFaultAndAssertion() {
        var operations = mock(XdsOperations.class);
        when(operations.identities())
                .thenThrow(
                        new org.apache.cxf.binding.soap.SoapFault(
                                "internal_error_minlog",
                                org.apache.cxf.binding.soap.SoapFault.FAULT_CODE_SERVER));
        try (var access =
                new GitbXdsAccess(
                        operations,
                        Duration.ofSeconds(2),
                        () -> {
                            throw new IllegalStateException("private cache failure");
                        })) {
            var error = assertThrows(XdsFailure.class, access::identities);
            assertEquals("XDS-BACKEND", error.code);
            assertTrue(error.getMessage().contains("faultstring=internal_error_minlog"));
            assertFalse(error.getMessage().contains("private cache failure"));
        }
    }

    @Test
    void timeoutCancelsWorkAndLaterCallsStillSucceed() throws Exception {
        var operations = mock(XdsOperations.class);
        var interrupted = new CountDownLatch(1);
        when(operations.identities())
                .thenAnswer(
                        call -> {
                            try {
                                new CountDownLatch(1).await();
                                throw new AssertionError("Work should have been cancelled");
                            } catch (InterruptedException expected) {
                                interrupted.countDown();
                                throw expected;
                            }
                        })
                .thenReturn(List.of());
        try (var access = new GitbXdsAccess(operations, Duration.ofMillis(500))) {
            assertEquals("XDS-TIMEOUT", assertThrows(XdsFailure.class, access::identities).code);
            assertTrue(interrupted.await(2, TimeUnit.SECONDS));
            assertTrue(access.identities().isEmpty());
        }
    }

    @Test
    void workerContextIsPropagatedAndClearedBeforeReuse() {
        var operations = mock(XdsOperations.class);
        var attributes = new ServletRequestAttributes(new MockHttpServletRequest());
        when(operations.identities())
                .thenAnswer(
                        call -> {
                            assertSame(attributes, RequestContextHolder.getRequestAttributes());
                            return List.of();
                        });
        try (var access = new GitbXdsAccess(operations, Duration.ofSeconds(2))) {
            RequestContextHolder.setRequestAttributes(attributes);
            try {
                // Fill all eight workers with a request context.
                for (int i = 0; i < 8; i++) access.identities();
            } finally {
                RequestContextHolder.resetRequestAttributes();
            }
            doAnswer(
                            call -> {
                                assertNull(RequestContextHolder.getRequestAttributes());
                                return List.of();
                            })
                    .when(operations)
                    .identities();
            for (int i = 0; i < 8; i++) access.identities();
        }
    }

    @Test
    void searchRowsSayWhetherAnEntryCarriesItbsMarker() throws Exception {
        var operations = mock(XdsOperations.class);
        var response = new org.openehealth.ipf.commons.ihe.xds.core.responses.QueryResponse();
        var itb = new org.openehealth.ipf.commons.ihe.xds.core.metadata.DocumentEntry();
        itb.setUniqueId("itb-doc");
        var other = new org.openehealth.ipf.commons.ihe.xds.core.metadata.DocumentEntry();
        other.setUniqueId("other-doc");
        response.getDocumentEntries().add(itb);
        response.getDocumentEntries().add(other);
        when(operations.search(any())).thenReturn(response);
        when(operations.isItbUpload(itb)).thenReturn(true);
        try (var access = new GitbXdsAccess(operations, Duration.ofSeconds(2))) {
            var rows = access.search(java.util.Map.<String, Object>of("registryId", "default"));
            assertTrue(rows.get(0).path("viaItb").asBoolean());
            assertFalse(rows.get(1).path("viaItb").asBoolean(true));
        }
    }
}
