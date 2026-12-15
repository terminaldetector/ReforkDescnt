package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.client.presentation.ScenePresentation;
import com.terminaldetector.drmd.world.level.ArchonMoon;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Box;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/** Analytic exterior of the same sphere sampled by the cubic noise router. */
final class ArchonMoonRenderer {
    private static ShaderProgram shader;
    private static VertexBuffer quad;
    private static LunarShellHandoff.Window window;
    private static int[] rows;
    private static long sampledAt;

    private ArchonMoonRenderer() {}

    static void register() {
        CoreShaderRegistrationCallback.EVENT.register(context -> context.register(
                Identifier.of("drmd", "lunar_shell"), VertexFormats.POSITION, program -> shader = program));
    }

    static boolean ready() { return shader != null; }

    static void draw(MinecraftClient client, ClientWorld world, Matrix4f view, Matrix4f projection, Vec3d eye, Box cube,
                     double surfaceDistance, double range, LunarLighting lighting, float alpha,
                     int regolith, int stone, int underside) {
        if (shader == null) return;
        // |eye-center|^2 - R^2 in double precision; subtracting these large squares on the GPU loses sub-block contact.
        double y = cube == null ? ArchonMoon.CENTER_Y : .5 * (cube.maxY + cube.minY);
        double dx = ArchonMoon.CENTER_X - eye.x, dy = y - eye.y, dz = ArchonMoon.CENTER_Z - eye.z;
        double distance = Math.sqrt(dx*dx + dy*dy + dz*dz);
        boolean square = cube != null && LunarLighting.square();
        double radius = cube == null ? LunarLighting.projectedRadius(eye.y) : LunarLighting.projectedRadius(cube, eye.y);
        double half = cube == null ? 0 : .5 * (cube.maxX - cube.minX);
        if (square) {
            half = LunarLighting.squareHalf(cube, eye.y);
            radius = Math.sqrt(3) * half;
        }
        double gap = (distance - radius) * (distance + radius);
        // Inside the enclosing sphere the camera can still be outside the physical cube.
        shader.getUniform("CubeTerms").set(radius > half ? (float)half : 0f, (float)surfaceDistance);
        shader.getUniform("CenterDelta").set((float) dx, (float) dy, (float) dz);
        shader.getUniform("ShellTerms").set((float) gap, (float) (Math.sqrt(Math.max(0, gap)) / distance),
                (float) (radius / distance));
        shader.getUniform("SunAndAlpha").set(lighting.x(), lighting.y(), lighting.z(), alpha);
        shader.getUniform("LunarAir").set(lighting.daylight(), lighting.shadowOpacity());
        setColor("Regolith", regolith);
        setColor("Stone", stone);
        setColor("Underside", underside);
        if (cube == null) setHandoff(client, world, eye, range);
        else shader.getUniform("Handoff").set(0f, 0f, -1f, 0f);

        if (quad == null) {
            var out = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION);
            out.vertex(-1, -1, 0);
            out.vertex(-1, 1, 0);
            out.vertex(1, 1, 0);
            out.vertex(1, -1, 0);
            quad = new VertexBuffer(VertexBuffer.Usage.STATIC);
            quad.bind();
            quad.upload(out.end());
        } else {
            quad.bind();
        }
        boolean wire = ScenePresentation.inWireframeWorld();
        shader.getUniform("Wireframe").set(wire ? 1 : 0);
        if (!wire) {
            quad.draw(view, projection, shader);
            return;
        }
        // The helper quad only bounds the ray pass. Rasterizing its edges gives a diagonal instead of the moon.
        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL);
        try {
            quad.draw(view, projection, shader);
        } finally {
            GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_LINE);
        }
    }

    private static void setColor(String uniform, int rgb) {
        shader.getUniform(uniform).set((rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f);
    }

    private static void setHandoff(MinecraftClient client, ClientWorld world, Vec3d eye, double range) {
        var current = LunarShellHandoff.near(eye, range);
        if (current == null) {
            window = null;
            shader.getUniform("Handoff").set(0f, 0f, -1f, 0f);
            return;
        }
        long now = System.nanoTime();
        if (!current.equals(window) || now - sampledAt >= LunarCelestialRenderer.COVERAGE_REFRESH_NANOS) {
            var probe = new BlockPos.Mutable();
            rows = current.sample((x, y, z) -> LunarCelestialRenderer.sectionReady(client, world, x, y, z, probe));
            window = current;
            sampledAt = now;
        }
        shader.getUniform("Handoff").set((float) (window.firstU() * 16 - window.eyeU(eye)),
                (float) (window.firstV() * 16 - window.eyeV(eye)), (float) window.axis(), (float) (range * 2));
        shader.getUniform("Rows0").set((float) rows[0], (float) rows[1], (float) rows[2], (float) rows[3]);
        shader.getUniform("Rows1").set((float) rows[4], (float) rows[5], (float) rows[6]);
    }

    static void clearCoverage() { window = null; }

    static void release() {
        clearCoverage();
        if (quad != null) {
            quad.close();
            quad = null;
        }
    }
}
