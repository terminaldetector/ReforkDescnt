package com.terminaldetector.drmd.world.level;

import net.minecraft.world.World;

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
	public static final int MOON_MIN_X = LunarTerrain.MIN_X;
	public static final int MOON_MAX_X = LunarTerrain.MAX_X;
	public static final int MOON_MIN_Z = LunarTerrain.MIN_Z;
	public static final int MOON_MAX_Z = LunarTerrain.MAX_Z;
	public static final int MOON_LANDING_X = LunarTerrain.CENTER_X;
	public static final int MOON_LANDING_Z = LunarTerrain.CENTER_Z;

	private ContinuumAltitudeProfile() {}

	public static boolean applies(World world) {
		return world.getRegistryKey().equals(World.OVERWORLD)
				&& world.getDimensionEntry().matchesKey(WorldGenerationProfile.Preset.UNGRAVITY_CONTINUUM.dimensionType())
				&& world.getTopY() >= MOON_MAX_Y;
	}

	public static boolean containsMoonColumn(double x, double z) {
		return x >= MOON_MIN_X && x < MOON_MAX_X && z >= MOON_MIN_Z && z < MOON_MAX_Z;
	}
}
