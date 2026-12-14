package com.terminaldetector.drmd.world.end;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.entity.FlightEnemyEntity;
import com.terminaldetector.drmd.entity.FlightEnemyKind;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.entity.mob.TripodSupport;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerEntityEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.fate.WorldEndings;
import com.terminaldetector.drmd.world.gravity.ActorFrames;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.boss.WitherEntity;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.entity.boss.dragon.phase.PhaseType;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Augment the existing boss, preserving the dragon fight UUID, crystals, phases and exit portal. */
public final class PrimeBosses {
    private PrimeBosses() {}
    private static final String PRIME = "drmd.prime", ESCORT = "drmd.prime.until=";
    private static final int MAX_SUMMONS = 4, MAX_ESCORTS = 12, MAX_WALKERS = 2;
    private static final Vec3d UP = new Vec3d(0, 1, 0);
    private static final Map<ServerWorld, Arena> ARENAS = new WeakHashMap<>();

    private static final class Arena {
        final Map<UUID, Caster> bosses = new HashMap<>();
        final Map<UUID, Long> escorts = new HashMap<>();
    }

    private static final class Caster {
        long salvo, spell, huntUntil, nextHunt, lastSeen;
        final DragonVisor visor;
        UUID quarry;
        boolean charged;
        int wave, variant;
        Caster(long now, int seed, boolean dragon) {
            visor = dragon ? new DragonVisor() : null;
            wave = dragon ? 0 : 1;
            salvo = now + 50;
            spell = now + 100;
            variant = Math.floorMod(seed, TripodClass.values().length);
        }
    }

