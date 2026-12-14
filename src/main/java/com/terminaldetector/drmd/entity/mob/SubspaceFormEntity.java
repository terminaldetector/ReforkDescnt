package com.terminaldetector.drmd.entity.mob;

import com.terminaldetector.drmd.ai.FlightAttitude;
import com.terminaldetector.drmd.ai.FlightRouteSpace;
import com.terminaldetector.drmd.flight.ShipAttitude;
import com.terminaldetector.drmd.physics.GravyPhysics;
import com.terminaldetector.drmd.world.subspace.SubspaceSystem;
import com.terminaldetector.drmd.world.subspace.SubspacePass;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.World;

/** A physical, free-flying arena opponent. A committed pass never turns to follow a dodge. */
public final class SubspaceFormEntity extends HostileEntity {
    private static final TrackedData<Boolean> BOSS =
            DataTracker.registerData(SubspaceFormEntity.class,TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Integer> WINDUP =
            DataTracker.registerData(SubspaceFormEntity.class,TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Boolean> DASH =
            DataTracker.registerData(SubspaceFormEntity.class,TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Float> BANK =
            DataTracker.registerData(SubspaceFormEntity.class,TrackedDataHandlerRegistry.FLOAT);
    private static final int WARNING = SubspacePass.WINDUP;

    private BlockPos home;
    private Vec3d course = Vec3d.ZERO;
    private int rest = 30, remaining, evade, orbit;
    private int passPhase = 1, announced;
    private boolean returnPass;
    private int side = 1;
    private float oldBank, visualBank;

    public SubspaceFormEntity(EntityType<? extends SubspaceFormEntity> type, World world) {
        super(type,world);
        experiencePoints=0;
        setNoGravity(true);
        setPersistent();
    }

    public static DefaultAttributeContainer.Builder attributes() {
        return HostileEntity.createHostileAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH,20)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED,.25)
                .add(EntityAttributes.GENERIC_FLYING_SPEED,.38)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE,3)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE,24)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE,.75);
    }

    @Override protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(BOSS,false);
        builder.add(WINDUP,0);
        builder.add(DASH,false);
        builder.add(BANK,0f);
    }

    public boolean boss() { return dataTracker.get(BOSS); }
    public int phase() {
        if (!boss()) return 1;
        float hp = getHealth()*3;
        return hp>2*getMaxHealth() ? 1 : hp>getMaxHealth() ? 2 : 3;
    }
    public int chargeTicks() { return dataTracker.get(WINDUP); }
    public boolean dashing() { return dataTracker.get(DASH); }
    public float roll() { return dataTracker.get(BANK); }
    public float roll(float delta) {
        return getWorld().isClient ? MathHelper.lerpAngleDegrees(delta,oldBank,visualBank) : roll();
    }

    @Override public void tick() {
        if (getWorld().isClient) {
            oldBank=visualBank;
            visualBank=FlightAttitude.approachAngle(visualBank,roll(),19,.05f);
        }
        super.tick();
    }

    private void role(boolean boss) {
        dataTracker.set(BOSS,boss);
        getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(boss ? 80 : 20);
        getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE).setBaseValue(boss ? 6 : 3);
    }

    public void configure(BlockPos home, boolean boss) {
        this.home = home.toImmutable();
        role(boss);
        setHealth(getMaxHealth());
        side = random.nextBoolean() ? 1 : -1;
        orbit = random.nextInt(160);
        resetPass(boss ? 32 : 30+random.nextInt(20));
    }

    @Override public boolean cannotDespawn() { return true; }
    @Override protected boolean isDisallowedInPeaceful() { return false; }
    @Override protected void initGoals() {}

    private boolean opponent(PlayerEntity p) {
        return p.isAlive() && !p.isRemoved() && !p.isSpectator() && !p.isCreative()
                && !isTeammate(p) && p.squaredDistanceTo(Vec3d.ofCenter(home))<=16*16;
    }

    @Override public void travel(Vec3d input) {
        if (!(getWorld() instanceof ServerWorld world) || !isAlive() || isAiDisabled()
                || hasVehicle() || GravyPhysics.controls(this)) {
            super.travel(input);
            return;
        }
        if (home==null) home=getBlockPos();
        setNoGravity(true);
        fallDistance=0;
        var origin = getBoundingBox().getCenter();
        var anchor = Vec3d.ofCenter(home);
        PlayerEntity target = world.getDifficulty()==Difficulty.PEACEFUL ? null
                : world.getClosestPlayer(getX(),getY(),getZ(),24,e -> e instanceof PlayerEntity p && opponent(p));
        if (getTarget()!=target) setTarget(target);
        if (target==null) {
            if (chargeTicks()>0 || dashing()) resetPass(30);
            var drift=anchor.subtract(origin);
            if (drift.lengthSquared()>.04) steer(drift,drift.normalize().multiply(.13),origin,anchor);
            else setVelocity(Vec3d.ZERO);
            return;
        }

        if (chargeTicks()>0) {
            face(course,Vec3d.ZERO);
            setVelocity(Vec3d.ZERO);
            if (chargeTicks()<WARNING && chargeTicks()%4==0) {
                announced=forecast(origin,anchor,course,announced);
                if (announced==0) {resetPass(8);return;}
                warning(world,origin);
            }
            dataTracker.set(WINDUP,chargeTicks()-1);
            if (chargeTicks()==0) {
                dataTracker.set(DASH,true);
                remaining=announced;
                playSound(SoundEvents.BLOCK_AMETHYST_BLOCK_BREAK,.85f,.7f);
            }
            return;
        }
        if (dashing()) {
            dash(world,origin,anchor);
            return;
        }
        var centre=target.getBoundingBox().getCenter();
        var delta=centre.subtract(origin);
        double range=delta.length();
        var forward=range>.001 ? delta.normalize() : new Vec3d(0,0,1);
        if (rest>0) rest--;
        if (rest==0 && range>.5 && range<=SubspacePass.MAX_STEPS*SubspacePass.speed(boss(),phase())+.6
                && FlightRouteSpace.clearSight(this,origin,centre,16)) {
            passPhase=phase();
            int reachable=forecast(origin,anchor,forward,SubspacePass.MAX_STEPS);
            if (range<=reachable*speed()+.6 && reachable>0) {
                course=forward;
                announced=reachable;
                dataTracker.set(WINDUP,WARNING);
                setVelocity(Vec3d.ZERO);
                face(course,Vec3d.ZERO);
                warning(world,origin);
                playSound(SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME,1f,.75f+.16f*passPhase);
                return;
            }
            // Visible through a slit or beyond the arena edge. Seek another angle
            // instead of repeatedly charging a passage too small for the hull.
            rest=8;
            evade=8;
        }

        // A rotating transverse basis keeps the orbit valid even for a vertical target.
        orbit=(orbit+1)%360;
        if (phase()>1 && hurtTime==9 && evade==0) { side=-side; evade=8; }
        var lateral=ShipAttitude.rotate(ShipAttitude.levelRightOf(forward),forward,orbit*3.0).multiply(side);
        double strafe=evade>0 ? .48 : phase()==1 ? .15 : .24;
        if (evade>0) evade--;
        double closing=Math.clamp((range-(boss() ? 5.5 : 4))*.06,-.18,.27);
        Vec3d desired=forward.multiply(closing).add(lateral.multiply(strafe));
        if (origin.squaredDistanceTo(anchor)>49) desired=desired.add(anchor.subtract(origin).multiply(.04));
        steer(forward,desired,origin,anchor);
    }

    private void face(Vec3d heading, Vec3d velocity) {
        // Vanilla's ground-mob look controller levels the pitch before travel.
        // Integrate from the last displayed attitude, including on vertical passes.
        setPitch(prevPitch);
        FlightAttitude.steer(this,heading,12,.05f);
        float next = FlightAttitude.bankTarget(heading,velocity,52);
        dataTracker.set(BANK,FlightAttitude.approachAngle(roll(),next,8,.05f));
    }

    private boolean clear(Vec3d pos, Vec3d home, Vec3d motion) {
        return SubspacePass.inBounds(pos,home,motion) && FlightRouteSpace.clearMovement(this,motion);
    }

    private void steer(Vec3d heading, Vec3d desired, Vec3d origin, Vec3d anchor) {
        var velocity=getVelocity().lerp(desired,.4);
        if (velocity.lengthSquared()>.25) velocity=velocity.normalize().multiply(.5);
        if (!clear(origin,anchor,velocity)) {
            side=-side;
            var up=ShipAttitude.levelUpOf(heading.normalize()).multiply(.22*side);
            velocity=clear(origin,anchor,up) ? up : clear(origin,anchor,up.negate()) ? up.negate() : Vec3d.ZERO;
        }
        face(heading,velocity);
        setVelocity(velocity);
        move(MovementType.SELF,velocity);
    }

    private double speed() { return SubspacePass.speed(boss(),passPhase); }

    private int forecast(Vec3d origin,Vec3d anchor,Vec3d direction,int limit) {
        return SubspacePass.preview(origin,anchor,direction.multiply(speed()),limit,
                (from,delta)->FlightRouteSpace.clearMovementFrom(this,from,delta));
    }

    private void warning(ServerWorld world, Vec3d origin) {
        var step=course.multiply(speed());
        // Mark the last reachable centre distinctly. A removed wall cannot suddenly
        // extend the dash past what was advertised to a pilot behind it.
        for (int i=1;i<announced;i+=2) {
            var p=origin.add(step.multiply(i));
            world.spawnParticles(ParticleTypes.END_ROD,p.x,p.y,p.z,1,0,0,0,0);
        }
        var end=origin.add(step.multiply(announced));
        world.spawnParticles(ParticleTypes.ELECTRIC_SPARK,end.x,end.y,end.z,3,.08,.08,.08,0);
    }

    private void dash(ServerWorld world, Vec3d origin, Vec3d anchor) {
        var velocity=course.multiply(speed());
        boolean blocked=!clear(origin,anchor,velocity);
        boolean hit=false;
        if (!blocked) {
            var before=getBoundingBox();
            face(course,velocity);
            setVelocity(velocity);
            move(MovementType.SELF,velocity);
            var after=getBoundingBox();
            var end=after.getCenter();
            blocked=end.squaredDistanceTo(origin.add(velocity))>1e-5;
            // Sweep the actual hitbox, not the whole diagonal of its broadphase.
            for (var player:world.getEntitiesByClass(PlayerEntity.class,before.union(after),this::opponent)) {
                var volume=player.getBoundingBox().expand(before.getLengthX()/2,before.getLengthY()/2,before.getLengthZ()/2);
                if (!volume.contains(origin) && !volume.contains(end) && volume.raycast(origin,end).isEmpty()) continue;
                if (!FlightRouteSpace.clearSight(this,end,player.getBoundingBox().getCenter(),4)) continue;
                player.damage(getDamageSources().mobAttack(this),(float)getAttributeValue(EntityAttributes.GENERIC_ATTACK_DAMAGE));
                hit=true;
                break;
            }
        }
        if (blocked || hit || --remaining<=0) {
            side=-side;
            returnPass=passPhase==3 && !returnPass;
            if (blocked) world.spawnParticles(ParticleTypes.ELECTRIC_SPARK,getX(),getBodyY(.5),getZ(),6,.32,.32,.32,.04);
            resetPass(returnPass ? 8 : !boss() ? 63 : phase()==1 ? 52 : 38);
            setVelocity(Vec3d.ZERO);
        }
    }

    private void resetPass(int ticks) {
        rest=ticks;
        remaining=0;
        announced=0;
        course=Vec3d.ZERO;
        dataTracker.set(DASH,false);
        dataTracker.set(WINDUP,0);
    }

    @Override public void onDeath(DamageSource source) {
        boolean aliveBefore=!dead;
        super.onDeath(source);
        if (aliveBefore && dead && getHealth()<=0 && boss() && getWorld() instanceof ServerWorld world)
            SubspaceSystem.bossDied(world,this,!source.isOf(DamageTypes.GENERIC_KILL) && !source.isOf(DamageTypes.OUT_OF_WORLD));
    }

    @Override public void writeCustomDataToNbt(NbtCompound tag) {
        super.writeCustomDataToNbt(tag);
        if (home!=null) tag.putIntArray("FormHome",new int[]{home.getX(),home.getY(),home.getZ()});
        tag.putBoolean("FormBoss",boss());
        tag.putInt("FormRest",rest);
        tag.putInt("FormWindup",chargeTicks());
        tag.putInt("FormPass",remaining);
        tag.putInt("FormPassPhase",passPhase);
        tag.putInt("FormAnnounced",announced);
        tag.putDouble("FormDX",course.x);
        tag.putDouble("FormDY",course.y);
        tag.putDouble("FormDZ",course.z);
        tag.putFloat("FormRoll",roll());
        tag.putInt("FormSide",side);
        tag.putInt("FormOrbit",orbit);
        tag.putInt("FormEvade",evade);
        tag.putBoolean("FormReturn",returnPass);
    }

    @Override public void readCustomDataFromNbt(NbtCompound tag) {
        super.readCustomDataFromNbt(tag);
        setNoGravity(true);
        setPersistent();
        role(tag.getBoolean("FormBoss"));
        var xyz=tag.getIntArray("FormHome");
        home=xyz.length==3 ? new BlockPos(xyz[0],xyz[1],xyz[2]) : getBlockPos();
        side=tag.getInt("FormSide")<0 ? -1 : 1;
        orbit=Math.floorMod(tag.getInt("FormOrbit"),360);
        evade=Math.clamp(tag.getInt("FormEvade"),0,8);
        returnPass=tag.getBoolean("FormReturn");
        float bank=tag.getFloat("FormRoll");
        dataTracker.set(BANK,Float.isFinite(bank) ? MathHelper.wrapDegrees(bank) : 0f);
        resetPass(Math.clamp(tag.getInt("FormRest"),0,64));
        var axis=new Vec3d(tag.getDouble("FormDX"),tag.getDouble("FormDY"),tag.getDouble("FormDZ"));
        if (!Double.isFinite(axis.lengthSquared()) || axis.lengthSquared()<1e-6) return;
        course=axis.normalize();
        passPhase=tag.contains("FormPassPhase") ? Math.clamp(tag.getInt("FormPassPhase"),1,3) : phase();
        announced=tag.contains("FormAnnounced") ? Math.clamp(tag.getInt("FormAnnounced"),1,SubspacePass.MAX_STEPS)
                : SubspacePass.MAX_STEPS;
        remaining=Math.clamp(tag.getInt("FormPass"),0,announced);
        dataTracker.set(DASH,remaining>0);
        dataTracker.set(WINDUP,remaining>0 ? 0 : Math.clamp(tag.getInt("FormWindup"),0,WARNING));
    }
}
