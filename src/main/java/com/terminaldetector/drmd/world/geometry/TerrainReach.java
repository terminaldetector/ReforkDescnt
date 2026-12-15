package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.micro.CarvedBlock;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.RaycastContext;

import java.util.function.Function;

/** A curved bank or cave wall can reach beyond the block traversed by the
 * vanilla ray. Include the neighbouring owners for short, checked tool rays. */
public final class TerrainReach {
    private TerrainReach() {}

    /** Caller has established residency of the ray and a two-block border:
     * one for overhanging owners and one for their geometry snapshots. */
    public static BlockHitResult nearer(BlockView world, RaycastContext ray, BlockHitResult vanilla) {
        return nearer(ray.getStart(),ray.getEnd(),vanilla,pos -> {
            var state=world.getBlockState(pos);
            if (!(state.getBlock() instanceof OrganicBlock || state.getBlock() instanceof CarvedBlock
                    || NaturalGeometry.usesLiveShape(state,world))) return null;
            return ray.getBlockShape(state,world,pos);
        });
    }

    // Intersect the segment with X slabs, then Y slabs inside those ranges.
    // Each candidate is visited once and a long diagonal stays linear in reach.
    static BlockHitResult nearer(Vec3d from, Vec3d to, BlockHitResult vanilla,
                                 Function<BlockPos,VoxelShape> at) {
        if (vanilla.isInsideBlock()) return vanilla;
        boolean hasHit=vanilla.getType()==HitResult.Type.BLOCK;
        var end=hasHit ? vanilla.getPos() : to;
        var delta=end.subtract(from);
        var best=vanilla;
        double limit=delta.lengthSquared();
        if (!(limit>=1e-7 && limit<=64.01*64.01)) return best;
        var pos=new BlockPos.Mutable();
        for (int x=low(from.x,end.x);x<=high(from.x,end.x);x++) {
            double a=Math.max(0,enter(x,from.x,delta.x)), b=Math.min(1,exit(x,from.x,delta.x));
            if (b<a) continue;
            double ya=from.y+delta.y*a, yb=from.y+delta.y*b;
            for (int y=low(ya,yb);y<=high(ya,yb);y++) {
                double c=Math.max(a,enter(y,from.y,delta.y)), d=Math.min(b,exit(y,from.y,delta.y));
                if (d<c) continue;
                double za=from.z+delta.z*c, zb=from.z+delta.z*d;
                for (int z=low(za,zb);z<=high(za,zb);z++) {
                    pos.set(x,y,z);
                    if (hasHit && pos.equals(vanilla.getBlockPos())) continue;
                    if (!(at.apply(pos) instanceof BoundedHybridShape shape)) continue;
                    var box=shape.getBoundingBox();
                    if (box.minX>=0 && box.minY>=0 && box.minZ>=0 && box.maxX<=1
                            && box.maxY<=1 && box.maxZ<=1) continue;
                    var hit=shape.raycast(from,end,pos.toImmutable());
                    if (hit==null) continue;
                    double distance=from.squaredDistanceTo(hit.getPos());
                    if (distance<limit-1e-12) {
                        best=hit;
                        limit=distance;
                    }
                }
            }
        }
        return best;
    }

    private static int low(double a,double b) { return (int)Math.ceil(Math.min(a,b)-HybridCellRaster.MAX); }
    private static int high(double a,double b) { return (int)Math.floor(Math.max(a,b)-HybridCellRaster.MIN); }
    private static double enter(int cell,double from,double delta) {
        return delta==0 ? 0 : (cell+(delta>0 ? HybridCellRaster.MIN : HybridCellRaster.MAX)-from)/delta;
    }
    private static double exit(int cell,double from,double delta) {
        return delta==0 ? 1 : (cell+(delta>0 ? HybridCellRaster.MAX : HybridCellRaster.MIN)-from)/delta;
    }
}
