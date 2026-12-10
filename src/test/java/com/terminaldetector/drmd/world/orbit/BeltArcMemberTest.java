package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.network.BeltCatalogueSync.Snapshot;
import com.terminaldetector.drmd.network.BeltCatalogueSync.StationStrike;
import net.minecraft.util.math.Vec3d;
import com.terminaldetector.drmd.network.BeltCatalogueSync.StationPose;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem.BeltStationFrame;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem.BeltContact;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class BeltArcMemberTest {
    @Test
    void allServerTracksRoundTripAndAdvanceAcrossCycleWrap() {
        var tracks = new ArrayList<BeltContact>();
        var positions = new HashSet<>();
        for (var sector : OrbitalBeltSector.values()) {
            for (int member = 0; member <= sector.maxMember(); member++) {
                var contact = new BeltContact(new UUID(sector.ordinal(), member), sector, member, 56_840);
                tracks.add(contact);
                var from = contact.poseAt(95_999.5);
                var to = contact.poseAt(0.5);
                var displacement = to.centre().subtract(from.centre());
                var expected = from.velocity().add(to.velocity()).multiply(.5 / 20);
                assertEquals(0, displacement.distanceTo(expected), 1e-7);
                assertTrue(positions.add(from.centre()));
                if (member > 0 && member <= BeltArcMember.COUNT) {
                    var bounds = BeltArcMember.occupiedBounds(sector, member, from);
                    assertTrue(bounds.contains(from.centre()));
                    assertTrue(bounds.getAverageSideLength() < 90);
                }
            }
        }
        var packet = new Snapshot(Identifier.ofVanilla("overworld"), tracks);
        var buffer = new RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY);
        try {
            Snapshot.CODEC.encode(buffer, packet);
            assertEquals(41, tracks.size());
            assertTrue(buffer.readableBytes() < 1000);
            assertEquals(packet, Snapshot.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void pinnedStationFrameKeepsServerPoseWithoutMovingAnyDebrisTracks() {
        var dimension = Identifier.ofVanilla("overworld");
        var sample = OrbitalBeltSector.LASER_DOCK.poseAt(400, 500.0);
        var pose = new AsteroidOrbitRecord.Pose(sample.centre().add(112, -77, 4), sample.rotation(),
                sample.velocity(), sample.angularVelocity());
        var frame = new BeltStationFrame(Long.MIN_VALUE, pose);
        var packet = new StationPose(dimension, Optional.of(frame));
        var buffer = new RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY);
        try {
            StationPose.CODEC.encode(buffer, packet);
            assertTrue(buffer.readableBytes() < 150);
            var received = StationPose.CODEC.decode(buffer);
            assertEquals(packet, received);
            var section = new BeltContact(new UUID(2, 1), OrbitalBeltSector.LASER_DOCK, 19, 400);
            assertEquals(section.poseAt(500, received.frame()), section.poseAt(90_000, received.frame()));
            assertNotEquals(section.poseAt(500), section.poseAt(500, received.frame()));
            var fragment = new BeltContact(new UUID(2, 2), OrbitalBeltSector.LASER_DOCK, 1, 400);
            assertEquals(fragment.poseAt(90_000), fragment.poseAt(90_000, received.frame()));
        } finally {
            buffer.release();
        }
    }
    @Test
    void repeatedDecksShareFourDesignsAndKeepTheirOwnWorldPositions() {
        var sector = OrbitalBeltSector.LASER_DOCK;
        var designs = new HashSet<Integer>();
        var positions = new HashSet<Vec3d>();
        for (int member = BeltArcMember.COUNT + 1; member <= sector.maxMember(); member++) {
            designs.add(sector.geometryPrototype(member));
            positions.add(new BeltContact(new UUID(3, member), sector, member, 100).poseAt(200).centre());
        }
        assertEquals(4, designs.size());
        assertEquals(13, positions.size());
        assertEquals(sector.maxMember(), sector.geometryPrototype(sector.maxMember()));
    }

    @Test
    void confirmedShotRetainsItsRealEndpointsAndExpiresOnServerTime() {
        var event = new AsteroidOrbitSystem.BeltStrike(7, 4200, new Vec3d(4.5, 4012.75, -38.5),
                new Vec3d(130.5, 81.5, -12.5));
        var packet = new StationStrike(Identifier.ofVanilla("overworld"), event);
        var buf = new RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY);
        try {
            var codec = StationStrike.CODEC;
            codec.encode(buf, packet);
            var received = codec.decode(buf);
            assertEquals(packet, received);
            assertEquals(0f, received.lightAt(4199));
            assertEquals(1f, received.lightAt(4200));
            assertEquals(.5f, received.lightAt(4210));
            assertEquals(0f, received.lightAt(4220));
            assertEquals(0f, received.lightAt(10_000));
        } finally {
            buf.release();
        }
    }
}
