package com.terminaldetector.drmd.world.level;

import net.minecraft.world.World;
import net.minecraft.util.math.BlockPos;

/** Shared heights for the Continuum route and the physical volume behind its lunar silhouette. */
public final class ContinuumAltitudeProfile {
	public static final int EARTH_REFERENCE_Y = 63;
	public static final int END_START = 2_000;
	public static final int MOON_FAR_START = 5_000;
	public static final int MOON_APPROACH_START = 8_000;
	public static final int MOON_NEAR_START = 10_000;
	public static final int END_START_Y = EARTH_REFERENCE_Y + END_START;

	public static final int MOON_BASE_Y = 10_064;
	public static final int MOON_SURFACE_Y = 10_448;
	public static final int MOON_MAX_Y = 10_496;
	public static final int MOON_CUBE_EDGE = 70_000;
	public static final int MOON_CUBE_MAX_Y = MOON_BASE_Y + MOON_CUBE_EDGE;
	public static final int MOON_CUBE_SURFACE_Y = MOON_CUBE_MAX_Y - 1;
	// BCC extent is section-aligned; Y=523287 lies in the last usable section.
	public static final int CUBIC_MOON_WORLD_TOP_Y = 523_296;
	public static final int MOON_MIN_X = LunarTerrain.MIN_X;
	public static final int MOON_MAX_X = LunarTerrain.MAX_X;
	public static final int MOON_MIN_Z = LunarTerrain.MIN_Z;
	public static final int MOON_MAX_Z = LunarTerrain.MAX_Z;
	public static final int MOON_LANDING_X = LunarTerrain.CENTER_X;
	public static final int MOON_LANDING_Z = LunarTerrain.CENTER_Z;
	private static final MoonBounds LEGACY_MOON = new MoonBounds(MOON_MIN_X, MOON_BASE_Y, MOON_MIN_Z,
			MOON_MAX_X, MOON_MAX_Y, MOON_MAX_Z, MOON_SURFACE_Y);
	private static final MoonBounds CUBIC_MOON = new MoonBounds(ArchonMoon.CENTER_X - ArchonMoon.RADIUS, MOON_BASE_Y,
			ArchonMoon.CENTER_Z - ArchonMoon.RADIUS, ArchonMoon.CENTER_X + ArchonMoon.RADIUS,
			MOON_CUBE_MAX_Y, ArchonMoon.CENTER_Z + ArchonMoon.RADIUS, MOON_CUBE_SURFACE_Y);

	public record MoonBounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int surfaceY) {
		public boolean containsColumn(double x, double z) {
			return x >= minX && x < maxX && z >= minZ && z < maxZ;
		}
	}

	private ContinuumAltitudeProfile() {}

	public static double earthRelativeHeight(double worldY) {
		return worldY - EARTH_REFERENCE_Y;
	}

	public static boolean applies(World world) {
		return world.getRegistryKey().equals(World.OVERWORLD)
				&& world.getTopY() >= MOON_MAX_Y
                && (world.getDimensionEntry().matchesKey(WorldGenerationProfile.Preset.UNGRAVITY_CONTINUUM.dimensionType())
                || hasCubicMoon(world) || engineered(world));
	}

	public static boolean hasCubicMoon(World world) {
		return PlanetScale.of(world) != null || world.getRegistryKey().equals(World.OVERWORLD)
				&& world.getTopY() >= MOON_CUBE_MAX_Y
				&& (world.getDimensionEntry().matchesKey(WorldGenerationProfile.Preset.UNGRAVITY_CUBIC_MOON.dimensionType())
                || engineered(world));
	}

    private static boolean engineered(World world) {
        var type = world.getDimensionEntry();
        return type.matchesKey(WorldGenerationProfile.Preset.VERTICAL_MEGACITY.dimensionType())
                || type.matchesKey(WorldGenerationProfile.Preset.ABYSS_COMPLEX.dimensionType())
                || type.matchesKey(WorldGenerationProfile.Preset.ORBITAL_RUINS.dimensionType());
    }

	/** Probe the installed BlockPos packing, including headroom above the full body. */
	public static boolean canAddressCubicMoon() {
		var top = new BlockPos(CUBIC_MOON.maxX() - 1, CUBIC_MOON_WORLD_TOP_Y - 1, CUBIC_MOON.maxZ() - 1);
		return top.equals(BlockPos.fromLong(top.asLong()));
	}

	public static MoonBounds moonBounds(World world) {
		var scale = PlanetScale.of(world);
		return scale == null ? moonBounds(hasCubicMoon(world)) : scale.moonBounds();
	}

	public static MoonBounds moonBounds(boolean cubicMoon) {
		return cubicMoon ? CUBIC_MOON : LEGACY_MOON;
	}
}
