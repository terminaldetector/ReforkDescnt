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
