package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.d6.*;
import com.terminaldetector.drmd.physics.collision.*;
import java.util.*;

/**
 * Contact motor for an oriented walking actor. Owns world velocity, never a welded local position.
 * Finite ship-local fields and ordinary world gravity share the same compound contact solver.
 */
public final class DynamicBodyAttachment {
    public record Input(double strafe,double forward,boolean jump,Vec3 look) {
        public Input {
            BodyBounds.finite(look);
            if(!Double.isFinite(strafe)||!Double.isFinite(forward)||Math.abs(strafe)>1||Math.abs(forward)>1
                ||look.lengthSquared()<1e-8||look.lengthSquared()>4)throw new IllegalArgumentException("invalid boarding input");
        }
        public Input lookOnly() {
            return strafe!=0||forward!=0||jump ? new Input(0,0,false,look) : this;
        }
        /** Steering expires on packet loss. Look remains relative to the rotating deck. */
        public Input afterSilence(long ticks) {
            return ticks>4 ? lookOnly() : this;
        }
        public static Input idle(){return new Input(0,0,false,new Vec3(0,0,1));}
    }
    public record State(Vec3 feet,Vec3 velocity,boolean grounded,int support,Quat frame,int gravityOwner) {
        public State {
            BodyBounds.finite(feet);BodyBounds.finite(velocity);
            new OrientedBox(feet,new Vec3(1,1,1),frame);frame=frame.normalized();
        }
        public State(Vec3 feet,Vec3 velocity,boolean grounded,int support){this(feet,velocity,grounded,support,Quat.IDENTITY,-1);}
    }
    public record Move(Vec3 displacement,List<Vec3> blockingNormals) {
        public Move {BodyBounds.finite(displacement);blockingNormals=List.copyOf(blockingNormals);}
    }
    public interface Motion {
        Move move(Vec3 feet,Quat frame,Vec3 requested);
        default Vec3 ambientGravity(Vec3 point) { return new Vec3(0,-32,0); }
        default boolean canOrient(Vec3 feet,Quat frame){return true;}
        /** Optional, side-effect-free world sweep for deck-to-terrain steps. */
        default Motion preview(){return null;}
        default double stepHeight(){return .6;}
    }
    /** Return the actual displacement permitted by ordinary world collisions. */
    @FunctionalInterface public interface WorldMove {Vec3 move(Vec3 feet,Vec3 requested);}
    private static final Vec3 UP=new Vec3(0,1,0),ZERO=new Vec3(0,0,0);
    private static final double SKIN=.002;
    // Entity.move ignores displacements whose squared length is <=1e-7. A smaller
    // depenetration silently leaves the real actor overlapping and wastes every CCD iteration.
    private static final double SEPARATION=.0005;
    private static final double JUMP_SPEED=.42*20; // Vanilla .42 blocks/tick, expressed in world units/second.
    private DynamicBodyAttachment() {}
    public static OrientedBox box(Vec3 feet,double width,double height) {
        return PassengerFrame.box(feet,width,height,Quat.IDENTITY);
    }
    public static State step(State state,Input input,List<BodyMotion> bodies,double width,double height,double seconds,WorldMove world) {
        return step(state,input,bodies,width,height,seconds,new Motion() {
            @Override public Move move(Vec3 feet,Quat frame,Vec3 requested) {
                Vec3 allowed=world.move(feet,requested);var normals=new ArrayList<Vec3>();
                if(requested.lengthSquared()>1e-7)for(int axis=0;axis<3;axis++) {
                    double want=BodyBounds.component(requested,axis),got=BodyBounds.component(allowed,axis);
                    if(Math.abs(want-got)>1e-7)normals.add(axis==0?new Vec3(-Math.signum(want),0,0):axis==1?new Vec3(0,-Math.signum(want),0):new Vec3(0,0,-Math.signum(want)));
                }
                return new Move(allowed,normals);
            }
        });
    }
    public static State step(State state,Input input,List<BodyMotion> bodies,double width,double height,double seconds,Motion world) {
        return step(state,input,bodies,width,height,seconds,world,false,false,1,false);
    }
    /** Already integrated suit velocity: shared moving-hull CCD without a second gravity,
     * walking motor, automatic frame turn or tangential foot friction. The flight model
     * remains the sole source of thrust and orientation. Reactions still reach the hull. */
    public static State freeFlight(State state,List<BodyMotion> bodies,double width,double height,double seconds,Motion world) {
        if(bodies.isEmpty()&&Double.isFinite(seconds)&&seconds>0&&seconds<=.05){
            // Upright suit translation against immutable world geometry has no carrier,
            // field, rotation or reaction to integrate. The existing continuous world cast
            // owns the complete sweep; repeating it32 times creates no additional physics.
            PassengerFrame.box(state.feet,width,height,state.frame);
            var allowed=world.move(state.feet,state.frame,state.velocity.scaled(seconds));
            return new State(state.feet.plus(allowed.displacement()),blockedVelocity(state.velocity,allowed.blockingNormals()),false,-1,state.frame,-1);
        }
        return step(state,Input.idle(),bodies,width,height,seconds,world,true,false,1,false);
    }
    /** Native loose-body forces were integrated already. Share the contact trajectory and
     * friction/reaction, without a walking motor, another gravity step or automatic frame turn. */
    public static State passiveContact(State state,List<BodyMotion> bodies,double width,double height,double seconds,Motion world) {
        return passiveContact(state,bodies,width,height,seconds,world,1);
    }
    static State passiveContact(State state,List<BodyMotion> bodies,double width,double height,double seconds,Motion world,double mass) {
        if(!(mass>0)||!Double.isFinite(mass))throw new IllegalArgumentException("invalid actor mass");
        return step(state,Input.idle(),bodies,width,height,seconds,world,true,true,mass,false);
    }
    /** Native actors keep their axis-aligned box. The selected surface and field
     * are independent, e.g. a moving child platform in its parent's gravity. */
    record NativeContact(State state, Vec3 carrier, BodyMotion field) {}
    static NativeContact nativeContact(State state,List<BodyMotion> bodies,double width,double height,
                                       Motion world,double mass,Vec3 drag,Vec3 departure) {
        if(!(mass>0)||!Double.isFinite(mass))throw new IllegalArgumentException("invalid actor mass");
        var raw=step(state,Input.idle(),bodies,width,height,.05,world,true,true,mass,true);
        Vec3 middle=raw.feet.plus(UP.scaled(height/2));
        var field=gravityAt(bodies,middle,1,state.gravityOwner,state.support);
        Vec3 surfaceUp=field==null?UP:field.gravityUp(1);
        var deck=bearing(bodies,1,raw.feet,raw.frame,raw.velocity,ZERO,width,height,state.support,surfaceUp,middle);
        Vec3 carrier=deck==null?departure:deck.body.surfaceVelocity(deck.point,1);
        Vec3 relative=raw.velocity.minus(carrier);
        Vec3 damped=field!=null && field.weightless() && deck==null ? relative
                : field!=null && drag.x()==drag.z() && drag.x()!=drag.y()
                ? DeckMotor.damp(relative,surfaceUp,drag.x(),drag.y())
                : new Vec3(relative.x()*drag.x(),relative.y()*drag.y(),relative.z()*drag.z());
        var result=new State(raw.feet,carrier.plus(damped),deck!=null,deck==null?-1:deck.body.id,
                raw.frame,field==null?-1:field.id);
        return new NativeContact(result,carrier,field);
    }
    static State dropContact(State state,List<BodyMotion> bodies,double width,double height,Motion world,Vec3 drag) {
        return nativeContact(state,bodies,width,height,world,1,drag,ZERO).state;
    }

