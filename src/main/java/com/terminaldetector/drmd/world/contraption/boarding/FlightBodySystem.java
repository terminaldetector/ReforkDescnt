package com.terminaldetector.drmd.world.contraption.boarding;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.flight.FlightSystem;
import com.terminaldetector.drmd.physics.collision.BodyStepBudget;
import com.terminaldetector.drmd.network.FlightBodyNetworking;
import com.terminaldetector.drmd.world.contraption.*;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.portal.PortalTravel;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.*;
import com.terminaldetector.drmd.forge.networking.v1.*;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.*;
import java.lang.ref.WeakReference;
import java.util.*;

/** Suit contacts run after the hull/joint phase, before walking acquisition. The suit flight
 * integrator still owns thrust. Movement packets cannot overwrite a nearby physical contact. */
public final class FlightBodySystem {
    private record Deferred(WeakReference<ServerPlayerEntity> player,long tick,ServerWorld world) {}
    private record Command(int sequence, FlightSystem.Steering steering) {}
    static final class IdleFlightSync {
        private static final long HEARTBEAT_TICKS = 20;
        private FlightBodyNetworking.State lastFreeState;
        private long lastSentTick;

        boolean needsUpdate(FlightBodyNetworking.State state, boolean idle, long tick) {
            return !idle || !state.equals(lastFreeState) || tick < lastSentTick
                    || tick - lastSentTick >= (state.acknowledgment()<0 ? 2 : HEARTBEAT_TICKS);
        }

        void sent(FlightBodyNetworking.State state, long tick) {
            lastFreeState = state.active() && state.geometry().isEmpty() ? state : null;
            lastSentTick = tick;
        }
    }

