package com.terminaldetector.drmd.world.level;

/** Shared albedo for the global Cubism shell and unsurveyed local vertices.
 * Uses the generator's actual bathymetry and ice field. No block generation. */
public final class PlanetSurfacePalette {
    private PlanetSurfacePalette() {}

    public static int sample(PlanetScale scale, long salt, double x, double latitudeSin, double z, double h) {
        var layer = PolarIce.at(scale, salt, x, latitudeSin, z, h, 0);
        if (layer == PolarIce.NONE) return surfaceColour(h, latitudeSin > 0);
        // Variations in thickness and the shelf below the ice remain legible
        // after a large number of source columns collapse into a single pixel.
        double drift = PlanetCoast.iceDrift(salt, x, latitudeSin, z);
        double shelf = Math.clamp(.5 + h / 68 + .45 * drift, 0, 1);
        return switch (layer) {
            case SNOW -> mix(0xb0c7d9, 0xeff8ff, shelf);
            case PACKED -> mix(0x629fc4, 0xc1e4ef, shelf);
            default -> layer.colour;
        };
    }

    private static int surfaceColour(double h, boolean grassy) {
        // Match PlanetCoast.material. Underwater relief changes tint, not the water level.
        if (h < -PlanetCoast.SEA_DEPTH)
            return mix(0x359ca7, 0x103662, Math.sqrt(Math.min(1, (-h - PlanetCoast.SEA_DEPTH) / 33)));
        if (h <= 1.5) return 0xd2c18c;
        if (h > 27) return mix(0x797a77, 0xb8b6ae, (h - 27) / 9);
        double slope = (h - 1.5) / 25.5;
        return grassy ? mix(0x739d51, 0x355c43, slope) : mix(0xb68a5e, 0x78553d, slope);
    }

    private static int mix(int a, int b, double t) {
        int r = (int) Math.round((a >> 16) * (1 - t) + (b >> 16) * t);
        int g = (int) Math.round((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
        int blue = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return r << 16 | g << 8 | blue;
    }
}
