package com.terminaldetector.ungravity.locator;

import cpw.mods.jarhandling.SecureJar;
import cpw.mods.jarhandling.impl.SimpleJarMetadata;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.fml.loading.moddiscovery.AbstractModProvider;
import net.minecraftforge.fml.loading.moddiscovery.ModFile;
import net.minecraftforge.fml.loading.moddiscovery.ModFileParser;
import net.minecraftforge.forgespi.locating.IModLocator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/** Mount the publisher's unmodified common library alongside our Forge platform services. */
public final class CubicLocator extends AbstractModProvider implements IModLocator {
    private static final String LIBRARY = "bettercubicchunks-neoforge-0.1.1+mc1.21.1.jar";
    private static final String HASH = "75cfdea5ee7316c02eecbe803947a1f53254f4020115282f0c2c2f0fbe21e1ab";
    private static final String SPI = "dev.fallingcloud.bettercubicchunks.platform.";
    private static final String BRIDGE = "com.terminaldetector.drmd.cubic.";

    @Override public String name() { return "ungravity-cubic"; }

    @Override public List<ModFileOrException> scanMods() {
        Path root = FMLPaths.MODSDIR.get().resolve("ungravity");
        Path library = root.resolve(LIBRARY);
        Path bridge = root.resolve("ungravity-cubic-platform.jar");
        try {
            if (!Files.isRegularFile(bridge) || !Files.isRegularFile(library))
                throw new IllegalStateException("Incomplete cubic installation. Expected " + bridge + " and " + library);
            if (Files.size(library) > 1_000_000 || !HASH.equals(HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(library)))))
                throw new IllegalStateException("Unexpected Better Cubic Chunks version or checksum: " + library);
            // Declare the two platform providers explicitly. NeoForge's entrypoints and event bus
            // are not part of the Forge runtime. The library and adapter remain separate on disk.
            var services = List.of(
                    new SecureJar.Provider(SPI + "IPlatformHelper", List.of(BRIDGE + "ForgeCubicPlatform")),
                    new SecureJar.Provider(SPI + "IPlatformNetworking", List.of(BRIDGE + "ForgeCubicNetwork")));
            var jar = SecureJar.from(j -> new SimpleJarMetadata("bettercubicchunks", "0.1.1", j.getPackages(), services),
                    (path, base) -> !path.startsWith("dev/fallingcloud/bettercubicchunks/neoforge/"),
                    library, bridge);
            return List.of(new ModFileOrException(new ModFile(jar, this, ModFileParser::modsTomlParser), null));
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Cannot verify " + library, e);
        }
    }
}
