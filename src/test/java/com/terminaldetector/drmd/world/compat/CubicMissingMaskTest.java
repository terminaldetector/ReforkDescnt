package com.terminaldetector.drmd.world.compat;

import static org.junit.jupiter.api.Assertions.*;
import java.util.BitSet;
import java.util.Random;
import org.junit.jupiter.api.Test;

class CubicMissingMaskTest {
    @Test void sparseSnapshotMatchesAllBccStatusesAndDoesNotChangeAfterUnload() {
        for (int count : new int[]{16_385, 48_706, 64_706}) {
            var random = new Random(count);
            var status = new byte[count];
            var zeros = new byte[count];
            var missing = new BitSet(count);
            CubicMissingMask.fill(missing,count,new byte[0],zeros);
            assertEquals(count,missing.cardinality());
            for (int i = 0; i < 110; i++) status[random.nextInt(count)] = (byte)(1 + i % 6);
            status[0]=1;
            status[count-1]=2;
            for (int i = 63; i < 132; i++) status[i]=3;
            var view = (CubicMissingMask) (bits,n) -> { CubicMissingMask.fill(bits,n,status,zeros);return true; };
            var actual = new BitSet(count);
            assertEquals(0,CubicMissingMask.loopBound(count,view,actual,0));
            var expected = new BitSet(count);
            for (int i=0;i<count;i++) if (status[i]==0) expected.set(i);
            assertEquals(expected,actual);
            status[0]=0;
            assertFalse(actual.get(0));
            var next = new BitSet(count);
            CubicMissingMask.loopBound(count,view,next,0);
            assertTrue(next.get(0));
            assertEquals(count,CubicMissingMask.loopBound(count,new Object(),next,0));
            assertEquals(count,CubicMissingMask.loopBound(count,view,next,1));
            assertEquals(24,CubicMissingMask.loopBound(24,view,next,0));
        }
    }
}
