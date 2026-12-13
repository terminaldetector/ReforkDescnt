package com.terminaldetector.drmd.entity.mob;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.flight.FlightEnvironment;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import com.terminaldetector.drmd.world.geometry.ForgeTerrainData;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import com.terminaldetector.drmd.world.geometry.OrganicBlock;
import com.terminaldetector.drmd.world.gravity.ActorFrameMath;
import com.terminaldetector.drmd.world.gravity.ActorFrames;
import com.terminaldetector.drmd.world.gravity.GravityFields;
import com.terminaldetector.drmd.world.gravity.MoonGravity;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import net.minecraft.block.ShapeContext;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import java.util.List;

/** Three finite suspension probes. Reports support only, never changes the actor's pose or velocity. */
public final class TripodSupport {
    private TripodSupport() {}

    public record Foot(float offset, Vec3d normal) {}
    public record Sample(int mask, Foot rear, Foot left, Foot right, boolean known) {
        private Foot leg(int i) {
            return switch (i) {
                case 0 -> rear;
                case 1 -> left;
                case 2 -> right;
                default -> throw new IndexOutOfBoundsException(i);
            };
        }
        public float offset(int leg) { return leg(leg).offset(); }
        public Vec3d normal(int leg) { return leg(leg).normal(); }
    }

    private static final Foot FREE = new Foot(0, Vec3d.ZERO);
    private static final Sample UNKNOWN = new Sample(0, FREE, FREE, FREE, false);
    private static final Sample AIR = new Sample(0, FREE, FREE, FREE, true);
    private static final double EPS = 1e-7;
    // Keys include the entire material, carve and neighbour snapshot. No entity or world references.
    private static final LoadingCache<HybridMesh.Neighbourhood, List<HybridMesh.Face>> FACES =
        CacheBuilder.newBuilder().maximumSize(128).build(CacheLoader.from(key -> new HybridMesh(key).faces()));

    public static Vec3d up(TripodEntity actor) {
        var axis = ActorFrames.up(actor);
        return axis.lengthSquared() > .5 ? axis : ActorFrameMath.WORLD_UP;
    }

    /** Unloaded foot height is zero, positive offsets point away from the ground. */
    public static Vec3d foot(TripodEntity actor, int i) {
        if (i < 0 || i >= 3) throw new IndexOutOfBoundsException(i);
        double angle = i * (2 * Math.PI / 3) + Math.toRadians(actor.bodyYaw);
        double radius = actor.tripodClass().footRadius();
        var local = new Vec3d(Math.sin(angle) * radius, 0, -Math.cos(angle) * radius);
        if (ActorFrames.active(actor)) local = ActorFrameMath.toWorld(local, up(actor));
        return actor.getPos().add(local);
    }

    public static Sample sample(TripodEntity actor) {
        if (!(actor.getWorld() instanceof ServerWorld world) || !world.getServer().isOnThread()) return UNKNOWN;
        if (!actor.isAlive() || actor.hasVehicle() || actor.noClip || actor.hasNoGravity()) return AIR;
        var up = up(actor);
        var field = GravityFields.sample(world, actor.getPos());
        if (field != null && field.strength() >= .05f) {
            // The actor's hull must first pass the frame-change clearance check.
            if (field.upDir().dotProduct(up) < .95) return AIR;
        } else if (FlightEnvironment.ambientGravity(world, actor.getY()) <= 0) {
            var pull = MoonGravity.relativePull(world, actor.getPos());
            if (pull.lengthSquared() < 1e-8 || pull.normalize().dotProduct(up) > -.5) return AIR;
        } else if (up.y < .5) return AIR;

        double travel = Math.max(1.25, actor.tripodClass().height() * .09);
        var feet = new Foot[3];
        int mask = 0;
        for (int i = 0; i < feet.length; i++) {
            if (actor.legDamage(i) >= 1) { feet[i] = FREE; continue; }
            var centre = foot(actor, i);
            var probe = new Probe(centre, up, travel);
            if (!probe.cast(world, actor)) return UNKNOWN;
            feet[i] = probe.contact();
            if (feet[i] != FREE) mask |= 1 << i;
        }
        return mask == 0 ? AIR : new Sample(mask, feet[0], feet[1], feet[2], true);
    }

    private static final class Probe {
        private final Vec3d from, to, up;
        private final double travel;
        private double nearest = Double.POSITIVE_INFINITY;
        private Vec3d normal = Vec3d.ZERO;

        Probe(Vec3d centre, Vec3d up, double travel) {
            this.up = up;
            this.travel = travel;
            from = centre.add(up.multiply(travel + EPS));
            to = centre.subtract(up.multiply(travel + EPS));
        }

        Foot contact() {
            // A vertical obstacle cannot be ignored in favour of a floor behind it.
            if (normal.dotProduct(up) < .5) return FREE;
            return new Foot((float)(travel + EPS - nearest), normal);
        }

