package com.terminaldetector.drmd.world.end;

import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import static com.terminaldetector.drmd.network.ModNetworking.DragonBeamPayload.*;

/** One cast per dragon. The point in the world freezes before firing, even as the head moves. */
final class DragonVisor {
    private long ready, started, lastUpdate;
    private Vec3d aim;

    /** Called on the five-tick boss cadence. Reserve the cast window so salvos don't overlap it. */
    boolean tick(ServerWorld world, EnderDragonEntity dragon, ServerPlayerEntity target, boolean visible, long now) {
        if (aim != null && (target == null || now - lastUpdate != 5 || now - started >= END)) {
            ModNetworking.dragonBeam(dragon, aim, -1);
            aim = null;
        }
        if (target == null) return false;
        var origin = dragon.head.getBoundingBox().getCenter();
        if (aim == null) {
            if (!visible || now < ready || origin.squaredDistanceTo(target.getEyePos()) < 16) return false;
            if (ready == 0) {
                ready = now + 35;
                return false;
            }
            started = now;
            ready = now + 180;
            world.playSound(null, origin.x, origin.y, origin.z, SoundEvents.ENTITY_GUARDIAN_ATTACK,
                    SoundCategory.HOSTILE, 1.5f, 1.35f);
        }
        lastUpdate = now;
        int age = (int)(now - started);
        if (age <= LOCK && visible) aim = target.getEyePos();
        if (age == FIRE) {
            world.playSound(null, origin.x, origin.y, origin.z, SoundEvents.ENTITY_WARDEN_SONIC_BOOM,
                    SoundCategory.HOSTILE, 1.1f, 1.7f);
        }

        // Trace the same clipped segment for the visible beam and both damage pulses.
        var ray = aim.subtract(origin);
        var far = origin.add(ray.normalize().multiply(Math.min(104, ray.length() + 6)));
        var end = WorldEditSafety.loadedEnd(world, origin, far);
        if (origin.squaredDistanceTo(end) > 1e-6) {
            end = world.raycast(new RaycastContext(origin, end, RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE, dragon)).getPos();
            var hit = WeaponCore.raycastEntities(dragon, origin, end);
            if (hit != null) {
                end = hit.getPos();
                var victim = hit.getEntity();
                if ((age == FIRE || age == FIRE + 10) && !dragon.isTeammate(victim)
                        && !(victim instanceof PlayerEntity player && player.isCreative())) {
                    WeaponCore.directDamage(dragon, victim, 5f, DamageClass.ENERGY);
                }
            }
        }
        ModNetworking.dragonBeam(dragon, end, age);
        if (age == FIRE || age == FIRE + 10) ModNetworking.shotFx(world, end, 0xff3048, .8f, true);
        return true;
    }
}
