package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.entity.mob.TripodSupport;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerEntityEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.fate.WorldEndings;
import com.terminaldetector.drmd.world.subspace.SubspaceSystem;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.SpawnRestriction;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** Populate completed, ticking terrain on the owning server thread. Column generation may run
 * off-thread, and a generated column in BCC does not imply any particular cube is available. */
public final class BestiarySpawns {
    public static final GameRules.Key<GameRules.BooleanRule> RULE =
            GameRules.register("drmdBestiary", GameRules.Category.SPAWNING, GameRules.BooleanRule.create(true));
    public static final String TAG = "drmd.bestiary";
    private static final int MAX_WORLD = 24, MAX_NEAR = 3;
    private static final Map<ServerWorld, Population> WORLDS = new WeakHashMap<>();
    private static final List<LunarHostileEncounters.Variant> ROSTER = LunarHostileEncounters.ambientRoster();

    private static final class Population {
        final Set<UUID> active = new HashSet<>();
        int nextPlayer;
    }
    private BestiarySpawns() {}

    public static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity instanceof MobEntity && entity.getCommandTags().contains(TAG))
                WORLDS.computeIfAbsent(world, w -> new Population()).active.add(entity.getUuid());
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            var population = WORLDS.get(world);
            if (population != null && entity instanceof MobEntity) population.active.remove(entity.getUuid());
        });
        ServerWorldEvents.UNLOAD.register((server, world) -> WORLDS.remove(world));
        ServerTickEvents.END_WORLD_TICK.register(BestiarySpawns::tick);
    }

    public static boolean enabled(ServerWorld world) {
        return world.getDifficulty() != Difficulty.PEACEFUL && world.getServer().isMonsterSpawningEnabled()
                && world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING)
                && world.getGameRules().getBoolean(RULE) && WorldEndings.allowMachineSpawn(world.getServer());
    }

    private static void tick(ServerWorld world) {
        if (world.getServer().getTicks() % 200 != 0 || world.getPlayers().isEmpty()) return;
        var key = world.getRegistryKey();
        if ((!key.equals(World.OVERWORLD) && !key.equals(World.NETHER) && !key.equals(World.END))
                || !enabled(world) || SubspaceSystem.lostEarth(world)) return;
        var population = WORLDS.computeIfAbsent(world, w -> new Population());
        if (population.active.size() >= MAX_WORLD) return;
        var players = world.getPlayers();
        for (int i = 0; i < Math.min(players.size(), 8); i++) {
            var player = players.get(Math.floorMod(population.nextPlayer++, players.size()));
            if (player.isSpectator() || !player.isAlive() || player.isRemoved() || lunar(world, player.getPos())) continue;
            int count = 0;
            for (var id : population.active) {
                var mob = world.getEntity(id);
                if (mob != null && mob.isAlive() && mob.squaredDistanceTo(player) < 96 * 96) count++;
            }
            if (count >= MAX_NEAR) continue;
            // One variant and at most four short column probes per interval, regardless of player count.
            var random = world.getRandom();
            var choice = ROSTER.get(random.nextInt(ROSTER.size()));
            if (choice.type() == ModEntities.TRIPOD && random.nextInt(4) != 0) return;
            for (int n = 0; n < 4; n++) {
                if (attempt(world, player, choice)) return;
            }
            return;
        }
    }

    private static boolean lunar(ServerWorld world, Vec3d point) {
        return ContinuumAltitudeProfile.hasCubicMoon(world) && LunarPatrol.inRange(PlanetScale.of(world), point);
    }

    private static boolean attempt(ServerWorld world, ServerPlayerEntity player, LunarHostileEncounters.Variant choice) {
        var random = world.getRandom();
        double angle = random.nextDouble() * 2 * Math.PI;
        int radius = 32 + random.nextInt(17);
        int x = MathHelper.floor(player.getX() + radius * Math.cos(angle));
        int z = MathHelper.floor(player.getZ() + radius * Math.sin(angle));
        int y = floor(world, x, player.getBlockY(), z);
        if (y == Integer.MIN_VALUE) return false;
        if (choice.flying()) y += 2 + random.nextInt(6);
        var pos = new BlockPos(x, y, z);
        var at = Vec3d.ofBottomCenter(pos);
        if (lunar(world, at) || !world.getWorldBorder().contains(pos) || !world.shouldTickEntity(pos)
                || !WorldEditSafety.neighbourhoodLoaded(world, pos)) return false;
        for (var other : world.getPlayers())
            if (!other.isSpectator() && other.squaredDistanceTo(at) < 24 * 24) return false;
        var rules = WorldInclusion.policy(world, pos);
        if (rules != null && rules.suppressed(choice.type())) return false;
        if (!SpawnRestriction.canSpawn(choice.type(), world, SpawnReason.NATURAL, pos, random)) return false;
        var mob = choice.create(world);
        if (mob == null) return false;
        mob.refreshPositionAndAngles(at.x, at.y, at.z, random.nextFloat() * 360, 0);
        var box = mob.getBoundingBox();
        if (!world.getWorldBorder().contains(box)
                || !LunarHostileEncounters.volumeLoaded(world, box.expand(1), mob instanceof TripodEntity)
                || !world.isSpaceEmpty(mob, box) || world.containsFluid(box)
                || LunarHostileEncounters.overlap(world, mob, box)) return false;
        if (mob instanceof TripodEntity walker && !choice.flying()) {
            var support = TripodSupport.sample(walker);
            if (!support.known() || support.mask() != 7) return false;
        }
        mob.initialize(world, world.getLocalDifficulty(pos), SpawnReason.NATURAL, null);
        return mob.addCommandTag(TAG) && world.spawnEntity(mob);
    }

    // Bounded local scan supports caves and tall worlds without a heightmap or generation ticket.
    private static int floor(ServerWorld world, int x, int nearY, int z) {
        var access = WorldAccess.of(world);
        var p = new BlockPos.Mutable();
        for (int y = Math.min(nearY + 10, world.getTopY() - 1); y >= nearY - 20; y--) {
            p.set(x, y, z);
            var value = access.readIfLoaded(p);
            if (value.isEmpty()) break;
            var state = value.get();
            if (!state.getFluidState().isEmpty()) break;
            if (state.isAir()) continue;
            if (!WorldEditSafety.neighbourhoodLoaded(world, p)) break;
            if (state.isSideSolidFullSquare(world, p, Direction.UP)) return y + 1;
            if (!state.getCollisionShape(world, p).isEmpty()) break;
        }
        return Integer.MIN_VALUE;
    }
}
