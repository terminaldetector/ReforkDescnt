package com.terminaldetector.drmd.world.store;

import com.terminaldetector.drmd.world.level.PlanetCoast;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.PlanetSurfacePalette;

/**
 * Orthogonal views of the same Earth. U,V are actual block axes, not stretched
 * cubemap UVs. The stored height is altitude above the reference sphere. Only
 * relative altitude fits in a short at the equator and on the southern cap.
 * The atlas shader uses this same axis order and the same rule at ties.
 */
public enum SurfaceChart {
    EAST, WEST, NORTH, SOUTH, FRONT, BACK;

    private static final SurfaceChart[] FACES = values();
    private static final int TAGS = FACES.length * PlanetScale.values().length;
    public int sign() { return (ordinal() & 1) == 0 ? 1 : -1; }
    public int axis() { return ordinal() >> 1; }

    /** Coordinates relative to the planet centre. */
    public static SurfaceChart face(double x, double y, double z) {
        double a = Math.abs(x), b = Math.abs(y), c = Math.abs(z);
        if (a >= b && a >= c) return x >= 0 ? EAST : WEST;
        if (b >= c) return y >= 0 ? NORTH : SOUTH;
        return z >= 0 ? FRONT : BACK;
    }

    public double u(double x, double y) { return axis() == 0 ? y : x; }
    public double v(double y, double z) { return axis() == 2 ? y : z; }
    public double outward(double x, double y, double z) {
        return sign() * (axis() == 0 ? x : axis() == 1 ? y : z);
    }
    public double x(double u, double outward) { return axis() == 0 ? sign()*outward : u; }
    public double y(double u, double outward, double v) {
        return axis() == 0 ? u : axis() == 1 ? sign()*outward : v;
    }
    public double z(double outward, double v) { return axis() == 2 ? sign()*outward : v; }

    /** An outward integer row identifies the block, not the plane between two blocks. */
    int row(int signed) { return sign() > 0 ? signed : ~signed; }

    // Reserve 24 out-of-world Y sections below -268 million blocks. No alias
    // with legacy column files, actual cubes or a different scale's survey.
    public int tag(PlanetScale scale) { return 1 + 6 * scale.ordinal() + ordinal(); }
    public long key(PlanetScale scale, int sectionU, int sectionV) {
        return SectionKey.of(0, sectionU, SectionKey.COLUMN + tag(scale), sectionV);
    }
    public static int tag(long key) {
        int tag = SectionKey.sectionY(key) - SectionKey.COLUMN;
        return SectionKey.level(key) == 0 && tag > 0 && tag <= TAGS ? tag : 0;
    }

    /** Shared subscription and atlas focus for the tile radially below the eye. */
    public static long under(PlanetScale scale,double x,double worldY,double z) {
        double y = worldY-scale.earthCenterY();
        var face = face(x,y,z);
        double factor = scale.earthRadius()/Math.max(1,Math.sqrt(x*x+y*y+z*z));
        int u = (int)Math.floor(face.u(x,y)*factor/SectionKey.sectionSize(0));
        int v = (int)Math.floor(face.v(y,z)*factor/SectionKey.sectionSize(0));
        return face.key(scale,u,v);
    }

    public static double outwardAt(PlanetScale scale, double u, double v, double altitude) {
        double radius = scale.earthRadius() + altitude;
        return Math.sqrt(Math.max(0, radius*radius - u*u - v*v));
    }

    public double elevation(PlanetScale scale, long salt, double u, double v) {
        double w = outwardAt(scale,u,v,0);
        if (w == 0) return SurfaceSection.NO_HEIGHT;
        return PlanetCoast.height(scale,x(u,w),scale.earthCenterY()+y(u,w,v),z(w,v),0,salt);
    }

    public int colour(PlanetScale scale, long salt, double u, double v, double elevation) {
        if (elevation == SurfaceSection.NO_HEIGHT) return -1;
        double w = outwardAt(scale,u,v,0);
        return PlanetSurfacePalette.sample(scale,salt,x(u,w),y(u,w,v)/scale.earthRadius(),z(w,v),elevation);
    }
}
