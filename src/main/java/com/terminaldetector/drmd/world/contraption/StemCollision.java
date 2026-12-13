package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.geometry.HybridOwnership;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/** Only queried for live stalks. Preserve vanilla baking, generation and virtual block views. */
public final class StemCollision {
    private static final Map<MinecraftServer, PhysicsProfileState> PROFILES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static BooleanSupplier clientExpanded = () -> false;

    private StemCollision() {}

    public static void bindClient(BooleanSupplier expanded) { clientExpanded = expanded; }

    private static boolean expanded(World world) {
        if (world.isClient) return clientExpanded.getAsBoolean();
        if (!(world instanceof ServerWorld server) || !server.getServer().isOnThread()) return false;
        // Cache the mutable authority, never the toggle. No disk or saved-state lookup on the hot path.
        var owner = server.getServer();
        var settings = PROFILES.get(owner);
        if (settings == null) {
            if (owner.getOverworld() == null) return false;
            settings = PhysicsProfileState.get(server);
            PROFILES.put(owner,settings);
        }
        return settings.profile() == com.terminaldetector.drmd.physics.PhysicsProfile.EXPANDED;
    }

    public static VoxelShape live(BlockState state, BlockView view, BlockPos pos) {
        World world = view instanceof WorldChunk chunk ? chunk.getWorld() : view instanceof World w ? w : null;
        if (world == null || HybridOwnership.virtualAssembly(view) || !expanded(world)
                || StructuralMaterials.stemFamily(state) == null || StructuralMaterials.wet(state)) return null;
        // A standing cactus keeps its inset damage surface and a live leaf can still tilt.
        // Detached columns use continuous vertical primitives for structural connectivity.
        if (state.isOf(Blocks.CACTUS) || state.isOf(Blocks.BIG_DRIPLEAF)) return null;
        var shape = StructuralMaterials.shape(state);
        if (!state.hasModelOffset()) return shape;
        var offset = state.getModelOffset(view,pos);
        return shape.offset(offset.x,offset.y,offset.z);
    }
}
