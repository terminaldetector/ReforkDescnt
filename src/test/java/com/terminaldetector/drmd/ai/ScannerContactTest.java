package com.terminaldetector.drmd.ai;

import java.util.UUID;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ScannerContactTest {
    private final UUID target = new UUID(0, 1);
    private final UUID other = new UUID(0, 2);
    private final Vec3d fix = new Vec3d(-4.8, 10_067.9, 32.16);
    private final ScannerContact contact = new ScannerContact();

    @Test void unseenOrdersGiveOnlyOneCoarseHintAndNoRadioOrPatrolFix() {
        contact.assign(target, fix, 40);
        assertNull(contact.sighting(target, 40));
        assertNull(contact.patrolPoint(40));
        contact.assign(target, Vec3d.ZERO, 74);
        assertEquals(new Vec3d(-4.5, 10_067.5, 32.5), contact.searchPoint(74));
        contact.searched();
        contact.assign(target, Vec3d.ZERO, 75);
        assertNull(contact.searchPoint(75));
        contact.observe(target, fix, 76);
        assertEquals(fix, contact.sighting(target, 76));
    }

    @Test void smokeBeforeFirstSightDoesNotLeakTargetCoordinates() {
        contact.assign(target, null, 5);
        contact.assign(target, fix, 6);
        assertNull(contact.searchPoint(6));
        assertNull(contact.sighting(target, 6));
        contact.observe(target, fix, 7);
        assertEquals(fix, contact.sighting(target, 7));
    }

    @Test void occludedMovementCannotRenewSearchOrPublishUntilVisualReacquisition() {
        contact.observe(target, fix, 22);
        assertNull(contact.sighting(other, 22));
        long deadline = 22 + HostileEnvironment.FLYER_MEMORY_TICKS;
        for (long now = 23; now < deadline; now++) {
            contact.assign(target, new Vec3d(now, 1, -now), now);
            assertEquals(fix, contact.searchPoint(now));
            assertEquals(fix, contact.patrolPoint(now));
            assertNull(contact.sighting(target, now));
        }
        assertNull(contact.searchPoint(deadline));
        contact.assign(target, Vec3d.ZERO, deadline + 1);
        assertNull(contact.searchPoint(deadline + 1));
        contact.observe(target, Vec3d.ZERO, deadline + 2);
        assertEquals(Vec3d.ZERO, contact.patrolPoint(deadline + 3));
    }

    @Test void switchingTargetAndClockResetDiscardStaleFixes() {
        contact.observe(target, fix, 8);
        contact.assign(other, Vec3d.ZERO, 9);
        assertNull(contact.sighting(target, 9));
        assertNull(contact.patrolPoint(9));
        assertEquals(new Vec3d(.5, .5, .5), contact.searchPoint(9));
        contact.observe(other, fix, 10);
        assertNull(contact.patrolPoint(3));
        assertNull(contact.sighting(other, 10));
    }

    @Test void radioExpiresIndependentlyWhileScannerInvestigates() {
        var mailbox = new DroneSquadMailbox();
        var receiver = new UUID(0, 3);
        contact.observe(target, fix, 12);
        for (int now = 12; now <= 12 + DroneSquadMailbox.TTL; now += DroneSquadMailbox.CADENCE) {
            Vec3d point = contact.sighting(target, now);
            if (point != null) assertTrue(mailbox.offer(receiver, other, target, point.x, point.y, point.z, now));
        }
        assertEquals(fix.x, mailbox.peek(receiver, 13).orElseThrow().x());
        assertTrue(mailbox.peek(receiver, 12 + DroneSquadMailbox.TTL).isEmpty());
        assertEquals(fix, contact.patrolPoint(12 + DroneSquadMailbox.TTL));
    }
}
