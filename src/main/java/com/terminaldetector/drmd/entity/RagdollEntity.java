package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.d6.D6PortalTransform;
import com.terminaldetector.drmd.physics.PhysicsTarget;
import com.terminaldetector.drmd.physics.ragdoll.RagdollRig;
import com.terminaldetector.drmd.physics.ragdoll.RagdollSimulation;
import com.terminaldetector.drmd.physics.ragdoll.RagdollSweep;
import com.terminaldetector.drmd.physics.ragdoll.RagdollSleepController;
import com.terminaldetector.drmd.physics.ragdoll.RagdollRestCertificate;
import com.terminaldetector.drmd.physics.ragdoll.RagdollDebrisGroups;
import com.terminaldetector.drmd.physics.ragdoll.RagdollPortalTransfer;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import com.terminaldetector.drmd.entity.model.FlightWreckRig;
import com.terminaldetector.drmd.entity.model.DroneModuleRig;
import com.terminaldetector.drmd.world.mega.SkyUfoEscorts.Slot;
import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.entity.model.TripodWreckRig;
import com.terminaldetector.drmd.entity.model.ShapesWreckRig;
import com.terminaldetector.drmd.entity.mob.ShapesInfantryEntity;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.physics.OrientationFrame;
import com.terminaldetector.drmd.world.gravity.ActorFrames;
import com.terminaldetector.drmd.flight.FlightEnvironment;
import com.terminaldetector.drmd.world.gravity.MoonGravity;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.gravity.GravityFields;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Server-authoritative articulated wreck. The entity is only an adapter: segment dynamics stay in
 * {@link RagdollSimulation}, while this class supplies Minecraft terrain, gravity, persistence and
 * replication.
 */
public final class RagdollEntity extends Entity implements PhysicsTarget {
	private static final TrackedData<NbtCompound> POSE = DataTracker.registerData(
			RagdollEntity.class, TrackedDataHandlerRegistry.NBT_COMPOUND);
	private static final int MAX_LIFETIME_TICKS = 20 * 60;
	private static final double CONTACT_EPSILON = 1.0e-5;

	public record RenderPart(Vec3 position, Quat rotation) {}
	private record Push(Vec3 normal, double depth) {}

	private RagdollRig rig = RagdollRig.scoutDrone();
    private FlightEnemyKind flightHull;
    private AiRole airframe;
    private Slot escortFrame;
    public Slot escortFrame(){return escortFrame;}
    private int airframeWear;
    // A recoverable strip is a finite part of the donor inventory. Wrecks created
    // by commands, old saves and non-machine rigs never mint supplies.
    private static final TrackedData<Byte> CLAMPS=DataTracker.registerData(RagdollEntity.class,TrackedDataHandlerRegistry.BYTE);
    private int serviceStock;
    private void syncStock(){
        dataTracker.set(CLAMPS,(byte)((serviceStock+DroneEntity.STRIP-1)/DroneEntity.STRIP));
    }
    public int loadedClamps(){return dataTracker.get(CLAMPS);}
    public boolean serviceAccessible(ServerWorld world){
        return serviceStock>0&&getWorld()==world&&world.getServer().isOnThread()&&!isRemoved()&&isAlive()
            &&world.getEntity(getUuid())==this && rigVersionSupported() && physicalLifeTicks()>12
            && (airframe!=null||flightHull!=null)&&world.shouldTickEntity(getBlockPos())
            &&physicsVelocity().lengthSquared()<4
            &&!com.terminaldetector.drmd.world.contraption.PartGrip.held(getUuid())
            &&!com.terminaldetector.drmd.physics.GravyPhysics.held(getUuid());
    }
    int removeServiceStock(int limit){
        if(limit<=0||!(getWorld() instanceof ServerWorld world)||!serviceAccessible(world))return 0;
        int moved=Math.min(limit,serviceStock);
        serviceStock-=moved;
        syncStock();
        return moved;
    }
    public AiRole airframe(){return airframe;}
    public int airframeWear(){return airframeWear;}
    private float hullScale=1;
    private int rigVersion=FlightWreckRig.LEGACY_VERSION;
    private int tripodSections=TripodWreckRig.FULL;
    private int tripodWear;
    public int tripodWear(){return tripodWear;}
    /** One owned optional metadata bundle; unsupported physics stays opaque and has no authority. */
    private NbtCompound opaqueRigData;
    private boolean hasRenderPose;
	private RagdollSimulation simulation = new RagdollSimulation(
			rig, new Vec3(0, 0, 0), Quat.IDENTITY, new Vec3(0, 0, 0));
	private List<RenderPart> previousRenderParts = restRenderParts();
	private List<RenderPart> currentRenderParts = restRenderParts();
	private int lifeTicks;
	private final RagdollSleepController rest=new RagdollSleepController();
	private final RagdollRestCertificate restContacts=new RagdollRestCertificate();
	private List<com.terminaldetector.drmd.d6.D6PhysicsBody.Snapshot> certifiedBodies=List.of();
	private List<com.terminaldetector.drmd.d6.D6Mat3> certifiedInertias=List.of();
	private List<Double> certifiedMasses=List.of();
	private List<RagdollRestCertificate.Footprint> restSupports=List.of();
	private double restPlane;
	private long simulatedPhysicsTicks,skippedPhysicsTicks;
	private boolean observeRestContacts;
	private String restReason="new";
	private double lastCornerSpeed,lastRestEnergy,lastLinearResidual=Double.NaN,lastAngularResidual=Double.NaN;
	private String restSupportFault="unobserved";
	private int restSupportPart=-1;
	private double restSupportBottom=Double.NaN,restSupportPlane=Double.NaN,lastContactEndGap;
	public record RestObservation(String reason,double cornerSpeed,double energy,double linearResidual,double angularResidual,int quietTicks,String supportFault,int supportPart,double supportBottom,double supportPlane,double contactEndGap){}
	public RestObservation restObservation(){return new RestObservation(restReason,lastCornerSpeed,lastRestEnergy,lastLinearResidual,lastAngularResidual,rest.quietTicks(),restSupportFault,restSupportPart,restSupportBottom,restSupportPlane,lastContactEndGap);}
	private java.util.UUID debrisGroup;
	private String debrisCause="legacy";
	private long debrisBorn;
	private NbtCompound opaqueDebrisData;
	public boolean isPhysicsSleeping(){return rest.sleeping();}
	public long simulatedPhysicsTicks(){return simulatedPhysicsTicks;}
	public long skippedPhysicsTicks(){return skippedPhysicsTicks;}
	public int physicalLifeTicks(){return lifeTicks;}
	public java.util.UUID debrisGroupId(){return debrisGroup;}
	public void wakeFromDebrisGroup(){rest.wake();certifiedBodies=List.of();if(debrisGroup!=null)refreshDebrisGroup();}
	private void wakePhysics(){
		if(getWorld() instanceof ServerWorld world&&debrisGroup!=null)RagdollDebrisGroups.get(world).wake(world,debrisGroup);
		wakeFromDebrisGroup();
	}
	public boolean readyForDebrisRest(){return rest.ready()&&certificateUnchanged();}
	private boolean certificateUnchanged(){
		if(certifiedBodies.size()!=simulation.parts().size())return false;
		for(int i=0;i<certifiedBodies.size();i++){
			var body=simulation.parts().get(i).body();
			if(!body.matches(certifiedBodies.get(i))||body.mass()!=certifiedMasses.get(i)||!body.inertia().equals(certifiedInertias.get(i)))return false;
		}
		return true;
	}
	private void refreshDebrisGroup(){
		if(!(getWorld() instanceof ServerWorld world)||world.getEntity(getUuid())!=this||!rigVersionSupported()||opaqueDebrisData!=null||isRemoved())return;
		if(debrisGroup==null){debrisGroup=getUuid();debrisBorn=world.getTime();}
		if(!RagdollDebrisGroups.get(world).join(debrisGroup,debrisCause,debrisBorn,new RagdollDebrisGroups.Member(getUuid(),simulation.totalMass(),simulation.parts().size(),lifeTicks,rest.sleeping(),shapesHull()?ShapesWreckRig.ID:tripodHull()?TripodWreckRig.ID:flightHull==null?"scout":flightHull.id)))
			com.terminaldetector.drmd.diag.DiagTrace.count("ragdoll.groupAdmissionRefused");
	}
	// Replicated discontinuity frame only; persistent rig/identity/lifetime schemas are unchanged.
	private int portalPoseEpoch;
	/** Non-consuming ordinary metadata publication after a prepared portal commit. */
	public List<DataTracker.SerializedEntry<?>> portalTrackedPose(){return List.of(DataTracker.SerializedEntry.of(POSE,dataTracker.get(POSE)));}
	private Quat portalRenderFrame = Quat.IDENTITY;

