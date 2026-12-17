package com.terminaldetector.drmd.client.config;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/**
 * Client-side mod options, reachable from the pause menu.
 *
 * <p>Deliberately a flat properties file rather than a config library: these are a dozen scalars
 * that only the local client reads, and a dependency for that would cost more than it saves.
 * Toggles save immediately; the settings screen also writes on close.
 */
public final class DescentConfig {
    public static volatile ModLanguage language = ModLanguage.AUTO;
    /** Compose optional far terrain and level-sky passes; essential near geometry stays present. */
    public static volatile boolean hybridRender=true;
    public static volatile boolean dynamicLights=true;
    private static final VoxelLimit VOXEL_RANGE = new VoxelLimit("voxelDirectRange", 32, 8, 96);
    private static final VoxelLimit VOXEL_UPLOADS = new VoxelLimit("voxelPageBudget", 64, 1, 256);
    private static final VoxelLimit VOXEL_CACHE = new VoxelLimit("voxelCachePages", 1024, 64, 4096);
    private static final VoxelLimit SMOKE_BUDGET = new VoxelLimit("smokeBudget", 16, 0, 24);
    private static final VoxelLimit SMOKE_RANGE = new VoxelLimit("smokeRange", 256, 32, 384);
    public static volatile int smokeBudget = SMOKE_BUDGET.initial();
    public static volatile int smokeRange = SMOKE_RANGE.initial();
    private static final VoxelLimit DEBRIS_BUDGET = new VoxelLimit("microDebrisBudget", 48, 0, 128);
    private static final VoxelLimit DEBRIS_RANGE = new VoxelLimit("microDebrisRange", 16, 4, 32);
    public static volatile int microDebrisBudget = DEBRIS_BUDGET.initial();
    public static volatile int microDebrisRange = DEBRIS_RANGE.initial();
    /** Existing explicit on/off choices keep their meaning. New profiles defer to the material tag. */
    public enum VoxelMode {
        POLYGONS("false"), AUTO("auto"), ALL("true");

        private final String stored;

        VoxelMode(String stored) { this.stored = stored; }

        static VoxelMode read(Properties props) {
            String value = props.getProperty("voxelDirect", "auto").trim();
            for (var mode : values()) if (value.equalsIgnoreCase(mode.stored)) return mode;
            return POLYGONS;
        }

        public VoxelMode next() {
            return switch (this) {
                case POLYGONS -> AUTO;
                case AUTO -> ALL;
                case ALL -> POLYGONS;
            };
        }
    }
    public static volatile VoxelMode voxelMode = VoxelMode.AUTO;
    public enum CutView {
        MATERIAL, RELIEF, GHOST;

        static CutView read(Properties props) {
            String value = props.getProperty("cutView", "").trim();
            for (CutView view : values()) if (view.name().equalsIgnoreCase(value)) return view;
            return MATERIAL;
        }
    }
    public static volatile CutView cutView = CutView.MATERIAL;
    public static volatile int voxelDirectRange = VOXEL_RANGE.initial();
    public static volatile int voxelPageBudget = VOXEL_UPLOADS.initial();
    public static volatile int voxelCachePages = VOXEL_CACHE.initial();
    /** Optional Cubism planet view. World and shader compatibility never overwrite this preference. */
    public static volatile boolean cubismFarView = true;

