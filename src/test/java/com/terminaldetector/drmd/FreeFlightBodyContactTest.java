package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.d6.*;
import com.terminaldetector.drmd.physics.collision.*;
import com.terminaldetector.drmd.world.contraption.boarding.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FreeFlightBodyContactTest {
    private static final Vec3 ZERO=new Vec3(0,0,0);
    private static Vec3 v(double x,double y,double z){return new Vec3(x,y,z);}
    private static final DynamicBodyAttachment.Motion FREE=(p,q,d)->new DynamicBodyAttachment.Move(d,List.of());
    private static DynamicBodyAttachment.State state(Vec3 p,Vec3 v){return new DynamicBodyAttachment.State(p,v,false,-1);}
    private static CompoundCollider wall(){return new CompoundCollider(List.of(new BodyBounds(v(-8,-8,-.01),v(8,8,.01))));}
    private static BodyMotion motion(CompoundCollider shape,D6PhysicsBody body,Vec3 from,Quat before) {
        return new BodyMotion(1,shape,ZERO,from,before,body.position(),body.rotation(),body);
    }
    private static D6PhysicsBody body(double mass,Vec3 p,Vec3 velocity){return new D6PhysicsBody().withMass(mass).withInertia(D6Mat3.diagonal(100,100,100)).withPosition(p).withLinearVelocity(velocity);}
    private static DynamicBodyAttachment.State fly(DynamicBodyAttachment.State s,List<BodyMotion> bodies){return DynamicBodyAttachment.freeFlight(s,bodies,.6,1.8,.05,FREE);}

    @Test void preintegratedFlightVelocityGetsNoWalkingGravityOrFrameAlignment() {
        var q=new Quat(Math.sin(.4),0,0,Math.cos(.4));
        var s=new DynamicBodyAttachment.State(v(1,4,3),v(3,2,1),true,99,q,99);
        var result=fly(s,List.of());
        assertEquals(s.feet().plus(s.velocity().scaled(.05)).x(),result.feet().x(),1e-12);
        assertEquals(s.feet().plus(s.velocity().scaled(.05)).y(),result.feet().y(),1e-12);
        assertEquals(s.velocity(),result.velocity());assertEquals(q,result.frame());
        assertFalse(result.grounded());assertEquals(-1,result.support());assertEquals(-1,result.gravityOwner());
    }
    @Test void suitDoesNotSilentlyEnterTheWalkingFieldWhileFlightOwnsMovement() {
        var b=body(0,ZERO,ZERO);
        var field=new BodyGravityField(v(0,-32,0),new BodyBounds(v(-4,-4,-4),v(4,4,4)));
        var m=new BodyMotion(1,new CompoundCollider(List.of()),ZERO,ZERO,Quat.IDENTITY,ZERO,Quat.IDENTITY,b,field);
        var result=fly(state(ZERO,v(1,2,3)),List.of(m));
        assertEquals(v(1,2,3),result.velocity());assertEquals(-1,result.gravityOwner());
    }
    @Test void maxSpeedFlightCannotTunnelThroughAThinHullAndPreservesTangentialSpeed() {
        var b=body(0,ZERO,ZERO);var result=fly(state(v(0,0,-10),v(3,2,512)),List.of(motion(wall(),b,ZERO,Quat.IDENTITY)));
        assertTrue(result.feet().z()<=-.31+1e-6);assertTrue(result.feet().z()>-.32);
        assertEquals(0,result.velocity().z(),1e-8);assertEquals(3,result.velocity().x(),1e-9);assertEquals(2,result.velocity().y(),1e-9);
    }
    @Test void fastMovingHullCannotCrossAnIdlePilot() {
        var b=body(0,v(0,0,2),v(0,0,80));
        var result=fly(state(ZERO,ZERO),List.of(motion(wall(),b,v(0,0,-2),Quat.IDENTITY)));
        assertTrue(result.feet().z()>=2.31-1e-5,"contact must advance with the actual moving surface");
        assertEquals(80,result.velocity().z(),1e-8);
    }
    @Test void separatingPilotIsNotWeldedToTheHull() {
        var b=body(0,ZERO,v(0,0,1));var start=state(v(0,0,-.31),v(0,0,-4));
        var result=fly(start,List.of(motion(wall(),b,ZERO,Quat.IDENTITY)));
        assertEquals(-4,result.velocity().z(),1e-10);assertEquals(-.51,result.feet().z(),1e-10);
    }
    @Test void rotatedCompoundDoorRemainsOpenAndTheAdjacentWallStopsFlight() {
        var q=new Quat(0,Math.sin(.3),0,Math.cos(.3));var b=body(0,ZERO,ZERO).withRotation(q);
        var door=new CompoundCollider(List.of(new BodyBounds(v(-3,-4,-.1),v(-.8,4,.1)),new BodyBounds(v(.8,-4,-.1),v(3,4,.1))));
        var start=state(q.rotate(v(0,0,-2)),q.rotate(v(0,0,80)));
        var through=fly(start,List.of(motion(door,b,ZERO,q)));
        assertTrue(q.inverse().rotate(through.feet()).z()>1.99);
        var stopped=fly(start,List.of(motion(wall(),b,ZERO,q)));
        assertTrue(q.inverse().rotate(stopped.feet()).z()<-.3);assertEquals(0,stopped.velocity().length(),1e-8);
    }
    @Test void FlightContactTransfersEqualAndOppositeMomentumToTheRealHull() {
        var b=body(20,ZERO,ZERO);var result=fly(state(v(0,-.9,-1),v(0,0,40)),List.of(motion(wall(),b,ZERO,Quat.IDENTITY)));
        assertTrue(b.linearVelocity().z()>0);assertTrue(result.velocity().z()<40);
        assertEquals(40,result.velocity().z()+20*b.linearVelocity().z(),1e-8);
        assertEquals(0,result.velocity().x()+20*b.linearVelocity().x(),1e-8);
    }
    @Test void staticWallClipsThePredictedHullHitBeforeItCanApplyAnImpulse(){
        var hull=body(20,ZERO,ZERO);
        var shape=new CompoundCollider(List.of(new BodyBounds(v(.325,-2,.332),v(2,3,1))));
        var obstacle=motion(shape,hull,ZERO,Quat.IDENTITY);
        DynamicBodyAttachment.Motion wall=(p,q,d)->new DynamicBodyAttachment.Move(
                v(0,d.y(),d.z()),List.of(v(-1,0,0)));
        var result=DynamicBodyAttachment.freeFlight(state(ZERO,v(1.4,0,1.4)),List.of(obstacle),.6,1.8,.05,wall);
        assertEquals(0,result.feet().x(),1e-9);
        assertEquals(.07,result.feet().z(),1e-8);
        assertEquals(1.4,result.velocity().z(),1e-8);
        assertEquals(0,hull.linearVelocity().lengthSquared(),1e-12);
        assertEquals(0,hull.angularVelocity().lengthSquared(),1e-12);
    }

    @Test void ordinaryWorldCollisionRemovesOnlyItsClosingObliqueVelocity() {
        var n=v(-1,0,-1).normalized();
        DynamicBodyAttachment.Motion world=(p,q,d)->new DynamicBodyAttachment.Move(ZERO,List.of(n));
        var result=DynamicBodyAttachment.freeFlight(state(ZERO,v(4,3,2)),List.of(),.6,1.8,.05,world);
        assertEquals(0,result.velocity().dot(n),1e-9);assertEquals(3,result.velocity().y(),1e-9);
        assertEquals(1,result.velocity().x(),1e-9);assertEquals(-1,result.velocity().z(),1e-9);
    }

    @Test void aSuitAtDeckHeightCanCrossSeparateFloorTilesInTwoAxes() {
        var floor = new ArrayList<BodyBounds>();
        for (int x = 192; x < 195; x++) for (int z = 256; z < 259; z++) {
            floor.add(new BodyBounds(v(x,1416,z),v(x+1,1417,z+1)));
        }
        var clip = new OrientedCharacterClip(new CompoundCollider(floor), .6f, 1.8f);
        var feet = v(192.5,1417,256.5);
        var alongDeck = v(1.05,0,1.6);
        var move = clip.move(feet,Quat.IDENTITY,alongDeck);
        assertEquals(alongDeck.x(),move.displacement().x(),1e-12);
        assertEquals(alongDeck.z(),move.displacement().z(),1e-12);
        assertTrue(move.blockingNormals().isEmpty());

        var intoDeck = clip.move(feet,Quat.IDENTITY,v(1.05,-.2,1.6));
        assertEquals(0,intoDeck.displacement().y(),1e-9);
        assertTrue(intoDeck.blockingNormals().contains(v(0,1,0)));
        assertEquals(alongDeck.z(),intoDeck.displacement().z(),1e-12);
    }
}
