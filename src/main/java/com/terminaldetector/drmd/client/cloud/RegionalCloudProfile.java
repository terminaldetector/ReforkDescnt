package com.terminaldetector.drmd.client.cloud;

import com.terminaldetector.drmd.world.atmosphere.RegionalWeather;
import com.terminaldetector.drmd.world.atmosphere.StormFront;
import com.terminaldetector.drmd.world.level.TechCity;
import com.terminaldetector.drmd.world.atmosphere.AtmosphereColumn;
import net.minecraft.util.math.Vec3d;

/** A front travels with its planet. All distances here use blocks, independent of view distance. */
public final class RegionalCloudProfile {
    private RegionalCloudProfile() {}

    public static double ramp(double start, double end, double x) {
        double t = Math.clamp((x - start) / (end - start), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Thin clear-air veil at sea level. Rain saturates it and orbital views lose it. */
    public static float haze(double altitude, RegionalWeather.Sample weather) {
        double air = AtmosphereColumn.sample(altitude, 0, 2000).density() * ramp(-96,-24,altitude);
        return (float)Math.clamp(air * (.14 + .21*weather.cloud() + .52*weather.rain()
                + .13*weather.thunder()), 0, 1);
    }

    public static Vec3d ambient(double sun, RegionalWeather.Sample weather) {
        double day = ramp(-.18,.38,sun);
        double dusk = 1 - ramp(.01,.27,Math.abs(sun));
        double light = day * (1 - .29*weather.rain() - .25*weather.thunder());
        double flash = .32 * weather.flash();
        return new Vec3d(Math.min(1,.055+.56*light+.41*dusk+flash),
                         Math.min(1,.086+.69*light+.16*dusk+flash),
                         Math.min(1,.155+.72*light+.08*dusk+flash));
    }

    /** Seen from below, stop at the far side of the tangent. In orbit show the facing cap. */
    public static double cap(double radius, double altitude, double layer) {
        double r = radius + altitude, shell = radius + layer;
        if (r > shell) return Math.acos(shell / r);
        return Math.acos(radius / shell) + Math.acos(radius / Math.max(r, radius));
    }

    /** Solar elevation fades through twilight. Strongest scattering just over the roof line. */
    public static double glow(double sunlight, double eyeX, double eyeY, double eyeZ) {
        double dx = eyeX - TechCity.CENTER_X, dz = eyeZ - TechCity.CENTER_Z;
        double dy = eyeY - TechCity.DECK_Y;
        return (1 - ramp(-.32, .04, sunlight)) * (1 - ramp(3200, 9500, Math.sqrt(dx*dx + dy*dy + dz*dz)));
    }

    /** The cloud base stays in the flight weather band. Squalls rise and spread into an anvil. */
    public static double top(StormFront front) {
        double rise = front.electrical() ? 1 : .65;
        return RegionalWeather.BASE + 45 + rise * (RegionalWeather.TOP - RegionalWeather.BASE - 45)
                * Math.sqrt(front.strength());
    }

    public static double tail(StormFront front) {
        return switch (front.phase()) {
            case FORMING -> .17 * front.maturity();
            case MATURE -> .17;
            case DISSIPATING -> .17 + .12 * (1 - front.maturity());
        };
    }
}
