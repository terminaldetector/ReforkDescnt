package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.BodyJointConstraint;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyJointLink;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.UUID;

/** Local Y=21 of the seventh section is the four-way interchange. Offsets refer to
 * grid corners, not cell centres. The authored bridge points towards local +X. */
enum CitadelMount {
    POWER(4,0,5,0), FACTORY(0,3,1,4), ARCHIVE(-4,0,-4,1), COMMAND(0,-3,0,-3);

    static final int PAGE=7, FIRST=BeltArcMember.COUNT+OrbitalStationPage.COUNT+1;
    static final CitadelMount[] ALL=values();
    final BlockPos socket, offset;
    final Quat rotation;
    final Vec3 face;
    CitadelMount(int x,int z,int ox,int oz){
        socket=new BlockPos(x,21,z);
        offset=OrbitalStationPage.offset(PAGE).add(ox,21,oz);
        rotation=ImmPtlQuaternions.rotationByDegrees(new Vec3(0,1,0),-90*ordinal());
        face=new Vec3(x+.5+.5*Integer.signum(x),21.5,z+.5+.5*Integer.signum(z));
    }
    AsteroidOrbitRecord.Pose pose(AsteroidOrbitRecord.Pose station){
        var at=OrbitalStationPage.atOffset(station,offset);
        return new AsteroidOrbitRecord.Pose(at.centre(),
            ImmPtlQuaternions.hamiltonProduct(at.rotation(),rotation).normalized(),at.velocity(),at.angularVelocity());
    }
    AsteroidOrbitRecord.Pose base(BlockBodyEntity wing) {
        var q=ImmPtlQuaternions.hamiltonProduct(wing.rotation(),rotation.inverse()).normalized();
        var delta=q.rotate(new Vec3(offset.getX(),offset.getY(),offset.getZ()));
        var centre=wing.localToWorld(Vec3d.ZERO).subtract(delta.x(),delta.y(),delta.z());
        var spin=wing.physics().angularVelocity();
        return new AsteroidOrbitRecord.Pose(centre,q,wing.surfaceVelocityAt(centre),new Vec3d(spin.x(),spin.y(),spin.z()));
    }
    static Box bounds(AsteroidOrbitRecord.Pose at){
        var p=at.centre();
        var box=OrientedBox.local(new BodyBounds(new Vec3(0,-19,-22),new Vec3(91,25,23)),
            new Vec3(p.x,p.y,p.z),new Vec3(0,0,0),at.rotation()).bounds();
        return new Box(box.min().x(),box.min().y(),box.min().z(),box.max().x(),box.max().y(),box.max().z()).expand(1.5);
    }
    boolean aligned(BlockBodyEntity hub,BlockBodyEntity wing){
        if(hub.getLocalBlock(socket).isAir()||wing.getLocalBlock(BlockPos.ORIGIN).isAir())return false;
        var a=ImmPtlQuaternions.hamiltonProduct(hub.rotation(),rotation);
        var b=wing.rotation();
        if(Math.abs(a.x()*b.x()+a.y()*b.y()+a.z()*b.z()+a.w()*b.w())<.999)return false;
        var left=hub.localToWorld(new Vec3d(face.x(),face.y(),face.z()));
        var right=wing.localToWorld(new Vec3d(0,.5,.5));
        return left.squaredDistanceTo(right)<.04&&hub.surfaceVelocityAt(left).squaredDistanceTo(wing.surfaceVelocityAt(right))<.25;
    }
    BodyJointLink link(UUID id,UUID hub,UUID wing){
        var a=new BodyJointLink.Endpoint(hub,socket,face,rotation);
        var b=new BodyJointLink.Endpoint(wing,BlockPos.ORIGIN,new Vec3(0,.5,.5),Quat.IDENTITY);
        return new BodyJointLink(id,a,b,BodyJointConstraint.Kind.FIXED,0,0,0,0,80000,80000,false);
    }
}
