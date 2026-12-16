package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.d6.*;
import com.terminaldetector.drmd.physics.collision.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DropContactTest {
    private static final Vec3 ZERO=new Vec3(0,0,0), DRAG=new Vec3(.98,.98,.98);
    private static final DynamicBodyAttachment.Motion FREE=(p,q,d)->new DynamicBodyAttachment.Move(d,List.of());
    private static BodyMotion deck(int id,double x) {
        var pos=new Vec3(x,0,0);
        var v=new Vec3(0,0,3);
        var body=new D6PhysicsBody().withMass(0).withInertia(D6Mat3.diagonal(10,10,10))
                .withPosition(pos).withLinearVelocity(v);
        var shape=new CompoundCollider(List.of(new BodyBounds(new Vec3(-2,-1,-2),new Vec3(2,0,2))));
        var field=new BodyGravityField(new Vec3(0,-16,0),new BodyBounds(new Vec3(-3,-2,-3),new Vec3(3,2,3)));
        return new BodyMotion(id,shape,ZERO,pos,Quat.IDENTITY,pos.plus(v.scaled(.05)),Quat.IDENTITY,body,field);
    }

    @Test void adjacentDeckCanTakeTheLoadWithoutStealingTheOverlappingField() {
        var left=deck(8,-2);
        var right=deck(3,2);
        for(var order:List.of(List.of(left,right),List.of(right,left))) {
            var state=new DynamicBodyAttachment.State(new Vec3(.25,0,0),new Vec3(0,-.8,3),false,8,Quat.IDENTITY,8);
            var result=DynamicBodyAttachment.dropContact(state,order,.25,.25,FREE,DRAG);
            assertEquals(3,result.support());
            assertEquals(8,result.gravityOwner());
            assertEquals(3,result.velocity().z(),1e-9);
            assertEquals(.15,result.feet().z(),1e-9);
        }
    }

    @Test void leavingTheDeckRestoresAirDragAndReleasesExpiredField() {
        var airborne=new DynamicBodyAttachment.State(new Vec3(1.5,.4,0),new Vec3(0,1,3),true,8,Quat.IDENTITY,8);
        var result=DynamicBodyAttachment.dropContact(airborne,List.of(deck(8,-2),deck(3,2)),.25,.25,FREE,DRAG);
        assertFalse(result.grounded());
        assertEquals(-1,result.support());
        assertEquals(3,result.gravityOwner());
        assertEquals(2.94,result.velocity().z(),1e-9);
    }

    @Test void aFloatingDropAndNativeMobKeepTheirVelocityInAnUnpoweredCabin() {
        var shape=new CompoundCollider(List.of(new BodyBounds(new Vec3(-2,-1,-2),new Vec3(2,0,2))));
        var field=new BodyGravityField(ZERO,new BodyBounds(new Vec3(-3,-2,-3),new Vec3(3,4,3)));
        var room=new BodyMotion(4,shape,ZERO,ZERO,Quat.IDENTITY,ZERO,Quat.IDENTITY,new D6PhysicsBody().withMass(0),field);
        var initial=new DynamicBodyAttachment.State(new Vec3(0,1,0),new Vec3(2,.3,1),false,-1);
        var drop=DynamicBodyAttachment.dropContact(initial,List.of(room),.25,.25,FREE,DRAG);
        var mob=DynamicBodyAttachment.nativeContact(initial,List.of(room),.6,1.8,FREE,1,new Vec3(.91,.98,.91),ZERO);
        assertTrue(mob.field().weightless());
        for(var result:List.of(drop,mob.state())) {
            assertEquals(4,result.gravityOwner());
            assertFalse(result.grounded());
            assertEquals(initial.velocity(),result.velocity());
        }
    }
}
