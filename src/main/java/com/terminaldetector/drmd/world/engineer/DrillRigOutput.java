package com.terminaldetector.drmd.world.engineer;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** The vertical rig discharges into the receiver above it through that receiver's bottom face. */
final class DrillRigOutput implements AutoCloseable {
    private static boolean reportedProviderFailure;
    private final ServerWorld world;
    private final BlockPos outlet;
    private final HeavyDrillDrops drops;

    DrillRigOutput(ServerWorld world, BlockPos rig, Vec3d cut) {
        this.world = world;
        this.outlet = rig.up();
        this.drops = new HeavyDrillDrops(world, null, cut, this);
    }

    private IItemHandler receiver() {
        var state = WorldAccess.of(world).readIfLoaded(outlet).orElse(null);
        if (state == null || state.isAir() || !WorldEditSafety.neighbourhoodLoaded(world, outlet)) return null;
        var owner = state.hasBlockEntity() ? world.getBlockEntity(outlet) : null;
        try {
            return owner == null ? null : owner.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.DOWN).orElse(null);
        } catch (RuntimeException unavailable) {
            report(unavailable);
            return null;
        }
    }

    boolean cut(BlockPos target, BlockState state) {
        // Container blocks own their separate replacement/inventory callbacks.
        if (state.hasBlockEntity() && !(state.getBlock() instanceof com.terminaldetector.drmd.world.micro.CarvedBlock))
            return world.breakBlock(target, true);
        return drops.breakBlock(target);
    }

    @Override public void close() { drops.close(); }

    boolean accepts(ItemStack sample) {
        var storage = receiver();
        if (storage == null) return false;
        insert(storage, sample, true);
        return sample.isEmpty();
    }

    void deliver(ItemStack stack) {
        // Re-read the capability after all neighbour updates have completed.
        var storage = receiver();
        if (storage != null) insert(storage, stack, false);
    }

    private static void report(RuntimeException failure) {
        if (reportedProviderFailure) return;
        reportedProviderFailure = true;
        DescentMod.LOGGER.warn("A drill output provider failed; returning unaccepted loot at the cut", failure);
    }

    private static void insert(IItemHandler storage, ItemStack stack, boolean simulate) {
        // Forge commits per slot. Keep only the unaccepted quantity even if a later slot fails.
        try {
            for (int slot = 0; !stack.isEmpty() && slot < storage.getSlots(); slot++) {
                var left = storage.insertItem(slot, stack.copy(), simulate);
                if (left.isEmpty()) stack.setCount(0);
                else if (left.getCount() <= stack.getCount() && ItemStack.areItemsAndComponentsEqual(left, stack)) {
                    stack.setCount(left.getCount());
                } else throw new IllegalStateException("Invalid drill receiver remainder");
            }
        } catch (RuntimeException unavailable) {
            report(unavailable);
        }
    }
}
