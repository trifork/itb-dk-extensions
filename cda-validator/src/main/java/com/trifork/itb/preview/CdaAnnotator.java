package com.trifork.itb.preview;

import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Writes validation findings into a copy of a CDA as XML comments, each directly before the element
 * it concerns, so a developer can read what to fix in place. The document is edited as text, never
 * re-serialised: everything outside the inserted comments (and the encoding declaration, see {@link
 * #annotate}) is exactly what was validated.
 *
 * <p>A finding is placed from its reported location: a positional XPath such as {@code
 * /ClinicalDocument[1]/author[2]} (from Schematron), or {@code name:line:column} (from XSD and
 * parser checks). An XPath that matches nothing falls back to its nearest existing ancestor. A
 * finding with no usable location, and every informational message, is listed in a header comment
 * at the top instead.
 */
public final class CdaAnnotator {
    /** Findings beyond this many are not annotated; the header says how many were left out. */
    public static final int MAX_FINDINGS = 10_000;

    private static final int MAX_COMMENT_CHARS = 1_500;
    private static final int MAX_HEADER_LINES = 200;
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern DOUBLE_DASH = Pattern.compile("-(?=-)");
    private static final Pattern POSITION = Pattern.compile("^[^:|\\s]+:(\\d+):(\\d+)$");

    /** The Gazelle engines name no location field; they end their text with "[at /a/b[0]/c]". */
    private static final Pattern REPORTED_PATH = Pattern.compile("\\[at (/\\S*)]");

    private static final Pattern STEP = Pattern.compile("^([^\\[\\]/@]+?)(?:\\[(\\d+)])?$");
    private static final Pattern DECLARATION_ENCODING =
            Pattern.compile("\\A(<\\?xml\\s[^?]*?encoding\\s*=\\s*)([\"'])[^\"']*\\2");
    private static final Pattern DECLARED_ENCODING =
            Pattern.compile("^<\\?xml[^>]*?encoding\\s*=\\s*[\"']([A-Za-z][A-Za-z0-9._-]*)[\"']");

    private CdaAnnotator() {}

    /**
     * One validation finding as reported: severity, text, location, rule ID and the rule's test.
     */
    public record Finding(
            String level, String description, String location, String assertionId, String test) {}

    /** The input is not well-formed XML, so findings cannot be tied to its elements. */
    public static final class NotWellFormedException extends Exception {
        private static final long serialVersionUID = 1L;
        private final int line;
        private final int column;

        NotWellFormedException(int line, int column) {
            super("The XML could not be parsed at line " + line + ", column " + column + ".");
            this.line = line;
            this.column = column;
        }

        public int line() {
            return line;
        }

        public int column() {
            return column;
        }
    }

    /**
     * Decodes bytes with the encoding their byte order mark or XML declaration names (UTF-8 else).
     */
    public static String decode(byte[] bytes) {
        int skip = 0;
        Charset charset = StandardCharsets.UTF_8;
        if (startsWith(bytes, 0xEF, 0xBB, 0xBF)) {
            skip = 3;
        } else if (startsWith(bytes, 0xFE, 0xFF)) {
            skip = 2;
            charset = StandardCharsets.UTF_16BE;
        } else if (startsWith(bytes, 0xFF, 0xFE)) {
            skip = 2;
            charset = StandardCharsets.UTF_16LE;
        } else if (startsWith(bytes, 0x00, 0x3C, 0x00, 0x3F)) {
            charset = StandardCharsets.UTF_16BE;
        } else if (startsWith(bytes, 0x3C, 0x00, 0x3F, 0x00)) {
            charset = StandardCharsets.UTF_16LE;
        } else {
            var head =
                    new String(bytes, 0, Math.min(bytes.length, 256), StandardCharsets.ISO_8859_1);
            Matcher declared = DECLARED_ENCODING.matcher(head);
            if (declared.find()) charset = charsetOrUtf8(declared.group(1));
        }
        return new String(bytes, skip, bytes.length - skip, charset);
    }

    private static Charset charsetOrUtf8(String name) {
        try {
            return Charset.forName(name);
        } catch (IllegalArgumentException _) {
            return StandardCharsets.UTF_8;
        }
    }

    private static boolean startsWith(byte[] bytes, int... prefix) {
        if (bytes.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if ((bytes[i] & 0xFF) != prefix[i]) return false;
        return true;
    }

    /**
     * Returns the document text with the findings added as comments. The text is UTF-8 whatever the
     * original encoding was, so an encoding named in the XML declaration is changed to UTF-8;
     * nothing else outside the comments differs.
     *
     * @param text the validated document, already decoded (see {@link #decode})
     */
    public static String annotate(String text, List<Finding> findings)
            throws NotWellFormedException, CdaRenderer.DoctypeNotAllowedException {
        String document = text.startsWith("\uFEFF") ? text.substring(1) : text;
        var index = Index.of(document);
        String eol = lineEnding(document);
        var found = collect(index, findings);

        var insertions = new TreeMap<Integer, StringBuilder>();
        int headerAt = headerOffset(document);
        var header =
                header(
                        new int[] {found.errors, found.warnings, found.messages, found.skipped},
                        found.unplaced,
                        found.messageLines,
                        eol);
        insertions
                .computeIfAbsent(headerAt, _ -> new StringBuilder())
                .append(headerAt == 0 ? header + eol : eol + header);
        for (var entry : found.placed.entrySet()) {
            int at = entry.getKey();
            int lineStart = lineStart(document, at);
            boolean ownLine = document.substring(lineStart, at).isBlank();
            String indent = ownLine ? document.substring(lineStart, at) : "";
            var inserted = insertions.computeIfAbsent(at, _ -> new StringBuilder());
            for (String comment : entry.getValue()) {
                inserted.append("<!-- ").append(comment).append(" -->");
                inserted.append(ownLine ? eol + indent : "");
            }
        }

        var out = new StringBuilder(document.length() + 256 * (found.placed.size() + 1));
        int last = 0;
        for (var entry : insertions.entrySet()) {
            out.append(document, last, entry.getKey()).append(entry.getValue());
            last = entry.getKey();
        }
        out.append(document, last, document.length());
        return DECLARATION_ENCODING.matcher(out).replaceFirst("$1$2UTF-8$2");
    }

    /** The findings sorted into comments for elements, the header's list and the counts. */
    private record Collected(
            int errors,
            int warnings,
            int messages,
            int skipped,
            Map<Integer, List<String>> placed,
            List<String> unplaced,
            List<String> messageLines) {}

    private static String lineEnding(String document) {
        if (document.contains("\r\n")) return "\r\n";
        return document.contains("\r") && !document.contains("\n") ? "\r" : "\n";
    }

    private static Collected collect(Index index, List<Finding> findings) {
        var seen = new HashSet<String>();
        var placed = new TreeMap<Integer, List<String>>();
        var unplaced = new ArrayList<String>();
        var messageLines = new ArrayList<String>();
        int errors = 0;
        int warnings = 0;
        int skipped = Math.max(0, findings.size() - MAX_FINDINGS);
        for (Finding finding : findings.subList(0, findings.size() - skipped)) {
            Level level = Level.of(finding.level());
            Node node =
                    level == Level.INFO
                            ? null
                            : index.resolve(finding.location(), finding.description());
            String line = describe(level, finding);
            String where = node == null ? finding.location() : node.path;
            if (!seen.add(level + "\n" + line + "\n" + where)) continue;
            if (level == Level.ERROR) errors++;
            else if (level == Level.WARNING) warnings++;
            if (level == Level.INFO) messageLines.add(line);
            else if (node == null) unplaced.add(line + locationNote(finding.location()));
            else placed.computeIfAbsent(node.start, _ -> new ArrayList<>()).add(line);
        }
        return new Collected(
                errors, warnings, messageLines.size(), skipped, placed, unplaced, messageLines);
    }

    private enum Level {
        ERROR,
        WARNING,
        INFO;

        static Level of(String value) {
            String level = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
            if (level.startsWith("err")) return ERROR;
            return level.startsWith("warn") ? WARNING : INFO;
        }
    }

    private static String describe(Level level, Finding finding) {
        var line = new StringBuilder(level.name());
        if (finding.assertionId() != null && !finding.assertionId().isBlank()) {
            line.append(" [").append(flat(finding.assertionId())).append(']');
        }
        line.append(' ').append(flat(finding.description()));
        if (finding.test() != null && !finding.test().isBlank()) {
            line.append(" | test: ").append(flat(finding.test()));
        }
        return line.toString();
    }

    private static String locationNote(String location) {
        return location == null || location.isBlank() ? "" : " (location: " + flat(location) + ")";
    }

    /**
     * @param counts errors, warnings, messages and the number of findings left out
     */
    private static String header(
            int[] counts, List<String> unplaced, List<String> messageLines, String eol) {
        var out = new StringBuilder("<!--").append(eol);
        out.append("  CDA validation findings, added by the CDA validator service for reading.")
                .append(eol);
        out.append(
                        "  This is not the original document and is not meant to be submitted: each error and")
                .append(eol);
        out.append("  warning is repeated in a comment directly before the element it concerns.")
                .append(eol);
        out.append("  Errors: ").append(counts[0]).append("   Warnings: ").append(counts[1]);
        out.append("   Messages: ").append(counts[2]).append(eol);
        if (counts[3] > 0) {
            out.append("  ")
                    .append(counts[3])
                    .append(" further findings were not annotated.")
                    .append(eol);
        }
        for (String line :
                messageLines.subList(0, Math.min(messageLines.size(), MAX_HEADER_LINES))) {
            out.append("  ").append(line).append(eol);
        }
        if (!unplaced.isEmpty()) {
            out.append("  Not placed on an element:").append(eol);
            for (String line : unplaced.subList(0, Math.min(unplaced.size(), MAX_HEADER_LINES))) {
                out.append("    - ").append(line).append(eol);
            }
            if (unplaced.size() > MAX_HEADER_LINES) {
                out.append("    - and ")
                        .append(unplaced.size() - MAX_HEADER_LINES)
                        .append(" more")
                        .append(eol);
            }
        }
        return out.append("-->").toString();
    }

    /** Text safe inside an XML comment: one line, XML characters only, and no "--". */
    private static String flat(String value) {
        if (value == null) return "";
        var clean = new StringBuilder(Math.min(value.length(), MAX_COMMENT_CHARS + 1));
        int i = 0;
        while (i < value.length() && clean.length() <= MAX_COMMENT_CHARS) {
            int c = value.codePointAt(i);
            i += Character.charCount(c);
            boolean xmlChar =
                    c == 0x9
                            || c == 0xA
                            || c == 0xD
                            || (c >= 0x20 && c <= 0xD7FF)
                            || (c >= 0xE000 && c <= 0xFFFD && c != 0xFFFE)
                            || (c >= 0x10000 && c <= 0x10FFFF);
            clean.appendCodePoint(xmlChar ? c : ' ');
        }
        String line = WHITESPACE.matcher(clean).replaceAll(" ").trim();
        if (line.length() > MAX_COMMENT_CHARS) line = line.substring(0, MAX_COMMENT_CHARS) + "…";
        return DOUBLE_DASH.matcher(line).replaceAll("- ");
    }

    private static int headerOffset(String document) {
        if (!document.startsWith("<?xml")) return 0;
        int end = document.indexOf("?>");
        return end < 0 ? 0 : end + 2;
    }

    private static int lineStart(String text, int offset) {
        for (int i = offset - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') return i + 1;
        }
        return 0;
    }

    /** An element: where its start tag begins, where its end tag ends, and its positional path. */
    private static final class Node {
        final String path;
        final Node parent;
        final Map<String, Integer> childCounts = new HashMap<>();
        int start;
        int end;

        Node(String path, Node parent) {
            this.path = path;
            this.parent = parent;
        }
    }

    /** Every element of a document, found with the parser's own line and column numbers. */
    private static final class Index extends DefaultHandler {
        private final String text;
        private final int[] lineStarts;
        private final List<Node> nodes = new ArrayList<>();
        private final Map<String, Node> byPath = new HashMap<>();
        private final Map<String, Integer> rootCounts = new HashMap<>();
        private final ArrayList<Node> open = new ArrayList<>();
        private Locator locator;

        private Index(String text) {
            this.text = text;
            var starts = new ArrayList<Integer>();
            starts.add(0);
            int i = 0;
            while (i < text.length()) {
                char c = text.charAt(i);
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                if (c == '\n' || c == '\r') starts.add(i + 1);
                i++;
            }
            this.lineStarts = starts.stream().mapToInt(Integer::intValue).toArray();
        }

        static Index of(String text)
                throws NotWellFormedException, CdaRenderer.DoctypeNotAllowedException {
            var index = new Index(text);
            if (CdaRenderer.declaresDoctype(new StringReader(text)))
                throw new CdaRenderer.DoctypeNotAllowedException();
            try {
                var factory = SAXParserFactory.newInstance();
                factory.setNamespaceAware(true);
                factory.setXIncludeAware(false);
                factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                factory.newSAXParser().parse(new InputSource(new StringReader(text)), index);
            } catch (SAXParseException e) {
                throw new NotWellFormedException(e.getLineNumber(), e.getColumnNumber());
            } catch (SAXException
                    | java.io.IOException
                    | javax.xml.parsers.ParserConfigurationException _) {
                throw new NotWellFormedException(0, 0);
            }
            return index;
        }

        @Override
        public void setDocumentLocator(Locator locator) {
            this.locator = locator;
        }

        /** The offset just after the construct the parser last read. */
        private int offset() {
            int line = Math.clamp(locator.getLineNumber(), 1, lineStarts.length);
            int column = Math.max(1, locator.getColumnNumber());
            return Math.min(text.length(), lineStarts[line - 1] + column - 1);
        }

        @Override
        public void startElement(
                String uri, String local, String qName, org.xml.sax.Attributes atts) {
            Node parent = open.isEmpty() ? null : open.getLast();
            String name = local == null || local.isEmpty() ? qName : local;
            int number =
                    (parent == null ? rootCounts : parent.childCounts).merge(name, 1, Integer::sum);
            var node =
                    new Node(
                            (parent == null ? "" : parent.path) + "/" + name + "[" + number + "]",
                            parent);
            // The parser is now just after the start tag's ">", so its "<" is the last one before
            // that.
            node.start = Math.max(0, text.lastIndexOf('<', offset() - 1));
            nodes.add(node);
            byPath.put(node.path, node);
            open.add(node);
        }

        @Override
        public void endElement(String uri, String local, String qName) {
            open.removeLast().end = offset();
        }

        /**
         * The element a finding points at, or null when it has no usable location. The location
         * field comes first; Gazelle findings have none, so the path in their text is the fallback.
         */
        Node resolve(String location, String description) {
            Node node = resolve(location);
            if (node != null || description == null) return node;
            Matcher reported = REPORTED_PATH.matcher(description);
            return reported.find() ? byXPath(reported.group(1), true) : null;
        }

        private Node resolve(String location) {
            if (location == null) return null;
            String position =
                    location.contains("|")
                            ? location.substring(0, location.indexOf('|'))
                            : location;
            position = position.trim();
            if (position.startsWith("/")) return byXPath(position, false);
            Matcher matcher = POSITION.matcher(position);
            if (!matcher.matches()) return null;
            long line = Long.parseLong(matcher.group(1));
            long column = Long.parseLong(matcher.group(2));
            if (line < 1 || line > lineStarts.length) return null;
            return containing(
                    (int)
                            Math.min(
                                    text.length(),
                                    lineStarts[(int) line - 1] + Math.max(0, column - 1)));
        }

        /** One path step as {@code /name[n]}, or null where the path stops naming elements. */
        private static String normalStep(String step, boolean zeroBased) {
            // A trailing attribute or node test belongs to the element above it.
            if (step.startsWith("@") || step.endsWith(")")) return null;
            Matcher matcher =
                    STEP.matcher(step.contains(":") ? step.substring(step.indexOf(':') + 1) : step);
            if (!matcher.matches()) return null;
            int number = 1;
            if (matcher.group(2) != null)
                number = Integer.parseInt(matcher.group(2)) + (zeroBased ? 1 : 0);
            return "/" + matcher.group(1) + "[" + number + "]";
        }

        /**
         * Resolves a path of local names. Schematron counts from 1 and always writes the index;
         * Gazelle counts from 0 and writes an index only where there are same-named siblings.
         */
        private Node byXPath(String xpath, boolean zeroBased) {
            var steps = new ArrayList<String>();
            for (String step : xpath.substring(1).split("/")) {
                String normal = normalStep(step, zeroBased);
                if (normal == null) break;
                steps.add(normal);
            }
            // The nearest existing ancestor stands in for a path that no longer matches.
            for (int length = steps.size(); length > 0; length--) {
                Node node = byPath.get(String.join("", steps.subList(0, length)));
                if (node != null) return node;
            }
            return null;
        }

        /**
         * The innermost element whose tags enclose the offset: after its "<", up to its last ">".
         */
        private Node containing(int offset) {
            int low = 0;
            int high = nodes.size() - 1;
            Node candidate = null;
            while (low <= high) {
                int middle = (low + high) >>> 1;
                if (nodes.get(middle).start < offset) {
                    candidate = nodes.get(middle);
                    low = middle + 1;
                } else {
                    high = middle - 1;
                }
            }
            while (candidate != null && candidate.end < offset) candidate = candidate.parent;
            return candidate;
        }
    }
}