    private static State step(State state,Input input,List<BodyMotion> bodies,double width,double height,double seconds,Motion world,boolean flight,boolean passive,double mass,boolean deferBearing) {
        if(!Double.isFinite(seconds)||seconds<=0||seconds>.05)throw new IllegalArgumentException("one bounded tick required");
        BodyBounds.finite(state.feet);BodyBounds.finite(state.velocity);
        Quat frame=state.frame;
        new OrientedBox(state.feet,new Vec3(1,1,1),frame); // validate physical orientation
        Vec3 centre=state.feet.plus(PassengerFrame.up(frame).scaled(height/2));
        BodyMotion owner=flight?null:gravityAt(bodies,centre,0,state.gravityOwner,state.support);
        Vec3 targetUp=flight || owner!=null&&owner.weightless()?PassengerFrame.up(frame):owner==null?UP:owner.gravityUp(1);
        double turn=Math.acos(Math.max(-1,Math.min(1,PassengerFrame.up(frame).dot(targetUp))));
        int steps=Math.max(1,Math.min(32,(int)Math.ceil((state.velocity.length()*seconds+
            bodies.stream().mapToDouble(BodyMotion::travelBound).max().orElse(0)+Math.min(turn,6*seconds)*height)/.08)));
        double dt=seconds/steps;Vec3 feet=state.feet,velocity=state.velocity;
        boolean grounded=state.grounded;
        BodyMotion platform=null;
        int preferred=state.support;
        boolean transfer=!flight&&bodies.size()>1;
        if (transfer || !flight && grounded && (input.jump||owner==null||owner.id!=state.support)) {
            // Compare both velocities at the same material point. With a rolling
            // deck the toe has a normal velocity even if the feet centre does not.
            Vec3 spin=owner==null||owner.weightless()?ZERO:PassengerFrame.angularVelocity(owner.rotation(0),owner.rotation(1),seconds);
            var bearing = bearing(bodies, 0, feet, frame, velocity, spin, width, height, state.support, PassengerFrame.up(frame), feet);
            if (!input.jump || !grounded) {
                if(bearing!=null)platform=bearing.body;
            } else if (bearing != null) {
                // The previous tick's world speed may still belong to a different deck.
                // Resolve the closing normal at the toe before push-off. The walking
                // actor has unit mass and prescribed spin, the platform can recoil.
                var deck = bearing.body.proxy(0);
                Vec3 offset = bearing.point.minus(deck.position());
                Vec3 toe = velocity.plus(spin.cross(bearing.point.minus(feet)));
                double closing = deck.velocityAtPoint(offset).minus(toe).dot(bearing.normal);
                Vec3 impulse = PassengerFrame.up(frame).scaled(JUMP_SPEED);
                if (closing > 0) {
                    double effective = 1 + deck.pointImpulseDenominator(offset, bearing.normal);
                    impulse = impulse.plus(bearing.normal.scaled(closing / effective));
                }
                bearing.body.react(impulse.scaled(-1), offset);
                velocity = velocity.plus(impulse);
            }
            if(input.jump)grounded=false;
        }
        boolean stepAvailable=!flight && state.grounded && !input.jump && (input.forward!=0 || input.strafe!=0);
        Vec3 lastSpin=ZERO;
        for(int s=0;s<steps;s++) {
            Quat frameBefore=frame;
            double t=(double)s/steps,end=(double)(s+1)/steps;
            if(!flight&&s>0) {
                centre=feet.plus(PassengerFrame.up(frame).scaled(height/2));
                owner=continueGravity(bodies,centre,t,owner,preferred);
                if (transfer && grounded) {
                    var underfoot=bearing(bodies,t,feet,frame,velocity,lastSpin,width,height,preferred,PassengerFrame.up(frame),feet);
                    platform=underfoot==null?null:underfoot.body;
                }
            }
            if(transfer&&platform!=null)preferred=platform.id;
            // An unpowered cabin owns the gravity override, not the passenger's
            // frame. Rotation alone cannot steer a floating passenger or impart spin.
            boolean inertial=flight||owner!=null&&owner.weightless();
            Quat carried=inertial?frame:PassengerFrame.carry(frame,owner,grounded?platform:null,t,end);
            Quat candidate=inertial?frame:PassengerFrame.turn(carried,owner==null?UP:owner.gravityUp(end),6*dt);
            if(!candidate.equals(frame)) {
                if(canOrient(feet,candidate,bodies,t,width,height,world))frame=candidate;
                else {
                    Quat before=frame;double lo=0,hi=1;
                    for(int i=0;i<10;i++) {
                        double mid=(lo+hi)/2;
                        var q=com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions.interpolate(before,candidate,mid).normalized();
                        if(canOrient(feet,q,bodies,t,width,height,world))lo=mid;else hi=mid;
                    }
                    frame=com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions.interpolate(before,candidate,lo).normalized();
                }
            }
            Vec3 up=PassengerFrame.up(frame),wish=PassengerFrame.wish(input,state.frame,frame);
            Vec3 spin=PassengerFrame.angularVelocity(frameBefore,frame,dt),centreOffset=up.scaled(height/2);lastSpin=spin;
            // Feet drive through friction at the contact, with the opposite impulse on the hull.
            // Neutral air input does not erase the carrier speed inherited at departure.
            if(!flight) {
                if(!grounded&&wish.lengthSquared()>1e-8)velocity=velocity.plus(wish.normalized().scaled(2*dt));
                velocity=velocity.plus((owner==null?world.ambientGravity(centre):owner.acceleration((t+end)/2)).scaled(dt));
            }
            // A toe may still touch the parent as the sole crosses onto a slider.
            // Solve the load-bearing contact first: the first floor takes the
            // normal impulse and therefore owns the available traction.
            BodyMotion primary=transfer?platform:null;
            grounded=false;
            platform=null;
            var actor=new D6PhysicsBody().withMass(mass).withInertia(D6Mat3.diagonal(1e12,1e12,1e12))
                .withPosition(feet.plus(centreOffset)).withRotation(frame).withAngularVelocity(spin)
                .withLinearVelocity(velocity.plus(spin.cross(centreOffset)));
            // Resolve a small old-pose overlap (e.g. bounded angular substeps), never chase an anchor.
            for(int i=primary==null?0:-1;i<bodies.size();i++) {
                var b=i<0?primary:bodies.get(i);
                if(i>=0&&b==primary)continue;
                for(var c:b.query(t).contacts(PassengerFrame.box(feet,width,height,frame),SKIN)) {
                    if(c.penetration()>.2)continue;
                    if(c.penetration()>1e-7)feet=feet.plus(world.move(feet,frame,c.normal().scaled(c.penetration()+SEPARATION)).displacement());
                    actor.withPosition(feet.plus(up.scaled(height/2)));
                    contact(actor,b,t,c.point(),c.normal(),wish,up,flight&&!passive);
                    if(c.normal().dot(up)>.6 && actor.velocityAtPoint(c.point().minus(actor.position())).minus(b.surfaceVelocity(c.point(),t)).dot(c.normal())<.05) {
                        if(platform==null||preferSupport(b.id,platform.id,preferred))platform=b;
                        grounded=true;
                    }
                }
            }
            double current=t;
            record Plane(Vec3 normal,Vec3 localPoint,Vec3 actorOffset,BodyBounds shape,BodyMotion body) {}
            var planes=new ArrayList<Plane>();
            for(int iteration=0;iteration<6 && current<end-1e-10;iteration++) {
                double remaining=(end-current)*seconds;
                Vec3 move=actor.linearVelocity().minus(spin.cross(centreOffset)).scaled(remaining);
                for(var plane:planes) {
                    Vec3 surfaceMove=plane.body.point(plane.localPoint,end).minus(plane.body.point(plane.localPoint,current));
                    Vec3 actorTurn=spin.cross(plane.actorOffset).scaled(remaining);
                    double closing=move.plus(actorTurn).minus(surfaceMove).dot(plane.normal);
                    if(closing<0)move=move.minus(plane.normal.scaled(closing));
                }
                BodyMotion hitBody=null;BodyCollisionQuery.Sweep hit=null;
                for(var b:bodies) {
                    var sweep=b.query(current).sweepPassenger(PassengerFrame.box(feet,width,height,frame),move,b.position(end).minus(b.position(current)),candidateHit->planes.stream().noneMatch(
                        plane->plane.body==b&&plane.shape.equals(candidateHit.localShape())&&plane.normal.dot(candidateHit.normal())>.99));
                    if(sweep.isPresent() && (hit==null||firstImpact(b,sweep.get(),hitBody,hit,feet,move,up,current,end,preferred,transfer))) {
                        hit=sweep.get();hitBody=b;
                    }
                }
                if(hit==null) {
                    Move allowed=world.move(feet,frame,move);feet=feet.plus(allowed.displacement());
                    if(stepAvailable && owner==null && grounded && !allowed.blockingNormals().isEmpty()) {
                        var raised=DeckExitStep.tryMove(world,feet,frame,move.minus(allowed.displacement()),
                                wish,width,height,bodies,end);
                        if (raised!=feet) {
                            feet=raised;
                            stepAvailable=false;
                            grounded=false;
                            platform=null;
                        }
                    }
                    actor.withLinearVelocity(blockedVelocity(actor.linearVelocity().minus(spin.cross(centreOffset)),allowed.blockingNormals()).plus(spin.cross(centreOffset)));current=end;break;
                }
                double fraction=hit.fraction(),impact=current+(end-current)*fraction;
                Vec3 partial=move.scaled(Math.max(0,fraction-1e-7));
                Move allowed=world.move(feet,frame,partial);feet=feet.plus(allowed.displacement());
                actor.withLinearVelocity(blockedVelocity(actor.linearVelocity().minus(spin.cross(centreOffset)),allowed.blockingNormals()).plus(spin.cross(centreOffset)));
                actor.withPosition(feet.plus(up.scaled(height/2)));
                var contacts=hitBody.query(impact).contacts(PassengerFrame.box(feet,width,height,frame),.02);
                final Vec3 sweptNormal=hit.normal();
                var actual=contacts.stream().max(Comparator.comparingDouble(c->c.normal().dot(sweptNormal))).orElse(null);
                // A static wall may have clipped the sweep before the actor reached
                // the predicted hull. Recast the remaining time from the real pose.
                if (actual==null && allowed.displacement().minus(partial).lengthSquared()>1e-10) {
                    current=impact;
                    continue;
                }
                Vec3 normal=actual==null?sweptNormal:actual.normal();
                if(actual!=null&&actual.penetration()>1e-7&&actual.penetration()<=.2) {
                    feet=feet.plus(world.move(feet,frame,normal.scaled(actual.penetration()+SEPARATION)).displacement());
                    actor.withPosition(feet.plus(up.scaled(height/2)));
                }
                Vec3 point=actual==null?PassengerFrame.box(feet,width,height,frame).supportCentre(normal.scaled(-1)):actual.point();
                double before=actor.velocityAtPoint(point.minus(actor.position())).minus(hitBody.surfaceVelocity(point,impact)).dot(normal);
                contact(actor,hitBody,impact,point,normal,wish,up,flight&&!passive);
                // The solved moving plane owns this normal for the rest of the substep. Recasting
                // its frozen old orientation would stop valid rotational surface movement.
                planes.add(new Plane(normal,hitBody.localOffset(point,impact),point.minus(feet),hit.localShape(),hitBody));
                if(normal.dot(up)>.6 && before<=.05) {
                    if(platform==null||preferSupport(hitBody.id,platform.id,preferred))platform=hitBody;
                    grounded=true;
                }
                // A solved touching contact should slide on the next sweep. Bound a degenerate
                // zero-progress corner instead of advancing through it or burning an unbounded loop.
                if(fraction<1e-10 && actor.velocityAtPoint(point.minus(actor.position())).minus(hitBody.surfaceVelocity(point,impact)).dot(normal)< -1e-6)break;
                current=impact;
            }
            if(transfer&&platform!=null)preferred=platform.id;
            velocity=actor.linearVelocity().minus(spin.cross(centreOffset));
        }
        // Grounding belongs to the final pose, not the start of the last angular substep. A small
        // resting margin preserves a genuine near contact while still letting an opening jump go.
        if(flight&&(!passive||deferBearing))return new State(feet,velocity,false,-1,frame,-1);
        var support = bearing(bodies, 1, feet, frame, velocity, lastSpin, width, height, preferred,PassengerFrame.up(frame),feet);
        // A rotating slider can briefly lift the sole off both touching edges.
        // Keep walking authority through a short step only if the sole spans
        // two real floors and gravity can arrest separation within one tick.
        // Do not move the actor or change the velocity to force a contact.
        if (support == null && !flight && !input.jump && state.grounded && bodies.size() > 1
                && (input.forward != 0 || input.strafe != 0)) {
            // The last substep can cross a field boundary. Probe along the actual
            // local down at the final pose, including inverted and banked decks.
            var field = continueGravity(bodies,feet.plus(PassengerFrame.up(frame).scaled(height/2)),1,owner,preferred);
            Vec3 gravity = field == null ? world.ambientGravity(feet) : field.acceleration(1);
            support = seam(bodies, feet, frame, velocity, lastSpin, width, height, preferred, seconds, gravity);
        }
        Vec3 up=PassengerFrame.up(frame);
        // Do not release the lease to vanilla for a tick when crossing directly
        // into another field. Free flight and passive actors own their own forces.
        if(!flight)owner=continueGravity(bodies,feet.plus(up.scaled(height/2)),1,owner,support==null?-1:support.body.id);
        int gravityOwner=owner==null?-1:owner.id;
        if(!flight&&gravityOwner<0&&support==null&&up.dot(UP)>.99999&&world.canOrient(feet,Quat.IDENTITY))frame=Quat.IDENTITY;
        return new State(feet,velocity,support!=null,support==null?-1:support.body.id,frame,gravityOwner);
    }

