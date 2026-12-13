package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.world.World;

/**
 * Terrain ownership for the current main view only. Voxy has no stable provider API on 1.21.1.
 * Observe the completed opaque pass instead of the mod list, a config flag or a cached renderer.
 */
public final class VoxyCoverage {
    private static final Frame<World> MAIN = new Frame<>();

    private VoxyCoverage() {}

    static void register() {
        WorldRenderEvents.START.register(ctx -> MAIN.begin(ctx.world(), OffscreenWorldView.busy()));
        WorldRenderEvents.END.register(ctx -> MAIN.end(OffscreenWorldView.busy()));
    }

    /** Invoked by the optional Voxy mixin after the terrain pipeline, before BEFORE_ENTITIES. */
    public static void terrainRendered() {
        MAIN.rendered(MinecraftClient.getInstance().world, OffscreenWorldView.busy());
    }

    public static boolean covers(World world) {
        return MAIN.drawn && world != null && world.getRegistryKey() == World.OVERWORLD
                && MAIN.covers(world, CubicAvailability.backend(world), OffscreenWorldView.busy());
    }

    static final class Frame<W> {
        private W current;
        private boolean drawn;

        void begin(W world, boolean secondary) {
            if (secondary) return;
            current = world;
            drawn = false;
        }

        void rendered(W world, boolean secondary) {
            if (!secondary && world != null && world == current) drawn = true;
        }

        boolean covers(W world, CubicAvailability.Backend backend, boolean secondary) {
            return drawn && !secondary && current == world && backend == CubicAvailability.Backend.STOCK;
        }

        void end(boolean secondary) {
            if (!secondary) begin(null, false);
        }
    }
}
