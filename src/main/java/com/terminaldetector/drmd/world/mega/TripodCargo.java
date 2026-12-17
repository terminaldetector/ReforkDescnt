package com.terminaldetector.drmd.world.mega;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.d6.D6Mat3;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.forge.command.v2.CommandRegistrationCallback;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.block.Blocks;
import net.minecraft.command.argument.BlockPosArgumentType;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;

import static net.minecraft.server.command.CommandManager.*;

/**
 * A single external suspension on the existing saucer. The passenger is the only
 * saved machine, including during release preparation. The gimbal hangs upright
 * under the rotating local clamp and carries its heading and point velocity.
 */
public final class TripodCargo {
    private static final String DROPPING = "drmd.tripod.dropping";
    private static final int PREPARE = 12;
    static final BlockPos CLAMP = new BlockPos(0,-4,0);
    private static final Vec3d SOCKET = new Vec3d(.5,-4.15,.5);
    private int countdown;
    private boolean manual;
    private D6Mat3 dryInertia;
    private double dryMass;
    private boolean restoring;

    static TripodEntity passenger(SkyUfoEntity ship) {
        return ship.getFirstPassenger() instanceof TripodEntity mob ? mob : null;
    }

    private static boolean intact(SkyUfoEntity ship) {
        for(int y=-4;y<=-2;y++) if(!ship.getLocalBlock(new BlockPos(0,y,0)).isOf(Blocks.IRON_BLOCK))return false;
        return !ship.getLocalBlock(CLAMP.up(3)).isAir();
    }

    static Vec3d feet(SkyUfoEntity ship,TripodEntity mob) {
        return ship.localToWorld(SOCKET).add(0,-mob.getHeight(),0);
    }

    static void position(SkyUfoEntity ship,TripodEntity mob,Entity.PositionUpdater updater) {
        Vec3d at=feet(ship,mob);
        updater.accept(mob,at.x,at.y,at.z);
        var forward=ship.rotation().rotate(new Vec3(0,0,1));
        float yaw=(float)Math.toDegrees(Math.atan2(-forward.x(),forward.z()));
        mob.setYaw(yaw);mob.setBodyYaw(yaw);mob.setHeadYaw(yaw);
    }

    /** Include the suspended mass and its moment about the hull's retained reference centre.
     * A material edit reconstructs a dry tensor. NBT already stores the combined angular momentum. */
    void attached(SkyUfoEntity ship,TripodEntity mob) {
        if(ship.getWorld().isClient)return;
        mob.setStowed(true);
        var body=ship.physics();
        dryMass=body.mass();dryInertia=body.inertia();
        var spin=body.angularVelocity();
        double m=mob.physicsMass();
        var r=new Vec3(SOCKET.x,SOCKET.y-mob.getHeight()/2,SOCKET.z).minus(ship.localCentre());
        double w=mob.getWidth(),h=mob.getHeight(),side=(w*w+h*h)/12;
        var tensor=D6Mat3.diagonal(side+r.lengthSquared(),w*w/6+r.lengthSquared(),side+r.lengthSquared())
            .plus(new D6Mat3(r.scaled(-r.x()),r.scaled(-r.y()),r.scaled(-r.z())));
        body.withMass(dryMass+m).withInertia(dryInertia.plus(tensor.scaled(m)));
        if(!restoring)body.withAngularVelocity(spin);
        restoring=false;
    }

    void detached(SkyUfoEntity ship,TripodEntity mob) {
        if(ship.getWorld().isClient)return;
        countdown=0;manual=false;
        var body=ship.physics();
        var speed=ship.surfaceVelocityAt(ship.localToWorld(SOCKET)).multiply(.05);
        if(dryInertia!=null) {
            var spin=body.angularVelocity();
            body.withMass(dryMass).withInertia(dryInertia).withAngularVelocity(spin);
            dryInertia=null;
        }
        if(!mob.isAlive()||ship.isRemoved()&&ship.getRemovalReason()!=null&&!ship.getRemovalReason().shouldDestroy())return;
        mob.addCommandTag(DROPPING);
        mob.setOnGround(false);mob.setVelocity(speed);mob.velocityModified=true;
    }

    private static Box volume(Vec3d feet,double width,double height) {
        double r=width/2;
        return new Box(feet.x-r,feet.y,feet.z-r,feet.x+r,feet.y+height,feet.z+r);
    }
    private static BodyBounds bounds(Box b) {
        return new BodyBounds(new Vec3(b.minX,b.minY,b.minZ),new Vec3(b.maxX,b.maxY,b.maxZ));
    }
    static BodyBounds loading(SkyUfoEntity ship,TripodEntity mob) {
        var v=ship.surfaceVelocityAt(ship.localToWorld(SOCKET)).multiply(.1);
        return bounds(volume(feet(ship,mob),mob.tripodClass().width(),mob.getHeight()).stretch(v)
            .stretch(0,mob.getHeight()-mob.tripodClass().height()-2,0));
    }

