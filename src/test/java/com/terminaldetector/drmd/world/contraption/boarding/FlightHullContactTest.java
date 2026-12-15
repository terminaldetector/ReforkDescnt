package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.d6.D6Mat3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.CompoundCollider;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FlightHullContactTest {
    private static final Vec3 ZERO=new Vec3(0,0,0);
    private static final DynamicBodyAttachment.Motion AIR=(p,q,d)->new DynamicBodyAttachment.Move(d,List.of());

    private static BodyMotion wall(double x,double speed) {
        var from=new Vec3(x,0,0);
        var velocity=new Vec3(speed,0,0);
        var q=new Quat(0,Math.sqrt(.5),0,Math.sqrt(.5));
        var body=new D6PhysicsBody().withMass(0).withInertia(D6Mat3.diagonal(10,10,10))
                .withRotation(q).withPosition(from).withLinearVelocity(velocity);
        var shape=new CompoundCollider(List.of(new BodyBounds(new Vec3(-4,-3,-.0625),new Vec3(4,3,.0625))));
        return new BodyMotion(9,shape,ZERO,from,q,from.plus(velocity.scaled(.05)),q,body);
    }

    @Test void gliderCannotCrossARotatedThinPanelInOneStep() {
        var state=new DynamicBodyAttachment.State(new Vec3(-6,0,0),new Vec3(240,0,0),false,-1);
        var stop=DynamicBodyAttachment.freeFlight(state,List.of(wall(0,0)),2.2,2.15,.05,AIR);
        assertTrue(stop.feet().x() < -1.09 && stop.feet().x() > -1.3);
        assertTrue(stop.velocity().x()<.01);
    }

    @Test void incomingPanelPushesAnIdleSuitPastTheOriginalCaptureWindow() {
        var state=new DynamicBodyAttachment.State(ZERO,ZERO,false,-1);
        var pushed=DynamicBodyAttachment.freeFlight(state,List.of(wall(-5,200)),.6,1.8,.05,AIR);
        assertTrue(pushed.feet().x()>5.29);
        var bounds=BoardingWorldMotion.captureBounds(state,BoardingWorldMotion.CaptureMode.HULL,.6,1.8);
        assertFalse(FlightHullContact.inside(bounds,ZERO,pushed.feet(),.6,1.8));
        assertTrue(FlightHullContact.inside(bounds,ZERO,new Vec3(.4,0,0),.6,1.8));
    }

    @Test void replayKeepsAnApproachingHullOutsideTheFirstTickMargin() {
        var box=new Box(-.3,0,-.3,.3,1.8,.3).expand(FlightBodySystem.predictionMargin(0));
        var distant=new Vec3(-65,0,0);
        assertFalse(FlightBodySystem.passes(box,distant,distant,1));
        assertTrue(FlightBodySystem.passes(box,distant,distant.plus(new Vec3(76.8,0,0)),1));
        assertTrue(FlightBodySystem.predictionMargin(2)>65);
        assertTrue(FlightBodySystem.mayTouch(new DynamicBodyAttachment.State(ZERO,ZERO,false,-1),
                2.2,2.15,distant,new Vec3(2,0,0),1));
    }

    @Test void theSeatIsNotTheRidersFeet() {
        var hull=new Box(-1.1,85.1,-1.1,1.1,86.3,1.1);
        var occupied=FlightHullContact.occupied(hull,84.85,1.8);
        assertEquals(84.85,occupied.minY,1e-9);
        assertEquals(86.65,occupied.maxY,1e-9);
        assertEquals(2.2,occupied.getLengthX(),1e-9);
        assertEquals(hull,FlightHullContact.occupied(hull,85.3,.8));
    }

    @Test void retainsTangentAndAnAlreadyFasterDeparture() {
        var incoming=new Vec3d(60,0,7);
        var hit=new Vec3d(-60,0,0);
        assertEquals(new Vec3d(0,0,7),FlightHullContact.resolve(incoming,incoming,hit));
        var departing=new Vec3d(-25,0,8);
        assertEquals(departing,FlightHullContact.resolve(incoming,departing,hit));
    }
}
