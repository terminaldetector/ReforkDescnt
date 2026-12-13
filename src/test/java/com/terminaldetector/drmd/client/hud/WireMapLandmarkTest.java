package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.client.hud.WireMapRenderer.Landmark;
import com.terminaldetector.drmd.network.SubspaceSync;
import net.minecraft.util.math.BlockPos;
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
}
