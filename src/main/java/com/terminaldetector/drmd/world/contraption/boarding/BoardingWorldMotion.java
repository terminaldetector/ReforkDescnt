package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.physics.collision.*;
import com.terminaldetector.drmd.world.access.*;
import com.terminaldetector.drmd.world.geometry.BoundedHybridShape;
import com.terminaldetector.drmd.world.geometry.NaturalGeometry;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import com.terminaldetector.drmd.world.geometry.OrganicBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.*;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.chunk.WorldChunk;
import java.util.*;

/** One bounded collision snapshot per motor tick. Unknown XYZ volumes are solid, never generated. */
public final class BoardingWorldMotion implements DynamicBodyAttachment.Motion {
    enum CaptureMode { WALK, HULL, FREE }
    record CaptureBounds(int x0,int x1,int y0,int y1,int z0,int z1,boolean uprightSweep) {
        CaptureBounds(int x0,int x1,int y0,int y1,int z0,int z1) {
            this(x0,x1,y0,y1,z0,z1,false);
        }

        // Only the body-free upright cast can drop boxes outside its sweep. Sliding
        // against world AABBs removes components and portal entry shortens the move.
        // A replay may reuse this snapshot at different fractional positions, so it
        // must retain the entire inner region shared by all matching capture keys.
        BodyBounds sweep(DynamicBodyAttachment.State state,double width,double height,boolean replay) {
            if(!uprightSweep)return null;
            if(replay)return new BodyBounds(new Vec3(x0+1,y0+1,z0+1),new Vec3(x1,y1,z1));
            var a=state.feet();
            var b=a.plus(state.velocity().scaled(.05));
            double r=width*.5+1e-7;
            return new BodyBounds(new Vec3(Math.min(a.x(),b.x())-r,Math.min(a.y(),b.y())-1e-7,Math.min(a.z(),b.z())-r),
                    new Vec3(Math.max(a.x(),b.x())+r,Math.max(a.y(),b.y())+height+1e-7,Math.max(a.z(),b.z())+r));
        }
    }
    private record ResidentCubes(int minX,int minY,int minZ,int sizeY,int sizeZ,
                                 boolean[] known,WorldChunk[] columns) {
        int index(int x,int y,int z) {
            return ((x-minX)*sizeY+y-minY)*sizeZ+z-minZ;
        }

        boolean hasShapeHalo(int x,int y,int z) {
            for(int cx=(x-1)>>4;cx<=(x+1)>>4;cx++)
                for(int cy=(y-1)>>4;cy<=(y+1)>>4;cy++)
                    for(int cz=(z-1)>>4;cz<=(z+1)>>4;cz++)
                        if(!known[index(cx,cy,cz)])return false;
            return true;
        }
    }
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
        return capture(player,state,replay,CaptureMode.WALK,null);
    }
    public static BoardingWorldMotion captureFlight(PlayerEntity player,DynamicBodyAttachment.State state,boolean replay) {
        return capture(player,state,replay,CaptureMode.HULL,null);
    }
    public static BoardingWorldMotion captureFlight(PlayerEntity player,DynamicBodyAttachment.State state,List<BodyMotion> hulls) {
        return capture(player,state,false,hulls.isEmpty()?CaptureMode.FREE:CaptureMode.HULL,null);
    }
    /** A correction can preview hull reactions and apply its result against the same captured world. */
    @Override public BoardingWorldMotion preview() {
        return replay ? this : new BoardingWorldMotion(player,clip,true,loading,flightReplayBounds);
    }
    @Override public double stepHeight() { return player.getStepHeight(); }
    @Override public Vec3 ambientGravity(Vec3 point) {
        var pull=com.terminaldetector.drmd.flight.FlightEnvironment.celestialPull(
                player.getWorld(),BoardingSystem.mc(point));
        return BoardingSystem.pure(pull).scaled(32);
    }
    /** Reuse only the previous read-only capture from the same synchronous packet replay. */
    public static BoardingWorldMotion captureFlightReplay(PlayerEntity player,DynamicBodyAttachment.State state,
                                                           List<BodyMotion> hulls,BoardingWorldMotion previous) {
        return capture(player,state,true,hulls.isEmpty()?CaptureMode.FREE:CaptureMode.HULL,previous);
    }
    static CaptureBounds captureBounds(DynamicBodyAttachment.State state,CaptureMode mode,double width,double height) {
        var p=state.feet();
        if(mode!=CaptureMode.WALK) {
            var delta=state.velocity().scaled(.05);
            // With no hull, the upright suit only translates. Sliding along an axis-aligned
            // world box removes a velocity component and cannot leave the original swept AABB.
            // Keep a block of overhang (fences, hybrid shapes) beyond every touched cell.
            // ResidentCubes still verifies a separate neighbour halo before each shape read.
            if(mode==CaptureMode.FREE && state.frame().equals(Quat.IDENTITY) && width<=2 && height<=2
                    && Math.max(Math.abs(delta.x()),Math.max(Math.abs(delta.y()),Math.abs(delta.z())))<=32) {
                double r=width*.5, pad=1.0000001;
                return new CaptureBounds(
                    MathHelper.floor(p.x()+Math.min(0,delta.x())-r-pad), MathHelper.floor(p.x()+Math.max(0,delta.x())+r+pad),
                    MathHelper.floor(p.y()+Math.min(0,delta.y())-pad), MathHelper.floor(p.y()+Math.max(0,delta.y())+height+pad),
                    MathHelper.floor(p.z()+Math.min(0,delta.z())-r-pad), MathHelper.floor(p.z()+Math.max(0,delta.z())+r+pad),true);
            }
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
                                                CaptureMode mode,BoardingWorldMotion previous) {
        var world=player.getWorld();
        if(!CubicAvailability.onWorldThread(world))throw new IllegalStateException("Passenger geometry requires the world thread");
        boolean flight=mode!=CaptureMode.WALK;
        var captureBounds=captureBounds(state,mode,player.getWidth(),player.getHeight());
        if(previous!=null&&previous.player==player&&captureBounds.equals(previous.flightReplayBounds))return previous;
        var sweep=captureBounds.sweep(state,player.getWidth(),player.getHeight(),replay);
        int x0=captureBounds.x0,x1=captureBounds.x1,y0=captureBounds.y0,y1=captureBounds.y1,z0=captureBounds.z0,z1=captureBounds.z1;
        var access=WorldAccess.of(world);var shapes=new ArrayList<BodyBounds>();
        boolean nativeFlight=flight&&access.backend()!=CubicAvailability.Backend.STOCK;
        var unknown=new ArrayList<BodyBounds>();
        int minX=(x0-1)>>4,minY=(y0-1)>>4,minZ=(z0-1)>>4;
        int maxX=(x1+1)>>4,maxY=(y1+1)>>4,maxZ=(z1+1)>>4;
        int sizeY=maxY-minY+1,sizeZ=maxZ-minZ+1,capacity=(maxX-minX+1)*sizeY*sizeZ;
        var available=new ResidentCubes(minX,minY,minZ,sizeY,sizeZ,new boolean[capacity],new WorldChunk[capacity]);
        for(int x=minX;x<=maxX;x++)for(int y=minY;y<=maxY;y++)for(int z=minZ;z<=maxZ;z++) {
            var cube=new D6ChunkPos(x,y,z);
            boolean within=CubicAvailability.withinHeight(world,cube);
            int index=available.index(x,y,z);
            // Only reuse these columns during this owner-thread capture. Replaying a saved
            // snapshot retains the resulting shapes, never the mutable chunk references.
            if(within)available.columns()[index]=CubicAvailability.fullColumnAt(world,cube);
            boolean full=within?available.columns()[index]!=null:!nativeFlight;
            available.known()[index]=full;
            // One-block halo protects collision-shape neighbour reads. This is a temporary
            // loading fence, not terrain: it must not consume the suit integrator momentum.
            if(nativeFlight&&!full)unknown.add(new BodyBounds(new Vec3(x*16.0-1,y*16.0-1,z*16.0-1),new Vec3(x*16.0+17,y*16.0+17,z*16.0+17)));
        }
        HybridTerrain.CollisionWindow terrain=null;
        boolean overflow=false;
        var pos=new BlockPos.Mutable();
        var context=ShapeContext.of(player);
        outer:for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++)for(int z=z0;z<=z1;z++) {
            pos.set(x,y,z);if(world.isOutOfHeightLimit(pos))continue;
            // Shape providers can read neighbours. Prove the whole one-block halo before asking.
            boolean known=available.hasShapeHalo(x,y,z);
            if(!known&&nativeFlight)continue;
            if(!known||!world.getWorldBorder().contains(pos)) {
                shapes.add(new BodyBounds(new Vec3(x,y,z),new Vec3(x+1,y+1,z+1)));continue;
            }
            var chunk=available.columns()[available.index(x>>4,y>>4,z>>4)];
            if(chunk==null){(nativeFlight?unknown:shapes).add(new BodyBounds(new Vec3(x,y,z),new Vec3(x+1,y+1,z+1)));continue;}
            var stateAt=chunk.getBlockState(pos);
            if(stateAt.isAir())continue;
            // HyRender clips every vertex, including rims, to [-.5,1.5].
            // Reject the whole domain before sampling 26 neighbours. Dynamic and
            // third-party shape providers retain their original overhang rules.
            if (sweep != null && !sweep.intersects(x-.5,y-.5,z-.5,x+1.5,y+1.5,z+1.5)
                    && (stateAt.getBlock() instanceof OrganicBlock || stateAt.getBlock() instanceof CarvedBlock
                    || NaturalGeometry.usesLiveShape(stateAt,world))) continue;
            VoxelShape shape;
            if (NaturalGeometry.usesLiveShape(stateAt,world)) {
                if(terrain==null) terrain=new HybridTerrain.CollisionWindow(world, q -> {
                    if(world.isOutOfHeightLimit(q))return net.minecraft.block.Blocks.AIR.getDefaultState();
                    var owner=available.columns()[available.index(q.getX()>>4,q.getY()>>4,q.getZ()>>4)];
                    return owner.getBlockState(q);
                },y0,y1,z0,z1);
                shape=terrain.shape(stateAt,pos);
            } else shape=stateAt.getCollisionShape(world,pos,context);
            appendBlockCollision(shapes,shape,x,y,z,sweep);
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

    static void appendBlockCollision(List<BodyBounds> shapes,VoxelShape shape,int x,int y,int z,BodyBounds sweep) {
        // The canonical full cube already represents one unit box. Avoid allocating
        // Minecraft's intermediate list and Box for every solid terrain block.
        if(shape==VoxelShapes.fullCube()) {
            if(sweep!=null&&!sweep.intersects(x,y,z,x+1.0,y+1.0,z+1.0))return;
            shapes.add(new BodyBounds(new Vec3(x,y,z),new Vec3(x+1.0,y+1.0,z+1.0)));
            return;
        }
        VoxelShapes.BoxConsumer add = (minX, minY, minZ, maxX, maxY, maxZ) -> {
            // Test the actual box, not the owning block. A fence, log or smoothed
            // raster may extend out of its cell into the sweep.
            if (sweep!=null&&!sweep.intersects(x+minX,y+minY,z+minZ,x+maxX,y+maxY,z+maxZ))return;
            if (maxX - minX > 1e-10 && maxY - minY > 1e-10 && maxZ - minZ > 1e-10) {
                shapes.add(new BodyBounds(new Vec3(x + minX, y + minY, z + minZ),
                        new Vec3(x + maxX, y + maxY, z + maxZ)));
            }
        };
        if (shape instanceof BoundedHybridShape hybrid) hybrid.forEachBoardingBox(add);
        else shape.forEachBox(add);
    }

    @Override public boolean canOrient(Vec3 feet,Quat frame){return clip.canOrient(feet,frame)&&(loading==null||loading.canOrient(feet,frame));}
    /** Compare only against unavailable sections, independently of solid collision response. */
    public boolean loadingBlocks(Vec3 feet, Vec3 displacement) {
        return loading != null && loading.clip(feet, Quat.IDENTITY, displacement)
                .minus(displacement).lengthSquared() > 1e-12;
    }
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
