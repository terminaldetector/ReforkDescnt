package com.terminaldetector.drmd.world.gravity;

import com.terminaldetector.drmd.world.level.ArchonMoon;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** Local pull around the Continuum Moon, shared by both flight integrators. */
public final class MoonGravity {
    private static final double SURFACE_PULL = 1.0 / 6;
    private static final double LEGACY_RANGE = 512;
    static final double APPROACH = ContinuumAltitudeProfile.MOON_BASE_Y - ContinuumAltitudeProfile.MOON_APPROACH_START;
    private static final double CORE_INSET = 192;
    private static final double INNER_FADE = 32;

    private MoonGravity() {}

    /** Includes the zero-force centre, so a pilot crossing the core never reverts to vanilla falling. */
    public static boolean inFlightZone(World world, Vec3d pos) {
        if (pos.y < ContinuumAltitudeProfile.MOON_APPROACH_START || !ContinuumAltitudeProfile.applies(world)) return false;
        var moon = ContinuumAltitudeProfile.moonBounds(world);
        if (PlanetScale.of(world) == null && ContinuumAltitudeProfile.hasCubicMoon(world)) {
            return ArchonMoon.surfaceDepth(pos.x, pos.y, pos.z) >= -LEGACY_RANGE;
        }
        double dx = MathHelper.clamp(pos.x, moon.minX(), moon.maxX()) - pos.x;
        double dy = MathHelper.clamp(pos.y, moon.minY(), moon.maxY()) - pos.y;
        double dz = MathHelper.clamp(pos.z, moon.minZ(), moon.maxZ()) - pos.z;
        return dx*dx + dy*dy + dz*dz <= APPROACH*APPROACH;
    }

    public static Vec3d relativePull(World world, Vec3d position) {
        // The lowest face is fixed across all presets. Skip dimension lookups in terrestrial flight.
        if (position.y <= ContinuumAltitudeProfile.MOON_BASE_Y - APPROACH) return Vec3d.ZERO;
        var scale = PlanetScale.of(world);
        // Realism has the same bounds as the historical spherical Archon world.
        // Only the persisted scale selects cubic contact normals for that volume.
        if (scale != null) return facePull(position, scale.moonBounds());
        return ContinuumAltitudeProfile.applies(world)
                ? relativePull(position, ContinuumAltitudeProfile.moonBounds(world)) : Vec3d.ZERO;
    }

    static Vec3d relativePull(Vec3d position, ContinuumAltitudeProfile.MoonBounds moon) {
        if (moon.equals(ContinuumAltitudeProfile.moonBounds(true))) {
            double dx = ArchonMoon.CENTER_X - position.x;
            double dy = ArchonMoon.CENTER_Y - position.y;
            double dz = ArchonMoon.CENTER_Z - position.z;
            double squared = dx * dx + dy * dy + dz * dz;
            double limit = ArchonMoon.RADIUS + LEGACY_RANGE;
            if (!(squared > 0 && squared < limit * limit)) return Vec3d.ZERO;
            double distance = Math.sqrt(squared);
            // Inside, pull falls continuously to zero at the centre. Outside, it fades into transit.
            double scale = distance <= ArchonMoon.RADIUS ? SURFACE_PULL / ArchonMoon.RADIUS
                    : SURFACE_PULL * (1 - smoothstep((distance - ArchonMoon.RADIUS) / LEGACY_RANGE)) / distance;
            return new Vec3d(dx * scale, dy * scale, dz * scale);
        }
        return facePull(position, moon);
    }

    static Vec3d facePull(Vec3d position, ContinuumAltitudeProfile.MoonBounds moon) {
        double x = position.x, y = position.y, z = position.z;
        int minX = moon.minX(), maxX = moon.maxX();
        int minY = moon.minY(), topY = moon.maxY();
        int minZ = moon.minZ(), maxZ = moon.maxZ();
        if (y <= minY - APPROACH || y >= topY + APPROACH) return Vec3d.ZERO;

        double outsideX = MathHelper.clamp(x, minX, maxX) - x;
        double outsideY = MathHelper.clamp(y, minY, topY) - y;
        double outsideZ = MathHelper.clamp(z, minZ, maxZ) - z;
        double distanceSquared = outsideX * outsideX + outsideY * outsideY + outsideZ * outsideZ;
        if (!(distanceSquared < APPROACH * APPROACH)) return Vec3d.ZERO;

        // The inset preserves face normals on flat regions and blends them at edges.
        double inset = Math.min(CORE_INSET, (topY - minY) / 2.0);
        double dx = MathHelper.clamp(x, minX + inset, maxX - inset) - x;
        double dy = MathHelper.clamp(y, minY + inset, topY - inset) - y;
        double dz = MathHelper.clamp(z, minZ + inset, maxZ - inset) - z;
        double coreDistance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double depth = Math.min(Math.min(x - minX, maxX - x),
                Math.min(Math.min(y - minY, topY - y), Math.min(z - minZ, maxZ - z)));
        double interiorWeight = smoothstep(depth / inset);
        double faceScale = coreDistance > 0 ? (1 - interiorWeight) * smoothstep(coreDistance / INNER_FADE) / coreDistance : 0;
        if (interiorWeight > 0) {
            // Inside the rock, smoothly trade the local face normal for pull toward the centre.
            double rx = (minX + maxX - 2 * x) / (maxX - minX);
            double ry = (minY + topY - 2 * y) / (topY - minY);
            double rz = (minZ + maxZ - 2 * z) / (maxZ - minZ);
            double scale = interiorWeight / Math.max(1, Math.sqrt(rx * rx + ry * ry + rz * rz));
            return new Vec3d((dx * faceScale + rx * scale) * SURFACE_PULL,
                    (dy * faceScale + ry * scale) * SURFACE_PULL, (dz * faceScale + rz * scale) * SURFACE_PULL);
        }

        double scale = SURFACE_PULL * (1 - smoothstep(Math.sqrt(distanceSquared) / APPROACH)) * faceScale;
        return new Vec3d(dx * scale, dy * scale, dz * scale);
    }

    private static double smoothstep(double fraction) {
        double t = MathHelper.clamp(fraction, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
