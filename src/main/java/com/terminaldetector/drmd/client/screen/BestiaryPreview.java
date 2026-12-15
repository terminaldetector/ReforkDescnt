package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.client.render.CyberGolemRenderer;
import com.terminaldetector.drmd.client.render.DronePanels;
import com.terminaldetector.drmd.client.render.EndReactorBossRenderer;
import com.terminaldetector.drmd.client.render.ReactorKeeperRenderer;
import com.terminaldetector.drmd.client.render.SubspaceFormRenderer;
import com.terminaldetector.drmd.entity.FlightEnemyKind;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.entity.model.FlightEnemyMesh;
import com.terminaldetector.drmd.entity.model.OblivionSeekerModel;
import com.terminaldetector.drmd.entity.model.ScannerModel;
import com.terminaldetector.drmd.entity.model.SpiderTurretModel;
import com.terminaldetector.drmd.entity.model.TripodModel;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.EntityModelLoader;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Bake only the selected private model. Never create a mob or touch the world renderer's models. */
final class BestiaryPreview {
    private static final int LIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;
    private static final int UV = OverlayTexture.DEFAULT_UV;
    private final Mesh mesh = new Mesh();
    private final Identifier texture;
    private final Quaternionf orientation = new Quaternionf();
    private final Vector3f min = new Vector3f(), max = new Vector3f();
    private float yaw, pitch;

    BestiaryPreview(BestiaryIndex.Entry entry, EntityModelLoader models) {
        var matrices = new MatrixStack();
        // Flight surfaces are already +Y up, +Z forward. Standing parts use the other convention.
        switch (entry.model()) {
            case TRIPOD, INFANTRY, SPIDER, SEEKER, MINE -> matrices.scale(1, -1, -1);
        }
        texture = switch (entry.model()) {
            case DRONE -> {
                for (int part = 0; part < 5; part++)
                    DronePanels.draw(part, entry.role(), 0, 3, true, true, false,
                            0, .5f, .4f, matrices.peek(), mesh, LIGHT, UV, -1);
                yield DronePanels.SKIN;
            }
            case FLIGHT -> flight(entry.flight());
            case TRIPOD -> {
                tripod(entry.walker(), matrices);
                yield skin("tripod");
            }
            case SPIDER -> {
                var root = SpiderTurretModel.getTexturedModelData().createModel();
                for (int i = 0; i < 4; i++) root.getChild("leg" + i).pitch = .36f;
                root.render(matrices, mesh, LIGHT, UV, -1);
                yield skin("spider_turret");
            }
            case SCANNER -> {
                var scanner = new ScannerModel(ScannerModel.getTexturedModelData().createModel());
                scanner.detail(true);
                scanner.render(matrices, mesh, LIGHT, UV, -1);
                yield skin("scanner");
            }
            case SEEKER -> {
                OblivionSeekerModel.getTexturedModelData().createModel().render(matrices, mesh, LIGHT, UV, -1);
                yield skin("oblivion_seeker");
            }
            case MINE -> {
                models.getModelPart(EntityModelLayers.SLIME).render(matrices, mesh, LIGHT, UV, -1);
                yield skin("air_mine");
            }
            case INFANTRY -> {
                var root = models.getModelPart(EntityModelLayers.ENDERMAN);
                root.getChild("right_arm").pitch = root.getChild("left_arm").pitch = -1.57f;
                root.getChild("left_arm").yaw = .45f;
                root.render(matrices, mesh, LIGHT, UV, -1);
                yield Identifier.ofVanilla("textures/entity/enderman/enderman.png");
            }
            case GOLEM -> {
                CyberGolemRenderer.drawPreview(entry.golem(), matrices, mesh, LIGHT);
                yield CyberGolemRenderer.TEXTURE;
            }
            case KEEPER -> {
                ReactorKeeperRenderer.drawModel(matrices, mesh, LIGHT);
                yield ReactorKeeperRenderer.TEXTURE;
            }
            case REACTOR -> {
                EndReactorBossRenderer.drawPreview(matrices, mesh, LIGHT);
                yield EndReactorBossRenderer.TEXTURE;
            }
            case FORM, BOSS_FORM -> {
                // The ribbon generator needs a nonzero eye distance when calculating wire widths.
                matrices.translate(0, 0, -5);
                SubspaceFormRenderer.drawPreview(matrices, mesh, entry.model() == BestiaryIndex.Model.BOSS_FORM);
                yield SubspaceFormRenderer.FILAMENT;
            }
        };
        reset();
    }

    private static Identifier skin(String name) {
        return Identifier.of("drmd", "textures/entity/" + name + ".png");
    }

