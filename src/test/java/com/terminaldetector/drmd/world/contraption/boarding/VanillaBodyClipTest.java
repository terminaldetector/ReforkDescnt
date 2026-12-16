package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.BodyCollisionQuery;
import com.terminaldetector.drmd.physics.collision.CompoundCollider;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class VanillaBodyClipTest {
    private static final Vec3 ZERO=new Vec3(0,0,0);
    private static BodyBounds actor(double x,double y,double z) {
        return new BodyBounds(new Vec3(x-.3,y,z-.3),new Vec3(x+.3,y+1.8,z+.3));
    }
    private static BodyCollisionQuery hull(Quat rotation,BodyBounds... pieces) {
        return new BodyCollisionQuery(new CompoundCollider(List.of(pieces)),ZERO,ZERO,rotation);
    }
    private static Vec3 move(BodyBounds actor,Vec3 step,BodyCollisionQuery... bodies) {
        return VanillaBodyClip.resolve(actor,step,List.of(bodies),v->v);
    }
    @Test void fallingCellAndWideVehicleSweepARotatedDeckAtSpeed() {
        var deck=hull(new Quat(0,0,Math.sin(Math.PI/8),Math.cos(Math.PI/8)),
                new BodyBounds(new Vec3(-4,-.05,-2),new Vec3(4,.05,2)));
        for (double radius : new double[]{.125,.49,.85}) {
            var box=new BodyBounds(new Vec3(-radius,2,-radius),new Vec3(radius,3,radius));
            var clipped=move(box,new Vec3(0,-8,0),deck);
            // Lowest corner of the moving box cannot cross this 45 degree face.
            assertTrue(2+clipped.y()-clipped.x()-radius >= .05*Math.sqrt(2)-1e-6);
            assertTrue(clipped.x()<0);
        }
    }
    @Test void thinWallStopsFastMovementAndPermitsTangentialAndEscapingMotion() {
        var wall=hull(Quat.IDENTITY,new BodyBounds(new Vec3(1,0,-2),new Vec3(1.0625,3,2)));
        var d=move(actor(0,0,0),new Vec3(7,0,1),wall);
        assertEquals(.7,d.x(),1e-6);
        assertEquals(1,d.z(),1e-9);
        var exit=new Vec3(-1,0,0);
        assertEquals(exit,move(actor(.85,0,0),exit,wall));
        var tangent=new Vec3(0,0,1);
        assertEquals(tangent,move(actor(.7,0,0),tangent,wall));
    }
    @Test void actualLocalShapesLeaveDoorwayAndCutoutsTraversable() {
        var left=new BodyBounds(new Vec3(1,0,-2),new Vec3(2,3,-.5));
        var right=new BodyBounds(new Vec3(1,0,.5),new Vec3(2,3,2));
        var door=new BodyBounds(new Vec3(1,0,-.5),new Vec3(1.1875,2,.5));
        var move=new Vec3(3,0,0);
        assertEquals(move,move(actor(0,0,0),move,hull(Quat.IDENTITY,left,right)));
        assertEquals(.7,move(actor(0,0,0),move,hull(Quat.IDENTITY,left,right,door)).x(),1e-6);
    }
    @Test void inclinedSurfaceUsesItsOwnNormalAndRespectsWorldClearance() {
        double half=Math.PI/12;
        var floor=hull(new Quat(0,0,Math.sin(half),Math.cos(half)),
                new BodyBounds(new Vec3(-4,-.5,-2),new Vec3(4,0,2)));
        var start=actor(0,.3*Math.tan(2*half)+.001,0);
        var step=new Vec3(1,-.05,0);
        var climbed=move(start,step,floor);
        assertTrue(climbed.x()>.65 && climbed.y()>.3);
        assertEquals(Math.tan(2*half),(climbed.y()+.001)/climbed.x(),1e-5);
        var blocked=VanillaBodyClip.resolve(start,step,List.of(floor),v->ZERO);
        assertEquals(ZERO,blocked);
    }
    @Test void slidingHitsTheSecondHullAndGroundMovementDoesNotCatchAtSeams() {
        var wall=hull(Quat.IDENTITY,new BodyBounds(new Vec3(1,0,-3),new Vec3(2,3,3)));
        var other=hull(Quat.IDENTITY,new BodyBounds(new Vec3(-2,0,1.2),new Vec3(3,3,1.5)));
        var d=move(actor(0,0,0),new Vec3(2,0,2),wall,other);
        assertEquals(.7,d.x(),1e-6);
        assertEquals(.9,d.z(),1e-6);
        var deck=hull(Quat.IDENTITY,new BodyBounds(new Vec3(-2,-1,-1),new Vec3(.5,0,1)),
                new BodyBounds(new Vec3(.5,-1,-1),new Vec3(2,0,1)));
        var stride=new Vec3(1,0,0);
        assertEquals(stride,move(actor(0,0,0),stride,deck));
    }
    @Test void overheadAndLandingRespectOccupiedThicknessAtCubicHeights() {
        for (double y:new double[]{-500000,500000}) {
            var plate=hull(Quat.IDENTITY,new BodyBounds(new Vec3(-5,y,-5),new Vec3(5,y+.25,5)));
            assertEquals(-2.75,move(actor(0,y+3,0),new Vec3(0,-9,0),plate).y(),1e-6);
            assertEquals(1.2,move(actor(0,y-3,0),new Vec3(0,5,0),plate).y(),1e-6);
        }
    }
}
