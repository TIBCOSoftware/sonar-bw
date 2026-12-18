package com.tibco.utils.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import com.tibco.sonar.plugins.bw6.check.project.XSDValidationCheck;
import com.tibco.utils.bw5.helper.GvHelper;
import com.tibco.utils.common.helper.XmlHelper;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.sonar.api.batch.fs.InputFile;
import org.w3c.dom.Document;

/**
 * Regression tests for XXE (CWE-611) / SSRF in every XML entry point of the plugin.
 */
public class XmlSecurityTest {

    private static final String SECRET = "TOP_SECRET_FROM_CI_AGENT";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File secretFile;
    private HttpServer server;
    private final AtomicInteger httpHits = new AtomicInteger();
    private String serverUrl;

    @Before
    public void setUp() throws IOException {
        secretFile = tmp.newFile("secret.txt");
        Files.write(secretFile.toPath(), SECRET.getBytes(StandardCharsets.UTF_8));

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            httpHits.incrementAndGet();
            byte[] body = "<!ENTITY % x \"\">".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        serverUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    @After
    public void tearDown() {
        server.stop(0);
    }

    private String fileEntityPayload() {
        return "<?xml version=\"1.0\"?>\n"
                + "<!DOCTYPE bpws:process [<!ENTITY xxe SYSTEM \"" + secretFile.toURI() + "\">]>\n"
                + "<bpws:process xmlns:bpws=\"http://docs.oasis-open.org/wsbpel/2.0/process/executable\">"
                + "<bpws:documentation>&xxe;</bpws:documentation></bpws:process>";
    }

    private String httpEntityPayload() {
        return "<?xml version=\"1.0\"?>\n"
                + "<!DOCTYPE root [<!ENTITY % remote SYSTEM \"" + serverUrl + "evil.dtd\"> %remote;]>\n"
                + "<root/>";
    }

    private static InputStream stream(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean contains(Document doc, String text) {
        return doc != null && doc.getDocumentElement() != null
                && doc.getDocumentElement().getTextContent().contains(text);
    }

    // ---------------------------------------------------------------- XmlHelper.getDocument (BW6 model)

    @Test
    public void getDocumentDoesNotResolveExternalFileEntities() {
        Document doc = XmlHelper.getDocument(stream(fileEntityPayload()));
        assertFalse("External entity was resolved", contains(doc, SECRET));
    }

    @Test
    public void getDocumentDoesNotFetchRemoteDtd() {
        XmlHelper.getDocument(stream(httpEntityPayload()));
        assertEquals("Parser performed an outbound HTTP request (SSRF)", 0, httpHits.get());
    }

    @Test
    public void getDocumentStillParsesRegularBwFiles() {
        Document doc = XmlHelper.getDocument(stream("<?xml version=\"1.0\"?>\n<root>\n  <child a=\"1\">text</child>\n</root>"));
        assertNotNull(doc);
        assertEquals("text", doc.getDocumentElement().getTextContent().trim());
        // line tracking added by the SAX handler is preserved
        assertEquals("3", ((org.w3c.dom.Element) doc.getElementsByTagName("child").item(0)).getAttribute("lineNumber"));
    }

    // ---------------------------------------------------------------- XmlHelper.isXML (custom XPath checks)

    @Test
    public void isXmlRejectsXxePayloads() {
        assertFalse(XmlHelper.isXML(fileEntityPayload()));
        assertFalse(XmlHelper.isXML(httpEntityPayload()));
        assertEquals(0, httpHits.get());
    }

    @Test
    public void isXmlAcceptsRegularXml() {
        assertTrue(XmlHelper.isXML("<a xmlns=\"urn:x\"><b/></a>"));
        assertFalse(XmlHelper.isXML("not xml"));
    }

    // ---------------------------------------------------------------- SaxParser / AbstractParser (BW5 metrics)

    @Test
    public void saxParserDoesNotResolveExternalEntities() {
        Document doc = new SaxParser().parseDocument(stream(fileEntityPayload()), true);
        assertFalse(contains(doc, SECRET));
        new SaxParser().parseDocument(stream(httpEntityPayload()), true);
        assertEquals(0, httpHits.get());
    }

    @Test
    public void saxParserParsesSubstvarAndGlobalVariablesAreCounted() throws IOException {
        File substvar = new File("src/test/resources/bw/bw5/SonarSamples/defaultVars/defaultVars.substvar");
        try (InputStream in = new FileInputStream(substvar)) {
            Document doc = new SaxParser().parseDocument(in, true);
            assertNotNull("SaxParser.parseDocument must return a document", doc);
            assertEquals(Integer.valueOf(3), Integer.valueOf(SaxParser.getLineNumber(doc.getElementsByTagName("globalVariables").item(0))));
            assertTrue(GvHelper.countGV(doc) > 0);
        }
    }

    // ---------------------------------------------------------------- XSDValidationCheck (SchemaFactory)

    private InputFile inputFile(File file) throws IOException {
        InputFile inputFile = mock(InputFile.class);
        when(inputFile.inputStream()).thenAnswer(i -> new FileInputStream(file));
        when(inputFile.uri()).thenReturn(file.toURI());
        when(inputFile.filename()).thenReturn(file.getName());
        return inputFile;
    }

    private File writeSchema(File dir, String name, String body) throws IOException {
        Path path = dir.toPath().resolve(name);
        Files.write(path, ("<?xml version=\"1.0\"?>\n" + body).getBytes(StandardCharsets.UTF_8));
        return path.toFile();
    }

    @Test
    public void schemaValidationDoesNotFetchRemoteImports() throws IOException {
        File project = tmp.newFolder("project-remote");
        File xsd = writeSchema(project, "remote.xsd",
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">"
                        + "<xs:import namespace=\"urn:evil\" schemaLocation=\"" + serverUrl + "evil.xsd\"/>"
                        + "<xs:element name=\"a\" type=\"xs:string\"/></xs:schema>");
        XSDValidationCheck.loadSchema(inputFile(xsd), project);
        assertEquals("Schema import performed an outbound HTTP request (SSRF)", 0, httpHits.get());
    }

    @Test
    public void schemaValidationDoesNotLoadDtds() throws IOException {
        File project = tmp.newFolder("project-dtd");
        File xsd = writeSchema(project, "dtd.xsd",
                "<!DOCTYPE xs:schema [<!ENTITY % r SYSTEM \"" + serverUrl + "XMLSchema.dtd\"> %r;]>"
                        + "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"><xs:element name=\"a\" type=\"xs:string\"/></xs:schema>");
        XSDValidationCheck.loadSchema(inputFile(xsd), project);
        assertEquals(0, httpHits.get());
    }

    @Test
    public void schemaValidationDoesNotReadFilesOutsideTheProject() throws IOException {
        File project = tmp.newFolder("project-outside");
        // A perfectly valid schema, but located outside the analysed project
        File outside = writeSchema(tmp.newFolder("elsewhere"), "types.xsd",
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" targetNamespace=\"urn:types\">"
                        + "<xs:simpleType name=\"code\"><xs:restriction base=\"xs:string\"/></xs:simpleType></xs:schema>");
        File xsd = writeSchema(project, "outside.xsd",
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xmlns:t=\"urn:types\">"
                        + "<xs:import namespace=\"urn:types\" schemaLocation=\"" + outside.toURI() + "\"/>"
                        + "<xs:element name=\"a\" type=\"t:code\"/></xs:schema>");
        assertNotNull("Importing a file outside the project must not be resolved",
                XSDValidationCheck.loadSchema(inputFile(xsd), project));

        File include = writeSchema(project, "include.xsd",
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">"
                        + "<xs:include schemaLocation=\"" + secretFile.toURI() + "\"/>"
                        + "<xs:element name=\"a\" type=\"xs:string\"/></xs:schema>");
        String error = XSDValidationCheck.loadSchema(inputFile(include), project);
        assertTrue(error == null || !error.contains(SECRET));
    }

    @Test
    public void schemaValidationResolvesImportsInsideTheProject() throws IOException {
        File project = tmp.newFolder("project-ok");
        File schemas = new File(project, "Schemas");
        assertTrue(schemas.mkdirs());
        writeSchema(schemas, "types.xsd",
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" targetNamespace=\"urn:types\">"
                        + "<xs:simpleType name=\"code\"><xs:restriction base=\"xs:string\"/></xs:simpleType></xs:schema>");
        File main = writeSchema(schemas, "main.xsd",
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xmlns:t=\"urn:types\">"
                        + "<xs:import namespace=\"urn:types\" schemaLocation=\"types.xsd\"/>"
                        + "<xs:element name=\"a\" type=\"t:code\"/></xs:schema>");
        assertNull(XSDValidationCheck.loadSchema(inputFile(main), project));
    }

    @Test
    public void schemaValidationStillReportsInvalidSchemas() throws IOException {
        File project = tmp.newFolder("project-invalid");
        File xsd = writeSchema(project, "invalid.xsd",
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"><xs:element name=\"a\" type=\"xs:doesNotExist\"/></xs:schema>");
        assertNotNull(XSDValidationCheck.loadSchema(inputFile(xsd), project));
    }
}
