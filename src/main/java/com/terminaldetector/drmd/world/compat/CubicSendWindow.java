package com.terminaldetector.drmd.world.compat;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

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
    private final Probe probe;
    private long[] ranks = new long[0];
    private long lastSection = Long.MIN_VALUE;
    private int retryClock, retryRow;

    private CubicSendWindow(LongOpenHashSet ready, MethodHandle distance, Probe probe) {
        this.ready = ready;
        this.distance = distance;
        this.probe = probe;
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
            return queue == null ? null : new CubicSendWindow(queue, score.bindTo(sender), Probe.bind(sender, lookup));
        } catch (Throwable unavailable) {
            if (unavailable instanceof Error fatal && !(fatal instanceof LinkageError)) throw fatal;
            return null;
        }
    }

    /** A column may briefly have no live chunk when its notification arrives.
     * BCC then clears unchecked, leaving the cube pending until another event.
     * Re-enter only its normal canSend path, never add directly to ready. */
    private record Probe(MethodHandle player, LongOpenHashSet sentColumns,
                         LongOpenHashSet pendingSend, LongArrayList unchecked) {
        static Probe bind(Object sender, MethodHandles.Lookup lookup) throws Throwable {
            var owner = lookup.lookupClass();
            try {
                return new Probe(lookup.findGetter(owner, "player", ServerPlayerEntity.class).bindTo(sender),
                        (LongOpenHashSet)lookup.findGetter(owner, "sentColumns", LongOpenHashSet.class).invoke(sender),
                        (LongOpenHashSet)lookup.findGetter(owner, "pendingSend", LongOpenHashSet.class).invoke(sender),
                        (LongArrayList)lookup.findGetter(owner, "unchecked", LongArrayList.class).invoke(sender));
            } catch (NoSuchFieldException | IllegalAccessException unavailable) {
                return null;
            }
        }
    }

    /** Called at tick return, after BCC drained unchecked and handled backpressure. */
    public void retryNearby() {
        if (probe == null || probe.pendingSend.isEmpty() || probe.sentColumns.isEmpty()
                || !probe.unchecked.isEmpty() || probe.pendingSend.size() == ready.size()) return;
        ServerPlayerEntity player;
        try {
            // The sender instance can survive a player respawn.
            player = (ServerPlayerEntity) probe.player.invokeExact();
        } catch (Error | RuntimeException failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("Cannot read BCC sender player", failure);
        }
        if (player == null || player.isRemoved()) return;
        int x = player.getBlockX() >> 4, y = player.getBlockY() >> 4, z = player.getBlockZ() >> 4;
        long section = ChunkSectionPos.asLong(x,y,z);
        // Crossing a boundary must not wait up to four ticks for a stationary retry.
        if (section == lastSection && ++retryClock < 4) return;
        lastSection = section;
        retryClock = 0;
        queueNearby(x,y,z,probe.sentColumns,probe.pendingSend,ready,probe.unchecked);
        var velocity = player.hasVehicle() ? player.getVehicle().getVelocity() : player.getVelocity();
        queueAhead(player.getPos(),velocity,retryRow,probe.sentColumns,probe.pendingSend,ready,probe.unchecked);
        retryRow = (retryRow+1)%81;
    }

    /** Both vanilla entity velocities and the 6DoF publication use blocks/tick.
     * Look half a second ahead, then revisit one row of nearby missed arrivals
     * even after the pilot stops. This never requests generation, adds a ticket,
     * modifies the ready set, or sends a cube outside BCC's own subscription. */
    static void queueAhead(Vec3d feet, Vec3d velocity, int row, LongOpenHashSet sentColumns,
                           LongOpenHashSet pending, LongOpenHashSet ready, LongArrayList unchecked) {
        double speed = velocity.length();
        if (Double.isFinite(speed) && speed > .1) {
            double ticks = Math.min(10.0, 48.0 / speed);
            int x = MathHelper.floor(feet.x + ticks * velocity.x) >> 4;
            int y = MathHelper.floor(feet.y + ticks * velocity.y) >> 4;
            int z = MathHelper.floor(feet.z + ticks * velocity.z) >> 4;
            queueNearby(x,y,z,sentColumns,pending,ready,unchecked);
        }
        int x = MathHelper.floor(feet.x) >> 4, y = MathHelper.floor(feet.y) >> 4;
        int z = (MathHelper.floor(feet.z) >> 4) - 4 + row%9;
        // Rotate the first column of each pass, so unready cubes on one edge
        // cannot indefinitely consume the retry budget of the opposite edge.
        for (int i = 0; i < 9 && unchecked.size()<64; i++) {
            int column = x-4+(i+row/9)%9;
            if (!sentColumns.contains(ChunkPos.toLong(column,z))) continue;
            for (int high = y-4; high <= y+4 && unchecked.size()<64; high++)
                retry(ChunkSectionPos.asLong(column,high,z),pending,ready,unchecked);
        }
    }

    private static void retry(long key, LongOpenHashSet pending, LongOpenHashSet ready, LongArrayList unchecked) {
        if (pending.contains(key) && !ready.contains(key) && !unchecked.contains(key)) unchecked.add(key);
    }

    static void queueNearby(int px, int py, int pz, LongOpenHashSet sentColumns, LongOpenHashSet pending,
                            LongOpenHashSet ready, LongArrayList unchecked) {
        // BCC 0.1.1 CubePos uses SectionPos packing, including in HUGE worlds.
        for (int x = px - 1; x <= px + 1; x++) {
            for (int z = pz - 1; z <= pz + 1; z++) {
                if (!sentColumns.contains(ChunkPos.toLong(x, z))) continue;
                for (int y = py - 1; y <= py + 1; y++) {
                    long key = ChunkSectionPos.asLong(x, y, z);
                    retry(key,pending,ready,unchecked);
                }
            }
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
