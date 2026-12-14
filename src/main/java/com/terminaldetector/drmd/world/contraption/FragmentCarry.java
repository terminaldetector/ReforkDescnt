package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.math.Box;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.forge.event.player.PlayerBlockBreakEvents;
import com.terminaldetector.drmd.forge.event.player.UseBlockCallback;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.text.Text;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Empty-hand hold. Only a short-lived claim and a bounded impulse are added.
 * The real gravity body remains the sole owner of its blocks throughout. */
public final class FragmentCarry {
    private static final int MAX_CELLS = 4, TIMEOUT = 8;
    // A timber pile may have more cells than a slab of stone of the same mass.
    private static final int TOOL_CELLS = 64;
    private static final double TOOL_MASS = 32, TOOL_RADIUS = 3;
    private static final Map<UUID, Grip> GRIPS = new HashMap<>();
    private static final Map<UUID, UUID> HOLDERS = new HashMap<>();

    private static final class Grip {
        final BodyBlockInteraction.Edit edit;
        final RegistryKey<World> world;
        final Vec3d anchor;
        final int entityId;
        int lastPulse, lastTurn;
        Quat attitude;
        Vec3d previousEye;
        Grip(ServerPlayerEntity player, BodyBlockInteraction.Target target, BodyBlockInteraction.Edit edit) {
            this.edit = edit;
            world = player.getWorld().getRegistryKey();
            entityId = target.body().getId();
            var hit = target.hit().localPoint();
            anchor = new Vec3d(hit.x(), hit.y(), hit.z());
            lastPulse = player.getServer().getTicks();
            lastTurn = lastPulse - 3;
            attitude = target.body().rotation();
            previousEye = player.getEyePos();
        }
    }

    private FragmentCarry() {}

    public static void register() {
        UseBlockCallback.EVENT.register((actor, world, hand, hit) -> {
            if (hand != Hand.MAIN_HAND || !(actor instanceof ServerPlayerEntity player)
                    || world != player.getServerWorld() || !liftRubble(player,hit.getBlockPos()))
                return ActionResult.PASS;
            return ActionResult.CONSUME;
        });
    }

    /** A settled heap is a real carved cell. Transfer it through the same
     * guarded assembly transaction as loss of support, without mining loot. */
    public static boolean liftRubble(ServerPlayerEntity player, BlockPos pos) {
        var world = player.getServerWorld();
        if (!world.getServer().isOnThread() || !player.isSneaking() || !player.getMainHandStack().isEmpty()
                || !player.getOffHandStack().isEmpty() || !player.isAlive() || player.hasVehicle()
                || player.isSleeping() || player.isUsingItem() || portalCargo(player) != null
                || DescentPlayerData.get(player).isEnabled() || !PhysicsProfileState.expanded(world)) return false;
        var mode = player.interactionManager.getGameMode();
        if (mode != GameMode.SURVIVAL && mode != GameMode.CREATIVE) return false;
        double reach = Math.min(6,player.getBlockInteractionRange());
        var eye = player.getEyePos();
        if (eye.squaredDistanceTo(Vec3d.ofCenter(pos)) > (reach+1)*(reach+1)
                || !WorldEditSafety.mayChange(world,pos,player)
                || !(world.getBlockEntity(pos) instanceof CarvedBlockEntity pile) || !pile.rubble()
                || !BodyBlockInteraction.admit(player,world.getServer().getTicks())) return false;
        var terrain = BodyBlockInteraction.sight(player,eye,BodyBlockInteraction.viewDirection(player),reach,
                body -> new BodyBlockInteraction.BodyPose(body.massPosition(),body.rotation()),true).terrain();
        if (terrain == null || !terrain.getBlockPos().equals(pos)) return false;
        var snapshot = pile.geometry();
        var source = pile.getCachedState();
        if (!PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(world,player,pos,source,pile)
                || !WorldEditSafety.mayChange(world,pos,player) || world.getBlockEntity(pos) != pile
                || pile.geometry() != snapshot || !pile.rubble()) return false;
        BlockBodyEntity body;
        try {
            body = BlockBodyEntity.assembleSelection(world,Map.of(pos.toImmutable(),source));
        } catch (IllegalStateException | IllegalArgumentException refused) {
            if (refused.getSuppressed().length != 0) throw refused;
            return false;
        }
        body.setPhysicsGravity(true);
        // Recast against the new moving grid. If the player lost sight during
        // the callbacks, the loose body remains the sole owner and falls.
        var grab = new BodyBlockInteraction.Edit(body.getUuid(),body.shapeRevision(),BlockPos.ORIGIN,
                BodyBlockInteraction.CARRY);
        if (BodyBlockInteraction.receive(player,grab)) {
            // Only the server knows the UUID created by the terrain transfer.
            com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking.send(player,grab);
            player.sendMessage(Text.translatable("drmd.rubble.lifted"),true);
        }
        return true;
    }