    public enum MoonShape {
        ROUND, SQUARE, SKY;
        public MoonShape next() { return switch (this) {
            case ROUND -> SQUARE;
            case SQUARE -> SKY;
            case SKY -> ROUND;
        }; }
        public String key() { return "options.drmd.moon." + name().toLowerCase(java.util.Locale.ROOT); }
        static MoonShape read(Properties props) {
            try { return valueOf(props.getProperty("moonShape","ROUND").trim().toUpperCase(java.util.Locale.ROOT)); }
            catch (IllegalArgumentException ignored) { return ROUND; }
        }
    }
    public static volatile MoonShape moonShape = MoonShape.ROUND;
    /** Use the existing line raster only within a committed expedition. */
    public static volatile boolean subspaceWireframe=false;
    public static volatile boolean subspaceCalm=false;
    /** Optional client presentation; existing/new clients retain full-resolution Native. */
    public static com.terminaldetector.drmd.client.presentation.PresentationProfile presentationProfile = com.terminaldetector.drmd.client.presentation.PresentationProfile.HYBRID_NATIVE;
    public static int ps1SceneHeight = com.terminaldetector.drmd.client.presentation.PresentationOptions.DEFAULT_HEIGHT;
    public static int ps1ColorLevels = com.terminaldetector.drmd.client.presentation.Ps1ColorOptions.DEFAULT_LEVELS;
    public static float ps1DitherStrength = com.terminaldetector.drmd.client.presentation.Ps1ColorOptions.DEFAULT_DITHER;
    /** Independent opt-in geometry settings; only actual low-resolution world bodies use them. */
    public static com.terminaldetector.drmd.client.presentation.Ps1GeometryOptions ps1Geometry = new com.terminaldetector.drmd.client.presentation.Ps1GeometryOptions(0,0);
    /** Independent default-off RGB haze for the PS1 far-world pass. */
    public static com.terminaldetector.drmd.client.presentation.Ps1FarFogOptions ps1FarFog = new com.terminaldetector.drmd.client.presentation.Ps1FarFogOptions(0);
    /** Keep original assets and vanilla frame pacing unless independently selected. */
    public static com.terminaldetector.drmd.client.presentation.Ps1AssetProfile ps1Assets = com.terminaldetector.drmd.client.presentation.Ps1AssetProfile.NATIVE;
    public static com.terminaldetector.drmd.client.presentation.Ps1FramePacingOptions ps1Pacing = new com.terminaldetector.drmd.client.presentation.Ps1FramePacingOptions(0);
    /** Additive client cloud settings; missing old-file fields use the bounded altitude preset. */
    public static volatile com.terminaldetector.drmd.client.cloud.AltitudeCloudPolicy cloudPolicy = new com.terminaldetector.drmd.client.cloud.AltitudeCloudPolicy(true,384,512,4096);
	/** Show the compact 3D panel at the bottom of the first-person view. */
	public static boolean cockpit = true;
	/** Lower panel opacity, 0.2..1.0. */
	public static float cockpitOpacity = 1.0f;
	/** Display instruments on the lower panel. */
	public static boolean cockpitInstruments = true;
	/** Draw the flat telemetry HUD. */
	public static boolean hud = true;
	public static final float HUD_SCALE_MIN = 0.60f, HUD_SCALE_MAX = 1.0f;
	private static final float DEFAULT_HUD_SCALE = 0.75f;
	/** Relative size of flight telemetry, independent of the Minecraft GUI scale. */
	public static float hudScale = DEFAULT_HUD_SCALE;
	/** RGB only. The HUD controls opacity separately from the selected colours. */
	private static final int DEFAULT_PRIMARY = 0xffb25a, DEFAULT_SECONDARY = 0x65e5ff,
			DEFAULT_TEXT = 0xecf6ff, DEFAULT_ALERT = 0xff735f;
	public static int hudPrimary = DEFAULT_PRIMARY, hudSecondary = DEFAULT_SECONDARY,
			hudText = DEFAULT_TEXT, hudAlert = DEFAULT_ALERT;
	/** Blend sky and fog by level band. */
	public static boolean levelSky = true;
	/**
	 * Draw the planet below the End band — the surface map, scaled toward the camera.
	 *
	 * <p>Off means the band looks down on empty sky, as it did before the floor existed.
	 */
	public static boolean planetFloor = true;
	/** Opt in to drawing the extra voxel horizon alongside active DH in a stock Overworld. */
	public static boolean planetFloorWithDistantHorizons = false;
	/**
	 * Draw the Sky UFO hull as an interpolated virtual mesh instead of leaving it invisible while its
	 * real blocks are hidden mid-flight — the escape hatch for this render rewrite's single biggest
	 * live-client-only unknown (does the interpolation actually read as smooth, does the flat-colour
	 * mesh sit acceptably next to real terrain). Off means a materialized, flying UFO simply has no
	 * visible hull at all, same as toggling {@link #planetFloor} off leaves the End band looking at
	 * empty sky.
	 */
	public static boolean skyUfoVirtualHull = true;
	/** Ship roll rate, degrees per second. */
	public static float rollRate = 175f;
	/** Mouse gain for ship attitude, relative to vanilla look. */
	public static float lookGain = 1.0f;
	/** Camera lag / vibration / FOV stretch under thrust. */
	public static boolean cameraShake = true;
	/** Draw the first-person weapon clusters. */
	public static boolean weaponView = true;
	/**
	 * Fall-aftermath view — corkscrew pitch bias toward planet after orbital reactor detonation
	 * so pilots can inspect meteor scars on the surface.
	 */
	public static boolean fallAftermath = false;
	/**
	 * Native see-through mirror reflection (Phase R1a of the portal-rendering plan) — a recursive,
	 * camera-reflected re-render of the world, drawn into an off-screen target and blitted back through
	 * a scissor clipped to the mirror.
	 *
	 * <p>The reflection is clipped to the mirror's screen rectangle, so it appears roughly on the mirror
	 * rather than over the whole view. Roughly, because a rectangle is not the mirror's outline: head-on
	 * the two nearly coincide, at a steep angle the box is bigger than the face and the reflection spills
	 * past its edges. The exact shape needs a custom shader DRMD has no infrastructure for yet, and the
	 * blit also ignores depth, so something standing between you and the mirror will not hide it.
	 *
	 * <p>What to look for: the world seen from behind the mirror, mirrored left-to-right, turning the
	 * right way as you move. Wrong position or orientation points at {@code MirrorReflectionRenderer}'s
	 * matrix reconstruction; a black or unchanged mirror points at the off-screen render itself; a
	 * correct image in the wrong place on screen points at {@code MirrorScreenBounds}.
	 *
	 * <p>Defaults off, unlike every other toggle here, and stays off until deliberately switched on:
	 * this is the first feature in the project where passing CI says nothing about whether it works.
	 * Off means mirrors behave exactly as before (bounce lasers, nothing else).
	 */
	public static boolean mirrorReflection = true;

