package com.terminaldetector.drmd.world.babel;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.ModBlocks;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingConnection;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingPose;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.gravity.FootGravitySystem;
import com.terminaldetector.drmd.world.level.BabelComplex;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.util.Identifier;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** One narrow passenger lane per Babel station. The player still moves and collides normally. */
public final class BabelLift {
    private static final Map<ServerWorld, Ride> RIDES = new WeakHashMap<>();
    private static final Map<ServerWorld, Map<ServerPlayerEntity, Arrest>> FALLS = new WeakHashMap<>();

    private static final EntityAttributeModifier SUSPENSION = new EntityAttributeModifier(
            Identifier.of("drmd","babel_lift_suspension"),-1,EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

    private BabelLift() {}

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(BabelLift::tick);
        ServerWorldEvents.UNLOAD.register((server,world) -> { release(world); FALLS.remove(world); });
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server) -> {
            // A ride is session-local. A passenger saved in midair still needs
            // the shaft brake when rejoining, even after a server restart.
            var player=handler.player;
            var world=player.getServerWorld();
            var site=BabelSystem.site(world);
            if (site!=null) arrest(world,player,BabelSystem.at(site,BabelComplex.LIFT_CENTER),BabelSystem.at(site,BabelComplex.LIFT_BOTTOM).getY());
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server) -> {
            if (active(handler.player)) release(handler.player.getServerWorld());
        });
    }

    private static void release(ServerWorld world) {
        Ride ride = RIDES.remove(world);
        var passenger = ride==null ? null : ride.rider.get();
        if (passenger!=null) {
            var gravity = passenger.getAttributeInstance(EntityAttributes.GENERIC_GRAVITY);
            if (gravity!=null) gravity.removeModifier(SUSPENSION.id());
        }
    }

    public static boolean active(ServerPlayerEntity player) {
        var ride = RIDES.get(player.getServerWorld());
        return ride != null && ride.rider.get() == player;
    }

    private static void hint(ServerPlayerEntity player, String key) {
        player.sendMessage(Text.translatable("message.drmd.babel_lift."+key), true);
    }

    private static boolean eligible(ServerPlayerEntity player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isSleeping()
                && !player.hasVehicle() && !player.hasPassengers() && !player.isFallFlying()
                && !player.getAbilities().flying && !player.hasNoGravity() && !player.isTouchingWater() && !player.isInLava()
                && !player.hasStatusEffect(StatusEffects.LEVITATION)
                && !DescentPlayerData.get(player).isEnabled() && !FootGravitySystem.isActive(player)
                && !BoardingSystem.drives(player) && !BoardingPose.active(player);
    }

    private static boolean support(ServerWorld world, BlockPos floor) {
        return WorldEditSafety.neighbourhoodLoaded(world,floor)
                && world.getBlockState(floor).isSideSolidFullSquare(world,floor,Direction.UP);
    }

    // An unloaded destination is unknown, not destroyed. Preserve a long ride
    // across cubic streaming boundaries and require a positive check before exit.
    private static boolean damaged(ServerWorld world, BlockPos pad) {
        var panel=WorldAccess.of(world).readIfLoaded(pad).orElse(null);
        if (panel!=null && !panel.isOf(ModBlocks.BABEL_LIFT)) return true;
        for (int x=1;x<=2;x++) {
            var floor=pad.add(x,-1,0);
            if (WorldEditSafety.neighbourhoodLoaded(world,floor)
                    && !world.getBlockState(floor).isSideSolidFullSquare(world,floor,Direction.UP)) return true;
        }
        return false;
    }

    public static void use(ServerPlayerEntity player, BlockPos pad) {
        var world = player.getServerWorld();
        if (!player.canInteractWithBlockAt(pad,0)) return;
        var site = BabelSystem.site(world);
        if (site == null || !BabelSystem.powered(world,pad)) { hint(player,"off"); return; }
        var top = BabelSystem.at(site,BabelComplex.LIFT_TOP);
        var bottom = BabelSystem.at(site,BabelComplex.LIFT_BOTTOM);
        if (!top.equals(pad) && !bottom.equals(pad)) return;
        var current = RIDES.get(world);
        if (current != null) {
            if (current.rider.get()==player) stop(world,current,player,"stop");
            else hint(player,"busy");
            return;
        }
        // Only the two solid blocks between the console and the lip admit a passenger.
        double x = player.getX()-pad.getX();
        if (!eligible(player) || player.isSneaking() || x<1.3 || x>2.8
                || Math.abs(player.getZ()-pad.getZ()-.5)>1.19 || Math.abs(player.getY()-pad.getY())>.12
                || !support(world,BlockPos.ofFloored(player.getPos().add(0,-.5,0)))) {
            hint(player,"blocked");
            return;
        }
        boolean up = bottom.equals(pad);
        if (damaged(world,up ? top : bottom)) { hint(player,"off"); return; }
        // Between velocity updates the client applies normal gravity. Even one extra
        // integration step can pin the player below the entry threshold on slow clients.
        // The synced temporary modifier preserves the base value and other modifiers.
        var gravity = player.getAttributeInstance(EntityAttributes.GENERIC_GRAVITY);
        if (gravity==null || gravity.hasModifier(SUSPENSION.id())) { hint(player,"blocked"); return; }
        gravity.addTemporaryModifier(SUSPENSION);
        RIDES.put(world,new Ride(player,up ? bottom : top,up ? top : bottom,BabelSystem.at(site,BabelComplex.LIFT_CENTER)));
        hint(player,up ? "up" : "down");
    }

    private static final class Ride {
        final WeakReference<ServerPlayerEntity> rider;
        final BlockPos from, to, shaft;
        final Vec3d entry, exit, landing, origin;
        boolean returning;
        Vec3d previous, drive = Vec3d.ZERO;
        int age, stage;

        Ride(ServerPlayerEntity player, BlockPos from, BlockPos to, BlockPos shaft) {
            rider = new WeakReference<>(player);
            this.from = from;
            this.to = to;
            this.shaft = shaft;
            previous = player.getPos();
            // The western lane clears the landing edge without traversing the whole shaft.
            entry = new Vec3d(shaft.getX()-1.5,from.getY()+.36,shaft.getZ()+.5);
            exit = entry.add(0,to.getY()-from.getY(),0);
            landing = Vec3d.of(to).add(2,.36,.5);
            origin = Vec3d.of(from).add(2,.36,.5);
        }

        BlockPos destination() { return returning ? from : to; }
        Vec3d pickup() { return returning ? exit : entry; }
        Vec3d dropoff() { return returning ? entry : exit; }
        Vec3d goal() { return stage==0 ? pickup() : stage==1 ? dropoff() : returning ? origin : landing; }

        void reverse() {
            // Retreat along the same three segments, including a finished turn.
            // Preserve drive: the acceleration limiter brakes before reversing.
            returning=true;
            stage=2-stage;
            age=0;
        }

        boolean inside(Vec3d pos) {
            // The client can deliver ten movement steps in a single tick after a slow frame.
            // Only the vertical lane can cover that much ground. Its swept volume is checked below.
            if (pos.squaredDistanceTo(previous)>(stage==1 ? 49 : 16) || Math.abs(pos.z-entry.z)>1.65) return false;
            if (stage==1) return Math.abs(pos.x-entry.x)<1.15
                    && pos.y>=Math.min(from.getY(),to.getY())-.25 && pos.y<=Math.max(from.getY(),to.getY())+1.5;
            return pos.x>=from.getX()+1.2 && pos.x<=entry.x+1.15 && Math.abs(pos.y-(stage==0 ? pickup().y : dropoff().y))<1;
        }
    }

    private static boolean clear(ServerWorld world, ServerPlayerEntity player, Box box) {
        if (box.minY<world.getBottomY() || box.maxY>=world.getTopY() || !world.getWorldBorder().contains(box)
                || !WorldEditSafety.loadedSegment(world,box.getMinPos(),box.getMaxPos())
                || !world.isSpaceEmpty(player,box) || world.containsFluid(box)) return false;
        var bodies = BodySpatialIndex.query(world,box);
        if (bodies.isEmpty()) return true;
        var c = box.getCenter();
        var hull = new OrientedBox(new Vec3(c.x,c.y,c.z),
                new Vec3(box.maxX-c.x,box.maxY-c.y,box.maxZ-c.z),Quat.IDENTITY);
        for (var body : bodies) if (body.collisionQuery().hasContact(hull,0)) return false;
        return true;
    }

    private static void tick(ServerWorld world) {
        var falls = FALLS.get(world);
        if (falls!=null) {
            falls.entrySet().removeIf(e -> !e.getValue().protect(world,e.getKey()));
            if (falls.isEmpty()) FALLS.remove(world);
        }
        var ride = RIDES.get(world);
        if (ride==null) return;
        var player = ride.rider.get();
        if (player==null || player.getWorld()!=world || player.isRemoved()) { release(world); return; }
        var pos = player.getPos();
        if (!eligible(player) || player.isSneaking() || !ride.inside(pos) || ++ride.age>400) {
            stop(world,ride,player,"stop");
            return;
        }
        if (pos.squaredDistanceTo(ride.previous)>1 && !clear(world,player,
                player.getBoundingBox().stretch(ride.previous.subtract(pos)).contract(1e-5))) {
            stop(world,ride,player,"blocked");
            return;
        }
        ride.previous = pos;
        if (!BabelSystem.powered(world,ride.from,true)) { stop(world,ride,player,"off"); return; }
        // During the long straight segment sample only once per five ticks.
        // A failed return may never bounce between two broken stations.
        if (!ride.returning && (ride.stage!=1 || ride.age%5==0 || pos.squaredDistanceTo(ride.exit)<.055)
                && damaged(world,ride.to)) {
            if (damaged(world,ride.from)) { stop(world,ride,player,"blocked"); return; }
            ride.reverse();
            hint(player,ride.from.getY()>ride.to.getY() ? "up" : "down");
        }
        if (ride.stage==0 && pos.squaredDistanceTo(ride.pickup())<.055) ride.stage=1;
        if (ride.stage==1 && pos.squaredDistanceTo(ride.dropoff())<.055) ride.stage=2;
        var destination=ride.destination();
        if (ride.stage==2) {
            if (!BabelSystem.powered(world,destination) || !support(world,destination.add(1,-1,0))
                    || !support(world,destination.add(2,-1,0))) { stop(world,ride,player,"blocked"); return; }
            if (pos.squaredDistanceTo(ride.goal())<.055) { stop(world,ride,player,"arrived"); return; }
        }
        Vec3d goal = ride.goal();
        Vec3d delta = goal.subtract(pos);
        // Ease into motion and round both turns. Limit the vector change, so the
        // horizontal pickup cannot turn instantly into a full-speed ascent.
        // Brake several blocks before the deck. A burst of client ticks must not
        // carry the passenger through the exit height while the server is still accelerating.
        Vec3d desired = delta.multiply(Math.min(ride.stage==1 ? .105 : .19,
                (ride.stage==1 ? .58 : .29)/delta.length()));
        Vec3d change = desired.subtract(ride.drive);
        Vec3d impulse = change.lengthSquared()>.11*.11 ? ride.drive.add(change.normalize().multiply(.11)) : desired;
        // Never request an impulse into the landing floor when packets arrive late.
        if (ride.stage!=0 && impulse.y<0 && pos.y+impulse.y<destination.getY()+.04 && destination.getY()==Math.min(ride.from.getY(),ride.to.getY()))
            impulse=new Vec3d(impulse.x,Math.min(0,destination.getY()+.04-pos.y),impulse.z);
        var swept = player.getBoundingBox().stretch(impulse).contract(1e-5);
        if (!clear(world,player,swept)) { stop(world,ride,player,"blocked"); return; }
        ride.drive=impulse;
        player.fallDistance=0;
        player.setVelocity(impulse);
        player.velocityModified=true;
        // A 128-block ascent outlasts vanilla's floating timeout. Keep normal movement
        // packets and collision validation; refresh the baseline only during a checked step.
        if (player.networkHandler instanceof BoardingConnection connection) connection.drmd$bodyMovementOwned();
        if (ride.age%5==0) world.spawnParticles(ParticleTypes.END_ROD,pos.x,pos.y,pos.z,2,.25,.04,.25,.012);
    }

    private static void stop(ServerWorld world, Ride ride, ServerPlayerEntity player, String key) {
        release(world);
        // Large packet gaps can terminate the ride. Fall arrest must still engage
        // inside the shaft even if the last movement exceeded the lane tolerance.
        if (eligible(player)) {
            if (ride.inside(player.getPos())) {
                player.setVelocity(Vec3d.ZERO);
                player.velocityModified=true;
            }
            arrest(world,player,ride.shaft,Math.min(ride.from.getY(),ride.to.getY()));
        }
        hint(player,key);
    }

    private static void arrest(ServerWorld world, ServerPlayerEntity player, BlockPos shaft, int floor) {
        var brake = new Arrest(shaft,floor,world.getTime()+1400,player.getPos());
        if (brake.protect(world,player)) FALLS.computeIfAbsent(world,w -> new WeakHashMap<>()).put(player,brake);
    }

    /** Brief vanilla pulses on an aborted drop. Stepping out of the shaft ends renewal. */
    private static final class Arrest {
        private final BlockPos center;
        private final int floor;
        private final long until;
        private Vec3d previous;

        Arrest(BlockPos center,int floor,long until,Vec3d previous) {
            this.center=center;
            this.floor=floor;
            this.until=until;
            this.previous=previous;
        }

        boolean protect(ServerWorld world, ServerPlayerEntity player) {
            if (player==null || player.getWorld()!=world || !eligible(player) || active(player)
                    || world.getTime()>=until || player.getY()<floor || player.getY()>center.getY()+3
                    || Math.abs(player.getX()-center.getX()-.5)>3.5 || Math.abs(player.getZ()-center.getZ()-.5)>3.5
                    || player.isOnGround()) return false;
            // A controlled descent can outlast the floating timeout, especially
            // when slow frames group several steps. Only acknowledge downward
            // progress inside this shaft, never a hover, ascent or teleport.
            Vec3d pos=player.getPos();
            if (pos.y<previous.y-.001 && pos.squaredDistanceTo(previous)<=36
                    && player.networkHandler instanceof BoardingConnection connection)
                connection.drmd$bodyMovementOwned();
            previous=pos;
            player.fallDistance=0;
            var effect = player.getStatusEffect(StatusEffects.SLOW_FALLING);
            if (effect==null || effect.getDuration()<=4 && !effect.isInfinite())
                player.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING,20,0,false,false,true));
            return true;
        }
    }
}
