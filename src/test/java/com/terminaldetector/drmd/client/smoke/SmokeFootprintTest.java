package com.terminaldetector.drmd.client.smoke;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class SmokeFootprintTest {
    @Test void shippedTextureRetainsAllAlphaWithOneTexelOfFilteringRoom() throws IOException {
        try (var resource = getClass().getResourceAsStream("/assets/drmd/textures/misc/smoke.png")) {
            assertNotNull(resource);
            var image = ImageIO.read(resource);
            var bounds = SmokeFootprint.bounds(image.getWidth(), image.getHeight(), image::getRGB);
            float inset = bounds.left();
            assertEquals(.125f, inset);
            assertEquals(.5625f, (1 - 2 * inset) * (1 - 2 * inset));
            assertEquals(.75f, bounds.extent());
            assertTrue(bounds.trimCorners(2, 15));
            assertFalse(bounds.trimCorners(2, 30));
            float w = bounds.right() - bounds.left(), h = bounds.bottom() - bounds.top();
            assertEquals(2006f / 4096, w * h - bounds.topCut() * bounds.topCut() - bounds.bottomCut() * bounds.bottomCut());
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    if ((image.getRGB(x, y) >>> 24) == 0) continue;
                    assertTrue(x >= 9 && x <= 54 && y >= 9 && y <= 54);
                    checkSupport(bounds, x, y, 64);
                }
            }
        }
    }

    @Test void replacementsWithEdgeContentRemainFullSizeEvenAtLowOpacity() {
        assertEquals(SmokeFootprint.Bounds.FULL, SmokeFootprint.bounds(64, 64, (x, y) -> x == 62 && y == 50 ? 0x01ffffff : 0));
        assertEquals(SmokeFootprint.Bounds.FULL, SmokeFootprint.bounds(128, 64, (x, y) -> 0));
        assertEquals(SmokeFootprint.Bounds.FULL, SmokeFootprint.bounds(2048, 2048, (x, y) -> fail("large image must not be scanned")));
    }

    private static void checkSupport(SmokeFootprint.Bounds bounds, int x, int y, int width) {
        float dx = Math.min(x - 1 - bounds.left() * width, bounds.right() * width - (x + 2));
        float above = y - 1 - bounds.top() * width;
        float below = bounds.bottom() * width - (y + 2);
        assertTrue(dx >= -.0001f && above >= -.0001f && below >= -.0001f);
        assertTrue(dx + above + .0001f >= bounds.topCut() * width);
        assertTrue(dx + below + .0001f >= bounds.bottomCut() * width);
    }

    @Test void asymmetricPacksRetainBilinearSupportAndTransparentPackSkipsDrawing() {
        assertSame(SmokeFootprint.Bounds.EMPTY, SmokeFootprint.bounds(64, 64, (x, y) -> 0));
        var random = new java.util.Random(41);
        for (int n = 5; n < 100; n++) {
            var pixels = new int[n][n];
            for (int i = 0; i < 8; i++)
                pixels[2 + random.nextInt(n - 4)][2 + random.nextInt(n - 4)] = 0x01000000;
            var bounds = SmokeFootprint.bounds(n, n, (x, y) -> pixels[x][y]);
            assertTrue(bounds.topCut() + bounds.bottomCut() < bounds.bottom() - bounds.top());
            assertTrue(2 * Math.max(bounds.topCut(), bounds.bottomCut()) < bounds.right() - bounds.left());
            for (int x = 0; x < n; x++) for (int y = 0; y < n; y++)
                if (pixels[x][y] != 0) checkSupport(bounds, x, y, n);
        }
    }

    @Test void tiltedOffAxisViewMatchesFourCornerClippingAndResetsForNextView() {
        var footprint = new SmokeFootprint();
        var rotation = new Quaternionf().rotationXYZ(.2f, .65f, 1.3f);
        var right = rotation.transform(new Vector3f(1, 0, 0));
        var up = rotation.transform(new Vector3f(0, 1, 0));
        var projection = new Matrix4f().frustum(-.06f, .14f, -.1f, .1f, .1f, 50);
        var view = new Matrix4f().rotation(new Quaternionf(rotation).conjugate());
        footprint.begin(projection, view, right, up);
        var clip = projection.mul(view, new Matrix4f());
        int kept = 0;
        for (int x = -28; x < 29; x++) {
            var center = new Vector3f(x, 2, -9);
            int rejectedByAll = 63;
            for (int i = 0; i < 4; i++) {
                var corner = new Vector3f(center).fma((i & 1) == 0 ? 1 : -1, right).fma(i < 2 ? 1 : -1, up);
                var c = clip.transform(new Vector4f(corner, 1));
                rejectedByAll &= (c.x < -c.w ? 1 : 0) | (c.x > c.w ? 2 : 0)
                        | (c.y < -c.w ? 4 : 0) | (c.y > c.w ? 8 : 0)
                        | (c.z < -c.w ? 16 : 0) | (c.z > c.w ? 32 : 0);
            }
            if (rejectedByAll == 0) kept++;
            assertEquals(rejectedByAll == 0, footprint.visible(x, 2, -9, 1));
        }
        assertTrue(kept > 0 && kept < 57);
        footprint.begin(projection, new Matrix4f(), new Vector3f(1,0,0), new Vector3f(0,1,0));
        assertTrue(footprint.visible(-6.8f, 0, -10, 1));
        assertFalse(footprint.visible(-7.2f, 0, -10, 1));
        assertFalse(footprint.visible(0, 0, -51, 1));
    }

    @Test void projectedFillTracksZoomAndViewportClipping() {
        var footprint = new SmokeFootprint();
        var right = new Vector3f(1,0,0);
        var up = new Vector3f(0,1,0);
        var bounds = SmokeFootprint.Bounds.FULL;
        footprint.begin(new Matrix4f().frustum(-1, 1, -1, 1, 1, 100), new Matrix4f(), right, up);
        assertEquals(.04f, footprint.coverage(0, 0, -10, 2, bounds), .00001f);
        assertEquals(.02f, footprint.coverage(10, 0, -10, 2, bounds), .00001f);
        assertEquals(0f, footprint.coverage(13, 0, -10, 2, bounds), .00001f);
        footprint.begin(new Matrix4f().frustum(-.1f,.1f,-.1f,.1f,1,100), new Matrix4f(), right, up);
        assertEquals(1f, footprint.coverage(0, 0, -10, 2, bounds), .00001f);
        assertSame(SmokeFootprint.Bounds.EMPTY, SmokeFootprint.bounds(1,1, (x,y) -> 0));
    }
}
