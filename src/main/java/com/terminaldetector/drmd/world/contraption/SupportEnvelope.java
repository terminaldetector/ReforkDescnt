package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.geometry.HybridCellRaster;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

/** Conservative rejection only. Never used as a floor, contact point or impulse normal.
 * GravityContacts still runs the original exact shape query on every surviving piece. */
final class SupportEnvelope {
    private SupportEnvelope() {}

    static double upperBound(World world, Entity owner, Box broad, int axis, double sign) {
        // Match the one-block search halo of vanilla's BlockCollisionSpliterator.
        int x0 = MathHelper.floor(broad.minX - 1e-7) - 1, x1 = MathHelper.floor(broad.maxX + 1e-7) + 1;
        int z0 = MathHelper.floor(broad.minZ - 1e-7) - 1, z1 = MathHelper.floor(broad.maxZ + 1e-7) + 1;
        int y0 = Math.max(world.getBottomY(), MathHelper.floor(broad.minY - 1e-7) - 1);
        int y1 = Math.min(world.getTopY() - 1, MathHelper.floor(broad.maxY + 1e-7) + 1);
        double highest = Double.NEGATIVE_INFINITY;
        var pos = new BlockPos.Mutable();
        var context = ShapeContext.of(owner);
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
            int startX = Math.max(x0, cx << 4), endX = Math.min(x1, (cx << 4) + 15);
            int startZ = Math.max(z0, cz << 4), endZ = Math.min(z1, (cz << 4) + 15);
            for (int cy = y0 >> 4; cy <= y1 >> 4; cy++) {
                var column = CubicAvailability.fullColumnAt(world, new D6ChunkPos(cx, cy, cz));
                if (column == null) return Double.POSITIVE_INFINITY;
                var section = column.getSection(world.getSectionIndex(cy << 4));
                if (section == null) return Double.POSITIVE_INFINITY;
                if (section.isEmpty()) continue;
                int startY = Math.max(y0, cy << 4), endY = Math.min(y1, (cy << 4) + 15);
                for (int y = startY; y <= endY; y++) for (int z = startZ; z <= endZ; z++)
                    for (int x = startX; x <= endX; x++) {
                        var state = section.getBlockState(x & 15, y & 15, z & 15);
                        if (state.isAir()) continue;
                        int coordinate = axis == 0 ? x : axis == 1 ? y : z;
                        double plane;
                        if (NaturalGeometry.usesLiveShape(state, column)) {
                            // The raster has a fixed outer domain. No need to reconstruct its
                            // neighbours, rasterize or intersect 32^3 bits to bound it.
                            plane = signedLimit(coordinate, sign);
                        } else {
                            // Fences, moving pistons and third-party shapes can exceed the
                            // unit cube. Do not infer their extent from the owning cell.
                            var shape = state.getCollisionShape(column, pos.set(x, y, z), context);
                            if (shape.isEmpty()) continue;
                            var box = shape.getBoundingBox();
                            double far = axis == 0 ? box.maxX : axis == 1 ? box.maxY : box.maxZ;
                            double near = axis == 0 ? box.minX : axis == 1 ? box.minY : box.minZ;
                            plane = sign > 0 ? coordinate + far : -coordinate - near;
                        }
                        highest = Math.max(highest, plane);
                    }
            }
        }
        return highest;
    }

    static double signedLimit(int coordinate, double sign) {
        return sign > 0 ? coordinate + HybridCellRaster.MAX : -coordinate - HybridCellRaster.MIN;
    }
}
