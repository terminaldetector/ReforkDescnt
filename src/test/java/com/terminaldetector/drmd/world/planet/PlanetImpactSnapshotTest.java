package com.terminaldetector.drmd.world.planet;

import com.terminaldetector.drmd.network.ModNetworking.PlanetPayload;
import com.terminaldetector.drmd.world.scar.ScarMapState;
import com.terminaldetector.drmd.world.sync.DimensionSyncState;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.registry.DynamicRegistryManager;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlanetImpactSnapshotTest {
    private static long key(int x, int z) {
        return ((long)x << 32) | (z & 0xffffffffL);
    }

    @Test void historyAndCountdownAreNotGroundWorkAndCoincidingLocationsAreDrawnOnce() {
        var scars = new ScarMapState();
        scars.recordLanding(300, -98);
        scars.scar(-2, 0);
        var sync = new DimensionSyncState();
        sync.falls().add(new DimensionSyncState.FallNbt());
        sync.deferLanding(-48, 16, 3);
        sync.deferLanding(-48, 16, 2);
        sync.deferLanding(75, -9, 1);
        var packet = PlanetSync.snapshot(12, scars, sync, List.of());
        assertEquals(List.of(key(-48, 16), key(75, -9)), packet.pendingColumns());
        assertEquals(2, packet.scarCells().size());
        assertEquals(3, sync.pendingLandings());
        assertEquals(1, scars.pendingCount());
        var restored = PlanetSync.snapshot(12,
                ScarMapState.fromNbt(scars.writeNbt(new NbtCompound(), null), null),
                DimensionSyncState.fromNbt(sync.writeNbt(new NbtCompound(), null), null), List.of());
        assertEquals(packet, restored);
    }

    @Test void legacyLayoutAndSignedTargetsRoundTripWithoutTrailingData() {
        var buf = new RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY);
        try {
            buf.writeLong(17);
            buf.writeVarInt(2);
            buf.writeLong(key(-1, 0));
            buf.writeLong(key(937499, -937499));
            buf.writeVarInt(0);
            var base = PlanetPayload.CODEC.decode(buf);
            assertTrue(base.pendingColumns().isEmpty());
            assertEquals(List.of(key(-1, 0), key(937499, -937499)), base.scarCells());
            var next = new PlanetPayload(17, base.scarCells(), List.of(
                    new PlanetPayload.Landmark(-1, 20000, 32, 11, 9, 6, 0x918273, 4)),
                    List.of(key(-29_999_980, 29_999_980), key(29_999_980, -29_999_980), key(-1, -1), key(0, 0)));
            PlanetPayload.CODEC.encode(buf, next);
            buf.markReaderIndex();
            assertEquals(17, buf.readLong());
            assertEquals(6, buf.readVarInt());
            for (int i = 0; i < 4; i++) assertTrue(Math.abs(buf.readLong() >> 32) > 937500);
            assertEquals(key(-1, 0), buf.readLong());
            assertEquals(key(937499, -937499), buf.readLong());
            assertEquals(1, buf.readVarInt());
            buf.resetReaderIndex();
            assertEquals(next, PlanetPayload.CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }
    }

    @Test void boundedProjectionKeepsRecentHistoryAndDoesNotTrimTheServerQueue() {
        var scars = new ScarMapState();
        var sync = new DimensionSyncState();
        for (int i = 0; i < 2100; i++) scars.recordLanding(32 * i, 0);
        for (int i = 0; i < 1600; i++) sync.deferLanding(i, 0, 2);
        var packet = PlanetSync.snapshot(17, scars, sync, List.of());
        assertEquals(PlanetPayload.MAX_SCARS, packet.scarCells().size() + packet.pendingColumns().size());
        assertEquals(PlanetPayload.MAX_PENDING, packet.pendingColumns().size());
        assertEquals(key(2099, 0), packet.scarCells().getLast().longValue());
        assertEquals(1600, sync.pendingLandings());
        assertEquals(2100, scars.size());
    }
}
