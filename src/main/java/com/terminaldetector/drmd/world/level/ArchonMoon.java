package com.terminaldetector.drmd.world.level;

/** Coordinates of the native 70,000-block lunar worldgen and its service route from the lower pole. */
public final class ArchonMoon {
    public static final int RADIUS = ContinuumAltitudeProfile.MOON_CUBE_EDGE / 2;
    public static final int CENTER_X = ContinuumAltitudeProfile.MOON_LANDING_X;
    public static final int CENTER_Y = ContinuumAltitudeProfile.MOON_BASE_Y + RADIUS;
    public static final int CENTER_Z = ContinuumAltitudeProfile.MOON_LANDING_Z;
    public static final int MAX_RELIEF = 24;
    private static final int CORE_HALF = 5_000;
    private static final int SHIELD = 2_000;

    public enum Layer { SPACE, CRUST, LOGISTICS, INDUSTRY, RESEARCH, COMMAND, SHIELD, REACTOR }

    // Altitude above the lower pole, side gallery axis, length, half-width and ceiling height.
    private static final Junction[] JUNCTIONS = {
            new Junction(96, true, 44, 20, 16),
            new Junction(1_000, false, 84, 36, 24),
            new Junction(6_000, true, 68, 28, 20),
            new Junction(13_000, false, 56, 20, 16),
            new Junction(20_000, true, 76, 32, 24),
            new Junction(28_000, false, 52, 16, 16),
            new Junction(30_000, true, 80, 32, 24),
            new Junction(35_000, false, 96, 40, 36)
    };
    private record Junction(int height, boolean east, int length, int halfWidth, int halfHeight) {}

    private ArchonMoon() {}

    /** The polar landing sites are level. Outside their 64-block radius the maximum cut rises to 24. */
    public static double reliefLimit(double horizontalDistanceSquared) {
        double weight = (horizontalDistanceSquared - 64 * 64) / (128.0 * 128 - 64 * 64);
        return MAX_RELIEF * Math.clamp(weight, 0.0, 1.0);
    }

    public static double surfaceDepth(double x, double y, double z) {
        double dx = x - CENTER_X, dy = y - CENTER_Y, dz = z - CENTER_Z;
        return RADIUS - Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public static boolean contains(double x, double y, double z) {
        return surfaceDepth(x, y, z) >= 0;
    }

    public static Layer layerAt(double x, double y, double z) {
        return layerAt(x, y, z, surfaceDepth(x, y, z));
    }

    static Layer layerAt(double x, double y, double z, double depth) {
        if (depth < 0) return Layer.SPACE;
        if (depth < 1_000) return Layer.CRUST;
        if (depth < 6_000) return Layer.LOGISTICS;
        if (depth < 13_000) return Layer.INDUSTRY;
        if (depth < 20_000) return Layer.RESEARCH;
        double dx = x - CENTER_X, dy = y - CENTER_Y, dz = z - CENTER_Z;
        if (dx >= -CORE_HALF && dx < CORE_HALF && dy >= -CORE_HALF && dy < CORE_HALF
                && dz >= -CORE_HALF && dz < CORE_HALF) return Layer.REACTOR;
        // Distance to the actual cube preserves the thickness at edges and corners too.
        double qx = Math.max(0, Math.abs(dx) - CORE_HALF);
        double qy = Math.max(0, Math.abs(dy) - CORE_HALF);
        double qz = Math.max(0, Math.abs(dz) - CORE_HALF);
        if (qx * qx + qy * qy + qz * qz <= SHIELD * SHIELD) return Layer.SHIELD;
        return Layer.COMMAND;
    }

    /** Signed distance to the service void and the connected transfer bays. Negative is open. */
    static double routeWall(int x, int y, int z) {
        return routeWall(x,y,z,CENTER_Y);
    }

    static int junctionCount() { return JUNCTIONS.length; }

    static int junctionY(int centerY, int index) {
        int height = JUNCTIONS[index].height;
        int base = ContinuumAltitudeProfile.MOON_BASE_Y;
        return base + (height == 96 ? 96 : (int)((long)height * (centerY-base) / RADIUS));
    }

    /** Only scaled profiles have a far-side entrance. Keep the original core
     * hatch and the reactor gallery on the positive side of the midplane. */
    static double polarWall(int x, int y, int z, int centerY) {
        if (y<=centerY) return routeWall(x,y,z,centerY);
        double upper = routeWall(x,2*centerY-y,z,centerY);
        return y>centerY+48 ? upper : Math.min(upper,routeWall(x,y,z,centerY));
    }

    static double routeWall(int x, int y, int z, int centerY) {
        int dx = x - CENTER_X, dz = z - CENTER_Z, h = y - ContinuumAltitudeProfile.MOON_BASE_Y;
        if (Math.abs(dx) > 112 || Math.abs(dz) > 112 || y > centerY + 48) return 128;
        double radius = Math.hypot(dx, dz);
        // Recesses with narrow transverse ribs, wide enough for the native noise lattice and ships.
        int station = Math.floorMod(h, 128);
        double boreRadius = h < 32 ? 16 : 16 + Math.min(4, Math.min(station, 128 - station) * .25);
        double wall = Math.max(radius - boreRadius, y - centerY - 20);
        for (int i=0; i<JUNCTIONS.length; i++) {
            var bay = JUNCTIONS[i];
            int vertical = Math.abs(y - junctionY(centerY,i));
            if (vertical > bay.halfHeight + 20) continue;
            int along = bay.east ? dx : dz;
            int across = bay.east ? dz : dx;
            double room = Math.max(Math.max(-along - 12, along - bay.length),
                    Math.max(Math.abs(across) - bay.halfWidth, vertical - bay.halfHeight));
            wall = Math.min(wall, room);
        }
        // The last bay opens sideways into the reactor deck, beyond the service-shaft lining.
        if (y >= centerY + 4 && y <= centerY + 48) {
            double hatch = Math.max(Math.abs(y - centerY - 26) - 12,
                    Math.max(Math.abs(dz - 64) - 16, Math.max(28 - dx, dx - 80)));
            wall = Math.min(wall, hatch);
        }
        return wall;
    }

    static boolean opensIntoCoreGallery(int x, int y, int z) {
        return x >= CENTER_X + 64 && x <= CENTER_X + 104 && Math.abs(y - CENTER_Y - 26) <= 16
                && Math.abs(z - CENTER_Z - 64) <= 18;
    }

    /** Walkable, connected galleries across the core cube; periodic deck, pillars and cross-access openings. */
    static double coreDensity(int x, int y, int z) {
        int dx = distanceToGrid(x - CENTER_X), dy = distanceToGrid(y - CENTER_Y), dz = distanceToGrid(z - CENTER_Z);
        double deck = Math.min(10 - dy, Math.max(Math.abs(dx - 64), Math.abs(dz - 64)) - 18);
        double pillars = 13 - Math.max(dx, dz);
        double partitions = Math.min(7 - Math.min(dx, dz), Math.max(Math.abs(dy - 64), Math.abs(Math.max(dx, dz) - 64)) - 16);
        return Math.max(deck, Math.max(pillars, partitions)) / 6.0;
    }

    private static int distanceToGrid(int v) {
        return Math.abs(Math.floorMod(v + 128, 256) - 128);
    }
}
