package com.terminaldetector.drmd.world.contraption.mechanism;

import com.terminaldetector.drmd.client.portal.PortalTransform;
import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.physics.collision.BodyJointConstraint;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.*;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerLifecycleEvents;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.BlockState;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.math.*;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;
import java.util.*;

/** Player-built mechanisms use material blocks and the existing persistent D6 joints.
 * No controller entity, duplicate rigid body, automatic turret blueprint or pose snapping. */
public final class MechanicalBearingSystem {
    public static final double MAX_SPEED=.6,MAX_TORQUE=40;
    public static final double MAX_LINEAR_SPEED=.6,MAX_LINEAR_FORCE=40,LINEAR_TRAVEL=2;
    private static final Vec3 X=new Vec3(1,0,0);
    private record Selection(RegistryKey<World> world,long tick,BlockPos corner,UUID body,BlockPos cell,long revision){}
    private static final Map<UUID,Selection> SELECTIONS=new HashMap<>();
    private MechanicalBearingSystem(){}
    public static void register(){
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->SELECTIONS.remove(handler.player.getUuid()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server->SELECTIONS.clear());
    }
    private static boolean eligible(ServerPlayerEntity player){
        var mode=player.interactionManager.getGameMode();
        return player.getServer().isOnThread()&&player.isAlive()&&!player.hasVehicle()
            &&(mode==GameMode.CREATIVE||mode==GameMode.SURVIVAL)&&player.getMainHandStack().isOf(ModWorldBlocks.MECHANISM_WRENCH);
    }
    private static Selection pending(ServerPlayerEntity player){
        var selected=SELECTIONS.remove(player.getUuid());
        return selected!=null&&selected.world()==player.getWorld().getRegistryKey()
            &&player.getServer().getTicks()-selected.tick()>=0&&player.getServer().getTicks()-selected.tick()<=600?selected:null;
    }
    private static void message(ServerPlayerEntity player,String key){player.sendMessage(Text.translatable("message.drmd.mechanism."+key),true);}
    public static boolean usable(BlockState state){return state.getBlock() instanceof MechanicalBearingBlock;}
    private static boolean isDrive(BlockState state){return state.isOf(ModWorldBlocks.ROTARY_DRIVE)||state.isOf(ModWorldBlocks.LINEAR_DRIVE);}
    private static boolean bearing(BlockState state,BodyJointConstraint.Kind kind){
        return state.isOf(kind==BodyJointConstraint.Kind.SLIDER
                ? ModWorldBlocks.SLIDING_BEARING : ModWorldBlocks.MECHANICAL_BEARING);
    }
    private static Vec3 direction(BlockState state){var d=state.get(MechanicalBearingBlock.FACING);return new Vec3(d.getOffsetX(),d.getOffsetY(),d.getOffsetZ());}
    private static Vec3 point(BlockPos cell,BlockState state){return new Vec3(cell.getX()+.5,cell.getY()+.5,cell.getZ()+.5).plus(direction(state).scaled(.5));}
    private static Vec3d vanilla(Vec3 v){return new Vec3d(v.x(),v.y(),v.z());}
    private static boolean editable(ServerPlayerEntity player,BlockBodyEntity body,BlockPos cell){
        var at=body.localToWorld(Vec3d.ofCenter(cell));
        return body.getWorld()==player.getWorld()&&!body.isRemoved()
            &&BodySpatialIndex.find(body.getWorld(),body.getId()).orElse(null)==body
            &&player.getEyePos().distanceTo(at)<=Math.min(16,player.getBlockInteractionRange())+1
            &&player.getServerWorld().canPlayerModifyAt(player,BlockPos.ofFloored(at));
    }
    /** Called through the existing validated local-block packet; both clicks retain identity/revision. */
    public static boolean use(ServerPlayerEntity player,BlockBodyEntity body,BlockPos cell){
        if(!eligible(player)||!editable(player,body,cell))return false;
        var state=body.getLocalBlock(cell);if(!usable(state))return false;
        if(isDrive(state)){
            BlockState updated;
            String feedback = "drive";
            if (player.isSneaking()) updated = state.cycle(Properties.INVERTED);
            else if (state.get(ShaftDrive.INPUT)) {
                updated = state.with(ShaftDrive.INPUT, false).with(Properties.POWER, 0);
                feedback = "shaft_off";
            } else if (ShaftDrive.selected(player.getOffHandStack())) {
                if (!Double.isFinite(ShaftDrive.sample(body, cell, state.get(MechanicalBearingBlock.FACING)))) {
                    message(player, "shaft_missing");
                    return false;
                }
                updated = state.with(ShaftDrive.INPUT, true).with(Properties.POWER, 0);
                feedback = "shaft_on";
            } else updated = state.with(Properties.POWER, ((state.get(Properties.POWER) / 5 + 1) % 4) * 5);
            if(!body.setLocalBlock(cell,updated))return false;
            refreshBody(body);message(player,feedback);return true;
        }
        var registry=BodyJointRegistry.get(player.getServerWorld());
        if(player.isSneaking()){
            SELECTIONS.remove(player.getUuid());
            if (workpieceSelected(player)) {
                var result = CreateWorkpiece.dock(player,body,cell);
                message(player,switch (result) {
                    case LANDED -> "workpiece_landed";
                    case UNSUPPORTED -> "workpiece_unsupported";
                    case BUSY -> "workpiece_busy";
                    case ALIGN -> "workpiece_align";
                    case BLOCKED -> "workpiece_blocked";
                    case GLUE -> "create_glue";
                });
                return result == CreateWorkpiece.Result.LANDED;
            }
            var mount=registry.worldBearing(body.getUuid());
            if (mount!=null && mount.cell().equals(cell)) {
                if (!com.terminaldetector.drmd.world.edit.WorldEditSafety.mayChange(player.getServerWorld(),mount.socket(),player))
                    return false;
                registry.unmount(body.getUuid());
            }
            for(var link:registry.forBody(body.getUuid()))if(link.blockDriven()&&owns(link,body,cell))registry.remove(link.id());
            message(player,"unlinked");return true;
        }
        var previous=pending(player);
        if(previous==null||previous.body()==null){
            if (ShaftDrive.selected(player.getOffHandStack()) && WorldBearing.mount(player,body,cell)) {
                message(player,"shaft_mounted");
                return true;
            }
            SELECTIONS.put(player.getUuid(),new Selection(player.getWorld().getRegistryKey(),player.getServer().getTicks(),null,body.getUuid(),cell.toImmutable(),body.shapeRevision()));
            message(player,"bearing_selected");return true;
        }
        var first=BodySpatialIndex.loaded(player.getWorld()).stream().filter(b->b.getUuid().equals(previous.body())).findFirst().orElse(null);
        if(first==null||first.shapeRevision()!=previous.revision()||!editable(player,first,previous.cell())){message(player,"stale");return false;}
        var held = player.getOffHandStack();
        var kind = jointKind(state.isOf(ModWorldBlocks.SLIDING_BEARING), held.isOf(Items.CHAIN), held.isOf(Items.IRON_NUGGET));
        if(!connect(player.getServerWorld(),first,previous.cell(),body,cell,kind)){message(player,"alignment");return false;}
        message(player,switch (kind) {
            case FIXED -> "fixed";
            case HINGE -> "hinge";
            default -> "linked";
        });
        return true;
    }
    private static boolean owns(BodyJointLink link,BlockBodyEntity body,BlockPos cell){return link.a().body().equals(body.getUuid())&&link.a().cell().equals(cell)||link.b().body().equals(body.getUuid())&&link.b().cell().equals(cell);}
    /** In-world two-corner assembly is bounded and validates every cell before the first mutation. */
    public static boolean useWorld(ServerPlayerEntity player,BlockPos corner){
        if(!eligible(player)||player.getEyePos().distanceTo(Vec3d.ofCenter(corner))>Math.min(16,player.getBlockInteractionRange())+1
            ||!player.getServerWorld().canPlayerModifyAt(player,corner))return false;
        var previous=pending(player);if(player.isSneaking()){message(player,"cancelled");return true;}
        if(previous==null||previous.corner()==null){
            SELECTIONS.put(player.getUuid(),new Selection(player.getWorld().getRegistryKey(),player.getServer().getTicks(),corner.toImmutable(),null,null,0));
            message(player,"corner_selected");return true;
        }
        var min=new BlockPos(Math.min(corner.getX(),previous.corner().getX()),Math.min(corner.getY(),previous.corner().getY()),Math.min(corner.getZ(),previous.corner().getZ()));
        var max=new BlockPos(Math.max(corner.getX(),previous.corner().getX()),Math.max(corner.getY(),previous.corner().getY()),Math.max(corner.getZ(),previous.corner().getZ()));
        if(max.getX()-min.getX()>=16||max.getY()-min.getY()>=16||max.getZ()-min.getZ()>=16){message(player,"selection_blocked");return false;}
        var world=player.getServerWorld();var access=WorldAccess.of(world);var cells=new LinkedHashMap<BlockPos,BlockState>();
        boolean hasCuts=false;
        for(var cursor:BlockPos.iterate(min,max)){
            var snapshot=access.readIfLoaded(cursor);
            if(snapshot.isEmpty()){message(player,"selection_blocked");return false;}
            var state=snapshot.get();if(state.isAir())continue;
            if (!world.canPlayerModifyAt(player,cursor)) {message(player,"selection_blocked");return false;}
            if (CreateAssembly.protectedComponent(state) && !CreateAssembly.shaft(state)) {message(player,"create_component");return false;}
            boolean carved = CreateAssembly.ownsGeometry(state);
            hasCuts |= carved;
            if((!carved&&(!BlockBodyEntity.supports(state) || state.hasBlockEntity() && !CreateAssembly.shaft(state)))||state.getHardness(world,cursor)<0){message(player,"selection_blocked");return false;}
            cells.put(cursor.toImmutable(),state);
        }
        boolean mounting = workpieceSelected(player) && (hasCuts
                || cells.values().stream().anyMatch(state -> usable(state) && !isDrive(state)));
        if (hasCuts || mounting) {
            // Even an intact stair may touch the neighbouring slab only across
            // empty space. A mounted workpiece needs real structural continuity.
            var selection = CreateAssembly.checkSelection(world, cells, previous.corner(), corner);
            if (selection != CreateAssembly.Selection.READY) {
                message(player, selection == CreateAssembly.Selection.LOCKED_CUT ? "cut_locked"
                        : hasCuts ? "cut_disconnected" : "selection_blocked");
                return false;
            }
        } else if (!CreateAssembly.connected(cells.keySet(),previous.corner(),corner)) {
            message(player,"selection_blocked");
            return false;
        }
        if (mounting && !CreateWorkpiece.supportsSelection(cells.values())) {
            message(player,"workpiece_selection");
            return false;
        }
        BlockBodyEntity body;
        try{body=BlockBodyEntity.assembleSelection(world,cells);}
        catch(CreateAssembly.GlueConflict glue){message(player,"create_glue");return false;}
        catch(IllegalArgumentException|IllegalStateException invalid){message(player,"selection_blocked");return false;}
        if (mounting) {
            message(player, mountWorkpiece(player,body) ? "workpiece_mounted" : "workpiece_free");
        } else message(player,"assembled");
        return true;
    }

