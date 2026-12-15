package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.network.BoardingNetworking;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyJointSystem;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.world.gravity.FootGravitySystem;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.*;
import com.terminaldetector.drmd.forge.networking.v1.*;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.*;
import java.lang.ref.WeakReference;
import java.util.*;

/** Authoritative boarding and passenger motion on moving compound colliders. */
public final class BoardingSystem {
    private record Previous(WeakReference<ServerWorld> world,Vec3 feet) {}
    private static final class Lease {
        private record Command(int sequence,DynamicBodyAttachment.Input input) {}
        final WeakReference<ServerPlayerEntity> owner;
        final ServerWorld world;
        final int epoch;
        DynamicBodyAttachment.State state;
        DynamicBodyAttachment.Input input;
        int sequence=-1,acceptedSequence=-1;long inputTick;
        final ArrayDeque<Command> pending=new ArrayDeque<>();
        Lease(ServerPlayerEntity p,DynamicBodyAttachment.State s,int e){
            owner=new WeakReference<>(p);world=p.getServerWorld();state=s;epoch=e;
            // Waiting for the first packet must leave the player's view in this passenger frame.
            var look=s.frame().inverse().rotate(pure(Vec3d.fromPolar(p.getPitch(),p.getYaw())));
            input=new DynamicBodyAttachment.Input(0,0,false,look);
        }
    }
    private static final Map<UUID,Lease> LEASES=new HashMap<>();
    private static final Map<UUID,Previous> PREVIOUS=new HashMap<>();
    private static final Map<UUID,WeakReference<ServerPlayerEntity>> READY=new HashMap<>();
    private static int epoch;
    private BoardingSystem() {}
    /** Connected pilots remain authoritative even when a distant cubic pivot is absent from
     * vanilla world entity tracking. The player manager owns the connection's actual identity. */
    public static List<ServerPlayerEntity> players(ServerWorld world) {
        var connected = world.getServer().getPlayerManager().getPlayerList();
        if (connected.isEmpty()) return List.of();
        if (connected.size() == 1) {
            var player = connected.getFirst();
            return !player.isRemoved() && player.getWorld()==world ? List.of(player) : List.of();
        }
        return connected.stream().filter(p->!p.isRemoved()&&p.getWorld()==world).toList();
    }
    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(BoardingSystem::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(s->{LEASES.clear();PREVIOUS.clear();READY.clear();BoardingRestore.clearAll();});
        ServerPlayConnectionEvents.DISCONNECT.register((h,s)->{LEASES.remove(h.player.getUuid());PREVIOUS.remove(h.player.getUuid());READY.remove(h.player.getUuid());BoardingRestore.forgetConnection(h.player);});
    }
    public static boolean ready(ServerPlayerEntity p,int version) {
        if(version!=BoardingNetworking.PROTOCOL)return false;READY.put(p.getUuid(),new WeakReference<>(p));return true;
    }
    public static boolean ready(ServerPlayerEntity p){var ref=READY.get(p.getUuid());return ref!=null&&ref.get()==p;}
    public static boolean drives(ServerPlayerEntity p) {
        Lease l=LEASES.get(p.getUuid());return l!=null&&l.owner.get()==p&&l.world==p.getWorld()&&!DescentPlayerData.get(p).isEnabled();
    }
    public static DynamicBodyAttachment.State state(ServerPlayerEntity p){var l=LEASES.get(p.getUuid());return l==null?null:l.state;}
    public static int epoch(ServerPlayerEntity p){var l=LEASES.get(p.getUuid());return l==null?-1:l.epoch;}
    public static boolean receive(ServerPlayerEntity p,BoardingNetworking.Input packet) {
        Lease l=LEASES.get(p.getUuid());
        if(l==null||!drives(p)||!eligible(p)||packet.epoch()!=l.epoch||packet.sequence()<0
            ||packet.sequence()<=l.acceptedSequence||(long)packet.sequence()-l.acceptedSequence>128||l.pending.size()>=32)return false;
        DynamicBodyAttachment.Input command;
        try {command=new DynamicBodyAttachment.Input(packet.strafe(),packet.forward(),packet.jump(),
            new Vec3(packet.lookX(),packet.lookY(),packet.lookZ()));}
        catch(IllegalArgumentException invalid){return false;}
        if(com.terminaldetector.drmd.world.mega.UfoControlSystem.controls(p))command=command.lookOnly();
        l.acceptedSequence=packet.sequence();l.pending.addLast(new Lease.Command(packet.sequence(),command));return true;
    }
    private static boolean eligible(ServerPlayerEntity p) {
        return p.isAlive()&&!p.isSpectator()&&!p.hasVehicle()&&!p.getAbilities().flying&&!p.isSleeping()
            &&!p.isTouchingWater()&&!p.isInLava()&&!DescentPlayerData.get(p).isEnabled()&&!FootGravitySystem.isActive(p);
    }
    /** Late actor contacts only change velocities. Publish each loaded joint
     * island after its passive response, before sending passenger corrections. */
    static void publishReactions(ServerWorld world,Collection<BodyMotion> motions) {
        if(motions.isEmpty())return;
        var changed=new ArrayList<Integer>();
        for(var motion:motions)if(motion.hasReaction())changed.add(motion.id);
        BodyJointSystem.reconcilePassengerImpulses(world,changed);
    }
    public static void tick(ServerWorld world) {
        var motions=new HashMap<Integer,BodyMotion>();
        var publish=new LinkedHashMap<ServerPlayerEntity,Lease>();
        var players=players(world);
        if (players.size()>1) {
            players=new ArrayList<>(players);
            players.sort(Comparator.comparing(p->p.getUuid().toString()));
        }
        for(var p:players) {
            BoardingRestore.holds(p);
            Lease l=LEASES.get(p.getUuid());Vec3 feet=pure(p.getPos());
            if(!eligible(p)||!ready(p)) {if(l!=null)release(p,l,pure(p.getVelocity()).scaled(20));PREVIOUS.put(p.getUuid(),new Previous(new WeakReference<>(world),feet));continue;}
            var resume=DescentPlayerData.get(p).pendingBoardingResume();
            if(l==null&&resume!=null&&resume.anchor()!=null){
                l=admitSavedDeck(p,resume.anchor());
                if(l!=null){LEASES.put(p.getUuid(),l);BoardingRestore.remember(p,l.state);publish.put(p,l);}
                PREVIOUS.put(p.getUuid(),new Previous(new WeakReference<>(world),pure(p.getPos())));
                continue;
            }
            // The index already returns candidates in entity-id order. Preserve the
            // previous feet for a sweep next tick even when no hull is present.
            var candidates=com.terminaldetector.drmd.world.contraption.BodySpatialIndex.querySwept(
                    world,p.getBoundingBox(),Vec3d.ZERO,4+Math.min(8,p.getVelocity().length()));
            if (l==null && candidates.isEmpty()) {
                PREVIOUS.put(p.getUuid(),new Previous(new WeakReference<>(world),feet));
                continue;
            }
            var near=new ArrayList<BodyMotion>(candidates.size());
            for(var b:candidates){near.add(motions.computeIfAbsent(b.getId(),id->b.boardingMotion()));}
            if(l==null) {
                l=acquire(p,near);if(l!=null){LEASES.put(p.getUuid(),l);BoardingRestore.remember(p,l.state);publish.put(p,l);}
                PREVIOUS.put(p.getUuid(),new Previous(new WeakReference<>(world),pure(p.getPos())));continue;
            }
            if(!drives(p)||feet.minus(l.state.feet()).length()>2) {
                release(p,l,pure(p.getVelocity()).scaled(20));continue;
            }
            boolean piloting=com.terminaldetector.drmd.world.mega.UfoControlSystem.controls(p);
            if(!l.pending.isEmpty()) {
                // The helm owns movement now. Retire all queued walking impulses
                // together, preserving the newest local look and its acknowledgment.
                var next=piloting?l.pending.removeLast():l.pending.removeFirst();
                if(piloting)l.pending.clear();
                l.sequence=next.sequence();l.input=next.input();l.inputTick=world.getTime();
            }
            if(piloting)l.input=l.input.lookOnly();
            var command=l.input.afterSilence(world.getTime()-l.inputTick);
            Quat beforeFrame=l.state.frame();
            // Preserve external impulses (knockback/explosions); the contact motor owns gravity.
            // The real collision-checked actor is authoritative. Dimension/contact adjustments
            // and external moves can alter it between steps. Starting from stale cached feet
            // makes every subsequent displacement preserve that offset forever, separating
            // interaction eyes from the position sent to clients. Never teleport to the cache.
            l.state=new DynamicBodyAttachment.State(feet,pure(p.getVelocity()).scaled(20),l.state.grounded(),l.state.support(),beforeFrame,l.state.gravityOwner());
            var worldCommand=new DynamicBodyAttachment.Input(command.strafe(),command.forward(),command.jump(),beforeFrame.rotate(command.look()));
            l.state=DynamicBodyAttachment.step(l.state,worldCommand,near,p.getWidth(),p.getHeight(),.05,BoardingWorldMotion.capture(p,l.state,false));
            BoardingRestore.remember(p,l.state);
            BoardingPose.publish(p,l.state.frame());
            Vec3 look=PassengerFrame.releaseLook(worldCommand.look(),beforeFrame,l.state.frame(),l.state.gravityOwner());
            var angles=com.terminaldetector.drmd.client.portal.PortalTransform.vectorToYawPitch(look);
            p.setYaw((float)angles.yawDegrees());p.setPitch((float)angles.pitchDegrees());
            // LivingEntity.getRotationVec(1) reads headYaw, even before the next vanilla tick.
            p.setHeadYaw(p.getYaw());
            if(l.input.jump())l.input=new DynamicBodyAttachment.Input(l.input.strafe(),l.input.forward(),false,l.input.look());
            p.setVelocity(mc(l.state.velocity().scaled(.05)));p.setOnGround(l.state.grounded());p.fallDistance=0;
            if(p.networkHandler instanceof BoardingConnection connection)connection.drmd$bodyMovementOwned();
            if(!l.state.grounded()&&l.state.gravityOwner()<0&&l.state.frame().equals(Quat.IDENTITY))release(p,l,l.state.velocity());else publish.put(p,l);
            PREVIOUS.put(p.getUuid(),new Previous(new WeakReference<>(world),pure(p.getPos())));
        }
        publishReactions(world,motions.values());
        publish.forEach((p,l)->sync(p,l,true));
        LEASES.entrySet().removeIf(e->{var l=e.getValue();var p=l.owner.get();return p==null||p.isRemoved()||p.getWorld()!=l.world;});
        var present=new HashSet<UUID>();for(var p:players)present.add(p.getUuid());
        PREVIOUS.entrySet().removeIf(e->e.getValue().world.get()==world&&!present.contains(e.getKey()));
        READY.entrySet().removeIf(e->{var p=e.getValue().get();return p==null||p.isRemoved();});
    }
    private static Lease admitSavedDeck(ServerPlayerEntity p,DescentPlayerData.BoardingAnchor anchor){
        if(p.networkHandler==null)return null;
        var state=BoardingRestore.localAdmission(p,anchor);
        if(state==null)return null;
        var feet=state.feet();
        // The login placement is sent once, before the new lease starts. Later motion uses
        // the ordinary collision/impulse motor and cannot reuse the consumed saved anchor.
        boolean relocated=pure(p.getPos()).minus(feet).lengthSquared()>1e-10;
        if(relocated){
            var look=pure(Vec3d.fromPolar(p.getPitch(),p.getYaw()));
            look=state.frame().rotate(BoardingPose.frame(p).inverse().rotate(look));
            var angles=com.terminaldetector.drmd.client.portal.PortalTransform.vectorToYawPitch(look);
            p.networkHandler.requestTeleport(feet.x(),feet.y(),feet.z(),(float)angles.yawDegrees(),(float)angles.pitchDegrees(),Set.of());
        }
        BoardingPose.publish(p,state.frame());
        p.setVelocity(mc(state.velocity().scaled(.05)));p.setOnGround(true);p.fallDistance=0;
        var lease=new Lease(p,state,++epoch);
        if(p.networkHandler instanceof BoardingConnection connection){
            if(relocated)connection.drmd$preserveBoardingPlacementOnConfirm(lease.epoch);
            connection.drmd$bodyMovementOwned();
        }
        return lease;
    }

