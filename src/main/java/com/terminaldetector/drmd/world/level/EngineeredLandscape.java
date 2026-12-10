package com.terminaldetector.drmd.world.level;

import java.util.Locale;
import net.minecraft.util.StringIdentifiable;

/** Modular blueprints in world coordinates. Each lookup visits only the cell containing the sample. */
public enum EngineeredLandscape implements StringIdentifiable {
    VERTICAL_MEGACITY, ABYSS_COMPLEX, ORBITAL_RUINS;

    public static final EnumCodec<EngineeredLandscape> CODEC = StringIdentifiable.createCodec(EngineeredLandscape::values);
    @Override public String asString() { return name().toLowerCase(Locale.ROOT); }

    static final int CITY_PITCH = 256;
    static final int CITY_BASE = 48;
    record Tower(int centerX, int centerZ, int roofY, long structureId) {}

    static Tower towerAt(int x, int z) {
        int col = Math.floorDiv(x, CITY_PITCH), row = Math.floorDiv(z, CITY_PITCH);
        return new Tower(col * CITY_PITCH + 128, row * CITY_PITCH + 128,
                roofY(col, row), (long) col << 32 | Integer.toUnsignedLong(row));
    }

    private static int roofY(int col, int row) {
        return CITY_BASE + 48 * (40 + Math.floorMod(cellHash(col, row), 48));
    }

    private static int cellHash(int col, int row) {
        int hash = col * 0x7feb352d ^ Integer.rotateLeft(row * 0x846ca68b, 15);
        return hash ^ hash >>> 16;
    }

    /** Positive inside the feature; values in blocks, before native density interpolation. */
    private static int towerSolid(int x, int y, int z) {
        int dx = Math.abs(Math.floorMod(x, CITY_PITCH) - 128);
        int dz = Math.abs(Math.floorMod(z, CITY_PITCH) - 128);
        int reach = Math.max(dx, dz);
        int roof = roofY(Math.floorDiv(x, CITY_PITCH), Math.floorDiv(z, CITY_PITCH));
        int axis = Math.min(dx, dz);
        int deck = 8 - Math.abs(Math.floorMod(y - CITY_BASE + 24, 48) - 24);
        int envelope = Math.min(y - CITY_BASE + 12, roof + 8 - y);
        // The central service shaft pierces every deck. Four corner columns continue to the roof.
        int floors = Math.min(deck, Math.min(64 - reach, reach - 16));
        int columns = 10 - Math.max(Math.abs(dx - 54), Math.abs(dz - 54));
        int walls = 5 - Math.abs(reach - 60);
        // A wide door on each facade opens both onto bridges and into the air lanes.
        int facade = Math.min(walls, axis - 18);
        int tower = Math.min(envelope, Math.max(Math.max(floors, columns), facade));
        // Every fourth deck has a through skyway up to the lowest neighbouring roof.
        int bridgeDeck = 7 - Math.abs(Math.floorMod(y - CITY_BASE + 96, 192) - 96);
        int bridge = Math.min(Math.min(14 - axis, reach - 36), bridgeDeck);
        return Math.max(tower, Math.min(bridge, Math.min(y - CITY_BASE, CITY_BASE + 48 * 40 - y)));
    }

    // Negative inside the connected tunnels, positive in their lining. The central lift intersects
    // both cross passages; each of four labs opens onto the rectangular maintenance loop.
    private static int abyssWall(int x, int y, int z) {
        int dx = Math.abs(Math.floorMod(x, 256) - 128);
        int dz = Math.abs(Math.floorMod(z, 256) - 128);
        int dy = Math.abs(Math.floorMod(y + 64, 128) - 64);
        int radius = Math.max(dx, dz);
        int loop = Math.max(Math.abs(radius - 76) - 12, dy - 14);
        int cross = Math.max(Math.min(dx, dz) - 12, dy - 14);
        int lab = Math.max(Math.max(Math.abs(dx - 64) - 26, Math.abs(dz - 64) - 26), dy - 22);
        return Math.min(radius - 16, Math.min(lab, Math.min(loop, cross)));
    }

