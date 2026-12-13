package com.terminaldetector.drmd.world.subspace;

import java.util.ArrayList;
import java.util.List;

/**
 * Portal-local block plan. +Z runs from the return aperture into the vault.
 * New routes have a few isolated landmarks. Legacy shells keep their exact
 * placement order for worlds saved during construction or resurfacing.
 */
public final class SubspaceLayout {
    public enum Kind { FRAME, DARK, GLASS, VIOLET, CYAN, LIGHT, GOLD, ENERGY, CACHE, VAULT,
        MIRROR_EAST, MIRROR_WEST, MIRROR_NORTH;
        public boolean mirror() {return this==MIRROR_EAST || this==MIRROR_WEST || this==MIRROR_NORTH;}
    }
    public record Cell(int x,int y,int z,Kind kind) {}

    public static final int BOSS_X=0, BOSS_Y=1, BOSS_Z=36;
    public static final int ENERGY_X=-12, ENERGY_Y=6, ENERGY_Z=17;
    public static final int CACHE_X=12, CACHE_Y=-5, CACHE_Z=17;
    public static final int VAULT_X=0, VAULT_Y=1, VAULT_Z=46;
    private static final int X=18, MIN_Y=-12, MAX_Y=14, MIN_Z=-3, MAX_Z=48;
    private static final int WIDTH=2*X+1, HEIGHT=MAX_Y-MIN_Y+1;
    private static final List<Cell> CELLS=voidPlan();
    private static final class Legacy {
        private static final List<Cell> CELLS=new SubspaceLayout().build();
    }
    private final Kind[] grid=new Kind[WIDTH*HEIGHT*(MAX_Z-MIN_Z+1)];

    private SubspaceLayout() {}
    public static List<Cell> cells() { return CELLS; }

    static List<Cell> legacyCells() { return Legacy.CELLS; }

    /** Keep both approach lanes, the axis through the boss and the return gate open. */
    private static List<Cell> voidPlan() {
        var plan=new ArrayList<Cell>();
        for (int side : new int[]{-1,1}) {
            int x=side<0?ENERGY_X:CACHE_X, y=side<0?ENERGY_Y:CACHE_Y;
            var colour=side<0?Kind.CYAN:Kind.VIOLET;
            // Half hoops on the outer face of the equipment. The inner side stays open.
            for (int k=-2;k<=2;k++) {
                plan.add(new Cell(x,y-1,17+k,k==0?Kind.LIGHT:colour));
                plan.add(new Cell(x+side,y+3,17+k,k==0?Kind.LIGHT:colour));
            }
            for (int end:new int[]{-2,2}) for (int h=-1;h<=2;h++)
                plan.add(new Cell(x+side,y+h,17+end,h==1?Kind.LIGHT:colour));
            plan.add(new Cell(x,y,17,side<0?Kind.ENERGY:Kind.CACHE));
        }
        // An open U of three real 5x5 mirror walls. No collision-free pretend boundaries.
        for (int h=-2;h<=2;h++) for (int i=-2;i<=2;i++) {
            plan.add(new Cell(7,h,28+i,Kind.MIRROR_EAST));
            plan.add(new Cell(13,h,28+i,Kind.MIRROR_WEST));
            plan.add(new Cell(10+i,h,31,Kind.MIRROR_NORTH));
        }
        // The vault is readable from the entire central flight lane.
        for (int u=-3;u<=3;u++) for (int v=-3;v<=3;v++)
            if (Math.max(Math.abs(u),Math.abs(v))==3)
                plan.add(new Cell(u,VAULT_Y+v,VAULT_Z,u==0 || v==0?Kind.LIGHT:Kind.GOLD));
        for(int h=1;h<=2;h++)plan.add(new Cell(0,VAULT_Y-h,VAULT_Z,Kind.FRAME));
        plan.add(new Cell(VAULT_X,VAULT_Y,VAULT_Z,Kind.VAULT));
        return List.copyOf(plan);
    }

    /** A stored variant keeps both real aperture locations stable across reloads.
     * The near gate is on the opposite side of the flight lane from its station.
     * The far end stands clear of the mirrors and the boss spawn. */
    static final int VARIANTS=64;
    public record Anchor(int x,int y,int z) {}
    static Anchor shortcutEnd(int variant,boolean far) {
        if(variant<0 || variant>=VARIANTS)throw new IllegalArgumentException("shortcut");
        int sign=(variant & 1)==0?-1:1;
        if(far)return new Anchor(-10+(variant>>3 & 1)*3,(variant & 16)==0?-5:7,26+(variant>>5)*3);
        return new Anchor(sign*((variant & 2)==0?8:12),sign*5,(variant & 4)==0?8:11);
    }

