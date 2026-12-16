package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.render.OffscreenGlState;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.planet.PlanetClientState;
import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.orbit.EarthHalo;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;

/**
 * Cubism PlanetView's cached six-face overview adapted for an actual sphere.
 * On 1.21.1 the mesh can go directly to clear depth with depth writes disabled.
 * Native blocks, DH, and observed edits therefore always win over the overview.
 */
final class CubismPlanetView {
    private static final CubismSurveyTexture SURVEY = new CubismSurveyTexture();
    private static ShaderProgram program;
    private static PlanetScale scale;
    private static long salt;
    private static FutureTask<CubismEarthMesh> pending;
    private static CubismEarthMesh uploading;
    private static final VertexBuffer[] faces = new VertexBuffer[6];
    private static int uploaded;
    private static boolean failed;
    private static CompletableFuture<CubismUpload> refining;
    private static CubismRelief.Focus preparing;
    private static VertexBuffer relief;
    private static CubismRelief.Focus focus;
    private static long nextRefinement;
    private static boolean announced;

    private CubismPlanetView() {}

    static void register() {
        CubismRingView.register();
        CubismStationView.register();
        MeridianView.register();
        CoreShaderRegistrationCallback.EVENT.register(ctx -> ctx.register(
                Identifier.of("drmd", "cubism_planet"), VertexFormats.POSITION_COLOR, shader -> program = shader));
    }

    static void release() {
        CubismRingView.release();
        SURVEY.release();
        if (pending != null) pending.cancel(true);
        pending = null;
        CubismUpload.discard(refining);
        preparing = null;
        refining = null;
        if (relief != null) relief.close();
        relief = null;
        focus = null;
        nextRefinement = 0;
        announced = false;
        uploading = null;
        scale = null;
        failed = false;
        for (int i = 0; i < faces.length; i++) {
            if (faces[i] != null) faces[i].close();
            faces[i] = null;
        }
        uploaded = 0;
    }

    static void draw(ClientWorld world, Matrix4f view, Matrix4f projection, float delta, Vec3d eye, float exposure) {
        PlanetScale current = PlanetScale.of(world);
        var belt = current == null ? EarthHalo.scaleOf(world) : current;
        if (!DescentConfig.cubismFarView || belt == null) {
            if (scale != null) release();
            else CubismRingView.release();
            return;
        }
        // Older saves have real columns and a belt but no spherical geology.
        // Never project an invented globe over the measured terrain in those saves.
        if (current != null && program != null) drawEarth(view, projection, delta, eye, exposure, current, world);
        else if (scale != null) release();
        CubismRingView.draw(world, belt, view, projection, delta, eye, exposure);
    }

