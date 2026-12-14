package com.terminaldetector.drmd.world.engineer;

import com.terminaldetector.drmd.world.contraption.boarding.LooseItemBodyAccess;
import com.terminaldetector.drmd.DescentPlayerData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.block.Block;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.*;
import net.minecraft.world.GameRules;
import java.util.ArrayList;
import java.util.List;

/** One heavy hand-drill pulse: bounded loot stacks instead of one item entity per block. */
public final class HeavyDrillDrops implements AutoCloseable {
    private final ServerWorld world;
    private final LivingEntity breaker;
    private final Vec3d output;
    private final List<Slot> slots = new ArrayList<>();
    private boolean initialized, closed;
    private int newSlots;
    private DrillRecovery recovery;

    // The pilot's 36 main slots and the world's 32 destinations have separate limits.
    private ServerPlayerEntity pilot;
    private long bookedCargo;
    // Keep reservations separate from committed counts until the block is gone.
    private static final class Slot {
        final ItemEntity target;
        final ItemStack template;
        final int capacity;
        int cargoIndex = -1;
        int committed, reserved;

        Slot(ItemEntity target, ItemStack template, int capacity) {
            this.target = target;
            this.template = template.copyWithCount(1);
            this.capacity = capacity;
        }
    }
    public static final int MAX_NEW_ENTITIES=8,MAX_NEARBY_ENTITIES=32;
    public HeavyDrillDrops(ServerWorld world,LivingEntity breaker,Vec3d output) {
        this.world=world;this.breaker=breaker;this.output=output;
    }
    public boolean breakBlock(BlockPos pos) {
        if(closed||!com.terminaldetector.drmd.world.access.CubicAvailability.onWorldThread(world)
            ||!com.terminaldetector.drmd.world.edit.WorldEditSafety.mayChange(world,pos,breaker))return false;
        var state=com.terminaldetector.drmd.world.access.WorldAccess.of(world).readIfLoaded(pos).orElse(null);
        if(state==null||state.isAir()||!state.getFluidState().isEmpty()||state.getHardness(world,pos)<0)return false;
        boolean creative=breaker instanceof PlayerEntity player && player.isCreative();
        boolean dropItems=!creative&&world.getGameRules().getBoolean(GameRules.DO_TILE_DROPS);
        var loot=dropItems?Block.getDroppedStacks(state,world,pos,world.getBlockEntity(pos),breaker,ItemStack.EMPTY):List.<ItemStack>of();
        int checkpoint = -1;
        if (!loot.isEmpty()) {
            if (!initialized && !initialize()) return false;
            checkpoint = slots.size();
            for (var stack : loot) {
                if (!stack.isEmpty() && !reserve(stack)) {
                    rollback(checkpoint);
                    return false;
                }
            }
        }
        boolean broken = false;
        try {
            broken = world.breakBlock(pos, false, breaker);
        } finally {
            if (checkpoint >= 0) {
                if (!broken) rollback(checkpoint);
                else for (var slot : slots) {
                    slot.committed += slot.reserved;
                    slot.reserved = 0;
                }
            }
        }
        if (!broken) return false;
        if(!creative)state.onStacksDropped(world,pos,ItemStack.EMPTY,true);
        com.terminaldetector.drmd.world.store.SurfaceIngest.onGroundChanged(world,pos);
        return true;
    }

    private boolean initialize() {
        if (!Double.isFinite(output.lengthSquared()) ||
                com.terminaldetector.drmd.world.access.WorldAccess.of(world)
                        .readIfLoaded(BlockPos.ofFloored(output)).isEmpty()) return false;
        var nearby = new ArrayList<ItemEntity>();
        world.collectEntitiesByType(net.minecraft.util.TypeFilter.instanceOf(ItemEntity.class),
                new Box(BlockPos.ofFloored(output)).expand(12), ItemEntity::isAlive, nearby, MAX_NEARBY_ENTITIES);
        newSlots = Math.min(MAX_NEW_ENTITIES, MAX_NEARBY_ENTITIES - nearby.size());
        for (var item : nearby) {
            if (item.squaredDistanceTo(output) > .25 || !(item instanceof LooseItemBodyAccess access)) continue;
            int room = access.drmd$freshDropRoom();
            if (room > 0) slots.add(new Slot(item, item.getStack(), room));
        }
        if (breaker instanceof ServerPlayerEntity player && flying(player)) pilot = player;
        recovery = DrillRecovery.get(world);
        initialized = true;
        return true;
    }

