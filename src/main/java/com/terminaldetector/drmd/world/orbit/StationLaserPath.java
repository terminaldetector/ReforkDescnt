package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.access.WorldAccess;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import net.minecraft.world.chunk.WorldChunk;

import java.util.function.Predicate;

/** Vanilla voxel traversal and collision shapes over confirmed cubic material. Every shape callback shares this guarded view. */
final class StationLaserPath implements BlockView {
    record Segment(Vec3d end, BlockHitResult terrain, boolean clipped) {}
    private static final class MissingVolume extends RuntimeException {
        private MissingVolume() { super(null, null, false, false); }
    }
    private static final MissingVolume MISSING = new MissingVolume();
    private final ServerWorld world;
    private final Predicate<D6ChunkPos> available;
    private int cx = Integer.MIN_VALUE, cy, cz;
    private WorldChunk column;
    private boolean missing;

    StationLaserPath(ServerWorld world) { this(world, WorldAccess.of(world)::isVolumeAvailable); }
    StationLaserPath(ServerWorld world, Predicate<D6ChunkPos> available) { this.world = world; this.available = available; }

    /** The caller owns a single synchronous trace. Reuse its last FULL cube while traversing its cells. */
    private WorldChunk column(BlockPos pos) {
        int x = pos.getX() >> 4, y = pos.getY() >> 4, z = pos.getZ() >> 4;
        if (cx != x || cy != y || cz != z) {
            cx = x; cy = y; cz = z;
            column = available.test(new D6ChunkPos(x, y, z)) ? CubicAvailability.loadedColumn(world, x, z) : null;
        }
        if (column == null) {
            missing = true;
            throw MISSING;
        }
        return column;
    }

    @Override public int getHeight() { return world.getHeight(); }
    @Override public int getBottomY() { return world.getBottomY(); }
    @Override public BlockState getBlockState(BlockPos pos) { return column(pos).getBlockState(pos); }
    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    @Override public BlockEntity getBlockEntity(BlockPos pos) {
        return column(pos).getBlockEntity(pos, WorldChunk.CreationType.IMMEDIATE);
    }

    Segment segment(Vec3d start, Vec3d end) {
        return BlockView.raycast(start, end, this, (view, pos) -> {
            view.missing = false;
            try {
                var state = view.getBlockState(pos);
                if (state.isOf(Blocks.AIR) || state.isOf(Blocks.CAVE_AIR) || state.isOf(Blocks.VOID_AIR)) return null;
                var shape = state.getCollisionShape(view, pos, ShapeContext.absent());
                var hit = view.raycastBlock(start, end, pos, shape, state);
                if (view.missing) throw MISSING; // A third-party shape may catch a failed neighbour query.
                return hit == null ? null : new Segment(hit.getPos(), hit.withBlockPos(pos.toImmutable()), false);
            } catch (MissingVolume | ClassCastException unavailable) {
                // A custom shape requiring an actual World also cannot authorize hits through its cell.
                double enter = Math.max(entry(start.x, end.x, pos.getX()), Math.max(entry(start.y, end.y, pos.getY()), entry(start.z, end.z, pos.getZ())));
                return new Segment(start.lerp(end, MathHelper.clamp(enter - 1e-8, 0, 1)), null, true);
            }
        }, ignored -> new Segment(end, null, false));
    }

    private static double entry(double start, double end, int cell) {
        double delta = end - start;
        if (delta == 0) return 0;
        return ((delta > 0 ? cell : cell + 1) - start) / delta;
    }
}