	public RagdollEntity(EntityType<? extends RagdollEntity> type, World world) {
		super(type, world);
		setNoGravity(true);
	}

	@Override
	protected void initDataTracker(DataTracker.Builder builder) {
		builder.add(POSE, new NbtCompound());
        builder.add(CLAMPS,(byte)0);
	}

	/** Spawn the current five-part scout wreck at a world-space centre. */
	public static RagdollEntity spawnScout(ServerWorld world, Vec3d origin, Vec3d velocityPerTick) {
        return spawnScout(world,origin,velocityPerTick,Quat.IDENTITY);
    }

    private static RagdollEntity spawnScout(ServerWorld world,Vec3d origin,Vec3d velocityPerTick,Quat rotation) {
        return spawnHull(world,origin,velocityPerTick,rotation,null,1);
    }

    private static RagdollEntity spawnHull(ServerWorld world,Vec3d origin,Vec3d velocityPerTick,Quat rotation,FlightEnemyKind kind,float scale) {
        return spawnRig(world,origin,velocityPerTick,rotation,kind,scale,FlightWreckRig.currentVersion(kind));
    }

    private static RagdollEntity spawnRig(ServerWorld world,Vec3d origin,Vec3d velocityPerTick,Quat rotation,
                                           FlightEnemyKind kind,float scale,int version) {
        return spawnRig(world,origin,velocityPerTick,rotation,kind,scale,version,null,0,null);
    }

    private static RagdollEntity spawnRig(ServerWorld world,Vec3d origin,Vec3d velocityPerTick,Quat rotation,
                                           FlightEnemyKind kind,float scale,int version,AiRole role,int wear,Slot escort) {
        RagdollEntity ragdoll = ModEntities.RAGDOLL.create(world);
		if (ragdoll == null) return null;
        ragdoll.configureHull(kind,scale,version,role,wear,escort);
		Vec3 originD6 = pure(origin);
		Vec3 velocityD6 = pure(velocityPerTick).scaled(20);
		ragdoll.simulation = new RagdollSimulation(ragdoll.rig, originD6, rotation, velocityD6);
		ragdoll.syncEntityFromSimulation();
		ragdoll.dataTracker.set(POSE, ragdoll.trackedPose());
		return world.spawnEntity(ragdoll) ? ragdoll : null;
	}

    public static RagdollEntity spawnFromShapes(ShapesInfantryEntity actor, DamageSource cause, boolean armed) {
        float scale=actor.getScale();
        if (!(actor.getWorld() instanceof ServerWorld world) || actor.isAlive() || actor.hasVehicle()
                || !com.terminaldetector.drmd.physics.PhysicsProfileState.expanded(world)
                || !FlightWreckRig.validScale(scale)) return null;
        var wreck=ModEntities.RAGDOLL.create(world);
        if(wreck==null)return null;
        wreck.configureHull(null,scale,ShapesWreckRig.VERSION);
        var yaw=ImmPtlQuaternions.rotationByRadians(new Vec3(0,1,0),-Math.toRadians(actor.bodyYaw));
        var frame=ImmPtlQuaternions.hamiltonProduct(OrientationFrame.fromUp(ActorFrames.up(actor)),yaw).normalized();
        wreck.simulation=new RagdollSimulation(wreck.rig,pure(actor.getPos()),frame,pure(actor.getVelocity()).scaled(20));
        double stride=Math.cos(actor.limbAnimator.getPos()*.6662)*Math.min(1,actor.limbAnimator.getSpeed())*.7;
        ShapesWreckRig.pose(wreck.simulation,armed,Math.toRadians(MathHelper.wrapDegrees(actor.getHeadYaw()-actor.bodyYaw)),
                Math.toRadians(actor.getPitch()),MathHelper.clamp(stride,-.4,.4));
        wreck.syncEntityFromSimulation();
        wreck.dataTracker.set(POSE,wreck.trackedPose());
        if(!world.spawnEntity(wreck))return null;
        wreck.debrisGroup=RagdollDebrisGroups.causeGroup(world,cause);
        wreck.debrisCause=cause.getName();
        wreck.debrisBorn=world.getTime();
        wreck.refreshDebrisGroup();
        return wreck;
    }

    /** Pose the chosen material before publishing anything to the world. */
    private static RagdollEntity prepareTripod(ServerWorld world,TripodEntity actor,int sections) {
        float scale=actor.getHeight()/6f;
        if(actor.isStowed()||actor.hasVehicle()||!world.getServer().isOnThread()
            ||!com.terminaldetector.drmd.physics.PhysicsProfileState.expanded(world)
            ||!FlightWreckRig.validScale(scale))return null;
        Quat yaw=ImmPtlQuaternions.rotationByRadians(new Vec3(0,1,0),-Math.toRadians(actor.bodyYaw));
        Quat rotation=ImmPtlQuaternions.hamiltonProduct(OrientationFrame.fromUp(ActorFrames.up(actor)),yaw).normalized();
        var wreck=ModEntities.RAGDOLL.create(world);
        if(wreck==null)return null;
        int version=sections==TripodWreckRig.FULL?TripodWreckRig.VERSION:TripodWreckRig.SECTION_VERSION;
        wreck.configureHull(null,scale,version,null,0,null,sections);
        wreck.simulation=new RagdollSimulation(wreck.rig,pure(actor.getPos()),rotation,pure(actor.getVelocity()).scaled(20));
        TripodWreckRig.pose(wreck.simulation,actor,sections);
        for(int i=0;i<3;i++)if((sections&1<<i)!=0){
            int damage=(sections&TripodWreckRig.CHASSIS)==0?255:Math.round(actor.legDamage(i)*255);
            wreck.tripodWear|=damage<<(8*i);
        }
        wreck.syncEntityFromSimulation();
        wreck.dataTracker.set(POSE,wreck.trackedPose());
        return wreck;
    }

