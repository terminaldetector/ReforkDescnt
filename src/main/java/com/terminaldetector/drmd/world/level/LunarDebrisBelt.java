package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.network.BeltCatalogueSync;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitRecord.Pose;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Debris of the single saved lunar breach. Tracks are dimension-local, not
 * replacements for the Earth orbit or the eight mined spalls on the Moon.
 * An analytic member irrevocably hands off to a real BlockBody on approach.
 */
public final class LunarDebrisBelt {
    public static final int COUNT=Long.SIZE;
    public static final int VARIANTS=8;
    private static final int APPROACH=80;
    private static final double TAU=2*Math.PI;
    private static final String TAG="drmd.lunar.debris/";
    private LunarDebrisBelt() {}

    private static void check(int index) {
        if (index<0 || index>=COUNT) throw new IllegalArgumentException("Unknown lunar debris index");
    }

    public static UUID id(UUID eventId,int index) {
        check(index);
        return UUID.nameUUIDFromBytes(("drmd:lunar_debris/"+eventId+"/"+index).getBytes(StandardCharsets.UTF_8));
    }
    public static int radius(int index) {
        check(index);
        return 9; // 7 x 3 x 4 half-extents, including every rotated corner
    }
    private static double orbitRadius(int edge) {
        // Keep even the lowest orbit clear of an intact cube corner at 45°.
        return .736*edge+100;
    }

    /** Translation of the grid origin and its exact derivative in blocks/s.
     * BlockBodyEntity.createLocal applies the angular offset to the mass centre. */
    public static Pose pose(UUID eventId,long epochTick,int moonEdge,int index,double worldTick) {
        check(index);
        if (moonEdge<=0 || !Double.isFinite(worldTick)) throw new IllegalArgumentException("Invalid lunar frame");
        double seconds=(worldTick-epochTick)/20;
        long bits=eventId.getLeastSignificantBits();
        double phase=(bits>>>11)*0x1.0p-53*TAU;
        double speed=5.5/orbitRadius(moonEdge);
        double angle=(phase+TAU*index/COUNT+speed*seconds)%TAU;
        double radial=orbitRadius(moonEdge)+((index*31)%73-36);
        double vertical=angle*2+TAU*(index%5)/5;
        double x=Math.cos(angle), z=Math.sin(angle);
        var origin=new Vec3d(ArchonMoon.CENTER_X+radial*x,
                ContinuumAltitudeProfile.MOON_BASE_Y+moonEdge*.5+Math.sin(vertical)*112,
                ArchonMoon.CENTER_Z+radial*z);
        var velocity=new Vec3d(-radial*z*speed,224*Math.cos(vertical)*speed,radial*x*speed);
        double spin=(.09+.015*(index%7))*((index&1)==0 ? 1 : -1);
        double half=(phase+index+spin*seconds)%TAU*.5;
        double a=.25*(1+index%3), b=.2*(index%4);
        double inverse=1/Math.sqrt(1+a*a+b*b);
        double scale=Math.sin(half)*inverse;
        return new Pose(origin,new Quat(a*scale,scale,b*scale,Math.cos(half)),velocity,
                new Vec3d(a,1,b).multiply(spin*inverse));
    }

    /** Build only after the block registry is ready. Every offset column is
     * face-connected to a continuous keel, including the tapered ends. */
    private static final class Grids {
        static final List<List<BlockBodyEntity.Cell>> ALL = build();
        private static List<List<BlockBodyEntity.Cell>> build() {
            var variants=new ArrayList<List<BlockBodyEntity.Cell>>();
            for(int v=0;v<VARIANTS;v++) {
                var grid=new ArrayList<BlockBodyEntity.Cell>();
                int length=4+v%4;
                for(int x=-length;x<length;x++) {
                    int rim=length-Math.abs(2*x+1)/2;
                    int width=Math.min(rim,2+(v+x+length)%3);
                    for(int z=-width;z<width;z++) {
                        int thickness=Math.min(width-Math.abs(2*z+1)/2,2+v%2);
                        for(int y=-thickness;y<thickness;y++) {
                            Block material;
                            if(y==0 && z==0 && v%2==0)
                                material=(x&3)==0 ? Blocks.SEA_LANTERN : Blocks.WAXED_CUT_COPPER;
                            else if (y==-thickness && v>=4) material=Blocks.DEEPSLATE_TILES;
                            else material=((x+z+v)&3)==0 ? Blocks.BASALT : Blocks.TUFF;
                            grid.add(new BlockBodyEntity.Cell(new BlockPos(x,y,z),material.getDefaultState()));
                        }
                    }
                }
                variants.add(List.copyOf(grid));
            }
            return List.copyOf(variants);
        }
    }

    public static List<BlockBodyEntity.Cell> design(int index) {
        check(index);
        return Grids.ALL.get(index%VARIANTS);
    }

    static int edge(ServerWorld world) {
        var scale=PlanetScale.of(world);
        return scale==null ? ContinuumAltitudeProfile.MOON_CUBE_EDGE : scale.moonEdge();
    }

