package com.terminaldetector.drmd.world.compat;

import java.util.BitSet;

/** Server-thread index into ChunkHolder's own update array. A single dirty section,
 * even 48,000 sections above the bottom, does not allocate a full-height bit set. */
public final class PendingBlockSections {
    private int single = -1;
    private BitSet multiple;

    public void mark(int index) {
        if (multiple == null) {
            if (single < 0 || single == index) {
                single = index;
                return;
            }
            multiple = new BitSet(Math.max(single, index) + 1);
            multiple.set(single);
            single = -1;
        }
        multiple.set(index);
    }

    /** Consume only the current bit. Marks behind the cursor belong to the next flush. */
    public int takeNext(int from, int end) {
        if (multiple == null) {
            if (single < from) return end;
            int next = single;
            single = -1;
            return next;
        }
        int next = multiple.nextSetBit(from);
        if (next < 0) return end;
        multiple.clear(next);
        return next;
    }

    public boolean hasPending() {
        return single >= 0 || multiple != null && !multiple.isEmpty();
    }
}
