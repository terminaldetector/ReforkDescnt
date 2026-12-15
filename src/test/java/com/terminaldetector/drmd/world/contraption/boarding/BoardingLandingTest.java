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

    @Test void equalOppositePassengerForcesCanStillLoadTheBearing() {
        var body=floor(1,0,0);
        body.react(ZERO,ZERO);
        assertFalse(body.hasReaction());
        body.react(new Vec3(0,-1,0),new Vec3(1,0,0));
        body.react(new Vec3(0,1,0),new Vec3(-1,0,0));
        assertTrue(body.hasReaction(),"the torque couple has zero net linear impulse");
    }
}
