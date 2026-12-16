package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.reactor.ReactorControlBlock;
import com.terminaldetector.drmd.world.reactor.ReactorPartBlock;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.WorldChisel;
import com.terminaldetector.drmd.world.geometry.TerrainReach;
import com.terminaldetector.drmd.world.micro.RubbleRecovery;
import com.terminaldetector.drmd.world.mega.UfoControlSystem;
import net.minecraft.block.BlockState;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.state.property.Properties;
import net.minecraft.util.hit.BlockHitResult;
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

/** Server-authoritative interaction with a moving grid or the first visible terrain cell. */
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
    /** Personal flight has a different authoritative aim and may cross a portal
     * without changing dimensions. Never reinterpret a delayed walking click in flight. */
    public record FlightEdit(Identifier dimension, int portalEpoch, Edit edit) implements CustomPayload {
        public static final Id<FlightEdit> ID = new Id<>(Identifier.of("drmd","flight_body_edit"));
        public static final PacketCodec<RegistryByteBuf,FlightEdit> CODEC = PacketCodec.of((p,b)->{
            b.writeIdentifier(p.dimension);
            b.writeVarInt(p.portalEpoch);
            Edit.CODEC.encode(b,p.edit);
        }, b -> new FlightEdit(b.readIdentifier(), b.readVarInt(), Edit.CODEC.decode(b)));
        public Id<? extends CustomPayload> getId() { return ID; }
    }
    /** An absent owner means terrain. Keep all three coordinate axes at full precision in cubic worlds.
     * No client-provided ray, face, mask, or material participates in the edit. */
    public record Precision(Identifier dimension, boolean flight, int portalEpoch, UUID body,
                            BlockPos cell, long revision) implements CustomPayload {
        public static final Id<Precision> ID = new Id<>(Identifier.of("drmd","precision_cut"));
        public static final PacketCodec<RegistryByteBuf,Precision> CODEC = PacketCodec.of((p,b)->{
            b.writeIdentifier(p.dimension);
            b.writeBoolean(p.flight);
            b.writeVarInt(p.portalEpoch);
            b.writeBoolean(p.body != null);
            if (p.body != null) b.writeUuid(p.body);
            b.writeInt(p.cell.getX());
            b.writeInt(p.cell.getY());
            b.writeInt(p.cell.getZ());
            b.writeVarLong(p.revision);
        }, b -> new Precision(b.readIdentifier(), b.readBoolean(), b.readVarInt(),
                b.readBoolean() ? b.readUuid() : null,
                new BlockPos(b.readInt(), b.readInt(), b.readInt()), b.readVarLong()));
        public Id<? extends CustomPayload> getId() { return ID; }
    }

    public record Sight(Target body, BlockHitResult terrain) {
        private static final Sight MISS = new Sight(null, null);
    }
    public record Target(BlockBodyEntity body,BlockBodyWorldAccess.BodyHit hit) {}
    public record BodyPose(com.terminaldetector.drmd.client.portal.PortalTransform.Vec3 position,com.terminaldetector.drmd.client.portal.PortalTransform.Quat rotation) {}
    private static final class Mining {
        final Edit edit;final FlightEdit flight;final ItemStack tool;final net.minecraft.registry.RegistryKey<World> dimension;
        long lastPulse,lastAdvanced=Long.MIN_VALUE;double progress;
        Mining(ServerPlayerEntity p,Edit edit,FlightEdit flight,long now){this.edit=edit;this.flight=flight;tool=p.getMainHandStack().copy();dimension=p.getWorld().getRegistryKey();lastPulse=now;}
    }
    private record Budget(long tick,int count) {}
    private static final Map<UUID,Budget> BUDGET=new HashMap<>();
    private static final Map<UUID,Mining> MINING=new HashMap<>();
    private static final Map<UUID,Long> LAST_ACTION=new HashMap<>();
    private BodyBlockInteraction() {}
    private static boolean creative(ServerPlayerEntity p){return p.interactionManager.getGameMode()==GameMode.CREATIVE;}
    public static void register() {
        PartGrip.register();
        FragmentCarry.register();
        PayloadTypeRegistry.playC2S().register(Edit.ID,Edit.CODEC);
        PayloadTypeRegistry.playS2C().register(Edit.ID,Edit.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Edit.ID,(e,c)->c.server().execute(()->receive(c.player(),e)));
        PayloadTypeRegistry.playC2S().register(FlightEdit.ID,FlightEdit.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(FlightEdit.ID,(e,c)->c.server().execute(()->receiveFlight(c.player(),e)));
        PayloadTypeRegistry.playC2S().register(Precision.ID, Precision.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Precision.ID,(e,c)->c.server().execute(()->receivePrecision(c.player(),e)));
        ServerTickEvents.END_WORLD_TICK.register(w->{for(var p:com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem.players(w))tick(p);});
        ServerPlayConnectionEvents.DISCONNECT.register((h,s)->{MINING.remove(h.player.getUuid());LAST_ACTION.remove(h.player.getUuid());BUDGET.remove(h.player.getUuid());FragmentCarry.release(h.player.getUuid(),null);PartGrip.release(h.player.getUuid());});
        ServerLifecycleEvents.SERVER_STOPPED.register(s->{MINING.clear();LAST_ACTION.clear();BUDGET.clear();FragmentCarry.clear();PartGrip.clear();});
    }
    public static Optional<Target> target(PlayerEntity p,Vec3d from,Vec3d direction,double reach) {
        return target(p,from,direction,reach,b->new BodyPose(b.massPosition(),b.rotation()));
    }
    /** Player camera/network angles own interaction aim; animated LivingEntity head yaw may lag.
     * A rolled pilot follows the same authoritative ray on the initial hit
     * and when the door, hatch or terminal independently revalidates the interaction. */
    public static Vec3d viewDirection(PlayerEntity player) {
        if (player instanceof ServerPlayerEntity) {
            var data=DescentPlayerData.get(player);
            if (data.isEnabled() && data.hasShipAttitude()) return data.shipForward(player);
        }
        return player.getRotationVector(player.getPitch(),player.getYaw());
    }

    public static boolean flightMiningTool(ItemStack stack) {
        return precisionTool(stack) || !stack.isEmpty() && stack.getItem() instanceof BlockItem;
    }
    public static Optional<Target> target(PlayerEntity p,Vec3d from,Vec3d direction,double reach,java.util.function.Function<BlockBodyEntity,BodyPose> pose) {
        return Optional.ofNullable(sight(p,from,direction,reach,pose,false).body());
    }

    /** The same closest contact drives client intent and server validation. A blocked or unknown
     * ray must never fall through to a second, independent query for a block behind the obstacle. */
    public static Sight sight(PlayerEntity p, Vec3d from, Vec3d direction, double reach,
                              java.util.function.Function<BlockBodyEntity,BodyPose> pose, boolean includeTerrain) {
        if(!Double.isFinite(from.lengthSquared())||!Double.isFinite(direction.lengthSquared())||!Double.isFinite(reach)||reach<=0||reach>64||direction.lengthSquared()<1e-8)return Sight.MISS;
        Vec3d to=from.add(direction.normalize().multiply(reach));
        // Shape providers may read one neighbour beyond the ray. Never generate/join an unknown volume.
        var region=new Box(from,to).expand(1);var access=com.terminaldetector.drmd.world.access.WorldAccess.of(p.getWorld());
        boolean overhangs=includeTerrain && !com.terminaldetector.drmd.world.level.WorldModeAuthority.isVanilla(p.getWorld());
        var checked=overhangs ? region.expand(1) : region;
        for(int x=MathHelper.floor(checked.minX)>>4;x<=MathHelper.floor(checked.maxX)>>4;x++)
        for(int y=MathHelper.floor(checked.minY)>>4;y<=MathHelper.floor(checked.maxY)>>4;y++)
        for(int z=MathHelper.floor(checked.minZ)>>4;z<=MathHelper.floor(checked.maxZ)>>4;z++) {
            var cube=new com.terminaldetector.drmd.d6.D6ChunkPos(x,y,z);
            if(com.terminaldetector.drmd.world.access.CubicAvailability.withinHeight(p.getWorld(),cube)&&!access.isVolumeAvailable(cube))return Sight.MISS;
        }
        var ray=new RaycastContext(from,to,RaycastContext.ShapeType.COLLIDER,RaycastContext.FluidHandling.NONE,p);
        var terrain=p.getWorld().raycast(ray);
        if (overhangs) terrain=TerrainReach.nearer(p.getWorld(),ray,terrain);
        double limit=terrain.getType()==HitResult.Type.MISS?1:from.distanceTo(terrain.getPos())/reach;
        Target best=null;
        for(var b:BodySpatialIndex.query(p.getWorld(),region)) {
            var frame=pose.apply(b);var hit=new BlockBodyWorldAccess(b).raycastBlockBody(from,to,frame.position(),frame.rotation());
            if(includeTerrain && hit.isPresent() && hit.get().inside())return Sight.MISS;
            if(hit.isPresent()&&!hit.get().inside()&&hit.get().fraction()<limit-1e-7) {limit=hit.get().fraction();best=new Target(b,hit.get());}
        }
        boolean terrainVisible = includeTerrain && terrain.getType()==HitResult.Type.BLOCK && !terrain.isInsideBlock();
        if(best!=null || terrainVisible)for(var e:p.getWorld().getOtherEntities(p,region,e->e.canHit()&&e.isAlive()&&!e.isSpectator()&&!(e instanceof BlockBodyEntity))) {
            var hit=e instanceof com.terminaldetector.drmd.physics.PhysicsTarget t?t.physicsRaycast(from,to):e.getBoundingBox().expand(e.getTargetingMargin()).raycast(from,to);
            if(hit.isPresent()&&from.distanceTo(hit.get())<limit*reach-1e-6)return Sight.MISS;
        }
        if (best != null) return new Sight(best,null);
        return terrainVisible ? new Sight(null,terrain) : Sight.MISS;
    }
    private static Optional<Target> validated(ServerPlayerEntity p,Edit e,FlightEdit flight) {
        if(p.isSpectator()||!p.isAlive()||p.hasVehicle()||!(creative(p)||p.interactionManager.getGameMode()==GameMode.SURVIVAL))return Optional.empty();
        var data=DescentPlayerData.get(p);
        if (data.isEnabled()!=(flight!=null)) return Optional.empty();
        var held=p.getMainHandStack();
        if (flight!=null) {
            if (!data.hasShipAttitude() || UfoControlSystem.controls(p) || p.isUsingItem() || p.isSleeping()
                    || !p.getAbilities().allowModifyWorld || data.portalEpoch()!=flight.portalEpoch()
                    || !p.getWorld().getRegistryKey().getValue().equals(flight.dimension())) return Optional.empty();
            boolean allowed=switch(e.action){
                case MINE -> flightMiningTool(held);
                case PLACE -> !held.isEmpty() && held.getItem() instanceof BlockItem;
                case USE -> held.isEmpty() || held.isOf(ModWorldBlocks.MECHANISM_WRENCH);
                default -> false;
            };
            if(!allowed)return Optional.empty();
        }
        var target=target(p,p.getEyePos(),viewDirection(p),Math.min(16,p.getBlockInteractionRange()));
        if(target.isEmpty())return Optional.empty();var t=target.get();
        if(flight!=null && e.action==USE && !t.body().canUseLocalBlock(t.hit().localBlock(),held))return Optional.empty();
        if(!t.body().getUuid().equals(e.body)||t.hit().revision()!=e.revision||!t.hit().localBlock().equals(e.local)
            ||!p.getServerWorld().canPlayerModifyAt(p,BlockPos.ofFloored(t.hit().worldPoint().x(),t.hit().worldPoint().y(),t.hit().worldPoint().z())))return Optional.empty();
        return target;
    }
    /** Keep tools with special interactions out of precision mode. */
    private static boolean pick(ItemStack stack) {
        return stack.isOf(Items.WOODEN_PICKAXE) || stack.isOf(Items.STONE_PICKAXE)
                || stack.isOf(Items.IRON_PICKAXE) || stack.isOf(Items.GOLDEN_PICKAXE)
                || stack.isOf(Items.DIAMOND_PICKAXE) || stack.isOf(Items.NETHERITE_PICKAXE);
    }

    private static boolean axe(ItemStack stack) {
        return stack.isOf(Items.WOODEN_AXE) || stack.isOf(Items.STONE_AXE)
                || stack.isOf(Items.IRON_AXE) || stack.isOf(Items.GOLDEN_AXE)
                || stack.isOf(Items.DIAMOND_AXE) || stack.isOf(Items.NETHERITE_AXE);
    }

    private static boolean shovel(ItemStack stack) {
        return stack.isOf(Items.WOODEN_SHOVEL) || stack.isOf(Items.STONE_SHOVEL)
                || stack.isOf(Items.IRON_SHOVEL) || stack.isOf(Items.GOLDEN_SHOVEL)
                || stack.isOf(Items.DIAMOND_SHOVEL) || stack.isOf(Items.NETHERITE_SHOVEL);
    }

    public static boolean precisionTool(ItemStack stack) {
        return !stack.isEmpty() && (pick(stack) || axe(stack) || shovel(stack));
    }

    public static boolean precisionTool(ItemStack stack, BlockState material) {
        if (stack.isEmpty() || material==null) return false;
        var source=OrganicMaterials.materialSource(material);
        if (CarvedBlock.timber(source)) return axe(stack);
        return source.isIn(net.minecraft.registry.tag.BlockTags.SHOVEL_MINEABLE) ? shovel(stack) : pick(stack);
    }

    public static boolean precisionTarget(PlayerEntity p, Target target) {
        var block = target.body().getLocalBlock(target.hit().localBlock());
        return BlockBodyEntity.canCutMaterial(block) && precisionTool(p.getMainHandStack(),block);
    }

    private static boolean precisionMode(ServerPlayerEntity p, Target target) {
        return p.isSneaking() && precisionTarget(p,target);
    }

    static boolean admit(ServerPlayerEntity p,long now) {
        var budget=BUDGET.get(p.getUuid());
        int count=budget!=null&&budget.tick()==now?budget.count():0;
        if(count>=4)return false;
        BUDGET.put(p.getUuid(),new Budget(now,count+1));
        return true;
    }

    public static boolean receivePrecision(ServerPlayerEntity p, Precision intent) {
        if (!p.getServer().isOnThread()) return false;
        // Cancellation precedes validation. Even a stale cut stops an outstanding full-block mine.
        MINING.remove(p.getUuid());
        long now=p.getServer().getTicks();
        if (!admit(p,now) || now-LAST_ACTION.getOrDefault(p.getUuid(),Long.MIN_VALUE/2)<4) return false;
        var data=DescentPlayerData.get(p);
        var tool=p.getMainHandStack();
        if (p.isSpectator() || !p.isAlive() || p.hasVehicle() || p.isUsingItem() || UfoControlSystem.controls(p)
                || !p.getAbilities().allowModifyWorld || !precisionTool(tool)
                || !(creative(p) || p.interactionManager.getGameMode()==GameMode.SURVIVAL)
                || !p.getWorld().getRegistryKey().getValue().equals(intent.dimension())
                || intent.flight()!=data.isEnabled() || intent.portalEpoch()!=data.portalEpoch()
                || (intent.flight() ? !data.hasShipAttitude() : !p.isSneaking())) return false;
        var ray=intent.flight() ? data.shipForward(p) : viewDirection(p);
        var hit=sight(p,p.getEyePos(),ray,Math.min(16,p.getBlockInteractionRange()),
                b->new BodyPose(b.massPosition(),b.rotation()),true);
        if (intent.body()==null) {
            var terrain=hit.terrain();
            if (terrain==null || !terrain.getBlockPos().equals(intent.cell())
                    || !p.getServerWorld().canPlayerModifyAt(p,intent.cell())
                    || !WorldChisel.toolMatches(p,intent.cell())
                    || !WorldChisel.cut(p,terrain,ray,intent.revision())) return false;
            if (!creative(p)) tool.damage(1,p,EquipmentSlot.MAINHAND);
        } else {
            var target=hit.body();
            if (target==null || !target.body().getUuid().equals(intent.body())
                    || target.hit().revision()!=intent.revision() || !target.hit().localBlock().equals(intent.cell())
                    || !precisionTarget(p,target)) return false;
            var point=target.hit().worldPoint();
            if (!p.getServerWorld().canPlayerModifyAt(p,BlockPos.ofFloored(point.x(),point.y(),point.z()))
                    || !chisel(p,target,ray)) return false;
        }
        FragmentCarry.release(p.getUuid(),null);
        LAST_ACTION.put(p.getUuid(),now);
        return true;
    }

    public static boolean receive(ServerPlayerEntity p,Edit e) {
        return receive(p,e,null);
    }
    public static boolean receiveFlight(ServerPlayerEntity p,FlightEdit flight) {
        var e=flight.edit();
        if(e.action!=MINE && e.action!=PLACE && e.action!=USE)return false;
        return receive(p,e,flight);
    }
    private static boolean receive(ServerPlayerEntity p,Edit e,FlightEdit flight) {
        if(!p.getServer().isOnThread()||e.action<0||e.action>CUT)return false;
        if(e.action==RELEASE)return FragmentCarry.release(p.getUuid(),e.body);
        if(e.action==STOP){MINING.remove(p.getUuid());return true;}
        if(e.action==CUT)return receivePrecision(p,new Precision(p.getWorld().getRegistryKey().getValue(),
                false,DescentPlayerData.get(p).portalEpoch(),e.body,e.local,e.revision));
        long now=p.getServer().getTicks();
        if(!admit(p,now))return false;
        if(e.action==SET_DOWN)return FragmentCarry.setDown(p,e);
        // A rotation can only address an existing grip. Never treat a rejected turn as a block edit.
        if(e.action>=PITCH_UP&&e.action<=ROLL_RIGHT)return FragmentCarry.turn(p,e);
        if(e.action==CARRY && FragmentCarry.pulse(p,e))return true;
        var target=validated(p,e,flight);if(target.isEmpty())return false;
        if(e.action==CARRY) {
            if(!FragmentCarry.begin(p,target.get(),e))return false;
            MINING.remove(p.getUuid());
            return true;
        }
        FragmentCarry.release(p.getUuid(),null);
        if(e.action==USE){if(now-LAST_ACTION.getOrDefault(p.getUuid(),Long.MIN_VALUE/2)<4)return false;var t=target.get();boolean used=t.body().useLocalBlock(p,t.hit().localBlock());if(used){LAST_ACTION.put(p.getUuid(),now);MINING.remove(p.getUuid());}return used;}
        if(e.action==MINE && flight==null && precisionMode(p,target.get())) {
            MINING.remove(p.getUuid());
            return false;
        }
        if(e.action==MINE&&!creative(p)) {
            var old=MINING.get(p.getUuid());
            if(old==null||!old.edit.equals(e)||!Objects.equals(old.flight,flight)||!ItemStack.areItemsAndComponentsEqual(old.tool,p.getMainHandStack()))MINING.put(p.getUuid(),new Mining(p,e,flight,now));
            else old.lastPulse=now;return true;
        }
        if(now-LAST_ACTION.getOrDefault(p.getUuid(),Long.MIN_VALUE/2)<4)return false;
        boolean edited=switch(e.action) {
            case MINE -> breakBlock(p,target.get());
            case PLACE -> place(p,target.get());
            default -> false;
        };
        if(edited){LAST_ACTION.put(p.getUuid(),now);MINING.remove(p.getUuid());}return edited;
    }
    /** Called only when a stationary shard is ready to change owners.
     * Stale clicks and mining a previous shape must not keep debris awake. */
    static boolean mining(BlockBodyEntity body, ServerWorld world) {
        long now = world.getServer().getTicks();
        for (var mine : MINING.values()) {
            if (mine.dimension == world.getRegistryKey() && mine.edit.body().equals(body.getUuid())
                    && mine.edit.revision() == body.shapeRevision() && now - mine.lastPulse <= 4
                    && mine.progress > 0) return true;
        }
        return false;
    }

    public static void tick(ServerPlayerEntity p) {
        FragmentCarry.tick(p);
        PartGrip.tick(p);
        var mine=MINING.get(p.getUuid());if(mine==null)return;
        long now=p.getServer().getTicks();if(mine.lastAdvanced==now)return;mine.lastAdvanced=now;
        if(p.getServer().getTicks()-mine.lastPulse>4||p.getWorld().getRegistryKey()!=mine.dimension
            ||!ItemStack.areItemsAndComponentsEqual(mine.tool,p.getMainHandStack())){MINING.remove(p.getUuid());return;}
        var target=validated(p,mine.edit,mine.flight);if(target.isEmpty() || mine.flight==null && precisionMode(p,target.get())){MINING.remove(p.getUuid());return;}
        var state=OrganicMaterials.materialSource(target.get().body().getLocalBlock(mine.edit.local));
        float hardness=state.getHardness(p.getWorld(),BlockPos.ofFloored(p.getPos()));
        if(hardness<0){MINING.remove(p.getUuid());return;}
        mine.progress+=hardness==0?1:p.getBlockBreakingSpeed(state)/hardness/(p.canHarvest(state)?30:100);
        if(mine.progress>=1){breakBlock(p,target.get());MINING.remove(p.getUuid());}
    }
    /** The edit packet carries intent only. Compute the voxel from this tick's validated ray. */
    private static boolean chisel(ServerPlayerEntity p, Target t, Vec3d ray) {
        var hit = t.hit();
        var local = hit.localBlock();
        var tool = p.getMainHandStack();
        var state = OrganicMaterials.materialSource(t.body().getLocalBlock(local));
        if (!creative(p) && !p.canHarvest(state)) return false;
        var cut = t.body().localCut(local);
        long occupied = cut == null ? MicroGrid.FULL : cut.mask();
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
        // Authored cuts give no full-block item. An intact loose heap instead
        // contributes exactly its surviving volume to the player's material balance.
        var cut=t.body().localCut(t.hit().localBlock());
        var rubble=cut==null?null:RubbleRecovery.captureMoving(p,t.body(),t.hit().localBlock(),t.hit().revision());
        var drops=cut==null&&!creative(p)&&p.canHarvest(state)&&p.getWorld().getGameRules().getBoolean(GameRules.DO_TILE_DROPS)
            ?Block.getDroppedStacks(state,p.getServerWorld(),BlockPos.ofFloored(at),null,p,tool):List.<ItemStack>of();
        Vec3d velocity=t.body().surfaceVelocityAt(at).multiply(.05);
        if(!new BlockBodyWorldAccess(t.body()).breakLocalBlock(t.hit().localBlock()))return false;
        if(rubble!=null)drops=rubble.redeem(p.getServerWorld(),BlockPos.ofFloored(at));
        if(!creative(p)&&state.getHardness(p.getWorld(),BlockPos.ofFloored(at))>0&&tool.isDamageable())tool.damage(1,p,EquipmentSlot.MAINHAND);
        for(var stack:drops)if(!stack.isEmpty()) {var item=new ItemEntity(p.getWorld(),at.x,at.y,at.z,stack);item.setVelocity(velocity);item.setToDefaultPickupDelay();p.getWorld().spawnEntity(item);}
        return true;
    }
    private static boolean place(ServerPlayerEntity p,Target t) {
        var stack=p.getMainHandStack();if(!(stack.getItem() instanceof BlockItem item)||stack.isEmpty())return false;
        var state=item.getBlock().getDefaultState();
        if (state.isOf(ModWorldBlocks.SHIP_CONTROL_CORE)
                && t.body().getLocalBlock(t.hit().localBlock()).getBlock() instanceof ReactorPartBlock)
            state=state.with(ReactorControlBlock.LINKED,true);
        // Orient existing vanilla pillar states in the local grid; world UP cannot orient a ship log.
        if(state.contains(net.minecraft.state.property.Properties.AXIS))state=state.with(net.minecraft.state.property.Properties.AXIS,t.hit().localFace().getAxis());
        state=OrganicMaterials.forConstruction(p.getServerWorld(),state);
        if(state.isOf(ModWorldBlocks.SHIP_CAMERA)||state.getBlock() instanceof com.terminaldetector.drmd.world.contraption.mechanism.MechanicalBearingBlock||state.getBlock() instanceof com.terminaldetector.drmd.world.contraption.mechanism.MountedWeaponBlock)state=state.with(net.minecraft.state.property.Properties.FACING,t.hit().localFace());
        if(state.isOf(net.minecraft.block.Blocks.LEVER)){
            var face=t.hit().localFace();
            state=state.with(net.minecraft.state.property.Properties.BLOCK_FACE,face==net.minecraft.util.math.Direction.UP?net.minecraft.block.enums.BlockFace.FLOOR:face==net.minecraft.util.math.Direction.DOWN?net.minecraft.block.enums.BlockFace.CEILING:net.minecraft.block.enums.BlockFace.WALL);
            if(face.getAxis().isHorizontal())state=state.with(net.minecraft.state.property.Properties.HORIZONTAL_FACING,face);
        }
        if (BodyLocalHatches.supports(state) || BodyLocalGates.supports(state)
                || state.getBlock() instanceof StairsBlock || state.getBlock() instanceof SlabBlock) {
            var face=t.hit().localFace();
            var look=t.body().rotation().inverse().rotate(
                    com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem.pure(viewDirection(p)));
            var facing=look.x()*look.x()+look.z()*look.z()>1e-8
                    ? Direction.getFacing(look.x(),0,look.z()) : Direction.NORTH;
            // A hit on a lateral face chooses the half in local Y, even after a roll.
            boolean top=face==Direction.DOWN || face.getAxis().isHorizontal()
                    && t.hit().localPoint().y()-t.hit().localBlock().getY()>.5;
            if (state.getBlock() instanceof SlabBlock)
                state=state.with(Properties.SLAB_TYPE,top?SlabType.TOP:SlabType.BOTTOM);
            else {
                if (BodyLocalHatches.supports(state)) facing=face.getAxis().isHorizontal()?face:facing.getOpposite();
                state=state.with(Properties.HORIZONTAL_FACING,facing);
                if (state.contains(Properties.BLOCK_HALF))
                    state=state.with(Properties.BLOCK_HALF,top?BlockHalf.TOP:BlockHalf.BOTTOM);
            }
        }
        var position=t.hit().localBlock().offset(t.hit().localFace());
        if(!BodyLocalDoors.canModify(p,t.body(),List.of(position)))return false;
        if(BodyLocalDoors.supports(state)){
            if(!BodyLocalDoors.canModify(p,t.body(),List.of(position,position.up())))return false;
            state=BodyLocalDoors.placementState(state,t.body(),viewDirection(p));
        }
        if(!new BlockBodyWorldAccess(t.body()).placeLocalBlock(position,state))return false;
        if(!creative(p)){stack.decrement(1);p.getInventory().markDirty();}return true;
    }
}