    /** Only a reserved live socket may separate. Spawn callbacks can veto or
     * even kill the source; in that case its own death path owns the leg. */
    public static RagdollEntity separateTripodLeg(TripodEntity actor,int leg) {
        if(!(actor.getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()
                ||world.getEntity(actor.getUuid())!=actor||!actor.claimLegRelease(leg))return null;
        var sourceType=actor.tripodClass();
        var sourcePosition=actor.getPos();
        var piece=prepareTripod(world,actor,1<<leg);
        if(piece==null||!world.shouldTickEntity(piece.getBlockPos())
                ||!piece.insideLoadedWorld(piece.getBoundingBox()))return null;
        piece.debrisGroup=actor.getUuid();
        piece.debrisCause="tripod_leg";
        piece.debrisBorn=world.getTime();
        boolean accepted=false;
        try{
            accepted=world.spawnEntity(piece)&&world.getEntity(piece.getUuid())==piece&&piece.isAlive()
                &&actor.separatingLeg(leg)&&world.getEntity(actor.getUuid())==actor
                &&actor.tripodClass()==sourceType&&actor.getPos().equals(sourcePosition);
            return accepted?piece:null;
        }finally{
            if(!accepted&&!piece.isRemoved())piece.discard();
        }
    }

    /** The surviving chassis receives only material still owned by the walker. */
    public static RagdollEntity spawnFromTripod(TripodEntity actor, DamageSource source) {
        if(!(actor.getWorld() instanceof ServerWorld world)||actor.isAlive())return null;
        int sections=TripodWreckRig.FULL&~actor.detachedLegMask();
        var wreck=prepareTripod(world,actor,sections);
        if(wreck==null||!world.spawnEntity(wreck)||!wreck.isAlive())return null;
        wreck.debrisGroup=sections==TripodWreckRig.FULL?RagdollDebrisGroups.causeGroup(world,source):actor.getUuid();
        wreck.debrisCause=source.getName();
        wreck.debrisBorn=world.getTime();
        wreck.refreshDebrisGroup();
        return wreck;
    }

	/** Replace a destroyed combat drone with physical wreckage carrying its momentum. */
	public static RagdollEntity spawnFromDrone(DroneEntity drone, DamageSource source) {
		if (!(drone.getWorld() instanceof ServerWorld world) || !com.terminaldetector.drmd.physics.PhysicsProfileState.expanded(world)) return null;
		Vec3d origin = drone.getPos().add(0, drone.getHeight() * .5, 0);
		var rotation=com.terminaldetector.drmd.entity.model.FlightHullPose.physicalRotation(drone.getYaw(),drone.getPitch(),drone.getFlightRoll());
		var kind=drone instanceof FlightEnemyEntity typed?typed.kind():null;
        RagdollEntity ragdoll = spawnRig(world,origin,drone.getVelocity(),rotation,kind,drone.getScale(),
            kind==null?DroneModuleRig.VERSION:FlightWreckRig.currentVersion(kind),
            kind==null?drone.getRole():null,drone.moduleState(),kind==null?drone.escortFrame():null);
		if (ragdoll == null) return null;
        // Only a successful spawn can take ownership. A repeated callback has no second reserve.
        ragdoll.serviceStock=drone.handOffStock();
        ragdoll.syncStock();

		Entity cause = source.getSource();
		Vec3d direction = cause == null ? drone.getVelocity() : origin.subtract(cause.getPos());
		if (direction.lengthSquared() < 1.0e-8) direction = new Vec3d(0, 1, 0);
		Vec3d impulse = direction.normalize().multiply(8.0);
		// Strike a spar rather than the centre so the death begins as a tumble, not a falling icon.
		ragdoll.applyPhysicsImpulse(origin.add(.35, .12, 0), impulse);
		ragdoll.debrisGroup=RagdollDebrisGroups.causeGroup(world,source);ragdoll.debrisCause=source.getName();ragdoll.debrisBorn=world.getTime();ragdoll.refreshDebrisGroup();
		return ragdoll;
	}

	@Override
	public void tick() {
		super.tick();
		setNoGravity(true);
		if (getWorld().isClient) {
			updateClientBounds();
			return;
		}
        if(!rigVersionSupported())return;
        boolean heldTripod=tripodHull()&&lifeTicks>=MAX_LIFETIME_TICKS
            &&com.terminaldetector.drmd.physics.GravyPhysics.held(getUuid());
		if (!heldTripod && !com.terminaldetector.drmd.world.contraption.PartGrip.held(getUuid()) && ++lifeTicks > MAX_LIFETIME_TICKS) {
			discard();
			return;
		}

		Vec3 gravity = gravityVector();
		refreshDebrisGroup();
		if(rest.sleeping()){
			if(certificateUnchanged()&&staticRestEnvironment(gravity,restSupports,restPlane)&&restInterestClear()&&rest.skipTick()){
				restReason="sleep";skippedPhysicsTicks++;refreshDebrisGroup();return;
			}
			wakePhysics();
		}
		observeRestContacts=cornerSpeed()<=RagdollSleepController.MAX_CORNER_SPEED;
		if(observeRestContacts){
			Vec3 systemCentre=simulation.centreOfMass();double systemRadius=0;
			for(var part:simulation.parts())systemRadius=Math.max(systemRadius,part.body().position().minus(systemCentre).length()+part.segment().halfExtents().length());
			restContacts.begin(systemCentre,gravity,simulation.totalMass(),systemRadius,.05);
		}
		if (tripodHull() || shapesHull()) tripodTerrain = new java.util.IdentityHashMap<>();
		try {
			simulation.step(.05, gravity, RagdollSimulation.DEFAULT_SUBSTEPS,
					RagdollSimulation.DEFAULT_SOLVER_ITERATIONS, this::resolveTerrain);
		} finally {
			tripodTerrain = null;
		}
		simulatedPhysicsTicks++;
		// Mild air/contact loss prevents a permanently vibrating corpse without erasing a weapon throw.
		for (RagdollSimulation.Part part : simulation.parts()) {
			part.body().withLinearVelocity(part.body().linearVelocity().scaled(.998));
			part.body().withAngularMomentum(part.body().angularMomentum().scaled(.994));
		}
		syncEntityFromSimulation();
		dataTracker.set(POSE, trackedPose());
		velocityModified = true;
		lastCornerSpeed=cornerSpeed();
		if(!observeRestContacts||lastCornerSpeed>RagdollSleepController.MAX_CORNER_SPEED){
			restReason=lastCornerSpeed>RagdollSleepController.MAX_CORNER_SPEED?"moving":"new-quiet-sample";
			lastLinearResidual=Double.NaN;lastAngularResidual=Double.NaN;rest.wake();certifiedBodies=List.of();refreshDebrisGroup();return;
		}
		double speed=0,energy=0;var poses=new ArrayList<RagdollSleepController.Pose>();
		for(var part:simulation.parts()){
			var body=part.body();double radius=part.segment().halfExtents().length();
			speed=Math.max(speed,body.linearVelocity().length()+body.angularVelocity().length()*radius);
			energy+=.5*body.mass()*body.linearVelocity().lengthSquared()+.5*body.angularVelocity().dot(body.angularMomentum());
			poses.add(new RagdollSleepController.Pose(body.position(),body.rotation(),radius));
		}
		lastRestEnergy=energy;lastLinearResidual=restContacts.linearResidual();lastAngularResidual=restContacts.angularResidual();
		boolean wrench=restContacts.balanced(),joints=wrench&&jointRestValid(),support=joints&&staticRestEnvironment(gravity,restContacts.footprints(),restContacts.plane());
		boolean candidate=wrench&&joints&&support;
		restReason=!wrench?"contact-wrench":!joints?"joint-error":!support?"static-support":"quiet-window";
		if(rest.observe(candidate,poses,speed,energy,.5*simulation.totalMass()*RagdollSleepController.MAX_CORNER_SPEED*RagdollSleepController.MAX_CORNER_SPEED)){
			certifiedBodies=simulation.parts().stream().map(p->p.body().snapshot()).toList();
			certifiedInertias=simulation.parts().stream().map(p->p.body().inertia()).toList();
			certifiedMasses=simulation.parts().stream().map(p->p.body().mass()).toList();
			restSupports=restContacts.footprints();restPlane=restContacts.plane();
			if(restInterestClear()){rest.sleep();restReason="sleep";}else restReason="interest";
		}else certifiedBodies=List.of();
		refreshDebrisGroup();
	}
	private double cornerSpeed(){
		double speed=0;
		for(var part:simulation.parts()){
			var body=part.body();double linear=body.linearVelocity().length();
			if(linear>RagdollSleepController.MAX_CORNER_SPEED)return linear;
			double candidate=linear+body.angularVelocity().length()*part.segment().halfExtents().length();
			speed=Math.max(speed,candidate);if(speed>RagdollSleepController.MAX_CORNER_SPEED)return speed;
		}
		return speed;
	}

	private boolean jointRestValid(){
		for(int i=0;i<rig.joints().size();i++){
			if(simulation.jointError(i)>.01)return false;var joint=rig.joints().get(i);var limit=joint.angularLimits();
			if(limit!=null){var angle=com.terminaldetector.drmd.physics.ragdoll.RagdollAngularLimit.angles(simulation.parts().get(joint.first()).body().rotation(),simulation.parts().get(joint.second()).body().rotation(),limit);
				if(angle.swing()>limit.maxSwing()+.001||angle.twist()<limit.minTwist()-.001||angle.twist()>limit.maxTwist()+.001)return false;}
		}
		return true;
	}
	private boolean restInterestClear(){
		for(var player:getWorld().getPlayers())if(!player.isRemoved()&&player.squaredDistanceTo(this)<32*32)return false;
		for(var other:getWorld().getOtherEntities(this,getBoundingBox().expand(8),e->e instanceof PhysicsTarget||e instanceof net.minecraft.entity.LivingEntity||e instanceof net.minecraft.entity.ItemEntity)){
			if(other instanceof RagdollEntity body&&debrisGroup!=null&&debrisGroup.equals(body.debrisGroup)){
                if(body.readyForDebrisRest()||separateDebrisInteraction(body))continue;
            }
			// Ordinary settled drops keep Vanilla's vertical bounce and their own item ticks.
			// They do not apply impulses to this D6 solver; a horizontal interaction remains a veto.
			if(other instanceof net.minecraft.entity.ItemEntity item&&item.isOnGround()&&item.getVelocity().horizontalLengthSquared()<1e-8)continue;
			return false;
		}
		return true;
	}
    /** Same-cause metadata is ownership, not a physical joint between separate wrecks.
     * A broad8m lookup still admits every source; exclude only two known, disjoint actual hull
     * predictors. Pending impulses/portals already wake this whole group synchronously.
     */
    private boolean separateDebrisInteraction(RagdollEntity other){
        if(!other.rigVersionSupported()||other.isRemoved()||!other.jointRestValid())return false;
        var ours=com.terminaldetector.drmd.physics.ragdoll.RagdollRestSeparation.sweptParts(simulation,gravityVector());
        var theirs=com.terminaldetector.drmd.physics.ragdoll.RagdollRestSeparation.sweptParts(other.simulation,other.gravityVector());
        if(ours.isEmpty()||theirs.isEmpty())return false;
        for(var b:theirs.orElseThrow())if(!other.insideLoadedWorld(new Box(b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ())))return false;
        return com.terminaldetector.drmd.physics.ragdoll.RagdollRestSeparation.separated(ours.orElseThrow(),theirs.orElseThrow());
    }
	/** A common, known static horizontal support plane for the whole contact wrench, not one independent certificate per limb. */
	private boolean staticRestEnvironment(Vec3 gravity,List<RagdollRestCertificate.Footprint> supports,double plane){
		restSupportFault="ok";restSupportPart=-1;restSupportBottom=Double.NaN;restSupportPlane=plane;lastContactEndGap=0;
		if(supports.isEmpty()||simulation.parts().size()>RagdollSleepController.MAX_PARTS||Math.abs(gravity.y()+9.81)>1e-9||Math.abs(gravity.x())+Math.abs(gravity.z())>1e-9){restSupportFault="gravity-or-empty";return false;}
		var access=WorldAccess.of(getWorld());
		for(int index=0;index<simulation.parts().size();index++){
			Box box=partBox(simulation.parts().get(index));restSupportPart=index;restSupportBottom=box.minY;
			if(!insideLoadedWorld(box.expand(.001))){restSupportFault="unavailable-hull";return false;}
			if(getWorld().containsFluid(box)){restSupportFault="fluid-hull";return false;}
			if(getWorld().getBlockCollisions(this,box.contract(1e-7)).iterator().hasNext()){restSupportFault="intersecting-hull";return false;}
		}
		for(var footprint:supports){
			int index=footprint.part();restSupportPart=index;
			if(index<0||index>=simulation.parts().size()){restSupportFault="contact-index";return false;}
			restSupportBottom=partBox(simulation.parts().get(index)).minY;lastContactEndGap=Math.max(lastContactEndGap,Math.abs(restSupportBottom-plane));
			// Validate where the measured impulse actually occurred. A later joint correction may
			// lift that limb; its current endpoint is not an independent floor-support certificate.
			if(!Double.isFinite(footprint.plane())||Math.abs(plane-footprint.plane())>1e-4||Math.abs(plane-Math.rint(plane))>1e-9){restSupportFault="contact-plane";return false;}
			int y=MathHelper.floor(plane)-1;
			int x0=MathHelper.floor(footprint.minX()+1e-7),x1=MathHelper.floor(footprint.maxX()-1e-7),z0=MathHelper.floor(footprint.minZ()+1e-7),z1=MathHelper.floor(footprint.maxZ()-1e-7);
			long dx=(long)x1-x0+1,dz=(long)z1-z0+1;if(dx<=0||dz<=0||dx>64||dz>64||dx*dz>64){restSupportFault="footprint-budget";return false;}
			for(int x=x0;x<=x1;x++)for(int z=z0;z<=z1;z++){
				var pos=new net.minecraft.util.math.BlockPos(x,y,z);var known=access.readIfLoaded(pos);if(known.isEmpty()){restSupportFault="unknown-support";return false;}var state=known.get();
				if(state.hasBlockEntity()||!state.getFluidState().isEmpty()||state.getBlock() instanceof net.minecraft.block.FallingBlock||!state.isFullCube(getWorld(),pos)||!state.isOpaqueFullCube(getWorld(),pos)
						||com.terminaldetector.drmd.world.geometry.NaturalGeometry.material(state)!=com.terminaldetector.drmd.world.geometry.HybridMaterialPolicy.Mask.HARD_ENGINEERED){restSupportFault="non-static-support";return false;}
			}
		}
		return true;
	}
	private void terrainContact(RagdollSimulation.Part part,Vec3 normal,double support){
		var body=part.body();
		if(!observeRestContacts){body.contactImpulse(normal.scaled(-support),normal,.72);return;}
		Vec3 before=body.linearVelocity(),spin=body.angularMomentum();body.contactImpulse(normal.scaled(-support),normal,.72);
		if(body.linearVelocity()==before&&body.angularMomentum()==spin)return;
		Vec3 impulse=body.linearVelocity().minus(before).scaled(body.mass()),angular=body.angularMomentum().minus(spin);
		Box box=partBox(part);double bottom=box.minY;double plane=Math.abs(bottom-Math.rint(bottom))<.0001?Math.rint(bottom):Double.NaN;
		restContacts.contact(simulation.parts().indexOf(part),body.position(),impulse,angular,normal,plane,box.minX,box.maxX,box.minZ,box.maxZ);
	}

	private Vec3 gravityVector() {
		GravityFields.Sample field = GravityFields.sample(getWorld(), getPos());
		if (field == null || field.strength() < .05f || field.downDir().lengthSquared() < 1.0e-10) {
			if (!tripodHull() && !shapesHull()) return new Vec3(0, -9.81, 0);
			double ambient=FlightEnvironment.ambientGravity(getWorld(),getY());
			return ambient>0 ? new Vec3(0,-9.81*ambient,0)
					: pure(MoonGravity.relativePull(getWorld(),getPos())).scaled(9.81);
		}
		Vec3d down = field.downDir().normalize();
		return new Vec3(down.x, down.y, down.z).scaled(9.81 * field.strength());
	}

	// A 50-block machine can touch thousands of potential voxels in one solver pass.
	// Reuse loaded shape candidates only during this synchronous step, never between ticks.
	private record TerrainWindow(Box area, List<VoxelShape> shapes) {
		boolean covers(Box query) {
			return area.minX<=query.minX && area.minY<=query.minY && area.minZ<=query.minZ
				&& area.maxX>=query.maxX && area.maxY>=query.maxY && area.maxZ>=query.maxZ;
		}
	}
	private java.util.IdentityHashMap<RagdollSimulation.Part,TerrainWindow> tripodTerrain;
	private Iterable<VoxelShape> terrain(RagdollSimulation.Part part,Box query) {
		if (tripodTerrain==null) return getWorld().getBlockCollisions(this,query);
		var cache=tripodTerrain.get(part);
		if (cache==null || !cache.covers(query)) {
			Box area=query.expand(.6);
			if (!insideLoadedWorld(area)) area=query;
			if (!insideLoadedWorld(area)) return List.of();
			var candidates=new ArrayList<VoxelShape>();
			for (var shape:getWorld().getBlockCollisions(this,area)) {
				if (candidates.size()>=4096) return getWorld().getBlockCollisions(this,query);
				candidates.add(shape);
			}
			cache=new TerrainWindow(area,candidates);
			tripodTerrain.put(part,cache);
		}
		if(cache.shapes().isEmpty())return List.of();
		var narrow=VoxelShapes.cuboid(query);
		var shapes=cache.shapes();
		return () -> shapes.stream().filter(shape->query.intersects(shape.getBoundingBox())
				&& VoxelShapes.matchesAnywhere(shape,narrow,BooleanBiFunction.AND)).iterator();
	}

	private void resolveTerrain(RagdollSimulation.Part part, Vec3 fallbackPosition) {
		Box bounds = partBox(part);
		Box before=partBox(part.segment(),fallbackPosition,part.body().rotation());
		if (!insideLoadedWorld(union(before,bounds))) {
			part.body().withPosition(fallbackPosition)
					.withLinearVelocity(new Vec3(0, 0, 0))
					.withAngularMomentum(new Vec3(0, 0, 0));
			return;
		}
		// Endpoint-only penetration misses a thin wall when both ends of a substep are clear.
		// Sweep the same conservative box used below; full rotational CCD remains separate.
		Vec3 from=fallbackPosition,to=part.body().position();
		for(int contact=0;contact<4;contact++){
			Vec3 delta=to.minus(from);if(delta.lengthSquared()<1e-20)break;
			Box start=partBox(part.segment(),from,part.body().rotation());
			Box end=partBox(part.segment(),to,part.body().rotation());
			Box swept=union(start,end);
			if(!insideLoadedWorld(swept)){
				part.body().withPosition(fallbackPosition).withLinearVelocity(new Vec3(0,0,0)).withAngularMomentum(new Vec3(0,0,0));return;
			}
			Vec3 half=new Vec3((start.maxX-start.minX)*.5,(start.maxY-start.minY)*.5,(start.maxZ-start.minZ)*.5);
			RagdollSweep.Hit first=null;
			for(var shape:terrain(part,swept.expand(1e-7))){
				Box obstacle=shape.getBoundingBox();
				var hit=RagdollSweep.firstContact(from,to,half,new Vec3(obstacle.minX,obstacle.minY,obstacle.minZ),new Vec3(obstacle.maxX,obstacle.maxY,obstacle.maxZ));
				if(hit!=null&&(first==null||hit.fraction()<first.fraction()))first=hit;
			}
			if(first==null){part.body().withPosition(to);break;}
			Vec3 normal=first.normal();
			from=from.plus(delta.scaled(first.fraction())).plus(normal.scaled(CONTACT_EPSILON));
			part.body().withPosition(from);
			terrainContact(part,normal,projectionRadius(part,normal));
			Vec3 remaining=delta.scaled(1-first.fraction());double into=remaining.dot(normal);
			if(into<0)remaining=remaining.minus(normal.scaled(into));
			to=from.plus(remaining); // retain tangential travel; bound corner work to four contacts
		}

		for (int pass = 0; pass < 4; pass++) {
			bounds = partBox(part);
			Push best = null;
			for (var shape : terrain(part,bounds.contract(1.0e-7))) {
				Box obstacle = shape.getBoundingBox();
				if (!bounds.intersects(obstacle)) continue;
				Push candidate = minimumPush(bounds, obstacle);
				if (candidate != null && (best == null || candidate.depth() < best.depth())) best = candidate;
			}
			if (best == null) break;

			Vec3 normal = best.normal();
			part.body().withPosition(part.body().position().plus(normal.scaled(best.depth() + CONTACT_EPSILON)));
			double support = projectionRadius(part, normal);
			terrainContact(part,normal,support);
		}

		// Constraint correction can occasionally wedge a conservative OBB broadphase into a corner.
		// Do not let one bad contact inject NaNs or push the whole rig through the world.
		if (terrain(part,partBox(part).contract(1.0e-6)).iterator().hasNext()) {
			part.body().withPosition(fallbackPosition)
					.withLinearVelocity(new Vec3(0, 0, 0))
					.withAngularMomentum(new Vec3(0, 0, 0));
		}
	}

	private boolean insideLoadedWorld(Box box) {
		if (box.minY < getWorld().getBottomY() || box.maxY > getWorld().getTopY()) return false;
		var access = WorldAccess.of(getWorld());
		for (int x = MathHelper.floor(box.minX) >> 4; x <= MathHelper.floor(Math.nextDown(box.maxX)) >> 4; x++)
			for (int y = MathHelper.floor(box.minY) >> 4; y <= MathHelper.floor(Math.nextDown(box.maxY)) >> 4; y++)
				for (int z = MathHelper.floor(box.minZ) >> 4; z <= MathHelper.floor(Math.nextDown(box.maxZ)) >> 4; z++)
					if (!access.isVolumeAvailable(new D6ChunkPos(x, y, z))) return false;
		return getWorld().getWorldBorder().contains(box);
	}

	private static Push minimumPush(Box body, Box obstacle) {
		double[] depth = {
				obstacle.maxX - body.minX, body.maxX - obstacle.minX,
				obstacle.maxY - body.minY, body.maxY - obstacle.minY,
				obstacle.maxZ - body.minZ, body.maxZ - obstacle.minZ
		};
		Vec3[] normal = {
				new Vec3(1, 0, 0), new Vec3(-1, 0, 0),
				new Vec3(0, 1, 0), new Vec3(0, -1, 0),
				new Vec3(0, 0, 1), new Vec3(0, 0, -1)
		};
		int best = -1;
		for (int i = 0; i < depth.length; i++)
			if (depth[i] >= 0 && (best < 0 || depth[i] < depth[best])) best = i;
		return best < 0 ? null : new Push(normal[best], depth[best]);
	}

	private static double projectionRadius(RagdollSimulation.Part part, Vec3 axis) {
		Vec3 half = part.segment().halfExtents();
		Quat rotation = part.body().rotation();
		Vec3 x = rotation.rotate(new Vec3(half.x(), 0, 0));
		Vec3 y = rotation.rotate(new Vec3(0, half.y(), 0));
		Vec3 z = rotation.rotate(new Vec3(0, 0, half.z()));
		return Math.abs(axis.dot(x)) + Math.abs(axis.dot(y)) + Math.abs(axis.dot(z));
	}

	private static Box partBox(RagdollSimulation.Part part) {
		return partBox(part.segment(), part.body().position(), part.body().rotation());
	}

	private static Box partBox(RagdollRig.Segment segment, Vec3 position, Quat rotation) {
		Vec3 half = segment.halfExtents();
		Vec3 x = rotation.rotate(new Vec3(half.x(), 0, 0));
		Vec3 y = rotation.rotate(new Vec3(0, half.y(), 0));
		Vec3 z = rotation.rotate(new Vec3(0, 0, half.z()));
		double ex = Math.abs(x.x()) + Math.abs(y.x()) + Math.abs(z.x());
		double ey = Math.abs(x.y()) + Math.abs(y.y()) + Math.abs(z.y());
		double ez = Math.abs(x.z()) + Math.abs(y.z()) + Math.abs(z.z());
		return new Box(position.x() - ex, position.y() - ey, position.z() - ez,
				position.x() + ex, position.y() + ey, position.z() + ez);
	}

	private void syncEntityFromSimulation() {
		Vec3 centre = simulation.centreOfMass();
		Vec3 velocity = simulation.centreVelocity();
		setPosition(centre.x(), centre.y(), centre.z());
		setVelocity(velocity.x() / 20.0, velocity.y() / 20.0, velocity.z() / 20.0);
		setBoundingBox(combinedBounds());
	}

	private Box combinedBounds() {
		Box result = null;
		for (RagdollSimulation.Part part : simulation.parts())
			result = union(result, partBox(part));
		return result == null ? new Box(getPos(), getPos()).expand(.5) : result;
	}

	private static Box union(Box a, Box b) {
		if (a == null) return b;
		return new Box(Math.min(a.minX, b.minX), Math.min(a.minY, b.minY), Math.min(a.minZ, b.minZ),
				Math.max(a.maxX, b.maxX), Math.max(a.maxY, b.maxY), Math.max(a.maxZ, b.maxZ));
	}

	private void updateClientBounds() {
		Box bounds = null;
		for (int i = 0; i < Math.min(rig.segments().size(), currentRenderParts.size()); i++) {
			RenderPart pose = currentRenderParts.get(i);
			Vec3 world = pose.position().plus(pure(getPos()));
			bounds = union(bounds, partBox(rig.segments().get(i), world, pose.rotation()));
		}
		setBoundingBox(bounds == null ? new Box(getPos(), getPos()).expand(.5) : bounds);
	}

    public boolean shapesHull(){return rigVersion==ShapesWreckRig.VERSION;}
    public boolean tripodHull(){return rigVersion==TripodWreckRig.VERSION||rigVersion==TripodWreckRig.SECTION_VERSION;}
    public int tripodSections(){return tripodSections;}
    /** Ground rigs and legacy scouts have no flight hull. */
    public FlightEnemyKind flightHullKind(){return flightHull;}
    public float hullScale(){return hullScale;}
    public int rigVersion(){return rigVersion;}
    public boolean rigVersionSupported(){return opaqueRigData==null;}
    private boolean configureHull(FlightEnemyKind kind,float scale,int version){
        return configureHull(kind,scale,version,null,0,null);
    }
    private boolean configureHull(FlightEnemyKind kind,float scale,int version,AiRole role,int wear,Slot escort){
        return configureHull(kind,scale,version,role,wear,escort,TripodWreckRig.FULL);
    }
    private boolean configureHull(FlightEnemyKind kind,float scale,int version,AiRole role,int wear,Slot escort,int sections){
        if(flightHull==kind&&Float.compare(hullScale,scale)==0&&rigVersion==version&&airframe==role&&airframeWear==wear
                &&escortFrame==escort&&tripodSections==sections)return false;
        tripodSections=sections;
        escortFrame=escort;
        airframe=role;airframeWear=wear;
        flightHull=kind;hullScale=scale;rigVersion=version;
        // Unsupported metadata may use recognizable geometry for display, never v1 physics.
        rig=role!=null?DroneModuleRig.get(role,null,wear,escort).wreck(scale):shapesHull()?ShapesWreckRig.create(scale):tripodHull()?TripodWreckRig.create(scale,tripodSections):FlightWreckRig.create(kind,scale,FlightWreckRig.supportedVersion(version)?version:FlightWreckRig.LEGACY_VERSION);
        previousRenderParts=restRenderParts();currentRenderParts=previousRenderParts;return true;
    }
    private void writeHullIdentity(NbtCompound tag){
        if(opaqueRigData!=null){copyKeys(opaqueRigData,tag,List.of("hullVersion","flightHull","hullScale","rigVersion","airframeRole","airframeWear","escortFrame","tripodSections","tripodWear"));return;}
        if(rigVersion==TripodWreckRig.SECTION_VERSION)tag.putInt("tripodSections",tripodSections);
        if(tripodHull()&&tripodWear!=0)tag.putInt("tripodWear",tripodWear);
        if(airframe!=null)tag.putString("airframeRole",airframe.id);
        if(escortFrame!=null)tag.putString("escortFrame",escortFrame.id());
        if(airframeWear!=0)tag.putInt("airframeWear",airframeWear);
        tag.putInt("hullVersion",1);tag.putString("flightHull",airframe!=null?DroneModuleRig.ID:shapesHull()?ShapesWreckRig.ID:tripodHull()?TripodWreckRig.ID:flightHull==null?"":flightHull.id);tag.putFloat("hullScale",hullScale);tag.putInt("rigVersion",rigVersion);
    }
    private static boolean validTripodIdentity(NbtCompound tag,int version){
        if(version==TripodWreckRig.VERSION)return !tag.contains("tripodSections");
        if(version!=TripodWreckRig.SECTION_VERSION||!tag.contains("tripodSections",NbtElement.INT_TYPE)
                ||!tag.contains("hullScale",NbtElement.NUMBER_TYPE)||!FlightWreckRig.validScale(tag.getFloat("hullScale")))return false;
        int sections=tag.getInt("tripodSections");
        if(sections==TripodWreckRig.FULL||!TripodWreckRig.validSections(sections))return false;
        // Both persistent and tracked poses must have the exact compact order.
        var body=tag.contains("ragdoll")?tag.getCompound("ragdoll"):tag;
        return body.getList("parts",NbtElement.COMPOUND_TYPE).size()==TripodWreckRig.partCount(sections);
    }

    private boolean readHullIdentity(NbtCompound tag){
        int version=tag.contains("rigVersion")?tag.getInt("rigVersion"):FlightWreckRig.LEGACY_VERSION;
        boolean tripod=TripodWreckRig.ID.equals(tag.getString("flightHull"));
        boolean shapes=ShapesWreckRig.ID.equals(tag.getString("flightHull"));
        boolean drone=DroneModuleRig.ID.equals(tag.getString("flightHull"));
        AiRole role=drone?AiRole.fromId(tag.getString("airframeRole")):null;
        if(role!=null&&!role.id.equals(tag.getString("airframeRole")))role=null;
        Slot escort=drone&&tag.contains("escortFrame")?Slot.read(tag.getString("escortFrame")):null;
        boolean supported=drone
            ? tag.getInt("hullVersion")==1&&tag.contains("rigVersion",NbtElement.INT_TYPE)
                &&version==DroneModuleRig.VERSION&&role!=null
                &&(!tag.contains("escortFrame")||escort!=null&&escort.flightRole()==role)
            :tripod||shapes
            ? tag.getInt("hullVersion")==1 && tag.contains("rigVersion",NbtElement.INT_TYPE)
                && (shapes?version==ShapesWreckRig.VERSION:validTripodIdentity(tag,version))
            : !tag.contains("rigVersion") || tag.contains("rigVersion",NbtElement.INT_TYPE) && FlightWreckRig.supportedVersion(version);
        opaqueRigData=null;
        if(!supported){
            opaqueRigData=new NbtCompound();
            copyKeys(tag,opaqueRigData,List.of("hullVersion","flightHull","hullScale","rigVersion","airframeRole","airframeWear","escortFrame","tripodSections","tripodWear","ragdoll","life"));
            version=0; // explicit refused state, not legacy authority
        }
        FlightEnemyKind kind=null;float scale=1;
        if(tag.getInt("hullVersion")==1){for(var value:FlightEnemyKind.values())if(value.id.equals(tag.getString("flightHull"))){kind=value;break;}scale=tag.contains("hullScale",NbtElement.NUMBER_TYPE)?tag.getFloat("hullScale"):1;if(!FlightWreckRig.validScale(scale))scale=1;}
        tripodWear=tripod&&supported?tag.getInt("tripodWear")&0xffffff:0;
        return configureHull(kind,scale,version,supported?role:null,
            supported&&(drone||kind!=null)?DroneModuleRig.valid(tag.getInt("airframeWear")):0,supported?escort:null,
            supported&&tripod&&version==TripodWreckRig.SECTION_VERSION?tag.getInt("tripodSections"):TripodWreckRig.FULL);
    }

    private static void copyKeys(NbtCompound source,NbtCompound target,List<String> keys){
        for(String key:keys)if(source.contains(key))target.put(key,source.get(key).copy());
    }

	private NbtCompound trackedPose() {
		NbtCompound tag = new NbtCompound();
        writeHullIdentity(tag);
		if (portalPoseEpoch != 0) {
			tag.putInt("portalPoseEpoch", portalPoseEpoch);
			NbtCompound frame = new NbtCompound();
			putQuaternion(frame, portalRenderFrame);
			tag.put("portalRenderFrame", frame);
		}
		NbtList parts = new NbtList();
		Vec3 centre = simulation.centreOfMass();
		for (RagdollSimulation.Part part : simulation.parts()) {
			NbtCompound entry = new NbtCompound();
			putVector(entry, "p", part.body().position().minus(centre));
			putQuaternion(entry, part.body().rotation());
			parts.add(entry);
		}
		tag.put("parts", parts);
		return tag;
	}

	private NbtCompound persistentState() {
		NbtCompound tag = new NbtCompound();
		NbtList parts = new NbtList();
		for (RagdollSimulation.Part part : simulation.parts()) {
			NbtCompound entry = new NbtCompound();
			putVector(entry, "p", part.body().position());
			putQuaternion(entry, part.body().rotation());
			putVector(entry, "v", part.body().linearVelocity());
			putVector(entry, "l", part.body().angularMomentum());
			parts.add(entry);
		}
		tag.put("parts", parts);
		return tag;
	}

	private void loadPersistentState(NbtCompound tag) {
		NbtList parts = tag.getList("parts", NbtElement.COMPOUND_TYPE);
		if (parts.size() != simulation.parts().size()) return;
		for (int i = 0; i < parts.size(); i++) {
			NbtCompound entry = parts.getCompound(i);
			RagdollSimulation.Part part = simulation.parts().get(i);
			part.body().withPosition(readVector(entry, "p"))
					.withRotation(readQuaternion(entry))
					.withLinearVelocity(readVector(entry, "v"))
					.withAngularMomentum(readVector(entry, "l"));
		}
	}

	@Override
	public void onTrackedDataSet(TrackedData<?> data) {
		super.onTrackedDataSet(data);
		if (!getWorld().isClient || !POSE.equals(data) || currentRenderParts == null) return;
        var tag=dataTracker.get(POSE);boolean changed=readHullIdentity(tag);
        List<RenderPart> decoded=decodeTrackedPose(tag);
        if(decoded.size()!=rig.segments().size())return;
        int incomingEpoch=tag.getInt("portalPoseEpoch");
        Quat incomingFrame=tag.contains("portalRenderFrame",NbtElement.COMPOUND_TYPE)
                ?readQuaternion(tag.getCompound("portalRenderFrame")):Quat.IDENTITY;
        if (incomingEpoch != portalPoseEpoch) {
            // The native position packet precedes this frame. Never lerp the centre across worlds.
            prevX = lastRenderX = getX();
            prevY = lastRenderY = getY();
            prevZ = lastRenderZ = getZ();
        }
        List<RenderPart> preceding=currentRenderParts;
        if(hasRenderPose&&!changed&&incomingEpoch!=portalPoseEpoch)
            preceding=rotateRenderParts(preceding,ImmPtlQuaternions.hamiltonProduct(incomingFrame,portalRenderFrame.inverse()).normalized());
        previousRenderParts=hasRenderPose&&!changed&&preceding.size()==decoded.size()?preceding:decoded;
        portalPoseEpoch=incomingEpoch;portalRenderFrame=incomingFrame;
        currentRenderParts=decoded;hasRenderPose=true;
        // Geometry-only client mirror; simulation/impulses remain server authoritative.
        if(simulation.parts().size()!=rig.segments().size()||changed)simulation=new RagdollSimulation(rig,pure(getPos()),Quat.IDENTITY,new Vec3(0,0,0));
        for(int i=0;i<decoded.size();i++)simulation.parts().get(i).body().withPosition(pure(getPos()).plus(decoded.get(i).position())).withRotation(decoded.get(i).rotation());
        updateClientBounds();
	}

	private List<RenderPart> decodeTrackedPose(NbtCompound tag) {
		NbtList parts = tag.getList("parts", NbtElement.COMPOUND_TYPE);
		if (parts.size() != rig.segments().size()) return List.of();
		List<RenderPart> decoded = new ArrayList<>(parts.size());
		for (int i = 0; i < parts.size(); i++) {
			NbtCompound entry = parts.getCompound(i);
			decoded.add(new RenderPart(readVector(entry, "p"), readQuaternion(entry)));
		}
		return List.copyOf(decoded);
	}

	private List<RenderPart> restRenderParts() {
		List<RenderPart> result = new ArrayList<>(rig.segments().size());
		for (RagdollRig.Segment segment : rig.segments())
			result.add(new RenderPart(segment.restPosition(), Quat.IDENTITY));
		return List.copyOf(result);
	}

	public RagdollRig rig() { return rig; }
	public List<RenderPart> previousRenderParts() { return previousRenderParts; }
	public List<RenderPart> currentRenderParts() { return currentRenderParts; }
	public RagdollSimulation simulation() { return simulation; }
	public List<Box> partBounds() { return simulation.parts().stream().map(RagdollEntity::partBox).toList(); }

	/**
	 * Prepare the existing articulated body for a same-world rigid portal transaction. No state or
	 * tracking data changes here. The effective transform already includes shared exit clearance;
	 * destinationRemainder is used only to validate the remaining destination-side sweep.
	 */
	public Optional<PreparedPortalTransfer> preparePortalTransfer(D6PortalTransform transform, Vec3 destinationRemainder) {
		if (getWorld().isClient || isRemoved() || !rigVersionSupported()) return Optional.empty();
		var planned = RagdollPortalTransfer.prepare(simulation, transform, destinationRemainder);
		if (planned.isEmpty()) return Optional.empty();
		var motion = planned.get();
		List<Box> destination = new ArrayList<>(), sweepStart = new ArrayList<>();
		for (int i = 0; i < motion.destinationParts().size(); i++) {
			var end = motion.destinationParts().get(i);
			var start = motion.sweepStartParts().get(i);
			Box endBox = partBox(rig.segments().get(i), end.position(), end.rotation());
			Box startBox = partBox(rig.segments().get(i), start.position(), start.rotation());
			// Static terrain needs the complete compound hull and all of its post-plane remainder,
			// not the entity centre or its untranslated old broadphase.
			if (!portalVolumeClear(union(startBox, endBox))) return Optional.empty();
			destination.add(endBox);
			sweepStart.add(startBox);
		}
		return Optional.of(new PreparedPortalTransfer(motion, destination, sweepStart));
	}

	/** No loads: UNKNOWN volumes, border/height violations and terrain all refuse preparation. */
	private boolean portalVolumeClear(Box box) {
		if (!finite(new Vec3d(box.minX,box.minY,box.minZ)) || !finite(new Vec3d(box.maxX,box.maxY,box.maxZ))
				|| box.minY < getWorld().getBottomY() || box.maxY > getWorld().getTopY()
				|| !getWorld().getWorldBorder().contains(box)) return false;
		int x0=MathHelper.floor(box.minX-1)>>4, x1=MathHelper.floor(box.maxX+1)>>4;
		int y0=MathHelper.floor(box.minY-1)>>4, y1=MathHelper.floor(box.maxY+1)>>4;
		int z0=MathHelper.floor(box.minZ-1)>>4, z1=MathHelper.floor(box.maxZ+1)>>4;
		long dx=(long)x1-x0+1,dy=(long)y1-y0+1,dz=(long)z1-z0+1;
		if(dx<=0||dy<=0||dz<=0||dx>64||dy>64||dz>64||dx*dy*dz>64)return false;
		var access=WorldAccess.of(getWorld());
		for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++)for(int z=z0;z<=z1;z++)
			if(!access.isVolumeAvailable(new D6ChunkPos(x,y,z)))return false;
		return !getWorld().getBlockCollisions(this,box.contract(1.0e-7)).iterator().hasNext();
	}

