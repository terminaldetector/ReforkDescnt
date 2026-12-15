package com.terminaldetector.drmd.world.engineer;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.inventory.FlightCargo;
import com.terminaldetector.drmd.world.contraption.boarding.LooseItemBodyAccess;
import com.terminaldetector.drmd.pickup.BlastBlockDrops;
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

/** Shared output budget for one handheld or stationary drilling stroke. */
public final class HeavyDrillDrops implements AutoCloseable {
    private final ServerWorld world;
    private final LivingEntity breaker;
    private final Vec3d output;
    private final DrillRigOutput rig;
    private static final String DRILL_STACK = "drmd.drill.stack";
    private final List<Slot> slots = new ArrayList<>();
    private boolean initialized, scanned, closed, flight;
    private int newSlots;
    private DrillRecovery recovery;

    // Inventory reservations and loose item destinations have independent limits.
    private ServerPlayerEntity pilot;
    private long bookedCargo;
    // Keep reservations separate from committed counts until the block is gone.
    private static final class Slot {
        final ItemEntity target;
        final ItemStack template;
        final int capacity;
        int cargoIndex = -1;
        boolean receiverOnly;
        int committed, reserved;

        Slot(ItemEntity target, ItemStack template, int capacity) {
            this.target = target;
            this.template = template.copyWithCount(1);
            this.capacity = capacity;
        }
    }
    public static final int MAX_NEW_ENTITIES=3,MAX_NEARBY_ENTITIES=12;
    public HeavyDrillDrops(ServerWorld world,LivingEntity breaker,Vec3d output) {
        this(world, breaker, output, null);
    }
    HeavyDrillDrops(ServerWorld world, LivingEntity breaker, Vec3d output, DrillRigOutput rig) {
        this.world=world;this.breaker=breaker;this.output=output;this.rig=rig;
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
            if (!flight) {
                checkpoint = slots.size();
                for (var stack : loot) {
                    if (!stack.isEmpty() && !reserve(stack)) {
                        rollback(checkpoint);
                        return false;
                    }
                }
            }
        }
        boolean broken = false;
        try {
            broken = BlastBlockDrops.breakQuietly(world, pos, breaker);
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
        if (flight) for (var stack : loot) collectFlight(stack);
        if(!creative)state.onStacksDropped(world,pos,ItemStack.EMPTY,true);
        com.terminaldetector.drmd.world.store.SurfaceIngest.onGroundChanged(world,pos);
        return true;
    }

    private boolean initialize() {
        if (!Double.isFinite(output.lengthSquared()) ||
                com.terminaldetector.drmd.world.access.WorldAccess.of(world)
                        .readIfLoaded(BlockPos.ofFloored(output)).isEmpty()) return false;
        if (breaker instanceof ServerPlayerEntity player && canReceive(player)) pilot = player;
        flight = pilot != null && rig == null && DescentPlayerData.get(pilot).isEnabled();
        if (!flight) recovery = DrillRecovery.get(world);
        initialized = true;
        return true;
    }

    // Only the material from successful cuts belongs to this stroke. Flight never
    // queries ground drops, books a receiver, or queues overflow for later spawning.
    private void collectFlight(ItemStack stack) {
        if (stack.isEmpty()) return;
        for (var slot : slots) {
            if (!ItemStack.areItemsAndComponentsEqual(slot.template, stack)) continue;
            slot.committed += stack.getCount();
            return;
        }
        var slot = new Slot(null, stack, stack.getMaxCount());
        slot.committed = stack.getCount();
        slots.add(slot);
    }

    private void publishFlight() {
        if (!canReceive(pilot)) return;
        for (var slot : slots) {
            // Split only at insertion, and stop scanning the same full hold for
            // identical material. A different kind of loot may still fit.
            for (int left = slot.committed; left > 0; left -= slot.capacity) {
                var stack = slot.template.copyWithCount(Math.min(slot.capacity, left));
                pilot.getInventory().insertStack(stack);
                if (!stack.isEmpty()) FlightCargo.insert(pilot, stack);
                if (!stack.isEmpty()) break;
            }
        }
    }

