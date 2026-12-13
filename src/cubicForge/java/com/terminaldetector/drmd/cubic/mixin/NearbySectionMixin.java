package com.terminaldetector.drmd.cubic.mixin;

import dev.fallingcloud.bettercubicchunks.chunk.ICubicColumn;
import dev.fallingcloud.bettercubicchunks.client.ClientCubeGate;
import dev.fallingcloud.bettercubicchunks.client.ClientCubeHandler;
import dev.fallingcloud.bettercubicchunks.client.ICubicViewArea;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Prime nearby surfaces when the camera has moved through the occlusion graph's old window. */
@Mixin(value = LevelRenderer.class, remap = false)
public abstract class NearbySectionMixin {
    @Shadow private ClientLevel level;
    @Shadow private ViewArea viewArea;
    @Shadow private SectionRenderDispatcher sectionRenderDispatcher;
    @Unique private long drmd$lastTick = Long.MIN_VALUE;
    @Unique private int drmd$cursor;

    @Inject(method = "compileSections", at = @At("TAIL"), require = 1)
    private void drmd$primeNearby(Camera camera, CallbackInfo ci) {
        if (level == null || !(viewArea instanceof ICubicViewArea cubic) || !cubic.bcc$isCubic()) return;
        long now = level.getGameTime();
        if (now == drmd$lastTick) return;
        drmd$lastTick = now;
        var dispatcher = sectionRenderDispatcher;
        // Native visible work always goes first. Never wait for a worker or upload here.
        if (dispatcher.getFreeBufferCount() == 0 || dispatcher.getToBatchCount() > 2 || dispatcher.getToUpload() > 2) return;
        var centre = camera.getBlockPosition();
        var pos = new BlockPos.MutableBlockPos();
        int submitted = 0;
        RenderRegionCache cache = null;
        // Amortize the 5x5x5 neighbourhood. The render grid wraps; validate the exact XYZ origin.
        for (int scan = 0; scan < 25 && submitted < 2; scan++) {
            int i = drmd$cursor;
            drmd$cursor = (i + 1) % 125;
            int x = (centre.getX() >> 4) + i % 5 - 2;
            int y = (centre.getY() >> 4) + i / 25 - 2;
            int z = (centre.getZ() >> 4) + i / 5 % 5 - 2;
            pos.set(x << 4, y << 4, z << 4);
            if (level.isOutsideBuildHeight(pos)) continue;
            var render = ((ViewAreaAccess) viewArea).drmd$sectionAt(pos);
            if (render == null || !render.isDirty() || !render.getOrigin().equals(pos)
                    || render.getCompiled() != SectionRenderDispatcher.CompiledSection.UNCOMPILED) continue;
            var chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
            if (chunk == null) continue;
            var state = ((ICubicColumn) chunk).bcc$state();
            int index = level.getSectionIndexFromSectionY(y);
            if (state == null || !state.hasData(index) || !state.isMaterialized(index)
                    || chunk.getSections()[index].hasOnlyAir() || ClientCubeHandler.isLightPending(level,x,y,z)
                    || ClientCubeGate.isHeld(level,x,y,z) || !render.hasAllNeighbors()
                    || !level.getLightEngine().lightOnInSection(SectionPos.of(x,y,z))) continue;
            if (cache == null) cache = new RenderRegionCache();
            render.rebuildSectionAsync(dispatcher, cache);
            render.setNotDirty();
            submitted++;
        }
    }
}
