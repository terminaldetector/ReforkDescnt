package com.terminaldetector.drmd.world.level;

import static com.terminaldetector.drmd.world.level.BabelComplex.Cell;
import static com.terminaldetector.drmd.world.level.BabelComplex.Point;

/** The south market is the public side of a second, concealed service line at the gallery datum.
 * Everything is sampled in the same frame as Babel. Neither discovery nor reload places blocks.
 */
public final class HiddenWorkshop {
    public static final Point MARKET = new Point(22,1,420);
    public static final Point COVER = new Point(17,-127,420);
    public static final Point BYPASS = new Point(17,-127,435);
    public static final Point DESK = new Point(56,-127,422);
    public static final Point SPARE = new Point(60,-127,422);
    public static final Point CONTROL = new Point(58,-127,422);
    public static final Point FEED = new Point(59,-127,422);

    private HiddenWorkshop() {}

    static Cell cell(int x,int h,int z) {
        if (z < 408 || z > 438 || x < 17 || x > 68) return null;
        if (h >= 0 && h <= 5) return kiosk(x,h,z);
        if (h < -128 || h > -116) return null;
        int y=h+128;
        int along=Math.abs(z-COVER.z());
        if (x<=46 && along<=4 && y<=8) {
            if (along==4 || y==8) return x%8==0 ? Cell.LIGHT : Cell.FRAME;
            if (y==0) return along==3 ? Cell.GUIDE : Cell.DECK;
            if (x==17) return along<2 && y<=3 ? Cell.COVER : Cell.FRAME;
            if (x%8==0 && along==3 && y>=5) return Cell.RIB;
            return Cell.AIR;
        }
        // The open personnel conduit allows an unarmed pilot to bypass the large breakaway panel.
        if (x<=46 && Math.abs(z-BYPASS.z())<=2 && y<=3) {
            if (y==0) return x%5==0 ? Cell.LIGHT : Cell.DECK;
            if (y==3 || Math.abs(z-BYPASS.z())==2) return Cell.COOLANT;
            return Cell.AIR;
        }
        if (x<46) return null;
        if (y==0) {
            if (x==58 && z>=420 && z<=429) return Cell.HAZARD;
            return z==420 || z==435 ? Cell.GUIDE : Cell.DECK;
        }
        if (x==46 || x==68 || z==408 || z==438 || y==12) {
            if (y==5 || y==12 && x%8==0) return Cell.LIGHT;
            return y%4==0 ? Cell.RIB : Cell.PANEL;
        }
        if (x>=55 && x<=61 && z==422) {
            if (y==1) {
                if (x==DESK.x() || x==SPARE.x()) return Cell.HERALD;
                if (x==CONTROL.x()) return Cell.WORKSHOP_CONTROL;
                if (x==FEED.x()) return Cell.WORKSHOP_FEED;
                if (x!=57) return Cell.FORGE;
            }
            if (y==3) return Cell.LIGHT;
        }
        if (x>=55 && x<=61 && z==423 && y<=3) return y==2 ? Cell.GLASS : Cell.FRAME;
        int post=Math.abs(x-57);
        if (post==8 && (z==412 || z==431)) return y%6==2 ? Cell.LIGHT : Cell.RIB;
        if (z>=426 && z<=429 && post<=6 && y<=3) {
            if (post%3==0) return y==3 ? Cell.POWER : Cell.COOLANT;
            if (y==1) return z==429 ? Cell.SERVICE : Cell.PANEL;
        }
        if (z==410 && post<=5 && y==1) return post==0 ? Cell.WORKBENCH : Cell.SERVICE;
        return Cell.AIR;
    }

    private static Cell kiosk(int x,int y,int z) {
        int d=Math.abs(z-MARKET.z());
        if (x<18 || x>24 || d>4) return null;
        if (y==0) return d==4 ? Cell.GUIDE : Cell.DECK;
        if (y==5) return x==19 ? Cell.LIGHT : Cell.SHELL;
        if (x==24 || d==4 && x>=21) return y==2 ? Cell.GLASS : Cell.RIB;
        if (x==MARKET.x() && y==1) {
            if (d==0) return Cell.HERALD;
            if (d==2) return Cell.FORGE;
            if (d==1) return Cell.WORKBENCH;
        }
        return Cell.AIR;
    }
}
