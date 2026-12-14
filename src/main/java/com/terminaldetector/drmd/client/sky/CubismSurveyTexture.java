package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.platform.GlStateManager;
import com.terminaldetector.drmd.client.planet.PlanetSurveyTiles;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

import static com.terminaldetector.drmd.client.planet.PlanetSurveyTiles.*;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.glBindBuffer;
import static org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER;
import static org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER_BINDING;

/** One measured-colour texture per client. Never rebuild the six-face VBO for an edit. */
final class CubismSurveyTexture {
    private static final int UPLOADS_PER_FRAME = 4;
    private final ByteBuffer bytes = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4);
    private long epoch;
    private int texture;

    void release() {
        if (texture != 0) GlStateManager._deleteTexture(texture);
        texture = 0;
    }

    /** Called inside the planet draw's GL state scope. */
    int update(PlanetSurveyTiles source) {
        long current = source.epoch();
        if (current != epoch) release();
        if (texture == 0) {
            epoch = current;
            source.replay();
        }
        var tile = source.poll();
        if (texture != 0 && tile == null) return texture;
        int unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        int row = glGetInteger(GL_UNPACK_ROW_LENGTH), align = glGetInteger(GL_UNPACK_ALIGNMENT);
        int x = glGetInteger(GL_UNPACK_SKIP_PIXELS), y = glGetInteger(GL_UNPACK_SKIP_ROWS);
        try {
            if (unpack != 0) glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
            if (texture == 0) {
                texture = glGenTextures();
                if (texture == 0) throw new IllegalStateException("No texture for measured Earth");
                GlStateManager._bindTexture(texture);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
                ByteBuffer empty = MemoryUtil.memCalloc(WIDTH * HEIGHT * SIDE * SIDE * 4);
                try {
                    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, WIDTH * SIDE, HEIGHT * SIDE, 0, GL_RGBA, GL_UNSIGNED_BYTE, empty);
                } finally {
                    MemoryUtil.memFree(empty);
                }
            } else GlStateManager._bindTexture(texture);
            for (int left = UPLOADS_PER_FRAME; tile != null; ) {
                glTexSubImage2D(GL_TEXTURE_2D, 0, (tile.slot() % SIDE) * WIDTH, (tile.slot() / SIDE) * HEIGHT,
                        WIDTH, HEIGHT, GL_RGBA, GL_UNSIGNED_BYTE, tile.encode(bytes));
                if (--left == 0) break;
                tile = source.poll();
            }
            return texture;
        } finally {
            glPixelStorei(GL_UNPACK_ROW_LENGTH, row);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, x);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, y);
            glPixelStorei(GL_UNPACK_ALIGNMENT, align);
            if (unpack != 0) glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack);
        }
    }
}
