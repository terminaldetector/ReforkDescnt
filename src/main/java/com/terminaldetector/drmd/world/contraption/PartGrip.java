package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6PhysicsBody;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.entity.RagdollEntity;
import com.terminaldetector.drmd.forge.networking.v1.PayloadTypeRegistry;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import com.terminaldetector.drmd.physics.GravyPhysics;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.physics.PhysicsTarget;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.mega.UfoControlSystem;
import net.minecraft.entity.Entity;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.RaycastContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem.mc;
import static com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem.pure;

/** A single transient drive on an existing part. The server alone selects the object, joint and
 * local point. Repeated input never reselects an overlapping part or spawns a replacement entity. */
public final class PartGrip {
    public static final int START=0, PULSE=1, RELEASE=2;
    private static final int TIMEOUT=8;
    private static final double RANGE=9, MAX_LEVER=3.5;
    private static final Map<UUID,Grip> ACTIVE=new HashMap<>();
    private static final Map<UUID,UUID> HOLDERS=new HashMap<>();

    public record Input(Identifier dimension,int epoch,int action) implements CustomPayload {
        public static final Id<Input> ID=new Id<>(Identifier.of("drmd","physics_grip"));
        public static final PacketCodec<RegistryByteBuf,Input> CODEC=PacketCodec.of((p,b)->{
            b.writeIdentifier(p.dimension); b.writeVarInt(p.epoch); b.writeByte(p.action);
        },b->new Input(b.readIdentifier(),b.readVarInt(),b.readUnsignedByte()));
        public Id<? extends CustomPayload> getId(){return ID;}
    }

    private record Hit(Entity entity, Vec3d point, int part) {}
    private static final class Grip {
        final UUID target;
        final int entityId, part;
        long revision, bodyEpoch;
        Input start;
        final Vec3 local;
        Vec3d eye;
        Quat attitude;
        int pulse, turn, step;
        Grip(Input start, Hit hit, D6PhysicsBody body, Vec3d eye, int now){
            this.start=start;
            target=hit.entity.getUuid();
            entityId=hit.entity.getId();
            part=hit.part;
            revision=revision(hit.entity);
            bodyEpoch=hit.entity instanceof BlockBodyEntity hull?hull.portalEpoch():0;
            attitude=body.rotation();
            local=attitude.inverse().rotate(pure(hit.point).minus(centre(hit.entity,body)));
            this.eye=eye;
            pulse=now; turn=now-3; step=now-1;
        }
    }
    private PartGrip() {}

