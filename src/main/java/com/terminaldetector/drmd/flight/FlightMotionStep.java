package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.micro.TerrainClassifier;
import net.minecraft.util.math.Vec3d;

/** Shared by local prediction and authoritative flight. Velocity is in blocks/second
 * until the hand-off to Entity.move. Neither side owns a second post-contact bounce. */
public final class FlightMotionStep {
    public static final float DT = 1f / (float) DescentMod.TICKS_PER_SECOND;
    private static final double RETENTION = Math.pow(FlightSystem.INERTIA, DT * 60.0);

    private FlightMotionStep() {}

    public static float spool(float previous, boolean thrusting) {
        return thrusting ? Math.min(1f, previous + FlightSystem.SPOOL_UP * DT)
                : Math.max(0f, previous - FlightSystem.SPOOL_DOWN * DT);
    }

    public static Vec3d thrust(Vec3d forward, Vec3d right, Vec3d up, float fwd, float strafe,
                               float vertical, float accel, float multiplier, float spool) {
        if (fwd == 0 && strafe == 0 && vertical == 0) return Vec3d.ZERO;
        Vec3d direction = forward.multiply(fwd)
                .add(right.multiply(strafe * FlightSystem.STRAFE_MULT))
                .add(up.multiply(vertical * FlightSystem.VERT_MULT));
        return direction.lengthSquared() > 1e-6
                ? direction.normalize().multiply(DescentMod.su(accel) * multiplier * spool * DT)
                : Vec3d.ZERO;
    }

    public static Vec3d dampAndLimit(Vec3d velocity, double drag, boolean brake, double limit) {
        double speed = velocity.length();
        if (speed > 1e-4) {
            double q = drag * speed * speed * DescentMod.UNIT_SCALE * DT;
            velocity = velocity.multiply(Math.max(0, 1.0 - q / speed));
        }
        if (brake) velocity = velocity.multiply(Math.max(0, 1.0 - FlightSystem.BRAKE_MULT * 60 * DT));
        velocity = velocity.multiply(RETENTION);
        return velocity.lengthSquared() > limit * limit ? velocity.normalize().multiply(limit) : velocity;
    }

    /** Entity.move already clipped the blocked axes. Attenuate the surviving components once. */
    public static Vec3d scrape(Vec3d remaining, TerrainClassifier.Zone zone) {
        return remaining.multiply(zone == TerrainClassifier.Zone.SMOOTH ? .95 : .86);
    }
}
