package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.CompoundCollider;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BoardingLandingTest {
    private static final Vec3 ZERO = new Vec3(0,0,0);

    private static BodyMotion floor(int id,double x,double y) {
        var pos=new Vec3(x,y,0);
        var shape=new CompoundCollider(List.of(new BodyBounds(new Vec3(-2,-1,-2),new Vec3(2,0,2))));
        var body=new D6PhysicsBody().withMass(10).withPosition(pos);
        return new BodyMotion(id,shape,ZERO,pos,Quat.IDENTITY,pos,Quat.IDENTITY,body);
    }

    @Test void freshBoardingAndRestingAdmissionAgreeOnTheSameFloor() {
        var parent=floor(1,-2,0);
        var child=floor(2,2,0);
        var foot=new Vec3(.15,0,0);
        for(var bodies:List.of(List.of(parent,child),List.of(child,parent))) {
            var stationary=DynamicBodyAttachment.landing(bodies,foot,foot,.6,1.8);
            var swept=DynamicBodyAttachment.landing(bodies,new Vec3(.15,.45,0),new Vec3(.15,-.15,0),.6,1.8);
            assertSame(child,stationary.body());
            assertSame(child,swept.body());
            assertEquals(.75,swept.fraction(),1e-8);
        }
        var lip=floor(3,-2,.12);
        var first=DynamicBodyAttachment.landing(List.of(child,lip),new Vec3(.15,.45,0),new Vec3(.15,-.15,0),.6,1.8);
        assertSame(lip,first.body());
        assertEquals(.55,first.fraction(),1e-8);
    }

    private static BodyMotion lift(Vec3 displacement) {
        var shape=new CompoundCollider(List.of(new BodyBounds(new Vec3(-2,-1,-2),new Vec3(2,0,2))));
        var body=new D6PhysicsBody().withMass(0).withLinearVelocity(displacement.scaled(20));
        return new BodyMotion(2,shape,ZERO,ZERO,Quat.IDENTITY,displacement,Quat.IDENTITY,body);
    }

    @Test void initialTouchOnALiftUsesItsEndHeightAndKeepsParentGravity() {
        var field=new BodyGravityField(new Vec3(0,-20,0),
            new BodyBounds(new Vec3(-8,-4,-8),new Vec3(8,8,8)));
        var parent=new BodyMotion(1,new CompoundCollider(List.of(
            new BodyBounds(new Vec3(-2,-4,-2),new Vec3(2,-3,2)))),
            ZERO,ZERO,Quat.IDENTITY,ZERO,Quat.IDENTITY,new D6PhysicsBody().withMass(0),field);
        var from=new Vec3(0,.2,0);
        var feet=new Vec3(.15,-.5,.05);
        for(double height:new double[]{.3,-.3}) {
            var child=lift(new Vec3(.1,height,0));
            var state=DynamicBodyAttachment.board(List.of(parent,child),from,feet,feet.minus(from).scaled(20),
                .6,1.8,(start,move)->move);
            assertNotNull(state);
            assertTrue(state.grounded());
            assertEquals(2,state.support());
            assertEquals(1,state.gravityOwner());
            assertEquals(height,state.feet().y(),1e-7);
            assertEquals(height*20,state.velocity().y(),1e-7);
            assertEquals(feet.x(),state.feet().x(),1e-7);
            assertEquals(feet.z(),state.feet().z(),1e-7);
        }
    }

    @Test void admissionCannotAnchorToAPassingLipOrThroughAnObstruction() {
        var from=new Vec3(0,.1,0);
        var feet=new Vec3(0,-.3,0);
        var velocity=feet.minus(from).scaled(20);
        assertNull(DynamicBodyAttachment.board(List.of(lift(new Vec3(3,0,0))),from,feet,velocity,
            .6,1.8,(start,move)->fail("the platform has already slid away")));
        assertNull(DynamicBodyAttachment.board(List.of(lift(new Vec3(0,.3,0))),from,feet,velocity,
            .6,1.8,(start,move)->ZERO));
    }

    @Test void equalOppositePassengerForcesCanStillLoadTheBearing() {
        var body=floor(1,0,0);
        body.react(ZERO,ZERO);
        assertFalse(body.hasReaction());
        body.react(new Vec3(0,-1,0),new Vec3(1,0,0));
        body.react(new Vec3(0,1,0),new Vec3(-1,0,0));
        assertTrue(body.hasReaction(),"the torque couple has zero net linear impulse");
    }
}
