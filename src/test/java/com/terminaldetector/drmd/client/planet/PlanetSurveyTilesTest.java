package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

class PlanetSurveyTilesTest {
    @Test void absoluteKeysProtectSignedSlotReuseAndEmptyReplacements() {
        var source = new PlanetSurveyTiles();
        var tile = new SurfaceSection();
        tile.set(31, 0, 40, 0x1256ad);
        source.receive(SectionKey.of(0, -1, -257), tile);
        var update = source.poll();
        assertEquals(255, update.slot());
        var data = update.encode(ByteBuffer.allocate(32 * 41 * 4));
        assertEquals(0x1256adff, data.getInt(4 * 31));
        assertEquals(0x1256ad10, data.getInt(4 * (32 * 32 + 7)));
        assertEquals(0xff7fff7e, data.getInt(4 * 32 * 40));
        assertNull(source.poll());
        source.receive(SectionKey.of(0, 15, -241), new SurfaceSection());
        var replaced = source.poll();
        assertEquals(update.slot(), replaced.slot());
        replaced.encode(data);
        assertEquals(0, data.getInt(4 * 31));
        assertEquals(0, data.getInt(4 * (32 * 32 + 7)));
        assertEquals(0x0f800f7f, data.getInt(4 * 32 * 40));
    }

    @Test void burstsCoalesceAndReloadOnlyReplaysCurrentWorld() {
        var source = new PlanetSurveyTiles();
        var section = new SurfaceSection();
        source.receive(SectionKey.of(0, 5, 10), section);
        source.receive(SectionKey.of(0, 5, 10), section);
        source.receive(SectionKey.of(1, 2, 9), section);
        source.receive(SectionKey.of(0, 1, 0, 3), section);
        source.receive(SectionKey.of(0, 9000, -3), section);
        var latest = source.poll();
        assertNotNull(latest);
        assertNull(source.poll());
        source.replay();
        assertEquals(latest, source.poll());
        long epoch = source.epoch();
        source.clear();
        source.replay();
        assertNotEquals(epoch, source.epoch());
        assertNull(source.poll());
    }
}
