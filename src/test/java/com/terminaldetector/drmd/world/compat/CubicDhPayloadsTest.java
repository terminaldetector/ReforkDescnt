package com.terminaldetector.drmd.world.compat;

import com.google.common.base.Ticker;
import com.google.common.cache.CacheBuilder;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class CubicDhPayloadsTest {
    @Test void decodingIsIndependentAndOverflowGoesBackToDhExactlyOnce() throws Exception {
        var busy=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var decoded=new AtomicInteger();
        var returned=new AtomicInteger();
        var worker=new ThreadPoolExecutor(0,1,1,TimeUnit.SECONDS,new ArrayBlockingQueue<>(1));
        try {
            worker.execute(()->{
                busy.countDown();
                try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
            assertTrue(busy.await(3,TimeUnit.SECONDS));
            for (int i=0;i<2;i++)
                CubicDhPayloads.enqueue(worker,action->{returned.incrementAndGet();action.run();},decoded::incrementAndGet);
            assertEquals(1,returned.get());
            assertEquals(1,decoded.get());
        } finally {
            release.countDown();
            worker.shutdown();
        }
        assertTrue(worker.awaitTermination(3,TimeUnit.SECONDS));
        assertEquals(2,decoded.get());
    }

    @Test void dataSurvivesCompressionBacklogButOrphansExpireAndSmallFragmentsAreBounded() {
        var now=new AtomicLong();
        var builder=CacheBuilder.newBuilder().ticker(new Ticker() {
            @Override public long read(){return now.get();}
        });
        var map=CubicDhPayloads.configure(builder,false).build().asMap();
        var payload=Unpooled.compositeBuffer();
        try {
            map.compute(1,(k,v)->payload);
            now.set(TimeUnit.SECONDS.toNanos(45));
            assertSame(payload,map.get(1));
            now.addAndGet(TimeUnit.SECONDS.toNanos(CubicDhPayloads.RETAIN_SECONDS+1));
            assertNull(map.get(1));
            for (int i=0;i<500;i++) map.compute(i,(k,v)->payload);
            assertTrue(map.size()<=256);
        } finally {map.clear();payload.release();}
    }
}
