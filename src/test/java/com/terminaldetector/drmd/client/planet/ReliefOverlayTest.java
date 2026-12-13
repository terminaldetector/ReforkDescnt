package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.*;
import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import static org.junit.jupiter.api.Assertions.*;

class ReliefOverlayTest {
    private static EarthRelief flat(int height) {
        ByteBuffer data = ByteBuffer.allocate(EarthRelief.BYTES);
        while (data.hasRemaining()) data.putShort((short)height);
        return EarthRelief.decode(data.array());
    }

    @Test void onlyFillUnobservedCellsNeverWriteTheCache() {
        SurfaceStore store = new SurfaceStore(new MemorySectionStorage());
        store.set(0,0,51,0x000000);
        var reader = new MeshSurfaceReader(store,flat(110));
        assertEquals(51,reader.height(8,8,0));
        assertEquals(0,reader.colour(8,8,0));
        assertEquals(110,reader.height(16,8,0));
        assertEquals(SurfaceSection.NO_HEIGHT,store.heightAt(16,8,0));
        assertEquals(SurfaceSection.NO_HEIGHT,reader.height(9000,0,0));
        store.set(16,0,122,0x124567);
        var next = new MeshSurfaceReader(store,flat(110));
        assertEquals(122,next.height(16,8,0));
        assertEquals(0x124567,next.colour(16,8,0));
    }

    @Test void clearAndSeedReplacementRemoveEstimate() {
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            state.acceptRelief(flat(34));
            state.apply(42,java.util.List.of(),java.util.List.of());
            assertEquals(63,state.readForMesh(true).height(50,20,0));
            assertEquals(SurfaceSection.NO_HEIGHT,state.observedHeight(50,20,0));
            state.apply(51,java.util.List.of(),java.util.List.of());
            assertEquals(SurfaceSection.NO_HEIGHT,state.readForMesh(true).height(50,20,0));
            state.acceptRelief(flat(128));
            state.clear();
            assertEquals(SurfaceSection.NO_HEIGHT,state.readForMesh(true).height(50,20,0));
        } finally { state.clear(); }
    }
}
