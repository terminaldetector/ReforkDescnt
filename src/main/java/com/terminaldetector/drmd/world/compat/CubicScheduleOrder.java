package com.terminaldetector.drmd.world.compat;

import java.util.Arrays;

/**
 * Group the native scheduler's priority words by distance ring. The low half is
 * the original queue index, so stable grouping exactly preserves ties. Neither
 * the priority computation nor the per-pass generation deadline changes.
 */
public final class CubicScheduleOrder {
    private static final int LAST_RING = 255, MAX_PENDING = 4096;
    private final int[] cursor = new int[LAST_RING + 1];
    private long[] scratch;

    /** False means the caller must use the provider's own sort on the untouched range. */
    public boolean group(long[] words, int from, int end) {
        if (from != 0 || end < 256 || end > MAX_PENDING || end > words.length) return false;
        Arrays.fill(cursor, 0);
        boolean ordered = true;
        int previous = 0;
        for (int i = 0; i < end; i++) {
            int priority = (int)(words[i] >>> 32);
            // The provider also uses MAX_VALUE when there is no current viewer.
            if ((int)words[i] != i || priority < 0 ||
                    (priority >= LAST_RING && priority != Integer.MAX_VALUE)) return false;
            if (priority < previous) ordered = false;
            previous = priority;
            cursor[Math.min(priority, LAST_RING)]++;
        }
        if (ordered) return true;
        int offset = 0;
        for (int ring = 0; ring <= LAST_RING; ring++) {
            int count = cursor[ring];
            cursor[ring] = offset;
            offset += count;
        }
        if (scratch == null) scratch = new long[MAX_PENDING];
        for (int i = 0; i < end; i++) {
            long word = words[i];
            int ring = Math.min((int)(word >>> 32), LAST_RING);
            scratch[cursor[ring]++] = word;
        }
        System.arraycopy(scratch, 0, words, 0, end);
        return true;
    }
}
