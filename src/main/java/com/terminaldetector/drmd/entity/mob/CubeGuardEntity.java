package com.terminaldetector.drmd.entity.mob;

import com.terminaldetector.drmd.ai.HostileEnvironment;
import com.terminaldetector.drmd.entity.mob.CubeGuardCycle.Face;
import com.terminaldetector.drmd.physics.GravyPhysics;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;

/** A hovering sentry. Its plates are aligned with world axes, including the upper and lower faces. */
public final class CubeGuardEntity extends CyberMobEntity {
    private static final TrackedData<Integer> APERTURE = DataTracker.registerData(CubeGuardEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final Face[] FACES = Face.values();
    private static final int RANGE = 40;
    private final CubeGuardCycle cycle = new CubeGuardCycle();
    private Face last = Face.OFF;
    private int started;

    public CubeGuardEntity(EntityType<? extends CubeGuardEntity> type, World world) {
        super(type, world);
        configure(24, 12, 1, 0, 0, 0, 100, 12);
        setNoGravity(true);
    }

    public static DefaultAttributeContainer.Builder attributes() {
        return HostileEntity.createHostileAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 72)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, RANGE)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, .85);
    }

    @Override protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(APERTURE, Face.OFF.ordinal());
    }

    public Face aperture() { return FACES[dataTracker.get(APERTURE)]; }
    public float opening(float delta) {
        return aperture() != last ? 0 : Math.clamp((age + delta - started) / 5, 0f, 1f);
    }

    @Override public void tick() {
        super.tick();
        if (getWorld().isClient && aperture() != last) {
            last = aperture();
            started = age;
        }
        if (!(getWorld() instanceof ServerWorld world) || cycle.resting(age)) return;
        boolean available = isAlive() && !isAiDisabled() && !hasVehicle() && !GravyPhysics.controls(this);
        // Stagger acquisition. A player entering a different octant can dodge the pulse.
        if (available && (age + getId()) % 8 == 0) {
            setTarget(world.getClosestPlayer(getX(), getY(), getZ(), RANGE,
                    e -> e instanceof PlayerEntity p && eligible(world, p)));
        }
        if (!available || !(getTarget() instanceof PlayerEntity player)
                || !HostileEnvironment.isHostileTarget(this, player) || player.getWorld() != world
                || player.isRemoved() || squaredDistanceTo(player) > RANGE * RANGE) {
            setTarget(null);
            cycle.update(age, 0, Face.OFF);
        } else {
            var offset = player.getBoundingBox().getCenter().subtract(getBoundingBox().getCenter());
            if (cycle.update(age, player.getId(), CubeGuardCycle.facing(offset.x, offset.y, offset.z))) {
                var pulse = HostileEnvironment.reactorBolt(this, player, 7, 0xffae49);
                if (pulse != null && drawEnergy(18)) fire(pulse);
            }
        }
        dataTracker.set(APERTURE, cycle.active().ordinal());
    }

    private boolean eligible(ServerWorld world, PlayerEntity player) {
        return player.getWorld() == world && !player.isRemoved() && squaredDistanceTo(player) <= RANGE * RANGE
                && HostileEnvironment.isHostileTarget(this, player) && !isTeammate(player)
                && WorldEditSafety.loadedSegment(world, getEyePos(), player.getEyePos()) && canSee(player);
    }
}
