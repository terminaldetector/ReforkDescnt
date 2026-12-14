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
    static boolean substantial(int topColumns) { return topColumns >= 64; }

    static long finish(long packed, int topColumns) {
        return substantial(topColumns) ? packed : 0;
    }

    /** Rolling histogram of the four highest rows in a single WORLD_SURFACE scan.
     * One 16-bit lane per quadrant. Each contains at most 64 columns, so none
     * of the additions, subtractions or multiplications can spill into a peer.
     * No positional or chunk data survives the current observation. */
    static final class HeightBands {
        private static final long COLUMNS = 0x0040004000400040L;
        private long top, second, third, fourth;
        private int peak = Integer.MIN_VALUE;
        private int count;

        void add(int x, int z, int y) {
            if (y == Integer.MIN_VALUE) return;
            if (y > peak) {
                // The first sample can be positive and the old peak a sentinel.
                long rise = (long)y - peak;
                fourth = rise == 1 ? third : rise == 2 ? second : rise == 3 ? top : 0;
                third = rise == 1 ? second : rise == 2 ? top : 0;
                second = rise == 1 ? top : 0;
                top = 0;
                peak = y;
                count = 0;
            }
            long column = 1L << (((x >> 3) + 2 * (z >> 3)) * 16);
            switch (peak - y) {
                case 0 -> { top += column; count++; }
                case 1 -> second += column;
                case 2 -> third += column;
                case 3 -> fourth += column;
            }
        }

        boolean hasCap() { return substantial(count); }

        long wholeBlockDetail(int bottomY) {
            if (!hasCap() || count == 256) return 0;
            // A column contributes one missing block for each surveyed row
            // strictly above its first solid block. Stop at the world floor.
            int depth = Math.min(4, peak - bottomY + 1);
            // 64 missing microvoxels / 16 units of quantisation = 4 per block.
            return switch (depth) {
                case 1 -> (COLUMNS - top) * 4;
                case 2 -> (2 * (COLUMNS - top) - second) * 4;
                case 3 -> (3 * (COLUMNS - top) - 2 * second - third) * 4;
                case 4 -> (4 * (COLUMNS - top) - 3 * second - 2 * third - fourth) * 4;
                default -> 0;
            };
        }
    }

    /** One child is one quadrant at the next pitch. Only peers of the winning
     * height contribute. Unknown children and natural slopes don't invent cuts. */
    static long reduce(long packed, int quadrant) {
        return (long) ((total(packed) + 2) / 4) << (quadrant * 16);
    }
}
