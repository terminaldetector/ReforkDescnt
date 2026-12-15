package com.terminaldetector.drmd.physics;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.event.player.PlayerBlockBreakEvents;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import com.terminaldetector.drmd.weapon.projectile.ProjectileFramework;
import com.terminaldetector.drmd.weapon.projectile.ProjectileKind;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.contraption.CreateAssembly;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.micro.BlockDamage;
import com.terminaldetector.drmd.world.physics.BlastBarrel;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.*;

/** One impact per throw. BlockBody terrain contacts come from the real substep
 * solver. Lightweight actors use a short sweep over their actual movement. */
public final class GravityImpact {
    private static final Map<ServerWorld, State> WORLDS = new WeakHashMap<>();
    private static final int MAX_TRACKED = 64, MAX_EDITS = 8, LIFETIME = 50;

    private static final class State {
        final Map<UUID, Flight> flights = new LinkedHashMap<>();
        int tick, edits;
    }
    private record Flight(UUID owner, int entityId, int started, Vec3d from, Vec3d velocity, long epoch) {}
    private GravityImpact() {}

    public static void register() { ServerTickEvents.END_WORLD_TICK.register(GravityImpact::tick); }

    /** The existing orb mesh and projectile sweep also travel through native portals.
     * Resolve all material contact here so the generic energy-melt effect cannot run. */
    public static boolean sphere(ServerPlayerEntity player) {
        var world = player.getServerWorld();
        if (!player.isAlive() || player.isSpectator() || !world.getServer().isOnThread()) return false;
        var direction = WeaponCore.aimDir(player).normalize();
        var start = player.getEyePos();
        if (!WorldEditSafety.loadedSegment(world, start, start.add(direction))) return false;
        var cfg = ProjectileFramework.config(ProjectileKind.GRAVITY_SPHERE, player, start, direction);
        cfg.dmgClass = DamageClass.KINETIC;
        cfg.directDamage = cfg.splashDamage = cfg.splashRadius = 0;
        cfg.speedIsSourceUnits = false;
        cfg.speed = (float)(GravyPhysics.Mode.RAIL.launchSpeed() / 20);
        cfg.mass = 2;
        cfg.onHit = hit -> {
            if (!(hit.projectile().getOwnerLiving() instanceof ServerPlayerEntity owner)
                    || owner.getWorld() != world || owner.isSpectator()) return;
            var velocity = hit.projectile().getVelocity().multiply(20);
            if (hit.isBlock()) {
                var pos = BlockPos.ofFloored(hit.hitPos().subtract(hit.hitNormal().multiply(.001)));
                chip(owner, pos, hit.hitPos(), GravityImpactScale.of(cfg.mass, 1.25,
                        -velocity.dotProduct(hit.hitNormal())).chip());
            } else if (hit.hitEntity() != null) {
                double closing = velocity.subtract(velocity(hit.hitEntity())).dotProduct(velocity.normalize());
                damage(owner, hit.hitEntity(), hit.hitPos(), velocity,
                        GravityImpactScale.of(cfg.mass, 1.25, closing).damage());
            }
        };
        return WeaponCore.fireProjectile(cfg) != null;
    }

    private static Vec3d centre(Entity e) {
        return e instanceof PhysicsTarget p ? p.physicsCentre() : e.getBoundingBox().getCenter();
    }
    private static Vec3d velocity(Entity e) {
        return e instanceof PhysicsTarget p ? p.physicsVelocity() : e.getVelocity().multiply(20);
    }
    private static long epoch(Entity e) { return e instanceof BlockBodyEntity b ? b.portalEpoch() : 0; }
    private static double density(Entity e, double mass) {
        if (e instanceof BlockBodyEntity body) return mass / Math.max(1, body.cells().size());
        var box = e.getBoundingBox();
        return mass / Math.max(.5, box.getLengthX() * box.getLengthY() * box.getLengthZ());
    }

