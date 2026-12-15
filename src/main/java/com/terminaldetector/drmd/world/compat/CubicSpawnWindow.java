package com.terminaldetector.drmd.world.compat;

import java.util.function.IntPredicate;

/** A stale motion height must not send the spawn search through unloaded space.
 * A placeholder section is neither evidence of a landing nor a route to a lower
 * cave on the other side of a gap. Return an empty interval when the top is absent. */
public final class CubicSpawnWindow {
    private CubicSpawnWindow() {}

    public static int floor(int bottom, int surface, IntPredicate resident) {
        if (surface < bottom) return bottom;
        int section = surface >> 4;
        if (!resident.test(section)) return Integer.MAX_VALUE;
        int last = bottom >> 4;
        while (section > last && resident.test(section - 1)) section--;
        return Math.max(bottom, section << 4);
    }
}
