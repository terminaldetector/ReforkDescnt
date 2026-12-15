package com.terminaldetector.drmd.world.compat;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Bounded nearest-first selection for one native BCC sender. Only the ranking
 * step changes. The sender still owns its ready set, membership checks, tick
 * limit, light packets, channel backpressure and removal after a successful send.
 */
public final class CubicSendWindow {
    public static final String BCC_VERSION = "0.1.1+mc1.21.1";
    private final LongOpenHashSet ready;
    private final MethodHandle distance;
    private long[] ranks = new long[0];

    private CubicSendWindow(LongOpenHashSet ready, MethodHandle distance) {
        this.ready = ready;
        this.distance = distance;
    }

    /**
     * The injected method supplies its own lookup so no module opens, private
     * shadows or BCC types are required. The ready set is final in this version.
     * Bind the provider's distance function, including its portal/vertical rules.
     */
    public static CubicSendWindow attach(Object sender, MethodHandles.Lookup lookup, String version) {
        if (!BCC_VERSION.equals(version) || sender.getClass() != lookup.lookupClass()) return null;
        Class<?> owner = lookup.lookupClass();
        try {
            var getter = lookup.findGetter(owner, "ready", LongOpenHashSet.class).bindTo(sender);
            var score = lookup.findVirtual(owner, "distance", MethodType.methodType(int.class, long.class));
            LongOpenHashSet queue = (LongOpenHashSet) getter.invokeExact();
            return queue == null ? null : new CubicSendWindow(queue, score.bindTo(sender));
        } catch (Throwable unavailable) {
            if (unavailable instanceof Error fatal && !(fatal instanceof LinkageError)) throw fatal;
            return null;
        }
    }

    /** Null leaves the original path in place, including its tiny-queue shortcut. */
    public long[] select(int limit) {
        if (limit < 1 || limit > 1024 || ready.size() < Math.max(256, 4 * limit)) return null;
        if (ranks.length < limit) ranks = new long[limit];
        long[] keys = new long[limit];
        var iterator = ready.iterator();
        // Rank the first K entries, then maintain a max heap whose root is the
        // worst retained entry. Ties always resolve in the ready set's order.
        for (int i = 0; i < limit; i++) {
            keys[i] = iterator.nextLong();
            ranks[i] = rank(keys[i], i);
        }
        for (int i = (limit >>> 1) - 1; i >= 0; i--) sift(keys, i, limit, ranks[i], keys[i]);
        int sequence = limit;
        while (iterator.hasNext()) {
            long cube = iterator.nextLong();
            long rank = rank(cube, sequence++);
            if (rank < ranks[0]) sift(keys, 0, limit, rank, cube);
        }
        // Drain in place, so only the returned packet keys are allocated per pass.
        for (int remaining = limit - 1; remaining > 0; remaining--) {
            long tail = keys[remaining];
            keys[remaining] = keys[0];
            sift(keys, 0, remaining, ranks[remaining], tail);
        }
        return keys;
    }

    private long rank(long cube, int sequence) {
        try {
            int priority = (int) distance.invokeExact(cube);
            return ((long) priority << 32) | sequence;
        } catch (Error | RuntimeException failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("Unexpected checked exception from BCC distance", failure);
        }
    }

    private void sift(long[] keys, int at, int size, long rank, long cube) {
        for (int child = 2 * at + 1; child < size; child = 2 * at + 1) {
            if (child + 1 < size && ranks[child + 1] > ranks[child]) child++;
            if (ranks[child] <= rank) break;
            ranks[at] = ranks[child];
            keys[at] = keys[child];
            at = child;
        }
        ranks[at] = rank;
        keys[at] = cube;
    }
}
