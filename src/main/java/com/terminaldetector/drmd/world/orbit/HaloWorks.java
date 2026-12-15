package com.terminaldetector.drmd.world.orbit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Architecture in local deck coordinates, shared by SURFACE and the orbital mesh.
 * Each box is inclusive. The last part wins at an intersection. A sparse index
 * limits worldgen to the parts touching one 16³ cell, even in the shipyard.
 */
public final class HaloWorks {
    public static final int WALK = 128;
    public enum Skin {
        FRAME, PLATE, COPPER, TEAL, AMBER, ICE, LIGHT, WINDOW, RADIATOR, WALKWAY,
        FABRICATION, GARDEN, ARCHIVE, POWER
    }
    public record Part(int x0,int h0,int z0,int x1,int h1,int z1,Skin skin) {
        boolean contains(int x,int h,int z) {
            return x>=x0 && x<=x1 && h>=h0 && h<=h1 && z>=z0 && z<=z1;
        }
    }

    private static final HaloWorks[] SITES = new HaloWorks[EarthHalo.SECTORS];
    static {
        for (int i=0; i<SITES.length; i++) SITES[i]=new HaloWorks(i);
    }

    private final List<Part> parts;
    private final Part[][] cells = new Part[24*24*16][];
    // Include a 4x8x4 interpolation margin around each physical part, even
    // when it protrudes past the 192-block station footprint.
    private final boolean[] reserved = new boolean[26*26*18];
    private static int reserveCell(int x,int h,int z) {
        return (((x+208)>>4)*26 + ((z+208)>>4))*18 + ((h+16)>>4);
    }
    static boolean reserve(int sector,int x,int h,int z) {
        return Math.abs(x)<208 && Math.abs(z)<208 && h>=-16 && h<272
                && SITES[sector].reserved[reserveCell(x,h,z)];
    }

    private static int cell(int x,int h,int z) {
        return (((x+192)>>4)*24 + ((z+192)>>4))*16 + (h>>4);
    }

    private HaloWorks(int sector) {
        List<Part> design = new ArrayList<>();
        if (sector==0) citadel(design);
        else {
            if (sector==2) shipyard(design);
            if (sector==3) power(design);
            rupture(design,sector);
        }
        parts=List.copyOf(design);
        for (Part b : parts) {
            for (int x=(b.x0-4)&~15; x<=b.x1+4; x+=16) for (int z=(b.z0-4)&~15; z<=b.z1+4; z+=16)
                for (int h=(b.h0-8)&~15; h<=b.h1+8; h+=16) reserved[reserveCell(x,h,z)]=true;
            for (int x=b.x0&~15; x<=b.x1; x+=16) for (int z=b.z0&~15; z<=b.z1; z+=16)
                for (int h=b.h0&~15; h<=b.h1; h+=16) {
                    int i=cell(x,h,z);
                    Part[] old=cells[i];
                    Part[] next=old==null ? new Part[1] : Arrays.copyOf(old,old.length+1);
                    next[next.length-1]=b;
                    cells[i]=next;
                }
        }
    }

    public static List<Part> parts(int sector) { return SITES[sector].parts; }

    static Part at(int sector,int x,int h,int z) {
        if (h<=0 || h>=256 || Math.abs(x)>=192 || Math.abs(z)>=192) return null;
        Part[] cell=SITES[sector].cells[cell(x,h,z)];
        if (cell!=null) for(int i=cell.length-1;i>=0;--i)
            if (cell[i].contains(x,h,z)) return cell[i];
        return null;
    }

    // Local U points outward from the spindle. The four wings open directly onto its lift deck.
    private static void arm(List<Part> out,int side,int u0,int h0,int v0,int u1,int h1,int v1,Skin skin) {
        int lo=side<2 ? u0 : -u1, hi=side<2 ? u1 : -u0;
        out.add((side&1)==0 ? new Part(lo,h0,v0,hi,h1,v1,skin) : new Part(v0,h0,lo,v1,h1,hi,skin));
    }