    public static boolean held(UUID body) { return HOLDERS.containsKey(body) || PartGrip.held(body); }

    /** Keep the physical grip on the original part. Never infer an owner from proximity. */
    public static UUID portalHolder(UUID body){
        var owner=HOLDERS.get(body);
        return owner!=null?owner:PartGrip.holder(body);
    }
    public static UUID portalCargo(ServerPlayerEntity player){
        var grip=GRIPS.get(player.getUuid());
        return grip!=null?grip.edit.body():PartGrip.cargo(player);
    }
    public static boolean validCargo(ServerPlayerEntity player,net.minecraft.entity.Entity target){
        if(target==null || !target.isAlive() || !player.getUuid().equals(portalHolder(target.getUuid())))return false;
        var grip=GRIPS.get(player.getUuid());
        if(grip==null)return PartGrip.validCargo(player,target);
        return target instanceof BlockBodyEntity body && body.getId()==grip.entityId && body.shapeRevision()==grip.edit.revision()
                && grip.world==player.getWorld().getRegistryKey() && player.getServer().getTicks()-grip.lastPulse<=TIMEOUT
                && !body.boardingMotionPaused() && permitted(player,body)
                && player.getEyePos().squaredDistanceTo(body.localToWorld(grip.anchor))<=36;
    }
    public static void portalMoved(ServerPlayerEntity player,com.terminaldetector.drmd.d6.D6PortalTransform transform){
        var grip=GRIPS.get(player.getUuid());
        if(grip==null){PartGrip.moved(player,transform);return;}
        // The world-space gap between gates must not enter the hand velocity finite difference.
        grip.previousEye=player.getEyePos();
        grip.attitude=transform.transformOrientation(grip.attitude);
    }

    /** Same cheap selection filter on both sides. Server-only links and permissions follow separately. */
    public static boolean candidate(BlockBodyEntity body) {
        return body.physicsGravity() && candidate(body,MAX_CELLS,MAX_CELLS,1.01);
    }

    private static boolean candidate(BlockBodyEntity body,int maxCells,double maxMass,double radiusSquared) {
        if (body.getClass()!=BlockBodyEntity.class || !body.isAlive()
                || body.isOrbitalConstruction() || body.hasVehicle() || body.hasPassengers()
                || body.passengerGravity().lengthSquared()>0 || body.controlCore().bound()
                || body.cells().isEmpty() || body.cells().size()>maxCells || !(body.physicsMass()>0 && body.physicsMass()<=maxMass+1e-6))
            return false;
        // The tracking pivot can still be at the centre of a former larger body.
        // Measure compactness from the actual surviving material.
        var centre=body.localCentre();
        for (var cell:body.cells()) {
            var pos=cell.pos();
            if (Vec3d.ofCenter(pos).squaredDistanceTo(centre.x(),centre.y(),centre.z())>radiusSquared
                    || body.canUseLocalBlock(pos) || !BlastStructuralCollapse.inert(cell.state())) return false;
        }
        return true;
    }

    private static boolean permitted(ServerPlayerEntity player, BlockBodyEntity body) {
        if (!player.getMainHandStack().isEmpty() || DescentPlayerData.get(player).isEnabled()
                || com.terminaldetector.drmd.physics.GravyPhysics.held(body.getUuid())) return false;
        return candidate(body) && free(player,body);
    }

    static boolean toolPermitted(ServerPlayerEntity player, BlockBodyEntity body) {
        if (!candidate(body,TOOL_CELLS,TOOL_MASS,TOOL_RADIUS*TOOL_RADIUS) || !free(player,body))return false;
        // A living passenger can be in an open cabin, standing on an untracked edge,
        // or between contacts during a manoeuvre. Reject the entire oriented envelope,
        // including its empty interior. Limit the actor query to the first obstruction.
        var local=body.collider().bounds().orElse(null);
        if (local==null)return false;
        var hull=OrientedBox.local(local,body.massPosition(),body.localCentre(),body.rotation());
        var bounds=hull.bounds();
        var broad=new Box(BoardingSystem.mc(bounds.min()),BoardingSystem.mc(bounds.max())).expand(.1);
        var occupants=new java.util.ArrayList<LivingEntity>(1);
        player.getServerWorld().collectEntitiesByType(TypeFilter.instanceOf(LivingEntity.class),broad,
                actor -> actor.isAlive() && !actor.isSpectator() && touches(hull,actor),occupants,1);
        return occupants.isEmpty();
    }

    private static boolean touches(OrientedBox hull,LivingEntity actor) {
        var b=actor.getBoundingBox().expand(.001);
        var box=new BodyBounds(new Vec3(b.minX,b.minY,b.minZ),new Vec3(b.maxX,b.maxY,b.maxZ));
        return hull.contact(OrientedBox.axisAligned(box),.08).isPresent();
    }

