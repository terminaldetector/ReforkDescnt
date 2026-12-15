package com.terminaldetector.drmd.world.contraption.mechanism;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6Mat3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.BodyJointConstraint;
import com.terminaldetector.drmd.physics.collision.CompoundCollider;
import com.terminaldetector.drmd.world.contraption.boarding.BodyGravityField;
import com.terminaldetector.drmd.world.contraption.boarding.BodyMotion;
import com.terminaldetector.drmd.world.contraption.boarding.DynamicBodyAttachment;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DrivenBoardingTest {
    private static final Vec3 ZERO = new Vec3(0,0,0), FORWARD = new Vec3(0,0,1);
    private static final Quat ID = Quat.IDENTITY;
    private static final double DT = .05;
    private static final DynamicBodyAttachment.WorldMove FREE = (p,d) -> d;
    private static final BodyGravityField FIELD = new BodyGravityField(new Vec3(0,-20,0),
        new BodyBounds(new Vec3(-10,-3,-10),new Vec3(10,5,10)));

    private static CompoundCollider deck(double lo,double hi) {
        return new CompoundCollider(List.of(new BodyBounds(new Vec3(lo,-.5,-3),new Vec3(hi,.5,3))));
    }
    private static D6PhysicsBody body(double mass) {
        return new D6PhysicsBody().withMass(mass).withInertia(D6Mat3.diagonal(1,1,1));
    }
    private static BodyMotion parent() {
        return new BodyMotion(10,deck(-4,0),ZERO,ZERO,ID,ZERO,ID,body(0),FIELD);
    }
    private static BodyJointConstraint.Config drive(double rpm,boolean slider) {
        double c=Math.sqrt(.5);
        var axis=slider?new Quat(0,-c,0,c):new Quat(0,0,c,c);
        var kind=slider?BodyJointConstraint.Kind.SLIDER:BodyJointConstraint.Kind.MOTOR;
        double target=ShaftDrive.targetSpeed(rpm,slider,false);
        return new BodyJointConstraint.Config(kind,ZERO,ZERO,axis,axis,-2,2,target,
            MechanicalBearingSystem.driveForce(target,slider,true),Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY);
    }
    /** Use the real reducer and motor. Replay its trajectory as a kinematic
     * fixture so the friction checks can distinguish even a small wrong load. */
    private static BodyMotion driven(double rpm,boolean slider) {
        var mover=body(1);
        var joint=new BodyJointConstraint(body(0),mover,drive(rpm,slider),DT);
        for(int i=0;i<32;i++)joint.solve();
        double halfAngle=mover.angularVelocity().y()*DT/2;
        var rotation=new Quat(0,Math.sin(halfAngle),0,Math.cos(halfAngle));
        var replay=body(0).withLinearVelocity(mover.linearVelocity()).withAngularVelocity(mover.angularVelocity());
        return new BodyMotion(20,deck(0,4),ZERO,ZERO,ID,mover.linearVelocity().scaled(DT),rotation,replay);
    }
    private static DynamicBodyAttachment.State step(DynamicBodyAttachment.State start,
            DynamicBodyAttachment.Input input,BodyMotion child,boolean reverse) {
        return DynamicBodyAttachment.step(start,input,reverse?List.of(child,parent()):List.of(parent(),child),
            .6,1.8,DT,FREE);
    }

    @Test void sliderTakesTheLoadAtTheSeamThenJumpKeepsItsVelocityOnce() {
        for(boolean reverse:new boolean[]{false,true}) for(double rpm:new double[]{120,-120}) {
            var standing=new DynamicBodyAttachment.State(new Vec3(.17,.5,0),ZERO,true,10,ID,10);
            var moved=step(standing,DynamicBodyAttachment.Input.idle(),driven(rpm,true),reverse);
            double speed=rpm/240;
            assertTrue(moved.grounded());
            assertEquals(20,moved.support());
            assertEquals(10,moved.gravityOwner());
            assertEquals(speed,moved.velocity().z(),1e-7);
            assertEquals(speed*DT,moved.feet().z(),1e-7);
            var jump=step(moved,new DynamicBodyAttachment.Input(0,0,true,FORWARD),driven(rpm,true),reverse);
            assertFalse(jump.grounded());
            assertEquals(speed,jump.velocity().z(),1e-7);
            assertEquals(8.4-20*DT,jump.velocity().y(),1e-7);
        }
    }

    @Test void walkingTransfersTractionWithinTheTickInBothDirections() {
        for(int sign:new int[]{-1,1})for(boolean reverse:new boolean[]{false,true}) {
            double initialSpeed=sign>0?0:.25;
            var walking=new DynamicBodyAttachment.State(new Vec3(-sign*.025,.5,0),
                new Vec3(sign*4.3,0,initialSpeed),true,sign>0?10:20,ID,10);
            var moved=step(walking,new DynamicBodyAttachment.Input(sign,0,false,FORWARD),driven(60,true),reverse);
            assertEquals(sign>0?20:10,moved.support());
            assertEquals(10,moved.gravityOwner());
            assertEquals(.19*sign,moved.feet().x(),1e-7);
            assertEquals(sign>0?.25:0,moved.velocity().z(),1e-7);
        }
    }

    @Test void toeCanEnterFlushMovingPlatformButStopsAtRaisedLip() {
        var walking=new DynamicBodyAttachment.State(new Vec3(-.42,.5,0),new Vec3(4.3,0,0),true,10,ID,10);
        var input=new DynamicBodyAttachment.Input(1,0,false,FORWARD);
        var moved=step(walking,input,driven(120,true),false);
        assertEquals(-.205,moved.feet().x(),1e-7);
        assertEquals(4.3,moved.velocity().x(),1e-7);
        var raised=new Vec3(0,.1,0);
        var lip=new BodyMotion(20,deck(0,4),ZERO,raised,ID,raised,ID,body(0));
        var blocked=step(walking,input,lip,false);
        assertEquals(-.3,blocked.feet().x(),1e-6);
        assertEquals(0,blocked.velocity().x(),1e-7);
    }

    @Test void rotatingChildCarriesHeadingEvenWhileTheParentTouchesTheToe() {
        for(boolean reverse:new boolean[]{false,true}) {
            var standing=new DynamicBodyAttachment.State(new Vec3(.17,.5,0),ZERO,true,10,ID,10);
            var moved=step(standing,DynamicBodyAttachment.Input.idle(),driven(90,false),reverse);
            assertEquals(20,moved.support());
            assertEquals(10,moved.gravityOwner());
            assertEquals(Math.sin(Math.PI/8*DT),moved.frame().rotate(FORWARD).x(),1e-7);
        }
    }

    @Test void simultaneousLandingOnBothEdgesUsesThePlatformUnderTheFoot() {
        for(boolean reverse:new boolean[]{false,true}) {
            var falling=new DynamicBodyAttachment.State(new Vec3(.17,.55,0),new Vec3(0,-2,0),false,-1,ID,10);
            var landed=step(falling,DynamicBodyAttachment.Input.idle(),driven(120,true),reverse);
            assertEquals(20,landed.support());
            assertEquals(.5,landed.velocity().z(),1e-7);
            assertEquals(.5,landed.feet().y(),1e-6);
        }
    }

    @Test void jumpReactionReachesParentWithoutSpendingTheMotorBudgetTwice() {
        var base=body(10);
        var child=body(10).withLinearVelocity(FORWARD.scaled(.5));
        var platform=new BodyMotion(20,deck(0,4),ZERO,ZERO,ID,FORWARD.scaled(.5*DT),ID,child);
        var standing=new DynamicBodyAttachment.State(new Vec3(.17,.5,0),FORWARD.scaled(.5),true,10,ID,10);
        var jumped=step(standing,new DynamicBodyAttachment.Input(0,0,true,FORWARD),platform,false);
        assertFalse(jumped.grounded());
        assertEquals(-.84,child.linearVelocity().y(),1e-7);
        var passive=BodyJointConstraint.velocityOnly(base,child,drive(-120,true),DT);
        for(int i=0;i<32;i++)passive.solve();
        assertEquals(-.42,base.linearVelocity().y(),1e-7);
        assertEquals(-.42,child.linearVelocity().y(),1e-7);
        assertEquals(.5,child.linearVelocity().z(),1e-7);
    }
}
