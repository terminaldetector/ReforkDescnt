package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import java.util.List;

/** Cross a small lip between a rounded deck and the first solid world block.
 * The deck motor bypasses vanilla's stair step. Probe the far floor without
 * moving the entity, then sweep only the actual rise and remaining stride. */
final class DeckExitStep {
    private static final Vec3 UP=new Vec3(0,1,0), ZERO=new Vec3(0,0,0);
    private DeckExitStep() {}

    static Vec3 tryMove(DynamicBodyAttachment.Motion world, Vec3 feet, Quat frame, Vec3 residual,
                        Vec3 wish, double width, double height, List<BodyMotion> bodies, double time) {
        var stride=new Vec3(residual.x(),0,residual.z());
        if (stride.dot(wish)<=1e-6 || stride.lengthSquared()<1e-6 || stride.lengthSquared()>.25
                || PassengerFrame.up(frame).dot(UP)<.999999) return feet;
        var preview=world.preview();
        if (preview==null) return feet;
        double limit=Math.min(.6,world.stepHeight());
        if (!(limit>.001)) return feet;
        var high=feet.plus(UP.scaled(limit));
        var down=preview.move(high.plus(stride),frame,UP.scaled(-limit));
        double rise=limit+down.displacement().y();
        if (rise<=.001 || rise>limit+1e-8 || down.blockingNormals().stream().noneMatch(n->n.y()>.99))
            return feet;
        var lift=UP.scaled(rise);
        var raised=feet.plus(lift);
        if (!clear(preview,feet,frame,lift) || !clear(preview,raised,frame,stride)) return feet;
        var lower=PassengerFrame.box(feet,width,height,frame);
        var upper=PassengerFrame.box(raised,width,height,frame);
        for (var body:bodies) {
            var query=body.query(time);
            if (query.sweepPassenger(lower,lift,ZERO,hit->true).isPresent()
                    || query.sweepPassenger(upper,stride,ZERO,hit->true).isPresent()) return feet;
        }
        var actual=feet.plus(world.move(feet,frame,lift).displacement());
        if (actual.minus(raised).lengthSquared()>1e-16) return actual;
        return actual.plus(world.move(actual,frame,stride).displacement());
    }

    private static boolean clear(DynamicBodyAttachment.Motion preview,Vec3 from,Quat frame,Vec3 movement) {
        return preview.move(from,frame,movement).displacement().minus(movement).lengthSquared()<1e-16;
    }
}
