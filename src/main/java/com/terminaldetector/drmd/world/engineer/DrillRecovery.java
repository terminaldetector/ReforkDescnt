package com.terminaldetector.drmd.world.engineer;

import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.boarding.LooseItemBodyAccess;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.PersistentState;

import java.util.ArrayDeque;
import java.util.ArrayList;

/** Emergency storage for committed cuts whose outlet was vetoed or changed by
 * a synchronous callback. Holds no live entities, world references or tickets. */
public final class DrillRecovery extends PersistentState {
    private record Pending(Vec3d output, ItemStack stack) {}
    private static final String KEY = "drmd_drill_recovery";
    private static final Type<DrillRecovery> TYPE = new Type<>(DrillRecovery::new, DrillRecovery::read, null);
    private static final int LIMIT = 256;
    private final ArrayDeque<Pending> queue = new ArrayDeque<>();
    private final NbtList unavailable = new NbtList();
    private int reserved;

    static DrillRecovery get(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE, KEY);
    }

    boolean reserve() {
        if (queue.size() + unavailable.size() + reserved >= LIMIT) return false;
        reserved++;
        return true;
    }

    void release() { reserved--; }

    void defer(Vec3d output, ItemStack stack) {
        queue.addLast(new Pending(output, stack.copy()));
        markDirty();
    }

    public static void tick(ServerWorld world) {
        if (world.getTime() % 20 != 0) return;
        var state = world.getPersistentStateManager().get(TYPE, KEY);
        if (state == null) return;
        // Rotate blocked outlets to the back. A missing cube cannot starve
        // other outlets or force a chunk load. Never retry twice in one pass.
        for (int n = Math.min(4, state.queue.size()); n > 0; n--) {
            var entry = state.queue.getFirst();
            state.deliver(world, entry);
            state.queue.removeFirst();
            if (!entry.stack.isEmpty()) state.queue.addLast(entry);
        }
    }

    private void deliver(ServerWorld world, Pending entry) {
        var point = entry.output;
        var at = BlockPos.ofFloored(point);
        if (WorldAccess.of(world).readIfLoaded(at).isEmpty()) return;
        var nearby = new ArrayList<ItemEntity>();
        world.collectEntitiesByType(TypeFilter.instanceOf(ItemEntity.class), new Box(at).expand(12),
                ItemEntity::isAlive, nearby, HeavyDrillDrops.MAX_NEARBY_ENTITIES);
        int before = entry.stack.getCount();
        for (var item : nearby) {
            if (entry.stack.isEmpty()) break;
            if (item.squaredDistanceTo(point) <= .25 && item instanceof LooseItemBodyAccess access)
                access.drmd$mergeFreshUnownedDrop(entry.stack);
        }
        if (!entry.stack.isEmpty() && nearby.size() < HeavyDrillDrops.MAX_NEARBY_ENTITIES) {
            var item = new ItemEntity(world, point.x, point.y, point.z, entry.stack.copy());
            item.setToDefaultPickupDelay();
            if (world.spawnEntity(item)) entry.stack.setCount(0);
        }
        if (entry.stack.getCount() != before) markDirty();
    }

    static DrillRecovery read(NbtCompound tag, RegistryWrapper.WrapperLookup registries) {
        var state = new DrillRecovery();
        for (var element : tag.getList("pending", NbtElement.COMPOUND_TYPE)) {
            var row = (NbtCompound) element;
            var point = new Vec3d(row.getDouble("x"),row.getDouble("y"),row.getDouble("z"));
            var stack = ItemStack.fromNbt(registries, row.getCompound("stack"));
            if (stack.isEmpty() || !Double.isFinite(point.lengthSquared())) {
                // Keep data intact if the supplying mod is temporarily absent.
                state.unavailable.add(row.copy());
            } else state.queue.addLast(new Pending(point, stack.get()));
        }
        return state;
    }

    @Override public NbtCompound writeNbt(NbtCompound tag, RegistryWrapper.WrapperLookup registries) {
        var rows = unavailable.copy();
        for (var pending : queue) {
            var row = new NbtCompound();
            row.putDouble("x", pending.output.x);
            row.putDouble("y", pending.output.y);
            row.putDouble("z", pending.output.z);
            row.put("stack", pending.stack.encode(registries));
            rows.add(row);
        }
        tag.put("pending", rows);
        return tag;
    }
}
