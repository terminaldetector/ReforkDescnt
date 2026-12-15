package com.terminaldetector.drmd.world.level;

import static com.terminaldetector.drmd.world.level.TechCity.Cell.*;

/**
 * The Meridian district. Pure world-space sampling for both BCC and remote terrain.
 * A 32-block grid aligns the service galleries with the streets and the skywalks.
 * Local height zero is the top block of the street, not the player's feet.
 */
public final class TechCity {
    public static final int CENTER_X = 896, CENTER_Z = 320, RADIUS = 144, DECK_Y = 88, HEIGHT = 144;
    public static final int SEWER = -16;
    private static final int STREET_EDGE = 136, BASE = -56;
    private TechCity() {}

    public enum Cell {
        AIR, STONE, DECK, ROAD, ARMOUR, METAL, COPPER, TEAL, STRIPE, GLASS, SMOKE, RED,
        COOL, WARM, VIOLET, WATER, NORTH_STEP, SOUTH_STEP, LADDER, BENCH, SMITH,
        BEARING, DRIVE, SLIDE, MOTOR
    }

    // BCC interpolates density over a 4x8x4 lattice. Reserve an extra corner
    // on each face. The material rule removes interpolation stone outside it.
    static boolean reserve(int x,int y,int z) {
        return x >= CENTER_X-RADIUS-4 && x <= CENTER_X+RADIUS+4
                && z >= CENTER_Z-RADIUS-4 && z <= CENTER_Z+RADIUS+4
                && y >= DECK_Y+BASE-8 && y <= DECK_Y+HEIGHT+8;
    }

    static boolean candidate(int x,int y,int z) {
        return x >= CENTER_X-RADIUS-8 && x <= CENTER_X+RADIUS+8
                && z >= CENTER_Z-RADIUS-8 && z <= CENTER_Z+RADIUS+8
                && y >= DECK_Y+BASE-16 && y <= DECK_Y+HEIGHT+16;
    }

    /** Null delegates to the ordinary island, air and water profile. */
    public static Cell cell(int worldX,int worldY,int worldZ) {
        if (!candidate(worldX,worldY,worldZ)) return null;
        int x=worldX-CENTER_X, h=worldY-DECK_Y, z=worldZ-CENTER_Z;
        int a=Math.abs(x), b=Math.abs(z), r=Math.max(a,b);
        if (r>RADIUS || h<BASE) return null;
        if (h>HEIGHT) return AIR;
        if (r>STREET_EDGE) {
            int lip=(STREET_EDGE-r)*4;
            if (h>lip) return AIR;
            if (h==lip) return ((a+b)&7)==0 ? WARM : COPPER;
            return h<lip-4 ? STONE : ARMOUR;
        }
        // Signed offsets from the centre of each parcel, including negative coordinates.
        int u=(x&31)-16, v=(z&31)-16;
        int dx=16-Math.abs(u), dz=16-Math.abs(v);
        if (h<=0) return street(z,h,a,b,dx,dz);
        if (r<=57) return pyramid(x,h,a,b,r);

        // Four wide elevated crossings link perimeter towers to the terraced inner hall.
        if (r<=128 && Math.abs(Math.min(a,b)-16)<=3 && h>=23 && h<=26
                && (r<64 || Math.max(Math.abs(u),Math.abs(v))>11)) {
            int edge=Math.abs(Math.min(a,b)-16);
            if (h==23) return edge==3 ? TEAL : METAL;
            if (h==24) return edge==3 && r%5==0 ? COOL : DECK;
            if (edge==3 && h==25 && Math.min(dx,dz)<5) return GLASS;
        }
        if (r<64 || r>=128) return AIR;
        return tower(x>>5,z>>5,u,h,v);
    }

    private static Cell street(int z,int h,int a,int b,int dx,int dz) {
        if (h < SEWER-3) return STONE;
        int side=Math.min(dx,dz);
        // Two south/north mirror flights. The upper landing is flush with the avenue.
        if (a<=3 && b>=76 && b<=94 && h>=SEWER) {
            int surface=Math.max(SEWER,Math.min(0,b-94));
            if (h>surface) return AIR;
            if (h==surface && b>=79) return b==94 ? STRIPE : z>0 ? SOUTH_STEP : NORTH_STEP;
            return h==surface && a==3 ? WARM : METAL;
        }
        if (h==0) {
            // Four 6DoF maintenance apertures and a central open lift well.
            if (Math.max(a,b)<=4 || Math.abs(a-96)<=2 && Math.abs(b-64)<=2) return AIR;
            if (Math.max(a,b)==5 || Math.abs(a-96)<=3 && Math.abs(b-64)<=3) return WARM;
            if (side>4) return DECK;
            if (side==4) return ((a+b)&3)==0 ? COOL : TEAL;
            if (side==0 && ((a+b)&7)<4) return STRIPE;
            return ROAD;
        }
        if (Math.max(a,b)<=4 || Math.abs(a-96)<=2 && Math.abs(b-64)<=2) {
            if (h>SEWER) return AIR;
        }
        if (h>=SEWER && h<=-8 && side<=5) {
            if (h==SEWER) {
                if (side==0) return WATER;
                return side==1 ? TEAL : ROAD;
            }
            if (side==5) return h==-11 && ((a+b)&7)==0 ? WARM : ARMOUR;
            if (h==-8) return side==3 ? COPPER : METAL;
            if (h==-9 && side==4) return ((a+b)&7)==0 ? COOL : TEAL;
            return AIR;
        }
        return h==-1 ? ARMOUR : STONE;
    }