    private record Bearing(BodyMotion body, Vec3 point, double distance, Vec3 normal) {}

    record Landing(BodyMotion body,double fraction,Vec3 feet) {}
    /** First contact before the walking motor owns a vanilla upright actor. */
    static Landing landing(List<BodyMotion> bodies, Vec3 from, Vec3 feet, double width, double height) {
        Vec3 delta=feet.minus(from);
        if(delta.lengthSquared()<64) {
            BodyMotion selected=null;
            BodyCollisionQuery.Sweep best=null;
            Vec3 at=null;
            for(var body:bodies) {
                // Cast a relative chord in the deck's final pose. A rising lift keeps
                // moving after impact. Preserve the actor's tangential world travel.
                var start=body.point(body.localOffset(from,0),1);
                var relative=feet.minus(start);
                var query=body.query(1);
                var hit=query.sweep(box(start,width,height),relative,ZERO,true).orElse(null);
                if(hit==null||hit.normal().y()<=.6)continue;
                if(best==null||firstImpact(body,hit,selected,best,from,delta,UP,0,1,-1,true)) {
                    double closing=-relative.dot(hit.normal());
                    if(closing<0)continue;
                    var end=feet.plus(hit.normal().scaled(closing*(1-hit.fraction())));
                    // A sliding platform may have passed entirely out from under the foot.
                    if(query.contacts(box(end,width,height),SKIN).stream()
                            .noneMatch(c->c.normal().y()>.6 && c.penetration()<.15))continue;
                    best=hit;
                    selected=body;
                    at=end;
                }
            }
            if(best!=null)return new Landing(selected,best.fraction(),at);
        }
        // A stationary passenger can have skin contact without closing motion.
        var actor=box(feet,width,height);
        Bearing best=null;
        for(var body:bodies) {
            var query=body.query(1);
            for(var c:query.contacts(actor,SKIN)) {
                if(c.normal().y()<=.6||c.penetration()>=.15)continue;
                double distance=query.closestPoint(c.localShape(),feet).minus(feet).lengthSquared();
                if(best==null||nearer(distance,c.normal().y(),body.id,best.distance,best.normal.y(),best.body.id,-1))
                    best=new Bearing(body,c.point(),distance,c.normal());
            }
        }
        return best==null?null:new Landing(best.body,1,feet);
    }

