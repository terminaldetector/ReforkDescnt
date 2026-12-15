package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.compat.CubicSpawnWindow;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.server.network.SpawnLocating;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The second bottom test belongs to the downward loop, after the vanilla
 * dimension, heightmap and water checks. Keep its block, fluid, shape and final
 * player clearance checks intact. The shared floor lives for this XZ call only. */
@Mixin(SpawnLocating.class)
abstract class CubicSpawnWindowMixin {
    @ModifyExpressionValue(method="findOverworldSpawn", at=@At(value="INVOKE",
            target="Lnet/minecraft/server/world/ServerWorld;getBottomY()I", ordinal=1), require=1, allow=1)
    private static int drmd$spawnFloor(int bottom, ServerWorld world, int x, int z,
                                      @Local(index=5) int motionHeight,
                                      @Share("drmd$spawnFloor") LocalRef<Integer> cached) {
        Integer floor = cached.get();
        if (floor != null) return floor;
        int limit = bottom;
        if (PlanetScale.of(world) != null && CubicAvailability.onWorldThread(world)
                && CubicAvailability.backend(world)==CubicAvailability.Backend.NATIVE_CUBIC) {
            limit = CubicSpawnWindow.floor(bottom, motionHeight, y ->
                    CubicAvailability.available(world, new D6ChunkPos(x >> 4, y, z >> 4)));
        }
        cached.set(limit);
        return limit;
    }
}
