package com.terminaldetector.drmd.world.compat;

import java.util.BitSet;

/** Skip sections absent from both light masks without changing their bit indices or nibble order. */
public final class SparseLightSections {
    private SparseLightSections() {}

    public static int next(int index, BitSet first, BitSet second) {
        // A null send mask is a full-column request, including the padding sections.
        if (first == null || second == null) return index;
        int a = first.nextSetBit(index);
        if (a == index) return index;
        int b = first == second ? a : second.nextSetBit(index);
        // The original loop compares against the actual provider height before reading the bit.
        return Math.min(a < 0 ? Integer.MAX_VALUE : a, b < 0 ? Integer.MAX_VALUE : b);
    }
}
