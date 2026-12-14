package com.terminaldetector.drmd.client.render.terrain;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CellViewTest {
    private static final int FULL = 0x404040;

    @Test void rayOriginMatchesProjectionWithBobAndSixAxisMotion() {
        var c = new CellView();
        var v = new Matrix4f().rotationZ(1.6f).rotateX(-.9f).translate(.15f, -.2f, .01f);
        var p = new Matrix4f().perspective(1.3f, 1.6f, .05f, 1024).translate(-.11f, .2f, .14f);
        var eye = c.perspectiveEye(p, v);
        assertNotNull(eye);
        var start = new Vector4f(eye, 1f).mul(v).mul(p);
        assertEquals(0, start.x, 1e-6);
        assertEquals(0, start.y, 1e-6);
        assertEquals(0, start.w, 1e-6);
        assertTrue(start.z < 0);
        assertNull(c.perspectiveEye(p.identity(), v));
        assertNull(c.perspectiveEye(p.perspective(1, 1, .1f, 128), v.scale(-1, 1, 1)));
    }

    @Test void insideGrazingAndUnusualViewsKeepBothSides() {
        var c = new CellView();
        var p = new Matrix4f().perspective(1, 1, .05f, 1024);
        var v = new Matrix4f();
        var pos = new Matrix4f().translation(-.5f, -.5f, -.5f);
        assertEquals(63, c.faces(p, v, pos, FULL, true));
        assertEquals(63, c.faces(p, v, pos.translation(.0001f, -1f, 0f), FULL, false));
        pos.translation(1, 1, -5);
        // Eye is below and west of the block, and south of it.
        assertEquals(2 | 4 | 32, c.faces(p, v, pos, FULL, true));
        assertEquals(1 | 8 | 16, c.faces(p, v, pos, FULL, false));
        assertEquals(63, c.faces(p, v, new Matrix4f(pos).rotateZ(1), FULL, true));
        assertEquals(63, c.faces(p, v.scaling(-1, 1, 1), pos, FULL, true));
        assertEquals(63, c.faces(p.identity(), v.identity(), pos, FULL, true));
        assertEquals(63, c.faces(p.zero(), v, pos, FULL, true));
    }

    @Test void emittedFacesIncludeEveryFrontFacingTriangleUnderRollBobAndPartialMasks() {
        var c = new CellView();
        var staging = new CellUploads(1);
        var rng = new Random(390);
        var v = new Matrix4f();
        var p = new Matrix4f();
        int vertices = 0;
        for (int n = 0; n < 512; n++) {
            // Mutate the same matrices as Minecraft. Eye shift can reside in either one.
            p.identity().perspective(1.4f, 1.6f, .05f, 1000)
                    .translate(rng.nextFloat() - .5f, rng.nextFloat() - .5f, 0);
            v.rotationZ(rng.nextFloat() * 6).rotateY(rng.nextFloat() - .5f)
                    .translate(0, rng.nextFloat() - .5f, 0);
            var pos = new Matrix4f().translation(8 * rng.nextFloat() - 4, 8 * rng.nextFloat() - 4, -8);
            var clip = new Matrix4f(p).mul(v).mul(pos);
            staging.upload(0, 1L << rng.nextInt(64) | 1L << rng.nextInt(64), 0);
            int bounds = staging.bounds(0);
            int exits = c.faces(p, v, pos, bounds, true);
            int mesh = c.faces(p, v, pos, FULL, false);
            vertices += 4 * Integer.bitCount(exits);
            for (int face = 0; face < 6; face++) {
                // Mesh triangles wind opposite to the corresponding inward proxy face.
                var a = project(clip, bounds, 4 * face);
                var b = project(clip, bounds, 4 * face + 1);
                var d = project(clip, bounds, 4 * face + 2);
                float area = (b.x-a.x)*(d.y-a.y) - (b.y-a.y)*(d.x-a.x);
                if (area > 1e-6f) assertNotEquals(0, exits & (1 << face));
                if (area < -1e-6f) assertNotEquals(0, mesh & (1 << face));
            }
        }
        assertTrue(vertices >= 12 * 512 && vertices < 14 * 512);
    }

    private static Vector4f project(Matrix4f clip, int bounds, int i) {
        int corner = CellView.EXIT[i];
        var v = new Vector4f(CellUploads.edge(bounds, 0, corner), CellUploads.edge(bounds, 1, corner),
                CellUploads.edge(bounds, 2, corner), 1).mul(clip);
        assertTrue(v.w > 0);
        return v.div(v.w);
    }
}
