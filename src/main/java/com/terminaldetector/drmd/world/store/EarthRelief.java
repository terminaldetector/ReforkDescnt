package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.world.level.PlanetCoast;
import com.terminaldetector.drmd.world.level.PlanetScale;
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

    // Older grids store absolute Y. For spherical worlds use radial elevations:
    // an ocean at a large X/Z can be kilometres below Y=0 even near the pole.
    private final PlanetScale scale;
    private EarthRelief() { this(null); }
    private EarthRelief(PlanetScale scale) { this.scale = scale; }
    public boolean spherical() { return scale != null; }

    static EarthRelief coast(PlanetScale scale, long salt) {
        var relief = new EarthRelief(scale);
        for (int row = 0; row < SIDE; row++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            for (int col = 0; col < SIDE; col++) {
                int x = coordinate(col), z = coordinate(row);
                double y = relief.project(x,z,0);
                relief.heights[row * SIDE + col] = (short) Math.round(PlanetCoast.height(scale,x,y,z,0,salt));
            }
        }
        return relief;
    }

    private double project(int x, int z, double offset) {
        double r = scale.earthRadius() + offset;
        return scale.earthCenterY() + Math.sqrt(r*r - (double)x*x - (double)z*z);
    }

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
        short h = elevation(x,z);
        if (scale == null || h == SurfaceSection.NO_HEIGHT) return h;
        return (short)Math.round(project(x,z,Math.max(-1,h)));
    }

    public short elevation(int x, int z) {
        if (x < -RADIUS || x > RADIUS || z < -RADIUS || z > RADIUS) return SurfaceSection.NO_HEIGHT;
        int i = lower(x), j = lower(z), k = j * SIDE + i;
        double u = weight(x, i), v = weight(z, j);
        double north = heights[k] * (1 - u) + heights[k + 1] * u;
        double south = heights[k + SIDE] * (1 - u) + heights[k + SIDE + 1] * u;
        return (short) Math.round(north * (1 - v) + south * v);
    }

    public byte[] encode() {
        ByteBuffer b = ByteBuffer.allocate(BYTES);
        if (scale == null) b.asShortBuffer().put(heights);
        else {
            // Same 8450-byte packet. Use an explicit scale tag, independent of enum order.
            int tag = 0x8000 | (scale.earthDiameter()/64000 << 8);
            for (short h : heights) b.putShort((short)(tag | (h+64)));
        }
        return b.array();
    }

    public static EarthRelief decode(byte[] bytes) {
        if (bytes.length != BYTES) throw new IllegalArgumentException("Invalid relief size");
        var buf = ByteBuffer.wrap(bytes);
        if (bytes[0] < 0) {
            int tag = bytes[0] & 255;
            PlanetScale scale = switch (tag) {
                case 0x81 -> PlanetScale.LIGHT;
                case 0x82 -> PlanetScale.MEDIUM;
                case 0x84 -> PlanetScale.REALISM;
                case 0x88 -> PlanetScale.EXTREME;
                default -> throw new IllegalArgumentException("Unknown coast profile");
            };
            var coast = new EarthRelief(scale);
            for (int i = 0; i < coast.heights.length; i++) {
                int word = buf.getShort() & 65535;
                int h = (word & 255) - 64;
                if ((word >>> 8) != tag || h < -34 || h > 36)
                    throw new IllegalArgumentException("Invalid coast sample");
                coast.heights[i] = (short)h;
            }
            return coast;
        }
        var relief = new EarthRelief();
        buf.asShortBuffer().get(relief.heights);
        for (short h : relief.heights)
            if (h < 0 || h > 320) throw new IllegalArgumentException("Invalid ground height");
        return relief;
    }
}
