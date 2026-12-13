package com.terminaldetector.drmd.world.store;

/**
 * Four 8x8 ground samples below a chunk's silhouette. A sample is the sum of missing
 * quarter-layers in its 64 columns, so 256 units are one block of mean depth.
 * Only the first four blocks are surveyed. This is a top view, not a cave scan.
 */
public final class SurfaceRelief {
    static final int MAX = 4 * 256;
    private SurfaceRelief() {}

    public static int units(long packed, int quadrant) {
        return (int) (packed >>> (quadrant * 16)) & 65535;
    }

    public static float mean(long packed) {
        return total(packed) / 1024f;
    }

    static int total(long packed) {
        return units(packed, 0) + units(packed, 1) + units(packed, 2) + units(packed, 3);
    }

    public static int shade(int rgb, float lossUnits) {
        float loss = Math.clamp(lossUnits, 0f, (float) MAX);
        if (loss == 0) return rgb;
        int light = 256 - Math.min(96, Math.round(4 * (float) Math.sqrt(loss)));
        return (((rgb & 0xff00ff) * light >>> 8) & 0xff00ff) | (((rgb & 0xff00) * light >>> 8) & 0xff00);
    }

    static boolean valid(long packed) {
        for (int q = 0; q < 4; q++) if (units(packed, q) > MAX) return false;
        return true;
    }

    // A high narrow tower must stay a high tower, not turn the entire surrounding
    // plain into a hole. Accept only a substantial cap at the winning height.
    static long finish(long packed, int topColumns) {
        return topColumns >= 64 ? packed : 0;
    }

    /** One child is one quadrant at the next pitch. Only peers of the winning
     * height contribute. Unknown children and natural slopes don't invent cuts. */
    static long reduce(long packed, int quadrant) {
        return (long) ((total(packed) + 2) / 4) << (quadrant * 16);
    }
}
