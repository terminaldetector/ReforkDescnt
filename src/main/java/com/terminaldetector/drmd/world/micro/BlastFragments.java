package com.terminaldetector.drmd.world.micro;

import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.pickup.BlastBlockDrops;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.WeakHashMap;

/** Sample committed cuts, not the potential blast volume. No loot table or entity per voxel. */
public final class BlastFragments {
    private BlastFragments() {}
    private static final WeakHashMap<ServerWorld, Budget> BUDGETS = new WeakHashMap<>();
    private static final class Budget {
        long tick = Long.MIN_VALUE;
        int bursts, physical, rim;

        void begin(long now) {
            if (tick == now) return;
            tick = now;
            bursts = 6;
            physical = 2;
            rim = 8;
        }
    }

    private static Budget budget(ServerWorld world) {
        var budget = BUDGETS.computeIfAbsent(world, key -> new Budget());
        budget.begin(world.getTime());
        return budget;
    }

    public static boolean cut(ServerWorld world, BlockPos pos, Entity attacker, Vec3d centre) {
        var state = WorldAccess.of(world).readIfLoaded(pos).orElse(null);
        if (state == null || state.isAir() || !state.getFluidState().isEmpty()) return false;
        if (state.getBlock() instanceof com.terminaldetector.drmd.world.physics.BlastBarrel barrel)
            return barrel.strike(world, pos, attacker);
        var cell = state.getBlock() instanceof CarvedBlock && world.getBlockEntity(pos) instanceof CarvedBlockEntity c ? c : null;
        // A functional block owns its contents. Never turn an inventory or a hot carrier into chips.
        if (state.hasBlockEntity() && (cell == null || cell.thermalReadOnly() || cell.thermal() != null)) return false;
        var material = cell == null ? OrganicMaterials.materialSource(state) : cell.source();
        long mask = cell == null ? MicroGrid.FULL : cell.mask();
        boolean recover = cell == null || !cell.rubble();
        if (!BlastBlockDrops.breakQuietly(world, pos, attacker)) return false;
        var b = budget(world);
        if (b.bursts > 0) {
            b.bursts--;
            ModNetworking.blastChips(world, pos.toCenterPos(), material);
        }
        if (recover && b.physical > 0 && CarvedBlock.rigidMaterial(material)) {
            b.physical--;
            // Reuse the loose-material cap and contact solver. A sample may never exceed the lost volume.
            long sample = mask;
            while (Long.bitCount(sample) > 8) sample &= sample - 1;
            MasonryRubble.release(world, pos, MasonryRubble.brokenRock(material), sample, centre);
        }
        return true;
    }

    /** Only a few surviving wall faces can acquire a new block entity in one tick. */
    public static boolean chipRim(ServerWorld world, BlockPos pos, Vec3d centre, float power) {
        var b = budget(world);
        if (b.rim == 0) return false;
        if (!BlockDamage.fractureExplosion(world, pos, centre, power)) return false;
        b.rim--;
        return true;
    }
}
