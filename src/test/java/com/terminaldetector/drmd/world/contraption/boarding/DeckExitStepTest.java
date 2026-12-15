package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6Mat3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.CompoundCollider;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DeckExitStepTest {
    private static final Vec3 ZERO=new Vec3(0,0,0),FWD=new Vec3(0,0,1);
    private static final double LIP=.14644664;

    private static BodyMotion deck(boolean roof) {
        var floor=new BodyBounds(new Vec3(-2,-1,-3),new Vec3(2,0,.30));
        var ceiling=new BodyBounds(new Vec3(-1,1.9,-1),new Vec3(1,2.1,1));
        var hull=new CompoundCollider(roof?List.of(floor,ceiling):List.of(floor));
        var body=new D6PhysicsBody().withMass(0).withInertia(D6Mat3.diagonal(1,1,1)).withPosition(ZERO);
        return new BodyMotion(9,hull,ZERO,ZERO,Quat.IDENTITY,ZERO,Quat.IDENTITY,body);
    }

    private static OrientedCharacterClip ground(double height) {
        var edge=new BodyBounds(new Vec3(-4,-1,.30),new Vec3(4,height,5));
        return new OrientedCharacterClip(new CompoundCollider(List.of(edge)),.6,1.8);
    }

    @Test void exitsRoundedDoorOntoSolidWorldFloor() {
        var grounded=new DynamicBodyAttachment.State(ZERO,ZERO,true,9);
        var result=DynamicBodyAttachment.step(grounded,new DynamicBodyAttachment.Input(0,1,false,FWD),
                List.of(deck(false)),.6,1.8,.05,ground(LIP));
        assertTrue(result.feet().z()>.001, result::toString);
        assertEquals(LIP,result.feet().y(),1e-5);
    }

    @Test void noStepThroughLintelHighObstacleOrDuringFlight() {
        for (boolean roof:List.of(true,false)) {
            var result=DynamicBodyAttachment.step(new DynamicBodyAttachment.State(ZERO,ZERO,true,9),
                    new DynamicBodyAttachment.Input(0,1,false,FWD),List.of(deck(roof)),.6,1.8,.05,ground(roof?LIP:.8));
            assertEquals(0,result.feet().z(),1e-6);
            assertEquals(0,result.feet().y(),1e-6);
        }
        var suit=DynamicBodyAttachment.freeFlight(new DynamicBodyAttachment.State(ZERO,FWD.scaled(6),false,-1),
                List.of(deck(false)),.6,1.8,.05,ground(LIP));
        assertEquals(0,suit.feet().z(),1e-6);
        assertEquals(0,suit.feet().y(),1e-6);
    }
}
