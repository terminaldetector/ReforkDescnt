package com.terminaldetector.drmd.world.subspace;

import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SubspacePassTest {
    private static final Vec3d CENTRE=new Vec3d(-11.5,102_300.5,54.5);

    @Test void fastVerticalPassUsesFourSweepsAndNeverCrossesTheArena() {
        var step=new Vec3d(0,SubspacePass.speed(true,3),0);
        int[] queries={0};
        assertEquals(12,SubspacePass.preview(CENTRE.add(0,-6,0),CENTRE,step,20,(p,d)->{
            assertTrue(d.length()<=4);
            queries[0]++;
            return true;
        }));
        assertEquals(4,queries[0]);
        assertEquals(8,SubspacePass.preview(CENTRE,CENTRE,step,12,(p,d)->true));
    }

    @Test void movingCoverCanShortenButNotExtendTheAnnouncedLine() {
        var step=new Vec3d(0,0,SubspacePass.speed(true,1));
        int before=SubspacePass.preview(CENTRE,CENTRE,step,12,(p,d)->p.z+d.z<=CENTRE.z+4.1);
        assertEquals(5,before);
        int after=SubspacePass.preview(CENTRE,CENTRE,step,before,(p,d)->p.z+d.z<=CENTRE.z+2.5);
        assertEquals(3,after);
        assertEquals(3,SubspacePass.preview(CENTRE,CENTRE,step,after,(p,d)->true));
        assertEquals(0,SubspacePass.preview(CENTRE,CENTRE,step,after,(p,d)->false));
    }

    @Test void narrowDiagonalUsesActualShortSegmentsWhenLongEnvelopeClipsCorner() {
        var step=new Vec3d(.4,.4,.4);
        assertEquals(12,SubspacePass.preview(CENTRE,CENTRE,step,12,(p,d)->d.length()<1));
    }
}
