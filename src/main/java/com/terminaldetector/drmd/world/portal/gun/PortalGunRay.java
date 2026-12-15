package com.terminaldetector.drmd.world.portal.gun;

import com.terminaldetector.drmd.client.portal.PortalTransform;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.portal.PortalCrossing;
import com.terminaldetector.drmd.world.portal.PortalBeamPlan;
import com.terminaldetector.drmd.world.portal.mirror.*;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.hit.*;
import net.minecraft.util.math.*;
import net.minecraft.world.RaycastContext;
import java.util.*;

/** Server-side, resumable ray. Travel distance, direction and portal hops survive chunk waits. */
public final class PortalGunRay {
    public static final int MAX_HOPS=4;
    static final int SEGMENT=192;
    public record Result(BlockHitResult hit,boolean unavailable,int hops) {}
    private record Crossing(BlockPos pos,Vec3d point,Vec3d normal,double distance,UUID owner,int slot,BlockPos exit) {}
    private PortalGunRay() {}
    public static Result trace(ServerPlayerEntity player,Vec3d start,Vec3d direction) {
        return new Cursor(start,direction,true,0).advance(player);
    }
    static Result traceDirect(ServerPlayerEntity player,Vec3d start,Vec3d direction) {
        return new Cursor(start,direction,false,0).advance(player);
    }

    static final class Cursor {
        private Vec3d from,dir;
        private double remaining=PortalProjector.RANGE;
        private final boolean traverse;
        private final int colour;
        private Crossing transit;
        private int hops;
        private boolean draw=true;

        Cursor(Vec3d start,Vec3d direction,boolean traverse,int colour) {
            from=start;
            dir=direction.normalize();
            this.traverse=traverse;
            this.colour=colour;
        }
        Vec3d waitPoint(){return transit==null?from:Vec3d.ofCenter(transit.exit());}
        Vec3d lookAhead(){return transit==null?from.add(dir.multiply(Math.min(remaining,PortalBeamPlan.AHEAD))):waitPoint();}
        int travelled(){return (int)(PortalProjector.RANGE-remaining);}

        Result advance(ServerPlayerEntity player) {
            var world=player.getServerWorld();
            if(!world.getServer().isOnThread())return new Result(null,true,hops);
            if(!Double.isFinite(dir.lengthSquared()) || dir.lengthSquared()<.9)return new Result(null,false,hops);
            var access=WorldAccess.of(world);
            var registry=PortalGunState.get(world);
            var pairs=traverse?registry.pairs():List.<PortalGunState.Pair>of();
            // Every complete iteration spends SEGMENT distance or one hop. Never
            // cast a vanilla ray over a cube for which FULL has not been observed.
            while(remaining>1e-6) {
                if(transit!=null) {
                    var link=transit;
                    var pair=registry.pair(link.owner());
                    if(!link.pos().equals(pair.at(link.slot())) || !link.exit().equals(pair.at(3-link.slot())))
                        return new Result(null,false,hops);
                    var dest=access.readIfLoaded(link.exit());
                    if(dest.isEmpty())return new Result(null,true,hops);
                    if(!dest.get().isOf(ModWorldBlocks.PORTAL_PANEL)
                        || !(world.getBlockEntity(link.exit()) instanceof PortalPanelBlockEntity other)
                        || !other.ownedBy(link.owner(),3-link.slot())
                        || !PortalProjector.reconcile(world,link.exit(),dest.get(),other)
                        || !link.pos().equals(other.getLinkPartnerPos()))return new Result(null,false,hops);
                    Vec3d n=Vec3d.of(dest.get().get(PortalPanelBlock.FACING).getVector());
                    Vec3d src=PortalPanelBlock.projectedFace(link.pos(),link.normal());
                    Vec3d dst=PortalPanelBlock.projectedFace(link.exit(),n);
                    Vec3d mapped=vec(PortalTransform.transformPoint(pure(link.point()),pure(src),pure(link.normal()),pure(dst),pure(n),1));
                    dir=vec(PortalTransform.cameraRotation(pure(link.normal()),pure(n)).rotate(pure(dir))).normalize();
                    from=mapped.add(n.multiply(.002));
                    remaining-=.002;
                    transit=null;
                    draw=true;
                    if(remaining<=1e-6)break;
                }
                var centre=BlockPos.ofFloored(from);
                if(world.isOutOfHeightLimit(centre) || !world.getWorldBorder().contains(centre))return new Result(null,false,hops);
                double requested=Math.min(SEGMENT,remaining);
                Vec3d end=WorldEditSafety.loadedEnd(world,from,from.add(dir.multiply(requested)));
                double length=end.distanceTo(from);
                if(length<1e-7)return new Result(null,true,hops);
                var solid=world.raycast(new RaycastContext(from,end,RaycastContext.ShapeType.COLLIDER,RaycastContext.FluidHandling.NONE,player));
                boolean hit=solid.getType()==HitResult.Type.BLOCK;
                double closest=hit?solid.getPos().distanceTo(from):length;
                Crossing crossing=null;
                for(var pair:pairs) {
                    if(pair.blue()==null || pair.orange()==null)continue;
                    for(int slot=1;slot<=2;slot++) {
                        BlockPos pos=pair.at(slot);
                        var delta=Vec3d.ofCenter(pos).subtract(from);
                        double along=delta.dotProduct(dir);
                        if(along< -4 || along>closest+4 || delta.lengthSquared()-along*along>10)continue;
                        var state=access.readIfLoaded(pos);
                        if(state.isEmpty() || !state.get().isOf(ModWorldBlocks.PORTAL_PANEL)
                            || !(world.getBlockEntity(pos) instanceof PortalPanelBlockEntity be)
                            || !be.isLinked() || be.projectorOwner()==null || be.projectorSlot()!=slot
                            || !pair.equals(registry.pair(be.projectorOwner())))continue;
                        Vec3d normal=Vec3d.of(state.get().get(PortalPanelBlock.FACING).getVector());
                        double facing=dir.dotProduct(normal);
                        if(facing>=-1e-8)continue;
                        Vec3d plane=PortalPanelBlock.projectedFace(pos,normal);
                        double distance=plane.subtract(from).dotProduct(normal)/facing;
                        if(distance<1e-7 || distance>closest+1e-7)continue;
                        Vec3d point=from.add(dir.multiply(distance));
                        if(!PortalCrossing.withinFace(pure(point),pure(plane),pure(normal),PortalPanelBlock.HALF_SPAN-.125))continue;
                        closest=distance;
                        crossing=new Crossing(pos,point,normal,distance,be.projectorOwner(),slot,pair.at(3-slot));
                    }
                }
                if(colour!=0 && (draw || hit || crossing!=null) && length>.01) {
                    Vec3d to=crossing!=null?crossing.point():hit?solid.getPos().add(Vec3d.of(solid.getSide().getVector()).multiply(.12)):end;
                    PortalShotFx.segment(world,from,to,colour,crossing==null && hit);
                    draw=false;
                }
                if(crossing!=null) {
                    if(hops==MAX_HOPS)return new Result(null,false,hops);
                    hops++;
                    remaining-=crossing.distance();
                    transit=crossing;
                } else {
                    if(hit)return new Result(solid,false,hops);
                    from=end;
                    remaining-=length;
                    if(length+1e-7<requested)return new Result(null,true,hops);
                }
            }
            return new Result(null,false,hops);
        }
    }
    private static PortalTransform.Vec3 pure(Vec3d v){return new PortalTransform.Vec3(v.x,v.y,v.z);}
    private static Vec3d vec(PortalTransform.Vec3 v){return new Vec3d(v.x(),v.y(),v.z());}
}
