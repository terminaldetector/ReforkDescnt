package com.terminaldetector.drmd.client.screen;

import com.terminaldetector.drmd.client.presentation.Ps1BodyGeometryLayer;
import com.terminaldetector.drmd.client.render.terrain.RigidFallback;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity.Cell;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.block.BlockRenderManager;
import net.minecraft.fluid.FluidState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A local view of the supplied block states. Never creates a preview entity or edits the world. */
final class MechHangarPreview {
    private final Quaternionf rotation = new Quaternionf();
    private final Vector3f centre = new Vector3f(), size = new Vector3f();
    private List<Cell> cells = List.of();
    private Map<BlockPos, List<HybridMesh.Face>> cuts = Map.of();
    private float yaw, pitch;

    void setCells(List<Cell> cells) {
        this.cells = cells;
        cuts = cells.stream().anyMatch(c -> c.cut() != null) ? new Grid(cells).surfaces() : Map.of();
        fit();
    }

    /** Sample local neighbours exactly as BlockBodyEntity does, including cuts on either side
     * of a seam. Discard the temporary grid after baking the faces. */
    private static final class Grid implements HybridTerrain.LocalCuts {
        private final Map<BlockPos, BlockState> states = new HashMap<>();
        private final Map<BlockPos, HybridTerrain.Data> partial = new HashMap<>();

        Grid(List<Cell> cells) {
            for (var cell : cells) {
                states.put(cell.pos(), cell.state());
                var cut = cell.cut();
                if (cut != null) partial.put(cell.pos(), new HybridTerrain.Data(cell.state(), cut.mask(),
                        false, List.of(), 0, cut.revision(), true));
            }
        }

        Map<BlockPos, List<HybridMesh.Face>> surfaces() {
            var faces = new HashMap<BlockPos, List<HybridMesh.Face>>();
            partial.forEach((pos, data) ->
                    faces.put(pos, new HybridMesh(HybridTerrain.snapshot(this, pos, data)).bodyFaces()));
            return faces;
        }

        @Override public HybridTerrain.Data cutAt(BlockPos pos) { return partial.get(pos); }
        @Override public BlockState getBlockState(BlockPos pos) {
            return states.getOrDefault(pos, Blocks.AIR.getDefaultState());
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public int getHeight() { return BlockBodyEntity.MAX_LOCAL - BlockBodyEntity.MIN_LOCAL; }
        @Override public int getBottomY() { return BlockBodyEntity.MIN_LOCAL; }
    }

    void reset() {
        yaw = 149; // Chassis look along -Z.
        pitch = 24;
        fit();
    }

    void rotate(double dx, double dy) {
        yaw = MathHelper.wrapDegrees(yaw + (float) dx * .85f);
        pitch = MathHelper.clamp(pitch + (float) dy * .85f, -89, 89);
        fit();
    }

    // Fit the projected cells themselves, so empty corners don't shrink asymmetrical craft.
    private void fit() {
        if (cells.isEmpty()) return;
        rotation.rotationXYZ((float) Math.toRadians(pitch), (float) Math.toRadians(yaw), 0);
        var transform = new Matrix4f().rotation(rotation);
        var min = new Vector3f(Float.POSITIVE_INFINITY);
        var max = new Vector3f(Float.NEGATIVE_INFINITY);
        var lo = new Vector3f();
        var hi = new Vector3f();
        for (var cell : cells) {
            var pos = cell.pos();
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            transform.transformAab(x, y, z, x + 1, y + 1, z + 1, lo, hi);
            min.min(lo);
            max.max(hi);
        }
        centre.set(min).add(max).mul(.5f);
        size.set(max).sub(min);
    }

    void draw(DrawContext context, BlockRenderManager renderer, int x, int y, int w, int h) {
        if (cells.isEmpty() || w < 4 || h < 4) return;
        float scale = Math.min(Math.min((w - 4) / size.x, (h - 4) / size.y), 220 / size.z);
        context.draw();
        context.enableScissor(x, y, x + w, y + h);
        var matrices = context.getMatrices();
        var consumers = context.getVertexConsumers();
        matrices.push();
        try {
            matrices.translate(x + w * .5f, y + h * .5f, 120);
            matrices.scale(scale, -scale, scale);
            matrices.translate(-centre.x, -centre.y, -centre.z);
            matrices.multiply(rotation);
            for (var cell : cells) {
                var p = cell.pos();
                var surface = cell.cut() == null ? null : cuts.get(p);
                if (surface != null && surface.isEmpty()) continue;
                matrices.push();
                try {
                    matrices.translate(p.getX(), p.getY(), p.getZ());
                    var state = cell.state();
                    if (surface == null) {
                        renderer.renderBlockAsEntity(state, matrices, consumers,
                                LightmapTextureManager.MAX_LIGHT_COORDINATE, OverlayTexture.DEFAULT_UV);
                    } else {
                        var layer = Ps1BodyGeometryLayer.select(RenderLayers.getEntityBlockLayer(state, false));
                        RigidFallback.emit(surface, matrices, consumers.getBuffer(layer),
                                LightmapTextureManager.MAX_LIGHT_COORDINATE, OverlayTexture.DEFAULT_UV,
                                renderer.getModel(state).getParticleSprite(), state);
                    }
                } finally {
                    matrices.pop();
                }
            }
            // DrawContext.draw disables the depth test; the model needs normal 3D occlusion.
            consumers.draw();
        } finally {
            matrices.pop();
            context.disableScissor();
        }
    }
}
