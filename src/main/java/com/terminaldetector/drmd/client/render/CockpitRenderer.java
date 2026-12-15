package com.terminaldetector.drmd.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.flight.DescentCamera;
import com.terminaldetector.drmd.client.flight.ShipAttitudeClient;
import com.terminaldetector.drmd.client.hud.DescentHud;
import com.terminaldetector.drmd.client.hud.TerrainMap3d;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/** Fixed pilot-eye lens. The ship can roll and the world lens can zoom independently. */
public final class CockpitRenderer {
    private CockpitRenderer() {}

    public static void register() {
        WorldRenderEvents.AFTER_TRANSLUCENT.register(CockpitRenderer::render);
    }

    public static boolean visible(MinecraftClient mc) {
        return mc.player != null && mc.world != null && mc.currentScreen == null && mc.options != null
                && DescentClientState.enabled && DescentConfig.cockpit && !mc.options.hudHidden
                && mc.options.getPerspective().isFirstPerson() && DescentCamera.ownsView()
                && (!DescentConfig.hud || !TerrainMap3d.isOpen())
                && (SolPilotRenderer.freeHull(mc.player) || mc.player.getVehicle() instanceof PyroShipEntity);
    }

    private static void render(WorldRenderContext context) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!DescentCamera.ownsView(context.camera())) return;
        boolean console = visible(mc);
        var mounts = WeaponViewRenderer.mounts(mc);
        boolean equipment = mounts != null && mounts.hasBuiltin();
        if (!console && !equipment) return;
        if (com.terminaldetector.drmd.client.presentation.ScenePresentation.deferOverlay(context, CockpitRenderer::render)) return;
        int width = mc.getWindow().getScaledWidth(), height = mc.getWindow().getScaledHeight();
        if (width < 270 || height < 120) return;

        // Match the vanilla 182 px hotbar and allow for the offhand cell. The two
        // consoles have a common scale even on narrow windows and ultrawide displays.
        float recess = mc.player.getOffHandStack().isEmpty() ? 96 : 122;
        float unit = Math.min(height / 680f, (width * .5f - recess - 4) / 170f);
        float h = height / unit;
        var projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var shader = RenderSystem.getShader();
        var view = RenderSystem.getModelViewStack();
        var tint = RenderSystem.getShaderColor();
        float r=tint[0], g=tint[1], b=tint[2], a=tint[3];
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST), write = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE), blend = GL11.glIsEnabled(GL11.GL_BLEND);
        view.pushMatrix();
        try {
            view.identity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(new Matrix4f().setPerspective((float)Math.toRadians(60),
                    (float)width / height, 1, 2 * h), sorting);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1,1,1,1);
            RenderSystem.setShader(GameRenderer::getPositionColorProgram);
            var buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            if (equipment) mounts.draw(mc, buffer, context.tickCounter().getTickDelta(false));
            if (console) {
                var mesh = new SolConsoleMesh(buffer, h, recess / unit, Math.min(25 / unit, 45),
                        MathHelper.clamp(DescentConfig.cockpitOpacity, .2f, 1f));
                mesh.housing();
                if (DescentConfig.cockpitInstruments) {
                    mesh.instruments(DescentHud.commandedThrust(), DescentHud.boosting(mc),
                            DescentClientState.energy / Math.max(1f, DescentClientState.energyMax),
                            DescentClientState.shield / Math.max(1f, DescentClientState.shieldMax),
                            DescentCamera.hudRoll(), DescentClientState.pitch, DescentClientState.radar);
                    if (DescentClientState.radar) drawContacts(mc, mesh, context.tickCounter().getTickDelta(false));
                }
            }
            BufferRenderer.drawWithGlobalProgram(buffer.end());
        } finally {
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderColor(r,g,b,a);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(write);
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
        }
    }

    private static void drawContacts(MinecraftClient mc, SolConsoleMesh mesh, float delta) {
        var attitude = DescentClientState.attitudeValid ? ShipAttitudeClient.get() : null;
        Vec3d forward = attitude == null ? mc.player.getRotationVec(delta) : attitude.forward();
        Vec3d right = attitude == null ? Vec3d.fromPolar(0, mc.player.getYaw() + 90) : attitude.right();
        Vec3d up = attitude == null ? right.crossProduct(forward) : attitude.up();
        Vec3d eye = mc.player.getCameraPosVec(delta);
        double range = DescentHud.radarRange();
        for (var entity : DescentHud.scanContacts(mc)) {
            if (!entity.isAlive() || entity == mc.player.getVehicle()) continue;
            var v = entity.getLerpedPos(delta).subtract(eye).multiply(1 / range);
            if (v.lengthSquared() > 1) continue;
            mesh.contact((float)v.dotProduct(right), (float)v.dotProduct(up),
                    (float)v.dotProduct(forward), DescentHud.hostile(entity));
        }
    }
}