    private static void drawEarth(Matrix4f view, Matrix4f projection, float delta, Vec3d eye,
                                  float exposure, PlanetScale current, ClientWorld world) {
        var key = PlanetClientState.INSTANCE.coastSalt(current);
        if (scale != null && (scale != current || key.isEmpty() || salt != key.getAsLong())) release();
        if (failed || key.isEmpty()) return;
        double altitude = -current.depth(eye.x, eye.y, eye.z);
        if (!(altitude > 96)) return;
        scale = current;
        long snapshot = salt = key.getAsLong();
        boolean approach = altitude < current.earthRadius()*.30;
        if (approach) {
            var target = new CubismRelief.Focus(eye.x, eye.y-current.earthCenterY(), eye.z, altitude);
            if (refining == null && (focus == null ||
                    (System.nanoTime()-nextRefinement >= 0 && !focus.covers(target)))) {
                preparing = target;
                refining = CubismUpload.prepare(VertexFormat.DrawMode.TRIANGLES, data -> {
                    var surface = CubismRelief.build(current,snapshot,target);
                    int[] rgb = surface.colours();
                    float[] xyz = surface.positions();
                    for (int i=0; i<surface.count(); i++) {
                        int j=3*i;
                        data.vertex(xyz[j],xyz[j+1],xyz[j+2]).color(0xff000000 | rgb[i]);
                    }
                });
            }
        } else if (uploaded == 0 && pending == null && uploading == null) {
            pending = new FutureTask<>(() -> CubismEarthMesh.build(current, snapshot));
            Thread.ofPlatform().name("drmd-cubism-earth").priority(Thread.MIN_PRIORITY).daemon().start(pending);
        }
        if (relief == null && uploaded == 0 && uploading == null &&
                (pending == null || !pending.isDone()) && (refining == null || !refining.isDone())) return;
        try (var state = new OffscreenGlState()) {
            if (pending != null && pending.isDone()) {
                if (pending.state() == java.util.concurrent.Future.State.FAILED)
                    throw new IllegalStateException("Planet map failed", pending.exceptionNow());
                uploading = pending.resultNow();
                pending = null;
            }
            if (uploading != null) {
                uploadFace();
                if (uploaded == faces.length) uploading = null;
            }
            if (refining != null && refining.isDone()) {
                var ready = refining;
                refining = null;
                try (var batch = ready.join()) {
                    if (relief == null) relief = new VertexBuffer(VertexBuffer.Usage.STATIC);
                    batch.upload(relief);
                    focus = preparing;
                    preparing = null;
                }
                nextRefinement = System.nanoTime() + 750_000_000L;
            }
            // Replace the entire surface at once, never draw a second layer
            // through a patch boundary. A pending update leaves the old globe intact.
            boolean detailed = relief != null && (approach || uploaded < faces.length);
            if (!detailed && uploaded < faces.length) return;
            if (!announced) {
                DescentMod.LOGGER.info("Cubism Earth ready for {} (six faces, radius {})", scale.id(), scale.earthRadius());
                announced = true;
            }
            float alpha = exposure * (float)LunarCelestialRenderer.smoothstep(96, 480, altitude);
            if (!(alpha > 0)) return;
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.enableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1, 1, 1, alpha);
            double angle = world.getSkyAngle(delta) * 2 * Math.PI;
            program.getUniform("EarthSun").set((float)-Math.sin(angle), (float)Math.cos(angle), 0f);
            program.getUniform("EarthEye").set((float)eye.x, (float)(eye.y - scale.earthCenterY()), (float)eye.z);
            program.getUniform("EarthChart").set((float)scale.earthRadius(), (float)(1 + 6*scale.ordinal()));
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            state.plainSampler(0);
            state.plainSampler(1);
            com.terminaldetector.drmd.client.planet.HorizonMaterials.bind(program);
            program.addSampler("EarthSurvey", SURVEY.update(PlanetClientState.INSTANCE.surveyAt(scale,eye.x,eye.y,eye.z)));
            program.initializeUniforms(detailed ? VertexFormat.DrawMode.TRIANGLES : VertexFormat.DrawMode.QUADS,
                    view, projection,
                    net.minecraft.client.MinecraftClient.getInstance().getWindow());
            program.bind();
            try {
                if (detailed) {
                    relief.bind();
                    relief.draw();
                } else for (var face : faces) {
                    face.bind();
                    face.draw();
                }
            } finally {
                program.unbind();
                program.addSampler("EarthSurvey", -1);
                program.addSampler("SurfaceAtlas", -1);
            }
        } catch (RuntimeException | LinkageError ex) {
            release();
            failed = true;
            DiagProblems.record("sky", "Cubism Earth unavailable: " + ex);
            DescentMod.LOGGER.warn("Cubism Earth overview unavailable", ex);
        }
    }

    private static void uploadFace() {
        int[] rgb = uploading.colours();
        float[] xyz = uploading.positions();
        int count = rgb.length / faces.length;
        var buffer = faces[uploaded] = new VertexBuffer(VertexBuffer.Usage.STATIC);
        var data = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (int i = uploaded * count; i < (uploaded + 1) * count; i++) {
            int j = 3*i;
            data.vertex(xyz[j], xyz[j+1], xyz[j+2]).color(0xff000000 | rgb[i]);
        }
        buffer.bind();
        buffer.upload(data.end());
        uploaded++;
    }
}
