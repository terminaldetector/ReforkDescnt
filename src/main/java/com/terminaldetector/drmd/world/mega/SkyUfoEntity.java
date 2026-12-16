package com.terminaldetector.drmd.world.mega;

import com.terminaldetector.drmd.ai.TripodNavigation;
import com.terminaldetector.drmd.client.portal.PortalTransform.*;
import com.terminaldetector.drmd.entity.*;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.OrientedBox;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyBlockInteraction;
import com.terminaldetector.drmd.world.structure.*;
import net.minecraft.block.Blocks;
import net.minecraft.entity.*;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.*;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** The existing registered UFO is one real BlockBody, including its hollow interior.
 * Propulsion applies forces/torques; passenger motion belongs to DynamicBodyAttachment. */
public class SkyUfoEntity extends BlockBodyEntity {
    /** Retained source compatibility; physical integration now runs every world tick. */
    public static final int MOVE_INTERVAL=1;
    private static final BlockPos CORE=new BlockPos(0,1,0);
    private static final Vec3 ZERO=new Vec3(0,0,0);
    private static final Map<UUID,WeakReference<SkyUfoEntity>> ACTIVE=new ConcurrentHashMap<>();
    final TripodCargo cargo=new TripodCargo();
    private final SkyUfoEscorts escorts=new SkyUfoEscorts();
    private final TripodNavigation flightRoute=new TripodNavigation();
    private boolean initialized,crashing,detonated,legacyThrusters,autopilot=true;
    private boolean legacyMotionPending;
    // Server-only equipment ledger. Zero is an exhausted mothership, absence is a standard UFO.
    private int repairStock = -1;

    private int crashTicks,laserCooldown,rocketCooldown;
    private int reactorEscapeTicks=ReactorEscapeWindow.DEFAULT_TICKS;
    private String reactorFailureCause="reactor material destroyed";
    private boolean reactorWarningSent;
    private long reactorAlarmTick=Long.MIN_VALUE;
    private SkyUfoTurret turret;
    private final SkyUfoCombat combat=new SkyUfoCombat();
    private double cruiseYaw,cruiseAltitude;
    private DestructionMode destructionMode=DestructionMode.CRASH;

    public SkyUfoEntity(EntityType<? extends SkyUfoEntity> type,World world){super(type,world);}
    void configureMothership() {
        if (initialized || isMothership()) throw new IllegalStateException("UFO already configured");
        repairStock = SkyUfoMothership.CAPACITY;
    }
    public boolean isMothership() { return repairStock >= 0; }
    public int repairStock() { return Math.max(0, repairStock); }

    boolean bayIntact(SkyUfoEscorts.Slot slot) {
        return isMothership() && getLocalBlock(slot.dock()).isOf(Blocks.EMERALD_BLOCK);
    }

    public int intactBays() {
        int intact = 0;
        for (var slot : SkyUfoEscorts.Slot.values()) if (bayIntact(slot)) intact++;
        return intact;
    }

