package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.WorldGenerationProfile;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.state.property.Properties;
import net.minecraft.world.World;

/**
 * Equatorial orbital construction. The same world coordinates drive BCC's
 * NOISE lattice, SURFACE refinement, distant geometry and pilot waypoints.
 * Sampling neither enumerates the belt nor consults other cubes.
 */
public final class EarthHalo {
    public static final int WIDTH = 1000, SECTORS = 4;
    // The two original Continuum presets have a flat crust down to -16384.
    // Keep their terrain, sea and lunar datum. Only the belt moves into free space.
    public static final int LEGACY_DECK_Y = 4_160;
    public static final PlanetScale LEGACY_SCALE = PlanetScale.REALISM;
    private static final int HALF = WIDTH / 2;
    private static final double STEP = Math.PI * 2 / SECTORS;
    private static final int[] X = {1,0,-1,0};
    private static final int[] Z = {0,1,0,-1};
    private static final double HALF_ARC = Math.toRadians(39), ARC_COS = Math.cos(HALF_ARC);

    private EarthHalo() {}

    private static boolean legacy(World world) {
        if (world == null || !World.OVERWORLD.equals(world.getRegistryKey())) return false;
        var type = world.getDimensionEntry();
        return type.matchesKey(WorldGenerationProfile.Preset.UNGRAVITY_CONTINUUM.dimensionType())
                || type.matchesKey(WorldGenerationProfile.Preset.UNGRAVITY_CUBIC_MOON.dimensionType());
    }

    /** Radius profile of the belt only. Other planetary systems still use PlanetScale.of. */
    public static PlanetScale scaleOf(World world) {
        var scale = PlanetScale.of(world);
        return scale == null && legacy(world) ? LEGACY_SCALE : scale;
    }

    public static int deckY(World world) {
        if (legacy(world)) return LEGACY_DECK_Y;
        var scale = PlanetScale.of(world);
        if (scale == null) throw new IllegalArgumentException("World has no Halo");
        return deckY(scale);
    }

    /** The prototype and scaled layouts share an exact integer grid, including
     * the 4x8x4 lattice and the sector index. Only the axial origin changes. */
    private static int legacyY(int worldY) {
        return worldY - LEGACY_DECK_Y + deckY(LEGACY_SCALE);
    }

    public static boolean legacyReserve(int x, int y, int z) {
        return reserve(LEGACY_SCALE, x, legacyY(y), z);
    }

    public static BlockState legacyMaterial(int x, int y, int z) {
        int mapped = legacyY(y);
        return candidate(LEGACY_SCALE, x, mapped, z) ? sample(LEGACY_SCALE, x, mapped, z) : null;
    }

    public static boolean candidate(World world, int x, int y, int z) {
        var scale = PlanetScale.of(world);
        if (scale != null) return candidate(scale, x, y, z);
        return legacy(world) && candidate(LEGACY_SCALE, x, legacyY(y), z);
    }

    public static int radius(PlanetScale scale) { return scale.earthRadius() + 4096; }
    public static int deckY(PlanetScale scale) { return scale.earthCenterY(); }
    public static double halfArc(int sector) { return HALF_ARC; }
    public static int sector(double angle) { return Math.floorMod((int)Math.floor(angle / STEP + .5), SECTORS); }
    public static int centerX(PlanetScale scale, int sector) { return radius(scale) * X[sector]; }
    public static int centerZ(PlanetScale scale, int sector) { return radius(scale) * Z[sector]; }

    /** The four stations retain an exact rectilinear grid. Local +X is global
     * +Y, local up points inwards, local +Z follows the next arc. */
    public static BlockPos worldPos(PlanetScale scale,int sector,int dx,int h,int dz) {
        return worldPos(scale,deckY(scale),sector,dx,h,dz);
    }

    public static BlockPos worldPos(World world,int sector,int dx,int h,int dz) {
        if (legacy(world)) return worldPos(LEGACY_SCALE,LEGACY_DECK_Y,sector,dx,h,dz);
        var scale = PlanetScale.of(world);
        if (scale == null) throw new IllegalArgumentException("World has no Halo");
        return worldPos(scale,sector,dx,h,dz);
    }

