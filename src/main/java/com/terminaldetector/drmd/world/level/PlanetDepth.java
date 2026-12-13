package com.terminaldetector.drmd.world.level;

/** Population follows the same Earth zones as terrain generation. No nearest-floor lookup:
 * an excavated hangar retains its depth, and atmosphere and Moon keep their own rules. */
public final class PlanetDepth {
    private PlanetDepth() {}

    public static PlanetGeology.Zone at(PlanetScale scale, double x, double y, double z) {
        if (scale == null) return null;
        double depth = scale.depth(x, y, z);
        if (!Double.isFinite(depth) || depth < 0 || depth > scale.earthRadius()) return null;
        return PlanetGeology.zone(scale, depth);
    }
}