    /** Resolve the first deck impulse against the actual position allowed by the world.
     * Field ownership and physical support can belong to different members of a joint. */
    static State board(List<BodyMotion> bodies,Vec3 from,Vec3 feet,Vec3 velocity,
                       double width,double height,WorldMove world) {
        var landing=landing(bodies,from,feet,width,height);
        if(landing==null)return null;
        var deck=landing.body;
        var candidate=List.of(deck);
        var at=landing.feet;
        var contact=bearing(candidate,1,at,Quat.IDENTITY,velocity,ZERO,width,height,-1,UP,at);
        if(contact==null)return null;
        if(!at.equals(feet)) {
            var actual=feet.plus(world.move(feet,at.minus(feet)));
            if(!actual.equals(at)) {
                at=actual;
                contact=bearing(candidate,1,at,Quat.IDENTITY,velocity,ZERO,width,height,-1,UP,at);
                if(contact==null)return null;
            }
        }
        var centre=at.plus(UP.scaled(height/2));
        var actor=new D6PhysicsBody().withMass(1).withInertia(D6Mat3.diagonal(1e12,1e12,1e12))
            .withPosition(centre).withLinearVelocity(velocity);
        contact(actor,deck,1,contact.point,contact.normal,ZERO,UP,false);
        var field=gravityAt(bodies,centre,1,-1,deck.id);
        return new State(at,actor.linearVelocity(),true,deck.id,Quat.IDENTITY,field==null?-1:field.id);
    }

