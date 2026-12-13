package com.terminaldetector.drmd.world.enclave;

import com.terminaldetector.drmd.world.event.TerrainImpactRecord;
import com.terminaldetector.drmd.world.event.WorldEventState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;
import com.terminaldetector.drmd.world.orbit.StationSignal;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrbitalSurveyTest {
    private final UUID owner=UUID.randomUUID(), visitor=UUID.randomUUID();
    private final BlockPos target=new BlockPos(-25000,510000,3);
    private final EnclaveOrigin origin=EnclaveOrigin.MINERS;

    private EnclaveReport mission(long id) {
        return new EnclaveReport(EnclaveReport.Topic.ORBITAL,"station",target,target.east(20),
                origin,EnclaveReport.Role.HERALD,null,49000,id,24000,false);
    }

    @Test void aVisitBeforeTalkingSurvivesReloadAndOnlyRewardsTheObserverOnce() {
        var memory=new FactionMemory();
        assertTrue(memory.survey.observe(owner,7));
        assertFalse(memory.survey.observe(owner,7));
        assertNull(EnclaveReport.view(memory,owner).orbital());
        var restored=FactionMemory.fromNbt(memory.writeNbt(new NbtCompound(),null),null);
        assertTrue(restored.recordReport(owner,mission(7)));
        assertTrue(restored.recordReport(visitor,mission(7)));
        assertFalse(restored.completeSurvey(visitor));
        assertTrue(restored.completeSurvey(owner));
        assertFalse(restored.completeSurvey(owner));
        assertFalse(restored.recordReport(owner,mission(7)));
        assertFalse(restored.recordReport(owner,mission(6)));
        assertEquals(1,restored.getRep(owner,origin));
        assertEquals(0,restored.getRep(visitor,origin));
        assertTrue(EnclaveReport.view(restored,owner).orbital().inspected());
        assertTrue(restored.recordReport(owner,mission(8)));
        assertFalse(restored.completeSurvey(owner));
        assertFalse(restored.recordReport(owner,mission(9)));
    }

    @Test void onlyInspectedStationIncidentsUnlockDatedBriefingsWithoutGivingMoreReputation() {
        var memory = new FactionMemory();
        memory.recordReport(owner,mission(1));
        assertFalse(memory.briefStation(owner,StationSignal.ACTIVE,50000));
        memory.survey.observe(owner,1);
        assertTrue(memory.completeSurvey(owner));
        assertTrue(memory.briefStation(owner,StationSignal.ACTIVE,50100));
        assertFalse(memory.briefStation(owner,StationSignal.ACTIVE,50200));
        assertEquals(50100,EnclaveReport.view(memory,owner).orbital().stationTick());
        assertTrue(memory.briefStation(owner,StationSignal.CAPTURED,51000));
        var loaded = FactionMemory.fromNbt(memory.writeNbt(new NbtCompound(),null),null);
        assertEquals("captured",EnclaveReport.view(loaded,owner).orbital().station());
        assertEquals(1,loaded.getRep(owner,origin));
        assertNull(EnclaveReport.view(loaded,visitor).orbital());
        assertTrue(loaded.recordReport(owner,new EnclaveReport(EnclaveReport.Topic.ORBITAL,
                "debris",target,target.east(20),origin,EnclaveReport.Role.HERALD,null,55000,2,53000,false)));
        loaded.survey.observe(owner,2);
        assertTrue(loaded.completeSurvey(owner));
        assertFalse(loaded.briefStation(owner,StationSignal.DESTROYED,56000));
        assertEquals("",EnclaveReport.view(loaded,owner).orbital().station());
    }

    @Test void sameCoordinatesDoNotMakeTwoStrikesTheSameEvent() {
        var state=new WorldEventState();
        var first=state.recordImpact(4,owner,owner,0,List.of(target),TerrainImpactRecord.Kind.STATION);
        var second=state.recordImpact(5,owner,owner,1,List.of(target),TerrainImpactRecord.Kind.DEBRIS);
        var history=state.recentImpacts();
        assertNull(OrbitalSurvey.lead(history,mission(first.id()),target,true));
        assertNull(OrbitalSurvey.lead(history,null,target.up(385),false));
        assertEquals(second,OrbitalSurvey.lead(history,mission(first.id()).complete(),target.up(385),true));
        assertNull(OrbitalSurvey.lead(history,null,target.up(769),true));
        assertTrue(OrbitalSurvey.near(Vec3d.ofBottomCenter(target).add(0,8,0),target));
        assertFalse(OrbitalSurvey.near(Vec3d.ofBottomCenter(target).add(0,8.001,0),target));
    }

    @Test void personalObservationsAreBoundedAndDoNotInvalidateTheActiveTask() {
        var memory=new FactionMemory();
        memory.recordReport(owner,mission(1));
        for(int i=1;i<=100;i++) memory.survey.observe(owner,i);
        var saved=memory.writeNbt(new NbtCompound(),null);
        assertEquals(WorldEventState.IMPACT_HISTORY,saved.getCompound("impactVisits").getLongArray(owner.toString()).length);
        var after=FactionMemory.fromNbt(saved,null);
        assertFalse(after.completeSurvey(owner));
        assertTrue(after.survey.observe(owner,1));
        assertTrue(after.completeSurvey(owner));
    }
}
