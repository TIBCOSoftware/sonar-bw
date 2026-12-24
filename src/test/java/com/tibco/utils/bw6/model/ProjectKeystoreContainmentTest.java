package com.tibco.utils.bw6.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Keystores reached through symbolic links, or resolving outside the analysis base directory,
 * must not be loaded (their certificate metadata would otherwise be reported as issues).
 */
public class ProjectKeystoreContainmentTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void writeKeystore(Path target) throws Exception {
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        try (OutputStream os = Files.newOutputStream(target)) {
            ks.store(os, "changeit".toCharArray());
        }
    }

    private Project projectAt(File root) {
        Project project = new Project();
        project.setFile(root);
        project.parseKeystores();
        return project;
    }

    @Test
    public void loadsRegularKeystoreInsideProject() throws Exception {
        File root = tmp.newFolder("project");
        writeKeystore(root.toPath().resolve("inside.jks"));

        assertEquals(1, projectAt(root).getKeystores().size());
    }

    @Test
    public void ignoresSymlinkedKeystorePointingOutside() throws Exception {
        File root = tmp.newFolder("project");
        Path outside = tmp.newFolder("host").toPath().resolve("secret.jks");
        writeKeystore(outside);
        try {
            Files.createSymbolicLink(root.toPath().resolve("link.jks"), outside);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            assumeTrue("symlinks not supported", false);
        }

        assertEquals(0, projectAt(root).getKeystores().size());
    }

    @Test
    public void ignoresKeystoreBehindSymlinkedDirectory() throws Exception {
        File root = tmp.newFolder("project");
        File hostDir = tmp.newFolder("hostdir");
        writeKeystore(hostDir.toPath().resolve("secret.jks"));
        try {
            Files.createSymbolicLink(root.toPath().resolve("linkdir"), hostDir.toPath());
        } catch (UnsupportedOperationException | java.io.IOException e) {
            assumeTrue("symlinks not supported", false);
        }

        assertEquals(0, projectAt(root).getKeystores().size());
    }

    @Test
    public void ignoresSymlinkedKeystorePointingInsideProject() throws Exception {
        File root = tmp.newFolder("project");
        Path real = root.toPath().resolve("real.jks");
        writeKeystore(real);
        try {
            Files.createSymbolicLink(root.toPath().resolve("alias.jks"), real);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            assumeTrue("symlinks not supported", false);
        }

        // Only the real file is loaded; the link is skipped.
        assertEquals(1, projectAt(root).getKeystores().size());
    }
}
