package com.terminaldetector.drmd.hyrender.render;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class BrickPagesTest {
    private static final BrickPages.Uploader NO_UPLOAD = (slot, mask, octants) -> fail("unexpected upload");
    private static final BrickPages.Uploader UPLOAD = (slot, mask, octants) -> {};

    @Test void eachGridCellMapsToItsOctantIncludingTheSignBit() {
        var pages = new BrickPages(66, 66);
        for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
            long bit = 1L << (y * 16 + z * 4 + x);
            int expected = 1 << ((y >> 1) * 4 + (z >> 1) * 2 + (x >> 1));
            assertTrue(pages.acquire(bit, (slot, mask, octants) -> {
                assertEquals(bit, mask);
                assertEquals(expected, octants);
            }) >= 0);
        }
        assertTrue(pages.acquire(0, (slot, mask, octants) -> assertEquals(0, octants)) >= 0);
        assertTrue(pages.acquire(-1L, (slot, mask, octants) -> assertEquals(255, octants)) >= 0);
        assertEquals(66, pages.size());
    }

    @Test void sharedMasksBypassTheUploadLimitAndStayPinned() {
        var pages = new BrickPages(3, 2);
        int a = pages.acquire(11, UPLOAD), b = pages.acquire(22, UPLOAD);
        assertNotEquals(a, b);
        assertEquals(-1, pages.acquire(33, NO_UPLOAD));
        assertEquals(a, pages.acquire(11, NO_UPLOAD));
        assertEquals(2, pages.uploads());
        pages.beginFrame();
        assertEquals(0, pages.uploads());
        assertEquals(a, pages.acquire(11, NO_UPLOAD));
        int c = pages.acquire(33, UPLOAD);
        assertEquals(b, pages.acquire(44, UPLOAD));
        assertEquals(c, pages.acquire(33, NO_UPLOAD));
        pages.beginFrame();
        assertEquals(a, pages.acquire(11, NO_UPLOAD));
        assertEquals(b, pages.acquire(44, NO_UPLOAD));
        assertEquals(c, pages.acquire(33, NO_UPLOAD));
        assertEquals(-1, pages.acquire(55, NO_UPLOAD));
        assertEquals(0, pages.uploads());
        pages.beginFrame();
        assertEquals(a, pages.acquire(55, UPLOAD));
        assertEquals(3, pages.size());
    }

    @Test void failedOverwriteInvalidatesBothMasksAndAllowsRetry() {
        var pages = new BrickPages(1, 1);
        assertEquals(0, pages.acquire(1, UPLOAD));
        pages.beginFrame();
        assertThrows(IllegalStateException.class, () -> pages.acquire(2, (slot, mask, octants) -> {
            throw new IllegalStateException("partial transfer");
        }));
        assertEquals(0, pages.size());
        assertEquals(1, pages.uploads());
        assertEquals(-1, pages.acquire(1, NO_UPLOAD));
        assertEquals(-1, pages.acquire(2, NO_UPLOAD));
        pages.beginFrame();
        assertEquals(0, pages.acquire(2, UPLOAD));
        assertEquals(1, pages.uploads());
        pages.clear();
        assertEquals(0, pages.size());
        assertEquals(0, pages.uploads());
        assertEquals(0, pages.acquire(2, UPLOAD));
        assertEquals(1, pages.uploads());
    }

    @Test void capacityBoundsAndRepeatedEvictionsPreserveAtlasContents() {
        assertThrows(IllegalArgumentException.class, () -> new BrickPages(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new BrickPages(4097, 1));
        assertThrows(IllegalArgumentException.class, () -> new BrickPages(1, -1));
        assertEquals(-1, new BrickPages(1, 0).acquire(0, NO_UPLOAD));
        long[] atlas = new long[4096];
        var pages = new BrickPages(atlas.length, atlas.length);
        var random = new Random(314159);
        BrickPages.Uploader write = (slot, mask, octants) -> atlas[slot] = mask;
        for (int frame = 0; frame < 4; frame++) {
            pages.beginFrame();
            for (int i = 0; i < atlas.length; i++) {
                long key = random.nextLong();
                int slot = pages.acquire(key, write);
                assertTrue(slot >= 0 && slot < atlas.length);
                assertEquals(key, atlas[slot]);
            }
            assertEquals(atlas.length, pages.size());
            for (int i = 0; i < atlas.length; i++) assertEquals(i, pages.acquire(atlas[i], NO_UPLOAD));
        }
    }
}
