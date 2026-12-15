package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.level.WorldLevels;

/**
 * How far away distant things get drawn.
 *
 * <p>The projection can only reach as far as its far plane, which at render distance 12 is some
 * seven hundred blocks — while the things worth seeing are kilometres out. So distance is
 * <em>compressed</em>: a point at true distance {@code d} is drawn at {@code g(d)}, along the same
 * line from the eye.
 *
 * <p>Scaling the whole eye-to-point vector, rather than its horizontal part, is what makes this a
 * projection instead of a distortion. A vector scaled by any positive number keeps its direction,
 * so every point stays on its own sight line: same bearing, same angle above or below the horizon.
 * The image is exactly the image the real thing would make — a tower two kilometres out leaves the
 * silhouette it would really leave, at the size it would really have. Only the sense of depth is
 * lost, which is the trade every horizon renderer makes.
 *
 * <pre>
 *   g(d) = d                                        for d ≤ inner
 *   g(d) = inner + span · (1 − e^−(d−inner)/span)   for d > inner,  span = reach − inner
 * </pre>
 *
 * <p>Two properties matter and both are deliberate. At {@code inner} the curve is the identity and
 * its slope is one, so where the map meets the real chunks there is no step and no crease — the
 * ground simply continues. And it approaches {@code reach} without ever touching it, so terrain at
 * any distance at all has somewhere to go inside the far plane, and the ordering never inverts.
 */
public final class HorizonProjection {
	private HorizonProjection() {}

	/** Share of the far plane the compressed field is allowed to fill. */
	public static final double CLIP_USE = 0.72;

	/**
	 * Share of the far plane once fully in the sky/orbit bands and above, blended in by
	 * {@code PlanetFloorRenderer}'s own altitude fade — kilometre-scale voxel-horizon vistas want
	 * more of the budget than the surface-adjacent case {@link #CLIP_USE} was chosen for, but this
	 * still leaves margin against {@code clip}'s own far-plane estimate rather than using all of it.
	 */
	public static final double CLIP_USE_ORBIT = 0.85;

	/**
	 * Nothing beyond this is sampled.
	 *
	 * <p>Not a view limit so much as an honesty limit: the curve saturates, so past a few times its
	 * span everything lands within a metre of the same drawn distance. Sampling further would spend
	 * thousands of cells to add detail that is already stacked on the horizon line.
	 */
	public static final double MAX_TRUE_RADIUS = 8_192.0;

    /** The surface-to-sky transition, with zero slope at both band boundaries. */
    public static float groundOpacity(double y) {
        if (!Double.isFinite(y)) return 0;
        double span = WorldLevels.SKY_TOP - WorldLevels.SURFACE_TOP;
        double t = Math.max(0, Math.min(1, (y - WorldLevels.SURFACE_TOP) / span));
        return (float) (t * t * (3 - 2 * t));
    }

    /** Share of the native projection retained as the ground leaves the far plane. */
    static double nativeWeight(double clip, double drop) {
        if (!(clip > 0) || !Double.isFinite(drop)) return 0;
        double t = Math.clamp((Math.abs(drop) / clip - .72) / .24, 0, 1);
        return 1 - t * t * (3 - 2 * t);
    }

    /** Taper the uncompressed radius with the native projection. A bare sphere
     * intersection would collapse the whole radius over just the final 3% of a
     * climb at the normal 4:1 clip-to-view ratio, with infinite slope at the end. */
    static double innerRadius(double viewBlocks, double clip, double drop) {
        double weight = nativeWeight(clip,drop);
        if (weight <= 0) return 0;
        double square = clip * clip - drop * drop;
        return square <= 0 ? 0 : Math.min(viewBlocks * weight, Math.sqrt(square));
    }

	/** Drawn distance for a true distance. */
	public static double compress(double distance, double inner, double reach) {
		if (distance <= inner) return distance;
		double span = Math.max(1.0, reach - inner);
		return inner + span * (1.0 - Math.exp(-(distance - inner) / span));
	}

	/**
	 * Factor to multiply an eye-to-point vector by.
	 *
	 * <p>Guards the origin: a point on the eye has no direction to preserve, and dividing by its
	 * length would be a division by zero.
	 */
	public static double factor(double dx, double dy, double dz, double inner, double reach) {
		double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (d < 1.0e-4) return 1.0;
		return compress(d, inner, reach) / d;
	}
}