    private static Lease acquire(ServerPlayerEntity p,List<BodyMotion> bodies) {
        Vec3 feet=pure(p.getPos());
        var resume=DescentPlayerData.get(p).pendingBoardingResume();
        // A returning passenger can reacquire either a field or real world-gravity
        // contact, but only on the saved carrier until holds() ends its bounded wait.
        if(resume!=null)bodies=bodies.stream().filter(body->{
            var live=com.terminaldetector.drmd.world.contraption.BodySpatialIndex.find(p.getWorld(),body.id).orElse(null);
            return live!=null&&resume.body().equals(live.getUuid());
        }).toList();
        for(var body:bodies) {
            Quat frame=BoardingRestore.frame(p,body.id);
            if(body.gravity(feet.plus(PassengerFrame.up(frame).scaled(p.getHeight()/2)),1).isEmpty())continue;
            var l=new Lease(p,new DynamicBodyAttachment.State(feet,pure(p.getVelocity()).scaled(20),false,-1,frame,body.id),++epoch);
            BoardingPose.publish(p,frame);return l;
        }
        Previous prev=PREVIOUS.get(p.getUuid());
        Vec3 from=prev!=null&&prev.world.get()==p.getWorld()?prev.feet:feet;
        Vec3 delta=feet.minus(from);boolean swept=delta.length()<8;
        var landing=DynamicBodyAttachment.landing(bodies,from,feet,p.getWidth(),p.getHeight());
        if(landing==null)return null;
        BodyMotion best=landing.body();
        Vec3 at=from.plus(delta.scaled(landing.fraction()));Vec3 velocity=delta.lengthSquared()>1e-10&&swept?delta.scaled(20):pure(p.getVelocity()).scaled(20);
        // Contact correction only at impact; ordinary movement handles static-world obstructions.
        p.move(net.minecraft.entity.MovementType.SELF,mc(at.minus(feet)));at=pure(p.getPos());
        if(best.query(1).contacts(DynamicBodyAttachment.box(at,p.getWidth(),p.getHeight()),.16).stream().noneMatch(c->c.normal().y()>.6))return null;
        var actor=new com.terminaldetector.drmd.d6.D6PhysicsBody().withMass(1)
            .withInertia(com.terminaldetector.drmd.d6.D6Mat3.diagonal(1e12,1e12,1e12)).withPosition(at.plus(new Vec3(0,p.getHeight()/2,0))).withLinearVelocity(velocity);
        for(var c:best.query(1).contacts(DynamicBodyAttachment.box(at,p.getWidth(),p.getHeight()),.16))if(c.normal().y()>.6) {
            if(velocity.minus(best.surfaceVelocity(c.point(),1)).dot(c.normal())>.1)return null;
            var proxy=best.proxy(1);Vec3 before=proxy.linearVelocity();
            var constraint=new com.terminaldetector.drmd.physics.collision.BodyContactConstraint(actor,proxy,c.point(),c.normal(),.65);
            for(int i=0;i<8;i++)constraint.solve();best.react(proxy.linearVelocity().minus(before).scaled(proxy.mass()),c.point().minus(proxy.position()));
        }
        var l=new Lease(p,new DynamicBodyAttachment.State(at,actor.linearVelocity(),true,best.id),++epoch);
        BoardingPose.publish(p,l.state.frame());
        p.setOnGround(true);p.setVelocity(mc(l.state.velocity().scaled(.05)));p.fallDistance=0;
        if(p.networkHandler instanceof BoardingConnection connection)connection.drmd$bodyMovementOwned();return l;
    }
    /** The passenger motor already publishes v_surface + v_relative in world axes.
     * Consume it once, including any intervening world impulse, before enabling the suit. */
    public static void takeOff(ServerPlayerEntity player, DescentPlayerData data) {
        if (!drives(player)) return;
        Vec3d velocity = player.getVelocity().multiply(20);
        data.setFlightVelocity(velocity);
        release(player, LEASES.get(player.getUuid()), pure(velocity));
    }

