package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Bridge the interval after a support was removed but before vanilla uproots its neighbours.
 * The cut cell belongs to normal drops. Only the still-present upper column moves. */
public final class StemCollapse {
    private static final int MAX_HEIGHT = 32, MAX_PROBES = 128, MAX_BODIES = 4;
    private static final Map<ServerWorld,Budget> BUDGETS = new WeakHashMap<>();

    private static final class Budget {
        int tick, probes, transfers;
        boolean moving;
    }

    private StemCollapse() {}

    public static void beforeRemoval(ServerWorld world, BlockPos pos, BlockState previous) {
        Block family = StructuralMaterials.stemFamily(previous);
        if (family == null && !previous.isIn(BlockTags.DIRT) && !previous.isIn(BlockTags.SAND)
                && !previous.isOf(Blocks.GRAVEL) && !previous.isOf(Blocks.CLAY)
                && !previous.isOf(Blocks.NETHERRACK) && !previous.isOf(Blocks.WARPED_NYLIUM)
                && !previous.isOf(Blocks.WARPED_WART_BLOCK)) return;
        if (!world.getServer().isOnThread() || !PhysicsProfileState.expanded(world)) return;
        var budget = BUDGETS.computeIfAbsent(world,ignored -> new Budget());
        if (budget.moving) return;
        int now = world.getServer().getTicks();
        if (now != budget.tick) {
            budget.tick = now;
            budget.probes = budget.transfers = 0;
        }
        if (budget.transfers >= MAX_BODIES || budget.probes >= MAX_PROBES) return;
        var access = WorldAccess.of(world);
        budget.probes++;
        var root = pos.up();
        var first = access.readIfLoaded(root).orElse(null);
        if (first == null) return;
        Block kind = StructuralMaterials.stemFamily(first);
        if (kind == null || (family != null && family != kind)) return;
        if (access.readIfLoaded(pos).filter(BlastStructuralCollapse::empty).isEmpty()) return;
        var selected = new LinkedHashMap<BlockPos,BlockState>();
        var state = first;
        var p = root;
        while (StructuralMaterials.stemFamily(state) == kind) {
            if (selected.size() >= MAX_HEIGHT || budget.probes >= MAX_PROBES
                    || !BlastStructuralCollapse.inert(state) || !WorldEditSafety.permitsNaturalDebris(world,p)
                    || !WorldEditSafety.mayChange(world,p,null)) return;
            selected.put(p,state);
            p = p.up();
            if (world.isOutOfHeightLimit(p)) break;
            budget.probes++;
            state = access.readIfLoaded(p).orElse(null);
            if (state == null) return;
        }
        if (BodySpatialIndex.query(world,new Box(root).expand(32)).stream().filter(BlockBodyEntity::physicsGravity)
                .limit(BlastStructuralCollapse.MAX_NEARBY).count() >= BlastStructuralCollapse.MAX_NEARBY) return;

        // assembleSelection clears via FORCE_STATE and then publishes neighbour notifications.
        // A publication can re-enter markAndNotifyBlock without the original flags.
        budget.moving = true;
        budget.transfers++;
        try {
            var body = BlockBodyEntity.assembleSelection(world,selected);
            body.setPhysicsGravity(true);
            if (selected.size() > 1) {
                double angle = (root.hashCode() & 255) * (Math.PI / 128);
                var tip = Vec3d.ofCenter(root.up(selected.size()-1));
                body.applyPhysicsImpulse(tip,new Vec3d(Math.cos(angle),0,Math.sin(angle)).multiply(.25 * body.physicsMass()));
            }
        } catch (IllegalArgumentException | IllegalStateException failure) {
            if (!selected.entrySet().stream().allMatch(e ->
                    access.readIfLoaded(e.getKey()).filter(e.getValue()::equals).isPresent())) throw failure;
        } finally {
            budget.moving = false;
        }
    }
}
