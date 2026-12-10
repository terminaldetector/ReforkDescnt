package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.Vec3d;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Analytic, saved trajectory until the orbital object transfers to native entity authority. */
public record AsteroidOrbitRecord(UUID id, long shapeSeed, long epochTick, Phase phase) {
    public enum Phase { ORBITING, PHYSICAL, DESTROYED }

    public record Pose(Vec3d centre, Quat rotation, Vec3d velocity, Vec3d angularVelocity) {}

    static final Vec3d ORBIT_CENTRE = new Vec3d(32, 4096, 0);
    static final double TRACK_RADIUS = 24;
    private static final double CYCLE = 2 * Math.PI;
    private static final double ORBIT_RATE = CYCLE / 120;
    private static final double SPIN_RATE = 0.22;

    static AsteroidOrbitRecord initial(long worldSeed, long epochTick) {
        var identity = UUID.nameUUIDFromBytes(("drmd:continuum_orbit/" + worldSeed).getBytes(StandardCharsets.UTF_8));
        return new AsteroidOrbitRecord(identity, identity.getLeastSignificantBits(), epochTick, Phase.ORBITING);
    }

    Pose poseAt(long worldTick) {
        if (phase != Phase.ORBITING) throw new IllegalStateException("The orbital track no longer owns the pose");
        double elapsed = (worldTick - (double) epochTick) / 20;
        double start = ((shapeSeed >>> 48) / 65536.0) * CYCLE;
        double phaseAngle = (start + elapsed * ORBIT_RATE) % CYCLE;
        double x = Math.cos(phaseAngle), z = Math.sin(phaseAngle);
        double halfSpin = (start + elapsed * SPIN_RATE) % CYCLE * 0.5;
        return new Pose(ORBIT_CENTRE.add(x * TRACK_RADIUS, 0, z * TRACK_RADIUS),
                new Quat(0, Math.sin(halfSpin), 0, Math.cos(halfSpin)),
                new Vec3d(-z * TRACK_RADIUS * ORBIT_RATE, 0, x * TRACK_RADIUS * ORBIT_RATE),
                new Vec3d(0, SPIN_RATE, 0));
    }

    AsteroidOrbitRecord withPhase(Phase next) {
        return new AsteroidOrbitRecord(id, shapeSeed, epochTick, next);
    }

    NbtCompound write(NbtCompound tag) {
        tag.putUuid("Identity", id);
        tag.putLong("ShapeSeed", shapeSeed);
        tag.putLong("EpochTick", epochTick);
        tag.putString("Phase", phase.name());
        return tag;
    }

    static AsteroidOrbitRecord read(NbtCompound tag) {
        return new AsteroidOrbitRecord(tag.getUuid("Identity"), tag.getLong("ShapeSeed"),
                tag.getLong("EpochTick"), Phase.valueOf(tag.getString("Phase")));
    }
}
