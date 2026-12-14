package com.terminaldetector.drmd.client.smoke;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.function.IntBinaryOperator;

/** Per-view billboard support against the actual projection, including off-axis portal views. */
final class SmokeFootprint {
    private final Matrix4f clip = new Matrix4f();
    private final Vector4f rightClip = new Vector4f(), upClip = new Vector4f(), center = new Vector4f();
    private final Vector4f[] planes = new Vector4f[6];
    private final float[] spans = new float[6];

    SmokeFootprint() {
        for (int i = 0; i < planes.length; i++) planes[i] = new Vector4f();
    }

    void begin(Matrix4f projection, Matrix4f view, Vector3f right, Vector3f up) {
        projection.mul(view, clip);
        clip.transform(rightClip.set(right.x, right.y, right.z, 0));
        clip.transform(upClip.set(up.x, up.y, up.z, 0));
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

    // Conservative viewport fraction after cropping. Angular size alone cannot
    // bound translucent fill when zoomed in or looking through an off-axis portal.
    float coverage(float x, float y, float z, float radius, Bounds bounds) {
        clip.transform(center.set(x, y, z, 1));
        float left = 1, right = -1, bottom = 1, top = -1;
        for (int i = 0; i < 4; i++) {
            float dx = radius * (2 * ((i & 1) == 0 ? bounds.left : bounds.right) - 1);
            float dy = radius * (1 - 2 * (i < 2 ? bounds.top : bounds.bottom));
            float w = center.w + rightClip.w * dx + upClip.w * dy;
            if (!(w > 0)) return 1; // crosses the eye plane
            float u = (center.x + rightClip.x * dx + upClip.x * dy) / w;
            float v = (center.y + rightClip.y * dx + upClip.y * dy) / w;
            left = Math.min(left, u);
            right = Math.max(right, u);
            bottom = Math.min(bottom, v);
            top = Math.max(top, v);
        }
        return .25f * (Math.min(1, right) - Math.max(-1, left))
                * (Math.min(1, top) - Math.max(-1, bottom));
    }

    /** All distances in texture coordinates. Both corners on a row share a cut,
     * so the two end caps and the middle strip have exactly matching edges. */
    record Bounds(float left, float top, float right, float bottom, float topCut, float bottomCut) {
        static final Bounds FULL = new Bounds(0,0,1,1,0,0);
        static final Bounds EMPTY = new Bounds(0,0,0,0,0,0);

        float extent() {
            return Math.max(1 - 2 * left, Math.max(1 - 2 * top, 2 * bottom - 1));
        }

        boolean trimCorners(float radius, double depth) {
            return (topCut > 0 || bottomCut > 0) && radius >= .12 * depth;
        }
    }

    // Support includes a full texel on each side for bilinear sampling. If a pack
    // paints near a wrapping edge, keep the whole sprite, including its corners.
    static Bounds bounds(int width, int height, IntBinaryOperator rgba) {
        if (width != height || width > 512) return Bounds.FULL;
        if (width < 5) {
            // Resource packs commonly disable an effect with a transparent 1x1 sprite.
            for (int y = 0; y < height; y++) for (int x = 0; x < width; x++)
                if ((rgba.applyAsInt(x, y) >>> 24) != 0) return Bounds.FULL;
            return Bounds.EMPTY;
        }
        int side = width, top = width, bottom = width, topDiagonal = width, bottomDiagonal = width;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if ((rgba.applyAsInt(x, y) >>> 24) == 0) continue;
                int dx = Math.min(x, width - 1 - x), dy = height - 1 - y;
                if (dx < 2 || y < 2 || dy < 2) return Bounds.FULL;
                side = Math.min(side, dx);
                top = Math.min(top, y);
                bottom = Math.min(bottom, dy);
                topDiagonal = Math.min(topDiagonal, dx + y);
                bottomDiagonal = Math.min(bottomDiagonal, dx + dy);
            }
        }
        if (side == width) return Bounds.EMPTY;
        // For each non-transparent texel, its nearest corner is at least
        // topDiagonal - side - top pixels from the cropped rectangle's corner.
        int w = width - 2 * (side - 1), h = height - top - bottom + 2;
        int cap = (Math.min(w, h) - 1) / 2;
        int a = Math.min(cap, topDiagonal - side - top);
        int b = Math.min(cap, bottomDiagonal - side - bottom);
        // Only spend extra vertices when this saves at least 5% of the rectangle.
        if (20 * (a * a + b * b) < w * h) a = b = 0;
        float n = width;
        return new Bounds((side - 1) / n, (top - 1) / n, (width - side + 1) / n,
                (height - bottom + 1) / n, a / n, b / n);
    }
}
