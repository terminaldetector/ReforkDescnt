package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.physics.collision.*;
import com.terminaldetector.drmd.world.access.*;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.*;
import java.util.*;

/** One bounded collision snapshot per motor tick. Unknown XYZ volumes are solid, never generated. */
public final class BoardingWorldMotion implements DynamicBodyAttachment.Motion {
    private record CaptureBounds(int x0,int x1,int y0,int y1,int z0,int z1) {}
    private final PlayerEntity player;
    private final OrientedCharacterClip clip;
    private final boolean replay;
    private final FlightLoadingClip loading;
    private final CaptureBounds flightReplayBounds;
    private BoardingWorldMotion(PlayerEntity player,OrientedCharacterClip clip,boolean replay,FlightLoadingClip loading,
                                CaptureBounds flightReplayBounds) {
        this.player=player;this.clip=clip;this.replay=replay;this.loading=loading;this.flightReplayBounds=flightReplayBounds;
    }
    public static BoardingWorldMotion capture(PlayerEntity player,DynamicBodyAttachment.State state,boolean replay) {
        return capture(player,state,replay,false,null);
    }
    public static BoardingWorldMotion captureFlight(PlayerEntity player,DynamicBodyAttachment.State state,boolean replay) {
        return capture(player,state,replay,true,null);
    }
    /** Reuse only the previous read-only capture from the same synchronous packet replay. */
    public static BoardingWorldMotion captureFlightReplay(PlayerEntity player,DynamicBodyAttachment.State state,BoardingWorldMotion previous) {
        return capture(player,state,true,true,previous);
    }
    private static CaptureBounds captureBounds(DynamicBodyAttachment.State state,boolean flight) {
        var p=state.feet();
        if(flight) {
            var delta=state.velocity().scaled(.05);
            // Extreme administrative speeds run into the snapshot fence instead of extending the capture.
            return new CaptureBounds(
                MathHelper.floor(p.x()+Math.min(0,Math.max(-32,delta.x()))-3), MathHelper.floor(p.x()+Math.max(0,Math.min(32,delta.x()))+3),
                MathHelper.floor(p.y()+Math.min(0,Math.max(-32,delta.y()))-3), MathHelper.floor(p.y()+Math.max(0,Math.min(32,delta.y()))+3),
                MathHelper.floor(p.z()+Math.min(0,Math.max(-32,delta.z()))-3), MathHelper.floor(p.z()+Math.max(0,Math.min(32,delta.z()))+3));
        }
        double reach=3+Math.min(3,state.velocity().length()*.05);
        return new CaptureBounds(MathHelper.floor(p.x()-reach),MathHelper.floor(p.x()+reach),
            MathHelper.floor(p.y()-reach),MathHelper.floor(p.y()+reach),
            MathHelper.floor(p.z()-reach),MathHelper.floor(p.z()+reach));
    }
    private static BoardingWorldMotion capture(PlayerEntity player,DynamicBodyAttachment.State state,boolean replay,
                                                boolean flight,BoardingWorldMotion previous) {
        var world=player.getWorld();
        if(!CubicAvailability.onWorldThread(world))throw new IllegalStateException("Passenger geometry requires the world thread");
        var captureBounds=captureBounds(state,flight);
        if(previous!=null&&previous.player==player&&captureBounds.equals(previous.flightReplayBounds))return previous;
        int x0=captureBounds.x0,x1=captureBounds.x1,y0=captureBounds.y0,y1=captureBounds.y1,z0=captureBounds.z0,z1=captureBounds.z1;
        var access=WorldAccess.of(world);var shapes=new ArrayList<BodyBounds>();
        boolean nativeFlight=flight&&access.backend()!=CubicAvailability.Backend.STOCK;
        var unknown=new ArrayList<BodyBounds>();
        var available=new HashMap<D6ChunkPos,Boolean>();
        for(int x=(x0-1)>>4;x<=(x1+1)>>4;x++)for(int y=(y0-1)>>4;y<=(y1+1)>>4;y++)for(int z=(z0-1)>>4;z<=(z1+1)>>4;z++) {
            var cube=new D6ChunkPos(x,y,z);
            boolean within=CubicAvailability.withinHeight(world,cube);
            boolean full=within?access.isVolumeAvailable(cube):!nativeFlight;available.put(cube,full);
            // One-block halo protects collision-shape neighbour reads. This is a temporary
            // loading fence, not terrain: it must not consume the suit integrator momentum.
            if(nativeFlight&&!full)unknown.add(new BodyBounds(new Vec3(x*16.0-1,y*16.0-1,z*16.0-1),new Vec3(x*16.0+17,y*16.0+17,z*16.0+17)));
        }
        boolean overflow=false;
        outer:for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++)for(int z=z0;z<=z1;z++) {
            var pos=new BlockPos(x,y,z);if(world.isOutOfHeightLimit(pos))continue;
            boolean known=true;
            // Shape providers can read neighbours. Prove the whole one-block halo before asking.
            for(int dx=-1;dx<=1&&known;dx+=2)for(int dy=-1;dy<=1&&known;dy+=2)for(int dz=-1;dz<=1;dz+=2)
                if(!available.getOrDefault(D6ChunkPos.ofBlock(x+dx,y+dy,z+dz),false)){known=false;break;}
            if(!known&&nativeFlight)continue;
            if(!known||!world.getWorldBorder().contains(pos)) {
                shapes.add(new BodyBounds(new Vec3(x,y,z),new Vec3(x+1,y+1,z+1)));continue;
            }
            var stateAt=access.readIfLoaded(pos);
            if(stateAt.isEmpty()){(nativeFlight?unknown:shapes).add(new BodyBounds(new Vec3(x,y,z),new Vec3(x+1,y+1,z+1)));continue;}
            if(stateAt.get().isAir())continue;
            var shape=stateAt.get().getCollisionShape(world,pos,ShapeContext.of(player));
            for(var b:shape.getBoundingBoxes())if(b.getLengthX()>1e-10&&b.getLengthY()>1e-10&&b.getLengthZ()>1e-10)
                shapes.add(new BodyBounds(new Vec3(x+b.minX,y+b.minY,z+b.minZ),new Vec3(x+b.maxX,y+b.maxY,z+b.maxZ)));
            if(shapes.size()>16000){overflow=true;break outer;}
        }
        var region=new Box(x0,y0,z0,x1+1,y1+1,z1+1);
        if(overflow){shapes.clear();shapes.add(bounds(region));}
        else for(var shape:world.getEntityCollisions(player,region))for(var box:shape.getBoundingBoxes())
            if(box.getLengthX()>1e-10&&box.getLengthY()>1e-10&&box.getLengthZ()>1e-10)shapes.add(bounds(box));
        // A checked move may not leave its captured world snapshot during substeps or correction.
        var fences=nativeFlight?unknown:shapes;
        fences.add(new BodyBounds(new Vec3(x0-1,y0-1,z0-1),new Vec3(x0,y1+2,z1+2)));
        fences.add(new BodyBounds(new Vec3(x1+1,y0-1,z0-1),new Vec3(x1+2,y1+2,z1+2)));
        fences.add(new BodyBounds(new Vec3(x0-1,y0-1,z0-1),new Vec3(x1+2,y0,z1+2)));
        fences.add(new BodyBounds(new Vec3(x0-1,y1+1,z0-1),new Vec3(x1+2,y1+2,z1+2)));
        fences.add(new BodyBounds(new Vec3(x0-1,y0-1,z0-1),new Vec3(x1+2,y1+2,z0)));
        fences.add(new BodyBounds(new Vec3(x0-1,y0-1,z1+1),new Vec3(x1+2,y1+2,z1+2)));
        return new BoardingWorldMotion(player,new OrientedCharacterClip(new CompoundCollider(shapes),player.getWidth(),player.getHeight()),
            replay,nativeFlight?new FlightLoadingClip(unknown,player.getWidth(),player.getHeight()):null,
            flight&&replay?captureBounds:null);
    }
    @Override public boolean canOrient(Vec3 feet,Quat frame){return clip.canOrient(feet,frame)&&(loading==null||loading.canOrient(feet,frame));}
    private DynamicBodyAttachment.Move checkedMove(Vec3 feet,Quat frame,Vec3 requested) {
        var limited=loading==null?requested:loading.clip(feet,frame,requested);
        var allowed=clip.move(feet,frame,limited);
        if(loading!=null&&loading.clip(feet,frame,allowed.displacement()).minus(allowed.displacement()).lengthSquared()>1e-16)
            allowed=new DynamicBodyAttachment.Move(new Vec3(0,0,0),List.of());
        return allowed;
    }
    /** Uses the same solid-world and loaded-volume sweep as the movement, without changing the player. */
    public boolean permitsFlightTo(Vec3 feet,Vec3 displacement) {
        return checkedMove(feet,Quat.IDENTITY,displacement).displacement().minus(displacement).lengthSquared()<1e-12;
    }
    @Override public DynamicBodyAttachment.Move move(Vec3 feet,Quat frame,Vec3 requested) {
        var allowed=checkedMove(feet,frame,requested);
        if(replay)return allowed;
        Vec3d before=player.getPos();
        var checked=allowed;
        BoardingPose.move(player,frame,()->player.move(MovementType.SELF,BoardingSystem.mc(checked.displacement())));
        return new DynamicBodyAttachment.Move(BoardingSystem.pure(player.getPos().subtract(before)),allowed.blockingNormals());
    }
    private static BodyBounds bounds(Box b){return new BodyBounds(new Vec3(b.minX,b.minY,b.minZ),new Vec3(b.maxX,b.maxY,b.maxZ));}
}
