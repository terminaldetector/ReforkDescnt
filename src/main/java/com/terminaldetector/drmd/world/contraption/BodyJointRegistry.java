package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.physics.collision.BodyStepBudget;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.AabbTree;
import net.minecraft.nbt.*;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.PersistentState;
import net.minecraft.util.math.BlockPos;
import java.util.*;

/** One authoritative joint registry per server world, independent of entity load/save order.
 * No duplicate entity-owned links can resurrect a broken joint after an endpoint reload. */
public final class BodyJointRegistry extends PersistentState {
    public static final int MAX_JOINTS=4096,MAX_PER_BODY=64;
    private Map<UUID,BodyJointLink> links=new LinkedHashMap<>();
    private Map<UUID,Long> starts=new HashMap<>();
    private final Map<UUID,BodyBounds> locations=new HashMap<>();
    private final AabbTree<UUID> locationIndex=new AabbTree<>();
    private Map<UUID,Set<UUID>> endpoints=new HashMap<>();
    private final Map<UUID,WorldBearing> mounted=new LinkedHashMap<>();
    private final Map<BlockPos,UUID> sockets=new HashMap<>();

    public WorldBearing worldBearing(UUID body) { return mounted.get(body); }
    public boolean occupiedSocket(BlockPos pos) { return sockets.containsKey(pos); }
    public WorldBearing worldBearingAt(BlockPos socket) { return mounted.get(sockets.get(socket)); }
    public void socketRemoved(BlockPos pos) {
        var owner=sockets.get(pos);
        if (owner!=null) unmount(owner);
    }
    BodyBounds loadingBounds(BlockBodyEntity body) {
        var mount=mounted.get(body.getUuid());
        var bounds=body.loadingBounds();
        return mount==null ? bounds : mount.withSocket(bounds);
    }

    private boolean reserved(BodyJointLink.Endpoint endpoint) {
        var mount=mounted.get(endpoint.body());
        return mount!=null && mount.cell().equals(endpoint.cell());
    }

    private boolean reserve(WorldBearing mount) {
        if (mounted.containsKey(mount.owner()) || sockets.containsKey(mount.socket())
                || mounted.size()+links.size()>=MAX_JOINTS) return false;
        var connected=forBody(mount.owner());
        if (connected.size()>=MAX_PER_BODY) return false;
        for (var link : connected) {
            var endpoint=link.a().body().equals(mount.owner()) ? link.a() : link.b();
            if (mount.cell().equals(endpoint.cell())) return false;
        }
        mounted.put(mount.owner(),mount);
        sockets.put(mount.socket(),mount.owner());
        return true;
    }

    boolean mount(BlockBodyEntity body,WorldBearing mount) {
        if (!body.getUuid().equals(mount.owner()) || !mount.supportedBy(body) || !reserve(mount)) return false;
        rememberLocation(body);
        markDirty();
        return true;
    }

    public boolean unmount(UUID owner) {
        var old=mounted.remove(owner);
        if (old==null) return false;
        sockets.remove(old.socket(),owner);
        if (!endpoints.containsKey(owner)) {
            locations.remove(owner);
            locationIndex.remove(owner);
        }
        markDirty();
        return true;
    }

    private void migrateMount(BlockBodyEntity original,List<BlockBodyEntity> fragments) {
        var mount=mounted.get(original.getUuid());
        if (mount==null) return;
        if (mount.supportedBy(original)) {
            rememberLocation(original);
            return;
        }
        unmount(original.getUuid());
        for (var fragment : fragments) if (mount.supportedBy(fragment)) {
            mount(fragment,mount.migrate(fragment.getUuid()));
            break;
        }
    }

