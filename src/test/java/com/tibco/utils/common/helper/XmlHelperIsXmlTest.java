/*
* Copyright © 2023 - 2026. Cloud Software Group, Inc.
* This file is subject to the license terms contained
* in the license file that is distributed with this file.
*/
package com.tibco.utils.common.helper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

/**
 * {@link XmlHelper#isXML(String)} is called on every file of a BW6 project; probing a
 * non-XML file (MANIFEST.MF, properties...) must not print Xerces "[Fatal Error]" lines,
 * which the scanner reports as ERROR.
 */
public class XmlHelperIsXmlTest {

    @Test
    public void detectsXml() {
        assertTrue(XmlHelper.isXML("<?xml version=\"1.0\"?><a><b/></a>"));
    }

    @Test
    public void nonXmlReturnsFalseWithoutWritingToStderr() {
        PrintStream original = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true));
        try {
            assertFalse(XmlHelper.isXML("Manifest-Version: 1.0\nBundle-Name: Sample\n"));
            assertFalse(XmlHelper.isXML("<a><b></a>"));
        } finally {
            System.setErr(original);
        }
        assertEquals("", captured.toString(StandardCharsets.UTF_8));
    }
}
