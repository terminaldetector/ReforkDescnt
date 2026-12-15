package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import java.util.List;
import net.minecraft.client.render.TexturedRenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Direction;
import org.joml.Vector3f;

/** Polygon path for rigid terrain outside the direct pass and for moving masonry. */
public final class RigidFallback {
    // Keep the terrain-only table lazy when the direct backend is disabled.
    private static final class Terrain {
        static final RigidCellFaces CACHE = new RigidCellFaces(1024);
    }
    private static final Direction[] DIRECTIONS = Direction.values();

    private RigidFallback() {}

    static void draw(long mask, MatrixStack matrices, VertexConsumerProvider consumers,
                     int light, int overlay, Sprite outer, Sprite inner, int visible) {
        if (mask == 0 || mask == MicroGrid.FULL) return;
        var out = consumers.getBuffer(TexturedRenderLayers.getEntitySolid());
        emit(Terrain.CACHE.borrow(mask), matrices, out, light, overlay, outer, inner, visible);
    }

    /** Use the body's already culled faces on moving grids. Each rectangle has one
     * flat normal and needs just one quad, even for a subdivided or rotated cut. */
    public static void emit(List<HybridMesh.Face> faces, MatrixStack matrices, VertexConsumer out,
                            int light, int overlay, Sprite sprite, net.minecraft.block.BlockState source) {
        emit(faces, matrices, out, light, overlay, sprite, CutSurface.inner(source), CellView.ALL);
    }

    private static void emit(List<HybridMesh.Face> faces, MatrixStack matrices, VertexConsumer out,
                             int light, int overlay, Sprite outer, Sprite inner, int visible) {
        var pose = matrices.peek();
        var scratch = new Vector3f();
        for (int i = 0; i < faces.size(); i++) {
            var face = faces.get(i);
            if ((visible & (1 << face.direction())) == 0) continue;
            Sprite sprite = inner != null && CutSurface.interior(face) ? inner : outer;
            // Match the direct pass at full resolution. Clamp just the exposed
            // block edge, without sliding a quarter boundary on the atlas.
            float padU = .5f / sprite.getContents().getWidth();
            float padV = .5f / sprite.getContents().getHeight();
            Direction dir = DIRECTIONS[face.direction()];
            var n = face.vertices().getFirst().normal();
            if (n.x()==0 && n.y()==0 && n.z()==0)
                pose.transformNormal(dir.getOffsetX(), dir.getOffsetY(), dir.getOffsetZ(), scratch);
            else pose.transformNormal((float)n.x(), (float)n.y(), (float)n.z(), scratch);
            float nx = scratch.x, ny = scratch.y, nz = scratch.z;
            for (int j = 0; j < 4; j++) {
                var vertex = face.vertices().get(j);
                var p = vertex.position();
                var t = vertex.texturePosition();
                // Same cube_all projection as hyrender_cell.fsh, including interior cut faces.
                float u = (float) switch (dir) {
                    case WEST -> t.z();
                    case EAST -> 1 - t.z();
                    case NORTH -> 1 - t.x();
                    default -> t.x();
                };
                float v = (float) switch (dir) {
                    case DOWN -> 1 - t.z();
                    case UP -> t.z();
                    default -> 1 - t.y();
                };
                pose.getPositionMatrix().transformPosition((float)p.x(), (float)p.y(), (float)p.z(), scratch);
                out.vertex(scratch.x, scratch.y, scratch.z, 0xffffffff,
                        sprite.getFrameU(Math.clamp(u,padU,1-padU)), sprite.getFrameV(Math.clamp(v,padV,1-padV)),
                        overlay, light, nx, ny, nz);
            }
        }
    }
}
