package com.terminaldetector.drmd.client.portal;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.presentation.ScenePresentation;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import com.terminaldetector.drmd.world.portal.gun.PortalShotFx;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.*;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Arm;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayDeque;

/** A single depth-tested batch for short-lived projection ribbons and contact rings. */
public final class PortalShotRenderer {
    private static final int MAX_VISIBLE = 32, TRAIL_TICKS = 5, FLASH_TICKS = 8, SIDES = 32;
    private static final float[] X = new float[SIDES + 1], Y = new float[SIDES + 1];
    private static final ArrayDeque<Pulse> pulses = new ArrayDeque<>();
    private static ClientWorld world;

    static {
        for (int i = 0; i <= SIDES; i++) {
            X[i] = (float) Math.cos(i * Math.TAU / SIDES);
            Y[i] = (float) Math.sin(i * Math.TAU / SIDES);
        }
    }

    private PortalShotRenderer() {}
    private record Pulse(Vec3d start, PortalShotFx fx, double born) {}

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(PortalShotFx.ID, (fx, context) ->
                context.client().execute(() -> receive(context.client(), fx)));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (world != client.world) {
                pulses.clear();
                world = null;
            } else if (world != null) {
                long now = world.getTime();
                pulses.removeIf(p -> now - p.born >= FLASH_TICKS || now < (long) p.born);
                if (pulses.isEmpty()) world = null;
            }
        });
    }

    private static void receive(MinecraftClient client, PortalShotFx fx) {
        if (client.world == null || !client.world.getRegistryKey().getValue().equals(fx.dimension())
                || !Double.isFinite(fx.from().squaredDistanceTo(fx.to()))) return;
        if (world != client.world) pulses.clear();
        world = client.world;
        if (pulses.size() == MAX_VISIBLE) pulses.removeFirst();
        Vec3d start = fx.from();
        var camera = client.gameRenderer.getCamera();
        // A line from the viewer's exact eye would collapse to a point. Anchor its
        // near end once in world space so a later head turn cannot move the trail.
        if (!camera.isThirdPerson() && client.player != null && camera.getFocusedEntity() == client.player
                && start.squaredDistanceTo(camera.getPos()) < 1 && start.squaredDistanceTo(fx.to()) > .36) {
            double hand = client.player.getMainArm() == Arm.LEFT ? .22 : -.22;
            start = camera.getPos().add(new Vec3d(camera.getHorizontalPlane()).multiply(.52))
                    .add(new Vec3d(camera.getDiagonalPlane()).multiply(hand))
                    .subtract(new Vec3d(camera.getVerticalPlane()).multiply(.18));
        }
        pulses.addLast(new Pulse(start, fx, world.getTime() + (double) client.getRenderTickCounter().getTickDelta(false)));
    }

    /** Draw after portal composition, while world depth and the PS1 scene target are still bound. */
    public static void draw(Camera camera, RenderTickCounter ticks, Matrix4f view, Matrix4f projection) {
        if (pulses.isEmpty() || world != MinecraftClient.getInstance().world || OffscreenWorldView.busy()) return;
        double now = world.getTime() + (double) ticks.getTickDelta(false);
        var eye = camera.getPos();
        var buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (var pulse : pulses) {
            float age = (float) Math.max(0, now - pulse.born);
            var fx = pulse.fx;
            int tint = fx.slot() == 1 ? 0x097aff : 0xff3709;
            int hot = fx.slot() == 1 ? 0xddfaff : 0xffefd0;
            var end = relative(view, eye, fx.to());
            if (age < TRAIL_TICKS && !fx.from().equals(fx.to())) {
                ribbon(buffer, relative(view, eye, pulse.start), end, tint, hot, fade(age / TRAIL_TICKS));
            }
            if (fx.impact() && age < FLASH_TICKS && end.z < -.06f) {
                flash(buffer, end, tint, hot, age / FLASH_TICKS);
            }
        }
        var built = buffer.endNullable();
        if (built == null) return;
        var saved = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var shader = RenderSystem.getShader();
        var stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        try (var fill = ScenePresentation.fillDebugPostprocess()) {
            stack.identity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            Layer.GLOW.draw(built);
        } finally {
            stack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(saved, sorting);
            RenderSystem.setShader(() -> shader);
        }
    }

    private static Vector3f relative(Matrix4f view, Vec3d eye, Vec3d point) {
        return view.transformPosition((float) (point.x - eye.x), (float) (point.y - eye.y),
                (float) (point.z - eye.z), new Vector3f());
    }

    private static float fade(float t) { return 1 - t * t * (3 - 2 * t); }

    private static int color(int rgb, float alpha) {
        return rgb | (Math.round(255 * alpha) << 24);
    }

    private static void ribbon(BufferBuilder b, Vector3f a, Vector3f z, int tint, int hot, float strength) {
        if (a.z >= -.05f && z.z >= -.05f) return;
        // A perpendicular in projected coordinates, without dividing by the near-plane depth.
        float dx = a.x * z.z - z.x * a.z, dy = a.y * z.z - z.y * a.z;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1e-6f) return;
        float nx = -dy / len, ny = dx / len;
        float start = width(-a.z), end = width(-z.z);
        float last = -1;
        int previous = tint;
        for (int i = 0; i < PROFILE.length; i++) {
            float edge = PROFILE[i];
            int next = i == 1 || i == 2 ? color(hot, strength) : i == 4 ? tint : color(tint, .86f * strength);
            vertex(b, a, nx, ny, start * last, previous);
            vertex(b, z, nx, ny, end * last, previous);
            vertex(b, z, nx, ny, end * edge, next);
            vertex(b, a, nx, ny, start * edge, next);
            previous = next;
            last = edge;
        }
    }

    private static final float[] PROFILE = {-.41f, -.14f, .14f, .41f, 1};
    private static float width(float depth) {
        return Math.max(.004f, Math.min(.052f, depth * .019f) + depth * .0035f);
    }

    private static void flash(BufferBuilder b, Vector3f p, int tint, int hot, float t) {
        float scale = Math.min(-p.z * .22f, .46f - p.z * .009f);
        float radius = scale * (1 - .86f * (1 - t) * (1 - t));
        int ridge = color(tint, fade(t)), centre = color(hot, fade(t) * (1 - t));
        for (int i = 0; i < SIDES; i++) {
            band(b, p, i, 0, centre, scale * (.38f + .32f * t), tint);
            band(b, p, i, radius * .75f, tint, radius, ridge);
            band(b, p, i, radius, ridge, radius * 1.18f, tint);
        }
    }

    private static void band(BufferBuilder b, Vector3f p, int i, float inner, int c0, float outer, int c1) {
        vertex(b, p, X[i], Y[i], inner, c0);
        vertex(b, p, X[i + 1], Y[i + 1], inner, c0);
        vertex(b, p, X[i + 1], Y[i + 1], outer, c1);
        vertex(b, p, X[i], Y[i], outer, c1);
    }

    private static void vertex(BufferBuilder b, Vector3f p, float x, float y, float radius, int color) {
        b.vertex(p.x + x * radius, p.y + y * radius, p.z).color(color);
    }

    private static final class Layer extends RenderLayer {
        static final RenderLayer GLOW = of("drmd_portal_pulse", VertexFormats.POSITION_COLOR,
                VertexFormat.DrawMode.QUADS, 8192, false, false, MultiPhaseParameters.builder()
                        .program(new RenderPhase.ShaderProgram(GameRenderer::getPositionColorProgram))
                        .transparency(TRANSLUCENT_TRANSPARENCY).cull(DISABLE_CULLING)
                        .writeMaskState(COLOR_MASK).build(false));

        private Layer() {
            super("drmd_portal_pulse_phases", VertexFormats.POSITION_COLOR, VertexFormat.DrawMode.QUADS,
                    8192, false, false, () -> {}, () -> {});
        }
    }
}
