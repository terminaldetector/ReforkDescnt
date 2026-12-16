package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.entity.ModBlocks;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.fx.WeaponFx;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.reactor.ReactorCoreBlock;
import com.terminaldetector.drmd.world.reactor.ReactorCycle;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;


/** One fixed, destructible equatorial harbour. Sampling is local, independent of cube order. */
public final class HaloCitadel {
    private HaloCitadel() {}
    private static final int AUXILIARY_X = -12;
    private static final int CORE = CitadelOptics.AXIS, LENS = CitadelOptics.LENS;
    private static final Vec3d WEST = new Vec3d(-1,0,0);
    private static final Block SHELL = Blocks.DEEPSLATE_TILES, FRAME = Blocks.POLISHED_ANDESITE,
            PANEL = Blocks.SMOOTH_QUARTZ, GLASS = Blocks.CYAN_STAINED_GLASS,
            LIGHT = Blocks.SEA_LANTERN, STRIPE = Blocks.WAXED_CUT_COPPER;

    /** Octagonal transverse sections. No floating-point noise at the seam between cubes. */
    private static int span(int a, int b) {
        return Math.max(Math.max(a,b), (5*(a+b)+6)/7);
    }

    static BlockState pier(CitadelPier.Part part) {
        return (switch (part) {
            case DOCK -> ModBlocks.DOCK;
            case BENCH -> Blocks.CRAFTING_TABLE;
            case SMITH -> Blocks.SMITHING_TABLE;
            case LIGHT -> LIGHT;
            case FRAME -> FRAME;
            case RAIL -> STRIPE;
            case DECK -> PANEL;
            case GLASS -> GLASS;
            case OPEN -> Blocks.AIR;
        }).getDefaultState();
    }

