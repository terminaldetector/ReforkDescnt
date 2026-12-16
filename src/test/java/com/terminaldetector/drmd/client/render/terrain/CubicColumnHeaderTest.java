package com.terminaldetector.drmd.client.render.terrain;

import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.util.BitSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CubicColumnHeaderTest {
    private static final int COUNT = 64_706;

    @Test void onlyTheUntouchedNativeTemplateAndEntirelyVirtualColumnAreSkipped() {
        Object[] column = new Object[COUNT];
        Object sentinel = new Object();
        Arrays.fill(column, sentinel);
        byte[] template = new byte[COUNT * 8];
        var packet = Unpooled.wrappedBuffer(template);
        try {
            assertFalse(CubicColumnHeader.consumeEmpty(packet, column, template.clone()));
            assertFalse(CubicColumnHeader.consumeEmpty(packet.slice(1, template.length - 1), column, template));
            packet.readerIndex(1);
            assertFalse(CubicColumnHeader.consumeEmpty(packet, column, template));
            assertEquals(1, packet.readerIndex());
            packet.readerIndex(0);
            template[template.length - 1] = 1;
            assertFalse(CubicColumnHeader.consumeEmpty(packet, column, template));
            assertEquals(0, packet.readerIndex());
            template[template.length - 1] = 0;
            for (int index : new int[]{0, 1, COUNT / 2, COUNT - 1}) {
                column[index] = new Object();
                assertFalse(CubicColumnHeader.consumeEmpty(packet, column, template));
                assertEquals(0, packet.readerIndex());
                column[index] = sentinel;
            }
            assertTrue(CubicColumnHeader.consumeEmpty(packet, column, template));
            assertEquals(0, packet.readableBytes());
            assertFalse(CubicColumnHeader.consumeEmpty(packet, column, template));
        } finally {
            packet.release();
        }
    }

    @Test void snapshotPreservesVerticalIndicesAndIsolatesLiveChanges() {
        int[] empty = {0};
        int[][] sections = new int[COUNT][];
        Arrays.fill(sections, empty);
        sections[25] = new int[]{0};
        int[] populated = {1, 63, 64, 127, 128, COUNT / 2, COUNT - 1};
        for (int i : populated) sections[i] = new int[]{i};
        var copy = SparseSectionSnapshot.copy(sections, empty, p -> p[0] == 0 ? null : p.clone());
        assertEquals(COUNT, copy.size());
        for (int i : populated) sections[i][0] = -1;
        for (int i = 0; i < COUNT; i++) {
            if (sections[i][0] == 0) assertNull(copy.get(i));
            else assertEquals(i, copy.get(i)[0]);
        }
        assertThrows(IndexOutOfBoundsException.class, () -> copy.get(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> copy.get(COUNT));
    }

    @Test void indexedSnapshotSkipsUnloadedPagesWithoutShiftingSectionIndices() {
        int[] empty = {};
        int[][] column = new int[COUNT][];
        Arrays.fill(column, empty);
        var resident = new BitSet();
        for (int i : new int[]{16383, 16384, 16396, 16451}) {
            resident.set(i);
            column[i] = new int[]{i};
        }
        var indexed = SparseSectionSnapshot.copy(column,empty,resident,int[]::clone);
        resident.clear();
        var cleared = SparseSectionSnapshot.copy(column,empty,resident,int[]::clone);
        assertEquals(COUNT, cleared.size());
        assertEquals(COUNT, indexed.size());
        for (int i=0; i<COUNT; i++) {
            assertNull(cleared.get(i));
            if (column[i]==empty) assertNull(indexed.get(i));
            else {
                column[i][0]=-1;
                assertEquals(i,indexed.get(i)[0]);
            }
        }
        resident.set(COUNT);
        assertNotNull(SparseSectionSnapshot.copy(column,empty,resident,int[]::clone).get(16383),
                "invalid provider index falls back to the original scan");
    }
}
