package com.terminaldetector.drmd.entity.mob;

import com.terminaldetector.drmd.ai.FlightAttitude;
import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.nbt.NbtCompound;
import com.terminaldetector.drmd.entity.RagdollEntity;
import net.minecraft.entity.LivingEntity;
import com.terminaldetector.drmd.ai.HostileEnvironment;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
import net.minecraft.entity.ai.goal.WanderAroundFarGoal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.EnumSet;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityPose;
import com.terminaldetector.drmd.physics.PhysicsTarget;
import com.terminaldetector.drmd.world.gravity.ActorFrames;
import com.terminaldetector.drmd.world.gravity.ActorFrameMath;
import com.terminaldetector.drmd.world.mega.TripodCargo;

/**
 * Tripod strider — early War of the Worlds war machine (1953 / transistor-age).
 *
 * <p>Heavy ground unit: large copper chassis, swan-neck heat ray, tall spindly legs. Holds a mid
 * standoff, telegraphs the lance with a visible charge, and stomps anything underneath.
 */
public class TripodEntity extends CyberMobEntity implements PhysicsTarget {
	private static final TrackedData<Float> CHARGE =
			DataTracker.registerData(TripodEntity.class, TrackedDataHandlerRegistry.FLOAT);

	private static final float LANCE_COST = 35f;


	private static final double STOMP_RANGE = 4.0;

	private float lanceCooldown;
	private float chargeTimer;
	private float stompCooldown;
	private boolean deathHandled, wreckReplaced;

    private static TrackedData<Integer> tracker() {
        return DataTracker.registerData(TripodEntity.class, TrackedDataHandlerRegistry.INTEGER);
    }
    private static final TrackedData<Integer> CLASS=tracker(), CONTACTS=tracker(), DAMAGE=tracker();
    private static final java.util.List<TrackedData<Integer>> FOOT=java.util.List.of(tracker(),tracker(),tracker());
    private static final TrackedData<Boolean> STOWED=DataTracker.registerData(TripodEntity.class,TrackedDataHandlerRegistry.BOOLEAN);
    private boolean deploying;
    private int unsupportedTicks;
    private static final TrackedData<Integer> ENGINES=tracker();
    private static final TrackedData<Boolean> LIFT=DataTracker.registerData(TripodEntity.class,TrackedDataHandlerRegistry.BOOLEAN);
    private double hoverY=Double.NaN;
    public boolean underThrust(){return dataTracker.get(LIFT);}
    public float engineWear(int side){return ((dataTracker.get(ENGINES) >>> (side<0?0:8))&255)/255f;}
    private void updateFlight(){
        boolean flying=tripodClass()==TripodClass.FLYING;
        boolean left=engineWear(-1)<1,right=engineWear(1)<1;
        boolean lift=flying&&isAlive()&&!isStowed()&&!deploying&&!hasVehicle()&&!isAiDisabled()
            &&!ActorFrames.active(this)&&!isTouchingWater()&&!isInLava()&&(left&&right||left!=right&&underThrust()&&!isOnGround());
        if(lift!=underThrust()){
            dataTracker.set(LIFT,lift);
            setNoGravity(lift);
            if(!lift)hoverY=Double.NaN;
        }
        if(!lift)return;
        getNavigation().stop();
        if(!Double.isFinite(hoverY))hoverY=getY()+4;
        Vec3d goal=Vec3d.ZERO;
        var enemy=getTarget();
        if(left&&right&&enemy!=null&&enemy.isAlive()){
            Vec3d d=enemy.getPos().subtract(getPos());
            var flat=new Vec3d(d.x,0,d.z);
            double distance=flat.length();
            var along=distance>.001?flat.normalize():new Vec3d(1,0,0);
            double closing=Math.clamp((distance-tripodClass().standoff)*.045,-.32,.42);
            double side=((getId()&1)==0?1:-1)*.18;
            goal=along.multiply(closing).add(-along.z*side,0,along.x*side);
            hoverY=enemy.getY()+7;
        }
        if(horizontalCollision)hoverY=Math.max(hoverY,getY()+2);
        double climb=left&&right?Math.clamp((hoverY-getY())*.12,-.36,.32):-.24;
        goal=goal.add(0,climb,0);
        // Keep external impulses, brake gradually. The native living move resolves terrain.
        var correction=goal.subtract(getVelocity()).multiply(.32);
        if(correction.lengthSquared()>.0121)correction=correction.normalize().multiply(.11);
        if(ActorFrames.canOccupy(this,getPos().add(getVelocity()).add(correction),ActorFrameMath.WORLD_UP)){
            addVelocity(correction);
        } else {
            addVelocity(getVelocity().multiply(-.25,0,-.25));
            if(left&&right&&climb>=0&&ActorFrames.canOccupy(this,getPos().add(0,.35,0),ActorFrameMath.WORLD_UP))
                addVelocity(0,.06,0);
        }
        fallDistance=0;
    }

