package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.hyrender.core.GeometryChanges;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * One world, server thread. A nearby pilot can lead a group around cover without
 * every wingman opening a separate A*. Never retains actors, worlds or goals.
 * A trail is geometry advice only. Each pilot sweeps its own hull on entry and
 * again before every move, including against moving bodies.
 */
final class SquadFlightRoutes {
    private static final int CAPACITY=32, MAX_LENGTH=64, MAX_PENDING=12, MAX_AGE=48;
    private final LinkedHashMap<UUID,Trail> trails=new LinkedHashMap<>();

    record Request(UUID pilot,long frame,UUID objective,boolean investigation,Vec3d centre,
                   Vec3d destination,double width,double height) {
        boolean accepts(Request lead) {
            return !pilot.equals(lead.pilot) && investigation==lead.investigation && objective.equals(lead.objective)
                    && width<=lead.width && height<=lead.height && centre.squaredDistanceTo(lead.centre)<=9
                    // Never update a radio fix with another pilot's more recent observation.
                    && (investigation ? destination.equals(lead.destination) : destination.squaredDistanceTo(lead.destination)<=4);
        }
    }

    /** The watched volume includes vertical and lateral detours off the start-goal line. */
    record Bounds(int x0,int y0,int z0,int x1,int y1,int z1) {
        static Bounds of(Vec3d origin,Vec3d destination,Vec3d anchor,List<BoundedFlightPath.Cell> path,int margin) {
            int x0=MathHelper.floor(Math.min(origin.x,destination.x)), x1=MathHelper.floor(Math.max(origin.x,destination.x));
            int y0=MathHelper.floor(Math.min(origin.y,destination.y)), y1=MathHelper.floor(Math.max(origin.y,destination.y));
            int z0=MathHelper.floor(Math.min(origin.z,destination.z)), z1=MathHelper.floor(Math.max(origin.z,destination.z));
            int ax=MathHelper.floor(anchor.x), ay=MathHelper.floor(anchor.y), az=MathHelper.floor(anchor.z);
            for(var cell:path) {
                int x=ax+cell.x(), y=ay+cell.y(), z=az+cell.z();
                x0=Math.min(x0,x); x1=Math.max(x1,x);
                y0=Math.min(y0,y); y1=Math.max(y1,y);
                z0=Math.min(z0,z); z1=Math.max(z1,z);
            }
            return new Bounds(x0-margin,y0-margin,z0-margin,x1+margin,y1+margin,z1+margin);
        }
        boolean changed(GeometryChanges.Cursor edits){return edits.poll(x0,y0,z0,x1,y1,z1);}
    }

    static final class Trail {
        final Request lead;
        final long started;
        final Vec3d anchor;
        private final GeometryChanges.Cursor edits;
        private long nextEntry,expires;
        private Bounds bounds;
        private List<BoundedFlightPath.Cell> path=List.of();

        private Trail(Request lead,long tick,Vec3d anchor,GeometryChanges.Cursor edits) {
            this.lead=lead; started=tick; this.anchor=anchor; this.edits=edits;
            expires=tick+MAX_PENDING;
        }
        List<BoundedFlightPath.Cell> path(){return path;}
        boolean open(long tick){return bounds!=null && tick>=nextEntry && tick<=expires;}
        /** Meter passage by one hull length. Never reserve a slot for an unsuccessful entry. */
        void entered(long tick,double speed) {
            nextEntry=tick+MathHelper.clamp(MathHelper.ceil(lead.width/Math.max(.1,speed)),2,8);
        }
    }

    Trail begin(Request request,long tick,Vec3d anchor,GeometryChanges.Cursor edits) {
        forget(request.pilot);
        if(trails.size()>=CAPACITY)trails.remove(trails.keySet().iterator().next());
        var trail=new Trail(request,tick,anchor,edits);
        trails.put(request.pilot,trail);
        return trail;
    }
    void forget(UUID pilot){trails.remove(pilot);}
    void abandon(Trail trail){trails.remove(trail.lead.pilot,trail);}

    void publish(Trail trail,long tick,List<BoundedFlightPath.Cell> path,Bounds bounds,double speed) {
        if(trails.get(trail.lead.pilot)!=trail)return;
        if(tick<trail.started || path.size()<2 || path.size()>MAX_LENGTH || bounds.changed(trail.edits)) {
            abandon(trail);
            return;
        }
        trail.path=List.copyOf(path);
        trail.bounds=bounds;
        trail.expires=tick+MAX_AGE;
        trail.entered(tick,speed);
    }

    Trail find(Request request,long tick,long lastTransfer,Predicate<Request> validLeader) {
        Trail waiting=null;
        for(var it=trails.values().iterator();it.hasNext();) {
            var candidate=it.next();
            if(tick<candidate.started || (tick>candidate.expires && candidate.bounds!=null)) {
                it.remove();
                continue;
            }
            // Slow searches may still publish, but cannot hold up the rest of the swarm.
            if(tick>candidate.expires || candidate.started<=lastTransfer || !request.accepts(candidate.lead))continue;
            if(candidate.bounds!=null && candidate.bounds.changed(candidate.edits)) {
                it.remove();
                continue;
            }
            if(!validLeader.test(candidate.lead))continue;
            if(candidate.open(tick))return candidate;
            if(waiting==null || candidate.bounds!=null)waiting=candidate;
        }
        return waiting;
    }
}
