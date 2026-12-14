package com.terminaldetector.drmd.client.render.terrain;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Render-thread only. Cull before writing vertices, preserving the GPU's
 * winding decision even with camera roll or view bob baked into projection. */
final class CellView {
    static final int ALL = 63;
    // Same order as Direction. Each proxy face points inward.
    static final int[] EXIT = {0,4,5,1, 2,3,7,6, 0,1,3,2, 4,6,7,5, 0,2,6,4, 1,5,7,3};
    private static final float MARGIN = .001f;
    private final Matrix4f projection = new Matrix4f(), view = new Matrix4f(), clip = new Matrix4f();
    private final Matrix3f planes = new Matrix3f();
    private final Vector3f eye = new Vector3f();
    private boolean ready;

    private void update(Matrix4fc projection, Matrix4fc view) {
        if (this.projection.equals(projection, 0f) && this.view.equals(view, 0f)) return;
        this.projection.set(projection);
        this.view.set(view);
        clip.set(projection).mul(view);
        // Perspective centre is where clip X, Y and W vanish. Z is irrelevant,
        // including under oblique near clipping. Orthographic, reflected and
        // ill-conditioned projections retain all faces for hardware clipping.
        planes.set(clip.m00(), clip.m01(), clip.m03(),
                   clip.m10(), clip.m11(), clip.m13(),
                   clip.m20(), clip.m21(), clip.m23());
        ready = planes.determinant() < -1e-5f;
        if (ready) {
            planes.invert().transform(-clip.m30(), -clip.m31(), -clip.m33(), eye);
            ready = eye.isFinite();
        }
    }

    // Use one perspective centre for CPU winding and GPU ray origins. Bob and
    // roll may be split between the two matrices. The returned vector is borrowed.
    org.joml.Vector3fc perspectiveEye(Matrix4fc projection, Matrix4fc view) {
        update(projection, view);
        return ready ? eye : null;
    }

    int faces(Matrix4fc projection, Matrix4fc view, Matrix4fc pose, int bounds, boolean proxy) {
        if ((pose.properties() & Matrix4fc.PROPERTY_TRANSLATION) == 0) return ALL;
        update(projection, view);
        if (!ready) return ALL;
        // A proxy traces from its exit. A polygon mesh draws outward faces.
        // For meshes only discard a direction when the eye is on the wrong
        // side of EVERY possible cut plane, including interior cavity walls.
        int x = sides(eye.x - pose.m30(), bounds);
        int y = sides(eye.y - pose.m31(), bounds >>> 8);
        int z = sides(eye.z - pose.m32(), bounds >>> 16);
        int inward = y | z << 2 | x << 4;
        return proxy ? inward : ((inward & 21) << 1) | ((inward & 42) >>> 1);
    }

    private static int sides(float eye, int span) {
        if (eye < (span & 15) * .25f - MARGIN) return 2;
        if (eye > ((span >>> 4) & 15) * .25f + MARGIN) return 1;
        return 3;
    }
}
