package com.terminaldetector.drmd.world.store;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SurfaceParentEditsTest {
    @Test void editsMergeAcrossNegativeQuadrantsAndPreserveAnUnavailableSibling() {
        var disk = new MemorySectionStorage();
        var store = new SurfaceStore(disk);
        store.set(-1, -1, 220, 0x222222);
        store.set(-513, -1, 170, 0x123456);
        store.set(-1, -513, 140, 0x777777);
        while (store.rebuildDirty(4) > 0) {}
        store.flush();
        disk.delete(SectionKey.of(0, -2, -1)); // Simulate one missing fine tile.
        var restored = new SurfaceStore(disk);
        var old = restored.peek(SectionKey.of(1, -1, -1));
        assertTrue(restored.forget(-1, -1));
        restored.set(-1, -513, 75, 0x000000);
        assertEquals(1, restored.dirtyParentCount());
        assertEquals(1, restored.rebuildDirty(1));
        assertEquals(220, old.height(31, 31), "published snapshot must stay immutable");
        assertEquals(SurfaceSection.NO_HEIGHT, restored.heightAt(-1, -1, 1));
        assertEquals(75, restored.heightAt(-1, -513, 1));
        assertEquals(170, restored.heightAt(-513, -1, 1));
        assertEquals(0x123456, restored.colourAt(-513, -1, 1));
        assertEquals(SurfaceSection.NO_HEIGHT, restored.heightAt(-513, -1, 0));
    }

    @Test void finalTickDemolitionSurvivesShutdown(@TempDir Path directory) {
        var store = new SurfaceStore(new FileSectionStorage(directory));
        store.set(32, 32, 280, 1);
        while (store.rebuildDirty(4) > 0) {}
        store.set(32, 32, 62, 2);
        store.close();
        var reopened = new SurfaceStore(new FileSectionStorage(directory));
        for (int level = 0; level <= SectionKey.MAX_LEVEL; level++)
            assertEquals(62, reopened.heightAt(32, 32, level));
        reopened.close();
    }
}
