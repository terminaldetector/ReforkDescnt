package com.terminaldetector.drmd.world.atmosphere;

import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.physics.collision.BodyBounds;

/** Arcade drag from the shared atmosphere and the exposed size of the game's local hull. */
public final class BlockBodyAirDrag {
    private static final double GAME_DRAG = .012;
    private static final double MAX_RATE = .8;

    private BlockBodyAirDrag() {}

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
        double rate = Math.min(MAX_RATE, GAME_DRAG * density * area * speed / mass);
        // Equivalent impulse over one substep. Drag alone cannot reverse motion or change spin.
        body.applyForce(velocity.scaled(-mass * rate / (1.0 + rate * seconds)));
    }
}
