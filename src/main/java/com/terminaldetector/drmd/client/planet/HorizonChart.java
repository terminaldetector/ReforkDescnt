package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.world.level.PlanetCoast;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.store.SectionKey;
import com.terminaldetector.drmd.world.store.SurfaceChart;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/** Reuse the horizon's XZ tessellator in the dominant physical block axes.
 * The local Y origin continues to put the reference surface at 64. */
record HorizonChart(PlanetScale scale, SurfaceChart face, long salt) {
    Vec3d local(Vec3d point) {
        double dy = point.y-scale.earthCenterY();
        return new Vec3d(face.u(point.x,dy),scale.earthCenterY()+face.outward(point.x,dy,point.z),
                face.v(dy,point.z));
    }

    Vec3d world(double u,double h,double v) {
        double w=h-scale.earthCenterY();
        return new Vec3d(face.x(u,w),scale.earthCenterY()+face.y(u,w,v),face.z(w,v));
    }

    void rotate(Matrix4f view) {
        if (face==SurfaceChart.NORTH) return;
        // The field shader already subtracts the local eye. Only transform
        // its difference vector, never introduce a second camera translation.
        view.mul(new Matrix4f()
                .m00((float)face.x(1,0)).m01((float)face.y(1,0,0)).m02(0)
                .m10((float)face.x(0,1)).m11((float)face.y(0,1,0)).m12((float)face.z(1,0))
                .m20(0).m21((float)face.y(0,0,1)).m22((float)face.z(0,1)));
    }

    long key(int u,int v) {
        return face.key(scale,SectionKey.sectionOf(u,0),SectionKey.sectionOf(v,0));
    }

    float project(int u,int v,double elevation) {
        if (elevation == SurfaceSection.NO_HEIGHT) return SurfaceSection.NO_HEIGHT;
        double w = SurfaceChart.outwardAt(scale,u,v,elevation);
        if (w == 0) return SurfaceSection.NO_HEIGHT;
        float top = (float)(scale.earthCenterY()+w);
        return top==SurfaceSection.NO_HEIGHT ? Math.nextUp(top) : top;
    }

    float estimate(int u, int v, double elevation) {
        return elevation == SurfaceSection.NO_HEIGHT ? SurfaceSection.NO_HEIGHT
                : project(u,v,Math.max(-PlanetCoast.SEA_DEPTH,elevation));
    }

    float height(SurfaceSection tile, int u, int v) {
        int i=SectionKey.cellInSection(u,0), j=SectionKey.cellInSection(v,0);
        if (tile!=null && tile.known(i,j)) return project(u,v,tile.reliefY(i,j));
        return estimate(u,v,face.elevation(scale,salt,u,v));
    }
}
