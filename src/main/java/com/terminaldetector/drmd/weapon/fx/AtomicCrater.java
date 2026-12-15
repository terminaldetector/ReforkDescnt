package com.terminaldetector.drmd.weapon.fx;

import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BlastStructuralCollapse;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** The initial radius-five core is synchronous. Spread the remaining terrain work over ticks.
 * The 100-block damage query is independent and occurs only once, at impact. */
public final class AtomicCrater {
    private static final int RADIUS = 12;
    private static final int CELLS_PER_TICK = 192;
    private static final Map<ServerWorld, ArrayDeque<Wave>> PENDING = new WeakHashMap<>();
    private static final BlockPos[] OUTER = outerCells();

    private AtomicCrater() {}

    private static BlockPos[] outerCells() {
        var cells = new ArrayList<BlockPos>();
        for (var p : BlockPos.iterate(-RADIUS,-RADIUS,-RADIUS,RADIUS,RADIUS,RADIUS)) {
            double d = p.getSquaredDistance(BlockPos.ORIGIN);
            if (d > 25 && d <= RADIUS * RADIUS) cells.add(p.toImmutable());
        }
        cells.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(BlockPos.ORIGIN)));
        return cells.toArray(BlockPos[]::new);
    }

    private static final class Wave {
        final UUID owner;
        final Vec3d point;
        final BlockPos centre;
        final float power;
        int index;
        Wave(PlayerEntity player, Vec3d point, float power) {
            owner = player.getUuid();
            this.point = point;
            centre = BlockPos.ofFloored(point);
            this.power = power;
        }
    }

    static void start(ServerWorld world, PlayerEntity player, Vec3d point, float power) {
        var queue = PENDING.computeIfAbsent(world, key -> new ArrayDeque<>());
        if (queue.size() < 8) queue.addLast(new Wave(player, point, power));
    }

    public static void tick(ServerWorld world) {
        var queue = PENDING.get(world);
        if (queue == null || queue.isEmpty()) return;
        Wave wave = queue.removeFirst();
        if (!(world.getEntity(wave.owner) instanceof PlayerEntity player) || !player.isAlive()) return;
        var access = WorldAccess.of(world);
        var affected = new ArrayList<BlockPos>();
        int end = Math.min(OUTER.length, wave.index + CELLS_PER_TICK);
        for (; wave.index < end; wave.index++) {
            var pos = wave.centre.add(OUTER[wave.index]);
            var state = access.readIfLoaded(pos).orElse(null);
            if (state == null || state.isAir() || state.hasBlockEntity() || !WorldEditSafety.mayChange(world, pos, player)) continue;
            double pressure = wave.power * 24 * (1 - pos.toCenterPos().distanceTo(wave.point) / (RADIUS + 1));
            if (BlastStructuralCollapse.canBreak(world, pos, state, pressure)) affected.add(pos);
        }
        if (!affected.isEmpty()) WeaponFx.breakTerrain(world, affected, player, wave.point, wave.power, true);
        if (wave.index < OUTER.length) queue.addLast(wave);
    }
}
