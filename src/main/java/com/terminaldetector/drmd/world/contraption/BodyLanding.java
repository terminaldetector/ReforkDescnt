package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlAARotation;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import com.terminaldetector.drmd.world.geometry.OrganicBlock;
import com.terminaldetector.drmd.world.store.SurfaceIngest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;

/** A grid landing changes ownership of every cell, including the holes in it. */
final class BodyLanding {
    private BodyLanding() {}

    private record Grid(ImmPtlAARotation turn, BlockPos origin) {
        static Grid nearest(BlockBodyEntity body) {
            var pose = body.rotation();
            var turn = Arrays.stream(ImmPtlAARotation.values()).max(Comparator.comparingDouble(r -> {
                var q = r.quaternion;
                return Math.abs(q.x()*pose.x()+q.y()*pose.y()+q.z()*pose.z()+q.w()*pose.w());
            })).orElseThrow();
            var pivot = body.massPosition().minus(turn.quaternion.rotate(body.localCentre().minus(new Vec3(.5,.5,.5))));
            return new Grid(turn, BlockPos.ofFloored(pivot.x(), pivot.y(), pivot.z()));
        }

        Destination destination(BlockBodyEntity.Cell cell) {
            var pos = origin.add(turn.transform(cell.pos()));
            if (cell.cut() == null) return new Destination(pos, cell.state(), null);
            return new Destination(pos, ModWorldBlocks.CARVED.getDefaultState(), rotate(cell.cut(), turn));
        }
    }

    // A signed permutation maps each quarter-cell centre to another centre exactly.
    // Cache its one-bit images so a large landing does not allocate per microvoxel.
    private static final long[][] ROTATIONS = rotations();
    private static long[][] rotations() {
        var turns = ImmPtlAARotation.values();
        var result = new long[turns.length][64];
        for (var turn : turns) {
            for (int i=0; i<64; i++) {
                var p = turn.transform(new BlockPos(2*(i&3)-3, 2*(i>>4)-3, 2*((i>>2)&3)-3));
                result[turn.ordinal()][i] = 1L << MicroGrid.index((p.getX()+3)/2, (p.getY()+3)/2, (p.getZ()+3)/2);
            }
        }
        return result;
    }

    static CellSnapshot rotate(CellSnapshot cut, ImmPtlAARotation turn) {
        if (turn == ImmPtlAARotation.IDENTITY) return cut;
        long[] bits = ROTATIONS[turn.ordinal()];
        long mask = 0;
        for (long left = cut.mask(); left != 0; left &= left-1) mask |= bits[Long.numberOfTrailingZeros(left)];
        return new CellSnapshot(mask, cut.revision(), cut.lastOperation());
    }

    private record Destination(BlockPos pos, BlockState state, CellSnapshot cut) {
        boolean write(ServerWorld world) {
            return cut == null ? world.setBlockState(pos, state, Block.FORCE_STATE)
                    : CarvedBlock.restoreRigid(world, pos, cut);
        }

        boolean matches(ServerWorld world, WorldAccess access) {
            if (access.readIfLoaded(pos).filter(state::equals).isEmpty()) return false;
            return cut == null || world.getBlockEntity(pos) instanceof CarvedBlockEntity piece
                    && BlockBodyEntity.supportsCarved(piece) && cut.equals(piece.geometry());
        }
    }

