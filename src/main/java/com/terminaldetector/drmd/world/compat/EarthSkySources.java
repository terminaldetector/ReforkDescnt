package com.terminaldetector.drmd.world.compat;

import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.ChunkSkyLight;

/** A transient source map for the atmosphere below the first orbital layer.
 * Never edits the persistent heightmap, which can include the Moon at the same X/Z. */
public final class EarthSkySources extends ChunkSkyLight {
    public static final int FLOOR = -64;
    public static final int CEILING = 2048;
    private static final HeightLimitView BAND = HeightLimitView.create(FLOOR, CEILING - FLOOR);
    private final Chunk column;
    private final int[] heights = new int[256];
    private final int top;

    public EarthSkySources(Chunk column) {
        super(BAND);
        this.column = column;
        this.top = highestSection(column);
    }

    private static int highestSection(Chunk column) {
        var sections = column.getSectionArray();
        for (int i = column.getSectionIndex(CEILING - 1); i >= column.getSectionIndex(FLOOR); i--) {
            if (sections[i] != null && !sections[i].isEmpty()) return i;
        }
        return -1;
    }

    @Override public int get(int x, int z) {
        int i = z * 16 + x;
        if (heights[i] == 0) heights[i] = source(column, top, x, z) - FLOOR + 1;
        return heights[i] + FLOOR - 1;
    }

    public static int source(Chunk chunk, int x, int z) {
        return source(chunk, highestSection(chunk), x, z);
    }

    private static int source(Chunk chunk, int top, int x, int z) {
        var above = Blocks.AIR.getDefaultState();
        var pos = new BlockPos.Mutable(chunk.getPos().getStartX() + x, 0, chunk.getPos().getStartZ() + z);
        var previous = new BlockPos.Mutable();
        int bottom = chunk.getSectionIndex(FLOOR);
        for (int i = top; i >= bottom; i--) {
            var section = chunk.getSectionArray()[i];
            boolean empty = section == null || section.isEmpty();
            if (empty && above.isAir()) continue;
            for (int j = 15; j >= 0; j--) {
                var state = empty ? Blocks.AIR.getDefaultState() : section.getBlockState(x, j, z);
                if (state.isAir() && above.isAir()) continue;
                int y = (chunk.sectionIndexToCoord(i) << 4) + j;
                pos.setY(y);
                previous.set(pos).move(Direction.UP);
                if (state.getOpacity(chunk, pos) > 0 || VoxelShapes.unionCoversFullCube(
                        ChunkLightProvider.getOpaqueShape(chunk, previous, above, Direction.DOWN),
                        ChunkLightProvider.getOpaqueShape(chunk, pos, state, Direction.UP))) return y + 1;
                above = state;
            }
        }
        // No resident terrain. Do not seed an unloaded crust or extend sky through the core.
        return 112;
    }
}
