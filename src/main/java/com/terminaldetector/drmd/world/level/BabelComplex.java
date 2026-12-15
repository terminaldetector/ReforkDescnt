package com.terminaldetector.drmd.world.level;

/**
 * Local plan for the polar port. A sample is a pure function of the saved
 * Continuum scale, the world's coast salt and XYZ. No chunk-load placement,
 * cross-cube writes or generated block lists. The deck is local height zero.
 */
public final class BabelComplex {
    private BabelComplex() {}

    public static final int HEIGHT = 2688, DEPTH = 448, RADIUS = 300;
    /** Functional blocks are offsets from the selected deck datum, never absolute Y. */
    public record Point(int x,int y,int z) {
        private boolean at(int u,int h,int v) { return x==u && y==h && z==v; }
    }
    public static final Point TERMINAL_A = new Point(-4,1,326);
    public static final Point TERMINAL_B = new Point(4,1,462);
    public static final Point RELAY = new Point(5,-127,476);
    public static final Point LIFT_CENTER = new Point(11,0,480);
    public static final Point LIFT_TOP = new Point(5,1,480);
    public static final Point LIFT_BOTTOM = new Point(5,-127,480);

    public static final int ORBIT_NODE = 3840;
    public static final int LAUNCH_PAD = 44;
    private static final int TERRACE = 608, OUTER = 736;
    private static final int CROWN = 2304;
    private static final Site[][] SITES = sites();

    enum Cell {
        AIR, ROCK, ICE, FRAME, SHELL, DECK, PANEL, GLASS, RIB, POWER, INDICATOR,
        LIGHT, GUIDE, HAZARD, COOLANT, WORKBENCH, SERVICE, TERMINAL, RELAY, LIFT, STAIR_NORTH, STAIR_SOUTH,
        HERALD, COVER, WORKSHOP_CONTROL, WORKSHOP_FEED, FORGE
    }

    private static Site[][] sites() {
        var all = PlanetScale.values();
        var result = new Site[all.length][2];
        for (var scale : all) {
            double r = scale.earthRadius();
            double ground = scale.earthCenterY() + Math.sqrt(r*r - (double)ORBIT_NODE*ORBIT_NODE);
            // Above local high water. The skirt runs down through the ocean into rock.
            int deck = ((int)Math.ceil(ground + 52) + 7) & ~7;
            result[scale.ordinal()][0] = new Site(-ORBIT_NODE, deck, 0);
            result[scale.ordinal()][1] = new Site(ORBIT_NODE, deck, 0);
        }
        return result;
    }

    /** At the lower pole only 64 blocks separate sea level from the save limit.
     * Choose between the two ascending/descending belt crossings at the north cap. */
    public static Site site(PlanetScale scale, long coastSeed) {
        long mixed = (coastSeed ^ (coastSeed >>> 32)) * 0x9e3779b97f4a7c15L;
        return SITES[scale.ordinal()][(int)(mixed >>> 63)];
    }

    static boolean candidate(int x, int y, int z) {
        return y >= -600 && y <= HEIGHT+144 && Math.abs(z) <= OUTER+32
                && Math.abs(Math.abs(x)-ORBIT_NODE) <= OUTER+32;
    }

    private static int octagon(int a, int b) {
        return Math.max(Math.max(a,b), (5*(a+b)+6)/7);
    }

    public record Site(int x, int y, int z) {
        public int topY() { return y + HEIGHT; }
        public int bottomY() { return y - DEPTH; }

        /** The tower's public transit channel covers its terminals, quay and lower complex. */
        public boolean receivesTransit(double wx,double wy,double wz) {
            if(wy<bottomY() || wy>topY()+64 || Math.abs(wx-x)>OUTER || Math.abs(wz-z)>OUTER)return false;
            return octagon((int)Math.abs(wx-x),(int)Math.abs(wz-z))<=OUTER;
        }

