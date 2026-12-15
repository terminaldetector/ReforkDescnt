package com.terminaldetector.drmd.client.render.terrain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SeamBatchTest {
    @Test void eightOwnersAtLargeNegativeAndPositiveHeights() {
        for (int y : new int[]{-511968, 160, 523168}) {
            var edits=new SeamBatch();
            edits.add(-16,y-1,0);
            edits.add(-17,y,-1);
            for (int dx=-1;dx<=0;dx++) for(int dy=-1;dy<=0;dy++) for(int dz=-1;dz<=0;dz++)
                assertTrue(edits.contains(-1+dx,(y>>4)+dy,dz));
            assertFalse(edits.contains(-1,(y>>4)+256,0));
            assertFalse(edits.contains(0,y>>4,-1));
            edits.clear();
            assertFalse(edits.ready());
        }
    }
    @Test void onlyTheFaceCrossedByAnEditIsPromoted() {
        var edits=new SeamBatch();
        edits.add(7,154,10);
        assertFalse(edits.ready());
        edits.add(15,154,10);
        assertTrue(edits.contains(0,9,0));
        assertTrue(edits.contains(1,9,0));
        assertFalse(edits.contains(0,10,0));
        assertFalse(edits.contains(0,9,1));
        edits.add(32,154,10);
        assertFalse(edits.ready());
        edits.add(15,154,10);
        assertFalse(edits.ready());
    }
    @Test void largeBurstStaysAsyncAndDoesNotAffectNextFrame() {
        var edits=new SeamBatch();
        for(int i=0;i<5000;i++) edits.add(0,0,0);
        assertFalse(edits.ready());
        edits.clear();
        edits.add(0,0,0);
        assertTrue(edits.ready());
    }
}
