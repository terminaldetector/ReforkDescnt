package com.terminaldetector.drmd.world.compat;

import java.lang.invoke.MethodHandles;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/** Feedback from BCC's single snapshot encoder, shared by integrated server and client. */
public final class CubicDhFlow {
    private final AtomicInteger queued;
    private final ThreadLocal<CubicScheduleOrder> orders = ThreadLocal.withInitial(CubicScheduleOrder::new);
    private final boolean stats = Boolean.getBoolean("drmd.cubicDhStats");
    private final LongAdder ticks = new LongAdder(), full = new LongAdder(), candidates = new LongAdder();

    private CubicDhFlow(AtomicInteger queued) { this.queued = queued; }

    /** Resolve only on the known handoff implementation, without linking optional mods. */
    public static CubicDhFlow bind(MethodHandles.Lookup owner, String bcc, String dh) {
        if (!CubicSendWindow.BCC_VERSION.equals(bcc) || !"3.3.4+cubic.1".equals(dh)) return null;
        try {
            var field = owner.findStaticVarHandle(owner.lookupClass(), "QUEUED", AtomicInteger.class);
            AtomicInteger queue = (AtomicInteger) field.get();
            return queue == null ? null : new CubicDhFlow(queue);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            return null;
        }
    }

    /** BCC's 600-tick absolute deadline and 2/3 ms copy budgets remain authoritative. */
    public long quietTicks() {
        int depth = queued.get();
        return depth <= 8 ? 6L : depth <= 24 ? 12L : depth <= 48 ? 24L : 40L;
    }

    /** When full BCC would discard the entire candidate array before processing it. */
    public boolean saturated() {
        int depth = queued.get();
        boolean skip = depth >= 256;
        if (stats) {
            if (skip) full.increment();
            ticks.increment();
            long n = ticks.sum();
            if (n % 200 == 0) {
                System.getLogger("drmd.cubicDh").log(System.Logger.Level.INFO,
                        "BCC to DH ticks=" + n + " queued=" + depth + " quietTicks=" + quietTicks()
                                + " saturatedTicks=" + full.sum() + " rankedCandidates=" + candidates.sum());
            }
        }
        return skip;
    }

    public boolean order(long[] words) {
        if (stats) candidates.add(words.length);
        return words.length >= 256 && orders.get().group(words, 0, words.length);
    }
}
