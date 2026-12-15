package com.terminaldetector.drmd.client.flight;

import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.network.FlightBodyNetworking;
import com.terminaldetector.drmd.world.contraption.*;
import com.terminaldetector.drmd.world.contraption.boarding.*;
import com.terminaldetector.drmd.forge.client.networking.v1.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import java.util.*;

/** Shared CCD prediction, with bounded replay of the suit integrator's velocity increments.
 * Ship motion never supplies a player-local position anchor. */
public final class FlightBodyClient {
    private record Prediction(Vec3 impulse,DynamicBodyAttachment.State state,boolean terrainOnly) {}
    static final class CommandLease {
        private Object world;
        private boolean active;

        void update(Object world, boolean active) {
            this.world = world;
            this.active = active;
        }

        boolean ownsVelocity(Object currentWorld) {
            return active && currentWorld == world;
        }
    }
    private static final NavigableMap<Integer,Prediction> HISTORY=new TreeMap<>();
    private static final BoardingEpochBarrier TRANSFERS=new BoardingEpochBarrier();
    private static final CommandLease LEASE = new CommandLease();
    private static int epoch=-1,sequence;
    private static Vec3 correction=new Vec3(0,0,0),lastVelocity;
    private static FlightBodyNetworking.State waitingForShape;
    private static FlightBodyNetworking.State latestFreeFlight;
    private static boolean lastSnapshotHadNoBodies;
    private static final boolean TRACE = Boolean.getBoolean("drmd.flightTrace");
    private static int lastTraceTick=Integer.MIN_VALUE;
    private FlightBodyClient(){}
    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(FlightBodyNetworking.State.ID,(p,c)->c.client().execute(()->receive(p)));
        ClientPlayConnectionEvents.DISCONNECT.register((h,c)->resetConnection());ClientPlayConnectionEvents.JOIN.register((h,s,c)->resetConnection());
        com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents.START_CLIENT_TICK.register(c->flushFreeFlight());
        com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(c->{if(waitingForShape!=null&&c.world!=null&&ready(waitingForShape)){var packet=waitingForShape;waitingForShape=null;apply(packet);}});
    }
    public static void clear(){LEASE.update(null,false);epoch=-1;sequence=0;HISTORY.clear();correction=new Vec3(0,0,0);lastVelocity=null;waitingForShape=null;latestFreeFlight=null;lastSnapshotHadNoBodies=false;}
    private static void resetConnection(){TRANSFERS.reset();clear();}
    public static void externalTeleport(){TRANSFERS.retireSeen();clear();}
    public static boolean active(){return LEASE.active;}
    public static boolean ownsVelocity(World world){return LEASE.ownsVelocity(world);}
    public static int pending(){return HISTORY.size();}
    public static int sequence(){return sequence;}
    public static DynamicBodyAttachment.State predictedState(int sequence){var p=HISTORY.get(sequence);return p==null?null:p.state();}
    private static boolean ready(FlightBodyNetworking.State packet) {
        var w=MinecraftClient.getInstance().world;if(w==null||!w.getRegistryKey().getValue().equals(packet.dimension()))return false;
        for(var geometry:packet.geometry()) {
            var body=BodySpatialIndex.find(w,geometry.entity()).orElse(null);
            if(body==null||body.cells().isEmpty()||body.shapeRevision()!=geometry.revision())return false;
        }
        return true;
    }
    private static DynamicBodyAttachment.State state(PlayerEntity p,Vec3 velocity) {
        // Retain the existing upright suit collision shape. Walking publishes its own frame
        // after H-off; flight thrust/model/camera orientation remains owned by ShipAttitude.
        return new DynamicBodyAttachment.State(BoardingSystem.pure(p.getPos()),velocity,false,-1);
    }
    private static List<BodyMotion> motions(PlayerEntity p,DynamicBodyAttachment.State state,int lead) {
        var offset=BoardingSystem.mc(state.feet()).subtract(p.getPos());
        var box=offset.lengthSquared()==0?p.getBoundingBox():p.getBoundingBox().offset(offset);
        var delta=BoardingSystem.mc(state.velocity().scaled(.05));
        int ticks=Math.clamp(lead,0,16);
        var candidates=BodySpatialIndex.querySwept(p.getWorld(),box,delta,FlightBodySystem.predictionMargin(ticks));
        if(candidates.isEmpty())return List.of();
        var area=box.stretch(delta).expand(FlightBodySystem.predictionMargin(0));
        // Free prediction has no forces and its speed limiter can only shorten
        // the linear path. Test the whole lead interval before allocating inertia
        // tensors or integrating any of the candidate rotations.
        List<BlockBodyEntity> tracked=null;
        boolean inReach=false;
        for(var body:candidates) {
            if(body.cells().isEmpty())continue;
            var pos=body.massPosition();double r=body.radius();
            var end=body.boardingMotionPaused()?pos:pos.plus(body.physics().linearVelocity().scaled((ticks+1)*.05));
            if (!FlightBodySystem.passes(area,pos,end,r))continue;
            if(tracked==null)tracked=new ArrayList<>();
            tracked.add(body);
            if(!inReach) {
                inReach=FlightBodySystem.mayTouch(state,p.getWidth(),p.getHeight(),pos,end,r);
            }
        }
        if(!inReach||tracked==null)return List.of();
        boolean contactPossible=false;
        var result=new ArrayList<BodyMotion>(tracked.size());
        for(var body:tracked) {
            var pos=body.massPosition();
            var dynamics=new D6PhysicsBody().withLimits(512,2).withMass(body.physicsMass()).withInertia(body.physics().inertia())
                .withPosition(pos).withRotation(body.rotation()).withLinearVelocity(body.physics().linearVelocity()).withAngularMomentum(body.physics().angularMomentum());
            boolean paused=body.boardingMotionPaused();if(!paused)for(int i=0;i<ticks;i++)dynamics.step(.05);
            var from=dynamics.position();var before=dynamics.rotation();if(!paused)dynamics.step(.05);
            if(!contactPossible)contactPossible=FlightBodySystem.mayTouch(state,p.getWidth(),p.getHeight(),from,dynamics.position(),body.radius());
            result.add(new BodyMotion(body.getId(),body.collider(),body.localCentre(),from,before,dynamics.position(),dynamics.rotation(),dynamics,BodyGravityField.NONE,paused));
        }
        return contactPossible?result:List.of();
    }
    // A native world reserves position authority before the first body packet.
    // Don't move locally or spool thrust until the server can consume this step.
    static boolean beginStep(PlayerEntity p) {
        if (LEASE.world!=null && LEASE.world!=p.getWorld()) clear();
        if (waitingForShape!=null) return false;
        if (!active()) return !FlightBodySystem.nativeAuthority(p);
        return HISTORY.size()<16 && ClientPlayNetworking.canSend(FlightBodyNetworking.Input.ID);
    }

    /** Null retains ordinary flight when no hull or authority lease is nearby. */
    public static Vec3d travel(PlayerEntity p,Vec3d integrated) {
        if(!DescentClientState.enabled){clear();return null;}
        if(!active()&&FlightBodySystem.nearby(p,integrated).isEmpty())return null;
        var start=state(p,BoardingSystem.pure(integrated));
        boolean correctingPosition=active()&&correction.lengthSquared()>4e-6;
        if(correctingPosition) {
            double length=correction.length();
            boolean cubicFlight = lastSnapshotHadNoBodies && FlightBodySystem.nativeAuthority(p);
            double limit = FlightReconciliation.stepLimit(length, cubicFlight);
            var fix = length > limit ? correction.scaled(limit / length) : correction;
            // Pure replay finds a safe correction against both current hull material and the
            // same loaded-world snapshot, then executes only that checked world displacement.
            var correcting=state(p,fix.scaled(20));
            var correctionHulls=motions(p,correcting,0);
            if (!correctionHulls.isEmpty() && limit > .2) {
                cubicFlight = false;
                fix = correction.scaled(.2 / length);
                correcting = state(p,fix.scaled(20));
            }
            var correctionWorld=BoardingWorldMotion.captureFlight(p,correcting,correctionHulls);
            var safe=DynamicBodyAttachment.freeFlight(correcting,correctionHulls,p.getWidth(),p.getHeight(),.05,correctionWorld.preview());
            var actual=correctionWorld.move(correcting.feet(),Quat.IDENTITY,safe.feet().minus(correcting.feet()));
            correction=correction.minus(actual.displacement());
            // When the client hits the streaming fence first, another input advances the server
            // while the client stays behind. Let in-flight commands drain, and catch up using
            // only the collision-checked displacement above. Never stall steering at a solid wall.
            if (cubicFlight && correctionHulls.isEmpty() && lastVelocity != null
                    && FlightReconciliation.waitForClient(correction.lengthSquared(),
                        actual.displacement().lengthSquared(), correctionWorld.loadingBlocks(correcting.feet(),fix))) {
                p.setVelocity(BoardingSystem.mc(lastVelocity.scaled(.05)));
                p.fallDistance = 0;
                return BoardingSystem.mc(lastVelocity);
            }
            start=state(p,BoardingSystem.pure(integrated));
        }
        Vec3 impulse=lastVelocity==null?new Vec3(0,0,0):start.velocity().minus(lastVelocity);
        var hulls=motions(p,start,0);
        var worldMotion=BoardingWorldMotion.captureFlight(p,start,hulls);
        var after=DynamicBodyAttachment.freeFlight(start,hulls,p.getWidth(),p.getHeight(),.05,
                FlightHullContact.worldMotion(p,start,hulls,worldMotion,false));
        p.setVelocity(BoardingSystem.mc(after.velocity().scaled(.05)));p.setOnGround(false);p.fallDistance=0;
        if(active()) {
            int seq=sequence++;HISTORY.put(seq,new Prediction(impulse,after,hulls.isEmpty()&&!correctingPosition));
            // The channel was checked at the start of this same client-thread step.
            if (FlightBodySystem.nativeAuthority(p)) DescentKeybinds.sendInput(MinecraftClient.getInstance());
            ClientPlayNetworking.send(new FlightBodyNetworking.Input(epoch,seq));
        }
        lastVelocity=after.velocity();return BoardingSystem.mc(after.velocity());
    }
    /** A burst can acknowledge several commands before the next simulated movement. Only the
     * newest obstacle-free snapshot replays the remaining inputs. Shape/epoch transitions stay ordered. */
    private static void receive(FlightBodyNetworking.State packet) {
        var client = MinecraftClient.getInstance();
        if (client.player != null && client.world == LEASE.world && active() && packet.active()
                && packet.epoch() == epoch && packet.dimension().equals(client.world.getRegistryKey().getValue())
                && lastSnapshotHadNoBodies && packet.geometry().isEmpty() && waitingForShape == null
                && (latestFreeFlight == null || packet.acknowledgment() >= latestFreeFlight.acknowledgment())
                && com.terminaldetector.drmd.world.access.CubicAvailability.backend(client.world)
                    == com.terminaldetector.drmd.world.access.CubicAvailability.Backend.NATIVE_CUBIC) {
            if (finite(packet)) latestFreeFlight = packet;
            return;
        }
        flushFreeFlight();
        apply(packet);
    }

    static void flushFreeFlight() {
        if (TRACE) {
            var p=MinecraftClient.getInstance().player;
            if (p!=null && DescentClientState.enabled && p.age!=lastTraceTick && p.age%10==0) {
                lastTraceTick=p.age;
                com.terminaldetector.drmd.DescentMod.LOGGER.info(
                    "FLIGHT_CLIENT age={} epoch={} active={} send={} seq={} pending={} oldest={} bufferedAck={} waitShapes={} error={} pos={}",
                    p.age,epoch,active(),ClientPlayNetworking.canSend(FlightBodyNetworking.Input.ID),sequence,
                    HISTORY.size(),HISTORY.isEmpty()?-1:HISTORY.firstKey(),latestFreeFlight==null?-2:latestFreeFlight.acknowledgment(),
                    waitingForShape==null?0:waitingForShape.geometry().size(),correction.length(),p.getPos());
            }
        }
        var next = latestFreeFlight;
        if (next != null) {
            latestFreeFlight = null;
            apply(next);
        }
    }

    private static boolean finite(FlightBodyNetworking.State packet) {
        return Double.isFinite(packet.x()*packet.x() + packet.y()*packet.y() + packet.z()*packet.z())
                && Double.isFinite(packet.vx()*packet.vx() + packet.vy()*packet.vy() + packet.vz()*packet.vz());
    }

    // An exact terrain-only acknowledgment already has all subsequent command
    // sweeps. Don't recapture terrain and rebuild collision trees for every tick of
    // latency. The next input still sweeps the live world. A moving deck, correction
    // or external push must continue through the full reconciliation below.
    private static boolean confirmed(PlayerEntity player, FlightBodyNetworking.State packet, Vec3 feet, Vec3 velocity) {
        if (!active() || !packet.active() || packet.epoch()!=epoch || waitingForShape!=null
                || !lastSnapshotHadNoBodies || !packet.geometry().isEmpty()
                || correction.lengthSquared()>4e-6 || lastVelocity==null) return false;
        var acknowledged=HISTORY.get(packet.acknowledgment());
        if (acknowledged==null || !acknowledged.terrainOnly()
                || !FlightReconciliation.matches(acknowledged.state().feet(),acknowledged.state().velocity(),feet,velocity))
            return false;
        for (var prediction:HISTORY.values()) if (!prediction.terrainOnly()) return false;
        var latest=HISTORY.lastEntry().getValue().state();
        return FlightReconciliation.matches(latest.feet(),latest.velocity(),BoardingSystem.pure(player.getPos()),lastVelocity);
    }

    private static void apply(FlightBodyNetworking.State packet) {
        var mc=MinecraftClient.getInstance();var p=mc.player;
        if(p==null||mc.world==null||!mc.world.getRegistryKey().getValue().equals(packet.dimension())||!DescentClientState.enabled)return;
        if(LEASE.world!=null&&LEASE.world!=mc.world)clear();
        if(packet.epoch()<epoch||!TRANSFERS.accepts(packet.epoch()))return;
        var velocity=new Vec3(packet.vx(),packet.vy(),packet.vz());var feet=new Vec3(packet.x(),packet.y(),packet.z());
        if(!finite(packet))return;
        if(!TRANSFERS.observe(packet.epoch(),packet.acknowledgment())) {
            if (TRACE && p.age%10==0) com.terminaldetector.drmd.DescentMod.LOGGER.info(
                "FLIGHT_OLD_ACK age={} epoch={} ack={} seq={}",p.age,packet.epoch(),packet.acknowledgment(),sequence);
            return;
        }
        if (confirmed(p,packet,feet,velocity)) {
            HISTORY.headMap(packet.acknowledgment(),true).clear();
            return;
        }
        if(packet.active()&&!ready(packet)){waitingForShape=packet;return;}
        waitingForShape=null;
        lastSnapshotHadNoBodies = packet.geometry().isEmpty();
        if(epoch!=packet.epoch()||!active()||packet.acknowledgment()>=sequence) {
            // Prediction can rejoin a live lease at the first unacknowledged command.
            epoch=packet.epoch();sequence=Math.max(0,packet.acknowledgment()+1);HISTORY.clear();
        }
        LEASE.update(mc.world,packet.active());HISTORY.headMap(packet.acknowledgment(),true).clear();
        var replay=new DynamicBodyAttachment.State(feet,velocity,false,-1);int lead=0;
        BoardingWorldMotion replayWorld=null;
        for(var entry:HISTORY.entrySet()) {
            var v=replay.velocity().plus(entry.getValue().impulse());
            var from=new DynamicBodyAttachment.State(replay.feet(),v,false,-1);
            var hulls=motions(p,from,lead++);
            replayWorld=BoardingWorldMotion.captureFlightReplay(p,from,hulls,replayWorld);
            replay=DynamicBodyAttachment.freeFlight(from,hulls,p.getWidth(),p.getHeight(),.05,
                    FlightHullContact.worldMotion(p,from,hulls,replayWorld,true));
            entry.setValue(new Prediction(entry.getValue().impulse(),replay,hulls.isEmpty()));
        }
        correction=replay.feet().minus(BoardingSystem.pure(p.getPos()));lastVelocity=replay.velocity();
        DescentFlightMotion.contactVelocity(BoardingSystem.mc(lastVelocity));
        if(!active()){TRANSFERS.retireThrough(packet.epoch());HISTORY.clear();lastVelocity=null;correction=new Vec3(0,0,0);}
    }
}
