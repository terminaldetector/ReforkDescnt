package com.terminaldetector.drmd.physics.collision;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;

/**
 * Scratch for one proposed body pose. All world collision boxes have the same
 * orientation in this local frame. Walk the existing BVH without a candidate
 * list and only construct an oriented box for a possible penetrating leaf.
 * No world, section or geometry survives the probe.
 */
public final class TerrainOverlapProbe {
    private static final double DEPTH = 1e-6;
    private final Quat inverse;
    private final Vec3 position, centre, x, y, z;
    private CompoundCollider section;
    private double x0, y0, z0, x1, y1, z1;
    private double cx, cy, cz, hx, hy, hz;
    private OrientedBox obstacle;
    private BodyBounds solid, world;
    private Vec3 normal;

    public TerrainOverlapProbe(Quat inverse, Vec3 position, Vec3 centre) {
        this.inverse = inverse;
        this.position = position;
        this.centre = centre;
        var rotation = inverse.normalized();
        x = rotation.rotate(new Vec3(1,0,0));
        y = rotation.rotate(new Vec3(0,1,0));
        z = rotation.rotate(new Vec3(0,0,1));
    }

    public void section(CompoundCollider section) {
        this.section = section;
        solid = world = null;
        normal = null;
    }

    public boolean hit() { return solid != null; }
    public BodyBounds solid() { return solid; }
    public BodyBounds world() { return world; }
    public Vec3 normal() { return normal; }

    /** Called directly by VoxelShape.forEachBox, including the cached 1/16 terrain raster. */
    public void visit(double ax, double ay, double az, double bx, double by, double bz) {
        if (hit()) return;
        double hx = (bx-ax)*.5, hy = (by-ay)*.5, hz = (bz-az)*.5;
        if (!(hx>0 && hy>0 && hz>0)) return;
        var c = inverse.rotate(new Vec3(ax+hx-position.x(),ay+hy-position.y(),az+hz-position.z())).plus(centre);
        double rx = Math.abs(x.x())*hx + Math.abs(y.x())*hy + Math.abs(z.x())*hz;
        double ry = Math.abs(x.y())*hx + Math.abs(y.y())*hy + Math.abs(z.y())*hz;
        double rz = Math.abs(x.z())*hx + Math.abs(y.z())*hy + Math.abs(z.z())*hz;
        x0=c.x()-rx; y0=c.y()-ry; z0=c.z()-rz;
        x1=c.x()+rx; y1=c.y()+ry; z1=c.z()+rz;
        if (!section.intersectsTerrainBounds(this)) return;
        cx=c.x(); cy=c.y(); cz=c.z();
        this.hx=hx; this.hy=hy; this.hz=hz;
        obstacle=null;
        solid=section.firstTerrainHit(this);
        if (hit()) world = new BodyBounds(new Vec3(ax,ay,az), new Vec3(bx,by,bz));
    }

    boolean intersects(BodyBounds box) {
        // The body's three axes are the first three tests of the exact SAT.
        // Keep a small guard below its threshold to allow for rounding at seams.
        double margin = DEPTH*.5;
        return x1 > box.min().x()+margin && x0 < box.max().x()-margin
            && y1 > box.min().y()+margin && y0 < box.max().y()-margin
            && z1 > box.min().z()+margin && z0 < box.max().z()-margin;
    }

    boolean penetrates(BodyBounds box) {
        if (obstacle==null) obstacle=new OrientedBox(new Vec3(cx,cy,cz),new Vec3(hx,hy,hz),inverse);
        var contact=OrientedBox.axisAligned(box).contact(obstacle,0).orElse(null);
        if (contact==null || contact.penetration()<=DEPTH) return false;
        normal=contact.normal();
        return true;
    }
}