    public static void launched(ServerPlayerEntity player, Entity target) {
        var world = player.getServerWorld();
        if (!world.getServer().isOnThread() || target.getWorld() != world || target.isRemoved()) return;
        var state = WORLDS.computeIfAbsent(world, w -> new State());
        if (state.flights.size() >= MAX_TRACKED && !state.flights.containsKey(target.getUuid())) return;
        state.flights.put(target.getUuid(), new Flight(player.getUuid(), target.getId(), world.getServer().getTicks(),
                centre(target), velocity(target), epoch(target)));
    }

    private static ServerPlayerEntity actor(ServerWorld world, Entity target, Flight flight) {
        if (target == null || flight == null || target.getId() != flight.entityId || !target.isAlive()
                || world.getServer().getTicks() - flight.started > LIFETIME || GravyPhysics.held(target.getUuid())) return null;
        var owner = world.getServer().getPlayerManager().getPlayer(flight.owner);
        return owner != null && owner.getWorld() == world && owner.isAlive() && !owner.isSpectator() ? owner : null;
    }

    public static ServerPlayerEntity pilot(BlockBodyEntity body) {
        if (!(body.getWorld() instanceof ServerWorld world)) return null;
        var state = WORLDS.get(world);
        return state == null ? null : actor(world, body, state.flights.get(body.getUuid()));
    }

    public static boolean terrain(BlockBodyEntity body, BlockPos pos, Vec3d point, double speed) {
        var player = pilot(body);
        if (player == null) return false;
        WORLDS.get(player.getServerWorld()).flights.remove(body.getUuid());
        impact(player, body, null, pos, point, speed);
        return true;
    }

    private static void tick(ServerWorld world) {
        var state = WORLDS.get(world);
        if (state == null || state.flights.isEmpty()) return;
        for (var token : List.copyOf(state.flights.keySet())) {
            var flight = state.flights.get(token);
            var target = world.getEntity(token);
            var owner = actor(world, target, flight);
            if (owner == null) { state.flights.remove(token, flight); continue; }
            var at = centre(target);
            var motion = at.subtract(flight.from);
            var speed = flight.velocity.length();
            if (flight.epoch == epoch(target) && !GravityMobMotion.crossedThisTick(target)
                    && speed >= 8 && motion.lengthSquared() <= 36
                    && contact(world, state, owner, target, flight, at)) {
                state.flights.remove(token, flight);
                continue;
            }
            var next = velocity(target);
            if (!Double.isFinite(next.lengthSquared()) || next.lengthSquared() < 4)
                state.flights.remove(token, flight);
            else state.flights.replace(token, flight, new Flight(flight.owner, flight.entityId, flight.started,
                    at, next, epoch(target)));
        }
    }

    private static boolean contact(ServerWorld world, State state, ServerPlayerEntity owner, Entity thrown,
                                   Flight shot, Vec3d at) {
        double radius = Math.clamp(thrown.getWidth() * .5, .12, .8);
        var end = at;
        if (!(thrown instanceof BlockBodyEntity) && (thrown.horizontalCollision || thrown.verticalCollision)) {
            // Vanilla stops the centre short of the touched wall or floor.
            var direction = shot.velocity.normalize();
            double reach = Math.abs(direction.y) > .7 ? thrown.getHeight() * .5 : radius;
            end = at.add(direction.multiply(reach + .04));
        }
        if (shot.from.squaredDistanceTo(end) < 1e-9 || !WorldEditSafety.loadedSegment(world, shot.from, end)) return false;
        var hit = world.raycast(new RaycastContext(shot.from, end, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, thrown));
        boolean wall = hit.getType() == HitResult.Type.BLOCK;
        if (wall) end = hit.getPos();
        Entity victim = null;
        Vec3d point = null;
        double nearest = Double.POSITIVE_INFINITY;
        int tested = 0;
        for (var other : BodySpatialIndex.otherEntities(world, thrown, new Box(shot.from, end).expand(radius),
                e -> e != owner && e != thrown && e.isAlive() && !e.isSpectator()
                        && (e instanceof LivingEntity || e instanceof PhysicsTarget) && !state.flights.containsKey(e.getUuid()))) {
            if (++tested > 24) break;
            if (!enemy(owner, other)) continue;
            var contact = other instanceof PhysicsTarget physical ? physical.physicsRaycast(shot.from, end)
                    : other.getBoundingBox().expand(radius).raycast(shot.from, end);
            if (contact.isEmpty()) continue;
            double distance = shot.from.squaredDistanceTo(contact.get());
            if (distance < nearest) { nearest = distance; victim = other; point = contact.get(); }
        }
        if (victim != null) {
            var relative = shot.velocity.subtract(velocity(victim));
            double closing = relative.dotProduct(shot.velocity.normalize());
            if (closing < 8) return false;
            impact(owner, thrown, victim, BlockPos.ofFloored(point), point, closing);
            return true;
        }
        if (!wall || thrown instanceof BlockBodyEntity) return false;
        double normalSpeed = -shot.velocity.dotProduct(Vec3d.of(hit.getSide().getVector()));
        if (normalSpeed < 8) return false;
        impact(owner, thrown, null, hit.getBlockPos(), hit.getPos(), normalSpeed);
        return true;
    }

