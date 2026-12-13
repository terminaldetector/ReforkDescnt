package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents;
import com.terminaldetector.drmd.forge.registry.ForgeRegistries;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.level.BlockEvent;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Server-owned short flight, followed by a temporary air-only light. No entity or chunk ticket. */
public final class SupporterFlare {
    public static final int LIFETIME=100;
    public static final Block LIGHT=ForgeRegistries.register(Registries.BLOCK,
        Identifier.of(DescentMod.MOD_ID,"supporter_flare_light"),new SupporterFlareLight());
    private static final double STEP=1.6;
    private static final Map<ServerWorld,ArrayList<SupporterFlare>> ACTIVE=new WeakHashMap<>();
    private final WeakReference<ServerPlayerEntity> source;
    private final UUID ownerId;
    private final long started;
    private final Vec3d direction;
    private final BlockPos door;
    private Vec3d point;
    private double remaining;
    private long expires;

    private SupporterFlare(ServerPlayerEntity owner,Vec3d origin,Vec3d target,boolean guide){
        source=new WeakReference<>(owner);
        ownerId=owner.getUuid();
        started=owner.getWorld().getTime();
        point=origin;
        direction=target.subtract(origin).normalize();
        remaining=Math.min(32,target.distanceTo(origin));
        door=guide?BlockPos.ofFloored(target):null;
    }

    public static void register(){
        ServerTickEvents.END_WORLD_TICK.register(SupporterFlare::tick);
        ServerWorldEvents.UNLOAD.register((server,world)->ACTIVE.remove(world));
    }

    public static boolean launch(ServerPlayerEntity owner,Vec3d origin,Vec3d target){
        return launch(owner,origin,target,false);
    }

    public static boolean launchGuide(ServerPlayerEntity owner,Vec3d origin,Vec3d target){
        return launch(owner,origin,target,true);
    }

    private static boolean launch(ServerPlayerEntity owner,Vec3d origin,Vec3d target,boolean guide){
        var world=owner.getServerWorld();
        double distance=origin.squaredDistanceTo(target);
        if(!world.getServer().isOnThread()||!eligible(world,owner)||!Double.isFinite(distance)
            ||distance<.01||owner.squaredDistanceTo(origin)>96*96||!inside(world,origin)
            ||!WorldEditSafety.neighbourhoodLoaded(world,BlockPos.ofFloored(origin)))return false;
        var list=ACTIVE.computeIfAbsent(world,w->new ArrayList<>());
        if(list.size()>=32)return false;
        int count=0;
        for(var flare:list)if(flare.ownerId.equals(owner.getUuid())){
            if(++count>=3||world.getTime()-flare.started<20)return false;
        }
        list.add(new SupporterFlare(owner,origin,target,guide));
        world.playSound(null,origin.x,origin.y,origin.z,SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME,SoundCategory.PLAYERS,.65f,1.58f);
        return true;
    }

    private static boolean eligible(ServerWorld world,ServerPlayerEntity owner){
        return owner!=null&&owner.getWorld()==world&&!owner.isRemoved()&&owner.isAlive()
            &&!owner.isSpectator()&&owner.getAbilities().allowModifyWorld;
    }
    private static boolean inside(ServerWorld world,Vec3d point){
        var pos=BlockPos.ofFloored(point);
        return !world.isOutOfHeightLimit(pos)&&world.getWorldBorder().contains(pos);
    }
    private static void tick(ServerWorld world){
        var list=ACTIVE.get(world);
        if(list==null)return;
        for(int i=list.size()-1;i>=0;i--){
            var f=list.get(i);
            if(f.expires==0)f.advance(world);
            if(f.expires!=0&&world.getTime()>=f.expires)list.remove(i);
        }
        if(list.isEmpty())ACTIVE.remove(world);
    }