    private static Cell pyramid(int x,int h,int a,int b,int r) {
        // The stepped skin projects four blocks beyond the storey above.
        // A common atrium passes through all floors into the drain hub.
        if (h>96) {
            if (h==97 && r<=9) return r==9 ? COOL : METAL;
            if (r==0) return h%5==0 || h==HEIGHT ? WARM : COPPER;
            if (r==6 && Math.min(a,b)==0 && h<=125) return h%6<2 ? VIOLET : METAL;
            if ((h==112 || h==124) && r<=6 && Math.min(a,b)==0) return COOL;
            return AIR;
        }
        int level=(h-1)/8, phase=h&7, width=55-4*level;
        if (r>width) {
            // Bridge approaches must reach the recessed third terrace.
            if (h==23 || h==24) {
                int edge=Math.abs(Math.min(a,b)-16);
                if (edge<=3) return h==23 ? METAL : edge==3 ? COOL : DECK;
            }
            return AIR;
        }
        if (r<=4) return AIR;
        if (r==5 && Math.min(a,b)>=4) return phase==0 ? COOL : TEAL;
        if (phase==0) {
            if (r==width) return ((r+a+b)&3)==0 ? COOL : TEAL;
            if (r==5) return VIOLET;
            return r>width-4 ? COPPER : DECK;
        }
        // The skywalk arrives above the 24-block floor.
        int lane=Math.min(a,b);
        if ((h<=6 && lane<=5) || (h>=25 && h<=30 && Math.abs(lane-16)<=3)) return AIR;
        if (r==width) {
            if (a==b || lane==4) return phase==4 ? WARM : METAL;
            if (phase==7) return (lane&7)<5 ? COOL : TEAL;
            if (phase>=3 && phase<=5) return lane%6==0 ? ARMOUR : GLASS;
            return phase==1 ? COPPER : ARMOUR;
        }
        if (h==1 && b==11) {
            if (x==7) return BENCH;
            if (x==-7) return SMITH;
        }
        if (lane==8 && r==width-6) return phase==2 ? WARM : ARMOUR;
        return AIR;
    }

    private static Cell tower(int gx,int gz,int u,int h,int v) {
        int a=Math.abs(u), b=Math.abs(v), r=Math.max(a,b);
        if (r>11 || a+b>19) return AIR;
        int seed=(gx*119 ^ gz*197 ^ gx*gz*71) & 255;
        int roof=40+8*(seed%9);
        boolean workshop=gz==2 && (gx==0 || gx==-1);
        if (workshop) roof=48;
        Cell lamp=switch(seed%3) {case 0 -> WARM; case 1 -> COOL; default -> VIOLET;};
        if (h>roof) {
            if (workshop) {
                if (u==5 && v==0 && h<=roof+2)
                    return gx==0 ? (h==roof+1 ? DRIVE : BEARING) : (h==roof+1 ? MOTOR : SLIDE);
                if (u==-6 && h==roof+1) return v==0 ? BENCH : v==2 ? SMITH : AIR;
                return AIR;
            }
            if (r==6 && h<=roof+3) return h==roof+3 ? TEAL : ARMOUR;
            if (a==6 && b==6 && h==roof+4) return lamp;
            if (u==6 && v==-6 && h<=roof+12) return h==roof+12 ? WARM : COPPER;
            return AIR;
        }
        int phase=h&7;
        if (u==0 && v==-8) return LADDER;
        if (u==0 && v==-9) return METAL;
        if (phase==0) {
            if (workshop && h==roof && (r==9 || r==3)) return (a+b)%4==0 ? WARM : STRIPE;
            if (r==11 || a+b==19) return h==roof && (a+b)%4==0 ? lamp : ARMOUR;
            if (h==roof && r<3) return GLASS;
            return DECK;
        }
        if ((h<=5 || h>=25 && h<=29) && Math.min(a,b)<=2 && r>=10) return AIR;
        if (a==8 && b==8) return COPPER;
        if (r==11 || a+b==19) {
            int side=Math.min(a,b);
            if (a+b==19) return phase==6 ? lamp : METAL;
            if (phase==1 || phase==7) return ARMOUR;
            if (side==7 && (seed%2==0 || u>0)) return phase<=4 ? lamp : RED;
            if (side%4==0) return TEAL;
            if (phase==3 && ((u+v+gx*3+gz*5+(h>>3)*7)&7)<2) return lamp;
            return seed%2==0 ? GLASS : SMOKE;
        }
        return AIR;
    }
}
