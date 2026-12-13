package com.terminaldetector.drmd.world.psychedelic;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.ai.FlightRouteSpace;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** The native Infinity landing deck issues one physical vehicle per save when a pilot reaches it. */
public final class InfinityDock {
    private static final RegistryKey<ChunkGeneratorSettings> SETTINGS = RegistryKey.of(RegistryKeys.CHUNK_GENERATOR_SETTINGS,
            Identifier.of(DescentMod.MOD_ID, "infinity_psychedelic_v2"));
    private static final BlockPos BERTH = new BlockPos(18, InfinityPsychedelicVolume.DOCK_FLOOR_Y + 1, 8);
    private static final PersistentState.Type<DockState> TYPE = new PersistentState.Type<>(
            DockState::new, DockState::read, null);

    private InfinityDock() {}

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(world -> {
            if (world.getTime() % 20 != 0 || world.getRegistryKey() != World.OVERWORLD
                    || world.getPlayers().isEmpty() || !(world.getChunkManager().getChunkGenerator() instanceof NoiseChunkGenerator noise)
                    || !noise.matchesSettings(SETTINGS)) return;
            var state = world.getPersistentStateManager().getOrCreate(TYPE, "drmd_infinity_berth");
            if (state.deployed || !world.shouldTickEntity(BERTH)
                    || world.getClosestPlayer(BERTH.getX(), BERTH.getY(), BERTH.getZ(), 96, false) == null) return;
            if (deploy(world)) {
                state.deployed = true;
                state.markDirty();
            }
        });
    }

    private static boolean deploy(ServerWorld world) {
        UUID id = UUID.nameUUIDFromBytes(("drmd:infinity/dock/" + world.getSeed()).getBytes(StandardCharsets.UTF_8));
        if (world.getEntity(id) instanceof PyroShipEntity) return true;
        var ship = ModEntities.PYRO_SHIP.create(world);
        if (ship == null) return false;
        ship.setSolGlider(true);
        ship.setUuid(id);
        var position = Vec3d.ofBottomCenter(BERTH).add(0, .03, 0);
        ship.refreshPositionAndAngles(position.x, position.y, position.z, -90, 0);
        var box = ship.getBoundingBox();
        if (!FlightRouteSpace.clearMovement(ship, Vec3d.ZERO)
                || !world.getBlockState(BERTH.down()).isSideSolidFullSquare(world, BERTH.down(), Direction.UP)
                || world.containsFluid(box)
                || !world.getOtherEntities(ship, box).isEmpty()) return false;
        return world.spawnEntity(ship);
    }

    private static final class DockState extends PersistentState {
        private boolean deployed;
        static DockState read(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
            var state = new DockState();
            state.deployed = nbt.getBoolean("deployed");
            return state;
        }
        @Override public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
            nbt.putBoolean("deployed", deployed);
            return nbt;
        }
    }
}