        /** The density router interpolates a 4 x 8 x 4 lattice. Reserve the
         * corners touching built material so one-block decks survive interpolation.
         * PlanetMaterial refines the hull, rooms and air in the same SURFACE pass. */
        boolean reserve(int wx, int wy, int wz) {
            int a=Math.abs(wx-x), b=Math.abs(wz-z), h=wy-y;
            if (h < -DEPTH-8 || h > HEIGHT+8) return false;
            if (BabelHarbour.reserve(a,h,z-wz)) return true;
            int r=octagon(a,b);
            // Leave broad flight routes empty during NOISE as well as SURFACE.
            if (r<=24 && h>=-DEPTH+16) return false;
            if (Math.min(a,b)<=12 && h>=-128 && h<=CROWN) {
                int level=Math.floorMod(h,64);
                if (level>=8 && level<=24 && (r<=RADIUS-8 || h>=16)) return false;
            }
            if (h>=-200 && h<=8 && r<=OUTER+8 && h<=TERRACE-r+16) return true;
            if (h>=-8 && h<=248 && r<=TERRACE+8) return true;
            return r<=radius(h-8)+8;
        }

        /** null leaves normal geology and seeded shores in charge. */
        Cell cell(int wx, int wy, int wz) {
            int u=wx-x, v=wz-z, h=wy-y, a=Math.abs(u), b=Math.abs(v), r=octagon(a,b);
            if (h < -DEPTH || r>OUTER+24 || h>HEIGHT+24) return null;
            if (BabelHarbour.owns(a,h,-v)) return BabelHarbour.cell(a,h,-v);
            if (r>TERRACE) {
                if (r>OUTER || h < -192 || h>TERRACE-r) return null;
                if (h==TERRACE-r) return Math.min(a,b)<16 ? Cell.DECK : Cell.ICE;
                return h>TERRACE-r-5 ? Cell.PANEL : Cell.ROCK;
            }
            // Four open pads flank the existing pilot bore. Keep the ascent
            // clear even for the long constructor tier and keep the roof intact.
            if (h>=HEIGHT && h<=HEIGHT+5) {
                int along=Math.max(a,b), across=Math.min(a,b);
                if (along>=36 && along<=62 && across<=13) {
                    if (h==HEIGHT) {
                        if (across==7) return along%5==0 ? Cell.LIGHT : Cell.GUIDE;
                        if (along==LAUNCH_PAD && across<=3) return Cell.HAZARD;
                    } else if (h==HEIGHT+1 && along==54) {
                        if (across==9) return Cell.WORKBENCH;
                        if (across==12) return Cell.SERVICE;
                    } else if (across==12 && (along==40 || along==60))
                        return h==HEIGHT+5 ? Cell.LIGHT : Cell.RIB;
                }
            }
            if (h > HEIGHT) return Cell.AIR;
            if (v>=408 && v<=438 && u>=17 && u<=68) {
                var workshop=HiddenWorkshop.cell(u,h,v);
                if (workshop!=null) return workshop;
            }
            if (v>=256 && v<=492 && a<=16 && h>=-128 && h<=4) {
                var access=southAccess(u,h,v);
                if (access!=null) return access;
            }
            if (h<=0 && r>RADIUS) return foundation(a,b,r,h);
            if (h>0 && r>RADIUS) return city(u,v,r,h);
            if (h>CROWN) return crown(a,b,r,h-CROWN);
            return tower(a,b,r,h);
        }
    }

