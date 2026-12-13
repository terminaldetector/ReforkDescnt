package com.terminaldetector.drmd.client.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.level.ArchonMoon;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.ChunkSection;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/** Background pass for the physical lining while its native mesh is queued. */
final class LunarShaftPreview {
    private static final int X = ArchonMoon.CENTER_X >> 4, Z = ArchonMoon.CENTER_Z >> 4;
    private static final int SLOTS = 3 * 4 * 4;
    private static final Tile[] tiles = new Tile[SLOTS];
    private static int cursor;
    private static long nextBuild, nextProbe;
    private static int lastMiddle;
    private static ClientWorld owner;

    private LunarShaftPreview() {}

    interface Material {
        int color(int x, int y, int z);
    }

    // At most two inward faces per row. An opening stays open all the way to the next
    // actual tile. No assumed cylinder, noise resampling or interpolation across holes.
    static int scan(Material sample, boolean east, boolean south, int[] faces) {
        int count = 0;
        for (int y = 0; y < 16; y++) for (int u = 0; u < 16; u++) {
            for (int axis = 0; axis < 2; axis++) {
                boolean positive = axis == 0 ? east : south;
                for (int depth = 0; depth < 16; depth++) {
                    int n = positive ? depth : 15 - depth;
                    int x = axis == 0 ? n : u, z = axis == 0 ? u : n;
                    int color = sample.color(x, y, z);
                    if (color == 0) continue;
                    faces[count++] = x | (y << 4) | (z << 8) | (axis << 12)
                            | (positive ? 0 : 1 << 13) | (color << 14);
                    break;
                }
            }
        }
        return count;
    }

    static boolean unchanged(Material sample, int[] faces, int count) {
        for (int i = 0; i < count; i++) {
            int f = faces[i];
            if (sample.color(f & 15, f >> 4 & 15, f >> 8 & 15) != (f >>> 14)) return false;
        }
        return true;
    }

    static void draw(MinecraftClient client, ClientWorld world, Vec3d eye, Matrix4f view,
                     Matrix4f projection, ShaderProgram shader) {
        if (owner != world) release();
        if (Math.abs(eye.x - ArchonMoon.CENTER_X) > 24 || Math.abs(eye.z - ArchonMoon.CENTER_Z) > 24
                || eye.y < ContinuumAltitudeProfile.MOON_BASE_Y || eye.y > ArchonMoon.CENTER_Y + 32) {
            if (owner != null) release();
            return;
        }
        owner = world;
        int middle = (int)Math.floor(eye.y / 16);
        long now = System.nanoTime();
        if (middle == lastMiddle && now < nextProbe) return;
        lastMiddle = middle;
        boolean build = now >= nextBuild;
        boolean visible = false, waiting = false;
        BlockPos.Mutable probe = new BlockPos.Mutable();
        try (var state = new LunarCelestialRenderer.DrawState()) {
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.disableBlend();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            int start = cursor;
            for (int i = 0; i < SLOTS; i++) {
                int slot = (start + i) % SLOTS;
                int x = X - 2 + (slot & 3), z = Z - 2 + (slot >> 2 & 3);
                int y = middle - 1 + Math.floorMod((slot >> 4) - middle + 1, 3);
                Tile tile = tiles[slot];
                if (tile == null) tiles[slot] = tile = new Tile();
                probe.set(x * 16, y * 16, z * 16);
                if (client.worldRenderer.isRenderingReady(probe)
                        || !CubicAvailability.available(world, new D6ChunkPos(x, y, z))) {
                    tile.clear();
                    continue;
                }
                var column = CubicAvailability.loadedColumn(world, x, z);
                var section = column == null ? null : column.getSection(world.getSectionIndex(y * 16));
                if (section == null || section.isEmpty()) {
                    tile.clear();
                    continue;
                }
                if (tile.section != section || !unchanged(tile, tile.faces, tile.count)) tile.clear();
                if (tile.section == null) waiting = true;
                if (build && (tile.section == null || now - tile.built > 2_000_000_000L)) {
                    tile.build(section, x >= X, z >= Z, now);
                    cursor = (slot + 1) % SLOTS;
                    nextBuild = now + 20_000_000L;
                    build = false;
                }
                if (tile.buffer == null) continue;
                visible = true;
                tile.buffer.bind();
                tile.buffer.draw(new Matrix4f(view).translate((float)(x * 16 - eye.x),
                        (float)(y * 16 - eye.y), (float)(z * 16 - eye.z)), projection, shader);
            }
        }
        // Only throttle an empty pass. Active previews must check for edits and
        // newly ready native sections on every frame.
        nextProbe = visible || waiting ? 0 : now + LunarCelestialRenderer.COVERAGE_REFRESH_NANOS;
    }

    static void release() {
        if (owner == null) return;
        for (Tile tile : tiles) if (tile != null) tile.clear();
        owner = null;
        nextProbe = nextBuild = 0;
    }

    private static final class Tile implements Material {
        final int[] faces = new int[512];
        int count;
        long built;
        ChunkSection section;
        VertexBuffer buffer;

        @Override public int color(int x, int y, int z) {
            var block = section.getBlockState(x,y,z).getBlock();
            if (block == Blocks.DEEPSLATE_TILES || block == Blocks.CRACKED_DEEPSLATE_TILES) return 1;
            if (block == Blocks.CHISELED_STONE_BRICKS) return 2;
            return block == Blocks.SEA_LANTERN ? 3 : 0;
        }

        void build(ChunkSection current, boolean east, boolean south, long now) {
            clear();
            section = current;
            built = now;
            count = scan(this, east, south, faces);
            if (count == 0) return;
            var out = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            for (int i = 0; i < count; i++) {
                int f = faces[i], x = f & 15, y = f >> 4 & 15, z = f >> 8 & 15;
                int u = f >> 12 & 1, v = 1 - u, side = f >> 13 & 1;
                x += v * side;
                z += u * side;
                int rgb = switch (f >>> 14) {
                    case 3 -> 0xffcee6dc;
                    case 2 -> u == 0 ? 0xff53535c : 0xff494951;
                    default -> u == 0 ? 0xff292932 : 0xff22222a;
                };
                out.vertex(x,y,z).color(rgb);
                out.vertex(x+u,y,z+v).color(rgb);
                out.vertex(x+u,y+1,z+v).color(rgb);
                out.vertex(x,y+1,z).color(rgb);
            }
            buffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
            buffer.bind();
            buffer.upload(out.end());
        }
        void clear() {
            if (buffer != null) buffer.close();
            buffer = null;
            section = null;
            count = 0;
        }
    }
}
