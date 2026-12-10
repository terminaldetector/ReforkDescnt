package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.level.ArchonMoon;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class LunarShellHandoffTest {
    @Test
    void apertureRequiresEveryRealSectionThroughTheCurvedRelief() {
        var eye = new Vec3d(ArchonMoon.CENTER_X, ArchonMoon.CENTER_Y - ArchonMoon.RADIUS - 12, ArchonMoon.CENTER_Z);
        var window = LunarShellHandoff.near(eye, 96);
        assertNotNull(window);
        assertEquals(1, window.axis());
        assertEquals(-1, window.sign());
        int x = ArchonMoon.CENTER_X >> 4, z = ArchonMoon.CENTER_Z >> 4;
        int crust = (ArchonMoon.CENTER_Y - ArchonMoon.RADIUS) >> 4;
        var incomplete = window.sample((sx, sy, sz) -> sx != x || sy != crust || sz != z);
        assertEquals(0b1110111, incomplete[3]);
        assertEquals(0b1111111, incomplete[2]);
        // Sodium can leave solid sections behind the lip unmeshed. These should never seal the open shaft.
        assertEquals(0b1111111, window.sample((sx, sy, sz) -> sy <= crust)[3]);
        assertEquals(0b1111111, window.sample((sx, sy, sz) -> true)[3]);
        assertEquals(0, window.sample((sx, sy, sz) -> false)[3]);
    }

    @Test
    void handlesObliqueApproachAndSignedSectionsWithoutScanningTheMoon() {
        double offset = (ArchonMoon.RADIUS + 28) / Math.sqrt(3);
        var eye = new Vec3d(ArchonMoon.CENTER_X + offset, ArchonMoon.CENTER_Y + offset,
                ArchonMoon.CENTER_Z - offset);
        var window = LunarShellHandoff.near(eye, 96);
        assertNotNull(window);
        // Any axis is equally well conditioned here; ask about an actual surface section.
        double surface = ArchonMoon.RADIUS / Math.sqrt(3);
        int x = (int) Math.floor((ArchonMoon.CENTER_X + surface) / 16);
        int y = (int) Math.floor((ArchonMoon.CENTER_Y + surface) / 16);
        int z = (int) Math.floor((ArchonMoon.CENTER_Z - surface) / 16);
        var checks = new AtomicInteger();
        var rows = window.sample((sx, sy, sz) -> {
            checks.incrementAndGet();
            return sx != x || sy != y || sz != z;
        });
        assertEquals(0b1110111, rows[3]);
        assertTrue(checks.get() < 500);
        var corner = new Vec3d(ArchonMoon.CENTER_X + ArchonMoon.RADIUS - 4,
                ArchonMoon.CENTER_Y + ArchonMoon.RADIUS - 4, ArchonMoon.CENTER_Z);
        assertNull(LunarShellHandoff.near(corner, 96));
        assertNull(LunarShellHandoff.near(new Vec3d(ArchonMoon.CENTER_X, ArchonMoon.CENTER_Y, ArchonMoon.CENTER_Z), 96));
    }
}
