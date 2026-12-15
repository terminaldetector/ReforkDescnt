package com.terminaldetector.drmd.world.geometry;

import com.terminaldetector.drmd.world.geometry.HybridMesh.Block;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class HybridSurfaceRayTest {
    private static HybridMesh.Neighbourhood patch(long mask, boolean rigid) {
        var blocks=new ArrayList<>(Collections.nCopies(27,Block.AIR));
        blocks.set(13,new Block(mask,!rigid,rigid,true,List.of(),HybridMesh.LogAxis.NONE,
                HybridMaterialPolicy.Relief.DENSE,rigid));
        return new HybridMesh.Neighbourhood(blocks);
    }

    @Test void allRenderedDiagonalsAndQuarterOwnersAreHitFromTheirActualNormals() {
        for (long mask : new long[]{-1L, 0xf7ff_ff7f_f7ff_ffffL, 0xccc0_fff0_0f3c_8031L}) {
            var mesh=new HybridMesh(patch(mask,false));
            var surface=new HybridCellRaster.Surface(mesh);
            int tested=0;
            for (var face:mesh.faces()) {
                var vertices=face.vertices();
                for (int i=1;i<3;i++) {
                    Point a=vertices.get(0).position(), b=vertices.get(i).position(), c=vertices.get(i+1).position();
                    var first=vector(a);
                    var normal=vector(b).subtract(first).crossProduct(vector(c).subtract(first)).normalize();
                    if (normal.lengthSquared()<.5) continue;
                    var center=first.add(vector(b)).add(vector(c)).multiply(1.0/3);
                    var start=center.add(normal.multiply(.005));
                    var ray=normal.multiply(-.01);
                    var hit=surface.trace(start.x,start.y,start.z,ray.x,ray.y,ray.z);
                    assertNotNull(hit);
                    assertEquals(.5,hit.fraction(),1e-8);
                    assertEquals(1,Long.bitCount(hit.owner()&mask));
                    assertEquals(1,normal.dotProduct(new Vec3d(hit.nx(),hit.ny(),hit.nz())),1e-8);
                    // Texture coordinates are the undeformed material lattice.
                    var lattice=vector(vertices.get(0).texturePosition()).add(vector(vertices.get(i).texturePosition()))
                            .add(vector(vertices.get(i+1).texturePosition())).multiply(1.0/3);
                    var side=Direction.values()[face.direction()];
                    int x=(int)Math.floor(lattice.x*4-side.getOffsetX()*1e-6);
                    int y=(int)Math.floor(lattice.y*4-side.getOffsetY()*1e-6);
                    int z=(int)Math.floor(lattice.z*4-side.getOffsetZ()*1e-6);
                    assertEquals(1L<<(16*y+4*z+x),hit.owner());
                    tested++;
                }
            }
            assertTrue(tested>20);
        }
    }

    private static Vec3d vector(Point p) { return new Vec3d(p.x(),p.y(),p.z()); }

    @Test void aGrazingRayCanClearAnOccupiedMovementVoxel() {
        var key=patch(-1L,false);
        var shape=BoundedHybridShape.from(key);
        double y=.935;
        assertTrue(shape.getBoundingBoxes().stream().anyMatch(b->b.maxY>y && b.minY<y));
        var start=new Vec3d(-1,y,.5);
        var end=new Vec3d(2,y,.5);
        assertNull(shape.raycast(start,end,BlockPos.ORIGIN));
        var mid=new Vec3d(.5,.5,.5);
        var inside=shape.raycast(mid,mid.add(.01,0,0),BlockPos.ORIGIN);
        assertNotNull(inside);
        assertTrue(inside.isInsideBlock());
        assertEquals(0,BoundedHybridShape.pickedCell(inside));
        assertNull(shape.raycast(start,start,BlockPos.ORIGIN));
    }

    @Test void translatedShapeAndHighWorldCoordinatesAgreeAtTheExactSurface() {
        var key=patch(-1L,false);
        var shape=BoundedHybridShape.from(key);
        var pos=new BlockPos(-29640000,523180,123);
        var start=Vec3d.of(pos).add(.5,2,.5);
        var end=start.add(0,-3,0);
        var at=shape.raycast(start,end,pos);
        var shifted=shape.offset(-1234,.5,23).offset(pos.getX()+1234,pos.getY()-.5,pos.getZ()-23);
        var offset=shifted.raycast(start,end,BlockPos.ORIGIN);
        assertNotNull(at);
        assertNotNull(offset);
        assertEquals(at.getPos(),offset.getPos());
        assertEquals(Direction.UP,at.getSide());
        assertEquals(.5+Math.sqrt(3)*.25,at.getPos().y-pos.getY(),1e-9);
        assertEquals(1,Long.bitCount(BoundedHybridShape.pickedCell(at)));
        assertEquals(BoundedHybridShape.pickedCell(at),BoundedHybridShape.pickedCell(offset));
        assertEquals(BoundedHybridShape.pickedCell(at),BoundedHybridShape.pickedCell(at.withSide(Direction.EAST)));
        assertNull(shape.raycast(start,start.add(0,-1,0),pos));
    }

    @Test void openTunnelAndReplacementDoNotReuseTheOldQuarter() {
        long opening=0xfL << 20;
        var full=BoundedHybridShape.from(patch(-1L,true));
        var cut=BoundedHybridShape.from(patch(~opening,true));
        var start=new Vec3d(-.5,.375,.375);
        var end=start.add(2,0,0);
        assertNotNull(full.raycast(start,end,BlockPos.ORIGIN));
        assertNull(cut.raycast(start,end,BlockPos.ORIGIN));
        var side=cut.raycast(new Vec3d(.375,.375,.375),new Vec3d(.375,.75,.375),BlockPos.ORIGIN);
        assertNotNull(side);
        assertEquals(1L<<37,BoundedHybridShape.pickedCell(side));
        assertEquals(Direction.DOWN,side.getSide());
    }

    @Test void pocketCanBePickedEvenIfTheRayEndsBeforeEnteringTheOwningBlock() {
        var rock=new Block(-1,true,false,true);
        var center=new BlockPos(-16,501000,-17);
        for (var side:Direction.values()) {
            var blocks=new ArrayList<>(Collections.nCopies(27,rock));
            int i=13-side.getOffsetX()-9*side.getOffsetY()-3*side.getOffsetZ();
            blocks.set(i,Block.AIR);
            var shape=BoundedHybridShape.from(new HybridMesh.Neighbourhood(blocks));
            var owner=center.offset(side);
            var start=Vec3d.ofCenter(center);
            var dir=Vec3d.of(side.getVector());
            var end=start.add(dir.multiply(.49));
            var miss=BlockHitResult.createMissed(end,side,center);
            var lookup=(java.util.function.Function<BlockPos,VoxelShape>)
                    pos->pos.equals(owner) ? shape : null;
            var hit=TerrainReach.nearer(start,end,miss,lookup);
            assertEquals(owner,hit.getBlockPos());
            assertEquals(Math.sqrt(3)*.25,start.distanceTo(hit.getPos()),1e-9);
            assertEquals(side.getOpposite(),hit.getSide());
            var blocker=new BlockHitResult(start.add(dir.multiply(.4)),side,center,false);
            assertSame(blocker,TerrainReach.nearer(start,end,blocker,lookup));
        }
    }

    @Test void extremeReliefAndTheFirstCutChangeTheNextRayInAllMaterials() {
        for (var material:List.of(HybridMaterialPolicy.Relief.LOAM,HybridMaterialPolicy.Relief.ROCK,
                HybridMaterialPolicy.Relief.DENSE_ROCK)) {
            var ground=new Block(-1,true,false,true,List.of(),HybridMesh.LogAxis.NONE,material);
            var blocks=new ArrayList<>(Collections.nCopies(27,ground));
            for(int i=18;i<27;i++) blocks.set(i,Block.AIR);
            var pos=new BlockPos(-17,501000,16);
            var from=Vec3d.of(pos).add(.375,1.3,.375);
            var to=from.add(0,-1,0);
            var plain=BoundedHybridShape.from(new HybridMesh.Neighbourhood(blocks));
            var surface=BoundedHybridShape.from(new HybridMesh.Neighbourhood(blocks,0xffff));
            var hit=surface.raycast(from,to,pos);
            assertNotNull(hit);
            assertEquals(pos.getY()+1-material.depth(),hit.getPos().y,1e-9);
            assertEquals(pos.getY()+1,plain.raycast(from,to,pos).getPos().y,1e-9);
            long removed=BoundedHybridShape.pickedCell(hit);
            assertEquals(1L<<53,removed);
            blocks.set(13,new Block(~removed,true,false,true,List.of(),HybridMesh.LogAxis.NONE,material));
            var cut=BoundedHybridShape.from(new HybridMesh.Neighbourhood(blocks,0xffff));
            var next=cut.raycast(from,to,pos);
            assertNotNull(next);
            assertEquals(1L<<37,BoundedHybridShape.pickedCell(next));
            assertTrue(next.getPos().y<hit.getPos().y);
        }
    }
}
