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

    static int hubY(PlanetScale scale, int index) {
        return 64 - (int)((long) HUBS[index] * scale.earthRadius() / 128000);
    }

    /** Signed distance to two continuous north-pole shafts, six connecting galleries
     * and their hangars. Keep ship clearances fixed even on the smallest profile. */
    static double passage(PlanetScale scale, int x, int y, int z) {
        int dx = x - ContinuumTerrain.SHAFT_X;
        if (Math.abs(dx) > 144 || z < -48 || z > 200 || y < hubY(scale, 5) - 64) return 128;
        double main = Math.sqrt(dx*dx + z*z) - 16;
        double service = Math.sqrt(dx*dx + (z-160)*(z-160)) - 9;
        double wall = Math.max(Math.min(main,service), hubY(scale, 5) - 20 - y);
        for (int i=0; i<HUBS.length; i++) {
            int height = Math.abs(y - hubY(scale,i));
            if (height > 56) continue;
            double crossing = Math.max(Math.max(Math.abs(dx)-13,height-12),Math.abs(z-80)-82);
            int along = (i & 1) == 0 ? dx : -dx;
            double bay = Math.max(Math.max(-along-20,along-60-i*12),
                    Math.max(Math.abs(z-80)-30-i*4,height-16-i*4));
            return Math.min(wall,Math.min(crossing,bay));
        }
        return wall;
    }

}
