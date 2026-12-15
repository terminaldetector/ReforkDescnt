package com.terminaldetector.drmd.world.portal.gun;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.access.ServerBlockEdits;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.geometry.BoundedHybridShape;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock;
import com.terminaldetector.drmd.forge.event.player.PlayerBlockBreakEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FlowerBlock;
import net.minecraft.block.PlantBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.TallFlowerBlock;
import net.minecraft.block.TallPlantBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A loaded-only plan for the same cardinal panel geometry used by traversal and the renderer. */
public final class PortalPlacementPolicy {
    private static final TagKey<Block> PLANTS = TagKey.of(RegistryKeys.BLOCK, Identifier.of("drmd", "portal_clearable_plants"));
    private static final int APERTURE_CELL_SPAN = MathHelper.ceil(PortalPanelBlock.HALF_SPAN * 2) + 1;
    public static final int MAX_EDITS = 3 + 2 * APERTURE_CELL_SPAN * APERTURE_CELL_SPAN;
    private static final double FACE_DEPTH = 1.0 / 1024;
    private static final double HYBRID_BACKING_TOLERANCE = 3 * BoundedHybridShape.PITCH;
    private static final ServerBlockEdits.Cell AIR = new ServerBlockEdits.Cell(Blocks.AIR.getDefaultState(), null);

    enum Failure { NO_SURFACE, UNLOADED, PROTECTED, FLUID, OBSTRUCTED, UNSUPPORTED_SURFACE }
    record Plan(BlockPos anchor, Direction facing, ServerBlockEdits.Cell expected, List<ServerBlockEdits.Edit> clearing,
                Map<BlockPos, BlockState> aperture) {}
    record Assessment(Plan plan, Failure failure) {
        static Assessment rejected(Failure failure) { return new Assessment(null, failure); }
    }

    private PortalPlacementPolicy() {}

    public static boolean allowed(ServerPlayerEntity player, BlockPos pos) {
        var world = player.getServerWorld();
        return world.getServer().isOnThread() && player.isAlive() && !player.isSpectator()
                && player.getAbilities().allowModifyWorld && !world.isOutOfHeightLimit(pos)
                && world.getWorldBorder().contains(pos) && world.canPlayerModifyAt(player, pos);
    }

    public static boolean canClearPlant(BlockState state) {
        return state.isIn(PLANTS) && state.getBlock() instanceof PlantBlock
                && !state.hasBlockEntity() && state.getFluidState().isEmpty()
                // Vanilla flowers are breakable decoration with empty collision, but lack the replaceable flag.
                && (state.isReplaceable() || state.getBlock() instanceof FlowerBlock || state.getBlock() instanceof TallFlowerBlock);
    }

    static Assessment assess(ServerPlayerEntity player, BlockHitResult hit, BlockPos ignoredPanel) {
        if (hit == null || hit.getType() == HitResult.Type.MISS) return Assessment.rejected(Failure.NO_SURFACE);
        ServerWorld world = player.getServerWorld();
        WorldAccess access = WorldAccess.of(world);
        Direction facing = hit.getSide();
        BlockPos back = hit.getBlockPos();
        if (!allowed(player, back)) return Assessment.rejected(Failure.PROTECTED);
        var hitState = access.readIfLoaded(back);
        if (hitState.isEmpty()) return Assessment.rejected(Failure.UNLOADED);
        if (canClearPlant(hitState.get())) {
            // An outline or a modded plant collider can receive the hit before the ground.
            facing = Direction.UP;
            back = plantBase(back, hitState.get()).down();
        }
        Assessment result = assessAt(player, access, back, facing, ignoredPanel);
        // At eye height a four-block opening often clips the floor by half a block.
        // Slide along the same wall only if the obstruction is at its bottom edge.
        if (result.failure() == Failure.OBSTRUCTED && facing.getAxis().isHorizontal()) {
            for (int lift = 1; lift <= 2; lift++) {
                BlockPos low = back.offset(facing).up(lift).down(3);
                var floor = access.readIfLoaded(low);
                if (floor.isEmpty() || floor.get().isAir() || floor.get().hasBlockEntity()
                        || !floor.get().getFluidState().isEmpty()) break;
                var raised = assessAt(player, access, back.up(lift), facing, ignoredPanel);
                if (raised.failure() == null) return raised;
                if (raised.failure() != Failure.OBSTRUCTED) break;
            }
        }
        return result;
    }

