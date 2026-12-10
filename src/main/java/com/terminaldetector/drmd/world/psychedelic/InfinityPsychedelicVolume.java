package com.terminaldetector.drmd.world.psychedelic;

/** Signed solid density in absolute world coordinates, independent of cube load order. */
public final class InfinityPsychedelicVolume {
	public static final int DOCK_FLOOR_Y = 63;
	public static final int PASSAGE_Y = 104;
	public static final int FRACTURE_START = 640;
	public static final int MENGER_START = 1536;
	public static final int GYROID_START = 4096;

	private static final double CELL = 768.0;
	private static final double MENGER_SIZE = 720.0;
	private static final double GYROID_SCALE = Math.PI / 96.0;
	private static final double BLEND_LIMIT = 36.0;

	private static final int FOLDED_DEPTHS = 6144;
    private static final int ABSTRACT_EXPANSE = 10_240;
    private final boolean outerProvinces;
    private final long layoutSeed;
    private final double cubeOffset;
	private final double mengerX;
	private final double gyroidX;
	private final double gyroidY;
	private final double gyroidZ;

	public InfinityPsychedelicVolume(long seed) {
		this(seed, false);
    }

    public InfinityPsychedelicVolume(long seed, boolean outerProvinces) {
        this.outerProvinces = outerProvinces;
        this.layoutSeed = seed;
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
        } else if (!outerProvinces || radius < FOLDED_DEPTHS) {
            rock = gyroid(x, relativeY, z);
        } else {
            // Keep the main 6DoF transit gallery open through each successive formation.
            double clearance = Math.max(Math.abs(relativeY), Math.abs(z)) - 44;
            if (clearance <= -12) return -1;
            double outer;
            if (radius < FOLDED_DEPTHS + CELL) {
                outer = morph(gyroid(x, relativeY, z), foldedDepths(x, relativeY, z),
                        (radius - FOLDED_DEPTHS) / CELL);
            } else if (radius < ABSTRACT_EXPANSE) {
                outer = foldedDepths(x, relativeY, z);
            } else if (radius < ABSTRACT_EXPANSE + CELL) {
                outer = morph(foldedDepths(x, relativeY, z), abstractExpanse(x, relativeY, z),
                        (radius - ABSTRACT_EXPANSE) / CELL);
            } else {
                outer = abstractExpanse(x, relativeY, z);
            }
            rock = Math.min(clearance, outer);
        }

		if (radius < FRACTURE_START) {
			// The deck supports the native startup fallback at Y=64 before nearby cubes are ready.
			double dock = Math.min(Math.min(y - 47.0, DOCK_FLOOR_Y + 0.5 - y),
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

    /** Bounded 3D distance estimates in alternating cells. The outer envelope leaves a
     * connected flight passage across cell boundaries and skips iteration in open space. */
    private double foldedDepths(double x, double y, double z) {
        long cx = (long)Math.floor(x / CELL + .5);
        long cy = (long)Math.floor(y / CELL + .5);
        long cz = (long)Math.floor(z / CELL + .5);
        double px = x - cx * CELL, py = y - cy * CELL, pz = z - cz * CELL;
        double envelope = 304 - Math.max(Math.abs(px), Math.max(Math.abs(py), Math.abs(pz)));
        if (envelope <= -BLEND_LIMIT) return -BLEND_LIMIT;
        long region = mix(layoutSeed ^ cx * 73856093L ^ cy * 19349663L ^ cz * 83492791L);
        double unit = 160 + (region >>> 8 & 31);
        double distance = (region & 1) == 0 ? mandelbox(px / unit, py / unit, pz / unit)
                : juliaSlice(px / unit, py / unit, pz / unit);
        double surface = Math.min(envelope, 9.0 - distance * unit);
        // Keep through-holes in the solid cores on three perpendicular axes.
        double opening = axialOpenings(22 - Math.abs(px), 22 - Math.abs(py), 22 - Math.abs(pz));
        return Math.min(surface, -opening);
    }

    private static double mandelbox(double ox, double oy, double oz) {
        double x = ox, y = oy, z = oz, derivative = 1;
        for (int step = 0; step < 5; step++) {
            x = 2 * Math.clamp(x, -1, 1) - x;
            y = 2 * Math.clamp(y, -1, 1) - y;
            z = 2 * Math.clamp(z, -1, 1) - z;
            double r2 = x * x + y * y + z * z;
            double scale = -1.65 / Math.clamp(r2, .25, 1);
            x = scale * x + ox;
            y = scale * y + oy;
            z = scale * z + oz;
            derivative = Math.abs(scale) * derivative + 1;
        }
        return Math.sqrt(x * x + y * y + z * z) / derivative;
    }

    private double juliaSlice(double x, double y, double z) {
        double w = .18 * Math.sin(gyroidY);
        double derivative = 1, r2 = w * w + x * x + y * y + z * z;
        for (int step = 0; step < 6 && r2 < 16; step++) {
            derivative *= 2 * Math.sqrt(r2);
            double real = w * w - x * x - y * y - z * z - .35;
            x = 2 * w * x + .64;
            y = 2 * w * y + .08;
            z = 2 * w * z - .11;
            w = real;
            r2 = w * w + x * x + y * y + z * z;
        }
        if (r2 < 4) return 0;
        return .25 * Math.sqrt(r2) * Math.log(r2) / Math.max(derivative, .01);
    }

    private double abstractExpanse(double x, double y, double z) {
        double px = centered(x - mengerX, CELL), py = centered(y, CELL), pz = centered(z, CELL);
        double ringXZ = Math.hypot(px, pz) - 242, ringXY = Math.hypot(px, py) - 242;
        double rings = Math.min(Math.hypot(ringXZ, py), Math.hypot(ringXY, pz));
        // Octahedral nodes at the crossings and faceted beams between adjoining rings.
        double node = 78 - Math.abs(Math.abs(px) - 242) - Math.abs(py) - Math.abs(pz);
        double beam = Math.min(20 - Math.abs(py) - Math.abs(pz), Math.abs(px) - 242);
        return Math.max(Math.max(node, beam), 26 - rings);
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
