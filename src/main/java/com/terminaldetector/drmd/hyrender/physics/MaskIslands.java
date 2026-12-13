package com.terminaldetector.drmd.hyrender.physics;

import com.terminaldetector.drmd.world.micro.MicroGrid;

import java.util.Arrays;

/** Face-connected components of a 4³ MicroGrid. All coordinates stay in the original block. */
public final class MaskIslands {
    private MaskIslands() {}

    private static final long[] EMPTY = {};
    private static final long X_MIN = 0x1111111111111111L, X_MAX = X_MIN << 3;
    private static final long Z_MIN = 0x000f000f000f000fL, Z_MAX = Z_MIN << 12;

    /** True for exactly one nonempty component. Does not allocate. */
    public static boolean isConnected(long mask) {
        return mask != MicroGrid.EMPTY && first(mask) == mask;
    }

    /** Largest first, ties by lowest occupied MicroGrid index. Empty masks have no components. */
    public static long[] components(long mask) {
        if (mask == MicroGrid.EMPTY) return EMPTY;
        long island = first(mask);
        if (island == mask) return new long[]{mask};

        mask ^= island;
        // The usual through-cut has exactly two pieces. Avoid a scratch array sized
        // for a checkerboard and the subsequent trim in this very common case.
        long second = first(mask);
        boolean swap = Long.bitCount(second) > Long.bitCount(island);
        long a = swap ? second : island;
        long b = swap ? island : second;
        if (second == mask) return new long[]{a, b};

        mask ^= second;
        // Pair each even x with its right-hand neighbour. A pair can belong to at most one island.
        long[] parts = new long[Math.min(MicroGrid.CELLS / 2, 2 + Long.bitCount(mask))];
        parts[0] = a;
        parts[1] = b;
        int count = 2;
        while (mask != 0) {
            island = first(mask);
            mask ^= island;
            int size = Long.bitCount(island);
            int i = count++;
            // Discovery already follows increasing bit index. Preserve this order on ties.
            while (i > 0 && Long.bitCount(parts[i - 1]) < size) {
                parts[i] = parts[i - 1];
                i--;
            }
            parts[i] = island;
        }
        return count == parts.length ? parts : Arrays.copyOf(parts, count);
    }

    private static long first(long mask) {
        if (mask == MicroGrid.FULL) return mask;
        long reached = Long.lowestOneBit(mask);
        while (reached != mask) {
            // x + 4*z + 16*y. Never wrap into a different row or layer.
            long neighbours = ((reached & ~X_MAX) << 1) | ((reached & ~X_MIN) >>> 1)
                    | ((reached & ~Z_MAX) << 4) | ((reached & ~Z_MIN) >>> 4)
                    | (reached << 16) | (reached >>> 16);
            long next = reached | (neighbours & mask);
            if (next == reached) break;
            reached = next;
        }
        return reached;
    }
}
