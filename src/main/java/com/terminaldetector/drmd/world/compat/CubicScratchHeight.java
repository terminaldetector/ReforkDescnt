package com.terminaldetector.drmd.world.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.Predicate;

/**
 * BCC copies only the generation window into a scratch chunk. Its other section
 * slots hold air sentinels, even when the live column contains real terrain there.
 * Read the overlay without materializing sections or requesting an array copy.
 */
public final class CubicScratchHeight<T> {
    public static final int UNAVAILABLE = -2;
    private final MethodHandle min, max, overlay;
    private final Predicate<T> empty;

    private CubicScratchHeight(MethodHandles.Lookup lookup, Class<T> section, Predicate<T> empty)
            throws ReflectiveOperationException {
        Class<?> type = lookup.lookupClass();
        min = lookup.findVirtual(type, "windowMinIndex", MethodType.methodType(int.class));
        max = lookup.findVirtual(type, "windowMaxIndex", MethodType.methodType(int.class));
        overlay = lookup.findVirtual(type, "overlaySection", MethodType.methodType(section, int.class));
        this.empty = empty;
    }

    public static <T> CubicScratchHeight<T> bind(MethodHandles.Lookup lookup, String version,
                                                 Class<T> section, Predicate<T> empty) {
        if (!CubicSendWindow.BCC_VERSION.equals(version)) return null;
        try {
            return new CubicScratchHeight<>(lookup, section, empty);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public int highest(Object scratch) {
        try {
            int first = (int) min.invoke(scratch);
            int last = (int) max.invoke(scratch);
            if (first < 0 || last < first || last == 0) return UNAVAILABLE;
            for (int index = last; index >= first; index--) {
                T section = (T) overlay.invoke(scratch, index);
                if (section != null && !empty.test(section)) return index;
            }
            return -1;
        } catch (Throwable failure) {
            if (failure instanceof Error fatal && !(fatal instanceof LinkageError)) throw fatal;
            return UNAVAILABLE;
        }
    }
}
