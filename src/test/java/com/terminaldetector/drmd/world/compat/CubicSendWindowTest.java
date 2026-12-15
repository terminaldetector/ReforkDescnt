package com.terminaldetector.drmd.world.compat;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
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
}
