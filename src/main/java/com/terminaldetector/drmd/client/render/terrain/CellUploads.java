package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.hyrender.render.BrickPages;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.BitSet;

/**
 * Render-thread staging for the page texture. One reusable direct buffer mirrors the slot layout.
 * Full consecutive rows can be submitted in one rectangle; partial rows never touch a clean page.
 */
final class CellUploads implements BrickPages.Uploader {
    static final int COLUMNS = 64;
    static final int TEXELS = 3;
    static final int WIDTH = COLUMNS * TEXELS;
    private static final int BYTES = TEXELS * 4;
    private final ByteBuffer bytes;
    private final BitSet dirty;
    private final int[] bounds;

    interface Writer {
        /** Copy synchronously. Coordinates and extents are in texels. */
        void write(int x, int y, int width, int height, ByteBuffer data);
    }

    CellUploads(int capacity) {
        bytes = ByteBuffer.allocateDirect(rows(capacity) * COLUMNS * BYTES).order(ByteOrder.LITTLE_ENDIAN);
        dirty = new BitSet(capacity);
        bounds = new int[capacity];
    }

    static int rows(int capacity) { return (capacity + COLUMNS - 1) / COLUMNS; }

    @Override public void upload(int slot, long mask, int octants) {
        bytes.putLong(slot * BYTES, mask);
        bytes.putInt(slot * BYTES + Long.BYTES, octants);
        bounds[slot] = boundsOf(mask);
        dirty.set(slot);
    }

    // One byte per axis: low nibble = minimum, high nibble = exclusive maximum.
    // Compute once per shared mask, never once per fragment or per rendered block.
    private static int boundsOf(long mask) {
        if (mask == 0) return 0;
        long layers = mask | (mask >>> 32);
        int xz = (int)(layers | (layers >>> 16)) & 0xffff;
        int xs = (xz | (xz >>> 4) | (xz >>> 8) | (xz >>> 12)) & 15;
        int x = Integer.numberOfTrailingZeros(xs) | ((32 - Integer.numberOfLeadingZeros(xs)) << 4);
        int y = (Long.numberOfTrailingZeros(mask) >>> 4) | ((4 - (Long.numberOfLeadingZeros(mask) >>> 4)) << 4);
        int z = (Integer.numberOfTrailingZeros(xz) >>> 2) | ((8 - (Integer.numberOfLeadingZeros(xz) >>> 2)) << 4);
        return x | (y << 8) | (z << 16);
    }

    int bounds(int slot) { return bounds[slot]; }

    static float edge(int bounds, int axis, int corner) {
        int shift = 8 * axis + 4 * ((corner >>> axis) & 1);
        return ((bounds >>> shift) & 15) * .25f;
    }

    boolean pending() { return !dirty.isEmpty(); }

    /** Driver failure after the proxies were queued. Recreate their complete texture
     * from the CPU mirror, including pages already consumed by an earlier draw. */
    void replay(Writer writer) {
        try {
            writer.write(0, 0, WIDTH, bytes.capacity() / (COLUMNS * BYTES), bytes);
            dirty.clear();
        } finally {
            bytes.clear();
        }
    }

    void flush(Writer writer) {
        try {
            for (int start = dirty.nextSetBit(0); start >= 0; start = dirty.nextSetBit(start)) {
                int end = dirty.nextClearBit(start);
                int column = start % COLUMNS;
                int rows = column == 0 ? (end - start) / COLUMNS : 0;
                int width = rows > 0 ? COLUMNS : Math.min(end - start, COLUMNS - column);
                int height = Math.max(1, rows);
                int stop = start + width * height;
                bytes.limit(stop * BYTES).position(start * BYTES);
                writer.write(column * TEXELS, start / COLUMNS, width * TEXELS, height, bytes);
                // A failed transfer must not mark the mask ready. Retain it for the next flush.
                dirty.clear(start, stop);
            }
        } finally {
            bytes.clear();
        }
    }
}
