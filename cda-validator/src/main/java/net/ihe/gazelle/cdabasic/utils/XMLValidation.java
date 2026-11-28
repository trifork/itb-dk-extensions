package net.ihe.gazelle.cdabasic.utils;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import net.ihe.gazelle.validation.DocumentValidXSD;
import net.ihe.gazelle.validation.DocumentWellFormed;
import net.ihe.gazelle.validation.XSDMessage;
import net.ihe.gazelle.xmltools.xsd.ValidationException;
import net.ihe.gazelle.xmltools.xsd.XSDValidator;
import org.w3c.dom.ls.LSInput;
import org.xml.sax.SAXException;

/**
 * Patched replacement for the Gazelle class of the same name; the shade filter in pom.xml drops the
 * upstream class. Two copies exist, one per Gazelle engine: {@code
 * net.ihe.gazelle.utils.XMLValidation} (ccdav21, PHMR) and {@code
 * net.ihe.gazelle.cdabasic.utils.XMLValidation} (CDA basic). Keep them identical apart from the
 * package declaration; {@code com.trifork.itb.plugin.GazelleXmlHardeningTest} fails when they
 * drift.
 *
 * <p>Every parser refuses DOCTYPE declarations, external entities, external DTDs and XInclude, so a
 * document can never make the validator read files or URLs. Such a document is reported as a
 * well-formedness/schema error instead.
 */
public class XMLValidation {

    private static final String ERROR = "error";
    private static final SAXParserFactory factoryBASIC = basicFactory();

    private XMLValidation() {}

    private static SAXParserFactory basicFactory() {
        SAXParserFactory factory = hardened(SAXParserFactory.newInstance());
        factory.setValidating(false);
        factory.setNamespaceAware(true);
        return factory;
    }

