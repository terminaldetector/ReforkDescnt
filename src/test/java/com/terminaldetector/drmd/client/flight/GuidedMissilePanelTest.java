package com.terminaldetector.drmd.client.flight;

import com.terminaldetector.drmd.client.flight.GuidedMissileClient.Panel;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.weapon.projectile.GuidedMissileControl.Phase;
import com.terminaldetector.drmd.weapon.projectile.GuidedMissileControl.State;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GuidedMissilePanelTest {
    private static State frame(UUID token, int id, int life) {
        return new State(token, Identifier.of("minecraft", "overworld"), Phase.FLYING,
                id, life, Vec3d.ZERO, Quat.IDENTITY);
    }

    @Test
    void staleOpenAndRewoundFramesCannotTakeOverAnotherFlight() {
        var history = new GuidedMissileClient.SessionHistory();
        UUID old = UUID.randomUUID(), current = UUID.randomUUID();
        assertTrue(history.remember(old));
        assertTrue(history.remember(current));
        assertFalse(history.remember(old));
        var previous = frame(current, 9, 80);
        assertTrue(GuidedMissileClient.SessionHistory.follows(previous, frame(current, 9, 78)));
        assertFalse(GuidedMissileClient.SessionHistory.follows(previous, frame(old, 9, 78)));
        assertFalse(GuidedMissileClient.SessionHistory.follows(previous, frame(current, 8, 78)));
        assertFalse(GuidedMissileClient.SessionHistory.follows(previous, frame(current, 9, 80)));
        assertFalse(GuidedMissileClient.SessionHistory.follows(previous, frame(current, 9, 82)));
    }

    @Test
    void cameraYieldsSpaceToTheReticleAndShrinksBeforeDroppingVideo() {
        assertNull(Panel.fit(64, 200));
        assertNull(Panel.fit(120, 46));
        var small = Panel.fit(120, 58);
        assertFalse(small.footer());
        assertTrue(small.total() <= 58);
        var full = Panel.fit(120, 140);
        assertTrue(full.footer());
        assertTrue(full.width() <= 116);
        assertEquals(16.0 / 9, full.width() / (double) full.height(), .02);
    }
}
