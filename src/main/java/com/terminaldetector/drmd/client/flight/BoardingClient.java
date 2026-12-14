package com.terminaldetector.drmd.client.flight;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.network.BoardingNetworking;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.contraption.boarding.*;
import com.terminaldetector.drmd.forge.client.networking.v1.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.util.math.Vec3d;
import java.util.*;

/** Owner prediction; received positions correct prediction errors, never attach to a local anchor. */
public final class BoardingClient {
    private static DynamicBodyAttachment.State state;
    private record Prediction(DynamicBodyAttachment.Input input,DynamicBodyAttachment.State state) {}
    private static final NavigableMap<Integer,Prediction> HISTORY=new TreeMap<>();
    private static final int MAX_OUTSTANDING=16;
    private static Object world;
    private static ClientPlayerEntity leaseOwner;
    private static int epoch=-1,sequence;
    private static final BoardingEpochBarrier TRANSFERS=new BoardingEpochBarrier();
    private static Vec3 correction=new Vec3(0,0,0);
    private static boolean jumpHeld;
    private static BoardingNetworking.State waitingForShape;
    private static ClientPlayerEntity readyOwner;
    public record BodyView(Vec3 position,Quat rotation) {}

    // The artificial gravity source, the bearing and a neighbouring deck can all
    // move independently. Only FIXED joints share an extrapolated rigid frame.
    private static final Map<Integer,PredictedDeck> ROOTS=new LinkedHashMap<>();
    private static final Map<Integer,PredictedDeck> MEMBERS=new HashMap<>();
    private static final class PredictedDeck {
        final int id;
        final BoardingNetworking.BodyState snapshot;
        final boolean required;
        final Map<Integer,BoardingNetworking.FixedBody> members=new HashMap<>();
        BodyView previous,current,pending;
        int age=-1,advanced;
        D6PhysicsBody dynamics;
        PredictedDeck(int id, BoardingNetworking.BodyState snapshot, boolean required, PredictedDeck old) {
            this.id=id;this.snapshot=snapshot;this.required=required;
            for(var member:snapshot.fixed())members.put(member.id(),member);
            if(old==null)return;
            var anchor=members.get(id);var prior=old.members.get(id);
            if(anchor!=null&&prior!=null&&anchor.uuid().equals(prior.uuid())&&anchor.portalEpoch()==prior.portalEpoch()) {
                previous=old.previous;current=old.current;age=old.age;
            }
        }
    }
    public static BodyView bodyView(BlockBodyEntity body,float delta) {
        var deck=MEMBERS.get(body.getId());
        if(deck==null||deck.current==null||state==null||waitingForShape!=null||body.getWorld()!=world)return null;
        var member=deck.members.get(body.getId());
        if(!matches(body,member))return null;
        double alpha=Math.max(0,Math.min(1,delta));
        var anchor=new BodyView(deck.previous.position().plus(deck.current.position().minus(deck.previous.position()).scaled(alpha)),
            ImmPtlQuaternions.interpolate(deck.previous.rotation(),deck.current.rotation(),alpha).normalized());
        if(body.getId()==deck.id)return anchor;
        return new BodyView(anchor.position().plus(anchor.rotation().rotate(new Vec3(member.x(),member.y(),member.z()))),
            ImmPtlQuaternions.hamiltonProduct(anchor.rotation(),new Quat(member.qx(),member.qy(),member.qz(),member.qw())).normalized());
    }
    private static boolean matches(BlockBodyEntity body,BoardingNetworking.FixedBody member) {
        return body!=null&&!body.isRemoved()&&!body.cells().isEmpty()&&body.getUuid().equals(member.uuid())
            &&body.shapeRevision()==member.shapeRevision()&&body.portalEpoch()==member.portalEpoch();
    }
    private static boolean geometryReady(BoardingNetworking.State packet) {
        if(packet.body()==null)return true;
        if(!fixedReady(packet.body(),packet.primaryId()))return false;
        for(var deck:packet.decks())if(deck.id()==packet.support()&&!fixedReady(deck.motion(),deck.id()))return false;
        return true;
    }
    private static boolean fixedReady() {
        for(var deck:ROOTS.values())if(deck.required&&!fixedReady(deck.snapshot,deck.id))return false;
        return true;
    }
    private static boolean fixedReady(BoardingNetworking.BodyState snapshot,int anchorId){
        if(snapshot.fixed()==null)return false;
        var client=MinecraftClient.getInstance();if(client.world==null)return false;boolean anchor=false;
        for(var member:snapshot.fixed()){
            var body=BodySpatialIndex.find(client.world,member.id()).orElse(null);if(!matches(body,member))return false;
            if(member.id()==anchorId){
                if(member.shapeRevision()!=snapshot.shapeRevision()||member.x()*member.x()+member.y()*member.y()+member.z()*member.z()>1e-12||Math.abs(member.qw())<1-1e-6)return false;
                anchor=true;
            }
        }return anchor;
    }
    private static void install(BoardingNetworking.State packet){
        if(epoch!=packet.epoch())ROOTS.clear();
        var next=new LinkedHashMap<Integer,PredictedDeck>();
        if(packet.body()!=null) {
            int id=packet.primaryId();
            next.put(id,new PredictedDeck(id,packet.body(),true,ROOTS.get(id)));
            for(var other:packet.decks()) {
                boolean required=other.id()==packet.support();
                // An untracked neighbouring hull must never hold up the actual support.
                if(required||fixedReady(other.motion(),other.id()))
                    next.put(other.id(),new PredictedDeck(other.id(),other.motion(),required,ROOTS.get(other.id())));
            }
        }
        ROOTS.clear();ROOTS.putAll(next);MEMBERS.clear();
        for(var deck:ROOTS.values())for(var id:deck.members.keySet())MEMBERS.put(id,deck);
    }
    private static void stageBodyViews(java.util.List<BodyMotion> bodies) {
        for(var b:bodies) {
            var deck=ROOTS.get(b.id);if(deck==null||deck.dynamics==null)continue;
            if(deck.current==null)deck.previous=deck.current=new BodyView(b.position(0),b.rotation(0));
            deck.pending=new BodyView(b.position(1),b.rotation(1));
        }
    }
    private static void publishBodyViews(ClientPlayerEntity player) {
        // Commit once on the player's movement tick, not on packet delivery.
        // If no packet arrived, do not loop the last interpolation over and over.
        for(var deck:ROOTS.values()) {
            if(deck.current==null)continue;
            if(deck.previous==null||deck.age!=player.age)deck.previous=deck.current;
            if(deck.pending!=null){deck.current=deck.pending;deck.pending=null;}
            deck.age=player.age;
        }
    }
    private static void shapeChanged(BlockBodyEntity body,Vec3 oldCentre) {
        var deck=ROOTS.get(body.getId());
        if(deck==null||deck.current==null||!deck.members.get(body.getId()).uuid().equals(body.getUuid()))return;
        Vec3 delta=body.localCentre().minus(oldCentre);
        var v=deck.current;deck.current=new BodyView(v.position().plus(v.rotation().rotate(delta)),v.rotation());
        v=deck.previous;deck.previous=new BodyView(v.position().plus(v.rotation().rotate(delta)),v.rotation());
        v=deck.pending;if(v!=null)deck.pending=new BodyView(v.position().plus(v.rotation().rotate(delta)),v.rotation());
    }
    private BoardingClient() {}
    public static void register() {
        BlockBodyEntity.clientShapeListener(BoardingClient::shapeChanged);
        ClientPlayNetworking.registerGlobalReceiver(BoardingNetworking.State.ID,(p,c)->c.client().execute(()->apply(p)));
        ClientPlayConnectionEvents.DISCONNECT.register((h,c)->{clear();TRANSFERS.reset();BoardingPose.clearClient();readyOwner=null;});
        ClientPlayConnectionEvents.JOIN.register((h,s,c)->{clear();TRANSFERS.reset();BoardingPose.clearClient();readyOwner=null;});
        com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(c->{
            // Respawn can replace the player in the same world. The previous
            // player's queued geometry and movement must not attach to the new one.
            if(leaseOwner!=null&&(leaseOwner!=c.player||world!=c.world))externalTeleport();
            if(waitingForShape!=null&&c.world!=null) {
                var pending=waitingForShape;
                if(geometryReady(pending)){waitingForShape=null;apply(pending);}
            }
            if(c.player!=null&&c.player!=readyOwner&&ClientPlayNetworking.canSend(BoardingNetworking.Ready.ID)) {
                ClientPlayNetworking.send(new BoardingNetworking.Ready(BoardingNetworking.PROTOCOL));readyOwner=c.player;
            }
        });
    }
    public static boolean drives(ClientPlayerEntity p) {
        return state!=null&&p==leaseOwner&&p.getWorld()==world&&!DescentPlayerData.get(p).isEnabled()&&!p.isSpectator()&&!p.hasVehicle();
    }
    /** Server ownership starts before a large hull's tracked geometry finishes loading.
     * Vanilla gravity must not run a second motor while that authoritative state waits. */
    public static boolean ownsMovement(ClientPlayerEntity p) {
        return drives(p)||(p==leaseOwner&&p.getWorld()==world&&waitingForShape!=null&&waitingForShape.active()
            &&p.getWorld().getRegistryKey().getValue().equals(waitingForShape.dimension())
            &&!DescentPlayerData.get(p).isEnabled()&&!p.isSpectator()&&!p.hasVehicle());
    }
    public static DynamicBodyAttachment.State state(){return state;}
    public static int epoch(){return epoch;}
    public static int sequence(){return sequence;}
    /** Prediction at the same processed input as a server acknowledgment, for diagnostics. */
    public static DynamicBodyAttachment.State predictedState(int acknowledgment){
        var p=HISTORY.get(acknowledgment);return p==null?null:p.state();
    }
    public static void clear(){var p=MinecraftClient.getInstance().player;if(p!=null&&(leaseOwner==null||p==leaseOwner))BoardingPose.clear(p);state=null;world=null;leaseOwner=null;epoch=-1;sequence=0;HISTORY.clear();correction=new Vec3(0,0,0);jumpHeld=false;waitingForShape=null;ROOTS.clear();MEMBERS.clear();}
    /** Vanilla owns an explicit transfer. Retire old corrections and pending geometry;
     * the next server boarding lease has a new epoch and may acquire normally. */
    public static void externalTeleport(){TRANSFERS.retireSeen();clear();}
    private static void apply(BoardingNetworking.State p) {
        var mc=MinecraftClient.getInstance();var player=mc.player;
        if(player==null||mc.world==null)return;
        if(!mc.world.getRegistryKey().getValue().equals(p.dimension()))return;
        if(leaseOwner!=null&&(leaseOwner!=player||world!=mc.world))externalTeleport();
        if(DescentPlayerData.get(player).isEnabled()){
            // A suit switch can precede delivery of the old deck's last message.
            // Honour the closure even though the suit now owns the velocity.
            if(!p.active())TRANSFERS.retireThrough(p.epoch());
            externalTeleport();return;
        }
        if(p.epoch()<epoch||!TRANSFERS.accepts(p.epoch()))return;
        Vec3 feet=new Vec3(p.x(),p.y(),p.z()),velocity=new Vec3(p.vx(),p.vy(),p.vz());
        if(!Double.isFinite(feet.lengthSquared())||!Double.isFinite(velocity.lengthSquared()))return;
        var authoritative=new DynamicBodyAttachment.State(feet,velocity,p.grounded(),p.support(),p.pose().frame(),p.pose().gravityOwner());
        if(!TRANSFERS.observe(p.epoch(),p.acknowledgment()))return;
        if(!p.active()) {
            if(state!=null||waitingForShape!=null) {
                player.move(MovementType.SELF,BoardingSystem.mc(feet.minus(BoardingSystem.pure(player.getPos()))));
                player.setVelocity(BoardingSystem.mc(velocity.scaled(.05)));player.setOnGround(false);
            }
            TRANSFERS.retireThrough(p.epoch());clear();return;
        }
        leaseOwner=player;world=mc.world;
        if(!geometryReady(p)){waitingForShape=p;return;}
        waitingForShape=null;
        install(p);
        if(state==null||epoch!=p.epoch()) {
            epoch=p.epoch();sequence=p.acknowledgment()+1;HISTORY.clear();correction=new Vec3(0,0,0);
            var origin=new DynamicBodyAttachment.State(BoardingSystem.pure(player.getPos()),velocity,p.grounded(),p.support(),authoritative.frame(),authoritative.gravityOwner());
            BoardingWorldMotion.capture(player,origin,false).move(origin.feet(),origin.frame(),feet.minus(origin.feet()));
            state=new DynamicBodyAttachment.State(BoardingSystem.pure(player.getPos()),velocity,p.grounded(),p.support(),authoritative.frame(),authoritative.gravityOwner());
            BoardingPose.publish(player,state.frame());
        } else {
            HISTORY.headMap(p.acknowledgment(),true).clear();
            var replay=authoritative;int lead=0;
            boolean piloting=UfoControlClient.active();
            for(var entry:HISTORY.entrySet()) {
                var command=entry.getValue().input();
                if(piloting)command=command.lookOnly();
                var bodies=nearby(player,replay,lead++);
                var worldCommand=new DynamicBodyAttachment.Input(command.strafe(),command.forward(),command.jump(),replay.frame().rotate(command.look()));
                replay=DynamicBodyAttachment.step(replay,worldCommand,bodies,player.getWidth(),player.getHeight(),.05,BoardingWorldMotion.capture(player,replay,true));
                entry.setValue(new Prediction(command,replay));
                // With a full input window travel() deliberately submits no new
                // command. A repeated ACK can still carry a newer physical pose.
                if(lead==HISTORY.size()&&lead>=MAX_OUTSTANDING)stageBodyViews(bodies);
            }
            correction=replay.feet().minus(BoardingSystem.pure(player.getPos()));
            orientLook(player,state.frame(),replay.frame(),replay.gravityOwner());
            state=new DynamicBodyAttachment.State(BoardingSystem.pure(player.getPos()),replay.velocity(),replay.grounded(),replay.support(),replay.frame(),replay.gravityOwner());
            BoardingPose.publish(player,state.frame());
        }
    }
    public static void travel(ClientPlayerEntity player,Vec3d movement) {
        if(!ownsMovement(player))return;
        // Track ascent even while the input window is full or the hull is loading.
        boolean piloting=UfoControlClient.active();
        if(piloting)jumpHeld=MinecraftClient.getInstance().options.jumpKey.isPressed();
        if(waitingForShape!=null||state==null||!fixedReady()){player.setVelocity(Vec3d.ZERO);player.fallDistance=0;return;}
        var mc=MinecraftClient.getInstance();
        Vec3 offset=correction;double length=offset.length();
        // Smooth normal prediction noise. After a loading stall, limiting a multi-block
        // authoritative correction to .2 per input leaves the physical actor behind the deck.
        // Recover that accumulated error through collision-checked movement before predicting
        // the next command. This is network reconciliation, never a ship-local follow anchor.
        if(length>.2&&length<=.5)offset=offset.scaled(.2/length);
        if(length>.002){Vec3d before=player.getPos();BoardingWorldMotion.capture(player,state,false).move(BoardingSystem.pure(before),state.frame(),offset);correction=correction.minus(BoardingSystem.pure(player.getPos().subtract(before)));}
        Vec3 feet=BoardingSystem.pure(player.getPos());state=new DynamicBodyAttachment.State(feet,state.velocity(),state.grounded(),state.support(),state.frame(),state.gravityOwner());
        // Backpressure limits new inputs, not authoritative reconciliation. Otherwise
        // a moving hull walks away from frozen feet until the first advancing ACK.
        if(HISTORY.size()>=MAX_OUTSTANDING){
            publishBodyViews(player);BoardingPose.publish(player,state.frame());
            player.setVelocity(BoardingSystem.mc(state.velocity().scaled(.05)));
            player.setOnGround(state.grounded());player.fallDistance=0;return;
        }
        // A held ascent key is not a new jump when leaving the controls.
        boolean jumpPressed=mc.options.jumpKey.isPressed();
        boolean jump=!piloting&&mc.currentScreen==null&&jumpPressed&&!jumpHeld;
        jumpHeld=jumpPressed;
        double strafe=!piloting&&mc.currentScreen==null?Math.max(-1,Math.min(1,movement.x)):0;
        double forward=!piloting&&mc.currentScreen==null?Math.max(-1,Math.min(1,movement.z)):0;
        Vec3 look=state.frame().inverse().rotate(BoardingSystem.pure(Vec3d.fromPolar(player.getPitch(),player.getYaw())));
        var input=new DynamicBodyAttachment.Input(strafe,forward,jump,look);
        int seq=sequence++;
        ClientPlayNetworking.send(new BoardingNetworking.Input(epoch,seq,(float)strafe,(float)forward,input.jump(),(float)look.x(),(float)look.y(),(float)look.z()));
        var bodies=nearby(player,state,HISTORY.size());
        var beforeFrame=state.frame();
        var worldInput=new DynamicBodyAttachment.Input(strafe,forward,input.jump(),beforeFrame.rotate(look));
        state=DynamicBodyAttachment.step(state,worldInput,bodies,player.getWidth(),player.getHeight(),.05,BoardingWorldMotion.capture(player,state,false));
        orientLook(player,beforeFrame,state.frame(),state.gravityOwner());BoardingPose.publish(player,state.frame());stageBodyViews(bodies);publishBodyViews(player);
        player.setVelocity(BoardingSystem.mc(state.velocity().scaled(.05)));player.setOnGround(state.grounded());player.fallDistance=0;
        HISTORY.put(seq,new Prediction(input,state));while(HISTORY.size()>BoardingNetworking.PREDICTION_HISTORY)HISTORY.pollFirstEntry();
    }
    private static java.util.List<BodyMotion> nearby(ClientPlayerEntity player,DynamicBodyAttachment.State at,int lead) {
        var bodies=new ArrayList<BodyMotion>();
        for(var deck:ROOTS.values()) {
            if(!deck.required&&!fixedReady(deck.snapshot,deck.id)) {
                deck.dynamics=null;deck.current=null;continue;
            }
            var anchor=BodySpatialIndex.find(player.getWorld(),deck.id).orElseThrow();
            var trajectory=predictedMotion(anchor,lead,deck);
            bodies.add(trajectory);
            for(var member:deck.snapshot.fixed()) {
                if(member.id()==deck.id)continue;
                var body=BodySpatialIndex.find(player.getWorld(),member.id()).orElseThrow();
                var material=new D6PhysicsBody().withMass(body.physicsMass()).withInertia(body.physics().inertia());
                bodies.add(BodyMotion.fixed(body.getId(),body.collider(),body.localCentre(),material,body.passengerField(body.passengerGravity()),deck.snapshot.paused(),trajectory,
                    new Vec3(member.x(),member.y(),member.z()),new Quat(member.qx(),member.qy(),member.qz(),member.qw())));
            }
        }
        Vec3d shift=BoardingSystem.mc(at.feet()).subtract(player.getPos());
        for(var body:BodySpatialIndex.query(player.getWorld(),player.getBoundingBox().offset(shift)
            .expand(4+Math.min(8,at.velocity().length()*.05)))) {
            var deck=MEMBERS.get(body.getId());
            if(deck==null||deck.dynamics==null)bodies.add(predictedMotion(body,0,null));
        }
        bodies.sort(Comparator.comparingInt(motion->motion.id));
        return bodies;
    }
    private static void orientLook(ClientPlayerEntity player,Quat before,Quat after,int gravityOwner) {
        Vec3 look=PassengerFrame.releaseLook(BoardingSystem.pure(Vec3d.fromPolar(player.getPitch(),player.getYaw())),before,after,gravityOwner);
        var angles=com.terminaldetector.drmd.client.portal.PortalTransform.vectorToYawPitch(look);
        player.setYaw((float)angles.yawDegrees());player.setPitch((float)angles.pitchDegrees());
        player.setHeadYaw(player.getYaw());
    }
    private static BodyMotion predictedMotion(BlockBodyEntity body,int ticks,PredictedDeck deck) {
        var snapshot=deck==null?null:deck.snapshot;
        boolean paused=snapshot==null?body.boardingMotionPaused():snapshot.paused();
        int lead=deck==null?0:Math.min(BoardingNetworking.PREDICTION_HISTORY,ticks);
        // Advance the same temporary dynamics across consecutive inputs. This keeps
        // the previous passenger reaction and avoids replaying a triangular number
        // of free-flight steps. A fresh acknowledgment always starts a new trajectory.
        var p=deck==null||deck.advanced!=lead?null:deck.dynamics;
        if(p==null) {
            p=new D6PhysicsBody().withLimits(com.terminaldetector.drmd.physics.collision.BodyStepBudget.MAX_LINEAR_SPEED,2)
                .withMass(body.physicsMass()).withInertia(body.physics().inertia());
            if(snapshot!=null)p.withPosition(new Vec3(snapshot.x(),snapshot.y(),snapshot.z()))
                .withRotation(new Quat(snapshot.qx(),snapshot.qy(),snapshot.qz(),snapshot.qw()))
                .withLinearVelocity(new Vec3(snapshot.vx(),snapshot.vy(),snapshot.vz()))
                .withAngularMomentum(new Vec3(snapshot.lx(),snapshot.ly(),snapshot.lz()));
            else p.withPosition(body.massPosition()).withRotation(body.rotation())
                .withLinearVelocity(body.physics().linearVelocity()).withAngularMomentum(body.physics().angularMomentum());
            if(!paused)for(int i=0;i<lead;i++)p.step(.05);
        }
        Vec3 from=p.position();Quat before=p.rotation();if(!paused)p.step(.05);
        if(deck!=null){deck.dynamics=p;deck.advanced=lead+1;}
        Vec3 gravity=snapshot==null?body.passengerGravity():new Vec3(snapshot.gx(),snapshot.gy(),snapshot.gz());
        return new BodyMotion(body.getId(),body.collider(),body.localCentre(),from,before,p.position(),p.rotation(),p,body.passengerField(gravity),paused);
    }
}
