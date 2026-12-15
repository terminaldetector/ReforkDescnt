package com.terminaldetector.drmd.mixin.client;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.client.sky.BeltCatalogueRenderer;
import com.terminaldetector.drmd.client.sky.LunarCelestialRenderer;
import com.terminaldetector.drmd.client.sky.Ps1SkyBackground;
import com.terminaldetector.drmd.client.sky.SkyContinuum;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.*;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(WorldRenderer.class)
public class Ps1SkyBackgroundMixin {

    @Inject(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/client/render/WorldRenderer;setupTerrain(Lnet/minecraft/client/render/Camera;Lnet/minecraft/client/render/Frustum;ZZ)V",shift=At.Shift.BEFORE))
    private void beforeExternalLods(RenderTickCounter counter,boolean outlines,Camera camera,GameRenderer renderer,LightmapTextureManager lightmap,Matrix4f position,Matrix4f projection,CallbackInfo ci){
        com.terminaldetector.drmd.client.sky.OrbitalBeltSkyRenderer.beforeExternalLods(counter,camera,position);
    }
    @Inject(method="renderSky",at=@At("HEAD"))
    private void before(Matrix4f view,Matrix4f projection,float delta,Camera camera,boolean foggy,Runnable setupFog,CallbackInfo ci){
        Ps1SkyBackground.draw(view,projection,delta,camera,foggy);
    }

    @WrapOperation(method = "renderSky", require = 0,
            slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/client/render/WorldRenderer;MOON_PHASES:Lnet/minecraft/util/Identifier;")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/BufferRenderer;drawWithGlobalProgram(Lnet/minecraft/client/render/BuiltBuffer;)V", ordinal = 0))
    private void drmd$moon(BuiltBuffer buffer, Operation<Void> draw) {
        var world = MinecraftClient.getInstance().world;
        if (ownsSky() && (DescentClientState.isVoidEnding() || LunarCelestialRenderer.replacesVanillaMoon(world))) {
            buffer.close();
        } else {
            draw.call(buffer);
        }
    }

    @WrapOperation(method = "renderSky", require = 0,
            slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/client/render/WorldRenderer;SUN:Lnet/minecraft/util/Identifier;"),
                    to = @At(value = "FIELD", target = "Lnet/minecraft/client/render/WorldRenderer;MOON_PHASES:Lnet/minecraft/util/Identifier;")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/BufferRenderer;drawWithGlobalProgram(Lnet/minecraft/client/render/BuiltBuffer;)V"))
    private void drmd$sun(BuiltBuffer buffer, Operation<Void> draw) {
        if (ownsSky() && DescentClientState.isVoidEnding()) buffer.close();
        else draw.call(buffer);
    }

    @Inject(method = "renderSky", at = @At("RETURN"))
    private void drmd$lunarSilhouette(Matrix4f view, Matrix4f projection, float delta, Camera camera,
                                      boolean foggy, Runnable setupFog, CallbackInfo ci) {
        // A sky override can omit the vanilla MOON_PHASES draw. Orbit rendering
        // belongs to the sky stage even then, and also when the stock Moon is selected.
        if (ownsOrbit() && !DescentClientState.isVoidEnding()
                && !Ps1SkyBackground.protectedView(camera, foggy)) {
            float exposure = Ps1SkyBackground.skyExposure();
            LunarCelestialRenderer.draw(view, projection, delta, camera, exposure);
            BeltCatalogueRenderer.draw(view, projection, delta, camera, exposure);
        }
        com.terminaldetector.drmd.client.sky.RegionalCloudRenderer.sky(view, projection, delta, camera, foggy);
    }

    @ModifyExpressionValue(method = "renderSky", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/world/ClientWorld;getStarBrightness(F)F"))
    private float drmd$stars(float vanilla) {
        var client = MinecraftClient.getInstance();
        if (!ownsSky()) return vanilla;
        if (DescentClientState.isVoidEnding()) return 0;
        float vacuum = SkyContinuum.sample(client.world, client.gameRenderer.getCamera().getPos()).vacuum();
        return Math.max(vanilla, 0.7f * vacuum);
    }

    @ModifyExpressionValue(method = "renderSky", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/DimensionEffects;getFogColorOverride(FF)[F"))
    private float[] drmd$twilight(float[] vanilla) {
        if (vanilla == null || !ownsSky()) return vanilla;
        var client = MinecraftClient.getInstance();
        float exposure = DescentClientState.isVoidEnding() ? 0f
                : SkyContinuum.sample(client.world, client.gameRenderer.getCamera().getPos()).density();
        if (exposure <= 0) return null;
        if (exposure >= 1) return vanilla;
        var result = vanilla.clone();
        result[3] *= exposure;
        return result;
    }

    @Unique
    private boolean ownsSky() {
        return ownsOrbit() && !SkyContinuum.stockSkyNearEarth(MinecraftClient.getInstance().gameRenderer.getCamera());
    }

    @Unique
    private boolean ownsOrbit() {
        return SkyContinuum.active(MinecraftClient.getInstance().world)
                && !SkyContinuum.shaderPackActive() && !OffscreenWorldView.busy();
    }
}
