package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.CompoundCollider;
import java.util.*;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightSweepTest {
    @Test void flightRejectsRemoteDebrisButKeepsAngularAndCrossingContacts() {
        var feet=new Vec3(-20,523200,7);
        var pilot=new DynamicBodyAttachment.State(feet,new Vec3(80,0,0),false,-1);
        var debris=feet.plus(new Vec3(20,0,0));
        assertFalse(FlightBodySystem.mayTouch(pilot,.6,1.8,debris,debris,1));
        assertTrue(FlightBodySystem.mayTouch(pilot,.6,1.8,debris,debris,16),"rotation can reach the suit");
        assertTrue(FlightBodySystem.mayTouch(pilot,.6,1.8,debris,feet.minus(new Vec3(4,0,0)),1),"fast hull crosses between endpoints");
        var overhead=feet.plus(new Vec3(4,2,0));
        assertTrue(FlightBodySystem.mayTouch(pilot,.6,1.8,overhead,overhead,.25),"head at end of sweep");
        var parallel=feet.plus(new Vec3(1,0,-8));
        assertFalse(FlightBodySystem.mayTouch(pilot,.6,1.8,parallel,parallel.plus(new Vec3(4,0,0)),.5));
    }

    @Test void remoteDebrisDoesNotGateTheClientButFastApproachesAndLargeHullsDo() {
        var feet=new Vec3(-20,523200,7);
        var pilot=new DynamicBodyAttachment.State(feet,new Vec3(80,0,0),false,-1);
        var zero=new Vec3(0,0,0);
        var debris=feet.plus(new Vec3(20,0,0));
        assertFalse(FlightBodySystem.needsShape(pilot,.6,1.8,debris,zero,1));
        assertTrue(FlightBodySystem.needsShape(pilot,.6,1.8,debris,new Vec3(-512,0,0),1));
        assertTrue(FlightBodySystem.needsShape(pilot,.6,1.8,debris,zero,16));
        assertTrue(FlightBodySystem.needsShape(pilot,.6,1.8,feet.plus(new Vec3(9,0,0)),zero,1));
    }

    @Test void commandAndReplayMatchUnfilteredWorldIncludingSimultaneousContacts() {
        var random=new Random(37);
        long raw=0,filtered=0,shared=0;
        int blocked=0;
        for(int i=0;i<1000;i++) {
            var p=new Vec3(random.nextDouble(-24,24),i%2==0?523200.1:-41.3,random.nextDouble(-24,24));
            var v=new Vec3(random.nextDouble(-45,45),random.nextDouble(-48,32),random.nextDouble(-45,45));
            var state=new DynamicBodyAttachment.State(p,v,false,-1);
            var key=BoardingWorldMotion.captureBounds(state,BoardingWorldMotion.CaptureMode.FREE,.6,1.8);
            var boxes=new ArrayList<BodyBounds>();
            for(int j=0;j<96;j++) {
                var origin=p.plus(new Vec3(random.nextDouble(-3,3),random.nextDouble(-2.4,3),random.nextDouble(-3,3)));
                boxes.add(new BodyBounds(origin,origin.plus(new Vec3(.0625+random.nextInt(16)/16.,.125+random.nextInt(24)/16.,.25+random.nextInt(12)/16.))));
            }
            var reference=new OrientedCharacterClip(new CompoundCollider(boxes),.6,1.8).move(p,Quat.IDENTITY,v.scaled(.05));
            if(!reference.blockingNormals().isEmpty())blocked++;
            raw+=boxes.size();
            for(boolean replay:new boolean[]{false,true}) {
                var sweep=key.sweep(state,.6,1.8,replay);
                var selected=boxes.stream().filter(sweep::intersects).toList();
                if(replay)shared+=selected.size();else filtered+=selected.size();
                var actual=new OrientedCharacterClip(new CompoundCollider(selected),.6,1.8).move(p,Quat.IDENTITY,v.scaled(.05));
                assertEquals(reference,actual,"sweep "+i+" replay="+replay);
            }
        }
        assertTrue(blocked>900);
        assertTrue(filtered<shared && shared<raw);
    }
}
