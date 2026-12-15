package com.terminaldetector.drmd.entity.mob;

import com.terminaldetector.drmd.ai.FlightAttitude;
import com.terminaldetector.drmd.ai.FlightRouteSpace;
import com.terminaldetector.drmd.ai.TripodNavigation;
import com.terminaldetector.drmd.entity.ProjectileEntity;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.nbt.NbtCompound;
import com.terminaldetector.drmd.entity.RagdollEntity;
import com.terminaldetector.drmd.entity.model.TripodWreckRig;
import com.terminaldetector.drmd.physics.GravyPhysics;
import net.minecraft.entity.LivingEntity;
import com.terminaldetector.drmd.ai.HostileEnvironment;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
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
    // Tangent-plane coordinates relative to each neutral socket, two signed 8.8 values.
    private static final java.util.List<TrackedData<Integer>> STRIDE=java.util.List.of(tracker(),tracker(),tracker());
    private final TripodGait gait=new TripodGait();
    private final Vec3d[] oldFeet=new Vec3d[3],newFeet=new Vec3d[3];
    private static final TrackedData<Boolean> STOWED=DataTracker.registerData(TripodEntity.class,TrackedDataHandlerRegistry.BOOLEAN);
    private boolean deploying;
    private int unsupportedTicks;
    private static final TrackedData<Integer> ENGINES=tracker();
    private static final TrackedData<Boolean> LIFT=DataTracker.registerData(TripodEntity.class,TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Integer> DETACHED=tracker();
    // A reservation is deliberately transient. Only a successful entity join
    // commits DETACHED; a disabled attached pair remains part of the walker.
    private int separating=-1;
    private boolean claimed;
    private double hoverY=Double.NaN;
    private Vec3d hoverAxis;
    public boolean underThrust(){return dataTracker.get(LIFT);}
    /** Each frame has a pair of exposed modules. The upper byte is the common optical mast. */
    public float moduleWear(int side){return ((dataTracker.get(ENGINES) >>> (side<0?0:side>0?8:16))&255)/255f;}
    public float engineWear(int side){return tripodClass()==TripodClass.FLYING?moduleWear(side):0;}
    private final TripodSalvage salvage=new TripodSalvage();
    private boolean releaseSide(ServerWorld world,TripodParts parts,int side){
        var point=parts.sideCentre(side);
        var outward=point.subtract(parts.sideCentre(-side)).normalize();
        var module=side<0?ModWorldBlocks.SHIP_LASER:ModWorldBlocks.SHIP_ROCKET;
        return BlockBodyEntity.releaseMobModule(world,module.getDefaultState(),point,
                physicsVelocity().add(outward.multiply(2)));
    }
    private void damageModule(TripodParts parts,int side,float amount,Vec3d point){
        float before=moduleWear(side);
        if(before>=1)return;
        float capacity=side==0?(float)tripodClass().health*.145f:
            tripodClass()==TripodClass.FLYING?85f:(float)tripodClass().health*.22f;
        int wear=Math.min(255,Math.max(Math.round(before*255)+1,Math.round(255*(before+amount/capacity))));
        if(wear==255&&side!=0&&tripodClass()!=TripodClass.FLYING&&!isStowed()&&!hasVehicle()
                &&getWorld() instanceof ServerWorld world
                &&!salvage.release(side,()->releaseSide(world,parts,side))){
            // A blocked or unloaded socket retains the part for the next hit.
            wear=254;
        }
        int shift=side<0?0:side>0?8:16;
        dataTracker.set(ENGINES,(dataTracker.get(ENGINES)&~(255<<shift))|(wear<<shift));
        if(side==0){
            // The backup array only acquires contacts close to the chassis.
            if(wear==255&&getTarget()!=null&&distanceTo(getTarget())>tripodClass().standoff)setTarget(null);
        }else if(tripodClass()==TripodClass.MEDIUM){
            armor=Math.max(0,armor-(wear/255f-before)*armorMax*.35f);
        }
        updateMobility();
        if(wear==255&&getWorld() instanceof ServerWorld sw){
            sw.spawnParticles(ParticleTypes.ELECTRIC_SPARK,point.x,point.y,point.z,8,.16,.16,.16,.04);
            sw.playSound(null,point.x,point.y,point.z,SoundEvents.BLOCK_ANVIL_LAND,SoundCategory.HOSTILE,.65f,1.35f);
        }
    }
    @Override public void setTarget(LivingEntity target){
        if(target!=null&&dataTracker!=null&&moduleWear(0)>=1&&distanceTo(target)>tripodClass().standoff)target=null;
        super.setTarget(target);
    }
    boolean emergencyLanding(){
        return underThrust() && tripodClass()==TripodClass.FLYING && (engineWear(-1)>=1 ^ engineWear(1)>=1);
    }

    private int nextLandingProbe;
    private Vec3d descentGoal(Vec3d up,Vec3d slip){
        double survivingWear=Math.min(engineWear(-1),engineWear(1));
        var descent=slip.add(up.multiply(-.24-.06*survivingWear));
        // High above the surface there is no useful ground correction to make.
        if(age<nextLandingProbe)return descent;
        var patch=TripodSupport.landingPreview(this);
        if(!patch.known() || patch.mask()==0){nextLandingProbe=age+3;return descent;}
        // Recheck every tick during the flare. Off-centre support steers the load
        // away from the missing toe. Only intact actuators contribute.
        int contacts=Integer.bitCount(patch.mask());
        Vec3d centre=Vec3d.ZERO, deckVelocity=Vec3d.ZERO;
        for(int i=0;i<3;i++){
            if((patch.mask()&1<<i)==0)continue;
            var foot=TripodSupport.foot(this,i);
            centre=centre.add(foot.subtract(getPos()));
            var deck=patch.leg(i).support();
            if(deck!=null){
                var point=foot.add(up.multiply(patch.offset(i)));
                deckVelocity=deckVelocity.add(deck.surfaceVelocityAt(point).multiply(.05));
            }
        }
        deckVelocity=deckVelocity.multiply(1.0/contacts);
        double normal=deckVelocity.dotProduct(up);
        var tangent=deckVelocity.subtract(up.multiply(normal));
        if(tangent.lengthSquared()>.04)tangent=tangent.normalize().multiply(.2);
        if(contacts<3) tangent=tangent.add(centre.normalize().multiply(.11));
        double sink=contacts>=2?.14+.055*survivingWear:.2;
        return tangent.add(up.multiply(Math.clamp(normal,-.06,.06)-sink));
    }

    private final TripodNavigation flightRoute=new TripodNavigation();
    private void updateFlight(){
        if(GravyPhysics.controls(this)){flightRoute.stop();return;}
        boolean flying=tripodClass()==TripodClass.FLYING;
        boolean left=engineWear(-1)<1,right=engineWear(1)<1;
        boolean lift=flying&&isAlive()&&!isStowed()&&!deploying&&!hasVehicle()&&!isAiDisabled()
            &&!isTouchingWater()&&!isInLava()&&(left&&right||left!=right&&underThrust()&&!isOnGround());
        if(lift!=underThrust()){
            dataTracker.set(LIFT,lift);
            setNoGravity(lift);
            if(!lift){hoverY=Double.NaN;nextLandingProbe=0;}
        }
        if(!lift){flightRoute.stop();return;}
        getNavigation().stop();
        // The hover setpoint is measured along the active gravity normal.
        // Rebase it on a frame change so wall and ceiling transitions do not
        // inherit a world-Y altitude or accelerate across the map.
        Vec3d up=TripodSupport.up(this);
        double altitude=getPos().dotProduct(up);
        if(!Double.isFinite(hoverY))hoverY=altitude+4;
        else if(hoverAxis!=null&&hoverAxis.squaredDistanceTo(up)>1e-10)
            hoverY=altitude+Math.clamp(hoverY-getPos().dotProduct(hoverAxis),-4,4);
        hoverAxis=up;
        Vec3d goal=Vec3d.ZERO;
        var enemy=getTarget();
        double authority=1-.29*(engineWear(-1)+engineWear(1));
        if(left&&right&&enemy!=null&&enemy.isAlive()){
            var flat=ActorFrames.tangent(this,enemy.getPos().subtract(getPos()));
            double distance=flat.length();
            var along=distance>.001?flat.normalize():ActorFrameMath.toWorld(new Vec3d(1,0,0),up);
            double closing=Math.clamp((distance-tripodClass().standoff)*.045,-.32,.42);
            double side=((getId()&1)==0?1:-1)*.18;
            goal=along.multiply(closing).add(along.crossProduct(up).multiply(side)).multiply(authority);
            hoverY=enemy.getPos().dotProduct(up)+7;
        }
        if(horizontalCollision&&Math.abs(up.y)>.9)hoverY=Math.max(hoverY,altitude+2);
        double climb=Math.clamp((hoverY-altitude)*.12,-.36,.32)*authority;
        // A weak nacelle drops on its own side, even under wall or ceiling gravity.
        double yaw=Math.toRadians(bodyYaw);
        var starboard=ActorFrameMath.toWorld(new Vec3d(Math.cos(yaw),0,Math.sin(yaw)),up);
        var slip=starboard.multiply(.075*(engineWear(1)-engineWear(-1)));
        if(left&&right){
            goal=goal.add(up.multiply(climb));
            if(enemy!=null&&enemy.isAlive())goal=flightRoute.steer(this,enemy,up,goal,authority);
            else flightRoute.stop();
            goal=goal.add(slip);
        }else {
            flightRoute.stop();
            stopWalking();
            goal=descentGoal(up,slip);
        }
        var correction=goal.subtract(getVelocity()).multiply(.32);
        if(ActorFrames.active(this)){
            var field=com.terminaldetector.drmd.world.gravity.GravityFields.sample(getWorld(),getPos());
            if(field!=null)correction=correction.add(up.multiply(Math.min(.08,.06*field.strength())));
        }
        if(correction.lengthSquared()>.0121)correction=correction.normalize().multiply(.11);
        if(ActorFrames.canOccupy(this,getPos().add(getVelocity()).add(correction),up)){
            addVelocity(correction);
        } else {
            addVelocity(ActorFrames.tangent(this,getVelocity()).multiply(-.25));
            if(left&&right&&climb>=0&&ActorFrames.canOccupy(this,getPos().add(up.multiply(.35)),up))
                addVelocity(up.multiply(.06));
        }
        fallDistance=0;
    }

    public TripodClass tripodClass(){return dataTracker==null?TripodClass.LIGHT:TripodClass.byIndex(dataTracker.get(CLASS));}
    public boolean isStowed(){return dataTracker!=null&&dataTracker.get(STOWED);}
    public void setStowed(boolean value){dataTracker.set(STOWED,value);}
    public int supportMask(){return dataTracker.get(CONTACTS);}
    public int detachedLegMask(){return dataTracker.get(DETACHED);}
    public boolean legDetached(int leg){return (detachedLegMask()&1<<leg)!=0;}
    public float legDamage(int i){return legDetached(i)?1:((dataTracker.get(DAMAGE) >>> (8*i))&255)/255f;}
    public boolean separatingLeg(int i){
        return i>=0&&i<3&&separating==i&&!legDetached(i)&&!isStowed()&&!hasVehicle()&&isAlive()&&!isRemoved();
    }
    public boolean claimLegRelease(int i){
        if(claimed||!separatingLeg(i))return false;
        claimed=true;
        return true;
    }

    private RagdollEntity separateLeg(int i){
        if(separating!=-1||legDetached(i)||isStowed()||hasVehicle())return null;
        separating=i;
        try{
            var velocity=getVelocity();
            var fragment=RagdollEntity.separateTripodLeg(this,i);
            if(fragment==null)return null;
            dataTracker.set(DETACHED,detachedLegMask()|1<<i);
            dataTracker.set(CONTACTS,supportMask()&~(1<<i));
            // Linear momentum is partitioned, including the tangential component
            // inherited by the departing pair. The hull retains external impulses.
            addVelocity(velocity.subtract(fragment.getVelocity()).multiply(fragment.physicsMass()/physicsMass()));
            velocityModified=true;
            GravyPhysics.updateTripodGrip(this,null);
            return fragment;
        }finally{
            separating=-1;claimed=false;
        }
    }
    public float footOffset(int i){return (short)(int)dataTracker.get(FOOT.get(i))/256f;}
    private Vec3d relativeFoot(int i){
        int xz=dataTracker.get(STRIDE.get(i));
        return new Vec3d((short)xz/256.,footOffset(i),(short)(xz>>>16)/256.);
    }
    private void cacheFeet(){
        for(int i=0;i<3;i++){
            var next=relativeFoot(i);
            oldFeet[i]=newFeet[i]==null?next:newFeet[i];newFeet[i]=next;
        }
    }
    Vec3d footTravel(int i,float fraction){
        if(!getWorld().isClient||newFeet[i]==null)return relativeFoot(i);
        return oldFeet[i].lerp(newFeet[i],Math.clamp(fraction,0f,1f));
    }
    public Vec3d supportNormal(int i){
        int packed=dataTracker.get(FOOT.get(i));
        double x=(byte)(packed>>>16)/127.,z=(byte)(packed>>>24)/127.;
        Vec3d normal=new Vec3d(x,Math.sqrt(Math.max(0,1-x*x-z*z)),z).normalize();
        return ActorFrameMath.toWorld(normal,TripodSupport.up(this));
    }
    /** Move the sprung chassis without displacing its feet. A foot in flight
     * cannot tilt the hull towards its clearance arc. */
    public float heave(float fraction){
        if(isStowed()||underThrust()||supportMask()==0)return 0;
        double average=0;int count=0;
        for(int i=0;i<3;i++)if((supportMask()&1<<i)!=0){
            average+=footTravel(i,fraction).y;count++;
        }
        double sag=(3-count)*1.35+legDamage(0)+legDamage(1)+legDamage(2);
        return (float)Math.clamp(average/count*55/getHeight()-sag,-8,4);
    }
    private double bearing(int i){
        if((supportMask()&1<<i)!=0)return footOffset(i);
        int n=0;double h=0;
        for(int j=0;j<3;j++)if((supportMask()&1<<j)!=0){h+=footOffset(j);n++;}
        return n==0?0:h/n;
    }
    public float tiltX(){
        return (float)Math.clamp((.5*(bearing(1)+bearing(2))-bearing(0))/(1.5*tripodClass().footRadius()),-.32,.32);
    }
    public float tiltZ(){
        // TripodParts and the rendered chassis read this same signed roll.
        if(underThrust()&&!isStowed())return .18f*(engineWear(1)-engineWear(-1));
        return (float)Math.clamp((bearing(2)-bearing(1))/(Math.sqrt(3)*tripodClass().footRadius()),-.32,.32);
    }
    @Override protected EntityDimensions getBaseDimensions(EntityPose pose) {
        var t=tripodClass();
        float height=(float)(t.height()*(isStowed()?.55:1));
        return EntityDimensions.changing((float)(isStowed()?(t==TripodClass.FLYING?.525:.38)*t.height():t.width()),height).withEyeHeight(height*.82f);
    }
    @Override public void onTrackedDataSet(TrackedData<?> key) {
        super.onTrackedDataSet(key);
        if(key==CLASS||key==STOWED) {
            if(gait!=null)gait.reset();
            if(newFeet!=null)java.util.Arrays.fill(newFeet,null);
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
        double side=moduleWear(-1)+moduleWear(1);
        double factor=Math.max(.08,1-.42*wear-(t==TripodClass.LIGHT?.22:.065)*side);
        boolean banks=t==TripodClass.HEAVY||t==TripodClass.COLOSSUS;
        shieldRegenPerSec=banks?(float)(3*(1-.5*side)):3;
        energyRegenPerSec=banks?(float)(16*(1-.36*side)):16;
        var movement=getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED);
        movement.setBaseValue(t.speed*factor);
        getAttributeInstance(EntityAttributes.GENERIC_STEP_HEIGHT).setBaseValue(t.step*factor);
    }
    private void sampleFeet(){
        if(isStowed()||hasVehicle()||GravyPhysics.controls(this)){
            gait.reset();
            for(var key:STRIDE)dataTracker.set(key,0);
            dataTracker.set(CONTACTS,0);
            for(var key:FOOT)dataTracker.set(key,0);
            unsupportedTicks=0;
            return;
        }
        Vec3d up=TripodSupport.up(this);
        var sample=gait.advance(this,up);
        if(!sample.known()) {
            dataTracker.set(CONTACTS,0);
            for(var key:FOOT)dataTracker.set(key,0);
            for(var key:STRIDE)dataTracker.set(key,0);
            unsupportedTicks=0;
            return;
        }
        if(gait.braking()&&(isOnGround()||ActorFrames.active(this))){
            getNavigation().stop();
            setForwardSpeed(0);
            setSidewaysSpeed(0);
            // Resist tangential travel only, preserving fall and external impulses.
            var brake=ActorFrames.tangent(this,getVelocity()).multiply(-.42);
            if(brake.lengthSquared()>.01)brake=brake.normalize().multiply(.1);
            addVelocity(brake);
        }
        int mask=sample.mask();
        Vec3d lean=Vec3d.ZERO;
        double yaw=Math.toRadians(bodyYaw),cos=Math.cos(yaw),sin=Math.sin(yaw);
        for(int i=0;i<3;i++){
            if(legDamage(i)>=1||gait.inStep(i))mask&=~(1<<i);
            var delta=ActorFrameMath.toLocal(gait.point(i).subtract(TripodSupport.foot(this,i)),up);
            int dx=(int)Math.round((cos*delta.x+sin*delta.z)*256);
            int dz=(int)Math.round((sin*delta.x-cos*delta.z)*256);
            dataTracker.set(STRIDE.get(i),(dx&65535)|(dz<<16));
            boolean planted=(mask & (1<<i))!=0;
            double retraction=emergencyLanding()?Math.max(0,footOffset(i)-getHeight()*.023):getHeight()*.135;
            double y=gait.inStep(i)?gait.offset(i):planted?sample.offset(i):underThrust()?retraction:isOnGround()?-getHeight()*.075:0;
            Vec3d n=planted?ActorFrameMath.toLocal(sample.normal(i),up):Vec3d.ZERO;
            int packed=((int)Math.round(y*256)&0xffff)|(((int)Math.round(n.x*127)&255)<<16)|(((int)Math.round(n.z*127)&255)<<24);
            dataTracker.set(FOOT.get(i),packed);
            if(planted)lean=lean.add(gait.point(i).subtract(getPos()).normalize());
        }
        dataTracker.set(CONTACTS,mask);
        if(gait.landed()&&!isSilent()){
            var at=gait.point(gait.last()).add(up.multiply(footOffset(gait.last())));
            getWorld().playSound(null,at.x,at.y,at.z,
                SoundEvents.ENTITY_IRON_GOLEM_STEP,SoundCategory.HOSTILE,
                .32f+getHeight()*.02f,1.26f-getHeight()*.014f);
        }
        int count=Integer.bitCount(mask);
        if(count==2&&gait.inStep()){unsupportedTicks=0;return;}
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
    @Override public double physicsMass(){return TripodWreckRig.carriedMass(tripodClass(),detachedLegMask());}
    @Override public Vec3d physicsVelocity(){return getVelocity().multiply(20);}
    @Override public Vec3d physicsCentre(){return getPos().add(TripodSupport.up(this).multiply((.63+.01*heave(1))*getHeight()));}
    @Override public Vec3d physicsAimPoint(){return getPos().add(TripodSupport.up(this).multiply((.69+.01*heave(1))*getHeight()));}
    @Override public void applyPhysicsImpulse(Vec3d point,Vec3d impulse){
        if(!getWorld().isClient&&!hasVehicle()&&Double.isFinite(impulse.lengthSquared())){
            addVelocity(impulse.multiply(.05/physicsMass()));velocityModified=true;
        }
    }
    @Override public void weaponHit(Vec3d point,Vec3d incoming,float amount){
        if(!(getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()||!isAlive()
                ||!Float.isFinite(amount)||amount<=0)return;
        var parts=new TripodParts(this);
        int side=parts.sideAt(point);
        if(side!=0||parts.sensorAt(point)){
            PhysicsTarget.super.weaponHit(point,incoming,amount);
            damageModule(parts,side,amount,point);
            return;
        }
        int i=parts.legAt(point);
        if(i<0){PhysicsTarget.super.weaponHit(point,incoming,amount);return;}
        int value=Math.min(255,Math.round(255*(legDamage(i)+amount/(float)(tripodClass().health*.24))));
        // Separate from the struck pose before disabling the actuator. Only
        // the final owner of the contact gets the impulse, including its torque.
        var piece=value==255?separateLeg(i):null;
        if(!isAlive()||isRemoved())return;
        if(piece!=null)piece.weaponHit(point,incoming,amount);
        else PhysicsTarget.super.weaponHit(point,incoming,amount);
        dataTracker.set(DAMAGE,(dataTracker.get(DAMAGE)&~(255<<(8*i))) | value<<(8*i));
        updateMobility();
    }

    @Override public void weaponBlast(Vec3d origin,float damage,double radius){
        if(!(getWorld() instanceof ServerWorld world)||!world.getServer().isOnThread()
                ||!Double.isFinite(origin.lengthSquared())||!Float.isFinite(damage)||damage<=0
                ||!Double.isFinite(radius)||radius<=0)return;
        PhysicsTarget.super.weaponBlast(origin,damage,radius);
        if(!isAlive()||isRemoved()||isStowed()||hasVehicle()||tripodClass()==TripodClass.FLYING
                ||moduleWear(-1)>=1&&moduleWear(1)>=1)return;
        var parts=new TripodParts(this);
        for(int side=-1;side<=1;side+=2){
            if(moduleWear(side)>=1)continue;
            var point=parts.nearestSide(side,origin);
            double distance=point.distanceTo(origin);
            if(distance<radius)damageModule(parts,side,(float)(damage*(1-distance/radius)),point);
        }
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
        builder.add(CONTACTS,0);builder.add(DAMAGE,0);builder.add(DETACHED,0);
        for(var key:FOOT)builder.add(key,0);
        for(var key:STRIDE)builder.add(key,0);
	}

	@Override
	protected void initGoals() {
		goalSelector.add(1, new TripodBattleGoal(this));
        goalSelector.add(6, new Goal() {
            private Vec3d destination;
            private int until;
            { setControls(EnumSet.of(Control.MOVE)); }
            private boolean free() {
                return !deploying && !hasVehicle() && !isStowed() && getTarget()==null
                        && !GravyPhysics.controls(TripodEntity.this) && tripodClass()==TripodClass.LIGHT
                        && (isOnGround() || ActorFrames.active(TripodEntity.this))
                        && Integer.bitCount(supportMask())>=2;
            }
            @Override public boolean canStart() {
                return getRandom().nextInt(90)==0 && free();
            }
            @Override public void start() {
                double angle=getRandom().nextDouble()*Math.PI*2;
                var dir=ActorFrameMath.toWorld(new Vec3d(Math.sin(angle),0,Math.cos(angle)),
                        TripodSupport.up(TripodEntity.this));
                destination=getPos().add(dir.multiply(5+getRandom().nextInt(6)));
                until=age+84;
                getNavigation().stop();
                nextFoothold=age;
            }
            @Override public boolean shouldContinue() {
                return age<until && free() && destination.squaredDistanceTo(getPos())>1;
            }
            @Override public void tick() { steerWalker(destination.subtract(getPos()),.7); }
            @Override public void stop() { stopWalking(); }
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
		var wreck=RagdollEntity.spawnFromTripod(this,source);
        wreckReplaced=wreck!=null;
        if(wreckReplaced){
            setInvisible(true);
            GravyPhysics.updateTripodGrip(this,wreck);
        }
	}

	@Override
	public void writeCustomDataToNbt(NbtCompound tag) {
		super.writeCustomDataToNbt(tag);
        tag.putString("TripodClass",tripodClass().id());
        tag.putInt("TripodModules",dataTracker.get(ENGINES));
        tag.putInt("TripodSalvage",salvage.mask());
        if(tripodClass()==TripodClass.FLYING){
            tag.putInt("TripodEngines",dataTracker.get(ENGINES)&65535);
            if(underThrust())tag.putBoolean("TripodLift",true);
            if(Double.isFinite(hoverY)){
                tag.putDouble("TripodHoverY",hoverY);
                if(hoverAxis!=null){
                    tag.putDouble("TripodUpX",hoverAxis.x);tag.putDouble("TripodUpY",hoverAxis.y);tag.putDouble("TripodUpZ",hoverAxis.z);
                }
            }
        }
        tag.putInt("TripodLegWear",dataTracker.get(DAMAGE));
        tag.putInt("TripodDetached",detachedLegMask());
        tag.putBoolean("TripodStowed",isStowed());
		tag.putBoolean("tripodDeathHandled", deathHandled);
		tag.putBoolean("tripodWreckReplaced", wreckReplaced);
	}

	@Override
	public void readCustomDataFromNbt(NbtCompound tag) {
		var savedClass=TripodClass.parse(tag.getString("TripodClass"));
        setTripodClass(savedClass);
        super.readCustomDataFromNbt(tag);
        dataTracker.set(ENGINES,tag.contains("TripodModules")?tag.getInt("TripodModules")&0xffffff:tag.getInt("TripodEngines")&65535);
        salvage.restore(tag.getInt("TripodSalvage"),dataTracker.get(ENGINES));
        dataTracker.set(LIFT,tag.getBoolean("TripodLift"));
        hoverY=tag.contains("TripodHoverY")?tag.getDouble("TripodHoverY"):Double.NaN;
        hoverAxis=ActorFrameMath.decode(tag.getDouble("TripodUpX"),tag.getDouble("TripodUpY"),tag.getDouble("TripodUpZ"));
        if(hoverAxis.lengthSquared()<.5)hoverAxis=ActorFrameMath.WORLD_UP;
        dataTracker.set(DAMAGE,tag.getInt("TripodLegWear")&0xffffff);
        dataTracker.set(DETACHED,tag.getInt("TripodDetached")&7);
        gait.reset();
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
        if(getWorld().isClient){cacheFeet();return;}
        if(isAlive())sampleFeet();
        if(getTarget()!=null&&moduleWear(0)>=1&&distanceTo(getTarget())>tripodClass().standoff){
            setTarget(null);getNavigation().stop();chargeTimer=0;
        }
        if(deploying||isStowed()||hasVehicle()||emergencyLanding()||GravyPhysics.controls(this)){chargeTimer=0;dataTracker.set(CHARGE,0f);return;}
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

    // Even the small frame occupies a 5 x 10 x 5 volume. A vanilla land
    // path for it queries hundreds of collision cells per candidate. Plan a
    // single foothold instead, then let the normal mover resolve the hull.
    private int nextFoothold;
    private final TripodNavigation.Flank flank=new TripodNavigation.Flank();
    private Vec3d heading=Vec3d.ZERO;
    private void stopWalking() {
        heading=Vec3d.ZERO;
        nextFoothold=age;
        flank.reset();
        getNavigation().stop();
        setForwardSpeed(0);
        setSidewaysSpeed(0);
    }

    private void steerWalker(Vec3d wish, double speed) {
        Vec3d forward=ActorFrames.tangent(this,wish).normalize();
        if(forward.lengthSquared()<.5 || gait.braking()) {stopWalking();return;}
        Vec3d up=TripodSupport.up(this);
        if(Math.abs(heading.dotProduct(up))>.05||heading.dotProduct(forward)<-.2){
            flank.reset();nextFoothold=age;
        }
        if(age>=nextFoothold){
            var dir=flank.candidate(forward,up,horizontalCollision,getId());
            double reach=tripodClass().footRadius()+Math.min(1.25,tripodClass().step*.65);
            var foot=TripodSupport.prospect(this,getPos().add(dir.multiply(reach)),up);
            if(foot.normal().dotProduct(up)>=.5
                    &&FlightRouteSpace.clearStride(this,up,tripodClass().step,dir.multiply(1.5))){
                heading=dir;nextFoothold=age+6;
                flank.accept();
            }else{
                heading=Vec3d.ZERO;nextFoothold=age+3;
                flank.reject(getId());
            }
        }
        if(heading.lengthSquared()<.5){
            setForwardSpeed(0);
            setSidewaysSpeed(0);
            if(ActorFrames.active(this))ActorFrames.driveSurface(this,Vec3d.ZERO,0);
            return;
        }
        if(ActorFrames.active(this)) {
            ActorFrames.driveSurface(this,heading,speed*getAttributeValue(EntityAttributes.GENERIC_MOVEMENT_SPEED)*.77);
        } else {
            Vec3d goal=getPos().add(heading.multiply(getWidth()+4));
            getMoveControl().moveTo(goal.x,goal.y,goal.z,speed);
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
			return t != null && t.isAlive() && !tripod.isStowed() && !tripod.hasVehicle() && !tripod.deploying && !tripod.emergencyLanding()
                && !GravyPhysics.controls(tripod);
		}

		@Override
		public boolean shouldContinue() {
			return canStart();
		}

		@Override
		public void stop() {
            tripod.stopWalking();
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

            // Standing at the right distance behind a solid wall isn't a usable standoff.
            boolean visible=dist<kind.range&&FlightRouteSpace.clearSight(tripod,tripod.getEyePos(),
                    target.getEyePos(),kind.range)&&tripod.canSee(target);
            if (tripod.underThrust() || visible&&dist>=standoff-4 && dist<=standoff+3) {
                tripod.stopWalking();
            } else if (!visible||dist>standoff+3) {
                tripod.steerWalker(toTarget,1);
            } else {
                tripod.steerWalker(toTarget.negate(),.9);
            }

			if (dist <= STOMP_RANGE) {
				tripod.stomp();
			}
			if (visible) {
				tripod.tickLance(target, dt);
			}
		}
	}
}
