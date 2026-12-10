package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.ShapeContext;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

/** A transient support point on the server's actual terrain collider. */
public record GrappleAnchor(RegistryKey<World> dimension, int portalEpoch, BlockPos block, Vec3d point, Direction face) {
    private static final double CONTACT_PROBE = .002;

    public static GrappleAnchor acquire(ServerPlayerEntity player, Vec3d look, int portalEpoch) {
        double length = look.lengthSquared();
        if (!Double.isFinite(length) || length < 1e-8) return null;
        var world = player.getServerWorld();
        Vec3d eye = player.getEyePos();
        Vec3d target = eye.add(look.normalize().multiply(DescentMod.su(FlightSystem.HOOK_DIST)));
        Vec3d end = WorldEditSafety.loadedEnd(world, eye, target);
        if (eye.squaredDistanceTo(end) < 1e-8) return null;
        var hit = world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.COLLIDER,
            RaycastContext.FluidHandling.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK || hit.isInsideBlock()
            || !world.getWorldBorder().contains(hit.getBlockPos())) return null;
        return new GrappleAnchor(world.getRegistryKey(), portalEpoch, hit.getBlockPos().toImmutable(), hit.getPos(), hit.getSide());
    }

    public boolean supported(ServerPlayerEntity player, int activePortalEpoch) {
        var world = player.getServerWorld();
        if (portalEpoch != activePortalEpoch || !dimension.equals(world.getRegistryKey())
            || world.isOutOfHeightLimit(block) || !world.getWorldBorder().contains(block)
            || !WorldEditSafety.neighbourhoodLoaded(world, block)) return false;
        var state = WorldAccess.of(world).readIfLoaded(block).orElse(null);
        if (state == null || state.isAir()) return false;
        var shape = state.getCollisionShape(world, block, ShapeContext.of(player));
        Vec3d normal = Vec3d.of(face.getVector()).multiply(CONTACT_PROBE);
        var contact = shape.raycast(point.add(normal), point.subtract(normal), block);
        return contact != null && !contact.isInsideBlock() && contact.getSide() == face;
    }
}
