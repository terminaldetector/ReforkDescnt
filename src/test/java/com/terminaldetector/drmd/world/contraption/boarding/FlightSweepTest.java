package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.CompoundCollider;
import java.util.*;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightSweepTest {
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