    /** Relative coordinates use the same half-open block volume as the server collision box. */
    public static boolean contains(double x,double y,double z) {
        return x>=-X && x<X+1 && y>=MIN_Y && y<MAX_Y+1 && z>=MIN_Z && z<MAX_Z+1;
    }

    private static int index(int x,int y,int z) {
        return x+X+WIDTH*((y-MIN_Y)+HEIGHT*(z-MIN_Z));
    }

    private void set(int x,int y,int z,Kind kind) {
        if (Math.abs(x)>X || y<MIN_Y || y>MAX_Y || z<MIN_Z || z>MAX_Z)
            throw new IllegalStateException("Subspace geometry outside reserved volume");
        grid[index(x,y,z)]=kind;
    }

    private List<Cell> build() {
        var air=new boolean[grid.length];
        for (int z=MIN_Z;z<=MAX_Z;z++)
            for (int y=MIN_Y;y<=MAX_Y;y++)
                for (int x=-X;x<=X;x++)
                    air[index(x,y,z)]=inside(x,y,z);
        // Bridge bevels at edges and corners too: a face-only skin would
        // leave individual blocks touching diagonally with no physical bond.
        for (int z=MIN_Z;z<=MAX_Z;z++)
            for (int y=MIN_Y;y<=MAX_Y;y++)
                for (int x=-X;x<=X;x++)
                    if (!air[index(x,y,z)] && bordersAir(air,x,y,z)) set(x,y,z,skin(x,y,z));
        // The rear plate has a window onto the portal's negative side.
        for (int x=-7;x<=7;x++) for (int y=-7;y<=7;y++) {
            int edge=Math.max(Math.abs(x),Math.abs(y));
            if (edge>=5 && Math.abs(x)+Math.abs(y)<=10)
                set(x,y,MIN_Z,edge==5 ? Kind.CYAN : Kind.FRAME);
        }
        for (int side:new int[]{-1,1}) {
            alcove(side);
            panel(side,0,0,9);
            for (int dy:new int[]{-5,5}) for (int dz:new int[]{-5,5})
                set(13*side,BOSS_Y+dy,BOSS_Z+dz,Kind.FRAME);
            for (int t=-5;t<=5;t++) {
                set(12*side,BOSS_Y+t,BOSS_Z-5,Kind.FRAME);
                set(12*side,BOSS_Y+t,BOSS_Z+5,Kind.FRAME);
                set(12*side,BOSS_Y-5,BOSS_Z+t,Kind.FRAME);
                set(12*side,BOSS_Y+5,BOSS_Z+t,Kind.FRAME);
            }
        }
        shrine();
        set(ENERGY_X,ENERGY_Y,ENERGY_Z,Kind.ENERGY);
        set(CACHE_X,CACHE_Y,CACHE_Z,Kind.CACHE);
        set(VAULT_X,VAULT_Y,VAULT_Z,Kind.VAULT);

        // A single final write per coordinate, with supports before interactables.
        var out=new ArrayList<Cell>();
        for (int y=MIN_Y;y<=MAX_Y;y++)
            for (int z=MIN_Z;z<=MAX_Z;z++)
                for (int x=-X;x<=X;x++) {
                    var kind=grid[index(x,y,z)];
                    if (kind!=null) out.add(new Cell(x,y,z,kind));
                }
        if (out.size()>12_000) throw new IllegalStateException("Subspace placement budget exceeded");
        return List.copyOf(out);
    }

    private static boolean bordersAir(boolean[] air,int x,int y,int z) {
        for(int k=Math.max(MIN_Z,z-1); k<=Math.min(MAX_Z,z+1); k++)
            for(int j=Math.max(MIN_Y,y-1); j<=Math.min(MAX_Y,y+1); j++)
                for(int i=Math.max(-X,x-1); i<=Math.min(X,x+1); i++)
                    if (air[index(i,j,k)]) return true;
        return false;
    }

    private static boolean prism(double x,double y,double radius) {
        x=Math.abs(x); y=Math.abs(y);
        return Math.max(x,y)<=radius && x+y<=1.5*radius;
    }

    private static boolean inside(int x,int y,int z) {
        if (z<=5 && prism(x,y,z==1 || z==5 ? 5 : 6)) return true;
        if (z>=2 && z<=28) {
            double split=Math.clamp((z-2)/11.0,0,1);
            double bend=Math.min(split,1-Math.max(0,z-21)/12.0);
            // Faceted chambers widen around supplies. Double bevels between
            // them act as sight breaks when looking down the return path.
            double width=switch (Math.abs(z-17)) {
                case 0,1,2 -> 5.5;
                case 3,4 -> 4.5;
                case 6,9 -> 3.75;
                default -> 4.25;
            };
            if (prism(x+7*bend,y-6*bend,width) || prism(x-7*bend,y+5*bend,width)) return true;
        }
        if (z<25) return false;
        int depth=Math.abs(z-BOSS_Z);
        double width=Math.abs(x)*.75, rise=Math.abs(y-BOSS_Y);
        return depth<=11 && Math.max(width,rise)<=10
                && width+rise<=15 && width+depth<=16 && rise+depth<=16
                && width+rise+depth<=20;
    }

