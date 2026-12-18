package com.tibco.utils.common;

import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.Test;

/**
 * Architecture rule: XML parsers, schema/XPath/XSLT factories must only be created through {@link XmlSecurity}.
 *
 * Static analysis (Find Security Bugs) cannot follow a hardened factory across methods, so this rule guarantees that
 * no new unprotected XML entry point is introduced anywhere in the plugin. If this test fails, use the equivalent
 * factory method from {@code XmlSecurity} instead of instantiating the JAXP factory directly.
 */
public class XmlParserFactoryGuardTest {

    private static final Path SOURCES = Paths.get("src", "main", "java");

    private static final Pattern FORBIDDEN = Pattern.compile(
            "\\b(DocumentBuilderFactory|SAXParserFactory|SchemaFactory|TransformerFactory|SAXTransformerFactory"
                    + "|XMLInputFactory|XPathFactory)\\s*\\.\\s*new(Default)?Instance\\s*\\("
                    + "|\\bnew\\s+(SAXParserFactoryImpl|DocumentBuilderFactoryImpl|TransformerFactoryImpl|SAXBuilder|SAXReader)\\s*\\("
                    + "|\\bXMLReaderFactory\\s*\\.\\s*createXMLReader\\s*\\(");

    /** Files allowed to create factories, and why. */
    private static final Map<String, String> ALLOWED = Map.of(
            "com/tibco/utils/common/XmlSecurity.java", "central hardened factory",
            "com/tibco/utils/common/AbstractParser.java", "Xerces SAXParserFactoryImpl hardened with XmlSecurity.harden()");

    @Test
    public void xmlFactoriesAreOnlyCreatedThroughXmlSecurity() throws IOException {
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String relative = SOURCES.relativize(file).toString().replace('\\', '/');
                if (ALLOWED.containsKey(relative)) {
                    continue;
                }
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i).replaceAll("//.*$", "");
                    Matcher m = FORBIDDEN.matcher(line);
                    if (m.find()) {
                        violations.add(relative + ":" + (i + 1) + " -> " + m.group().trim());
                    }
                }
            }
        }
        assertTrue("XML factories must be created through com.tibco.utils.common.XmlSecurity (XXE protection):\n  "
                + String.join("\n  ", violations), violations.isEmpty());
    }
}