    // An advancing bore can leave its previous output a few blocks behind.
    // Keep the vanilla merge distance for drops from unrelated sources.
    static boolean inRange(ItemEntity item, Vec3d point) {
        return item.squaredDistanceTo(point) <= (item.getCommandTags().contains(DRILL_STACK) ? 6.25 : .25);
    }

    static ItemEntity looseStack(ServerWorld world, Vec3d point, ItemStack stack) {
        var item = new ItemEntity(world, point.x, point.y, point.z, stack, 0, 0, 0);
        item.setToDefaultPickupDelay();
        item.addCommandTag(DRILL_STACK);
        return item;
    }

    // Most hand drills fill cargo without ever querying nearby entities.
    private void scan() {
        scanned = true;
        var nearby = new ArrayList<ItemEntity>();
        world.collectEntitiesByType(net.minecraft.util.TypeFilter.instanceOf(ItemEntity.class),
                new Box(BlockPos.ofFloored(output)).expand(12), ItemEntity::isAlive, nearby, MAX_NEARBY_ENTITIES);
        newSlots = Math.min(MAX_NEW_ENTITIES, MAX_NEARBY_ENTITIES - nearby.size());
        for (var item : nearby) {
            if (!inRange(item, output) || !(item instanceof LooseItemBodyAccess access)) continue;
            int room = access.drmd$freshDropRoom();
            if (room > 0) slots.add(new Slot(item, item.getStack(), room));
        }
    }

    private boolean canReceive(ServerPlayerEntity player) {
        return player.isAlive() && player.getServerWorld() == world && !player.isSpectator()
                && !player.isCreative();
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
        if (pilot != null && canReceive(pilot)) {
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
        if (!scanned) scan();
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
        // A working receiver may still accept loot while loose output is capped.
        // Reserve recovery space in case a block callback changes the receiver.
        if (left > 0 && rig != null && left <= incoming.getMaxCount()
                && rig.accepts(incoming.copyWithCount(left)) && recovery.reserve()) {
            var slot = new Slot(null, incoming, left);
            slot.receiverOnly = true;
            slot.reserved = left;
            slots.add(slot);
            return true;
        }
        return left == 0;
    }

    private void rollback(int checkpoint) {
        for (var slot : slots) if (slot.reserved > 0 && slot.committed == 0) recovery.release();
        for (int i = slots.size() - 1; i >= checkpoint; i--) {
            var slot = slots.get(i);
            if (slot.target != null) continue; // Preserve any lazily discovered merge candidates.
            slots.remove(i);
            if (slot.cargoIndex >= 0) bookedCargo &= ~(1L << slot.cargoIndex);
            else if (!slot.receiverOnly) newSlots++;
        }
        for (var slot : slots) slot.reserved = 0;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (flight) {
            publishFlight();
            return;
        }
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
            if (canReceive(pilot)) pilot.getInventory().insertStack(stack);
            if (!stack.isEmpty()) recovery.defer(output,stack);
            return;
        }
        if (rig != null) {
            rig.deliver(stack);
            if (stack.isEmpty()) return;
            if (slot.receiverOnly) {
                recovery.defer(output, stack);
                return;
            }
        }
        if (slot.target instanceof LooseItemBodyAccess access && inRange(slot.target, output))
            access.drmd$mergeFreshUnownedDrop(stack);
        if (stack.isEmpty()) return;
        // A mod callback may reserve a previous merge target during the cut.
        if (slot.target == null || newSlots > 0) {
            if (slot.target != null) newSlots--;
            var entity = looseStack(world, output, stack);
            if (world.spawnEntity(entity)) return;
        }
        if (breaker instanceof PlayerEntity player && player.isAlive() && player.getWorld()==world
                && !player.isSpectator() && !player.isCreative()) player.getInventory().insertStack(stack);
        if (!stack.isEmpty()) recovery.defer(output, stack);
    }
}