    private Identifier flight(FlightEnemyKind kind) {
        boolean plated = kind != FlightEnemyKind.TELEPORT_FLYER;
        for (var face : FlightEnemyMesh.faces(kind)) {
            var n = face.normal();
            for (int i = 0; i < 4; i++) {
                int corner = Math.min(i, face.vertices().size() - 1);
                var p = face.vertices().get(corner);
                mesh.vertex(p.x(), p.y(), p.z()).color(0xff000000 | face.rgb())
                        .texture(plated ? face.panel().u(corner, false) : 0, plated ? face.panel().v(corner) : 0)
                        .normal(n.x(), n.y(), n.z());
            }
        }
        return plated ? DronePanels.SKIN : Identifier.ofVanilla("textures/misc/white.png");
    }

    private void tripod(TripodClass variant, MatrixStack matrices) {
        var root = TripodModel.getTexturedModelData().createModel();
        int kit = variant.ordinal();
        TripodModel.applyVariant(root, kit);
        var body = root.getChild("chassis");
        var neck = body.getChild("neck");
        neck.pitch = .4f;
        neck.getChild("head").pitch = -.4f;
        for (int i = 0; i < 3; i++) {
            body.getChild("socket" + i).visible = false;
            var upper = root.getChild("hip" + i).getChild("upper" + i);
            var lower = upper.getChild("lower" + i);
            upper.pitch = (float) Math.atan2(100 * variant.footRadius() / variant.height() - 10, 23);
            lower.pitch = -.05f - upper.pitch;
            lower.getChild("ankle").pitch = .05f;
        }
        root.render(matrices, mesh, LIGHT, UV, -1);
        body.rotate(matrices);
        TripodModel.drawWreckMantle(kit, matrices, mesh, LIGHT, UV, -1);
    }

    void reset() { yaw = -.63f; pitch = .33f; rotate(0, 0); }

    void rotate(double dx, double dy) {
        yaw += (float) dx * .018f;
        pitch = Math.clamp(pitch + (float) dy * .018f, -1.5f, 1.5f);
        orientation.rotationX(pitch).rotateY(yaw);
        min.set(Float.POSITIVE_INFINITY);
        max.set(Float.NEGATIVE_INFINITY);
        var p = new Vector3f();
        for (var v : mesh.vertices) {
            orientation.transform(p.set(v.x, v.y, v.z));
            min.min(p);
            max.max(p);
        }
    }

    void draw(DrawContext ctx, int left, int top, int w, int h) {
        if (mesh.vertices.isEmpty() || w <= 8 || h <= 8) return;
        float scale = Math.min((w - 8) / (max.x - min.x), (h - 8) / (max.y - min.y));
        if (!Float.isFinite(scale)) return;
        var matrices = ctx.getMatrices();
        ctx.draw();
        ctx.enableScissor(left, top, left + w, top + h);
        matrices.push();
        try {
            matrices.translate(left + w * .5f, top + h * .5f, 128);
            matrices.scale(scale, -scale, Math.min(scale, 192 / (max.z - min.z)));
            matrices.translate(-(min.x + max.x) * .5f, -(min.y + max.y) * .5f, -(min.z + max.z) * .5f);
            matrices.multiply(orientation);
            var pose = matrices.peek();
            var out = ctx.getVertexConsumers().getBuffer(RenderLayer.getEntityCutoutNoCull(texture));
            for (var v : mesh.vertices)
                out.vertex(pose, v.x, v.y, v.z).color(v.tint).texture(v.u, v.v)
                        .overlay(UV).light(LIGHT).normal(pose, v.nx, v.ny, v.nz);
            ctx.draw();
        } finally {
            matrices.pop();
            ctx.disableScissor();
        }
    }

    private record Vertex(float x, float y, float z, int tint, float u, float v, float nx, float ny, float nz) {}

    /** All model writers finish their vertices with the normal, including ModelPart's bulk writer. */
    private static final class Mesh implements VertexConsumer {
        final List<Vertex> vertices = new ArrayList<>();
        private float x, y, z, u, v;
        private int tint = -1;
        @Override public VertexConsumer vertex(float x, float y, float z) {
            this.x = x; this.y = y; this.z = z;
            return this;
        }
        @Override public VertexConsumer color(int r, int g, int b, int a) {
            tint = a << 24 | r << 16 | g << 8 | b;
            return this;
        }
        @Override public VertexConsumer texture(float u, float v) { this.u = u; this.v = v; return this; }
        @Override public VertexConsumer overlay(int u, int v) { return this; }
        @Override public VertexConsumer light(int u, int v) { return this; }
        @Override public VertexConsumer normal(float nx, float ny, float nz) {
            vertices.add(new Vertex(x, y, z, tint, u, v, nx, ny, nz));
            return this;
        }
    }
}
