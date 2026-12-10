package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.planet.OrbitalObjectGeometry;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.PersistentState;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/** Continuum orbit tracks transfer to persistent physical bodies on an admitted local approach. */
public final class AsteroidOrbitSystem {
    private static final String SAVE_KEY = "drmd_continuum_asteroid";
    private static final int ACTIVATION_DISTANCE = 64;
    private static final int ATTEMPT_INTERVAL = 20;
    private static final int SIZE_X = 12, SIZE_Y = 8, SIZE_Z = 8;
    private static final Vec3 LOCAL_CENTRE = new Vec3(SIZE_X / 2.0, SIZE_Y / 2.0, SIZE_Z / 2.0);
    // Bounds all rotated points and the next tick's motion, with a one-block collision-query halo.
    private static final double SPAWN_REACH = LOCAL_CENTRE.length() + 1.2;

    private enum Admission { WAITING_FOR_PLAYER, WAITING_FOR_FULL_VOLUME, INTERSECTION, READY }

    private static final List<OrbitalBeltSector> BELT = List.of(OrbitalBeltSector.values());

    private static final Map<ServerWorld, Map<UUID, OrbitalBeltSector>> BELT_IDS = new WeakHashMap<>();
    private static final Vec3 GRID_ORIGIN = new Vec3(0, 0, 0);

