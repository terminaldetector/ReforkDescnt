package com.terminaldetector.drmd.world.compat;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.RemovalCause;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import io.netty.buffer.ByteBuf;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** In cubic DH the network thread assembles a split payload before a separate
 * compression worker reads it. A busy client can wait past the 30s expiry and
 * ask the server to send the same bytes again. Bound retained data by bytes
 * as well as age. The receiver still owns all IDs, validation and disposal. */
public final class CubicDhPayloads {
    private CubicDhPayloads() {}
    static final long MAX_BYTES=32L<<20;
    static final long RETAIN_SECONDS=120;
    private static final int FLOOR=128<<10;

    private static final class Installed {
        static final boolean CUBIC=PlatformLoader.getInstance().getModContainer("distanthorizons")
                .map(mod->"3.3.4+cubic.1".equals(mod.version())).orElse(false);
    }
    public static boolean supported() { return Installed.CUBIC; }

    /** With a single DH slot the render loader can keep the compression
     * executor parked for minutes even though the wire data has arrived.
     * One low-priority worker serves only responses. Never block the network
     * thread, retain an old world in an idle thread, or discard work on overflow. */
    private static final class Remote {
        static final ThreadPoolExecutor RESPONSES=new ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(32), Thread.ofPlatform().daemon(true).name("Ungravity DH replies")
                .priority(Thread.NORM_PRIORITY-1).inheritInheritableThreadLocals(false).factory());
        static final boolean TRACE=Boolean.getBoolean("drmd.cubicDhStats");
    }

    public static Executor executor(Executor nativeExecutor) {
        if (!supported()) return nativeExecutor;
        return task -> enqueue(Remote.RESPONSES,nativeExecutor,task);
    }

    static void enqueue(ThreadPoolExecutor worker,Executor fallback,Runnable task) {
        try {
            if (!Remote.TRACE) worker.execute(task);
            else {
                long start=System.nanoTime();
                worker.execute(()->{
                    long done=worker.getCompletedTaskCount();
                    long wait=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
                    if (done%128==0 || wait>=5000) System.getLogger("drmd").log(System.Logger.Level.INFO,
                            "DH response completed="+done+" queue="+worker.getQueue().size()+" waitMs="+wait);
                    task.run();
                });
            }
        } catch (RejectedExecutionException saturated) {
            fallback.execute(task);
        }
    }

    public static CacheBuilder<Object,Object> configure(CacheBuilder<Object,Object> builder,boolean trace) {
        // One segment avoids an artificial per-hash limit for a large terrain
        // section. DH already serializes the receiver's network callbacks.
        var times=trace?new ConcurrentHashMap<Object,Long>():null;
        builder.concurrencyLevel(1).maximumWeight(MAX_BYTES).weigher((key,data)->{
            if (times!=null) times.put(key,System.nanoTime());
            return data instanceof ByteBuf buffer ? Math.max(FLOOR,buffer.capacity()) : FLOOR;
        });
        if (times!=null) builder.removalListener(note->{
            if (note.getCause()==RemovalCause.REPLACED) return;
            var since=times.remove(note.getKey());
            if (since==null) return;
            long ms=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-since);
            if (ms>5000 || note.wasEvicted()) System.getLogger("drmd").log(System.Logger.Level.INFO,
                    "DH buffer id="+note.getKey()+" heldMs="+ms+" removal="+note.getCause());
        });
        return builder.expireAfterAccess(RETAIN_SECONDS,TimeUnit.SECONDS);
    }
}
