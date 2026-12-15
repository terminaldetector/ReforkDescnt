package com.terminaldetector.drmd.world.portal;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.portal.PortalTransform;
import com.terminaldetector.drmd.d6.D6PortalTransform;
import com.terminaldetector.drmd.diag.DiagTrace;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingPose;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingWorldMotion;
import com.terminaldetector.drmd.world.gravity.FootGravitySystem;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock;
import com.terminaldetector.drmd.world.subspace.SubspaceSystem;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Carries entities through a linked portal pair — the world-facing half of {@link PortalCrossing},
 * which owns the arithmetic and is tested on its own.
 *
 * <p>Shared by both linked block families rather than written twice. A charged mirror is a one-block
 * face and a portal panel is several blocks across, but nothing else about travelling through them
 * differs, so the span is a parameter and the rest is common. Copying it would have let the two drift.
 *
 * <p><b>Why this exists at all:</b> both blocks already stored their partner and did nothing with it.
 * The travel was performed by an Immersive Portals {@code Portal} entity spawned in
 * {@code ImmPtlMirrorBridge}, so with that mod absent a linked pair was decorative and said so. This
 * is that behaviour without the dependency.
 *
 * <p><b>Same dimension only, deliberately.</b> Auto-linking produces nothing else, and a
 * cross-dimension hop is a different call with its own failure modes — chunk loading at the far end,
 * the player's own dimension-change packet. A cross-dimension link carries nobody yet, exactly as
 * before.
 */
public final class PortalTravel {
	private PortalTravel() {}

	/**
	 * Ticks a traveller is ignored for after arriving.
	 *
	 * <p>Not a rate limit — a correctness guard. A teleport leaves {@code prevX/prevY/prevZ} back at the
	 * portal that was entered, so the very next tick presents a step reaching from one end of the link
	 * to the other. That segment can cross the far portal's plane on its own and throw the traveller
	 * straight back, forever. Ignoring them briefly makes the stale step harmless without depending on
	 * exactly how any one entity type refreshes its previous position.
	 */
	private static final long ARRIVAL_COOLDOWN_TICKS = 10;

	/** Traveller → world time they may travel again. Pruned as it grows; never swept on a schedule. */
	private static final Map<UUID, Long> RECENT_ARRIVALS = new HashMap<>();
    private record Face(BlockPos source,Direction facing,BlockPos partner,Direction partnerFacing,double span,long tick,double offset) {}
    /** Entity ticks precede block ticks. A trace can revalidate last tick's faces. */
    private static final Map<ServerWorld,Map<BlockPos,Face>> FACES=new WeakHashMap<>();
    private static final int MAX_PENDING=128,PENDING_TICKS=80;
    private static final double GATE_DEPTH=2,RETREAT_EPS=.05;
    private record Crossing(PortalTransform.Vec3 previous,PortalTransform.Vec3 end,PortalTransform.Vec3 hit,boolean leading) {}
    private record Pending(Face face,java.lang.ref.WeakReference<Entity> entity,Crossing crossing,PortalTransform.Vec3 heldAt,long until) {}
    private static final Map<ServerWorld,Map<UUID,Pending>> WAITING=new WeakHashMap<>();
    private static double offset(ServerWorld world,BlockPos pos) {
        var state=WorldAccess.of(world).readIfLoaded(pos).orElse(null);
        return state!=null && state.getBlock() instanceof PortalPanelBlock && state.get(PortalPanelBlock.CHANNEL)!=0
                ?PortalPanelBlock.PROJECTED_OFFSET:.5;
    }
    private static void rememberFace(ServerWorld world,BlockPos source,Direction facing,BlockPos partner,Direction partnerFacing,double span,long tick){
        var faces=FACES.computeIfAbsent(world,w->new HashMap<>());
        if(faces.size()>=4096){faces.values().removeIf(f->f.tick<tick);if(faces.size()>=4096&&!faces.containsKey(source))return;}
        faces.put(source.toImmutable(),new Face(source.toImmutable(),facing,partner.toImmutable(),partnerFacing,span,tick,offset(world,source)));
    }


