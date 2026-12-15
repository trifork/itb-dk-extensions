package com.trifork.ihexdsapi.uploads;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.trifork.ihexdsapi.service.ItbUploads;
import com.trifork.ihexdsapi.service.RegistryRouting;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.openapitools.model.CredentialInfoResponse;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class UploadsControllerTest {
    private final ItbUploads uploads = mock(ItbUploads.class);
    private final MockMvc mvc =
            MockMvcBuilders.standaloneSetup(new UploadsController(uploads)).build();

    @Test
    void servesThePageAndItsAssetsWithStrictHeadersAndNoExternalResources() throws Exception {
        mvc.perform(get("/xds-uploads/"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(
                        header().string(
                                        "Content-Security-Policy",
                                        org.hamcrest.Matchers.containsString("default-src 'none'")))
                .andExpect(
                        content()
                                .string(
                                        org.hamcrest.Matchers.not(
                                                org.hamcrest.Matchers.containsString("http"))));
        mvc.perform(get("/xds-uploads/"))
                .andExpect(
                        content()
                                .string(
                                        org.hamcrest.Matchers.allOf(
                                                org.hamcrest.Matchers.containsString("itb-upload"),
                                                org.hamcrest.Matchers.containsString(
                                                        "referenceIdList"),
                                                org.hamcrest.Matchers.containsString(
                                                        "not proof"))));
        mvc.perform(get("/xds-uploads/app.js")).andExpect(status().isOk());
        mvc.perform(get("/xds-uploads/app.css")).andExpect(status().isOk());
        mvc.perform(get("/xds-uploads"))
                .andExpect(status().isPermanentRedirect())
                .andExpect(header().string("Location", "/xds-uploads/"));
    }

    @Test
    void offersWritableRegistriesAndIdentities() throws Exception {
        when(uploads.registries())
                .thenReturn(List.of(new RegistryRouting.Choice("test2", "DDS TEST2")));
        when(uploads.identities())
                .thenReturn(
                        List.of(
                                new CredentialInfoResponse()
                                        .id("me")
                                        .displayName("Test professional")
                                        .certificateKind("MOCES")
                                        .credentialType(
                                                CredentialInfoResponse.CredentialTypeEnum
                                                        .HEALTHCAREPROFESSIONAL)));
        mvc.perform(get("/xds-uploads/api/options"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.registries[0].id").value("test2"))
                .andExpect(jsonPath("$.identities[0].name").value("Test professional"))
                .andExpect(jsonPath("$.limits.documents").value(ItbUploads.MAX_DOCUMENTS));
    }

    @Test
    void findPassesTheQueryAndParsesTheInstants() throws Exception {
        when(uploads.find(any())).thenReturn(new ItbUploads.Found(List.of(), false));
        mvc.perform(
                        post("/xds-uploads/api/find")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"registryId":"test2","credentialId":"me","patientId":"0103660140",
                                         "from":"2026-12-15T10:00:00Z","to":""}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.truncated").value(false));
        verify(uploads)
                .find(
                        new ItbUploads.Query(
                                "test2",
                                "me",
                                "0103660140",
                                Instant.parse("2026-12-15T10:00:00Z"),
                                null));
    }

    @Test
    void deprecateSendsTheChosenEntryUuids() throws Exception {
        when(uploads.deprecate(any(), any()))
                .thenReturn(List.of(new ItbUploads.Outcome("a", "u", true, "", List.of())));
        mvc.perform(
                        post("/xds-uploads/api/deprecate")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"registryId":"test2","credentialId":"me","writerCredentialId":"sys","patientId":"0103660140",
                                         "entryUuids":["a"]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].ok").value(true));
        verify(uploads).deprecate(any(), org.mockito.ArgumentMatchers.eq(Set.of("a")));
    }

    @Test
    void rejectedRequestsAnswer400WithTheMessageAndNothingCached() throws Exception {
        when(uploads.find(any()))
                .thenThrow(new ItbUploads.Rejected("Choose a configured registry."));
        mvc.perform(
                        post("/xds-uploads/api/find")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.error").value("Choose a configured registry."));
        mvc.perform(
                        post("/xds-uploads/api/find")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"from\":\"yesterday\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void writesNeedJsonSoAFormPostFromAnotherSiteCannotTriggerThem() throws Exception {
        mvc.perform(
                        post("/xds-uploads/api/deprecate")
                                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                                .content("entryUuids=a"))
                .andExpect(status().isUnsupportedMediaType());
        verifyNoInteractions(uploads);
    }
}
