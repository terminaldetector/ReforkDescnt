package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.world.geometry.OrganicMaterials;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.*;
import com.terminaldetector.drmd.forge.networking.v1.*;
import net.minecraft.block.Block;
import net.minecraft.entity.*;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.*;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.*;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.*;
import net.minecraft.world.*;
import java.util.*;

/** Server-authoritative mining/placement into a loaded moving local grid, never vanilla world edits. */
public final class BodyBlockInteraction {
    public static final int MINE=0,STOP=1,PLACE=2,USE=3,CARRY=4,RELEASE=5;
    public static final int PITCH_UP=6,PITCH_DOWN=7,YAW_LEFT=8,YAW_RIGHT=9,ROLL_LEFT=10,ROLL_RIGHT=11,SET_DOWN=12,CUT=13;
    public record Edit(UUID body,long revision,BlockPos local,int action) implements CustomPayload {
        public static final Id<Edit> ID=new Id<>(Identifier.of("drmd","body_edit"));
        public static final PacketCodec<RegistryByteBuf,Edit> CODEC=PacketCodec.of((p,b)->{
            b.writeUuid(p.body);b.writeVarLong(p.revision);b.writeBlockPos(p.local);b.writeByte(p.action);
        },b->new Edit(b.readUuid(),b.readVarLong(),b.readBlockPos(),b.readUnsignedByte()));
        public Id<? extends CustomPayload> getId(){return ID;}
    }
    public record Target(BlockBodyEntity body,BlockBodyWorldAccess.BodyHit hit) {}
    public record BodyPose(com.terminaldetector.drmd.client.portal.PortalTransform.Vec3 position,com.terminaldetector.drmd.client.portal.PortalTransform.Quat rotation) {}
    private static final class Mining {
        final Edit edit;final ItemStack tool;final net.minecraft.registry.RegistryKey<World> dimension;
        long lastPulse,lastAdvanced=Long.MIN_VALUE;double progress;
        Mining(ServerPlayerEntity p,Edit edit,long now){this.edit=edit;tool=p.getMainHandStack().copy();dimension=p.getWorld().getRegistryKey();lastPulse=now;}
    }
    private record Budget(long tick,int count) {}
    private static final Map<UUID,Budget> BUDGET=new HashMap<>();
    private static final Map<UUID,Mining> MINING=new HashMap<>();
    private static final Map<UUID,Long> LAST_ACTION=new HashMap<>();
    private BodyBlockInteraction() {}
    private static boolean creative(ServerPlayerEntity p){return p.interactionManager.getGameMode()==GameMode.CREATIVE;}
    public static void register() {
        PayloadTypeRegistry.playC2S().register(Edit.ID,Edit.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Edit.ID,(e,c)->c.server().execute(()->receive(c.player(),e)));
        ServerTickEvents.END_WORLD_TICK.register(w->{for(var p:com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem.players(w))tick(p);});
        ServerPlayConnectionEvents.DISCONNECT.register((h,s)->{MINING.remove(h.player.getUuid());LAST_ACTION.remove(h.player.getUuid());BUDGET.remove(h.player.getUuid());FragmentCarry.release(h.player.getUuid(),null);});
        ServerLifecycleEvents.SERVER_STOPPED.register(s->{MINING.clear();LAST_ACTION.clear();BUDGET.clear();FragmentCarry.clear();});
    }
    public static Optional<Target> target(PlayerEntity p,Vec3d from,Vec3d direction,double reach) {
        return target(p,from,direction,reach,b->new BodyPose(b.massPosition(),b.rotation()));
    }
    /** Player camera/network angles own interaction aim; animated LivingEntity head yaw may lag.
     * Keep the existing gravity-aware rotation-vector method, without its head interpolation. */
    public static Vec3d viewDirection(PlayerEntity player){return player.getRotationVector(player.getPitch(),player.getYaw());}
    public static Optional<Target> target(PlayerEntity p,Vec3d from,Vec3d direction,double reach,java.util.function.Function<BlockBodyEntity,BodyPose> pose) {
        if(!Double.isFinite(from.lengthSquared())||!Double.isFinite(direction.lengthSquared())||!Double.isFinite(reach)||reach<=0||reach>64||direction.lengthSquared()<1e-8)return Optional.empty();
        Vec3d to=from.add(direction.normalize().multiply(reach));
        // Shape providers may read one neighbour beyond the ray. Never generate/join an unknown volume.
        var region=new Box(from,to).expand(1);var access=com.terminaldetector.drmd.world.access.WorldAccess.of(p.getWorld());
        for(int x=MathHelper.floor(region.minX)>>4;x<=MathHelper.floor(region.maxX)>>4;x++)
        for(int y=MathHelper.floor(region.minY)>>4;y<=MathHelper.floor(region.maxY)>>4;y++)
        for(int z=MathHelper.floor(region.minZ)>>4;z<=MathHelper.floor(region.maxZ)>>4;z++) {
            var cube=new com.terminaldetector.drmd.d6.D6ChunkPos(x,y,z);
            if(com.terminaldetector.drmd.world.access.CubicAvailability.withinHeight(p.getWorld(),cube)&&!access.isVolumeAvailable(cube))return Optional.empty();
        }
        var terrain=p.getWorld().raycast(new RaycastContext(from,to,RaycastContext.ShapeType.COLLIDER,RaycastContext.FluidHandling.NONE,p));
        double limit=terrain.getType()==HitResult.Type.MISS?1:from.distanceTo(terrain.getPos())/reach;
        Target best=null;
        for(var b:BodySpatialIndex.query(p.getWorld(),new Box(from,to).expand(1))) {
            var frame=pose.apply(b);var hit=new BlockBodyWorldAccess(b).raycastBlockBody(from,to,frame.position(),frame.rotation());
            if(hit.isPresent()&&!hit.get().inside()&&hit.get().fraction()<limit-1e-7) {limit=hit.get().fraction();best=new Target(b,hit.get());}
        }
        if(best!=null)for(var e:p.getWorld().getOtherEntities(p,new Box(from,to).expand(1),e->e.canHit()&&e.isAlive()&&!e.isSpectator()&&!(e instanceof BlockBodyEntity))) {
            var hit=e instanceof com.terminaldetector.drmd.physics.PhysicsTarget t?t.physicsRaycast(from,to):e.getBoundingBox().expand(e.getTargetingMargin()).raycast(from,to);
            if(hit.isPresent()&&from.distanceTo(hit.get())<limit*reach-1e-6)return Optional.empty();
        }
        return Optional.ofNullable(best);
    }
    private static Optional<Target> validated(ServerPlayerEntity p,Edit e) {
        if(p.isSpectator()||!p.isAlive()||p.hasVehicle()||!(creative(p)||p.interactionManager.getGameMode()==GameMode.SURVIVAL))return Optional.empty();
        var target=target(p,p.getEyePos(),viewDirection(p),Math.min(16,p.getBlockInteractionRange()));
        if(target.isEmpty())return Optional.empty();var t=target.get();
        if(!t.body().getUuid().equals(e.body)||t.hit().revision()!=e.revision||!t.hit().localBlock().equals(e.local)
            ||!p.getServerWorld().canPlayerModifyAt(p,BlockPos.ofFloored(t.hit().worldPoint().x(),t.hit().worldPoint().y(),t.hit().worldPoint().z())))return Optional.empty();
        return target;
    }
    /** Only the ordinary pickaxes opt in. Special tools retain their own actions. */
    public static boolean precisionTool(ItemStack stack) {
        return !stack.isEmpty() && (stack.isOf(Items.WOODEN_PICKAXE) || stack.isOf(Items.STONE_PICKAXE)
                || stack.isOf(Items.IRON_PICKAXE) || stack.isOf(Items.GOLDEN_PICKAXE)
                || stack.isOf(Items.DIAMOND_PICKAXE) || stack.isOf(Items.NETHERITE_PICKAXE));
    }