    static void register(){
        PayloadTypeRegistry.playC2S().register(Input.ID,Input.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Input.ID,(e,c)->c.server().execute(()->receive(c.player(),e)));
    }
    public static boolean held(UUID id){return HOLDERS.containsKey(id);}
    public static int selectedPart(UUID player){var grip=ACTIVE.get(player);return grip==null?-1:grip.part;}
    static UUID holder(UUID id){return HOLDERS.get(id);}
    static UUID cargo(ServerPlayerEntity player){
        var grip=ACTIVE.get(player.getUuid());
        return grip==null?null:grip.target;
    }
    static boolean validCargo(ServerPlayerEntity player,Entity target){
        var grip=ACTIVE.get(player.getUuid());
        if(grip==null || !grip.target.equals(target.getUuid()) || grip.entityId!=target.getId()
                || player.getServer().getTicks()-grip.pulse>TIMEOUT || !allowed(player,grip.start)
                || revision(target)!=grip.revision
                || target instanceof BlockBodyEntity hull && hull.portalEpoch()!=grip.bodyEpoch)return false;
        var body=physical(player,target,grip.part);
        if(body==null)return false;
        var anchor=mc(centre(target,body).plus(body.rotation().rotate(grip.local)));
        return player.getEyePos().squaredDistanceTo(anchor)<=RANGE*RANGE;
    }
    static void moved(ServerPlayerEntity player,com.terminaldetector.drmd.d6.D6PortalTransform transform){
        var grip=ACTIVE.get(player.getUuid());
        if(grip==null)return;
        var target=player.getServerWorld().getEntity(grip.target);
        if(target==null || target.getId()!=grip.entityId){release(player.getUuid());return;}
        grip.eye=player.getEyePos();
        grip.attitude=transform.transformOrientation(grip.attitude);
        grip.start=new Input(grip.start.dimension,DescentPlayerData.get(player).portalEpoch(),START);
        grip.revision=revision(target);
        if(target instanceof BlockBodyEntity hull)grip.bodyEpoch=hull.portalEpoch();
    }
    static void clear(){ACTIVE.clear(); HOLDERS.clear();}
    static boolean release(UUID player){
        var old=ACTIVE.remove(player);
        if(old==null)return false;
        HOLDERS.remove(old.target,player);
        return true;
    }
    private static Vec3 centre(Entity entity,D6PhysicsBody part){
        return entity instanceof BlockBodyEntity body ? body.massPosition() : part.position();
    }
    private static long revision(Entity entity){
        if(entity instanceof BlockBodyEntity body)return body.shapeRevision();
        return entity instanceof RagdollEntity wreck?wreck.gripRevision():Long.MIN_VALUE;
    }
    private static boolean allowed(ServerPlayerEntity player,Input input){
        var mode=player.interactionManager.getGameMode();
        var data=DescentPlayerData.get(player);
        return (mode==GameMode.CREATIVE||mode==GameMode.SURVIVAL) && player.isAlive() && !player.isRemoved()
                && !player.hasVehicle() && !player.isSleeping() && !player.isUsingItem()
                && !UfoControlSystem.controls(player) && !GravyPhysics.isHolding(player)
                && player.getMainHandStack().isOf(ModWorldBlocks.PHYSICS_GRIP)
                && player.getWorld().getRegistryKey().getValue().equals(input.dimension)
                && data.portalEpoch()==input.epoch && (!data.isEnabled()||data.hasShipAttitude())
                && PhysicsProfileState.expanded(player.getServerWorld());
    }
    private static Vec3d look(ServerPlayerEntity player){
        var data=DescentPlayerData.get(player);
        return data.isEnabled()?data.shipForward(player):BodyBlockInteraction.viewDirection(player);
    }

    /** No player-supplied target IDs, no ray into unavailable cubic volumes. */
    private static Hit trace(ServerPlayerEntity player, Vec3d from, Vec3d to){
        var world=player.getServerWorld();
        if(!WorldEditSafety.loadedSegment(world,from,to))return null;
        var wall=world.raycast(new RaycastContext(from,to,RaycastContext.ShapeType.COLLIDER,RaycastContext.FluidHandling.NONE,player));
        double distance=from.squaredDistanceTo(wall.getType()==HitResult.Type.MISS?to:wall.getPos());
        var region=new Box(from,to).expand(1);
        Hit hit=null;
        for(var body:BodySpatialIndex.query(world,region)){
            var contact=new BlockBodyWorldAccess(body).raycastBlockBody(from,to);
            if(contact.isEmpty())continue;
            if(contact.get().inside())return null;
            var point=mc(contact.get().worldPoint());
            if(from.squaredDistanceTo(point)<distance){
                distance=from.squaredDistanceTo(point);
                hit=new Hit(body,point,-1);
            }
        }
        for(var other:world.getOtherEntities(player,region,e->e.isAlive() && e.canHit() && !e.isSpectator()
                && !(e instanceof BlockBodyEntity))){
            Hit candidate;
            if(other instanceof RagdollEntity wreck){
                var part=wreck.raycastPart(from,to);
                if(part==null)continue;
                candidate=new Hit(wreck,part.point(),part.index());
            }else{
                var point=other instanceof PhysicsTarget target?target.physicsRaycast(from,to)
                        :other.getBoundingBox().expand(other.getTargetingMargin()).raycast(from,to);
                if(point.isEmpty())continue;
                candidate=new Hit(other,point.get(),-1);
            }
            if(from.squaredDistanceTo(candidate.point)<distance){
                distance=from.squaredDistanceTo(candidate.point);
                hit=candidate;
            }
        }
        return hit;
    }

    private static D6PhysicsBody physical(ServerPlayerEntity player, Entity entity,int part){
        if(entity==null || !entity.isAlive() || entity.hasVehicle() || entity.hasPassengers()
                || GravyPhysics.held(entity.getUuid()))return null;
        if(entity instanceof RagdollEntity wreck && wreck.rigVersionSupported()
                && part>=0 && part<wreck.simulation().parts().size())
            return wreck.simulation().parts().get(part).body();
        if(entity instanceof BlockBodyEntity body && !body.boardingMotionPaused()
                && FragmentCarry.toolPermitted(player,body))return body.physics();
        return null;
    }

