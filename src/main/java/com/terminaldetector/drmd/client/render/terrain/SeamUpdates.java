package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.compat.OptiFineBridge;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.CarvedDebris;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.chunk.ChunkBuilder;
import net.minecraft.client.render.chunk.ChunkRendererRegionBuilder;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.World;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/** Client/main thread. Do not force chunks or retain render sections across a frame. */
public final class SeamUpdates {
    private static final boolean TRACE=Boolean.getBoolean("drmd.seamTrace");
    private static final SeamBatch pending=new SeamBatch();
    private static WeakReference<World> owner=new WeakReference<>(null);

    private SeamUpdates() {}

    static void register() {
        CarvedDebris.bindSurface(SeamUpdates::changed);
    }

    private static void changed(CarvedBlockEntity cell) {
        if (!cell.naturalSurface()) return;
        var client=MinecraftClient.getInstance();
        if (!client.isOnThread() || client.world!=cell.getWorld() || client.player==null) return;
        var pos=cell.getPos();
        if (pos.getSquaredDistance(client.player.getBlockPos())>16*16) return;
        if (owner.get()!=client.world) {
            pending.clear();
            owner=new WeakReference<>(client.world);
        }
        pending.add(pos.getX(),pos.getY(),pos.getZ());
    }

    /** Use vanilla's nearby-player compile path with one shared render snapshot.
     * The ordinary upload pass publishes the results before any terrain draw.
     * Larger bursts and unloaded sections keep the normal async scheduler. */
    public static void flush(List<ChunkBuilder.BuiltChunk> visible, ChunkBuilder builder) {
        if (pending.empty() || OffscreenWorldView.busy() || OptiFineBridge.shadowPass()) return;
        try {
            if (!pending.ready() || builder==null || visible==null) return;
            var world=MinecraftClient.getInstance().world;
            if (world==null || world!=owner.get()) return;
            var group=new ArrayList<ChunkBuilder.BuiltChunk>(8);
            for (var section : visible) {
                var pos=section.getOrigin();
                if (!pending.contains(pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4)) continue;
                if (!section.shouldBuild() || !world.getLightingProvider().isLightingEnabled(ChunkSectionPos.from(pos))) return;
                group.add(section);
                if (group.size()>8) return;
            }
            if (group.size()<2) return;
            long start=TRACE?System.nanoTime():0;
            var regions=new ChunkRendererRegionBuilder();
            for (var section:group) {
                builder.rebuild(section,regions);
                section.cancelRebuild();
            }
            if (TRACE) DescentMod.LOGGER.info("HyRender seam batch sections={} compileUs={}",
                    group.size(),(System.nanoTime()-start)/1000);
        } finally {
            pending.clear();
        }
    }
}
