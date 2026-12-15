package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.forge.event.player.PlayerBlockBreakEvents;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.EditRequest;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BodyBlockInteraction;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.level.WorldModeAuthority;
import com.terminaldetector.drmd.world.micro.BlockDamage;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;

/** Bounded operator editing. Plan the whole stroke against one unmodified
 * surface so the iteration order cannot push its edge through the next block. */
final class TerrainSculpt {
    private TerrainSculpt() {}

    private record Change(BlockPos pos, BlockState state, CarvedBlockEntity owner,
                          CellSnapshot before, long selected) {}

    private static Vec3d aim(ServerPlayerEntity player) {
        var pilot = DescentPlayerData.get(player);
        var direction = pilot.isEnabled() && pilot.hasShipAttitude()
                ? pilot.shipForward(player) : BodyBlockInteraction.viewDirection(player);
        var hit = BodyBlockInteraction.sight(player, player.getEyePos(), direction, 12,
                body -> new BodyBlockInteraction.BodyPose(body.massPosition(), body.rotation()), true).terrain();
        return hit == null ? null : hit.getPos();
    }

    static int apply(ServerCommandSource command, boolean restore, double radius, Vec3d centre) {
        var world = command.getWorld();
        var actor = command.getEntity();
        if (!CubicAvailability.onWorldThread(world) || WorldModeAuthority.isVanilla(world)) {
            command.sendError(Text.translatable("command.drmd.sculpt.none"));
            return 0;
        }
        if (centre == null && actor instanceof ServerPlayerEntity player && player.getWorld() == world)
            centre = aim(player);
        if (centre == null || !Double.isFinite(centre.lengthSquared()) || Math.abs(centre.x) > 30_000_000
                || Math.abs(centre.z) > 30_000_000 || centre.y < world.getBottomY() || centre.y > world.getTopY()
                || !(radius >= SculptBrush.MIN_RADIUS && radius <= SculptBrush.MAX_RADIUS)) {
            command.sendError(Text.translatable("command.drmd.sculpt.no_target"));
            return 0;
        }
        // At maximum radius this visits at most 5³ blocks, regardless of world height.
        double reach = radius - HybridCellRaster.MIN;
        var changes = new ArrayList<Change>();
        var access = WorldAccess.of(world);
        for (var cursor : BlockPos.iterate(BlockPos.ofFloored(centre.add(-reach,-reach,-reach)),
                BlockPos.ofFloored(centre.add(reach,reach,reach)))) {
            var brush = new SculptBrush(centre.x-cursor.getX(), centre.y-cursor.getY(), centre.z-cursor.getZ(), radius);
            if (!brush.reachesBlock() || !WorldEditSafety.mayChange(world, cursor, actor)) continue;
            var state = access.readIfLoaded(cursor).orElse(null);
            if (state == null || !state.getFluidState().isEmpty()) continue;
            var pos = cursor.toImmutable();
            CarvedBlockEntity owner = null;
            HybridTerrain.Data data;
            if (state.getBlock() instanceof CarvedBlock) {
                if (!(world.getBlockEntity(pos) instanceof CarvedBlockEntity cut) || cut.isRemoved()
                        || !cut.naturalSurface() || cut.authoredRigid() || cut.thermalReadOnly() || cut.thermal()!=null)
                    continue;
                owner = cut;
                data = cut.getRenderData();
            } else {
                if (restore || !(state.getBlock() instanceof OrganicBlock || NaturalGeometry.applies(state))) continue;
                data = new HybridTerrain.Data(OrganicMaterials.materialSource(state), MicroGrid.FULL, true);
            }
            var source = data.source();
            if (!source.isIn(SurfaceMaterials.SCULPTABLE) || !source.getFluidState().isEmpty()
                    || HybridOwnership.dynamic(source) || !NaturalGeometry.applies(source)
                    || !BlockDamage.isDamageable(world, pos, state)) continue;
            var patch = HybridTerrain.snapshot(world, pos, data);
            if (!patch.at(0,0,0).sculptable()) continue;
            long selected = brush.selection(new HybridMesh(patch), restore);
            if (selected != 0)
                changes.add(new Change(pos, state, owner, owner == null ? null : owner.geometry(), selected));
        }
        int cells = 0, blocks = 0;
        for (var change : changes) {
            if (!commit(world, actor, change, restore)) continue;
            world.getChunkManager().getLightingProvider().checkBlock(change.pos);
            cells += Long.bitCount(change.selected);
            blocks++;
        }
        if (blocks == 0) {
            command.sendError(Text.translatable("command.drmd.sculpt.none"));
        } else {
            var message = Text.translatable(restore ? "command.drmd.sculpt.restore" : "command.drmd.sculpt.cut",
                    cells, blocks);
            command.sendFeedback(() -> message, true);
        }
        return blocks;
    }

    private static boolean current(ServerWorld world, Entity actor, Change change) {
        return WorldEditSafety.mayChange(world, change.pos, actor)
                && WorldAccess.of(world).readIfLoaded(change.pos).orElse(null) == change.state
                && (change.owner == null || world.getBlockEntity(change.pos) == change.owner
                && !change.owner.isRemoved() && change.owner.geometry() == change.before);
    }

    private static boolean commit(ServerWorld world, Entity actor, Change change, boolean restore) {
        if (!current(world, actor, change)) return false;
        var pos = change.pos;
        var owner = change.owner;
        // A protection hook can veto the edit, or replace the target while inspecting it.
        if (actor instanceof ServerPlayerEntity player &&
                (!PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(world, player, pos, change.state, owner)
                 || !current(world, actor, change))) return false;
        var before = change.before;
        if (!restore && change.selected == (owner == null ? MicroGrid.FULL : before.mask()))
            return world.breakBlock(pos, false, actor);
        if (owner == null) {
            return !restore && CarvedBlock.replace(world, pos, change.state, ~change.selected) != null;
        }
        long after = restore ? before.mask() | change.selected : before.mask() & ~change.selected;
        if (restore) {
            var proposed = new HybridTerrain.Data(owner.source(), after, true);
            var collider = NaturalGeometry.shape(HybridTerrain.snapshot(world, pos, proposed))
                    .offset(pos.getX(),pos.getY(),pos.getZ());
            if (!world.doesNotIntersectEntities(null, collider)
                    || !BodySpatialIndex.query(world, collider.getBoundingBox()).isEmpty())
                return false;
        }
        var edit = new EditRequest(before.nextOperation(), before.revision(),
                restore ? 0 : change.selected, restore ? change.selected : 0);
        if (!owner.submit(owner.address(), before, edit)) return false;
        if (after == MicroGrid.FULL) CarvedBlock.restore(world, pos);
        return true;
    }
}