    /** Run after the suit-off sync, before another position packet can enter the
     * vanilla movement handler. Only genuine deck contact or its field can take over. */
    public static void land(ServerPlayerEntity player, Vec3d flightVelocity) {
        if (!ready(player) || !eligible(player) || drives(player)) return;
        var feet = pure(player.getPos());
        var box = DynamicBodyAttachment.box(feet,player.getWidth(),player.getHeight());
        var nearby = new ArrayList<BodyMotion>();
        for (var body : com.terminaldetector.drmd.world.contraption.BodySpatialIndex.query(
                player.getWorld(),player.getBoundingBox().expand(.002))) {
            if (body.cells().isEmpty()) continue;
            var motion = body.boardingMotion();
            if (motion.gravity(box.centre(),1).isPresent() || motion.query(1).contacts(box,.002).stream()
                    .anyMatch(c -> c.normal().y()>.6 && c.penetration()<.15)) nearby.add(motion);
        }
        if (nearby.isEmpty()) return;
        nearby.sort(Comparator.comparingInt(m -> m.id));
        // A flight displacement may include a streaming correction. The contact solver
        // must use actual velocity here, never the last two reported positions.
        PREVIOUS.put(player.getUuid(),new Previous(new WeakReference<>(player.getServerWorld()),feet));
        player.setVelocity(flightVelocity.multiply(.05));
        var lease=acquire(player,nearby);
        publishReactions(player.getServerWorld(),nearby);
        if (lease==null) return;
        LEASES.put(player.getUuid(),lease);
        BoardingRestore.remember(player,lease.state);
        if (player.networkHandler instanceof BoardingConnection c) c.drmd$bodyMovementOwned();
        sync(player,lease,true);
    }

