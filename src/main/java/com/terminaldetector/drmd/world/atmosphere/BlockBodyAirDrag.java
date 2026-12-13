package com.terminaldetector.drmd.world.atmosphere;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.physics.collision.BodyBounds;

/** Arcade drag from the shared atmosphere and the exposed size of the game's local hull. */
public final class BlockBodyAirDrag {
    private static final Vec3 STILL = new Vec3(0,0,0);
    private static final double GAME_DRAG = .012;
    private static final double MAX_RATE = .8;

    private BlockBodyAirDrag() {}

    /**
     * Axial silhouettes stay cached until the grid changes. In vacuum we skip
     * constructing one altogether, including for new fragments.
     */
    public static void accumulate(D6PhysicsBody body, OrbitalHull hull, double density, double seconds) {
        accumulate(body, hull, density, seconds, STILL);
    }

    public static void accumulate(D6PhysicsBody body, OrbitalHull hull, double density, double seconds, Vec3 wind) {
        if (!(density > 0) || !Double.isFinite(density) || !Double.isFinite(seconds) || seconds <= 0) return;
        var velocity = wind == STILL ? body.linearVelocity() : body.linearVelocity().minus(wind);
        double speed = velocity.length();
        if (!Double.isFinite(speed) || speed <= 1e-9 || body.mass() <= 1e-9) return;
        var direction = velocity.scaled(1 / speed);
        var local = body.rotation().inverse().rotate(direction);
        double area = hull.area(local);
        var localOffset = hull.pressureOffset(local, area);
        // Symmetric rods and slabs take the cheap central path, with zero artificial spin.
        if (localOffset.lengthSquared() < 1e-18) {
            centralDrag(body, density, area, speed, seconds, velocity);
            return;
        }
        Vec3 offset = body.rotation().rotate(localOffset);
        // Rotation can already be carrying this patch away from the flow. Use its
        // own velocity and effective mass so drag does no positive work on a tumble.
        double approach = body.velocityAtPoint(offset).dot(direction) - wind.dot(direction);
        double inverseMass = body.pointImpulseDenominator(offset, direction);
        if (!(approach > 0) || !(inverseMass > 0)) return;
        double rate = Math.min(MAX_RATE, GAME_DRAG * density * area * approach * inverseMass);
        double force = approach * rate / ((1 + rate * seconds) * inverseMass);
        body.applyForceAtPoint(direction.scaled(-force), offset);
    }

    /** Analytic special case for a centred solid box without a local block grid. */
    public static void accumulate(D6PhysicsBody body, BodyBounds bounds, int topY, double seconds) {
        double density = AtmosphereColumn.sampleContinuum(body.position().y(), topY).density();
        if (density <= 0 || !Double.isFinite(seconds) || seconds <= 0) return;

        var velocity = body.linearVelocity();
        double speed = velocity.length();
        double mass = body.mass();
        if (!Double.isFinite(speed) || speed <= 1e-9 || mass <= 1e-9) return;

        var direction = body.rotation().inverse().rotate(velocity.scaled(1.0 / speed));
        var size = bounds.max().minus(bounds.min());
        double area = Math.abs(direction.x()) * size.y() * size.z()
                + Math.abs(direction.y()) * size.x() * size.z()
                + Math.abs(direction.z()) * size.x() * size.y();
        centralDrag(body, density, area, speed, seconds, velocity);
    }

    private static void centralDrag(D6PhysicsBody body, double density, double area, double speed, double seconds, Vec3 velocity) {
        double mass = body.mass();
        double rate = Math.min(MAX_RATE, GAME_DRAG * density * area * speed / mass);
        // Equivalent impulse over one substep. Drag alone cannot reverse motion or change spin.
        body.applyForce(velocity.scaled(-mass * rate / (1.0 + rate * seconds)));
    }
}
