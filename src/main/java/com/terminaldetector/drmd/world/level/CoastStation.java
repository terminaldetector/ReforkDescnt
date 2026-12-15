package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * The north bay is a guaranteed feature of PlanetCoast on every scaled seed.
 * The array faces open water, with its southern ramp on the landing headland.
 * The generator, retrofit command and distant renderer use the same datum.
 */
public final class CoastStation {
    public static final BlockPos CENTER = new BlockPos(128,74,-88);
    public static final int WINGS = 3, RADIUS = 32, FOCUS = 26;
    private static final BlockPos[] DISH = {
            CENTER.add(-96,47,-8), CENTER.add(0,54,-26), CENTER.add(96,47,-8)
    };
    private static final Vec3d[] NORMAL = {
            new Vec3d(-.36,.72,-.59).normalize(), new Vec3d(0,.86,-.51).normalize(),
            new Vec3d(.36,.72,-.59).normalize()
    };
    private static final Vec3d[] RIGHT = new Vec3d[WINGS], UP = new Vec3d[WINGS];
    static {
        for (int i=0; i<WINGS; i++) {
            var n = NORMAL[i];
            RIGHT[i] = new Vec3d(-n.z,0,n.x).normalize();
            UP[i] = RIGHT[i].crossProduct(n);
        }
    }

    private CoastStation() {}

    public static BlockPos dish(int i) { return DISH[i]; }
    public static BlockPos core(int i) {
        return new BlockPos(DISH[i].getX(),CENTER.getY()+2,DISH[i].getZ()+10);
    }
    public static Vec3d normal(int i) { return NORMAL[i]; }
    public static double sag(double r) { return r*r / (4*FOCUS); }

    /** Same conservative test covers a 16³ retrofit cube, a 4×8×4
     * interpolation halo, and the extra boundary of the material pass. */
    private static boolean volume(int x, int y, int z, int horizontal, int vertical) {
        if (x < -144-horizontal || x > 144+horizontal || y < -42-vertical || y > 90+vertical
                || z < -64-horizontal || z > 64+horizontal) return false;
        if (y <= 3+vertical) {
            if (z <= 40+horizontal && z >= -44-horizontal && Math.abs(x)<=140+horizontal) return true;
            if (z > 40-horizontal && Math.abs(x)<=10+horizontal) return true;
        }
        if (y < 1-vertical) return false;
        if (y <= 32+vertical && Math.abs(x) <= 26+horizontal && Math.abs(z-24)<=12+horizontal) return true;
        int i = wing(x);
        return Math.abs(x-(i-1)*96) <= 40+horizontal && Math.abs(z+(i==1?26:8)) <= 40+horizontal;
    }

    private static int wing(int x) { return x < -48 ? 0 : x > 48 ? 2 : 1; }

    public static boolean intersects(int minX, int minY, int minZ) {
        return volume(minX-CENTER.getX()+8,minY-CENTER.getY()+8,minZ-CENTER.getZ()+8,8,8);
    }

    // Apply to SURFACE only when a corresponding cell is reserved in NOISE.
    // At sea level the lower pilings must not fill the surrounding water with stone.
    static boolean reserve(int x, int y, int z) {
        return y >= 24 && y <= 172 && volume(x-CENTER.getX(),y-CENTER.getY(),z-CENTER.getZ(),4,8);
    }

    static boolean candidate(int x, int y, int z) {
        return y >= 16 && y <= 180 && volume(x-CENTER.getX(),y-CENTER.getY(),z-CENTER.getZ(),8,16);
    }

    public static BlockState sample(int x, int y, int z) {
        return local(x-CENTER.getX(),y-CENTER.getY(),z-CENTER.getZ());
    }

    /** Null means no structure here, including the water between the piles. */
    public static BlockState local(int dx, int h, int dz) {
        if (!volume(dx,h,dz,0,0)) return null;
        // Return flights join the glazed bridge to both ground entrances.
        // Each upper floor leaves head clearance above its own staircase.
        int wing = Math.abs(dx);
        if (wing>=10 && wing<=12 && dz>=18 && dz<=24) {
            if (h == dz-17) return Blocks.POLISHED_ANDESITE_STAIRS.getDefaultState()
                    .with(Properties.HORIZONTAL_FACING,Direction.SOUTH);
            if (h == 7 && dz>=21) return null;
        }
        if (wing>=16 && wing<=18 && dz>=19 && dz<=24) {
            if (h == 32-dz) return Blocks.POLISHED_ANDESITE_STAIRS.getDefaultState()
                    .with(Properties.HORIZONTAL_FACING,Direction.NORTH);
            if (h == 13 && dz<=22) return null;
        }
        var block = material(dx,h,dz);
        return block == null ? null : block.getDefaultState();
    }

