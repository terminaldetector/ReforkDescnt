package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.client.hud.WireMapRenderer.Landmark;
import com.terminaldetector.drmd.network.SubspaceSync;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WireMapLandmarkTest {
    private final BlockPos arena=new BlockPos(18_000_000,510_000,-25_000_000);
    private final BlockPos outside=arena.add(-32,0,27);

    @Test void localGateIsTheReturnAndTheRemoteEntryNeverBecomesAMarker() {
        var chart=new SubspaceSync.Chart(outside,arena,arena.add(12,-5,17),
                arena.add(12,5,8),arena.add(-10,7,29),true);
        assertEquals(arena,Landmark.RETURN.at(chart));
        assertEquals(chart.cache(),Landmark.CACHE.at(chart));
        assertEquals(chart.near(),Landmark.A.at(chart));
        assertEquals(chart.far(),Landmark.B.at(chart));
        for(var mark:Landmark.values())assertNotEquals(outside,mark.at(chart));
    }

    @Test void brokenAndUnloadedLandmarksLeaveNoActivePin() {
        var chart=new SubspaceSync.Chart(outside,arena,null,null,null,false);
        for(var mark:Landmark.values())assertNull(mark.at(chart));
    }

    @Test void pilotAndContactUseTheSameBlockAltitudeAsMissionWaypoints() {
        var delta=WireMapRenderer.destination(new BlockPos(-7,204,-8)).subtract(12.5,11,-56.5);
        assertEquals(193,Math.round(delta.y));
        assertEquals(200,Math.round(delta.length()));
    }

    @Test void gridKeepsItsWorldPhaseAcrossSignedChunkBoundaries(){
        for(int origin:new int[]{-25000001,-17,-16,-15,-1,0,1,15,16,17,18000003}) {
            int first=WireMapRenderer.Projection.firstGrid(origin);
            assertTrue(first>=-24 && first<-20);
            assertEquals(0,Math.floorMod(origin+first,4));
        }
    }

    @Test void rebasingAHighAltitudeSurveyKeepsFlightAndContactsStableAtMaximumZoom(){
        Vec3d pilot = Vec3d.of(arena).add(5.75,3.25,-4.5);
        Vec3d contact = pilot.add(2.5,-4.25,.75);
        for(float pitch:new float[]{-80,0,32,90}) {
            var a = new WireMapRenderer.Projection(9,60,302,78,43,pitch,5,pilot.subtract(Vec3d.of(arena)));
            var b = new WireMapRenderer.Projection(9,60,302,78,43,pitch,5,Vec3d.ZERO);
            assertEquals(160f,a.sx(5.75f,-4.5f),.0001f);
            assertEquals(99f,a.sy(5.75f,3.25f,-4.5f),.0001f);
            Vec3d old=contact.subtract(Vec3d.of(arena)), shifted=contact.subtract(pilot);
            assertEquals(a.sx((float)old.x,(float)old.z),b.sx((float)shifted.x,(float)shifted.z),.0001f);
            assertEquals(a.sy((float)old.x,(float)old.y,(float)old.z),
                    b.sy((float)shifted.x,(float)shifted.y,(float)shifted.z),.0001f);
            assertEquals(a.horizontal(1,0),b.horizontal(1,0),.0001f);
            assertEquals(a.vertical(0,1,0),b.vertical(0,1,0),.0001f);
        }
    }

    @Test void distantReportAtFullAltitudeKeepsItsBearingInTopView(){
        var up=WireMapRenderer.bearing(new Vec3d(0,523287,0),160,50,0,1,1,0,9,311,9,91);
        var down=WireMapRenderer.bearing(new Vec3d(0,-523287,0),160,50,0,1,1,0,9,311,9,91);
        assertEquals(160,up.x());
        assertEquals(9,up.y());
        assertEquals(91,down.y());
    }

    @Test void rotatingTheMapTurnsTheRemoteMarkerWithoutChangingTheWorldTarget(){
        var east=new Vec3d(29_999_984,0,0);
        var northUp=WireMapRenderer.bearing(east,160,50,0,1,1,0,9,311,9,91);
        var westUp=WireMapRenderer.bearing(east,160,50,1,0,1,0,9,311,9,91);
        assertEquals(311,northUp.x());
        assertEquals(50,northUp.y());
        assertEquals(160,westUp.x());
        assertEquals(91,westUp.y());
    }
}
