package com.terminaldetector.drmd.client.render.terrain;

import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.world.geometry.HybridMesh.Point;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HybridLightingTest {
    private static Point area(HybridMesh.Face face,int i,int j) {
        var a=face.vertices().get(0).position();
        var b=face.vertices().get(i).position();
        var c=face.vertices().get(j).position();
        return new Point((b.y()-a.y())*(c.z()-a.z())-(b.z()-a.z())*(c.y()-a.y()),
                (b.z()-a.z())*(c.x()-a.x())-(b.x()-a.x())*(c.z()-a.z()),
                (b.x()-a.x())*(c.y()-a.y())-(b.y()-a.y())*(c.x()-a.x()));
    }

    private static void verifyDirectionalCache(HybridMesh.Face face) {
        var facet = HybridLighting.Facet.prepare(face);
        if (facet == null) {
            // Degenerate faces take the existing triangle path.
            var a = area(face,1,2);
            var b = area(face,2,3);
            assertTrue(a.x()*a.x()+a.y()*a.y()+a.z()*a.z() < 1e-20
                    || b.x()*b.x()+b.y()*b.y()+b.z()*b.z() < 1e-20);
            return;
        }
        int[] order = facet.split() ? new int[]{0,1,2,0,2,3} : new int[]{0,1,2,3};
        for (int i = 0; i < order.length; i++) {
            var cross = i < 3 ? area(face,1,2) : area(face,2,3);
            var n = face.vertices().get(order[i]).normal();
            double length = Math.sqrt(cross.x()*cross.x()+cross.y()*cross.y()+cross.z()*cross.z());
            if (cross.x()*n.x()+cross.y()*n.y()+cross.z()*n.z() <= .15*length)
                n = new Point(cross.x()/length,cross.y()/length,cross.z()/length);
            assertEquals(HybridLighting.packNormal(n.x(),n.y(),n.z()), facet.normal(i));
            for (int tint : new int[]{0xffffff,0x387713})
                assertEquals(HybridLighting.shade(tint,n.x(),n.y(),n.z()), facet.tint(tint,i));
        }
    }

    @Test void quarterPatchesOnAllOneStepLedgesKeepBothTriangleNormals() {
        var earth=new HybridMesh.Block(-1,true,false,true);
        int packed=0, split=0, smooth=0;
        for (int mask=0;mask<256;mask++) {
            var blocks=new ArrayList<HybridMesh.Block>(27);
            int bit=1;
            for(int y=-1;y<=1;y++) for(int z=-1;z<=1;z++) for(int x=-1;x<=1;x++) {
                boolean ground=y<0 || y==0 && (x==0 && z==0 || (mask & bit)!=0);
                if (y==0 && (x!=0 || z!=0)) bit<<=1;
                blocks.add(ground ? earth : HybridMesh.Block.AIR);
            }
            var faces=new HybridMesh(new HybridMesh.Neighbourhood(blocks)).faces();
            if (mask==255) {
                assertEquals(1,faces.size());
                assertTrue(HybridLighting.canPackQuad(faces.getFirst()));
            }
            for(var face:faces) {
                verifyDirectionalCache(face);
                if (HybridLighting.canPackQuad(face)) {
                    packed++;
                    var first=area(face,1,2);
                    var second=area(face,2,3);
                    assertEquals(first.x(),second.x(),0);
                    assertEquals(first.y(),second.y(),0);
                    assertEquals(first.z(),second.z(),0);
                } else if (HybridLighting.sharesSmoothDiagonal(face)) {
                    smooth++;
                    for (var v : java.util.List.of(0,2,3)) {
                        var n=face.vertices().get(v).normal();
                        for (var a:java.util.List.of(area(face,1,2),area(face,2,3))) {
                            assertTrue(a.x()*n.x()+a.y()*n.y()+a.z()*n.z() >
                                    .15*Math.sqrt(a.x()*a.x()+a.y()*a.y()+a.z()*a.z()));
                        }
                    }
                } else split++;
            }
        }
        assertTrue(packed>0 && smooth>0 && split>0);
    }

    @Test void diagonalReusesOnlyPositionTextureAndLightAtEveryStride() {
        for(int stride:new int[]{8,9,14}) {
            int[] first=new int[4*stride], second=new int[4*stride];
            for(int i=0;i<first.length;i++) {
                first[i]=i+1;
                second[i]=-i-1;
            }
            HybridLighting.copyDiagonal(first,second,0,stride);
            HybridLighting.copyDiagonal(first,second,1,stride);
            for(int i=0;i<second.length;i++) {
                int slot=i%stride;
                boolean shared=i<2*stride && slot!=3 && slot<7;
                int expected=shared ? first[(i<stride ? 0 : 2)*stride+slot] : -i-1;
                assertEquals(expected,second[i]);
            }
        }
    }

    @Test void evenAShallowBendKeepsItsOwnDiagonal() {
        var up=new Point(0,1,0);
        var vertices=new ArrayList<HybridMesh.Vertex>();
        for(var p:java.util.List.of(up,new Point(0,1,1),new Point(1,1,1),new Point(1,Math.nextDown(1d),0))) {
            vertices.add(new HybridMesh.Vertex(p,p,up));
        }
        assertFalse(HybridLighting.canPackQuad(new HybridMesh.Face(1,vertices)));
    }

    @Test void packedLightIsBitExactWithIndependentTrilinearChannelsAtAllQuarterSites() {
        var random=new java.util.Random(393207);
        for (int trial=0;trial<64;trial++) {
            int[] samples=new int[27];
            for(int i=0;i<27;i++) samples[i]=random.nextInt()&0x00ff00ff;
            var lighting=new HybridLighting((x,y,z)->samples[(y+1)*9+(z+1)*3+x+1]);
            int[] sky=new int[8], block=new int[8];
            for (int i=0;i<8;i++) {
                int origin=(i&1)+((i&2)>>1)*3+(i>>2)*9;
                for (int offset:new int[]{0,1,3,4,9,10,12,13}) {
                    int packed=samples[origin+offset];
                    sky[i]=Math.max(sky[i],packed>>>16);
                    block[i]=Math.max(block[i],packed&255);
                }
            }
            for (int x=0;x<=4;x++) for (int y=0;y<=4;y++) for (int z=0;z<=4;z++) {
                var p=new Point(x*.25,y*.25,z*.25);
                int reference=(interpolate(sky,p)<<16)|interpolate(block,p);
                assertEquals(reference,lighting.light(p));
            }
        }
    }

    private static int interpolate(int[] values,Point p) {
        double sum=0;
        for (int i=0;i<8;i++)
            sum+=values[i]*((i&1)==0?1-p.x():p.x())*((i&4)==0?1-p.y():p.y())*((i&2)==0?1-p.z():p.z());
        return (int)Math.round(sum);
    }

    @Test void sharedEdgesRetainBothChannelsEvenWhenTheOwnerIsCompletelyDark() {
        HybridLighting.Sampler sample = (x,y,z) -> y!=1 ? 0 : x==0 ? 0xe00000 : x==1 ? 0x00a0 : 0;
        var left = new HybridLighting(sample);
        var right = new HybridLighting((x,y,z) -> sample.light(x+1,y,z));
        for (int z=0;z<=4;z++) {
            int light=left.light(new Point(1,1,z*.25));
            assertEquals(0xe000a0,light);
            assertEquals(light,right.light(new Point(0,1,z*.25)));
        }
    }

    @Test void darkSamplesAreCachedAndSubdividingAQuarterPatchNeverRepeatsWorldQueries() {
        int[] reads={0};
        var dark = new HybridLighting((x,y,z) -> { reads[0]++; return 0; });
        for(int x=0;x<=4;x++) for(int y=0;y<=4;y++) for(int z=0;z<=4;z++)
            assertEquals(0,dark.light(new Point(x*.25,y*.25,z*.25)));
        assertEquals(27,reads[0]);
        double n=Math.sqrt(.5);
        assertEquals(0xcccccc,HybridLighting.shade(0xffffff,n,n,0));
        assertEquals(0x704028,HybridLighting.shade(0x704028,0,1,0));
    }
}
