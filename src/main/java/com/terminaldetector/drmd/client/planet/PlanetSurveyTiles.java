package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import com.terminaldetector.drmd.world.store.SurfaceRelief;
import com.terminaldetector.drmd.world.store.SurfaceChart;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.BitSet;

/**
 * A bounded, signed-coordinate cache of measured surface colours and elevations.
 * Each packet replaces its entire slot, including cells which became unknown.
 * The shader checks the absolute section coordinates before using any colour.
 */
public final class PlanetSurveyTiles {
    public static final int SIDE = 16;
    public static final int WIDTH = SurfaceSection.CELLS;
    // Linear mip rows must match cubism_planet.fsh. Keep one absolute key per tile.
    private static final int COARSE = WIDTH / 4, MIDDLE = WIDTH / 2;
    static final int MIDDLE_ROW = WIDTH + COARSE * COARSE / WIDTH;
    static final int ELEVATION_ROW = MIDDLE_ROW + MIDDLE * MIDDLE / WIDTH + 1;
    public static final int HEIGHT = ELEVATION_ROW + WIDTH;
    // Disjoint signed 1025-section ranges. A nonzero offset also moves a
    // different chart to a different atlas slot for the same (u,v).
    public static final int TAG_STRIDE = 1027;
    private final Tile[] slots = new Tile[SIDE * SIDE];
    private final BitSet pending = new BitSet(slots.length);
    private int cursor;
    private long epoch;
    private long focus = Long.MIN_VALUE;
    private int focusX, focusZ;

    synchronized void clear() {
        Arrays.fill(slots, null);
        pending.clear();
        cursor = 0;
        focus = Long.MIN_VALUE;
        epoch++;
    }

    public synchronized long epoch() { return epoch; }

    /** Keep the active 3x3 survey ahead of modulo collisions with the opposite
     * hemisphere or older XZ packets. Re-entering an area also restores slots
     * from the immutable client window without asking the server to resend. */
    synchronized void focus(long key, java.util.function.LongFunction<SurfaceSection> lookup) {
        if (focus == key) return;
        focus=key;
        focusX=SectionKey.sectionX(key) + TAG_STRIDE*SurfaceChart.tag(key);
        focusZ=SectionKey.sectionZ(key);
        for (int du=-1;du<=1;du++) for (int dv=-1;dv<=1;dv++) {
            long nearby=SectionKey.of(0,SectionKey.sectionX(key)+du,SectionKey.sectionY(key),focusZ+dv);
            SurfaceSection tile=lookup.apply(nearby);
            if (tile!=null && at(focusX+du,focusZ+dv)!=tile) receive(nearby,tile);
        }
    }

    private boolean focused(int x,int z) {
        return focus!=Long.MIN_VALUE && Math.abs(x-focusX)<=1 && Math.abs(z-focusZ)<=1;
    }

    void receive(long key, SurfaceSection section) {
        receive(key,section,false);
    }

    synchronized void receive(long key, SurfaceSection section, boolean unchanged) {
        if (SectionKey.level(key) != 0 || !SectionKey.isColumn(key) && SurfaceChart.tag(key)==0) return;
        int x = SectionKey.sectionX(key), z = SectionKey.sectionZ(key);
        // Even Extreme has radius 256000. Never truncate remote signed keys.
        if (Math.abs(x) > 512 || Math.abs(z) > 512) return;
        x += TAG_STRIDE * SurfaceChart.tag(key);
        int slot = slot(x,z);
        Tile old = slots[slot];
        boolean sameKey = old != null && old.x == x && old.z == z;
        if (old!=null && !sameKey && focused(old.x,old.z)) return;
        if (unchanged && sameKey) return;
        slots[slot] = new Tile(slot, x, z, section);
        pending.set(slot);
        // A reused atlas slot can expose an old neighbour and occlude a new one.
        if (old != null && !sameKey) refreshEdges(old.x, old.z, old.section, null);
        refreshEdges(x, z, sameKey ? old.section : null, section);
    }

    synchronized void expire(long key) {
        if (SectionKey.level(key)!=0) return;
        int x=SectionKey.sectionX(key) + TAG_STRIDE*SurfaceChart.tag(key), z=SectionKey.sectionZ(key);
        if (at(x,z)!=null) receive(key,new SurfaceSection());
    }

    private static int slot(int x,int z) {
        return Math.floorMod(z, SIDE) * SIDE + Math.floorMod(x, SIDE);
    }

    private SurfaceSection at(int x,int z) {
        Tile tile = slots[slot(x,z)];
        return tile != null && tile.x == x && tile.z == z ? tile.section : null;
    }

