package com.trifork.ihexdsapi.uploads;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class UploadsAccessFilterTest {
    private static final Set<String> HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");

    private static int status(int port, int localPort, String path, String host, String origin)
            throws Exception {
        var request = new MockHttpServletRequest("GET", path);
        request.setRequestURI(path);
        request.setLocalPort(localPort);
        if (host != null) request.addHeader("Host", host);
        if (origin != null) request.addHeader("Origin", origin);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        new UploadsAccessFilter(port, HOSTS).doFilter(request, response, chain);
        return chain.getRequest() == null ? response.getStatus() : 200;
    }

    @Test
    void theUploadsPortServesOnlyTheUploadsPage() throws Exception {
        assertEquals(200, status(8082, 8082, "/xds-uploads/", "localhost:8092", null));
        assertEquals(200, status(8082, 8082, "/xds-uploads/api/find", "127.0.0.1:8092", null));
        assertEquals(404, status(8082, 8082, "/v1/iti18", "localhost:8092", null));
        assertEquals(404, status(8082, 8082, "/processing", "localhost:8092", null));
    }

    @Test
    void theMainPortNeverServesTheUploadsPage() throws Exception {
        assertEquals(404, status(8082, 8080, "/xds-uploads/", "xds-api:8080", null));
        assertEquals(200, status(8082, 8080, "/v1/registries", "xds-api:8080", null));
    }

    @Test
    void aDisabledPageIsNotServedAnywhere() throws Exception {
        assertEquals(404, status(0, 8080, "/xds-uploads/", "localhost", null));
        assertEquals(200, status(0, 8080, "/v1/registries", "localhost", null));
    }

    @Test
    void foreignHostsAndOriginsAreForbidden() throws Exception {
        assertEquals(403, status(8082, 8082, "/xds-uploads/", "evil.example:8092", null));
        assertEquals(403, status(8082, 8082, "/xds-uploads/", null, null));
        assertEquals(
                403,
                status(
                        8082,
                        8082,
                        "/xds-uploads/api/find",
                        "localhost:8092",
                        "http://evil.example"));
        assertEquals(
                200,
                status(
                        8082,
                        8082,
                        "/xds-uploads/api/find",
                        "localhost:8092",
                        "http://localhost:8092"));
        assertEquals(200, status(8082, 8082, "/xds-uploads/", "[::1]:8092", null));
    }
}
