package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingWorldMotion.CaptureBounds;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingWorldMotion.CaptureMode;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightCaptureBoundsTest {
    private static CaptureBounds region(DynamicBodyAttachment.State state, CaptureMode mode) {
        return BoardingWorldMotion.captureBounds(state, mode, .6, 1.8);
    }

    private static int cells(CaptureBounds b) {
        return (b.x1()-b.x0()+1)*(b.y1()-b.y0()+1)*(b.z1()-b.z0()+1);
    }

    @Test void emptySkyAndSurfaceFlightsScanOnlyTheSuitSweepAndShapeHalo() {
        int full=0, compact=0;
        for(int tick=0;tick<256;tick++) {
            var state=new DynamicBodyAttachment.State(new Vec3(.5,68.02,tick*1.375),new Vec3(0,-.01,27.5),false,-1);
            full+=cells(region(state,CaptureMode.HULL));
            compact+=cells(region(state,CaptureMode.FREE));
        }
        assertTrue(compact*4 < full,"cells before="+full+" after="+compact);
    }

    @Test void sweptPlayerAndOverhangingNeighbourShapesRemainInsideTheFence() {
        var random=new Random(42);
        for(int i=0;i<1000;i++) {
            var feet=new Vec3(random.nextDouble(-40,40),i%2==0?523280:-32,random.nextDouble(-40,40));
            var velocity=new Vec3(random.nextDouble(-640,640),random.nextDouble(-640,640),random.nextDouble(-640,640));
            var state=new DynamicBodyAttachment.State(feet,velocity,false,-1);
            var region=region(state,CaptureMode.FREE);
            for(var pos:new Vec3[]{feet,feet.plus(velocity.scaled(.05))}) {
                var bounds=PassengerFrame.box(pos,.6,1.8,Quat.IDENTITY).bounds();
                assertTrue(region.x0()<=bounds.min().x()-1 && region.x1()+1>=bounds.max().x()+1);
                assertTrue(region.y0()<=bounds.min().y()-1 && region.y1()+1>=bounds.max().y()+1);
                assertTrue(region.z0()<=bounds.min().z()-1 && region.z1()+1>=bounds.max().z()+1);
            }
        }
    }

    @Test void tiltedBodyOversizePlayerAndExtremeSpeedKeepConservativeSnapshot() {
        var feet=new Vec3(.1,64,.5);
        var rotated=new DynamicBodyAttachment.State(feet,new Vec3(0,0,10),false,-1,new Quat(.5,.5,.5,.5),-1);
        assertEquals(region(rotated,CaptureMode.HULL),region(rotated,CaptureMode.FREE));
        var fast=new DynamicBodyAttachment.State(feet,new Vec3(0,0,-1000),false,-1);
        assertEquals(region(fast,CaptureMode.HULL),region(fast,CaptureMode.FREE));
        var normal=new DynamicBodyAttachment.State(feet,new Vec3(0,0,-10),false,-1);
        assertEquals(region(normal,CaptureMode.HULL),BoardingWorldMotion.captureBounds(normal,CaptureMode.FREE,3,5));
    }

    @Test void trimmedReplayContainsEveryMatchingPathAndKeepsOverhangs() {
        var low=new DynamicBodyAttachment.State(new Vec3(.33,70000.01,-.65),new Vec3(0,0,6),false,-1);
        var high=new DynamicBodyAttachment.State(new Vec3(.66,70000.15,-.62),new Vec3(0,0,6),false,-1);
        var key=region(low,CaptureMode.FREE);
        assertEquals(key,region(high,CaptureMode.FREE));
        var replay=key.sweep(low,.6,1.8,true);
        for(var s:new DynamicBodyAttachment.State[]{low,high}) {
            var sweep=key.sweep(s,.6,1.8,false);
            for(int axis=0;axis<3;axis++) {
                assertTrue(BodyBounds.component(replay.min(),axis)
                        <=BodyBounds.component(sweep.min(),axis));
                assertTrue(BodyBounds.component(replay.max(),axis)
                        >=BodyBounds.component(sweep.max(),axis));
            }
            assertFalse(sweep.intersects(0,69999,-1,1,70000,0));
            assertTrue(sweep.intersects(0,69999,-1,1,70000.5,0));
            assertNull(region(s,CaptureMode.HULL).sweep(s,.6,1.8,false));
        }
    }
}
