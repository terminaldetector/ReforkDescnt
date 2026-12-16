package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.client.compat.OptiFineBridge;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.planet.PlanetClientState;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.world.atmosphere.AtmosphereColumn;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import net.minecraft.client.render.Camera;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.lang.reflect.Method;

/** Atmosphere used by the native world pass, PS1 presentation and the cloud layer. */
public final class SkyContinuum {
    private static boolean irisChecked;
    private static Method shaderPackInUse;
    private static Object irisApi;
    private static boolean irisUnavailable;

    private SkyContinuum() {}

    public static boolean stockSkyNearEarth(Camera camera) {
        if (DescentConfig.moonShape != DescentConfig.MoonShape.SKY || camera == null) return false;
        var world = net.minecraft.client.MinecraftClient.getInstance().world;
        var scale = com.terminaldetector.drmd.world.level.PlanetScale.of(world);
        var eye = camera.getPos();
        return scale == null ? eye.y < ContinuumAltitudeProfile.END_START_Y
                : scale.depth(eye.x, eye.y, eye.z) > -ContinuumAltitudeProfile.END_START;
    }

    public static boolean active(ClientWorld world) {
        // Planetary skies are part of the generator. Old client switches controlled flat-world overlays.
        return world != null && (com.terminaldetector.drmd.world.level.PlanetScale.of(world) != null
                || DescentConfig.hybridRender && DescentConfig.levelSky && AtmosphereColumn.applies(world));
    }

    public static AtmosphereColumn.Sample sample(ClientWorld world, Vec3d position) {
        if (ContinuumAltitudeProfile.applies(world)) {
            return AtmosphereColumn.sampleContinuum(world, position.x, position.y, position.z);
        }
        return AtmosphereColumn.sample(position.y, observedGroundHeight(world, position.x, position.z), world.getTopY());
    }

    public static Vec3d tint(ClientWorld world, Vec3d vanilla, Vec3d position) {
        if (DescentClientState.isVoidEnding()) return Vec3d.ZERO;
        var air = sample(world, position);
        double daylight = Math.max(vanilla.x, Math.max(vanilla.y, vanilla.z));
        var upperSky = new Vec3d(0.10, 0.26, 0.63).multiply(daylight);
        var weather = RegionalCloudRenderer.local(world);
        return vanilla.lerp(upperSky, air.thinning()).multiply(1 - air.vacuum())
                .multiply(1 - .38 * weather.cloud()).add(.32*weather.flash(), .37*weather.flash(), .47*weather.flash());
    }

    /** Samples the received ground field. Unknown ground has the generator sea level as a fallback. */
    private static double observedGroundHeight(ClientWorld world, double x, double z) {
        double base = world.getSeaLevel();
        int x0 = (int) Math.floor((x - 8) / 16) * 16 + 8;
        int z0 = (int) Math.floor((z - 8) / 16) * 16 + 8;
        double tx = (x - x0) / 16;
        double tz = (z - z0) / 16;
        double north = MathHelper.lerp(tx, ground(x0, z0, base), ground(x0 + 16, z0, base));
        double south = MathHelper.lerp(tx, ground(x0, z0 + 16, base), ground(x0 + 16, z0 + 16, base));
        return MathHelper.lerp(tz, north, south);
    }

    private static double ground(int x, int z, double base) {
        float observed = PlanetClientState.INSTANCE.observedSurfaceY(x, z, 0);
        return observed == SurfaceSection.NO_HEIGHT || observed > base + 256 ? base : observed;
    }

    public static float nativeAirColorScale(ClientWorld world, Camera camera) {
        if (!active(world) || !ContinuumAltitudeProfile.applies(world) || OffscreenWorldView.busy()
                || shaderPackActive() || Ps1SkyBackground.protectedView(camera, false)) return 1f;
        return sample(world, camera.getPos()).density();
    }

    /** Only the main, clear-air vanilla fog is extended. Shader packs retain their render state. */
    public static void applyNativeFog(ClientWorld world, Camera camera, boolean protectedView, float viewDistance) {
        if (!active(world) || protectedView || OffscreenWorldView.busy() || shaderPackActive()) return;
        float clear = 1 - sample(world, camera.getPos()).density();
        float rain = RegionalCloudRenderer.local(world).rain();
        if ((clear <= 0 && rain <= 0) || !Float.isFinite(viewDistance)) return;
        float start = RenderSystem.getShaderFogStart();
        float end = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(MathHelper.lerp(clear, start, Math.max(start, viewDistance)) * (1 - .75f * rain));
        RenderSystem.setShaderFogEnd(MathHelper.lerp(clear, end, Math.max(end, viewDistance * 1.75f)) * (1 - .46f * rain));
    }

    /** Missing or incompatible Iris API leaves custom GL draws disabled for that installation. */
    public static boolean shaderPackActive() {
        if (OptiFineBridge.mode().ownsSky()) return true;
        if (!irisChecked) {
            irisChecked = true;
            if (PlatformLoader.getInstance().isModLoaded("iris")) {
                try {
                    var api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    irisApi = api.getMethod("getInstance").invoke(null);
                    shaderPackInUse = api.getMethod("isShaderPackInUse");
                } catch (ReflectiveOperationException | LinkageError failure) {
                    disableIrisBridge(failure);
                }
            }
        }
        if (shaderPackInUse == null) return irisUnavailable;
        try {
            return (boolean) shaderPackInUse.invoke(irisApi);
        } catch (ReflectiveOperationException | LinkageError failure) {
            disableIrisBridge(failure);
            return true;
        }
    }

    private static void disableIrisBridge(Throwable failure) {
        irisUnavailable = true;
        irisApi = null;
        shaderPackInUse = null;
        DescentMod.LOGGER.warn("Iris shader state unavailable; retaining pack-owned render passes", failure);
    }
}