    private static boolean precisionMode(ServerPlayerEntity p, Target target) {
        return p.isSneaking() && precisionTool(p.getMainHandStack())
                && BlockBodyEntity.canCutMaterial(target.body().getLocalBlock(target.hit().localBlock()));
    }

    public static boolean receive(ServerPlayerEntity p,Edit e) {
        if(!p.getServer().isOnThread()||e.action<0||e.action>CUT)return false;
        if(e.action==RELEASE)return FragmentCarry.release(p.getUuid(),e.body);
        if(e.action==STOP){MINING.remove(p.getUuid());return true;}
        // Cancellation precedes validation. Even a stale cut must stop an outstanding full-block mine.
        if (e.action==CUT) MINING.remove(p.getUuid());
        long now=p.getServer().getTicks();var budget=BUDGET.get(p.getUuid());
        int count=budget!=null&&budget.tick()==now?budget.count():0;if(count>=4)return false;
        BUDGET.put(p.getUuid(),new Budget(now,count+1));
        if(e.action==SET_DOWN)return FragmentCarry.setDown(p,e);
        // A rotation can only address an existing grip. Never treat a rejected turn as a block edit.
        if(e.action>=PITCH_UP&&e.action<=ROLL_RIGHT)return FragmentCarry.turn(p,e);
        if(e.action==CARRY && FragmentCarry.pulse(p,e))return true;
        var target=validated(p,e);if(target.isEmpty())return false;
        if(e.action==CARRY) {
            if(!FragmentCarry.begin(p,target.get(),e))return false;
            MINING.remove(p.getUuid());
            return true;
        }
        FragmentCarry.release(p.getUuid(),null);
        if(e.action==USE){if(now-LAST_ACTION.getOrDefault(p.getUuid(),Long.MIN_VALUE/2)<4)return false;var t=target.get();boolean used=t.body().useLocalBlock(p,t.hit().localBlock());if(used){LAST_ACTION.put(p.getUuid(),now);MINING.remove(p.getUuid());}return used;}
        if(e.action==MINE && precisionMode(p,target.get())) {
            MINING.remove(p.getUuid());
            return false;
        }
        if(e.action==MINE&&!creative(p)) {
            var old=MINING.get(p.getUuid());
            if(old==null||!old.edit.equals(e)||!ItemStack.areItemsAndComponentsEqual(old.tool,p.getMainHandStack()))MINING.put(p.getUuid(),new Mining(p,e,now));
            else old.lastPulse=now;return true;
        }
        if(now-LAST_ACTION.getOrDefault(p.getUuid(),Long.MIN_VALUE/2)<4)return false;
        boolean edited=switch(e.action) {
            case MINE -> breakBlock(p,target.get());
            case CUT -> chisel(p,target.get());
            case PLACE -> place(p,target.get());
            default -> false;
        };
        if(edited){LAST_ACTION.put(p.getUuid(),now);MINING.remove(p.getUuid());}return edited;
    }
    public static void tick(ServerPlayerEntity p) {
        FragmentCarry.tick(p);
        var mine=MINING.get(p.getUuid());if(mine==null)return;
        long now=p.getServer().getTicks();if(mine.lastAdvanced==now)return;mine.lastAdvanced=now;
        if(p.getServer().getTicks()-mine.lastPulse>4||p.getWorld().getRegistryKey()!=mine.dimension
            ||!ItemStack.areItemsAndComponentsEqual(mine.tool,p.getMainHandStack())){MINING.remove(p.getUuid());return;}
        var target=validated(p,mine.edit);if(target.isEmpty() || precisionMode(p,target.get())){MINING.remove(p.getUuid());return;}
        var state=OrganicMaterials.materialSource(target.get().body().getLocalBlock(mine.edit.local));
        float hardness=state.getHardness(p.getWorld(),BlockPos.ofFloored(p.getPos()));
        if(hardness<0){MINING.remove(p.getUuid());return;}
        mine.progress+=hardness==0?1:p.getBlockBreakingSpeed(state)/hardness/(p.canHarvest(state)?30:100);
        if(mine.progress>=1){breakBlock(p,target.get());MINING.remove(p.getUuid());}
    }
    /** The edit packet carries intent only. Compute the voxel from this tick's validated ray. */
    private static boolean chisel(ServerPlayerEntity p, Target t) {
        if (!precisionMode(p,t) || p.isUsingItem() || !p.getAbilities().allowModifyWorld
                || DescentPlayerData.get(p).isEnabled()) return false;
        var hit = t.hit();
        var local = hit.localBlock();
        var tool = p.getMainHandStack();
        var state = OrganicMaterials.materialSource(t.body().getLocalBlock(local));
        if (!creative(p) && !p.canHarvest(state)) return false;
        var cut = t.body().localCut(local);
        long occupied = cut == null ? MicroGrid.FULL : cut.mask();
        var ray = viewDirection(p);
        var direction = t.body().rotation().inverse().rotate(new Vec3(ray.x, ray.y, ray.z));
        var point = hit.localPoint().minus(new Vec3(local.getX(),local.getY(),local.getZ()));
        long bit = HullChisel.select(point, hit.localNormal(), direction, occupied);
        if (bit == 0 || t.body().shapeRevision() != hit.revision()) return false;
        // An empty cell uses the existing local removal transaction. Its partial mask suppresses loot.
        if (occupied == bit) return breakBlock(p,t);
        if (!new BlockBodyWorldAccess(t.body()).cutLocalBlock(local, hit.revision(), bit)) return false;
        if (!creative(p)) tool.damage(1,p,EquipmentSlot.MAINHAND);
        return true;
    }

