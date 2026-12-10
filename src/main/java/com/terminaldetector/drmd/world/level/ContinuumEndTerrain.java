package com.terminaldetector.drmd.world.level;

/** The first End islands and outpost, beside the Continuum launch path from Earth's spawn. */
final class ContinuumEndTerrain {
	private static final int CENTRE_X = 8;
	private static final int CENTRE_Z = -40;
	private static final int ISLAND_Y = ContinuumAltitudeProfile.END_START_Y + 25;
	private static final int OUTPOST_Y = ContinuumAltitudeProfile.END_START_Y + 65;

	private ContinuumEndTerrain() {}

	static double density(int x, int y, int z) {
		if (y < ContinuumAltitudeProfile.END_START_Y || y >= OUTPOST_Y + 32
				|| x < -64 || x > 80 || z < -88 || z >= 0) return -1.0;

		double island = asteroid(x - CENTRE_X, y - ISLAND_Y, z - CENTRE_Z, 36, 24, 28);
		double shoulder = asteroid(x + 13, y - ISLAND_Y - 10, z + 49, 25, 16, 20);
		double west = asteroid(x + 42, y - ISLAND_Y - 24, z + 28, 16, 16, 18);
		double east = asteroid(x - 54, y - ISLAND_Y - 32, z + 51, 18, 19, 20);
		double outpost = outpost(x - CENTRE_X, y - OUTPOST_Y, z - CENTRE_Z);
		return Math.clamp(Math.max(Math.max(island, shoulder), Math.max(Math.max(west, east), outpost)), -1.0, 1.0);
	}

	private static double asteroid(double x, double y, double z, int radiusX, int radiusY, int radiusZ) {
		x /= radiusX;
		y /= radiusY;
		z /= radiusZ;
		return (1.0 - x * x - y * y - z * z) * 4.0;
	}

	private static double outpost(int x, int y, int z) {
		int absX = Math.abs(x), absY = Math.abs(y), absZ = Math.abs(z);
		double apron = Math.min(24 - absX, Math.min(7 - Math.abs(y + 16), 24 - absZ));
		double shell = Math.min(18 - absX, Math.min(20 - absY, 18 - absZ));
		double towers = Math.min(5 - Math.abs(absX - 12),
				Math.min(11 - Math.abs(y - 16), 5 - Math.abs(absZ - 12)));
		double chamber = Math.min(12 - absX, Math.min(8 - absY, 12 - absZ));
		// The south-facing doorway lines up with the launch column and spans a native noise cell.
		double doorway = Math.min(z - 8, Math.min(8 - absX, 6 - absY));
		double hull = Math.max(apron, Math.max(shell, towers));
		return Math.min(hull, -Math.max(chamber, doorway)) / 4.0;
	}
}