    /** FULL block data may precede entity tracking. Releasing into that gap makes
     * a live passenger disappear from the UUID index on its first section crossing. */
    public static boolean releaseVolumeReady(ServerWorld world, Box corridor) {
        if (!world.getServer().isOnThread() || !world.getWorldBorder().contains(corridor)
                || corridor.minY < world.getBottomY() || corridor.maxY > world.getTopY()) return false;
        int x0 = MathHelper.floor(corridor.minX) >> 4, x1 = MathHelper.floor(corridor.maxX) >> 4;
        int y0 = MathHelper.floor(corridor.minY) >> 4, y1 = MathHelper.floor(corridor.maxY) >> 4;
        int z0 = MathHelper.floor(corridor.minZ) >> 4, z1 = MathHelper.floor(corridor.maxZ) >> 4;
        var sample = new BlockPos.Mutable();
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            if (!world.isChunkLoaded(x, z)) return false;
            for (int y = y0; y <= y1; y++) {
                if (!world.shouldTickEntity(sample.set(x << 4, y << 4, z << 4))) return false;
            }
        }
        return true;
    }

    /** No synchronous generation, including in the vertical bands of a cubic level. */
    private static boolean clear(TripodEntity mob,Box area) {
        var world=mob.getWorld();
        if(!world.getWorldBorder().contains(area)||area.minY<world.getBottomY()||area.maxY>world.getTopY())return false;
        var access=WorldAccess.of(world);
        var halo=area.expand(1);
        for(int x=MathHelper.floor(halo.minX)>>4;x<=MathHelper.floor(halo.maxX)>>4;x++)
            for(int y=MathHelper.floor(halo.minY)>>4;y<=MathHelper.floor(halo.maxY)>>4;y++)
                for(int z=MathHelper.floor(halo.minZ)>>4;z<=MathHelper.floor(halo.maxZ)>>4;z++)
                    if(!access.isVolumeAvailable(new D6ChunkPos(x,y,z)))return false;
        Box inner=area.contract(1e-5);
        if(world.getBlockCollisions(mob,inner).iterator().hasNext())return false;
        var bodies=BodySpatialIndex.query(world,inner);
        if(bodies.size()>32)return false;
        var test=OrientedBox.axisAligned(bounds(inner));
        for(var body:bodies)if(body.collisionQuery().hasContact(test,0))return false;
        return true;
    }

    public static boolean load(SkyUfoEntity ship,TripodEntity mob) {
        if(!(ship.getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()
            ||!ship.hasPoweredReactor()||!intact(ship)||ship.hasPassengers()||mob.hasVehicle()
            ||!mob.isAlive()||world.getEntity(mob.getUuid())!=mob||!mob.isStowed()
            ||mob.getWorld()!=world||mob.squaredDistanceTo(feet(ship,mob))>.25
            ||!clear(mob,mob.getBoundingBox().union(volume(feet(ship,mob),mob.getWidth(),mob.getHeight()))))return false;
        if(!mob.startRiding(ship,true))return false;
        mob.removeCommandTag(DROPPING);
        ship.updatePassengerPosition(mob);
        return true;
    }

    public static boolean requestRelease(SkyUfoEntity ship) {
        if(!(ship.getWorld() instanceof ServerWorld w)||!w.getServer().isOnThread()
            ||passenger(ship)==null||!ship.hasPoweredReactor())return false;
        if(ship.cargo.countdown==0)ship.cargo.countdown=PREPARE;
        ship.cargo.manual=true;
        return true;
    }

    boolean releasePending(){return manual;}

    void tick(SkyUfoEntity ship,boolean ai) {
        TripodEntity mob=passenger(ship);
        if(mob==null){countdown=0;manual=false;restoring=false;return;}
        ship.updatePassengerPosition(mob);
        if(!intact(ship)||ship.isCrashing()) {mob.stopRiding();return;}
        if(!manual&&(!ai||ship.autonomousTarget().isEmpty())) {countdown=0;return;}
        if(countdown==0)countdown=PREPARE;
        if(--countdown>0)return;
        // Clearance covers the entire leg sweep below the clamp, including the
        // horizontal component of the initial fall. A closed gate delays release.
        var size=mob.tripodClass();
        double height=size.height(),drop=height-mob.getHeight()+1;
        var v=ship.surfaceVelocityAt(ship.localToWorld(SOCKET)).multiply(.05);
        double ticks=Math.ceil(Math.sqrt(2*drop/.08))+3;
        var corridor=volume(mob.getPos().add(0,-drop,0),size.width(),height+1)
            .stretch(v.x*ticks,0,v.z*ticks);
        if(v.y>.1||v.lengthSquared()>4||ship.rotation().rotate(new Vec3(0,1,0)).y()<.95
            ||!(ship.getWorld() instanceof ServerWorld world)
            ||!releaseVolumeReady(world,corridor)||!clear(mob,corridor)) {countdown=10;return;}
        mob.stopRiding();
    }

    /** Retain fall velocity and normal fall consequences. Never raise the feet
     * to fit the full-height stance or enable battle while still under the rack. */
    public static boolean deploying(TripodEntity mob) {
        if(mob.hasVehicle())return mob.isStowed();
        if(mob.getWorld().isClient)return mob.isStowed();
        if(mob.isStowed()) {
            var size=mob.tripodClass();
            if((mob.age&3)!=0||!clear(mob,volume(mob.getPos(),size.width(),size.height())))return true;
            mob.setStowed(false);
        }
        if(!mob.getCommandTags().contains(DROPPING))return false;
        if(mob.tripodClass()!=TripodClass.FLYING&&!mob.isOnGround()&&mob.supportMask()==0)return true;
        mob.removeCommandTag(DROPPING);return false;
    }

    void write(NbtCompound n,SkyUfoEntity ship) {
        if(passenger(ship)==null)return;
        n.putBoolean("tripodCargo",true);n.putInt("tripodCountdown",countdown);n.putBoolean("tripodManual",manual);
    }
    void read(NbtCompound n) {
        dryInertia=null;restoring=n.getBoolean("tripodCargo");
        countdown=MathHelper.clamp(n.getInt("tripodCountdown"),0,PREPARE);
        manual=n.getBoolean("tripodManual");
    }

    public static boolean equip(SkyUfoEntity ship,TripodClass variant) {
        if(!(ship.getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()
            ||world.getDifficulty()==Difficulty.PEACEFUL||ship.hasPassengers()||!ship.hasPoweredReactor()||!intact(ship))return false;
        var mob=ModEntities.TRIPOD.create(world);
        if(mob==null)return false;
        mob.setTripodClass(variant);mob.setStowed(true);mob.setPersistent();
        mob.setPosition(feet(ship,mob));
        if(!clear(mob,mob.getBoundingBox())||!world.spawnEntity(mob))return false;
        if(load(ship,mob))return true;
        mob.discard();return false;
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher,access,environment)->{
            var root=literal("ugtripod").requires(s->s.hasPermissionLevel(2));
            var spawn=literal("spawn");
            var cargo=literal("cargo");
            for(var type:TripodClass.values()) {
                spawn.then(literal(type.id()).then(argument("at",BlockPosArgumentType.blockPos()).executes(ctx->{
                    var source=ctx.getSource();
                    var world=source.getWorld();
                    var mob=ModEntities.TRIPOD.create(world);
                    if(mob==null||world.getDifficulty()==Difficulty.PEACEFUL)return error(source,Text.translatable("drmd.tripod.difficulty"));
                    mob.setTripodClass(type);
                    mob.setPosition(Vec3d.ofBottomCenter(BlockPosArgumentType.getLoadedBlockPos(ctx,"at")));
                    if(!clear(mob,mob.getBoundingBox())||!world.spawnEntity(mob))
                        return error(source,Text.translatable("drmd.tripod.space"));
                    source.sendFeedback(()->tripodName(type).copy().append(" · " + mob.getUuid()),false);return 1;
                })));
                cargo.then(literal(type.id()).executes(ctx->{
                    var source=ctx.getSource();var ship=nearest(source);
                    if(ship==null||!equip(ship,type))return error(source,Text.translatable("drmd.tripod.rack"));
                    source.sendFeedback(()->Text.translatable("drmd.tripod.loaded", passenger(ship).getUuid().toString()),false);return 1;
                }));
            }
            root.then(spawn).then(cargo);
            root.then(literal("release").executes(ctx->{
                var source=ctx.getSource();var ship=nearest(source);
                if(ship==null||!requestRelease(ship))return error(source,Text.translatable("drmd.tripod.empty"));
                source.sendFeedback(()->Text.translatable("drmd.tripod.release"),false);return 1;
            }));
            root.then(literal("status").executes(ctx->{
                var source=ctx.getSource();var ship=nearest(source);
                if(ship==null)return error(source,Text.translatable("drmd.tripod.missing"));
                var mob=passenger(ship);
                source.sendFeedback(() -> Text.translatable("drmd.tripod.status", ship.getUuid().toString(),
                        mob == null ? Text.translatable("drmd.tripod.vacant")
                                : tripodName(mob.tripodClass()).copy().append(" " + mob.getUuid() + " · ")
                                        .append(Text.translatable(ship.cargo.countdown > 0
                                                ? "drmd.tripod.preparing" : "drmd.tripod.ready"))), false);
                return 1;
            }));
            dispatcher.register(root);
        });
    }
    private static SkyUfoEntity nearest(ServerCommandSource source) {
        return SkyUfoEntity.findNear(source.getWorld(),BlockPos.ofFloored(source.getPosition()),96);
    }
    private static Text tripodName(TripodClass type) {
        return Text.translatable(type == TripodClass.LIGHT ? "drmd.bestiary.name.tripod" : "drmd.bestiary.name.tripod_" + type.id());
    }
    private static int error(ServerCommandSource source, Text message) {
        source.sendError(message);
        return 0;
    }
}