    private static boolean workpieceSelected(ServerPlayerEntity player) {
        var item = player.getOffHandStack();
        return item.isOf(Items.SLIME_BALL) || ShaftDrive.selected(item);
    }

    /** Attach in the assembly tick, before the two bodies can drift apart. A single
     * workpiece bearing must meet exactly one compatible socket. Never move the
     * workpiece to fit, alter the base's power settings or guess between sockets. */
    private static boolean mountWorkpiece(ServerPlayerEntity player, BlockBodyEntity body) {
        BlockPos bearing = null;
        for (var cell : body.cells()) {
            if (!usable(cell.state()) || isDrive(cell.state())) continue;
            if (bearing != null) return false;
            bearing = cell.pos();
        }
        if (bearing == null || !editable(player,body,bearing)) return false;
        var state = body.getLocalBlock(bearing);
        var other = body.localToWorld(Vec3d.ofCenter(bearing.offset(state.get(MechanicalBearingBlock.FACING))));
        BlockBodyEntity base = null;
        BlockPos socket = null;
        var world = player.getServerWorld();
        for (var candidate : BodySpatialIndex.query(world,new Box(other,other).expand(.1))) {
            if (candidate == body) continue;
            var cell = BlockPos.ofFloored(candidate.worldToLocal(other));
            if (!candidate.getLocalBlock(cell).isOf(state.getBlock())) continue;
            if (base != null || !editable(player,candidate,cell)) return false;
            base = candidate;
            socket = cell;
        }
        if (base!=null) return connect(world,base,socket,body,bearing);
        return ShaftDrive.selected(player.getOffHandStack()) && WorldBearing.mount(player,body,bearing);
    }
    /** Public assembly primitive: material anchors must already meet; never move either body. */
    static BodyJointConstraint.Kind jointKind(boolean linear, boolean chain, boolean lock) {
        if (linear) return BodyJointConstraint.Kind.SLIDER;
        if (chain) return BodyJointConstraint.Kind.HINGE;
        return lock ? BodyJointConstraint.Kind.FIXED : BodyJointConstraint.Kind.MOTOR;
    }
    public static boolean connect(ServerWorld world,BlockBodyEntity a,BlockPos ca,BlockBodyEntity b,BlockPos cb){
        return connect(world,a,ca,b,cb,jointKind(a.getLocalBlock(ca).isOf(ModWorldBlocks.SLIDING_BEARING),false,false));
    }
    private static boolean connect(ServerWorld world,BlockBodyEntity a,BlockPos ca,BlockBodyEntity b,BlockPos cb,BodyJointConstraint.Kind kind){
        if(!world.getServer().isOnThread()||a==b||a.getWorld()!=world||b.getWorld()!=world||a.isRemoved()||b.isRemoved())return false;
        var sa=a.getLocalBlock(ca);var sb=b.getLocalBlock(cb);
        if(!bearing(sa,kind)||!bearing(sb,kind))return false;
        var pa=point(ca,sa);var pb=point(cb,sb);var na=a.rotation().rotate(direction(sa));var nb=b.rotation().rotate(direction(sb));
        if(a.localToWorld(vanilla(pa)).distanceTo(b.localToWorld(vanilla(pb)))>.04||na.dot(nb)>-.999)return false;
        var registry=BodyJointRegistry.get(world);
        if(registry.forBody(a.getUuid()).stream().anyMatch(l->owns(l,a,ca))||registry.forBody(b.getUuid()).stream().anyMatch(l->owns(l,b,cb)))return false;
        var frameA=PortalTransform.rotationBetween(X,direction(sa));
        var frameB=ImmPtlQuaternions.hamiltonProduct(b.rotation().inverse(),ImmPtlQuaternions.hamiltonProduct(a.rotation(),frameA));
        var link=new BodyJointLink(UUID.randomUUID(),new BodyJointLink.Endpoint(a.getUuid(),ca,pa,frameA),new BodyJointLink.Endpoint(b.getUuid(),cb,pb,frameB),kind,
            kind==BodyJointConstraint.Kind.SLIDER?0:Double.NEGATIVE_INFINITY,kind==BodyJointConstraint.Kind.SLIDER?LINEAR_TRAVEL:Double.POSITIVE_INFINITY,0,0,50000,50000,true,true);
        try{registry.add(world,a,b,link);}catch(IllegalArgumentException invalid){return false;}
        refresh(world,link,a,b);return true;
    }
    private static BlockState drive(BlockBodyEntity body,BodyJointLink.Endpoint endpoint,BodyJointConstraint.Kind kind){
        var support=body.getLocalBlock(endpoint.cell());
        if(!bearing(support,kind))return null;
        var state=body.getLocalBlock(endpoint.cell().offset(support.get(MechanicalBearingBlock.FACING).getOpposite()));
        var type=kind==BodyJointConstraint.Kind.SLIDER?ModWorldBlocks.LINEAR_DRIVE:ModWorldBlocks.ROTARY_DRIVE;
        return state.isOf(type)&&state.get(MechanicalBearingBlock.FACING)==support.get(MechanicalBearingBlock.FACING)?state:null;
    }
    /** Once per existing island solve, before integrating any forces. The registry owns all state.
     * Destroyed drives coast; destroyed/replaced bearing material breaks the attachment. */
    public static BodyJointLink refresh(ServerWorld world,BodyJointLink link,BlockBodyEntity a,BlockBodyEntity b){
        if(!link.blockDriven())return link;
        var registry=BodyJointRegistry.get(world);var sa=a.getLocalBlock(link.a().cell());var sb=b.getLocalBlock(link.b().cell());
        if(!bearing(sa,link.kind())||!bearing(sb,link.kind())
            ||direction(sa).dot(link.a().frame().rotate(X))<.999||direction(sb).dot(link.b().frame().rotate(X))>-.999){registry.remove(link.id());return null;}
        if (link.kind()==BodyJointConstraint.Kind.HINGE || link.kind()==BodyJointConstraint.Kind.FIXED) return link;
        var da=drive(a,link.a(),link.kind());var db=drive(b,link.b(),link.kind());
        // Two sources on one axle are ambiguous: coast rather than grant extra torque.
        var source=da==null?db:db==null?da:null;
        boolean linear = link.kind() == BodyJointConstraint.Kind.SLIDER;
        boolean coupled = source != null && source.get(ShaftDrive.INPUT);
        double speed = 0;
        if (coupled) {
            var endpoint = da != null ? link.a() : link.b();
            var facing = source.get(MechanicalBearingBlock.FACING);
            var cell = endpoint.cell().offset(facing.getOpposite());
            double rpm = ShaftDrive.sample(da != null ? a : b, cell, facing);
            speed = ShaftDrive.targetSpeed(rpm, linear, source.get(Properties.INVERTED));
        } else if (source != null) {
            speed = source.get(Properties.POWER) * (linear ? MAX_LINEAR_SPEED : MAX_SPEED) / 15
                    * (source.get(Properties.INVERTED) ? -1 : 1);
        }
        double force = driveForce(speed, linear, coupled);
        if (link.speed() == speed && link.motorForce() == force) return link;
        registry.configure(link.id(),speed,force,link.breakForce(),link.breakTorque());return registry.find(link.id()).orElse(null);
    }
    // Loss of an opted-in input brakes the joint with its normal force budget.
    // Manual zero, conflicting actuators and destroyed drives still coast.
    static double driveForce(double speed, boolean linear, boolean coupled) {
        return speed == 0 && !coupled ? 0 : linear ? MAX_LINEAR_FORCE : MAX_TORQUE;
    }

    private static void refreshBody(BlockBodyEntity body){
        var world=(ServerWorld)body.getWorld();var loaded=new HashMap<UUID,BlockBodyEntity>();for(var b:BodySpatialIndex.loaded(world))loaded.put(b.getUuid(),b);
        for(var link:BodyJointRegistry.get(world).forBody(body.getUuid())){
            var a=loaded.get(link.a().body());var b=loaded.get(link.b().body());if(a!=null&&b!=null)refresh(world,link,a,b);
        }
    }
}