    /** Only simultaneous walkable impacts compete for the landing load.
     * A wall, ceiling or earlier hit always keeps its ordinary CCD priority. */
    private static boolean firstImpact(BodyMotion candidate,BodyCollisionQuery.Sweep next,
                                       BodyMotion selected,BodyCollisionQuery.Sweep current,
                                       Vec3 feet,Vec3 move,Vec3 up,double start,double end,int previous,boolean transfer) {
        double delta=next.fraction()-current.fraction();
        if(!transfer||Math.abs(delta)>1e-9)return delta<0;
        double a=next.normal().dot(up),b=current.normal().dot(up);
        if(a<=.6||b<=.6)return delta<0;
        double time=start+(end-start)*next.fraction();
        var landing=feet.plus(move.scaled(next.fraction()));
        double d=candidate.query(time).closestPoint(next.localShape(),landing).minus(landing).lengthSquared();
        double best=selected.query(time).closestPoint(current.localShape(),landing).minus(landing).lengthSquared();
        return nearer(d,a,candidate.id,best,b,selected.id,previous);
    }

    private static Bearing seam(List<BodyMotion> bodies, Vec3 feet, Quat frame, Vec3 velocity,
                                Vec3 spin, double width, double height, int previous, double seconds, Vec3 gravity) {
        var up = PassengerFrame.up(frame);
        if (up.dot(gravity.normalized()) > -.99) return null;
        var box = PassengerFrame.box(feet, width, height, frame);
        var down = up.scaled(-.06);
        Bearing primary = null, adjacent = null;
        for (var body : bodies) {
            var query = body.query(1);
            var hit = query.sweep(box, down, ZERO, true).orElse(null);
            if (hit == null || hit.normal().dot(up) < .98) continue;
            var point = query.closestPoint(hit.localShape(), feet);
            var relative = velocity.plus(spin.cross(point.minus(feet))).minus(body.surfaceVelocity(point, 1));
            double restoringSpeed = -gravity.dot(hit.normal()) * seconds;
            if (Math.abs(relative.dot(hit.normal())) > restoringSpeed + 1e-8) continue;
            var next = new Bearing(body, point, point.minus(feet).lengthSquared(), hit.normal());
            if (body.id == previous) primary = next;
            else if (adjacent == null || next.distance < adjacent.distance - 1e-8
                    || Math.abs(next.distance-adjacent.distance)<=1e-8 && body.id<adjacent.body.id) adjacent = next;
        }
        if (primary == null || adjacent == null || Math.abs(primary.point.minus(adjacent.point).dot(up)) > .01)
            return null;
        return adjacent.distance < primary.distance - 1e-8 ? adjacent : primary;
    }

