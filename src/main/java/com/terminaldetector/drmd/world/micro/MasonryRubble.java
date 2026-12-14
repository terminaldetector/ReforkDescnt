package com.terminaldetector.drmd.world.micro;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.RubblePile;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.DrmdServerConfig;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.geometry.RigidTerrainBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** Converts the removed fraction of a committed construction edit into loose material.
 * A refused admission leaves cosmetic dust only. Never issue a second block drop. */
final class MasonryRubble {
    private MasonryRubble() {}

    private static final Map<ServerWorld,Budget> BUDGETS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Direction[] FACES = Direction.values();

    private static final class Budget {
        final Set<UUID> live = new HashSet<>();
        long tick = Long.MIN_VALUE;
        int attempts;

        boolean claim(ServerWorld world) {
            if (tick != world.getTime()) {
                tick = world.getTime();
                attempts = 0;
                live.removeIf(id -> BodySpatialIndex.find(world,id).isEmpty());
            }
            // Charge probes too, so a buried explosion cannot scan every face of every block.
            if (attempts >= Math.min(4,DrmdServerConfig.rubbleBudget) || live.size() >= 32) return false;
            attempts++;
            return true;
        }
    }

    static boolean eligible(BlockState state, CarvedBlockEntity carved) {
        if (carved != null) return carved.transferableRigid() && !carved.rubble();
        return state.getBlock() instanceof RigidTerrainBlock || CarvedBlock.constructionMaterial(state);
    }

    static boolean rock(BlockState source, CarvedBlockEntity cell) {
        return CarvedBlock.rigidMaterial(source)
                && com.terminaldetector.drmd.world.geometry.NaturalGeometry.applies(source)
                && (cell == null || cell.organic() && cell.thermal() == null && !cell.thermalReadOnly());
    }

    static BlockState brokenRock(BlockState source) {
        return source.isOf(Blocks.STONE) ? Blocks.COBBLESTONE.getDefaultState() : source;
    }

    static void release(ServerWorld world, BlockPos pos, BlockState source, long removed, Vec3d impact) {
        if (removed == 0 || world.restoringBlockSnapshots || !world.getServer().isOnThread()
                || !world.getGameRules().getBoolean(GameRules.DO_TILE_DROPS)
                || !PhysicsProfileState.expanded(world) || !CarvedBlock.rigidMaterial(source)
                || !BlockBodyEntity.supports(source) || !WorldEditSafety.permitsNaturalDebris(world,pos)) return;
        var budget = BUDGETS.computeIfAbsent(world, ignored -> new Budget());
        int remaining = Long.bitCount(removed);
        BlockPos previous = null;
        while (remaining > 0 && budget.claim(world)) {
            var at = opening(world,pos,impact,previous);
            if (at == null) return;
            int volume = Math.min(remaining,RubblePile.MAX_FRAGMENT);
            long mask = RubblePile.combine(0,(1L << volume) - 1);
            var cell = new BlockBodyEntity.Cell(BlockPos.ORIGIN,source,new CellSnapshot(mask,0,0));
            Vec3d outward = Vec3d.of(at.subtract(pos)).multiply(.045);
            BlockBodyEntity body;
            try {
                body = BlockBodyEntity.createLocal(world,List.of(cell),Vec3d.of(at),Quat.IDENTITY,
                        outward.add(0,.055,0),Vec3d.ZERO);
            } catch (IllegalStateException rejected) {
                // A Forge entity-join listener can refuse this optional spawn.
                return;
            }
            body.setPhysicsGravity(true);
            body.addCommandTag(RubbleRecovery.MOVING_TAG);
            budget.live.add(body.getUuid());
            previous = at;
            remaining -= volume;
        }
    }

    private static BlockPos opening(ServerWorld world, BlockPos pos, Vec3d impact, BlockPos previous) {
        if (free(world,pos,previous)) return pos;
        var delta = impact.subtract(Vec3d.ofCenter(pos));
        var face = Direction.getFacing(delta.x,delta.y,delta.z);
        var preferred = pos.offset(face);
        if (free(world,preferred,previous)) return preferred;
        for (var other : FACES) {
            if (other == face) continue;
            var at = pos.offset(other);
            if (free(world,at,previous)) return at;
        }
        return null;
    }

    private static boolean free(ServerWorld world, BlockPos at, BlockPos previous) {
        if (at.equals(previous) || !WorldEditSafety.mayChange(world,at,null)
                || !WorldEditSafety.permitsNaturalDebris(world,at) || !world.getBlockState(at).isAir()) return false;
        var box = new Box(at).contract(.01);
        if (world.getBlockCollisions(null,box).iterator().hasNext()
                || !world.getEntitiesByClass(LivingEntity.class,box,e -> e.isAlive() && !e.isSpectator()).isEmpty()) return false;
        // The broadphase radius of even a tiny shard overlaps adjacent cells.
        // Test real contours so a second chip can leave the same opening.
        var nearby = BodySpatialIndex.query(world,box);
        if (nearby.size() > 8) return false;
        var shape = OrientedBox.axisAligned(new BodyBounds(new Vec3(box.minX,box.minY,box.minZ),
                new Vec3(box.maxX,box.maxY,box.maxZ)));
        for (var body : nearby) {
            if (body.collisionQuery().contacts(shape,0).stream().anyMatch(hit -> hit.penetration()>1e-6))
                return false;
        }
        return true;
    }
}
