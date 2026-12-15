package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.physics.collision.BodyJointConstraint;
import net.minecraft.server.world.ServerWorld;
import java.lang.ref.WeakReference;
import java.util.*;

/** Joint islands share forces/constraints/terrain substeps on existing BlockBody/D6 instances.
 * Runs in the hull contact world phase, before player contacts. No passenger pose is assigned. */
public final class BodyJointSystem {
    private record Frame(WeakReference<BlockBodyEntity> body,Vec3 torque,long tick){}
    public record Stats(int islands,int substeps,int paused,int broken){}
    private static final Map<ServerWorld,Map<UUID,Frame>> PENDING=new WeakHashMap<>();
    private static final Map<ServerWorld,Stats> LAST=new WeakHashMap<>();
    private BodyJointSystem(){}
    public static void defer(BlockBodyEntity body,Vec3 torque) {
        var world=(ServerWorld)body.getWorld();if(!world.getServer().isOnThread())throw new IllegalStateException("server-owned joint phase required");
        PENDING.computeIfAbsent(world,w->new HashMap<>()).put(body.getUuid(),new Frame(new WeakReference<>(body),torque,world.getTime()));
    }
    public static void cancelDeferred(BlockBodyEntity body) {
        if(body.getWorld() instanceof ServerWorld w){var frames=PENDING.get(w);if(frames!=null)frames.remove(body.getUuid());}
    }
    /** The queued control torque lives in world axes, just like D6's force accumulators. */
    public static void portalTransfer(BlockBodyEntity body,com.terminaldetector.drmd.d6.D6PortalTransform transform) {
        if(!(body.getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread())throw new IllegalStateException("server portal frame required");
        var frames=PENDING.get(world);var old=frames==null?null:frames.get(body.getUuid());
        if(old!=null&&old.body.get()==body)frames.put(body.getUuid(),new Frame(old.body,transform.transformVelocity(old.torque),old.tick));
    }
    /** A cut after deferral transfers unintegrated material into this same physical phase.
     * Engine/controller torque stays with the original body; it is never duplicated on debris. */
    public static void materialChanged(BlockBodyEntity original,List<BlockBodyEntity> fragments) {
        if(!(original.getWorld() instanceof ServerWorld w))return;var frames=PENDING.get(w);var source=frames==null?null:frames.get(original.getUuid());
        if(source==null||source.tick!=w.getTime()||source.body.get()!=original)return;
        for(var fragment:fragments)frames.putIfAbsent(fragment.getUuid(),new Frame(new WeakReference<>(fragment),new Vec3(0,0,0),w.getTime()));
    }
    /** A stationary endpoint is a boundary condition, never another island
     * member or a synthetic UUID. Read the real upstream network once per frame.
     * A missing socket volume pauses the whole connected island. */
    private static List<WorldBearing.Binding> mounts(ServerWorld world,BodyJointRegistry registry,
                                                    Collection<BlockBodyEntity> bodies,boolean powered) {
        List<WorldBearing.Binding> bindings=null;
        for (var body : bodies) {
            var mount=registry.worldBearing(body.getUuid());
            if (mount==null) continue;
            if (powered) {
                var status=mount.status(world,body);
                if (status==WorldBearing.Status.PENDING) return null;
                if (status==WorldBearing.Status.RELEASE) {
                    registry.unmount(body.getUuid());
                    continue;
                }
            }
            if (bindings==null) bindings=new ArrayList<>();
            bindings.add(mount.bind(world,body,powered));
        }
        return bindings==null ? List.of() : bindings;
    }

    private static Map<UUID,BodyJointConstraint> stationary(BodyJointRegistry registry,
                            List<WorldBearing.Binding> mounts,double step,boolean powered) {
        if (mounts.isEmpty()) return Map.of();
        var constraints=new LinkedHashMap<UUID,BodyJointConstraint>();
        for (var mount : mounts) if (registry.worldBearing(mount.owner())!=null)
            constraints.put(mount.owner(),powered ? mount.active(step) : mount.passive(step));
        return constraints;
    }

    static Map<UUID,BodyJointConstraint> passiveMounts(ServerWorld world,BodyJointRegistry registry,
                                                       Collection<BlockBodyEntity> bodies) {
        return stationary(registry,mounts(world,registry,bodies,false),0,false);
    }

    static int releaseBroken(BodyJointRegistry registry,Map<UUID,BodyJointConstraint> stationary) {
        int count=0;
        for (var entry : stationary.entrySet())
            if (entry.getValue().broken() && registry.unmount(entry.getKey())) count++;
        return count;
    }

    private static void solveRows(Map<UUID,BodyJointConstraint> constraints,Map<UUID,BodyJointConstraint> stationary) {
        for (int pass=0;pass<32;pass++) {
            for (var constraint : constraints.values()) constraint.solve();
            if (!stationary.isEmpty()) for (var constraint : stationary.values()) constraint.solve();
        }
    }

    /** Late collision/weapon impulse response through existing loaded constraints. No force
     * integration, motor budget or pose advancement is repeated after the world solve. */
    public static void reconcileImpulse(ServerWorld world,BlockBodyEntity seed) {
        if(!world.getServer().isOnThread())throw new IllegalStateException("server-owned joint impulses required");
        if (BodySpatialIndex.find(world,seed.getUuid()).orElse(null) != seed) return;
        reconcileImpulse(world,seed,null);
    }
    /** Resolve all passengers' accumulated reactions once per connected assembly.
     * Process the same seed first independent of player / broadphase ordering. */
    public static void reconcilePassengerImpulses(ServerWorld world,Collection<Integer> changed) {
        if(changed.isEmpty())return;
        if(!world.getServer().isOnThread())throw new IllegalStateException("server-owned joint impulses required");
        var resolved=new HashSet<UUID>();
        for(int id:new TreeSet<>(changed)) {
            var seed=BodySpatialIndex.find(world,id).orElse(null);
            if(seed!=null&&!resolved.contains(seed.getUuid()))reconcileImpulse(world,seed,resolved);
        }
    }
    private static void reconcileImpulse(ServerWorld world,BlockBodyEntity seed,Set<UUID> resolved) {
        var registry=BodyJointRegistry.get(world);
        if (!registry.containsBody(seed.getUuid())) {seed.publishPhysicsState();return;}
        var bodies=new LinkedHashMap<UUID,BlockBodyEntity>();
        var queue=new ArrayDeque<UUID>();
        var links=new LinkedHashMap<UUID,BodyJointLink>();
        bodies.put(seed.getUuid(),seed);
        queue.add(seed.getUuid());
        while(!queue.isEmpty()) {
            UUID here=queue.removeFirst();
            for(var link:registry.forBody(here)) {
                if(links.containsKey(link.id()) || !registry.active(link.id(),world.getTime())) continue;
                UUID other=link.a().body().equals(here) ? link.b().body() : link.a().body();
                if(!bodies.containsKey(other)) {
                    var next=BodySpatialIndex.find(world,other).orElse(null);
                    if(next==null) continue;
                    bodies.put(other,next);
                    queue.add(other);
                }
                links.put(link.id(),link);
            }
        }
        if(resolved!=null)resolved.addAll(bodies.keySet());
        var constraints=new LinkedHashMap<UUID,BodyJointConstraint>();
        for(var link:links.values()){var a=bodies.get(link.a().body());var b=bodies.get(link.b().body());constraints.put(link.id(),BodyJointConstraint.velocityOnly(a.physics(),b.physics(),link.bind(a,b),.05));}
        var anchors=passiveMounts(world,registry,bodies.values());
        solveRows(constraints,anchors);
        releaseBroken(registry,anchors);
        for(var e:constraints.entrySet())if(e.getValue().broken())registry.remove(e.getKey());
        bodies.values().forEach(BlockBodyEntity::publishPhysicsState);
    }
    public static Stats stats(ServerWorld world){return LAST.getOrDefault(world,new Stats(0,0,0,0));}
    /** Continue a rewound contact island through its remaining time. Forces and motor work
     * already belong to the full world phase, so only passive constraints and poses advance. */
    public static boolean advanceContactRemainder(ServerWorld world,Map<UUID,BlockBodyEntity> bodies,Collection<BodyJointLink> links,double remaining) {
        if(!world.getServer().isOnThread()||!Double.isFinite(remaining)||remaining<0||remaining>.05)throw new IllegalArgumentException("bounded server contact remainder required");
        var registry=BodyJointRegistry.get(world);
        var mounts=mounts(world,registry,bodies.values(),false);
        for(int step=0;step<512&&remaining>1e-10;step++){
            double rate=0;for(var body:bodies.values())rate=Math.max(rate,body.physics().linearVelocity().length()+body.physics().angularVelocity().length()*body.radius());
            if(!Double.isFinite(rate))throw new IllegalStateException("non-finite contact island velocity");
            double dt=Math.min(remaining,Math.min(.05/16,rate>1e-12?.135/rate:.05));
            var saved=new LinkedHashMap<UUID,D6PhysicsBody.Snapshot>();for(var entry:bodies.entrySet())saved.put(entry.getKey(),entry.getValue().physics().snapshot());
            var constraints=new LinkedHashMap<UUID,BodyJointConstraint>();
            for(var link:links)if(registry.find(link.id()).isPresent()){
                var a=bodies.get(link.a().body());var b=bodies.get(link.b().body());
                if(a!=null&&b!=null)constraints.put(link.id(),BodyJointConstraint.passiveContinuation(a.physics(),b.physics(),link.bind(a,b),dt,.05));
            }
            var anchors=stationary(registry,mounts,dt,false);
            solveRows(constraints,anchors);
            boolean available=true;for(var entry:bodies.entrySet())if(!entry.getValue().integrateJointPose(dt,saved.get(entry.getKey())))available=false;
            if(!available){for(var entry:bodies.entrySet())entry.getValue().restoreJointStep(saved.get(entry.getKey()));bodies.values().forEach(BlockBodyEntity::pauseJointMotion);return false;}
            bodies.values().forEach(BlockBodyEntity::publishJointPose);
            releaseBroken(registry,anchors);
            for(var entry:constraints.entrySet())if(entry.getValue().broken())registry.remove(entry.getKey());
            remaining-=dt;
        }
        if(remaining>1e-10){bodies.values().forEach(BlockBodyEntity::pauseJointMotion);return false;}
        bodies.values().forEach(registry::rememberLocation);return true;
    }
    public static int solve(ServerWorld world) {
        if(!world.getServer().isOnThread())throw new IllegalStateException("server-owned joint phase required");
        var pending=PENDING.remove(world);if(pending==null||pending.isEmpty())return 0;
        var registry=BodyJointRegistry.get(world);
        var visited=new HashSet<UUID>();int islands=0,steps=0,paused=0,broken=0;
        for(var seed:pending.keySet().stream().sorted(Comparator.comparing(UUID::toString)).toList()) {
            if(!visited.add(seed))continue;islands++;var ids=new LinkedHashSet<UUID>();var queue=new ArrayDeque<UUID>();var links=new LinkedHashMap<UUID,BodyJointLink>();queue.add(seed);
            while(!queue.isEmpty()) {
                var id=queue.removeFirst();ids.add(id);
                for(var link:registry.forBody(id)) {
                    if(!registry.active(link.id(),world.getTime())) continue;
                    links.put(link.id(),link);
                    var other=link.a().body().equals(id) ? link.b().body() : link.a().body();
                    if(visited.add(other))queue.add(other);
                }
            }
            var bodies=new LinkedHashMap<UUID,BlockBodyEntity>();boolean ready=true;
            for(var id:ids) {
                var frame=pending.get(id);var body=frame==null?null:frame.body.get();
                if(body==null||body.isRemoved()||body.getWorld()!=world||frame.tick!=world.getTime()){ready=false;continue;}bodies.put(id,body);
            }
            var mounts=ready ? mounts(world,registry,bodies.values(),true) : null;
            if(mounts==null){bodies.values().forEach(BlockBodyEntity::pauseJointMotion);bodies.values().forEach(registry::rememberLocation);paused++;continue;}
            for(var iterator=links.entrySet().iterator();iterator.hasNext();){
                var entry=iterator.next();var link=entry.getValue();
                var a = bodies.get(link.a().body());
                var b = bodies.get(link.b().body());
                // Old saves could bind a link to a hole in an otherwise occupied
                // cell. Only conclude that a support is missing once both ends load.
                if (!link.a().supportedBy(a) || !link.b().supportedBy(b)) {
                    if (registry.remove(link.id())) broken++;
                    iterator.remove();
                    continue;
                }
                var updated=com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingSystem.refresh(world,link,a,b);
                if(updated==null)iterator.remove();else entry.setValue(updated);
            }
            double remaining=.05;boolean stop=false;
            for(int step=0;step<512&&remaining>1e-10;step++) {
                double dt=Math.min(remaining,.05/16);var saved=new LinkedHashMap<UUID,D6PhysicsBody.Snapshot>();for(var e:bodies.entrySet())saved.put(e.getKey(),e.getValue().physics().snapshot());
                var brokenNow=new ArrayList<UUID>();boolean accepted=false;
                Map<UUID,BodyJointConstraint> anchors=Map.of();
                for(int attempt=0;attempt<8;attempt++) {
                    for(var e:bodies.entrySet())e.getValue().integrateJointForces(dt,pending.get(e.getKey()).torque);
                    var constraints=new LinkedHashMap<UUID,BodyJointConstraint>();
                    for(var link:links.values())if(registry.find(link.id()).isPresent()) {
                        var a=bodies.get(link.a().body());var b=bodies.get(link.b().body());constraints.put(link.id(),new BodyJointConstraint(a.physics(),b.physics(),link.bind(a,b),dt));
                    }
                    anchors=stationary(registry,mounts,dt,true);
                    solveRows(constraints,anchors);
                    double rate=0;
                    for(var body:bodies.values())rate=Math.max(rate,body.physics().linearVelocity().length()+body.physics().angularVelocity().length()*body.radius());
                    if(!Double.isFinite(rate))throw new IllegalStateException("non-finite joint island velocity");
                    if(rate*dt>.150000001) {
                        for(var e:bodies.entrySet())e.getValue().restoreJointStep(saved.get(e.getKey()));dt=Math.min(dt*.5,.135/rate);continue;
                    }
                    accepted=true;for(var e:constraints.entrySet())if(e.getValue().broken())brokenNow.add(e.getKey());break;
                }
                if(!accepted)throw new IllegalStateException("joint corner travel retry budget exceeded");
                boolean available=true;for(var e:bodies.entrySet())if(!e.getValue().integrateJointPose(dt,saved.get(e.getKey())))available=false;
                if(!available) {
                    for(var e:bodies.entrySet()){e.getValue().restoreJointStep(saved.get(e.getKey()));e.getValue().pauseJointMotion();}paused++;stop=true;break;
                }
                for(var body:bodies.values()){
                    body.recordReentryStep(dt);
                    body.publishJointPose();
                }
                // A rejected substep cannot snap a real joint.
                broken+=releaseBroken(registry,anchors);
                for(var id:brokenNow)if(registry.remove(id))broken++;
                remaining-=dt;steps++;
            }
            if(!stop&&remaining>1e-10){bodies.values().forEach(BlockBodyEntity::pauseJointMotion);paused++;}
            bodies.values().forEach(BlockBodyEntity::finishReentryFrame);
            bodies.values().forEach(registry::rememberLocation);
        }
        LAST.put(world,new Stats(islands,steps,paused,broken));return steps;
    }
}