    public static void register() {
        ServerEntityEvents.ENTITY_LOAD.register(PrimeBosses::loaded);
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            var arena = ARENAS.get(world);
            if (arena != null) {
                arena.bosses.remove(entity.getUuid());
                arena.escorts.remove(entity.getUuid());
            }
        });
        ServerWorldEvents.UNLOAD.register((server, world) -> ARENAS.remove(world));
    }

    private static void loaded(Entity entity, ServerWorld world) {
        if (entity instanceof EnderDragonEntity || entity instanceof WitherEntity) {
            boolean dragon = entity instanceof EnderDragonEntity;
            if (!(dragon && world.getRegistryKey() == World.END) && !entity.getCommandTags().contains(PRIME)) return;
            if (!entity.hasCustomName())
                entity.setCustomName(Text.translatable(dragon ? "entity.drmd.prime_dragon" : "entity.drmd.prime_wither"));
            ARENAS.computeIfAbsent(world, w -> new Arena()).bosses.computeIfAbsent(entity.getUuid(),
                id -> new Caster(world.getTime(), id.hashCode(), dragon));
        } else if (entity instanceof FlightEnemyEntity || entity instanceof TripodEntity) {
            for (var tag : entity.getCommandTags()) {
                if (!tag.startsWith(ESCORT)) continue;
                try {
                    long until = Long.parseLong(tag.substring(ESCORT.length()));
                    ARENAS.computeIfAbsent(world, w -> new Arena()).escorts.put(entity.getUuid(), until);
                } catch (NumberFormatException ignored) {}
                return;
            }
        }
    }

    /** The caller supplies a candidate feet position. Only return true for a committed spawn. */
    public static boolean summon(ServerWorld world, Vec3d at, boolean dragon) {
        if (!world.getServer().isOnThread() || !Double.isFinite(at.lengthSquared())
                || world.getDifficulty() == Difficulty.PEACEFUL) return false;
        var arena = ARENAS.get(world);
        if (arena != null && arena.bosses.size() >= MAX_SUMMONS) return false;
        if (dragon && world.getRegistryKey() == World.END && !world.getAliveEnderDragons().isEmpty()) return false;
        MobEntity boss = dragon ? EntityType.ENDER_DRAGON.create(world) : EntityType.WITHER.create(world);
        if (boss == null) return false;
        for (int rise = 0; rise <= 20; rise += 4) {
            var point = at.add(0, rise, 0);
            if (!place(world, boss, point)) continue;
            boss.addCommandTag(PRIME);
            if (boss instanceof EnderDragonEntity d) {
                d.setFightOrigin(d.getBlockPos());
                d.getPhaseManager().setPhase(PhaseType.HOVER);
            }
            if (!world.spawnEntity(boss) || world.getEntity(boss.getUuid()) != boss) return false;
            loaded(boss, world); // Forge defers join notifications until its next level tick.
            arrival(world, boss);
            return true;
        }
        return false;
    }

    public static void tick(ServerWorld world) {
        var arena = ARENAS.get(world);
        long now = world.getTime();
        if (arena == null || now % 5 != 0) return;
        boolean peaceful = world.getDifficulty() == Difficulty.PEACEFUL;
        for (var id : List.copyOf(arena.escorts.keySet())) {
            var until = arena.escorts.get(id);
            if (until == null || (!peaceful && now < until)) continue;
            arena.escorts.remove(id);
            if (world.getEntity(id) instanceof MobEntity mob && mob.getCommandTags().contains(ESCORT + until))
                mob.discard();
        }
        if (peaceful || arena.bosses.isEmpty()) return;
        for (var id : List.copyOf(arena.bosses.keySet())) {
            var cycle = arena.bosses.get(id);
            if (cycle == null || !(world.getEntity(id) instanceof MobEntity boss) || !boss.isAlive()
                    || boss.isAiDisabled() || !world.shouldTickEntity(boss.getBlockPos())) continue;
            if (boss instanceof WitherEntity w && w.getInvulnerableTimer() > 0) continue;
            if (boss instanceof EnderDragonEntity d && d.getPhaseManager().getCurrent().getType() == PhaseType.DYING)
                continue;
            var target = hunt(world, boss, cycle, now);
            if (boss instanceof EnderDragonEntity d) {
                if (d.getCommandTags().contains(PRIME)) steer(d, target);
                if (cycle.visor.tick(world, d, target, cycle.lastSeen == now, now)) continue;
            }
            if (target == null) continue;
            if (boss instanceof WitherEntity w && w.getTarget() != target) w.setTarget(target);
            if (boss instanceof EnderDragonEntity d && !cycle.charged && !d.getCommandTags().contains(PRIME)
                    && d.getPhaseManager().getCurrent().getType() == PhaseType.HOLDING_PATTERN
                    && d.squaredDistanceTo(target) > 24 * 24 && cycle.lastSeen == now) {
                cycle.charged = true;
                d.getPhaseManager().setPhase(PhaseType.CHARGING_PLAYER);
                d.getPhaseManager().create(PhaseType.CHARGING_PLAYER).setPathTarget(target.getEyePos());
            }
            if (now < cycle.salvo && now < cycle.spell) continue;
            if (cycle.lastSeen != now) continue;
            if (now >= cycle.salvo) {
                cycle.salvo = now + (boss.getHealth() < boss.getMaxHealth() / 2 ? 65 : 90);
                volley(world, boss, target);
            }
            if (now >= cycle.spell) {
                cycle.spell = now + 220;
                if (world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING)
                        && WorldEndings.allowMachineSpawn(world.getServer())) cast(world, arena, cycle, target);
            }
        }
    }

    // A separately summoned dragon has no vanilla arena to patrol. Keep its charges near the player
    // instead of letting the default holding pattern lead the fight back to X=0 Z=0.
    private static void steer(EnderDragonEntity dragon, ServerPlayerEntity target) {
        var phases = dragon.getPhaseManager();
        if (target == null) {
            phases.setPhase(PhaseType.HOVER);
            return;
        }
        double angle = dragon.age * .025;
        var point = target.getPos().add(25 * Math.cos(angle), 15 + 6 * Math.sin(angle * 2), 25 * Math.sin(angle));
        phases.setPhase(PhaseType.CHARGING_PLAYER);
        phases.create(PhaseType.CHARGING_PLAYER).setPathTarget(point);
    }

    /** Leash the extra abilities. Vanilla AI and the End fight continue during recovery. */
    private static ServerPlayerEntity hunt(ServerWorld world, MobEntity boss, Caster cycle, long now) {
        if (cycle.quarry != null) {
            if (now < cycle.huntUntil && world.getEntity(cycle.quarry) instanceof ServerPlayerEntity player
                    && available(boss, player) && boss.squaredDistanceTo(player) < 96 * 96) {
                if (visible(world, boss, player)) cycle.lastSeen = now;
                if (now - cycle.lastSeen <= 60) return player;
            }
            if (boss instanceof WitherEntity w && w.getTarget() != null && w.getTarget().getUuid().equals(cycle.quarry))
                w.setTarget(null);
            cycle.quarry = null;
            cycle.nextHunt = now + 160;
        }
        if (now < cycle.nextHunt) return null;
        cycle.nextHunt = now + 20;
        double best = 64 * 64;
        ServerPlayerEntity target = null;
        for (var player : world.getPlayers()) {
            double distance = boss.squaredDistanceTo(player);
            if (distance < best && available(boss, player) && visible(world, boss, player)) {
                target = player;
                best = distance;
            }
        }
        if (target != null) {
            cycle.quarry = target.getUuid();
            cycle.lastSeen = now;
            cycle.huntUntil = now + 240;
            cycle.charged = false;
        }
        return target;
    }

    private static boolean available(MobEntity boss, ServerPlayerEntity player) {
        return player.isAlive() && !player.isSpectator() && !player.isCreative() && !boss.isTeammate(player);
    }

    private static boolean visible(ServerWorld world, MobEntity boss, ServerPlayerEntity player) {
        return WorldEditSafety.loadedSegment(world, boss.getEyePos(), player.getEyePos()) && boss.canSee(player);
    }

    private static void volley(ServerWorld world, MobEntity boss, ServerPlayerEntity target) {
        var centre = boss.getBoundingBox().getCenter();
        if (target.squaredDistanceTo(centre) < 9 * 9) return;
        var right = target.getEyePos().subtract(centre).crossProduct(UP).normalize();
        if (right.lengthSquared() < .5) right = new Vec3d(1, 0, 0);
        var role = AiRole.ARTILLERY;
        for (int side : new int[]{-1, 1}) {
            var from = centre.add(right.multiply(side * (boss instanceof EnderDragonEntity ? 5 : .9)));
            if (!WorldEditSafety.loadedSegment(world, centre, from) || !world.getBlockState(BlockPos.ofFloored(from)).isAir())
                continue;
            var shot = new WeaponCore.FireConfig();
            shot.owner = boss;
            shot.pos = from;
            shot.dir = target.getEyePos().subtract(from).normalize();
            shot.speed = role.weaponSpeed;
            shot.directDamage = role.weaponDamage;
            shot.splashDamage = role.weaponSplash;
            shot.splashRadius = role.weaponSplashRadius;
            shot.dmgClass = role.weaponClass;
            shot.homing = true;
            shot.homeTarget = target;
            shot.life = 5;
            shot.worldBlast = world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
            shot.meshKind = ProjectileEntity.MESH_ROCKET;
            shot.colorR = 220;
            shot.colorG = 80;
            shot.colorB = 255;
            WeaponCore.fireProjectile(shot);
        }
    }

    private static void cast(ServerWorld world, Arena arena, Caster caster, ServerPlayerEntity target) {
        if (arena.escorts.size() >= MAX_ESCORTS) return;
        int wave = caster.wave++;
        if (wave % 2 == 1 && arena.escorts.keySet().stream().filter(id -> world.getEntity(id) instanceof TripodEntity).count() < MAX_WALKERS) {
            var type = TripodClass.byIndex(caster.variant);
            caster.variant = (caster.variant + 1) % TripodClass.values().length;
            var walker = ModEntities.TRIPOD.create(world);
            if (walker != null) {
                walker.setTripodClass(type);
                if (deploy(world, walker, target, type)) return;
                if (type != TripodClass.FLYING) {
                    walker.setTripodClass(TripodClass.FLYING);
                    if (deploy(world, walker, target, TripodClass.FLYING)) return;
                }
            }
        }
        var kinds = FlightEnemyKind.values();
        for (int i = 0; i < 2 && arena.escorts.size() < MAX_ESCORTS; i++) {
            var drone = kinds[Math.floorMod(wave + i, kinds.length)].create(world);
            if (drone != null) deploy(world, drone, target, null);
        }
    }

    private static boolean deploy(ServerWorld world, MobEntity mob, ServerPlayerEntity target, TripodClass type) {
        double radius = type == null ? 17 : Math.max(24, type.standoff);
        boolean grounded = type != null && type != TripodClass.FLYING;
        double start = world.random.nextDouble() * Math.PI * 2;
        for (int site = 0; site < 3; site++) {
            double angle = start + site * (2 * Math.PI / 3);
            var point = target.getPos().add(radius * Math.cos(angle), 8, radius * Math.sin(angle));
            if (grounded) {
                point = floor(world, point);
                if (point == null) continue;
            }
            if (!place(world, mob, point)) continue;
            if (grounded) {
                var feet = TripodSupport.sample((TripodEntity)mob);
                if (!feet.known() || feet.mask() != 7) continue;
            }
            if (!WorldEditSafety.loadedSegment(world, mob.getEyePos(), target.getEyePos()) || !mob.canSee(target)) continue;
            mob.setTarget(target);
            mob.addCommandTag(ESCORT + (world.getTime() + 1200));
            if (!world.spawnEntity(mob) || world.getEntity(mob.getUuid()) != mob) return false;
            loaded(mob, world);
            arrival(world, mob);
            return true;
        }
        return false;
    }

    private static Vec3d floor(ServerWorld world, Vec3d point) {
        var access = WorldAccess.of(world);
        var at = BlockPos.ofFloored(point);
        for (int n = 0; n < 48; n++, at = at.down()) {
            var block = access.readIfLoaded(at).orElse(null);
            if (block == null || !block.getFluidState().isEmpty()) return null;
            if (block.isAir()) continue;
            if (!WorldEditSafety.neighbourhoodLoaded(world, at)) return null;
            if (block.isSideSolidFullSquare(world, at, Direction.UP)) return at.up().toBottomCenterPos();
            if (!block.getCollisionShape(world, at).isEmpty()) return null;
        }
        return null;
    }

    private static boolean place(ServerWorld world, MobEntity mob, Vec3d at) {
        if (!world.shouldTickEntity(BlockPos.ofFloored(at)) || !ActorFrames.canOccupy(mob, at, UP)) return false;
        mob.refreshPositionAndAngles(at.x, at.y, at.z, 0, 0);
        var box = mob.getBoundingBox();
        return !world.containsFluid(box) && BodySpatialIndex.query(world, box).isEmpty()
            && world.getOtherEntities(mob, box, e -> e instanceof LivingEntity && e.isAlive()).isEmpty();
    }

    private static void arrival(ServerWorld world, MobEntity mob) {
        var p = mob.getBoundingBox().getCenter();
        world.spawnParticles(ParticleTypes.REVERSE_PORTAL, p.x, p.y, p.z, 30, 1, 1, 1, .16);
        world.playSound(null, p.x, p.y, p.z, SoundEvents.ENTITY_ENDERMAN_TELEPORT, SoundCategory.HOSTILE, 1f, .65f);
    }
}
