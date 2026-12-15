package com.trifork.ihexdsapi.uploads;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.trifork.ihexdsapi.service.ItbUploads;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.filter.ForwardedHeaderFilter;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Behind a proxy that ends TLS the page's POST carries {@code Origin: https://<host>}, while the
 * application sees plain HTTP. The application's global CORS mapping (CORS_ALLOWED_ORIGINS) then
 * took it for a cross-origin request and refused it with 403.
 */
class UploadsBehindProxyTest {
    private static final String BODY =
            "{\"registryId\":\"r\",\"credentialId\":\"c\",\"patientId\":\"2906910651\"}";
    private final ItbUploads uploads = mock(ItbUploads.class);

    private MockMvc mvc(boolean forwardedHeaders) {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of("http://localhost:9000"));
        cors.addAllowedMethod("*");
        var builder =
                MockMvcBuilders.standaloneSetup(new UploadsController(uploads))
                        .setCustomHandlerMapping(
                                () -> {
                                    var mapping = new RequestMappingHandlerMapping();
                                    mapping.setCorsConfigurations(Map.of("/**", cors));
                                    return mapping;
                                });
        if (forwardedHeaders) builder.addFilters(new ForwardedHeaderFilter());
        return builder.build();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder find() {
        when(uploads.find(any())).thenReturn(new ItbUploads.Found(List.of(), false));
        return post("/xds-uploads/api/find")
                .with(
                        request -> {
                            request.setServerName("itb.trifork.dev");
                            request.setServerPort(80);
                            return request;
                        })
                .header("Origin", "https://itb.trifork.dev")
                .header("X-Forwarded-Proto", "https")
                .header("X-Forwarded-Host", "itb.trifork.dev")
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY);
    }

    @Test
    void withoutForwardedHeadersTheSameSitePostLooksCrossOrigin() throws Exception {
        mvc(false).perform(find()).andExpect(status().isForbidden());
    }

    @Test
    void withForwardedHeadersThePostIsSameOriginAndServed() throws Exception {
        mvc(true).perform(find()).andExpect(status().isOk());
    }

    @Test
    void theFilterIsRegisteredForTheUploadsPathOnlyAndAfterTheAccessCheck() {
        var configuration = new UploadsConfiguration();
        var forwarded = configuration.uploadsForwardedHeaders();
        var access = configuration.uploadsAccess(8082, "localhost");
        assertEquals(List.of("/xds-uploads/*"), List.copyOf(forwarded.getUrlPatterns()));
        assertTrue(forwarded.getOrder() > access.getOrder());
    }
}