    /** Final phase is installed after body contacts, loose drops, flight and boarding motors. */
    public static void register(){
        // Registered after body contacts, loose drops, flight and boarding motors.
        com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents.END_WORLD_TICK.register(PortalTravel::drain);
        com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents.UNLOAD.register((server,world)->{FACES.remove(world);COMPLETED.remove(world);WAITING.remove(world);});
    }
    /** A real ticking source may record crossings while its destination is still warming. */
    public static void noteSource(ServerWorld world,BlockPos source,Direction facing,BlockPos partner,double span){
        if(world.getServer().isOnThread()&&source!=null&&partner!=null&&facing!=null&&Double.isFinite(span)&&span>0&&span<=4)
            rememberFace(world,source,facing,partner,null,span,world.getServer().getTicks());
    }
    public static void cancelSource(ServerWorld world,BlockPos source){
        if(!world.getServer().isOnThread())return;
        var faces=FACES.get(world);if(faces!=null)faces.remove(source);
        var waiting=WAITING.get(world);if(waiting!=null)waiting.values().removeIf(p->p.face.source.equals(source));
    }
    public static void enqueue(ServerWorld world,BlockPos pos,Direction facing,BlockPos partner,Direction partnerFacing,double halfSpan){
        if(world.getServer().isOnThread())rememberFace(world,pos,facing,partner,partnerFacing,halfSpan,world.getServer().getTicks());
    }
    /** Direct synchronous API. Production block ticks enqueue and the final movement phase drains. */
    public static void carry(ServerWorld world,BlockPos pos,Direction facing,BlockPos partner,Direction partnerFacing,double halfSpan){
        if(!world.getServer().isOnThread())return;
        var face=new Face(pos.toImmutable(),facing,partner.toImmutable(),partnerFacing,halfSpan,world.getServer().getTicks(),offset(world,pos));
        rememberFace(world,pos,facing,partner,partnerFacing,halfSpan,face.tick);process(world,java.util.List.of(face),false);
    }
    private record Completed(java.lang.ref.WeakReference<net.minecraft.entity.ItemEntity> item,Vec3d start,Vec3d end,long tick) {}
    private static final Map<ServerWorld,Map<UUID,Completed>> COMPLETED=new WeakHashMap<>();
    /** Records one actual completed deferred move; it never moves an item during another solver. */
    public static boolean afterDeferredMove(ServerWorld world,net.minecraft.entity.ItemEntity item,Vec3d actualStart){
        if(!world.getServer().isOnThread()||item.isRemoved()||item.getWorld()!=world||item.hasVehicle()
            ||!Double.isFinite(actualStart.lengthSquared()))return false;
        var map=COMPLETED.computeIfAbsent(world,w->new java.util.LinkedHashMap<>());long tick=world.getServer().getTicks();
        if(!map.isEmpty()&&map.values().iterator().next().tick!=tick)map.clear();
        if(map.size()>=128&&!map.containsKey(item.getUuid()))return false;
        map.put(item.getUuid(),new Completed(new java.lang.ref.WeakReference<>(item),actualStart,item.getPos(),tick));return true;
    }

    /** A free-flight segment enters before it could hit the backing wall behind a gun portal. */
    public static boolean crossFreeFlight(ServerPlayerEntity pilot, PortalTransform.Vec3 movement, BoardingWorldMotion motion) {
        var world = pilot.getServerWorld();
        var observed = FACES.get(world);
        if (observed == null || observed.isEmpty() || pilot.hasVehicle() || pilot.hasPassengers()
            || BoardingPose.active(pilot) || FootGravitySystem.isActive(pilot)) return false;
        long tick = world.getServer().getTicks();
        if (onCooldown(pilot.getUuid(), tick)) return false;
        var start = toPure(pilot.getPos());
        var bounds = pilot.getBoundingBox();
        Face first = null;
        double earliest = Double.POSITIVE_INFINITY;
        for (var f : observed.values()) {
            if (f.tick != tick) continue;
            var normal = Vec3d.of(f.facing.getVector());
            var n = toPure(normal);
            var plane = plane(f);
            // With flush wall panels the hull touches the face before the pilot pivot.
            var leading = f.facing.getAxis().isHorizontal() ? PortalTransfer.leading(pilot,start,n) : null;
            var entry = PortalCrossing.flightEntry(leading==null?start:leading.after(), movement,
                    bounds.minY, bounds.maxY, plane, n, f.span);
            if (entry == null || entry.fraction() >= earliest) continue;
            var state = WorldAccess.of(world).readIfLoaded(f.source).orElse(null);
            if (state == null || !(state.getBlock() instanceof PortalPanelBlock) || state.get(PortalPanelBlock.CHANNEL) == 0) continue;
            var resolved = resolveFace(world, f);
            if (resolved == null || resolved.partnerFacing == null || !faceIsOpenTo(world, pilot, PortalTransfer.mc(plane), normal, entry.contact())) continue;
            first = resolved;
            earliest = entry.fraction();
        }
        if (first == null || !motion.permitsFlightTo(start, movement.scaled(earliest))) return false;
        var transform = transform(first);
        var remainder = transform.transformVelocity(movement.scaled(1 - earliest));
        var attempt = PortalTransfer.prepareFlight(world, pilot, transform, remainder, movement, first.span, tick, id -> onCooldown(id, tick));
        if (!commit(world, first, attempt)) return false;
        return true;
    }

