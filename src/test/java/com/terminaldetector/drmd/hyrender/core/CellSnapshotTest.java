package com.terminaldetector.drmd.hyrender.core;

import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CellSnapshotTest {
    @Test void anEditSurvivesReloadAndCannotRunTwice() {
        long corner = 1L << 63;
        var old = CellSnapshot.restore(0, corner | 1, 17, 19);
        assertEquals(new CellSnapshot(corner | 1, 0, 0), old);
        var request = new EditRequest(-5, 0, 3, 4);
        var changed = old.submit(request);
        assertEquals(new CellSnapshot(corner | 4, 1, -5), changed);
        var loaded = CellSnapshot.restore(CellSnapshot.SCHEMA, changed.mask(), changed.revision(), changed.lastOperation());
        assertEquals(changed, loaded);
        assertSame(loaded, loaded.submit(request));
        assertSame(loaded, loaded.submit(new EditRequest(-5, 1, corner, 0)));
        assertSame(loaded, loaded.submit(new EditRequest(6, 0, corner, 0)));
        assertSame(loaded, loaded.submit(new EditRequest(6, 1, 1, 4)));
        assertSame(loaded, loaded.replace(loaded.mask()));
        assertEquals(new CellSnapshot(4, 3, -5), loaded.touch().replace(4));
    }

    @Test void splitConservesOnlyExistingMaterialAndReplayCreatesNoFragment() {
        var random = new Random(29);
        for (int i = 1; i <= 512; i++) {
            long mask = random.nextLong();
            long selection = random.nextLong();
            var source = new CellSnapshot(mask, 0, 0);
            var request = new EditRequest(i, 0, selection, 0);
            var cut = source.detach(request);
            long rest = cut.remainder().mask();
            assertEquals(mask & selection, cut.detachedMask());
            assertEquals(0, rest & cut.detachedMask());
            assertEquals(mask, rest | cut.detachedMask());
            assertEquals(Long.bitCount(mask), Long.bitCount(rest) + 64 * cut.detachedVolume());
            assertEquals(0, cut.remainder().detach(request).detachedMask());
        }
        var empty = new CellSnapshot(0, 0, 0);
        var miss = empty.detach(new EditRequest(1, 0, -1, 0));
        assertSame(empty, miss.remainder());
        assertEquals(0, miss.detachedMask());
    }

    @Test void jobsRequireTheSameLoadedSnapshotAndFullOwnerAddress() {
        var cell = new CellAddress(11, -17, 523_287, -1);
        var snapshot = new CellSnapshot(-1, 7, 2);
        assertTrue(cell.accepts(snapshot, new CellAddress(11, -17, 523_287, -1), snapshot));
        assertFalse(cell.accepts(snapshot, new CellAddress(11, -17, 523_287 - 4096, -1), snapshot));
        assertFalse(cell.accepts(snapshot, new CellAddress(12, -17, 523_287, -1), snapshot));
        assertFalse(cell.accepts(snapshot, cell, snapshot.touch()));
        assertFalse(cell.accepts(snapshot, cell, CellSnapshot.restore(1, -1, 7, 2)));
        assertFalse(cell.accepts(snapshot, null, null));
    }

    @Test void corruptInputAndExhaustedRevisionsCannotBecomeNewEdits() {
        assertThrows(IllegalArgumentException.class, () -> CellSnapshot.restore(2, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> CellSnapshot.restore(1, 1, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new EditRequest(0, 0, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new EditRequest(1, -1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new EditRequest(1, 0, 2, 3));
        var full = new CellSnapshot(-1, Long.MAX_VALUE, 0);
        assertThrows(IllegalArgumentException.class, () -> full.detach(new EditRequest(1, Long.MAX_VALUE, 0, 4)));
        assertThrows(ArithmeticException.class, full::touch);
    }
}