    /** End old input authority before vanilla sends an external position transfer. Pending
     * saved-world admission is untouched; it does not yet have an active lease. */
    public static void externalTeleport(ServerPlayerEntity p) {
        var lease=LEASES.get(p.getUuid());if(lease!=null)release(p,lease,pure(p.getVelocity()).scaled(20));
    }
    /** One accepted portal discontinuity replaces old packet authority, not a per-tick position anchor.
     * Material support IDs survive only when that exact carrier crossed in the same transaction. */
    public static void portalTransfer(ServerPlayerEntity p,DynamicBodyAttachment.State before,
            com.terminaldetector.drmd.d6.D6PortalTransform transform,Set<Integer> carriedBodies) {
        if(!p.getServerWorld().getServer().isOnThread())throw new IllegalStateException("server portal frame required");
        LEASES.remove(p.getUuid());PREVIOUS.remove(p.getUuid());BoardingRestore.clear(p);
        int support=carriedBodies.contains(before.support())?before.support():-1;
        int gravityOwner=carriedBodies.contains(before.gravityOwner())?before.gravityOwner():-1;
        var state=new DynamicBodyAttachment.State(pure(p.getPos()),transform.transformVelocity(before.velocity()),
            before.grounded()&&support>=0,support,transform.transformOrientation(before.frame()),gravityOwner);
        var lease=new Lease(p,state,++epoch);LEASES.put(p.getUuid(),lease);BoardingPose.publish(p,state.frame());
        PREVIOUS.put(p.getUuid(),new Previous(new WeakReference<>(p.getServerWorld()),state.feet()));
        p.setOnGround(state.grounded());p.setVelocity(mc(state.velocity().scaled(.05)));p.fallDistance=0;
        if(p.networkHandler instanceof BoardingConnection connection)connection.drmd$bodyMovementOwned();sync(p,lease,true);
    }
    private static void release(ServerPlayerEntity p,Lease l,Vec3 velocity) {
        BoardingRestore.clear(p);
        LEASES.remove(p.getUuid());l.state=new DynamicBodyAttachment.State(pure(p.getPos()),velocity,false,-1);
        BoardingPose.clear(p);
        p.setVelocity(mc(velocity.scaled(.05)));p.setOnGround(false);
        if(p.networkHandler instanceof BoardingConnection c)c.drmd$bodyMovementOwned();sync(p,l,false);
    }
    /** Snapshot the live physical identity even while its vanilla pivot section is untracked. */
    public static BoardingNetworking.BodyState bodySnapshot(ServerWorld world,int id) {
        var body=com.terminaldetector.drmd.world.contraption.BodySpatialIndex.find(world,id).orElse(null);
        if(body==null)return null;
            var q=body.rotation();var v=body.physics().linearVelocity();var m=body.physics().angularMomentum();
            var g=body.passengerGravity();
            var position=body.massPosition();
        return new BoardingNetworking.BodyState(position.x(),position.y(),position.z(),q.x(),q.y(),q.z(),q.w(),v.x(),v.y(),v.z(),m.x(),m.y(),m.z(),g.x(),g.y(),g.z(),body.boardingMotionPaused(),body.shapeRevision(),fixedMembers(world,body));
    }
    /** One owner-tick rigid component. Articulated joints retain their independent native trajectory. */
    private static List<BoardingNetworking.FixedBody> fixedMembers(ServerWorld world,BlockBodyEntity anchor) {
        var registry=com.terminaldetector.drmd.world.contraption.BodyJointRegistry.get(world);
        var queue=new ArrayDeque<BlockBodyEntity>();var bodies=new LinkedHashMap<UUID,BlockBodyEntity>();queue.add(anchor);bodies.put(anchor.getUuid(),anchor);
        while(!queue.isEmpty())for(var link:registry.forBody(queue.removeFirst().getUuid())) {
            if(link.kind()!=com.terminaldetector.drmd.physics.collision.BodyJointConstraint.Kind.FIXED||!registry.active(link.id(),world.getTime()))continue;
            for(var endpoint:List.of(link.a(),link.b()))if(!bodies.containsKey(endpoint.body())) {
                if(bodies.size()>=BoardingNetworking.MAX_FIXED_MEMBERS)return null;
                var body=com.terminaldetector.drmd.world.contraption.BodySpatialIndex.find(world,endpoint.body()).orElse(null);if(body==null)return null;
                bodies.put(body.getUuid(),body);queue.addLast(body);
            }
        }
        var out=new ArrayList<BoardingNetworking.FixedBody>();Quat inverse=anchor.rotation().inverse();Vec3 origin=anchor.massPosition();
        for(var body:bodies.values()) {
            Vec3 relative=inverse.rotate(body.massPosition().minus(origin));Quat turn=com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions.hamiltonProduct(inverse,body.rotation()).normalized();
            try{out.add(new BoardingNetworking.FixedBody(body.getId(),body.getUuid(),body.shapeRevision(),body.portalEpoch(),relative.x(),relative.y(),relative.z(),turn.x(),turn.y(),turn.z(),turn.w()));}
            catch(IllegalArgumentException invalid){return null;}
        }
        out.sort(Comparator.comparingInt(BoardingNetworking.FixedBody::id));return List.copyOf(out);
    }
    // The gravity generator, the bearing surface and the surface under the next
    // footstep can all be moving independently. Resolve them in the same world tick,
    // after reactions, rather than mixing the owner pose with a vanilla entity lerp.
    public static BoardingNetworking.State snapshot(ServerWorld world,int epoch,int sequence,boolean active,
                                                      DynamicBodyAttachment.State s) {
        int root=s.gravityOwner()>=0?s.gravityOwner():s.support();
        var primary=active && root>=0?bodySnapshot(world,root):null;
        var decks=primary==null || primary.fixed()==null?List.<BoardingNetworking.Deck>of():otherDecks(world,s,primary);
        return new BoardingNetworking.State(epoch,sequence,active,s.support(),
                s.feet().x(),s.feet().y(),s.feet().z(),s.velocity().x(),s.velocity().y(),s.velocity().z(),s.grounded(),
                new BoardingNetworking.PassengerPose(s.frame().x(),s.frame().y(),s.frame().z(),s.frame().w(),s.gravityOwner()),
                primary,world.getRegistryKey().getValue(),decks);
    }