	/** Immutable planned geometry plus a guarded, one-use commit to this existing entity. */
	public final class PreparedPortalTransfer {
		private final RagdollPortalTransfer.Prepared motion;
		private final RagdollSimulation sourceSimulation=simulation;
		private final World sourceWorld=getWorld();
		private final java.util.UUID sourceIdentity=getUuid();
		private final Vec3d sourcePosition=getPos(), sourceVelocity=getVelocity();
		private final Vec3 previousPosition=new Vec3(prevX,prevY,prevZ);
		private final Vec3 previousRenderPosition=new Vec3(lastRenderX,lastRenderY,lastRenderZ);
		private final List<RenderPart> sourcePreviousParts=previousRenderParts, sourceCurrentParts=currentRenderParts;
		private final int sourceAge=age, sourceLife=lifeTicks, sourceEpoch=portalPoseEpoch;
		private final List<Box> destination, sweepStart;
		private final Box destinationBounds;
		private boolean applied;

		private PreparedPortalTransfer(RagdollPortalTransfer.Prepared motion,List<Box> destination,List<Box> sweepStart) {
			this.motion=motion;
			this.destination=List.copyOf(destination);
			this.sweepStart=List.copyOf(sweepStart);
			Box bounds=null;
			for(Box box:destination)bounds=union(bounds,box);
			this.destinationBounds=bounds;
		}