    /** Point traces resolve collisions inside the entity tick, before the final world sweep.
     * Only consume a trace when a nearer real opening admits it, or holds it at a cold exit. */
    public static boolean crossTrace(Entity actor, HitResult closest) {
        if (!(actor.getWorld() instanceof ServerWorld world) || !world.getServer().isOnThread()
                || !isTrace(actor) || actor.isRemoved() || actor.hasVehicle() || actor.hasPassengers()) return false;
        long tick = world.getServer().getTicks();
        if (onCooldown(actor.getUuid(), tick)) return false;
        var waiting = WAITING.get(world);
        var pending = waiting == null ? null : waiting.get(actor.getUuid());
        if (pending != null && pending.entity.get() == actor && stillAtGate(world, pending, tick)) return true;
        var observed = FACES.get(world);
        if (observed == null || observed.isEmpty()) return false;
        var start = toPure(actor.getPos());
        var move = toPure(actor.getVelocity());
        if (!Double.isFinite(move.lengthSquared()) || move.lengthSquared() < 1e-14) return false;
        var end = start.plus(move);
        double limit = closest == null || closest.getType() == HitResult.Type.MISS
                ? move.lengthSquared() : actor.getPos().squaredDistanceTo(closest.getPos());
        Face first = null;
        double fraction = Double.POSITIVE_INFINITY;
        for (var face : observed.values()) {
            if (face.tick < tick-1 || face.tick > tick) continue;
            var normal = Vec3d.of(face.facing.getVector());
            var n = toPure(normal);
            var point = plane(face);
            if (!PortalCrossing.crossedInward(start,end,point,n)) continue;
            double t = PortalCrossing.crossingFraction(start,end,point,n);
            if (t < 0 || t >= fraction || t*t*move.lengthSquared() > limit+1e-9) continue;
            var hit = start.plus(move.scaled(t));
            if (!PortalCrossing.withinFace(hit,point,n,face.span)
                    || !faceIsOpenTo(world,actor,PortalTransfer.mc(point),normal,hit)) continue;
            var resolved = resolveFace(world,new Face(face.source,face.facing,face.partner,null,face.span,tick,face.offset));
            if (resolved == null) continue;
            first = resolved;
            fraction = t;
        }
        if (first == null) return false;
        var toGate = move.scaled(fraction);
        var contact = start.plus(toGate);
        if (!com.terminaldetector.drmd.world.edit.WorldEditSafety.loadedSegment(world,actor.getPos(),PortalTransfer.mc(contact)))
            return false;
        PortalExitInterest.transit(world,first.source,first.partner,first.span);
        if (first.partnerFacing != null) {
            var transform = transform(first);
            var residual = transform.transformVelocity(move.minus(toGate));
            boolean strict = first.offset == PortalPanelBlock.PROJECTED_OFFSET;
            var plan = PortalTransfer.prepareTrace(world,actor,transform,residual,move,first.span,strict,tick,id->onCooldown(id,tick));
            if (plan.accepted() == null && residual.lengthSquared() > 1e-12) {
                // The next native trace owns any obstacle beyond the opening.
                plan = PortalTransfer.prepareTrace(world,actor,transform,toPure(Vec3d.ZERO),toGate,first.span,strict,tick,id->onCooldown(id,tick));
            }
            if (commit(world,first,plan)) return true;
            if (PortalDestinationCollision.available(world,new Box(first.partner).expand(first.span+2))) return false;
        }
        if (waiting != null && (waiting.size() >= MAX_PENDING || waiting.containsKey(actor.getUuid()))) return false;
        actor.setPosition(PortalTransfer.mc(contact));
        rememberCrossing(world,actor,first,new Crossing(start,contact,contact,false));
        return true;
    }

    private static boolean isTrace(Entity actor) {
        return actor instanceof net.minecraft.entity.projectile.ProjectileEntity
                || actor instanceof com.terminaldetector.drmd.entity.ProjectileEntity;
    }

