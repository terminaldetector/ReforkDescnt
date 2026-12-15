package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.ai.HostileEnvironment;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.predicate.entity.EntityPredicates;
import net.minecraft.world.GameRules;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** Air mine — drift 45, trigger 160, blast 120 (Source units). Hostile to any non-allied life. */
public class AirMineEntity extends HostileEntity {
	private static final int PUSH_LIMIT = 8;

	public AirMineEntity(EntityType<? extends AirMineEntity> type, World world) {
		super(type, world);
		setNoGravity(true);
	}

	public static DefaultAttributeContainer.Builder createAttributes() {
		return HostileEntity.createHostileAttributes()
				.add(EntityAttributes.GENERIC_MAX_HEALTH, 40)
				.add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.1)
				.add(EntityAttributes.GENERIC_FOLLOW_RANGE, 24);
	}

	@Override
	protected void initGoals() {}

    // The mine has no walking goals. Keep native living movement, damage, portal
    // and save handling but skip the ground pathfinder and empty goal selectors.
    @Override protected boolean isImmobile() {
        return !getWorld().isClient || super.isImmobile();
    }

    @Override public void travel(Vec3d input) {
        if (getWorld() instanceof ServerWorld world && !AirMineTick.of(world).canMove(world,
                getBoundingBox().stretch(getVelocity()))) return;
        super.travel(input);
    }

    @Override protected void tickCramming() {
        if (!(getWorld() instanceof ServerWorld world)) {
            super.tickCramming();
            return;
        }
        if (!isAlive()) return;
        var group=AirMineTick.of(world).group(world,this);
        var box=getBoundingBox();
        var pushable=EntityPredicates.canBePushedBy(this);
        int limit=world.getGameRules().getInt(GameRules.MAX_ENTITY_CRAMMING);
        int grounded=0;
        for (int id:group.others) {
            var e=world.getEntityById(id);
            if (e==null || !box.intersects(e.getBoundingBox()) || !pushable.test(e)) continue;
            if (!e.hasVehicle()) grounded++;
            pushAway(e);
        }
        // In a dense stack cap only mutual separation impulses. Rotate neighbours
        // fairly and keep counting contacts up to the vanilla cramming threshold.
        int n=group.mines.length, pushed=0;
        int start=n>PUSH_LIMIT ? Math.floorMod(getId()+age,n) : 0;
        for (int i=0;i<n;i++) {
            if (pushed>=PUSH_LIMIT && (limit<=0 || grounded>=limit)) break;
            int id=group.mines[(start+i)%n];
            if (id==getId()) continue;
            var e=world.getEntityById(id);
            if (e==null || !box.intersects(e.getBoundingBox()) || !pushable.test(e)) continue;
            if (!e.hasVehicle()) grounded++;
            if (pushed++<PUSH_LIMIT) pushAway(e);
        }
        if (limit>0 && grounded>=limit && random.nextInt(4)==0)
            damage(getDamageSources().cramming(),6);
    }

    @Override public void tick() {
        // tickNewAi normally advances the despawn clock.
        if (!getWorld().isClient && isAlive() && canMoveVoluntarily()) despawnCounter++;
        super.tick();
        if (!(getWorld() instanceof ServerWorld world) || !isAlive()) return;
        if (!hasNoGravity()) setNoGravity(true);

        // Preserve the original drift. The vanilla tracker batches normal changes.
        // Never clear velocityModified from an external impact or portal.
        var v=getVelocity();
        setVelocity(v.x*.9+(random.nextDouble()-.5)*DescentMod.su(45)/20,
                v.y*.9+(random.nextDouble()-.5)*DescentMod.su(20)/20,
                v.z*.9+(random.nextDouble()-.5)*DescentMod.su(45)/20);

        var group=AirMineTick.of(world).group(world,this);
        double trigger=DescentMod.su(160);
        // Connected players can be missing from the native cubic entity lookup.
        // Read their live positions even if a fast pilot entered the cell mid-tick.
        for (var p:world.getServer().getPlayerManager().getPlayerList()) {
            if (p.getWorld()==world && squaredDistanceTo(p)<trigger*trigger && HostileEnvironment.isHostileTarget(this,p)) {
                detonate();
                return;
            }
        }
        for (int id:group.others) {
            if (world.getEntityById(id) instanceof LivingEntity e
                    && squaredDistanceTo(e)<trigger*trigger && HostileEnvironment.isHostileTarget(this,e)) {
                detonate();
                return;
            }
        }
        if (group.cell.blipTick(world.getTime()) && group.firstBlip()) {
            world.spawnParticles(ParticleTypes.END_ROD,getX(),getY(),getZ(),2,.1,.1,.1,.01);
        }
    }

	private void detonate() {
		if (getWorld() instanceof ServerWorld sw) {
			WeaponCore.splashDamage(this, sw, getPos(), 120f, (float) DescentMod.su(160), DamageClass.EXPLOSIVE);
			if (AirMineTick.of(sw).group(sw,this).firstBurst())
                sw.spawnParticles(ParticleTypes.EXPLOSION, getX(), getY(), getZ(), 1, 0, 0, 0, 0);
		}
		discard();
	}
}
