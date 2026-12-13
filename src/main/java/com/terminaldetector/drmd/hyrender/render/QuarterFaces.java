package com.terminaldetector.drmd.hyrender.render;

import com.terminaldetector.drmd.world.micro.MicroGrid;

/**
 * Surface extraction on the 4³ lattice. Face order is -Y,+Y,-Z,+Z,-X,+X,
 * matching the original mesh and its per-direction UV basis. No world queries.
 */
public final class QuarterFaces {
    private QuarterFaces() {}

    private static final int[] STRIDE = {16, 4, 1};
    // Cells on the low side of each axis in MicroGrid's (y,z,x) storage order.
    private static final long[] LOW = {0xffffL, 0x000f000f000f000fL, 0x1111111111111111L};

    /** All outward faces of one orientation. Pass zero for a non-occluding neighbour. */
    public static long exposed(long cells, long neighbour, int direction) {
        int axis = direction >>> 1, step = STRIDE[axis];
        long low = LOW[axis];
        int distance = (MicroGrid.EDGE - 1) * step;
        long covered;
        if ((direction & 1) == 0) {
            covered = ((cells << step) & ~low) | ((neighbour >>> distance) & low);
        } else {
            long high = low << distance;
            covered = ((cells >>> step) & ~high) | ((neighbour & low) << distance);
        }
        return cells & ~covered;
    }

    /** Sixteen bits in texture order, with U varying fastest. */
    public static int slice(long exposed, int direction, int depth) {
        int axis = direction >>> 1;
        if (axis == 0) return (int)(exposed >>> (16 * depth)) & 0xffff;
        return (int)Long.compress(exposed, LOW[axis] << (STRIDE[axis] * depth));
    }

    /**
     * Largest filled rectangle starting at the first exposed bit, preferring wider
     * rectangles on ties. The returned bits can be consumed directly in the plane.
     * For a rigid material only: no projected or bent edge can be skipped here.
     */
    public static int rectangle(int visible) {
        if (visible == 0) return 0;
        int first = Integer.numberOfTrailingZeros(visible);
        int rows = visible >>> first;
        int width = 4 - (first & 3), largest = 0, best = 0;
        for (int height = 1; rows != 0; height++, rows >>>= 4) {
            width = Math.min(width, Integer.numberOfTrailingZeros(~rows));
            if (width == 0) break;
            if (width * height > largest) {
                largest = width * height;
                int repeats = 0x1111 >>> (4 * (4 - height));
                best = (repeats * ((1 << width) - 1)) << first;
            }
        }
        return best;
    }
}
