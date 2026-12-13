package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.client.planet.PlanetClientState;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class SurfaceStreamWindowTest {
    private static final int CAP = MemorySectionStorage.STREAM_CAPACITY;

    private static long key(int x) {
        return SectionKey.of(0, x, -8);
    }

    @Test void readsAndUnsentInvalidationsDoNotChangeEvictionOrder() throws Exception {
        var server = new SurfaceStreamer.Delivered();
        var client = MemorySectionStorage.streamed();
        var tile = new SurfaceSection();
        for (int x = 0; x < SurfaceSection.CELLS; ++x)
            for (int z = 0; z < SurfaceSection.CELLS; ++z) tile.set(x, z, 100, 0xaabbcc, 2, 1L);
        var data = tile.toBytes();
        assertEquals(15_617, data.length);
        var earth = new EarthSurfaceWindow();
        assertEquals(16, earth.send(16, k -> {
            server.sent(k);
            client.write(k, data);
            return true;
        }));
        for (int i = 0; i < CAP; ++i) {
            server.sent(key(i));
            client.write(key(i), data);
        }
        try (var worker = Executors.newSingleThreadExecutor()) {
            assertArrayEquals(data, worker.submit(() -> client.read(key(0))).get());
        }
        server.invalidate(key(CAP-1));
        assertFalse(server.contains(key(CAP-1)));
        assertNotNull(client.read(key(CAP-1)));
        for (int i = CAP; i < CAP * 3; ++i) {
            server.sent(key(i));
            client.write(key(i), data);
            assertEquals(CAP + 16, client.size());
            assertNull(client.read(key(i-CAP)));
            assertFalse(server.contains(key(i-CAP)));
        }
        assertTrue(server.contains(SectionKey.of(0, 0, 0)));
        assertArrayEquals(data, client.read(SectionKey.of(0, 0, 0)));
        assertFalse(server.contains(key(0)), "returning to the first tile must trigger retransmission");
        server.sent(key(0));
        client.write(key(0), data);
        assertTrue(server.contains(key(0)));
        assertTrue(tile.sameData(SurfaceSection.fromBytes(client.read(key(0)))));
    }

    @Test void identicalReplacementKeepsItsBackingSlotWithoutRebuildingTheMesh() {
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            var server = new SurfaceStreamer.Delivered();
            var tile = new SurfaceSection();
            tile.set(0,0,82,0xff0033);
            byte[] data = tile.toBytes();
            for (int i = 0; i < CAP; ++i) {
                server.sent(key(i));
                state.acceptSection(key(i),data);
            }
            int revision = state.observationRevision();
            server.invalidate(key(0));
            server.sent(key(0));
            state.acceptSection(key(0),data);
            assertEquals(revision, state.observationRevision());

            server.sent(key(CAP));
            state.acceptSection(key(CAP),data);
            assertTrue(server.contains(key(0)));
            assertFalse(server.contains(key(1)));
            // The decoded FIFO now evicts tile zero. Its refreshed backing slot must
            // still be readable, and loading it pushes tile one out of that FIFO too.
            int stride = SectionKey.sectionSize(0);
            assertEquals(82, state.observedHeight(0,-8*stride,0));
            assertEquals(SurfaceSection.NO_HEIGHT, state.observedHeight(stride,-8*stride,0));
            server.sent(key(1));
            state.acceptSection(key(1),data);
            assertEquals(82, state.observedHeight(stride,-8*stride,0));
        } finally {
            state.clear();
        }
    }
}
