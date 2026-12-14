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
            float inset = SmokeFootprint.inset(image.getWidth(), image.getHeight(), image::getRGB);
            assertEquals(.125f, inset);
            assertEquals(.5625f, (1 - 2 * inset) * (1 - 2 * inset));
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    if ((image.getRGB(x, y) >>> 24) == 0) continue;
                    assertTrue(x >= 9 && x <= 54 && y >= 9 && y <= 54);
                }
            }
        }
    }

    @Test void replacementsWithEdgeContentRemainFullSizeEvenAtLowOpacity() {
        assertEquals(0f, SmokeFootprint.inset(64, 64, (x, y) -> x == 62 && y == 50 ? 0x01ffffff : 0));
        assertEquals(0f, SmokeFootprint.inset(128, 64, (x, y) -> 0));
        assertEquals(0f, SmokeFootprint.inset(2048, 2048, (x, y) -> fail("large image must not be scanned")));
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
}