    private static Block material(int x, int h, int z) {
        if (x == 0 && z == 0 && h == 1) return Blocks.LODESTONE;
        if (h <= 3) {
            var berth = berth(x,h,z);
            if (berth != null || h <= 0) return berth;
        }
        if (Math.abs(x) <= 26 && z >= 12 && z <= 36 && h <= 32) return control(x,h,z-24);
        int i = wing(x);
        var dish = DISH[i];
        int dx = x-dish.getX()+CENTER.getX(), dz = z-dish.getZ()+CENTER.getZ();
        int dy = h-dish.getY()+CENTER.getY();
        if (dy >= -32 && dy <= 36 && Math.abs(dx) <= 36 && Math.abs(dz) <= 36) {
            var shell = reflector(i,dx,dy,dz);
            if (shell != null) return shell;
        }
        return cradle(dx,h,dz,dy);
    }

    private static Block berth(int x, int h, int z) {
        int a = Math.abs(x);
        // A shallow service ramp leads down to shore. The central landing
        // remains flat through z=52, providing a clear spot for arrivals.
        if (z > 40) {
            if (a > 9) return null;
            int top = -Math.max(0,z-52);
            if (h == top) return a == 9 ? Blocks.SEA_LANTERN : a == 7 ? Blocks.YELLOW_CONCRETE : Blocks.SMOOTH_STONE;
            if (h == top-1 || h < top && h >= -28 && a == 8 && (z & 7)==0)
                return Blocks.POLISHED_BLACKSTONE_BRICKS;
            return null;
        }
        if (a > 140 || z < -44) return null;
        // Two open-water slipways between the three pedestal decks.
        if (a > 32 && a < 64 && z < -16 || a > 40 && a < 72 && z > 24) return null;
        if (h > 0) {
            if ((a == 139 || z == -43) && (h == 2 || (x+z & 7)==0))
                return h == 2 && ((x+z)&15)==0 ? Blocks.SEA_LANTERN : Blocks.WAXED_CUT_COPPER;
            return null;
        }
        if (h == 0) {
            if (a == 137 || z == -41 || z == 37 || z == 8 || z == 3) return Blocks.YELLOW_CONCRETE;
            if (((x|z) & 15)==0) return Blocks.SEA_LANTERN;
            if (z > 3 && z < 8 || a == 32 || a == 64) return Blocks.DARK_PRISMARINE;
            return (a & 15)==0 || (z & 15)==0 ? Blocks.IRON_BLOCK : Blocks.POLISHED_ANDESITE;
        }
        int lx = Math.floorMod(x+12,24)-12, lz = Math.floorMod(z+12,24)-12;
        if (Math.abs(lx)<=1 && Math.abs(lz)<=1)
            return h < -9 ? Blocks.DEEPSLATE_BRICKS : Blocks.WAXED_CUT_COPPER;
        if (h >= -3 && ((x & 15) == 0 || (z & 15) == 0)) return Blocks.POLISHED_BLACKSTONE_BRICKS;
        if (h >= -11 && (lx == 0 && Math.abs(lz)==h+11 || lz == 0 && Math.abs(lx)==h+11))
            return Blocks.IRON_BLOCK;
        return null;
    }

    /** Glazed operations bridge on two service wings separated by a public passage. */
    private static Block control(int x, int h, int z) {
        int a=Math.abs(x), b=Math.abs(z);
        if (h <= 12 && a < 7) return null;
        if (h >= 26) {
            if (a==21 && b==7) return h==32 ? Blocks.SHROOMLIGHT : Blocks.WAXED_CUT_COPPER;
            return null;
        }
        if (h==25 || h==13) return a>=25 || b>=11 ? Blocks.ORANGE_CONCRETE : Blocks.POLISHED_BLACKSTONE_BRICKS;
        if (h==7 && a>=7) return Blocks.SMOOTH_STONE;
        if (a==26 || b==12 || h<13 && a==7) {
            if (b==12 && h<=4 && Math.abs(a-15)<=2) return null;
            if (a==7 && h<=4 && b<=2) return null;
            if (a>=25 || (x & 7)==0 || (h % 6)==1) return Blocks.LIGHT_GRAY_CONCRETE;
            return h>=16 || h%6>=3 ? Blocks.CYAN_STAINED_GLASS : Blocks.DARK_PRISMARINE;
        }
        if (a==24 && b==10) return Blocks.IRON_BLOCK;
        if ((h==6 || h==12 || h==24) && b==8 && (a & 7)==0) return Blocks.SEA_LANTERN;
        return null;
    }

