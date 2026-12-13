package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.hyrender.core.GeometryChanges;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.Map;
import java.util.WeakHashMap;

/** Only worlds with readers need a journal. The keys are weak and the journal is pure data. */
public final class TerrainChanges {
    private static final Map<ServerWorld, GeometryChanges> WORLDS = new WeakHashMap<>();
    private TerrainChanges() {}

    public static GeometryChanges.Cursor subscribe(ServerWorld world) {
        if (!world.getServer().isOnThread()) throw new IllegalStateException("Expected server thread");
        return WORLDS.computeIfAbsent(world, key -> new GeometryChanges()).subscribe();
    }

    public static void committed(ServerWorld world, BlockPos pos) {
        if (WORLDS.isEmpty() || !world.getServer().isOnThread()) return;
        var changes = WORLDS.get(world);
        if (changes != null) changes.changed(pos.getX(), pos.getY(), pos.getZ());
    }
}
