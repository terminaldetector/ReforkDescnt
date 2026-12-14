package com.terminaldetector.drmd.world.level;

import static com.terminaldetector.drmd.world.level.BabelComplex.Cell;
import static com.terminaldetector.drmd.world.level.BabelComplex.Cell.*;

/** North quay. Distance d increases towards the open ocean, i.e. along -Z.
 * The two outside ramps and the inside stairs meet on a dry landing above
 * the local high water on every scale. Only the launch steps go below it. */
final class BabelHarbour {
    static final int LANDING = 660, DECK_Y = -48;
    private BabelHarbour() {}

    static boolean reserve(int a,int h,int d) {
        return a<=44 && d>=496 && d<=740 && h>=-144 && h<=24;
    }

    static boolean owns(int a,int h,int d) {
        return a<=40 && d>=500 && d<=736 && h>=-136 && h<=16;
    }

    /** Null passes through to the seeded bathymetry, not the old terrace ramp. */
    static Cell cell(int a,int h,int d) {
        // Two parallel jetties. The middle is open to sea, as is the area
        // beyond each jetty. There is no rectangular pool of perched water.
        if (d>=664 && (a<14 || d>720)) return null;
        if (d>=656) {
            if (d>=676 && a>=14 && a<=18) {
                int slip=DECK_Y-Math.min(24,d-675);
                if (h>slip) return null;
                if (h==slip) return d<=699 ? STAIR_SOUTH : HAZARD;
            }
            if (h>DECK_Y) {
                if (d>=704 && d<=709 && a>=29 && a<=34)
                    return h>=11 ? LIGHT : h%8==0 ? HAZARD : RIB;
                if (d>=680 && d<=692 && a>=31 && a<=36 && h<=DECK_Y+6) {
                    if (d==680 && h==DECK_Y+1) return SERVICE;
                    if (d==692 && h==DECK_Y+1) return WORKBENCH;
                    return h==DECK_Y+6 ? LIGHT : PANEL;
                }
                return AIR;
            }
            if (h==DECK_Y) {
                if (d==LANDING && a<=27) return a%8==0 ? LIGHT : GUIDE;
                if (a==19 || a==40 || d==720) return HAZARD;
                if (a==24 && d%8<3) return LIGHT;
                return Cell.DECK;
            }
            return h>=DECK_Y-4 || a==14 || a==40 ? FRAME : ROCK;
        }
        // Eighty steps down from the landing to the existing -128 gallery.
        // Keep a solid roof over the return flight and lamps clear of the sill.
        int floor=Math.max(-128,d-704);
        int rise=h-floor;
        if (a<=7 && rise>=-3 && rise<=10) {
            if (rise<0) return FRAME;
            if (rise==0) {
                if (a>=6) return HAZARD;
                if (d>=576) return STAIR_NORTH;
                return a==4 ? GUIDE : Cell.DECK;
            }
            if (a>=6) return rise==4 && d%6==0 ? LIGHT : RIB;
            if (d<650 && rise>=9) return rise==9 && d%8==0 ? LIGHT : FRAME;
            return AIR;
        }

        int top=Math.min(0,608-d);
        if (h>top) {
            if (a==6 && d>=644 && h-top<=2) return h-top==1 ? HAZARD : GLASS;
            return AIR;
        }
        if (h==top) {
            if (a>=14 && a<=23 && d>608) return STAIR_SOUTH;
            if (a==13 || a==24) return d%8<2 ? LIGHT : GUIDE;
            return Cell.DECK;
        }
        return h>=top-4 ? FRAME : ROCK;
    }

}