    /** Fails closed: a parser that cannot be hardened is never used. */
    static SAXParserFactory hardened(final SAXParserFactory factory) {
        try {
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature(
                    "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        } catch (ParserConfigurationException | SAXException e) {
            throw new IllegalStateException("Unable to harden the XML parser", e);
        }
        factory.setXIncludeAware(false);
        return factory;
    }

    /**
     * The schema set is trusted and local: its includes and imports are files next to it. Never let
     * schema loading reach the network.
     */
    static Schema localSchema(final String xsdPath) throws SAXException {
        final SchemaFactory sfactory =
                SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
        sfactory.setResourceResolver(XMLValidation::localSchemaResource);
        return sfactory.newSchema(new File(xsdPath));
    }

    private static LSInput localSchemaResource(
            final String type,
            final String namespace,
            final String publicId,
            final String systemId,
            final String baseUri) {
        final String resolved = resolveAgainst(systemId, baseUri);
        if (resolved != null && !resolved.startsWith("file:")) {
            throw new IllegalArgumentException("Non-local schema resource refused: " + resolved);
        }
        // null: let the parser read the local file itself.
        return null;
    }

    private static String resolveAgainst(final String systemId, final String baseUri) {
        if (systemId == null) {
            return null;
        }
        try {
            return baseUri == null
                    ? URI.create(systemId).toString()
                    : URI.create(baseUri).resolve(systemId).toString();
        } catch (IllegalArgumentException _) {
            return systemId;
        }
    }

    static LoadingCache<String, SAXParserFactory> parserCache =
            CacheBuilder.newBuilder()
                    .build(
                            new CacheLoader<String, SAXParserFactory>() {

                                @Override
                                public SAXParserFactory load(final String key) throws Exception {
                                    final SAXParserFactory factoryCDA =
                                            hardened(SAXParserFactory.newInstance());
                                    factoryCDA.setNamespaceAware(true);
                                    factoryCDA.setSchema(localSchema(key));
                                    return factoryCDA;
                                }
                            });

    /**
     * Parses the file using SAX to check that it is a well-formed XML file
     *
     * @param file
     * @return
     */
    public static DocumentWellFormed isXMLWellFormed(final String string) {
        return validateIfDocumentWellFormedXML(string, "", factoryBASIC);
    }

    private static DocumentWellFormed validateIfDocumentWellFormedXML(
            final String cdaDocument, final String xsdpath, final SAXParserFactory factory) {
        final DocumentWellFormed dv = new DocumentWellFormed();
        return validXMLUsingXSD(cdaDocument, xsdpath, factory, dv);
    }

    /**
     * @param file
     * @param xsdLocation
     * @return
     */
    private static synchronized DocumentValidXSD validXMLUsingXSD(final String xdwDocument) {
        try {
            final SAXParserFactory factoryCDA = parserCache.get(ProjectDependencies.CDA_XSD);
            if (factoryCDA == null || factoryCDA.getSchema() == null) {
                final DocumentValidXSD res = new DocumentValidXSD();
                res.setResult("FAILED");
                res.setNbOfErrors("1");
                res.getXSDMessage().add(new XSDMessage());
                res.getXSDMessage().get(0).setColumnNumber(0);
                res.getXSDMessage().get(0).setLineNumber(0);
                res.getXSDMessage().get(0).setSeverity(ERROR);
                res.getXSDMessage()
                        .get(0)
                        .setMessage(
                                "The XSD schema is not well configured on the application ! Please contact the administrator to fix this.");
                return res;
            }
            return validXMLUsingXSD(xdwDocument, ProjectDependencies.CDA_XSD, factoryCDA);
        } catch (final ExecutionException e) {
            throw new RuntimeException(e);
        }
    }

    private static DocumentValidXSD validXMLUsingXSD(
            final String cdaDocument, final String xsdpath, final SAXParserFactory factory) {
        final DocumentValidXSD dv = new DocumentValidXSD();
        return validXMLUsingXSD(cdaDocument, xsdpath, factory, dv);
    }

    private static <T extends DocumentValidXSD> T validXMLUsingXSD(
            final String cdaDocument,
            final String xsdpath,
            final SAXParserFactory factory,
            final T dv) {
        List<ValidationException> exceptions = new ArrayList<ValidationException>();
        try {
            final ByteArrayInputStream bais =
                    new ByteArrayInputStream(cdaDocument.getBytes(StandardCharsets.UTF_8));
            exceptions = XSDValidator.validateUsingFactoryAndSchema(bais, xsdpath, factory);
        } catch (final Exception e) {
            exceptions.add(handleException(e));
        }
        return extractValidationResult(exceptions, dv);
    }

    private static <T extends DocumentValidXSD> T extractValidationResult(
            final List<ValidationException> exceptions, final T dv) {
        dv.setResult("PASSED");
        if (exceptions == null || exceptions.isEmpty()) return dv;
        int errors = 0;
        int warnings = 0;
        for (ValidationException exception : exceptions) {
            if (exception.getSeverity() == null) exception.setSeverity(ERROR);
            if ("warning".equals(exception.getSeverity())) warnings++;
            else errors++;
            dv.getXSDMessage().add(toMessage(exception));
        }
        dv.setNbOfErrors(Integer.toString(errors));
        dv.setNbOfWarnings(Integer.toString(warnings));
        if (errors > 0) dv.setResult("FAILED");
        return dv;
    }

    private static XSDMessage toMessage(ValidationException exception) {
        XSDMessage message = new XSDMessage();
        message.setMessage(exception.getMessage());
        message.setSeverity(exception.getSeverity());
        if (isNumeric(exception.getLineNumber()))
            message.setLineNumber(Integer.valueOf(exception.getLineNumber()));
        if (isNumeric(exception.getColumnNumber()))
            message.setColumnNumber(Integer.valueOf(exception.getColumnNumber()));
        return message;
    }

    private static boolean isNumeric(final String str) {
        if (str == null) {
            return false;
        }
        final int sz = str.length();
        for (int i = 0; i < sz; i++) {
            if (!Character.isDigit(str.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static ValidationException handleException(final Exception e) {
        final ValidationException ve = new ValidationException();
        ve.setLineNumber("0");
        ve.setColumnNumber("0");
        if (e.getMessage() != null) {
            ve.setMessage("error on validating : " + e.getMessage());
        } else if (e.getCause() != null && e.getCause().getMessage() != null) {
            ve.setMessage("error on validating : " + e.getCause().getMessage());
        } else {
            ve.setMessage(
                    "error on validating. The exception generated is of kind : "
                            + e.getClass().getSimpleName());
        }
        ve.setSeverity(ERROR);
        return ve;
    }

    /**
     * Checks that the CDA document is valid (uses CDA.xsd file)
     *
     * @param file
     * @return
     */
    public static DocumentValidXSD isXSDValid(final String document) {
        if (document == null) {
            return null;
        } else {
            return validXMLUsingXSD(document);
        }
    }
}