    public TripodClass tripodClass(){return dataTracker==null?TripodClass.LIGHT:TripodClass.byIndex(dataTracker.get(CLASS));}
    public boolean isStowed(){return dataTracker!=null&&dataTracker.get(STOWED);}
    public void setStowed(boolean value){dataTracker.set(STOWED,value);}
    public int supportMask(){return dataTracker.get(CONTACTS);}
    public float legDamage(int i){return ((dataTracker.get(DAMAGE) >>> (8*i))&255)/255f;}
    public float footOffset(int i){return (short)(int)dataTracker.get(FOOT.get(i))/256f;}
    public Vec3d supportNormal(int i){
        int packed=dataTracker.get(FOOT.get(i));
        double x=(byte)(packed>>>16)/127.,z=(byte)(packed>>>24)/127.;
        Vec3d normal=new Vec3d(x,Math.sqrt(Math.max(0,1-x*x-z*z)),z).normalize();
        return ActorFrameMath.toWorld(normal,TripodSupport.up(this));
    }
    public float tiltX(){
        return (float)Math.clamp((.5*(footOffset(1)+footOffset(2))-footOffset(0))/(1.5*tripodClass().footRadius()),-.32,.32);
    }
    public float tiltZ(){
        return (float)Math.clamp((footOffset(2)-footOffset(1))/(Math.sqrt(3)*tripodClass().footRadius()),-.32,.32);
    }
    @Override protected EntityDimensions getBaseDimensions(EntityPose pose) {
        var t=tripodClass();
        float height=(float)(t.height()*(isStowed()?.55:1));
        return EntityDimensions.changing((float)(isStowed()?(t==TripodClass.FLYING?.525:.38)*t.height():t.width()),height).withEyeHeight(height*.82f);
    }
    @Override public void onTrackedDataSet(TrackedData<?> key) {
        super.onTrackedDataSet(key);
        if(key==CLASS||key==STOWED) {
            reinitDimensions();
            setBoundingBox(calculateBoundingBox());
        }
    }
    public void setTripodClass(TripodClass next) {
        float fraction=getHealth()/Math.max(1,getMaxHealth());
        dataTracker.set(CLASS,next.ordinal());
        getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(next.health);
        getAttributeInstance(EntityAttributes.GENERIC_STEP_HEIGHT).setBaseValue(next.step);
        getAttributeInstance(EntityAttributes.GENERIC_FOLLOW_RANGE).setBaseValue(Math.max(48,next.range+12));
        getAttributeInstance(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE).setBaseValue(.85+.045*next.ordinal());
        setHealth(fraction*getMaxHealth());
        updateMobility();
    }
    private void updateMobility(){
        double wear=legDamage(0)+legDamage(1)+legDamage(2);
        var t=tripodClass();
        double factor=Math.max(.08,1-.42*wear);
        var movement=getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED);
        movement.setBaseValue(t.speed*factor);
        getAttributeInstance(EntityAttributes.GENERIC_STEP_HEIGHT).setBaseValue(t.step*factor);
    }
    private void sampleFeet(){
        if(isStowed()||hasVehicle()){
            dataTracker.set(CONTACTS,0);
            for(var key:FOOT)dataTracker.set(key,0);
            unsupportedTicks=0;
            return;
        }
        var sample=TripodSupport.sample(this);
        if(!sample.known()) { dataTracker.set(CONTACTS,0);unsupportedTicks=0;return; }
        int mask=sample.mask();
        Vec3d up=TripodSupport.up(this),lean=Vec3d.ZERO;
        for(int i=0;i<3;i++){
            if(legDamage(i)>=1)mask&=~(1<<i);
            boolean planted=(mask & (1<<i))!=0;
            double y=planted?sample.offset(i):underThrust()?getHeight()*.135:isOnGround()?-getHeight()*.075:0;
            Vec3d n=planted?ActorFrameMath.toLocal(sample.normal(i),up):Vec3d.ZERO;
            int packed=((int)Math.round(y*256)&0xffff)|(((int)Math.round(n.x*127)&255)<<16)|(((int)Math.round(n.z*127)&255)<<24);
            dataTracker.set(FOOT.get(i),packed);
            if(planted)lean=lean.add(TripodSupport.foot(this,i).subtract(getPos()).normalize());
        }
        dataTracker.set(CONTACTS,mask);
        int count=Integer.bitCount(mask);
        if(count==3||hasNoGravity()||deploying||(!isOnGround()&&!ActorFrames.active(this))){unsupportedTicks=0;return;}
        if(count==2) {
            unsupportedTicks=0;
            addVelocity(lean.multiply(.022));
        } else if(++unsupportedTicks>5) {
            getNavigation().stop();
            Vec3d tangent=lean.lengthSquared()>.01?lean.negate():ActorFrameMath.toWorld(new Vec3d(1,0,0),up);
            addVelocity(tangent.multiply(.035));
            if(unsupportedTicks>=24 && legDamage(0)+legDamage(1)+legDamage(2)>=2) {
                // A walker resting on its broad vanilla bounds cannot balance on one leg.
                // Fail through the normal death path only after sustained loss of contact.
                setHealth(0);
                onDeath(getDamageSources().fall());
            }
        }
    }

    @Override public java.util.Optional<Vec3d> physicsRaycast(Vec3d a,Vec3d b){return new TripodParts(this).trace(a,b);}
    @Override public double physicsMass(){return tripodClass().mass();}
    @Override public Vec3d physicsVelocity(){return getVelocity().multiply(20);}
    @Override public Vec3d physicsCentre(){return getPos().add(TripodSupport.up(this).multiply(.63*getHeight()));}
    @Override public Vec3d physicsAimPoint(){return getPos().add(TripodSupport.up(this).multiply(.69*getHeight()));}
    @Override public void applyPhysicsImpulse(Vec3d point,Vec3d impulse){
        if(!getWorld().isClient&&!hasVehicle()&&Double.isFinite(impulse.lengthSquared())){
            addVelocity(impulse.multiply(.05/physicsMass()));velocityModified=true;
        }
    }
    @Override public void weaponHit(Vec3d point,Vec3d incoming,float amount){
        if(getWorld().isClient||!isAlive()||!Float.isFinite(amount)||amount<=0)return;
        PhysicsTarget.super.weaponHit(point,incoming,amount);
        var parts=new TripodParts(this);
        int side=parts.engineAt(point);
        if(side!=0){
            int shift=side<0?0:8;
            int wear=Math.min(255,Math.round(255*(engineWear(side)+amount/85f)));
            dataTracker.set(ENGINES,(dataTracker.get(ENGINES)&~(255<<shift))|(wear<<shift));
            return;
        }
        int i=parts.legAt(point);
        if(i<0)return;
        int value=Math.min(255,Math.round(255*(legDamage(i)+amount/(float)(tripodClass().health*.24))));
        dataTracker.set(DAMAGE,(dataTracker.get(DAMAGE)&~(255<<(8*i))) | value<<(8*i));
        updateMobility();
    }

	public TripodEntity(EntityType<? extends TripodEntity> type, World world) {
		super(type, world);
		configure(80f, 90f, 3f, 0.25f, 0.10f, 0.30f, 140f, 16f);
	}

	public static DefaultAttributeContainer.Builder createTripodAttributes() {
		return HostileEntity.createHostileAttributes()
				.add(EntityAttributes.GENERIC_MAX_HEALTH, 300)
				.add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.26)
				.add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 12)
				.add(EntityAttributes.GENERIC_ARMOR, 8)
				.add(EntityAttributes.GENERIC_FOLLOW_RANGE, 48)
				.add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 0.85)
				// Three long legs stride over terrain instead of pathing around every ledge.
				.add(EntityAttributes.GENERIC_STEP_HEIGHT, 1.6);
	}

	@Override
	protected void initDataTracker(DataTracker.Builder builder) {
		super.initDataTracker(builder);
		builder.add(CHARGE, 0f);
        builder.add(ENGINES,0);builder.add(LIFT,false);
        builder.add(CLASS,0);builder.add(STOWED,false);
        builder.add(CONTACTS,0);builder.add(DAMAGE,0);
        for(var key:FOOT)builder.add(key,0);
	}

	@Override
	protected void initGoals() {
		goalSelector.add(1, new TripodBattleGoal(this));
		goalSelector.add(6, new WanderAroundFarGoal(this, 0.7) {
            @Override public boolean canStart() {
                return !deploying&&!hasVehicle()&&!isStowed()&&tripodClass()==TripodClass.LIGHT&&super.canStart();
            }
        });
		goalSelector.add(8, new LookAtEntityGoal(this, LivingEntity.class, 24f));
		HostileEnvironment.installTargets(this, this.targetSelector);
	}

	/** 0..1 lance charge, drives the emissive build-up in the renderer. */
	public float getChargeLevel() {
		return dataTracker.get(CHARGE);
	}

	@Override
	public void onDeath(DamageSource source) {
		if (getWorld().isClient) {
			super.onDeath(source);
			return;
		}
		// CyberMob owns all drops. Complete its death path only once, even if wreck creation fails.
		if (deathHandled) return;
		deathHandled = true;
		super.onDeath(source);
		if (isAlive()) {
			deathHandled = false;
			return;
		}
		wreckReplaced = RagdollEntity.spawnFromTripod(this, source) != null;
		if (wreckReplaced) setInvisible(true);
	}

	@Override
	public void writeCustomDataToNbt(NbtCompound tag) {
		super.writeCustomDataToNbt(tag);
        tag.putString("TripodClass",tripodClass().id());
        if(tripodClass()==TripodClass.FLYING){
            tag.putInt("TripodEngines",dataTracker.get(ENGINES));
            if(underThrust())tag.putBoolean("TripodLift",true);
            if(Double.isFinite(hoverY))tag.putDouble("TripodHoverY",hoverY);
        }
        tag.putInt("TripodLegWear",dataTracker.get(DAMAGE));
        tag.putBoolean("TripodStowed",isStowed());
		tag.putBoolean("tripodDeathHandled", deathHandled);
		tag.putBoolean("tripodWreckReplaced", wreckReplaced);
	}

	@Override
	public void readCustomDataFromNbt(NbtCompound tag) {
		var savedClass=TripodClass.parse(tag.getString("TripodClass"));
        setTripodClass(savedClass);
        super.readCustomDataFromNbt(tag);
        dataTracker.set(ENGINES,tag.getInt("TripodEngines")&65535);
        dataTracker.set(LIFT,tag.getBoolean("TripodLift"));
        hoverY=tag.contains("TripodHoverY")?tag.getDouble("TripodHoverY"):Double.NaN;
        dataTracker.set(DAMAGE,tag.getInt("TripodLegWear")&0xffffff);
        setStowed(tag.getBoolean("TripodStowed"));
        updateMobility();
		deathHandled = isDead() || tag.getBoolean("tripodDeathHandled");
		wreckReplaced = deathHandled && tag.getBoolean("tripodWreckReplaced");
		if (wreckReplaced) setInvisible(true);
	}

	@Override
	public void tick() {
		if(!getWorld().isClient){
            deploying=TripodCargo.deploying(this);
            if(tripodClass()==TripodClass.FLYING||underThrust())updateFlight();
        }
        super.tick();
        if(getWorld().isClient)return;
        if(isAlive())sampleFeet();
        if(deploying||isStowed()||hasVehicle()){chargeTimer=0;dataTracker.set(CHARGE,0f);return;}
		if (wreckReplaced && isDead()) setInvisible(true);
		float dt = 1f / 20f;
		if (lanceCooldown > 0) lanceCooldown -= dt;
		if (stompCooldown > 0) stompCooldown -= dt;
		dataTracker.set(CHARGE, Math.min(1f, chargeTimer / tripodClass().chargeSeconds));
		if (chargeTimer > 0 && getWorld() instanceof ServerWorld sw) {
			Vec3d muzzle = muzzle(getHeight()*.11, 0.82);
			sw.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, muzzle.x, muzzle.y, muzzle.z,
					2, 0.12, 0.12, 0.12, 0.01);
		}
	}

	/** Wind up, then release a heavy plasma lance. Returns true once it actually fires. */
	private boolean tickLance(LivingEntity target, float dt) {
		if (lanceCooldown > 0) {
			chargeTimer = 0;
			return false;
		}
		chargeTimer += dt;
		if (chargeTimer < tripodClass().chargeSeconds) return false;
		chargeTimer = 0;
		if (!drawEnergy(LANCE_COST)) {
			lanceCooldown = 1.0f;
			return false;
		}
		Vec3d from = muzzle(getHeight()*.11, 0.82);
		Vec3d dir = aimAt(from, target);
		WeaponCore.FireConfig cfg = shot(from, dir, 3000f, 34f, DamageClass.EXOTIC, 3.5f);
		cfg.splashDamage = 22f;
		cfg.splashRadius = 130f;
		cfg.meshKind = ProjectileEntity.MESH_ORB;
		cfg.visualScale = 1.35f;
		cfg.worldBlast = true;
		cfg.colorR = 190; cfg.colorG = 90; cfg.colorB = 255;
		fire(cfg);
		getWorld().playSound(null, getX(), getY(), getZ(), SoundEvents.ENTITY_WARDEN_SONIC_BOOM,
				SoundCategory.HOSTILE, 0.8f, 1.4f);
		lanceCooldown = tripodClass().recovery;
		return true;
	}

	/** Ground slam when something is standing under the hull. */
	private void stomp() {
		if (stompCooldown > 0 || !(getWorld() instanceof ServerWorld sw)) return;
		stompCooldown = 3.2f;
		WeaponCore.splashDamage(this, sw, getPos(), 16f, (float) STOMP_RANGE, DamageClass.KINETIC);
		sw.spawnParticles(ParticleTypes.EXPLOSION, getX(), getY(), getZ(), 6, 1.4, 0.2, 1.4, 0.0);
		sw.playSound(null, getX(), getY(), getZ(), SoundEvents.ENTITY_IRON_GOLEM_ATTACK,
				SoundCategory.HOSTILE, 1.2f, 0.6f);
		for (LivingEntity e : sw.getEntitiesByClass(LivingEntity.class,
				new net.minecraft.util.math.Box(getPos(),getPos()).expand(STOMP_RANGE), t -> t != this && t.isAlive())) {
			Vec3d push = e.getPos().subtract(getPos());
			if (push.lengthSquared() < 1e-6) continue;
			push = push.normalize().multiply(0.7).add(0, 0.45, 0);
			e.addVelocity(push.x, push.y, push.z);
			e.velocityModified = true;
		}
	}

	/** Hold a firing standoff, back off if crowded, lance on cooldown, stomp if underfoot. */
	private static class TripodBattleGoal extends Goal {
		private final TripodEntity tripod;

		TripodBattleGoal(TripodEntity tripod) {
			this.tripod = tripod;
			setControls(EnumSet.of(Control.MOVE, Control.LOOK));
		}

		@Override
		public boolean canStart() {
			LivingEntity t = tripod.getTarget();
			return t != null && t.isAlive() && !tripod.isStowed() && !tripod.hasVehicle() && !tripod.deploying;
		}

		@Override
		public boolean shouldContinue() {
			return canStart();
		}

		@Override
		public void stop() {
			tripod.getNavigation().stop();
		}

		@Override
		public void tick() {
			LivingEntity target = tripod.getTarget();
			if (target == null) return;
			float dt = 1f / 20f;
			double dist = tripod.distanceTo(target);
            var kind=tripod.tripodClass();
            double standoff=kind.standoff;

			// Pivot the hull about its own axis toward the target before anything else.
			Vec3d toTarget = target.getPos().subtract(tripod.getPos());
			FlightAttitude.steer(tripod, com.terminaldetector.drmd.world.gravity.ActorFrames.tangent(tripod,toTarget), (float)kind.turn, dt);
			if(!com.terminaldetector.drmd.world.gravity.ActorFrames.active(tripod))tripod.getLookControl().lookAt(target, 30f, 30f);

			if(tripod.underThrust())tripod.getNavigation().stop();
            else if(com.terminaldetector.drmd.world.gravity.ActorFrames.active(tripod)) {
				double speed=dist>standoff+3?.2:dist<standoff-4?-.18:0;
				com.terminaldetector.drmd.world.gravity.ActorFrames.driveSurface(tripod,toTarget.multiply(Math.signum(speed)),Math.abs(speed)*tripod.getAttributeValue(EntityAttributes.GENERIC_MOVEMENT_SPEED)/.26);
			} else if(kind!=TripodClass.LIGHT){
                // A 29-block footprint makes the ordinary path node search disproportionately expensive.
                if(dist>standoff+3||dist<standoff-4) {
                    Vec3d toward=toTarget.multiply(1,0,1).normalize();
                    double step=dist>standoff+3?1:-1;
                    Vec3d goal=tripod.getPos().add(toward.multiply(step*(tripod.getWidth()+4)));
                    tripod.getMoveControl().moveTo(goal.x,goal.y,goal.z,1);
                }
            } else if (dist > standoff + 3) {
				tripod.getNavigation().startMovingTo(target, 1.0);
			} else if (dist < standoff - 4) {
				// Too close for the lance — walk backwards along the target vector.
				Vec3d away = tripod.getPos().subtract(target.getPos());
				if (away.lengthSquared() > 1e-6) {
					Vec3d retreat = tripod.getPos().add(away.normalize().multiply(8));
					tripod.getNavigation().startMovingTo(retreat.x, retreat.y, retreat.z, 0.9);
				}
			} else {
				tripod.getNavigation().stop();
			}

			if (dist <= STOMP_RANGE) {
				tripod.stomp();
			}
			if (dist < kind.range && tripod.canSee(target)) {
				tripod.tickLance(target, dt);
			}
		}
	}
}