    public static boolean receive(ServerPlayerEntity player,Input input){
        if(!player.getServer().isOnThread())return false;
        var id=player.getUuid();
        if(input.action==RELEASE)return release(id);
        int now=player.getServer().getTicks();
        if(!BodyBlockInteraction.admit(player,now) || !allowed(player,input)) return false;
        var current=ACTIVE.get(id);
        if(input.action==START){
            if(current!=null)return false;
            var eye=player.getEyePos();
            var hit=trace(player,eye,eye.add(look(player).normalize().multiply(RANGE)));
            if(hit==null || FragmentCarry.held(hit.entity.getUuid())
                    || !WorldEditSafety.mayChange(player.getServerWorld(),BlockPos.ofFloored(hit.point),player))return false;
            var body=physical(player,hit.entity,hit.part);
            if(body==null || body.linearVelocity().lengthSquared()>144)return false;
            var grip=new Grip(input,hit,body,eye,now);
            if(hit.entity instanceof BlockBodyEntity && grip.local.lengthSquared()>MAX_LEVER*MAX_LEVER)return false;
            FragmentCarry.release(id,null);
            ACTIVE.put(id,grip);
            HOLDERS.put(hit.entity.getUuid(),id);
            return true;
        }
        if(current==null || current.start.epoch!=input.epoch || !current.start.dimension.equals(input.dimension)
                || now-current.pulse>TIMEOUT)return false;
        if(input.action!=PULSE){
            if(input.action<BodyBlockInteraction.PITCH_UP || input.action>BodyBlockInteraction.ROLL_RIGHT
                    || now-current.turn<3)return false;
            current.attitude=FragmentCarry.turned(current.attitude,input.action);
            current.turn=now;
        }
        current.pulse=now;
        return true;
    }

    static void tick(ServerPlayerEntity player){
        var grip=ACTIVE.get(player.getUuid());
        if(grip==null)return;
        int now=player.getServer().getTicks();
        if(now==grip.step)return;
        grip.step=now;
        if(now-grip.pulse>TIMEOUT || !allowed(player,grip.start) || !drive(player,grip))
            release(player.getUuid());
    }

    private static boolean drive(ServerPlayerEntity player, Grip grip){
        var world=player.getServerWorld();
        Entity entity=grip.part<0 ? BodySpatialIndex.find(world,grip.target).orElse(null) : world.getEntity(grip.target);
        if(entity==null || entity.getId()!=grip.entityId || revision(entity)!=grip.revision
                || entity instanceof BlockBodyEntity hull && hull.portalEpoch()!=grip.bodyEpoch)return false;
        var body=physical(player,entity,grip.part);
        if(body==null)return false;
        var lever=body.rotation().rotate(grip.local);
        var anchor=mc(centre(entity,body).plus(lever));
        var eye=player.getEyePos();
        if(eye.squaredDistanceTo(anchor)>RANGE*RANGE || eye.squaredDistanceTo(anchor)<1e-6)return false;
        var visible=trace(player,eye,anchor.add(anchor.subtract(eye).normalize().multiply(.1)));
        if(visible==null || visible.entity!=entity)return false;
        var goal=eye.add(look(player).normalize().multiply(player.isSneaking()?2.5:4));
        if(!WorldEditSafety.mayChange(world,BlockPos.ofFloored(anchor),player)
                || !WorldEditSafety.mayChange(world,BlockPos.ofFloored(goal),player))return false;
        var hand=eye.subtract(grip.eye).multiply(20);
        grip.eye=eye;
        if(hand.lengthSquared()>35*35)return false;
        var push=FragmentCarry.solve(body,grip.attitude,lever,goal.subtract(anchor),hand);
        if(entity instanceof RagdollEntity wreck)
            return wreck.drivePart(grip.part,lever,push.impulse(),push.couple());
        body.withAngularMomentum(body.angularMomentum().plus(push.couple()));
        ((BlockBodyEntity)entity).applyPhysicsImpulse(anchor,mc(push.impulse()));
        return true;
    }
}
