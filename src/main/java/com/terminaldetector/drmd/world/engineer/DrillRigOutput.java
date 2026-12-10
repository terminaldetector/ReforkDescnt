package com.terminaldetector.drmd.world.engineer;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.GameRules;

/** The vertical rig discharges into the receiver above it through that receiver's bottom face. */
final class DrillRigOutput {
    private static boolean reportedProviderFailure;
    private final ServerWorld world;
    private final BlockPos outlet;

    DrillRigOutput(ServerWorld world, BlockPos rig) {
        this.world = world;
        this.outlet = rig.up();
    }

    private Storage<ItemVariant> receiver() {
        var state = WorldAccess.of(world).readIfLoaded(outlet).orElse(null);
        if (state == null || state.isAir() || !WorldEditSafety.neighbourhoodLoaded(world, outlet)) return null;
        var owner = state.hasBlockEntity() ? world.getBlockEntity(outlet) : null;
        try {
            return ItemStorage.SIDED.find(world, outlet, state, owner, Direction.DOWN);
        } catch (RuntimeException unavailable) {
            report(unavailable);
            return null;
        }
    }

    boolean cut(BlockPos target, BlockState state) {
        // Container blocks own their separate replacement/inventory callbacks.
        if (state.hasBlockEntity() || !world.getGameRules().getBoolean(GameRules.DO_TILE_DROPS)
                || receiver() == null) return world.breakBlock(target, true);
        var loot = Block.getDroppedStacks(state, world, target, null, null, ItemStack.EMPTY);
        if (!world.breakBlock(target, false)) return false;

        // A neighbour callback during the cut may remove or reconfigure the receiver.
        var storage = receiver();
        for (var stack : loot) {
            if (storage != null && !stack.isEmpty()) insert(storage, stack);
            if (!stack.isEmpty()) Block.dropStack(world, target, stack);
        }
        state.onStacksDropped(world, target, ItemStack.EMPTY, true);
        return true;
    }

    private static void report(RuntimeException failure) {
        if (reportedProviderFailure) return;
        reportedProviderFailure = true;
        DescentMod.LOGGER.warn("A drill output provider failed; returning unaccepted loot at the cut", failure);
    }

    private static void insert(Storage<ItemVariant> storage, ItemStack stack) {
        try (var tx = Transaction.openOuter()) {
            long moved;
            try {
                moved = storage.insert(ItemVariant.of(stack), stack.getCount(), tx);
            } catch (RuntimeException unavailable) {
                // Leaving the uncommitted transaction restores a conforming provider's slot.
                report(unavailable);
                return;
            }
            if (moved <= 0 || moved > stack.getCount()) return;
            tx.commit();
            stack.decrement((int)moved);
        }
    }
}