    private static boolean enemy(ServerPlayerEntity owner, Entity other) {
        return other != owner && !owner.isTeammate(other)
                && (!(other instanceof PlayerEntity player) || !player.isCreative() && owner.shouldDamagePlayer(player));
    }

    private static void impact(ServerPlayerEntity owner, Entity thrown, Entity victim, BlockPos pos,
                               Vec3d point, double speed) {
        var world = owner.getServerWorld();
        if (!WorldEditSafety.mayChange(world, pos, owner) || !owner.canModifyAt(world, pos)) return;
        if (thrown instanceof BlockBodyEntity body && body.cells().size() == 1
                && body.cells().getFirst().state().isOf(ModWorldBlocks.BLAST_BARREL)) {
            body.discard();
            BlastBarrel.burst(world, point, owner);
            return;
        }
        double mass = GravyPhysics.massOf(thrown);
        var scale = GravityImpactScale.of(mass, density(thrown, mass), speed);
        if (victim != null) damage(owner, victim, point, point.subtract(centre(thrown)), scale.damage());
        else chip(owner, pos, point, scale.chip());
        if (thrown instanceof LivingEntity && enemy(owner, thrown))
            WeaponCore.directDamage(owner, thrown, scale.damage() * .45f, DamageClass.KINETIC);
    }

    private static void damage(ServerPlayerEntity owner, Entity victim, Vec3d point, Vec3d direction, float damage) {
        if (!enemy(owner, victim)) return;
        if (victim instanceof PhysicsTarget physical) physical.weaponHit(point, direction, damage);
        if (victim instanceof LivingEntity) WeaponCore.directDamage(owner, victim, damage, DamageClass.KINETIC);
    }

    private static void chip(ServerPlayerEntity owner, BlockPos pos, Vec3d point, float amount) {
        var world = owner.getServerWorld();
        if (amount <= 0 || !PhysicsProfileState.expanded(world) || !WorldEditSafety.mayChange(world, pos, owner)
                || !owner.canModifyAt(world, pos)) return;
        var budget = WORLDS.computeIfAbsent(world, w -> new State());
        int now = world.getServer().getTicks();
        if (budget.tick != now) { budget.tick = now; budget.edits = 0; }
        if (budget.edits >= MAX_EDITS) return;
        var state = WorldAccess.of(world).readIfLoaded(pos).orElse(null);
        if (state == null || state.getHardness(world, pos) > 6 || CreateAssembly.protectedComponent(state)
                || !BlockDamage.isDamageable(world, pos, state)) return;
        budget.edits++;
        if (!PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(world, owner, pos, state, world.getBlockEntity(pos))
                || owner.getWorld() != world || WorldAccess.of(world).readIfLoaded(pos).orElse(null) != state
                || !WorldEditSafety.mayChange(world, pos, owner) || !owner.canModifyAt(world, pos)) return;
        BlockDamage.hit(world, pos, point, amount);
    }
}
