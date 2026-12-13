package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import net.minecraft.nbt.NbtCompound;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LunarDefenseSystemTest {
    @Test void finiteSeedSitesStayFindableBesideTheLandingRoute(){
        for(long seed:new long[]{0,1,-1,42,Long.MIN_VALUE,Long.MAX_VALUE}){
            var sites=LunarDefenseSystem.sites(seed);
            assertEquals(sites,LunarDefenseSystem.sites(seed));assertEquals(2,sites.size());
            assertNotEquals(sites.get(0).id(),sites.get(1).id());
            assertFalse(sites.get(0).upper());assertTrue(sites.get(1).upper());
            for(var site:sites){
                assertTrue(Math.abs(site.x()-ContinuumAltitudeProfile.MOON_LANDING_X)<=24);
                assertTrue(Math.abs(site.z())<=12);
                assertTrue(ContinuumAltitudeProfile.moonBounds(true).containsColumn(site.x(),site.z()));
            }
        }
    }
    @Test void normalSaveDoesNotRequireLoadedActorsToRememberAClearedEncounter(){
        var state=new LunarDefenseSystem.Saved();assertTrue(state.reserve(0));assertFalse(state.reserve(0));
        var restored=LunarDefenseSystem.Saved.read(state.writeNbt(new NbtCompound(),null),null);
        assertFalse(restored.readOnly());assertTrue(restored.claimed(0));assertFalse(restored.reserve(0));
        assertTrue(restored.reserve(1));assertFalse(restored.reserve(2));assertFalse(restored.reserve(-1));
        restored=LunarDefenseSystem.Saved.read(restored.writeNbt(new NbtCompound(),null),null);
        assertTrue(restored.claimed(0));assertTrue(restored.claimed(1));
    }
    @Test void unknownAndCorruptLedgersArePreservedWithoutAuthoringAuthority(){
        for(int variant=0;variant<4;variant++){
            var raw=new NbtCompound();raw.putInt("schema",variant==0?37:1);raw.putInt("deployed",variant==1?7:0);
            raw.putString("extension","retain exact opaque metadata");
            if(variant==2)raw.remove("deployed");if(variant==3)raw.putString("schema","1");
            var state=LunarDefenseSystem.Saved.read(raw,null);
            assertTrue(state.readOnly());assertFalse(state.reserve(0));assertFalse(state.reserve(1));
            assertEquals(raw,state.writeNbt(new NbtCompound(),null));
        }
    }
    @Test void undersidePosePlacesTheWholeAuthoredEnvelopeIntoVacuum(){
        var site=LunarDefenseSystem.sites(0).get(0);var q=site.rotation();
        assertEquals(-1,q.rotate(new Vec3(0,1,0)).y(),1e-12);
        double originY=ContinuumAltitudeProfile.MOON_BASE_Y-1;
        // These are the exact existing factory's authoring-envelope corners, not
        // a mock per-block turret or an alternate collision/support policy.
        for(int x:new int[]{-2,5})for(int y:new int[]{-1,5})for(int z:new int[]{-2,3}){
            var p=q.rotate(new Vec3(x,y,z));
            assertTrue(originY+p.y()<=ContinuumAltitudeProfile.MOON_BASE_Y+1e-10);
            assertTrue(originY+p.y()>=ContinuumAltitudeProfile.MOON_BASE_Y-6-1e-10);
        }
        assertEquals(1,LunarDefenseSystem.sites(0).get(1).rotation().rotate(new Vec3(0,1,0)).y(),1e-12);
    }
    @Test void physicalStationReferenceSurvivesItsEntityTagAndMassRebasing(){
        var station=new LunarDefenseSystem.Station(new Vec3(2072,10064,4),LunarDefenseSystem.sites(0).get(0).rotation());
        var restored=LunarDefenseSystem.readStation(station.tag()).orElseThrow();assertEquals(station,restored);
        for (var centre : new Vec3[]{new Vec3(.4,.7,-.3), new Vec3(1,.2,.9)}) {
            var origin = restored.centre(centre).minus(station.rotation().rotate(centre));
            assertEquals(0, station.origin().minus(origin).length(), 1e-12);
        }
        assertEquals(0,restored.angularError(restored.rotation()).length(),1e-12);
        var oppositeSign=new com.terminaldetector.drmd.client.portal.PortalTransform.Quat(-restored.rotation().x(),-restored.rotation().y(),-restored.rotation().z(),-restored.rotation().w());
        assertEquals(0,restored.angularError(oppositeSign).length(),1e-12);
    }
    @Test void unsupportedAndNonfiniteStationReferencesGrantNoPhysicalAuthority(){
        assertTrue(LunarDefenseSystem.readStation("drmd.lunar.station.v37=0,0,0,0,0,0,1").isEmpty());
        assertTrue(LunarDefenseSystem.readStation("drmd.lunar.station.v1=NaN,0,0,0,0,0,1").isEmpty());
        assertTrue(LunarDefenseSystem.readStation("drmd.lunar.station.v1=0,0,0,0,0,0,0").isEmpty());
        assertTrue(LunarDefenseSystem.readStation("drmd.lunar.station.v1=0,0,0,0,0,0,1,extra").isEmpty());
    }


    @Test void eachScaledPoleUsesItsOwnActivationPlane() {
        for (var scale : PlanetScale.values()) {
            var sites = LunarDefenseSystem.sites(42);
            var moon = scale.moonBounds();
            assertEquals(10060, sites.get(0).reference(moon).y);
            assertEquals(scale.moonTopY() + 4, sites.get(1).reference(moon).y);
        }
    }
}
