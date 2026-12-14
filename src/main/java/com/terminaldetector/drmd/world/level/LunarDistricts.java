package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.gravity.FieldShape;
import com.terminaldetector.drmd.world.gravity.GravityFields;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.UUID;

/**
 * Secondary route on the west side of the lunar shaft. All coordinates are
 * relative to the same pole as ArchonMoon. Only vertical spacing scales.
 * Each ring has two approaches, a full-size bay and a raised return route.
 * All samples are pure. No world writes, chunk tickets or structure replay.
 */
final class LunarDistricts {
    private static final int X = ArchonMoon.CENTER_X, BASE = ContinuumAltitudeProfile.MOON_BASE_Y;
    private static final int Z = ArchonMoon.CENTER_Z, WEST = 256, BYPASS = 192;
    private static final int LAB_Z = 40, FIELD_RADIUS = 24;
    private static final UUID LAB_ID = UUID.fromString("af981e81-6276-4ae7-99af-32977539f1cf");
    private static final int OUTSIDE = 1024;
    private static final LunarDistricts[] PLANS = plans();

    private static LunarDistricts[] plans() {
        var all=PlanetScale.values();
        var plans=new LunarDistricts[all.length];
        for (var scale:all) plans[scale.ordinal()]=new LunarDistricts(scale);
        return plans;
    }

    static LunarDistricts of(PlanetScale scale) { return PLANS[scale.ordinal()]; }

    private final Bay[] bays;
    private final BlockPos lab, hangarPower;
    private final int logistics;
    private int altitude(int reference, PlanetScale scale) {
        return BASE+(int)((long)reference*scale.moonEdge()/ContinuumAltitudeProfile.MOON_CUBE_EDGE);
    }

    private LunarDistricts(PlanetScale scale) {
        logistics=altitude(3000,scale);
        bays=new Bay[]{
            new Bay(ArchonMoon.Layer.CRUST,BASE+96,104,88,44),
            new Bay(ArchonMoon.Layer.LOGISTICS,logistics,144,112,64),
            new Bay(ArchonMoon.Layer.INDUSTRY,altitude(9000,scale),104,80,48),
            new Bay(ArchonMoon.Layer.RESEARCH,altitude(16500,scale),88,80,40),
            new Bay(ArchonMoon.Layer.COMMAND,altitude(24000,scale),120,96,64),
            new Bay(ArchonMoon.Layer.SHIELD,altitude(28900,scale),88,72,48),
            new Bay(ArchonMoon.Layer.REACTOR,altitude(32000,scale),112,88,56)
        };
        hangarPower=new BlockPos(X-WEST-80,logistics-bays[1].height,Z);
        var research=bays[3];
        lab=new BlockPos(X-WEST,research.y-research.height,Z+LAB_Z);
    }

    BlockPos hangarPower() { return hangarPower; }
    int altitude(int i) { return bays[i].y; }
    static int bayX() { return X-WEST; }
    static int bayZ() { return Z; }

    /** Finite numbers identify every solid, void and lining on this route.
     * The 4x8x4 interpolation halo is larger than one full lattice step. */
    static boolean nearby(int x,int y,int z,int center) {
        return y>=BASE && y<center && x>=X-424 && x<=X+40 && z>=Z-232 && z<=Z+136;
    }

    // Positive density reserves the walls and equipment. The interior of large
    // rooms is left empty at NOISE and never touches the surface material rule.
    double density(int x,int y,int z) {
        int d=wall(x,y,z);
        return d>16 ? Double.NaN : d < -20 ? -1 : 1;
    }

    private Bay at(int y) {
        for (Bay bay:bays) {
            if (y < bay.y-88) break;
            if (y <= bay.y+88) return bay;
        }
        return null;
    }

    int wall(int x,int y,int z) {
        int u=X-x, v=z-Z;
        var bay=at(y);
        int result=bay==null ? OUTSIDE : bay.wall(u,y-bay.y,v);
        if (y<=logistics+16) {
            // The loading shaft opens into space, through the crust outpost
            // and through the floor of the logistics station. Clear 127 x 127.
            int shaft=Math.max(Math.abs(u-WEST),Math.abs(v))-64;
            result=Math.min(result,Math.max(shaft,y-logistics));
        }
        return result;
    }

