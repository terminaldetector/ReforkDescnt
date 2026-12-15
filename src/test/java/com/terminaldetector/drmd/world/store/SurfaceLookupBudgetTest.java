package com.terminaldetector.drmd.world.store;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurfaceLookupBudgetTest {
    private static final class Disk implements SectionStorage {
        int reads;
        byte[] content;
        @Override public byte[] read(long key) { reads++; return content; }
        @Override public void write(long key, byte[] data) { content = data; }
        @Override public void delete(long key) { content = null; }
        @Override public void flush() {}
        @Override public void close() {}
    }

    @Test void missingFootprintSharedAndResidentEditsNeverWaitForDiskBudget() {
        var disk = new Disk();
        var store = new SurfaceStore(disk);
        var budget = new SurfaceLookupBudget(Runnable::run);
        for (int pilot = 0; pilot < 16; pilot++) {
            budget.beginPlayer(store, 20);
            int before = disk.reads;
            for (int i = 0; i < 79; i++) assertNull(budget.read(SectionKey.of(0, i, 0)));
            assertTrue(disk.reads - before <= SurfaceLookupBudget.MAX_COLD_READS);
            if (pilot == 0) {
                var local = new SurfaceSection();
                store.put(SectionKey.of(0, -1, 0), local);
                disk.content = null;
                assertSame(local, budget.read(SectionKey.of(0, -1, 0)));
            }
        }
        assertEquals(79, disk.reads);
        budget.beginPlayer(store, 40);
        for (int i = 0; i < 79; i++) assertNull(budget.read(SectionKey.of(0, i, 0)));
        assertEquals(79, disk.reads);
    }

    @Test void invalidationExpiryAndWorldChangeRevealNewData() {
        var lookup = new SurfaceLookupBudget(Runnable::run);
        var disk = new Disk();
        var store = new SurfaceStore(disk);
        lookup.beginPlayer(store, 0);
        for (long k = 1; k <= 3; k++) assertNull(lookup.read(k));
        disk.content = new SurfaceSection().toBytes();
        lookup.invalidate(1);
        assertNotNull(lookup.read(1));
        lookup.beginPlayer(store, SurfaceLookupBudget.RETRY_TICKS);
        assertNotNull(lookup.read(2));
        lookup.beginPlayer(new SurfaceStore(disk), 1);
        assertNotNull(lookup.read(3));
    }

    @Test void midPassEditsNeverSpendAnotherColdReadOrPublishPendingAncestors() {
        var lookup = new SurfaceLookupBudget(Runnable::run);
        var disk = new Disk();
        var store = new SurfaceStore(disk);
        long leaf = SectionKey.of(0, 0, 0);
        long parent = SectionKey.parent(leaf);
        store.section(parent);
        store.set(0, 0, 72, 0x50412a);
        int reads = disk.reads;
        lookup.revisionsOnly(store, 25);
        assertNotNull(lookup.read(leaf));
        assertNull(lookup.read(parent));
        assertNull(lookup.read(SectionKey.of(0, 10, 15)));
        assertEquals(reads, disk.reads);
    }
}
