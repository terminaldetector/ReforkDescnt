package com.terminaldetector.drmd.client.render;

import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import org.joml.Vector3f;
import java.util.ArrayList;

/** Shared faceted casing. The beacon and solid panels share a buffer and a depth pass. */
public final class MineHull {
    private static final int SHELL = 0, RIM = 1, BEACON = 2;
    private static final int FULL = 0xf000f0;
    private static final Face[] NEAR = bake(true), FAR = bake(false);

    // Renderer-local scratch avoids both temporary vectors allocated by each of
    // VertexConsumer's matrix overloads. No entity or world is retained.
    private final Vector3f position = new Vector3f();
    private final Vector3f normal = new Vector3f();

    private record Point(float x, float y, float z) {}
    private record Face(Point a, Point b, Point c, Point d, float nx, float ny, float nz, int material) {}

    private static Point corner(float x, float y, float z, int side) {
        return switch (side) {
            case 0 -> new Point(x, y, z);
            case 1 -> new Point(z, y, -x);
            case 2 -> new Point(-x, y, -z);
            default -> new Point(-z, y, x);
        };
    }

    private static void strip(ArrayList<Face> faces, float low, float high, float lower, float upper, int material) {
        float dy = high - low, dr = lower - upper;
        float length = (float) Math.sqrt(dy * dy + dr * dr);
        for (int i = 0; i < 4; i++) {
            var normal = corner(0, dr / length, dy / length, i);
            faces.add(new Face(corner(-lower, low, lower, i), corner(lower, low, lower, i),
                    corner(upper, high, upper, i), corner(-upper, high, upper, i),
                    normal.x, normal.y, normal.z, material));
        }
    }

    private static Face[] bake(boolean close) {
        var faces = new ArrayList<Face>();
        if (close) {
            strip(faces, -.24f, -.145f, .14f, .27f, RIM);
            strip(faces, -.145f, -.036f, .27f, .24f, SHELL);
            strip(faces, -.036f, .036f, .24f, .24f, BEACON);
            strip(faces, .036f, .145f, .24f, .27f, SHELL);
            strip(faces, .145f, .24f, .27f, .14f, RIM);
        } else {
            strip(faces, -.24f, 0, .14f, .27f, BEACON);
            strip(faces, 0, .24f, .27f, .14f, BEACON);
        }
        float r = .14f;
        for (int sign : new int[]{-1, 1}) {
            float y = .24f * sign, z = sign * r;
            faces.add(new Face(new Point(-r,y,z), new Point(r,y,z), new Point(r,y,-z),
                    new Point(-r,y,-z), 0, sign, 0, BEACON));
        }
        return faces.toArray(Face[]::new);
    }

    public static void preview(MatrixStack.Entry entry, VertexConsumer out, int overlay) {
        new MineHull().draw(entry, out, 0, 6, 0, 0, 1, -1, FULL, overlay, true);
    }

    void draw(MatrixStack.Entry entry, VertexConsumer out, int id, float age, double distanceSquared,
                     float centre, float scale, int argb, int light, int overlay, boolean textured) {
        // A slow, staggered status light replaces expanding boxes and particle trails.
        float wave = MathHelper.sin((age + (id & 31)) * (MathHelper.TAU / 24f));
        int brightness = 210 + (int)(44 * wave);
        int signal = argb & 0xff000000 | (((argb >> 16) & 255) * brightness >> 8) << 16
                | (((argb >> 8) & 255) * brightness >> 8) << 8 | ((argb & 255) * brightness >> 8);
        int shell = textured ? 0xffffffff : 0xff293747;
        int rim = textured ? 0xffb8c6d1 : 0xff627989;
        for (Face face : distanceSquared < 24 * 24 * scale * scale ? NEAR : FAR) {
            int color = face.material == BEACON ? signal : face.material == SHELL ? shell : rim;
            int lit = face.material == BEACON ? FULL : light;
            entry.transformNormal(face.nx, face.ny, face.nz, normal);
            vertex(entry, out, face.a, centre, scale, color, lit, overlay, 0, 1);
            vertex(entry, out, face.b, centre, scale, color, lit, overlay, 1, 1);
            vertex(entry, out, face.c, centre, scale, color, lit, overlay, 1, 0);
            vertex(entry, out, face.d, centre, scale, color, lit, overlay, 0, 0);
        }
    }

    private void vertex(MatrixStack.Entry entry, VertexConsumer out, Point p, float centre,
                               float scale, int color, int light, int overlay, float u, float v) {
        entry.getPositionMatrix().transformPosition(p.x * scale, centre + p.y * scale, p.z * scale, position);
        out.vertex(position.x, position.y, position.z).color(color).texture(u, v)
                .overlay(overlay).light(light).normal(normal.x, normal.y, normal.z);
    }
}
