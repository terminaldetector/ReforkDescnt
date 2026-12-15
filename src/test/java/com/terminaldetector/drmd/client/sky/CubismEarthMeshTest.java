package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.level.PlanetCoast;
import com.terminaldetector.drmd.world.level.PlanetScale;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CubismEarthMeshTest {
    private static final int N = 96;
    private static final long SALT = 0x42cd77e145L;

    @Test void bothTrianglesOfEveryQuadFaceOutwardsAtEveryScale() {
        for (var scale : PlanetScale.values()) {
            var mesh = CubismEarthMesh.build(scale, SALT);
            assertEquals(6 * N * N * 4, mesh.colours().length);
            assertEquals(mesh.colours().length * 3, mesh.positions().length);
            for (int i = 0; i < mesh.positions().length; i += 12) {
                assertTrue(outward(mesh.positions(), i, i+3, i+6));
                assertTrue(outward(mesh.positions(), i, i+6, i+9));
            }
        }
    }

    private static boolean outward(float[] p, int a, int b, int c) {
        double x=p[a], y=p[a+1], z=p[a+2];
        double ux=p[b]-x, uy=p[b+1]-y, uz=p[b+2]-z;
        double vx=p[c]-x, vy=p[c+1]-y, vz=p[c+2]-z;
        return (uy*vz-uz*vy)*x + (uz*vx-ux*vz)*y + (ux*vy-uy*vx)*z > 0;
    }

    private record Point(float x, float y, float z) {
        Point(float[] positions, int i) {
            this(positions[3*i], positions[3*i+1], positions[3*i+2]);
        }
    }
    private record Edge(Point a, Point b) {}

    private static void pair(Set<Edge> open, float[] xyz, int i, int j) {
        var a=new Point(xyz,i);
        var b=new Point(xyz,j);
        if (!open.remove(new Edge(b,a))) assertTrue(open.add(new Edge(a,b)));
    }

    @Test void allTwelveSeamsCloseExactlyAndSharedColoursMatch() {
        var mesh = CubismEarthMesh.build(PlanetScale.REALISM, SALT);
        float[] p = mesh.positions();
        var colours = new HashMap<Point,Integer>();
        var open = new HashSet<Edge>();
        for (int face=0;face<6;face++) for(int v=0;v<N;v++) for(int u=0;u<N;u++) {
            int i = 4*((face*N + v)*N + u);
            if (v==0) pair(open,p,i,i+1);
            if (u==N-1) pair(open,p,i+1,i+2);
            if (v==N-1) pair(open,p,i+2,i+3);
            if (u==0) pair(open,p,i+3,i);
            for (int k=i;k<i+4;k++) {
                int rgb=mesh.colours()[k];
                assertEquals(0,rgb >>> 24);
                var previous=colours.putIfAbsent(new Point(p,k),rgb);
                if (previous!=null) assertEquals(previous.intValue(),rgb);
            }
        }
        assertTrue(open.isEmpty());
        assertEquals(6*N*N + 2, colours.size());
    }

    @Test void geometryMatchesGeneratorAndSeasStayLevelOverVariableBathymetry() {
        var scale=PlanetScale.EXTREME;
        var mesh=CubismEarthMesh.build(scale,SALT);
        var p=mesh.positions();
        double r=scale.earthRadius();
        var waterColours=new HashSet<Integer>();
        int land=0;
        for (int i=0;i<mesh.colours().length;i+=4) {
            double x=p[3*i], y=p[3*i+1], z=p[3*i+2];
            double length=Math.sqrt(x*x+y*y+z*z);
            double h=PlanetCoast.height(scale,x*r/length,scale.earthCenterY()+y*r/length,z*r/length,0,SALT);
            assertEquals(Math.max(-PlanetCoast.SEA_DEPTH,h),length-r,.04);
            if (h < -2) waterColours.add(mesh.colours()[i]);
            if (h > 2) land++;
        }
        assertTrue(waterColours.size()>16);
        assertTrue(land>0);
        int north=12*((2*N+N/2)*N+N/2);
        assertEquals(0,p[north]);
        assertEquals(r+4.5,p[north+1]);
        assertEquals(0,p[north+2]);
    }

    @Test void adaptiveReliefIsWatertightAtAThreeFaceApproach() {
        var scale=PlanetScale.REALISM;
        double r=scale.earthRadius(), eye=(r+640)/Math.sqrt(3), c=r/Math.sqrt(3);
        var view=new CubismRelief.Focus(-eye,eye,eye,640);
        var mesh=CubismRelief.build(scale,SALT,view);
        float[] xyz=mesh.positions();
        // Directed edges must cancel pairwise, even between different depths.
        var open=new HashSet<Edge>();
        int faces=0;
        double smallest=Double.POSITIVE_INFINITY, highest=0;
        for (int i=0; i<mesh.count(); i+=3) {
            assertTrue(outward(xyz,3*i,3*i+3,3*i+6));
            for (int j=0;j<3;j++) {
                Point a=new Point(xyz,i+j), b=new Point(xyz,i+(j+1)%3);
                if (!open.remove(new Edge(b,a))) assertTrue(open.add(new Edge(a,b)));
                double x=a.x, y=a.y, z=a.z;
                double len=Math.sqrt(x*x+y*y+z*z);
                double elevation=PlanetCoast.height(scale,x*r/len,scale.earthCenterY()+y*r/len,z*r/len,0,SALT);
                assertEquals(Math.max(-PlanetCoast.SEA_DEPTH,elevation),len-r,.04);
                highest=Math.max(highest,len-r);
                if (Math.abs(x)>.99*r) faces |= x>0 ? 1 : 2;
                if (Math.abs(y)>.99*r) faces |= y>0 ? 4 : 8;
                if (Math.abs(z)>.99*r) faces |= z>0 ? 16 : 32;
                if (Math.abs(x+c)<256 && Math.abs(y-c)<256 && Math.abs(z-c)<256) {
                    double dx=x-b.x,dy=y-b.y,dz=z-b.z;
                    smallest=Math.min(smallest,Math.sqrt(dx*dx+dy*dy+dz*dz));
                }
            }
        }
        assertEquals(63,faces);
        assertTrue(open.isEmpty());
        assertTrue(highest>5);
        assertTrue(smallest<64);
    }

    @Test void nearbyMotionReusesReliefUntilTheViewpointHasMoved() {
        var start=new CubismRelief.Focus(0,129000,0,1000);
        assertTrue(start.covers(new CubismRelief.Focus(50,129000,-30,1000)));
        assertFalse(start.covers(new CubismRelief.Focus(0,130500,0,2500)));
        assertFalse(start.covers(new CubismRelief.Focus(129000,0,0,1000)));
    }
}
