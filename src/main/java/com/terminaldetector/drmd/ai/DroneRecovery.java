package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.entity.RagdollEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.UUID;

/** Idle logistics leg of the existing support goal. No new movement authority.
 * A trip owns no material: the donor keeps the reserve right up to contact.
 * The machine then carries it, including through a save/portal/interruption. */
final class DroneRecovery {
    private static final int RADIUS=12;
    private long nextScan,deadline,frame;
    private UUID donor;
    private Vec3d origin;

    boolean available(DroneEntity drone){
        if(!(drone.getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()
                ||drone.getTarget()!=null||!drone.isAlive()||drone.isAiDisabled()||!drone.canOperate()
                ||com.terminaldetector.drmd.physics.GravyPhysics.controls(drone))return false;
        long now=world.getTime();
        if(frame!=drone.portalFrameRevision()||nextScan>now+60){
            frame=drone.portalFrameRevision();
            reset(now);
        }
        if(origin!=null){
            if(now<deadline&&origin.squaredDistanceTo(drone.getPos())<20*20)return true;
            reset(now);
        }
        if(now<nextScan||drone.serviceStock()>=DroneEntity.STOCK_LIMIT)return false;
        nextScan=now+39+Math.floorMod(drone.getId(),12);
        var nearby=new ArrayList<RagdollEntity>(8);
        // Bound the query before checking angular/linear speed, grip and sight.
        world.collectEntitiesByType(TypeFilter.instanceOf(RagdollEntity.class),drone.getBoundingBox().expand(RADIUS),
            wreck->wreck.airframe()!=null||wreck.flightHullKind()!=null,nearby,8);
        double best=RADIUS*RADIUS;
        for(var wreck:nearby){
            double ds=drone.squaredDistanceTo(wreck);
            if(ds>=best||!wreck.serviceAccessible(world)
                    ||!FlightRouteSpace.clearSight(drone,drone.getEyePos(),wreck.getPos(),RADIUS+1))continue;
            best=ds;
            donor=wreck.getUuid();
        }
        if(donor==null)return false;
        origin=drone.getPos();
        deadline=now+160;
        return true;
    }
    Vec3d destination(DroneEntity drone){
        var world=(ServerWorld)drone.getWorld();
        if(donor!=null){
            if(world.getEntity(donor) instanceof RagdollEntity wreck&&wreck.serviceAccessible(world)
                    &&origin.squaredDistanceTo(wreck.getPos())<=16*16){
                double distance=drone.squaredDistanceTo(wreck);
                if(distance>4)return wreck.getPos();
                if(!drone.collectStock(wreck)&&distance>1.25)return wreck.getPos();
            }
            // Another worker may have arrived first. Walk back without fictitious cargo.
            donor=null;
        }
        var point=origin;
        if(point.squaredDistanceTo(drone.getPos())<1.5)reset(world.getTime());
        return point;
    }
    void reset(long now){
        origin=null;
        donor=null;
        nextScan=now+40;
    }
}
