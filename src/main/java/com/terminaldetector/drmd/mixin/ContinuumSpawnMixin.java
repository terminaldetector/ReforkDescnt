package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.block.Block;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Only vanilla's initial spawn search. Preserve Forge's spawn event, bonus chest and later respawns. */
@Mixin(MinecraftServer.class)
public abstract class ContinuumSpawnMixin {
    @WrapOperation(method = "setupSpawn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/network/SpawnLocating;findServerSpawnPoint(Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/util/math/ChunkPos;)Lnet/minecraft/util/math/BlockPos;"),
            require = 1, allow = 1)
    private static BlockPos drmd$initialCape(ServerWorld world, ChunkPos candidate, Operation<BlockPos> original) {
        if (PlanetScale.of(world) == null || CubicAvailability.backend(world) != CubicAvailability.Backend.NATIVE_CUBIC)
            return original.call(world, candidate);
        // setupSpawn already recorded the climate sampler's starting column. Respect other
        // packs that move it away from PlanetCoast's fixed, dry 4.5-block landing pad.
        var initial = world.getSpawnPos();
        if (initial.getX() != 8 || initial.getZ() != 8) return original.call(world, candidate);
        if (candidate.x != 0 || candidate.z != 0) return null;

        var column = CubicAvailability.fullColumnAt(world, new D6ChunkPos(0, 4, 0));
        if (column == null) {
            // On a new world BCC starts streaming only after setupSpawn. Vanilla's default
            // Y=64 is buried under the cape. Seed the spawn above its Y=68 crest without
            // forcing generation or treating placeholder air as an observed landing.
            return new BlockPos(8, 72, 8);
        }

        // A persisted heightmap can describe the Moon or a now-unloaded section. Inspect
        // only Y=64..79 in the resident cube and require a dry floor plus two clear cells.
        for (int x = 4; x <= 12; x++) for (int z = 4; z <= 12; z++) {
            int free = 0;
            for (int y = 79; y >= 64; y--) {
                var pos = new BlockPos(x, y, z);
                var state = column.getBlockState(pos);
                if (!state.getFluidState().isEmpty()) break;
                if (state.isAir()) {
                    free++;
                    continue;
                }
                if (free >= 2 && Block.isFaceFullSquare(state.getCollisionShape(world, pos), Direction.UP))
                    return pos.up();
                break;
            }
        }
        // Hybrid slopes may have no completely square upper face. Retain the same
        // above-crest fallback as a fresh cape only if the actual landing volume is clear.
        var fallback = new BlockPos(8, 72, 8);
        return column.getBlockState(fallback).isAir() && column.getBlockState(fallback.up()).isAir()
                ? fallback : null;
    }
}
