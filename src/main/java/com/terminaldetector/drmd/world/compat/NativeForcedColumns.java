package com.terminaldetector.drmd.world.compat;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerLifecycleEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.contraption.BodyVolumeLeases;
import com.terminaldetector.drmd.world.contraption.BodyVolumePlan;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.PersistentState;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Vanilla owns the forced XZ set. A column ticket alone gives BCC no vertical interest.
 * Keep the command's signed section Y alongside that set, never a second list of tickets
 * to resurrect on load. A restored column without an altitude starts at world spawn Y.
 */
public final class NativeForcedColumns {
    private static final String ID = "drmd_forced_heights";
    private static final PersistentState.Type<Heights> TYPE =
            new PersistentState.Type<>(Heights::new, Heights::read, null);
    private static final Map<ServerWorld, Binding> bindings = new WeakHashMap<>();
    private static final int PER_TICK = 16;
    private record Owner(long column) {}
    private NativeForcedColumns() {}

    static final class Heights extends PersistentState {
        final Map<Long, Integer> sections = new HashMap<>();

        static Heights read(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
            var state = new Heights();
            int[] entries = nbt.getIntArray("xyz");
            for (int i = 0; i + 2 < entries.length; i += 3)
                state.sections.put(ChunkPos.toLong(entries[i], entries[i + 2]), entries[i + 1]);
            return state;
        }

        void put(long column, int y) {
            Integer previous = sections.put(column, y);
            if (previous == null || previous != y) markDirty();
        }

        void remove(long column) {
            if (sections.remove(column) != null) markDirty();
        }

        @Override public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
            int[] entries = new int[3 * sections.size()];
            int i = 0;
            for (var entry : sections.entrySet()) {
                entries[i++] = ChunkPos.getPackedX(entry.getKey());
                entries[i++] = entry.getValue();
                entries[i++] = ChunkPos.getPackedZ(entry.getKey());
            }
            nbt.putIntArray("xyz", entries);
            return nbt;
        }
    }

    private static final class Binding {
        final Heights heights;
        final Set<Long> pending = new LinkedHashSet<>();
        final Set<Long> active = new HashSet<>();
        Binding(ServerWorld world) {
            heights = world.getPersistentStateManager().getOrCreate(TYPE, ID);
            var forced = world.getForcedChunks();
            if (heights.sections.keySet().removeIf(key -> !forced.contains(key.longValue()))) heights.markDirty();
            forced.forEach((long key) -> pending.add(key));
        }
    }

    public static void register() {
        ServerTickEvents.START_WORLD_TICK.register(NativeForcedColumns::tick);
        ServerWorldEvents.UNLOAD.register((server, world) -> close(world));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (var world : server.getWorlds()) close(world);
        });
    }

    private static Binding binding(ServerWorld world) {
        if (CubicAvailability.backend(world) != CubicAvailability.Backend.NATIVE_CUBIC) return null;
        return bindings.computeIfAbsent(world, Binding::new);
    }

    /** Called only on an actual vanilla transition, including remove-all and API removals. */
    public static void changed(ServerWorld world, int x, int z, boolean forced) {
        var state = binding(world);
        if (state == null) return;
        long column = ChunkPos.toLong(x, z);
        if (forced) {
            state.pending.add(column);
        } else {
            state.heights.remove(column);
            state.pending.remove(column);
            if (state.active.remove(column)) BodyVolumeLeases.releaseNativeInterest(world, new Owner(column));
        }
    }

    /** The command returns before the next tick, so there is no transient lease at spawn. */
    public static void remember(ServerWorld world, int x, int blockY, int z) {
        var state = binding(world);
        if (state != null) state.heights.put(ChunkPos.toLong(x, z), blockY >> 4);
    }

    static BodyVolumePlan.Column plan(long key, int section, int minBlockY, int topBlockY) {
        int bottom = minBlockY >> 4, top = (topBlockY - 1) >> 4;
        int y = Math.clamp(section, bottom, top);
        return new BodyVolumePlan.Column(ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key),
                Math.max(bottom, y - 1), Math.min(top, y + 1));
    }

    private static void tick(ServerWorld world) {
        var state = binding(world);
        if (state == null || state.pending.isEmpty()) return;
        var iterator = state.pending.iterator();
        int spawn = world.getSpawnPos().getY() >> 4;
        for (int i = 0; i < PER_TICK && iterator.hasNext(); i++) {
            long key = iterator.next();
            iterator.remove();
            if (!world.getForcedChunks().contains(key)) continue;
            int section = state.heights.sections.getOrDefault(key, spawn);
            var range = plan(key, section, world.getBottomY(), world.getTopY());
            int priority = Math.clamp(section, range.minY(), range.maxY());
            if (BodyVolumeLeases.requestNativeInterest(world, new Owner(key), range, priority)) {
                state.active.add(key);
            } else {
                DescentMod.LOGGER.warn("Could not track vertical range of forced column {} in {}",
                        range, world.getRegistryKey().getValue());
            }
        }
    }

    private static void close(ServerWorld world) {
        var state = bindings.remove(world);
        if (state != null)
            for (long key : state.active) BodyVolumeLeases.releaseNativeInterest(world, new Owner(key));
    }
}
