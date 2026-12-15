package com.terminaldetector.drmd.world.portal;

import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PortalBeamPlanTest {
    @Test void verticalFrontierCrossesVanillaPackingBoundary() {
        var start = new Vec3d(16.5,2048-1e-6,16.5);
        var plan = PortalBeamPlan.columns(start, start.add(0,48,0), -32768,32767);
        assertEquals(9, plan.size());
        for (var column : plan.values()) {
            assertEquals(126, column.minY());
            assertEquals(131, column.maxY());
        }
    }

    @Test void diagonalFrontierHasNoHolesOrDistantCorners() {
        var start = new Vec3d(-.5, 80, -.5);
        var plan = PortalBeamPlan.columns(start,start.add(33,0,33),-4,19);
        assertFalse(plan.isEmpty());
        assertTrue(plan.size() < 36);
        for (int n=-1; n<=2; n++) {
            for (int dx=-1; dx<=1; dx++) for (int dz=-1; dz<=1; dz++) {
                long key=((long)(n+dx)<<32)|((n+dz)&0xffffffffL);
                assertTrue(plan.containsKey(key));
            }
        }
    }

    @Test void capAndHeightBounds() {
        var start = new Vec3d(3, 319, 3);
        assertTrue(PortalBeamPlan.columns(start,start.add(49,0,0),-4,19).isEmpty());
        var plan = PortalBeamPlan.columns(start,start.add(0,48,0),-4,19);
        assertEquals(9,plan.size());
        for (var column : plan.values()) assertEquals(19,column.maxY());
    }
}
