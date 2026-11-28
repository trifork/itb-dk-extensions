package com.trifork.itb.plugin;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import net.ihe.gazelle.validation.DocumentValidXSD;
import net.ihe.gazelle.validation.XSDMessage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The patched Gazelle XMLValidation copies (one per engine) must refuse DOCTYPEs and never resolve
 * an entity or DTD, while still validating against the local schema set.
 */
class GazelleXmlHardeningTest {

    private static final String SECRET = "xxe-secret-7f3a91";
    private static final Path SCHEMA =
            Path.of("src/main/resources/gazelle/cpd/infrastructure/cda/CDA_SDTC.xsd")
                    .toAbsolutePath();
    private static final Path MAIN_SOURCES = Path.of("src/main/java/net/ihe/gazelle");

    private static HttpServer server;
    private static final AtomicInteger requests = new AtomicInteger();

    @TempDir static Path temp;

    @BeforeAll
    static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    requests.incrementAndGet();
                    byte[] body = ("<!ENTITY remote '" + SECRET + "'>").getBytes();
                    exchange.sendResponseHeaders(200, body.length);
                    try (var out = exchange.getResponseBody()) {
                        out.write(body);
                    }
                });
        server.start();
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    private record Engine(
            String name,
            Runnable useSchema,
            Function<String, DocumentValidXSD> wellFormed,
            Function<String, DocumentValidXSD> xsdValid) {}

    private static List<Engine> engines() {
        return List.of(
                new Engine(
                        "ccdav21",
                        () -> net.ihe.gazelle.utils.ProjectDependencies.CDA_XSD = SCHEMA.toString(),
                        net.ihe.gazelle.utils.XMLValidation::isXMLWellFormed,
                        net.ihe.gazelle.utils.XMLValidation::isXSDValid),
                new Engine(
                        "cdabasic",
                        () ->
                                net.ihe.gazelle.cdabasic.utils.ProjectDependencies.CDA_XSD =
                                        SCHEMA.toString(),
                        net.ihe.gazelle.cdabasic.utils.XMLValidation::isXMLWellFormed,
                        net.ihe.gazelle.cdabasic.utils.XMLValidation::isXSDValid));
    }

    private static String messages(DocumentValidXSD result) {
        List<String> texts = new ArrayList<>();
        for (XSDMessage message : result.getXSDMessage()) texts.add(message.getMessage());
        return String.join(" | ", texts);
    }

    private static List<String> attacks() throws Exception {
        Path secretFile = Files.writeString(temp.resolve("secret.txt"), SECRET);
        String dtdUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/x.dtd";
        String root =
                "<ClinicalDocument xmlns=\"urn:hl7-org:v3\"><title>&x;</title></ClinicalDocument>";
        return List.of(
                "<!DOCTYPE ClinicalDocument [<!ENTITY x SYSTEM \""
                        + secretFile.toUri()
                        + "\">]>"
                        + root,
                "<!DOCTYPE ClinicalDocument [<!ENTITY % p SYSTEM \""
                        + dtdUrl
                        + "\"> %p; <!ENTITY x '&remote;'>]>"
                        + root,
                "<!DOCTYPE ClinicalDocument SYSTEM \"" + dtdUrl + "\">" + root,
                "<!DOCTYPE ClinicalDocument [<!ENTITY x 'internal'>]>" + root);
    }

    @Test
    void doctypesAreReportedAndNoEntityOrDtdIsResolved() throws Exception {
        List<String> attacks = attacks();
        for (Engine engine : engines()) {
            engine.useSchema().run();
            for (String attack : attacks) {
                for (var check : List.of(engine.wellFormed(), engine.xsdValid())) {
                    DocumentValidXSD result = check.apply(attack);
                    String text = messages(result);
                    assertEquals("FAILED", result.getResult(), engine.name() + ": " + attack);
                    assertTrue(text.contains("DOCTYPE"), engine.name() + ": " + text);
                    assertFalse(text.contains(SECRET), engine.name() + ": " + text);
                }
            }
        }
        assertEquals(0, requests.get(), "no DTD or entity may be fetched");
    }

    @Test
    void theLocalSchemaSetStillValidates() {
        String valid =
                "<ClinicalDocument xmlns=\"urn:hl7-org:v3\"><realmCode code=\"DK\"/></ClinicalDocument>";
        for (Engine engine : engines()) {
            engine.useSchema().run();
            assertEquals("PASSED", engine.wellFormed().apply(valid).getResult(), engine.name());
            DocumentValidXSD schema = engine.xsdValid().apply(valid);
            // The fragment is incomplete: the schema, read through its local includes, says so.
            assertEquals("FAILED", schema.getResult(), engine.name());
            assertFalse(messages(schema).contains("error on validating"), messages(schema));
            assertFalse(messages(schema).contains("not well configured"), messages(schema));
            // A schema finding about the missing CDA header elements, not a loading failure.
            assertTrue(messages(schema).contains("cvc-complex-type"), messages(schema));
        }
    }

    /** Each copy replaces an upstream class; only the package line may differ. */
    @Test
    void bothXmlValidationCopiesAreIdenticalApartFromTheirPackage() throws Exception {
        String ccda =
                Files.readString(
                        MAIN_SOURCES.resolve("utils/XMLValidation.java"), StandardCharsets.UTF_8);
        String basic =
                Files.readString(
                        MAIN_SOURCES.resolve("cdabasic/utils/XMLValidation.java"),
                        StandardCharsets.UTF_8);
        assertTrue(ccda.startsWith("package net.ihe.gazelle.utils;\n"));
        assertTrue(basic.startsWith("package net.ihe.gazelle.cdabasic.utils;\n"));
        assertEquals(
                ccda.substring(ccda.indexOf('\n')),
                basic.substring(basic.indexOf('\n')),
                "net.ihe.gazelle.utils.XMLValidation and net.ihe.gazelle.cdabasic.utils.XMLValidation drifted");
    }
}
