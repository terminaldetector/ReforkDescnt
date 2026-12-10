package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.micro.BlockDamage;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.WeakHashMap;

/** Turns a resolved game collision into a bounded edit through the existing HyRender damage path. */
final class OrbitalImpact {
    private static final double MIN_CLOSING_SPEED = 8;
    private static final int EDITS_PER_WORLD_TICK = 8;
    private static final WeakHashMap<ServerWorld, Budget> BUDGETS = new WeakHashMap<>();

    final BlockPos.Mutable candidate = new BlockPos.Mutable();
    private final ServerPlayerEntity actor;
    private Contact contact;

    private record Contact(BlockPos block, Vec3 point, double closingSpeed) {}

    private static final class Budget {
        long tick = Long.MIN_VALUE;
        int edits;
    }

    OrbitalImpact(ServerPlayerEntity actor) {
        this.actor = actor;
    }

    boolean pending() {
        return contact != null;
    }

    void capture(Vec3 point, Vec3 normal, Vec3 pointVelocity) {
        double closingSpeed = -pointVelocity.dot(normal);
        if (Double.isFinite(closingSpeed) && closingSpeed >= MIN_CLOSING_SPEED) {
            contact = new Contact(candidate.toImmutable(), point, closingSpeed);
        }
    }

    void apply(ServerWorld world) {
        if (contact == null || actor.getWorld() != world || !PhysicsProfileState.expanded(world)) return;
        var budget = BUDGETS.computeIfAbsent(world, ignored -> new Budget());
        long tick = world.getTime();
        if (budget.tick != tick) {
            budget.tick = tick;
            budget.edits = 0;
        }
        if (budget.edits >= EDITS_PER_WORLD_TICK) return;
        budget.edits++;
        var hit = contact;
        if (!WorldEditSafety.mayChange(world, hit.block(), actor)) return;
        if (world.getBlockEntity(hit.block()) instanceof CarvedBlockEntity carved && carved.thermalReadOnly()) return;

        var point = hit.point();
        float damage = (float) Math.min(24, hit.closingSpeed() * 1.2);
        BlockDamage.hit(world, hit.block(), new Vec3d(point.x(), point.y(), point.z()), damage);
    }
}
