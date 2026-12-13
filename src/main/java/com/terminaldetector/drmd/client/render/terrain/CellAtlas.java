package com.terminaldetector.drmd.client.render.terrain;

import com.mojang.blaze3d.platform.GlStateManager;
import com.terminaldetector.drmd.hyrender.render.BrickPages;
import org.lwjgl.BufferUtils;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static org.lwjgl.opengl.GL11.*;

/** Render thread only. No world references, mipmaps or texture-manager reload work. */
final class CellAtlas implements BrickPages.Uploader {
    private final ByteBuffer payload = BufferUtils.createByteBuffer(12).order(ByteOrder.LITTLE_ENDIAN);
    private BrickPages pages;
    private int capacity, budget, texture;

    void beginFrame(int capacity, int budget) {
        if (pages == null || this.capacity != capacity || this.budget != budget) {
            close();
            this.capacity = capacity;
            this.budget = budget;
            pages = new BrickPages(capacity, budget);
        }
        pages.beginFrame();
    }

    int acquire(long mask) { return pages == null ? -1 : pages.acquire(mask, this); }
    int texture() { return texture; }
    int size() { return pages == null ? 0 : pages.size(); }

    @Override public void upload(int slot, long mask, int octants) {
        // NativeImage uploads can leave a sub-rectangle selected in the unpack state.
        int binding = glGetInteger(GL_TEXTURE_BINDING_2D);
        int row = glGetInteger(GL_UNPACK_ROW_LENGTH);
        int skipX = glGetInteger(GL_UNPACK_SKIP_PIXELS);
        int skipY = glGetInteger(GL_UNPACK_SKIP_ROWS);
        int alignment = glGetInteger(GL_UNPACK_ALIGNMENT);
        try {
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
            if (texture == 0) {
                texture = glGenTextures();
                if (texture == 0) throw new IllegalStateException("No texture for cell pages");
                GlStateManager._bindTexture(texture);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 192, (capacity + 63) >> 6, 0,
                        GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer)null);
                if (glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH) != 192)
                    throw new IllegalStateException("No storage for cell pages");
            } else {
                GlStateManager._bindTexture(texture);
            }
            payload.clear().putLong(mask).putInt(octants).flip();
            glTexSubImage2D(GL_TEXTURE_2D, 0, (slot & 63) * 3, slot >> 6, 3, 1,
                    GL_RGBA, GL_UNSIGNED_BYTE, payload);
        } finally {
            GlStateManager._bindTexture(binding);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, row);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, skipX);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, skipY);
            glPixelStorei(GL_UNPACK_ALIGNMENT, alignment);
        }
    }

    void close() {
        if (texture != 0) GlStateManager._deleteTexture(texture);
        texture = 0;
        pages = null;
    }
}
