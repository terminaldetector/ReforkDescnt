package com.terminaldetector.drmd.client.render.terrain;

import java.util.AbstractList;
import java.util.BitSet;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.function.Function;

/** Read-only absolute section indices. Never retain the live column or its bit set. */
final class SparseSectionSnapshot<T> extends AbstractList<T> implements RandomAccess {
    private static final int SHIFT = 6, WIDTH = 1 << SHIFT;
    private final int size, firstPage;
    private final Object[][] pages;

    private SparseSectionSnapshot(int size, int first, int end) {
        this.size = size;
        this.firstPage = first >>> SHIFT;
        this.pages = new Object[((end + WIDTH - 1) >>> SHIFT) - firstPage][];
    }

    static <S, T> SparseSectionSnapshot<T> copy(S[] source, S empty, Function<S, T> copy) {
        return copy(source,empty,null,copy);
    }

    static <S, T> SparseSectionSnapshot<T> copy(S[] source, S empty, BitSet loaded, Function<S, T> copy) {
        if (loaded != null && loaded.length() > source.length) loaded = null;
        int first = loaded == null ? 0 : loaded.nextSetBit(0);
        if (first < 0) return new SparseSectionSnapshot<>(source.length, 0, 0);
        var result = new SparseSectionSnapshot<T>(source.length, first, loaded == null ? source.length : loaded.length());
        for (int i = first; i >= 0 && i < source.length; i = loaded == null ? i + 1 : loaded.nextSetBit(i + 1)) {
            S section = source[i];
            if (section == empty) continue;
            T value = copy.apply(section);
            if (value == null) continue;
            int page = (i >>> SHIFT) - result.firstPage;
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
        int offset = (index >>> SHIFT) - firstPage;
        if (offset < 0 || offset >= pages.length) return null;
        Object[] page = pages[offset];
        return page == null ? null : (T) page[index & (WIDTH - 1)];
    }
}
