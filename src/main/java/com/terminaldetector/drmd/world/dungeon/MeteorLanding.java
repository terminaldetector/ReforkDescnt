package com.terminaldetector.drmd.world.dungeon;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.compat.CubicTerrainEdits;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.fire.FireSystem;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.ContinuumTerrain;
import com.terminaldetector.drmd.world.level.LunarTerrain;
import com.terminaldetector.drmd.world.level.WorldLevels;
import com.terminaldetector.drmd.world.micro.BlockDamage;
import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.HashSet;

/** One expired reactor fall. Unknown ground and known empty space have different outcomes. */
public record MeteorLanding(int x, int z, int intensity) {
    private static final int UNKNOWN = Integer.MAX_VALUE, EMPTY = Integer.MIN_VALUE;

    private int surface(ServerWorld world) {
        var chunk = CubicAvailability.loadedColumn(world, x >> 4, z >> 4);
        if (chunk == null) return UNKNOWN;
        boolean continuum = ContinuumAltitudeProfile.applies(world);
        boolean lunar = WorldLevels.isLunarColumn(world);
        if (!continuum && !lunar && CubicAvailability.backend(world) == CubicAvailability.Backend.STOCK) {
            int y = chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING, x, z);
            return y < world.getBottomY() ? EMPTY : y;
        }
        // A whole-column heightmap can point at the Moon or an orbital station. Only
        // inspect FULL Earth sections, just like the high-altitude surface cache.
        int top = Math.min(world.getTopY(), lunar && !continuum
                ? LunarTerrain.GROUND_MAX_Y : ContinuumTerrain.SURFACE_LIMIT_Y);
        int bottom = Math.max(world.getBottomY(), LunarTerrain.GROUND_MIN_Y);
        var solid = Heightmap.Type.MOTION_BLOCKING.getBlockPredicate();
        for (int y = top - 1; y >= bottom; y -= 16) {
            if (!CubicAvailability.available(world, D6ChunkPos.ofBlock(x, y, z))) return UNKNOWN;
            var section = chunk.getSection(world.getSectionIndex(y));
            if (section == null) return UNKNOWN;
            if (section.isEmpty()) continue;
            for (int local = 15; local >= 0; local--) {
                if (solid.test(section.getBlockState(x & 15, local, z & 15))) return (y & ~15) + local;
            }
        }
        return EMPTY;
    }

    /** False means no side effects and retry later. Never acquire a chunk ticket. */
    public boolean resolve(ServerWorld world) {
        return resolve(world, true);
    }

    public boolean resolveScar(ServerWorld world) {
        return resolve(world, false);
    }

    private boolean resolve(ServerWorld world, boolean showLanding) {
        if (!CubicAvailability.onWorldThread(world)) return false;
        if (Math.abs((long)x) > 29_999_980 || Math.abs((long)z) > 29_999_980
                || !world.getWorldBorder().contains(new BlockPos(x, 0, z))) return true;
        var column = new BlockPos(x, 0, z);
        if (!WorldEditSafety.permitsNaturalDebris(world, column)) return true;
        int y = surface(world);
        if (y == UNKNOWN) return false;
        if (y == EMPTY) return true;
        var top = new BlockPos(x, y, z);
        // Admit the entire footprint plus neighbour reads before the first write. A
        // chunk seam cannot consume half an event and replay the other half later.
        for (int cx = (x - 2) >> 4; cx <= (x + 2) >> 4; cx++)
            for (int cz = (z - 2) >> 4; cz <= (z + 2) >> 4; cz++)
                for (int cy = (y - 2) >> 4; cy <= (y + 3) >> 4; cy++) {
                    var cube = new D6ChunkPos(cx, cy, cz);
                    if (CubicAvailability.withinHeight(world, cube) && !CubicAvailability.available(world, cube))
                        return false;
                }
        var centre = new Vec3d(x + .5, y + 1.0, z + .5);
        if (PhysicsProfileState.expanded(world)) {
            var dirty = new HashSet<D6ChunkPos>();
            for (int dy = 1; dy >= -1; dy--) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                var pos = top.add(dx, dy, dz);
                if (BlockDamage.meteorCut(world, pos, centre, intensity))
                    dirty.add(D6ChunkPos.ofBlock(pos.getX(), pos.getY(), pos.getZ()));
            }
            for (var cube : dirty) CubicTerrainEdits.changed(world, cube);
        }
        if (!showLanding) return true;
        var air = top.up();
        if (WorldEditSafety.mayChange(world, air, null) && world.getBlockState(air).isAir()
                && net.minecraft.block.Blocks.FIRE.getDefaultState().canPlaceAt(world, air))
            FireSystem.ignite(world, air, 2);
        SmokeSystem.emitExplosion(world, centre, 4f);
        world.spawnParticles(ParticleTypes.ASH, centre.x, centre.y + 1, centre.z, 12, 2, 1, 2, .02);
        return true;
    }
}
