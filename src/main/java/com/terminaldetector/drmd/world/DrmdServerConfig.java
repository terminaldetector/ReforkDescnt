package com.terminaldetector.drmd.world;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Server physics defaults. Saved dimension types own world generation.
 * Older keys remain parseable for diagnostics but are never written or applied. */
public final class DrmdServerConfig {
    private static final String FILE = DescentMod.MOD_ID + "-server.properties";
    public static com.terminaldetector.drmd.physics.PhysicsProfile physicsProfile =
            com.terminaldetector.drmd.physics.PhysicsProfile.EXPANDED;
    public static int rubbleBudget = 4;
    private static boolean loaded;

    private DrmdServerConfig() {}

    public static void load() {
        if (loaded) return;
        loaded = true;
        // Retired generators must already be inactive during initial spawn generation.
        applyFeatures(FeatureSettings.disabled());
        Path path = PlatformLoader.getInstance().getConfigDir().resolve(FILE);
        Properties props = new Properties();
        if (!Files.exists(path)) {
            props.setProperty("physicsProfile", physicsProfile.name());
            props.setProperty("rubbleBudget", String.valueOf(rubbleBudget));
            writeFile(path, props);
            return;
        }
        try (var in = Files.newInputStream(path)) {
            props.load(in);
        } catch (IOException | IllegalArgumentException e) {
            DescentMod.LOGGER.warn("Could not read {}: {}", FILE, e.toString());
            return;
        }
        physicsProfile = com.terminaldetector.drmd.physics.PhysicsProfile.parse(props.getProperty("physicsProfile"));
        rubbleBudget = parseRubbleBudget(props);
    }

    // Read-only compatibility with archived configuration files.
    public enum WorldKind { STOCK, PSYCHEDELIC, INFINITE_MEGACITY }
    public enum WorldModLevel { ADVANCED, VANILLA }

    record FeatureSettings(boolean netherBand, boolean endBand, boolean klondikeIslands,
                           boolean orbitJunk, boolean macroWorldgen, boolean surfaceDistricts) {
        static FeatureSettings disabled() {
            return new FeatureSettings(false, false, false, false, false, false);
        }
    }

	static FeatureSettings parseFeatureSettings(Properties props, FeatureSettings fallback) {
		return new FeatureSettings(
				parseBool(props, "netherBand", fallback.netherBand()),
				parseBool(props, "endBand", fallback.endBand()),
				parseBool(props, "klondikeIslands", fallback.klondikeIslands()),
				parseBool(props, "orbitJunk", fallback.orbitJunk()),
				parseBool(props, "macroWorldgen", fallback.macroWorldgen()),
				parseBool(props, "surfaceDistricts", fallback.surfaceDistricts()));
	}

	static FeatureSettings effectiveFeaturesFor(FeatureSettings configured, boolean advancedColumn) {
		return FeatureSettings.disabled(); // Legacy automatic generation retired; configured keys remain readable.
	}

	private static void applyFeatures(FeatureSettings settings) {
		WorldFeatures.NETHER_BAND = settings.netherBand();
		WorldFeatures.END_BAND = settings.endBand();
		WorldFeatures.KLONDIKE_ISLANDS = settings.klondikeIslands();
		WorldFeatures.ORBIT_JUNK = settings.orbitJunk();
		WorldFeatures.MACRO_WORLDGEN = settings.macroWorldgen();
		WorldFeatures.SURFACE_DISTRICTS = settings.surfaceDistricts();
	}

	private static boolean parseBool(Properties props, String key, boolean fallback) {
		String v = props.getProperty(key);
		return v == null ? fallback : Boolean.parseBoolean(v);
	}

	static int parseRubbleBudget(Properties props) {
		try {
			return Math.clamp(Integer.parseInt(props.getProperty("rubbleBudget", "4").trim()), 0, 32);
		} catch (NumberFormatException ignored) {
			return 4;
		}
	}

	static boolean parseCubicSnapshots(Properties props, boolean legacyJvmFallback) {
		return parseBool(props, "cubicSnapshots", legacyJvmFallback);
	}

	/** {@code WorldKind.valueOf} without throwing on a stale/typo'd value from a hand-edited file. */
	static WorldKind parseKind(String raw, WorldKind fallback) {
		try {
			return WorldKind.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
		} catch (IllegalArgumentException e) {
			DescentMod.LOGGER.warn("Unknown worldKind '{}' in {}, defaulting to {}", raw, FILE, fallback);
			return fallback;
		}
	}

	/** {@code WorldModLevel.valueOf} without throwing on a stale/typo'd/missing value. */
	static WorldModLevel parseModLevel(String raw, WorldModLevel fallback) {
		if (raw == null) return fallback;
		try {
			return WorldModLevel.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
		} catch (IllegalArgumentException e) {
			DescentMod.LOGGER.warn("Unknown worldModLevel '{}' in {}, defaulting to {}", raw, FILE, fallback);
			return fallback;
		}
	}

	private static void writeFile(Path path, Properties props) {
		try {
			Files.createDirectories(path.getParent());
			try (var out = Files.newOutputStream(path)) {
				props.store(out, "Ungravity physics defaults. World generation is selected in Create World.");
			}
		} catch (IOException e) {
			DescentMod.LOGGER.warn("Could not write {}: {}", FILE, e.toString());
		}
	}

}