    static BlockPos worldPos(PlanetScale scale,int deckY,int sector,int dx,int h,int dz) {
        int radial=radius(scale)-h;
        return new BlockPos(X[sector]*radial-Z[sector]*dz,deckY+dx,
                Z[sector]*radial+X[sector]*dz);
    }

    /** Clear approach on the axial apron, including after a ruined tower breaks apart. */
    public static BlockPos approach(PlanetScale scale, int sector) {
        return worldPos(scale,sector,0,12,184);
    }

    public static BlockPos approach(World world, int sector) {
        return worldPos(world,sector,0,12,184);
    }

    public static BlockPos destination(World world, int sector) {
        return sector == 0 ? worldPos(world,0,0,CitadelPier.DECK+5,CitadelPier.BERTH)
                : approach(world,sector);
    }

    /** Equivalent to sector(atan2(z,x)) without trigonometry on each block. */
    private static int wedge(int x, int z) {
        if (x>z && x>=-z) return 0;
        if (z>=x && z>-x) return 1;
        return x<z && x<=-z ? 2 : 3;
    }

    private static int outward(int s,int x,int z) { return X[s]*x+Z[s]*z; }
    private static int tangent(int s,int x,int z) { return X[s]*z-Z[s]*x; }
    private static double range(int x,int z) { return Math.sqrt((double)x*x+(double)z*z); }

    /** Radial bounds include the full interpolation fringe. Only the four
     * short, flat station footprints extend far above the curved deck. */
    public static boolean candidate(PlanetScale scale,int x,int y,int z) {
        int u=y-deckY(scale);
        if (u < -HALF-16 || u >= HALF+16) return false;
        int r=radius(scale);
        long rr=(long)x*x+(long)z*z;
        if (rr>=(long)(r-56)*(r-56) && rr<(long)(r+57)*(r+57)) return true;
        if (Math.abs(u)>312 || Math.min(Math.abs(x),Math.abs(z))>312) return false;
        int h=r-Math.max(Math.abs(x),Math.abs(z));
        return h>=-96 && h<=272;
    }

    /** NOISE cells are 4×8×4 in world coordinates. Station-local X now takes
     * the eight-block step. Preserve that margin for wings and both pier axes. */
    public static boolean reserve(PlanetScale scale,int x,int y,int z) {
        int u=y-deckY(scale);
        if (u < -HALF-8 || u >= HALF+8) return false;
        int s=wedge(x,z), a=outward(s,x,z), v=tangent(s,x,z), r=radius(scale);
        int h=r-a;
        if (Math.abs(u)<=304 && Math.abs(v)<=304 && h>=-88 && h<=264) {
            if (HaloWorks.reserve(s,u,h,v)) return true;
            int dx=Math.abs(u),dz=Math.abs(v);
            if (s==0) {
                if (citadelEnvelope(dx,h,dz)) return true;
            } else if (h<=200 && h>=-48 && dx<=132 && dz<=132) return true;
        }
        long rr=(long)x*x+(long)z*z;
        if (rr<(long)(r-48)*(r-48) || rr>=(long)(r+49)*(r+49)) return false;
        double radial=Math.sqrt(rr);
        h=r-(int)radial;
        // Keep just enough stock for diagonal end faces. Between the arcs
        // only those cells with a physical shard need to enter SURFACE.
        if (h>=-20 && h<=24 && a+12>=radial*ARC_COS) return true;
        if (reserveWreck(u,h,v)) return true;
        // On the 45-degree chart seam an adjacent interpolation vertex
        // can lie in the other sector, which reverses the tangent coordinate.
        return a-Math.abs(v)<=8 && reserveWreck(u,h,-v);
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
        if (Math.abs(u-124) <= 30 && v <= 30) return true; // four docks
        if (h > 84) return false;
        // Concourses, their diagonal struts and the wider radial galleries.
        return u <= 164 || u <= 184 && v <= 15;
    }

