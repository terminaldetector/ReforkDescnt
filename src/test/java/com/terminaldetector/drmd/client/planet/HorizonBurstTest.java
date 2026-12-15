package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

class HorizonBurstTest {
    @Test void frozenWindowRetainsBothThePreEditAndThePreviouslyUnchangedTile() {
        var observed = new StreamedObservations();
        var initial = new SurfaceSection();
        initial.set(0, 0, 76, 0x448811);
        long west = SectionKey.of(0, 0, 0), east = SectionKey.of(0, 1, 0);
        observed.put(west, initial, null);
        observed.put(east, initial, null);
        var reader = new MeshSurfaceReader(observed::peek, null, null);
        reader.preserve(west, initial);
        observed.put(west, new SurfaceSection(), reader);
        reader.freeze(observed);
        observed.put(east, new SurfaceSection(), null);
        observed.put(SectionKey.of(0, 2, 0), initial, null);
        assertEquals(76, reader.height(8, 8, 0));
        assertEquals(76, reader.height(520, 8, 0));
        assertEquals(SurfaceSection.NO_HEIGHT, reader.height(1032, 8, 0));
    }

    @Test @Timeout(15) void excessivePacketsPublishTheFirstHorizonThenCatchUp() throws InterruptedException {
        var state = PlanetClientState.INSTANCE;
        state.clear();
        try {
            state.apply(42, List.of(), List.of());
            var packet = new SurfaceSection();
            packet.set(0, 0, 76, 0x448811);
            byte[] payload = packet.toBytes();
            synchronized (state) {
                // Block publication until the burst has definitely overflowed the journal.
                assertNull(state.mesh(0, 1400, 0, 0, 550, true));
                for (int i = 0; i < 230; i++) state.acceptSection(SectionKey.of(0, i, 0), payload);
            }
            while (state.building()) Thread.sleep(1);
            var first = state.mesh(0, 1400, 0, 0, 550, true);
            assertNotNull(first);
            while (state.building()) Thread.sleep(1);
            var updated = state.mesh(0, 1400, 0, 0, 550, true);
            assertNotNull(updated);
            assertNotSame(first, updated);
        } finally {
            state.clear();
        }
    }
}
