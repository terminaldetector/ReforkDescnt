package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.entity.PyroShipEntity;
import com.terminaldetector.drmd.flight.FlightMotionStep;
import com.terminaldetector.drmd.physics.collision.BodyStepBudget;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/** Occupied vehicle moves use the same physical timeline and hull solver as a free suit.
 * The rider stays attached to its real vehicle throughout the sweep. */
public final class FlightHullContact {
    private FlightHullContact() {}

    private static Box occupied(PyroShipEntity ship,ServerPlayerEntity pilot) {
        // The mount point is not the rider's feet. In 1.21.1 the player
        // subtracts a riding offset, putting the feet below a stock Pyro.
        var feet = ship.getPassengerRidingPos(pilot).subtract(pilot.getVehicleAttachmentPos(ship));
        return occupied(ship.getBoundingBox(),feet.y,pilot.getHeight());
    }

    static Box occupied(Box hull,double riderY,double riderHeight) {
        return new Box(hull.minX,Math.min(hull.minY,riderY),hull.minZ,
                hull.maxX,Math.max(hull.maxY,riderY+riderHeight),hull.maxZ);
    }

    public static boolean defer(PyroShipEntity ship,ServerPlayerEntity pilot,Vec3d step) {
        // Entity.tick can precede the hull's tick. Include an incoming hull even
        // when the glider has zero thrust and its own displacement is zero.
        return !BodySpatialIndex.querySwept(ship.getWorld(),occupied(ship,pilot),step,
                4+BodyStepBudget.MAX_LINEAR_SPEED*.05).isEmpty();
    }

    /** Return the actual change to velocity in blocks/second. Unknown cubes
     * can block translation but must not generate a crash impulse. */
    public static Vec3d move(PyroShipEntity ship,ServerPlayerEntity pilot,Vec3d step) {
        var box=occupied(ship,pilot);
        var start=ship.getPos();
        // Collision coordinates are based at the bottom of the union. The
        // native ship still moves by the resulting displacement, with no seat warp.
        var state=new DynamicBodyAttachment.State(new Vec3(start.x,box.minY,start.z),
                BoardingSystem.pure(step.multiply(20)),false,-1);
        var bodies=new ArrayList<BodyMotion>();
        boolean contact=false;
        for(var hull:BodySpatialIndex.querySwept(ship.getWorld(),box,step,4+BodyStepBudget.MAX_LINEAR_SPEED*.05)) {
            if(hull.cells().isEmpty())continue;
            var motion=hull.boardingMotion();
            bodies.add(motion);
            if(!contact) contact=FlightBodySystem.mayTouch(state,box.getLengthX(),box.getLengthY(),
                    motion.position(0),motion.position(1),hull.radius());
        }
        if (!contact) {
            ship.move(MovementType.SELF,step);
            return FlightMotionStep.blockedComponents(step,ship.getPos().subtract(start)).multiply(-20);
        }
        // World clips still go through Entity.move with loaded-only shape checks.
        // The moving deck is queried in its local rotated compound collider.
        var terrain=new LooseItemWorldMotion(ship,true);
        var result=DynamicBodyAttachment.freeFlight(state,bodies,box.getLengthX(),box.getLengthY(),.05,terrain);
        BoardingSystem.publishReactions(pilot.getServerWorld(),bodies);
        return terrain.blockedUnknown()?Vec3d.ZERO:BoardingSystem.mc(result.velocity().minus(state.velocity()));
    }

    static boolean inside(BoardingWorldMotion.CaptureBounds region,Vec3 feet,Vec3 move,double width,double height) {
        double x=feet.x()+move.x(), y=feet.y()+move.y(), z=feet.z()+move.z();
        return x-width*.5>region.x0() && x+width*.5<region.x1()+1
                && z-width*.5>region.z0() && z+width*.5<region.z1()+1
                && y>region.y0() && y+height<region.y1()+1;
    }

    /** A fast moving wall can carry a stationary suit beyond the initial terrain
     * capture. Renew that small window before hitting its artificial boundary.
     * Each new window independently checks loaded cubes and solid terrain. */
    public static DynamicBodyAttachment.Motion worldMotion(PlayerEntity pilot,DynamicBodyAttachment.State state,
            List<BodyMotion> bodies,BoardingWorldMotion initial,boolean replay) {
        if (bodies.isEmpty()) return initial;
        double width=pilot.getWidth(), height=pilot.getHeight();
        return new DynamicBodyAttachment.Motion() {
            private BoardingWorldMotion motion=initial;
            private BoardingWorldMotion.CaptureBounds region=bounds(state);
            private int renewals;
            private BoardingWorldMotion.CaptureBounds bounds(DynamicBodyAttachment.State start) {
                return BoardingWorldMotion.captureBounds(start,BoardingWorldMotion.CaptureMode.HULL,width,height);
            }
            @Override public DynamicBodyAttachment.Move move(Vec3 feet,
                    com.terminaldetector.drmd.client.portal.PortalTransform.Quat frame,Vec3 requested) {
                if (!inside(region,feet,requested,width,height) && renewals<12) {
                    var next=new DynamicBodyAttachment.State(feet,requested.scaled(60),false,-1,frame,-1);
                    region=bounds(next);
                    motion=replay?BoardingWorldMotion.captureFlightReplay(pilot,next,bodies,motion)
                            :BoardingWorldMotion.captureFlight(pilot,next,bodies);
                    renewals++;
                }
                return motion.move(feet,frame,requested);
            }
        };
    }

    /** Retain any new steering tangent to, or away from, the impact plane. */
    public static Vec3d resolve(Vec3d incoming,Vec3d next,Vec3d impulse) {
        if(impulse.lengthSquared()<1e-16)return next;
        var normal=impulse.normalize();
        double closing=incoming.add(impulse).subtract(next).dotProduct(normal);
        return closing<=0?next:next.add(normal.multiply(closing));
    }
}