    /** Fork arms, service void, annular yaw bearing and local pilot console. */
    private static Block cradle(int x,int h,int z,int dy) {
        int a=Math.abs(x), b=Math.abs(z);
        int r=Math.max(Math.max(a,b),(5*(a+b)+6)/7);
        if (r > 17 || dy>0) return null;
        if (h<=10) {
            if (z==10 && x==0) {
                if (h==1) return Blocks.IRON_BLOCK;
                if (h==2) return ModWorldBlocks.LOCATOR_CORE;
            }
            if (h>=9) return r>=15 ? Blocks.ORANGE_CONCRETE : Blocks.POLISHED_BLACKSTONE_BRICKS;
            if (a<=3 && b>=11 && h<=5) return null;
            if (r>=15) return h==6 ? Blocks.CYAN_STAINED_GLASS : Blocks.LIGHT_GRAY_CONCRETE;
            if (a==10 && b<=3) return Blocks.IRON_BLOCK;
            return null;
        }
        if (h<=13 && r<=14) return h==12 ? Blocks.WAXED_CUT_COPPER : Blocks.DEEPSLATE_TILES;
        if (dy >= -4 && b<=3 && a<=11) return dy==-2 ? Blocks.ORANGE_CONCRETE : Blocks.IRON_BLOCK;
        if (Math.abs(a-9)<=2 && b<=3) return b==3 ? Blocks.LIGHT_GRAY_CONCRETE : Blocks.POLISHED_BLACKSTONE_BRICKS;
        if (a<=9 && b<=1 && Math.abs(((h-13)&15)-8)==a) return Blocks.IRON_BLOCK;
        return null;
    }

    /** Orthonormal dish-local coordinates. The four spars end at the focus
     * of the same z=r²/(4f) surface used by the orbital silhouette. */
    private static Block reflector(int i, int x, int y, int z) {
        var axis = NORMAL[i];
        var right = RIGHT[i];
        var up = UP[i];
        double p = x*axis.x + y*axis.y + z*axis.z;
        double u = Math.abs(x*right.x + z*right.z);
        double v = Math.abs(x*up.x + y*up.y + z*up.z);
        double r2 = u*u + v*v;
        if (r2 > (RADIUS+1)*(RADIUS+1)) return null;
        if (x==0 && y==0 && z==0) return Blocks.SEA_LANTERN;
        if (r2<=4 && p>=FOCUS-2 && p<=FOCUS+2)
            return x==Math.round(axis.x*FOCUS) && y==Math.round(axis.y*FOCUS) && z==Math.round(axis.z*FOCUS)
                    ? ModWorldBlocks.LOCATOR_RESONATOR : Blocks.ORANGE_CONCRETE;
        if (p>5 && p<FOCUS && Math.min(u,v)<.95
                && Math.abs(Math.max(u,v)-28*(FOCUS-p)/(FOCUS-sag(28)))<1.3) return Blocks.IRON_BLOCK;
        double delta = p-r2/(4*FOCUS);
        if (delta < -5 || delta > 1.1) return null;
        double r = Math.sqrt(r2);
        if (r>=31 && delta>=-2.7)
            return Math.min(u,v)<1.3 ? Blocks.SEA_LANTERN : Math.abs(u-v)<3 ? Blocks.ORANGE_CONCRETE : Blocks.DARK_PRISMARINE;
        if (Math.abs(delta)<=.83) {
            if (r<3) return ModWorldBlocks.LOCATOR_PANEL;
            if (Math.abs(r-19.5)<.55 || Math.abs(r-28)<.55) return Blocks.LIGHT_GRAY_CONCRETE;
            return Blocks.SMOOTH_QUARTZ;
        }
        if (delta < 0 && (Math.min(u,v)<1.2 || Math.abs(u-v)<1.5 || Math.abs(r-18)<1 || Math.abs(r-29)<1))
            return delta < -3 ? Blocks.WAXED_CUT_COPPER : Blocks.POLISHED_BLACKSTONE_BRICKS;
        return null;
    }
}
