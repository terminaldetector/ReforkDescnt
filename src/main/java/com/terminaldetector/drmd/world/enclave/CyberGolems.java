package com.terminaldetector.drmd.world.enclave;

import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.forge.entity.event.v1.ServerLivingEntityEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerEntityEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.level.DistrictSettlement;
import com.terminaldetector.drmd.world.level.WorldInclusion;
import com.terminaldetector.drmd.world.warp.ShapeArchonCore;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Vanilla still owns targeting, anger, melee, trading interactions, repair and movement collision.
 * The server only adds actions to guards with a synchronized, persistent health modifier. */
public final class CyberGolems {
    private static final CyberGolemKind[] KINDS = CyberGolemKind.values();
    private static final Map<ServerWorld, LinkedHashMap<UUID, Guard>> ACTIVE = new WeakHashMap<>();
    private static final class Guard {
        long nextAction, liftUntil, nextAlert;
    }
    private CyberGolems() {}

    public static CyberGolemKind kind(IronGolemEntity golem) {
        var hp = golem.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
        if (hp != null) for (var kind : KINDS) if (hp.hasModifier(kind.marker)) return kind;
        return null;
    }

    public static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (!(entity instanceof IronGolemEntity golem) || golem.isPlayerCreated() || !golem.isAlive()) return;
            var variant = kind(golem);
            if (variant == null) {
                for (var entry : KINDS) if (golem.getCommandTags().contains(entry.tag)) variant = entry;
                if (variant == null) variant = villageGuard(world, golem);
                if (variant == null || !install(golem, variant)) return;
            }
            ACTIVE.computeIfAbsent(world, ignored -> new LinkedHashMap<>()).putIfAbsent(golem.getUuid(), new Guard());
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            if (entity instanceof IronGolemEntity && ACTIVE.containsKey(world)) ACTIVE.get(world).remove(entity.getUuid());
        });
        ServerWorldEvents.UNLOAD.register((server, world) -> ACTIVE.remove(world));
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof IronGolemEntity golem && !golem.isPlayerCreated() && kind(golem) == CyberGolemKind.ARCHON)
                ShapeArchonCore.drop(golem);
        });
        ServerTickEvents.END_WORLD_TICK.register(CyberGolems::tick);
    }

    private static CyberGolemKind villageGuard(ServerWorld world, IronGolemEntity golem) {
        if (golem.getType() != EntityType.IRON_GOLEM || golem.hasCustomName() || !golem.getCommandTags().isEmpty()
                || !world.getRegistryKey().equals(World.OVERWORLD) || golem.isAiDisabled()) return null;
        var reason = golem.getSpawnType();
        if (reason != SpawnReason.MOB_SUMMONED && reason != SpawnReason.STRUCTURE) return null;
        var policy = WorldInclusion.policy(world, golem.getBlockPos());
        if (policy == null || policy.suppressed(EntityType.IRON_GOLEM)) return null;
        if (world.getEntitiesByClass(VillagerEntity.class, golem.getBoundingBox().expand(24), LivingEntity::isAlive).isEmpty())
            return null;
        return CyberGolemKind.forTech(EnclaveSite.generate(world.getSeed(), golem.getBlockPos()).techLevel);
    }

    private static boolean install(IronGolemEntity golem, CyberGolemKind kind) {
        var hp = golem.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
        if (hp == null || !golem.getCommandTags().contains(kind.tag) && !golem.addCommandTag(kind.tag)) return false;
        float fraction = golem.getHealth() / golem.getMaxHealth();
        hp.addPersistentModifier(new EntityAttributeModifier(kind.marker, kind.bonusHealth, EntityAttributeModifier.Operation.ADD_VALUE));
        golem.setHealth(fraction * golem.getMaxHealth());
        return true;
    }

    // Bits 0..13 are resident receipts. Each of the seven districts has a separate guard receipt.
    static void settle(ServerWorld world, DistrictSettlement site, FactionMemory memory) {
        int bit = 14 + site.slot;
        if (memory.arrived(bit) || !memory.arrived(2 * site.slot)) return;
        var kind = CyberGolemKind.forTech(EnclaveSite.settlement(world.getSeed(), site.herald, site.slot).techLevel);
        if (kind == null) return;
        var at = site.herald.add(0, 0, 6);
        var rules = WorldInclusion.policy(world, at);
        if (rules == null || rules.suppressed(EntityType.IRON_GOLEM) || !world.shouldTickEntity(at)) return;
        UUID id = UUID.nameUUIDFromBytes(("drmd:sentinel:" + world.getSeed() + ":" + site.slot).getBytes(StandardCharsets.UTF_8));
        if (world.getEntity(id) != null) { memory.recordArrival(bit); return; }
        var feet = Vec3d.ofBottomCenter(at);
        if (!clear(world, null, at, EntityType.IRON_GOLEM.getDimensions().getBoxAt(feet))) return;
        var guard = EntityType.IRON_GOLEM.create(world);
        if (guard == null) return;
        guard.refreshPositionAndAngles(feet.x, feet.y, feet.z, 0, 0);
        guard.setPersistent();
        guard.setUuid(id);
        if (install(guard, kind) && world.spawnEntity(guard)) memory.recordArrival(bit);
        else guard.discard();
    }

    private static boolean clear(ServerWorld world, IronGolemEntity owner, BlockPos at, Box box) {
        if (!world.getWorldBorder().contains(box) || !world.shouldTickEntity(at) || box.minY < world.getBottomY()
                || box.maxY >= world.getTopY() || !WorldEditSafety.neighbourhoodLoaded(world, at)
                || !WorldEditSafety.neighbourhoodLoaded(world, at.up(3))) return false;
        var floor = at.down();
        var state = WorldAccess.of(world).readIfLoaded(floor).orElse(null);
        return state != null && state.isSideSolidFullSquare(world, floor, Direction.UP)
                && world.isSpaceEmpty(owner, box) && !world.containsFluid(box)
                && world.getOtherEntities(owner, box, e -> !e.isSpectator()).isEmpty()
                && BodySpatialIndex.query(world, box).isEmpty();
    }

    private static void tick(ServerWorld world) {
        var guards = ACTIVE.get(world);
        if (guards == null || guards.isEmpty()) return;
        long now = world.getTime();
        int budget = Math.min(48, guards.size());
        for (int i = 0; i < budget && !guards.isEmpty(); i++) {
            var entry = guards.pollFirstEntry();
            if (!(world.getEntity(entry.getKey()) instanceof IronGolemEntity golem) || !golem.isAlive()) continue;
            var kind = kind(golem);
            if (kind == null || golem.isPlayerCreated()) continue;
            guards.put(entry.getKey(), entry.getValue());
            if (golem.isAiDisabled() || golem.hasVehicle() || golem.hasPassengers() || golem.isLeashed()
                    || !world.shouldTickEntity(golem.getBlockPos())) continue;
            act(world, golem, kind, entry.getValue(), now);
        }
    }

    private static boolean enemy(IronGolemEntity golem, LivingEntity target) {
        return target != null && target.isAlive() && target.getWorld() == golem.getWorld()
                && !(target instanceof VillagerEntity || target instanceof IronGolemEntity)
                && !target.isSpectator() && !(target instanceof PlayerEntity player && player.isCreative())
                && !golem.isTeammate(target) && golem.canTarget(target);
    }

    private static void act(ServerWorld world, IronGolemEntity golem, CyberGolemKind kind, Guard state, long now) {
        var target = golem.getTarget();
        if (target == null && now >= state.nextAlert) {
            state.nextAlert = now + 20;
            // Only the corrupted variant hunts players without provocation.
            if (kind == CyberGolemKind.ARCHON && world.getDifficulty() != net.minecraft.world.Difficulty.PEACEFUL) {
                double closest = 18 * 18;
                for (var player : world.getPlayers()) {
                    double d = golem.squaredDistanceTo(player);
                    if (d < closest && enemy(golem,player) && visible(world,golem,player)) {
                        golem.setTarget(player);
                        closest = d;
                    }
                }
            }
            // Village defenders respond to a recent attack when idle.
            if (golem.getTarget() == null) for (var villager : world.getEntitiesByClass(VillagerEntity.class, golem.getBoundingBox().expand(12), LivingEntity::isAlive)) {
                var attacker = villager.getAttacker();
                if (villager.age - villager.getLastAttackedTime() <= 80 && enemy(golem, attacker)
                        && golem.squaredDistanceTo(attacker) < 24 * 24 && visible(world, golem, attacker)) {
                    golem.setTarget(attacker);
                    break;
                }
            }
            target = golem.getTarget();
        }
        if (!enemy(golem, target)) return;
        double distance = golem.squaredDistanceTo(target);
        if (com.terminaldetector.drmd.physics.GravityMobMotion.phase(golem)
                != com.terminaldetector.drmd.physics.GravityMobMotion.Phase.FREE) return;
        if (now < state.liftUntil && distance > 25) {
            var v = golem.getVelocity();
            golem.setVelocity(v.x, .13, v.z);
            golem.velocityModified = true;
            if ((now & 3) == 0) world.spawnParticles(ParticleTypes.END_ROD, golem.getX(), golem.getY(), golem.getZ(), 3, .3, .1, .3, .03);
        }
        if (now < state.nextAction || distance < 9 || distance > 24 * 24) return;
        state.nextAction = now + 10;
        if (!visible(world, golem, target)) return;
        if (kind == CyberGolemKind.SCOUT) {
            if (golem.isOnGround() && distance < 64) {
                var dash = target.getPos().subtract(golem.getPos()).multiply(1, 0, 1).normalize().multiply(.44);
                golem.setVelocity(dash.add(0, .23, 0));
                golem.velocityModified = true;
                state.nextAction = now + 42;
            }
            return;
        }
        if (kind == CyberGolemKind.ARCHON && distance > 25 && distance < 16 * 16 && blink(world, golem, target)) {
            state.nextAction = now + 80;
            return;
        }
        if (distance < 36) return;
        if (kind == CyberGolemKind.WARDEN && golem.isOnGround()) state.liftUntil = now + 22;
        rocket(world, golem, target, kind);
        state.nextAction = now + 64;
    }

    private static boolean visible(ServerWorld world, IronGolemEntity golem, LivingEntity target) {
        return WorldEditSafety.loadedSegment(world, golem.getEyePos(), target.getEyePos()) && golem.canSee(target);
    }

    private static boolean blink(ServerWorld world, IronGolemEntity golem, LivingEntity target) {
        for (var side : Direction.Type.HORIZONTAL) {
            var at = target.getBlockPos().offset(side, 2);
            var feet = Vec3d.ofBottomCenter(at);
            var box = golem.getBoundingBox().offset(feet.subtract(golem.getPos()));
            if (!clear(world, golem, at, box)) continue;
            world.spawnParticles(ParticleTypes.PORTAL, golem.getX(), golem.getY()+1, golem.getZ(), 48, .5, 1, .5, .3);
            golem.getNavigation().stop();
            golem.requestTeleport(feet.x, feet.y, feet.z);
            golem.setVelocity(Vec3d.ZERO);
            golem.velocityModified = true;
            golem.playSound(SoundEvents.ENTITY_ENDERMAN_TELEPORT, 1, 1);
            world.spawnParticles(ParticleTypes.REVERSE_PORTAL, feet.x, feet.y+1, feet.z, 32, .5, 1, .5, .1);
            return true;
        }
        return false;
    }

    private static void rocket(ServerWorld world, IronGolemEntity golem, LivingEntity target, CyberGolemKind kind) {
        var shot = new WeaponCore.FireConfig();
        shot.owner = golem;
        shot.pos = golem.getEyePos();
        shot.dir = target.getEyePos().subtract(shot.pos).normalize();
        shot.meshKind = ProjectileEntity.MESH_ROCKET;
        shot.dmgClass = DamageClass.EXOTIC;
        shot.speedIsSourceUnits = false;
        shot.speed = .85f;
        shot.inherit = 0;
        shot.life = 2;
        shot.colorR = kind == CyberGolemKind.ARCHON ? 210 : 80;
        shot.colorG = kind == CyberGolemKind.ARCHON ? 85 : 220;
        shot.colorB = 255;
        // A resident stepping in front stops the pulse unharmed. No area or terrain damage.
        shot.onHit = hit -> {
            if (hit.hitEntity() == target && golem.isAlive() && enemy(golem, target))
                WeaponCore.directDamage(golem, target, 10, DamageClass.EXOTIC);
        };
        if (WeaponCore.fireProjectile(shot) != null) world.sendEntityStatus(golem, (byte)4);
    }
}
