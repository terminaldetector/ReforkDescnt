package com.terminaldetector.drmd.world.subspace;

import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static com.terminaldetector.drmd.world.subspace.SubspaceNavigation.*;
import static org.junit.jupiter.api.Assertions.*;

class SubspaceNavigationTest {
    private static final Vec3d HOME=new Vec3d(111.5,80160.5,-112.5);

    @Test void physicalApertureIncludesTheAirCellsAroundThePanel() {
        var centre=net.minecraft.util.math.BlockPos.ofFloored(HOME);
        assertTrue(crosses(HOME.add(2,2,-3),HOME.add(2,2,3),centre));
        assertFalse(crosses(HOME.add(3,2,-3),HOME.add(3,2,3),centre));
        assertFalse(crosses(HOME.add(0,0,3),HOME,centre));
    }

    @Test void usesBothPortalFacesAndFallsBackIfTheExitIsObstructed() {
        var near=HOME.add(8,5,8);
        var far=HOME.add(-10,-5,29);
        for (int sign:new int[]{-1,1}) {
            var portal=sign<0?near:far;
            var partner=sign<0?far:near;
            var start=portal.add(0,0,sign*6);
            var end=partner.add(0,0,-sign*6);
            var leg=guide(start,end,HOME,near,far,(a,b)->true);
            assertTrue(leg.portal());
            assertEquals(portal.add(0,0,sign*3),leg.next());
            assertEquals(portal,guide(leg.next(),end,HOME,near,far,(a,b)->true).next());
            assertEquals(leg.next(),approach(portal.add(0,0,-sign),portal,sign));
            var alternate=guide(start,end,HOME,near,far,(a,b)->!a.equals(partner));
            assertFalse(alternate.portal());
            assertEquals(end,alternate.next());
        }
    }

    @Test void exitsMirrorPocketBeforeTurningAndNeverPointsThroughASealedWall() {
        var pocket=HOME.add(10,0,29);
        var mouth=HOME.add(10,0,23);
        var arena=HOME.add(0,1,36);
        var escape=guide(pocket,arena,HOME,null,null,(a,b)->
                (!a.equals(pocket) || b.equals(mouth)) && !(a.equals(mouth) && b.equals(arena)));
        assertEquals(mouth,escape.next());
        assertFalse(escape.portal());
        assertNull(guide(pocket,arena,HOME,null,null,(a,b)->false));
    }
}
