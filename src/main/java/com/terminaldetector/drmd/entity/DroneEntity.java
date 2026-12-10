package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.ai.BombardVillageGoal;
import com.terminaldetector.drmd.ai.DroneAi;
import com.terminaldetector.drmd.ai.HostileEnvironment;
import com.terminaldetector.drmd.ai.LunarDronePattern;
import com.terminaldetector.drmd.world.level.ArchonMoon;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import com.terminaldetector.drmd.world.mega.SkyUfoEscorts;
import com.terminaldetector.drmd.world.smoke.SmokeSystem;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * Enemy drone — port of D6_BuildDrone / SpawnEnemyDrone with role loadouts.
 */
public class DroneEntity extends HostileEntity {
    /** Custom-drone-only status, ordered after the native destination and roll metadata. */
    public static final byte PORTAL_DISCONTINUITY_STATUS=124;
	private static final TrackedData<String> ROLE = DataTracker.registerData(DroneEntity.class, TrackedDataHandlerRegistry.STRING);
	private static final TrackedData<Float> SHIELD = DataTracker.registerData(DroneEntity.class, TrackedDataHandlerRegistry.FLOAT);
	private static final TrackedData<Float> ARMOR = DataTracker.registerData(DroneEntity.class, TrackedDataHandlerRegistry.FLOAT);
	private static final TrackedData<Float> FLIGHT_ROLL = DataTracker.registerData(DroneEntity.class, TrackedDataHandlerRegistry.FLOAT);

	private AiRole role = AiRole.ASSAULT;
	private float shield;
	private float armor;
	private float modEnergy = 100f;
	private float attackCooldown;
	private DroneAi.Phase phase = DroneAi.Phase.ORBIT;
	private float phaseTimer;
	private float resistK, resistE, resistX;
	private boolean ragdollAttempted,ragdollReplaced;
	private long portalFrameRevision,portalHintFloor=Long.MIN_VALUE;
	private SkyUfoEscorts.Assignment ufoEscort;

	public DroneEntity(EntityType<? extends DroneEntity> type, World world) {
		super(type, world);
		this.setNoGravity(true);
		applyRole(AiRole.ASSAULT);
	}

