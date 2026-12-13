package com.terminaldetector.drmd.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.world.compat.EarthSkySources;
import com.terminaldetector.drmd.world.compat.SkySectionIndex;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.ChunkToNibbleArrayMap;
import net.minecraft.world.chunk.light.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Run vanilla source propagation a second time only in the affected Earth band.
 * The lighting executor owns the scope; client cubes still use server light packets. */
@Mixin(ChunkSkyLightProvider.class)
public abstract class EarthSkyLightMixin<M extends ChunkToNibbleArrayMap<M>, S extends LightStorage<M>>
        extends ChunkLightProvider<M, S> {
    protected EarthSkyLightMixin(ChunkProvider provider, S storage) { super(provider, storage); }
    @Unique private boolean drmd$earth;

    @Unique private boolean drmd$scaled() {
        return chunkProvider.getWorld() instanceof ServerWorld world && PlanetScale.of(world) != null;
    }

    @WrapMethod(method = "propagateLight")
    private void drmd$earthLight(ChunkPos pos, Operation<Void> run) {
        run.call(pos);
        if (!drmd$scaled()) return;
        var index = ((SkySectionIndex.Access) lightStorage).drmd$skyColumns();
        int top = EarthSkySources.CEILING >> 4, min = EarthSkySources.FLOOR >> 4;
        if (index == null || index.gap(pos.x, top, pos.z, min) == top - min) return;
        var chunk = chunkProvider.getChunk(pos.x, pos.z);
        if (chunk == null || chunk.getChunkSkyLight().getMaxSurfaceY() < EarthSkySources.CEILING) return;
        drmd$earth = true;
        try { run.call(pos); } finally { drmd$earth = false; }
    }

    @WrapOperation(method = "propagateLight", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/SkyLightStorage;getTopSectionForColumn(J)I"))
    private int drmd$top(SkyLightStorage storage, long column, Operation<Integer> original) {
        int top = original.call(storage, column);
        return drmd$earth ? Math.min(top, EarthSkySources.CEILING >> 4) : top;
    }

    @WrapOperation(method = "propagateLight", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/SkyLightStorage;getMinSectionY()I"))
    private int drmd$floor(SkyLightStorage storage, Operation<Integer> original) {
        int bottom = original.call(storage);
        return drmd$earth ? Math.max(bottom, EarthSkySources.FLOOR >> 4) : bottom;
    }

    @WrapOperation(method = "propagateLight", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/ChunkSkyLightProvider;method_51589(II)Lnet/minecraft/world/chunk/light/ChunkSkyLight;"))
    private ChunkSkyLight drmd$sources(ChunkSkyLightProvider provider, int x, int z, Operation<ChunkSkyLight> original) {
        if (drmd$earth && chunkProvider.getChunk(x,z) instanceof Chunk chunk) return new EarthSkySources(chunk);
        return original.call(provider, x, z);
    }

    @WrapMethod(method = "method_51529")
    private void drmd$edit(long pos, Operation<Void> run) {
        int y = BlockPos.unpackLongY(pos);
        if (y < EarthSkySources.FLOOR || y >= EarthSkySources.CEILING || !drmd$scaled()) {
            run.call(pos);
            return;
        }
        drmd$earth = true;
        try { run.call(pos); } finally { drmd$earth = false; }
    }

    @Inject(method = "method_51585", at = @At("RETURN"), cancellable = true)
    private void drmd$editSource(int x, int z, int fallback, CallbackInfoReturnable<Integer> result) {
        int height = result.getReturnValueI();
        if (drmd$earth && height != fallback && height >= EarthSkySources.CEILING
                && chunkProvider.getChunk(x >> 4,z >> 4) instanceof Chunk chunk) {
            result.setReturnValue(EarthSkySources.source(chunk, x & 15, z & 15));
        }
    }

    // Vanilla visits every section below a changed light source. Its body does nothing
    // for absent arrays. Jump directly to the next resident section before testing it.
    @ModifyExpressionValue(method = "method_51586", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/SkyLightStorage;isAboveMinHeight(I)Z"))
    private boolean drmd$nextSource(boolean active, int x, int z, int height, int minY,
                                    @Local(index = 8) LocalIntRef section) {
        if (!active) return false;
        var index = ((SkySectionIndex.Access) lightStorage).drmd$skyColumns();
        if (index == null) return true;
        int min = minY >> 4;
        if (height >= EarthSkySources.CEILING && drmd$scaled())
            min = Math.max(min, EarthSkySources.CEILING >> 4);
        int y = section.get();
        if (y < min) return false;
        int next = y - index.gap(x >> 4, y + 1, z >> 4, min);
        if (next < min) return false;
        section.set(next);
        return true;
    }

    @WrapOperation(method = "method_51591", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/light/SkyLightStorage;isAtOrAboveTopmostSection(J)Z"))
    private boolean drmd$stop(SkyLightStorage storage, long section, Operation<Boolean> original) {
        return drmd$earth && ChunkSectionPos.unpackY(section) >= EarthSkySources.CEILING >> 4
                || original.call(storage, section);
    }
}
