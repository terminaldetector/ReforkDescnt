package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.world.level.PlanetCoast;
import com.terminaldetector.drmd.world.level.PlanetScale;
import java.nio.ByteBuffer;
import java.util.OptionalLong;
import java.util.concurrent.CancellationException;
import java.util.zip.CRC32;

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
    private final short[] heights;
    private final int flatColour;
    public static final int FLAT_BYTES = 8;
    public static final int FLAT_TAG = 0xfa71;

    private EarthRelief(short y, int colour) {
        scale = null;
        salt = OptionalLong.empty();
        heights = new short[]{y};
        flatColour = colour;
    }

    public static EarthRelief flat(int y, int colour) {
        if (y <= SurfaceSection.NO_HEIGHT || y > Short.MAX_VALUE || (colour & ~0xffffff) != 0)
            throw new IllegalArgumentException("Invalid flat horizon");
        return new EarthRelief((short)y, colour);
    }

    public boolean flat() { return heights.length == 1; }
    public int flatColour() { return flatColour; }

    // Older grids store absolute Y. For spherical worlds use radial elevations:
    // an ocean at a large X/Z can be kilometres below Y=0 even near the pole.
    private final PlanetScale scale;
    private final OptionalLong salt;
    private EarthRelief() { this(null, OptionalLong.empty()); }
    private EarthRelief(PlanetScale scale, OptionalLong salt) {
        this.scale = scale;
        this.salt = salt;
        heights = new short[SIDE * SIDE];
        flatColour = 0;
    }

    public OptionalLong coastSalt(PlanetScale expected) {
        return expected == scale ? salt : OptionalLong.empty();
    }

    public boolean spherical() { return scale != null; }

    /** The local survey grid covers the landing hemisphere. Old packets without
     * a coast salt keep their original colours rather than guessing the ice front. */
    public int polarTint(int x, int z, double elevation, int colour) {
        if (scale == null || salt.isEmpty() || elevation == SurfaceSection.NO_HEIGHT) return colour;
        double r = scale.earthRadius();
        double north = Math.sqrt(Math.max(0, r*r - (double)x*x - (double)z*z))/r;
        return PlanetCoast.polarTint(scale, salt.getAsLong(), x, north, z, elevation, colour);
    }

    /** Colour at the same point on the reference sphere used by coastElevation. */
    public int coastColour(int x, int z, float h) {
        if (!canRefine() || h == SurfaceSection.NO_HEIGHT) return -1;
        double r = scale.earthRadius();
        double north = Math.sqrt(Math.max(0, r*r - (double)x*x - (double)z*z))/r;
        return com.terminaldetector.drmd.world.level.PlanetSurfacePalette.sample(scale, salt.getAsLong(), x, north, z, h);
    }

    static EarthRelief coast(PlanetScale scale, long salt) {
        var relief = new EarthRelief(scale, OptionalLong.of(salt));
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

    /** Only a verified server salt can refine unsurveyed terrain. Older packets keep
     * their original height grid. This is a drawing estimate, never collision data. */
    public boolean canRefine() { return scale != null && salt.isPresent(); }

    public float coastElevation(int x, int z) {
        if (!canRefine() || x < -RADIUS || x > RADIUS || z < -RADIUS || z > RADIUS)
            return elevation(x,z);
        return (float) PlanetCoast.height(scale,x,project(x,z,0),z,0,salt.getAsLong());
    }

    public float surfaceY(int x, int z, float elevation) {
        if (scale == null || elevation == SurfaceSection.NO_HEIGHT) return elevation;
        // Local relief follows the block lattice. Preserve the continuous sea radius
        // and do not quantise the planet curvature itself into concentric steps.
        return (float)project(x,z,Math.max(-1,Math.floor(elevation)));
    }

    public short height(int x, int z) {
        short h = elevation(x,z);
        if (scale == null || h == SurfaceSection.NO_HEIGHT) return h;
        return (short)Math.round(project(x,z,Math.max(-1,h)));
    }

    public short elevation(int x, int z) {
        if (flat()) return heights[0];
        if (x < -RADIUS || x > RADIUS || z < -RADIUS || z > RADIUS) return SurfaceSection.NO_HEIGHT;
        int i = lower(x), j = lower(z), k = j * SIDE + i;
        double u = weight(x, i), v = weight(z, j);
        double north = heights[k] * (1 - u) + heights[k + 1] * u;
        double south = heights[k + SIDE] * (1 - u) + heights[k + SIDE + 1] * u;
        return (short) Math.round(north * (1 - v) + south * v);
    }

    // Spherical elevations are encoded as 30..100. Bit 7 of the low byte was always
    // zero. Use it on 104 samples, preserving every scale tag and elevation exactly.
    // Bits are MSB first: version, 64-bit noise salt, CRC32 of the first 72 words.
    private static final int SALT_V1 = 0xc1;
    private static final int CHECK_START = Byte.SIZE + Long.SIZE;
    private static final int META_END = CHECK_START + Integer.SIZE;

    private static void writeBits(byte[] data, int start, int count, long value) {
        for (int i = 0; i < count; i++) {
            int bit = (int)(value >>> (count - 1 - i)) & 1;
            data[2 * (start + i) + 1] |= (byte)(bit << 7);
        }
    }

    private static long readBits(byte[] data, int start, int count) {
        long value = 0;
        for (int i = 0; i < count; i++)
            value = (value << 1) | (data[2 * (start + i) + 1] < 0 ? 1 : 0);
        return value;
    }

    private static long checksum(byte[] data) {
        var crc = new CRC32();
        crc.update(data, 0, 2 * CHECK_START);
        return crc.getValue();
    }

    public byte[] encode() {
        if (flat()) return ByteBuffer.allocate(FLAT_BYTES).putShort((short)FLAT_TAG)
                .putShort(heights[0]).putInt(flatColour).array();
        ByteBuffer b = ByteBuffer.allocate(BYTES);
        if (scale == null) b.asShortBuffer().put(heights);
        else {
            // Same 8450-byte packet. Use an explicit scale tag, independent of enum order.
            int tag = 0x8000 | (scale.earthDiameter()/64000 << 8);
            for (short h : heights) b.putShort((short)(tag | (h+64)));
            if (salt.isPresent()) {
                writeBits(b.array(), 0, Byte.SIZE, SALT_V1);
                writeBits(b.array(), Byte.SIZE, Long.SIZE, salt.getAsLong());
                writeBits(b.array(), CHECK_START, Integer.SIZE, checksum(b.array()));
            }
        }
        return b.array();
    }

    public static EarthRelief decode(byte[] bytes) {
        if (bytes.length == FLAT_BYTES) {
            var flat = ByteBuffer.wrap(bytes);
            if (Short.toUnsignedInt(flat.getShort()) != FLAT_TAG) throw new IllegalArgumentException("Invalid flat tag");
            return flat(flat.getShort(), flat.getInt());
        }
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
            long version = readBits(bytes, 0, Byte.SIZE);
            OptionalLong salt = OptionalLong.empty();
            if (version != 0) {
                if (version != SALT_V1 || readBits(bytes, CHECK_START, Integer.SIZE) != checksum(bytes))
                    throw new IllegalArgumentException("Invalid coast metadata");
                salt = OptionalLong.of(readBits(bytes, Byte.SIZE, Long.SIZE));
            }
            var coast = new EarthRelief(scale, salt);
            for (int i = 0; i < coast.heights.length; i++) {
                int word = buf.getShort() & 65535;
                int h = (word & (salt.isPresent() && i < META_END ? 127 : 255)) - 64;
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
