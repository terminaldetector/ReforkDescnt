package com.terminaldetector.drmd.ai;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * One short attack window per observed target in this world. The first attacker can act at
 * once. Subsequent heavy attacks are staggered, with a longer opening after the third one.
 * The coordinator retains neither actor references nor target positions.
 */
final class HeavyAttackCadence {
    static final int CAPACITY = DroneSquadMailbox.CAPACITY;
    static final int SPACING = 6, BURST_SIZE = 3, RECOVERY = 16;
    private record Window(long last, int count) {}

    // Insertion order is last successful emission order, including updates.
    private final LinkedHashMap<UUID, Window> windows = new LinkedHashMap<>();
    private long clock = Long.MIN_VALUE;
    private boolean inProgress;

    boolean attempt(UUID target, long now, BooleanSupplier emit) {
        // A projectile spawn event can call back into an actor during the transaction.
        if (inProgress || target == null || now < 0) return false;
        if (now < clock) windows.clear();
        clock = now;
        var previous = windows.get(target);
        int count = 0;
        if (previous != null) {
            long age = now - previous.last;
            if (age < SPACING || (previous.count == BURST_SIZE && age < RECOVERY)) return false;
            if (age < RECOVERY) count = previous.count;
        } else if (windows.size() == CAPACITY && now - windows.firstEntry().getValue().last < RECOVERY) {
            // Never evict an active target to make room for a different one.
            return false;
        }
        inProgress = true;
        try {
            if (!emit.getAsBoolean()) return false;
            if (previous != null) windows.remove(target);
            else if (windows.size() == CAPACITY) windows.pollFirstEntry();
            windows.put(target, new Window(now, count + 1));
            return true;
        } finally {
            inProgress = false;
        }
    }

    int size() { return windows.size(); }
}