	public static DefaultAttributeContainer.Builder createDroneAttributes() {
		return HostileEntity.createHostileAttributes()
				.add(EntityAttributes.GENERIC_MAX_HEALTH, 200)
				.add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.5)
				.add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 10)
				.add(EntityAttributes.GENERIC_FOLLOW_RANGE, 96)
				.add(EntityAttributes.GENERIC_FLYING_SPEED, 0.8);
	}

	public void applyRole(AiRole role) {
		this.role = role;
		this.shield = role.shield;
		this.armor = role.armor;
		this.resistK = role.resistKinetic;
		this.resistE = role.resistEnergy;
		this.resistX = role.resistExplosive;
		if (!getWorld().isClient) {
			getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(role.hullHp);
			setHealth(role.hullHp);
			dataTracker.set(ROLE, role.id);
			dataTracker.set(SHIELD, shield);
			dataTracker.set(ARMOR, armor);
		}
	}

	protected AiRole defaultRole(){return AiRole.ASSAULT;}

	public final SkyUfoEscorts.Assignment ufoEscort() { return ufoEscort; }

	public void assignUfoEscort(SkyUfoEscorts.Assignment assignment) {
		ufoEscort = assignment;
		applyRole(assignment.flightRole());
		setPersistent();
	}

	public AiRole weaponRole() { return ufoEscort == null ? role : ufoEscort.slot().weapon(); }

    private LunarDronePattern lunarPattern;
    public void assignLunarPatrol(ArchonMoon.Layer layer) {
        if(lunarPattern == null) lunarPattern = new LunarDronePattern(layer);
    }
    public boolean lunarHolding(long now) { return lunarPattern != null && lunarPattern.holding(now); }
    public boolean lunarWithdrawing(long now) { return lunarPattern != null && lunarPattern.withdrawing(now); }

    /** Goal input before navigation; generic drones keep their existing direct steering. */
    public Vec3d steerFlightVelocity(Vec3d desired){return desired;}
    public boolean continuousFlightSteering(){return false;}

    private long steeringUpdates;
    private long coastingUpdates;
    private long planningWakeUntil;
    public long planningWakeUntil(){return planningWakeUntil;}

    public void countSteeringUpdate() { steeringUpdates++; }
    public void countCoastingUpdate() { coastingUpdates++; }
    public long steeringUpdates() { return steeringUpdates; }
    public long coastingUpdates() { return coastingUpdates; }
	public AiRole getRole() { return getWorld().isClient ? AiRole.fromId(dataTracker.get(ROLE)) : role; }
	public float getDroneShield() { return getWorld().isClient ? dataTracker.get(SHIELD) : shield; }
	public float getDroneArmor() { return getWorld().isClient ? dataTracker.get(ARMOR) : armor; }
	public float getFlightRoll() { return dataTracker.get(FLIGHT_ROLL); }
	public void setFlightRoll(float roll) {
		if (!getWorld().isClient) dataTracker.set(FLIGHT_ROLL, roll);
	}
    public final long portalFrameRevision(){return portalFrameRevision;}
    public final long portalHintFloor(){return portalHintFloor;}
    /** Auxiliary discontinuity only; the portal dispatcher already owns position/velocity/yaw/pitch. */
    public final void portalFrameMoved(float bank){
        if(!(getWorld() instanceof net.minecraft.server.world.ServerWorld world)||!world.getServer().isOnThread()||!Float.isFinite(bank))throw new IllegalStateException("server-owned finite portal frame");
        long next=Math.incrementExact(portalFrameRevision);
        setFlightRoll(net.minecraft.util.math.MathHelper.wrapDegrees(bank));portalFrameRevision=next;portalHintFloor=world.getTime();resetPortalDisplayHistory();onPortalFrameMoved();
    }
    protected void onPortalFrameMoved(){}
    /** Include a zero bank explicitly; changed/non-default entries alone cannot clear an old client roll. */
    public java.util.List<DataTracker.SerializedEntry<?>> portalTrackedPose(){return java.util.List.of(DataTracker.SerializedEntry.of(FLIGHT_ROLL,getFlightRoll()));}
    private void resetPortalDisplayHistory(){
        prevX=lastRenderX=getX();prevY=lastRenderY=getY();prevZ=lastRenderZ=getZ();
        prevYaw=getYaw();prevPitch=getPitch();bodyYaw=prevBodyYaw=getYaw();prevHeadYaw=getHeadYaw();
    }
    /** Destination comes from the already received vanilla Mob lerp target, not a second position protocol. */
    public final void snapPortalDisplayFromNativeTarget(){
        if(!getWorld().isClient)return;
        double x=getLerpTargetX(),y=getLerpTargetY(),z=getLerpTargetZ();float yaw=getLerpTargetYaw(),pitch=getLerpTargetPitch();
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||!Float.isFinite(yaw)||!Float.isFinite(pitch))return;
        super.updateTrackedPositionAndAngles(x,y,z,yaw,pitch,0);super.updateTrackedHeadRotation(yaw,0);
        setPosition(x,y,z);setYaw(yaw);setPitch(pitch);setHeadYaw(yaw);resetPortalDisplayHistory();
    }
    @Override public void handleStatus(byte status){
        if(status==PORTAL_DISCONTINUITY_STATUS){snapPortalDisplayFromNativeTarget();return;}
        super.handleStatus(status);
    }

	@Override
	protected void initDataTracker(DataTracker.Builder builder) {
		super.initDataTracker(builder);
		builder.add(ROLE, AiRole.ASSAULT.id);
		builder.add(SHIELD, 50f);
		builder.add(ARMOR, 0f);
		builder.add(FLIGHT_ROLL, 0f);
	}

	@Override
	protected void initGoals() {
		// Bombers climb the settlement before dogfighting random livestock.
		this.goalSelector.add(0, new BombardVillageGoal(this));
		this.goalSelector.add(1, new DroneAi.CombatGoal(this));
        this.goalSelector.add(2, new com.terminaldetector.drmd.ai.SquadInvestigateGoal(this));
		this.goalSelector.add(8, new LookAtEntityGoal(this, LivingEntity.class, 24f));
		HostileEnvironment.installTargets(this, this.targetSelector);
	}

    /** Director-owned live patrols retain only their bounded current-world retirement lease. */
    @Override public boolean cannotDespawn(){
        return com.terminaldetector.drmd.world.threat.SurvivalThreatDirector.leasesDespawn(this)||super.cannotDespawn();
    }

	@Override
	public void tick() {
		boolean held = com.terminaldetector.drmd.physics.GravyPhysics.controls(this);
		if (ufoEscort != null && !getWorld().isClient && !held) {
			ufoEscort.tick(this);
			if (isRemoved()) return;
		}
		super.tick();
		if (ufoEscort != null && !getWorld().isClient && !ufoEscort.engages(this, getTarget())) setTarget(null);
		this.setNoGravity(true);
        if (!held) com.terminaldetector.drmd.ai.DroneSquadCoordinator.tick(this);
		if (!getWorld().isClient) {
			if(ragdollReplaced&&!isAlive())setInvisible(true);
			modEnergy = Math.min(100f, modEnergy + 20f / 20f);
			if (attackCooldown > 0) attackCooldown -= 1f / 20f;
			dataTracker.set(SHIELD, shield);
			dataTracker.set(ARMOR, armor);
			// Passive shield regen for roles with ShieldGen (heavy_elite / support)
			if ((role == AiRole.HEAVY_ELITE || role == AiRole.SUPPORT) && age % 20 > 10) {
				shield = Math.min(role.shield, shield + 8f / 20f);
			}
		}
	}

	@Override
	public boolean damage(DamageSource source, float amount) {
        // A genuine shield/armour impact may not set vanilla hurtTime. It still
        // wakes decisions without changing damage acceptance, target or pools.
        if(!getWorld().isClient&&isAlive()&&Float.isFinite(amount)&&amount>0){long now=getWorld().getTime();planningWakeUntil=Math.max(planningWakeUntil,now>Long.MAX_VALUE-20?Long.MAX_VALUE:now+20);}
		DamageClass cls = DamageClass.KINETIC;
		String name = source.getName();
		if (name.contains("magic") || name.contains("lightning")) cls = DamageClass.ENERGY;
		else if (name.contains("explosion")) cls = DamageClass.EXPLOSIVE;

		float resist = switch (cls) {
			case KINETIC -> resistK;
			case ENERGY, EXOTIC -> resistE;
			case EXPLOSIVE -> resistX;
		};
		resist = Math.min(0.9f, Math.max(0f, resist));
		amount *= (1f - resist);

		// Shield → Armor → Hull
		if (shield > 0) {
			float abs = Math.min(shield, amount);
			shield -= abs;
			amount -= abs;
		}
		if (amount > 0 && armor > 0) {
			float abs = Math.min(armor, amount);
			armor -= abs;
			amount -= abs;
		}
		if (amount <= 0) {
			this.scheduleVelocityUpdate();
			return false;
		}
		return super.damage(source, amount);
	}

	@Override
	public void onDeath(DamageSource damageSource) {
		super.onDeath(damageSource);
		if (getWorld().isClient) return;
		if (!ragdollAttempted) {
			// A declined allocator is still one completed attempt; a later profile change must not
			// create another corpse. Only an actual registered replacement owns the visible mesh.
			ragdollAttempted = true;
			var wreck = RagdollEntity.spawnFromDrone(this, damageSource);
			ragdollReplaced = wreck != null;
			if (ragdollReplaced) {
				com.terminaldetector.drmd.physics.GravyPhysics.inheritDroneGrip(this, wreck);
				setInvisible(true);
			}
		}
		// Descent shield/energy orbs — heavier roles drop more often.
		float shieldChance = switch (role) {
			case HEAVY_ELITE, HEAVY -> 0.55f;
			case ARTILLERY, RPG, SEEKER -> 0.35f;
			default -> 0.22f;
		};
		float energyChance = 0.18f + shieldChance * 0.25f;
		com.terminaldetector.drmd.pickup.EnemyDrops.onDroneDeath(this, damageSource, shieldChance, energyChance);
		if (role == AiRole.HEAVY_ELITE && random.nextFloat() < 0.35f) {
			if (getWorld() instanceof ServerWorld sw) {
				WeaponCore.splashDamage(this, sw, getPos(), 200f, (float) DescentMod.su(340), DamageClass.EXPLOSIVE);
				com.terminaldetector.drmd.network.ModNetworking.shotFx(sw,getPos(),0xffc878,.65f,true);
			}
		}
	}

	public boolean tryFireAt(LivingEntity target) {
        // An explicit server weapon action remains usable by isolated AI-disabled fixtures;
        // target/owner validity and loaded muzzle authority still apply before any resource debit.
        if(!(getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()||!isAlive()||isRemoved()
            ||attackCooldown>0||target==null||!target.isAlive()||target.isRemoved()||target.getWorld()!=world
            ||!HostileEnvironment.isHostileTarget(this,target)||isTeammate(target)
            ||com.terminaldetector.drmd.world.threat.SurvivalThreatDirector.retreatFrom(this)!=null)return false;
        var weapon=weaponRole();
        if(!Float.isFinite(modEnergy)||modEnergy<weapon.weaponCost)return false;
        Vec3d from=getPos().add(0,getHeight()*.5,0);
        Vec3d targetCenter=target.getBoundingBox().getCenter();
        Vec3d delta=targetCenter.subtract(from);
        if(!Double.isFinite(from.lengthSquared())||!Double.isFinite(delta.lengthSquared())||delta.lengthSquared()<1e-12
            ||!com.terminaldetector.drmd.world.edit.WorldEditSafety.loadedSegment(world,from,from)
            ||SmokeSystem.obscures(world,from,targetCenter))return false;
        if(ufoEscort!=null&&!ufoEscort.shotAllowed(this,target,from,targetCenter))return false;
        Vec3d dir=delta.normalize();

		WeaponCore.FireConfig cfg = new WeaponCore.FireConfig();
		cfg.owner = this;
		cfg.pos = from;
		cfg.dir = dir;
		cfg.speed = weapon.weaponSpeed;
		cfg.directDamage = weapon.weaponDamage;
		cfg.splashDamage = weapon.weaponSplash;
		cfg.splashRadius = weapon.weaponSplashRadius;
		cfg.dmgClass = weapon.weaponClass;
		cfg.homing = weapon.weaponHoming;
		cfg.homeTarget = weapon.weaponHoming ? target : null;
		cfg.life = 4f;
		cfg.worldBlast = weapon.villageBomber || weapon.weaponClass == DamageClass.EXPLOSIVE;
		cfg.meshKind = weapon.weaponClass == DamageClass.EXPLOSIVE
				? ProjectileEntity.MESH_ROCKET
				: ProjectileEntity.MESH_BOLT;
        if(ufoEscort!=null)ufoEscort.configureShot(cfg);
        cfg.dir=projectileAim(target,from,dir,cfg);
        if(lunarPattern!=null){
            cfg.dir=lunarPattern.aim(world,this,target,from,cfg.dir);
            if(cfg.dir==null)return false;
        }
        // A refused/throwing factory cannot charge energy or start a ghost cooldown.
        if(!withModEnergy(weapon.weaponCost,()->lunarPattern==null?WeaponCore.fireProjectile(cfg)!=null:lunarPattern.emit(world,this,cfg)))return false;
        attackCooldown=weapon.weaponCooldown;
        return true;
	}

    /** Existing species retain the exact authored direct vector; a new role may read the actual shot physics. */
    protected Vec3d projectileAim(LivingEntity target,Vec3d from,Vec3d direct,WeaponCore.FireConfig shot){return direct;}

    /** Shared transactional reservation for existing abilities and actual emitted weapon shots. */
    protected final boolean withModEnergy(float cost,java.util.function.BooleanSupplier operation){
        if(!Float.isFinite(cost)||cost<0||!Float.isFinite(modEnergy)||modEnergy<cost)return false;
        modEnergy-=cost;boolean accepted=false;
        try{accepted=operation.getAsBoolean();return accepted;}
        finally{if(!accepted)modEnergy=Math.min(100,modEnergy+cost);}
    }

	public DroneAi.Phase getPhase() { return phase; }
	public void setPhase(DroneAi.Phase p) { this.phase = p; this.phaseTimer = 0; }
	public float getPhaseTimer() { return phaseTimer; }
	public void addPhaseTimer(float dt) { phaseTimer += dt; }
	public float getModEnergy() { return modEnergy; }

	@Override
	public void writeCustomDataToNbt(NbtCompound nbt) {
		super.writeCustomDataToNbt(nbt);
		nbt.putString("role", role.id);
		if (ufoEscort != null) ufoEscort.write(nbt);
        nbt.putBoolean("wreckReplaced",ragdollReplaced);
		nbt.putFloat("shield", shield);
		nbt.putFloat("armor", armor);
        nbt.putFloat("modEnergy",modEnergy);
        nbt.putFloat("attackCooldown",Math.max(0,attackCooldown));
        nbt.putFloat("flightRoll",net.minecraft.util.math.MathHelper.wrapDegrees(getFlightRoll()));
        nbt.putString("aiPhase",phase.name());nbt.putFloat("aiPhaseTime",phaseTimer);
	}

	@Override
	public void readCustomDataFromNbt(NbtCompound nbt) {
		super.readCustomDataFromNbt(nbt);
		float savedHealth=getHealth();
		ufoEscort = SkyUfoEscorts.Assignment.read(nbt, getUuid());
		if (ufoEscort != null) assignUfoEscort(ufoEscort);
		else applyRole(AiRole.fromId(nbt.getString("role"),defaultRole()));
		if(nbt.contains("Health",net.minecraft.nbt.NbtElement.NUMBER_TYPE))setHealth(savedHealth);
		if(nbt.contains("shield",net.minecraft.nbt.NbtElement.NUMBER_TYPE))shield=nbt.getFloat("shield");
		if(nbt.contains("armor",net.minecraft.nbt.NbtElement.NUMBER_TYPE))armor=nbt.getFloat("armor");
        modEnergy=stateFloat(nbt,"modEnergy",100,0,100);
        attackCooldown=stateFloat(nbt,"attackCooldown",0,0,Math.max(0,weaponRole().weaponCooldown));
        setFlightRoll(net.minecraft.util.math.MathHelper.wrapDegrees(stateFloat(nbt,"flightRoll",0,-Float.MAX_VALUE,Float.MAX_VALUE)));
        try{phase=DroneAi.Phase.valueOf(nbt.getString("aiPhase"));phaseTimer=stateFloat(nbt,"aiPhaseTime",0,0,Float.MAX_VALUE);}
        catch(IllegalArgumentException unknown){phase=DroneAi.Phase.ORBIT;phaseTimer=0;}
        // Loaded dead entities have already completed their death choice: never allocate again.
        // Old saves have no outcome key; retain their native Invisible bit rather than hiding
        // an old visible death or exposing a hidden authored/replaced hull without evidence.
        ragdollAttempted=getHealth()<=0;
        ragdollReplaced=ragdollAttempted&&nbt.getBoolean("wreckReplaced");
        if(ragdollReplaced)setInvisible(true);
		if(!getWorld().isClient) {
			dataTracker.set(SHIELD,shield);dataTracker.set(ARMOR,armor);
		}
	}
    private static float stateFloat(NbtCompound tag,String key,float fallback,float min,float max) {
        if(!tag.contains(key,net.minecraft.nbt.NbtElement.NUMBER_TYPE))return fallback;
        float value=tag.getFloat(key);return Float.isFinite(value)?net.minecraft.util.math.MathHelper.clamp(value,min,max):fallback;
    }
}
