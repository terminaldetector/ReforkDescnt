package com.terminaldetector.drmd.client.render.terrain;

import java.util.AbstractList;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.function.Function;

/** A read-only, Y-indexed snapshot. Empty ranges cost a reference per 64 sections. */
final class SparseSectionSnapshot<T> extends AbstractList<T> implements RandomAccess {
    private static final int SHIFT = 6, WIDTH = 1 << SHIFT;
    private final int size;
    private final Object[][] pages;

    private SparseSectionSnapshot(int size) {
        this.size = size;
        this.pages = new Object[(size + WIDTH - 1) >>> SHIFT][];
    }

    static <S, T> SparseSectionSnapshot<T> copy(S[] source, S empty, Function<S, T> copy) {
        var result = new SparseSectionSnapshot<T>(source.length);
        for (int i = 0; i < source.length; i++) {
            S section = source[i];
            if (section == empty) continue;
            T value = copy.apply(section);
            if (value == null) continue;
            int page = i >>> SHIFT;
            if (result.pages[page] == null) result.pages[page] = new Object[WIDTH];
            result.pages[page][i & (WIDTH - 1)] = value;
        }
        return result;
    }

    @Override public int size() {
        return size;
    }

    @Override @SuppressWarnings("unchecked") public T get(int index) {
        Objects.checkIndex(index, size);
        Object[] page = pages[index >>> SHIFT];
        return page == null ? null : (T) page[index & (WIDTH - 1)];
    }
}
