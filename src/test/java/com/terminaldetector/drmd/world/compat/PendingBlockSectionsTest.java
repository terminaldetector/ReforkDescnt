package com.terminaldetector.drmd.world.compat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PendingBlockSectionsTest {
    @Test void yieldsOnlyRealIndicesAndKeepsLateChangesForNextBroadcast() {
        int size = 48_706;
        var sections = new PendingBlockSections();
        assertEquals(size,sections.takeNext(0,size));
        sections.mark(size-1);
        sections.mark(size-1);
        assertEquals(size-1,sections.takeNext(0,size));
        assertFalse(sections.hasPending());
        sections.mark(32_765);
        sections.mark(0);
        sections.mark(32_765);
        assertEquals(0,sections.takeNext(0,size));
        sections.mark(0);
        sections.mark(size-1);
        assertEquals(32_765,sections.takeNext(1,size));
        assertEquals(size-1,sections.takeNext(32_766,size));
        assertEquals(size,sections.takeNext(size,size));
        assertTrue(sections.hasPending());
        assertEquals(0,sections.takeNext(0,size));
        assertEquals(size,sections.takeNext(1,size));
        assertFalse(sections.hasPending());
    }
}