    private static boolean free(ServerPlayerEntity player, BlockBodyEntity body) {
        var world=player.getServerWorld();
        var mode=player.interactionManager.getGameMode();
        if ((mode!=GameMode.SURVIVAL && mode!=GameMode.CREATIVE) || !player.isAlive() || player.hasVehicle()
                || player.isSleeping() || player.isUsingItem()
                || body.getWorld()!=world
                || !PhysicsProfileState.expanded(world)
                || BodyJointRegistry.get(world).containsBody(body.getUuid())) return false;
        for (var actor:BoardingSystem.players(world)) {
            var state=BoardingSystem.state(actor);
            if (state!=null && (state.support()==body.getId() || state.gravityOwner()==body.getId())) return false;
        }
        for (var cell:body.cells()) {
            var pos=body.localToWorld(Vec3d.ofCenter(cell.pos()));
            if (!WorldEditSafety.mayChange(world,BlockPos.ofFloored(pos),player)) return false;
        }
        return true;
    }

    static boolean begin(ServerPlayerEntity player, BodyBlockInteraction.Target target, BodyBlockInteraction.Edit edit) {
        var body=target.body();
        if (GRIPS.containsKey(player.getUuid()) || held(body.getUuid())
                || !permitted(player,body) || body.physicsVelocity().lengthSquared()>144) return false;
        HOLDERS.put(body.getUuid(),player.getUuid());
        GRIPS.put(player.getUuid(),new Grip(player,target,edit));
        return true;
    }

    static boolean pulse(ServerPlayerEntity player, BodyBlockInteraction.Edit edit) {
        var grip=GRIPS.get(player.getUuid());
        if (grip==null || !grip.edit.equals(edit)) return false;
        grip.lastPulse=player.getServer().getTicks();
        return true;
    }

    static boolean turn(ServerPlayerEntity player, BodyBlockInteraction.Edit edit) {
        Grip grip=GRIPS.get(player.getUuid());
        int now=player.getServer().getTicks();
        if (grip==null || now-grip.lastPulse>TIMEOUT || now-grip.lastTurn<3
                || !grip.edit.body().equals(edit.body()) || grip.edit.revision()!=edit.revision()
                || !grip.edit.local().equals(edit.local())) return false;
        grip.attitude=turned(grip.attitude,edit.action());
        grip.lastPulse=grip.lastTurn=now;
        return true;
    }

    /** Steps compose in the gripped object's local frame, including after a roll. */
    static Quat turned(Quat target,int action) {
        Vec3 axis=switch (action) {
            case BodyBlockInteraction.PITCH_UP -> new Vec3(-1,0,0);
            case BodyBlockInteraction.PITCH_DOWN -> new Vec3(1,0,0);
            case BodyBlockInteraction.YAW_LEFT -> new Vec3(0,1,0);
            case BodyBlockInteraction.YAW_RIGHT -> new Vec3(0,-1,0);
            case BodyBlockInteraction.ROLL_LEFT -> new Vec3(0,0,-1);
            case BodyBlockInteraction.ROLL_RIGHT -> new Vec3(0,0,1);
            default -> throw new IllegalArgumentException("Invalid fragment turn");
        };
        return ImmPtlQuaternions.hamiltonProduct(target,ImmPtlQuaternions.rotationByDegrees(axis,15)).normalized();
    }

    /** A deliberate crouch-release may attach a supported rigid cluster to the grid.
     * A failed attempt only drops the grip. It never zeroes velocity or creates a copy. */
    static boolean setDown(ServerPlayerEntity player, BodyBlockInteraction.Edit edit) {
        var grip = GRIPS.get(player.getUuid());
        if (grip == null || !grip.edit.body().equals(edit.body())
                || grip.edit.revision() != edit.revision() || !grip.edit.local().equals(edit.local())) return false;
        release(player.getUuid(), edit.body());
        if (!player.isSneaking() || player.getWorld().getRegistryKey() != grip.world
                || player.getServer().getTicks() - grip.lastPulse > TIMEOUT) return false;
        var body = BodySpatialIndex.find(player.getWorld(), grip.entityId).orElse(null);
        if (body == null || !body.getUuid().equals(edit.body()) || body.shapeRevision() != edit.revision()
                || !permitted(player, body) || body.physicsVelocity().lengthSquared() > 144) return false;
        Vec3d eye = player.getEyePos(), anchor = body.localToWorld(grip.anchor);
        double reach = Math.min(6, player.getBlockInteractionRange());
        if (eye.squaredDistanceTo(anchor) > reach*reach
                || BodyBlockInteraction.target(player, eye, anchor.subtract(eye), reach)
                        .filter(hit -> hit.body() == body).isEmpty()
                || !BodyLanding.maySetDown(player, body)) return false;
        try {
            body.disassemble();
            return body.isRemoved();
        } catch (IllegalArgumentException | IllegalStateException rejected) {
            com.terminaldetector.drmd.DescentMod.LOGGER.warn("Fragment landing refused for {}", edit.body(), rejected);
            return false;
        }
    }


