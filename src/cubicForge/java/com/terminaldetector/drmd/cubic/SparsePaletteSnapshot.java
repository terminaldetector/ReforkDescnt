package com.terminaldetector.drmd.cubic;

import dev.fallingcloud.bettercubicchunks.chunk.CubicColumnState;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.util.AbstractList;
import java.util.Objects;
import java.util.RandomAccess;

/** Immutable render-worker input. The BCC missing-data mask still handles unknown cubes. */
public final class SparsePaletteSnapshot extends AbstractList<PalettedContainer<BlockState>> implements RandomAccess {
    private final int size;
    private final Int2ObjectOpenHashMap<PalettedContainer<BlockState>> palettes;

    public SparsePaletteSnapshot(LevelChunkSection[] sections, CubicColumnState column) {
        size = sections.length;
        var present = column.materializedSections();
        // Only use live indices on the calling thread. A later unload must not affect this snapshot.
        palettes = new Int2ObjectOpenHashMap<>(Math.min(64, present.cardinality()));
        for (int i = present.nextSetBit(0); i >= 0 && i < size; i = present.nextSetBit(i + 1)) {
            var section = sections[i];
            if (!section.hasOnlyAir()) palettes.put(i, section.getStates().copy());
        }
    }

    @Override public int size() { return size; }
    @Override public PalettedContainer<BlockState> get(int index) {
        return palettes.get(Objects.checkIndex(index, size));
    }
}