    private static boolean arc(int s, int x, int z, double radius) {
        return outward(s,x,z)>=radius*ARC_COS;
    }

    private static int mix(int x, int z, int salt) {
        int v = x * 0x5bd1e995 + z * 0x9e3779b9 + salt * 0x45d9f3b;
        v ^= v >>> 16;
        v *= 0x7feb352d;
        return v ^ (v >>> 15);
    }

    private static boolean intact(int s, int u, int along) {
        int r = Math.abs(u);
        if (r <= 36 || r >= HALF - 12) return true;
        // Broad cross-braces survive the torn-out bays of the three links.
        if ((along & 127) < 12 || (u & 63) < 6) return true;
        int damage = mix(u >> 6, along >> 7, s) & 15;
        return damage >= (s == 0 ? 2 : 10);
    }

    /** Projection of the centre lane onto XZ, including its approach corridor. */
    public static boolean deck(PlanetScale scale,int x,int z) {
        double r=range(x,z);
        return Math.abs(r-radius(scale))<=16 && arc(wedge(x,z),x,z,r);
    }

    /** Is this block on the actual h=0 surface, including the flat station aprons? */
    public static boolean deck(PlanetScale scale,int x,int y,int z) {
        int u=y-deckY(scale);
        if (u < -HALF || u >= HALF) return false;
        int s=wedge(x,z),v=tangent(s,x,z);
        if (Math.abs(u)<=192 && Math.abs(v)<=192) return outward(s,x,z)==radius(scale);
        double r=range(x,z);
        return (int)r==radius(scale) && arc(s,x,z,r) && intact(s,u,v);
    }

