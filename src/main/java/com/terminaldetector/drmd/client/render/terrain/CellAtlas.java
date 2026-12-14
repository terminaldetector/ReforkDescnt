package com.terminaldetector.drmd.client.render.terrain;

import com.mojang.blaze3d.platform.GlStateManager;
import com.terminaldetector.drmd.hyrender.render.BrickPages;
import java.nio.ByteBuffer;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.glBindBuffer;
import static org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER;
import static org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER_BINDING;

/** Render thread only. No world references, mipmaps or texture-manager reload work. */
final class CellAtlas implements BrickPages.Uploader {
    private static final CellUploads.Writer WRITE = (x, y, width, height, bytes) ->
            glTexSubImage2D(GL_TEXTURE_2D, 0, x, y, width, height, GL_RGBA, GL_UNSIGNED_BYTE, bytes);
    private CellUploads pending;
    private BrickPages pages;
    private int capacity, texture;

    void beginFrame(int capacity, int budget) {
        if (pages == null || this.capacity != capacity) {
            close();
            this.capacity = capacity;
            pages = new BrickPages(capacity, budget);
            pending = new CellUploads(capacity);
        }
        pages.beginFrame(budget);
    }

    int acquire(long mask) { return pages == null ? -1 : pages.acquire(mask, this); }
    int bounds(int slot) { return pending.bounds(slot); }
    int texture() { return texture; }
    int uploads() { return pages == null ? 0 : pages.uploads(); }
    int size() { return pages == null ? 0 : pages.size(); }

    @Override public void upload(int slot, long mask, int octants) {
        // Allocate synchronously on first admission. The renderer can still choose mesh
        // fallback if storage is unavailable. Later admissions only touch the CPU buffer.
        if (texture == 0) transfer();
        pending.upload(slot, mask, octants);
    }

    void flush() {
        if (pending != null && pending.pending()) transfer();
    }

    private void transfer() {
        // NativeImage uploads can leave a sub-rectangle selected in the unpack state.
        // Query/restore once per batch, even when the dirty slots are scattered.
        int unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        int binding = glGetInteger(GL_TEXTURE_BINDING_2D);
        int row = glGetInteger(GL_UNPACK_ROW_LENGTH);
        int skipX = glGetInteger(GL_UNPACK_SKIP_PIXELS);
        int skipY = glGetInteger(GL_UNPACK_SKIP_ROWS);
        int alignment = glGetInteger(GL_UNPACK_ALIGNMENT);
        try {
            if (unpack != 0) glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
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
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, CellUploads.WIDTH, CellUploads.rows(capacity), 0,
                        GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer)null);
                if (glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH) != CellUploads.WIDTH)
                    throw new IllegalStateException("No storage for cell pages");
            } else {
                GlStateManager._bindTexture(texture);
            }
            try {
                pending.flush(WRITE);
            } catch (RuntimeException failure) {
                // Previously submitted proxy vertices still refer to these pages. Rebuild the
                // complete texture once, then prefer mesh for all subsequent submissions.
                DirectCellRenderer.uploadFailed(failure);
                pending.replay((x, y, width, height, data) -> glTexImage2D(GL_TEXTURE_2D, 0,
                        GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, data));
            }
        } finally {
            GlStateManager._bindTexture(binding);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, row);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, skipX);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, skipY);
            glPixelStorei(GL_UNPACK_ALIGNMENT, alignment);
            if (unpack != 0) glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack);
        }
    }

    void close() {
        if (texture != 0) GlStateManager._deleteTexture(texture);
        texture = 0;
        pages = null;
        pending = null;
    }
}
