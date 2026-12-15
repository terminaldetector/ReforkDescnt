package com.terminaldetector.drmd.world.geometry;

/**
 * One 3×3×3 sample intersects at most two sections along each axis. Resolve each
 * section once, including missing sections. Never retain a lookup between edits.
 */
final class TerrainHalo<T> {
    @FunctionalInterface interface Lookup<T> { T section(int cx, int cy, int cz); }

    private final Object[] sections = new Object[8];

    static boolean crosses(int x, int y, int z) {
        return edge(x) || edge(y) || edge(z);
    }

    private static boolean edge(int value) {
        return (value & 15) == 0 || (value & 15) == 15;
    }

    TerrainHalo(int x, int y, int z, T centre, Lookup<T> lookup) {
        int sx = x >> 4, sy = y >> 4, sz = z >> 4;
        for (int cy = (y - 1) >> 4; cy <= (y + 1) >> 4; cy++)
            for (int cz = (z - 1) >> 4; cz <= (z + 1) >> 4; cz++)
                for (int cx = (x - 1) >> 4; cx <= (x + 1) >> 4; cx++)
                    sections[index(cx, cy, cz)] = cx == sx && cy == sy && cz == sz
                            ? centre : lookup.section(cx, cy, cz);
    }

    // Adjacent section coordinates always differ in their low bit, including -1 and 0.
    private static int index(int cx, int cy, int cz) {
        return (cx & 1) | ((cz & 1) << 1) | ((cy & 1) << 2);
    }

    /** Only called inside the single-block halo of the constructor position. */
    @SuppressWarnings("unchecked")
    T at(int x, int y, int z) {
        return (T) sections[index(x >> 4, y >> 4, z >> 4)];
    }
}
