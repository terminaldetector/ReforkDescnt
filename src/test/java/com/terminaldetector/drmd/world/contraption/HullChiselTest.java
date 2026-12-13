package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HullChiselTest {
    @Test void allSixFaceNormalsStepIntoExactlyOneOfThe64Cells() {
        var faces = new Vec3[]{new Vec3(1,0,0),new Vec3(-1,0,0),new Vec3(0,1,0),
                new Vec3(0,-1,0),new Vec3(0,0,1),new Vec3(0,0,-1)};
        for (int x=0; x<4; x++) for (int y=0; y<4; y++) for (int z=0; z<4; z++) {
            var centre = new Vec3((x+.5)*.25, (y+.5)*.25, (z+.5)*.25);
            long expected = 1L << MicroGrid.index(x,y,z);
            for (var normal : faces) {
                var point = centre.plus(normal.scaled(.125));
                var incoming = normal.scaled(-1);
                assertEquals(expected, HullChisel.select(point,normal,incoming,MicroGrid.FULL));
                assertEquals(0, HullChisel.select(point,normal,incoming,~expected));
            }
        }
    }

    @Test void cornerEntryFollowsRayDirectionAndStationaryEdgesBelongToPositiveSide() {
        var seam = new Vec3(.5,.25,.75);
        var normal = new Vec3(0,1,0);
        assertEquals(1L << MicroGrid.index(1,0,2), HullChisel.select(seam,normal,new Vec3(-1,-1,-1),-1L));
        assertEquals(1L << MicroGrid.index(2,0,3), HullChisel.select(seam,normal,new Vec3(0,-1,0),-1L));
        assertEquals(0, HullChisel.select(seam,normal,new Vec3(0,1,0),-1L));
        assertEquals(0, HullChisel.select(new Vec3(.5,.25,1),normal,new Vec3(0,-1,0),-1L));
    }
}
