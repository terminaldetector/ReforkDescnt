package com.terminaldetector.drmd.client.planet;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import com.terminaldetector.drmd.world.store.EarthSurfaceWindow;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Two bounded sets of pages, one complete and one under construction. Both colour
 * and cloud depth consume the same accepted pages, origin and orbital mask slots.
 * Each page holds at most 384 KiB (4096 quads x 4 vertices x 24 bytes).
 * All allocation, retirement and upload below runs on the render thread.
 */
public final class HorizonVertexBuffer {
    private HorizonVertexBuffer() {}

    private static final int PAGE = 4096;
    private static final int QUADS_PER_FRAME = 2 * PAGE;
    private static final long UPLOAD_NANOS = 2_000_000L;
    private static int session;
    private static Field visible, staging;
    // Published together, also sampled by the native orbital handoff probe.
    private static PlanetSurfaceMesh uploaded;
    private static VertexBuffer buffer;

    static void register() {
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> release());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(HorizonVertexBuffer::release));
    }

    private static void release() {
        if (staging != null) staging.retireExcept(visible);
        if (visible != null) visible.retireExcept(null);
        visible = staging = null;
        uploaded = null;
        buffer = null;
    }

    private static final class Page {
        final Object stamp;
        final int first, count, localOffset;
        HorizonPageBounds bounds;
        boolean visibleInView = true;
        VertexBuffer buffer;

        Page(Object stamp, int first, int count, int localOffset) {
            this.stamp = stamp;
            this.first = first;
            this.count = count;
            this.localOffset = localOffset;
        }

        void upload(PlanetSurfaceMesh source, int[] slots) {
            var builder = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
            float[] p = source.positions;
            for (int q = first; q < first + count; q++) {
                int mask = source.orbitalMasks[q], object = mask < 0 ? -1 : slots[mask];
                int colour = source.colours[q];
                for (int i = q * 12; i < q * 12 + 12; i += 3) {
                    builder.vertex(p[i], p[i + 1], p[i + 2]).texture(mask, object).color(colour);
                }
            }
            var built = builder.end();
            var target = new VertexBuffer(VertexBuffer.Usage.STATIC);
            try {
                target.bind();
                target.upload(built);
                buffer = target;
            } finally {
                VertexBuffer.unbind();
                if (buffer == null) target.close();
            }
        }
    }

    private static final class Field {
        final PlanetSurfaceMesh source;
        final boolean earthLost;
        final List<Page> pages = new ArrayList<>();
        final int[] slots;
        final int terrainEnd;
        int cursor;

        Field(PlanetSurfaceMesh source, boolean earthLost) {
            this.source = source;
            this.earthLost = earthLost;
            slots = HorizonOrbitalPixelSnap.slots(source.orbitalKeys);
            int end = 0;
            for (var ring : source.patches) {
                if (!earthLost) append(ring.stamp(), ring.first(), ring.end());
                end = ring.end();
            }
            terrainEnd = pages.size();
            // The catalogue has its own mask ordering, never inherit slots from another field.
            if (!earthLost) append(new Object(), end, source.quads);
            else {
                // A lost planet takes its surface and terrestrial landmarks with it.
                // Authored orbital solids keep their server-provided slot indices.
                while (end < source.quads) {
                    while (end < source.quads && source.orbitalMasks[end] < 0) end++;
                    int first = end;
                    while (end < source.quads && source.orbitalMasks[end] >= 0) end++;
                    append(new Object(), first, end);
                }
            }
        }

        private void append(Object stamp, int first, int end) {
            for (int q = first; q < end; q += PAGE) {
                var page = new Page(stamp, q, Math.min(PAGE, end - q), q - first);
                if (visible != null) for (var old : visible.pages) {
                    if (old.stamp == stamp && old.localOffset == page.localOffset && old.count == page.count) {
                        page.buffer = old.buffer;
                        page.bounds = old.bounds;
                        break;
                    }
                }
                pages.add(page);
            }
        }

        boolean advance() {
            long start = System.nanoTime();
            int written = 0;
            while (cursor < pages.size()) {
                var page = pages.get(cursor);
                if (page.buffer == null) {
                    if (written != 0 && (written + page.count > QUADS_PER_FRAME ||
                            System.nanoTime() - start >= UPLOAD_NANOS)) return false;
                    if (cursor < terrainEnd) page.bounds = HorizonPageBounds.of(source.positions, page.first, page.count);
                    page.upload(source, slots);
                    written += page.count;
                }
                cursor++;
            }
            return true;
        }

        void retireExcept(Field kept) {
            outer: for (var page : pages) {
                if (page.buffer == null) continue;
                if (kept != null) for (var retained : kept.pages)
                    if (retained.buffer == page.buffer) continue outer;
                page.buffer.close();
            }
        }
    }

    static boolean uploading(PlanetSurfaceMesh mesh) {
        return staging != null && staging.source == mesh;
    }

    /** Choose a complete GPU mesh before setting any camera-dependent uniforms. */
    static PlanetSurfaceMesh select(PlanetSurfaceMesh mesh, int worldSession, boolean earthLost) {
        if ((visible != null && visible.earthLost != earthLost) ||
                (staging != null && staging.earthLost != earthLost)) release();
        if (session != worldSession || (visible != null && visible.source.observedOnly != mesh.observedOnly)) {
            release();
            session = worldSession;
        }
        if (staging != null && staging.source != mesh) {
            staging.retireExcept(visible);
            staging = null;
        }
        if (visible == null || visible.source != mesh) {
            if (staging == null) staging = new Field(mesh, earthLost);
            if (staging.advance()) {
                if (visible != null) visible.retireExcept(staging);
                visible = staging;
                uploaded = visible.source;
                buffer = visible.pages.isEmpty() ? null : visible.pages.getFirst().buffer;
                staging = null;
            }
        }
        return visible == null || visible.pages.isEmpty() ? null : visible.source;
    }

    /** Check that this view is using the complete set selected before uniform setup. */
    public static boolean prepare(PlanetSurfaceMesh mesh) {
        return uploaded == mesh && buffer != null && !buffer.isClosed();
    }

    static void cull(Matrix4f view, float x, float y, float z, float inner, float reach) {
        Matrix4f m = new Matrix4f(RenderSystem.getProjectionMatrix()).mul(view);
        for (int i = 0; i < visible.terrainEnd; i++) {
            var page = visible.pages.get(i);
            page.visibleInView = page.bounds.visible(m, x, y, z, inner, reach);
        }
    }

    static boolean hasSurface() {
        if (visible == null) return false;
        // A remote terrain page or orbital catalogue cannot replace the ingress survey.
        int r = EarthSurfaceWindow.RADIUS;
        double x = visible.source.originX, z = visible.source.originZ;
        for (int i = 0; i < visible.terrainEnd; i++) {
            var page = visible.pages.get(i);
            var b = page.bounds;
            if (page.visibleInView && x + b.minX() < r && x + b.maxX() > -r
                    && z + b.minZ() < r && z + b.maxZ() > -r) return true;
        }
        return false;
    }

    public static void draw(Matrix4f view) {
        drawPages(view, RenderSystem.getProjectionMatrix(), RenderSystem.getShader());
    }

    public static void drawSemantic(Matrix4f view, Matrix4f projection, ShaderProgram program) {
        drawPages(view, projection, program);
    }

    /** Mirror VertexBuffer.drawInternal once per pass, instead of rebinding 108 mask uniforms per page. */
    private static void drawPages(Matrix4f view, Matrix4f projection, ShaderProgram program) {
        if (visible == null || visible.pages.isEmpty()) throw new IllegalStateException("No accepted Horizon VBO");
        program.initializeUniforms(VertexFormat.DrawMode.QUADS, view, projection, MinecraftClient.getInstance().getWindow());
        program.bind();
        try {
            // Native depth is read-only here. Submit the outer terrain before
            // the nearer ridges, then the catalogue in its original slot order.
            for (int i = 0; i < visible.pages.size(); i++) {
                var page = visible.pages.get(i < visible.terrainEnd ? visible.terrainEnd - i - 1 : i);
                if (!page.visibleInView) continue;
                page.buffer.bind();
                page.buffer.draw();
            }
        } finally {
            VertexBuffer.unbind();
            program.unbind();
        }
    }
}
