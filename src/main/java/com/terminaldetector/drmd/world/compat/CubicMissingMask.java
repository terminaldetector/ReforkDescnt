package com.terminaldetector.drmd.world.compat;

import java.util.Arrays;
import java.util.BitSet;

/** RenderChunk's immutable snapshot has its own mask. Generated and materialized
 * are NOT equivalent to hasData after a packet, unload or partial cube load. */
public interface CubicMissingMask {
    boolean drmd$copyMissing(BitSet result, int count);

    static int loopBound(int count, Object column, BitSet result, int index) {
        if (index == 0 && count > 16384 && column instanceof CubicMissingMask view
                && view.drmd$copyMissing(result, count)) return 0;
        return count;
    }

    /** BCC 0.1.1 hasData(i) is exactly status[i] != 0. Skip empty runs using
     * the JVM's vectorized mismatch primitive and invert only the valid range.
     * A deferred, zero-length status array represents a wholly unknown column. */
    static void fill(BitSet result, int count, byte[] status, byte[] zeros) {
        if (status.length != 0) {
            int start = 0;
            while (start < count) {
                int skip = Arrays.mismatch(status, start, count, zeros, start, count);
                if (skip < 0) break;
                int first = start + skip;
                start = first + 1;
                while (start < count && status[start] != 0) start++;
                result.set(first, start);
            }
        }
        result.flip(0, count);
    }
}
