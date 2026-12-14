package com.terminaldetector.drmd.world.contraption;

import net.minecraft.util.math.BlockPos;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SupportOverflowTest {
    @Test void pendingWorkRoundTripsAsSectionPagesAndCanBeSubtractedByComponent() {
        var seeds = new SupportOverflow();
        var reached = new SupportOverflow();
        var other = new BlockPos(-17, -523287, 300000);
        seeds.add(other);
        for (int i=0;i<70000;i++) {
            var pos = new BlockPos((i&63)-17, 523200+(i>>12), (i>>6)&63);
            seeds.add(pos);
            reached.add(pos);
        }
        var tag = new net.minecraft.nbt.NbtCompound();
        tag.put("pending",seeds.snapshot());
        var saved = SupportLossQueue.read(tag,null).writeNbt(new net.minecraft.nbt.NbtCompound(),null);
        var reloaded = new SupportOverflow();
        reloaded.restore(saved.getList("pending",net.minecraft.nbt.NbtElement.COMPOUND_TYPE));
        assertTrue(reloaded.contains(new BlockPos(-17,523200,0)));
        assertTrue(reloaded.contains(other));
        assertFalse(reloaded.allLoaded(cube -> cube.y() >= 0));
        reloaded.removeAll(reached);
        assertEquals(other,reloaded.removeFirst());
        assertTrue(reloaded.isEmpty());
    }

    @Test void aSaturatedRetryQueueCannotPinTheSameUnavailablePageAtItsHead() {
        var queue = new SupportOverflow();
        var unavailable = new BlockPos(-31, 500002, -15);
        var ready = new BlockPos(-31, -500002, -15);
        queue.add(unavailable);
        queue.add(unavailable.east());
        queue.add(ready);
        assertEquals(unavailable,queue.removeFirst());
        queue.retryLast(unavailable);
        assertEquals(ready,queue.removeFirst());
        assertEquals(unavailable,queue.removeFirst());
        assertEquals(unavailable.east(),queue.removeFirst());
        assertTrue(queue.isEmpty());
    }

    @Test void aNewBraceRequeuesAllUnmovedBranchesWithoutDuplicateSeeds() {
        var remaining = new SupportOverflow();
        var queued = new SupportOverflow();
        var first = new BlockPos(-31, 500002, -15);
        var other = new BlockPos(-31,-500002,-15);
        queued.add(first.east());
        queued.add(first);
        remaining.add(first);
        remaining.add(other);
        assertEquals(first, remaining.first());
        assertTrue(remaining.contains(first));
        remaining.drainInto(queued);
        assertTrue(remaining.isEmpty());
        remaining.add(other);
        remaining.remove(other);
        assertEquals(first, queued.removeFirst());
        assertEquals(first.east(), queued.removeFirst());
        assertEquals(other, queued.removeFirst());
        assertTrue(queued.isEmpty());
    }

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
