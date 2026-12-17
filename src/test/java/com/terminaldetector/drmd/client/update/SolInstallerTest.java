package com.terminaldetector.drmd.client.update;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;

class SolInstallerTest {
    private static final String PREFIX = "drmd-6dof-1.1.36-stage-b.12.13-";
    private Path root, old, next, target;
    private String previous, expected;

    @BeforeEach void prepare(@TempDir Path dir) throws Exception {
        root = dir.toRealPath();
        old = Files.createDirectory(root.resolve("mods")).resolve(PREFIX + "neoforge.83.jar");
        next = Files.createDirectory(root.resolve("ungravity-updates")).resolve(PREFIX + "neoforge.84.jar");
        target = old.resolveSibling(next.getFileName());
        previous = fixture(old, 83);
        expected = fixture(next, 84);
    }

    public static final class StubClient {
        public static void main(String[] args) throws Exception {
            Path old = Path.of(args[1]);
            Path staged = Path.of(args[2]);
            SolInstaller.schedule(Path.of(args[0]), old, staged, args[3]);
            if (!Files.exists(old) || !Files.exists(staged) || Files.exists(old.resolveSibling(staged.getFileName())))
                throw new IOException("Installer replaced a running JAR");
        }
    }

    @Test void isolatedInstallerWaitsForTheGameToExit() throws Exception {
        Path executable = Path.of(System.getProperty("java.home"), "bin", "java");
        if (!Files.isExecutable(executable)) executable = executable.resolveSibling("java.exe");
        String cp = Path.of(StubClient.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                + java.io.File.pathSeparator
                + Path.of(SolInstaller.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path log = root.resolve("test-client.log");
        var client = new ProcessBuilder(executable.toString(), "-cp", cp, StubClient.class.getName(),
                root.toString(), old.toString(), next.toString(), expected)
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(client.waitFor(12, TimeUnit.SECONDS));
            assertEquals(0, client.exitValue(), Files.readString(log));
        } finally {
            if (client.isAlive()) client.destroyForcibly();
        }
        try (var jobs = Files.newDirectoryStream(next.getParent(), "install-*")) {
            Path job = jobs.iterator().next();
            assertTrue(Files.isRegularFile(job.resolve("ready")));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            while (!Files.exists(target) && System.nanoTime() < deadline) Thread.sleep(50);
            assertTrue(Files.exists(target), Files.readString(job.resolve("install.log")));
        }
        assertEquals(expected, hash(target));
        assertFalse(Files.exists(old));
    }

    @Test void installsOneJarAndPreservesBackupAndOtherMods() throws Exception {
        Path create = Files.writeString(old.resolveSibling("create.jar"), "unrelated");
        SolInstaller.install(root, old, next, previous, expected);
        assertEquals(expected, hash(target));
        assertFalse(Files.exists(old));
        assertFalse(Files.exists(next));
        assertEquals("unrelated", Files.readString(create));
        try (var backups = Files.newDirectoryStream(next.getParent(), "backup-*")) {
            assertEquals(previous, hash(backups.iterator().next().resolve(old.getFileName())));
        }
    }

    @Test void changedDownloadAndChangedInstallationNeverReplaceCurrentFile() throws Exception {
        fixture(next, 99);
        assertThrows(IOException.class, () -> SolInstaller.install(root, old, next, previous, expected));
        assertEquals(previous, hash(old));
        expected = hash(next);
        String local = fixture(old, 71);
        assertThrows(IOException.class, () -> SolInstaller.install(root, old, next, previous, expected));
        assertEquals(local, hash(old));
        assertFalse(Files.exists(target));
    }

    @Test void rejectsExistingTargetWrongLoaderDowngradeAndEscapingPaths() throws Exception {
        for (String other : new String[]{"forge.84.jar", "neoforge.80.jar"}) {
            Path rejected = Files.copy(next, next.resolveSibling(PREFIX + other));
            assertThrows(IOException.class, () -> SolInstaller.install(root, old, rejected, previous, expected));
        }
        Path escape = next.getParent().resolve("..").resolve(next.getFileName());
        Files.copy(next, escape);
        assertThrows(IOException.class, () -> SolInstaller.install(root, old, escape, previous, expected));
        Files.writeString(target, "another install");
        assertThrows(IOException.class, () -> SolInstaller.install(root, old, next, previous, expected));
        assertEquals(previous, hash(old));
        assertEquals("another install", Files.readString(target));
    }

    @Test void refusesStagedSymlink() throws Exception {
        Path real = Files.move(next, root.resolve("external.jar"));
        try {
            Files.createSymbolicLink(next, real);
        } catch (UnsupportedOperationException | IOException unsupported) {
            org.junit.jupiter.api.Assumptions.abort("No permission to create test symlinks");
        }
        assertThrows(IOException.class, () -> SolInstaller.install(root, old, next, previous, expected));
        assertEquals(previous, hash(old));
        assertEquals(expected, hash(real));
    }

    private static String hash(Path path) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
    }

    private static String fixture(Path file, int marker) throws Exception {
        var manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        String name = file.getFileName().toString();
        manifest.getMainAttributes().putValue("Implementation-Version", name.substring("drmd-6dof-".length(), name.length() - 4));
        try (var jar = new JarOutputStream(Files.newOutputStream(file), manifest)) {
            jar.putNextEntry(new JarEntry("com/terminaldetector/drmd/DescentMod.class"));
            jar.write(marker);
            jar.closeEntry();
        }
        return hash(file);
    }
}
