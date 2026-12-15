package com.terminaldetector.drmd.world.compat;

import java.util.HashMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** One synchronous unload pass. Never cache a 'not full' answer and never
 * manufacture an empty chunk. Only hand off the same native read once. */
public final class CubicUnloadReads<T> {
    public interface Invalidator {
        void drmd$invalidateUnloadRead(long key);
    }

    public static final int LIMIT = 8;
    private record Request<T>(Object owner, CompletableFuture<T> read) {}
    private final HashMap<Long,Request<T>> window = new HashMap<>();
    private int reads, hits, ready, invalidations;

    public synchronized boolean full() { return window.size() >= LIMIT; }

    public synchronized void offer(long key, Object owner, Supplier<CompletableFuture<T>> load) {
        if (full() || window.containsKey(key)) return;
        var read = load.get();
        if (read != null) {
            window.put(key, new Request<>(owner, read));
            reads++;
        }
    }

    public synchronized CompletableFuture<T> take(long key, Object owner) {
        var entry = window.remove(key);
        if (entry == null || entry.owner != owner || entry.read.isCompletedExceptionally()) return null;
        hits++;
        if (entry.read.isDone()) ready++;
        return entry.read;
    }

    public synchronized void invalidate(long key) {
        if (window.remove(key) != null) invalidations++;
    }

    public synchronized String report() {
        return "BCC unload reads=" + reads + " reused=" + hits + " alreadyReady=" + ready
                + " invalidated=" + invalidations;
    }
}
