package com.terminaldetector.drmd.weapon.core;

import com.terminaldetector.drmd.physics.PhysicsTarget;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.entity.boss.dragon.EnderDragonPart;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.util.math.Vec3d;

import java.util.Optional;

/** Entity contacts shared by rays, projectiles and their reticle probes. */
public final class CombatContacts {
    private CombatContacts() {}

    public static boolean accepts(Entity candidate, Entity shooter) {
        if (candidate == shooter || !candidate.isAlive() || candidate.isSpectator()) return false;
        // The dragon's parent box covers empty air between the wings. Forge and
        // NeoForge expose its actual hit boxes separately in world queries.
        if (candidate instanceof EnderDragonPart part) return part.owner != shooter && part.owner.isAlive();
        if (candidate instanceof EnderDragonEntity) return false;
        if (candidate instanceof EndCrystalEntity) return !(shooter instanceof EnderDragonEntity);
        return candidate instanceof LivingEntity || candidate instanceof PhysicsTarget;
    }

    /** Preserve the selected part for vanilla damage, but count the dragon only once for pierce. */
    public static int hitId(Entity entity) {
        return entity instanceof EnderDragonPart part ? part.owner.getId() : entity.getId();
    }

    public static Optional<Vec3d> traceBox(Entity entity, Vec3d start, Vec3d end) {
        var box = entity.getBoundingBox().expand(0.3);
        return box.contains(start) ? Optional.of(start) : box.raycast(start, end);
    }
}