    /** Extra rules for an empty-hand placement. Ordinary release always keeps the moving actor. */
    static boolean maySetDown(ServerPlayerEntity player, BlockBodyEntity body) {
        if (body.cells().size() != 1 || body.cells().getFirst().cut() == null) return false;
        var target = Grid.nearest(body).destination(body.cells().getFirst());
        var world = player.getServerWorld();
        var pos = target.pos();
        double reach = Math.min(6, player.getBlockInteractionRange());
        if (player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos)) > reach*reach
                || !WorldEditSafety.mayChange(world, pos, player)
                || !world.getBlockState(pos).isAir()
                || !BodySpatialIndex.otherEntities(world, body, new Box(pos).contract(1e-6),
                        entity -> entity.isAlive() && !entity.isSpectator()).isEmpty()) return false;

        // Do not create a floating anchor even when the snapped cell is above solid terrain.
        // Both pieces must meet at the same part of the horizontal boundary.
        var below = pos.down();
        if (world.isOutOfHeightLimit(below) || !WorldEditSafety.neighbourhoodLoaded(world, below)) return false;
        var substrate = world.getBlockState(below);
        if (substrate.isAir()) return false;
        // An exposed terrain edge is rounded down. Snapping a rigid neighbour pins its
        // shared vertices. Evaluate that joint just as the support graph will after placement.
        if (substrate.getBlock() instanceof OrganicBlock || NaturalGeometry.usesLiveShape(substrate, world)
                && !substrate.isIn(net.minecraft.registry.tag.BlockTags.LOGS)
                && !substrate.isIn(net.minecraft.registry.tag.BlockTags.LEAVES)) {
            return new BlastStructuralCollapse.Contacts().touching(Blocks.STONE.getDefaultState(),
                    target.cut(), substrate, null, 0, -1, 0);
        }
        var support = substrate.getCollisionShape(world, below);
        for (var box : support.getBoundingBoxes()) {
            if (Math.abs(box.maxY - 1) > 1e-6) continue;
            for (int x=0; x<4; x++) for (int z=0; z<4; z++)
                if (MicroGrid.get(target.cut.mask(), x, 0, z) && box.minX < (x+1)*.25 && box.maxX > x*.25
                        && box.minZ < (z+1)*.25 && box.maxZ > z*.25) return true;
        }
        return false;
    }


    /** Called only while BlockBodyEntity holds its material transfer guard. */
    static void land(BlockBodyEntity body, ServerWorld world) {
        var access = WorldAccess.of(world);
        var grid = Grid.nearest(body);
        var targets = new ArrayList<Destination>(body.cells().size());
        for (var cell : body.cells()) {
            var target = grid.destination(cell);
            var p = target.pos();
            if (world.isOutOfHeightLimit(p) || !world.getWorldBorder().contains(p)
                    || access.readIfLoaded(p).filter(BlockState::isAir).isEmpty())
                throw new IllegalArgumentException("Landing obstructed at " + p);
            targets.add(target);
        }

        int attempted = 0;
        try {
            for (var target : targets) {
                var p = target.pos();
                if (body.isRemoved() || access.readIfLoaded(p).filter(BlockState::isAir).isEmpty())
                    throw new IllegalStateException("Landing site changed at " + p);
                attempted++;
                if (!target.write(world)) throw new IllegalStateException("Landing failed at " + p);
            }
            if (body.isRemoved()) throw new IllegalStateException("Body removed during landing");
            for (var target : targets)
                if (!target.matches(world, access))
                    throw new IllegalStateException("Landing changed before publication at " + target.pos());
        } catch (RuntimeException failure) {
            // Never clear a replacement placed by a machine during a landing callback.
            for (int i=attempted-1; i>=0; i--) {
                var target = targets.get(i);
                var p = target.pos();
                try {
                    if (access.readIfLoaded(p).filter(BlockState::isAir).isPresent()) continue;
                    if (!target.matches(world, access)
                            || !world.setBlockState(p, Blocks.AIR.getDefaultState(), Block.FORCE_STATE)
                            || access.readIfLoaded(p).filter(BlockState::isAir).isEmpty())
                        failure.addSuppressed(new IllegalStateException("Landing rollback blocked at " + p));
                } catch (RuntimeException rollback) {
                    failure.addSuppressed(rollback);
                }
            }
            throw failure;
        }
        body.discard();
        for (var target : targets) {
            var p = target.pos();
            world.updateListeners(p, Blocks.AIR.getDefaultState(), target.state(), Block.NOTIFY_ALL);
            world.updateNeighbors(p, target.state().getBlock());
            world.getChunkManager().markForUpdate(p);
            SurfaceIngest.onGroundChanged(world, p);
        }
    }
}
