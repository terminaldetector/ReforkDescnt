package com.terminaldetector.drmd.world.store;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class SurfaceSaveBudgetTest {
    private static void drain(SurfaceStore store) {
        while (store.rebuildDirty(4)>0) {}
    }

    @Test void repeatedDemolitionPublishesWithoutCompressingEachVersion(@TempDir Path root) throws Exception {
        var disk = new FileSectionStorage(root);
        var store = new SurfaceStore(new CompressedSectionStorage(disk));
        for (int h=175; h>=80; h--) {
            store.set(-1,-1,h,0x123456);
            drain(store);
            assertEquals(h,store.heightAt(-1,-1,SectionKey.MAX_LEVEL));
        }
        assertEquals(0,disk.pendingCount(), "intermediate parent versions need no compression");
        int levels=1+SectionKey.MAX_LEVEL;
        for (int n=0; n<levels; n+=2) {
            store.saveStep(2,n==0);
            try (var paths=Files.walk(root)) {
                assertEquals(Math.min(n+2,levels),paths.filter(Files::isRegularFile).count());
            }
            assertEquals(0,disk.pendingCount());
        }
        var reopened=new SurfaceStore(new CompressedSectionStorage(new FileSectionStorage(root)));
        for (int level=0;level<levels;level++) assertEquals(80,reopened.heightAt(-1,-1,level));
        reopened.close();
        store.close();
    }

    @Test void saveResolvesNewSnapshotAndCloseDrainsAnInterruptedPass(@TempDir Path root) {
        var store = new SurfaceStore(new CompressedSectionStorage(new FileSectionStorage(root)));
        store.set(0,0,250,1);
        drain(store);
        store.saveStep(1,true);
        store.set(0,0,60,2);
        drain(store);
        store.saveStep(1,false);
        store.close();
        var reopened=new SurfaceStore(new CompressedSectionStorage(new FileSectionStorage(root)));
        for (int level=0;level<=SectionKey.MAX_LEVEL;level++) {
            assertEquals(60,reopened.heightAt(0,0,level));
            assertEquals(2,reopened.colourAt(0,0,level));
        }
        reopened.close();
    }

    @Test void evictionsAndTombstonesShareOneBoundedFileQueue(@TempDir Path root) {
        var disk=new FileSectionStorage(root);
        var cold=new FileSectionStorage(root);
        long a=SectionKey.of(0,-1,5),b=SectionKey.of(0,1,5);
        disk.write(a,new byte[]{1});
        disk.write(b,new byte[]{2});
        disk.write(a,new byte[]{3});
        disk.flushStep(1,false);
        assertArrayEquals(new byte[]{3},cold.read(a));
        assertNull(cold.read(b));
        assertArrayEquals(new byte[]{2},disk.read(b));
        disk.delete(a);
        assertNull(disk.read(a));
        disk.flushStep(1,false);
        assertArrayEquals(new byte[]{2},cold.read(b));
        assertArrayEquals(new byte[]{3},cold.read(a));
        disk.flush();
        assertNull(cold.read(a));
        assertEquals(0,disk.pendingCount());
    }

    @Test void repeatedNearEditsDoNotStarveASecondRegion() {
        var store = new SurfaceStore(new MemorySectionStorage());
        store.set(0,0,10,1);
        store.set(2048,0,20,1);
        var changes = new ArrayList<Long>();
        store.rebuildDirty(1,changes::add);
        store.set(0,0,11,1);
        store.rebuildDirty(1,changes::add);
        assertEquals(java.util.List.of(SectionKey.of(1,0,0),SectionKey.of(1,2,0)),changes);
        drain(store);
        assertEquals(11,store.heightAt(0,0,SectionKey.MAX_LEVEL));
        assertEquals(20,store.heightAt(2048,0,SectionKey.MAX_LEVEL));
    }
}
