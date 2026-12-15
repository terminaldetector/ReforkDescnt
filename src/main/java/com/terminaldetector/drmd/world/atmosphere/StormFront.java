package com.terminaldetector.drmd.world.atmosphere;

import net.minecraft.util.math.Vec3d;

/**
 * Footprint and phases adapted from Stormcell StormSystem, a5f6d5db, MIT.
 * Copyright (c) 2026 Romoslayer. See META-INF/LICENSE-Stormcell.
 * Centres and samples are relative to the planet centre, in blocks.
 */
public record StormFront(long id, Vec3d centre, Vec3d heading, Vec3d across,
                         double length, double width, double strength, double moisture,
                         boolean electrical, Phase phase) {
    public enum Phase { FORMING, MATURE, DISSIPATING }

    // A 3D lattice intersected with the shell gives a common neighbourhood even at the poles.
    static final int STEP = 4096;
    static final int PERIOD = 7200;
    // Twelve eight-day lunar cycles. Use the shared simulation clock, so a
    // local time-of-day override cannot desynchronise sky and weather.
    private static final long YEAR = 12L * 8 * 24_000;
    private static final double CORE = .35;

    static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }

    static double smooth(double a, double b, double value) {
        double t = Math.clamp((value - a) / (b - a), 0, 1);
        return t * t * (3 - 2 * t);
    }

    static double season(long tick) {
        return Math.sin(Math.floorMod(tick,YEAR) * (2*Math.PI/YEAR));
    }

    public static double moistureAt(double latitudeSin,long tick) {
        double latitude = Math.abs(latitudeSin - .12 * season(tick));
        double aridity = (latitude - .45) * 6;
        return 1 - .7 * Math.exp(-aridity*aridity);
    }

    /** Evaluate directly at a server tick, including after sleeping or reloading a world. */
    static StormFront at(long seed, long tick, double radius, int ix, int iy, int iz) {
        double x = ix * (double)STEP, y = iy * (double)STEP, z = iz * (double)STEP;
        double r2 = x*x + y*y + z*z;
        double inner = radius - STEP * .55, outer = radius + STEP * .55;
        if (r2 < inner*inner || r2 > outer*outer) return null;
        long cell = mix(seed ^ ix*0x9e3779b97f4a7c15L ^ iy*0xc2b2ae3d27d4eb4fL ^ iz*0x165667b19e3779f9L);
        long time = tick + Math.floorMod(cell, PERIOD);
        long id = mix(cell + Math.floorDiv(time, PERIOD));
        int age = Math.floorMod(time, PERIOD);
        // Every region gets a quiet interval, including a landing site directly on a cell centre.
        double t = age / (.72 * PERIOD);
        if (t >= 1) return null;
        Phase phase = t < .24 ? Phase.FORMING : t < .66 ? Phase.MATURE : Phase.DISSIPATING;
        double power = smooth(0, .24, t) * (1 - smooth(.66, 1, t));
        if (power <= 0) return null;
        var up = new Vec3d(x, y, z).normalize();
        // Pick an initial bearing once. Parallel transport along the great circle then has no
        // discontinuity when crossing a latitude, cube boundary or meridian.
        var u = (Math.abs(up.y) < .9 ? new Vec3d(0,1,0) : new Vec3d(0,0,1)).crossProduct(up).normalize();
        double bearing = (id >>> 48) * (Math.PI / 32768);
        var tangent = u.multiply(Math.cos(bearing)).add(up.crossProduct(u).multiply(Math.sin(bearing)));
        var side = up.crossProduct(tangent);
        double angle = (t - .5) * (.55 * STEP / radius);
        double sin = Math.sin(angle), cos = Math.cos(angle);
        var centre = up.multiply(radius*cos).add(tangent.multiply(radius*sin));
        var heading = tangent.multiply(cos).subtract(up.multiply(sin));
        // PlanetCoast uses the planet-local Y axis for its polar seas and
        // glaciers. Migrate the dry belts north and south over one year.
        double moisture = moistureAt(centre.y / radius,tick);
        boolean electrical = (id & 7) < 2;
        double length = STEP * (.6 + ((id >>> 8) & 255) * .0005);
        double width = STEP * (.34 + ((id >>> 16) & 255) * .0006);
        double intensity = peak(id, electrical);
        return new StormFront(id, centre, heading, side, length, width, power * intensity, moisture, electrical, phase);
    }

    /** A second, staggered lattice carries slower stratiform banks. Even at
     * the seam of the two lattices the furthest offset in cell units is
     * .5 + .52 (shell) + .24 (travel) + 1.16*sqrt(1.01) < 2.5.
     * A two-cell neighbourhood therefore never drops a contributing bank. */
    static StormFront bank(long seed,long tick,double radius,int ix,int iy,int iz) {
        double x=(ix+.5)*STEP, y=(iy+.5)*STEP, z=(iz+.5)*STEP;
        double r2=x*x+y*y+z*z, inner=radius-STEP*.52, outer=radius+STEP*.52;
        if(r2<inner*inner||r2>outer*outer)return null;
        long cell=mix(seed^0x650d6cb637b1a2b9L^ix*0x9e3779b97f4a7c15L
                ^iy*0xc2b2ae3d27d4eb4fL^iz*0x165667b19e3779f9L);
        int cycle=PERIOD*2;
        long time=tick+Math.floorMod(cell,cycle);
        double t=Math.floorMod(time,cycle)/(.83*cycle);
        if(t>=1)return null;
        double lift=PlanetCirculation.lift(seed,tick,x,y,z);
        double power=lift*smooth(0,.24,t)*(1-smooth(.66,1,t));
        if(power<=0)return null;
        long id=mix(cell+Math.floorDiv(time,cycle));
        var up=new Vec3d(x,y,z).multiply(1/Math.sqrt(r2));
        // Follow the prevailing flow at formation. Re-evaluating the bearing
        // during the life of a bank would spin the whole cloud in place.
        long birth=tick-Math.floorMod(time,cycle);
        var flow=PlanetCirculation.wind(seed,birth,up);
        if(flow.lengthSquared()<1e-8)return null;
        var tangent=flow.normalize();
        var side=up.crossProduct(tangent);
        double angle=(t-.5)*(.48*STEP/radius);
        double sin=Math.sin(angle),cos=Math.cos(angle);
        var centre=up.multiply(radius*cos).add(tangent.multiply(radius*sin));
        var heading=tangent.multiply(cos).subtract(up.multiply(sin));
        double length=STEP*(.94+((id>>>8)&255)*.00085);
        double width=STEP*(.54+((id>>>16)&255)*.00095);
        double moisture=moistureAt(centre.y/radius,tick);
        var phase=t<.24?Phase.FORMING:t<.66?Phase.MATURE:Phase.DISSIPATING;
        return new StormFront(id,centre,heading,side,length,width,
                power*peak(id,false),moisture,false,phase);
    }

    /** Convective ellipses never exceed .728 cells, sheets start at .94. */
    public boolean stratiform(){return length>STEP*.84;}

    /** Optical cover extends beyond the rain shaft. Thin cloud produces no
     * precipitation and the core retains the local climate's moisture. */
    double precipitation(double cover){
        return cover*moisture*smooth(.12,.55,cover)*(stratiform()?.66:1);
    }
    public double precipitation(){return precipitation(strength);}
    public double precipitationAt(Vec3d surface){return precipitation(intensityAt(surface));}

    private static double peak(long id, boolean electrical) {
        return electrical ? 1 : .46 + ((id >>> 24) & 255) * .0015;
    }

    /** Normalized shape weight, continuous at the boundaries of the mature phase. */
    public double maturity() {
        return Math.clamp(strength / peak(id, electrical), 0, 1);
    }

    /** Stormcell's elliptical core in the transported local tangent basis. */
    public double intensityAt(Vec3d surface) {
        if (centre.squaredDistanceTo(surface) > length * length * 1.01) return 0;
        var delta = surface.subtract(centre);
        double along = delta.dotProduct(heading) / length;
        double cross = delta.dotProduct(across) / width;
        double distance = Math.sqrt(along * along + cross * cross);
        return strength * (1 - smooth(CORE, 1, distance));
    }

    /** A pair of short flashes. Derive the pulse from the same clock on both sides. */
    public int pulseAge(long tick) {
        return Math.floorMod(tick + (id & 1023), 193 + (int)((id >>> 10) & 127));
    }

    public double flash(long tick) {
        if (!electrical) return 0;
        int age = pulseAge(tick);
        return age < 4 ? strength * (4 - age) / 4 : age == 6 ? .5 * strength : 0;
    }
}