    private static Assessment assessAt(ServerPlayerEntity player, WorldAccess access, BlockPos back,
                                       Direction facing, BlockPos ignoredPanel) {
        ServerWorld world = player.getServerWorld();
        BlockPos anchor = back.offset(facing);
        Box panel = PortalPanelBlock.panelBox(anchor, facing);
        var plants = new LinkedHashMap<BlockPos, ServerBlockEdits.Cell>();
        var aperture = new LinkedHashMap<BlockPos, BlockState>();
        for (BlockPos cursor : cells(panel)) {
            BlockPos front = cursor.toImmutable();
            BlockPos support = front.offset(facing.getOpposite());
            if (!allowed(player, front) || !allowed(player, support)) return Assessment.rejected(Failure.PROTECTED);
            if (!WorldEditSafety.neighbourhoodLoaded(world, front) || !WorldEditSafety.neighbourhoodLoaded(world, support))
                return Assessment.rejected(Failure.UNLOADED);
            var frontState = access.readIfLoaded(front);
            var supportState = access.readIfLoaded(support);
            if (frontState.isEmpty() || supportState.isEmpty()) return Assessment.rejected(Failure.UNLOADED);
            BlockState opening = frontState.get();
            BlockState backing = supportState.get();
            aperture.put(front, opening);
            aperture.put(support, backing);
            if (!opening.getFluidState().isEmpty() || !backing.getFluidState().isEmpty()) return Assessment.rejected(Failure.FLUID);
            if (!opening.isAir() && !front.equals(ignoredPanel)) {
                Failure plantFailure = collectPlant(player, access, front, opening, plants);
                if (plantFailure != null) return Assessment.rejected(plantFailure);
            }
            // The magnetic centre needs a real face. Unsupported air around it is
            // harmless, but never cut through a protruding collider or a container.
            if (!front.equals(anchor) && backing.isAir()) continue;
            if (!supports(world, support, backing, facing, panel)) return Assessment.rejected(Failure.UNSUPPORTED_SURFACE);
        }
        Failure overlap = panelConflict(world, access, panel, ignoredPanel);
        if (overlap != null) return Assessment.rejected(overlap);
        var expected = access.snapshotIfLoaded(anchor);
        if (expected.isEmpty()) return Assessment.rejected(Failure.UNLOADED);
        List<ServerBlockEdits.Edit> clearing = new ArrayList<>(plants.size());
        for (var plant : plants.entrySet()) {
            // The anchor itself is replaced directly by the panel in the same batch.
            if (!plant.getKey().equals(anchor)) clearing.add(new ServerBlockEdits.Edit(plant.getKey(), plant.getValue(), AIR));
        }
        return new Assessment(new Plan(anchor, facing, expected.get(), List.copyOf(clearing), Map.copyOf(aperture)), null);
    }

    private static Failure collectPlant(ServerPlayerEntity player, WorldAccess access, BlockPos pos, BlockState state,
                                        Map<BlockPos, ServerBlockEdits.Cell> plants) {
        if (plants.containsKey(pos)) return null;
        if (!canClearPlant(state)) return Failure.OBSTRUCTED;
        if (state.getBlock() instanceof TallPlantBlock) {
            boolean lower = state.get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER;
            BlockPos mate = lower ? pos.up() : pos.down();
            if (!allowed(player, mate)) return Failure.PROTECTED;
            if (!WorldEditSafety.neighbourhoodLoaded(player.getServerWorld(), mate)) return Failure.UNLOADED;
            var other = access.readIfLoaded(mate);
            if (other.isEmpty()) return Failure.UNLOADED;
            if (!other.get().getFluidState().isEmpty()) return Failure.FLUID;
            if (!other.get().isOf(state.getBlock()) || !canClearPlant(other.get())
                    || other.get().get(Properties.DOUBLE_BLOCK_HALF) == state.get(Properties.DOUBLE_BLOCK_HALF)) return Failure.OBSTRUCTED;
            plants.put(mate, new ServerBlockEdits.Cell(other.get(), null));
        }
        plants.put(pos, new ServerBlockEdits.Cell(state, null));
        return null;
    }

    public static boolean canRemovePlant(ServerPlayerEntity player, BlockPos pos, BlockState state) {
        return PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(player.getServerWorld(), player, pos, state, null);
    }

    private static BlockPos plantBase(BlockPos pos, BlockState state) {
        return state.getBlock() instanceof TallPlantBlock && state.get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER
                ? pos.down() : pos;
    }

