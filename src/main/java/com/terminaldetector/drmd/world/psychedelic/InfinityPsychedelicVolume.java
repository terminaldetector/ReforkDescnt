package com.terminaldetector.drmd.world.psychedelic;

/** Signed solid density in absolute world coordinates, independent of cube load order. */
public final class InfinityPsychedelicVolume {
	public static final int DOCK_FLOOR_Y = 80;
	public static final int PASSAGE_Y = 104;
	public static final int FRACTURE_START = 640;
	public static final int MENGER_START = 1536;
	public static final int GYROID_START = 4096;

	private static final double CELL = 768.0;
	private static final double MENGER_SIZE = 720.0;
	private static final double GYROID_SCALE = Math.PI / 96.0;
	private static final double BLEND_LIMIT = 36.0;

	private final double cubeOffset;
	private final double mengerX;
	private final double gyroidX;
	private final double gyroidY;
	private final double gyroidZ;

	public InfinityPsychedelicVolume(long seed) {
		long bits = mix(seed);
		cubeOffset = (bits & 15) - 7;
		mengerX = (bits >>> 4 & 127) - 64;
		gyroidX = (bits >>> 11 & 255) * (Math.PI / 128.0);
		gyroidY = (bits >>> 19 & 255) * (Math.PI / 128.0);
		gyroidZ = (bits >>> 27 & 255) * (Math.PI / 128.0);
	}

	public double density(double x, double y, double z) {
		double relativeY = y - PASSAGE_Y;
		double radius = Math.max(Math.abs(x), Math.max(Math.abs(relativeY), Math.abs(z)));
		double rock;
		if (radius < FRACTURE_START) {
			rock = cubeDominion(x, relativeY, z);
		} else if (radius < MENGER_START) {
			rock = morph(cubeDominion(x, relativeY, z), menger(x, relativeY, z),
					(radius - FRACTURE_START) / (MENGER_START - FRACTURE_START));
		} else if (radius < GYROID_START) {
			rock = menger(x, relativeY, z);
		} else if (radius < GYROID_START + CELL) {
			rock = morph(menger(x, relativeY, z), gyroid(x, relativeY, z), (radius - GYROID_START) / CELL);
		} else {
			rock = gyroid(x, relativeY, z);
		}

		if (radius < FRACTURE_START) {
			// This ledge occupies the bottom of a natural crossing of the seed's three axial galleries.
			double dock = Math.min(Math.min(y - (DOCK_FLOOR_Y - 5), DOCK_FLOOR_Y + 0.5 - y),
					Math.min(48.0 - Math.abs(x), 32.0 - Math.abs(z)));
			rock = Math.max(rock, dock);
		}
		return Math.max(-1.0, Math.min(1.0, rock / 12.0));
	}

	private double cubeDominion(double x, double y, double z) {
		double a = Math.abs(centered(x, CELL));
		double b = Math.abs(centered(y, CELL));
		double c = Math.abs(centered(z, CELL));
		double radius = Math.max(a, Math.max(b, c));
		double shell = Math.max(Math.max(12.0 - Math.abs(radius - 348.0 - cubeOffset),
				10.0 - Math.abs(radius - 230.0 - cubeOffset)),
				Math.max(8.0 - Math.abs(radius - 126.0 - cubeOffset), 6.0 - Math.abs(radius - 62.0 - cubeOffset)));
		return Math.min(shell, -axialOpenings(36.0 - a, 36.0 - b, 36.0 - c));
	}

	private double menger(double x, double y, double z) {
		x = centered(x - mengerX, CELL);
		y = centered(y, CELL);
		z = centered(z, CELL);
		double rock = MENGER_SIZE / 2.0 - Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z)));
		if (rock <= -BLEND_LIMIT) return rock;
		for (double size = MENGER_SIZE; size >= 80.0; size /= 3.0) {
			double thirdRadius = size / 6.0;
			rock = Math.min(rock, -axialOpenings(thirdRadius - Math.abs(centered(x, size)),
					thirdRadius - Math.abs(centered(y, size)), thirdRadius - Math.abs(centered(z, size))));
			if (rock <= -BLEND_LIMIT) break;
		}
		return rock;
	}

	private double gyroid(double x, double y, double z) {
		// Both labyrinths on either side of this implicit sheet are navigable open space.
		// Continue the main gallery through the sheet so the first two domains remain reachable.
		double gallery = 44.0 - Math.max(Math.abs(y), Math.abs(z));
		if (gallery >= BLEND_LIMIT) return -gallery;
		x = x * GYROID_SCALE + gyroidX;
		y = y * GYROID_SCALE + gyroidY;
		z = z * GYROID_SCALE + gyroidZ;
		double implicit = Math.sin(x) * Math.cos(y) + Math.sin(y) * Math.cos(z) + Math.sin(z) * Math.cos(x);
		return Math.min((0.28 - Math.abs(implicit)) * 32.0, -gallery);
	}

	private static double axialOpenings(double a, double b, double c) {
		return Math.max(Math.min(a, b), Math.max(Math.min(a, c), Math.min(b, c)));
	}

	private static double morph(double from, double to, double t) {
		from = Math.max(-BLEND_LIMIT, Math.min(BLEND_LIMIT, from));
		to = Math.max(-BLEND_LIMIT, Math.min(BLEND_LIMIT, to));
		return from + (to - from) * (t * t * (3.0 - 2.0 * t));
	}

	private static double centered(double value, double period) {
		return value - period * Math.floor(value / period + .5);
	}

	private static long mix(long value) {
		value = (value ^ value >>> 30) * 0xbf58476d1ce4e5b9L;
		value = (value ^ value >>> 27) * 0x94d049bb133111ebL;
		return value ^ value >>> 31;
	}
}
