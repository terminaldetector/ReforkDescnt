package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6Mat3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FragmentRotationTest {
    private static final Vec3 ZERO=new Vec3(0,0,0);
    private static D6PhysicsBody fragment() {
        return new D6PhysicsBody().withMass(2).withInertia(D6Mat3.diagonal(.3,.84,.84));
    }

    @Test void turnIsLocalAfterRollingAndReversible() {
        var yaw=ImmPtlQuaternions.rotationByDegrees(new Vec3(0,1,0),90);
        var goal=FragmentCarry.turned(yaw,BodyBlockInteraction.ROLL_LEFT);
        var spin=FragmentCarry.solve(fragment().withRotation(yaw),goal,ZERO,Vec3d.ZERO,Vec3d.ZERO).couple();
        assertTrue(spin.x()<0);
        assertEquals(0,spin.z(),1e-8);
        var back=FragmentCarry.turned(goal,BodyBlockInteraction.ROLL_RIGHT);
        assertEquals(0,FragmentCarry.solve(fragment().withRotation(yaw),back,ZERO,Vec3d.ZERO,Vec3d.ZERO).couple().length(),1e-8);
    }

    @Test void quaternionDoubleCoverUsesTheShortArcAndTheContactSettles() {
        var body=fragment();
        var goal=ImmPtlQuaternions.rotationByDegrees(new Vec3(0,1,0),345);
        var equivalent=new Quat(-goal.x(),-goal.y(),-goal.z(),-goal.w());
        var local=new Vec3(.8,.3,-.4);
        for(int tick=0;tick<60;tick++){
            var r=body.rotation().rotate(local);
            var error=local.minus(body.position().plus(r));
            var offset=new Vec3d(error.x(),error.y(),error.z());
            var push=FragmentCarry.solve(body,goal,r,offset,Vec3d.ZERO);
            if(tick==0){
                assertTrue(push.couple().y()<0);
                var other=FragmentCarry.solve(body,equivalent,r,offset,Vec3d.ZERO);
                assertEquals(0,push.couple().minus(other.couple()).length(),1e-10);
                assertEquals(0,push.impulse().minus(other.impulse()).length(),1e-10);
            }
            body.withAngularMomentum(body.angularMomentum().plus(push.couple()));
            body.applyImpulse(push.impulse(),r);
            body.step(.05);
        }
        assertTrue(body.angularVelocity().length()<.001);
        assertTrue(body.rotation().rotate(local).minus(goal.rotate(local)).length()<.001);
        assertTrue(body.position().plus(body.rotation().rotate(local)).minus(local).length()<.001);
    }

    @Test void blockedLongLeverLimitsEffortAndDeckSpeedIsNotDoubled() {
        var body=fragment();
        var longArm=new Vec3(1.5,0,0);
        var push=FragmentCarry.solve(body,Quat.IDENTITY,longArm,new Vec3d(0,8,0),Vec3d.ZERO);
        assertEquals(1.15*body.mass(),push.couple().length(),1e-8);
        assertTrue(push.impulse().length()<2.2*body.mass());
        assertEquals(0,push.couple().plus(longArm.cross(push.impulse())).length(),1e-8);
        body.withLinearVelocity(new Vec3(2,0,0));
        push=FragmentCarry.solve(body,Quat.IDENTITY,longArm,Vec3d.ZERO,new Vec3d(2,0,0));
        assertEquals(0,push.impulse().length(),1e-8);
        assertEquals(0,push.couple().length(),1e-8);
    }
}
