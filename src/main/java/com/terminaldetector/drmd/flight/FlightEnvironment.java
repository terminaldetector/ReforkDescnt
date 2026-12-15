package com.terminaldetector.drmd.flight;

import com.terminaldetector.drmd.world.atmosphere.AtmosphereBand;
import com.terminaldetector.drmd.world.atmosphere.AtmosphereColumn;
import com.terminaldetector.drmd.world.gravity.MoonGravity;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.WorldLevels;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** Shared environmental coefficients only; both existing movement integrators keep their state. */
public record FlightEnvironment(float accelerationMultiplier,float dragCoefficient,float speedMultiplier) {
    public static double ambientGravity(World world, Vec3d position) {
        var scale = com.terminaldetector.drmd.world.level.PlanetScale.of(world);
        if (scale == null) return ambientGravity(world, position.y);
        // Elevation follows the planet, including the equatorial station at negative world Y.
        double elevation = -scale.depth(position.x, position.y, position.z);
        return ambientGravity(world, ContinuumAltitudeProfile.EARTH_REFERENCE_Y + elevation);
    }

    public static double ambientGravity(World world, double y) {
        if (ContinuumAltitudeProfile.applies(world)) {
            double remaining = Math.max(0, Math.min(1, (ContinuumAltitudeProfile.END_START_Y - y) / 512));
            return remaining * remaining * (3 - 2 * remaining);
        }
        var level = WorldLevels.at(y);
        return world.getRegistryKey().equals(World.END)
                || level == WorldLevels.Level.END || level == WorldLevels.Level.ORBITAL ? 0 : 1;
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
