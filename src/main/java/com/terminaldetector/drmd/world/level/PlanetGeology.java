package com.terminaldetector.drmd.world.level;

/** Pure local queries for generation. No cube tickets, chunk-order state or planet-sized arrays. */
public final class PlanetGeology {
    public enum Zone { SURFACE, INDUSTRY, RESEARCH, FORTRESS, ENERGY, CORE }
    private static final int[] HUBS = {500, 2500, 8000, 22000, 72000, 120000};
    private PlanetGeology() {}

    public static Zone zone(PlanetScale scale, double depth) {
        double reference = depth * 128000 / scale.earthRadius();
        if (reference < 1000) return Zone.SURFACE;
        if (reference < 4000) return Zone.INDUSTRY;
        if (reference < 12000) return Zone.RESEARCH;
        if (reference < 32000) return Zone.FORTRESS;
        return reference < 112000 ? Zone.ENERGY : Zone.CORE;
    }

    public static int hubY(PlanetScale scale, int index) {
        return 64 - (int)((long) HUBS[index] * scale.earthRadius() / 128000);
    }

    /** Signed distance to the inhabited network. Negative points are open space. */
    public static double passage(PlanetScale scale, int x, int y, int z) {
        return PlanetInfrastructure.passage(scale,x,y,z);
    }
}
