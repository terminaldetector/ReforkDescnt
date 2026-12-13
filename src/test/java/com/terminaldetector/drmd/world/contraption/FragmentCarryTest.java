package com.terminaldetector.drmd.world.contraption;

import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FragmentCarryTest {
    @Test void aRestingFragmentLiftsAndSettlesUnderGravityWithoutTeleporting() {
        Vec3d velocity=Vec3d.ZERO, point=Vec3d.ZERO, target=new Vec3d(1,1.5,.5);
        for (int tick=0;tick<40;tick++) {
            var kick=FragmentCarry.correction(target.subtract(point),velocity);
            assertTrue(kick.length()<=2.200001);
            velocity=velocity.add(kick).add(0,-9.81*.05,0);
            point=point.add(velocity.multiply(.05));
            if (tick==0) assertTrue(point.y>0 && point.y<.15);
        }
        assertTrue(point.distanceTo(target)<.12);
        assertTrue(velocity.length()<.01);
    }

    @Test void sweepAndAbruptReversalStayImpulseLimited() {
        var reverse=FragmentCarry.correction(new Vec3d(-10,0,0),new Vec3d(5,0,0));
        assertEquals(-2.2,reverse.x,1e-8);
        assertEquals(Vec3d.ZERO,FragmentCarry.correction(Vec3d.ZERO,Vec3d.ZERO));
    }
}
