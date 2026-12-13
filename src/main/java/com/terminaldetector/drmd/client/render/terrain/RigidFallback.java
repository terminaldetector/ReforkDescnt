package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.world.geometry.HybridMaterialPolicy;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.ArrayList;
import java.util.Collections;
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
    // Render thread only. Faces reference the shared rigid lattice, never a world or atlas.
    private static final int CAPACITY = 256;
    private static final Long2ObjectLinkedOpenHashMap<List<HybridMesh.Face>> CACHE =
            new Long2ObjectLinkedOpenHashMap<>(CAPACITY);
    private static final Direction[] DIRECTIONS = Direction.values();

    private RigidFallback() {}

    static void draw(CarvedBlockEntity entity, MatrixStack matrices, VertexConsumerProvider consumers,
                     int light, int overlay, Sprite sprite) {
        long mask = entity.geometry().mask();
        if (mask == 0 || mask == MicroGrid.FULL) return;
        var out = consumers.getBuffer(TexturedRenderLayers.getEntitySolid());
        emit(faces(mask), matrices, out, light, overlay, sprite);
    }

    /** Use the body's already culled faces on moving grids. Each rectangle has one
     * flat normal and needs just one quad, even for a subdivided or rotated cut. */
    public static void emit(List<HybridMesh.Face> faces, MatrixStack matrices, VertexConsumer out,
                            int light, int overlay, Sprite sprite) {
        var pose = matrices.peek();
        var scratch = new Vector3f();
        // Apply the atlas inset to the whole source block, never to each merged rectangle.
        float inset = sprite.getAnimationFrameDelta() * .5f;
        float span = 1 - 2 * inset;
        for (int i = 0; i < faces.size(); i++) {
            var face = faces.get(i);
            Direction dir = DIRECTIONS[face.direction()];
            pose.transformNormal(dir.getOffsetX(), dir.getOffsetY(), dir.getOffsetZ(), scratch);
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
                        sprite.getFrameU(inset + u * span), sprite.getFrameV(inset + v * span),
                        overlay, light, nx, ny, nz);
            }
        }
    }

    private static List<HybridMesh.Face> faces(long mask) {
        var cached = CACHE.getAndMoveToFirst(mask);
        if (cached != null) return cached;
        // The direct pass traces only this cell. Neighbour occlusion would change the silhouette.
        var cells = new ArrayList<>(Collections.nCopies(27, HybridMesh.Block.AIR));
        cells.set(13, new HybridMesh.Block(mask, false, true, true, List.of(), HybridMesh.LogAxis.NONE,
                HybridMaterialPolicy.Relief.DENSE, true));
        var faces = new HybridMesh(new HybridMesh.Neighbourhood(cells)).faces();
        if (CACHE.size() == CAPACITY) CACHE.removeLast();
        CACHE.putAndMoveToFirst(mask, faces);
        return faces;
    }
}