    /** Eight straight 16-rise flights with three-cell landings. The stair block
     * faces uphill. The west well is enclosed except at the two street mouths. */
    private static Cell stairwell(int u,int h,int v) {
        boolean east=u>=-9 && u<=-6;
        boolean landing=v<472 || v>487;
        if (h>0) {
            if (v>=472 && v<=476 && (u==-10 || u==-5 || v==476 && east))
                return h==1 ? Cell.HAZARD : h==2 ? Cell.GLASS : Cell.AIR;
            return Cell.AIR;
        }
        if (h==0) {
            if (east && v>=472 && v<=475) return Cell.AIR;
            if (v==471 && east) return Cell.HAZARD;
            if (v<471 && (u==-9 || u==-6)) return Cell.GUIDE;
            return Cell.DECK;
        }
        if (u<=-15 || u>=-5 || v==492 || (v==468 && h>=-122)) {
            boolean strip=(v%8==0 && Math.floorMod(h,8)==3);
            return strip ? Cell.LIGHT : Cell.FRAME;
        }
        if (landing) {
            int landingHeight=v<472 ? 0 : 16;
            int rise=Math.floorMod(h-landingHeight,32);
            if (rise==0) return u==-10 ? Cell.LIGHT : Cell.DECK;
            if (rise==31) return Cell.FRAME;
            return Cell.AIR;
        }
        if (u==-10) {
            if (v%4==0 && Math.floorMod(h,4)==2) return Cell.LIGHT;
            return Math.floorMod(h,16)==0 ? Cell.GUIDE : Cell.RIB;
        }
        int drop=east ? v-472 : 16+(487-v);
        int delta=Math.floorMod(-h-1-drop,32);
        if (delta==0) return east ? Cell.STAIR_NORTH : Cell.STAIR_SOUTH;
        if (delta==1 || h==-128) return Cell.FRAME;
        return Cell.AIR;
    }

    private static Cell kiosk(int u,int h,int v,Point point) {
        if (point.at(u,h,v)) return Cell.TERMINAL;
        int offset=Math.abs(u-point.x());
        if (h==0) return offset<=1 ? Cell.HAZARD : Cell.DECK;
        if (v==point.z()+1) return h<=3 ? Cell.FRAME : Cell.LIGHT;
        if (v!=point.z()) return Cell.AIR;
        if (h==3) return Cell.LIGHT;
        if (h==4 || offset==1) return Cell.RIB;
        return Cell.AIR;
    }

    /** Street markings point away from the southern tower door on the surface
     * and back to the tower below. Stripes sit flush with the walking surface. */
    private static Cell southAccess(int u,int h,int v) {
        if (h>=0 && h<=4) {
            if (Math.abs(u-TERMINAL_A.x())<=1 && Math.abs(v-TERMINAL_A.z())<=1)
                return kiosk(u,h,v,TERMINAL_A);
            if (Math.abs(u-TERMINAL_B.x())<=1 && Math.abs(v-TERMINAL_B.z())<=1)
                return kiosk(u,h,v,TERMINAL_B);
        }
        if (u>=-16 && u<=-4 && v>=468 && v<=492 && h>=-128 && h<=2)
            return stairwell(u,h,v);
        if (u>=4 && u<=16 && v>=468 && v<=492 && h>=-128 && h<=4)
            return liftWell(u,h,v);
        if (h==0 || h==-128) {
            if (h==0 && u>=-9 && u<=-4 && v==466+Math.abs(u+7)) return Cell.GUIDE;
            if (h==-128 && u>=-9 && u<=3 && v==468+Math.abs(u+2)) return Cell.GUIDE;
            int lane=Math.abs(u);
            if (lane<=2 && v%16==8+(h==0?-lane:lane)) return lane==0 ? Cell.LIGHT : Cell.GUIDE;
            if (lane==3) return v%8<2 ? Cell.LIGHT : Cell.GUIDE;
        }
        return null;
    }

