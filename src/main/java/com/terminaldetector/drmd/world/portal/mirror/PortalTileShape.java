package com.terminaldetector.drmd.world.portal.mirror;

import com.terminaldetector.drmd.client.portal.PortalTransform;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Match a shape by translation after applying the same rigid rotation as the portal camera.
 * The two clicks may land on arbitrary tiles. No rectangular fill or packed world coordinates. */
final class PortalTileShape {
    private PortalTileShape() {}

    static Map<BlockPos, BlockPos> match(Set<BlockPos> source, Direction from, Set<BlockPos> target, Direction to) {
        if (source.isEmpty() || source.size() != target.size()) return Map.of();
        var rotation = PortalTransform.cameraRotation(normal(from), normal(to));
        var origin = source.iterator().next();
        var turned = new HashMap<BlockPos, BlockPos>();
        for (BlockPos p : source) {
            if (target.contains(p)) return Map.of();
            var local = p.subtract(origin);
            var v = rotation.rotate(new Vec3(local.getX(), local.getY(), local.getZ()));
            var offset = new BlockPos((int)Math.round(v.x()), (int)Math.round(v.y()), (int)Math.round(v.z()));
            if (turned.put(offset, p) != null) return Map.of();
        }
        var shift = minimum(target).subtract(minimum(turned.keySet()));
        var result = new HashMap<BlockPos, BlockPos>();
        for (var pair : turned.entrySet()) {
            var dest = pair.getKey().add(shift);
            if (!target.contains(dest)) return Map.of();
            result.put(pair.getValue(), dest);
        }
        return result;
    }

    private static BlockPos minimum(Set<BlockPos> cells) {
        int x = Integer.MAX_VALUE, y = x, z = x;
        for (var cell : cells) {
            x = Math.min(x, cell.getX());
            y = Math.min(y, cell.getY());
            z = Math.min(z, cell.getZ());
        }
        return new BlockPos(x, y, z);
    }

    private static Vec3 normal(Direction d) {
        return new Vec3(d.getOffsetX(), d.getOffsetY(), d.getOffsetZ());
    }
}