    private void refreshEdges(int x,int z,SurfaceSection old,SurfaceSection next) {
        for (int face = 0; face < 4; face++) {
            int dx = face == 0 ? -1 : face == 1 ? 1 : 0;
            int dz = face == 2 ? -1 : face == 3 ? 1 : 0;
            if (at(x+dx,z+dz) == null) continue;
            for (int i = 0; i < WIDTH; i++) {
                int u = dx == 0 ? i : dx < 0 ? 0 : WIDTH-1;
                int v = dz == 0 ? i : dz < 0 ? 0 : WIDTH-1;
                float before = old == null ? SurfaceSection.NO_HEIGHT : old.surfaceY(u,v);
                float after = next == null ? SurfaceSection.NO_HEIGHT : next.surfaceY(u,v);
                if (before == after) continue;
                pending.set(slot(x+dx,z+dz));
                break;
            }
        }
    }

    /** A resource reload invalidates the texture while observations remain valid. */
    public synchronized void replay() {
        for (int i = 0; i < slots.length; i++) if (slots[i] != null) pending.set(i);
    }

    public synchronized Tile poll() {
        int index = pending.nextSetBit(cursor);
        if (index < 0) index = pending.nextSetBit(0);
        if (index < 0) return null;
        cursor = index + 1;
        pending.clear(index);
        var t = slots[index];
        return new Tile(index, t.x, t.z, t.section, at(t.x-1,t.z), at(t.x+1,t.z),
                at(t.x,t.z-1), at(t.x,t.z+1));
    }

    /** Ownership of a published SurfaceSection never changes on the client. */
    public record Tile(int slot, int x, int z, SurfaceSection section, SurfaceSection west,
                       SurfaceSection east, SurfaceSection north, SurfaceSection south) {
        public Tile(int slot, int x, int z, SurfaceSection section) {
            this(slot, x, z, section, null, null, null, null);
        }

        private static float wall(SurfaceSection adjacent, int u, int v, float floor) {
            if (adjacent == null) return 0;
            // SurfaceSection wraps local indices. Never wrap to the opposite edge of this tile.
            return Math.clamp(adjacent.surfaceY(u,v) - floor, 0f, (float) SectionKey.BASE_CELL);
        }

        /** Retain shallow cuts and shade measured crater walls even if every cell has the
         * same material. Four full-height walls attenuate at most a quarter of the albedo.
         * Unknown terrain contributes no shadow and never becomes an opaque observation. */
        private int shaded(int u,int v) {
            float floor = section.surfaceY(u,v);
            float rise = wall(u == 0 ? west : section,u-1,v,floor)
                    + wall(u == WIDTH-1 ? east : section,u+1,v,floor)
                    + wall(v == 0 ? north : section,u,v-1,floor)
                    + wall(v == WIDTH-1 ? south : section,u,v+1,floor);
            float loss = 256f * SurfaceRelief.mean(section.relief(u,v)) + 4f * rise;
            return SurfaceRelief.shade(section.colour(u,v), loss);
        }

        public ByteBuffer encode(ByteBuffer bytes) {
            bytes.clear();
            // Both filters accumulate observations directly. Averaging the 32m colours
            // again at 64m would give one lone observation as much weight as four.
            int[] sums = new int[(COARSE * COARSE + MIDDLE * MIDDLE) * 4];
            for (int v = 0; v < WIDTH; v++) {
                for (int u = 0; u < WIDTH; u++) {
                    if (!section.known(u, v)) {
                        bytes.putInt(0);
                        continue;
                    }
                    int rgb = shaded(u, v);
                    int i = ((v >> 2) * COARSE + (u >> 2)) * 4;
                    int j = (COARSE * COARSE + (v >> 1) * MIDDLE + (u >> 1)) * 4;
                    for (int c = 0; c < 3; c++) {
                        int value = (rgb >> (16 - c * 8)) & 255;
                        bytes.put((byte)value);
                        sums[i+c] += value;
                        sums[j+c] += value;
                    }
                    sums[i+3]++;
                    sums[j+3]++;
                    bytes.put((byte)255);
                }
            }
            // Two rows of 64m, eight rows of 32m. Slots never filter across a key.
            for (int i = 0; i < sums.length; i += 4) {
                int count = sums[i+3];
                if (count == 0) bytes.putInt(0);
                else {
                    int area = i < COARSE * COARSE * 4 ? 16 : 4;
                    for (int c = 0; c < 3; c++) bytes.put((byte)(sums[i+c] / count));
                    bytes.put((byte)((255 * count + area / 2) / area));
                }
            }
            bytes.put((byte)x).put((byte)((x + 32768) >> 8));
            bytes.put((byte)z).put((byte)((z + 32768) >> 8));
            while (bytes.position() < 4 * WIDTH * ELEVATION_ROW) bytes.putInt(0);
            // Two explicit bytes of signed quarter-block radial altitude.
            // Alpha identifies observations. Zero altitude itself is valid.
            for (int v=0; v<WIDTH; v++) for (int u=0; u<WIDTH; u++) {
                if (!section.known(u,v)) { bytes.putInt(0); continue; }
                int q = Math.clamp(Math.round(4*section.reliefY(u,v)),-32768,32767)+32768;
                bytes.put((byte)q).put((byte)(q >>> 8)).put((byte)0).put((byte)255);
            }
            return bytes.flip();
        }
    }
}
