package com.terminaldetector.drmd.client.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;

class SolUpdatesTest {
    private static final String SERIES = "1.1.36-stage-b.12.13-";
    private static final String INSTALLED = SERIES + "neoforge.83";
    private static final String NEXT = SERIES + "neoforge.84";

    private static String release(String version) {
        return """
                {"tag_name":"v%s","draft":false,"prerelease":false,
                 "assets":[{"state":"uploaded","name":"drmd-6dof-%s.jar","size":12345,"digest":"sha256:%s"}]}
                """.formatted(version, version, "a".repeat(64));
    }

    @Test void matchesTagAndLoaderAndOrdersBuildNumbersNumerically() throws Exception {
        String feed = "[" + String.join(",", release(SERIES + "forge.102"), release(SERIES + "neoforge.99"),
                release(SERIES + "neoforge.100"), release(NEXT), release(INSTALLED)) + "]";
        assertEquals(SERIES + "neoforge.100", SolUpdates.select(INSTALLED, feed).orElseThrow().version());
        assertTrue(SolUpdates.select(SERIES + "neoforge.100", feed).isEmpty());
        assertTrue(SolUpdates.select(INSTALLED, "[" + release(NEXT).replace("v" + NEXT, "v" + INSTALLED) + "]").isEmpty());
    }

    @Test void ignoresDraftsPreviewsAndDiagnosticUploads() throws Exception {
        String feed = "[" + String.join(",", release(NEXT).replace("\"draft\":false", "\"draft\":true"),
                release(NEXT).replace("\"prerelease\":false", "\"prerelease\":true"),
                release(NEXT).replace("v" + NEXT, "recovery-inspection-123"),
                release(NEXT).replace("drmd-6dof-", "../drmd-6dof-")) + "]";
        assertTrue(SolUpdates.select(INSTALLED, feed).isEmpty());
        assertThrows(IOException.class, () -> SolUpdates.select(INSTALLED, "[" + release(NEXT).replace("sha256:", "") + "]"));
        assertThrows(IllegalArgumentException.class, () -> new SolUpdates.Release(NEXT, "a".repeat(64), 40_000_000));
    }

    @Test void followsOnlyGithubAssetHostsOverHttps() {
        assertTrue(SolUpdates.allowedRedirect(URI.create("https://release-assets.githubusercontent.com/d?sig=abc")));
        for (String bad : new String[]{"http://objects.githubusercontent.com/a", "https://example.org",
                "https://objects.githubusercontent.com.example.org/a", "https://user@objects.githubusercontent.com/a",
                "https://objects.githubusercontent.com:80/a", "file:///tmp/file"})
            assertFalse(SolUpdates.allowedRedirect(URI.create(bad)), bad);
    }

    @Test void verifiesActualModAndGameVersionAsWellAsItsHash(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("test.jar");
        var manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        manifest.getMainAttributes().putValue("Implementation-Version", NEXT);
        try (var jar = new JarOutputStream(Files.newOutputStream(file), manifest)) {
            jar.putNextEntry(new JarEntry("com/terminaldetector/drmd/DescentMod.class"));
            jar.putNextEntry(new JarEntry("META-INF/neoforge.mods.toml"));
            jar.write("modId=\"drmd\"\nmodId=\"minecraft\"\nversionRange=\"[1.21.1,1.21.2)\"\nmodId=\"neoforge\"".getBytes());
        }
        var hash = SolInstaller.digest(file);
        SolUpdates.verify(file, new SolUpdates.Release(NEXT, hash, Files.size(file)));
        assertThrows(IOException.class, () -> SolUpdates.verify(file, new SolUpdates.Release(NEXT, "0".repeat(64), Files.size(file))));
        assertThrows(IOException.class, () -> SolUpdates.verify(file, new SolUpdates.Release(INSTALLED, hash, Files.size(file))));
        assertThrows(IOException.class, () -> SolUpdates.verify(file, new SolUpdates.Release(SERIES + "forge.84", hash, Files.size(file))));
    }
}
