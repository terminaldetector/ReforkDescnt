package com.terminaldetector.drmd;

import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.geometry.HybridMaterialPolicy.Relief;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class HybridMeshTest {
    private static final HybridMesh.Block SOFT=new HybridMesh.Block(-1,true,false,true);
    private static final HybridMesh.Block HARD=new HybridMesh.Block(-1,false,true,true);
    interface Field { HybridMesh.Block at(int x,int y,int z); }
    private static HybridMesh mesh(Field f,int x,int y,int z) {
        var blocks=new ArrayList<HybridMesh.Block>();
        for(int dy=-1;dy<=1;dy++) for(int dz=-1;dz<=1;dz++) for(int dx=-1;dx<=1;dx++)
            blocks.add(f.at(x+dx,y+dy,z+dz));
        return new HybridMesh(new HybridMesh.Neighbourhood(blocks));
    }
    @Test void rigidCubeHasSixMergedFacesWithOutwardWinding() {
        var m=mesh((x,y,z)-> x==0&&y==0&&z==0?HARD:HybridMesh.Block.AIR,0,0,0);
        assertEquals(6,m.faces().size());
        for(var f:m.faces()) assertOutward(f);
        assertEquals(new HybridMesh.Point(0,0,0),m.vertex(0,0,0));
        assertEquals(new HybridMesh.Point(1,1,1),m.vertex(4,4,4));
    }
    @Test void organicCubeActuallyMovesGeometryAndCollider() {
        var m=mesh((x,y,z)-> x==0&&y==0&&z==0?SOFT:HybridMesh.Block.AIR,0,0,0);
        assertEquals(new HybridMesh.Point(.25,.25,.25),m.vertex(0,0,0));
        assertEquals(new HybridMesh.Point(.75,.75,.75),m.vertex(4,4,4));
        // Corners stay fixed, the new face midpoint lies on the circumsphere.
        assertEquals(.5-Math.sqrt(3)/4,m.collisionBounds().stream().mapToDouble(HybridMesh.Bounds::minX).min().orElseThrow(),1e-12);
        assertEquals(96,m.faces().size());
        for(var f:m.faces()) assertOutward(f);
    }
    @Test void flatGroundRemainsFlatAndHasNoInternalFaces() {
        var m=mesh((x,y,z)->y<=0?SOFT:HybridMesh.Block.AIR,0,0,0);
        assertEquals(1,m.faces().size(),"flat natural ground is merged rather than multiplying every face sixteen-fold");
        for(var f:m.faces()) {
            assertEquals(1,f.direction());
            for(var v:f.vertices()) assertEquals(1,v.position().y(),1e-12);
        }
    }
    @Test void rigidBuildingPinsTheWholeSharedBoundary() {
        var m=mesh((x,y,z)->x==0&&y==0&&z==0?SOFT:x==1&&y==0&&z==0?HARD:HybridMesh.Block.AIR,0,0,0);
        for(int y=0;y<=4;y++) for(int z=0;z<=4;z++)
            assertEquals(new HybridMesh.Point(1,y*.25,z*.25),m.vertex(4,y,z));
        assertTrue(m.faces().stream().noneMatch(f->f.direction()==5));
    }
    @Test void wholeFaceShortcutKeepsTheExactApertureAgainstAPartialNeighbour() {
        long cut=MicroGrid.build((x,y,z)->x!=0 || y!=1 || z!=2);
        var neighbour=new HybridMesh.Block(cut,true,false,true);
        var m=mesh((x,y,z)->y==0 && z==0 && x==0?SOFT:
                y==0 && z==0 && x==1?neighbour:HybridMesh.Block.AIR,0,0,0);
        var face=m.faces().stream().filter(f->f.direction()==5).toList();
        assertEquals(1,face.size());
        var corners=face.getFirst().vertices();
        for (var v:corners) {
            var t=v.texturePosition();
            assertEquals(1,t.x());
            assertTrue(t.y()==.25 || t.y()==.5);
            assertTrue(t.z()==.5 || t.z()==.75);
            assertEquals(m.vertex(4,(int)(4*t.y()),(int)(4*t.z())),v.position());
        }
        assertOutward(face.getFirst());
    }

    @Test void quarterCellTunnelSurvivesInMeshAndCollision() {
        long mask=MicroGrid.FULL;
        for(int x=0;x<4;x++) mask=MicroGrid.clear(mask,x,1,1);
        final long damaged=mask;
        var m=mesh((x,y,z)->x==0&&y==0&&z==0?new HybridMesh.Block(damaged,true,false,true):HybridMesh.Block.AIR,0,0,0);
        assertEquals(60,m.collisionBounds().size());
        var centre=m.vertex(2,1,1);
        double tx=.5,ty=centre.y()+.0625,tz=centre.z()+.0625;
        assertFalse(m.collisionBounds().stream().anyMatch(b -> tx>b.minX()&&tx<b.maxX()&&ty>b.minY()&&ty<b.maxY()&&tz>b.minZ()&&tz<b.maxZ()));
        for(int direction:new int[]{0,1,2,3}) {
            double plane=direction%2==0?.5:.25;
            assertTrue(m.faces().stream().anyMatch(f->f.direction()==direction && f.vertices().stream().allMatch(v->
                Math.abs((direction<2?v.texturePosition().y():v.texturePosition().z())-plane)<1e-12)),
                "the cut retains its actual interior wall in direction "+direction);
        }
    }
    @Test void sharedVerticesMatchAcrossAllAxesAndNegativeSectionBoundaries() {
        var looseSoil = new HybridMesh.Block(-1, true, false, true, java.util.List.of(), HybridMesh.LogAxis.NONE, Relief.SOFT);
        var hardRock = new HybridMesh.Block(-1, true, false, true, java.util.List.of(), HybridMesh.LogAxis.NONE, Relief.HARD);
        Random random=new Random(71329);
        for(int run=0;run<80;run++) {
            long seed=random.nextLong();
            Field field=(x,y,z)-> {
                if (y == -16 && z == -16 && x == -16) return looseSoil;
                if (x == -15 && y == -16 && z == -16 || x == -16 && y == -15 && z == -16
                        || x == -16 && y == -16 && z == -15) return hardRock;
                long h=(x*73856093L ^ y*19349663L ^ z*83492791L)^seed;
                return (h&3)==0?HybridMesh.Block.AIR:(h&3)==1?HARD:(h&3)==2?looseSoil:hardRock;
            };
            var a=mesh(field,-16,-16,-16);
            for(int axis=0;axis<3;axis++) {
                var b=mesh(field,-16+(axis==0?1:0),-16+(axis==1?1:0),-16+(axis==2?1:0));
                for(int u=0;u<=4;u++) for(int v=0;v<=4;v++) {
                    var p=axis==0?a.vertex(4,u,v):axis==1?a.vertex(u,4,v):a.vertex(u,v,4);
                    var q=axis==0?b.vertex(0,u,v):axis==1?b.vertex(u,0,v):b.vertex(u,v,0);
                    assertEquals(p.x(),q.x()+(axis==0?1:0),1e-12);
                    assertEquals(p.y(),q.y()+(axis==1?1:0),1e-12);
                    assertEquals(p.z(),q.z()+(axis==2?1:0),1e-12);
                }
            }
        }
    }
    @Test void buriedSolidHasNoMeshAndCanUseVanillaCubeCollision() {
        var buried = mesh((x,y,z) -> SOFT, 0,0,0);
        assertTrue(buried.faces().isEmpty());
        assertSame(net.minecraft.util.shape.VoxelShapes.fullCube(),
                com.terminaldetector.drmd.world.geometry.BoundedHybridShape.from(buried));

        var exposed = mesh((x,y,z) -> y == 1 ? HybridMesh.Block.AIR : SOFT, 0,0,0);
        assertEquals(1, exposed.faces().size());
        assertSame(net.minecraft.util.shape.VoxelShapes.fullCube(),
                com.terminaldetector.drmd.world.geometry.BoundedHybridShape.from(exposed));
    }

    @Test void slopeNormalsAgreeAcrossAChunkBoundary() {
        Field slope = (x,y,z) -> y <= (z < 0 ? 0 : 1) ? SOFT : HybridMesh.Block.AIR;
        var left = mesh(slope, -1,1,0);
        var right = mesh(slope, 0,1,0);
        var a = normalAt(left, 1);
        var b = normalAt(right, 0);
        assertEquals(a, b);
        assertTrue(a.y() > .1 && a.z() < -.1, "The lip shades continuously into the cliff");
    }

    @Test void distantDamageAndBranchesDoNotPutAFlatShadingSeamAcrossTheNextSection() {
        for (var detail : java.util.List.of(
                new HybridMesh.Block(MicroGrid.clear(-1,0,0,0), true, false, true),
                new HybridMesh.Block(-1, true, false, true, java.util.List.of(), HybridMesh.LogAxis.Y))) {
            Field slope = (x,y,z) -> x == -2 && y == 1 && z == 0 ? detail
                    : y <= (z < 0 ? 0 : 1) ? SOFT : HybridMesh.Block.AIR;
            var a = normalAt(mesh(slope, -1,1,0), 1);
            var b = normalAt(mesh(slope, 0,1,0), 0);
            assertEquals(b, a);
            assertTrue(a.y() > .1 && a.z() < -.1);
        }
    }

    @Test void aThinCutRimOnlyReceivesQuarterScaleRelaxation() {
        long rim = MicroGrid.build((x,y,z) -> x == 0 && y == 0);
        var cut = new HybridMesh.Block(rim, true, false, true);
        Field ridge = (x,y,z) -> x == 0 && y == 0 ? cut : HybridMesh.Block.AIR;
        var a = mesh(ridge, 0,0,-1);
        var b = mesh(ridge, 0,0,0);
        var edge = b.vertex(0,0,0);
        assertTrue(edge.x() > 0 && edge.x() < MicroGrid.CELL_SIZE / 2);
        assertEquals(edge.x(), a.vertex(0,0,4).x(), 1e-12);
        assertEquals(edge.y(), a.vertex(0,0,4).y(), 1e-12);
        assertEquals(edge.z() + 1, a.vertex(0,0,4).z(), 1e-12);
        assertEquals(Long.bitCount(rim), b.collisionCells().size());
        assertTrue(b.collisionBounds().stream().allMatch(box -> box.maxX() <= MicroGrid.CELL_SIZE));
    }

    @Test void aConnectedStepUsesItsSharedMaterialProfileAcrossTheSectionPlane() {
        double previous = Double.POSITIVE_INFINITY;
        for (var relief : new Relief[]{Relief.SOFT, Relief.DENSE, Relief.HARD}) {
            var cliff = new HybridMesh.Block(-1, true, false, true, java.util.List.of(), HybridMesh.LogAxis.NONE, relief);
            Field surface = (x,y,z) -> y <= (z < 0 ? 0 : 1) ? cliff : HybridMesh.Block.AIR;
            var left = mesh(surface, -1,1,0);
            var right = mesh(surface, 0,1,0);
            var top = left.vertex(4,4,0);
            assertEquals(top.z(), right.vertex(0,4,0).z(), 1e-12);
            assertEquals(1 - top.y(), top.z(), 1e-12);
            assertTrue(top.z() > .15 && top.z() < previous, "Hard rock retains a sloped ledge");
            previous = top.z();
        }
    }

    @Test void theShelfCurvesIntoTheStepOnBothSidesOfASectionAndInTheCollider() {
        Field slope=(x,y,z)->y<=(z<0?0:1)?SOFT:HybridMesh.Block.AIR;
        var left=mesh(slope,-1,1,0);
        var right=mesh(slope,0,1,0);
        var middle=left.vertex(4,4,2);
        double chord=(left.vertex(4,4,0).y()+left.vertex(4,4,4).y())*.5;
        assertTrue(middle.y()>chord+.02 && middle.y()<1);
        assertEquals(middle.y(),right.vertex(0,4,2).y(),1e-12);
        assertEquals(middle.z(),right.vertex(0,4,2).z(),1e-12);
        assertTrue(left.faces().stream().flatMap(f->f.vertices().stream()).anyMatch(v->v.position().equals(middle)));
        assertTrue(left.collisionCells().stream().anyMatch(c->c.vertices().contains(middle)));
        assertTrue(left.faces().stream().filter(f->f.direction()==1).count()<=4,
                "strip merging keeps the flat direction cheap");
    }

    private static HybridMesh.Point normalAt(HybridMesh mesh, int x) {
        return mesh.faces().stream().filter(face -> face.direction() == 1)
                .flatMap(face -> face.vertices().stream())
                .filter(vertex -> vertex.texturePosition().equals(new HybridMesh.Point(x,1,0)))
                .findFirst().orElseThrow().normal();
    }

    @Test void everyCornerPatternProducesFiniteNonInvertedCells() {
        for(int pattern=0;pattern<256;pattern++) {
            final int bits=pattern;
            var m=mesh((x,y,z)-> x==0&&y==0&&z==0?SOFT:
                x>=0&&y>=0&&z>=0&&(bits&(1<<((y*2+z)*2+x)))!=0?SOFT:HybridMesh.Block.AIR,0,0,0);
            for(var b:m.collisionBounds()) {
                assertTrue(Double.isFinite(b.minX()) && Double.isFinite(b.maxX()));
                assertTrue(b.maxX()>b.minX() && b.maxY()>b.minY() && b.maxZ()>b.minZ());
            }
            for(var f:m.faces()) assertOutward(f);
        }
    }
    private static void assertOutward(HybridMesh.Face f) {
        var a=f.vertices().get(0).position();var b=f.vertices().get(1).position();var c=f.vertices().get(2).position();
        double ux=b.x()-a.x(),uy=b.y()-a.y(),uz=b.z()-a.z(),vx=c.x()-a.x(),vy=c.y()-a.y(),vz=c.z()-a.z();
        double axis=f.direction()<2?uz*vx-ux*vz:f.direction()<4?ux*vy-uy*vx:uy*vz-uz*vy;
        assertTrue(axis*(f.direction()%2==0?-1:1)>0,"outward non-degenerate face "+f.direction());
    }
}
