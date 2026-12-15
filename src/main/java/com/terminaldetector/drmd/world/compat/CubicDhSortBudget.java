package com.terminaldetector.drmd.world.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;

/** Avoid sorting DH's entire missing set every 100ms while the consumer is full.
 * The retrieval thread and mesh thread own separate state. No retained section objects. */
public final class CubicDhSortBudget {
    private static final boolean TRACE = Boolean.getBoolean("drmd.cubicDhStats");
    private static final System.Logger LOG = System.getLogger("drmd.cubicDh");
    private final MethodHandles.Lookup lookup;
    private MethodHandle available, missing, dirty;
    private long nextProgress;
    private int deferred;
    private boolean initialized, unsupported, traced;

    public CubicDhSortBudget(MethodHandles.Lookup lookup, Object provider) {
        this.lookup = lookup;
        try {
            available = lookup.findVirtual(provider.getClass(), "canQueueRetrievalNow",
                    MethodType.methodType(boolean.class)).bindTo(provider);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // Original scheduling is still valid.
        }
    }

    /** DH itself sleeps and rechecks camera staleness on a pass without admissions.
     * Always poll capacity. Run the normal accounting pass at least once a second
     * even under continuous backpressure, so status and regeneration can advance. */
    public boolean defer(long now) {
        if (available == null) return false;
        try {
            if (!initialized || now - nextProgress >= 0 || (boolean)available.invokeExact()) {
                nextProgress = now + 1_000_000_000L;
                initialized = true;
                return false;
            }
            if (TRACE && (++deferred == 1 || deferred % 256 == 0))
                LOG.log(System.Logger.Level.INFO, "DH deferred full queue sorts=" + deferred);
            return true;
        } catch (Throwable failure) {
            if (failure instanceof Error e && !(failure instanceof LinkageError)) throw e;
            available = null;
            return false;
        }
    }

    /** Only the temporary upload list is filtered, after DH reloads changed
     * sections. DH skips exactly these entries after its sort. The missing-data
     * set, dirty sections, pending uploads and future updates are untouched. */
    public void prune(ArrayList<?> sections) {
        if (unsupported || sections.size() < 32) return;
        try {
            if (missing == null) {
                Class<?> type = sections.getFirst().getClass();
                MethodType test = MethodType.methodType(boolean.class, Object.class);
                missing = lookup.findGetter(type, "loadedWithoutData", boolean.class).asType(test);
                dirty = lookup.findGetter(type, "renderDataDirty", boolean.class).asType(test);
            }
            int before = sections.size();
            sections.removeIf(this::idle);
            if (TRACE && !traced && before > sections.size()) {
                traced = true;
                LOG.log(System.Logger.Level.INFO, "DH mesh sort candidates=" + before + " active=" + sections.size());
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            unsupported = true;
        }
    }

    private boolean idle(Object section) {
        try {
            return (boolean)missing.invokeExact(section) && !(boolean)dirty.invokeExact(section);
        } catch (Throwable failure) {
            if (failure instanceof Error e && !(failure instanceof LinkageError)) throw e;
            // ArrayList.removeIf commits only after all predicates have succeeded.
            throw new IllegalStateException(failure);
        }
    }
}
