package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.hyrender.core.CellAddress;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BlockBodyWorldAccess;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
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
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.UUID;

import static com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem.mc;
import static com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem.pure;

/** A transient terrain or hull grip. The block, contact offset and face always use the owner's grid. */
public record GrappleAnchor(RegistryKey<World> dimension, int portalEpoch, BlockPos block, Vec3d localPoint,
                            Direction face, Block material, long generation, CellSnapshot snapshot, Mount mount) {
    /** The world-space sample expires before the next pull. Never retain the entity or its world. */
    public record Mount(UUID body, long portalEpoch, long revision, Vec3d point, Vec3d normal) {}
    private static final double CONTACT_PROBE = .002;
    private static final double CONTACT_EPSILON_SQUARED = 1e-12;

    public GrappleAnchor {
        block = block.toImmutable();
    }

    public GrappleAnchor(RegistryKey<World> dimension, int portalEpoch, BlockPos block, Vec3d localPoint,
                         Direction face, Block material, long generation, CellSnapshot snapshot) {
        this(dimension, portalEpoch, block, localPoint, face, material, generation, snapshot, null);
    }

    /** An unbound ray hit must pass refresh before it can pull a player. */
    public GrappleAnchor(RegistryKey<World> dimension, int portalEpoch, BlockPos block, Vec3d point, Direction face) {
        this(dimension, portalEpoch, block, point.subtract(Vec3d.of(block)), face, null, 0, null);
    }

    private Vec3d gridPoint() { return localPoint.add(block.getX(), block.getY(), block.getZ()); }
    public Vec3d point() { return mount == null ? gridPoint() : mount.point(); }
    public Vec3d normal() { return mount == null ? Vec3d.of(face.getVector()) : mount.normal(); }
    public long revision() { return mount != null ? mount.revision() : snapshot == null ? 0 : snapshot.revision(); }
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
        boolean terrain = hit.getType() == HitResult.Type.BLOCK;
        if (terrain && hit.isInsideBlock()) return null;
        // Clip the broadphase at terrain. Resolve the block address only on the nearest
        // hull, with a tiny probe instead of sorting every cell along a diagonal ray.
        Vec3d limit = terrain ? hit.getPos() : end;
        BlockBodyEntity nearest = null;
        Vec3d contact = null, outward = null;
        double fraction = terrain ? 1.0 - 1e-7 : Double.POSITIVE_INFINITY;
        for (var body : BodySpatialIndex.query(world, new Box(eye, limit).expand(1e-6))) {
            var local = body.raycastLocal(eye, limit).orElse(null);
            if (local == null || local.fraction() >= fraction) continue;
            if (local.inside()) return null;
            nearest = body;
            fraction = local.fraction();
            contact = mc(local.point());
            outward = mc(local.normal());
        }
        if (nearest != null) {
            var surface = probe(nearest, contact, outward);
            if (surface == null || surface.inside()) return null;
            var point = nearest.localToWorld(mc(surface.localPoint()));
            if (!available(world, point)) return null;
            var pos = surface.localBlock();
            var source = OrganicMaterials.materialSource(nearest.getLocalBlock(pos)).getBlock();
            var mount = new Mount(nearest.getUuid(), nearest.portalEpoch(), surface.revision(),
                    point, mc(nearest.rotation().rotate(surface.localNormal())));
            return new GrappleAnchor(world.getRegistryKey(), portalEpoch, pos,
                    mc(surface.localPoint()).subtract(Vec3d.of(pos)), surface.localFace(), source,
                    incarnation(nearest), nearest.localCut(pos), mount);
        }
        if (!terrain) return null;
        return new GrappleAnchor(world.getRegistryKey(), portalEpoch, hit.getBlockPos(), hit.getPos(), hit.getSide())
                .refresh(player, portalEpoch);
    }

    public boolean supported(ServerPlayerEntity player, int activePortalEpoch) {
        return refresh(player, activePortalEpoch) != null;
    }

    /** Rebind a surviving grip to the committed revision or release it before applying a pull. */
    public GrappleAnchor refresh(ServerPlayerEntity player, int activePortalEpoch) {
        var world = player.getServerWorld();
        if (portalEpoch != activePortalEpoch || !dimension.equals(world.getRegistryKey())) return null;
        if (mount != null) return follow(world);
        if (world.isOutOfHeightLimit(block) || !world.getWorldBorder().contains(block)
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

    // Negative generations cannot alias terrain cells. An entity reloaded with the
    // same saved UUID receives a new runtime ID and cannot inherit this session's grip.
    private static long incarnation(BlockBodyEntity body) {
        return ~Integer.toUnsignedLong(body.getId());
    }

    private static boolean available(World world, Vec3d point) {
        var pos = BlockPos.ofFloored(point);
        return !world.isOutOfHeightLimit(pos) && world.getWorldBorder().contains(pos)
                && WorldEditSafety.neighbourhoodLoaded(world, pos);
    }

    private static BlockBodyWorldAccess.BodyHit probe(BlockBodyEntity body, Vec3d point, Vec3d normal) {
        Vec3d delta = normal.multiply(CONTACT_PROBE);
        // Express the ray in the grid frame itself. A trip to world space and back
        // can shift the chosen side of a quarter-cell seam at planetary coordinates.
        return new BlockBodyWorldAccess(body).raycastBlockBody(point.add(delta), point.subtract(delta),
                body.localCentre(), Quat.IDENTITY).orElse(null);
    }

    private GrappleAnchor follow(World world) {
        var body = BodySpatialIndex.find(world, mount.body()).orElse(null);
        if (body == null || generation != incarnation(body) || body.portalEpoch() != mount.portalEpoch()
                || body.shapeRevision() < revision()) return null;
        var local = gridPoint();
        var point = body.localToWorld(local);
        if (!available(world, point)) return null;
        var outward = Vec3d.of(face.getVector());
        var normal = mc(body.rotation().rotate(pure(outward)));
        if (body.shapeRevision() != revision()) {
            // Re-probe the compound, not just the old block. A neighbour may now
            // cover the face, or the contact may have moved to a detached island.
            var state = body.getLocalBlock(block);
            if (state.isAir() || OrganicMaterials.materialSource(state).getBlock() != material
                    || !matches(probe(body, local, outward), body.localCut(block))) return null;
        } else if (mount.point().equals(point) && mount.normal().equals(normal)) return this;
        var next = new Mount(mount.body(), mount.portalEpoch(), body.shapeRevision(), point, normal);
        return new GrappleAnchor(dimension, portalEpoch, block, localPoint, face, material,
                generation, body.localCut(block), next);
    }

    boolean matches(BlockBodyWorldAccess.BodyHit hit, CellSnapshot current) {
        if (hit == null || hit.inside() || !block.equals(hit.localBlock()) || face != hit.localFace()
                || hit.revision() < revision()) return false;
        if (snapshot != null && (current == null || current.revision() < snapshot.revision()
                || (current.mask() & ~snapshot.mask()) != 0)) return false;
        return gridPoint().squaredDistanceTo(mc(hit.localPoint())) <= CONTACT_EPSILON_SQUARED;
    }

    /** A nearby parallel surface is not the original handhold. Probe in block-local doubles. */
    boolean matches(VoxelShape shape) {
        Vec3d delta = normal().multiply(CONTACT_PROBE);
        var contact = shape.raycast(localPoint.add(delta), localPoint.subtract(delta), BlockPos.ORIGIN);
        return contact != null && !contact.isInsideBlock() && contact.getSide() == face
                && contact.getPos().squaredDistanceTo(localPoint) <= CONTACT_EPSILON_SQUARED;
    }
}
