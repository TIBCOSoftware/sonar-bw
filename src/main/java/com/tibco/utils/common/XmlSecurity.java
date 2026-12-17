/*
* Copyright © 2023 - 2024. Cloud Software Group, Inc.
* This file is subject to the license terms contained
* in the license file that is distributed with this file.
*/
package com.tibco.utils.common;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.net.URI;
import java.nio.file.Path;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerFactory;
import javax.xml.validation.SchemaFactory;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathFactory;
import javax.xml.xpath.XPathFactoryConfigurationException;
import org.w3c.dom.ls.LSInput;
import org.w3c.dom.ls.LSResourceResolver;
import org.xml.sax.SAXException;
import org.xml.sax.SAXNotRecognizedException;
import org.xml.sax.SAXNotSupportedException;

/**
 * Single place where XML parsers are created and hardened against XXE (CWE-611), SSRF and entity expansion attacks.
 *
 * The plugin analyses source code that can come from untrusted contributors (e.g. pull requests), so every XML
 * parser must use the factories in this class instead of calling {@code XxxFactory.newInstance()} directly.
 * BusinessWorks artifacts never declare a DOCTYPE, so DOCTYPE declarations are rejected altogether.
 */
public final class XmlSecurity {

    static final String FEATURE_DISALLOW_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl";
    static final String FEATURE_EXTERNAL_GENERAL_ENTITIES = "http://xml.org/sax/features/external-general-entities";
    static final String FEATURE_EXTERNAL_PARAMETER_ENTITIES = "http://xml.org/sax/features/external-parameter-entities";
    static final String FEATURE_LOAD_EXTERNAL_DTD = "http://apache.org/xml/features/nonvalidating/load-external-dtd";
    static final String PROPERTY_ACCESS_EXTERNAL_DTD = XMLConstants.ACCESS_EXTERNAL_DTD;
    static final String PROPERTY_ACCESS_EXTERNAL_SCHEMA = XMLConstants.ACCESS_EXTERNAL_SCHEMA;
    static final String PROPERTY_ACCESS_EXTERNAL_STYLESHEET = XMLConstants.ACCESS_EXTERNAL_STYLESHEET;

    private XmlSecurity() {
    }