		public List<Box> destinationPartBounds(){return destination;}
		public List<Box> sweepStartPartBounds(){return sweepStart;}
		public Box destinationBounds(){return destinationBounds;}
		public Vec3 destinationCentre(){return motion.destinationCentre();}

		/** Validate every transaction member before committing any member on the server thread. */
		public boolean current(){
			return !applied && !isRemoved() && !getWorld().isClient && getWorld()==sourceWorld
					&& getUuid().equals(sourceIdentity) && rigVersionSupported() && simulation==sourceSimulation
					&& age==sourceAge && lifeTicks==sourceLife && portalPoseEpoch==sourceEpoch
					&& getPos().equals(sourcePosition) && getVelocity().equals(sourceVelocity)
					&& new Vec3(prevX,prevY,prevZ).equals(previousPosition)
					&& new Vec3(lastRenderX,lastRenderY,lastRenderZ).equals(previousRenderPosition)
					&& previousRenderParts==sourcePreviousParts && currentRenderParts==sourceCurrentParts
					&& motion.current() && destinationStillClear();
		}

		private boolean destinationStillClear(){
			for(int i=0;i<destination.size();i++)
				if(!portalVolumeClear(union(sweepStart.get(i),destination.get(i))))return false;
			return true;
		}

		/** Commit once after whole-group acceptance; never follow this with a generic entity teleport. */
		public boolean apply(){
			if(!current() || !motion.apply())return false;
			wakePhysics();
			applied=true;
			Quat turn=motion.rotation();
			previousRenderParts=rotateRenderParts(sourcePreviousParts,turn);
			currentRenderParts=rotateRenderParts(sourceCurrentParts,turn);
			portalRenderFrame=ImmPtlQuaternions.hamiltonProduct(turn,portalRenderFrame).normalized();
			portalPoseEpoch++;
			syncEntityFromSimulation();
			Vec3 previous=motion.transformPoint(previousPosition), renderPrevious=motion.transformPoint(previousRenderPosition);
			prevX=previous.x();prevY=previous.y();prevZ=previous.z();
			lastRenderX=renderPrevious.x();lastRenderY=renderPrevious.y();lastRenderZ=renderPrevious.z();
			dataTracker.set(POSE,trackedPose());
			velocityModified=true;
			return true;
		}
	}