    public static BlockState sample(int x, int y, int z) {
        if (x < -176 || x > 176 || z < -176 || z > 176 || y < -76 || y > 244) return null;
        if (x==-3 && y==-HaloFrame.KEEL && z==-3)
            return ModWorldBlocks.MECHANICAL_BEARING.getDefaultState().with(Properties.FACING,Direction.EAST);
        if (Math.abs(x-AUXILIARY_X)<=6 && Math.abs(z)<=6 && Math.abs(y-CORE)<=6)
            return auxiliaryChamber(x-AUXILIARY_X,y-CORE,z);
        int ax = Math.abs(x), az = Math.abs(z);
        int u = Math.max(ax,az), v = Math.min(ax,az), r = span(ax,az);
        if (x == 0 && y == LENS && z == 0)
            return ModWorldBlocks.SHIP_LASER.getDefaultState().with(Properties.FACING, Direction.WEST);
        var block = material(x,y,z,u,v,r);
        if (block == Blocks.LADDER) return block.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.NORTH);
        return block == null ? null : block.getDefaultState();
    }

    /** Independent gallery on the engineering floor. Its axial stack points
     * along world -X, leaving the original mission core and its feed intact. */
    public static BlockPos auxiliaryCore(PlanetScale scale) {
        return EarthHalo.worldPos(scale,0,AUXILIARY_X,CORE,0);
    }

    public static BlockPos auxiliaryCore(World world) {
        return EarthHalo.worldPos(world,0,AUXILIARY_X,CORE,0);
    }

    private static BlockState auxiliaryChamber(int x,int y,int z) {
        int h=Math.abs(y), u=Math.max(Math.abs(x),Math.abs(z)), v=Math.min(Math.abs(x),Math.abs(z));
        int radius=span(u,v);
        if (u==0) {
            if (h==0) return ReactorCoreBlock.withCycle(ModWorldBlocks.REACTOR_CORE.getDefaultState(),
                    ReactorCycle.stable(ReactorCycle.STATION));
            if (h==1) return ModWorldBlocks.REACTOR_STABILIZER.getDefaultState();
            if (h==2) return Blocks.REDSTONE_LAMP.getDefaultState().with(Properties.LIT,true);
            return (h==3 ? STRIPE : SHELL).getDefaultState();
        }
        if (h==0 && v==0 && u<=2)
            return (u==1 ? ModWorldBlocks.REACTOR_COIL : ModWorldBlocks.REACTOR_EMITTER).getDefaultState();
        if (h==6) return (radius==5 ? LIGHT : radius==4 ? STRIPE : FRAME).getDefaultState();
        if (h>=4 && radius<=h-2) return (radius==h-2 ? GLASS : FRAME).getDefaultState();
        if (h==4 && radius==6) return (v<=1 ? LIGHT : STRIPE).getDefaultState();
        if (u==5 && v>=3 && v<=4) return (h==0 ? LIGHT : h==3 ? STRIPE : SHELL).getDefaultState();
        return Blocks.AIR.getDefaultState();
    }

    private static Block material(int x, int y, int z, int u, int v, int r) {
        // Radial service shaft with a ladder attached to its tangent wall.
        if (y >= -62 && y <= 193 && x >= 6 && x <= 12 && Math.abs(z) <= 3) {
            if (z == 3 || x == 12) return (y & 15) == 0 ? LIGHT : FRAME;
            if (x == 11 && z == 2) return Blocks.LADDER;
            return Blocks.AIR;
        }

        if (y < 0) {
            // The freight lane opens directly into the rear side of the first
            // boardable section. Retain the surrounding keel as a docking rim.
            if (y>=-HaloFrame.KEEL && x>=-2 && x<=2 && z>=-1 && z<=2) return Blocks.AIR;
            // Keel, engine room and four luminous cooling vanes below the deck.
            if (y >= -64 && r <= 23) return tower(y,u,v,r,23);
            if (y >= -12) return null;
            if (u <= 64 && v <= 3 && y >= -52 && (u-24)*2 <= y+80)
                return v == 3 || u % 8 == 0 ? FRAME : (y&7)==0 ? LIGHT : GLASS;
            if (r <= 17 && y < -64) return r >= 15 ? SHELL : r == 10 || r == 6 ? LIGHT : GLASS;
            return null;
        }

        // The world transform maps local +Y to -X. Keep the reactor, conduit,
        // crown and lens on that one radius, clear of the offset lift.
        if (y >= CORE && y <= LENS) {
            if (r == 0) return y == CORE ? ModWorldBlocks.UNSTABLE_REACTOR : bus(y-CORE);
            if (r <= 4) {
                if (r == 4) return y%6==0 ? LIGHT : SHELL;
                if (y%8 == 0 && (x == 0 || z == 0)) return FRAME;
                return r == 1 ? GLASS : Blocks.AIR;
            }
        }
        // Keep the rear access throat open through the docking floor.
        if (y==0 && x>=-2 && x<=2 && z>=-1 && z<=2) return Blocks.AIR;
        if (y <= 192 && r <= 28) return tower(y,u,v,r,28);

        // Crown with a four-way observation deck and split antenna.
        if (y > 192) {
            if (y <= 204 && r <= 42) {
                if (y==193 || y==204) return r>=39 ? STRIPE : FRAME;
                if (r>=41) return (u+v)%9==0 ? PANEL : GLASS;
                if (r<=3) return y==197 ? LIGHT : SHELL;
                return Blocks.AIR;
            }
            if (Math.abs(Math.abs(z)-32)<=2 && Math.abs(x)<=2 && y>204)
                return y%10==4 ? LIGHT : FRAME;
            return null;
        }

        // Four matching docking towers.
        int dock = span(Math.abs(u-124),v);
        int roof = 112;
        if (dock <= 22 && y<=roof) {
            if (y < roof && Math.abs(u-124)<=2 && Math.abs(v-10)<=2 && y>0) return Blocks.AIR;
            if ((y&15)==0) {
                if (v<=2 && u>=116 && u<=131) return ModBlocks.DOCK;
                return v==4 ? LIGHT : dock>=20 ? STRIPE : FRAME;
            }
            if (dock>=21) {
                if ((y&31)<=9 && v<=7) return Blocks.AIR;
                return (y&15)<3 || (y&15)>=13 ? SHELL : v%7==0 ? PANEL : GLASS;
            }
            if (dock==16 && v>=9 && (u+v)%4==0) return STRIPE;
            return Blocks.AIR;
        }

        // Spoke galleries pass through both orbital concourses and open onto landing aprons.
        if (u<=176 && v<=7 && (y>=32 && y<=43 || y>=64 && y<=75)) {
            int h=y&31;
            if (h==0) return v==5 ? LIGHT : v==6 ? STRIPE : SHELL;
            if (v==7 && u<146 && (u%12==0 || h==1)) return FRAME;
            if (h==11 && u<146) return u%12==0 ? LIGHT : GLASS;
            return Blocks.AIR;
        }
        if (y >= 32 && y <= 44 && r>=68 && r<=86) return gallery(y-32,r-68,u,v,false);
        if (y >= 64 && y <= 76 && r>=138 && r<=156) return gallery(y-64,r-138,u,v,true);
        // Structural feet and diagonal braces carry the overhanging gallery edges.
        if (Math.abs(u-v)<=2 && ((r>=74 && r<=79 && y<=32) || (r>=144 && r<=149 && y<=64)))
            return y%12==8 ? LIGHT : FRAME;
        if (y==0 && r<=176 && v<=7) return v==6 ? LIGHT : v==5 ? STRIPE : FRAME;
        return null;
    }

    private static Block tower(int y,int u,int v,int r,int width) {
        int h = y&15;
        if (h==0) return v==4 || r==width-4 ? LIGHT : v==5 ? STRIPE : r>=width-2 ? SHELL : FRAME;
        if (r>=width-1) {
            if (v<=4 && h<=8 && (y&31)<=8) return Blocks.AIR;
            if (h==1 || h>=14) return PANEL;
            if (h==2) return STRIPE;
            return v%8==0 ? SHELL : GLASS;
        }
        if (y>=97 && y<112) {
            if (r==0 && y<CORE) return LIGHT;
            if (r<=3 && (y<=99 || y>=106)) return r==3 ? STRIPE : LIGHT;
            if (r==4 && v>=2) return h==6 ? LIGHT : SHELL;
            if (r==5 && h==6 && v>0) return GLASS;
        }
        if (r==width-9 && v>4 && h<=10) return h==9 ? LIGHT : (y&32)==0 ? FRAME : GLASS;
        if (v==8 && u==width-5) return h==10 ? LIGHT : PANEL;
        if (u==13 && v>=8 && v<=12 && h<=3) {
            return switch (Math.floorMod(y>>4,4)) {
                case 0 -> h==3 ? LIGHT : Blocks.WAXED_OXIDIZED_COPPER;
                case 1 -> Blocks.BOOKSHELF;
                case 2 -> h==1 ? Blocks.MOSS_BLOCK : v%3==0 ? Blocks.MELON : Blocks.AIR;
                default -> h==3 ? Blocks.AMETHYST_BLOCK : SHELL;
            };
        }
        return Blocks.AIR;
    }

    private static Block gallery(int h,int radial,int u,int v,boolean outer) {
        if (h==0 || h==12) return radial==4 || radial==14 ? LIGHT : h==0 ? FRAME : SHELL;
        if (radial==0 || radial==18) return h==1 || h==11 ? outer ? STRIPE : PANEL
                : (u+v)%11==0 ? SHELL : outer ? GLASS : Blocks.LIGHT_BLUE_STAINED_GLASS;
        if (radial==9 && v%16<=2 && h<8) return h==7 ? LIGHT : PANEL;
        return Blocks.AIR;
    }

    private static Block bus(int height) {
        return height==15 ? ModWorldBlocks.SHIP_CONTROL_CORE : height%8==0 ? LIGHT : STRIPE;
    }

    static BlockPos lens(World world) {
        return EarthHalo.worldPos(world,0,0,LENS,0);
    }

    public static BlockPos core(PlanetScale scale) {
        return EarthHalo.worldPos(scale,0,0,CORE,0);
    }

    public static BlockPos core(World world) {
        return EarthHalo.worldPos(world,0,0,CORE,0);
    }

    public static boolean isNode(ServerWorld world, BlockPos pos) {
        return EarthHalo.scaleOf(world) != null && core(world).equals(pos);
    }

    public static boolean onRemoved(ServerWorld world, BlockPos pos) {
        if (!isNode(world,pos)) return false;
        var record=AsteroidOrbitSystem.authority(world);
        var s=record.station;
        if (!s.reactorLost && s.breach < 0) {
            s.breach = world.getTime() + 900;
            record.markDirty();
            announce(world,pos,"breach",45);
        }
        return true;
    }

    /** Record an emergency replacement even on the last tick before unloading. */
    public static void onRestored(ServerWorld world,BlockPos pos) {
        if (!isNode(world,pos)) return;
        var record=AsteroidOrbitSystem.authority(world);
        if (record.station.advanceBreach(world.getTime(),true)) {
            record.markDirty();
            announce(world,pos,"restored",0);
        }
    }

    private static void announce(ServerWorld world, BlockPos pos, String key, int seconds) {
        for (var player : world.getPlayers())
            if (player.squaredDistanceTo(Vec3d.ofCenter(pos)) < 224*224)
                player.sendMessage(Text.translatable("citadel.drmd.halo."+key,seconds),false);
    }

    /** Missing cubes are unknown, not a cut feed. A confirmed interruption
     * persists until the entire repaired path is observed together. */
    private static StationSignal feed(WorldAccess access, BlockPos core) {
        boolean complete=true;
        for (int h=LENS; h>CORE; h--) {
            var actual=access.readIfLoaded(core.add(CORE-h,0,0)).orElse(null);
            if (actual==null) complete=false;
            else if (!actual.equals(sample(0,h,0))) return StationSignal.OFFLINE;
        }
        return complete ? StationSignal.ACTIVE : StationSignal.UNKNOWN;
    }

    /** The saved countdown advances on world time. No chunk tickets, catch-up barrages or respawns. */
    public static void tick(ServerWorld world) {
        long now = world.getTime();
        if (now%5 != 0 || world.getPlayers().isEmpty() || EarthHalo.scaleOf(world)==null) return;
        var core=core(world);
        var center=Vec3d.ofCenter(core);
        var record=AsteroidOrbitSystem.authority(world);
        var s=record.station;
        if (s.reactorLost && !s.pendingRupture) return;
        var access=WorldAccess.of(world);
        var block=access.readIfLoaded(core).orElse(null);
        boolean online=block!=null && block.isOf(ModWorldBlocks.UNSTABLE_REACTOR);
        if (s.breach>=0) {
            long left=s.breach-now;
            if (s.advanceBreach(now,online)) {
                record.markDirty();
                announce(world,core,online?"restored":"offline",0);
            } else if (left>0 && (left%200==0 || left<=100 && left%20==0)) {
                announce(world,core,"breach",(int)((left+19)/20));
            }
        }
        if (s.reactorLost) {
            if (block!=null && WorldEditSafety.neighbourhoodLoaded(world,core) && s.consumeRupture()) {
                // Commit before world edits, whose callbacks may re-enter onRemoved.
                record.markDirty();
                WeaponFx.explode(null,world,center,48f,24f,DamageClass.EXPLOSIVE,
                        WorldEditSafety.permitsNaturalDebris(world,core));
            }
            return;
        }
        if (now%20==0 && block!=null && s.breach<0) {
            var observed=online?feed(access,core):StationSignal.OFFLINE;
            if (observed!=StationSignal.UNKNOWN && s.feedCut!=(observed==StationSignal.OFFLINE)) {
                s.feedCut=observed==StationSignal.OFFLINE;
                record.markDirty();
            }
        }
        if (s.laser.tickFixed(world, record.id(), now, center.add(CORE-LENS-.65,0,0), WEST,
                () -> online && s.signal()==StationSignal.ACTIVE && feed(access,core)==StationSignal.ACTIVE))
            record.markDirty();
    }
}