    private static boolean breakBlock(ServerPlayerEntity p,Target t) {
        var state=t.body().getLocalBlock(t.hit().localBlock());var tool=p.getMainHandStack();
        if(BodyLocalDoors.supports(state)){
            var pair=BodyLocalDoors.pair(t.body(),t.hit().localBlock());
            if(pair.isPresent()&&!BodyLocalDoors.canModify(p,t.body(),List.of(pair.get().lower(),pair.get().upper())))return false;
            state=BodyLocalDoors.dropState(t.body(),t.hit().localBlock());
        }
        state=OrganicMaterials.materialSource(state);
        var at=new Vec3d(t.hit().worldPoint().x(),t.hit().worldPoint().y(),t.hit().worldPoint().z());
        // A partial masonry cell has no whole-block item equivalent. Mining consumes the
        // remainder as fines, just like the same rigid cut after landing in the world.
        var drops=t.body().localCut(t.hit().localBlock())==null&&!creative(p)&&p.canHarvest(state)&&p.getWorld().getGameRules().getBoolean(GameRules.DO_TILE_DROPS)
            ?Block.getDroppedStacks(state,p.getServerWorld(),BlockPos.ofFloored(at),null,p,tool):List.<ItemStack>of();
        Vec3d velocity=t.body().surfaceVelocityAt(at).multiply(.05);
        if(!new BlockBodyWorldAccess(t.body()).breakLocalBlock(t.hit().localBlock()))return false;
        if(!creative(p)&&state.getHardness(p.getWorld(),BlockPos.ofFloored(at))>0&&tool.isDamageable())tool.damage(1,p,EquipmentSlot.MAINHAND);
        for(var stack:drops)if(!stack.isEmpty()) {var item=new ItemEntity(p.getWorld(),at.x,at.y,at.z,stack);item.setVelocity(velocity);item.setToDefaultPickupDelay();p.getWorld().spawnEntity(item);}
        return true;
    }
    private static boolean place(ServerPlayerEntity p,Target t) {
        var stack=p.getMainHandStack();if(!(stack.getItem() instanceof BlockItem item)||stack.isEmpty())return false;
        var state=item.getBlock().getDefaultState();
        // Orient existing vanilla pillar states in the local grid; world UP cannot orient a ship log.
        if(state.contains(net.minecraft.state.property.Properties.AXIS))state=state.with(net.minecraft.state.property.Properties.AXIS,t.hit().localFace().getAxis());
        state=OrganicMaterials.forConstruction(p.getServerWorld(),state);
        if(state.getBlock() instanceof com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingBlock||state.getBlock() instanceof com.terminaldetector.drmd.world.contraption.mechanism.MountedWeaponBlock)state=state.with(net.minecraft.state.property.Properties.FACING,t.hit().localFace());
        if(state.isOf(net.minecraft.block.Blocks.LEVER)){
            var face=t.hit().localFace();
            state=state.with(net.minecraft.state.property.Properties.BLOCK_FACE,face==net.minecraft.util.math.Direction.UP?net.minecraft.block.enums.BlockFace.FLOOR:face==net.minecraft.util.math.Direction.DOWN?net.minecraft.block.enums.BlockFace.CEILING:net.minecraft.block.enums.BlockFace.WALL);
            if(face.getAxis().isHorizontal())state=state.with(net.minecraft.state.property.Properties.HORIZONTAL_FACING,face);
        }
        var position=t.hit().localBlock().offset(t.hit().localFace());
        if(BodyLocalDoors.supports(state)){
            if(!BodyLocalDoors.canModify(p,t.body(),List.of(position,position.up())))return false;
            state=BodyLocalDoors.placementState(state,t.body(),viewDirection(p));
        }
        if(!new BlockBodyWorldAccess(t.body()).placeLocalBlock(position,state))return false;
        if(!creative(p)){stack.decrement(1);p.getInventory().markDirty();}return true;
    }
}
