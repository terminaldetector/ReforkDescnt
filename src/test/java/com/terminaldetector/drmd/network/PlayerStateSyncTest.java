package com.terminaldetector.drmd.network;

import net.minecraft.component.type.NbtComponent;
import net.minecraft.nbt.NbtCompound;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlayerStateSyncTest {
    private static ModNetworking.SyncPayload state(boolean flight, float energy, float vx) {
        return new ModNetworking.SyncPayload(flight,energy,100,50,50,0,0,0,"balanced",0,
                0,0,false,true,false,false,0,1,0,vx,0,0,500,1,500,0.25f,1);
    }

    @Test void identicalHudFramesAreSkippedButEveryChangedFrameIsImmediate() {
        var session = new PlayerStateSync(new Object(), new Object());
        var idle = state(true, 100, 0);
        assertTrue(session.needsUpdate(0, -1, idle));
        session.sent(0, -1, idle);
        for (int tick = 0; tick < 10; tick++)
            assertFalse(session.needsUpdate(tick, -1, state(true, 100, 0)));
        assertTrue(session.needsUpdate(10, -1, idle));

        var changed = state(true, 99, 0);
        session.sent(11, -1, idle);
        assertTrue(session.needsUpdate(11, -1, changed));
        session.sent(11, -1, changed);
        assertFalse(session.needsUpdate(11, -1, changed));
        assertTrue(session.needsUpdate(11, -1, state(true, 99, 0.0001f)));
        assertTrue(session.needsUpdate(11, -1, state(false, 99, 0)));
        assertTrue(session.needsUpdate(11, -1, idle));
    }

    @Test void respawnWorldTransferVehicleAndClockResetBypassDeduplication() {
        var player = new Object();
        var world = new Object();
        var session = new PlayerStateSync(player, world);
        var idle = state(false, 100, 0);
        session.sent(100, 17, idle);
        assertTrue(session.belongsTo(player, world));
        assertFalse(session.belongsTo(new Object(), world));
        assertFalse(session.belongsTo(player, new Object()));
        assertTrue(session.needsUpdate(99, 17, idle));
        assertTrue(session.needsUpdate(100, 18, idle));
        assertTrue(session.needsUpdate(100, -1, idle));
        assertFalse(session.needsUpdate(119, 17, idle));
        assertTrue(session.needsUpdate(120, 17, idle));
    }

    @Test @SuppressWarnings("deprecation")
    void customDataEditedInPlaceCannotMutateTheSentSnapshot() {
        var nbt = new NbtCompound();
        nbt.putInt("level", 1);
        var live = NbtComponent.of(nbt);
        var sent = DroneLoadoutSync.Snapshot.detached(live);
        assertEquals(sent, live);
        live.getNbt().putInt("level", 2);
        assertNotEquals(sent, live);
        assertEquals(1, sent.copyNbt().getInt("level"));
    }
}