    public static BodyJointRegistry get(ServerWorld world){return world.getPersistentStateManager().getOrCreate(new Type<>(BodyJointRegistry::new,BodyJointRegistry::fromNbt,null),"drmd_body_joints");}
    // UUID strings sort by the unsigned halves. Keep the historical solver order
    // without allocating strings or sorting unchanged endpoint sets each tick.
    private static final Comparator<BodyJointLink> ORDER = (a,b) -> {
        int high = Long.compareUnsigned(a.id().getMostSignificantBits(), b.id().getMostSignificantBits());
        return high != 0 ? high : Long.compareUnsigned(a.id().getLeastSignificantBits(), b.id().getLeastSignificantBits());
    };
    private List<BodyJointLink> ordered;
    private final Map<UUID,List<BodyJointLink>> incident = new HashMap<>();
    public List<BodyJointLink> links() {
        if (ordered == null) ordered = links.values().stream().sorted(ORDER).toList();
        return ordered;
    }
    public List<BodyJointLink> forBody(UUID body) {
        var ids = endpoints.get(body);
        if (ids == null) return List.of();
        return incident.computeIfAbsent(body, ignored -> ids.stream().map(links::get).sorted(ORDER).toList());
    }
    /** Last real complete volume, retained when an endpoint unloads. Numeric data only;
     * it locates loading requests, never creates bodies or assigns a restored pose. */
    public Optional<BodyBounds> lastBounds(UUID body){return Optional.ofNullable(locations.get(body));}
    boolean hasLocations() { return locationIndex.size() != 0; }
    public List<UUID> locationsNear(BodyBounds area){return locationIndex.query(area).values().stream().sorted(Comparator.comparing(UUID::toString)).toList();}
    void rememberLocation(BlockBodyEntity body) {
        if(!containsBody(body.getUuid())||body.isRemoved()||body.cells().isEmpty()||BodySpatialIndex.find(body.getWorld(),body.getId()).orElse(null)!=body)return;
        var bounds=loadingBounds(body);if(!bounds.equals(locations.put(body.getUuid(),bounds))){locationIndex.update(body.getUuid(),bounds);markDirty();}
    }
    /** Refresh numeric loading metadata after an already accepted same-world rigid portal transaction. */
    public void portalMoved(Collection<BlockBodyEntity> bodies) {
        for(var body:bodies)if(!(body.getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()||body.isRemoved()||get(world)!=this)throw new IllegalArgumentException("live server portal group required");
        bodies.forEach(this::rememberLocation);
    }
    /** A bearing may suppress contact only with its directly connected partner. */
    public boolean collisionAllowed(UUID a,UUID b){for(var id:endpoints.getOrDefault(a,Set.of())){var l=links.get(id);if(!l.collideConnected()&&(l.a().body().equals(b)||l.b().body().equals(b)))return false;}return true;}
    public boolean containsBody(UUID body){return mounted.containsKey(body)||endpoints.containsKey(body);}
    public boolean active(UUID id,long tick){return links.containsKey(id)&&tick>=starts.getOrDefault(id,Long.MIN_VALUE);}
    public boolean activeBody(UUID body,long tick){return mounted.containsKey(body)||endpoints.getOrDefault(body,Set.of()).stream().anyMatch(id->active(id,tick));}
    public Optional<BodyJointLink> find(UUID id){return Optional.ofNullable(links.get(id));}
    public void add(ServerWorld world,BlockBodyEntity a,BlockBodyEntity b,BodyJointLink link) {
        if(!world.getServer().isOnThread()||a.getWorld()!=world||b.getWorld()!=world||a==b||a.isRemoved()||b.isRemoved()
            ||!link.a().body().equals(a.getUuid())||!link.b().body().equals(b.getUuid())
            ||!link.a().supportedBy(a)||!link.b().supportedBy(b))throw new IllegalArgumentException("live material endpoints in the same world required");
        if (BodySpatialIndex.find(world, a.getUuid()).orElse(null) != a
                || BodySpatialIndex.find(world, b.getUuid()).orElse(null) != b)
            throw new IllegalArgumentException("unspawned NBT clones cannot own live joints");
        if (reserved(link.a()) || reserved(link.b()) || links.containsKey(link.id()) || links.size()+mounted.size()>=MAX_JOINTS
                || forBody(a.getUuid()).size()+(mounted.containsKey(a.getUuid()) ? 1 : 0)>=MAX_PER_BODY
                || forBody(b.getUuid()).size()+(mounted.containsKey(b.getUuid()) ? 1 : 0)>=MAX_PER_BODY)throw new IllegalArgumentException("joint admission exceeded");
        var next=new LinkedHashMap<>(links);next.put(link.id(),link);replace(next,Map.of(link.id(),world.getTime()+1));rememberLocation(a);rememberLocation(b);
    }
    public boolean configure(UUID id,double speed,double motorForce,double breakForce,double breakTorque) {
        var old=links.get(id);if(old==null)return false;
        var updated=new BodyJointLink(old.id(),old.a(),old.b(),old.kind(),old.lower(),old.upper(),speed,motorForce,breakForce,breakTorque,old.collideConnected(),old.blockDriven());
        if(updated.equals(old))return true;var next=new LinkedHashMap<>(links);next.put(id,updated);replace(next);return true;
    }
    public boolean remove(UUID id){if(!links.containsKey(id))return false;var next=new LinkedHashMap<>(links);next.remove(id);replace(next);return true;}
    public void removeBody(UUID body){unmount(body);if(!containsBody(body))return;var next=new LinkedHashMap<>(links);for(var link:forBody(body))next.remove(link.id());replace(next);}
    /** Capture the old velocity field before rebasing or removing the final mass. */
    record Motion(Vec3 centre, Vec3 velocity, Vec3 spin) {
        static Motion of(BlockBodyEntity owner) {
            return new Motion(owner.massPosition(), owner.physics().linearVelocity(), owner.physics().angularVelocity());
        }

        Vec3 at(Vec3 point) { return velocity.plus(spin.cross(point.minus(centre))); }
    }

    /** Called only after a successful atomic local edit. Anchors follow their actual cells. */
    void materialChanged(BlockBodyEntity original, List<BlockBodyEntity> fragments, Motion before) {
        migrateMount(original,fragments);
        var affected=forBody(original.getUuid());if(affected.isEmpty())return;
        var next=new LinkedHashMap<>(links);boolean changed=false;
        var releases = new LinkedHashMap<UUID, Motion>();
        var world = (ServerWorld) original.getWorld();
        for(var link:affected) {
            BodyJointLink.Endpoint a=migrate(link.a(),original,fragments),b=migrate(link.b(),original,fragments);
            if (a == null || b == null) {
                next.remove(link.id());
                changed = true;
                // A newly assembled, still idle child can lose its bearing in the
                // admission tick, before the joint solver has ever advanced it.
                if (!active(link.id(), world.getTime()) && endpoints.get(link.b().body()).size() == 1) {
                    var carrier = link.a().body().equals(original.getUuid()) ? before
                            : BodySpatialIndex.find(world, link.a().body()).map(Motion::of).orElse(null);
                    if (carrier != null) releases.put(link.b().body(), carrier);
                }
            }
            else if(!a.equals(link.a())||!b.equals(link.b())){next.put(link.id(),new BodyJointLink(link.id(),a,b,link.kind(),link.lower(),link.upper(),link.speed(),link.motorForce(),link.breakForce(),link.breakTorque(),link.collideConnected(),link.blockDriven()));changed=true;}
        }
        if(changed)replace(next);
        releases.forEach((id, carrier) -> BodySpatialIndex.find(world, id).ifPresent(body -> release(body, carrier)));
        rememberLocation(original);for(var fragment:fragments)rememberLocation(fragment);
    }

    private static void release(BlockBodyEntity child, Motion carrier) {
        var physics = child.physics();
        // Solved bodies, moving blueprints and external impulses already own their
        // instantaneous world momentum (including independent hinge/slider motion).
        if (child.isRemoved() || child.cells().isEmpty() || child.hasSimulatedPhysics()
                || physics.linearVelocity().lengthSquared() != 0 || physics.angularMomentum().lengthSquared() != 0) return;
        // Evaluating the rigid velocity field at the new COM is exactly v(anchor)
        // + omega x (COM - anchor). Assign once, never stack it on existing motion.
        var velocity = carrier.at(child.massPosition());
        if (velocity.lengthSquared() > BodyStepBudget.MAX_LINEAR_SPEED * BodyStepBudget.MAX_LINEAR_SPEED)
            velocity = velocity.normalized().scaled(BodyStepBudget.MAX_LINEAR_SPEED);
        physics.withLinearVelocity(velocity).withAngularVelocity(carrier.spin());
        child.publishPhysicsState();
    }

    private static BodyJointLink.Endpoint migrate(BodyJointLink.Endpoint endpoint,BlockBodyEntity original,List<BlockBodyEntity> fragments) {
        if(!endpoint.body().equals(original.getUuid())||endpoint.supportedBy(original))return endpoint;
        for(var body:fragments)if(endpoint.supportedBy(body))return endpoint.on(body.getUuid());
        return null;
    }
    private void replace(Map<UUID,BodyJointLink> next){replace(next,Map.of());}
    private void replace(Map<UUID,BodyJointLink> next,Map<UUID,Long> updates) {
        var times=new HashMap<UUID,Long>();for(var id:next.keySet())times.put(id,updates.getOrDefault(id,starts.getOrDefault(id,Long.MIN_VALUE)));
        var index=new HashMap<UUID,Set<UUID>>();
        for(var link:next.values())for(var body:List.of(link.a().body(),link.b().body()))index.computeIfAbsent(body,k->new HashSet<>()).add(link.id());
        ordered = null;
        incident.clear();
        links=next;endpoints=index;starts=times;for(var id:List.copyOf(locations.keySet()))if(!containsBody(id)){locations.remove(id);locationIndex.remove(id);}markDirty();
    }
    public static BodyJointRegistry fromNbt(NbtCompound n,RegistryWrapper.WrapperLookup lookup) {
        if(n.getInt("schema")>3)throw new IllegalArgumentException("unsupported joint registry schema");
        var state=new BodyJointRegistry();var list=n.getList("joints",NbtElement.COMPOUND_TYPE);var records=new LinkedHashMap<UUID,BodyJointLink>();var times=new HashMap<UUID,Long>();
        if(list.size()>MAX_JOINTS)throw new IllegalArgumentException("saved joint admission exceeded");
        for(int i=0;i<list.size();i++) {
            try {var entry=list.getCompound(i);var link=BodyJointLink.read(entry);times.put(link.id(),entry.contains("activateAt")?entry.getLong("activateAt"):Long.MIN_VALUE);if(records.putIfAbsent(link.id(),link)!=null)throw new IllegalArgumentException("duplicate joint identity");}
            catch(IllegalArgumentException invalid){throw new IllegalArgumentException("invalid saved joint at index"+i,invalid);}
        }
        state.replace(records,times);
        var mounts=n.getList("worldBearings",NbtElement.COMPOUND_TYPE);
        if (mounts.size()>MAX_JOINTS-records.size()) throw new IllegalArgumentException("too many world bearings");
        for (int i=0; i<mounts.size(); i++) {
            if (!state.reserve(WorldBearing.read(mounts.getCompound(i))))
                throw new IllegalArgumentException("duplicate or occupied stationary bearing");
        }
        var locations=n.getList("locations",NbtElement.COMPOUND_TYPE);
        if(locations.size()>MAX_JOINTS*2)throw new IllegalArgumentException("saved body location admission exceeded");
        for(int i=0;i<locations.size();i++) {
            var entry=locations.getCompound(i);if(!entry.containsUuid("body"))throw new IllegalArgumentException("missing located body identity");
            var id=entry.getUuid("body");if(!state.containsBody(id))throw new IllegalArgumentException("unreferenced located body");
            var bounds=new BodyBounds(readPoint(entry,"min"),readPoint(entry,"max"));
            // Validate the existing plan limits once at load, before any ticket mutation.
            BodyVolumePlan.columns(bounds,-30000000,30000000);
            if(state.locations.putIfAbsent(id,bounds)!=null)throw new IllegalArgumentException("duplicate body location");
            state.locationIndex.update(id,bounds);
        }
        return state;
    }
    @Override public NbtCompound writeNbt(NbtCompound n,RegistryWrapper.WrapperLookup lookup) {
        n.putInt("schema",mounted.isEmpty()?2:3);
        var mounts=new NbtList();
        for (var mount : mounted.values()) mounts.add(mount.write());
        n.put("worldBearings",mounts);
        var list=new NbtList();for(var link:links()){var entry=link.write();entry.putLong("activateAt",starts.getOrDefault(link.id(),Long.MIN_VALUE));list.add(entry);}n.put("joints",list);
        var positions=new NbtList();for(var id:locations.keySet().stream().sorted(Comparator.comparing(UUID::toString)).toList()) {
            var entry=new NbtCompound();entry.putUuid("body",id);var bounds=locations.get(id);writePoint(entry,"min",bounds.min());writePoint(entry,"max",bounds.max());positions.add(entry);
        }
        n.put("locations",positions);return n;
    }
    private static Vec3 readPoint(NbtCompound n,String key) {
        for(String axis:List.of("x","y","z"))if(!n.contains(key+axis,NbtElement.NUMBER_TYPE))throw new IllegalArgumentException("missing body location component");
        return new Vec3(n.getDouble(key+"x"),n.getDouble(key+"y"),n.getDouble(key+"z"));
    }
    private static void writePoint(NbtCompound n,String key,Vec3 p){n.putDouble(key+"x",p.x());n.putDouble(key+"y",p.y());n.putDouble(key+"z",p.z());}

}