    static final int ORBITAL_PITCH = 768;
    static final int ORBITAL_BASE = 3584;
    static final int ORBITAL_BAND_HEIGHT = 1024;
    static final int ORBITAL_BANDS = 5;

    static int orbitalHash(int cellX, int band, int cellZ) {
        return cellHash(cellX ^ band, cellZ);
    }

    static int orbitalDockY(int band, int hash) {
        return ORBITAL_BASE + band * ORBITAL_BAND_HEIGHT + 384 + (hash >>> 2 & 127);
    }

    // Two hollow linked dock ruins and a separate natural asteroid occupy part of each orbital cell.
    private static int orbitalSolid(int x, int y, int z, boolean rock) {
        int cx = Math.floorDiv(x, ORBITAL_PITCH), cz = Math.floorDiv(z, ORBITAL_PITCH);
        int band = Math.floorDiv(y - ORBITAL_BASE, ORBITAL_BAND_HEIGHT);
        int hash = orbitalHash(cx,band,cz);
        int dx = Math.floorMod(x, ORBITAL_PITCH) - 384, dz = Math.floorMod(z, ORBITAL_PITCH) - 384;
        if ((hash & 1) != 0) { int tmp = dx; dx = dz; dz = tmp; }
        int dy = y - orbitalDockY(band,hash);
        if (rock) {
            double ax = (dx - 164) / 57.0, ay = (dy - 48) / 39.0, az = (dz - 152) / 77.0;
            return (int) Math.floor((1.0 - ax * ax - ay * ay - az * az) * 22);
        }
        int px = Math.abs(Math.abs(dx) - 90), pz = Math.abs(dz);
        int rim = Math.max(px - 42, pz - 48);
        int floor = Math.min(-rim, 8 - Math.abs(dy + 22));
        int ceiling = Math.min(-rim, 6 - Math.abs(dy - 26));
        int hull = Math.min(6 - Math.abs(rim), Math.min(26 - Math.abs(dy), pz - 16));
        int bridge = Math.min(Math.min(93 - Math.abs(dx), 12 - pz), 8 - Math.abs(dy + 22));
        return Math.max(bridge, Math.max(hull, Math.max(floor, ceiling)));
    }

    public double density(double original, int x, int y, int z) {
        return switch (this) {
            case VERTICAL_MEGACITY -> y < CITY_BASE - 16 || y > CITY_BASE + 48 * 87 + 16 ? original
                    : Math.max(original, clamp(towerSolid(x, y, z) / 6.0));
            case ABYSS_COMPLEX -> {
                if (y < -12_320 || y > -416) yield original;
                int wall = abyssWall(x, y, z);
                int ends = Math.min(y + 12_320, -416 - y);
                if (wall >= 14 || ends == 0) yield original;
                double shell = clamp(wall / 5.0);
                double overlay = wall <= 5 ? shell : Math.max(original, clamp((14 - wall) / 9.0));
                double blend = Math.min(1, ends / 12.0);
                yield Math.max(original + (overlay - original) * blend, AbyssDrillBay.benchDensity(x, y, z));
            }
            case ORBITAL_RUINS -> y < ORBITAL_BASE || y >= ORBITAL_BASE + ORBITAL_BANDS * ORBITAL_BAND_HEIGHT ? original
                    : Math.max(original, clamp(Math.max(orbitalSolid(x, y, z, false), orbitalSolid(x, y, z, true)) / 6.0));
        };
    }

    boolean hasCladding(int x, int y, int z) {
        return switch (this) {
            case VERTICAL_MEGACITY -> y >= CITY_BASE && y <= CITY_BASE + 48 * 87 + 12 && towerSolid(x, y, z) >= -2;
            case ABYSS_COMPLEX -> {
                if (y <= -12_312 || y >= -424) yield false;
                int wall = abyssWall(x, y, z);
                yield wall >= -3 && wall < 10;
            }
            case ORBITAL_RUINS -> y >= ORBITAL_BASE && y < ORBITAL_BASE + ORBITAL_BANDS * ORBITAL_BAND_HEIGHT && orbitalSolid(x, y, z, false) >= -2;
        };
    }

    private static double clamp(double value) { return Math.max(-1, Math.min(1, value)); }
}
