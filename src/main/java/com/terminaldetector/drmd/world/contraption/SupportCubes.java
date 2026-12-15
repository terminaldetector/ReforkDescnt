package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.lang.ref.WeakReference;
import java.util.HashMap;

/** A support proof may cross ticks. Never keep a chunk alive, and don't
 * mistake newly admitted native cubes for the versions already visited. */
final class SupportCubes {
    private final HashMap<D6ChunkPos,WeakReference<ChunkSection>> owners = new HashMap<>();

    /** Scoped to one synchronous, read-only traversal slice. In particular
     * publish/assembly callbacks cannot run between uses of a cached column. */
    static final class Slice {
        private final HashMap<D6ChunkPos,WorldChunk> columns = new HashMap<>();
        private final HashMap<D6ChunkPos,Integer> verifiedHalos = new HashMap<>();

        private WorldChunk full(ServerWorld world, D6ChunkPos cube) {
            var column = columns.get(cube);
            if (column == null && !columns.containsKey(cube)) {
                column = CubicAvailability.fullColumnAt(world, cube);
                columns.put(cube, column);
            }
            return column;
        }
        BlockState state(ServerWorld world, BlockPos point) {
            var cube = D6ChunkPos.ofBlock(point.getX(), point.getY(), point.getZ());
            var column = full(world, cube);
            if (column == null) return null;
            var section = column.getSection(world.getSectionIndex(point.getY()));
            return section == null ? null :
                    section.getBlockState(point.getX() & 15, point.getY() & 15, point.getZ() & 15);
        }

        // Interior cells of an excavation are frequently enqueued by several
        // neighbours. Reject air before allocating a whole search graph. A
        // missing cube is unknown and must still go through deferred retry.
        boolean air(ServerWorld world, BlockPos point) {
            if (world.isOutOfHeightLimit(point)) return true;
            var cube = D6ChunkPos.ofBlock(point.getX(), point.getY(), point.getZ());
            var column = full(world, cube);
            if (column == null) return false;
            var section = column.getSection(world.getSectionIndex(point.getY()));
            return section != null && (section.isEmpty() ||
                    section.getBlockState(point.getX() & 15, point.getY() & 15, point.getZ() & 15).isAir());
        }

        /** For natural debris with no actor, all points in the same cube
         * and boundary class require exactly the same adjacent cubes.
         * World border and height remain individual per-point checks. */
        boolean mayTransfer(ServerWorld world, BlockPos point) {
            if (world.isOutOfHeightLimit(point) || !world.getWorldBorder().contains(point)) return false;
            var cube = D6ChunkPos.ofBlock(point.getX(),point.getY(),point.getZ());
            int bit = 1 << haloClass(point);
            int verified = verifiedHalos.getOrDefault(cube,0);
            if ((verified & bit) != 0) return true;
            if (!WorldEditSafety.mayChange(world,point,null)) return false;
            verifiedHalos.put(cube,verified | bit);
            return true;
        }

        void reset() {
            columns.clear();
            verifiedHalos.clear();
        }
    }

    static int haloClass(BlockPos point) {
        return edge(point.getX()) + 3 * edge(point.getY()) + 9 * edge(point.getZ());
    }

    private static int edge(int coordinate) {
        return switch (coordinate & 15) {
            case 0 -> 1;
            case 15 -> 2;
            default -> 0;
        };
    }

    BlockState sample(ServerWorld world, Slice slice, BlockPos point) {
        var cube = D6ChunkPos.ofBlock(point.getX(), point.getY(), point.getZ());
        var column = slice.full(world,cube);
        if (column == null) return null;
        var section = column.getSection(world.getSectionIndex(point.getY()));
        if (section == null) return null;
        var observed = owners.get(cube);
        if (observed == null) owners.put(cube, new WeakReference<>(section));
        else if (observed.get() != section) return null;
        return section.getBlockState(point.getX() & 15, point.getY() & 15, point.getZ() & 15);
    }

    boolean current(ServerWorld world) {
        for (var entry : owners.entrySet()) {
            var cube = entry.getKey();
            var section = entry.getValue().get();
            if (section == null) return false;
            var column = CubicAvailability.fullColumnAt(world,cube);
            if (column == null || column.getSection(world.getSectionIndex(cube.minBlockY())) != section)
                return false;
        }
        return true;
    }
}
