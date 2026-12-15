package com.terminaldetector.drmd.world.portal;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6PortalTransform;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.build.PlacementTransaction;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;

/** A group crossing a tiled surface needs real, reciprocally linked cells under each
 * projected shape. Internal seams have no frame. Empty cutouts remain impermeable. */
final class PortalTileOpening {
    private static final int LIMIT = PlacementTransaction.MAX_CELLS / 2;
    private static final Vec3 EPS = new Vec3(1e-7, 1e-7, 1e-7);
    private final HashSet<BlockPos> verified = new HashSet<>();
    private final ServerWorld world;
    private final D6PortalTransform transform;
    private final Direction from, to;
    private final Vec3 source;

    PortalTileOpening(ServerWorld world, D6PortalTransform transform) {
        this.world = world;
        this.transform = transform;
        from = Direction.getFacing(PortalTransfer.mc(transform.sourceNormal()));
        to = Direction.getFacing(PortalTransfer.mc(transform.destNormal()));
        source = transform.sourcePoint().minus(transform.sourceNormal().scaled(.5));
    }

    private BlockPos tile(Vec3 p) {
        return BlockPos.ofFloored(from.getOffsetX() == 0 ? p.x() : source.x(),
                from.getOffsetY() == 0 ? p.y() : source.y(),
                from.getOffsetZ() == 0 ? p.z() : source.z());
    }

    boolean fits(OrientedBox shape, Vec3 remainder) {
        var bounds = shape.bounds();
        var a = tile(bounds.min().minus(remainder).plus(EPS));
        var b = tile(bounds.max().minus(remainder).minus(EPS));
        long count = (1L + b.getX() - a.getX()) * (1L + b.getY() - a.getY()) * (1L + b.getZ() - a.getZ());
        if (count < 1 || count > LIMIT) return false;
        for (var p : BlockPos.iterate(a, b)) {
            if (verified.contains(p)) continue;
            if (verified.size() == LIMIT) return false;
            var offset = PortalTransfer.pure(Vec3d.ofCenter(p)).minus(source);
            var centre = transform.destPoint().minus(transform.destNormal().scaled(.5))
                    .plus(transform.transformVelocity(offset));
            var partner = BlockPos.ofFloored(PortalTransfer.mc(centre));
            if (!PortalTravel.matchingTile(world, p, from, partner, to)) return false;
            verified.add(p.toImmutable());
        }
        return true;
    }
}