    public static void drain(ServerWorld world){
        if(!world.getServer().isOnThread())return;long tick=world.getServer().getTicks();
        var observed=FACES.get(world);var offered=new java.util.LinkedHashMap<BlockPos,Face>();
        if(observed!=null)for(var face:java.util.List.copyOf(observed.values()))if(face.tick==tick)offered.put(face.source,face);
        var waiting=WAITING.get(world);
        if(waiting!=null){waiting.values().removeIf(p->!stillAtGate(world,p,tick));
            for(var p:waiting.values())offered.putIfAbsent(p.face.source,new Face(p.face.source,p.face.facing,p.face.partner,null,p.face.span,tick,p.face.offset));}
        var usable=new java.util.ArrayList<Face>();
        for(var face:offered.values()){
            var resolved=resolveFace(world,face);
            if(resolved==null)cancelSource(world,face.source);else usable.add(resolved);
        }
        usable.sort(java.util.Comparator.comparingInt((Face f)->f.source.getX()).thenComparingInt(f->f.source.getY()).thenComparingInt(f->f.source.getZ()));process(world,usable,true);
        if(observed!=null)observed.values().removeIf(f->f.tick!=tick);
        COMPLETED.remove(world);
        if(waiting!=null&&waiting.isEmpty())WAITING.remove(world);
    }
    private static java.util.LinkedHashSet<Entity> candidates(ServerWorld world,Box reach,long tick){
        var result=new java.util.LinkedHashSet<Entity>();
        for(var e:world.getEntitiesByClass(Entity.class,reach,e->e.isAlive()&&!e.isSpectator()))result.add(e.getRootVehicle());
        result.addAll(com.terminaldetector.drmd.world.contraption.BodySpatialIndex.query(world,reach));
        for(var p:com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem.players(world)){
            if(p.isSpectator()||!p.isAlive())continue;
            var start=p instanceof com.terminaldetector.drmd.world.portal.gun.PortalMotionAccess m?m.drmd$portalMovementStart(tick):null;
            if(reach.intersects(p.getBoundingBox()) || start!=null && reach.intersects(p.getBoundingBox().stretch(start.subtract(p.getPos()))))
                result.add(p.getRootVehicle());
        }
        var completed=COMPLETED.get(world);if(completed!=null)for(var c:completed.values()){
            var item=c.item.get();if(item!=null&&c.tick==tick&&item.getWorld()==world&&item.isAlive()
                    && reach.intersects(item.getBoundingBox().stretch(c.start.subtract(c.end))))result.add(item);
        }
        var waiting=WAITING.get(world);if(waiting!=null)for(var pending:waiting.values())if(reach.contains(Vec3d.ofCenter(pending.face.source))){
            var entity=pending.entity.get();if(entity!=null)result.add(entity);
        }
        return result;
    }
    private static BlockPos cell(Face face){
        return new BlockPos(face.source.getX()>>5,face.source.getY()>>5,face.source.getZ()>>5);
    }
    private static void process(ServerWorld world,java.util.List<Face> faces,boolean pendingAllowed){
        if(faces.isEmpty())return;
        var processed=new java.util.HashSet<UUID>();var refused=new java.util.HashMap<BlockPos,java.util.Set<UUID>>();
        // One spatial query per 32³ cell, shared by both phases and all adjacent tiles.
        var regions=new HashMap<BlockPos,Box>();
        for(var face:faces)regions.merge(cell(face),new Box(face.source).expand(face.span+33),Box::union);
        var roots=new HashMap<BlockPos,java.util.LinkedHashSet<Entity>>();
        regions.forEach((key,reach)->roots.put(key,candidates(world,reach,world.getServer().getTicks())));
        // All coherent physical/riding groups go first across ALL faces, then independent actors.
        for(int phase=0;phase<2;phase++)for(var face:faces){
            boolean gun=face.offset==PortalPanelBlock.PROJECTED_OFFSET;
            for(var entity:roots.get(cell(face))){
                if(!entity.isAlive()||entity.getWorld()!=world)continue;
                boolean group=entity instanceof com.terminaldetector.drmd.world.contraption.BlockBodyEntity||entity.hasPassengers();
                if((phase==0)!=group||entity.hasVehicle()||processed.contains(entity.getUuid())||refused.getOrDefault(face.source,java.util.Set.of()).contains(entity.getUuid())||onCooldown(entity.getUuid(),face.tick))continue;
                var previous=new PortalTransform.Vec3(entity.prevX,entity.prevY,entity.prevZ);boolean solverComplete=false,genuine=false;
                if(entity instanceof com.terminaldetector.drmd.world.contraption.BlockBodyEntity body&&!body.boardingMotionPaused()){
                    var motion=body.boardingMotion();var localPivot=body.rotation().inverse().rotate(toPure(body.getPos()).minus(body.massPosition()));
                    previous=motion.position(0).plus(motion.rotation(0).rotate(localPivot));genuine=true;
                }
                if(entity instanceof com.terminaldetector.drmd.world.portal.gun.PortalMotionAccess motion){var start=motion.drmd$portalMovementStart(face.tick);if(start!=null){previous=toPure(start);genuine=true;}}
                var completed=COMPLETED.get(world);var actual=completed==null?null:completed.get(entity.getUuid());
                if(actual!=null&&actual.tick==face.tick){if(actual.item.get()!=entity||!entity.getPos().equals(actual.end))continue;previous=toPure(actual.start);solverComplete=true;genuine=true;}
                if(pendingAllowed&&entity.age==0&&!genuine)continue;
                var result=attempt(world,entity,previous,face,gun,solverComplete,pendingAllowed);
                if(result!=null){
                    if(onCooldown(entity.getUuid(),face.tick))for(var member:result.members())processed.add(member.getUuid());
                    else{var blocked=refused.computeIfAbsent(face.source,k->new java.util.HashSet<>());for(var member:result.members())blocked.add(member.getUuid());}
                }
            }
        }
    }
    /** Null means stale/dead source; null target-facing means a genuine unresolved native exit. */
    private static Face resolveFace(ServerWorld world,Face f){
        var access=com.terminaldetector.drmd.world.access.WorldAccess.of(world);var a=access.readIfLoaded(f.source);if(a.isEmpty())return null;
        boolean panel=a.get().getBlock() instanceof com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock;
        boolean mirror=a.get().getBlock() instanceof com.terminaldetector.drmd.world.portal.mirror.ChargedMirrorBlock;
        if(panel){
            if(offset(world,f.source)!=f.offset)return null;
            if(!a.get().get(com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock.LINKED)||a.get().get(com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock.FACING)!=f.facing
                ||!(world.getBlockEntity(f.source) instanceof com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlockEntity source)||!source.isLinked()||!f.partner.equals(source.getLinkPartnerPos())
                ||source.getLinkPartnerDim()!=null&&!source.getLinkPartnerDim().equals(world.getRegistryKey()))return null;
            if(source.projectorOwner()!=null) {
                var pair=com.terminaldetector.drmd.world.portal.gun.PortalGunState.get(world).pair(source.projectorOwner());
                if(!f.source.equals(pair.at(source.projectorSlot())) || !f.partner.equals(pair.at(3-source.projectorSlot())))return null;
            }
        }else if(mirror){
            if(!a.get().get(com.terminaldetector.drmd.world.portal.mirror.ChargedMirrorBlock.LINKED)||a.get().get(com.terminaldetector.drmd.world.portal.mirror.ChargedMirrorBlock.FACING)!=f.facing
                ||!(world.getBlockEntity(f.source) instanceof com.terminaldetector.drmd.world.portal.mirror.ChargedMirrorBlockEntity source)||!source.isLinked()||!f.partner.equals(source.getLinkPartnerPos())
                ||source.getLinkPartnerDim()!=null&&!source.getLinkPartnerDim().equals(world.getRegistryKey()))return null;
        }else return null;
        var b=access.readIfLoaded(f.partner);if(b.isEmpty())return new Face(f.source,f.facing,f.partner,null,f.span,f.tick,f.offset);
        if(panel&&b.get().getBlock() instanceof com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock
            &&b.get().get(com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock.LINKED)
            &&world.getBlockEntity(f.partner) instanceof com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlockEntity target
            &&(f.offset==.5 ? target.projectorOwner()==null :
                world.getBlockEntity(f.source) instanceof com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlockEntity from
                && from.projectorOwner()!=null && target.ownedBy(from.projectorOwner(),3-from.projectorSlot()))
            &&target.isLinked()&&f.source.equals(target.getLinkPartnerPos())&&(target.getLinkPartnerDim()==null||target.getLinkPartnerDim().equals(world.getRegistryKey())))
            return new Face(f.source,f.facing,f.partner,b.get().get(com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock.FACING),f.span,f.tick,f.offset);
        if(mirror&&b.get().getBlock() instanceof com.terminaldetector.drmd.world.portal.mirror.ChargedMirrorBlock
            &&b.get().get(com.terminaldetector.drmd.world.portal.mirror.ChargedMirrorBlock.LINKED)
            &&world.getBlockEntity(f.partner) instanceof com.terminaldetector.drmd.world.portal.mirror.ChargedMirrorBlockEntity target
            &&target.isLinked()&&f.source.equals(target.getLinkPartnerPos())&&(target.getLinkPartnerDim()==null||target.getLinkPartnerDim().equals(world.getRegistryKey())))
            return new Face(f.source,f.facing,f.partner,b.get().get(com.terminaldetector.drmd.world.portal.mirror.ChargedMirrorBlock.FACING),f.span,f.tick,f.offset);
        return null;
    }
    private static boolean sameLink(Face a,Face b){return a.source.equals(b.source)&&a.facing==b.facing&&a.partner.equals(b.partner)&&a.span==b.span&&a.offset==b.offset;}
    static boolean matchingTile(ServerWorld world, BlockPos source, Direction normal, BlockPos partner, Direction target) {
        var access = WorldAccess.of(world);
        var a = access.readIfLoaded(source).orElse(null);
        var b = access.readIfLoaded(partner).orElse(null);
        if (a == null || b == null || !(a.getBlock() instanceof com.terminaldetector.drmd.world.portal.mirror.PortalTileBlock)
                || !(b.getBlock() instanceof com.terminaldetector.drmd.world.portal.mirror.PortalTileBlock)) return false;
        var link = resolveFace(world, new Face(source, normal, partner, null, .5, world.getServer().getTicks(), .5));
        return link != null && link.partnerFacing == target;
    }
    private static PortalTransform.Vec3 plane(Face f){return toPure(Vec3d.ofCenter(f.source).add(Vec3d.of(f.facing.getVector()).multiply(f.offset)));}
    private static D6PortalTransform transform(Face face){
        var normal=toPure(Vec3d.of(face.partnerFacing.getVector()));
        var destination=toPure(Vec3d.ofCenter(face.partner)).plus(normal.scaled(face.offset));
        return D6PortalTransform.of(plane(face),toPure(Vec3d.of(face.facing.getVector())),destination,normal);
    }
    private static boolean stillAtGate(ServerWorld world,Pending pending,long tick){
        var entity=pending.entity.get();if(entity==null||entity.isRemoved()||!entity.isAlive()||entity.isSpectator()||entity.getWorld()!=world||entity.getRootVehicle()!=entity||tick>=pending.until||tick<pending.face.tick)return false;
        var current=toPure(entity.getPos());if(current.minus(pending.heldAt).lengthSquared()>GATE_DEPTH*GATE_DEPTH)return false;
        var n=toPure(Vec3d.of(pending.face.facing.getVector()));var reference=pending.crossing.leading?PortalTransfer.leading(entity,current,n):null;
        var point=pending.crossing.leading?(reference==null?null:reference.after()):current;if(point==null)return false;
        double depth=point.minus(plane(pending.face)).dot(n);
        return depth<=RETREAT_EPS && depth>=-GATE_DEPTH && PortalCrossing.withinFace(
                apertureSample(world,entity,pending.face,point,n),plane(pending.face),n,pending.face.span+.125);
    }
    private static void rememberCrossing(ServerWorld world,Entity entity,Face face,Crossing crossing){
        var pending=new Pending(face,new java.lang.ref.WeakReference<>(entity),crossing,toPure(entity.getPos()),face.tick+PENDING_TICKS);
        if(!stillAtGate(world,pending,face.tick))return;
        var waiting=WAITING.computeIfAbsent(world,w->new java.util.LinkedHashMap<>());
        if(waiting.size()<MAX_PENDING||waiting.containsKey(entity.getUuid()))waiting.putIfAbsent(entity.getUuid(),pending);
    }
    private static boolean uprightWallEntry(ServerPlayerEntity player, Face face) {
        return face.facing.getAxis().isHorizontal() && !player.hasPassengers()
            && !BoardingPose.active(player) && !FootGravitySystem.isActive(player);
    }
    private static PortalTransform.Vec3 apertureSample(ServerWorld world, Entity entity, Face face,
                                                       PortalTransform.Vec3 hit, PortalTransform.Vec3 normal) {
        if (!(entity instanceof ServerPlayerEntity pilot) || face.span != PortalPanelBlock.HALF_SPAN
                || pilot.hasVehicle() || !uprightWallEntry(pilot,face) || !DescentPlayerData.get(pilot).isEnabled()
                || !SubspaceSystem.isOpenGate(world,face.source,face.partner)) return hit;
        var state = WorldAccess.of(world).readIfLoaded(face.source).orElse(null);
        if (state == null || !(state.getBlock() instanceof PortalPanelBlock)
                || state.get(PortalPanelBlock.CHANNEL) != 0) return hit;
        return PortalCrossing.apertureCentre(hit,normal,toPure(pilot.getPos()),toPure(pilot.getBoundingBox().getCenter()));
    }

