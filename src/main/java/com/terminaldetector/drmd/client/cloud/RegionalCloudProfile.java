package com.terminaldetector.drmd.client.cloud;

import com.terminaldetector.drmd.world.atmosphere.RegionalWeather;
import com.terminaldetector.drmd.world.atmosphere.StormFront;
import com.terminaldetector.drmd.world.level.TechCity;

/** A front travels with its planet. All distances here use blocks, independent of view distance. */
public final class RegionalCloudProfile {
    private RegionalCloudProfile() {}

    public static double ramp(double start, double end, double x) {
        double t = Math.clamp((x - start) / (end - start), 0, 1);
        return t * t * (3 - 2 * t);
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