    private static final class Lease {
        final WeakReference<ServerPlayerEntity> player;final ServerWorld world;final int epoch;
        final IdleFlightSync idleSync = new IdleFlightSync();
        final ArrayDeque<Command> pending=new ArrayDeque<>();int accepted=-1,ack=-1;long lastNear;
        Lease(ServerPlayerEntity p,int e){player=new WeakReference<>(p);world=p.getServerWorld();epoch=e;lastNear=world.getTime();}
    }
    private static final Map<UUID,Deferred> PENDING=new HashMap<>();
    private static final Map<UUID,Lease> LEASES=new HashMap<>();
    private static int epoch;
    private static final boolean TRACE = Boolean.getBoolean("drmd.flightTrace");
    private FlightBodySystem(){}
    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(FlightBodySystem::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{for(var w:s.getWorlds())FlightVolumeInterest.close(w);});
        ServerLifecycleEvents.SERVER_STOPPED.register(s->{PENDING.clear();LEASES.clear();});
        ServerPlayConnectionEvents.DISCONNECT.register((h,s)->{FlightVolumeInterest.release(h.player.getServerWorld(),h.player.getUuid());PENDING.remove(h.player.getUuid());LEASES.remove(h.player.getUuid());});
        ServerWorldEvents.UNLOAD.register((s,w)->{FlightVolumeInterest.close(w);PENDING.values().removeIf(d->d.world==w);LEASES.values().removeIf(l->l.world==w);});
    }
    private static boolean pilot(ServerPlayerEntity p) {
        return p.isAlive()&&!p.isSpectator()&&!p.hasVehicle()&&!p.isSleeping()&&DescentPlayerData.get(p).isEnabled();
    }
    private static boolean eligible(ServerPlayerEntity p){return pilot(p)&&BoardingSystem.ready(p);}
    public static boolean nativeAuthority(net.minecraft.entity.player.PlayerEntity p){
        return CubicAvailability.backend(p.getWorld())!=CubicAvailability.Backend.STOCK;
    }
    public static boolean usesCommandClock(ServerPlayerEntity pilot) {
        // Native movement already intercepts vanilla position before the handshake.
        // Keep the integrator on that same clock during login and respawn.
        return pilot(pilot) && nativeAuthority(pilot);
    }
    /** Conservative full-radius hull index plus the maximum one-tick translation of a hull.
     * Rotation is already enclosed by the physical radius; no entity/chunk scanning. */
    public static List<BlockBodyEntity> nearby(net.minecraft.entity.player.PlayerEntity p,Vec3d velocity) {
        var step = velocity.multiply(.05);
        double margin = predictionMargin(0);
        var candidates = BodySpatialIndex.querySwept(p.getWorld(), p.getBoundingBox(), step, margin);
        if (candidates.isEmpty()) return List.of();
        var swept = p.getBoundingBox().stretch(step).expand(margin);
        var nearby = new ArrayList<BlockBodyEntity>(candidates.size());
        for (var body : candidates) {
            if (body.cells().isEmpty()) continue;
            // Server leaves already include both physical endpoints, even if a
            // joint or a collision pushed the body farther than cruise speed.
            // Only client leaves carry a deliberately huge replay padding.
            var centre = body.massPosition();
            if (passes(swept,centre,centre,body.radius())) {
                nearby.add(body);
            } else if (!p.getWorld().isClient && !body.boardingMotionPaused()
                    && passes(swept,body.boardingMotion().position(0),centre,body.radius())) {
                nearby.add(body);
            }
        }
        return List.copyOf(nearby);
    }
    public static double predictionMargin(int lead) {
        return 4 + BodyStepBudget.MAX_LINEAR_SPEED * .05 * (1 + Math.clamp(lead,0,16));
    }

    /** Include the entire line of possible centres, not just the initial cell. */
    public static boolean passes(Box area,Vec3 a,Vec3 b,double radius) {
        return area.intersects(Math.min(a.x(),b.x())-radius,Math.min(a.y(),b.y())-radius,Math.min(a.z(),b.z())-radius,
                Math.max(a.x(),b.x())+radius,Math.max(a.y(),b.y())+radius,Math.max(a.z(),b.z())+radius);
    }

    /** The tracking query reserves 25.6 blocks for a hull moving at the speed
     * limit. For the actual solve both endpoint COMs are known, and the hull's
     * material radius encloses every intermediate rotation. Before first contact
     * world sliding can only shorten the upright suit's sweep along each axis.
     * Keep one extra block for material overhangs and numerical contact margins. */
    public static boolean mayTouch(DynamicBodyAttachment.State suit,double width,double height,
                                   Vec3 from,Vec3 to,double radius) {
        if(!suit.frame().equals(Quat.IDENTITY))return true;
        var feet=suit.feet();var velocity=suit.velocity();
        double vertical=radius+1.000001,horizontal=vertical+width*.5;
        return overlaps(feet.x(),velocity.x(),from.x(),to.x(),horizontal,0)
            && overlaps(feet.y(),velocity.y(),from.y(),to.y(),vertical,height)
            && overlaps(feet.z(),velocity.z(),from.z(),to.z(),horizontal,0);
    }
    private static boolean overlaps(double feet,double speed,double from,double to,double pad,double height) {
        double end=feet+speed*.05;
        return Math.max(feet,end)+height+pad>=Math.min(from,to)
            && Math.min(feet,end)-pad<=Math.max(from,to);
    }

    // The broadphase reserves one tick at the absolute hull speed limit. A distant
    // shard in that reserve must not freeze a pilot waiting for its streamed shape.
    // Use actual linear travel plus the same four-block steering margin and full
    // angular radius. This only governs the network barrier, never the server solve.
    static boolean needsShape(DynamicBodyAttachment.State suit, double width, double height,
                              Vec3 centre, Vec3 bodyVelocity, double radius) {
        return mayTouch(suit,width,height,centre,centre.plus(bodyVelocity.scaled(.05)),radius+4);
    }

    private static boolean needsShapes(ServerPlayerEntity player, Vec3d velocity, List<BlockBodyEntity> bodies) {
        var suit=new DynamicBodyAttachment.State(BoardingSystem.pure(player.getPos()),BoardingSystem.pure(velocity),false,-1);
        for (var body:bodies) {
            if (needsShape(suit,player.getWidth(),player.getHeight(),body.massPosition(),
                    body.physics().linearVelocity(),body.radius())) return true;
        }
        return false;
    }

    public static boolean owns(ServerPlayerEntity p) {
        if(!pilot(p))return false;
        // Reserve positional authority before the ready handshake too. Never fall back to
        // unchecked vanilla C2S movement while native cube availability is unknown.
        if(nativeAuthority(p))return true;
        if(!BoardingSystem.ready(p))return false;
        var l=LEASES.get(p.getUuid());return l!=null&&l.player.get()==p&&l.world==p.getWorld()
            ||!nearby(p,DescentPlayerData.get(p).getFlightVelocity()).isEmpty();
    }
    public static boolean defer(ServerPlayerEntity p) {
        if(!owns(p))return false;
        PENDING.put(p.getUuid(),new Deferred(new WeakReference<>(p),p.getWorld().getTime(),p.getServerWorld()));return true;
    }
    public static boolean receive(ServerPlayerEntity p,FlightBodyNetworking.Input input) {
        var l=LEASES.get(p.getUuid());
        if(l==null||l.player.get()!=p||l.world!=p.getWorld()||!eligible(p)||input.epoch()!=l.epoch
            ||input.sequence()<0||input.sequence()<=l.accepted||(long)input.sequence()-l.accepted>128||l.pending.size()>=32)return false;
        var steering = nativeAuthority(p) ? FlightSystem.captureSteering(p) : null;
        l.accepted=input.sequence();l.pending.addLast(new Command(input.sequence(),steering));return true;
    }
    public static int epoch(ServerPlayerEntity p){var l=LEASES.get(p.getUuid());return l!=null&&l.player.get()==p?l.epoch:-1;}
    public static int acknowledgment(ServerPlayerEntity p){var l=LEASES.get(p.getUuid());return l!=null&&l.player.get()==p?l.ack:-1;}
    /** A portal is an explicit simulation-frame discontinuity, not another prediction command.
     * Momentum and entity pose belong to PortalTravel; only the obsolete clock is released here. */
    public static void discontinuity(ServerPlayerEntity p){LEASES.remove(p.getUuid());PENDING.remove(p.getUuid());}
    public static void tick(ServerWorld world) {
        var players = BoardingSystem.players(world);
        for (var p:players) if (p.getVehicle() instanceof com.terminaldetector.drmd.entity.PyroShipEntity ship) {
            ship.finishHullStep(world,p);
            if (p.getVehicle()==ship && p.getWorld()==world) BoardingConnection.watchPosition(p);
        }
        FlightVolumeInterest.tick(world, players, FlightBodySystem::eligible);
        if (TRACE && world.getTime()%10==0) for (var p:players) {
            if (!DescentPlayerData.get(p).isEnabled()) continue;
            var lease=LEASES.get(p.getUuid());
            var watched=p.getWatchedSection();
            com.terminaldetector.drmd.DescentMod.LOGGER.info(
                "FLIGHT_SERVER tick={} player={} ready={} native={} vehicle={} send={} epoch={} ack={} accepted={} queue={} pos={} watched={}/{}/{} drift={}",
                world.getTime(),p.getId(),BoardingSystem.ready(p),nativeAuthority(p),p.hasVehicle(),
                ServerPlayNetworking.canSend(p,FlightBodyNetworking.State.ID),lease==null?-1:lease.epoch,
                lease==null?-1:lease.ack,lease==null?-1:lease.accepted,lease==null?0:lease.pending.size(),p.getPos(),
                watched.getSectionX(),watched.getSectionY(),watched.getSectionZ(),
                BoardingConnection.changedSection(watched,p.getBlockPos()));
        }
        // A network player's travel can run later than the world's body phase. Enroll real
        // pilots here too, independently of explicit travel calls from vehicles/fixtures.
        // owns() already rejects positional packet overwrite.
        // ServerPlayer travel may defer after END_WORLD_TICK. Its previous-tick request
        // contains no pose/velocity; refresh that enrollment for the CURRENT world phase.
        for(var player:players)if(owns(player))PENDING.put(player.getUuid(),
            new Deferred(new WeakReference<>(player),world.getTime(),world));
        if (PENDING.isEmpty() && LEASES.isEmpty()) return;
        var motions=new HashMap<Integer,BodyMotion>();
        for(var d:PENDING.values().stream().filter(d->d.world==world).sorted(Comparator.comparing(d->{var p=d.player.get();return p==null?"":p.getUuid().toString();})).toList()) {
            var p=d.player.get();if(p==null||p.getWorld()!=world||!eligible(p)||d.tick!=world.getTime())continue;
            var data=DescentPlayerData.get(p);
            var l=LEASES.get(p.getUuid());if(l==null||l.player.get()!=p||l.world!=world){l=new Lease(p,++epoch);LEASES.put(p.getUuid(),l);}
            boolean nativeWorld = nativeAuthority(p);
            var command = l.pending.pollFirst();
            if (command != null) {
                l.ack = command.sequence();
                if (command.steering() != null) FlightSystem.tick(p, data, command.steering());
            }
            var candidates = nearby(p, data.getFlightVelocity());
            if(nativeWorld||!candidates.isEmpty())l.lastNear=world.getTime();
            // A delayed input is not a second thrust command. Resting pilots
            // still receive an incoming deck's normal impulse and displacement.
            boolean holding=nativeWorld && command==null;
            var inherited=data.getFlightVelocity();
            var state=new DynamicBodyAttachment.State(BoardingSystem.pure(p.getPos()),
                    BoardingSystem.pure(holding?Vec3d.ZERO:inherited),false,-1);
            List<BodyMotion> bodies=candidates.isEmpty()?List.of():new ArrayList<>(candidates.size());
            boolean contactPossible=false;
            for(var b:candidates){
                var motion=motions.computeIfAbsent(b.getId(),id->b.boardingMotion());
                bodies.add(motion);
                if(!contactPossible)contactPossible=mayTouch(state,p.getWidth(),p.getHeight(),motion.position(0),motion.position(1),b.radius());
            }
            // A first impact can redirect the pilot toward a second hull. Reject
            // the entire set only when no body could deliver that first impact.
            if(nativeWorld&&command==null&&!contactPossible) {
                // A native free-flight step belongs to an actual client prediction command.
                // Advancing on empty server ticks outruns a lagging client's cube subscription
                // and unloads its current volume. Hold translation, not model momentum.
                p.setVelocity(data.getFlightVelocity().multiply(.05));p.setOnGround(false);p.fallDistance=0;
                if(p.networkHandler instanceof BoardingConnection c)c.drmd$bodyMovementOwned();
                // The first generic enable sync may have raced client setup. The
                // body clock cannot start until that packet has primed the client.
                if (l.ack<0 && world.getTime()%10==0)
                    com.terminaldetector.drmd.network.ModNetworking.syncPlayer(p,data);
                sync(p,l,true,candidates,false);continue;
            }
            if(!contactPossible)bodies=List.of();
            var worldMotion=BoardingWorldMotion.captureFlight(p,state,bodies);
            if(candidates.isEmpty()&&PortalTravel.crossFreeFlight(p,state.velocity().scaled(.05),worldMotion))continue;
            var after=DynamicBodyAttachment.freeFlight(state,bodies,p.getWidth(),p.getHeight(),.05,
                    FlightHullContact.worldMotion(p,state,bodies,worldMotion,false));
            float damage=com.terminaldetector.drmd.flight.CrashDamage.damageFor(state.velocity().minus(after.velocity()).length());
            if(damage>0)p.damage(world.getDamageSources().flyIntoWall(),damage);
            var resolved=BoardingSystem.mc(after.velocity());
            if (holding) resolved=FlightHullContact.resolve(Vec3d.ZERO,inherited,resolved);
            p.setVelocity(resolved.multiply(.05));data.setFlightVelocity(resolved);
            p.setOnGround(false);p.fallDistance=0;
            if(p.networkHandler instanceof BoardingConnection c)c.drmd$bodyMovementOwned();
            boolean active=world.getTime()-l.lastNear<=4;sync(p,l,active,null,contactPossible);
            if(!active)LEASES.remove(p.getUuid());
        }
        PENDING.values().removeIf(d->d.world==world);
        BoardingSystem.publishReactions(world,motions.values());
        for(var entry:List.copyOf(LEASES.entrySet())) {
            var l=entry.getValue();if(l.world!=world)continue;var p=l.player.get();
            if(p==null||p.isRemoved()||p.getWorld()!=world||!eligible(p)) {
                if(p!=null&&!p.isRemoved()&&p.getWorld()==world)sync(p,l,false,null,false);
                LEASES.remove(entry.getKey());
            }
        }
    }
    private static void sync(ServerPlayerEntity p,Lease l,boolean active,List<BlockBodyEntity> stationaryNeighbours,
                             boolean contactPossible) {
        if(!ServerPlayNetworking.canSend(p,FlightBodyNetworking.State.ID))return;
        var v=DescentPlayerData.get(p).getFlightVelocity();
        // After a real move the end of the sweep may see a different hull. The idle branch has
        // already queried this exact pose and velocity without advancing either body.
        var bodies=stationaryNeighbours!=null?stationaryNeighbours:nearby(p,v);
        // Keep the complete set on a contact or possible approach. The first hit
        // can redirect the suit toward another body. Stock flight still transitions
        // to and from vanilla movement based on the original broadphase.
        if (active && !contactPossible && !bodies.isEmpty() && nativeAuthority(p) && !needsShapes(p,v,bodies))
            bodies=List.of();
        List<FlightBodyNetworking.Geometry> geometry=bodies.isEmpty()?List.of():bodies.stream()
                .map(b->new FlightBodyNetworking.Geometry(b.getId(),b.shapeRevision())).toList();
        var state=new FlightBodyNetworking.State(l.epoch,l.ack,active,p.getX(),p.getY(),p.getZ(),v.x,v.y,v.z,
                p.getWorld().getRegistryKey().getValue(),geometry);
        long tick=l.world.getTime();
        boolean idle=active && stationaryNeighbours!=null && bodies.isEmpty();
        if(!l.idleSync.needsUpdate(state,idle,tick))return;
        ServerPlayNetworking.send(p,state);
        l.idleSync.sent(state,tick);
    }
}
