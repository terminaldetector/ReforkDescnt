package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.network.TerrainImpactSync;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.compat.CubicTerrainEdits;
import com.terminaldetector.drmd.world.event.TerrainImpactRecord;
import com.terminaldetector.drmd.world.event.WorldEventState;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.micro.BlockDamage;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.WeakHashMap;

/** Turns a resolved game collision into a bounded edit through the existing HyRender damage path. */
final class OrbitalImpact {
    private static final double MIN_CLOSING_SPEED = 8;
    private static final int EDITS_PER_WORLD_TICK = 8;
    private static final double MAX_SCUFF_LENGTH = 2;
    private static final WeakHashMap<ServerWorld, Budget> BUDGETS = new WeakHashMap<>();

    final BlockPos.Mutable candidate = new BlockPos.Mutable();
    private final Entity actor;
    private final Vec3 structuralDown;
    private Contact contact;

    private record Contact(BlockPos block, Vec3d point, Vec3d normal, Vec3d tangent, double closingSpeed) {}

    private static final class Budget {
        long tick = Long.MIN_VALUE;
        int edits;
    }

    OrbitalImpact(Entity actor) {
        this(actor, null);
    }

    OrbitalImpact(Entity actor, Vec3 structuralDown) {
        this.actor = actor;
        this.structuralDown = structuralDown;
    }

    boolean pending() {
        return contact != null;
    }

    void capture(Vec3 point, Vec3 normal, Vec3 pointVelocity) {
        if (structuralDown!=null && normal.dot(structuralDown)>-.5) return;
        double closingSpeed = -pointVelocity.dot(normal);
        if (Double.isFinite(closingSpeed) && closingSpeed >= MIN_CLOSING_SPEED) {
            var tangent = pointVelocity.plus(normal.scaled(closingSpeed));
            contact = new Contact(candidate.toImmutable(), vector(point), vector(normal), vector(tangent), closingSpeed);
        }
    }

    void apply(ServerWorld world, BlockBodyEntity body) {
        if (contact == null || actor.getWorld() != world) return;
        if (com.terminaldetector.drmd.physics.GravityImpact.terrain(body, contact.block(), contact.point(), contact.closingSpeed())) return;
        if (!PhysicsProfileState.expanded(world)) return;
        var budget = BUDGETS.computeIfAbsent(world, ignored -> new Budget());
        long tick = world.getTime();
        if (budget.tick != tick) {
            budget.tick = tick;
            budget.edits = 0;
        }
        if (budget.edits >= EDITS_PER_WORLD_TICK) return;

        boolean structural = structuralDown!=null;
        var hit = contact;
        var start = hit.point();
        var tangent = hit.tangent();
        // Falling structures stress just the resolved support. They share the world
        // edit budget with orbital debris and cannot plough a trench while sliding.
        double length = structural ? 0 : Math.min(MAX_SCUFF_LENGTH, tangent.length() * .05);
        var end = start.add(tangent.normalize().multiply(length));
        double scale = structural ? Math.sqrt(body.physics().mass()) * .35 : 1.2;
        float damage = (float) Math.min(24, hit.closingSpeed() * scale);
        // Every touched block clips the same capsule against the current material. A solver retry
        // or a longer diagonal traversal never applies a second bite to the first block.
        budget.edits++;
        if (!mayChange(world, hit.block())
                || !BlockDamage.carveSurfaceStroke(world, hit.block(), start, end, damage)) return;
        var changed = new ArrayList<BlockPos>(4);
        changed.add(hit.block());
        if (length >= 1e-6) extend(world, budget, hit, end, damage, changed);

        if (!structural) {
            WorldEventState.get(world).recordImpact(world.getTime(), body.getUuid(), body.orbitalConstructionId(),
                    body.shapeRevision(), changed, TerrainImpactRecord.Kind.DEBRIS);
            TerrainImpactSync.changed(world);
        }
        var cubes = new HashSet<D6ChunkPos>();
        for (var pos : changed) {
            var cube = D6ChunkPos.ofBlock(pos.getX(), pos.getY(), pos.getZ());
            if (cubes.add(cube)) CubicTerrainEdits.changed(world, cube);
        }
    }

    private boolean mayChange(ServerWorld world, BlockPos pos) {
        if (!WorldEditSafety.mayChange(world, pos, actor) || !actor.canModifyAt(world, pos)) return false;
        if (actor instanceof BlockBodyEntity && !WorldEditSafety.permitsNaturalDebris(world, pos)) return false;
        if (structuralDown==null) return true;
        var state = world.getBlockState(pos);
        if (StructuralMaterials.wet(state)) return false;
        if (state.getBlock() instanceof CarvedBlock)
            return world.getBlockEntity(pos) instanceof CarvedBlockEntity cut && cut.transferableRigid();
        return !state.hasBlockEntity() && !CreateAssembly.protectedComponent(state)
                && CarvedBlock.constructionMaterial(state);
    }

    private void extend(ServerWorld world, Budget budget, Contact hit, Vec3d end, float damage, List<BlockPos> changed) {
        var start = hit.point();

        // A contact can lie exactly on the grid boundary. Start traversal in its known SAT block.
        var interior = clampToBlock(start, hit.block());
        BlockView.raycast(interior, interior.add(end.subtract(start)), hit, (ignored, pos) -> {
            if (pos.equals(hit.block())) return null;
            if (budget.edits >= EDITS_PER_WORLD_TICK) return Boolean.FALSE;
            budget.edits++;
            if (!mayChange(world, pos) || !onSurface(world, pos, hit, end)
                    || !BlockDamage.carveSurfaceStroke(world, pos, start, end, damage)) return Boolean.FALSE;
            changed.add(pos.toImmutable());
            return null;
        }, ignored -> Boolean.TRUE);
    }

    private boolean onSurface(ServerWorld world, BlockPos pos, Contact hit, Vec3d end) {
        var line = end.subtract(hit.point());
        double t = MathHelper.clamp(Vec3d.ofCenter(pos).subtract(hit.point()).dotProduct(line) / line.lengthSquared(), 0, 1);
        var sample = clampToBlock(hit.point().add(line.multiply(t)), pos);
        var offset = hit.normal().multiply(.5);
        var from = sample.add(offset);
        var to = sample.subtract(offset);
        if (!WorldEditSafety.loadedSegment(world, from, to)) return false;
        var surface = world.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, actor));
        return surface.getType() == HitResult.Type.BLOCK && surface.getBlockPos().equals(pos);
    }

    private static Vec3d clampToBlock(Vec3d point, BlockPos pos) {
        return new Vec3d(MathHelper.clamp(point.x, pos.getX() + .0001, pos.getX() + .9999),
                MathHelper.clamp(point.y, pos.getY() + .0001, pos.getY() + .9999),
                MathHelper.clamp(point.z, pos.getZ() + .0001, pos.getZ() + .9999));
    }

    private static Vec3d vector(Vec3 v) {
        return new Vec3d(v.x(), v.y(), v.z());
    }
}
