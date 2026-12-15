package com.terminaldetector.drmd.world.compat;

import org.junit.jupiter.api.Test;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class CubicUnloadReadsTest {
    @Test void futureMustBelongToTheSameColumnAndBeConsumedOnce() {
        var cache = new CubicUnloadReads<Optional<String>>();
        var column = new Object();
        var read = new CompletableFuture<Optional<String>>();
        cache.offer(-31,column,()->read);
        cache.offer(-31,column,()->fail("duplicate disk read"));
        var result = cache.take(-31,column);
        assertSame(read, result);
        assertFalse(result.isDone());
        read.complete(Optional.of("minecraft:full"));
        assertEquals("minecraft:full",result.join().orElseThrow());
        assertNull(cache.take(-31,column));
        cache.offer(-31,column,()->read);
        assertNull(cache.take(-31,new Object()));
    }

    @Test void interveningWriteFailureOrCancellationRequiresFreshRead() {
        var cache = new CubicUnloadReads<String>();
        var column = new Object();
        var pending = new CompletableFuture<String>();
        cache.offer(1,column,()->pending);
        cache.invalidate(1);
        pending.complete("old");
        assertNull(cache.take(1,column));
        cache.offer(2,column,()->CompletableFuture.failedFuture(new IllegalStateException("disk")));
        assertNull(cache.take(2,column));
        var cancelled = new CompletableFuture<String>();
        cache.offer(3,column,()->cancelled);
        cancelled.cancel(false);
        assertNull(cache.take(3,column));
    }

    @Test void slidingWindowOverTheNativeProtoPopulationNeverReordersOrDropsSaves() {
        int count = 968;
        var cache = new CubicUnloadReads<Integer>();
        Object[] columns = new Object[count];
        for (int i=0;i<count;i++) columns[i] = new Object();
        var started = new AtomicInteger();
        var misses = 0;
        for (int i=0;i<count;i++) {
            var read = cache.take(i,columns[i]);
            if (read == null) misses++;
            else assertEquals(i,read.join());
            for (int j=i+1;j<Math.min(i+33,count);j++) {
                int index = j;
                cache.offer(j,columns[j],()->{
                    started.incrementAndGet();
                    return CompletableFuture.completedFuture(index);
                });
            }
            assertTrue(started.get()<=i+CubicUnloadReads.LIMIT);
        }
        assertEquals(1,misses);
        assertEquals(count-1,started.get());
    }
}
