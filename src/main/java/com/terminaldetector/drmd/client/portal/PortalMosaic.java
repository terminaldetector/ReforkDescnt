package com.terminaldetector.drmd.client.portal;

import com.terminaldetector.drmd.client.portal.MirrorScanner.PortalFace;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import net.minecraft.util.math.Vec3d;
import java.util.*;

/** Coplanar tiles with one rigid mapping share a single virtual camera.
 * Keep separate depth masks so missing tiles remain actual holes. */
record PortalMosaic(List<PortalFace> faces,List<Vec3[]> masks) {
    private record Mapping(Vec3 normal,Vec3 out,long plane,long x,long y,long z) {}
    private static Vec3 point(Vec3d p){return new Vec3(p.x,p.y,p.z);}
    private static Mapping key(PortalFace face) {
        Vec3 n=point(face.normal()), out=point(face.destNormal()), origin=point(face.planePoint());
        var translation=point(face.destPoint()).minus(PortalTransform.cameraRotation(n,out).rotate(origin));
        // Axial rotations map the half-block lattice back onto itself.
        return new Mapping(n,out,Math.round(2*origin.dot(n)),Math.round(2*translation.x()),
                Math.round(2*translation.y()),Math.round(2*translation.z()));
    }

    static PortalMosaic single(PortalFace face){return build(List.of(face));}

    static List<PortalMosaic> collect(List<PortalFace> faces) {
        var views=new ArrayList<PortalMosaic>();
        var tiles=new LinkedHashMap<Mapping,List<PortalFace>>();
        for(var face:faces) {
            if(face.tile())tiles.computeIfAbsent(key(face),k->new ArrayList<>()).add(face);
            else views.add(single(face));
        }
        for(var group:tiles.values())views.add(build(List.copyOf(group)));
        return List.copyOf(views);
    }

    private static PortalMosaic build(List<PortalFace> group) {
        var polygons=new ArrayList<Vec3[]>(group.size());
        for(var face:group) {
            var n=point(face.normal());
            polygons.add(MirrorScreenBounds.faceCorners(point(face.planePoint()).plus(n.scaled(.002)),n,
                    face.tile()?1:face.faceSize()-.25));
        }
        return new PortalMosaic(group,List.copyOf(polygons));
    }

    PortalFace nearest(Vec3d eye) {
        PortalFace nearest=faces.getFirst();
        double best=eye.squaredDistanceTo(nearest.planePoint());
        for(int i=1;i<faces.size();i++) {
            var face=faces.get(i);double d=eye.squaredDistanceTo(face.planePoint());
            if(d<best){nearest=face;best=d;}
        }
        return nearest;
    }
}