	/**
	 * Draw the far side of a linked portal on its face, instead of the block's own texture.
	 *
	 * <p>The same machinery as {@link #mirrorReflection} with a different camera move — carried to the
	 * partner rather than reflected — so it shares the same single off-screen target and the same
	 * caveats: a rectangle instead of the portal's exact shape, and no depth in the composite.
	 *
	 * <p>Off by default for the same reason, and worth stating together: with both on, a frame can pay
	 * for four extra world renders. The per-frame caps, not the distance gates, are what bound that.
	 */
	public static boolean portalSeeThrough = true;

	private static final String FILE = DescentMod.MOD_ID + ".properties";
	private static boolean loaded;

	private DescentConfig() {}

	private static Path path() {
		return PlatformLoader.getInstance().getConfigDir().resolve(FILE);
	}

	/** First load at client init — no-op if already loaded. */
	public static void load() {
		if (loaded) return;
		reload();
	}

	/** Always re-read {@code drmd.properties} into the static fields. */
	public static void reload() {
		loaded = true;
		reload(path());
	}

	static void reload(Path configFile) {
		Properties props;
		try {
			props = readProperties(configFile);
		} catch (NoSuchFileException e) {
			language = ModLanguage.AUTO;
			hudScale = DEFAULT_HUD_SCALE;
			readHudColors(new Properties());
			hybridRender = true;
            dynamicLights = true;
			readVoxelOptions(new Properties());
			cubismFarView = true;
            moonShape = MoonShape.ROUND;
            subspaceWireframe=false;
            subspaceCalm=false;
			cloudPolicy = com.terminaldetector.drmd.client.cloud.AltitudeCloudPolicy.read(new Properties());
			return;
		} catch (IOException | IllegalArgumentException e) {
			DescentMod.LOGGER.warn("Could not read {}: {}", FILE, e.toString());
			return;
		}
		hybridRender=com.terminaldetector.drmd.config.ProfileDefaults.hybrid(props);
        dynamicLights=bool(props,"dynamicLights",true);
		language = ModLanguage.read(props.getProperty("language", "auto"));
		readVoxelOptions(props);
		cubismFarView = bool(props, "cubismFarView", true);
        moonShape = MoonShape.read(props);
        subspaceWireframe=bool(props,"subspaceWireframe",false);
        subspaceCalm=bool(props,"subspaceCalm",false);
        var presentation = com.terminaldetector.drmd.client.presentation.PresentationOptions.read(props);
        presentationProfile = presentation.profile();
        ps1SceneHeight = presentation.sceneHeight();
        var colour = com.terminaldetector.drmd.client.presentation.Ps1ColorOptions.read(props);
        ps1ColorLevels = colour.levels();
        ps1DitherStrength = colour.ditherStrength();
        ps1Geometry = com.terminaldetector.drmd.client.presentation.Ps1GeometryOptions.read(props);
        ps1FarFog = com.terminaldetector.drmd.client.presentation.Ps1FarFogOptions.read(props);
        ps1Assets = com.terminaldetector.drmd.client.presentation.Ps1AssetProfile.read(props);
        ps1Pacing = com.terminaldetector.drmd.client.presentation.Ps1FramePacingOptions.read(props);
        cloudPolicy = com.terminaldetector.drmd.client.cloud.AltitudeCloudPolicy.read(props);
		cockpit = bool(props, "cockpit", cockpit);
		cockpitOpacity = clamp(num(props, "cockpitOpacity", cockpitOpacity), 0.2f, 1f);
		cockpitInstruments = bool(props, "cockpitInstruments", cockpitInstruments);
		hud = bool(props, "hud", hud);
		hudScale = boundedHudScale(num(props, "hudScale", DEFAULT_HUD_SCALE));
		readHudColors(props);
		levelSky = bool(props, "levelSky", levelSky);
		planetFloor = bool(props, "planetFloor", planetFloor);
		planetFloorWithDistantHorizons = bool(props, "planetFloorWithDistantHorizons", planetFloorWithDistantHorizons);
		skyUfoVirtualHull = bool(props, "skyUfoVirtualHull", skyUfoVirtualHull);
		rollRate = clamp(num(props, "rollRate", rollRate), 40f, 400f);
		lookGain = clamp(num(props, "lookGain", lookGain), 0.25f, 3f);
		cameraShake = bool(props, "cameraShake", cameraShake);
		weaponView = bool(props, "weaponView", weaponView);
		fallAftermath = bool(props, "fallAftermath", fallAftermath);
		mirrorReflection = bool(props, "mirrorReflection", mirrorReflection);
		portalSeeThrough = bool(props, "portalSeeThrough", portalSeeThrough);
	}

