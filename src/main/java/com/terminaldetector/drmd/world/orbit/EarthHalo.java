package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.world.level.PlanetScale;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;
import net.minecraft.state.property.Properties;

/**
 * Equatorial orbital construction. The same world coordinates drive BCC's
 * NOISE lattice, SURFACE refinement, distant geometry and pilot waypoints.
 * Sampling neither enumerates the belt nor consults other cubes.
 */
public final class EarthHalo {
    public static final int WIDTH = 1000, SECTORS = 6;
    private static final int HALF = WIDTH / 2;
    private static final double STEP = Math.PI / 3;
    private static final double S = Math.sqrt(3) / 2;
    private static final double[] X = {1, .5, -.5, -1, -.5, .5};
    private static final double[] Z = {0, S, S, 0, -S, -S};
    private static final double MAIN_COS = Math.cos(halfArc(0)), LINK_COS = Math.cos(halfArc(1));

    private EarthHalo() {}
    public static int radius(PlanetScale scale) { return scale.earthRadius() + 4096; }
    public static int deckY(PlanetScale scale) { return scale.earthCenterY(); }
    public static double halfArc(int sector) { return Math.toRadians((sector & 1) == 0 ? 25 : 16); }
    public static int sector(double angle) { return Math.floorMod((int)Math.floor(angle / STEP + .5), SECTORS); }
    public static int centerX(PlanetScale scale, int sector) { return (int)Math.round(radius(scale) * X[sector]); }
    public static int centerZ(PlanetScale scale, int sector) { return (int)Math.round(radius(scale) * Z[sector]); }

    /** Equivalent to sector(atan2(z,x)) without trigonometry on each block. */
    private static int wedge(int x, int z) {
        if (3L*z*z < (long)x*x) return x >= 0 ? 0 : 3;
        return z > 0 ? (x > 0 ? 1 : 2) : (x < 0 ? 4 : 5);
    }

    private static boolean annulus(PlanetScale scale, int x, int z, int margin) {
        long r2 = (long)x*x + (long)z*z;
        long a = radius(scale) - HALF - margin, b = radius(scale) + HALF + margin;
        return r2 >= a*a && r2 < b*b;
    }

    /** Include the outer interpolation fringe so it gets refined back to vacuum. */
    public static boolean candidate(PlanetScale scale, int x, int y, int z) {
        int h = y - deckY(scale);
        return h >= -96 && h <= 272 && annulus(scale,x,z,16);
    }

    /** Reserve one extra lattice step on each side. Tall volumes only at the six hubs. */
    public static boolean reserve(PlanetScale scale, int x, int y, int z) {
        int h = y - deckY(scale);
        if (h < -88 || h > 264 || !annulus(scale,x,z,8)) return false;
        if (h >= -20 && h <= 24) return true;
        int s = wedge(x,z);
        int dx = Math.abs(x-centerX(scale,s)), dz = Math.abs(z-centerZ(scale,s));
        if (s == 0) {
            if (citadelEnvelope(dx,h,dz)) return true;
        } else if (h <= 200 && h >= -48 && dx <= 132 && dz <= 132) return true;
        // Each wreck fits the middle 37 cells of its 64-block tile. Even the
        // expanded interpolation footprint cannot reach the adjacent tile.
        int key = wreckKey(x,z);
        return (key & 3) == 0 && Math.abs(h - wreckHeight(key)) <= 16;
    }

    /** Keep a full interpolation cell around every HaloCitadel feature.
     * Outside the deck band, reserving the whole 401×401 column makes BCC
     * fill mostly empty cubes with stone only to carve it all back to air. */
    private static boolean citadelEnvelope(int dx, int h, int dz) {
        int u = Math.max(dx,dz), v = Math.min(dx,dz);
        if (h < 0) return u <= 31 || h >= -60 && u <= 72 && v <= 11; // keel and vanes
        if (CitadelPier.reserve(u,h,v)) return true;
        if (u <= 50) return true; // central tower, observation deck and antenna
        if (h > 120) return false;
        if (u <= 70 && v <= 15) return true; // reactor bus
        if (Math.abs(u-124) <= 30 && v <= 30) return true; // four docks
        if (h > 84) return false;
        // Concourses, their diagonal struts and the wider radial galleries.
        return u <= 164 || u <= 184 && v <= 15;
    }

    private static boolean arc(int s, int x, int z, double radius) {
        return x*X[s] + z*Z[s] >= radius * ((s & 1) == 0 ? MAIN_COS : LINK_COS);
    }

    private static int mix(int x, int z, int salt) {
        int v = x * 0x5bd1e995 + z * 0x9e3779b9 + salt * 0x45d9f3b;
        v ^= v >>> 16;
        v *= 0x7feb352d;
        return v ^ (v >>> 15);
    }

