package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.world.atmosphere.BlockBodyAirDrag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockBodyAirDragTest {
    private static final long ORBIT_Y = 2_500;
    private static final int TOP_Y = 523_296;
    private static final Vec3 VELOCITY = new Vec3(50, -20, 2);
    private static final Vec3 MOMENTUM = new Vec3(1, 2, 3);
    private static final BodyBounds HULL = new BodyBounds(new Vec3(0, 0, 0), new Vec3(8, 1, 1));

    @Test
    void theSameHullCoastsInVacuumAndSlowsContinuouslyInAir() {
        var space = body(ORBIT_Y);
        var upperAir = body(850);
        var lowerAir = body(150);
        for (var body : new D6PhysicsBody[]{space, upperAir, lowerAir}) {
            step(body, .05);
            assertEquals(MOMENTUM, body.angularMomentum());
            assertTrue(body.linearVelocity().cross(VELOCITY).lengthSquared() < 1e-18);
        }
        assertEquals(VELOCITY, space.linearVelocity());
        assertTrue(space.linearVelocity().length() > upperAir.linearVelocity().length());
        assertTrue(upperAir.linearVelocity().length() > lowerAir.linearVelocity().length());
        assertTrue(lowerAir.linearVelocity().dot(VELOCITY) > .95 * VELOCITY.lengthSquared());
    }

    @Test
    void aBroaderFaceSlowsMoreAndSmallSubstepsCompose() {
        var forward = new Vec3(50, 0, 0);
        var nose = body(150).withLinearVelocity(forward);
        var broadside = body(150).withLinearVelocity(forward)
                .withRotation(new Quat(0, 0, Math.sqrt(.5), Math.sqrt(.5)));
        var oneStep = body(150).withLinearVelocity(forward);
        step(nose, .05);
        step(broadside, .05);
        step(oneStep, .05);
        for (int i = 0; i < 10; i++) step(nose, .005);
        for (int i = 0; i < 10; i++) step(broadside, .005);
        step(oneStep, .05);
        assertTrue(nose.linearVelocity().length() > broadside.linearVelocity().length());
        assertEquals(oneStep.linearVelocity().x(), nose.linearVelocity().x(), 1e-9);
    }

    private static D6PhysicsBody body(double y) {
        return new D6PhysicsBody().withMass(16).withPosition(new Vec3(0, y, 0))
                .withLinearVelocity(VELOCITY).withAngularMomentum(MOMENTUM);
    }

    private static void step(D6PhysicsBody body, double seconds) {
        BlockBodyAirDrag.accumulate(body, HULL, TOP_Y, seconds);
        body.integrateForces(seconds);
    }
}