    static boolean release(UUID player, UUID expected) {
        var grip=GRIPS.get(player);
        if (grip==null || expected!=null && !expected.equals(grip.edit.body())) return false;
        GRIPS.remove(player);
        HOLDERS.remove(grip.edit.body(),player);
        return true;
    }

    static void clear() { GRIPS.clear(); HOLDERS.clear(); }

    static void tick(ServerPlayerEntity player) {
        var grip=GRIPS.get(player.getUuid());
        if (grip==null) return;
        var body=BodySpatialIndex.find(player.getWorld(),grip.entityId).orElse(null);
        if (player.getServer().getTicks()-grip.lastPulse>TIMEOUT || player.getWorld().getRegistryKey()!=grip.world
                || body==null || !body.getUuid().equals(grip.edit.body()) || body.shapeRevision()!=grip.edit.revision()
                || body.boardingMotionPaused() || !permitted(player,body) || !follow(player,body,grip))
            release(player.getUuid(),null);
    }

    private static boolean follow(ServerPlayerEntity player,BlockBodyEntity body,Grip grip) {
        Vec3d eye=player.getEyePos(), anchor=body.localToWorld(grip.anchor);
        double reach=Math.min(6,player.getBlockInteractionRange());
        if (eye.squaredDistanceTo(anchor)>reach*reach || body.physicsVelocity().lengthSquared()>144) return false;
        // Recast towards the actual grip, not the cursor. The spring is allowed to lag on turns.
        var visible=BodyBlockInteraction.target(player,eye,anchor.subtract(eye),reach);
        if (visible.isEmpty() || visible.get().body()!=body) return false;
        double distance=Math.min(reach-.25,player.isSneaking()?1.55:2.35);
        if (!(distance>0)) return false;
        Vec3d goal=eye.add(BodyBlockInteraction.viewDirection(player).normalize().multiply(distance));
        if (!WorldEditSafety.mayChange(player.getServerWorld(),BlockPos.ofFloored(goal),player)) return false;
        // A walking player and a moving deck contribute through one observed world velocity.
        // Release simply removes the grip, so carrier motion is never added a second time.
        Vec3d hand=limit(eye.subtract(grip.previousEye).multiply(20),5.5);
        grip.previousEye=eye;
        var physics=body.physics();
        var push=solve(physics,grip.attitude,BoardingSystem.pure(anchor.subtract(body.physicsCentre())),
                goal.subtract(anchor),hand);
        physics.withAngularMomentum(physics.angularMomentum().plus(push.couple()));
        body.applyPhysicsImpulse(anchor,BoardingSystem.mc(push.impulse()));
        return true;
    }

    record Push(Vec3 impulse,Vec3 couple) {}

    /** One finite linear impulse at the real contact and a finite restoring couple.
     * Scale both together when the hand cannot counter a long lever. No pose writes. */
    static Push solve(D6PhysicsBody physics,Quat target,Vec3 lever,Vec3d offset,Vec3d hand) {
        Quat error=ImmPtlQuaternions.hamiltonProduct(target,physics.rotation().inverse()).normalized();
        Vec3 axis=new Vec3(error.x(),error.y(),error.z());
        double sine=axis.length();
        double angle=2*Math.atan2(sine,Math.abs(error.w()));
        double speed=Math.min(2.4,angle*7);
        Vec3 desired=axis.scaled(sine<1e-10?0:Math.copySign(speed,error.w())/sine);
        Vec3 delta=desired.minus(physics.angularVelocity()).scaled(.48);
        if(delta.lengthSquared()>.64)delta=delta.scaled(.8/delta.length());
        var velocity=BoardingSystem.mc(physics.velocityAtPoint(lever)).subtract(hand);
        Vec3 impulse=BoardingSystem.pure(correction(offset,velocity)).scaled(physics.mass());
        Vec3 couple=physics.worldInertia().transform(delta).minus(lever.cross(impulse));
        double max=1.15*physics.mass();
        double scale=couple.length()>max ? max/couple.length() : 1;
        return new Push(impulse.scaled(scale),couple.scaled(scale));
    }

    static Vec3d correction(Vec3d offset, Vec3d velocity) {
        Vec3d desired=limit(offset.multiply(8),5.5);
        return limit(desired.subtract(velocity).multiply(.65),2.2);
    }

    private static Vec3d limit(Vec3d vector,double max) {
        double speed=vector.length();
        return speed>max ? vector.multiply(max/speed) : vector;
    }
}
