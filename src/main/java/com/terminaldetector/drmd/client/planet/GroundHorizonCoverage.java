package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.access.WorldAccess;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.lang.ref.WeakReference;

/** Preserves a depth-tested ground backdrop through native terrain render handoff. */
final class GroundHorizonCoverage {
    private static final int[] FOOTPRINT = {-24, 0, 24};
    private static final double MAX_BRIDGE_OPACITY = .68;
    private static final double MIN_SKY_FILL_OPACITY = .24;
    private static final double BRIDGE_START = 16;
    private static final double BRIDGE_END = 112;
    private static final double COVERAGE_RESPONSE_SECONDS = .24;

    private WeakReference<World> observedWorld = new WeakReference<>(null);
    private long sampledTick = Long.MIN_VALUE;
    private long lastFrame;
    private double coverage;
    private double observedCoverage;

    float opacity(MinecraftClient client, Vec3d eye, long seed, float altitudeOpacity, double clip,
                  boolean observedOnly, double ground, HorizonChart chart) {
        var world = client.world;
        if (observedWorld.get() != world) {
            observedWorld = new WeakReference<>(world);
            sampledTick = Long.MIN_VALUE;
            lastFrame = 0;
        }
        if (altitudeOpacity >= 1) return 1;
        if (!Double.isFinite(ground)) return altitudeOpacity;
        double drop = Math.max(0, eye.y - ground);
        if (drop <= BRIDGE_START) return altitudeOpacity;

        long tick = world.getTime();
        if (tick != sampledTick) {
            sampledTick = tick;
            observedCoverage = availableFootprint(client, eye, seed, observedOnly, chart);
        }
        long now = System.nanoTime();
        if (lastFrame == 0 || now - lastFrame > 1_000_000_000L) {
            coverage = observedCoverage;
        } else {
            double dt = Math.min(.1, Math.max(0, (now - lastFrame) * 1e-9));
            double weight = 1 - Math.exp(-dt / COVERAGE_RESPONSE_SECONDS);
            coverage += (observedCoverage - coverage) * weight;
        }
        lastFrame = now;
        // A present column can still lie past the ordinary renderer's projection.
        double inProjection = HorizonProjection.nativeWeight(clip,drop);
        return bridgeOpacity(altitudeOpacity, drop, coverage * inProjection);
    }

    private static double availableFootprint(MinecraftClient client, Vec3d eye, long seed, boolean observedOnly,
                                             HorizonChart chart) {
        if (client.worldRenderer.getCompletedChunkCount() == 0) return 0;
        var access = WorldAccess.of(client.world);
        double resident = 0;
        for (int dx : FOOTPRINT) for (int dz : FOOTPRINT) {
            double x = eye.x + dx, z = eye.z + dz;
            double y = chart != null ? PlanetClientState.INSTANCE.chartGround(x,z,chart)
                    : PlanetClientState.INSTANCE.surfaceForCoverage((int)Math.floor(x), (int)Math.floor(z),seed, observedOnly);
            if (!Double.isFinite(y)) continue;
            // Transform the centre of the outward block. A negative axis
            // would otherwise pick the adjacent cube at a 16-block boundary.
            var surface = chart == null ? BlockPos.ofFloored(x, surfaceBlockY(y), z)
                    : BlockPos.ofFloored(chart.world(x,surfaceBlockY(y)+.5,z));
            if (access.readIfLoaded(surface).isPresent() && client.worldRenderer.isRenderingReady(surface)) resident++;
        }
        return resident / (FOOTPRINT.length * FOOTPRINT.length);
    }

    /** Survey Y is the top face. At a section boundary the block above can
     * already be loaded while the section containing the ground is absent. */
    static int surfaceBlockY(double y) {
        return (int)Math.ceil(y) - 1;
    }

    static float bridgeOpacity(float altitudeOpacity, double drop, double estimatedCoverage) {
        double bridge = smoothstep(drop, BRIDGE_START, BRIDGE_END);
        // A FULL cube can lose its rendered mesh as the eye climbs. Reserve some backdrop even
        // when residency is complete. The existing Horizon depth test protects native terrain.
        double opacity = MIN_SKY_FILL_OPACITY + (1 - estimatedCoverage) * (MAX_BRIDGE_OPACITY - MIN_SKY_FILL_OPACITY);
        return (float) (altitudeOpacity + (1 - altitudeOpacity) * bridge * opacity);
    }

    private static double smoothstep(double x, double from, double to) {
        double t = Math.max(0, Math.min(1, (x - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }
}