    private AsteroidOrbitSystem() {}

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(AsteroidOrbitSystem::tick);
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> observe(entity, world, false));
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> observe(entity, world, true));
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                CommandManager.literal("drmdasteroid").then(CommandManager.literal("status")
                        .executes(context -> status(context.getSource())))));
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                CommandManager.literal("drmdbelt").then(CommandManager.literal("status")
                        .executes(context -> beltStatus(context.getSource())))));
    }

    private static boolean eligible(ServerWorld world) {
        return ContinuumAltitudeProfile.applies(world)
                && CubicAvailability.backend(world) == CubicAvailability.Backend.NATIVE_CUBIC;
    }

    private static void tick(ServerWorld world) {
        if (world.getTime() % ATTEMPT_INTERVAL != 0 || !eligible(world) || world.getPlayers().isEmpty()) return;
        var saved = saved(world);
        if (orbiting(world, saved)) {
            var pose = saved.record.poseAt(world.getTime());
            if (approach(world, saved, pose, LOCAL_CENTRE, SPAWN_REACH, () -> blueprint(saved.record.shapeSeed()))) return;
        }
        // The entire orbit, including the activation radius, lies in this altitude range.
        if (world.getPlayers().stream().noneMatch(player -> OrbitalBeltSector.withinActivationBand(player.getY(), ACTIVATION_DISTANCE))) return;
        for (var sector : BELT) {
            var node = saved(world, sector);
            if (orbiting(world, node) && approach(world, node, sector.poseAt(node.record, world.getTime()),
                    GRID_ORIGIN, OrbitalBeltSector.ADMISSION_REACH, sector::boardingModule)) return;
        }
    }

    private static boolean orbiting(ServerWorld world, Saved saved) {
        if (saved.record.phase() != AsteroidOrbitRecord.Phase.ORBITING) return false;
        if (loaded(world, saved.record).isPresent()) {
            saved.transition(AsteroidOrbitRecord.Phase.PHYSICAL);
            return false;
        }
        return true;
    }

    private static boolean approach(ServerWorld world, Saved saved, AsteroidOrbitRecord.Pose pose, Vec3 localCentre,
                                    double reach, Supplier<List<BlockBodyEntity.Cell>> cells) {
        if (admission(world, pose, reach) != Admission.READY) return false;
        var rotatedCentre = pose.rotation().rotate(localCentre);
        var offset = new Vec3d(rotatedCentre.x(), rotatedCentre.y(), rotatedCentre.z());
        // The existing factory takes local-grid origin velocity and derives the COM velocity.
        try {
            BlockBodyEntity.createLocal(world, cells.get(), pose.centre().subtract(offset),
                    pose.rotation(), pose.velocity().subtract(pose.angularVelocity().crossProduct(offset)),
                    pose.angularVelocity(), saved.record.id());
        } catch (IllegalStateException failure) {
            if (!saved.spawnRejected) DescentMod.LOGGER.warn("Could not materialize Continuum orbital body {}", saved.record.id(), failure);
            saved.spawnRejected = true;
            return true;
        }
        saved.transition(AsteroidOrbitRecord.Phase.PHYSICAL);
        return true;
    }

    private static Admission admission(ServerWorld world, AsteroidOrbitRecord.Pose pose, double reach) {
        if (world.getPlayers().stream().noneMatch(player -> player.isAlive() && !player.isSpectator()
                && player.getPos().squaredDistanceTo(pose.centre()) <= ACTIVATION_DISTANCE * ACTIVATION_DISTANCE)) {
            return Admission.WAITING_FOR_PLAYER;
        }
        var bounds = new Box(pose.centre(), pose.centre()).expand(reach);
        if (!world.getWorldBorder().contains(bounds)) return Admission.INTERSECTION;
        var access = WorldAccess.of(world);
        var min = D6ChunkPos.ofBlock(MathHelper.floor(bounds.minX), MathHelper.floor(bounds.minY), MathHelper.floor(bounds.minZ));
        var max = D6ChunkPos.ofBlock(MathHelper.floor(bounds.maxX), MathHelper.floor(bounds.maxY), MathHelper.floor(bounds.maxZ));
        for (int x = min.x(); x <= max.x(); x++) {
            for (int y = min.y(); y <= max.y(); y++) {
                for (int z = min.z(); z <= max.z(); z++) {
                    if (!access.isVolumeAvailable(new D6ChunkPos(x, y, z))) return Admission.WAITING_FOR_FULL_VOLUME;
                }
            }
        }
        if (world.getBlockCollisions(null, bounds).iterator().hasNext()
                || !BodySpatialIndex.otherEntities(world, null, bounds, entity -> !entity.isSpectator()).isEmpty()) {
            return Admission.INTERSECTION;
        }
        return Admission.READY;
    }

    static List<BlockBodyEntity.Cell> blueprint(long seed) {
        return OrbitalObjectGeometry.cells(OrbitalObjectGeometry.Shape.ASTEROID, SIZE_X, SIZE_Y, SIZE_Z)
                .stream().map(voxel -> {
                    int x = Math.abs(2 * voxel.x() + 1 - SIZE_X);
                    int y = Math.abs(2 * voxel.y() + 1 - SIZE_Y);
                    int z = Math.abs(2 * voxel.z() + 1 - SIZE_Z);
                    long mix = seed ^ (x * 0x9E3779B9L) ^ (y * 0xC2B2AE35L) ^ (z * 0x85EBCA77L);
                    var material = ((mix ^ (mix >>> 11)) & 7) == 0 ? Blocks.COBBLESTONE : Blocks.STONE;
                    return new BlockBodyEntity.Cell(new BlockPos(voxel.x(), voxel.y(), voxel.z()), material.getDefaultState());
                }).toList();
    }

    private static Optional<BlockBodyEntity> loaded(ServerWorld world, AsteroidOrbitRecord record) {
        return BodySpatialIndex.find(world, record.id()).or(() -> world.getEntity(record.id()) instanceof BlockBodyEntity body
                && !body.isRemoved() ? Optional.of(body) : Optional.empty());
    }

    private static Map<UUID, OrbitalBeltSector> sectorIdentities(ServerWorld world) {
        var ids = new HashMap<UUID, OrbitalBeltSector>();
        for (var sector : BELT) ids.put(sector.initial(world.getSeed()).id(), sector);
        return ids;
    }

    private static void observe(Entity entity, ServerWorld world, boolean unloading) {
        if (!(entity instanceof BlockBodyEntity body) || !eligible(world)) return;
        var saved = saved(world);
        if (!saved.record.id().equals(entity.getUuid())) {
            // Recover loaded identities without opening four state files on every unrelated body load.
            var sector = BELT_IDS.computeIfAbsent(world, AsteroidOrbitSystem::sectorIdentities).get(entity.getUuid());
            if (sector == null) return;
            saved = saved(world, sector);
        }
        var reason = entity.getRemovalReason();
        if (unloading && reason != null && !reason.shouldDestroy()) {
            saved.lastSeen = body.physicsCentre();
            saved.markDirty();
        }
        if (unloading && reason != null && reason.shouldDestroy()) saved.transition(AsteroidOrbitRecord.Phase.DESTROYED);
        if (!unloading && saved.record.phase() == AsteroidOrbitRecord.Phase.ORBITING) {
            saved.transition(AsteroidOrbitRecord.Phase.PHYSICAL);
        }
    }

    private static int status(ServerCommandSource source) {
        var world = source.getWorld();
        if (!eligible(world)) {
            source.sendError(Text.literal("Moving asteroid requires the native cubic Ungravity Continuum Overworld."));
            return 0;
        }
        var saved = saved(world);
        var record = saved.record;
        String state = describe(world, saved, record.phase() == AsteroidOrbitRecord.Phase.ORBITING
                ? record.poseAt(world.getTime()) : null, SPAWN_REACH);
        source.sendFeedback(() -> Text.literal("Asteroid " + record.id() + " " + state), false);
        return 1;
    }

    private static int beltStatus(ServerCommandSource source) {
        var world = source.getWorld();
        if (!eligible(world)) {
            source.sendError(Text.literal("Orbital belt requires the native cubic Ungravity Continuum Overworld."));
            return 0;
        }
        for (var sector : BELT) {
            var saved = saved(world, sector);
            var record = saved.record;
            String state = describe(world, saved, record.phase() == AsteroidOrbitRecord.Phase.ORBITING
                    ? sector.poseAt(record, world.getTime()) : null, OrbitalBeltSector.ADMISSION_REACH);
            source.sendFeedback(() -> Text.literal(sector.key + " " + record.id() + " " + state), false);
        }
        return BELT.size();
    }

    private static String describe(ServerWorld world, Saved saved, AsteroidOrbitRecord.Pose analytic, double reach) {
        return switch (saved.record.phase()) {
            case ORBITING -> (saved.spawnRejected ? "SPAWN_REJECTED" : admission(world, analytic, reach).name())
                    + " at " + coords(analytic.centre());
            case DESTROYED -> "DESTROYED";
            case PHYSICAL -> loaded(world, saved.record).map(body -> (body.boardingMotionPaused() ? "PHYSICS_PAUSED" : "ACTIVE")
                    + " at " + coords(body.physicsCentre()) + ", blocks=" + body.cells().size())
                    .orElseGet(() -> saved.lastSeen == null ? "PHYSICAL_BODY_UNLOADED" : "PHYSICAL_BODY_UNLOADED last at " + coords(saved.lastSeen));
        };
    }

    private static String coords(Vec3d v) {
        return String.format(Locale.ROOT, "%.2f %.2f %.2f", v.x, v.y, v.z);
    }

    private static Saved saved(ServerWorld world) {
        return saved(world, SAVE_KEY, () -> AsteroidOrbitRecord.initial(world.getSeed(), world.getTime()));
    }

    private static Saved saved(ServerWorld world, OrbitalBeltSector sector) {
        return saved(world, "drmd_belt_" + sector.key, () -> sector.initial(world.getSeed()));
    }

    private static Saved saved(ServerWorld world, String key, Supplier<AsteroidOrbitRecord> initial) {
        var type = new PersistentState.Type<>(() -> new Saved(initial.get()), Saved::read, null);
        return world.getPersistentStateManager().getOrCreate(type, key);
    }

    private static final class Saved extends PersistentState {
        private AsteroidOrbitRecord record;
        private boolean spawnRejected;
        private Vec3d lastSeen;

        private Saved(AsteroidOrbitRecord record) {
            this.record = record;
            markDirty();
        }

        static Saved read(NbtCompound tag, RegistryWrapper.WrapperLookup registries) {
            var state = new Saved(AsteroidOrbitRecord.read(tag));
            if (tag.contains("LastX") && tag.contains("LastY") && tag.contains("LastZ")) {
                state.lastSeen = new Vec3d(tag.getDouble("LastX"), tag.getDouble("LastY"), tag.getDouble("LastZ"));
            }
            state.setDirty(false);
            return state;
        }

        void transition(AsteroidOrbitRecord.Phase phase) {
            record = record.withPhase(phase);
            markDirty();
        }

        @Override public NbtCompound writeNbt(NbtCompound tag, RegistryWrapper.WrapperLookup registries) {
            if (lastSeen != null) {
                tag.putDouble("LastX", lastSeen.x);
                tag.putDouble("LastY", lastSeen.y);
                tag.putDouble("LastZ", lastSeen.z);
            }
            return record.write(tag);
        }
    }
}
