package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.CompoundCollider;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.world.EmptyBlockView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Merged cuboids of the actual module palette, including its openings. Each design is uploaded once. */
final class BeltBodyMesh {
    // Corner bits encode X=1, Y=2, Z=4. Each face has outward winding.
    private static final int[][] FACES = {{0,4,6,2}, {1,3,7,5}, {0,1,5,4}, {2,6,7,3}, {0,2,3,1}, {4,5,7,6}};
    private static final float[] SHADE = {.83f, .9f, .68f, 1f, .76f, .87f};
    private record Material(int rgb, boolean luminous) {}

    private record Part(Material material, List<BodyBounds> boxes) {}
    private final List<Part> parts;

    private BeltBodyMesh(List<Part> parts) { this.parts = parts; }

    /** Immutable static block states and local coordinates only; safe to prepare off the render thread. */
    static BeltBodyMesh prepare(List<BlockBodyEntity.Cell> cells) {
        var materials = new LinkedHashMap<Material, List<CompoundCollider.Cell>>();
        for (var cell : cells) {
            var pos = cell.pos();
            var state = cell.state();
            int rgb = state.getMapColor(EmptyBlockView.INSTANCE, pos).color;
            var material = new Material(rgb, state.getLuminance() > 0);
            materials.computeIfAbsent(material, unused -> new ArrayList<>())
                    .add(new CompoundCollider.Cell(pos.getX(), pos.getY(), pos.getZ()));
        }
        return new BeltBodyMesh(materials.entrySet().stream().map(e -> new Part(e.getKey(),
                CompoundCollider.mergedCells(e.getValue()))).toList());
    }

    VertexBuffer upload() {
        var out = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (var part : parts) for (var bounds : part.boxes()) emit(out, bounds, part.material());
        var vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
        vbo.bind();
        vbo.upload(out.end());
        return vbo;
    }

    private static void emit(BufferBuilder out, BodyBounds bounds, Material material) {
        int rgb = material.rgb();
        for (int face = 0; face < FACES.length; face++) {
            float scale = material.luminous() ? 1f : SHADE[face];
            int r = Math.round((rgb >> 16 & 255) * scale), g = Math.round((rgb >> 8 & 255) * scale);
            int b = Math.round((rgb & 255) * scale);
            for (int corner : FACES[face]) {
                out.vertex((float) ((corner & 1) == 0 ? bounds.min().x() : bounds.max().x()),
                        (float) ((corner & 2) == 0 ? bounds.min().y() : bounds.max().y()),
                        (float) ((corner & 4) == 0 ? bounds.min().z() : bounds.max().z())).color(r, g, b, 255);
            }
        }
    }
}