    private static Kind skin(int x,int y,int z) {
        int a=Math.abs(x), b=Math.abs(y);
        if (z<=5) {
            if (z==1 || z==5) return (a==0 || b==0) ? Kind.LIGHT : Kind.FRAME;
            return a==b || Math.min(a,b)==1 ? Kind.CYAN : Kind.DARK;
        }
        if (z<26) {
            var signal=x<0 || (x==0 && y>0) ? Kind.CYAN : Kind.VIOLET;
            int local=Math.abs(z-17);
            if (local==6 || local==9) return (a+b)%4==0 ? Kind.LIGHT : signal;
            if (local==5 || local==8) return Kind.FRAME;
            if (local<=2 && (a==7 || b==6)) return Kind.LIGHT;
            if ((a+2*b+z)%7==0) return Kind.GLASS;
            return (a+b)%3==0 ? signal : Kind.DARK;
        }
        int dy=Math.abs(y-BOSS_Y), dz=Math.abs(z-BOSS_Z);
        int orbit=Math.max(a,Math.max(dy,dz));
        int axis=Math.min(a,Math.min(dy,dz));
        if (axis==0 && (orbit%3==0 || a==dy || dy==dz)) return Kind.LIGHT;
        if (axis==1) return y>BOSS_Y ? Kind.CYAN : Kind.VIOLET;
        if (a%5==0 || dy%5==0 || dz%5==0) return Kind.FRAME;
        return orbit%4==0 ? Kind.GLASS : Kind.DARK;
    }

    /** Port-side charge cradle and starboard salvage bay. Preserve lid clearance. */
    private void alcove(int side) {
        int y=side<0 ? ENERGY_Y : CACHE_Y;
        var stripe=side<0 ? Kind.CYAN : Kind.VIOLET;
        for (int u=10;u<=13;u++) for (int v=-2;v<=2;v++) {
            set(u*side,y-1,17+v,Math.abs(v)==2 ? stripe : Kind.FRAME);
            if (u==13) for (int h=0;h<=3;h++)
                set(u*side,y+h,17+v,h==3 || v==0 ? Kind.LIGHT : Kind.DARK);
            if (u>=11 && Math.abs(v)==2)
                for (int h=0;h<=3;h++) set(u*side,y+h,17+v,h==2 ? Kind.LIGHT : stripe);
        }
    }

    /** Two mirrored Sierpinski recesses. The missing centre of each tile
     * is inset into the physical wall, with a deeper light well at its axis. */
    private void panel(int side,int u,int v,int size) {
        if (size==1) {
            set(12*side,BOSS_Y+u,BOSS_Z+v,(u+v)%2==0 ? Kind.FRAME : side<0?Kind.CYAN:Kind.VIOLET);
            return;
        }
        int third=size/3;
        for (int i=-1;i<=1;i++) for (int j=-1;j<=1;j++) {
            if (i!=0 || j!=0) panel(side,u+i*third,v+j*third,third);
            else for (int du=-third/2;du<=third/2;du++) for (int dv=-third/2;dv<=third/2;dv++) {
                set(13*side,BOSS_Y+u+du,BOSS_Z+v+dv,Kind.GLASS);
                set(14*side,BOSS_Y+u+du,BOSS_Z+v+dv,Kind.LIGHT);
            }
        }
    }

    private void shrine() {
        for (int u=-5;u<=5;u++) for (int h=-5;h<=5;h++) {
            int diamond=Math.abs(u)+Math.abs(h);
            if (diamond==5) set(u,BOSS_Y+h,45,h==0 || u==0 ? Kind.LIGHT : Kind.GOLD);
            if (diamond==4 || diamond==5) set(u,BOSS_Y+h,46,Kind.FRAME);
            if (diamond<=4) set(u,BOSS_Y+h,47,diamond==2 ? Kind.LIGHT : Kind.DARK);
        }
        for (int z=44;z<=47;z++) for (int x=-2;x<=2;x++)
            set(x,-1,z,Math.abs(x)==2 ? Kind.GOLD : Kind.FRAME);
        set(0,0,VAULT_Z,Kind.GOLD);
    }
}
