package com.terminaldetector.drmd.client.portal;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import net.minecraft.block.BlockRenderType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;

/** Model-backed snapshot of the actual 24³ loaded blocks around the exit. At most two 8³ tiles rebuilt per frame. */
final class ExitTerrainMesh implements AutoCloseable {
    private static final int EDGE = 8;
    private static final int TILE_BUDGET = 2;
    private final ClientWorld world;
    private BlockPos center;
    private final List<Tile> tiles = new ArrayList<>(27);
    private long checkedAt = Long.MIN_VALUE;

    ExitTerrainMesh(ClientWorld world, BlockPos center) {
        this.world = world;
        follow(center);
    }

    boolean inWorld(ClientWorld current) { return current == world; }

    /** Retain overlapping uploaded tiles when a moving camera crosses an eight-block boundary. */
    void follow(BlockPos focus) {
        BlockPos aligned = new BlockPos(focus.getX() & -EDGE, focus.getY() & -EDGE, focus.getZ() & -EDGE);
        if (aligned.equals(center)) return;
        center = aligned;
        var old = new HashMap<BlockPos,Tile>();
        for (var tile : tiles) old.put(tile.min, tile);
        tiles.clear();
        for (int x=-1; x<=1; x++) for (int y=-1; y<=1; y++) for (int z=-1; z<=1; z++) {
            BlockPos min = aligned.add(x * EDGE, y * EDGE, z * EDGE);
            var prior = old.remove(min);
            tiles.add(prior == null ? new Tile(min) : prior);
        }
        for (var dropped : old.values()) dropped.close();
        tiles.sort(Comparator.comparingDouble(t -> t.min.add(4,4,4).getSquaredDistance(focus)));
        checkedAt = Long.MIN_VALUE;
    }

    void blockChanged(BlockPos pos) {
        if (Math.abs((long)pos.getX()-center.getX()) > 18 || Math.abs((long)pos.getY()-center.getY()) > 18
                || Math.abs((long)pos.getZ()-center.getZ()) > 18) return;
        for (Tile tile : tiles) if (tile.touches(pos)) tile.dirty = true;
    }

    boolean hasLoadedTiles() { return tiles.stream().anyMatch(t -> t.loaded && !t.dirty); }

    void prepare() {
        long tick = world.getTime();
        if (checkedAt == Long.MIN_VALUE || tick < checkedAt || tick-checkedAt >= 5) {
            checkedAt = tick;
            for (Tile tile : tiles) {
                boolean available = CubicAvailability.available(world, tile.section);
                if (tile.loaded != available) {
                    tile.loaded = available;
                    tile.dirty = available;
                    if (!available) tile.close();
                }
            }
        }
        int built = 0;
        for (Tile tile : tiles) if (tile.loaded && tile.dirty) {
            tile.rebuild(world);
            tile.dirty = false;
            if (++built == TILE_BUDGET) break;
        }
    }

    void draw(ShaderProgram shader, Vec3d eye, Matrix4f view, Matrix4f projection) {
        try {
            for (Tile tile : tiles) if (tile.mesh != null) {
                Matrix4f matrix = new Matrix4f(view).translate((float)(tile.min.getX()-eye.x),
                    (float)(tile.min.getY()-eye.y),(float)(tile.min.getZ()-eye.z));
                tile.mesh.bind();
                tile.mesh.draw(matrix, projection, shader);
            }
        } finally { VertexBuffer.unbind(); }
    }

    @Override public void close() { for (Tile tile : tiles) tile.close(); }

    private static final class Tile {
        final BlockPos min;
        final D6ChunkPos section;
        boolean loaded, dirty;
        VertexBuffer mesh;
        Tile(BlockPos min) {
            this.min = min;
            section = D6ChunkPos.ofBlock(min.getX(), min.getY(), min.getZ());
        }
        boolean touches(BlockPos p) {
            return p.getX() >= min.getX()-1 && p.getX() <= min.getX()+EDGE
                && p.getY() >= min.getY()-1 && p.getY() <= min.getY()+EDGE
                && p.getZ() >= min.getZ()-1 && p.getZ() <= min.getZ()+EDGE;
        }
        void close() { if (mesh != null) { mesh.close(); mesh = null; } }

        void rebuild(ClientWorld world) {
            var renderer = MinecraftClient.getInstance().getBlockRenderManager();
            var transform = new MatrixStack();
            var pos = new BlockPos.Mutable();
            var random = Random.create(0);
            // Private allocator isolates this pass from both Iris' chunk builder and the primary tessellator.
            try (var memory = new BufferAllocator(32768)) {
                var out = new BufferBuilder(memory, VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR_TEXTURE_LIGHT_NORMAL);
                for (int y=0; y<EDGE; y++) for (int z=0; z<EDGE; z++) for (int x=0; x<EDGE; x++) {
                    pos.set(min.getX()+x,min.getY()+y,min.getZ()+z);
                    var state = world.getBlockState(pos);
                    if (state.getRenderType() != BlockRenderType.MODEL) continue;
                    transform.push();
                    transform.translate(x,y,z);
                    renderer.renderBlock(state,pos,world,transform,out,true,random);
                    transform.pop();
                }
                var built = out.endNullable();
                if (built == null) { close(); return; }
                if (mesh == null) mesh = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
                try { mesh.bind(); mesh.upload(built); }
                finally { VertexBuffer.unbind(); }
            }
        }
    }
}