	public static void save() {
		save(path());
	}

	static void save(Path configFile) {
		Properties props;
		try {
			props = readProperties(configFile);
		} catch (NoSuchFileException e) {
			props = new Properties();
		} catch (IOException | IllegalArgumentException e) {
			DescentMod.LOGGER.warn("Could not update {}: {}", configFile, e.toString());
			return;
		}
		props.setProperty("language", language.code);
		props.setProperty("hybridRender",Boolean.toString(hybridRender));
        props.setProperty("dynamicLights",Boolean.toString(dynamicLights));
		props.setProperty("voxelDirect", voxelMode.stored);
		props.setProperty("cutView", cutView.name());
		VOXEL_RANGE.write(props, voxelDirectRange);
		VOXEL_UPLOADS.write(props, voxelPageBudget);
		VOXEL_CACHE.write(props, voxelCachePages);
        SMOKE_BUDGET.write(props, smokeBudget);
        SMOKE_RANGE.write(props, smokeRange);
        DEBRIS_BUDGET.write(props, microDebrisBudget);
        DEBRIS_RANGE.write(props, microDebrisRange);
		props.setProperty("cubismFarView", Boolean.toString(cubismFarView));
        props.setProperty("moonShape", moonShape.name());
        props.setProperty("subspaceWireframe",Boolean.toString(subspaceWireframe));
        props.setProperty("subspaceCalm",Boolean.toString(subspaceCalm));
        new com.terminaldetector.drmd.client.presentation.PresentationOptions(presentationProfile, ps1SceneHeight).write(props);
        new com.terminaldetector.drmd.client.presentation.Ps1ColorOptions(ps1ColorLevels, ps1DitherStrength).write(props);
        cloudPolicy.write(props);
        ps1Geometry.write(props);
        ps1FarFog.write(props);
        ps1Assets.write(props);
        ps1Pacing.write(props);
		props.setProperty("cockpit", Boolean.toString(cockpit));
		props.setProperty("cockpitOpacity", Float.toString(cockpitOpacity));
		props.setProperty("cockpitInstruments", Boolean.toString(cockpitInstruments));
		props.setProperty("hud", Boolean.toString(hud));
		props.setProperty("hudScale", Float.toString(boundedHudScale(hudScale)));
		props.setProperty("hudPrimary", rgbHex(hudPrimary));
		props.setProperty("hudSecondary", rgbHex(hudSecondary));
		props.setProperty("hudText", rgbHex(hudText));
		props.setProperty("hudAlert", rgbHex(hudAlert));
		props.setProperty("levelSky", Boolean.toString(levelSky));
		props.setProperty("planetFloor", Boolean.toString(planetFloor));
		props.setProperty("planetFloorWithDistantHorizons", Boolean.toString(planetFloorWithDistantHorizons));
		props.setProperty("skyUfoVirtualHull", Boolean.toString(skyUfoVirtualHull));
		props.setProperty("rollRate", Float.toString(rollRate));
		props.setProperty("lookGain", Float.toString(lookGain));
		props.setProperty("cameraShake", Boolean.toString(cameraShake));
		props.setProperty("weaponView", Boolean.toString(weaponView));
		props.setProperty("fallAftermath", Boolean.toString(fallAftermath));
		props.setProperty("mirrorReflection", Boolean.toString(mirrorReflection));
		props.setProperty("portalSeeThrough", Boolean.toString(portalSeeThrough));
		try {
			writeProperties(configFile, props);
		} catch (IOException e) {
			DescentMod.LOGGER.warn("Could not write {}: {}", FILE, e.toString());
		}
	}

