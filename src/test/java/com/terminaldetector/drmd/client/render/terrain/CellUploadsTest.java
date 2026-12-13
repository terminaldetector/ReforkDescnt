package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.hyrender.render.BrickPages;
import org.junit.jupiter.api.Test;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CellUploadsTest {
    private record Rect(int x, int y, int width, int height) {}

    @Test void proxyFollowsOccupiedQuarterCellsAndReusedSlots() {
        var staging = new CellUploads(2);
        var random = new Random(34);
        staging.upload(1, -1, 255);
        for (int i = 0; i < 512; ++i) {
            long mask = i < 64 ? 1L << i : (1L << random.nextInt(64)) | (1L << random.nextInt(64));
            staging.upload(0, mask, 0);
            int bounds = staging.bounds(0);
            for (int axis = 0; axis < 3; ++axis) {
                int lo = 4, hi = 0;
                for (int bit = 0; bit < 64; ++bit) {
                    if ((mask & (1L << bit)) == 0) continue;
                    int cell = switch (axis) {
                        case 0 -> bit % 4;
                        case 1 -> bit / 16;
                        default -> bit / 4 % 4;
                    };
                    lo = Math.min(lo, cell);
                    hi = Math.max(hi, cell + 1);
                }
                for (int corner = 0; corner < 8; ++corner) {
                    boolean upper = (corner & (1 << axis)) != 0;
                    assertEquals((upper ? hi : lo) * .25f, CellUploads.edge(bounds, axis, corner));
                    assertEquals(upper ? 1f : 0f, CellUploads.edge(staging.bounds(1), axis, corner));
                }
            }
        }
    }

    @Test void consecutivePagesShareOneTransferWithExactShaderPacking() {
        var staging = new CellUploads(256);
        for (int slot = 255; slot >= 0; --slot) staging.upload(slot, Long.MIN_VALUE | slot, slot);
        int[] writes = {0};
        staging.flush((x, y, width, height, data) -> {
            ++writes[0];
            assertEquals(new Rect(0, 0, 192, 4), new Rect(x, y, width, height));
            assertTrue(data.isDirect());
            assertEquals(ByteOrder.LITTLE_ENDIAN, data.order());
            assertEquals(256 * 12, data.remaining());
            for (int slot = 0; slot < 256; ++slot) {
                assertEquals(Long.MIN_VALUE | slot, data.getLong());
                assertEquals(slot, data.getInt());
            }
        });
        assertEquals(1, writes[0]);
        assertFalse(staging.pending());
        staging.flush((x, y, w, h, bytes) -> fail("second draw must not re-upload"));
    }

    @Test void splitAtRowBoundaryAndRetryOnlyUnsubmittedRunsAfterFailure() {
        var staging = new CellUploads(134);
        for (int slot = 61; slot <= 131; ++slot) staging.upload(slot, slot, 4);
        staging.upload(133, Long.MIN_VALUE, 128);
        var sent = new ArrayList<Rect>();
        assertThrows(IllegalStateException.class, () -> staging.flush((x, y, w, h, bytes) -> {
            if (y == 1) throw new IllegalStateException();
            sent.add(new Rect(x, y, w, h));
        }));
        assertTrue(staging.pending());
        staging.upload(133, 21, 5);
        staging.flush((x, y, w, h, bytes) -> {
            sent.add(new Rect(x, y, w, h));
            assertEquals(w * h * 4, bytes.remaining());
            if (y == 2 && x == 15) {
                assertEquals(21, bytes.getLong());
                assertEquals(5, bytes.getInt());
            }
        });
        assertEquals(List.of(new Rect(183,0,9,1), new Rect(0,1,192,1),
                new Rect(0,2,12,1), new Rect(15,2,3,1)), sent);
    }

    @Test void failureRecoveryIncludesPreviousDrawsAndPadsTheFinalRow() {
        var staging = new CellUploads(65);
        staging.upload(0, -2, 255);
        staging.flush((x, y, w, h, bytes) -> {});
        staging.upload(64, 42, 7);
        assertThrows(IllegalStateException.class, () -> staging.flush((x, y, w, h, bytes) -> {
            throw new IllegalStateException();
        }));
        staging.replay((x, y, w, h, bytes) -> {
            assertEquals(new Rect(0,0,192,2), new Rect(x,y,w,h));
            assertEquals(128 * 12, bytes.remaining());
            assertEquals(-2, bytes.getLong(0));
            assertEquals(42, bytes.getLong(64 * 12));
        });
        assertFalse(staging.pending());
    }

    @Test void cacheRemainsResidentAcrossBudgetChangesAndMidFrameFlushes() {
        var staging = new CellUploads(127);
        var pages = new BrickPages(127, 127);
        long[] gpu = new long[127];
        var random = new Random(3257);
        CellUploads.Writer writer = (x, y, width, height, bytes) -> {
            int start = y * 64 + x / 3;
            for (int i = 0; i < width * height / 3; ++i) {
                gpu[start + i] = bytes.getLong();
                bytes.getInt();
            }
        };
        for (int i = 0; i < 127; i++) pages.acquire(i, staging);
        staging.flush(writer);
        pages.beginFrame(0);
        assertEquals(-1, pages.acquire(127, staging));
        assertEquals(126, pages.acquire(126, staging));
        assertFalse(staging.pending());
        assertThrows(IllegalArgumentException.class, () -> pages.beginFrame(-1));
        for (int t = 0; t < 80; ++t) {
            int limit = 1 + random.nextInt(64);
            pages.beginFrame(limit);
            long[] expected = gpu.clone();
            for (int i = 0; i < 95; ++i) {
                long mask = random.nextInt(350);
                int slot = pages.acquire(mask, staging);
                if (slot >= 0) expected[slot] = mask;
                if (i % 9 == 0) {
                    staging.flush(writer);
                    assertArrayEquals(expected, gpu);
                }
            }
            staging.flush(writer);
            assertArrayEquals(expected, gpu);
            assertTrue(pages.uploads() <= limit);
        }
    }
}
