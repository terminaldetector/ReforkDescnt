package com.terminaldetector.drmd.world.store;

import java.util.LinkedHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Server-owned metadata. Only an isolated storage read and decode cross the thread
 * boundary. A slow disk can exhaust the cold queue but never blocks resident edits.
 */
final class SurfaceLookupBudget {
    static final int MAX_COLD_READS = 8;
    static final int RETRY_TICKS = 600;
    static final int MAX_IN_FLIGHT = 32;
    private static final int MAX_MISSES = 4096, MAX_READY = 128;
    private final LinkedHashMap<Long, Integer> missing = new LinkedHashMap<>();
    private final LinkedHashMap<Long, CompletableFuture<SurfaceSection>> jobs = new LinkedHashMap<>();
    private final LinkedHashMap<Long, SurfaceSection> ready = new LinkedHashMap<>();
    private final LinkedHashMap<Long, Packet> encoded = new LinkedHashMap<>();
    private record Packet(SurfaceSection source, byte[] bytes) {}
    private final Executor worker;
    private SurfaceStore store;
    private int now, remaining, submitted;
    private boolean waiting;

    SurfaceLookupBudget() {
        var pool = new ThreadPoolExecutor(1, 1, 15, TimeUnit.SECONDS, new ArrayBlockingQueue<>(MAX_IN_FLIGHT),
                Thread.ofPlatform().daemon().name("drmd-surface-read").factory());
        pool.allowCoreThreadTimeOut(true);
        worker = pool;
    }

    SurfaceLookupBudget(Executor worker) { this.worker = worker; }

    void beginPlayer(SurfaceStore current, int tick) {
        beginPlayer(current, tick, MAX_COLD_READS);
    }

    void beginPlayer(SurfaceStore current, int tick, int budget) {
        if (current != store) {
            reset();
            store = current;
        }
        now = tick;
        remaining = Math.min(budget, MAX_COLD_READS);
        submitted = 0;
        waiting = false;
        // The map is bounded, including jobs abandoned by a departing pilot.
        // Publishing here allows nearby observers to reuse the same result.
        for (var iterator = jobs.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            if (!entry.getValue().isDone()) continue;
            iterator.remove();
            publish(entry.getKey(), entry.getValue());
        }
    }

    void revisionsOnly(SurfaceStore current, int tick) {
        beginPlayer(current, tick, 0);
    }

    int submitted() { return submitted; }
    boolean waiting() { return waiting; }

    /** A pending or failed read does not give an editor permission to replace a tile. */
    boolean absent(long key) {
        return !jobs.containsKey(key) && missing.containsKey(key);
    }

    private SurfaceSection publish(long key, CompletableFuture<SurfaceSection> job) {
        if (job.isCompletedExceptionally()) return null;
        var section = job.getNow(null);
        if (section == null) {
            missing.putLast(key, now);
            if (missing.size() > MAX_MISSES) missing.pollFirstEntry();
        } else {
            missing.remove(key);
            ready.putLast(key, section);
            if (ready.size() > MAX_READY) ready.pollFirstEntry();
        }
        return section;
    }

    SurfaceSection read(long key) {
        if (store.pending(key)) return null;
        var resident = store.resident(key);
        if (resident != null) return resident;
        var snapshot = ready.get(key);
        if (snapshot != null) return snapshot;
        if (jobs.containsKey(key)) {
            waiting = true; // even if another pilot spent the disk quota
            return null;
        }
        if (remaining <= 0 || jobs.size() >= MAX_IN_FLIGHT) return null;
        Integer last = missing.get(key);
        if (last != null && now - last >= 0 && now - last < RETRY_TICKS) return null;
        SurfaceStore source = store;
        CompletableFuture<SurfaceSection> job;
        try {
            job = CompletableFuture.supplyAsync(() -> source.load(key), worker);
        } catch (RejectedExecutionException saturated) {
            remaining = 0;
            return null;
        }
        remaining--;
        submitted++;
        if (job.isDone()) return publish(key, job);
        jobs.put(key, job);
        return null;
    }

    /** The codec only reads the array. Never mutate already queued packet data. */
    byte[] packet(long key) {
        var section = read(key);
        if (section == null) return null;
        var packet = encoded.get(key);
        if (packet != null && packet.source == section) return packet.bytes;
        var bytes = section.toBytes();
        encoded.putLast(key, new Packet(section, bytes));
        if (encoded.size() > MAX_READY) encoded.pollFirstEntry();
        return bytes;
    }

    void invalidate(long key) {
        missing.remove(key);
        ready.remove(key);
        encoded.remove(key);
        // No worker-side publish: even a completion racing this invalidation is retired.
        var old = jobs.remove(key);
        if (old != null) old.cancel(false);
    }

    void reset() {
        for (var job : jobs.values()) job.cancel(false);
        jobs.clear();
        missing.clear();
        ready.clear();
        encoded.clear();
        store = null;
    }
}
