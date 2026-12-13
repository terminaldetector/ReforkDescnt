package com.terminaldetector.drmd.world.store;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurfaceReliefTest {
    @Test void countsOnlyUncoveredMicrocolumns() {
        assertEquals(0, SurfaceIngest.skyLoss(0));
        assertEquals(0, SurfaceIngest.skyLoss(0xffffL << 48));
        assertEquals(48, SurfaceIngest.skyLoss(0xffffL));
        assertEquals(4, SurfaceIngest.skyLoss(~0x0001000100010001L));
        assertEquals(1, SurfaceIngest.skyLoss(~(1L << 48)));
        assertEquals(0, SurfaceRelief.finish(32, 1));
        assertEquals(32, SurfaceRelief.finish(32, 64));
    }

    @Test void unchangedPeakStillPropagatesTheBowlAndRepair() {
        var disk = new CompressedSectionStorage(new MemorySectionStorage());
        var store = new SurfaceStore(disk);
        var key = SectionKey.of(0, -1, -1);
        store.set(-16, -16, 95, 0x102030, 1);
        store.set(-32, -32, 95, 0x102030, 1);
        while (store.rebuildDirty(4) != 0) {}
        var old = store.peek(SectionKey.parent(key));
        assertTrue(store.set(-16, -16, 95, 0x102030, 1, 256));
        assertFalse(store.set(-16, -16, 95, 0x102030, 1, 256));
        while (store.rebuildDirty(4) != 0) {}
        store.flush();
        var cold = new SurfaceStore(disk);
        assertEquals(94.75f, cold.surfaceY(-1, -1, 0));
        assertEquals(94.5f, cold.reliefY(-1, -1, 0));
        assertEquals(64L << 48, cold.relief(-1, -1, 1));
        assertEquals(94.6875f, cold.reliefY(-1, -1, 1));
        assertEquals(0, old.relief(31, 31));
        assertFalse(cold.forgetAffectedPeak(-16, -16, 90));
        assertTrue(cold.forgetAffectedPeak(-16, -16, 91));
        while (cold.rebuildDirty(4) != 0) {}
        for (int level = 0; level <= SectionKey.MAX_LEVEL; level++) {
            assertEquals(0, cold.relief(-1, -1, level));
            assertEquals(94.75f, cold.reliefY(-1, -1, level));
        }
    }

    @Test void staleAncestorsCannotRaceAheadOfChangedFineData() {
        var store = new SurfaceStore(new MemorySectionStorage());
        store.set(0, 0, 220, 0);
        store.set(1024, 0, 210, 0);
        while (store.rebuildDirty(4) != 0) {}
        var far = SectionKey.of(SectionKey.MAX_LEVEL, 0, 0);
        var lookup = new SurfaceLookupBudget();
        lookup.beginPlayer(store, 20);
        assertEquals(220, lookup.read(far).height(0, 0));
        store.set(0, 0, 90, 0);
        store.set(0, 0, 88, 0);
        store.set(1024, 0, 72, 0);
        assertNotNull(lookup.read(SectionKey.of(0, 0, 0)));
        while (store.dirtyParentCount() > 0) {
            assertNull(lookup.read(far), "a second branch may still own this ancestor");
            store.rebuildDirty(1);
        }
        assertEquals(88, lookup.read(far).height(0, 0));
        assertEquals(72, lookup.read(far).height(1, 0));
    }

    @Test void sparseWireDataIsStrictAndFlatRepairRestoresLegacyFormat() {
        var tile = new SurfaceSection();
        tile.set(31, 31, 90, 0xcc0033, 0, 0x0400030002000100L);
        var bytes = tile.toBytes();
        assertEquals(SurfaceSection.byteSize() + 256 + 10, bytes.length);
        assertTrue(tile.sameData(SurfaceSection.fromBytes(bytes)));
        assertEquals(87.5f, tile.reliefY(31, 31));
        assertNull(SurfaceSection.fromBytes(Arrays.copyOf(bytes, bytes.length - 1)));
        var duplicate = Arrays.copyOf(bytes, bytes.length + 10);
        System.arraycopy(bytes, bytes.length - 10, duplicate, bytes.length, 10);
        assertNull(SurfaceSection.fromBytes(duplicate));
        bytes[bytes.length - 1] = 1;
        bytes[bytes.length - 2] = 4;
        assertNull(SurfaceSection.fromBytes(bytes));
        assertThrows(IllegalArgumentException.class, () -> tile.set(0, 0, 90, 0, 0, 1025));
        assertTrue(tile.set(31, 31, 90, 0xcc0033));
        assertEquals(SurfaceSection.byteSize(), tile.toBytes().length);
    }
}