    private static Crossing crossing(ServerWorld world,Entity entity,PortalTransform.Vec3 previous,Face f,boolean gun){
        var normal=Vec3d.of(f.facing.getVector());var plane=plane(f);var face=PortalTransfer.mc(plane);var n=toPure(normal);var current=toPure(entity.getPos());
        // A crossing uses the pivot's in-plane coordinates. Discard unrelated tiles
        // before computing the support point for every part of an articulated hull.
        if(f.span==.5 && (!overlaps(previous.x(),current.x(),plane.x(),normal.x,f.span)
                ||!overlaps(previous.y(),current.y(),plane.y(),normal.y,f.span)
                ||!overlaps(previous.z(),current.z(),plane.z(),normal.z,f.span)))return null;
        // The backing stops the hull before the camera can reach a flush panel.
        var leading=PortalTransfer.leading(entity,previous,n);
        if(leading==null)return null;
        PortalTransform.Vec3 hit;boolean edge;
        if(!isTrace(entity)&&PortalCrossing.crossedInward(leading.before(),leading.after(),plane,n)){hit=PortalCrossing.crossingPoint(leading.before(),leading.after(),plane,n);edge=true;}
        else if(PortalCrossing.crossedInward(previous,current,plane,n)){hit=PortalCrossing.crossingPoint(previous,current,plane,n);edge=false;}else return null;
        if (hit == null) return null;
        // A pilot can drift feet-first below a gate while the suit centre is still inside.
        // Keep the physical hit for residual motion to avoid a vertical kick on exit.
        var sample = gun ? hit : apertureSample(world,entity,f,hit,n);
        return PortalCrossing.withinFace(sample,plane,n,f.span) && faceIsOpenTo(world,entity,face,normal,sample)
                ? new Crossing(previous,current,hit,edge) : null;
    }
    private static boolean overlaps(double a,double b,double centre,double normal,double span) {
        return normal!=0 || Math.max(a,b)>=centre-span && Math.min(a,b)<=centre+span;
    }
    private static PortalTransfer.Attempt attempt(ServerWorld world,Entity entity,PortalTransform.Vec3 previous,Face f,boolean gun,boolean solverComplete,boolean pendingAllowed){
        long now=world.getServer().getTicks();if(onCooldown(entity.getUuid(),now))return null;
        var waiting=WAITING.get(world);var stored=waiting==null?null:waiting.get(entity.getUuid());
        var pending=stored!=null&&stored.entity.get()==entity&&sameLink(stored.face,f)?stored:null;
        if(pending!=null&&!stillAtGate(world,pending,now)){waiting.remove(entity.getUuid());pending=null;}
        if(pending==null&&!entity.hasPassengers()&&!(entity instanceof com.terminaldetector.drmd.world.contraption.BlockBodyEntity)
                && previous.equals(toPure(entity.getPos())))return null;
        var step=pending==null?crossing(world,entity,previous,f,gun):pending.crossing;if(step==null)return null;
        if(pendingAllowed)PortalExitInterest.transit(world,f.source,f.partner,f.span);
        if(f.partnerFacing==null){
            var group=PortalTransfer.gather(world,entity,id->onCooldown(id,now));
            if(pendingAllowed&&pending==null&&group.complete())rememberCrossing(world,entity,f,step);
            return new PortalTransfer.Attempt(group.members(),null);
        }
        var n=toPure(Vec3d.of(f.facing.getVector()));var current=toPure(entity.getPos());
        var edge=step.leading?PortalTransfer.leading(entity,current,n):null;if(step.leading&&edge==null)return null;
        var reference=step.leading?edge.after():current;
        var transform=transform(f);
        var residual=transform.transformVelocity(reference.minus(step.hit));
        var attempt=pending==null?PortalTransfer.prepare(world,entity,transform,residual,step.hit,f.span,gun,now,id->onCooldown(id,now),solverComplete)
            :PortalTransfer.prepareCurrent(world,entity,transform,residual,step.hit,f.span,gun,now,id->onCooldown(id,now));
        if(!commit(world,f,attempt)){
            if(pendingAllowed&&!PortalDestinationCollision.available(world,new Box(f.partner).expand(f.span+2))){if(pending==null)rememberCrossing(world,entity,f,step);}
            else if(waiting!=null)waiting.remove(entity.getUuid());
            DiagTrace.count("portal.blockedGroup");return attempt;
        }
        return attempt;
    }