	private static void writeProperties(Path configFile, Properties props) throws IOException {
		Path directory = Files.createDirectories(configFile.toAbsolutePath().getParent());
		Path staged = Files.createTempFile(directory, "drmd-", ".tmp");
		try {
			try (var out = Files.newOutputStream(staged)) {
				props.store(out, "DRMD 6DOF client options");
			}
			try {
				Files.move(staged, configFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(staged, configFile, StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			Files.deleteIfExists(staged);
		}
	}

	private static Properties readProperties(Path configFile) throws IOException {
		Properties props = new Properties();
		try (var in = Files.newInputStream(configFile)) {
			props.load(in);
		}
		return props;
	}

	private static void readVoxelOptions(Properties props) {
		voxelMode = VoxelMode.read(props);
		cutView = CutView.read(props);
		voxelDirectRange = VOXEL_RANGE.read(props);
		voxelPageBudget = VOXEL_UPLOADS.read(props);
		voxelCachePages = VOXEL_CACHE.read(props);
        smokeBudget = SMOKE_BUDGET.read(props);
        smokeRange = SMOKE_RANGE.read(props);
        microDebrisBudget = DEBRIS_BUDGET.read(props);
        microDebrisRange = DEBRIS_RANGE.read(props);
	}

	private record VoxelLimit(String key, int initial, int min, int max) {
		int read(Properties props) {
			String raw = props.getProperty(key);
			if (raw == null) return initial;
			try {
				return Math.clamp(Integer.parseInt(raw.trim()), min, max);
			} catch (NumberFormatException ignored) {
				return initial;
			}
		}

		void write(Properties props, int value) {
			props.setProperty(key, Integer.toString(Math.clamp(value, min, max)));
		}
	}

	private static boolean bool(Properties p, String key, boolean def) {
		String v = p.getProperty(key);
		return v == null ? def : Boolean.parseBoolean(v);
	}

	private static float num(Properties p, String key, float def) {
		String v = p.getProperty(key);
		if (v == null) return def;
		try {
			return Float.parseFloat(v);
		} catch (NumberFormatException e) {
			return def;
		}
	}

	private static void readHudColors(Properties props) {
		hudPrimary = readRgb(props, "hudPrimary", DEFAULT_PRIMARY);
		hudSecondary = readRgb(props, "hudSecondary", DEFAULT_SECONDARY);
		hudText = readRgb(props, "hudText", DEFAULT_TEXT);
		hudAlert = readRgb(props, "hudAlert", DEFAULT_ALERT);
	}

	private static int readRgb(Properties props, String key, int fallback) {
		String value = props.getProperty(key);
		return value != null && value.matches("[0-9a-fA-F]{6}") ? Integer.parseInt(value, 16) : fallback;
	}

	public static String rgbHex(int color) {
		return String.format(java.util.Locale.ROOT, "%06X", color & 0xffffff);
	}

	private static float boundedHudScale(float value) {
		return Float.isFinite(value) ? clamp(value, HUD_SCALE_MIN, HUD_SCALE_MAX) : DEFAULT_HUD_SCALE;
	}

	private static float clamp(float v, float lo, float hi) {
		return Math.max(lo, Math.min(hi, v));
	}
}
