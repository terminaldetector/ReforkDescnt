package com.terminaldetector.drmd.world.contraption;

import net.minecraft.util.math.BlockPos;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SupportOverflowTest {
    @Test void denseExcavationSurvivesDrainDeduplicationAndHighNegativeCoordinates() {
        var overflow = new SupportOverflow();
        var pending = new HashSet<BlockPos>();
        for (int y : new int[]{-524288,-4096,0,4096,523264}) {
            for (int i=0; i<4096; i++) {
                var pos = new BlockPos((i&15)-16, y+(i>>8), (i>>4)&15);
                overflow.add(pos);
                overflow.add(pos);
                if (i%19 == 0) overflow.remove(pos);
                else pending.add(pos);
            }
        }
        assertTrue(pending.size() > 16384);
        while (!overflow.isEmpty()) assertTrue(pending.remove(overflow.removeFirst()));
        assertTrue(pending.isEmpty());
    }
}