    private static List<BoardingNetworking.Deck> otherDecks(ServerWorld world,DynamicBodyAttachment.State s,
                                                            BoardingNetworking.BodyState primary) {
        BoardingNetworking.Deck bearing=null;
        if (s.support()>=0 && !primary.contains(s.support())) {
            var actual=bodySnapshot(world,s.support());
            if (actual==null) return List.of();
            bearing=new BoardingNetworking.Deck(s.support(),actual);
            if (actual.fixed()==null) return List.of(bearing);
        }
        // The preview is optional. Use a short reach in the real collider BVH.
        // Large padded gravity volumes alone are not a neighbouring deck.
        Vec3 feet=s.feet();
        double reach=1.5,nearest=reach*reach;
        var area=new Box(mc(feet),mc(feet)).expand(reach);
        var pad=new Vec3(reach,reach,reach);
        int next=-1;
        for(var body:BodySpatialIndex.query(world,area)) {
            int id=body.getId();
            if(primary.contains(id) || bearing!=null && bearing.motion().contains(id)) continue;
            var local=body.localCentre().plus(body.rotation().inverse().rotate(feet.minus(body.massPosition())));
            var bounds=new BodyBounds(local.minus(pad),local.plus(pad));
            for(var shape:body.collider().query(bounds)) {
                double distance=distanceSquared(local,shape);
                // The spatial index returns increasing IDs for stable equal-distance ties.
                if(distance<nearest) {nearest=distance;next=id;}
            }
        }
        if(next>=0) {
            var candidate=bodySnapshot(world,next);
            if(candidate!=null && candidate.fixed()!=null && candidate.fixed().size()<=8) {
                var step=new BoardingNetworking.Deck(next,candidate);
                return bearing==null?List.of(step):List.of(bearing,step);
            }
        }
        return bearing==null?List.of():List.of(bearing);
    }

    private static double distanceSquared(Vec3 point,BodyBounds bounds) {
        double x=point.x()-Math.clamp(point.x(),bounds.min().x(),bounds.max().x());
        double y=point.y()-Math.clamp(point.y(),bounds.min().y(),bounds.max().y());
        double z=point.z()-Math.clamp(point.z(),bounds.min().z(),bounds.max().z());
        return x*x+y*y+z*z;
    }

    private static void sync(ServerPlayerEntity p,Lease l,boolean active) {
        if(p.networkHandler==null||!ServerPlayNetworking.canSend(p,BoardingNetworking.State.ID))return;
        ServerPlayNetworking.send(p,snapshot(p.getServerWorld(),l.epoch,l.sequence,active,l.state));
    }
    public static Vec3 pure(Vec3d v){return new Vec3(v.x,v.y,v.z);}
    public static Vec3d mc(Vec3 v){return new Vec3d(v.x(),v.y(),v.z());}
}