    private static void citadel(List<Part> p) {
        Skin[] labs={Skin.FABRICATION,Skin.GARDEN,Skin.ARCHIVE,Skin.POWER};
        int[] roofs={157,149,171,161};
        for (int side=0;side<4;side++) {
            int cap=roofs[side];
            // The shorter west tower leaves the core's existing line of sight unobstructed.
            if (side==2) {
                for(int v=-24;v<=24;v+=48) arm(p,side,109,81,v-4,139,124,v+4,Skin.FRAME);
            } else arm(p,side,109,113,-15,139,124,15,Skin.FRAME);
            arm(p,side,98,125,-22,150,127,22,Skin.TEAL);
            arm(p,side,29,WALK,-7,91,WALK+12,7,Skin.WALKWAY);
            arm(p,side,92,WALK,-28,156,cap,28,labs[side]);
            arm(p,side,94,cap+1,-26,154,cap+3,26,Skin.COPPER);
            arm(p,side,99,cap+4,-20,149,cap+8,20,Skin.FRAME);
            for(int sign=-1;sign<=1;sign+=2) {
                int edge=sign*99;
                for(int j=0;j<3;j++) {
                    int u=97+23*j;
                    arm(p,side,u,126,edge-1,u+6,cap+4,edge+1,Skin.PLATE);
                    arm(p,side,u+1,cap-4,edge-1,u+5,cap-3,edge+1,Skin.LIGHT);
                }
                int v=sign*13;
                int mast=cap+12+side*4+(sign>0 ? 6:0);
                arm(p,side,114,cap+9,v-2,134,mast,v+2,side==1?Skin.WINDOW:Skin.RADIATOR);
                arm(p,side,122,mast+1,v-1,126,mast+2,v+1,Skin.LIGHT);
            }
        }
        CitadelOptics.appendTo(p);
    }

    /** Open-ended drydock with two travelling gantries, overhead cranes and lit guide rails. */
    private static void shipyard(List<Part> p) {
        for (int sign=-1; sign<=1; sign+=2) {
            int x=sign*134;
            p.add(new Part(x-18,1,-120,x+18,9,120,Skin.FRAME));
            p.add(new Part(x-18,10,-120,x+18,11,120,Skin.COPPER));
            int line=x-sign*15;
            p.add(new Part(line,12,-120,line+2,12,120,Skin.LIGHT));
            for(int z=-84;z<=84;z+=42) {
                p.add(new Part(x-12,12,z-7,x+12,21,z+7,Skin.TEAL));
                p.add(new Part(Math.min(x,sign*99),21,z-3,Math.max(x,sign*99),26,z+3,Skin.PLATE));
            }
        }
        for (int z : new int[]{-84,42}) {
            int top=z<0?126:92;
            for(int sign=-1;sign<=1;sign+=2) {
                int x=sign*134;
                if (z>0 && sign<0) {
                    // The fore crane has lost its entire left carriage. Exposed
                    // spars and the displaced cap trace the path of the break.
                    p.add(new Part(x-11,22,z-10,x+11,54,z+10,Skin.FRAME));
                    for(int i=0;i<4;i++) {
                        int a=x-10+6*i;
                        p.add(new Part(a,55,z-7,a+2,73-4*i,z-4,Skin.COPPER));
                        p.add(new Part(x-34+5*i,84-6*i,z+17,x-30+5*i,94-6*i,z+27,Skin.AMBER));
                    }
                    p.add(new Part(x-42,83,z+15,x-35,97,z+29,Skin.PLATE));
                    continue;
                }
                p.add(new Part(x-11,22,z-10,x+11,top,z+10,Skin.FRAME));
                p.add(new Part(x-12,top-26,z-11,x+12,top-17,z+11,Skin.AMBER));
                p.add(new Part(x-8,top+1,z-7,x+8,top+18,z+7,Skin.PLATE));
                p.add(new Part(x-4,top+19,z-4,x+4,top+20,z+4,Skin.LIGHT));
            }
            int cart=z<0?-38:99;
            p.add(new Part(z>0?-19:-158,top-13,z-7,158,top,z+7,Skin.AMBER));
            if (z>0) {
                p.add(new Part(-39,top-11,z-3,-20,top-8,z+3,Skin.FRAME));
                p.add(new Part(-31,top-3,z-4,-20,top-2,z-3,Skin.COPPER));
            }
            p.add(new Part(cart-12,top-18,z-10,cart+12,top+4,z+10,Skin.TEAL));
            for(int dx=-6;dx<=6;dx+=12) p.add(new Part(cart+dx,top-53,z-1,cart+dx+1,top-19,z+1,Skin.FRAME));
            p.add(new Part(cart-8,top-57,z-2,cart+9,top-54,z+2,Skin.AMBER));
        }
    }

