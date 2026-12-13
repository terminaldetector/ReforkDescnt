package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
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
    private static final Map<UUID, Grip> GRIPS = new HashMap<>();
    private static final Map<UUID, UUID> HOLDERS = new HashMap<>();

    private static final class Grip {
        final BodyBlockInteraction.Edit edit;
        final RegistryKey<World> world;
        final Vec3d anchor;
        final int entityId;
        int lastPulse;
        Grip(ServerPlayerEntity player, BodyBlockInteraction.Target target, BodyBlockInteraction.Edit edit) {
            this.edit = edit;
            world = player.getWorld().getRegistryKey();
            entityId = target.body().getId();
            var hit = target.hit().localPoint();
            anchor = new Vec3d(hit.x(), hit.y(), hit.z());
            lastPulse = player.getServer().getTicks();
        }
    }

    private FragmentCarry() {}

    /** Same cheap selection filter on both sides. Server-only links and permissions follow separately. */
    public static boolean candidate(BlockBodyEntity body) {
        if (body.getClass()!=BlockBodyEntity.class || !body.isAlive() || !body.physicsGravity()
                || body.isOrbitalConstruction() || body.hasVehicle() || body.hasPassengers()
                || body.passengerGravity().lengthSquared()>0 || body.controlCore().bound()
                || body.cells().isEmpty() || body.cells().size()>MAX_CELLS || !(body.physicsMass()<=MAX_CELLS+1e-6))
            return false;
        // The tracking pivot can still be at the centre of a former larger body.
        // Measure compactness from the actual surviving material.
        var centre=body.localCentre();
        for (var cell:body.cells()) {
            var pos=cell.pos();
            if (Vec3d.ofCenter(pos).squaredDistanceTo(centre.x(),centre.y(),centre.z())>1.01
                    || body.canUseLocalBlock(pos) || !BlastStructuralCollapse.inert(cell.state())) return false;
        }
        return true;
    }

    private static boolean permitted(ServerPlayerEntity player, BlockBodyEntity body) {
        var world=player.getServerWorld();
        var mode=player.interactionManager.getGameMode();
        if ((mode!=GameMode.SURVIVAL && mode!=GameMode.CREATIVE) || !player.isAlive() || player.hasVehicle()
                || player.isSleeping() || player.isUsingItem() || !player.getMainHandStack().isEmpty()
                || DescentPlayerData.get(player).isEnabled() || body.getWorld()!=world
                || !PhysicsProfileState.expanded(world) || !candidate(body)
                || BodyJointRegistry.get(world).containsBody(body.getUuid())) return false;
        for (var actor:world.getPlayers()) {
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
        if (GRIPS.containsKey(player.getUuid()) || HOLDERS.containsKey(body.getUuid())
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
                || body.boardingMotionPaused() || !permitted(player,body) || !follow(player,body,grip.anchor))
            release(player.getUuid(),null);
    }

    private static boolean follow(ServerPlayerEntity player,BlockBodyEntity body,Vec3d local) {
        Vec3d eye=player.getEyePos(), anchor=body.localToWorld(local);
        double reach=Math.min(6,player.getBlockInteractionRange());
        if (eye.squaredDistanceTo(anchor)>reach*reach || body.physicsVelocity().lengthSquared()>144) return false;
        // Recast towards the actual grip, not the cursor. The spring is allowed to lag on turns.
        var visible=BodyBlockInteraction.target(player,eye,anchor.subtract(eye),reach);
        if (visible.isEmpty() || visible.get().body()!=body) return false;
        double distance=Math.min(reach-.25,player.isSneaking()?1.55:2.35);
        if (!(distance>0)) return false;
        Vec3d goal=eye.add(BodyBlockInteraction.viewDirection(player).normalize().multiply(distance));
        if (!WorldEditSafety.mayChange(player.getServerWorld(),BlockPos.ofFloored(goal),player)) return false;
        Vec3d delta=correction(goal.subtract(anchor),body.physicsVelocity());
        // Dampen spin while carrying, never teleport or disable collision/gravity.
        var physics=body.physics();
        physics.withAngularMomentum(physics.angularMomentum().scaled(.68));
        body.applyPhysicsImpulse(body.physicsCentre(),delta.multiply(body.physicsMass()));
        return true;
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
