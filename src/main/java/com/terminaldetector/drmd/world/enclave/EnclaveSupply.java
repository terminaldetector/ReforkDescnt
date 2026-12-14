package com.terminaldetector.drmd.world.enclave;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.util.math.BlockPos;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Overworld workshops share stock across all heralds in the same settlement.
 * Only partially stocked cells need a save entry. No restocking on block placement or chunk load. */
final class EnclaveSupply {
    private final Map<Long, Integer> remaining = new HashMap<>();
    // Cover a delayed duplicate and the first vanilla held-use repeat (four ticks).
    private static final int EXCHANGE_TICKS = 5;
    private final Map<UUID, Integer> served = new HashMap<>();
    private int lastSweep;

    static long cell(BlockPos pos) {
        int x = Math.floorDiv(pos.getX(), EnclaveSite.CELL);
        int z = Math.floorDiv(pos.getZ(), EnclaveSite.CELL);
        return ((long)x << 32) | (z & 0xffffffffL);
    }

    // A vertical stack of cities can share the same x/z cell, never the same supply.
    // The high word here is outside the range of any valid Minecraft cell coordinate.
    private static long account(EnclaveSite site) {
        return site.districtSlot<0 ? cell(site.anchor) : Long.MIN_VALUE+site.districtSlot;
    }

    static int capacity(EnclaveSite site) {
        return site.resourcePressure == 0 ? 0 : 2 * site.resourcePressure + site.techLevel;
    }

    int stock(EnclaveSite site) {
        int max = capacity(site);
        return Math.min(max, remaining.getOrDefault(account(site), max));
    }

    /** Called only on the server thread after inventory and service checks. */
    boolean exchange(EnclaveSite site, UUID owner, int tick, boolean restock) {
        int max = capacity(site);
        int next = stock(site) + (restock ? 1 : -1);
        if (next < 0 || next > max) return false;
        // Unsigned elapsed time also works across the server tick counter's signed wrap.
        if (Integer.compareUnsigned(tick - lastSweep, 20) >= 0) {
            served.values().removeIf(previous -> Integer.compareUnsigned(tick - previous, EXCHANGE_TICKS) >= 0);
            lastSweep = tick;
        }
        Integer previous = served.get(owner);
        if (previous != null && Integer.compareUnsigned(tick - previous, EXCHANGE_TICKS) < 0) return false;
        served.put(owner, tick);
        long key = account(site);
        if (next == max) remaining.remove(key);
        else remaining.put(key, next);
        return true;
    }

    void write(NbtCompound root) {
        if (remaining.isEmpty()) {
            root.remove("repairStock");
            return;
        }
        var tag = new NbtCompound();
        remaining.forEach((key, count) -> tag.putInt(key.toString(), count));
        root.put("repairStock", tag);
    }

    void read(NbtCompound root) {
        var tag = root.getCompound("repairStock");
        for (String key : tag.getKeys()) {
            try {
                long cell = Long.parseLong(key);
                int count = tag.contains(key, NbtElement.INT_TYPE) ? tag.getInt(key) : 0;
                remaining.put(cell, count >= 0 && count <= 9 ? count : 0);
            } catch (NumberFormatException ignored) {
                // Bad keys cannot invalidate reputation, mission receipts or other workshops.
            }
        }
    }
}
