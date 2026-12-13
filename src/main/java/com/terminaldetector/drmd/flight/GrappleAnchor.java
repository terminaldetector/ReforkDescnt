package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.hyrender.core.CellAddress;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import net.minecraft.block.Block;
import net.minecraft.block.ShapeContext;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

/** A transient terrain grip. Store local coordinates and the collider's outward face in its own frame. */
public record GrappleAnchor(RegistryKey<World> dimension, int portalEpoch, BlockPos block, Vec3d localPoint,
                            Direction face, Block material, long generation, CellSnapshot snapshot) {
    private static final double CONTACT_PROBE = .002;
    private static final double CONTACT_EPSILON_SQUARED = 1e-12;

    public GrappleAnchor {
        block = block.toImmutable();
    }

    /** An unbound ray hit must pass refresh before it can pull a player. */
    public GrappleAnchor(RegistryKey<World> dimension, int portalEpoch, BlockPos block, Vec3d point, Direction face) {
        this(dimension, portalEpoch, block, point.subtract(Vec3d.of(block)), face, null, 0, null);
    }

    public Vec3d point() { return localPoint.add(block.getX(), block.getY(), block.getZ()); }
    public Vec3d normal() { return Vec3d.of(face.getVector()); }
    public long revision() { return snapshot == null ? 0 : snapshot.revision(); }
    public CellAddress owner() { return new CellAddress(generation, block.getX(), block.getY(), block.getZ()); }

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
        if (hit.getType() != HitResult.Type.BLOCK || hit.isInsideBlock()) return null;
        return new GrappleAnchor(world.getRegistryKey(), portalEpoch, hit.getBlockPos(), hit.getPos(), hit.getSide())
                .refresh(player, portalEpoch);
    }

    public boolean supported(ServerPlayerEntity player, int activePortalEpoch) {
        return refresh(player, activePortalEpoch) != null;
    }

    /** Rebind a surviving grip to the committed revision or release it before applying a pull. */
    public GrappleAnchor refresh(ServerPlayerEntity player, int activePortalEpoch) {
        var world = player.getServerWorld();
        if (portalEpoch != activePortalEpoch || !dimension.equals(world.getRegistryKey())
            || world.isOutOfHeightLimit(block) || !world.getWorldBorder().contains(block)
            || !WorldEditSafety.neighbourhoodLoaded(world, block)) return null;
        var state = WorldAccess.of(world).readIfLoaded(block).orElse(null);
        if (state == null || state.isAir()) return null;

        Block source;
        CellSnapshot current = null;
        long binding = 0; // ordinary palette entry, may become a carved cell on the first cut
        if (state.getBlock() instanceof CarvedBlock) {
            if (!(world.getBlockEntity(block) instanceof CarvedBlockEntity piece) || piece.isRemoved()) return null;
            source = piece.source().getBlock();
            current = piece.geometry();
            binding = piece.address().generation();
            // Only an authored cold lattice is independent of its neighbours. A rounded
            // collider can change shape after an edit next door even at the same revision.
            if (material == source && generation == binding && snapshot == current
                    && piece.authoredRigid() && !piece.organic()) return this;
        } else {
            source = OrganicMaterials.materialSource(state).getBlock();
        }
        if (material != null && material != source) return null;
        if (generation != 0 && (current == null || generation != binding || current.revision() < revision())) return null;
        if (!matches(state.getCollisionShape(world, block, ShapeContext.of(player)))) return null;
        if (source == material && snapshot == current && binding == generation) return this;
        return new GrappleAnchor(dimension, portalEpoch, block, localPoint, face, source, binding, current);
    }

    /** A nearby parallel surface is not the original handhold. Probe in block-local doubles. */
    boolean matches(VoxelShape shape) {
        Vec3d delta = normal().multiply(CONTACT_PROBE);
        var contact = shape.raycast(localPoint.add(delta), localPoint.subtract(delta), BlockPos.ORIGIN);
        return contact != null && !contact.isInsideBlock() && contact.getSide() == face
                && contact.getPos().squaredDistanceTo(localPoint) <= CONTACT_EPSILON_SQUARED;
    }
}