        void hit(double distance, Vec3d n) {
            if (distance < -EPS || distance > 2 * travel + 3 * EPS) return;
            if (distance < nearest - EPS || (Math.abs(distance - nearest) <= EPS
                    && n.dotProduct(up) > normal.dotProduct(up))) {
                nearest = distance;
                normal = n;
            }
        }

        boolean cast(ServerWorld world, TripodEntity actor) {
            Box ray = new Box(from, to);
            // Hybrid vertices can cross a block boundary by half a cell. Also require the
            // full 3x3x3 neighbourhood used by meshing before touching any world data.
            Box candidates = ray.expand(.5 + EPS);
            if (!loaded(world, candidates.expand(1))) return false;
            for (var body : BodySpatialIndex.query(world, ray.expand(EPS))) {
                var crossing = body.raycastLocal(from, to).orElse(null);
                if (crossing == null) continue;
                hit(from.distanceTo(to) * crossing.fraction(),
                    BoardingSystem.mc(body.rotation().rotate(crossing.normal())));
            }
            var context = ShapeContext.of(actor);
            for (BlockPos p : BlockPos.iterate(
                    BlockPos.ofFloored(candidates.minX, candidates.minY, candidates.minZ),
                    BlockPos.ofFloored(candidates.maxX, candidates.maxY, candidates.maxZ))) {
                var state = world.getBlockState(p);
                if (state.isAir()) continue;
                HybridTerrain.Data data = null;
                if (state.getBlock() instanceof OrganicBlock organic)
                    data = new HybridTerrain.Data(organic.source(), MicroGrid.FULL, true);
                else if (state.getBlock() instanceof CarvedBlock) {
                    data = ForgeTerrainData.at(world, p);
                    if (data == null) return false;
                } else if (NaturalGeometry.usesLiveShape(state, world))
                    data = new HybridTerrain.Data(state, MicroGrid.FULL, true);

                if (data == null) {
                    var shape = state.getCollisionShape(world, p, context);
                    if (shape.isEmpty()) continue;
                    var crossing = shape.raycast(from, to, p);
                    if (crossing != null) hit(from.distanceTo(crossing.getPos()),
                        crossing.isInsideBlock() ? Vec3d.ZERO : Vec3d.of(crossing.getSide().getVector()));
                } else {
                    var local = from.subtract(p.getX(), p.getY(), p.getZ());
                    // Same diagonal as HybridTerrainModel; avoid snapping feet to the 1/16 raster.
                    for (var face : FACES.getUnchecked(HybridTerrain.snapshot(world, p, data))) {
                        var v = face.vertices();
                        var a = vertex(v.get(0));
                        var c = vertex(v.get(2));
                        triangle(local, a, vertex(v.get(1)), c);
                        triangle(local, a, c, vertex(v.get(3)));
                    }
                }
            }
            return true;
        }

        private static Vec3d vertex(HybridMesh.Vertex v) {
            var p = v.position();
            return new Vec3d(p.x(), p.y(), p.z());
        }

        private void triangle(Vec3d start, Vec3d a, Vec3d b, Vec3d c) {
            Vec3d ab = b.subtract(a), ac = c.subtract(a);
            Vec3d n = ab.crossProduct(ac);
            double denominator = n.dotProduct(up);
            if (denominator < 1e-10) return;
            Vec3d delta = start.subtract(a);
            double distance = n.dotProduct(delta) / denominator;
            if (distance < -EPS || distance > nearest + EPS || distance > 2 * travel + 3 * EPS) return;
            Vec3d tangent = delta.crossProduct(up);
            double u = -ac.dotProduct(tangent) / denominator;
            double v = ab.dotProduct(tangent) / denominator;
            if (u < -EPS || v < -EPS || u + v > 1 + EPS) return;
            hit(distance, n.multiply(1 / Math.sqrt(n.lengthSquared())));
        }
    }

    private static boolean loaded(ServerWorld world, Box bounds) {
        if (!world.getWorldBorder().contains(bounds) || bounds.minY < world.getBottomY()
                || bounds.maxY >= world.getTopY()) return false;
        var access = WorldAccess.of(world);
        for (int x = MathHelper.floor(bounds.minX) >> 4; x <= MathHelper.floor(bounds.maxX) >> 4; ++x)
            for (int y = MathHelper.floor(bounds.minY) >> 4; y <= MathHelper.floor(bounds.maxY) >> 4; ++y)
                for (int z = MathHelper.floor(bounds.minZ) >> 4; z <= MathHelper.floor(bounds.maxZ) >> 4; ++z)
                    if (!access.isVolumeAvailable(new D6ChunkPos(x, y, z))) return false;
        return true;
    }
}