    /** Called only inside candidate(). AIR removes the NOISE reservation. */
    public static BlockState sample(PlanetScale scale,int x,int y,int z) {
        int dx=y-deckY(scale);
        if (dx < -HALF || dx >= HALF) return Blocks.AIR.getDefaultState();
        int s=wedge(x,z), dz=tangent(s,x,z);
        int h=radius(scale)-outward(s,x,z);
        int distance=Math.max(Math.abs(dx),Math.abs(dz));
        if (distance<192 && h>0) {
            var part=HaloWorks.at(s,dx,h,dz);
            if (part!=null) return furnish(part,dx,h,dz).getDefaultState();
        }
        if (s==0 && distance>=CitadelPier.START && distance<=CitadelPier.END) {
            var pier=CitadelPier.sample(distance,h,Math.min(Math.abs(dx),Math.abs(dz)));
            if (pier!=CitadelPier.Part.OPEN) return HaloCitadel.pier(pier);
        }
        if (distance <= 192) {
            if (s == 0 && h >= -80 && h <= 255) {
                var active = HaloCitadel.sample(dx,h,dz);
                if (active != null) return active;
            } else if (HaloWorks.ruined(s) && distance <= 124 && h > 0 && h <= 188) {
                return ruins(dx,h,dz,s).getDefaultState();
            }
            if (s != 0 && h < -12 && h >= -40 && distance < 53) {
                int r = octagon(Math.abs(dx), Math.abs(dz));
                if (r < 40 + h/2 && (r > 36 + h/2 || Math.min(Math.abs(dx),Math.abs(dz)) < 2))
                    return (h == -40 ? Blocks.SEA_LANTERN : Blocks.DARK_PRISMARINE).getDefaultState();
            }
            if (h <= 0 && h >= -12) {
                if (distance >= 80 && serviceNode(dx,h,dz)) return serviceBlock(h);
                return (h == 0 ? (distance % 32 == 0 ? Blocks.WAXED_CUT_COPPER : Blocks.SMOOTH_STONE)
                        : Blocks.DEEPSLATE_TILES).getDefaultState();
            }
            return Blocks.AIR.getDefaultState();
        }
        // Outside a rigid hub use the true cylindrical normal. The tangent
        // chart stays continuous at the transition into the flat apron.
        double r=range(x,z);
        h=radius(scale)-(int)r;
        if (h < -56 || h > 56) return Blocks.AIR.getDefaultState();
        if (!arc(s,x,z,r) || !intact(s,dx,dz)) return wreck(dx,h,dz).getDefaultState();
        if (serviceNode(dx,h,dz)) return serviceBlock(h);
        return structure(dx,h,dz).getDefaultState();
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
            return ((u ^ v) & 32) == 0 ? Blocks.WAXED_OXIDIZED_COPPER : Blocks.DARK_PRISMARINE;
        }
        if (h == -1 || h == -12) return Blocks.DEEPSLATE_TILES;
        if (rim || r == 36 || panel < 3 && bay < 4) return Blocks.POLISHED_BLACKSTONE_BRICKS;
        // Exposed webs along the same torn cells traced by the orbital shader.
        if (panel==5 || panel==0 || (v&127)==11 || (v&127)==0)
            return h==-2 || h==-11 ? Blocks.WAXED_CUT_COPPER : Blocks.DARK_PRISMARINE;
        if (panel < 3 && Math.abs((bay & 15) + h) <= 2) return Blocks.IRON_BLOCK;
        if (h == -2 && bay < 2 && (u & 15) < 2) return Blocks.SEA_LANTERN;
        return Blocks.AIR;
    }

    private static int octagon(int x, int z) {
        return Math.max(Math.max(x,z), (x+z)*5/7);
    }

    /** The wings have separate inventories of fixtures, an open floor and a viewing wall.
     * The lift opens at h=128 onto four continuous walkways to the rooms. */
    private static Block furnish(HaloWorks.Part b,int x,int y,int z) {
        int ax=Math.abs(x), az=Math.abs(z);
        int u=Math.max(ax,az), v=Math.min(ax,az), h=y-HaloWorks.WALK;
        int rim=Math.min(Math.min(x-b.x0(),b.x1()-x),Math.min(z-b.z0(),b.z1()-z));
        switch(b.skin()) {
            case LIGHT: return Blocks.SEA_LANTERN;
            case ICE: return Blocks.CYAN_STAINED_GLASS;
            case AMBER: return (x+z & 15)<4 ? Blocks.POLISHED_BLACKSTONE_BRICKS : Blocks.YELLOW_CONCRETE;
            case TEAL: return Blocks.WAXED_OXIDIZED_COPPER;
            case COPPER: return Blocks.WAXED_CUT_COPPER;
            case RADIATOR:
                if ((z-b.z0())%5==0 || y%13==0) return Blocks.DARK_PRISMARINE;
                return ((x-b.x0())&3)<2 ? Blocks.POLISHED_BLACKSTONE_BRICKS : Blocks.AIR;
            case WINDOW:
                if (rim>0) return rim==2 && y%8==0 ? Blocks.SEA_LANTERN : Blocks.AIR;
                return (x+z&7)==0 ? Blocks.DARK_PRISMARINE : Blocks.CYAN_STAINED_GLASS;
            case FRAME: case PLATE:
                if (rim>0 && y>b.h0() && y<b.h1()) return Blocks.AIR;
                if (rim==0 && (y&15)==13) return Blocks.WAXED_CUT_COPPER;
                return b.skin()==HaloWorks.Skin.FRAME ? Blocks.DEEPSLATE_TILES : Blocks.SMOOTH_QUARTZ;
            case WALKWAY:
                if (h==0) return v==5 ? Blocks.SEA_LANTERN : Blocks.POLISHED_ANDESITE;
                if (v==7 || h==12) return u%9==0 ? Blocks.DEEPSLATE_TILES : Blocks.CYAN_STAINED_GLASS;
                return Blocks.AIR;
            default:
                if (h==0 || y==b.h1())
                    return v==5 || u==150 ? Blocks.SEA_LANTERN : Blocks.DEEPSLATE_TILES;
                if (u==92 && v<6 && h<=10) return Blocks.AIR;
                if (rim==0) {
                    if (h<=2 || y>=b.h1()-3) return switch(b.skin()) {
                        case GARDEN -> Blocks.WAXED_OXIDIZED_COPPER;
                        case ARCHIVE -> Blocks.PURPUR_BLOCK;
                        case POWER -> Blocks.BLUE_TERRACOTTA;
                        default -> Blocks.WAXED_CUT_COPPER;
                    };
                    if (u%9==0 || v==28 && u%9<2 || u==156 && v%7==0) return Blocks.POLISHED_ANDESITE;
                    return h%10==0 ? Blocks.SEA_LANTERN : Blocks.CYAN_STAINED_GLASS;
                }
                if (v==24 && (u&7)==0 && h<13) return h==12 ? Blocks.SEA_LANTERN : Blocks.IRON_BLOCK;
                if (v>=11 && v<=20 && v%3==0 && u>=103 && u<=142 && (u&7)<6) {
                    if (b.skin()==HaloWorks.Skin.ARCHIVE && h<=5) return Blocks.BOOKSHELF;
                    if (b.skin()==HaloWorks.Skin.GARDEN && h<=2)
                        return h==1 ? Blocks.MOSS_BLOCK : (u&1)==0 ? Blocks.MELON : Blocks.AIR;
                    if (b.skin()==HaloWorks.Skin.POWER && h<=7)
                        return h%3==0 ? Blocks.SEA_LANTERN : Blocks.WAXED_CUT_COPPER;
                    if (b.skin()==HaloWorks.Skin.FABRICATION && h==1)
                        return (u&1)==0 ? Blocks.CRAFTING_TABLE : Blocks.SMITHING_TABLE;
                }
                return Blocks.AIR;
        }
    }

    /** Three breached stations with open decks, internal shafts and tilted fracture lines. */
    private static Block ruins(int x, int h, int z, int sector) {
        int a = Math.abs(x), b = Math.abs(z);
        int r = octagon(a,b), post = octagon(Math.abs(a-74),Math.abs(b-74));
        int floor = h & 15;
        if (post <= 18) {
            int top = HaloWorks.towerTop(sector,Integer.signum(x),Integer.signum(z)) - ((x+z+sector)&7);
            if (h > top || h > 62 && (mix(x>>3,z>>3,(h>>4)+sector)&7) == 0) return Blocks.AIR;
            if (post >= 16 || floor < 2 && post > 5)
                return floor == 13 ? Blocks.SEA_LANTERN : floor < 2 ? Blocks.IRON_BLOCK : Blocks.DARK_PRISMARINE;
        }
        if (r > 53) {
            if (Math.abs(a-b) < 7 && a <= 74 && (h == 32 || h == 64 || h == 96)
                    && h<=HaloWorks.towerTop(sector,Integer.signum(x),Integer.signum(z))
                    && h<=HaloWorks.coreTop(sector,Integer.signum(x)*37,Integer.signum(z)*37))
                return Blocks.IRON_BLOCK;
            return Blocks.AIR;
        }
        int cut = HaloWorks.coreTop(sector,x,z) - (mix(x>>3,z>>3,sector)&15);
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
    private static boolean reserveWreck(int u,int h,int v) {
        int key=wreckKey(u,v);
        return (key&3)==0 && Math.abs(h-wreckHeight(key))<=16;
    }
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
        var world = source.getWorld();
        if (scaleOf(world) == null) {
            source.sendError(Text.literal("Ореол доступен в Континууме и профиле кубической Луны"));
            return 0;
        }
        for (int i=0; i<SECTORS; i++) {
            BlockPos pos = destination(world,i);
            String kind = i == 0 ? AsteroidOrbitSystem.stationSignal(world).label().getString() : "разрушенный";
            var label = Text.translatable("hud.drmd.route.sector."+i).append(
                    " · " + kind + " сектор " + (i+1) + " · подход XYZ "
                    + pos.getX() + " " + pos.getY() + " " + pos.getZ());
            source.sendFeedback(() -> label, false);
        }
        return SECTORS;
    }
}