    private static boolean intact(int s, int radial, int along) {
        int r = Math.abs(radial);
        if (r <= 36 || r >= HALF - 12) return true;
        // Broad cross-braces survive the torn-out bays of the three links.
        if ((along & 127) < 12 || (radial & 63) < 6) return true;
        int damage = mix(radial >> 6, along >> 7, s) & 15;
        return damage >= ((s & 1) == 0 ? 2 : 10);
    }

    public static boolean deck(PlanetScale scale, int x, int z) {
        if (!annulus(scale,x,z,0)) return false;
        int s = wedge(x,z);
        if (Math.abs(x-centerX(scale,s)) <= 192 && Math.abs(z-centerZ(scale,s)) <= 192) return true;
        double r = Math.sqrt((double)x*x + (double)z*z);
        return arc(s,x,z,r) && intact(s,(int)r-radius(scale),(int)Math.floor(z*X[s] - x*Z[s]));
    }

    /** Called only inside candidate(). AIR removes the NOISE reservation. */
    public static BlockState sample(PlanetScale scale, int x, int y, int z) {
        int h = y - deckY(scale), s = wedge(x,z);
        int dx = x-centerX(scale,s), dz = z-centerZ(scale,s);
        int distance = Math.max(Math.abs(dx),Math.abs(dz));
        if (s==0 && distance>=CitadelPier.START && distance<=CitadelPier.END) {
            var pier=CitadelPier.sample(distance,h,Math.min(Math.abs(dx),Math.abs(dz)));
            if (pier!=CitadelPier.Part.OPEN) return HaloCitadel.pier(pier);
        }
        if (distance <= 192) {
            if (s == 0 && h >= -80 && h <= 255) {
                var active = HaloCitadel.sample(dx,h,dz);
                if (active != null) return active;
            } else if (s != 0 && distance <= 124 && h > 0 && h <= 188) {
                return ruins(dx,h,dz,s).getDefaultState();
            }
            if (s != 0 && h < -12 && h >= -40 && distance < 53) {
                int r = octagon(Math.abs(dx), Math.abs(dz));
                if (r < 40 + h/2 && (r > 36 + h/2 || Math.min(Math.abs(dx),Math.abs(dz)) < 2))
                    return (h == -40 ? Blocks.SEA_LANTERN : Blocks.DARK_PRISMARINE).getDefaultState();
            }
            if (h <= 0 && h >= -12) {
                if (distance >= 80 && serviceNode(x,h,z)) return serviceBlock(h);
                return (h == 0 ? (distance % 32 == 0 ? Blocks.WAXED_CUT_COPPER : Blocks.SMOOTH_STONE)
                        : Blocks.DEEPSLATE_TILES).getDefaultState();
            }
            return Blocks.AIR.getDefaultState();
        }
        if (h < -56 || h > 56 || !annulus(scale,x,z,0)) return Blocks.AIR.getDefaultState();
        double r = Math.sqrt((double)x*x + (double)z*z);
        int u = (int)r-radius(scale), v = (int)Math.floor(z*X[s]-x*Z[s]);
        if (!arc(s,x,z,r) || !intact(s,u,v)) return wreck(x,h,z).getDefaultState();
        if (serviceNode(x,h,z)) return serviceBlock(h);
        return structure(u,h,v).getDefaultState();
    }

    // Powered service lights are ordinary breakable world machinery. They
    // also give support searches a nearby live circuit at each deck skin.
    private static boolean serviceNode(int x, int h, int z) {
        return (h == -1 || h == -2 || h == -11 || h == -12) && ((x | z) & 15) == 0;
    }

    private static BlockState serviceBlock(int h) {
        return h == -1 || h == -11 ? Blocks.REDSTONE_BLOCK.getDefaultState()
                : Blocks.REDSTONE_LAMP.getDefaultState().with(Properties.LIT,true);
    }

    private static Block structure(int u, int h, int v) {
        int r = Math.abs(u), bay = v & 63, panel = u & 63;
        boolean rim = r >= HALF-12, spine = r <= 36;
        if (h > 0) {
            if (rim && h <= 16 && (h >= 14 || bay < 5))
                return h == 16 && bay < 3 ? Blocks.SEA_LANTERN : Blocks.OXIDIZED_COPPER;
            if (r >= 33 && spine && h <= 6 && (h == 6 || bay < 4))
                return h == 6 ? Blocks.CYAN_STAINED_GLASS : Blocks.IRON_BLOCK;
            return Blocks.AIR;
        }
        if (h < -12) return Blocks.AIR;
        if (h == 0) {
            if (bay < 3 && panel < 3) return Blocks.SEA_LANTERN;
            if (rim || r == 32 || r == 31) return Blocks.YELLOW_CONCRETE;
            if (spine) return r < 3 && (v & 15) >= 6 ? Blocks.SEA_LANTERN : Blocks.DARK_PRISMARINE;
            if (bay <= 4 || panel <= 3) return Blocks.IRON_BLOCK;
            return ((u ^ v) & 32) == 0 ? Blocks.POLISHED_ANDESITE : Blocks.WAXED_CUT_COPPER;
        }
        if (h == -1 || h == -12) return Blocks.DEEPSLATE_TILES;
        if (rim || r == 36 || panel < 3 && bay < 4) return Blocks.POLISHED_BLACKSTONE_BRICKS;
        if (panel < 3 && Math.abs((bay & 15) + h) <= 2) return Blocks.IRON_BLOCK;
        if (h == -2 && bay < 2 && (u & 15) < 2) return Blocks.SEA_LANTERN;
        return Blocks.AIR;
    }