    /** Paired heat exchangers and copper buses shelter a narrow glowing well. */
    private static void power(List<Part> p) {
        // Ruptured substation behind the relay, away from its central well.
        p.add(new Part(-33,1,-178,33,24,-102,Skin.FRAME));
        p.add(new Part(-19,25,-165,19,87,-115,Skin.WINDOW));
        for(int i=0;i<3;i++) {
            int h=26+i*24;
            p.add(new Part(-25,h,-171,25,h+5,-109,Skin.COPPER));
            p.add(new Part(-21,h+6,-167,21,h+7,-113,i==1?Skin.LIGHT:Skin.ICE));
        }
        p.add(new Part(-15,106,-175,32,112,-119,Skin.PLATE));
        for(int sign=-1;sign<=1;sign+=2) {
            int x=sign*136;
            for (int z=-72;z<=72;z+=24) {
                int top=109-Math.abs(z);
                if (sign>0 && (z==-24 || z==0)) {
                    // Two torn exchangers have left a breach into the hot well.
                    p.add(new Part(x-33,1,z-5,x+33,16,z+5,Skin.RADIATOR));
                    for(int k=0;k<4;k++) {
                        int a=x-31+16*k;
                        p.add(new Part(a,17,z-1,a+5,24+(k*7)%16,z+1,Skin.COPPER));
                        int y=top+21-9*k;
                        p.add(new Part(a,y,z+3,a+15,y+13,z+10,Skin.RADIATOR));
                    }
                    continue;
                }
                p.add(new Part(x-33,1,z-5,x+33,top,z+5,Skin.RADIATOR));
                p.add(new Part(x-33,top+1,z-5,x+33,top+3,z+5,Skin.TEAL));
            }
            p.add(new Part(x-3,16,-146,x+3,23,105,Skin.COPPER));
            p.add(new Part(Math.min(sign*30,x),15,-145,Math.max(sign*30,x),24,-135,Skin.AMBER));
        }
    }

    public static boolean ruined(int sector) { return sector>0 && sector<EarthHalo.SECTORS; }

    /** Three different failures. The split spire leans east, the gallery was
     * sheared close to the ground, and the relay has lost its north towers. */
    public static int towerTop(int sector,int sx,int sz) {
        return switch(sector) {
            case 1 -> sx<0 ? (sz<0?43:72) : (sz<0?186:149);
            case 2 -> sz<0 ? (sx<0?94:61) : (sx<0?28:42);
            case 3 -> sz<0 ? 19 : (sx<0?173:123);
            default -> 0;
        };
    }
    public static int coreTop(int sector,int x,int z) {
        return switch(sector) {
            case 1 -> 117+(3*x-z)/4;
            case 2 -> 46+(x+z)/5;
            case 3 -> 106+z/2;
            default -> 0;
        };
    }

    private static void rupture(List<Part> p,int sector) {
        // Detached stepped beams and shattered face plates, grouped along
        // the same failure line as the standing ruins. No item or tick cost.
        for (int j=0;j<3;j++) {
            int start=sector==1 ? -123 : -57+j*43;
            int z=sector==1 ? 12+j*41 : -113+j*6;
            int h=(sector==2?35:91)+j*21;
            for (int k=0;k<5;k++) {
                int x=start+k*6, y=h+(sector==2?3:-4)*k;
                p.add(new Part(x,y,z,x+5,y+6,z+6,Skin.FRAME));
                if (k!=2) p.add(new Part(x,y+7,z-6,x+5,y+8,z+9,k==4?Skin.COPPER:Skin.TEAL));
                if (k==0) p.add(new Part(x,y+2,z-2,x+1,y+4,z-1,Skin.ICE));
            }
            p.add(new Part(start+4,h+17,z+14,start+10,h+21,z+19,Skin.PLATE));
        }
    }
}