    private static Cell liftWell(int u,int h,int v) {
        if (LIFT_TOP.at(u,h,v) || LIFT_BOTTOM.at(u,h,v)) return Cell.LIFT;
        if (RELAY.at(u,h,v)) return Cell.RELAY;
        int d=Math.abs(v-LIFT_CENTER.z());
        boolean edge=u==7 || u==15 || d==4;
        boolean shaft=u>=7 && u<=15 && d<=4;
        if (h==0 || h==-128) {
            if (h==0 && shaft && !edge) return Cell.AIR;
            if (shaft && edge) return d<=1 ? Cell.HAZARD : Cell.RIB;
            if (u==6 && d<=1) return d==0 ? Cell.GUIDE : Cell.LIGHT;
            if (u==5 && (v==476 || v==480)) return Cell.HAZARD;
            return Cell.DECK;
        }
        // Keep the entire lower gallery open. The relay has its own amber
        // housing just north of the lift controls, reachable from the road.
        if (h<=-117) {
            if (v==476 && u==6 && h<=-124) return h==-125 ? Cell.LIGHT : Cell.PANEL;
            if (v==476 && u==5 && h==-125) return Cell.HAZARD;
            return Cell.AIR;
        }
        if (shaft) {
            if (!edge || u==7 && d<=1 && h>0) return Cell.AIR;
            if (d==4 && (u==7 || u==15)) return h%8==0 || h==3 ? Cell.LIGHT : Cell.FRAME;
            return h%8==0 ? Cell.GUIDE : Cell.GLASS;
        }
        if (h>0 || h<=-96) return Cell.AIR;
        return Cell.FRAME;
    }

    private static int radius(int h) {
        return RADIUS - 8 * Math.clamp(Math.floorDiv(h-1,128),0,17);
    }

    private static Cell foundation(int a,int b,int r,int h) {
        if (h < -192) return null;
        int lane=Math.min(a,b);
        // Four branch galleries pass beneath the streets to the outer service wells.
        // Open the roofs of the side wells without cutting the road's centre.
        if (Math.abs(r-480)<=12 && lane>=4 && lane<=16 && h>-128) {
            if (h>=-95 && (Math.abs(r-480)==12 || lane==4 || lane==16))
                return h==0 ? Cell.HAZARD : Cell.FRAME;
            return Cell.AIR;
        }
        if (r<=504 && lane<=18 && h>=-130 && h<=-94) {
            if (lane==15 && h==-128) return Cell.GUIDE;
            if (h<=-128 || h>=-95 || lane>=17 || r>=503)
                return h==-96 && lane==17 ? Cell.LIGHT : Cell.FRAME;
            return Cell.AIR;
        }
        if (h==0) {
            if (lane==16 || lane==18) return Cell.HAZARD;
            if (lane==14 && (r&15)<4) return Cell.LIGHT;
            if (r>=TERRACE-3) return Cell.FRAME;
            return lane<16 || (r%96)<4 ? Cell.DECK : Cell.PANEL;
        }
        if (h>=-5 || (r>=TERRACE-6 && (a+b)%24<8)) return Cell.FRAME;
        return Cell.ROCK;
    }

    private static Cell tower(int a,int b,int r,int h) {
        int wall=radius(h), lane=Math.min(a,b), level=Math.floorMod(h,64);
        if (r>wall) return Cell.AIR;
        if (h<=-DEPTH+4) return Cell.FRAME;
        // The tall inner shaft lines up with the roof opening. The four service
        // shafts bypass deck partitions even through the narrow highest stage.
        if (r<=32) return Cell.AIR;
        int service=Math.max(Math.abs(a-80),Math.abs(b-80));
        if (service<=12) return Cell.AIR;
        if (level==0 || level>=61) {
            if (level==0 && (r<=34 || service<=14)) return Cell.HAZARD;
            if (level==0 && lane==16) return Cell.GUIDE;
            if (level==0 && lane==14 && r%16<4) return Cell.LIGHT;
            return level==0 ? Cell.DECK : Cell.FRAME;
        }
        // Every deck has four axial gates and an uninterrupted route to the core.
        if (lane<=18 && level<=32) return Cell.AIR;
        if (r>=wall-6) {
            if (lane<=20 && level<=34) return Cell.HAZARD;
            if (level<6 || level>54 || lane%48<5) return Cell.FRAME;
            if (lane%48==6 && level%8<6) return Cell.LIGHT;
            if (level>=16 && level<=31) return Cell.GLASS;
            return (level/8+lane/12)%2==0 ? Cell.SHELL : Cell.PANEL;
        }
        if (r<=36) {
            if (lane<=18) return Cell.AIR;
            return level%16<2 ? Cell.LIGHT : Cell.RIB;
        }
        if (service<=15) {
            if (level<24 && (Math.abs(a-80)<8 || Math.abs(b-80)<8)) return Cell.AIR;
            return level%16<2 ? Cell.GUIDE : Cell.RIB;
        }
        // Diagonal trusses connect successive floors. A second, annular route
        // is always open between the service shafts and the perimeter.
        if (Math.abs(a-b)<5 && r>=wall-48 && r<wall-12)
            return Math.abs(wall-r-16-Math.abs(level-32))<=5 ? Cell.FRAME : Cell.AIR;
        if (r==128 && lane>=24 && lane<=48) {
            if (level==2) return Cell.POWER;
            if (level==3) return Cell.INDICATOR;
            if (level==1 || level==4) return Cell.RIB;
        }
        if (level==1 && r==125 && lane==24) return h<0 ? Cell.SERVICE : Cell.WORKBENCH;
        return Cell.AIR;
    }

