package com.terminaldetector.drmd.ai;

import java.util.UUID;
import net.minecraft.util.math.Vec3d;

/** One server-local fix. Only a new sighting can move it or renew the search. */
public final class ScannerContact {
    private UUID target;
    private Vec3d position;
    private long observedAt;
    private boolean confirmed;
    private long deliveredAt=Long.MIN_VALUE;

    public enum Phase { SWEEP, TRACK, RELAY, SEARCH, OFF }

    // Only the coordinator records a delivery. A blocked or full mailbox
    // must not flash the transmitter as though another actor heard it.
    void delivered(long now) {
        if(confirmed && observedAt==now && position!=null)deliveredAt=now;
    }

    public Phase phase(long now,boolean enabled) {
        if(!enabled)return Phase.OFF;
        if(searchPoint(now)==null)return Phase.SWEEP;
        // A vanilla movement goal may run every other tick. This grace is
        // for the display only, never for publishing another observation.
        if(!confirmed || now-observedAt>1)return Phase.SEARCH;
        if(deliveredAt!=Long.MIN_VALUE && now>=deliveredAt && now-deliveredAt<3)return Phase.RELAY;
        return Phase.TRACK;
    }

    /**
     * A direct target assignment (for example a retaliation order) may start behind cover.
     * It supplies a single coarse search hint, never a sighting, a radio report or a live track.
     */
    void assign(UUID id, Vec3d hint, long now) {
        if (id.equals(target)) return;
        deliveredAt = Long.MIN_VALUE;
        target = id;
        position = hint == null || !Double.isFinite(hint.lengthSquared()) ? null
                : new Vec3d(Math.floor(hint.x) + .5, Math.floor(hint.y) + .5, Math.floor(hint.z) + .5);
        observedAt = now;
        confirmed = false;
    }

    void observe(UUID id, Vec3d point, long now) {
        if(!id.equals(target))deliveredAt=Long.MIN_VALUE;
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
        deliveredAt=Long.MIN_VALUE;
        // Keep the identity so repeated assignments cannot refresh an unseen enemy.
        position = null;
    }
}
