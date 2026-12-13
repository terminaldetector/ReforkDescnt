package com.terminaldetector.drmd.client.portal;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PortalPassageTest {
    private static final Vec3 ORIGIN = new Vec3(0,0,0), NORTH = new Vec3(0,0,-1);
    private static final double OPEN = (4-.25)/2;

    @Test void delayedPositionsFromBothSol20ApproachesKeepTheMaskAheadOfTheCamera() {
        // Signed Z values sampled from the 10 FPS clips, before the server moved X to the far end.
        for (double[] z : new double[][]{{-8,-8.7,-6.9,-1},{-7,-6.4,-11,1}}) {
            var before = new Vec3(0,.8,z[1]);
            var eye = new Vec3(0,.8,z[2]);
            var plane = new Vec3(0,0,z[0]);
            var normal = new Vec3(0,0,z[3]);
            double shift = PortalPassage.advance(before,eye,plane,normal,OPEN,180_000_000L,1);
            var mask = plane.minus(normal.scaled(shift));
            assertEquals(PortalPassage.MASK_DISTANCE,eye.minus(mask).dot(normal),1e-9);
        }
    }

    @Test void nearClipCanBeCrossedSlowlyButNeverArmsFromBehindOrOutsideTheOpening() {
        var front = new Vec3(0,0,-.02);
        var behind = new Vec3(0,0,.02);
        assertEquals(.105,PortalPassage.advance(front,front,ORIGIN,NORTH,OPEN,100,1),1e-8);
        assertEquals(.145,PortalPassage.advance(front,behind,ORIGIN,NORTH,OPEN,100,1),1e-8);
        assertEquals(0,PortalPassage.advance(behind,behind,ORIGIN,NORTH,OPEN,100,1));
        assertEquals(0,PortalPassage.advance(front,behind,ORIGIN,NORTH,OPEN,PortalPassage.MAX_NANOS+1,1));
        assertEquals(0,PortalPassage.advance(front,behind,ORIGIN,NORTH,OPEN,100,-1));
        assertEquals(0,PortalPassage.advance(front,new Vec3(43,0,1),ORIGIN,NORTH,OPEN,100,1));
        assertEquals(0,PortalPassage.advance(new Vec3(2.5,0,-.01),new Vec3(0,0,2),ORIGIN,NORTH,OPEN,100,1));
    }
}