	private static List<RenderPart> rotateRenderParts(List<RenderPart> parts,Quat turn){
		return parts.stream().map(part->new RenderPart(turn.rotate(part.position()),
				ImmPtlQuaternions.hamiltonProduct(turn,part.rotation()).normalized())).toList();
	}

	@Override
	protected void readCustomDataFromNbt(NbtCompound nbt) {
		rest.wake();certifiedBodies=List.of();debrisGroup=null;opaqueDebrisData=null;
		boolean hasDebris=nbt.contains("debrisVersion")||nbt.contains("debrisGroup")||nbt.contains("debrisCause")||nbt.contains("debrisBorn");
		if(hasDebris&&(!nbt.contains("debrisVersion",NbtElement.INT_TYPE)||nbt.getInt("debrisVersion")!=1||!nbt.containsUuid("debrisGroup")
				||!nbt.contains("debrisCause",NbtElement.STRING_TYPE)||nbt.getString("debrisCause").length()>128||!nbt.contains("debrisBorn",NbtElement.LONG_TYPE)||nbt.getLong("debrisBorn")<0)){
			opaqueDebrisData=new NbtCompound();copyKeys(nbt,opaqueDebrisData,List.of("debrisVersion","debrisGroup","debrisCause","debrisBorn"));
		}else if(nbt.containsUuid("debrisGroup")){debrisGroup=nbt.getUuid("debrisGroup");debrisCause=nbt.getString("debrisCause");debrisBorn=Math.max(0,nbt.getLong("debrisBorn"));}
        readHullIdentity(nbt);
        serviceStock=rigVersionSupported()&&(airframe!=null||flightHull!=null)?
            Math.clamp(nbt.getInt("serviceStock"),0,DroneEntity.STOCK_LIMIT):0;
        syncStock();
        if(!rigVersionSupported()&&!getWorld().isClient)
            com.terminaldetector.drmd.DescentMod.LOGGER.warn("Ragdoll {} refuses unsupported rigVersion {}; preserving optional physics metadata without simulation",getUuid(),nbt.get("rigVersion"));
		lifeTicks = Math.max(0, nbt.getInt("life"));
		simulation = new RagdollSimulation(rig, pure(getPos()), Quat.IDENTITY, new Vec3(0, 0, 0));
		if(rigVersionSupported()){
			loadPersistentState(nbt.getCompound("ragdoll"));
			syncEntityFromSimulation();
		}else setBoundingBox(combinedBounds());
		dataTracker.set(POSE, trackedPose());
	}