    /**
     * New hardened {@link DocumentBuilderFactory} backed by the JDK implementation.
     */
    public static DocumentBuilderFactory newDocumentBuilderFactory(boolean namespaceAware) {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setNamespaceAware(namespaceAware);
        try {
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature(FEATURE_DISALLOW_DOCTYPE, true);
            factory.setFeature(FEATURE_EXTERNAL_GENERAL_ENTITIES, false);
            factory.setFeature(FEATURE_EXTERNAL_PARAMETER_ENTITIES, false);
            factory.setFeature(FEATURE_LOAD_EXTERNAL_DTD, false);
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("Unable to harden DocumentBuilderFactory against XXE", e);
        }
        factory.setAttribute(PROPERTY_ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(PROPERTY_ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        return factory;
    }

    /**
     * New hardened {@link SAXParserFactory} backed by the JDK implementation.
     */
    public static SAXParserFactory newSAXParserFactory(boolean namespaceAware) {
        SAXParserFactory factory = SAXParserFactory.newDefaultInstance();
        factory.setNamespaceAware(namespaceAware);
        harden(factory);
        return factory;
    }

    /**
     * Hardens any {@link SAXParserFactory} implementation (JDK or Apache Xerces).
     */
    public static SAXParserFactory harden(SAXParserFactory factory) {
        try {
            factory.setValidating(false);
            factory.setXIncludeAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature(FEATURE_DISALLOW_DOCTYPE, true);
            factory.setFeature(FEATURE_EXTERNAL_GENERAL_ENTITIES, false);
            factory.setFeature(FEATURE_EXTERNAL_PARAMETER_ENTITIES, false);
            factory.setFeature(FEATURE_LOAD_EXTERNAL_DTD, false);
        } catch (ParserConfigurationException | SAXNotRecognizedException | SAXNotSupportedException e) {
            throw new IllegalStateException("Unable to harden SAXParserFactory against XXE", e);
        }
        return factory;
    }

    /**
     * New hardened {@link TransformerFactory}: no external DTDs or stylesheets are fetched.
     */
    public static TransformerFactory newTransformerFactory() {
        TransformerFactory factory = TransformerFactory.newDefaultInstance();
        try {
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        } catch (TransformerConfigurationException e) {
            throw new IllegalStateException("Unable to harden TransformerFactory against XXE", e);
        }
        factory.setAttribute(PROPERTY_ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(PROPERTY_ACCESS_EXTERNAL_STYLESHEET, "");
        return factory;
    }

    /**
     * New {@link XPath} evaluator with secure processing enabled (no extension functions, processing limits).
     */
    public static XPath newXPath() {
        XPathFactory factory = XPathFactory.newDefaultInstance();
        try {
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        } catch (XPathFactoryConfigurationException e) {
            throw new IllegalStateException("Unable to enable secure processing on XPathFactory", e);
        }
        return factory.newXPath();
    }

    /**
     * New hardened W3C XML Schema {@link SchemaFactory}.
     *
     * DTDs are never loaded. {@code xs:import}/{@code xs:include}/{@code xs:redefine} are only resolved when they
     * point to a local file inside {@code baseDir} (the analysed project); anything else (http, https, ftp, jar, or
     * files outside the project) is rejected, which prevents SSRF and arbitrary file reads.
     *
     * @param baseDir project root that imported schemas must live in; when {@code null} no import is resolved.
     */
    public static SchemaFactory newSchemaFactory(File baseDir) {
        SchemaFactory factory = SchemaFactory.newDefaultInstance();
        try {
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setProperty(PROPERTY_ACCESS_EXTERNAL_DTD, "");
            factory.setProperty(PROPERTY_ACCESS_EXTERNAL_SCHEMA, "");
        } catch (SAXException e) {
            throw new IllegalStateException("Unable to harden SchemaFactory against XXE", e);
        }
        factory.setResourceResolver(new ProjectScopedResourceResolver(baseDir));
        return factory;
    }

    /**
     * Resolves schema imports only from local files located inside the project directory.
     */
    static final class ProjectScopedResourceResolver implements LSResourceResolver {

        private final Path root;

        ProjectScopedResourceResolver(File baseDir) {
            this.root = baseDir == null ? null : baseDir.toPath().toAbsolutePath().normalize();
        }

        @Override
        public LSInput resolveResource(String type, String namespaceURI, String publicId, String systemId, String baseURI) {
            Path target = resolveInsideRoot(systemId, baseURI);
            if (target == null) {
                // Returning a resource without content makes the import fail with a parse error
                // instead of letting the parser fetch the location by itself.
                return new BlockedInput(publicId, systemId, baseURI);
            }
            try {
                return new LocalFileInput(publicId, target.toUri().toString(), baseURI, new FileInputStream(target.toFile()));
            } catch (IOException e) {
                return new BlockedInput(publicId, systemId, baseURI);
            }
        }

        Path resolveInsideRoot(String systemId, String baseURI) {
            if (root == null || systemId == null) {
                return null;
            }
            try {
                URI uri = baseURI != null ? URI.create(baseURI).resolve(systemId) : URI.create(systemId);
                if (!"file".equals(uri.getScheme())) {
                    return null;
                }
                Path path = Path.of(uri).toAbsolutePath().normalize();
                if (!path.startsWith(root) || !path.toFile().isFile()) {
                    return null;
                }
                return path.toRealPath().startsWith(root.toRealPath()) ? path : null;
            } catch (IllegalArgumentException | IOException | SecurityException e) {
                return null;
            }
        }
    }

    private static class BlockedInput implements LSInput {
        private final String publicId;
        private final String systemId;
        private final String baseURI;

        BlockedInput(String publicId, String systemId, String baseURI) {
            this.publicId = publicId;
            this.systemId = systemId;
            this.baseURI = baseURI;
        }

        @Override public Reader getCharacterStream() { return null; }
        @Override public void setCharacterStream(Reader characterStream) { /* immutable */ }
        @Override public InputStream getByteStream() { return InputStream.nullInputStream(); }
        @Override public void setByteStream(InputStream byteStream) { /* immutable */ }
        @Override public String getStringData() { return null; }
        @Override public void setStringData(String stringData) { /* immutable */ }
        @Override public String getSystemId() { return systemId; }
        @Override public void setSystemId(String systemId) { /* immutable */ }
        @Override public String getPublicId() { return publicId; }
        @Override public void setPublicId(String publicId) { /* immutable */ }
        @Override public String getBaseURI() { return baseURI; }
        @Override public void setBaseURI(String baseURI) { /* immutable */ }
        @Override public String getEncoding() { return null; }
        @Override public void setEncoding(String encoding) { /* immutable */ }
        @Override public boolean getCertifiedText() { return false; }
        @Override public void setCertifiedText(boolean certifiedText) { /* immutable */ }
    }

    private static final class LocalFileInput extends BlockedInput {
        private final InputStream stream;

        LocalFileInput(String publicId, String systemId, String baseURI, InputStream stream) {
            super(publicId, systemId, baseURI);
            this.stream = stream;
        }

        @Override public InputStream getByteStream() { return stream; }
    }
}
