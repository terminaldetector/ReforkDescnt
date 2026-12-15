package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.PlanetScale;

/** Current-eye outer opacity; cached mesh origins never define where the horizon haze is centred. */
public final class HorizonExtent {
    private HorizonExtent(){}
    public static float outerRadius(){return (float)HorizonProjection.MAX_TRUE_RADIUS;}

    /** Air scattering follows the same radial altitude as the clouds. The shader API
     * takes an absolute Y referenced to sea level, as it does in column worlds. */
    static double atmosphereY(PlanetScale scale, double x, double y, double z) {
        return scale == null ? y : ContinuumAltitudeProfile.EARTH_REFERENCE_Y - scale.depth(x,y,z);
    }

    public static float airglow(double eyeY) {
        if (!Double.isFinite(eyeY)) return 0;
        double altitude = ContinuumAltitudeProfile.earthRelativeHeight(eyeY);
        double t = Math.clamp((altitude - 384.0) / 768.0, 0, 1);
        return (float) (t*t*(3-2*t));
    }
    public static double opacity(double horizontalDistance,double outerRadius){
        if(!Double.isFinite(horizontalDistance)||!Double.isFinite(outerRadius)||outerRadius<=0)return 0;
        double t=Math.max(0,Math.min(1,(horizontalDistance-outerRadius*.55)/(outerRadius*.45)));
        return 1-t*t*(3-2*t);
    }
    public static double at(double worldX,double worldZ,double eyeX,double eyeZ,double outerRadius){
        return opacity(Math.hypot(worldX-eyeX,worldZ-eyeZ),outerRadius);
    }
}