    /** Invoked only after a live escort reaches its unobstructed local bay. */
    void serviceEscort(DroneEntity drone) {
        if (repairStock <= 0 || !(getWorld() instanceof ServerWorld world)
                || !world.getServer().isOnThread() || !escorts.owns(this, drone)) return;
        int used = drone.repairModule(Math.min(SkyUfoMothership.MAX_REPAIR, repairStock));
        if (used == 0 && drone.getHealth() < drone.getMaxHealth()) {
            float before = drone.getHealth();
            int offered = Math.min(2, repairStock);
            drone.heal(offered);
            used = Math.clamp((int)Math.ceil(drone.getHealth() - before), 0, offered);
        }
        if (used > 0) {
            repairStock -= used;
            var at = drone.physicsCentre();
            world.spawnParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 3, .22, .18, .22, 0);
        }
    }

    public boolean isMaterialized(){return !cells().isEmpty();}
    public boolean isVirtualFlight(){return false;}
    public boolean isCrashing(){return crashing;}
    public boolean reactorDetonated(){return detonated;}
    public int reactorEscapeTicks(){return reactorEscapeTicks;}
    public int reactorTicksRemaining(){return !crashing||detonated?0:ReactorEscapeWindow.remaining(reactorEscapeTicks,crashTicks);}
    public String reactorFailureCause(){return reactorFailureCause;}
    /** Configure the optional emergency phase before sabotage;0 retains an inert falling wreck. */
    public boolean configureReactorEscapeTicks(int ticks){
        if(!(getWorld() instanceof ServerWorld w)||!w.getServer().isOnThread()||!hasPoweredReactor()
                ||!ReactorEscapeWindow.validDelay(ticks))return false;
        reactorEscapeTicks=ticks;return true;
    }
    public void setAutopilot(boolean value){autopilot=value;if(!value&&turret!=null)turret.stopAutonomous(this);}
    // Consent is scoped to this hull and this player session, never serialized.
    private WeakReference<net.minecraft.server.network.ServerPlayerEntity> trainee;
    private long trainingUntil;
    public void setTrainingTarget(net.minecraft.server.network.ServerPlayerEntity player) {
        if(!(getWorld() instanceof ServerWorld w)||!w.getServer().isOnThread()
            ||player.getWorld()!=w||player.interactionManager.getGameMode()!=net.minecraft.world.GameMode.CREATIVE)return;
        trainee=new WeakReference<>(player);
        trainingUntil=w.getTime()+2400;
    }
    net.minecraft.server.network.ServerPlayerEntity trainingTarget(){
        if(trainee==null)return null;
        var p=trainee.get();
        if(p!=null&&!p.isRemoved()&&p.isAlive()&&getWorld()==p.getWorld()
            &&getWorld().getTime()<trainingUntil&&p.interactionManager.getGameMode()==net.minecraft.world.GameMode.CREATIVE)return p;
        trainee=null;
        return null;
    }
    public boolean autopilotEnabled(){return autopilot;}
    public boolean hasControlConsole(){return getLocalBlock(UfoControlSystem.CONSOLE).isOf(Blocks.GOLD_BLOCK);}
    @Override public boolean canUseLocalBlock(BlockPos local){return local.equals(UfoControlSystem.CONSOLE)&&hasControlConsole()||super.canUseLocalBlock(local);}
    @Override public boolean useLocalBlock(net.minecraft.server.network.ServerPlayerEntity player,BlockPos local){
        if(!local.equals(UfoControlSystem.CONSOLE))return super.useLocalBlock(player,local);
        if(!canUseLocalBlock(local)||!UfoControlSystem.claim(player,this))return false;
        if (isMothership()) player.sendMessage(Text.translatable("message.drmd.sky_ufo_beacon.bays",
                intactBays(), repairStock, SkyUfoMothership.CAPACITY), true);
        if (player.isSneaking() && player.getMainHandStack().isEmpty()) UfoControlSystem.requestBridge(player);
        if(player.getMainHandStack().isOf(ModWorldBlocks.SHIP_TURRET_KIT)){
            var installed=SkyUfoTurret.install(this,player);if(installed==null){player.sendMessage(net.minecraft.text.Text.translatable("message.drmd.turret.blocked"),true);return false;}turret=installed;
            if(player.interactionManager.getGameMode()!=net.minecraft.world.GameMode.CREATIVE)player.getMainHandStack().decrement(1);return true;
        }return true;
    }
    public Optional<SkyUfoTurret> turretModule(){return Optional.ofNullable(turret);}
    public void aimTurret(float input){if(turret!=null)turret.aim(this,input);}

    public int activeThrusters(){return SkyUfoThrusters.active(this,legacyThrusters);}
    public boolean hasPoweredReactor(){return !isRemoved()&&!crashing&&getLocalBlock(CORE).isOf(ModWorldBlocks.UNSTABLE_REACTOR);}
    public void fireMountedWeapons(net.minecraft.server.network.ServerPlayerEntity pilot,int mask) {
        if(!(getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()||!UfoControlSystem.controls(pilot,this))return;
        if((mask&1)!=0&&laserCooldown==0&&SkyUfoWeapons.fire(this,pilot,false)>0)laserCooldown=8;
        if((mask&2)!=0&&rocketCooldown==0&&SkyUfoWeapons.fire(this,pilot,true)>0)rocketCooldown=24;
        if((mask&4)!=0&&turret!=null)turret.fire(this,pilot);
    }
    public Optional<net.minecraft.server.network.ServerPlayerEntity> autonomousTarget(){return Optional.ofNullable(combat.target(this));}
    public void fireAutonomousWeapons(){
        if(!combat.ready(this))return;combat.fired(this);var target=combat.target(this);
        if(laserCooldown==0){int count=SkyUfoWeapons.fireAutonomous(this,target,false);if(count>0){laserCooldown=8;combat.emitted(this,false,count);}}
        if(rocketCooldown==0){int count=SkyUfoWeapons.fireAutonomous(this,target,true);if(count>0){rocketCooldown=24;combat.emitted(this,true,count);}}
        if(turret!=null)combat.moduleEmitted(this,turret.fireAutonomous(this));
    }
    public void applyThrusterWrench(Vec3 worldForce,Vec3 worldTorque) {
        if(!(getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()||isRemoved()||crashing
            ||!getLocalBlock(CORE).isOf(ModWorldBlocks.UNSTABLE_REACTOR)
            ||com.terminaldetector.drmd.world.contraption.BodySpatialIndex.find(world,getId()).orElse(null)!=this)return;
        SkyUfoThrusters.apply(this,legacyThrusters,worldForce,worldTorque);
    }
    public void forceDestructionMode(DestructionMode mode){destructionMode=Objects.requireNonNull(mode);}
    public BlockPos getCorePos(){return BlockPos.ofFloored(localToWorld(Vec3d.ofCenter(CORE)));}
    public Box getInterior() {
        Vec3d first=localToWorld(new Vec3d(-7.5,0,-7.5));Box result=new Box(first,first);
        for(double x:new double[]{-7.5,7.5})for(double y:new double[]{0,3})for(double z:new double[]{-7.5,7.5})result=result.union(new Box(localToWorld(new Vec3d(x,y,z)),localToWorld(new Vec3d(x,y,z))));
        return result;
    }
    public boolean containsPos(Vec3d world) {
        if(!isMaterialized())return false;var p=worldToLocal(world);
        return p.x>=-7.5&&p.x<=7.5&&p.y>=0&&p.y<=3&&p.z>=-7.5&&p.z<=7.5;
    }
    @Override public BodyBounds loadingBounds() {
        var bounds=super.loadingBounds();
        var mob=TripodCargo.passenger(this);
        return mob==null?bounds:bounds.union(TripodCargo.loading(this,mob));
    }
    @Override protected void updatePassengerPosition(Entity passenger,Entity.PositionUpdater updater) {
        if(passenger instanceof TripodEntity mob)TripodCargo.position(this,mob,updater);
        else super.updatePassengerPosition(passenger,updater);
    }
    @Override protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if(passenger instanceof TripodEntity mob)cargo.attached(this,mob);
    }
    @Override protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if(passenger instanceof TripodEntity mob)cargo.detached(this,mob);
    }
    @Override public Vec3d updatePassengerForDismount(LivingEntity passenger) {
        return passenger instanceof TripodEntity ? passenger.getPos() : super.updatePassengerForDismount(passenger);
    }
    @Override public void tick() {
        if(getWorld().isClient){super.tick();return;}
        var world=(ServerWorld)getWorld();
        if(!initialized) {
            var blueprint=SkyUfoHull.template(isMothership()).cells().entrySet().stream().filter(e->!e.getValue().isAir())
                .map(e->new Cell(new BlockPos(e.getKey().x(),e.getKey().y(),e.getKey().z()),e.getValue())).toList();
            // The legacy virtual hull used the saved entity position as its template origin.
            // Cruise used vanilla Motion. A virtual crash advanced its separate descent curve.
            var origin=getPos();initializeLocal(blueprint,origin);
            if(legacyMotionPending)restoreLegacyMotion(origin);
            initialized=true;cruiseAltitude=massPosition().y();
            setPassengerRoomGravity(crashing?ZERO:new Vec3(0,-16,0));setPhysicsGravity(crashing);
        } else if(cells().isEmpty()){discard();return;}
        ACTIVE.put(getUuid(),new WeakReference<>(this));
        if(!crashing&&getLocalBlock(CORE).isAir())destroyFromCore(world,null,"local reactor destroyed");
        if(!crashing&&com.terminaldetector.drmd.world.contraption.boarding.BoardingRestore.waiting(this)){super.tick();return;}
        if(turret!=null)turret.tick(this);
        if(laserCooldown>0)laserCooldown--;if(rocketCooldown>0)rocketCooldown--;
        boolean piloted=!crashing&&UfoControlSystem.drive(this);
        if(!piloted)aimTurret(0);
        if(!crashing&&!piloted&&autopilot)propel();
        else flightRoute.stop();
        if(crashing&&!detonated){
            reactorAlarm(world);
            if(destructionMode==DestructionMode.SHOCKWAVE)detonate(world);
            else if(reactorEscapeTicks>0){
                if(crashTicks<reactorEscapeTicks)crashTicks++;
                if(reactorTicksRemaining()==0)detonate(world);
            }
        }
        super.tick();
        cargo.tick(this,!piloted&&autopilot);
        // Capturing the carrier pauses deployment without spending its timer or slot ledger.
        if(!piloted&&autopilot&&hasPoweredReactor())escorts.tick(this,world);
    }

    private void restoreLegacyMotion(Vec3d origin) {
        var yaw=ImmPtlQuaternions.rotationByDegrees(new Vec3(0,1,0),-MathHelper.wrapDegrees(cruiseYaw));
        double ticksPerSecond=com.terminaldetector.drmd.DescentMod.TICKS_PER_SECOND;
        Vec3 velocity;
        if(crashing){
            // The old crash tick moved by fallSpeed(age), then incremented age. Its
            // persisted vanilla Motion still described the preceding horizontal cruise.
            velocity=crashTicks==0?ZERO:new Vec3(0,-StructureCrash.fallSpeed(crashTicks-1)*ticksPerSecond,0);
            crashTicks=0;
        }else{
            var motion=getVelocity().multiply(ticksPerSecond);
            velocity=Double.isFinite(motion.lengthSquared())?new Vec3(motion.x,motion.y,motion.z):ZERO;
        }
        var centre=yaw.rotate(localCentre());
        physics().withRotation(yaw).withLinearVelocity(velocity);
        physics().limitMotion();
        setPosition(origin.x+centre.x(),origin.y+centre.y(),origin.z+centre.z());
        legacyMotionPending=false;
    }

    private static Optional<BodyBounds> flightBounds(BlockBodyEntity body){
        return body.collider().bounds().map(local->OrientedBox.local(local,body.massPosition(),
                body.localCentre(),body.rotation()).bounds());
    }

    /** Use the current assembly, independent of the render/culling sphere.
     * The path changes the desired velocity only. Thrusters still supply every impulse. */
    private Vec3 routeVelocity(Entity enemy,TripodEntity passenger,Vec3 desired){
        if(flightRoute.coasting(getWorld().getTime()))return desired;
        var hull=flightBounds(this).orElse(null);
        if(hull==null){flightRoute.stop();return ZERO;}
        var child=turret!=null&&turret.connected(this)?turret.body(this).orElse(null):null;
        if(child!=null)hull=hull.union(flightBounds(child).orElse(hull));
        // The chunk ticket also reserves space for future unfolding. In cruise
        // the actual folded passenger occupies a smaller, independently swept box.
        var payload=passenger==null?null:passenger.getBoundingBox()
                .offset(TripodCargo.feet(this,passenger).subtract(passenger.getPos()));
        var lo=hull.min();var hi=hull.max();
        var occupied=new Box(lo.x(),lo.y(),lo.z(),hi.x(),hi.y(),hi.z());
        var velocity=new Vec3d(desired.x(),desired.y(),desired.z()).multiply(.05);
        var routed=flightRoute.steerCarrier(this,enemy,velocity,physicsCentre(),occupied,payload,child);
        return routed==velocity?desired:new Vec3(routed.x*20,routed.y*20,routed.z*20);
    }

    private void propel() {
        var combatAim=combat.prepare(this);
        if(turret!=null)turret.aimAutonomous(this);
        cruiseYaw+=.15;double yaw=Math.toRadians(cruiseYaw);
        var desired=new Vec3(-Math.sin(yaw)*3,MathHelper.clamp((cruiseAltitude-massPosition().y())*.4,-2,2),Math.cos(yaw)*3);
        var enemy=combat.target(this);
        // Level the clamp before deployment, including a manual release on autopilot.
        var passenger=TripodCargo.passenger(this);
        boolean deploying=passenger!=null && (enemy!=null || cargo.releasePending());
        if(deploying) {
            // If a low pass leaves no room to unfold, climb a bounded distance
            // above the target. The clamp still tests real clearance on release.
            double clearance=enemy==null?0:enemy.getY()+passenger.tripodClass().height()+7-physicsCentre().y;
            desired=new Vec3(0,MathHelper.clamp(clearance,0,1.6),0);
            combatAim=null;
        } else if(enemy!=null) {
            desired=combat.pursuit(this,enemy);
        }
        if(deploying)flightRoute.stop();
        else desired=routeVelocity(enemy,passenger,desired);
        Vec3 dv=desired.minus(physics().linearVelocity()).scaled(.2);if(dv.length()>.2)dv=dv.scaled(.2/dv.length());
        var pitch=ImmPtlQuaternions.rotationByDegrees(new Vec3(1,0,0),12*Math.sin(age*.012));
        var roll=ImmPtlQuaternions.rotationByDegrees(new Vec3(0,0,1),18*Math.sin(age*.009));
        var heading=ImmPtlQuaternions.rotationByDegrees(new Vec3(0,1,0),-cruiseYaw);
        var target=ImmPtlQuaternions.hamiltonProduct(heading,ImmPtlQuaternions.hamiltonProduct(pitch,roll)).normalized();
        if(deploying){
            var front=rotation().rotate(new Vec3(0,0,1));
            target=ImmPtlQuaternions.rotationByDegrees(new Vec3(0,1,0),Math.toDegrees(Math.atan2(front.x(),front.z())));
        }
        if(combatAim!=null){var forward=combat.aimReference(this,combatAim);target=ImmPtlQuaternions.hamiltonProduct(com.terminaldetector.drmd.client.portal.PortalTransform.rotationBetween(forward,combatAim),rotation()).normalized();}
        var error=ImmPtlQuaternions.hamiltonProduct(target,rotation().inverse()).normalized();
        if(error.w()<0)error=new Quat(-error.x(),-error.y(),-error.z(),-error.w());
        var axis=new Vec3(error.x(),error.y(),error.z());double sine=axis.length();
        var turn=sine<1e-10?ZERO:axis.scaled(2*Math.atan2(sine,error.w())/sine);
        var acceleration=turn.scaled(8).minus(physics().angularVelocity().scaled(5));
        var torque=physics().worldInertia().transform(acceleration);double cap=physicsMass()*16;
        if(torque.length()>cap)torque=torque.scaled(cap/torque.length());
        applyThrusterWrench(dv.scaled(physicsMass()/.05),torque);
    }
    @Override protected void onLocalMaterialChanged(List<BlockBodyEntity> fragments) {
        var mob=TripodCargo.passenger(this);
        if(mob!=null&&!isRemoved())cargo.attached(this,mob);
        if(!hasControlConsole())UfoControlSystem.releaseBody(this);
        if(initialized&&!isRemoved()&&getLocalBlock(CORE).isAir())enterCrash(fragments);
    }
    private void enterCrash(List<BlockBodyEntity> fragments) {
        if(crashing)return;crashing=true;UfoControlSystem.releaseBody(this);setPassengerRoomGravity(ZERO);setPhysicsGravity(true);
        escorts.carrierLost(this,(ServerWorld)getWorld());
        for(var fragment:fragments)fragment.setPhysicsGravity(true);
        if(destructionMode==DestructionMode.SHOCKWAVE)crashTicks=reactorEscapeTicks;
        reactorAlarm((ServerWorld)getWorld());
    }
    public void destroyFromCore(ServerWorld world,PlayerEntity culprit,String reason) {
        if(crashing||getWorld()!=world)return;
        if(!getLocalBlock(CORE).isAir()&&!setLocalBlock(CORE,Blocks.AIR.getDefaultState()))return;
        enterCrash(List.of());
        if(crashing&&reason!=null&&!reason.isBlank())reactorFailureCause=reason.substring(0,Math.min(96,reason.length()));
    }
    private void reactorAlarm(ServerWorld world){
        long now=world.getServer().getTicks();
        if(!crashing||detonated||reactorWarningSent&&now-reactorAlarmTick<20)return;
        var centre=localToWorld(Vec3d.ofCenter(CORE));boolean first=!reactorWarningSent;reactorWarningSent=true;
        reactorAlarmTick=now;
        int seconds=(reactorTicksRemaining()+19)/20,examined=0,sent=0;
        for(var player:world.getPlayers()){
            if(++examined>128||sent>=32)break;
            if(!player.isAlive()||player.isSpectator()||player.squaredDistanceTo(centre)>48*48)continue;
            var text=reactorEscapeTicks==0&&destructionMode!=DestructionMode.SHOCKWAVE
                    ?Text.translatable("message.drmd.reactor.offline")
                    :seconds==0?Text.translatable("message.drmd.reactor.evacuate")
                    :Text.translatable("message.drmd.reactor.countdown",seconds);
            if(first)player.sendMessage(text,false);player.sendMessage(text,true);sent++;
        }
        world.spawnParticles(ParticleTypes.ELECTRIC_SPARK,centre.x,centre.y,centre.z,12,.5,.5,.5,.03);
        world.playSound(null,centre.x,centre.y,centre.z,SoundEvents.BLOCK_BEACON_DEACTIVATE,SoundCategory.BLOCKS,.8f,.65f);
    }
    private void detonate(ServerWorld world) {
        if(detonated)return;var centre=localToWorld(Vec3d.ofCenter(CORE));
        if(!ReactorEscapeWindow.blastVolumeAvailable(world,centre))return;
        detonated=true; // Persistent at-most-once guard precedes material damage/effects.
        weaponBlast(centre,180,4); // Existing bounded atomic damage/topology; no item entity per cell.
        StructureShockwave.detonate(world,centre,this,null,4,4,5,0,0);
        // Remaining material stays as an inert, destructible physical wreck. No real-block handoff.
    }
    public static SkyUfoEntity findContaining(ServerWorld world,Vec3d pos) {
        for(var weak:ACTIVE.values()){var ufo=weak.get();if(ufo!=null&&ufo.getWorld()==world&&!ufo.isRemoved()&&!ufo.crashing&&ufo.containsPos(pos))return ufo;}return null;
    }
    public static SkyUfoEntity findNear(ServerWorld world,BlockPos pos,double range) {
        SkyUfoEntity best=null;double distance=range*range;
        for(var weak:ACTIVE.values()){var ufo=weak.get();if(ufo==null||ufo.getWorld()!=world||ufo.isRemoved()||ufo.crashing)continue;double d=ufo.getCorePos().getSquaredDistance(pos);if(d<distance){distance=d;best=ufo;}}return best;
    }
    /** Physical local cells are damaged by BlockBody's weapon/explosion adapter, not world block callbacks. */
    public static void notifyCoreBroken(ServerWorld world,BlockPos pos){}
    public static void notifyBombDetonation(ServerWorld world,BlockPos pos,float power){}
    public static boolean tryReactorDump(ServerWorld world,PlayerEntity user) {
        if (!world.getServer().isOnThread() || user.getWorld() != world || !user.isAlive()
                || user.isSpectator() || !user.getAbilities().allowModifyWorld) return false;
        var ufo = findContaining(world, user.getPos());
        if (ufo == null || !ufo.hasPoweredReactor()) return false;
        var core = ufo.localToWorld(Vec3d.ofCenter(CORE));
        var eye = user.getEyePos();
        if (eye.squaredDistanceTo(core) > 25 || !world.canPlayerModifyAt(user, BlockPos.ofFloored(core))) return false;
        var target = BodyBlockInteraction.target(user, eye, core.subtract(eye), 5);
        if (target.isEmpty() || target.get().body() != ufo || !target.get().hit().localBlock().equals(CORE)) return false;
        ufo.destroyFromCore(world, user, "reactor dump");
        return ufo.crashing;
    }
    /** Legacy debug mode can no longer convert this hull into a world block copy. */
    public void forceVirtualFlight(ServerWorld world,boolean virtual){}
    public void debugOutlineBox(ServerWorld world){var p=physicsCentre();world.spawnParticles(ParticleTypes.END_ROD,p.x,p.y,p.z,8,radius(),1,radius(),0);}
    @Override public void remove(RemovalReason reason) {
        UfoControlSystem.releaseBody(this);
        if(getWorld() instanceof ServerWorld world&&world.getEntity(getUuid())==this
                &&(reason.shouldDestroy()||reason==RemovalReason.CHANGED_DIMENSION))escorts.carrierLost(this,world);
        if(turret!=null&&(reason.shouldDestroy()||reason==RemovalReason.CHANGED_DIMENSION))turret.detach(this);
        var ref=ACTIVE.get(getUuid());if(ref!=null&&ref.get()==this)ACTIVE.remove(getUuid());super.remove(reason);
    }
    @Override protected void readCustomDataFromNbt(NbtCompound n) {
        if(n.contains("shape",NbtElement.COMPOUND_TYPE)&&n.contains("body",NbtElement.COMPOUND_TYPE))super.readCustomDataFromNbt(n);
        int schema=n.getInt("physicalUfoSchema");
        if(schema>2)throw new IllegalArgumentException("unsupported physical UFO schema");
        initialized=schema>=1;legacyThrusters=schema==1||n.getBoolean("legacyThrusters");crashing=n.getBoolean("crashing");detonated=n.getBoolean("detonated");
        legacyMotionPending=schema==0&&(n.getBoolean("legacyMotionPending")
            ||!n.contains("physicalUfoSchema")&&n.getBoolean("hull"));
        cruiseYaw=n.getDouble("cruise");cruiseAltitude=n.getDouble("cruiseAltitude");autopilot=!n.contains("autopilot")||n.getBoolean("autopilot");
        crashTicks=Math.max(0,n.getInt("crashTicks"));
        if(n.contains("reactorEscapeTicks")&&!n.contains("reactorEscapeTicks",NbtElement.INT_TYPE))throw new IllegalArgumentException("Invalid reactor escape delay type");
        reactorEscapeTicks=n.contains("reactorEscapeTicks")?n.getInt("reactorEscapeTicks"):ReactorEscapeWindow.DEFAULT_TICKS;
        if(!ReactorEscapeWindow.validDelay(reactorEscapeTicks))throw new IllegalArgumentException("Invalid reactor escape delay");
        reactorFailureCause=n.contains("reactorFailureCause",NbtElement.STRING_TYPE)?n.getString("reactorFailureCause"):"reactor material destroyed";
        if(reactorFailureCause.length()>96)throw new IllegalArgumentException("Oversized reactor failure reason");
        reactorWarningSent=false; // Reannounce actual remaining time on return, never restart the clock.
        if(!Double.isFinite(cruiseYaw)||!Double.isFinite(cruiseAltitude))throw new IllegalArgumentException("non-finite UFO controller");
        if(n.contains("destructionMode"))destructionMode=DestructionMode.valueOf(n.getString("destructionMode"));
        if(legacyMotionPending&&crashing){
            // Historical fall age is unrelated to the modern reactor clock.
            reactorEscapeTicks=0;
            destructionMode=DestructionMode.CRASH;
            if(n.contains("crashReason",NbtElement.STRING_TYPE)){
                String reason=n.getString("crashReason");
                if(!reason.isBlank())reactorFailureCause=reason.substring(0,Math.min(96,reason.length()));
            }
        }
        laserCooldown=MathHelper.clamp(n.getInt("laserCooldown"),0,8);rocketCooldown=MathHelper.clamp(n.getInt("rocketCooldown"),0,24);
        turret=n.contains("turret",NbtElement.COMPOUND_TYPE)?SkyUfoTurret.read(n.getCompound("turret")):null;
        repairStock = n.contains("mothershipParts", NbtElement.INT_TYPE)
                ? Math.clamp(n.getInt("mothershipParts"), 0, SkyUfoMothership.CAPACITY) : -1;
        escorts.read(n,getUuid());
        cargo.read(n);
    }
    @Override protected void writeCustomDataToNbt(NbtCompound n) {
        super.writeCustomDataToNbt(n);n.putInt("physicalUfoSchema",initialized?2:0);n.putBoolean("legacyThrusters",legacyThrusters);n.putBoolean("crashing",crashing);n.putBoolean("detonated",detonated);
        // A world save can serialize a loaded hull before its first owner-thread tick.
        if(legacyMotionPending)n.putBoolean("legacyMotionPending",true);
        n.putDouble("cruise",cruiseYaw);n.putDouble("cruiseAltitude",cruiseAltitude);n.putBoolean("autopilot",UfoControlSystem.savedAutopilot(this,autopilot));n.putInt("crashTicks",crashTicks);
        n.putInt("reactorEscapeTicks",reactorEscapeTicks);n.putString("reactorFailureCause",reactorFailureCause);
        n.putString("destructionMode",destructionMode.name());n.putInt("laserCooldown",laserCooldown);n.putInt("rocketCooldown",rocketCooldown);
        if(turret!=null)n.put("turret",turret.write());
        if (isMothership()) n.putInt("mothershipParts", repairStock);
        escorts.write(n,getUuid());
        cargo.write(n,this);
    }
}
