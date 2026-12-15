package com.terminaldetector.drmd.pickup;

import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Coalesce native loot from nearby cells of a single blast before it becomes entities. */
public final class BlastBlockDrops {
    private record Drop(BlockPos position, ItemStack stack) {}

    private static final ThreadLocal<BlastBlockDrops> ACTIVE = new ThreadLocal<>();
    // No vanilla break-packet storm for a drill pulse or a fragment-only crater.
    // Scope the suppression to this exact synchronous cut, including nested callback restoration.
    private record Cut(ServerWorld world, BlockPos pos) {}
    private static final ThreadLocal<Cut> QUIET = new ThreadLocal<>();

    public static boolean breakQuietly(ServerWorld world, BlockPos pos, Entity breaker) {
        var previous = QUIET.get();
        QUIET.set(new Cut(world, pos.toImmutable()));
        try {
            return world.breakBlock(pos, false, breaker);
        } finally {
            if (previous == null) QUIET.remove();
            else QUIET.set(previous);
        }
    }

    private final ServerWorld world;
    private final Map<BlockPos, List<Drop>> cells = new LinkedHashMap<>();
    private final Grid grid;
    private final BlockPos.Mutable lookup = new BlockPos.Mutable();
    private BlockPos cutting;
    private int effectsLeft;

    public static boolean skipExtraEffect(ServerWorld world, BlockPos pos) {
        var cut = QUIET.get();
        if (cut != null && cut.world == world && cut.pos.equals(pos)) return true;
        var batch = ACTIVE.get();
        if (batch == null || world != batch.world || !pos.equals(batch.cutting)) return false;
        if (batch.effectsLeft == 0) return true;
        batch.effectsLeft--;
        return false;
    }

    private BlastBlockDrops(ServerWorld world, List<BlockPos> positions) {
        this.world = world;
        grid = Grid.covering(positions);
        // A single vanilla break event may schedule dozens of particle collision traces per frame.
        effectsLeft = positions.size() >= 32 ? 1 : 4;
    }

    // Keep the existing maximum displacement per axis (1 or 3 blocks), but align cells to
    // this blast. A 4x4x4 patch no longer splits into eight entities at a world-grid corner.
    record Grid(int x, int y, int z, int shift) {
        static Grid covering(List<BlockPos> positions) {
            int x = Integer.MAX_VALUE, y = Integer.MAX_VALUE, z = Integer.MAX_VALUE;
            for (var pos : positions) {
                x = Math.min(x, pos.getX());
                y = Math.min(y, pos.getY());
                z = Math.min(z, pos.getZ());
            }
            return new Grid(x, y, z, positions.size() >= 64 ? 2 : 1);
        }

        void locate(BlockPos pos, BlockPos.Mutable cell) {
            cell.set((pos.getX() - x) >> shift, (pos.getY() - y) >> shift, (pos.getZ() - z) >> shift);
        }
    }

    public static void breakBlocks(ServerWorld world, List<BlockPos> positions, Entity breaker) {
        if (positions.size() < 2) {
            for (var pos : positions) world.breakBlock(pos, true, breaker);
            return;
        }
        var batch = new BlastBlockDrops(world, positions);
        var previous = ACTIVE.get();
        ACTIVE.set(batch);
        try {
            for (var pos : positions) {
                batch.cutting = pos;
                world.breakBlock(pos, true, breaker);
            }
        } finally {
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
            batch.flush();
        }
    }

    public static boolean capture(World world, BlockPos pos, ItemStack stack) {
        var batch = ACTIVE.get();
        if (batch == null || batch.world != world || !pos.equals(batch.cutting)
            || stack.isEmpty() || !stack.isStackable() || stack.getCount() > stack.getMaxCount()
            || !world.getGameRules().getBoolean(GameRules.DO_TILE_DROPS)) return false;
        batch.collect(pos, stack);
        return true;
    }

    private void collect(BlockPos pos, ItemStack stack) {
        grid.locate(pos, lookup);
        var drops = cells.get(lookup);
        if (drops == null) {
            drops = new ArrayList<>(1);
            cells.put(lookup.toImmutable(), drops);
        }
        int count = stack.getCount();
        for (var drop : drops) {
            var existing = drop.stack();
            int room = existing.getMaxCount() - existing.getCount();
            if (room <= 0 || !ItemStack.areItemsAndComponentsEqual(existing, stack)) continue;
            int move = Math.min(count, room);
            existing.increment(move);
            count -= move;
            if (count == 0) return;
        }
        drops.add(new Drop(pos.toImmutable(), stack.copyWithCount(count)));
    }

    private void flush() {
        for (var drops : cells.values()) {
            for (var drop : drops) Block.dropStack(world, drop.position(), drop.stack());
        }
    }
}
