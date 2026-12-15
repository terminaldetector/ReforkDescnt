package com.terminaldetector.drmd.world.orbit;

/** Local geometry shared by the four equatorial yards and the far orbital mesh.
 * U points away from the central spindle, V runs across the berthing lane. */
public final class CitadelPier {
    public static final int START=177, DECK=64, BERTH=264, END=296, HALF=36;
    public enum Part { OPEN, FRAME, DECK, LIGHT, RAIL, GLASS, DOCK, BENCH, SMITH }
    private CitadelPier() {}

    // One full density step beyond each surface. Both local deck axes can be world Y.
    static boolean reserve(int u,int h,int v) {
        return u>=START-8 && u<=END+8 && h>=DECK-22 && h<=DECK+32
                && v<=(u<BERTH-40 ? 15 : HALF+8);
    }

    static Part sample(int u,int h,int v) {
        int y=h-DECK;
        if (u<START || u>END || y < -18 || y>28 || v>HALF) return Part.OPEN;
        // Leave the middle lane completely open to spacecraft. Backlit docking
        // frames line its sides and two work areas share the service bridge.
        int d=Math.abs(u-BERTH);
        if (d<=32 && v<=HALF && d+v<=56) {
            if (y==0) {
                if (d<=6 && v<=5) return Part.DOCK;
                if (v==8 || d==32 || v==HALF || d+v==56) return Part.LIGHT;
                return v==9 || d==31 ? Part.RAIL : Part.DECK;
            }
            if (y==1 && u==BERTH-12) {
                if (v==14) return Part.BENCH;
                if (v==17) return Part.SMITH;
            }
            if (y>0 && v>=22) {
                if (v>=32 && d<=20 && d%10<=2)
                    return y==28 || y%7==0 ? Part.LIGHT : Part.FRAME;
                if (y>=25 && d<=20) return y==25 ? Part.RAIL : Part.FRAME;
                if (v==34 && d<=20 && y<=10) return y==1 ? Part.RAIL : Part.GLASS;
            }
            if (y<0 && (v<4 || v>=20 && v<=23 || d%12<3) && y>=d/2-18)
                return y%6==0 ? Part.LIGHT : Part.FRAME;
        }
        if (u>=BERTH-32 || v>7) return Part.OPEN;
        if (y==0) return v==5 ? Part.LIGHT : v==6 ? Part.RAIL : Part.DECK;
        if (v==7 && y>0 && y<=10) return u%8==0 ? Part.FRAME : y==1 ? Part.RAIL : Part.GLASS;
        if (y==11) return u%8==0 ? Part.LIGHT : Part.GLASS;
        if (y<0 && (v<=1 || v==7) && y>=-4) return Part.FRAME;
        return Part.OPEN;
    }
}
