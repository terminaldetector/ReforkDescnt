package com.terminaldetector.drmd.world.atmosphere;

import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.level.WorldLevels;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.Map;
import java.util.WeakHashMap;

/** A successful lava quench spends its heat on the single flowing-water cell it contacted. */
public final class FluidHeat {
    private static final int MAX_QUENCHES_PER_TICK = 8;
    private static final Map<ServerWorld, Budget> BUDGETS = new WeakHashMap<>();

    private static final class Budget {
        long tick = Long.MIN_VALUE;
        int attempts;
    }

    private FluidHeat() {}

    /** Invoked after vanilla has committed obsidian or cobblestone at the contact. */
    public static void afterLavaQuench(ServerWorld world, BlockPos lava, BlockPos water) {
        if (!world.getServer().isOnThread() || !WorldLevels.isAdvancedColumn(world)) return;
        var budget = BUDGETS.computeIfAbsent(world, key -> new Budget());
        long tick = world.getServer().getTicks();
        if (budget.tick != tick) {
            budget.tick = tick;
            budget.attempts = 0;
        }
        if (budget.attempts >= MAX_QUENCHES_PER_TICK) return;
        budget.attempts++;

        var access = WorldAccess.of(world);
        var cooled = access.readIfLoaded(lava).orElse(null);
        if (cooled == null || !cooled.isOf(Blocks.OBSIDIAN) && !cooled.isOf(Blocks.COBBLESTONE)) return;
        var wet = access.readIfLoaded(water).orElse(null);
        // Vanilla source renewal and waterlogged carriers retain their original state and owner.
        if (wet == null || !wet.isOf(Blocks.WATER) || wet.getFluidState().isStill()) return;
        if (!WorldEditSafety.mayChange(world, water, null)) return;
        if (world.setBlockState(water, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL)) {
            AtmosphereRules.steam(world, water);
        }
    }
}