	@Override
	protected void writeCustomDataToNbt(NbtCompound nbt) {
		if(opaqueDebrisData!=null)copyKeys(opaqueDebrisData,nbt,List.copyOf(opaqueDebrisData.getKeys()));
		else if(debrisGroup!=null){nbt.putInt("debrisVersion",1);nbt.putUuid("debrisGroup",debrisGroup);nbt.putString("debrisCause",debrisCause);nbt.putLong("debrisBorn",debrisBorn);}
        if(opaqueRigData!=null){copyKeys(opaqueRigData,nbt,List.copyOf(opaqueRigData.getKeys()));return;}
        writeHullIdentity(nbt);
        if(serviceStock>0)nbt.putInt("serviceStock",serviceStock);
        else nbt.remove("serviceStock");
		nbt.putInt("life", lifeTicks);
		nbt.put("ragdoll", persistentState());
	}

    public record PartHit(int index, Vec3d point) {}
    public long gripRevision() {
        long topology=rigVersion==TripodWreckRig.SECTION_VERSION?(long)tripodSections<<16:0;
        return ((long)portalPoseEpoch<<32)|topology|(rigVersion&0xffffffffL);
    }

    /** Keep the index of the first oriented box. Re-selecting by nearest centre after a turn
     * can suddenly switch the gripped bone when two limbs overlap. */
    public PartHit raycastPart(Vec3d start, Vec3d end) {
		Vec3 worldStart = pure(start), worldEnd = pure(end);
		PartHit best = null;
		double bestDistance = Double.POSITIVE_INFINITY;
		for (int i=0;i<simulation.parts().size();i++) {
            var part=simulation.parts().get(i);
			Quat inverse = part.body().rotation().inverse();
			Vec3 a = inverse.rotate(worldStart.minus(part.body().position()));
			Vec3 b = inverse.rotate(worldEnd.minus(part.body().position()));
			Vec3 half = part.segment().halfExtents();
			Box localBox = new Box(-half.x(), -half.y(), -half.z(), half.x(), half.y(), half.z());
			Optional<Vec3d> localHit = localBox.raycast(toMinecraft(a), toMinecraft(b));
			if (localHit.isEmpty()) continue;
			Vec3 worldHit = part.body().rotation().rotate(pure(localHit.get())).plus(part.body().position());
			Vec3d minecraftHit = toMinecraft(worldHit);
			double distance = start.squaredDistanceTo(minecraftHit);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = new PartHit(i,minecraftHit);
			}
		}
		return best;
	}

    @Override public Optional<Vec3d> physicsRaycast(Vec3d start,Vec3d end){
        var part=raycastPart(start,end);
        return part==null?Optional.empty():Optional.of(part.point());
    }

    /** Apply one finite drive at the material point. The selected limb carries the weight of
     * its neighbours through the existing sockets. No pose or velocity is overwritten on release. */
    public boolean drivePart(int index, Vec3 lever, Vec3 impulse, Vec3 couple) {
        if(getWorld().isClient || !rigVersionSupported() || index<0 || index>=simulation.parts().size()
                || !Double.isFinite(lever.lengthSquared()+impulse.lengthSquared()+couple.lengthSquared()))return false;
        if(rest.sleeping())wakePhysics();
        var body=simulation.parts().get(index).body();
        var lift=gravityVector().scaled(-.05*simulation.totalMass());
        double max=body.mass()*6;
        if(lift.length()>max)lift=lift.scaled(max/lift.length());
        body.withAngularMomentum(body.angularMomentum().plus(couple).minus(lever.cross(lift)));
        body.applyImpulse(impulse.plus(lift),lever);
        velocityModified=true;
        return true;
    }

	@Override
	public void applyPhysicsImpulse(Vec3d impact, Vec3d impulse) {
		if (getWorld().isClient || !rigVersionSupported() || !finite(impact) || !finite(impulse)) return;
		wakePhysics();
		simulation.applyImpulseAt(pure(impact),pure(impulse));
		dataTracker.set(POSE, trackedPose());
		velocityModified = true;
	}

	/** Projectile-friendly conversion preserving the old damage-to-impulse tuning. */
	public void weaponImpulse(Vec3d impact, Vec3d direction, float damage) {
		if (!Float.isFinite(damage) || damage <= 0 || !finite(direction) || direction.lengthSquared() < 1.0e-12) return;
		applyPhysicsImpulse(impact, direction.normalize().multiply(Math.min(80, damage * .15)));
	}

	@Override
	public Vec3d physicsVelocity() {
		return toMinecraft(simulation.centreVelocity());
	}

	@Override
	public double physicsMass() {
		return simulation.totalMass();
	}

	@Override
	public Optional<Vec3d> physicsLongAxis() {
		if (simulation.parts().isEmpty()) return Optional.empty();
		RagdollSimulation.Part core = simulation.parts().get(0);
		Vec3 half = core.segment().halfExtents();
		Vec3 local = half.x() >= half.y() && half.x() >= half.z() ? new Vec3(1, 0, 0)
				: half.y() >= half.z() ? new Vec3(0, 1, 0) : new Vec3(0, 0, 1);
		return Optional.of(toMinecraft(core.body().rotation().rotate(local)));
	}

	@Override
	public Vec3d physicsAngularVelocity() {
		if (simulation.parts().isEmpty()) return Vec3d.ZERO;
		return toMinecraft(simulation.parts().get(0).body().angularVelocity());
	}

	@Override
	public void applyPhysicsTorque(Vec3d torque) {
		if (getWorld().isClient || !rigVersionSupported() || simulation.parts().isEmpty() || !finite(torque)) return;
		wakePhysics();
		simulation.parts().get(0).body().applyTorque(pure(torque));
		dataTracker.set(POSE, trackedPose());
		velocityModified = true;
	}

	@Override
	public boolean canHit() {
		return true;
	}

	@Override
	public boolean isCollidable() {
		return true;
	}
	@Override public void remove(RemovalReason reason){
		if(reason.shouldDestroy()&&getWorld() instanceof ServerWorld world&&debrisGroup!=null)RagdollDebrisGroups.get(world).destroyed(debrisGroup,getUuid());
		super.remove(reason);
	}

	private static void putVector(NbtCompound tag, String key, Vec3 value) {
		tag.putDouble(key + "x", value.x());
		tag.putDouble(key + "y", value.y());
		tag.putDouble(key + "z", value.z());
	}

	private static Vec3 readVector(NbtCompound tag, String key) {
		Vec3 value = new Vec3(tag.getDouble(key + "x"), tag.getDouble(key + "y"), tag.getDouble(key + "z"));
		if (!Double.isFinite(value.lengthSquared())) throw new IllegalArgumentException("non-finite ragdoll vector");
		return value;
	}

	private static void putQuaternion(NbtCompound tag, Quat value) {
		tag.putDouble("qx", value.x());
		tag.putDouble("qy", value.y());
		tag.putDouble("qz", value.z());
		tag.putDouble("qw", value.w());
	}

	private static Quat readQuaternion(NbtCompound tag) {
		Quat value = new Quat(tag.getDouble("qx"), tag.getDouble("qy"), tag.getDouble("qz"), tag.getDouble("qw"));
		double length = value.x() * value.x() + value.y() * value.y() + value.z() * value.z() + value.w() * value.w();
		if (!Double.isFinite(length) || length < 1.0e-12) throw new IllegalArgumentException("invalid ragdoll rotation");
		return value.normalized();
	}

	private static boolean finite(Vec3d value) {
		return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
	}

	private static Vec3 pure(Vec3d value) {
		return new Vec3(value.x, value.y, value.z);
	}

	private static Vec3d toMinecraft(Vec3 value) {
		return new Vec3d(value.x(), value.y(), value.z());
	}
}
