package com.terminaldetector.drmd.world.contraption.mech;

import com.terminaldetector.drmd.ai.TripodNavigation;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.contraption.*;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import java.util.UUID;

/** A server-side order attached to a material core, never an independent moving entity. */
public final class MechPilot {
    public final UUID owner;
    public final BlockPos core;
    private boolean follow;
    private final TripodNavigation route = new TripodNavigation();
    private Vec3 station;
    private long portal;
    private boolean manual;

    public MechPilot(UUID owner, BlockPos core, boolean follow) {
        this.owner=owner;
        this.core=core;
        this.follow=follow;
    }
    public void order(boolean follow) {
        this.follow=follow;
        station=null;
        route.stop();
    }
    public NbtCompound write() {
        var tag=new NbtCompound();
        tag.putUuid("owner",owner);
        tag.putLong("core",core.asLong());
        tag.putBoolean("follow",follow);
        return tag;
    }
    public static MechPilot read(NbtCompound tag) {
        if (!tag.containsUuid("owner") || !tag.contains("core")) return null;
        var pos=BlockPos.fromLong(tag.getLong("core"));
        return BlockBodyEntity.validLocal(pos) ? new MechPilot(tag.getUuid("owner"),pos,tag.getBoolean("follow")) : null;
    }
    private static Box bounds(BlockBodyEntity body) {
        return body.collider().bounds().map(local -> {
            var b=OrientedBox.local(local,body.massPosition(),body.localCentre(),body.rotation()).bounds();
            var a=b.min(); var z=b.max();
            return new Box(a.x(),a.y(),a.z(),z.x(),z.y(),z.z());
        }).orElse(null);
    }
    static Vec3 approach(Vec3 delta, double separation) {
        double distance=delta.length();
        if (distance<=separation+.08) return new Vec3(0,0,0);
        return delta.scaled(Math.min(4.5,(distance-separation)*.75)/distance);
    }
    public void prepare(BlockBodyEntity body) {
        var world=(ServerWorld)body.getWorld();
        var control=body.controlCore();
        if (control.bound()) {
            if (!manual) route.stop();
            manual=true;
            return;
        }
        var here=body.massPosition();
        if (manual || station==null || portal!=body.portalEpoch()) {
            manual=false;
            portal=body.portalEpoch();
            station=here;
            route.stop();
        }
        var player=follow ? world.getServer().getPlayerManager().getPlayer(owner) : null;
        Vec3 velocity;
        if (player!=null && player.getWorld()==world && player.isAlive() && !player.isSpectator()
                && player.squaredDistanceTo(body.physicsCentre())<128*128 && !BodyControlCore.contains(body,player.getPos())) {
            var point=player.getEyePos();
            var delta=new Vec3(point.x,point.y+3,point.z).minus(here);
            velocity=approach(delta,14);
            if (velocity.lengthSquared()>0 && !route.coasting(world.getTime())) {
                var hull=bounds(body);
                BlockBodyEntity module=null;
                for (var link : BodyJointRegistry.get(world).forBody(body.getUuid())) {
                    if (!link.a().body().equals(body.getUuid())) continue;
                    module=BodySpatialIndex.find(world,link.b().body()).orElse(null);
                    if (module!=null) break;
                }
                var desired=new Vec3d(velocity.x(),velocity.y(),velocity.z()).multiply(.05);
                var routed=hull==null ? Vec3d.ZERO : route.steerCarrier(body,player,desired,body.physicsCentre(),
                        hull,module==null ? null : bounds(module),module);
                velocity=new Vec3(routed.x*20,routed.y*20,routed.z*20);
            } else if (velocity.lengthSquared()==0) route.stop();
            station=here;
        } else {
            route.stop();
            velocity=approach(station.minus(here),0);
        }
        var physics=body.physics();
        var force=velocity.minus(physics.linearVelocity()).scaled(physics.mass()*1.8);
        // Damp spin from the driven rotor without snapping the chassis to world up.
        var torque=physics.angularMomentum().scaled(-1.8);
        control.requestPilot(body,this,force,torque);
    }
}
