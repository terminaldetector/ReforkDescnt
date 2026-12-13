package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.entity.model.TripodWreckRig;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.physics.ragdoll.RagdollSimulation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TripodWreckRigTest {
    @Test void everyWeightClassHasThreeArticulatedFeetAndCarriesItsFrame() {
        Vec3 origin=new Vec3(32,50000,14), velocity=new Vec3(2,-1,4);
        var turn=PortalTransform.rotationBetween(new Vec3(0,1,0),new Vec3(1,0,0));
        int variant=0;
        for (int height : new int[]{10,20,35,50,16}) {
            double scale=height/6.0;
            assertEquals(variant,TripodWreckRig.variant(scale));
            var rig=TripodWreckRig.create(scale);
            var body=new RagdollSimulation(rig,origin,turn,velocity);
            assertEquals(TripodClass.byIndex(variant++).mass(),body.totalMass(),1e-8);
            assertEquals(7,body.parts().size());
            assertEquals(6,rig.joints().size());
            assertTrue(rig.joints().stream().allMatch(j->j.angularLimits()!=null));
            for(int i=0;i<6;i++) assertEquals(0,body.jointError(i),1e-8);
            for(int i=2;i<=6;i+=2) {
                var lower=rig.segments().get(i);
                assertEquals(0,lower.restPosition().y()-lower.halfExtents().y(),1e-8);
                assertEquals(origin.x(),body.parts().get(i).body().position().x()-lower.halfExtents().y(),1e-8);
            }
            assertEquals(0,body.centreVelocity().minus(velocity).length(),1e-8);
            var start=body.centreOfMass();
            body.step(.05,new Vec3(0,0,0));
            assertEquals(0,body.centreOfMass().minus(start).minus(velocity.scaled(.05)).length(),1e-8);
        }
        assertThrows(IllegalArgumentException.class,()->TripodWreckRig.create(Double.NaN));
    }
}