    private static int octagon(int x, int z) {
        return Math.max(Math.max(x,z), (x+z)*5/7);
    }

    /** Five breached citadels with open decks, internal shafts, galleries and tilted fracture lines. */
    private static Block ruins(int x, int h, int z, int sector) {
        int a = Math.abs(x), b = Math.abs(z);
        int r = octagon(a,b), post = octagon(Math.abs(a-74),Math.abs(b-74));
        int floor = h & 15;
        if (post <= 18) {
            int top = 188 - (mix(Integer.signum(x),Integer.signum(z),sector)&63) - ((x+z+sector)&7);
            if (h > top || h > 62 && (mix(x>>3,z>>3,(h>>4)+sector)&7) == 0) return Blocks.AIR;
            if (post >= 16 || floor < 2 && post > 5)
                return floor == 13 ? Blocks.SEA_LANTERN : floor < 2 ? Blocks.IRON_BLOCK : Blocks.DARK_PRISMARINE;
        }
        if (r > 53) {
            if (Math.abs(a-b) < 7 && a <= 74 && (h == 32 || h == 64 || h == 96))
                return Blocks.IRON_BLOCK;
            return Blocks.AIR;
        }
        int cut = 135 + (x*2-z)/8 - (mix(x>>3,z>>3,sector)&15);
        if (h > cut || h > 22 && (mix(x>>3,z>>3,(h>>4)+sector)&15) < 3) return Blocks.AIR;
        if (floor < 2 && r >= 9) return Blocks.DEEPSLATE_TILES;
        if (r > 49) {
            if (Math.min(a,b) < 6 && floor <= 10) return Blocks.AIR;
            if (floor == 14) return Blocks.OXIDIZED_COPPER;
            if ((Math.min(a,b) & 15) >= 3 && floor > 4 && floor < 13)
                return Blocks.CYAN_STAINED_GLASS;
            return Blocks.PRISMARINE_BRICKS;
        }
        if (r == 10 && Math.min(a,b) >= 3) return floor == 3 ? Blocks.SEA_LANTERN : Blocks.IRON_BLOCK;
        return Blocks.AIR;
    }

    /** Fragment coordinates shared across cube boundaries. One sparse cracked
     * girder or plate per selected 64² patch, no generated entities or timers. */
    private static int wreckKey(int x, int z) { return mix(x >> 6,z >> 6,17); }
    private static int wreckHeight(int key) { return ((key >>> 6) & 63)-32; }
    private static Block wreck(int x, int h, int z) {
        int key = wreckKey(x,z);
        if ((key & 3) != 0) return Blocks.AIR;
        int u = (x & 63)-32, v = (z & 63)-32;
        if ((key & 4) != 0) { int tmp=u; u=v; v=tmp; }
        int height = wreckHeight(key);
        int delta = h-height-((key & 8) == 0 ? u : -u)/3;
        if (Math.abs(u)>11+((key>>>12)&7) || Math.abs(v)>3+((key>>>16)&7)) return Blocks.AIR;
        if (Math.abs(v)<=1 && Math.abs(delta)<=2)
            return u == 0 && delta == 2 ? Blocks.SEA_LANTERN : Blocks.IRON_BLOCK;
        if (delta == 0 && ((u+v+key)&7) != 0) return Blocks.OXIDIZED_COPPER;
        return Blocks.AIR;
    }

    public static int locate(ServerCommandSource source) {
        var scale = PlanetScale.of(source.getWorld());
        if (scale == null) {
            source.sendError(Text.literal("Кольцо доступно в масштабных профилях Континуума"));
            return 0;
        }
        for (int i=0; i<SECTORS; i++) {
            String site = i == 0 ? "Действующая станция" : "Руины цитадели";
            String kind = (i & 1) == 0 ? "основной" : "промежуточный";
            String label = site + " · " + kind + " сектор " + (i+1) + " · подход XYZ "
                    + centerX(scale,i) + " " + (deckY(scale)+12) + " " + (centerZ(scale,i)+184);
            source.sendFeedback(() -> Text.literal(label), false);
        }
        return SECTORS;
    }
}
