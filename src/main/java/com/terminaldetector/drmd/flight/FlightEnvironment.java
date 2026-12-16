package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.world.atmosphere.AtmosphereBand;
import com.terminaldetector.drmd.world.atmosphere.AtmosphereColumn;
import com.terminaldetector.drmd.world.gravity.GravityFields;
import com.terminaldetector.drmd.world.gravity.MoonGravity;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.WorldLevels;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** Shared environmental coefficients only; both existing movement integrators keep their state. */
public record FlightEnvironment(float accelerationMultiplier,float dragCoefficient,float speedMultiplier) {
    private static final Vec3d WORLD_DOWN = new Vec3d(0, -1, 0);

    /** Terrestrial acceleration in units of local surface gravity. Moon pull has its own strength. */
    public static Vec3d ambientPull(World world, Vec3d position) {
        var scale = PlanetScale.of(world);
        if (scale != null) return planetPull(scale, position);
        double strength = ambientGravity(world, position.y);
        return strength == 0 ? Vec3d.ZERO : strength == 1 ? WORLD_DOWN : WORLD_DOWN.multiply(strength);
    }

    static Vec3d planetPull(PlanetScale scale, Vec3d position) {
        double dx = -position.x, dy = scale.earthCenterY() - position.y, dz = -position.z;
        double distance = Math.sqrt(dx*dx + dy*dy + dz*dz);
        if (!(distance > 0)) return Vec3d.ZERO;
        double strength = continuumGravity(distance - scale.earthRadius());
        if (strength == 0) return Vec3d.ZERO;
        // Fade inside the central block so crossing the origin has no singularity or forced axis.
        double factor = strength / Math.max(1, distance);
        return new Vec3d(dx * factor, dy * factor, dz * factor);
    }

    /** Bodies without a pilot's idle-gravity ramp use a single celestial acceleration. */
    public static Vec3d celestialPull(World world, Vec3d position) {
        var earth = ambientPull(world, position);
        return earth.lengthSquared() > 0 ? earth : MoonGravity.relativePull(world, position);
    }

    public static double ambientGravity(World world, Vec3d position) {
        // Orbital construction asks about the altitude band. The zero vector exactly
        // at the centre is inside the planet, never an orbit.
        var scale = PlanetScale.of(world);
        return scale == null ? ambientGravity(world, position.y)
                : continuumGravity(-scale.depth(position.x, position.y, position.z));
    }

    private static double continuumGravity(double elevation) {
        double remaining = Math.max(0, Math.min(1, (ContinuumAltitudeProfile.END_START - elevation) / 512));
        return remaining * remaining * (3 - 2 * remaining);
    }

    public static double ambientGravity(World world, double y) {
        if (ContinuumAltitudeProfile.applies(world)) {
            return continuumGravity(ContinuumAltitudeProfile.earthRelativeHeight(y));
        }
        var level = WorldLevels.at(y);
        return world.getRegistryKey().equals(World.END)
                || level == WorldLevels.Level.END || level == WorldLevels.Level.ORBITAL ? 0 : 1;
    }

    /** Both prediction and authority apply the same impulse. A station field redirects
     * the entire planetary force, except aboard the Pyro which ignores the field. */
    public static Vec3d pilotImpulse(Vec3d ambient, GravityFields.Sample field, boolean onPyro,
                                     double micro, double idle, double idleFactor, double seconds) {
        if (ambient.lengthSquared() == 0) return Vec3d.ZERO;
        if (onPyro) return ambient.multiply(.25 * micro * seconds);
        double g = micro + idle * idleFactor;
        if (field != null) {
            g = g * ambient.length() + idle * field.strength() * .55;
            return g > 0 ? field.downDir().multiply(g * seconds) : Vec3d.ZERO;
        }
        return g > 0 ? ambient.multiply(g * seconds) : Vec3d.ZERO;
    }

    public static Vec3d lunarImpulse(World world, Vec3d position, double seconds) {
        Vec3d pull = MoonGravity.relativePull(world, position);
        // A celestial field acts while the pilot is steering and uses the same fixed scale on both sides.
        double nominalGravity = 9.81;
        return pull == Vec3d.ZERO ? pull : pull.multiply(nominalGravity * seconds);
    }

    public static FlightEnvironment resolve(World world, Vec3d position, float accelerator, float speed, float drag) {
        if (!ContinuumAltitudeProfile.applies(world)) return resolve(world, position.y, accelerator, speed, drag);
        var air = AtmosphereColumn.sampleContinuum(world, position.x, position.y, position.z);
        return resolve(accelerator, speed, drag, air.thrustScale(), air.airDrag());
    }

    public static Vec3d windImpulse(World world, Vec3d position, Vec3d velocity, double seconds) {
        var wind = com.terminaldetector.drmd.world.atmosphere.RegionalWeather.sample(world, position).wind();
        if (wind == Vec3d.ZERO) return Vec3d.ZERO;
        return windImpulse(velocity, wind, seconds);
    }

    // Subtract still-air loading already applied by the flight integrator. Only the
    // incremental crosswind pressure acts here. Retain acceleration and inertia limits.
    static Vec3d windImpulse(Vec3d velocity, Vec3d wind, double seconds) {
        if (!(seconds > 0) || !Double.isFinite(seconds) || wind.lengthSquared() < 1e-10) return Vec3d.ZERO;
        var relative = velocity.subtract(wind);
        var pressure = velocity.multiply(velocity.length()).subtract(relative.multiply(relative.length()));
        double rate = Math.min(.009, 4 / Math.max(1, pressure.length()));
        return pressure.multiply(rate * seconds);
    }

    public static FlightEnvironment resolve(World world, double y, float accelerator, float speed, float drag) {
        if (ContinuumAltitudeProfile.applies(world)) {
            var air = AtmosphereColumn.sampleContinuum(y, world.getTopY());
            return resolve(accelerator, speed, drag, air.thrustScale(), air.airDrag());
        }
        if (WorldLevels.isLunarColumn(world)) {
            var air = AtmosphereColumn.sample(y, world.getSeaLevel(), world.getTopY());
            return resolve(accelerator, speed, drag, air.thrustScale(), air.airDrag());
        }
        var band = AtmosphereBand.at(world, y);
        return resolve(accelerator, speed, drag, band.thrustScale, band.airDrag);
    }

    public static FlightEnvironment resolve(float accelerator,float speed,float drag,float thrustScale,float airDrag) {
        // Preserve the authoritative server's float multiplication/interpolation order.
        return new FlightEnvironment(accelerator*thrustScale,drag*airDrag,
            speed*(1f+(1f-airDrag)*(1.15f-1f)));
    }
}
