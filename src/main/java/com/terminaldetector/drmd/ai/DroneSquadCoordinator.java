package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.entity.DroneEntity;
import com.terminaldetector.drmd.entity.mob.ShapesInfantryEntity;
import com.terminaldetector.drmd.entity.mob.ScannerEntity;
import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.util.TypeFilter;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.*;
import java.util.*;

/** Own-LOS radio observations. Receivers get remembered coordinates, never a live enemy route. */
public final class DroneSquadCoordinator {
    public static final int MAX_ALLIES=32,MAX_CANDIDATES=96;
    private static final Map<ServerWorld,Frame> FRAMES=Collections.synchronizedMap(new WeakHashMap<>());
    private static final class Frame {
        final SquadFlightRoutes routes=new SquadFlightRoutes();
        final DroneSquadMailbox mailbox=new DroneSquadMailbox();
        final HeavyAttackCadence heavyAttacks = new HeavyAttackCadence();
        int maxAllies,maxCandidates;
        long publications,deliveries;
    }
    public record Stats(int mailboxes,int maxAllies,int maxCandidates,int cleanupExamined,long cleanupTick,long publications,long deliveries,long evictions){}
    private DroneSquadCoordinator(){}
    public static void clear(){FRAMES.clear();}
    static SquadFlightRoutes routes(ServerWorld world){return FRAMES.computeIfAbsent(world,w->new Frame()).routes;}
    static boolean validLeader(ServerWorld world,DroneEntity follower,SquadFlightRoutes.Request request) {
        return world.getEntity(request.pilot()) instanceof DroneEntity lead && lead.portalFrameRevision()==request.frame()
                && !lead.isAiDisabled() && lead.canOperate() && allies(follower,lead) && follower.squaredDistanceTo(lead)<=32*32;
    }
    /** Reuse current game allegiance rules; class membership alone is not an alliance declaration. */
    static boolean allies(DroneEntity first,DroneEntity second){return allies((LivingEntity)first,second);}
    private static boolean allies(LivingEntity first,LivingEntity second){
        return first!=second&&first.isAlive()&&!first.isRemoved()&&second.isAlive()&&!second.isRemoved()
            &&first.getWorld()==second.getWorld()&&HostileEnvironment.isAlly(first)&&HostileEnvironment.isAlly(second)
            &&!HostileEnvironment.isHostileTarget(first,second)&&!HostileEnvironment.isHostileTarget(second,first);
    }
    private static boolean enemy(MobEntity receiver,LivingEntity target){
        return hostileContact(receiver,target) && receiver.canTarget(target);
    }
    /** An explicit local assignment can include an invulnerable training dummy.
     * Publishing it still requires the stronger vanilla target check above. */
    public static boolean hostileContact(MobEntity observer,LivingEntity target) {
        return target!=null && !target.isRemoved() && target.getWorld()==observer.getWorld()
                && HostileEnvironment.isHostileTarget(observer,target) && !observer.isTeammate(target);
    }
    /** Only autonomous attacks participate. Siege orders and explicit actor actions keep their
     * own admission. The real actor still decides whether this attempt produced a projectile. */
    static boolean attack(DroneEntity drone, LivingEntity target) {
        if (drone.weaponRole().weaponSplash <= 0) return drone.tryFireAt(target);
        return heavyAttack(drone, target, () -> drone.tryFireAt(target));
    }

    static boolean attack(ShapesInfantryEntity infantry, LivingEntity target) {
        if (infantry.infantryRole().weaponSplash <= 0) return infantry.tryFireAt(target);
        return heavyAttack(infantry, target, () -> infantry.tryFireAt(target));
    }

    private static boolean heavyAttack(MobEntity actor, LivingEntity target, java.util.function.BooleanSupplier emit) {
        if (!(actor.getWorld() instanceof ServerWorld world) || !world.getServer().isOnThread()
                || actor.isAiDisabled() || !actor.isAlive() || actor.isRemoved() || !enemy(actor, target)) return false;
        return FRAMES.computeIfAbsent(world, ignored -> new Frame()).heavyAttacks
                .attempt(target.getUuid(), world.getTime(), emit);
    }

