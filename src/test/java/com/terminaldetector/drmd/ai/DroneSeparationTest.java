package com.terminaldetector.drmd.ai;

import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DroneSeparationTest {
    private static final UUID A=new UUID(0,1),B=new UUID(0,2);

    @Test void approachingPairChoosesReciprocalLanesBeforeContact(){
        for(var axis:new Vec3d[]{new Vec3d(1,0,0),new Vec3d(0,1,0),new Vec3d(0,0,1)}){
            var first=DroneSeparation.predict(A,B,axis.multiply(-3),axis,1,1);
            var second=DroneSeparation.predict(B,A,axis.multiply(3),axis.negate(),1,1);
            assertTrue(first.length()>.5);
            assertEquals(0,first.dotProduct(axis),1e-9);
            assertEquals(0,first.add(second).length(),1e-9);
        }
    }

    @Test void clearanceTracksHeightAndIgnoresRecedingAndRemoteTraffic(){
        var offset=new Vec3d(-3,1.5,0);
        var motion=new Vec3d(1,0,0);
        assertEquals(Vec3d.ZERO,DroneSeparation.predict(A,B,offset,motion,1,1));
        assertTrue(DroneSeparation.predict(A,B,offset,motion,1,2).y>0);
        assertEquals(Vec3d.ZERO,DroneSeparation.predict(A,B,offset,motion.negate(),1,2));
        assertEquals(Vec3d.ZERO,DroneSeparation.predict(A,B,new Vec3d(-6,0,0),motion,1,1));
    }

    @Test void coincidentStationaryPairStillSeparates(){
        var first=DroneSeparation.predict(A,B,Vec3d.ZERO,Vec3d.ZERO,1,1);
        var second=DroneSeparation.predict(B,A,Vec3d.ZERO,Vec3d.ZERO,1,1);
        assertEquals(1,first.length(),1e-9);
        assertEquals(0,first.add(second).length(),1e-9);
    }
}
