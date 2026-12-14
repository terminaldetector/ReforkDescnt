package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.BitSet;

/**
 * A bounded, signed-coordinate cache of measured northern surface colours.
 * Each packet replaces its entire slot, including cells which became unknown.
 * The shader checks the absolute section coordinates before using any colour.
 */
public final class PlanetSurveyTiles {
    public static final int SIDE = 16;
    public static final int WIDTH = SurfaceSection.CELLS, HEIGHT = WIDTH + WIDTH / 4 + 1;
    private final Tile[] slots = new Tile[SIDE * SIDE];
    private final BitSet pending = new BitSet(slots.length);
    private int cursor;
    private long epoch;

    synchronized void clear() {
        Arrays.fill(slots, null);
        pending.clear();
        cursor = 0;
        epoch++;
    }

    public synchronized long epoch() { return epoch; }

    synchronized void receive(long key, SurfaceSection section) {
        if (SectionKey.level(key) != 0 || !SectionKey.isColumn(key)) return;
        int x = SectionKey.sectionX(key), z = SectionKey.sectionZ(key);
        // Even Extreme has radius 256000. Never truncate remote signed keys.
        if (Math.abs(x) > 512 || Math.abs(z) > 512) return;
        int slot = Math.floorMod(z, SIDE) * SIDE + Math.floorMod(x, SIDE);
        slots[slot] = new Tile(slot, x, z, section);
        pending.set(slot);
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
        return slots[index];
    }

    /** Ownership of a published SurfaceSection never changes on the client. */
    public record Tile(int slot, int x, int z, SurfaceSection section) {
        public ByteBuffer encode(ByteBuffer bytes) {
            bytes.clear();
            int[] sums = new int[8 * 8 * 4];
            for (int v = 0; v < WIDTH; v++) {
                for (int u = 0; u < WIDTH; u++) {
                    if (!section.known(u, v)) {
                        bytes.putInt(0);
                        continue;
                    }
                    int rgb = section.colour(u, v);
                    int i = ((v >> 2) * 8 + (u >> 2)) * 4;
                    for (int c = 0; c < 3; c++) {
                        int value = (rgb >> (16 - c * 8)) & 255;
                        bytes.put((byte)value);
                        sums[i+c] += value;
                    }
                    sums[i+3]++;
                    bytes.put((byte)255);
                }
            }
            // One independently filtered 64-block mip. Never sample a neighbour
            // whose slot may belong to a completely different part of Earth.
            for (int v = 0; v < 8; v++) {
                for (int u = 0; u < 8; u++) {
                    int i = (v * 8 + u) * 4, count = sums[i+3];
                    if (count == 0) bytes.putInt(0);
                    else {
                        for (int c = 0; c < 3; c++) bytes.put((byte)(sums[i+c] / count));
                        bytes.put((byte)((255 * count + 8) / 16));
                    }
                }
                while (bytes.position() % (4 * WIDTH) != 0) bytes.putInt(0);
            }
            bytes.put((byte)x).put((byte)((x + 32768) >> 8));
            bytes.put((byte)z).put((byte)((z + 32768) >> 8));
            while (bytes.position() < 4 * WIDTH * HEIGHT) bytes.putInt(0);
            return bytes.flip();
        }
    }
}
