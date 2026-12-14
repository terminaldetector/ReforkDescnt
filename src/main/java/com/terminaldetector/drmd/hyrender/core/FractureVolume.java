package com.terminaldetector.drmd.hyrender.core;

import com.terminaldetector.drmd.world.micro.MicroGrid;

/** Localised impact on the surviving lattice. The contact normal is the
 * nearest face of the original block. Grain follows the log axis when known.
 * No random stream, absolute coordinates or renderer state affect the mask. */
public final class FractureVolume {
    private FractureVolume() {}

    public enum Grain { X, Y, Z }

    public static long chip(long before, RigidMaterial material, Grain grain,
                            double x, double y, double z, double radius, boolean deepen) {
        if (before==0 || !(radius>0) || !Double.isFinite(x+y+z+radius)) return before;
        var kind=material.fracture();
        double ax=Math.abs(x-.5), ay=Math.abs(y-.5), az=Math.abs(z-.5);
        int normal=ax>=ay && ax>=az ? 0 : ay>=az ? 1 : 2;
        double limit=radius*radius;
        long removed=0, nearest=0;
        double best=Double.POSITIVE_INFINITY;
        for (long remaining=before;remaining!=0;remaining&=remaining-1) {
            int bit=Long.numberOfTrailingZeros(remaining);
            double dx=((bit&3)+.5)*MicroGrid.CELL_SIZE-x;
            double dy=((bit>>>4)+.5)*MicroGrid.CELL_SIZE-y;
            double dz=((bit>>>2&3)+.5)*MicroGrid.CELL_SIZE-z;
            double distance=dx*dx+dy*dy+dz*dz;
            double depth=normal==0 ? dx : normal==1 ? dy : dz;
            double u=normal==0 ? dy : dx, v=normal==2 ? dy : dz;
            double score=switch(kind) {
                case STONE -> distance;
                case AGGREGATE -> Math.max(distance*.88,1.24*Math.max(depth*depth,Math.max(u*u,v*v)));
                case SPLINTER -> {
                    double along=grain==Grain.X?dx:grain==Grain.Y?dy:dz;
                    yield .56*along*along+1.34*(distance-along*along);
                }
                case CRUMBLE -> .75*distance+.22*depth*depth;
                case CLEAVE -> .82*distance+.84*depth*depth;
                case SHARD -> .72*distance+.7*Math.abs(u*v)+.45*depth*depth;
                case DENT -> distance+1.55*depth*depth;
            };
            if (score<=limit) removed|=1L<<bit;
            if (deepen && score<best) {
                best=score;
                nearest=1L<<bit;
            }
        }
        // Repeated point contact can advance by one cell along this rim.
        // Never excavate the centre of a separate, untouched island.
        double reach=radius+MicroGrid.CELL_SIZE;
        if (removed==0 && deepen && best<=reach*reach) removed=nearest;
        return before & ~removed;
    }
}
