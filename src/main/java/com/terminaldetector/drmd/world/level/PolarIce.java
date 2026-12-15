package com.terminaldetector.drmd.world.level;

/**
 * Radial columns in the existing terrain and sea volume. The ocean freezes
 * down from its surface, while grounded ice replaces the outer rock. X and Z
 * are projected to the reference sphere so a column stays coherent at depth.
 */
enum PolarIce {
    NONE(0), SNOW(0xeaf5fa), PACKED(0xa5d5ed), BLUE(0x72acd9);

    final int colour;
    PolarIce(int colour) { this.colour = colour; }

    private static double smooth(double value) {
        double t = Math.clamp(value, 0, 1);
        return t*t*(3 - 2*t);
    }

    /** The landing bay and Babel's shipping channel remain open on every seed. */
    private static double clearance(PlanetScale scale, long salt, double x, double z) {
        double bay = x*x + z*z;
        if (bay <= 900*900) return 0;
        double across = x - BabelComplex.site(scale, salt).x();
        double along = z - Math.clamp(z, -2048, 0);
        double harbour = across*across + along*along;
        return smooth((Math.min(bay, harbour) - 900*900) / (1500.0*1500 - 900*900));
    }

    static PolarIce at(PlanetScale scale, long salt, double x, double latitudeSin, double z,
                       double relief, double belowSurface) {
        // Skip the temperate belts, deep crust and vacuum before sampling noise.
        if (belowSurface < 0 || belowSurface >= 32 || Math.abs(latitudeSin) < .84) return NONE;
        boolean north = latitudeSin > 0;
        double shelter = north ? clearance(scale, salt, x, z) : 1;
        if (shelter == 0) return NONE;
        double drift = PlanetCoast.iceDrift(salt, x, latitudeSin, z);
        // High terrain catches snow earlier. A broken pack-ice margin grades
        // into a continuous sheet around the polar basins.
        double cold = Math.abs(latitudeSin) + Math.max(0, relief)*.001 + drift*.026;
        double cover = shelter * smooth((cold - (north ? .919 : .902)) / .052);
        boolean ocean = relief < -PlanetCoast.SEA_DEPTH;
        double pack = (north ? 6 : 8) + 2*drift;
        double grounded = (north ? 16 : 24) + 4*drift + Math.max(0, relief)/9;
        double thickness = cover * (pack + (grounded-pack)*smooth((relief+1)/8));
        // A thin edge disintegrates before it can paint isolated sub-block flecks.
        if (thickness < 1 || belowSurface >= thickness) return NONE;
        // In a shoal less than one block deep the wet sediment also freezes.
        if (ocean && belowSurface >= Math.max(1, -relief - PlanetCoast.SEA_DEPTH)) return NONE;
        double snow = cover * ((ocean ? 1.1 : 2.8) + 1.1*drift);
        if (snow >= 1 && belowSurface < snow) return SNOW;
        if (thickness >= 9 && belowSurface >= thickness*.62) return BLUE;
        return PACKED;
    }
}
