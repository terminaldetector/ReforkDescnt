package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.compat.CubicTerrainEdits;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.UUID;

/** Eight fixed spalls across the natural outer shell. An absent cube never requests world generation. */
final class ArchonShellFragments {
    private static final BlockPos CENTER = new BlockPos(ArchonMoon.CENTER_X, ArchonMoon.CENTER_Y, ArchonMoon.CENTER_Z);
    private static final Site[] SITES = {
            site(Direction.DOWN, 40, 16, 8), site(Direction.DOWN, -43, -18, 8),
            site(Direction.UP, 39, -18, 8), site(Direction.UP, -40, 17, 8),
            site(Direction.WEST, 48, 23, 30), site(Direction.EAST, -51, -18, 30),
            site(Direction.NORTH, 32, -40, 30), site(Direction.SOUTH, -48, 32, 30)
    };
    static final int ALL = (1 << SITES.length) - 1;
    private static final int PLAYER_RANGE = 144;

    private ArchonShellFragments() {}

    private static Site site(Direction out, int lateral, int vertical, int depth) {
        BlockPos face = CENTER.offset(out, ArchonMoon.RADIUS);
        BlockPos surface = switch (out.getAxis()) {
            case Y -> face.add(lateral, 0, vertical);
            case X -> face.add(0, vertical, lateral);
            case Z -> face.add(lateral, vertical, 0);
        };
        return new Site(out, surface, depth);
    }

    record Site(Direction out, BlockPos surface, int depth) {
        BlockPos at(int inward, int u, int v) {
            var slice = surface.offset(out.getOpposite(), inward);
            return switch (out.getAxis()) {
                case Y -> slice.add(u, 0, v);
                case X -> slice.add(0, v, u);
                case Z -> slice.add(u, v, 0);
            };
        }
    }

    static void tick(ServerWorld world, ArchonReactor.State state, long now) {
        if (state.shellMask == ALL || now % 20 != 0 || !world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)) return;
        int offset = Math.floorMod(now / 20, SITES.length);
        for (int step = 0; step < SITES.length; step++) {
            int id = (offset + step) % SITES.length;
            if ((state.shellMask & 1 << id) != 0) continue;
            var site = SITES[id];
            var scale = PlanetScale.of(world);
            if (scale != null) {
                int delta = scale.moonEdge()/2 - ArchonMoon.RADIUS;
                site = new Site(site.out,site.surface.up(delta).offset(site.out,delta),site.depth);
            }
            var surface = site.at(0, 0, 0);
            if (world.getPlayers().stream().noneMatch(p -> surface.getSquaredDistance(p.getPos()) <= PLAYER_RANGE * PLAYER_RANGE)) continue;
            if (detach(world, site, id)) {
                state.shellMask |= 1 << id;
                state.markDirty();
            }
            return;
        }
    }

    /** True when the site is consumed or no longer natural. Missing neighbours leave the site pending. */
    static boolean detach(ServerWorld world, Site site, int id) {
        long seed = world.getSeed();
        UUID identity = identity(seed, "shell/" + id);
        if (world.getEntity(identity) != null) return true;
        var access = WorldAccess.of(world);
        var root = site.at(site.depth, 0, 0);
        var core = access.readIfLoaded(root);
        if (core.isEmpty()) return false;
        // A fixed witness is removed with each body. A reload cannot peel a second layer from the open pit.
        if (!rock(core.get())) return true;
        // A broad surface plate tapers to its fixed root, even where an equatorial crater cut into the crust.
        int firstSolid = -3;
        for (; firstSolid < site.depth; firstSolid++) {
            var probe = access.readIfLoaded(site.at(firstSolid, 0, 0));
            if (probe.isEmpty()) return false;
            if (!probe.get().isAir()) break;
        }
        var material = new LinkedHashMap<BlockPos, BlockState>();
        for (int d = -3; d <= site.depth; d++) {
            int belowFace = d - firstSolid;
            int width = belowFace <= 1 ? 3 : belowFace <= 3 ? 2 : belowFace <= 5 ? 1 : 0;
            for (int u = -width; u <= width; u++) for (int v = -width; v <= width; v++) {
                if (Math.abs(u) + Math.abs(v) > width) continue;
                BlockPos pos = site.at(d, u, v);
                var cell = access.readIfLoaded(pos);
                if (cell.isEmpty()) return false;
                BlockState block = cell.get();
                if (block.isAir()) continue;
                if (d == -3 || !rock(block) || block.hasBlockEntity() || material.size() >= 160) return true;
                if (!WorldEditSafety.mayChange(world, pos, null) || !WorldEditSafety.permitsNaturalDebris(world, pos)) return false;
                material.put(pos, block);
            }
        }
        // Edits can isolate part of a spur. Only the connected, actually remaining blocks move.
        var connected = new LinkedHashMap<BlockPos,BlockState>();
        var queue = new ArrayDeque<BlockPos>();
        queue.add(root);
        while (!queue.isEmpty()) {
            var pos = queue.removeFirst();
            var block = material.remove(pos);
            if (block == null) continue;
            connected.put(pos, block);
            for (var face : Direction.values()) queue.addLast(pos.offset(face));
        }
        var normal = Vec3d.of(site.out.getVector());
        Vec3d spin = site.out.getAxis() == Direction.Axis.X ? new Vec3d(0, .04, 0) : new Vec3d(.04, 0, 0);
        try {
            BlockBodyEntity.detachOrbitalMaterial(world, connected, identity, identity(seed, "source"),
                    normal.multiply(16 + id), spin);
        } catch (IllegalArgumentException | IllegalStateException changed) {
            return false;
        }
        var dirty = new HashSet<D6ChunkPos>();
        for (var pos : connected.keySet()) {
            var cube = D6ChunkPos.ofBlock(pos.getX(), pos.getY(), pos.getZ());
            if (dirty.add(cube)) CubicTerrainEdits.changed(world, cube);
        }
        return true;
    }

    static UUID identity(long seed, String part) {
        return UUID.nameUUIDFromBytes(("drmd:archon/" + seed + "/" + part).getBytes(StandardCharsets.UTF_8));
    }

    private static boolean rock(BlockState block) {
        return block.isOf(Blocks.STONE) || block.isOf(Blocks.BASALT) || block.isOf(Blocks.TUFF);
    }
}
