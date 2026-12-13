package com.terminaldetector.drmd.hyrender.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GeometryChangesTest {
    @Test void independentCursorsHaveExactNegativeAndHighCoordinates() {
        var changes = new GeometryChanges();
        changes.changed(-1, 110592, -16);
        var a = changes.subscribe();
        var b = changes.subscribe();
        assertFalse(a.poll(-1,110592,-16,0,110593,-15));
        changes.changed(-1, 0, -16);
        assertFalse(a.poll(-1,110592,-16,0,110593,-15));
        assertTrue(b.poll(-1,0,-16,0,1,-15));
        changes.changed(-1,110592,-16);
        assertTrue(a.poll(-1,110592,-16,-1,110592,-16));
        assertTrue(b.poll(-3,110592,-17,1,110600,5));
        assertFalse(a.poll(-1,110592,-16,-1,110592,-16));
    }

    @Test void regionalEpochsCoverEvictedEntriesWithoutScanningEveryEdit() {
        var changes = new GeometryChanges();
        var local = changes.subscribe();
        var remote = changes.subscribe();
        changes.changed(-16, 524000, 32);
        for(int i=0;i<8192;i++) changes.changed(i&15,0,1);
        assertTrue(local.poll(-17,523990,30,-16,524000,32));
        assertFalse(remote.poll(64,24,64,67,26,67));
        changes.changed(64,24,64);
        remote.reset();
        assertFalse(remote.poll(64,24,64,67,26,67));
    }
}
