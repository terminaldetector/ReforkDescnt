package com.terminaldetector.drmd.hyrender.core;

import com.terminaldetector.drmd.world.micro.MicroGrid;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FractureVolumeTest {
    @Test void cutsFollowGrainAndKeepRemovedBitsEmpty() {
        long previous = -1L ^ (1L<<63);
        for(var m:RigidMaterial.values()) {
            long cut=FractureVolume.chip(previous,m,FractureVolume.Grain.X,.5,.5,.5,.36,false);
            assertNotEquals(previous,cut);
            assertEquals(0,cut&~previous);
            assertEquals(cut,FractureVolume.chip(cut,m,FractureVolume.Grain.X,.5,.5,.5,.36,false));
            assertEquals(1,FractureVolume.chip(1,m,FractureVolume.Grain.Y,1,1,1,.24,true));
            assertTrue(m.coolingTicks()>0 && m.coolingTicks()<=40);
        }
        long x=FractureVolume.chip(-1,RigidMaterial.LOG,FractureVolume.Grain.X,.5,.5,.5,.36,false);
        long z=FractureVolume.chip(-1,RigidMaterial.LOG,FractureVolume.Grain.Z,.5,.5,.5,.36,false);
        assertNotEquals(x,z);
        assertEquals(Long.bitCount(x), Long.bitCount(z));
        assertEquals(MicroGrid.carve(previous,.2,.7,.8,.4),
                FractureVolume.chip(previous,RigidMaterial.MASONRY,FractureVolume.Grain.X,.2,.7,.8,.4,false));
    }
}
