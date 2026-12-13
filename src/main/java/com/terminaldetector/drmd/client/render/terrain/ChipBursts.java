package com.terminaldetector.drmd.client.render.terrain;

import java.util.Arrays;
import java.util.function.IntFunction;

/**
 * One tick of client-side carving deltas. Keep only the nearest potential births, including
 * when the network delivers distant cuts first. Owner identity distinguishes two blocks
 * occupying the same coordinate before and after a replacement.
 */
final class ChipBursts<T> {
    private final T[] owners;
    private final double[] distances = new double[ChipBudget.MAX_BIRTHS];
    private final long[] removed = new long[ChipBudget.MAX_BIRTHS];
    private int size;

    ChipBursts(IntFunction<T[]> storage) { owners = storage.apply(distances.length); }

    void offer(T owner, long lost, double distanceSq) {
        if (lost == 0 || !Double.isFinite(distanceSq) || distanceSq < 0) return;
        if (size == owners.length && distanceSq > distances[size - 1]) return;
        int index = size;
        for (int i = 0; i < size; ++i) {
            if (owners[i] == owner) {
                // Use the original priority until flush. Repeated cuts cost one field sample.
                removed[i] |= lost;
                return;
            }
            if (index == size && distances[i] > distanceSq) index = i;
        }
        if (index == owners.length) return;
        if (size < owners.length) ++size;
        int moves = size - index - 1;
        if (moves > 0) {
            System.arraycopy(owners, index, owners, index + 1, moves);
            System.arraycopy(distances, index, distances, index + 1, moves);
            System.arraycopy(removed, index, removed, index + 1, moves);
        }
        owners[index] = owner;
        distances[index] = distanceSq;
        removed[index] = lost;
    }

    int size() { return size; }
    T owner(int index) { return owners[index]; }
    long lost(int index, long finalMask) {
        // A repair may arrive before the client tick, without another subtraction packet.
        return finalMask == 0 ? 0 : removed[index] & ~finalMask;
    }

    void clear() {
        Arrays.fill(owners, 0, size, null);
        size = 0;
    }
}
