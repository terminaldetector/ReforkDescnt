package com.terminaldetector.drmd.world.store;

import java.nio.ByteBuffer;
import java.util.concurrent.CancellationException;

/**
 * Low-frequency estimate of unobserved ground. Kept outside SurfaceStore: this is
 * neither a block observation nor a valid source for collision, targeting or edits.
 * The quadratic grid gives the ingress route finer resolution than the outer horizon.
 */
public final class EarthRelief {
    private static final int HALF = 32;
    private static final int SIDE = 2 * HALF + 1;
    private static final int SCALE = 8;
    public static final int RADIUS = SCALE * HALF * HALF;
    public static final int BYTES = SIDE * SIDE * Short.BYTES;
    private final short[] heights = new short[SIDE * SIDE];

    private EarthRelief() {}

    @FunctionalInterface
    interface Density { double at(int x, int y, int z); }

    static EarthRelief sample(Density density) {
        EarthRelief relief = new EarthRelief();
        for (int row = 0; row < SIDE; row++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            for (int col = 0; col < SIDE; col++) {
                int x = coordinate(col), z = coordinate(row);
                // Stay below orbital terrain. Refine only the highest coarse sign change.
                int y = 304;
                while (y >= 0 && density.at(x, y, z) <= 0) y -= 16;
                if (y >= 0) {
                    for (int step = 8; step >= 1; step /= 2)
                        if (density.at(x, y + step, z) > 0) y += step;
                }
                relief.heights[row * SIDE + col] = (short) Math.max(0, y + 1);
            }
        }
        return relief;
    }

    private static int coordinate(int i) {
        int n = i - HALF;
        return SCALE * n * Math.abs(n);
    }

    private static int lower(int x) {
        int i = (int) Math.sqrt(Math.abs(x) / (double) SCALE);
        return Math.max(0, Math.min(SIDE - 2, x < 0 ? HALF - i - 1 : HALF + i));
    }

    private static double weight(int x, int i) {
        return (x - coordinate(i)) / (double) (coordinate(i + 1) - coordinate(i));
    }

    public short height(int x, int z) {
        if (x < -RADIUS || x > RADIUS || z < -RADIUS || z > RADIUS) return SurfaceSection.NO_HEIGHT;
        int i = lower(x), j = lower(z), k = j * SIDE + i;
        double u = weight(x, i), v = weight(z, j);
        double north = heights[k] * (1 - u) + heights[k + 1] * u;
        double south = heights[k + SIDE] * (1 - u) + heights[k + SIDE + 1] * u;
        return (short) Math.round(north * (1 - v) + south * v);
    }

    public byte[] encode() {
        ByteBuffer b = ByteBuffer.allocate(BYTES);
        b.asShortBuffer().put(heights);
        return b.array();
    }

    public static EarthRelief decode(byte[] bytes) {
        if (bytes.length != BYTES) throw new IllegalArgumentException("Invalid relief size");
        var relief = new EarthRelief();
        ByteBuffer.wrap(bytes).asShortBuffer().get(relief.heights);
        for (short h : relief.heights)
            if (h < 0 || h > 320) throw new IllegalArgumentException("Invalid ground height");
        return relief;
    }
}
