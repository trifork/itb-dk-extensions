package com.trifork.itb.preview;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Semaphore;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class CdaPreviewControllerTest {
    private static CdaRenderer renderer;

    @BeforeAll
    static void setup() throws Exception {
        renderer = new CdaRenderer();
    }

    /** A request body that records how much of it the controller read. */
    private static final class Body extends ServletInputStream {
        private final ByteArrayInputStream bytes;
        private int read;

        Body(byte[] content) {
            bytes = new ByteArrayInputStream(content);
        }

        @Override
        public int read() {
            int next = bytes.read();
            if (next >= 0) read++;
            return next;
        }

        @Override
        public boolean isFinished() {
            return bytes.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
            throw new UnsupportedOperationException();
        }
    }

    private static HttpServletRequest request(Body body) {
        return (HttpServletRequest)
                Proxy.newProxyInstance(
                        CdaPreviewControllerTest.class.getClassLoader(),
                        new Class<?>[] {HttpServletRequest.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getContentLengthLong" -> -1L;
                                    case "getInputStream" -> body;
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    method.getName());
                                });
    }

    private static ResponseEntity<String> post(CdaPreviewController controller, String xml)
            throws Exception {
        return controller.preview(request(new Body(xml.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void theBodyIsReadAndBoundedBeforeARenderingSlotIsTaken() throws Exception {
        var busy = new CdaPreviewController(renderer, new Semaphore(0));
        var oversized = new Body(new byte[CdaPreviewController.MAX_BYTES + 2]);
        assertEquals(413, busy.preview(request(oversized)).getStatusCode().value());
        assertEquals(CdaPreviewController.MAX_BYTES + 1, oversized.read);

        var small = new Body("<x/>".getBytes(StandardCharsets.UTF_8));
        var response = busy.preview(request(small));
        assertEquals(429, response.getStatusCode().value());
        assertEquals(4, small.read, "the body is read before the slot is requested");
        assertEquals("no-store", response.getHeaders().getFirst("Cache-Control"));
    }

    @Test
    void everyOutcomeReleasesItsSlot() throws Exception {
        var slots = new Semaphore(1);
        var controller = new CdaPreviewController(renderer, slots);
        for (String xml :
                new String[] {
                    "<!DOCTYPE x><x/>",
                    "<ClinicalDocument>",
                    "<x/>",
                    "<ClinicalDocument xmlns='urn:hl7-org:v3'><title>T</title></ClinicalDocument>"
                }) {
            post(controller, xml);
            assertEquals(1, slots.availablePermits(), xml);
        }
    }

    @Test
    void doctypeIsRecognisedWithoutRelyingOnParserMessages() throws Exception {
        var controller = new CdaPreviewController(renderer);
        for (String xml :
                new String[] {
                    "<!DOCTYPE x><x/>",
                    "<?xml version='1.0'?>\n<!-- note --><!DOCTYPE ClinicalDocument [<!ENTITY e SYSTEM 'file:///etc/passwd'>]><ClinicalDocument xmlns='urn:hl7-org:v3'>&e;</ClinicalDocument>"
                }) {
            var response = post(controller, xml);
            assertEquals(400, response.getStatusCode().value(), xml);
            assertTrue(response.getBody().contains("DOCTYPE declarations"), response.getBody());
        }
        // UTF-16 input is decoded by the check like any XML parser would.
        byte[] utf16 = "<!DOCTYPE x><x/>".getBytes(StandardCharsets.UTF_16);
        var response = controller.preview(request(new Body(utf16)));
        assertTrue(response.getBody().contains("DOCTYPE declarations"), response.getBody());

        var malformed = post(controller, "<ClinicalDocument>");
        assertEquals(400, malformed.getStatusCode().value());
        assertTrue(malformed.getBody().contains("line 1, column"), malformed.getBody());
        assertFalse(malformed.getBody().contains("DOCTYPE"));
    }

    @Test
    void thePreviewScriptIsNeverCached() throws Exception {
        var script = new CdaPreviewController(renderer).script();
        assertEquals(200, script.getStatusCode().value());
        assertEquals("no-store", script.getHeaders().getFirst("Cache-Control"));
        assertEquals("nosniff", script.getHeaders().getFirst("X-Content-Type-Options"));
        assertTrue(script.getBody().length > 0);
    }
}