    public static void tick(DroneEntity scout){
        if(!(scout.getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread())return;
        long now=world.getTime();var frame=FRAMES.computeIfAbsent(world,w->new Frame());frame.mailbox.cleanup(now);
        if(!scout.isAlive()||scout.isRemoved()||scout.isAiDisabled()||Math.floorMod(scout.age,DroneSquadMailbox.CADENCE)!=Math.floorMod(scout.getUuid().hashCode(),DroneSquadMailbox.CADENCE))return;
        var target=scout.getTarget();if(!enemy(scout,target))return;
        // Only this observing scout reads current target geometry, after it acquired
        // its own target. Receivers below validate UUID state without reading its XYZ.
        var point=target.getEyePos();
        double range=Math.min(128,scout.getAttributeValue(EntityAttributes.GENERIC_FOLLOW_RANGE));
        if(sight(scout,world,target,point,range)!=Sight.VISIBLE)return;
        var nearby=DroneSwarmAi.coordinationNeighbours(scout);
        frame.maxAllies=Math.max(frame.maxAllies,nearby.ids().size());frame.maxCandidates=Math.max(frame.maxCandidates,nearby.examinedCandidates());frame.publications++;
        for(var id:nearby.ids()){
            var entity=world.getEntity(id);
            if(!(entity instanceof DroneEntity receiver)||!allies(scout,receiver)||!enemy(receiver,target))continue;
            if(frame.mailbox.offer(id,scout.getUuid(),target.getUuid(),point.x,point.y,point.z,now))frame.deliveries++;
        }
    }
    public static void tick(ScannerEntity scout,ScannerContact contact){broadcastNearby(scout,contact);}
    public static void tick(ShapesInfantryEntity scout){broadcastNearby(scout,null);}
    /** A scanner reports only its own current visual contact. Last fixes never get broadcast again. */
    private static void broadcastNearby(MobEntity scout,ScannerContact contact){
        if(!(scout.getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread())return;
        long now=world.getTime();var frame=FRAMES.computeIfAbsent(world,w->new Frame());frame.mailbox.cleanup(now);
        if(!scout.isAlive()||scout.isRemoved()||scout.isAiDisabled()
            ||Math.floorMod(scout.age,DroneSquadMailbox.CADENCE)!=Math.floorMod(scout.getUuid().hashCode(),DroneSquadMailbox.CADENCE))return;
        var target=scout.getTarget();if(!enemy(scout,target))return;
        double range=Math.min(128,scout.getAttributeValue(EntityAttributes.GENERIC_FOLLOW_RANGE));
        // Scanner already performed its terrain, hull and smoke checks in the movement goal.
        var point=contact==null ? target.getEyePos() : contact.sighting(target.getUuid(),now);
        if(point==null || (contact==null && sight(scout,world,target,point,range)!=Sight.VISIBLE))return;
        var candidates=new ArrayList<LivingEntity>();
        world.collectEntitiesByType(TypeFilter.instanceOf(LivingEntity.class),scout.getBoundingBox().expand(Math.min(32,range)),
            actor->actor!=scout&&actor.isAlive()&&!actor.isRemoved(),candidates,MAX_CANDIDATES);
        int admitted=0;frame.maxCandidates=Math.max(frame.maxCandidates,candidates.size());frame.publications++;
        for(var actor:candidates){
            if(!(actor instanceof DroneEntity||actor instanceof ShapesInfantryEntity)||!(actor instanceof MobEntity receiver)
                ||!allies(scout,receiver)||!enemy(receiver,target))continue;
            if(admitted++>=MAX_ALLIES)break;
            if(frame.mailbox.offer(receiver.getUuid(),scout.getUuid(),target.getUuid(),point.x,point.y,point.z,now)) {
                frame.deliveries++;
                if(contact!=null)contact.delivered(now);
            }
        }
        frame.maxAllies=Math.max(frame.maxAllies,Math.min(admitted,MAX_ALLIES));
    }
    private enum Sight { VISIBLE, COVERED, UNKNOWN }

    private static Sight sight(MobEntity scout, ServerWorld world, LivingEntity target, Vec3d point, double range) {
        var eye = scout.getEyePos();
        double distance = point.squaredDistanceTo(eye);
        if (!Double.isFinite(distance) || !Double.isFinite(range) || range <= 0 || distance > range * range
                || SmokeSystem.obscures(world,eye,point)) return Sight.UNKNOWN;
        return FlightRouteSpace.clearSight(scout,eye,point,range) && scout.canSee(target)
                ? Sight.VISIBLE : Sight.COVERED;
    }

    public static boolean track(ScannerEntity scanner, LivingEntity target, ScannerContact contact) {
        if (!(scanner.getWorld() instanceof ServerWorld world) || !world.getServer().isOnThread()
                || !hostileContact(scanner,target)) return false;
        var point = target.getEyePos();
        double range = Math.min(128,scanner.getAttributeValue(EntityAttributes.GENERIC_FOLLOW_RANGE));
        var result = sight(scanner,world,target,point,range);
        if (result == Sight.VISIBLE) {
            contact.observe(target.getUuid(),point,world.getTime());
            return true;
        }
        // Vanilla targeting ignores smoke. Do not leak a first fix through it.
        contact.assign(target.getUuid(),result == Sight.COVERED ? point : null,world.getTime());
        return false;
    }

    /** No enemy position, box, velocity, block position or aim reads in this validation path. */
    public static boolean valid(DroneEntity receiver,DroneSquadMailbox.Message message){return valid((MobEntity)receiver,message);}
    public static boolean valid(MobEntity receiver,DroneSquadMailbox.Message message){
        if(!(receiver instanceof DroneEntity||receiver instanceof ShapesInfantryEntity))return false;
        if(!(receiver.getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()||!receiver.isAlive()||receiver.isRemoved())return false;
        long now=world.getTime();if(now<message.observedAt()||now>=message.expiresAt()
            ||receiver instanceof DroneEntity drone&&message.observedAt()<=drone.portalHintFloor())return false;
        var source=world.getEntity(message.scout());var target=world.getEntity(message.target());
        return source instanceof LivingEntity scout&&(scout instanceof DroneEntity||scout instanceof ShapesInfantryEntity||scout instanceof ScannerEntity)
            &&allies(receiver,scout)&&target instanceof LivingEntity living&&enemy(receiver,living);
    }
    public static Optional<DroneSquadMailbox.Message> message(DroneEntity receiver){return message((MobEntity)receiver);}
    public static Optional<DroneSquadMailbox.Message> message(MobEntity receiver){
        if(!(receiver.getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread())return Optional.empty();
        var frame=FRAMES.get(world);if(frame==null)return Optional.empty();
        return frame.mailbox.peek(receiver.getUuid(),world.getTime()).filter(value->valid(receiver,value));
    }
    public static Optional<DroneSquadMailbox.Message> message(ServerWorld world,UUID receiver){
        if(!world.getServer().isOnThread())return Optional.empty();
        var entity=world.getEntity(receiver);return entity instanceof MobEntity mob&&(mob instanceof DroneEntity||mob instanceof ShapesInfantryEntity)?message(mob):Optional.empty();
    }
    public static Stats stats(ServerWorld world){
        var frame=FRAMES.get(world);if(frame==null)return new Stats(0,0,0,0,Long.MIN_VALUE,0,0,0);
        var store=frame.mailbox.stats();return new Stats(store.size(),frame.maxAllies,frame.maxCandidates,store.cleanupExamined(),store.cleanupTick(),frame.publications,frame.deliveries,store.evictions());
    }
}
