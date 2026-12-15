package com.trifork.itb.preview;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.Semaphore;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class CdaAnnotateControllerTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String XML = "<a>\n\t<b/>\n</a>\n";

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
                        CdaAnnotateControllerTest.class.getClassLoader(),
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

    private static ResponseEntity<?> post(CdaAnnotateController controller, String json)
            throws Exception {
        return controller.annotate(request(new Body(json.getBytes(StandardCharsets.UTF_8))));
    }

    private static ObjectNode body() {
        ObjectNode json = JSON.createObjectNode();
        json.put("xml", Base64.getEncoder().encodeToString(XML.getBytes(StandardCharsets.UTF_8)));
        ObjectNode finding = json.putArray("findings").addObject();
        finding.put("level", "error");
        finding.put("description", "Needs a telecom");
        finding.put("location", "/a[1]/b[1]");
        finding.put("assertionId", "RULE-1");
        return json;
    }

    private static String text(ResponseEntity<?> response) {
        Object body = response.getBody();
        return body instanceof byte[] bytes
                ? new String(bytes, StandardCharsets.UTF_8)
                : String.valueOf(body);
    }

    @Test
    void returnsTheAnnotatedDocumentAsANoStoreDownload() throws Exception {
        ObjectNode json = body();
        json.put("fileName", "My report (1).xml");
        var response = post(new CdaAnnotateController(), json.toString());
        assertEquals(200, response.getStatusCode().value());
        assertTrue(
                text(response).contains("\t<!-- ERROR [RULE-1] Needs a telecom -->\n\t<b/>"),
                text(response));
        var headers = response.getHeaders();
        assertEquals("application/xml;charset=UTF-8", headers.getFirst("Content-Type"));
        assertEquals(
                "attachment; filename=\"My_report__1_-annotated.xml\"",
                headers.getFirst("Content-Disposition"));
        assertEquals("no-store", headers.getFirst("Cache-Control"));
        assertEquals("nosniff", headers.getFirst("X-Content-Type-Options"));
        assertTrue(headers.getFirst("Content-Security-Policy").contains("sandbox"));
    }

    @Test
    void acceptsTheDocumentAsDecodedText() throws Exception {
        ObjectNode json = body();
        json.remove("xml");
        json.put("text", XML);
        var response = post(new CdaAnnotateController(), json.toString());
        assertEquals(200, response.getStatusCode().value());
        assertTrue(text(response).contains("<!-- ERROR [RULE-1] Needs a telecom -->"));
        assertEquals(
                "attachment; filename=\"cda-annotated.xml\"",
                response.getHeaders().getFirst("Content-Disposition"));
    }

    @Test
    void theOriginalEncodingOfBase64BytesIsHonoured() throws Exception {
        String latin = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><a>æ<b/></a>";
        ObjectNode json = body();
        json.put(
                "xml",
                Base64.getEncoder().encodeToString(latin.getBytes(StandardCharsets.ISO_8859_1)));
        String out = text(post(new CdaAnnotateController(), json.toString()));
        assertTrue(out.contains("encoding=\"UTF-8\""), out);
        assertTrue(out.contains("<a>æ<!-- ERROR"), out);
    }

    @Test
    void rejectsRequestsItCannotUse() throws Exception {
        var controller = new CdaAnnotateController();
        assertEquals(400, post(controller, "not json").getStatusCode().value());
        assertEquals(400, post(controller, "[1]").getStatusCode().value());
        assertEquals(400, post(controller, "{}").getStatusCode().value());
        ObjectNode both = body();
        both.put("text", XML);
        assertEquals(400, post(controller, both.toString()).getStatusCode().value());
        ObjectNode notBase64 = body();
        notBase64.put("xml", "***");
        assertEquals(400, post(controller, notBase64.toString()).getStatusCode().value());
        ObjectNode blank = body();
        blank.remove("xml");
        blank.put("text", "  ");
        assertEquals(400, post(controller, blank.toString()).getStatusCode().value());
    }

    @Test
    void doctypesAndMalformedXmlAreRefusedWithAnExplanation() throws Exception {
        var controller = new CdaAnnotateController();
        ObjectNode doctype = body();
        doctype.remove("xml");
        doctype.put("text", "<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><a>&x;</a>");
        var refused = post(controller, doctype.toString());
        assertEquals(400, refused.getStatusCode().value());
        assertTrue(text(refused).contains("DOCTYPE"), text(refused));

        ObjectNode broken = body();
        broken.remove("xml");
        broken.put("text", "<a>\n<b></a>");
        var malformed = post(controller, broken.toString());
        assertEquals(422, malformed.getStatusCode().value());
        assertTrue(text(malformed).contains("line 2"), text(malformed));
        assertEquals("text/plain;charset=UTF-8", malformed.getHeaders().getFirst("Content-Type"));
    }

    @Test
    void theBodyIsReadAndBoundedBeforeASlotIsTakenAndEveryOutcomeReleasesIt() throws Exception {
        var busy = new CdaAnnotateController(new Semaphore(0));
        var oversized = new Body(new byte[CdaAnnotateController.MAX_REQUEST_BYTES + 2]);
        assertEquals(413, busy.annotate(request(oversized)).getStatusCode().value());
        assertEquals(CdaAnnotateController.MAX_REQUEST_BYTES + 1, oversized.read);

        var small = new Body(body().toString().getBytes(StandardCharsets.UTF_8));
        var response = busy.annotate(request(small));
        assertEquals(429, response.getStatusCode().value());
        assertTrue(
                small.read > 0 && small.isFinished(),
                "the body is read before the slot is requested");

        var slots = new Semaphore(1);
        var controller = new CdaAnnotateController(slots);
        for (String json : new String[] {"not json", body().toString(), "{\"text\":\"<a\"}"}) {
            post(controller, json);
            assertEquals(1, slots.availablePermits(), json);
        }
    }

    @Test
    void aDocumentOverTheSizeLimitIsRefused() throws Exception {
        ObjectNode json = body();
        json.remove("xml");
        json.put("text", "x".repeat(CdaPreviewController.MAX_BYTES + 1));
        assertEquals(
                413, post(new CdaAnnotateController(), json.toString()).getStatusCode().value());
    }

    @Test
    void downloadNamesAreMadeOfSafeCharactersOnly() {
        assertEquals("cda-annotated.xml", CdaAnnotateController.fileName(null));
        assertEquals("cda-annotated.xml", CdaAnnotateController.fileName("../../.xml"));
        assertEquals("a_b-annotated.xml", CdaAnnotateController.fileName("a\"b.XML"));
        assertEquals(
                "x".repeat(80) + "-annotated.xml", CdaAnnotateController.fileName("x".repeat(200)));
    }
}
