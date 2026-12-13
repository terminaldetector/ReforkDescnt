package com.terminaldetector.drmd.world.threat;

import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure.Node;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.terminaldetector.drmd.world.threat.DistrictLedger.Power.*;
import static com.terminaldetector.drmd.world.threat.ThreatProgress.*;
import static org.junit.jupiter.api.Assertions.*;

class DistrictPatrolTest {
    private final SurvivalThreatState ledger = new SurvivalThreatState();
    private final UUID owner = UUID.randomUUID();
    private final Point depot = new Point(40, -7900, -32);

    private static NbtCompound save(SurvivalThreatState state) {
        return state.writeNbt(new NbtCompound(),null);
    }

    @Test void everyMirroredDepotHasOneExactCoordinateAndNoLegacyEquivalent() {
        assertNull(DistrictPatrol.depot(null, BlockPos.ORIGIN));
        for (var scale : PlanetScale.values()) for (var zone : Zone.values()) {
            var cache = PlanetInfrastructure.depotCache(scale,zone);
            assertEquals(zone,DistrictPatrol.depot(scale,cache));
            assertNull(DistrictPatrol.depot(scale,cache.up()));
            assertNull(DistrictPatrol.depot(scale,PlanetInfrastructure.powerCell(scale,zone)));
            for (var node : Node.values()) {
                var at = PlanetInfrastructure.position(scale,zone,node);
                assertEquals(node,DistrictPatrol.at(scale,ledger,Vec3d.ofCenter(at),Phase.QUIET).room());
            }
        }
    }

    @Test void brokenAndRestoredPowerAffectOnlyTheLocalDistrict() {
        var scale = PlanetScale.REALISM;
        var hangar = Vec3d.ofCenter(PlanetInfrastructure.position(scale,Zone.RESEARCH,Node.HANGAR));
        var neighbor = Vec3d.ofCenter(PlanetInfrastructure.position(scale,Zone.FORTRESS,Node.POWER));
        ledger.observePower(Zone.RESEARCH,ONLINE);
        var quiet = DistrictPatrol.at(scale,ledger,hangar,Phase.QUIET);
        var alarm = DistrictPatrol.at(scale,ledger,hangar,Phase.SEARCHING);
        assertTrue(alarm.sensors(Zone.RESEARCH) > quiet.sensors(Zone.RESEARCH));
        assertEquals(DepthPatrol.Unit.JET,alarm.unit(Zone.RESEARCH,false,false,0,true));
        assertEquals(DepthPatrol.Unit.INTERCEPTOR,alarm.unit(Zone.RESEARCH,false,false,0,false));
        ledger.observePower(Zone.RESEARCH,OFFLINE);
        ledger.observePower(Zone.RESEARCH,UNKNOWN);
        var restored = SurvivalThreatState.fromNbt(save(ledger),null);
        var blackedOut = DistrictPatrol.at(scale,restored,hangar,Phase.HUNTING);
        assertEquals(OFFLINE,blackedOut.power());
        assertTrue(blackedOut.sensors(Zone.RESEARCH) < quiet.sensors(Zone.RESEARCH));
        assertEquals(DepthPatrol.Unit.ORB,blackedOut.unit(Zone.RESEARCH,false,false,0,true));
        assertEquals(UNKNOWN,DistrictPatrol.at(scale,restored,neighbor,Phase.SEARCHING).power());
        restored.observePower(Zone.RESEARCH,ONLINE);
        assertEquals(alarm,DistrictPatrol.at(scale,restored,hangar,Phase.SEARCHING));
    }

    @Test void serviceTunnelAndTimedReconRetainSuitableChassis() {
        for (var power : DistrictLedger.Power.values()) {
            var service = new DistrictPatrol.Conditions(Node.SERVICE,power,true);
            assertNotEquals(DepthPatrol.Unit.JET,service.unit(Zone.CORE,false,false,0,true));
            assertEquals(DepthPatrol.Unit.REPAIR,service.unit(Zone.CORE,true,false,0,true));
            assertEquals(DepthPatrol.Unit.ORB,service.unit(Zone.CORE,false,true,0,true));
            assertTrue(service.sensors(Zone.CORE) < DepthPatrol.sensorRange(Zone.CORE));
        }
    }

    @Test void poweredCacheIsSharedAndRaisesOnlyANormalGraceProtectedAlarm() {
        ledger.observePower(Zone.RESEARCH,ONLINE);
        assertTrue(ledger.openDepot(Zone.RESEARCH,owner,depot,10,true));
        assertFalse(ledger.openDepot(Zone.RESEARCH,UUID.randomUUID(),depot,12,true));
        var restored = SurvivalThreatState.fromNbt(save(ledger),null);
        assertFalse(restored.openDepot(Zone.RESEARCH,owner,depot,16,true));
        assertEquals(0,restored.actorCount());
        var progress = restored.player(owner);
        assertTrue(progress.snapshot().pending());
        assertEquals(depot,progress.origin());
        progress.advance(14,4,true,null,true);
        assertEquals(Phase.QUIET,progress.phase());
        for (int t = 100; t <= GRACE_TICKS; t += 100) progress.advance(t,100,true,null,true);
        assertEquals(Phase.WARNING,progress.phase());
        assertFalse(restored.canDeploy(owner));
        progress.advance(GRACE_TICKS + WARNING_TICKS,0,true,null,true);
        assertTrue(restored.canDeploy(owner));
    }

    @Test void depoweredCachePeacefulModeAndCompetingAlarmDoNotCreateExtraPatrols() {
        ledger.observePower(Zone.RESEARCH,OFFLINE);
        assertTrue(ledger.openDepot(Zone.RESEARCH,owner,depot,100,true));
        ledger.observePower(Zone.INDUSTRY,ONLINE);
        assertTrue(ledger.openDepot(Zone.INDUSTRY,owner,depot,102,false));
        assertTrue(ledger.progress(owner).isEmpty());
        var initial = new Point(5,10,15);
        assertTrue(ledger.alarm(owner,UUID.randomUUID(),initial,103));
        ledger.observePower(Zone.CORE,ONLINE);
        assertTrue(ledger.openDepot(Zone.CORE,owner,depot,104,true));
        assertEquals(initial,ledger.player(owner).origin());
    }

    @Test void unknownDistrictDataSurvivesAndCannotDuplicateFindings() {
        assertFalse(save(ledger).contains("earthDistricts"));
        var future = new NbtCompound();
        future.putInt("schema",55);
        var root = save(ledger);
        root.put("earthDistricts",future);
        var loaded = SurvivalThreatState.fromNbt(root,null);
        assertFalse(loaded.openDepot(Zone.SURFACE,owner,depot,100,true));
        assertTrue(loaded.reconAvailable());
        assertEquals(future,save(loaded).get("earthDistricts"));
    }
}