    private record Bay(ArchonMoon.Layer layer,int y,int length,int width,int height) {
        int wall(int u,int h,int v) {
            int room=Math.max(Math.abs(u-WEST)-length,Math.max(Math.abs(h)-height,Math.abs(v)-width));
            if (layer==ArchonMoon.Layer.COMMAND && v>=12 && room<=0) {
                // Southern command vault. Offset armoured apertures require
                // both pitch and yaw. The north bypass and main lane stay open.
                for (int i=0;i<3;i++) {
                    int side=(i&1)==0 ? 1 : -1;
                    int wall=Math.abs(v-28-24*i)-2;
                    int opening=Math.max(Math.abs(u-WEST-56*side)-20,Math.abs(h+24*side)-18);
                    room=Math.max(room,Math.min(-wall,opening));
                }
            } else if (layer==ArchonMoon.Layer.REACTOR && room<=0) {
                // Two load frames anchored to the outer deck. The octagonal
                // openings leave a full 6DoF flight corridor through the plant.
                int beam=Math.abs(Math.abs(u-WEST)-64)-5;
                int opening=Math.max(Math.max(Math.abs(v)-44,Math.abs(h)-36),Math.abs(v)+Math.abs(h)-62);
                room=Math.max(room,Math.min(-beam,opening));
            }
            int direct=Math.max(Math.max(-u,u-WEST),Math.max(Math.abs(h)-18,Math.abs(v)-22));
            // Climb 24 blocks on the long return leg. Overlap at elbows
            // keeps their inscribed radius at least 13 even at the bends.
            int side=Math.max(Math.min(Math.abs(u),Math.abs(u-WEST))-16,Math.max(v,-v-BYPASS-16));
            int lift=Math.clamp(-v/6,0,24);
            int access=Math.max(side,Math.abs(h-lift)-14);
            int back=Math.max(Math.max(-u,u-WEST)-16,Math.max(Math.abs(v+BYPASS)-16,Math.abs(h-24)-14));
            return Math.min(Math.min(room,direct),Math.min(access,back));
        }

        Block colour() {
            return switch(layer) {
                case CRUST -> Blocks.WHITE_CONCRETE;
                case LOGISTICS -> Blocks.LIME_CONCRETE;
                case INDUSTRY -> Blocks.ORANGE_CONCRETE;
                case RESEARCH -> Blocks.CYAN_CONCRETE;
                case COMMAND -> Blocks.PURPLE_CONCRETE;
                case SHIELD -> Blocks.YELLOW_CONCRETE;
                case REACTOR -> Blocks.RED_CONCRETE;
                default -> throw new IllegalStateException();
            };
        }

        /** Real stations, counters, powered indicators and structural ribs,
         * recessed into the outer 12 blocks of the bay, clear of both mouths. */
        BlockState equipment(int u,int h,int v) {
            int a=Math.abs(u-WEST), b=Math.abs(v), rise=h+height;
            if (a>=length || b>=width || rise<0 || h>=height) return null;
            if (layer==ArchonMoon.Layer.RESEARCH && rise==0) {
                int d2=a*a+(v-LAB_Z)*(v-LAB_Z);
                if (d2==0) return Blocks.REDSTONE_BLOCK.getDefaultState();
                if (d2==1) return indicator();
                if (Math.abs(d2-FIELD_RADIUS*FIELD_RADIUS)<=FIELD_RADIUS)
                    return (a%8==0 ? Blocks.SEA_LANTERN : colour()).getDefaultState();
            }
            if (a>=length-9 && b>=width-9)
                return (h%12==0 ? Blocks.SEA_LANTERN : Blocks.POLISHED_BLACKSTONE_BRICKS).getDefaultState();
            if (b>=width-8 && a>=32 && a<length-16) {
                if (a%24<=3) return (h%12==0 ? colour() : Blocks.IRON_BLOCK).getDefaultState();
                if (rise==0) return Blocks.SMOOTH_STONE.getDefaultState();
                if (b==width-8 && a%24==6 && rise==1)
                    return switch(layer) {
                        case INDUSTRY, REACTOR -> Blocks.SMITHING_TABLE.getDefaultState();
                        case COMMAND, RESEARCH -> Blocks.CARTOGRAPHY_TABLE.getDefaultState();
                        default -> Blocks.CRAFTING_TABLE.getDefaultState();
                    };
                if (b>=width-5 && rise<10) {
                    if (rise==3 && a%24==12) return Blocks.REDSTONE_BLOCK.getDefaultState();
                    if (rise==4 && a%24==12) return indicator();
                    if (rise==9) return colour().getDefaultState();
                    return switch (layer) {
                        case CRUST -> Blocks.IRON_BLOCK.getDefaultState();
                        case LOGISTICS -> Blocks.WAXED_CUT_COPPER.getDefaultState();
                        case INDUSTRY -> Blocks.POLISHED_BASALT.getDefaultState();
                        case RESEARCH -> Blocks.LIGHT_BLUE_STAINED_GLASS.getDefaultState();
                        case COMMAND -> Blocks.BLACK_STAINED_GLASS.getDefaultState();
                        case SHIELD -> Blocks.OBSIDIAN.getDefaultState();
                        case REACTOR -> Blocks.DARK_PRISMARINE.getDefaultState();
                        default -> null;
                    };
                }
            }
            return null;
        }
    }

