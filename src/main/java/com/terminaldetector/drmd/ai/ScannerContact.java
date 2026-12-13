package com.terminaldetector.drmd.ai;

import java.util.UUID;
import net.minecraft.util.math.Vec3d;

/** One server-local fix. Only a new sighting can move it or renew the search. */
public final class ScannerContact {
    private UUID target;
    private Vec3d position;
    private long observedAt;
    private boolean confirmed;

    /**
     * A direct target assignment (for example a retaliation order) may start behind cover.
     * It supplies a single coarse search hint, never a sighting, a radio report or a live track.
     */
    void assign(UUID id, Vec3d hint, long now) {
        if (id.equals(target)) return;
        target = id;
        position = hint == null || !Double.isFinite(hint.lengthSquared()) ? null
                : new Vec3d(Math.floor(hint.x) + .5, Math.floor(hint.y) + .5, Math.floor(hint.z) + .5);
        observedAt = now;
        confirmed = false;
    }

    void observe(UUID id, Vec3d point, long now) {
        target = id;
        position = point;
        observedAt = now;
        confirmed = true;
    }

    /** Radio transmission requires proof of sight this tick for exactly this target. */
    Vec3d sighting(UUID id, long now) {
        return confirmed && observedAt == now && id.equals(target) ? position : null;
    }

    public Vec3d searchPoint(long now) {
        if (now < observedAt || now - observedAt >= HostileEnvironment.FLYER_MEMORY_TICKS) position = null;
        return position;
    }

    /** A patrol may follow its own last sighting after the vanilla target selector drops the entity. */
    public Vec3d patrolPoint(long now) {
        return confirmed ? searchPoint(now) : null;
    }

    public void searched() {
        // Keep the identity so repeated assignments cannot refresh an unseen enemy.
        position = null;
    }
}