    private void advance(ServerWorld world){
        // Keep failed launches in the same rate budget until cooldown elapses.
        expires=started+20;
        var owner=source.get();
        if(!eligible(world,owner))return;
        double step=Math.min(STEP,remaining);
        // The player can point exactly at a voxel face. Probe slightly beyond
        // the final endpoint because shape intersection excludes t == 1.
        var end=point.add(direction.multiply(step+(remaining<=STEP?1e-4:0)));
        if(!inside(world,end)||!WorldEditSafety.loadedSegment(world,point,end))return;
        var hit=world.raycast(new RaycastContext(point,end,RaycastContext.ShapeType.COLLIDER,
            RaycastContext.FluidHandling.NONE,owner));
        boolean terrain=hit.getType()==HitResult.Type.BLOCK;
        double nearest=terrain?point.distanceTo(hit.getPos()):Double.POSITIVE_INFINITY;
        var bodies=BodySpatialIndex.query(world,new Box(point,end).expand(.01));
        if(bodies.size()>32)return;
        for(var body:bodies){
            // Compare times of impact, not final positions on the moving body.
            var contact=body.physicsProjectileRaycast(point,end).orElse(null);
            if(contact==null)continue;
            double distance=point.distanceTo(contact.tracePoint());
            if(distance<=nearest){nearest=distance;terrain=false;}
        }
        boolean stopped=Double.isFinite(nearest);
        double length=stopped?Math.max(0,nearest-.04):step;
        point=point.add(direction.multiply(length));
        remaining-=step;
        world.spawnParticles(ParticleTypes.END_ROD,point.x,point.y,point.z,1,.012,.012,.012,0);
        if(!stopped&&remaining>1e-5){expires=0;return;}
        if(terrain&&door!=null&&door.equals(hit.getBlockPos()))tryDoor(world,owner,hit);
        var at=BlockPos.ofFloored(point);
        if(terrain&&at.equals(hit.getBlockPos()))at=at.offset(hit.getSide());
        if(!illuminate(world,owner,at,terrain?hit.getBlockPos():at))return;
        expires=world.getTime()+LIFETIME;
        world.spawnParticles(ParticleTypes.ELECTRIC_SPARK,point.x,point.y,point.z,4,.055,.055,.055,.025);
    }

    private static boolean illuminate(ServerWorld world,ServerPlayerEntity owner,BlockPos at,BlockPos backing){
        if(!WorldEditSafety.mayChange(world,at,owner)||world.captureBlockSnapshots||world.restoringBlockSnapshots
            ||world.getBlockTickScheduler().isQueued(at,LIGHT))return false;
        var original=world.getBlockState(at);
        if(!original.isOf(Blocks.AIR)&&!original.isOf(Blocks.CAVE_AIR))return false;
        var light=LIGHT.getDefaultState().with(SupporterFlareLight.CAVE,original.isOf(Blocks.CAVE_AIR));
        var snapshot=BlockSnapshot.create(world.getRegistryKey(),world,at,SupporterFlareLight.FLAGS);
        var support=world.getBlockState(backing);
        if(!world.setBlockState(at,light,SupporterFlareLight.FLAGS))return false;
        boolean accepted=false;
        try{
            var event=new BlockEvent.EntityPlaceEvent(snapshot,support,owner);
            MinecraftForge.EVENT_BUS.post(event);
            accepted=!event.isCanceled()&&world.getBlockState(at)==light;
            return accepted;
        }finally{
            // A cancellation or throwing listener must not leave the temporary block.
            if(!accepted&&world.getBlockState(at)==light)world.setBlockState(at,original,SupporterFlareLight.FLAGS);
        }
    }

    private static void tryDoor(ServerWorld world,ServerPlayerEntity owner,BlockHitResult impact){
        var at=impact.getBlockPos();
        var state=world.getBlockState(at);
        if(state.getBlock().getClass()!=DoorBlock.class||!state.isIn(BlockTags.WOODEN_DOORS)
            ||!Registries.BLOCK.getId(state.getBlock()).getNamespace().equals("minecraft")
            ||state.get(Properties.OPEN)||state.get(Properties.POWERED)||!owner.getMainHandStack().isEmpty()
            ||owner.isUsingItem()||owner.isSneaking())return;
        var half=state.get(Properties.DOUBLE_BLOCK_HALF);
        var other=half==DoubleBlockHalf.LOWER?at.up():at.down();
        if(!WorldEditSafety.mayChange(world,at,owner)||!WorldEditSafety.mayChange(world,other,owner)
            ||!owner.canInteractWithBlockAt(at,0)||state.cycle(Properties.DOUBLE_BLOCK_HALF)!=world.getBlockState(other))return;
        var eye=owner.getEyePos();
        var shape=state.getCollisionShape(world,at);
        if(shape.isEmpty())return;
        var panel=shape.getBoundingBox().offset(at).getCenter();
        if(!WorldEditSafety.loadedSegment(world,eye,panel))return;
        var visible=world.raycast(new RaycastContext(eye,panel,RaycastContext.ShapeType.COLLIDER,
            RaycastContext.FluidHandling.NONE,owner));
        if(visible.getType()!=HitResult.Type.BLOCK||!visible.getBlockPos().equals(at))return;
        for(var body:BodySpatialIndex.query(world,new Box(eye,visible.getPos()).expand(.01)))
            if(body.physicsRaycast(eye,visible.getPos()).isPresent())return;
        // Never set OPEN directly. This preserves the owner's actual Forge interaction
        // permissions, cancellation, door sound, other half and normal block updates.
        owner.interactionManager.interactBlock(owner,world,owner.getMainHandStack(),Hand.MAIN_HAND,visible);
    }
}