    private static Bearing bearing(List<BodyMotion> bodies, double time, Vec3 feet, Quat frame, Vec3 velocity,
                                   Vec3 spin, double width, double height, int previous, Vec3 up, Vec3 reference) {
        var box = PassengerFrame.box(feet, width, height, frame);
        Bearing best = null;
        for (var body : bodies) {
            var query = body.query(time);
            for (var contact : query.contacts(box, .01)) {
                double alignment = contact.normal().dot(up);
                if (alignment <= .6 || contact.penetration() > .2) continue;
                Vec3 relative = velocity.plus(spin.cross(contact.point().minus(feet))).minus(body.surfaceVelocity(contact.point(), time));
                if (relative.dot(contact.normal()) >= .1) continue;
                double distance = query.closestPoint(contact.localShape(), reference).minus(reference).lengthSquared();
                // Prefer the actual nearest bearing surface, then its alignment and previous owner.
                if (best == null || nearer(distance,alignment,body.id,best.distance,best.normal.dot(up),best.body.id,previous)) {
                    best = new Bearing(body, contact.point(), distance, contact.normal());
                }
            }
        }
        return best;
    }
    private static boolean nearer(double distance,double alignment,int id,double best,double bestAlignment,int bestId,int previous) {
        if(Math.abs(distance-best)>1e-8)return distance<best;
        if(Math.abs(alignment-bestAlignment)>1e-7)return alignment>bestAlignment;
        return preferSupport(id,bestId,previous);
    }
    private static boolean preferSupport(int candidate,int selected,int previous) {
        if(candidate==previous)return true;
        if(selected==previous)return false;
        return candidate<selected;
    }
    private static BodyMotion continueGravity(List<BodyMotion> bodies,Vec3 centre,double time,BodyMotion owner,int support){
        if(owner!=null&&(owner.weightless()||bodies.size()==1)&&owner.gravity(centre,time).isPresent())return owner;
        return gravityAt(bodies,centre,time,owner==null?-1:owner.id,support);
    }
    static BodyMotion gravityAt(List<BodyMotion> bodies,Vec3 centre,double time,int retained,int support){
        BodyMotion best=null;
        for(var body:bodies) {
            if(!body.hasGravity()||body.gravity(centre,time).isEmpty())continue;
            // A powered neighbour's approach halo cannot leak into a
            // powerless cabin. Retain the previous owner within the same tier.
            if(body.weightless()&&body.id==retained)return body;
            if(best==null||body.weightless()&&!best.weightless()
                    ||body.weightless()==best.weightless()&&(body.id==retained
                        ||best.id!=retained&&preferSupport(body.id,best.id,support)))best=body;
        }
        return best;
    }
    private static void contact(D6PhysicsBody actor,BodyMotion body,double t,Vec3 point,Vec3 normal,Vec3 wish,Vec3 up,boolean flight) {
        var proxy=body.proxy(t);Vec3 beforeV=proxy.linearVelocity();
        var constraint=new BodyContactConstraint(actor,proxy,point,normal,flight?0:.65,!flight&&normal.dot(up)>.6?wish:ZERO);
        for(int pass=0;pass<8;pass++)constraint.solve();
        Vec3 impulse=proxy.linearVelocity().minus(beforeV).scaled(proxy.mass());
        // The same contact point/offset generated this reaction on the pose-specific D6 proxy.
        body.react(impulse,point.minus(proxy.position()));
    }
    private static Vec3 blockedVelocity(Vec3 velocity,List<Vec3> normals) {
        // An oblique world contact removes only its closing normal speed, never all XYZ axes.
        for(var normal:normals){double closing=velocity.dot(normal);if(closing<0)velocity=velocity.minus(normal.scaled(closing));}
        return velocity;
    }
    static boolean canOrient(Vec3 feet,Quat frame,List<BodyMotion> bodies,double t,double width,double height,Motion world) {
        if(!world.canOrient(feet,frame))return false;
        Vec3 up=PassengerFrame.up(frame);
        for(var b:bodies)for(var c:b.query(t).contacts(PassengerFrame.box(feet,width,height,frame),0))
            if(c.penetration()>(c.normal().dot(up)>.6?.02:1e-5))return false;
        return true;
    }
}
