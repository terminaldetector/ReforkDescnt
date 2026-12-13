package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.world.EmptyBlockView;

import java.util.ArrayList;
import java.util.List;

/** Both levels come from the same local grid. Each prototype is baked once on the belt worker. */
record BeltBodyMesh(Vec3 centre, double radius, List<BeltSurface.Quad> close, List<BeltSurface.Quad> far) {
    // Corner bits encode X=1, Y=2, Z=4. Each face has outward winding.
    private static final int[][] FACES = {{0,4,6,2}, {1,3,7,5}, {0,1,5,4}, {2,6,7,3}, {0,2,3,1}, {4,5,7,6}};
    private static final float[] SHADE = {.83f, .9f, .68f, 1f, .76f, .87f};

    record Model(Vec3 centre, double radius, VertexBuffer closeView, VertexBuffer farView) implements AutoCloseable {
        VertexBuffer select(double clipW, double focalPixels) {
            // Even the closest part of a wing must be below one pixel per coarse cell.
            return farView != null && clipW - radius > focalPixels * BeltSurface.DISTANT_STEP ? farView : closeView;
        }
        @Override public void close() {
            closeView.close();
            if (farView != null) farView.close();
        }
    }

    /** Immutable static block states and local coordinates only; safe to prepare off the render thread. */
    static BeltBodyMesh prepare(List<BlockBodyEntity.Cell> cells) {
        var grid = new ArrayList<BeltSurface.Cell>(cells.size());
        for (var cell : cells) {
            var pos = cell.pos();
            var state = cell.state();
            int rgb = state.getMapColor(EmptyBlockView.INSTANCE, pos).color & 0xFFFFFF;
            if (rgb == 0) rgb = 0x314254; // blocks with no vanilla map pigment, such as glass
            int key = BeltSurface.SOLID | rgb | (state.getLuminance() > 0 ? BeltSurface.LIGHT : 0);
            grid.add(new BeltSurface.Cell(pos.getX(), pos.getY(), pos.getZ(), key));
        }
        var hull = new BeltSurface(grid);
        var centre = new Vec3(hull.centre(0), hull.centre(1), hull.centre(2));
        var detailed = hull.quads(false);
        var reduced = detailed.size() > 512 ? hull.quads(true) : null;
        return new BeltBodyMesh(centre, hull.radius(), detailed,
                reduced != null && reduced.size() < detailed.size() ? reduced : null);
    }

    Model upload() {
        var detail = upload(close);
        try {
            return new Model(centre, radius, detail, far == null ? null : upload(far));
        } catch (RuntimeException | LinkageError failure) {
            detail.close();
            throw failure;
        }
    }

    private static VertexBuffer upload(List<BeltSurface.Quad> faces) {
        var out = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (var q : faces) {
            int rgb = q.material();
            float scale = (rgb & BeltSurface.LIGHT) != 0 ? 1f : SHADE[q.face()];
            int r = Math.round((rgb >> 16 & 255) * scale), g = Math.round((rgb >> 8 & 255) * scale);
            int b = Math.round((rgb & 255) * scale);
            for (int corner : FACES[q.face()]) {
                out.vertex((float) ((corner & 1) == 0 ? q.x0() : q.x1()),
                        (float) ((corner & 2) == 0 ? q.y0() : q.y1()),
                        (float) ((corner & 4) == 0 ? q.z0() : q.z1())).color(r, g, b, 255);
            }
        }
        var vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
        try {
            vbo.bind();
            vbo.upload(out.end());
            return vbo;
        } catch (RuntimeException | LinkageError failure) {
            vbo.close();
            throw failure;
        }
    }
}
