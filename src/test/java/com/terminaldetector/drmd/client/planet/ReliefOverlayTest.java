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

    @Test void aFlightBuildNeverMixesTheFirstAndLastPacketsOfAContinuousExcavation() {
        var store = new SurfaceStore(MemorySectionStorage.streamed());
        long west = SectionKey.of(0,-1,0), east = SectionKey.of(0,0,0);
        var before = new SurfaceSection();
        before.set(31,0,90,0x446622);
        store.put(west,before);
        var reader = new MeshSurfaceReader(store);

        // The worker has not sampled either side of the boundary when the packets arrive.
        var first = new SurfaceSection();
        first.set(31,0,62,0x335544);
        reader.preserve(west,store.peek(west));
        store.put(west,first);
        reader.preserve(west,store.peek(west));
        var last = new SurfaceSection();
        last.set(31,0,51,0x117788);
        store.put(west,last);
        reader.preserve(east,store.peek(east));
        var neighbour = new SurfaceSection();
        neighbour.set(0,0,75,0x339900);
        store.put(east,neighbour);

        assertEquals(90,reader.height(-8,8,0));
        assertEquals(0x446622,reader.colour(-8,8,0));
        assertEquals(SurfaceSection.NO_HEIGHT,reader.height(8,8,0));
        var next = new MeshSurfaceReader(store);
        assertEquals(51,next.height(-8,8,0));
        assertEquals(0x117788,next.colour(-8,8,0));
        assertEquals(75,next.height(8,8,0));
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