    public static boolean supports(ServerWorld world, BlockPos pos, BlockState state, Direction face, Box panel) {
        if (state.getHardness(world, pos) < 0) return false;
        // A carved backing keeps material and geometry in place. Containers and unknown
        // block-entity metadata cannot certify a stable face.
        if (state.hasBlockEntity() && !(state.isOf(ModWorldBlocks.CARVED)
                && world.getBlockEntity(pos) instanceof CarvedBlockEntity carved && !carved.thermalReadOnly()
                && !carved.source().hasBlockEntity() && carved.source().getHardness(world, pos) >= 0)) return false;
        var shape = state.getCollisionShape(world, pos, ShapeContext.absent());
        if (shape == VoxelShapes.fullCube()) return true;
        if (shape.isEmpty()) return false;
        // Clip the required backing to the actual overlap, including half-width edge cells.
        Box patch = panel.offset(-pos.getX(), -pos.getY(), -pos.getZ());
        double x0 = Math.max(0, patch.minX), y0 = Math.max(0, patch.minY), z0 = Math.max(0, patch.minZ);
        double x1 = Math.min(1, patch.maxX), y1 = Math.min(1, patch.maxY), z1 = Math.min(1, patch.maxZ);
        boolean positive = face.getDirection() == Direction.AxisDirection.POSITIVE;
        if (shape instanceof BoundedHybridShape) {
            // The collider's two tangential coordinates follow cyclic axis order.
            return switch (face.getAxis()) {
                case X -> coversHybridFace(shape, face, y0, z0, y1, z1);
                case Y -> coversHybridFace(shape, face, z0, x0, z1, x1);
                case Z -> coversHybridFace(shape, face, x0, y0, x1, y1);
            };
        }
        double low = positive ? 1 - FACE_DEPTH : 0;
        double high = positive ? 1 : FACE_DEPTH;
        return switch (face.getAxis()) {
            case X -> covers(shape, patch, VoxelShapes.cuboid(low, y0, z0, high, y1, z1));
            case Y -> covers(shape, patch, VoxelShapes.cuboid(x0, low, z0, x1, high, z1));
            case Z -> covers(shape, patch, VoxelShapes.cuboid(x0, y0, low, x1, y1, high));
        };
    }

    private static boolean covers(VoxelShape shape, Box patch, VoxelShape backing) {
        return !VoxelShapes.matchesAnywhere(backing, shape, BooleanBiFunction.ONLY_FIRST)
                && !VoxelShapes.matchesAnywhere(VoxelShapes.cuboid(patch), shape, BooleanBiFunction.AND);
    }

    private static boolean coversHybridFace(VoxelShape shape, Direction face, double u0, double v0, double u1, double v1) {
        // Rounded edges can move a few collider cells from the nominal backing plane. Every
        // column under the clipped footprint must still have support close to that plane.

        Direction.Axis axis = face.getAxis();
        boolean positive = face.getDirection() == Direction.AxisDirection.POSITIVE;
        double nominal = positive ? 1 : 0;
        double pitch = BoundedHybridShape.PITCH;
        for (double u = u0 + pitch / 2; u < u1; u += pitch) {
            for (double v = v0 + pitch / 2; v < v1; v += pitch) {
                double surface = positive ? shape.getEndingCoord(axis, u, v) : shape.getStartingCoord(axis, u, v);
                if (Math.abs(surface - nominal) > HYBRID_BACKING_TOLERANCE) return false;
            }
        }
        return true;
    }

    private static Failure panelConflict(ServerWorld world, WorldAccess access, Box panel, BlockPos ignoredPanel) {
        // Any intersecting panel's anchor is inside this bounded search, including legacy panels
        // and panels whose anchors lie beyond the partially covered opening cells.
        for (BlockPos pos : cells(panel.expand(PortalPanelBlock.HALF_SPAN - .5))) {
            if (pos.equals(ignoredPanel) || world.isOutOfHeightLimit(pos)) continue;
            var state = access.readIfLoaded(pos);
            if (state.isEmpty()) return Failure.UNLOADED;
            if (state.get().isOf(ModWorldBlocks.PORTAL_PANEL)
                    && panel.intersects(PortalPanelBlock.panelBox(pos, state.get().get(PortalPanelBlock.FACING)))) return Failure.OBSTRUCTED;
        }
        return null;
    }

    private static Iterable<BlockPos> cells(Box box) {
        return BlockPos.iterate(MathHelper.floor(box.minX), MathHelper.floor(box.minY), MathHelper.floor(box.minZ),
                MathHelper.ceil(box.maxX) - 1, MathHelper.ceil(box.maxY) - 1, MathHelper.ceil(box.maxZ) - 1);
    }
}
