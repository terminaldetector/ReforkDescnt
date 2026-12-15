package com.terminaldetector.drmd.world.atmosphere;

import net.minecraft.util.math.Vec3d;

/** Global circulation in Earth-centred coordinates. No longitude seam, pole
 * normalisation, world queries, retained chunks or simulation history. */
public final class PlanetCirculation {
    private PlanetCirculation(){}

    private static double phase(long seed,long tick){
        return (StormFront.mix(seed)>>>48)*(Math.PI/32768)
                + Math.floorMod(tick,36_000)*(2*Math.PI/36_000);
    }

    /** Travelling bands of rising air shared by many neighbouring banks.
     * Evaluate in Cartesian space, including both sides of the date line. */
    public static double lift(long seed,long tick,double x,double y,double z){
        double phase=phase(seed,tick);
        double low=Math.sin(phase+(x+.52*y-.68*z)/12_000);
        double ridge=Math.cos(2*phase+(z-.72*x+.31*y)/8_000);
        return StormFront.smooth(-.48,.4,.68*low+.32*ridge);
    }

    static Vec3d wind(long seed,long tick,Vec3d up){
        double phase=phase(seed,tick);
        double latitude=up.y-.12*StormFront.season(tick);
        double belt=Math.abs(latitude);
        // Easterlies, a band of mid-latitude westerlies and polar easterlies.
        double west=StormFront.smooth(.27,.53,belt)*(1-StormFront.smooth(.77,.94,belt));
        double zonal=-2.1+6.4*west;
        // The cross-polar flow remains continuous where the east vector vanishes.
        double x=zonal*up.z+1.25*Math.cos(phase);
        double y=-.9*Math.sin(latitude*Math.PI*2);
        double z=-zonal*up.x+.95*Math.sin(phase);
        double normal=x*up.x+y*up.y+z*up.z;
        return new Vec3d(x-normal*up.x,y-normal*up.y,z-normal*up.z);
    }
}
