package com.terminaldetector.drmd.weapon.projectile;

import com.terminaldetector.drmd.flight.ShipAttitude;
import com.terminaldetector.drmd.weapon.projectile.GuidedMissileControl.Commands;
import com.terminaldetector.drmd.weapon.projectile.GuidedMissileControl.Input;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuidedMissileControlTest {
    @Test
    void followsTheCockpitFromLaunchIncludingRollAndVerticalFlight() {
        var token = UUID.randomUUID();
        var commands = new Commands(token, 0);
        var view = new ShipAttitude();
        var pilot = new ShipAttitude();
        pilot.pitchLocal(90);
        pilot.rollLocal(60);
        var velocity = new Vec3d(0, 0, 12);
        for (int tick = 0; tick < 9; tick++) {
            if (tick == 4) assertTrue(commands.accept(new Input(token, 0, false, 0, 0), tick));
            var previous = velocity;
            velocity = commands.apply(view, velocity, pilot.forward(), pilot.up(), 200);
            assertEquals(12, velocity.length(), 1e-8);
            assertEquals(Math.cos(Math.toRadians(10)), velocity.normalize().dotProduct(previous.normalize()), 1e-8);
            assertEquals(0, view.up().dotProduct(view.forward()), 1e-8);
        }
        assertEquals(1, view.forward().dotProduct(pilot.forward()), 1e-8);
        assertEquals(1, view.up().dotProduct(pilot.up()), 1e-8);
    }

    @Test
    void oppositeAimHasABoundedTurnAndCannotStartMotionFromRest() {
        var commands = new Commands(UUID.randomUUID(), 0);
        var view = new ShipAttitude();
        var reverse = new Vec3d(0, 0, -1);
        var up = view.up();
        assertSame(Vec3d.ZERO, commands.apply(view, Vec3d.ZERO, reverse, up, 200));
        var velocity = view.forward();
        for (int tick = 0; tick < 18; tick++) velocity = commands.apply(view, velocity, reverse, up, 200);
        assertEquals(-1, velocity.z, 1e-8);
        assertEquals(1, view.up().y, 1e-8);
    }

    @Test
    void onlyAnAcceptedManualTurnUnlinksThePilotAndAHeartbeatCannotRelink() {
        var token = UUID.randomUUID();
        var commands = new Commands(token, 0);
        var view = new ShipAttitude();
        var pilot = new ShipAttitude();
        pilot.yawLocal(50);
        assertFalse(commands.accept(new Input(UUID.randomUUID(), 0, false, -1, 0), 1));
        var velocity = commands.apply(view, view.forward(), pilot.forward(), pilot.up(), 200);
        assertEquals(Math.sin(Math.toRadians(10)), velocity.x, 1e-8);
        assertTrue(commands.accept(new Input(token, 0, false, -1, 0), 2));
        velocity = commands.apply(view, velocity, pilot.forward(), pilot.up(), 200);
        assertEquals(0, velocity.x, 1e-8);
        assertSame(velocity, commands.apply(view, velocity, pilot.forward(), pilot.up(), 200));
        assertTrue(commands.accept(new Input(token, 1, false, 0, 0), 3));
        assertSame(velocity, commands.apply(view, velocity, pilot.forward(), pilot.up(), 200));
    }

    @Test
    void shieldOrHealthLossEndsControlEvenIfAlreadyHealedByTickEnd() {
        var vitals = new GuidedMissileControl.Vitals(18, 50);
        assertFalse(vitals.update(18, 50));
        assertFalse(vitals.update(20, 70));
        assertTrue(vitals.update(20, 69));
        assertTrue(vitals.update(20, 71));
        assertTrue(new GuidedMissileControl.Vitals(20, 0).update(19, 0));
    }

    @Test
    void turnsThroughVerticalWithoutChangingLocalUpConvention() {
        var attitude = new ShipAttitude();
        Vec3d initialRight = attitude.right();
        for (int tick = 0; tick < 18; tick++) GuidedMissileControl.turn(attitude, 0, 1, 200);

        assertEquals(-1, attitude.forward().z, 1e-8);
        assertEquals(-1, attitude.up().y, 1e-8);
        assertEquals(1, initialRight.dotProduct(attitude.right()), 1e-8);
    }

    @Test
    void combinedAxesSpendOneTurnBudget() {
        var attitude = new ShipAttitude();
        GuidedMissileControl.turn(attitude, -1, 1, 200);

        assertEquals(10, Math.toDegrees(Math.acos(attitude.forward().z)), 1e-6);
        assertTrue(attitude.forward().x < 0);
        assertTrue(attitude.forward().y > 0);
    }

    @Test
    void latePacketsCannotReviveAnExpiredSessionOrControlAReconnectedPilot() {
        UUID token = UUID.randomUUID();
        var old = new Commands(token, 10);
        var heartbeat = new Input(token, 0, false, 0, 0);
        int deadline = 10 + GuidedMissileControl.LINK_TIMEOUT;
        assertTrue(old.accept(heartbeat, deadline));
        int late = deadline + GuidedMissileControl.LINK_TIMEOUT + 1;
        assertFalse(old.accept(new Input(token, 1, false, 1, 0), late));
        assertFalse(old.accept(new Input(token, 2, true, 0, 0), late));
        assertTrue(old.expired(late));
        var replacement = new Commands(UUID.randomUUID(), late);
        assertFalse(replacement.accept(heartbeat, late));
    }

    @Test
    void admitsOnlyFreshBoundedCommandsAndConsumesEachTurnOnce() {
        UUID token = UUID.randomUUID();
        var commands = new Commands(token, 10);
        assertFalse(commands.accept(new Input(UUID.randomUUID(), 0, false, 1, 0), 11));
        assertFalse(commands.accept(new Input(token, 0, false, Float.NaN, 0), 11));
        assertFalse(commands.accept(new Input(token, 0, false, 2, 0), 11));

        var first = new Input(token, 0, false, 0.5f, -0.75f);
        assertTrue(commands.accept(first, 11));
        assertFalse(commands.accept(new Input(token, 1, false, 1, 0), 11));
        assertSame(first, commands.take());
        assertNull(commands.take());
        assertFalse(commands.accept(first, 12));

        assertTrue(commands.accept(new Input(token, 1, false, 0, 1), 12));
        assertTrue(commands.accept(new Input(token, 2, true, 0, 0), 12));
        assertNull(commands.take());
    }
}
