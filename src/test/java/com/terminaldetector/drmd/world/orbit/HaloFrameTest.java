package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.network.BeltCatalogueSync.StationPose;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem.BeltContact;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HaloFrameTest {
    private static final UUID ID=new UUID(0,1);

    @Test void spineDockAndAllFourWingsUseTheSameFixedStationOnEveryScale() {
        for (var scale:PlanetScale.values()) {
            var frame=HaloFrame.at(scale,EarthHalo.deckY(scale));
            assertTrue(HaloFrame.fixed(frame));
            var first=new BeltContact(ID,OrbitalBeltSector.LASER_DOCK,BeltArcMember.COUNT+1,123);
            var at=first.poseAt(0,Optional.of(frame));
            assertEquals(EarthHalo.radius(scale)+HaloFrame.KEEL+1,at.centre().x,1e-7);
            assertEquals(EarthHalo.deckY(scale)+1,at.centre().y,1e-7);
            assertEquals(0,at.centre().z,1e-7);
            var positions=new HashSet<Vec3d>();
            for (int wing=0;wing<4;wing++) {
                var module=new BeltContact(ID,OrbitalBeltSector.LASER_DOCK,CitadelMount.FIRST+wing,123);
                var a=module.poseAt(0,Optional.of(frame));
                assertEquals(a,module.poseAt(12_345_678,Optional.of(frame)));
                assertEquals(CitadelMount.ALL[wing].pose(frame.pose()),a);
                assertTrue(positions.add(a.centre()));
                assertTrue(a.centre().x>EarthHalo.radius(scale)+HaloFrame.KEEL);
            }
        }
    }

    @Test void salvageStaysInTheFourGapsClearOfTheDeck() {
        var scale=PlanetScale.REALISM;
        var frame=HaloFrame.at(scale,EarthHalo.LEGACY_DECK_Y);
        for (var sector:OrbitalBeltSector.values()) {
            for(int i=1;i<=BeltArcMember.COUNT;i++) {
                var track=new BeltContact(ID,sector,i,300);
                var pose=track.poseAt(400,Optional.of(frame));
                assertEquals(pose,track.poseAt(7000,Optional.of(frame)));
                var p=pose.centre();
                assertEquals(EarthHalo.radius(scale)+144,Math.hypot(p.x,p.z),1e-6);
                double angle=Math.atan2(p.z,p.x);
                int closest=EarthHalo.sector(angle);
                assertTrue(Math.cos(angle-closest*Math.PI/2)<Math.cos(EarthHalo.halfArc(closest)));
                assertTrue(Math.abs(p.y-EarthHalo.LEGACY_DECK_Y)<=64);
            }
        }
    }

    @Test void fixedReactorAndCommandProgressSurviveUpgradeAndRestart() {
        var old=new NbtCompound();
        var district=new NbtCompound();
        district.putInt("layout",1);
        district.putUuid("districtOwner3",ID);
        old.put("Station",district);
        var state=new OrbitalStationState();
        state.read(old);
        var fixed=new NbtCompound();
        fixed.putLong("breach",7325L);
        state.adoptHalo(fixed,StationSignal.UNKNOWN);
        assertEquals(StationSignal.OFFLINE,state.signal());
        assertEquals(15,state.powerLoss());
        state=reload(state);
        assertEquals(7325L,state.breach);
        assertTrue(state.advanceBreach(7324,true));
        assertEquals(StationSignal.CAPTURED,state.signal());
        assertFalse(state.gridOnline());
        state.breach=8000;
        assertFalse(state.advanceBreach(7999,false));
        assertTrue(state.advanceBreach(8000,false));
        state=reload(state);
        assertEquals(StationSignal.DESTROYED,state.signal());
        assertFalse(state.gridOnline());
        assertTrue(state.consumeRupture());
        assertFalse(reload(state).consumeRupture());
        assertFalse(state.advanceBreach(8200,true));
        var previous=new OrbitalStationState();
        previous.adoptHalo(new NbtCompound(),StationSignal.DESTROYED);
        assertEquals(StationSignal.DESTROYED,reload(previous).signal());
    }

    @Test void clientGetsTheSameStatusAndAnchorAsTheCampaign() {
        var frame=HaloFrame.at(PlanetScale.REALISM,-127936);
        var packet=new StationPose(Identifier.ofVanilla("overworld"),Optional.of(frame),
                List.of(),15,StationSignal.DESTROYED);
        var buf=new RegistryByteBuf(Unpooled.buffer(),DynamicRegistryManager.EMPTY);
        try {
            StationPose.CODEC.encode(buf,packet);
            assertEquals(packet,StationPose.CODEC.decode(buf));
            assertFalse(buf.isReadable());
        } finally { buf.release(); }
    }

    private static OrbitalStationState reload(OrbitalStationState state) {
        var tag=new NbtCompound();
        state.write(tag);
        var loaded=new OrbitalStationState();
        loaded.read(tag);
        return loaded;
    }
}
