package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.ai.BoundedFlightPath.Cell;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class FlightRecoveryTest {
    @Test void wideFlyerKeepsClearanceInEvenWidthShaftAtLunarHeight() {
        var centre=new Vec3d(-7.02,10_105.13,5.95);
        int[] probes={0};
        var anchor=FlightRouteSpace.anchor(centre,delta->{
            probes[0]++;
            var candidate=centre.add(delta);
            return Math.abs(candidate.x+7)<=.1&&Math.abs(candidate.z-6)<=.1;
        });
        assertEquals(new Vec3d(centre.x,10_105.5,centre.z),anchor);
        assertTrue(probes[0]<=7);
    }

    @Test void openRouteSnapsOnceAndBlockedOffsetsNeverMoveTheOrigin() {
        var centre=new Vec3d(-12.3,19.5,14.12);
        var attempts=new ArrayList<Vec3d>();
        assertEquals(new Vec3d(-12.5,19.5,14.5),FlightRouteSpace.anchor(centre,attempts::add));
        assertEquals(1,attempts.size());
        attempts.clear();
        assertEquals(centre,FlightRouteSpace.anchor(centre,d->{attempts.add(d);return false;}));
        assertEquals(3,attempts.size());
        assertEquals(3,attempts.stream().distinct().count());
    }

    @Test void pursuitCanReachAnOverlookWhenTheTargetCellIsTooSmall() {
        var start=new Cell(0,0,0);
        var goal=new Cell(8,0,0);
        var overlook=new Cell(7,2,0);
        BoundedFlightPath.Space space=(a,b)->!goal.equals(b)&&(b.x()!=4||b.y()==2&&b.z()==0);
        int[] probes={0};
        var pursuit=new BoundedFlightPath(start,goal,16,512,space,2,at->{
            probes[0]++;
            assertTrue(Math.abs(at.x()-goal.x())+Math.abs(at.y())+Math.abs(at.z())<=3);
            return at.equals(overlook);
        });
        for(int tick=0;tick<128&&pursuit.status()==BoundedFlightPath.Status.SEARCHING;tick++){
            int before=probes[0];
            int used=pursuit.step(8);
            assertTrue(probes[0]-before<=used);
        }
        assertEquals(BoundedFlightPath.Status.FOUND,pursuit.status());
        assertEquals(overlook,pursuit.path().getLast());
        assertTrue(pursuit.path().contains(new Cell(4,2,0)));
        assertFalse(pursuit.path().contains(goal));
    }

    @Test void anUnknownOrOccludedEndpointNeverQualifiesAsAnOverlook() {
        var start=new Cell(0,0,0);
        var goal=new Cell(2,0,0);
        BoundedFlightPath.Space corridor=(a,b)->b.y()==0&&b.z()==0&&b.x()==1;
        var pursuit=new BoundedFlightPath(start,goal,4,32,corridor,2,at->at.equals(start));
        pursuit.step(8);
        assertEquals(BoundedFlightPath.Status.NO_ROUTE,pursuit.status());
        assertTrue(pursuit.path().isEmpty());
    }

    @Test void diagonalShortcutDistinguishesAFreeCornerFromAThinPanel() {
        var hull=new Box(-5,70_000,-2,-4.5,70_000.5,-1.5);
        var step=new Vec3d(2,-2,1);
        var corner=new Box(-3.5,70_000,-2,-3,70_001,-1);
        var panel=new Box(-4,69_999,-1.5,-3.98,69_999.25,-1);
        assertTrue(hull.stretch(step).intersects(corner));
        assertFalse(FlightRouteSpace.crosses(hull,step,corner));
        assertFalse(FlightRouteSpace.crosses(hull.offset(step),step.negate(),corner));
        assertTrue(FlightRouteSpace.crosses(hull,step,panel));
        assertTrue(FlightRouteSpace.crosses(hull.offset(step),step.negate(),panel));
    }

    @Test void touchingEdgesAndParallelWallsDoNotBlockButInitialOverlapDoes() {
        var hull=new Box(0,0,0,1,1,1);
        var step=new Vec3d(2,2,0);
        assertFalse(FlightRouteSpace.crosses(hull,step,new Box(2,0,0,3,1,1)));
        assertFalse(FlightRouteSpace.crosses(hull,step,new Box(1,1,1,2,2,2)));
        assertFalse(FlightRouteSpace.crosses(hull,step,new Box(3,2,0,4,3,1)));
        assertTrue(FlightRouteSpace.crosses(hull,step,new Box(2,0,0,3,1.01,1)));
        assertTrue(FlightRouteSpace.crosses(hull,step,new Box(-.5,-.5,0,.25,.25,1)));
        assertTrue(FlightRouteSpace.crosses(hull,Vec3d.ZERO,hull));
    }

    @Test void aMovingObstacleForcesAShorterSweepOrAReplan() {
        var route=List.of(new Cell(0,0,0),new Cell(0,1,0),new Cell(1,1,0),
                new Cell(2,1,0),new Cell(3,1,0));
        var probes=new ArrayList<Cell>();
        assertEquals(3,DroneNavigation.waypoint(route,1,probes::add));
        assertEquals(List.of(route.get(3)),probes);
        assertEquals(1,DroneNavigation.waypoint(route,1,at->at.x()==0));
        probes.clear();
        assertEquals(-1,DroneNavigation.waypoint(route,1,at->{probes.add(at);return false;}));
        assertEquals(List.of(route.get(3),route.get(2),route.get(1)),probes);
    }
}
