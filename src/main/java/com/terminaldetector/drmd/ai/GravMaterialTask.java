package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.physics.GravyPhysics;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.contraption.FragmentCarry;
import com.terminaldetector.drmd.world.contraption.GravMaterial;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.UUID;

/**
 * A transient force drive for one existing material body. Neither its position,
 * gravity flag nor its ownership is overridden during carry. Stopping the drive
 * is sufficient for release on death, unload, portal transit and player takeover.
 */
public final class GravMaterialTask {
    private UUID body;
    private UUID target;
    private int targetId,probe;
    private long epoch,revision,frame,started,lastTick;
    private Vec3d previousAim;

    public boolean active(){return body!=null;}
    public void release(){body=null;target=null;previousAim=null;}

    private static boolean valid(DroneEntity actor,ServerWorld world,LivingEntity target){
        if(target==null||actor.getTarget()!=target||actor.isAiDisabled()||actor.hasVehicle()
                ||!actor.canOperate()||actor.getHealth()<actor.getMaxHealth()*.22
                ||!target.isAlive()||world.getEntity(target.getUuid())!=target
                ||!DroneSquadCoordinator.hostileContact(actor,target)||GravyPhysics.controls(actor)
                ||!PhysicsProfileState.expanded(world)||!GravMaterial.allowed(actor,world,actor.getBlockPos())
                ||!GravMaterial.allowed(actor,world,target.getBlockPos()))return false;
        double ds=actor.squaredDistanceTo(target);
        return ds>=25&&ds<=24*24;
    }
    public boolean begin(DroneEntity actor,ServerWorld world,LivingEntity victim){
        if(active()||!valid(actor,world,victim))return false;
        var centre=actor.physicsCentre();
        var aim=victim.getBoundingBox().getCenter().subtract(centre).normalize();
        var up=FlightAttitude.upOf(aim,actor.getFlightRoll());
        var right=up.crossProduct(aim).normalize();
        if(!FlightRouteSpace.clearSight(actor,centre,victim.getBoundingBox().getCenter(),26))return false;
        var direction=switch(Math.floorMod(probe++,6)){
            case 0 -> up.negate().add(right.multiply(.35));
            case 1 -> right;
            case 2 -> up.negate().subtract(right.multiply(.47));
            case 3 -> right.negate();
            case 4 -> up;
            default -> aim.negate();
        };
        var result=GravMaterial.take(actor,world,direction.normalize(),victim);
        if(result==null)return false;
        body=result.getUuid();epoch=result.portalEpoch();revision=result.shapeRevision();
        frame=actor.portalFrameRevision();target=victim.getUuid();targetId=victim.getId();
        previousAim=aim;
        started=lastTick=world.getTime();
        return true;
    }

    private static boolean free(ServerWorld world,BlockBodyEntity b){
        return b!=null&&b.isAlive()&&!b.isRemoved()&&b.physicsGravity()&&b.cells().size()==1
            &&!b.hasPassengers()&&!b.hasVehicle()&&!b.controlCore().bound()&&!b.isOrbitalConstruction()
            &&world.shouldTickEntity(b.getBlockPos())&&!BodyJointRegistry.get(world).containsBody(b.getUuid())
            &&!FragmentCarry.held(b.getUuid())&&!GravyPhysics.held(b.getUuid());
    }
    /** The held body itself is the only physical occluder we may ignore. */
    private static boolean clear(DroneEntity actor,ServerWorld world,BlockBodyEntity held,Vec3d start,Vec3d end){
        if(!WorldEditSafety.loadedSegment(world,start,end))return false;
        var hit=world.raycast(new RaycastContext(start,end,RaycastContext.ShapeType.COLLIDER,RaycastContext.FluidHandling.NONE,actor));
        if(hit.getType()!=HitResult.Type.MISS)return false;
        var nearby=BodySpatialIndex.query(world,new Box(start,end).expand(.01));
        if(nearby.size()>16)return false;
        for(var other:nearby)if(other!=held&&other.physicsRaycast(start,end).isPresent())return false;
        return true;
    }
    /** Returns true only on the tick that the existing body leaves the drive. */
    public boolean tick(DroneEntity actor,ServerWorld world){
        if(!active())return false;
        long now=world.getTime(),age=now-started;
        if(age==0)return false;
        var victim=actor.getTarget();
        var held=BodySpatialIndex.find(world,body).orElse(null);
        if(now!=lastTick+1||age>56||actor.portalFrameRevision()!=frame
                ||!valid(actor,world,victim)||victim.getId()!=targetId||!target.equals(victim.getUuid())
                ||!free(world,held)||held.portalEpoch()!=epoch||held.shapeRevision()!=revision
                ||!GravMaterial.allowed(actor,world,held.getBlockPos())){
            release();return false;
        }
        lastTick=now;
        var centre=actor.physicsCentre();
        var point=held.physicsCentre();
        if(centre.squaredDistanceTo(point)>11*11||!clear(actor,world,held,centre,point)){
            release();return false;
        }
        var targetPoint=victim.getBoundingBox().getCenter();
        var aim=targetPoint.subtract(centre).normalize();
        var up=FlightAttitude.upOf(aim,actor.getFlightRoll());
        var right=up.crossProduct(aim).normalize();
        // Smoothly close the orbit. The roll of the drone defines the working
        // plane, including on vertical approaches and in local gravity.
        double s=Math.clamp((age-14)/13.0,0.,1.);
        double radius=1.32*(1-s*s*(3-2*s));
        double phase=(actor.getId()&7)*Math.PI/4+age*.174;
        var offset=right.multiply(Math.cos(phase)*radius).add(up.multiply(Math.sin(phase)*radius));
        var emitter=centre.add(aim.multiply(2.15));
        var goal=emitter.add(offset);
        if(!GravMaterial.allowed(actor,world,BlockPos.ofFloored(goal))||!clear(actor,world,held,centre,goal)){
            release();return false;
        }
        var velocity=actor.physicsVelocity();
        var relative=held.physicsVelocity().subtract(velocity);
        var drift=aim.subtract(previousAim).multiply(43);
        previousAim=aim;
        if(drift.lengthSquared()>64)drift=drift.normalize().multiply(8);
        var delta=goal.subtract(point);
        var spin=held.physicsAngularVelocity();
        double mass=held.physicsMass();
        if(age>=28&&delta.lengthSquared()<.35&&relative.subtract(drift).lengthSquared()<9
                &&spin.lengthSquared()<.3&&clear(actor,world,held,point,targetPoint)){
            var direction=targetPoint.subtract(point).normalize();
            var launch=direction.multiply(GravyPhysics.Mode.SWARM.launchSpeed()).subtract(relative);
            held.applyPhysicsImpulse(point,launch.multiply(mass));
            release();return true;
        }
        var impulse=GravyPhysics.springImpulse(GravyPhysics.Mode.RAIL,delta,relative.subtract(drift),mass);
        held.applyPhysicsImpulse(point,impulse);
        // Torque is integrated by the body's ordinary solver, independent of
        // the orbital motion of its centre. Limit angular correction each tick.
        var desired=aim.multiply(1.45*radius/1.32);
        var torque=desired.subtract(spin).multiply(1.9);
        if(torque.lengthSquared()>16)torque=torque.normalize().multiply(4);
        held.applyPhysicsTorque(torque.multiply(mass));
        return false;
    }
}