    private static BlockState indicator() {
        return Blocks.REDSTONE_LAMP.getDefaultState().with(Properties.LIT,true);
    }

    BlockState material(int x,int y,int z,int center) {
        int d=wall(x,y,z);
        if (d>28) return null;
        int u=X-x, v=z-Z;
        // Never put a bulkhead across the original through shaft or its bays.
        if (Math.abs(u)<=112 && Math.abs(v)<=112 && ArchonMoon.routeWall(x,y,z,center)<=0)
            return Blocks.AIR.getDefaultState();
        if (d>4) return null;
        if (y==hangarPower.getY()) {
            int distance=Math.abs(x-hangarPower.getX())+Math.abs(z-hangarPower.getZ());
            if (distance==0) return Blocks.REDSTONE_BLOCK.getDefaultState();
            if (distance==1) return indicator();
            if (distance==3) return Blocks.YELLOW_CONCRETE.getDefaultState();
        }
        var bay=at(y);
        if (bay!=null) {
            var local=bay.equipment(u,y-bay.y,v);
            if (local!=null) return local;
        }
        if (d<0) return Blocks.AIR.getDefaultState();
        if (bay!=null) {
            int h=y-bay.y;
            if (bay.layer==ArchonMoon.Layer.COMMAND && v>=24 && v<=80 && Math.abs(u-WEST)<bay.length-12) {
                int i=(v-16)/24, side=(i&1)==0 ? 1 : -1;
                int bezel=Math.max(Math.abs(u-WEST-56*side)-20,Math.abs(h+24*side)-18);
                if (bezel<=1) return Blocks.SEA_LANTERN.getDefaultState();
                return (bezel<=4 ? bay.colour() : Blocks.POLISHED_BLACKSTONE_BRICKS).getDefaultState();
            }
            if (bay.layer==ArchonMoon.Layer.REACTOR && Math.abs(Math.abs(u-WEST)-64)<=5)
                return (h%12==0 ? Blocks.SEA_LANTERN : Blocks.WAXED_CUT_COPPER).getDefaultState();
            // Forward chevrons point to the west bay, white inset rails
            // return east. The layer colour also wraps around both mouths.
            if (u>=18 && u<=WEST && Math.abs(v)<=9 && h<0 && (u+Math.abs(v))%20<3)
                return Blocks.SEA_LANTERN.getDefaultState();
            if ((Math.abs(v+BYPASS)<6 && h<24 && (u-Math.abs(v+BYPASS))%20==0)
                    || (Math.abs(h)<2 && ((u+v)&15)<4))
                return Blocks.SEA_LANTERN.getDefaultState();
            if (Math.abs(h)<=4 || Math.abs(h)>=bay.height-4 && (Math.abs(v)&15)<=2)
                return bay.colour().getDefaultState();
        }
        if (((y-BASE)&31)<3 && (Math.abs(v)<=3 || Math.abs(u-WEST)<=3))
            return Blocks.SEA_LANTERN.getDefaultState();
        if ((y&15)<3) return Blocks.IRON_BLOCK.getDefaultState();
        return Blocks.DEEPSLATE_TILES.getDefaultState();
    }

    /** No synthetic field for unloaded sectors. The floor power cell may be
     * mined, restored or lost in a collapse. This path never requests a cube. */
    void updateLab(ServerWorld world,WorldAccess access) {
        var supply=access.readIfLoaded(lab);
        if (supply.isPresent() && supply.get().isOf(Blocks.REDSTONE_BLOCK))
            GravityFields.put(new GravityFields.Field(LAB_ID,world.getRegistryKey(),lab,
                    new Vec3d(0,-1,0),FIELD_RADIUS,1,FieldShape.SPHERE,"Archon laboratory",true));
        else clearLab();
    }

    static void clearLab() { GravityFields.remove(LAB_ID); }
}
