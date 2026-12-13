package com.terminaldetector.drmd.hyrender.render;

import java.util.Arrays;

/**
 * Render-thread index for an atlas of immutable 4³ masks. Slot numbers are
 * stable through the current frame. Reacquire them after each beginFrame().
 */
public final class BrickPages {
    @FunctionalInterface
    public interface Uploader {
        /** Synchronously populate the slot without re-entering the index. */
        void upload(int slot, long mask, int octants);
    }

    // Both the hash chains and the LRU list use the atlas slot as the node ID.
    private final int[] buckets, chain, previous, next;
    private final long[] masks, lastFrame;
    private int uploadBudget;
    private int oldest, newest, size, uploads;
    private long frame;

    public BrickPages(int capacity, int uploadBudget) {
        if (capacity < 1 || capacity > 4096) throw new IllegalArgumentException("capacity must be 1..4096");
        if (uploadBudget < 0) throw new IllegalArgumentException("negative upload budget");
        this.uploadBudget = uploadBudget;
        buckets = new int[Integer.highestOneBit(2 * capacity - 1) << 1];
        chain = new int[capacity];
        previous = new int[capacity];
        next = new int[capacity];
        masks = new long[capacity];
        lastFrame = new long[capacity];
        clear();
    }

    /** Invalidate the entire index when the GPU atlas is replaced. */
    public void clear() {
        Arrays.fill(buckets, -1);
        Arrays.fill(lastFrame, 0);
        oldest = 0;
        newest = masks.length - 1;
        for (int i = 0; i <= newest; i++) {
            previous[i] = i - 1;
            next[i] = i + 1;
        }
        next[newest] = -1;
        size = uploads = 0;
        frame = 1;
    }

    public void beginFrame() { beginFrame(uploadBudget); }

    /** Changing the transfer rate does not evict resident pages or invalidate their slot IDs. */
    public void beginFrame(int uploadBudget) {
        if (uploadBudget < 0) throw new IllegalArgumentException("negative upload budget");
        this.uploadBudget = uploadBudget;
        frame++;
        uploads = 0;
    }

    public int size() { return size; }

    /** Attempts this frame, including failed transfers that consumed budget. */
    public int uploads() { return uploads; }

    /** Return a pinned atlas slot, or -1 if no page can be uploaded this frame. */
    public int acquire(long mask, Uploader uploader) {
        int bucket = bucket(mask);
        for (int slot = buckets[bucket]; slot != -1; slot = chain[slot]) {
            if (masks[slot] == mask) return pin(slot);
        }

        // Empty slots precede stale slots, which precede this frame's pinned tail.
        int slot = oldest;
        if (uploads >= uploadBudget || lastFrame[slot] == frame) return -1;
        if (lastFrame[slot] != 0) {
            // A failing transfer can partially overwrite the old contents.
            unlink(slot);
            lastFrame[slot] = 0;
            size--;
        }
        uploads++;
        uploader.upload(slot, mask, octants(mask));
        masks[slot] = mask;
        chain[slot] = buckets[bucket];
        buckets[bucket] = slot;
        size++;
        return pin(slot);
    }

    private int pin(int slot) {
        lastFrame[slot] = frame;
        if (slot != newest) {
            int before = previous[slot], after = next[slot];
            if (before == -1) oldest = after;
            else next[before] = after;
            previous[after] = before;
            previous[slot] = newest;
            next[slot] = -1;
            next[newest] = slot;
            newest = slot;
        }
        return slot;
    }

    private void unlink(int slot) {
        int bucket = bucket(masks[slot]);
        int cursor = buckets[bucket];
        if (cursor == slot) {
            buckets[bucket] = chain[slot];
        } else {
            while (chain[cursor] != slot) cursor = chain[cursor];
            chain[cursor] = chain[slot];
        }
    }

    private int bucket(long key) {
        // Mix high and low slices independently even for repeated voxel layers.
        key = (key ^ (key >>> 33)) * 0xff51afd7ed558ccdL;
        key = (key ^ (key >>> 33)) * 0xc4ceb9fe1a85ec53L;
        return (int)(key ^ (key >>> 33)) & (buckets.length - 1);
    }

    private static int octants(long mask) {
        // Collapse each 2³ group into its even x,z,y corner, then pack in grid order.
        mask |= mask >>> 1;
        mask |= mask >>> 4;
        mask |= mask >>> 16;
        return (int)Long.compress(mask, 0x0000050500000505L);
    }
}
