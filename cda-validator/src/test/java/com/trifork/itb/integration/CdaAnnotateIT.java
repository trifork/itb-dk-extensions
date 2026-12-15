package com.trifork.itb.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Annotates the findings the validator really reports, in the actual runtime: the copy must be
 * well-formed, equal to the original apart from comments, and every finding with a location must be
 * placed on an element rather than listed in the header.
 */
class CdaAnnotateIT {
    private static final String BASE =
            System.getenv().getOrDefault("BASE_URL", "http://localhost:8091");
    private static final HttpClient HTTP =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final Pattern PLACED = Pattern.compile("<!-- (ERROR|WARNING) ");

    /**
     * The first failing sample of every release: each profile's own rules report their own paths.
     */
    static List<String[]> failingSamples() throws Exception {
        var byRelease = new LinkedHashMap<String, String[]>();
        for (var sample : ValidatorClient.samples()) {
            var expected = sample.get("expected");
            if (!"FAILURE".equals(expected.get("result").asText())
                    || expected.get("errors").asInt() == 0) continue;
            String file = sample.get("file").asText();
            if (file.contains("qrd") || file.contains("qfdd")) continue;
            byRelease.putIfAbsent(
                    sample.get("validationType").asText(),
                    new String[] {file, sample.get("validationType").asText()});
        }
        return new ArrayList<>(byRelease.values());
    }

    @ParameterizedTest(name = "Annotate {1}: {0}")
    @MethodSource("failingSamples")
    void everyReportedFindingIsPlacedAndTheDocumentIsOtherwiseUnchanged(String file, String release)
            throws Exception {
        byte[] original = Files.readAllBytes(ValidatorClient.ROOT.resolve(file));
        Document report = ValidatorClient.validate(original, release);
        ArrayNode findings = ValidatorClient.JSON.createArrayNode();
        int withLocation = 0;
        for (Element item : ValidatorClient.findings(report)) {
            ObjectNode finding = findings.addObject();
            finding.put("level", item.getLocalName());
            finding.put("description", ValidatorClient.text(item, "description"));
            finding.put("location", ValidatorClient.text(item, "location"));
            finding.put("assertionId", ValidatorClient.text(item, "assertionID"));
            finding.put("test", ValidatorClient.text(item, "test"));
            if (!item.getLocalName().equals("info")
                    && !ValidatorClient.text(item, "location").isBlank()) {
                withLocation++;
            }
        }
        var response = annotate(original, findings);
        assertEquals(200, response.statusCode(), new String(response.body()));
        assertEquals(
                "application/xml;charset=UTF-8",
                response.headers().firstValue("Content-Type").orElse(""));
        String annotated = new String(response.body(), java.nio.charset.StandardCharsets.UTF_8);

        assertEquals(
                canonical(ValidatorClient.parse(original).getDocumentElement()),
                canonical(ValidatorClient.parse(response.body()).getDocumentElement()),
                "only comments (and whitespace beside them) may differ");
        assertTrue(withLocation > 0, "a failing sample has located findings");
        assertFalse(
                annotated.contains("Not placed on an element"),
                annotated.substring(0, Math.min(annotated.length(), 1500)));
        assertTrue(
                PLACED.matcher(annotated).results().count() > 0,
                "findings are commented on elements");
    }

    @Test
    void anUnparseableDocumentIsRefusedWithItsPosition() throws Exception {
        var response = annotate("<a>\n<b></a>".getBytes(), ValidatorClient.JSON.createArrayNode());
        assertEquals(422, response.statusCode());
        assertTrue(new String(response.body()).contains("line 2"), new String(response.body()));
    }

    @Test
    void theEndpointAnswersOnlyPostedJson() throws Exception {
        var get =
                HTTP.send(
                        HttpRequest.newBuilder(URI.create(BASE + "/cda-dk/annotate")).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
        assertEquals(405, get.statusCode());
        var wrongType =
                HTTP.send(
                        HttpRequest.newBuilder(URI.create(BASE + "/cda-dk/annotate"))
                                .header("Content-Type", "application/xml")
                                .POST(HttpRequest.BodyPublishers.ofString("<a/>"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertEquals(415, wrongType.statusCode());
    }

    private static HttpResponse<byte[]> annotate(byte[] xml, ArrayNode findings) throws Exception {
        ObjectNode body = ValidatorClient.JSON.createObjectNode();
        body.put("xml", Base64.getEncoder().encodeToString(xml));
        body.set("findings", findings);
        return HTTP.send(
                HttpRequest.newBuilder(URI.create(BASE + "/cda-dk/annotate"))
                        .timeout(Duration.ofSeconds(60))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    /** Element names, attributes and non-blank text: everything but comments and layout. */
    private static String canonical(Node node) {
        var out = new StringBuilder();
        walk(node, out);
        return out.toString();
    }

    private static void walk(Node node, StringBuilder out) {
        switch (node.getNodeType()) {
            case Node.COMMENT_NODE -> {
                // The annotation is made of comments, so they are not compared.
            }
            case Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> {
                if (!node.getNodeValue().isBlank())
                    out.append('"').append(node.getNodeValue().strip()).append('"');
            }
            case Node.ELEMENT_NODE -> {
                out.append('<').append(node.getNodeName());
                var attributes = node.getAttributes();
                for (int i = 0; i < attributes.getLength(); i++)
                    out.append(' ').append(attributes.item(i));
                out.append('>');
                for (Node child = node.getFirstChild();
                        child != null;
                        child = child.getNextSibling()) walk(child, out);
                out.append("</").append(node.getNodeName()).append('>');
            }
            default -> {
                // Other node types carry nothing the annotation could change.
            }
        }
    }
}