    private boolean flying(ServerPlayerEntity player) {
        return player.isAlive() && player.getServerWorld() == world && !player.isSpectator()
                && !player.isCreative() && DescentPlayerData.get(player).isEnabled();
    }

    // Reserve a matching partial stack before an empty slot. No inventory
    // mutation is allowed until world.breakBlock has confirmed the cut.
    private int reserveCargo(ItemStack incoming, int left) {
        var inventory = pilot.getInventory();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 36; i++) {
                if ((bookedCargo & (1L << i)) != 0) continue;
                var stack = inventory.getStack(i);
                if (stack.isEmpty() != (pass == 1)) continue;
                if (!stack.isEmpty() && !ItemStack.areItemsAndComponentsEqual(stack, incoming)) continue;
                int room = incoming.getMaxCount() - stack.getCount();
                if (room <= 0) continue;
                if (!recovery.reserve()) return left;
                var slot = new Slot(null, incoming, room);
                slot.cargoIndex = i;
                bookedCargo |= 1L << i;
                slot.reserved = Math.min(left, room);
                slots.add(slot);
                left -= slot.reserved;
                if (left == 0) return 0;
            }
        }
        return left;
    }

    private boolean reserve(ItemStack incoming) {
        int left = incoming.getCount();
        if (pilot != null && flying(pilot)) {
            for (var slot : slots) {
                if (slot.cargoIndex < 0 || !ItemStack.areItemsAndComponentsEqual(slot.template, incoming)) continue;
                int move = Math.min(left, slot.capacity - slot.committed - slot.reserved);
                slot.reserved += move;
                left -= move;
                if (left == 0) return true;
            }
            left = reserveCargo(incoming, left);
            if (left == 0) return true;
        }
        for (var slot : slots) {
            if (slot.cargoIndex >= 0) continue;
            int room = slot.capacity - slot.committed - slot.reserved;
            if (room <= 0 || !ItemStack.areItemsAndComponentsEqual(slot.template, incoming)) continue;
            if (slot.committed == 0 && slot.reserved == 0 && !recovery.reserve()) continue;
            int move = Math.min(left, room);
            slot.reserved += move;
            left -= move;
            if (left == 0) return true;
        }
        while (left > 0 && newSlots > 0) {
            if (!recovery.reserve()) return false;
            var slot = new Slot(null, incoming, incoming.getMaxCount());
            slot.reserved = Math.min(left, slot.capacity);
            slots.add(slot);
            newSlots--;
            left -= slot.reserved;
        }
        return left == 0;
    }

    private void rollback(int checkpoint) {
        for (var slot : slots) if (slot.reserved > 0 && slot.committed == 0) recovery.release();
        while (slots.size() > checkpoint) {
            var slot = slots.removeLast();
            if (slot.cargoIndex >= 0) bookedCargo &= ~(1L << slot.cargoIndex);
            else newSlots++;
        }
        for (var slot : slots) slot.reserved = 0;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        for (var slot : slots) {
            if (slot.committed == 0) continue;
            try {
                publish(slot);
            } finally {
                recovery.release();
            }
        }
    }

    private void publish(Slot slot) {
        var stack = slot.template.copyWithCount(slot.committed);
        if (slot.cargoIndex >= 0) {
            // Callbacks can fill the planned slot or disconnect the pilot.
            // Recheck through vanilla insertion and never spend a world slot twice.
            if (flying(pilot)) pilot.getInventory().insertStack(stack);
            if (!stack.isEmpty()) recovery.defer(output,stack);
            return;
        }
        if (slot.target instanceof LooseItemBodyAccess access && slot.target.squaredDistanceTo(output) <= .25)
            access.drmd$mergeFreshUnownedDrop(stack);
        if (stack.isEmpty()) return;
        // A mod callback may reserve a previous merge target during the cut.
        if (slot.target == null || newSlots > 0) {
            if (slot.target != null) newSlots--;
            var entity = new ItemEntity(world, output.x, output.y, output.z, stack);
            entity.setToDefaultPickupDelay();
            if (world.spawnEntity(entity)) return;
        }
        if (breaker instanceof PlayerEntity player && player.isAlive() && player.getWorld()==world
                && !player.isSpectator() && !player.isCreative()) player.getInventory().insertStack(stack);
        if (!stack.isEmpty()) recovery.defer(output, stack);
    }
}