    private static Cell city(int u,int v,int r,int h) {
        if (h>240 || r>TERRACE-8) return Cell.AIR;
        int a=Math.abs(u), b=Math.abs(v), lane=Math.min(a,b);
        if (lane<=24) {
            // Gate pylons and the paired markers over each underground service well.
            if (lane>=18 && Math.abs(r-480)<=4 && h<=48)
                return h>=44 ? Cell.LIGHT : Cell.FRAME;
            return Cell.AIR;
        }
        int i=Math.floorDiv(u+48,96), j=Math.floorDiv(v+48,96);
        int middle=octagon(Math.abs(i)*96,Math.abs(j)*96);
        if (i==0 || j==0 || middle<356 || middle>552) return Cell.AIR;
        int dx=Math.abs(u-i*96), dz=Math.abs(v-j*96);
        int edge=Math.max(dx,dz), side=Math.min(dx,dz);
        int kind=Math.floorMod(7*i+13*j,4);
        int roof=kind==0 ? 48 : 64+32*Math.floorMod(17*i+31*j,6);
        if (edge>32 || h>roof+16) return Cell.AIR;
        if (h>roof) {
            if (edge==24 && h<=roof+2) return Cell.RIB;
            if (edge<=3 && kind!=0) return h>=roof+13 ? Cell.LIGHT : Cell.COOLANT;
            return Cell.AIR;
        }
        if (h==roof) return edge<=4 ? Cell.LIGHT : Cell.DECK;
        if (side<=10 && h<=20) return Cell.AIR;
        if (edge>=29) {
            if (side>=26 || h%32<4) return Cell.FRAME;
            if (side==24) return kind==1 ? Cell.GUIDE : Cell.LIGHT;
            if (h%32>=12 && h%32<=22) return Cell.GLASS;
            return kind==2 ? Cell.RIB : Cell.SHELL;
        }
        if (kind!=0 && h%32==0 && edge>8) return Cell.DECK;
        if (edge>=19 && edge<=22 && side>=18) {
            if (kind==1) return h%32==3 ? Cell.INDICATOR : Cell.POWER;
            if (kind==2) return h%16<2 ? Cell.RIB : Cell.COOLANT;
            if (kind==3 && h%32<=12) return Cell.PANEL;
        }
        if (edge==15 && side==12 && h%32==1) return kind==2 ? Cell.SERVICE : Cell.WORKBENCH;
        return Cell.AIR;
    }

    private static Cell crown(int a,int b,int r,int h) {
        int lane=Math.min(a,b);
        int wall=148-16*((h-1)/64);
        if (r>wall || r<=32) return Cell.AIR;
        if (h<=8 || h%64==0) return h%64==0 ? Cell.DECK : Cell.FRAME;
        if (lane<=16 && h%64<=32) return Cell.AIR;
        if (r>wall-8) return h%64<12 ? Cell.LIGHT : Cell.SHELL;
        if (r<=38) return h%16<4 ? Cell.LIGHT : Cell.COOLANT;
        if (lane>=20 && lane<=28) return Cell.RIB;
        return Cell.AIR;
    }
}
