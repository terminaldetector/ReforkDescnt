package com.terminaldetector.drmd.pickup;

import java.util.HashSet;
import java.util.List;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DropAggregationTest {
    @Test
    void blastCellsFollowTheDestroyedPatchEvenAcrossZeroAndAtLunarAltitude() {
        assertEquals(1, cellCount(new BlockPos(-1, -1, -1), 2));
        assertEquals(1, cellCount(new BlockPos(-2, 80070, -2), 4));
        assertEquals(8, cellCount(new BlockPos(-2, 80070, -2), 5));
        assertEquals(8, cellCount(new BlockPos(-1, 5001, 31), 3));
    }

    private static int cellCount(BlockPos min, int size) {
        var positions = BlockPos.stream(min, min.add(size - 1, size - 1, size - 1))
                .map(BlockPos::toImmutable).toList();
        var grid = BlastBlockDrops.Grid.covering(positions);
        var keys = new HashSet<BlockPos>();
        var scratch = new BlockPos.Mutable();
        for (var pos : positions) {
            grid.locate(pos, scratch);
            keys.add(scratch.toImmutable());
        }
        return keys.size();
    }

    @Test
    void widelySeparatedDropsDoNotAliasAcrossPackedHeightBoundaries() {
        var a = new BlockPos(0, 10, 0);
        var b = a.up(65536);
        var grid = BlastBlockDrops.Grid.covering(List.of(a, b));
        var key = new BlockPos.Mutable();
        grid.locate(a, key);
        var first = key.toImmutable();
        grid.locate(b, key);
        assertNotEquals(first, key);
    }

    @Test
    void pullMatchesPreviousDampingAndReusesVelocityAtRest() {
        var pilot = new Vec3d(8192.5, 523194.125, -23000.5);
        var target = pilot.add(0, .6, 0);
        var velocity = new Vec3d(.21, -.02, -.14);
        assertSame(velocity, LootField.pull(pilot, target, velocity, pilot.squaredDistanceTo(target)));
        for (int i = 1; i <= 64; i++) {
            var item = pilot.add(i * .08, .13, -1);
            double d = pilot.squaredDistanceTo(item);
            var delta = target.subtract(item);
            var expected = velocity.multiply(.85).add(delta.multiply(
                    LootField.PULL * (1.0 - Math.sqrt(d) / LootField.RADIUS) / Math.sqrt(delta.lengthSquared())));
            assertEquals(expected, LootField.pull(pilot, item, velocity, d));
        }
    }
}
