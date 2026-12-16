package com.terminaldetector.drmd.world.compat;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;
import java.lang.invoke.MethodHandles;
import java.util.Arrays;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class CubicSendWindowTest {
    private static final class Sender {
        private final LongOpenHashSet ready = new LongOpenHashSet();
        private int centre;
        private int distance(long key) {
            return (key & 63L) == 0 ? Integer.MAX_VALUE : Math.abs((int)(key % 25) - centre);
        }
        CubicSendWindow window(String version) {
            return CubicSendWindow.attach(this, MethodHandles.lookup(), version);
        }
        long[] providerOrder(int limit) {
            long[] cubes = ready.toLongArray();
            long[] ranks = new long[cubes.length];
            for (int i = 0; i < cubes.length; i++) ranks[i] = (long)distance(cubes[i]) << 32 | i;
            Arrays.sort(ranks);
            return Arrays.stream(ranks).limit(limit).map(rank -> cubes[(int)rank]).toArray();
        }
    }

    @Test void sameKeysAndTieOrderAfterMovementBackpressureAndPartialSend() {
        var sender = new Sender();
        var rng = new Random(3129);
        sender.ready.add(0);
        sender.ready.add(Long.MIN_VALUE);
        sender.ready.add(Long.MAX_VALUE);
        while (sender.ready.size() < 5000) sender.ready.add(rng.nextLong());
        var window = sender.window(CubicSendWindow.BCC_VERSION);
        assertNotNull(window);
        for (int limit : new int[]{1, 2, 31, 128, 1024, 7, 128}) {
            sender.centre += 2;
            long[] snapshot = sender.ready.toLongArray();
            long[] expected = sender.providerOrder(limit);
            assertArrayEquals(expected, window.select(limit));
            assertArrayEquals(expected, window.select(limit));
            assertArrayEquals(snapshot, sender.ready.toLongArray());
            for (int i = 0; i < limit / 2; i++) sender.ready.remove(expected[i]);
            sender.ready.add(rng.nextLong());
        }
    }

    @Test void missingHooksAndShortQueuesRetainProviderPath() {
        var sender = new Sender();
        assertNull(sender.window("0.1.2+mc1.21.1"));
        assertNull(CubicSendWindow.attach(this, MethodHandles.lookup(), CubicSendWindow.BCC_VERSION));
        assertNull(CubicSendWindow.attach(sender, MethodHandles.lookup(), CubicSendWindow.BCC_VERSION));
        var window = sender.window(CubicSendWindow.BCC_VERSION);
        for (int i=0; i<511; i++) sender.ready.add(i);
        assertNull(window.select(0));
        assertNull(window.select(128));
        sender.ready.add(512);
        assertArrayEquals(sender.providerOrder(128), window.select(128));
        assertNull(window.select(1025));
    }

    @Test void retryOnlyRechecksPendingNeighboursOfSentColumns() {
        var sentColumns = new LongOpenHashSet();
        var pending = new LongOpenHashSet();
        var ready = new LongOpenHashSet();
        var unchecked = new LongArrayList();
        int x = -17, z = 24, y = 32700;
        sentColumns.add(ChunkPos.toLong(x, z));
        long missing = ChunkSectionPos.asLong(x, y - 1, z);
        long congested = ChunkSectionPos.asLong(x, y, z);
        pending.add(missing);
        pending.add(congested);
        ready.add(congested);
        pending.add(ChunkSectionPos.asLong(x, y + 2, z));
        pending.add(ChunkSectionPos.asLong(x + 1, y, z));
        CubicSendWindow.queueNearby(x, y, z, sentColumns, pending, ready, unchecked);
        assertArrayEquals(new long[]{missing}, unchecked.toLongArray());
        assertEquals(4, pending.size());
        assertEquals(1, ready.size());
        unchecked.clear();
        pending.remove(missing);
        CubicSendWindow.queueNearby(x, y, z, sentColumns, pending, ready, unchecked);
        assertTrue(unchecked.isEmpty());
    }

    @Test void sweepsForwardAndRevisitsMissedColumnsWithoutDuplicatesOrBreakingBackpressure() {
        var sentColumns = new LongOpenHashSet();
        var pending = new LongOpenHashSet();
        var ready = new LongOpenHashSet();
        var unchecked = new LongArrayList();
        var feet = new Vec3d(-.25, -127936, 32);
        int x = -1, y = -7996, z = 2;
        long here = ChunkSectionPos.asLong(x,y,z), ahead = ChunkSectionPos.asLong(x,y-3,z);
        long stale = ChunkSectionPos.asLong(x+3,y,z+4);
        long blocked = ChunkSectionPos.asLong(x-1,y-3,z);
        long waiting = ChunkSectionPos.asLong(x,y-2,z);
        sentColumns.add(ChunkPos.toLong(x,z));
        sentColumns.add(ChunkPos.toLong(x+3,z+4));
        pending.addAll(new LongOpenHashSet(new long[]{here,ahead,stale,blocked,waiting}));
        ready.add(waiting);
        CubicSendWindow.queueNearby(x,y,z,sentColumns,pending,ready,unchecked);
        CubicSendWindow.queueAhead(feet,new Vec3d(0,-4,0),4,sentColumns,pending,ready,unchecked);
        assertArrayEquals(new long[]{here,ahead},unchecked.toLongArray());
        unchecked.clear();
        CubicSendWindow.queueAhead(feet,Vec3d.ZERO,8,sentColumns,pending,ready,unchecked);
        assertArrayEquals(new long[]{stale},unchecked.toLongArray());
        assertEquals(5,pending.size());
        assertEquals(1,ready.size());
    }

    @Test void fullRetryRowsAreBounded() {
        var sent = new LongOpenHashSet();
        var pending = new LongOpenHashSet();
        var ready = new LongOpenHashSet();
        var unchecked = new LongArrayList();
        for (int x=-4; x<=4; x++) {
            sent.add(ChunkPos.toLong(x,0));
            for (int y=-4; y<=4; y++) pending.add(ChunkSectionPos.asLong(x,y,0));
        }
        CubicSendWindow.queueAhead(Vec3d.ZERO,Vec3d.ZERO,4,sent,pending,ready,unchecked);
        assertEquals(64,unchecked.size());
        assertEquals(64,new LongOpenHashSet(unchecked).size());
        long edge=ChunkSectionPos.asLong(4,4,0);
        assertFalse(unchecked.contains(edge));
        unchecked.clear();
        CubicSendWindow.queueAhead(Vec3d.ZERO,Vec3d.ZERO,8*9+4,sent,pending,ready,unchecked);
        assertTrue(unchecked.contains(edge),"late columns also get a turn under persistent backpressure");
        assertTrue(ready.isEmpty());
    }
}
