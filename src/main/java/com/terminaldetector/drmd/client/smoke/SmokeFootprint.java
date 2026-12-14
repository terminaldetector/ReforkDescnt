package com.terminaldetector.drmd.client.smoke;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.function.IntBinaryOperator;

/** Per-view billboard support against the actual projection, including off-axis portal views. */
final class SmokeFootprint {
    private final Matrix4f clip = new Matrix4f();
    private final Vector4f[] planes = new Vector4f[6];
    private final float[] spans = new float[6];

    SmokeFootprint() {
        for (int i = 0; i < planes.length; i++) planes[i] = new Vector4f();
    }

    void begin(Matrix4f projection, Matrix4f view, Vector3f right, Vector3f up) {
        projection.mul(view, clip);
        for (int i = 0; i < planes.length; i++) {
            var p = clip.frustumPlane(i, planes[i]);
            // The most positive of the four corner projections, relative to the centre.
            spans[i] = Math.abs(p.x * right.x + p.y * right.y + p.z * right.z)
                    + Math.abs(p.x * up.x + p.y * up.y + p.z * up.z);
        }
    }

    boolean visible(float x, float y, float z, float size) {
        for (int i = 0; i < planes.length; i++) {
            var p = planes[i];
            if (p.x * x + p.y * y + p.z * z + p.w + size * spans[i] < -.001f) return false;
        }
        return true;
    }

    // Trim geometry and UVs together, leaving a transparent texel for bilinear sampling.
    // A resource pack with opaque edges keeps its entire quad.
    static float inset(int width, int height, IntBinaryOperator rgba) {
        if (width != height || width > 512 || width < 5) return 0;
        int margin = width / 2;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if ((rgba.applyAsInt(x, y) >>> 24) == 0) continue;
                margin = Math.min(margin, Math.min(Math.min(x, width - 1 - x), Math.min(y, height - 1 - y)));
                if (margin < 2) return 0;
            }
        }
        return (margin - 1) / (float) width;
    }
}
