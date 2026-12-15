package com.terminaldetector.drmd.ai;

import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TripodNavigationTest {
    private static final Vec3d EAST=new Vec3d(1,0,0), UP=new Vec3d(0,1,0);

    @Test void fullWidthFlyerGoesOverWallOrUnderOverhangInBoundedSteps(){
        for(int sign:new int[]{1,-1}){
            var hull=new Box(-6.56,0,-6.56,6.56,16,6.56);
            var barrier=sign>0?new Box(8,-32,-40,11,6,40):new Box(8,10,-40,11,48,40);
            int[] probes={0};
            var search=TripodNavigation.bypass(EAST,(a,b)->{
                probes[0]++;
                var from=TripodNavigation.offset(a);
                var to=TripodNavigation.offset(b);
                assertEquals(3.5,to.distanceTo(from),1e-8);
                // Only the centre lane has loaded cubes. Lateral exits stay unavailable.
                return b.z()==0 && !hull.offset(from).union(hull.offset(to)).intersects(barrier);
            });
            for(int tick=0;tick<100&&search.status()==BoundedFlightPath.Status.SEARCHING;tick++){
                int before=probes[0];
                int used=search.step(2);
                assertTrue(probes[0]-before<=6*used);
            }
            assertEquals(BoundedFlightPath.Status.FOUND,search.status());
            assertTrue(search.path().stream().anyMatch(c->sign*c.y()>=2));
            assertTrue(search.path().stream().allMatch(c->c.z()==0));
            assertTrue(TripodNavigation.offset(search.path().getLast()).x>=21);
        }
    }

    @Test void unknownHullDoesNotProduceAnEscapeRoute(){
        var search=TripodNavigation.bypass(UP,(a,b)->false);
        assertEquals(1,search.step(2));
        assertEquals(BoundedFlightPath.Status.NO_ROUTE,search.status());
        assertTrue(search.path().isEmpty());
    }

    @Test void mothershipClearsTallShelfWithItsEntireRearAndUnderslungPayload(){
        var hull=new Box(-15.5,0,-11.5,15.5,10,11.5);
        var payload=new Box(-3,-6,-3,3,0,3);
        var assembly=hull.union(payload);
        var shelf=new Box(16,-100,-100,100,8,100);
        var route=TripodNavigation.bypass(EAST,assembly,(a,b)->{
            var swept=assembly.offset(TripodNavigation.offset(a)).union(assembly.offset(TripodNavigation.offset(b)));
            // Only the central flight lane and space above the current altitude are loaded.
            return b.z()==0&&b.y()>=0&&!swept.intersects(shelf);
        });
        for(int tick=0;tick<180&&route.status()==BoundedFlightPath.Status.SEARCHING;tick++)route.step(2);
        assertEquals(BoundedFlightPath.Status.FOUND,route.status());
        var last=assembly.offset(TripodNavigation.offset(route.path().getLast()));
        assertTrue(last.minY>=shelf.maxY);
        assertTrue(last.minX>=shelf.minX);
        assertTrue(route.visitedCells()<=320);
    }

    @Test void cargoCannotPassUnderALowCeilingThatClearsTheBareHull(){
        var floor=new Box(16,-100,-100,100,0,100);
        var ceiling=new Box(16,12,-100,100,100,100);
        for(boolean loaded:new boolean[]{false,true}){
            var hull=new Box(-15.5,loaded?-6:0,-11.5,15.5,10,11.5);
            var route=TripodNavigation.bypass(EAST,hull,(a,b)->{
                var swept=hull.offset(TripodNavigation.offset(a)).union(hull.offset(TripodNavigation.offset(b)));
                return b.x()>=0&&b.z()==0&&!swept.intersects(floor)&&!swept.intersects(ceiling);
            });
            for(int tick=0;tick<180&&route.status()==BoundedFlightPath.Status.SEARCHING;tick++)route.step(2);
            assertEquals(loaded?BoundedFlightPath.Status.NO_ROUTE:BoundedFlightPath.Status.FOUND,route.status());
        }
    }

    @Test void twoLeadingFacesCoverDiagonalHeadroomWithoutRecheckingTheWholeInterior(){
        var hull=new Box(-14.5,70_000,-14.5,14.5,70_050,14.5);
        var chassis=FlightRouteSpace.chassis(hull,UP,3.5);
        assertEquals(70_003.5,chassis.minY,1e-9);
        var swept=chassis.union(chassis.offset(1,0,-1));
        var x=FlightRouteSpace.leadingFace(chassis,swept,0,1);
        var z=FlightRouteSpace.leadingFace(chassis,swept,2,-1);
        assertTrue(x.contains(15,70_049,-15));
        assertTrue(z.contains(0,70_048,-15));
        assertFalse(x.contains(15,70_002,0));
        assertFalse(z.contains(0,70_030,0));
        assertEquals(11,FlightRouteSpace.chassis(hull,EAST.negate(),3.5).maxX,1e-9);
    }

    @Test void stableFlankChangesOnlyOnFailureAndTracksLocalGravity(){
        var flank=new TripodNavigation.Flank();
        var initial=flank.candidate(EAST,UP,true,2);
        flank.accept();
        var diagonal=new Vec3d(1,0,1).normalize();
        assertEquals(0,initial.distanceTo(flank.candidate(diagonal,UP,false,2)),1e-9);
        flank.reject(2);
        assertEquals(0,initial.negate().distanceTo(flank.candidate(diagonal,UP,false,2)),1e-9);
        for(int step=0;step<5;step++)flank.accept();
        assertEquals(diagonal,flank.candidate(diagonal,UP,false,2));
        var vertical=flank.candidate(new Vec3d(0,0,1),EAST,true,3);
        assertEquals(1,Math.abs(vertical.y),1e-9);
    }

    @Test void dronesAnticipateAHullWithoutLookingPastTheRendezvous(){
        assertEquals(.8,DroneNavigation.lookAhead(UP.multiply(.4),100).y,1e-9);
        assertEquals(.6,DroneNavigation.lookAhead(UP.multiply(.4),.36).y,1e-9);
        assertTrue(DroneNavigation.lookAhead(UP.multiply(3),400).length()<4);
        assertSame(Vec3d.ZERO,DroneNavigation.lookAhead(Vec3d.ZERO,400));
    }
}