    /** Recover a body from a save interrupted between entity and level-data
     * writes. A copied tag on a different entity cannot spend a slot. */
    static void loaded(ServerWorld world,BlockBodyEntity body) {
        for(var tag:body.getCommandTags()) {
            if(!tag.startsWith(TAG)) continue;
            int i;
            try {i=Integer.parseInt(tag.substring(TAG.length()));}
            catch(NumberFormatException bad) {continue;}
            if(i<0 || i>=COUNT) continue;
            var failure=ArchonReactor.failure(world);
            if(failure!=null && id(failure.eventId(),i).equals(body.getUuid()))
                ArchonReactor.state(world).reserveDebris(i);
        }
    }

    /** A moving navigation fix, never a ticket or a teleport. A spent analytic
     * slot is only reported while the actual corresponding hull is loaded. */
    static int locate(ServerCommandSource source) {
        var world=source.getWorld();
        var failure=ArchonReactor.failure(world);
        if (failure==null) {
            source.sendFeedback(()->Text.translatable("drmd.command.lunar.no_belt"),false);
            return 0;
        }
        var mask=ArchonReactor.state(world).beltMask;
        int edge=edge(world), best=-1;
        double distance=Double.POSITIVE_INFINITY;
        Vec3d target=null;
        for (int i=0;i<COUNT;i++) {
            Vec3d point;
            if ((mask&(1L<<i))==0)
                point=pose(failure.eventId(),failure.tick(),edge,i,world.getTime()).centre();
            else {
                var hull=BodySpatialIndex.find(world,id(failure.eventId(),i));
                if (hull.isEmpty()) continue;
                point=hull.get().getPos();
            }
            double d=source.getPosition().squaredDistanceTo(point);
            if (d<distance) {distance=d;best=i;target=point;}
        }
        if (best<0) {
            source.sendFeedback(()->Text.translatable("drmd.command.lunar.no_debris"),false);
            return 0;
        }
        var fix=Text.translatable("drmd.command.lunar.debris", best+1, BlockPos.ofFloored(target).toShortString());
        if ((mask&(1L<<best))==0) {
            var ahead=pose(failure.eventId(),failure.tick(),edge,best,world.getTime()+100.0).centre();
            fix.append(Text.translatable("drmd.command.lunar.ahead", BlockPos.ofFloored(ahead).toShortString()));
        }
        source.sendFeedback(()->fix,false);
        return best+1;
    }

    static void tick(ServerWorld world,ArchonReactor.State state,long now) {
        if (now%10!=0 || world.getPlayers().isEmpty()) return;
        var failure=state.failure(world.getSeed(),PlanetScale.of(world));
        if (failure==null) return;
        int edge=edge(world);
        if (state.beltMask!=-1L && nearOrbit(world,edge)) publishOne(world,state,failure,edge,now);
        for (var player:world.getPlayers())
            BeltCatalogueSync.sendLunar(player,failure.eventId(),failure.tick(),edge,state.beltMask);
    }

    private static boolean nearOrbit(ServerWorld world,int edge) {
        double r=orbitRadius(edge);
        for (var player:world.getPlayers()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            if (Math.abs(player.getY()-ContinuumAltitudeProfile.MOON_BASE_Y-edge*.5)>112+APPROACH) continue;
            double x=player.getX()-ArchonMoon.CENTER_X, z=player.getZ()-ArchonMoon.CENTER_Z;
            if (Math.abs(Math.sqrt(x*x+z*z)-r)<=36+APPROACH) return true;
        }
        return false;
    }

    private static void publishOne(ServerWorld world,ArchonReactor.State state,
                                   ArchonReactor.Failure failure,int edge,long now) {
        int first=Math.floorMod(now/10,COUNT);
        for (int n=0;n<COUNT;n++) {
            int i=(first+n)%COUNT;
            if ((state.beltMask&(1L<<i))!=0) continue;
            var pose=pose(failure.eventId(),failure.tick(),edge,i,now);
            boolean nearby=false;
            for (var p:world.getPlayers()) {
                if (p.isAlive() && !p.isSpectator() && p.squaredDistanceTo(pose.centre())<=APPROACH*APPROACH) {
                    nearby=true;
                    break;
                }
            }
            if (!nearby) continue;
            var identity=id(failure.eventId(),i);
            if (BodySpatialIndex.find(world,identity).isPresent()) {
                state.reserveDebris(i);
                return;
            }
            if (!AsteroidOrbitSystem.debrisVolumeReady(world,pose,radius(i)+2)) continue;
            if (!state.reserveDebris(i)) return;
            try {
                var body=BlockBodyEntity.createLocal(world,design(i),pose.centre(),pose.rotation(),
                        pose.velocity(),pose.angularVelocity(),identity);
                body.addCommandTag(TAG+i);
            } catch (IllegalStateException | IllegalArgumentException rejected) {
                if (world.getEntity(identity)==null && BodySpatialIndex.find(world,identity).isEmpty())
                    state.releaseDebris(i);
                if (!state.beltWarning) DescentMod.LOGGER.warn("Lunar member {} waiting for a free volume",i,rejected);
                state.beltWarning=true;
            }
            return;
        }
    }
}