    private static boolean commit(ServerWorld world, Face face, PortalTransfer.Attempt attempt) {
        if(attempt.accepted()==null)return false;
        var passage=SubspaceSystem.passage(world,face.source,face.partner,attempt.members());
        if(passage==null || !attempt.accepted().apply())return false;
        var waiting = WAITING.get(world);
        for (var member : attempt.members()) {
            markArrived(member.getUuid(), face.tick);
            // Drops and animals have no player tracking ticket of their own. Give the
            // destination a short vanilla teleport ticket only after physical admission.
            if (member instanceof ItemEntity || member instanceof MobEntity || isTrace(member))
                world.getChunkManager().addTicket(net.minecraft.server.world.ChunkTicketType.POST_TELEPORT,
                        member.getChunkPos(), 2, member.getId());
            if (waiting != null) waiting.remove(member.getUuid());
        }
        DiagTrace.record("portal","carried group of "+attempt.members().size()+" through "+face.source+" to "+face.partner);
        DiagTrace.count("portal.carried");
        passage.run();
        return true;
    }
    public static boolean exitIsClear(ServerWorld world,Entity traveller,Vec3d destination) {
        if(!Double.isFinite(destination.lengthSquared()))return false;
        Box body=traveller.getBoundingBox().offset(destination.subtract(traveller.getPos()));
        if(body.minY<world.getBottomY() || body.maxY>world.getTopY())return false;
        var min=BlockPos.ofFloored(body.minX,body.minY,body.minZ);
        var max=BlockPos.ofFloored(body.maxX-1e-7,body.maxY-1e-7,body.maxZ-1e-7);
        if(!world.getWorldBorder().contains(min) || !world.getWorldBorder().contains(max))return false;
        int x0=(min.getX()-1)>>4,x1=(max.getX()+1)>>4,z0=(min.getZ()-1)>>4,z1=(max.getZ()+1)>>4;
        int y0=(min.getY()-1)>>4,y1=(max.getY()+1)>>4;
        if((long)(x1-x0+1)*(z1-z0+1)*(y1-y0+1)>64)return false;
        var access=com.terminaldetector.drmd.world.access.WorldAccess.of(world);
        for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++)for(int z=z0;z<=z1;z++)
            if(!access.isVolumeAvailable(new com.terminaldetector.drmd.d6.D6ChunkPos(x,y,z)))return false;
        return world.isSpaceEmpty(traveller,body);
    }

	/**
	 * Whether the crossing point is on the open part of the portal plane, rather than through the wall
	 * beside it.
	 *
	 * <p><b>The gap this closes.</b> {@link PortalCrossing#withinFace} measures the <em>nominal</em>
	 * span — how far from the anchor a crossing may land — and nothing measured whether the plane is
	 * actually open that far. For a charged mirror the span is three quarters of a block, so the
	 * question never arose. For a portal panel it is two either side, a five-block plane of which one
	 * block is the panel and the other twenty-four are whatever happens to be there. Mounted on a wall,
	 * that plane continues straight through it, and anyone in the next room crossing it at the same
	 * depth was carried — through solid rock, from a portal they could not see.
	 *
	 * <p>One ray from the anchor's face to the crossing point settles it: if the plane is walled off
	 * between the two, they are not on the same face.
	 *
	 * <p>Both ends are nudged a little along the normal, onto the side the traveller came from. A ray
	 * running exactly along a block face grazes it unpredictably, and the approach side is by
	 * definition open — the traveller was standing in it.
	 *
	 * <p>Costs nothing in the common case: a crossing within a block of the anchor is on the anchor's
	 * own face by construction, which covers every mirror and the middle of every panel, and returns
	 * before any ray is cast.
	 */
	private static boolean faceIsOpenTo(ServerWorld world, Entity traveller, Vec3d faceCentre,
			Vec3d normal, PortalTransform.Vec3 hit) {
		Vec3d hitPoint = new Vec3d(hit.x(), hit.y(), hit.z());
		if (faceCentre.squaredDistanceTo(hitPoint) <= 1.0) return true;

		Vec3d offset = normal.multiply(APPROACH_NUDGE);
        if(!com.terminaldetector.drmd.world.edit.WorldEditSafety.loadedSegment(world,faceCentre.add(offset),hitPoint.add(offset)))return false;
		BlockHitResult blocked = world.raycast(new RaycastContext(
				faceCentre.add(offset), hitPoint.add(offset),
				RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, traveller));
		return blocked.getType() == HitResult.Type.MISS;
	}

	/** How far off the plane the reachability ray runs, in blocks — enough not to graze the face. */
	private static final double APPROACH_NUDGE = 0.05;

	private static boolean onCooldown(UUID id, long now) {
		Long until = RECENT_ARRIVALS.get(id);
        return until != null && now < until;
	}

	private static void markArrived(UUID id, long now) {
		// Bounded without a scheduled sweep: entries only ever expire, so clearing the stale ones
		// whenever the map grows keeps it the size of "travellers in flight" rather than of everyone
		// who has ever used a portal on this server.
		if (RECENT_ARRIVALS.size() > 64) {
			RECENT_ARRIVALS.entrySet().removeIf(e -> now >= e.getValue());
		}
		RECENT_ARRIVALS.put(id, now + ARRIVAL_COOLDOWN_TICKS);
	}

	public static void clear() { RECENT_ARRIVALS.clear();COMPLETED.clear();FACES.clear();WAITING.clear(); }

	private static Vec3d fromPure(PortalTransform.Vec3 v) { return new Vec3d(v.x(), v.y(), v.z()); }

	private static PortalTransform.Vec3 toPure(Vec3d v) {
		return new PortalTransform.Vec3(v.x, v.y, v.z);
	}
}
