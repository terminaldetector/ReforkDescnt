package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.level.ContinuumTerrain;
import com.terminaldetector.drmd.world.level.PlanetGeology;
import com.terminaldetector.drmd.world.level.LunarTransferRoute;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

/** Fixed-step shaft assistance, in blocks/second. Both sides still run the ordinary swept move. */
public final class ShaftTransit {
    private static final double DT = .05, ACCEL = 96, BRAKE = 160;
    private static final double MAIN = 120, SERVICE = 48, JUNCTION = 12;
    private static final double BUFFER = 1.25;

    private ShaftTransit() {}

    /** Use the explicit stick before R's idle auto-thrust. Local up or nose can face either pole. */
    public static int direction(float forward, float strafe, float vertical, double noseY, double upY) {
        if (strafe != 0 || (forward != 0 && vertical != 0)) return 0;
        double axis = forward * noseY + vertical * upY;
        return axis >= .985 ? 1 : axis <= -.985 ? -1 : 0;
    }

    public static Vec3d apply(PlayerEntity pilot, Vec3d previous, Vec3d ordinary, double normalCap, int direction) {
        if (Math.abs(direction) != 1 || pilot.hasVehicle() || previous.horizontalLengthSquared() > 16
                || !(normalCap > 0) || previous.y * direction < -1) return ordinary;
        double y = pilot.getY();
        boolean transfer = y >= LunarTransferRoute.LAUNCH_Y;
        if (!transfer && y > 64) return ordinary;
        double cruise = transfer ? lunarLane(pilot.getX(),pilot.getZ()) : lane(pilot.getX(),pilot.getZ());
        if (cruise == 0) return ordinary;
        World world = pilot.getWorld();
        var scale = PlanetScale.of(world);
        if (scale == null || CubicAvailability.backend(world) != CubicAvailability.Backend.NATIVE_CUBIC)
            return ordinary;
        var hull = pilot.getBoundingBox();
        if (hull.getLengthX() > 2 || hull.getLengthZ() > 2 || hull.getLengthY() > 3) return ordinary;
        double cap = Math.min(cruise, normalCap * 3);
        double speed;
        if (transfer) {
            boolean cargo = cruise == SERVICE;
            var route = LunarTransferRoute.of(scale);
            if (!route.inRange(y,cargo)) return ordinary;
            speed = arrivalSpeed(route.nextStop(y,direction,cargo,12),direction,previous.y,cap);
        } else {
            if (y < PlanetGeology.hubY(scale, 5) - 20) return ordinary;
            speed = approach(scale, y, direction, previous.y, cap);
        }
        speed = clearedSpeed(hull, direction, speed, new LoadedAir(world));
        // Arrest lateral drift instead of snapping to the centre. At entry the total remaining
        // lateral travel is <= 4 * DT * .6 / (1 - .6) = .3 blocks, inside the probed margin.
        return new Vec3d(previous.x * .6, direction * speed, previous.z * .6);
    }

    static double lunarLane(double x, double z) {
        double dx = x - LunarTransferRoute.PILOT_X, dz = z - LunarTransferRoute.Z;
        if (dx*dx + dz*dz <= 64) return MAIN;
        dx = x - LunarTransferRoute.CARGO_X;
        return dx*dx + dz*dz <= 64 ? SERVICE : 0;
    }

    static double lane(double x, double z) {
        double dx = x - ContinuumTerrain.SHAFT_X;
        if (dx * dx + z * z <= 64) return MAIN;
        return dx * dx + (z - 160) * (z - 160) <= 9 ? SERVICE : 0;
    }

    static double approach(PlanetScale scale, double y, int direction, double previousY, double cap) {
        double distance = direction > 0 ? 64 - y : Double.POSITIVE_INFINITY;
        for (int i = 0; i < 6; i++) {
            double ahead = (PlanetGeology.hubY(scale, i) - y) * direction;
            if (ahead >= -12) distance = Math.min(distance, ahead);
        }
        return arrivalSpeed(distance,direction,previousY,cap);
    }

    static double arrivalSpeed(double distance, int direction, double previousY, double cap) {
        return Math.min(Math.max(0, direction * previousY) + ACCEL * DT,
                Math.min(cap, safeSpeed(distance - 12, JUNCTION)));
    }

    // Reserve the next entire fixed step, then brake down to the required arrival speed.
    static double safeSpeed(double metres, double arrival) {
        double margin = BRAKE * DT;
        return Math.max(arrival, Math.sqrt(margin * margin + arrival * arrival
                + 2 * BRAKE * Math.max(0, metres)) - margin);
    }

    @FunctionalInterface
    interface AirProbe { boolean air(int x, int y, int z); }

    /** One owner-thread scan. Never reuse availability across commands or load a column. */
    private static final class LoadedAir implements AirProbe {
        private final World world;
        private final BlockPos.Mutable pos = new BlockPos.Mutable();
        private WorldChunk column;
        private int cx, cy, cz;

        LoadedAir(World world) { this.world = world; }

        @Override public boolean air(int x, int y, int z) {
            if (column == null || x >> 4 != cx || y >> 4 != cy || z >> 4 != cz) {
                cx = x >> 4;
                cy = y >> 4;
                cz = z >> 4;
                column = CubicAvailability.fullColumnAt(world, new D6ChunkPos(cx, cy, cz));
            }
            return column != null && column.getBlockState(pos.set(x, y, z)).isAir();
        }
    }

    /** Scan no farther than braking distance (at most 53 blocks). Group reads by column to
     * probe each cube once even along a four-column seam. Exact contact stays with the CCD. */
    static double clearedSpeed(Box hull, int direction, double speed, AirProbe probe) {
        if (!(speed > 0 && speed <= MAIN)) return 0;
        double clear = BUFFER + speed * DT + speed * speed / (2 * BRAKE);
        double front = direction > 0 ? hull.maxY : hull.minY;
        int start = direction > 0 ? MathHelper.floor(front) : MathHelper.ceil(front) - 1;
        int minX = MathHelper.floor(hull.minX - .5), maxX = MathHelper.floor(hull.maxX + .5);
        int minZ = MathHelper.floor(hull.minZ - .5), maxZ = MathHelper.floor(hull.maxZ + .5);
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                int left = Math.max(minX, cx << 4), right = Math.min(maxX, (cx << 4) + 15);
                int near = Math.max(minZ, cz << 4), far = Math.min(maxZ, (cz << 4) + 15);
                rows: for (int step = 0; step <= Math.ceil(clear); step++) {
                    int y = start + step * direction;
                    double gap = direction > 0 ? y - front : front - y - 1;
                    if (gap >= clear) break;
                    for (int x = left; x <= right; x++) for (int z = near; z <= far; z++) {
                        if (probe.air(x, y, z)) continue;
                        if (gap <= BUFFER) return 0;
                        clear = gap;
                        break rows;
                    }
                }
            }
        }
        return Math.min(speed, safeSpeed(clear - BUFFER, 0));
    }
}
