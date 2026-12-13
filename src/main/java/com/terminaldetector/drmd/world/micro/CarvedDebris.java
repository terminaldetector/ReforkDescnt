package com.terminaldetector.drmd.world.micro;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import java.util.function.ObjLongConsumer;

/** Live delta packets only. Initial chunk tags and saved-world reads do not produce impacts. */
public final class CarvedDebris {
    private static volatile ObjLongConsumer<CarvedBlockEntity> client;

    private CarvedDebris() {}

    public static void bindClient(ObjLongConsumer<CarvedBlockEntity> sink) {
        client = sink;
    }

    static void updated(CarvedBlockEntity cell, CellSnapshot before) {
        var sink = client;
        if (sink == null || cell.isRemoved()) return;
        // A settled pile arrives as a partial carrier. Its missing volume was never
        // present here and must not trigger a burst for a nearly empty block.
        if (before.mask() == MicroGrid.FULL && cell.rubble()) return;
        long lost = removed(before, cell.geometry());
        if (lost != 0) sink.accept(cell, lost);
    }

    static long removed(CellSnapshot before, CellSnapshot after) {
        if (after.revision() <= before.revision() || after.mask() == 0) return 0;
        return before.mask() & ~after.mask();
    }
}
