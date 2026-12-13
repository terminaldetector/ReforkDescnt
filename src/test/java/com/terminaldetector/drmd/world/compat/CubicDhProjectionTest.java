package com.terminaldetector.drmd.world.compat;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CubicDhProjectionTest {
    @Test void retainThinWallsAndFloorsButDropSmallLooseRemnants() {
        for (int plane = 0; plane < 4; ++plane) {
            int p = plane;
            assertTrue(CubicDhProjection.visible(MicroGrid.build((x,y,z) -> x == p)));
            assertTrue(CubicDhProjection.visible(MicroGrid.build((x,y,z) -> y == p)));
            assertTrue(CubicDhProjection.visible(MicroGrid.build((x,y,z) -> z == p)));
        }
        assertFalse(CubicDhProjection.visible(MicroGrid.build((x,y,z) -> x < 2 && y < 2 && z < 2)));
        assertFalse(CubicDhProjection.visible(Long.MIN_VALUE));
        assertTrue(CubicDhProjection.visible(-1L));
    }

    @Test void packedCoverageAgreesWithThreeIndependentProjections() {
        var random = new Random(2316);
        for (int t = 0; t < 1000; ++t) {
            long mask = random.nextLong() & random.nextLong();
            int xy = 0, xz = 0, yz = 0;
            for (int x = 0; x < 4; ++x) for (int y = 0; y < 4; ++y) for (int z = 0; z < 4; ++z) {
                if (!MicroGrid.get(mask, x, y, z)) continue;
                xy |= 1 << (x + 4 * y);
                xz |= 1 << (x + 4 * z);
                yz |= 1 << (y + 4 * z);
            }
            assertEquals(Integer.bitCount(xy) > 8 || Integer.bitCount(xz) > 8 || Integer.bitCount(yz) > 8,
                    CubicDhProjection.visible(mask));
        }
    }

    @Test void deferredTagsNeedExactCubicCoordinatesAndAKnownSchema() {
        var p = new BlockPos(-33, 523287, -1);
        var tag = new NbtCompound();
        tag.putString("id", "drmd:carved");
        tag.putInt("x", p.getX());
        tag.putInt("y", p.getY());
        tag.putInt("z", p.getZ());
        var source = new NbtCompound();
        source.putString("Name", "minecraft:stone");
        tag.put("source", source);
        tag.putLong("mask", 0xffffL);
        assertEquals(0xffffL, CubicDhProjection.pendingMask(tag,p));
        assertEquals(0, CubicDhProjection.pendingMask(tag,p.down(4096)));
        var metadata = new NbtCompound();
        metadata.putInt("schema", CellSnapshot.SCHEMA);
        metadata.putLong("revision", 3);
        metadata.putLong("operation", 40);
        tag.put("hyRender", metadata);
        assertEquals(0xffffL, CubicDhProjection.pendingMask(tag,p));
        metadata.putInt("schema", 99);
        assertEquals(0, CubicDhProjection.pendingMask(tag,p));
        metadata.putInt("schema", CellSnapshot.SCHEMA);
        tag.put("thermalDrill", new NbtCompound());
        assertEquals(0, CubicDhProjection.pendingMask(tag,p));
    }
}
