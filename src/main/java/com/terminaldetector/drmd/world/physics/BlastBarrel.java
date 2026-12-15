package com.terminaldetector.drmd.world.physics;

import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.fx.WeaponFx;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.explosion.Explosion;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Destructible energy drum. A chain reaction is queued, never called recursively by terrain edits. */
public final class BlastBarrel extends Block {
    private record Pulse(Vec3d at, UUID owner) {}
    private static final Map<ServerWorld,ArrayDeque<Pulse>> QUEUES = new WeakHashMap<>();
    private static final int MAX_PENDING = 128, PER_TICK = 3;

    public BlastBarrel(Settings settings) { super(settings); }

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(BlastBarrel::tick);
        ServerWorldEvents.UNLOAD.register((server, world) -> QUEUES.remove(world));
    }

    public static void burst(ServerWorld world, Vec3d at, Entity owner) {
        if (!world.getServer().isOnThread() || !Double.isFinite(at.lengthSquared())) return;
        var queue = QUEUES.computeIfAbsent(world, w -> new ArrayDeque<>());
        if (queue.size() < MAX_PENDING) queue.addLast(new Pulse(at, owner == null ? null : owner.getUuid()));
    }

    private static void tick(ServerWorld world) {
        var queue = QUEUES.get(world);
        if (queue == null) return;
        for (int n = Math.min(PER_TICK, queue.size()); n > 0; n--) {
            var pulse = queue.removeFirst();
            var pos = BlockPos.ofFloored(pulse.at());
            if (!WorldEditSafety.neighbourhoodLoaded(world, pos)) continue;
            Entity owner = pulse.owner() == null ? null : world.getEntity(pulse.owner());
            boolean terrain = WorldEditSafety.mayChange(world, pos, owner)
                    && (owner instanceof PlayerEntity || WorldEditSafety.permitsNaturalDebris(world, pos));
            WeaponFx.explode(owner, world, pulse.at(), 23f, 4.5f, DamageClass.EXPLOSIVE, terrain);
        }
        if (queue.isEmpty()) QUEUES.remove(world);
    }

    public boolean strike(ServerWorld world, BlockPos pos, Entity owner) {
        if (!WorldEditSafety.mayChange(world,pos,owner)
                || (!(owner instanceof PlayerEntity) && !WorldEditSafety.permitsNaturalDebris(world,pos))
                || !world.getBlockState(pos).isOf(this) || !world.removeBlock(pos,false)) return false;
        burst(world, Vec3d.ofCenter(pos), owner);
        return true;
    }

    @Override public void onProjectileHit(World world, net.minecraft.block.BlockState state,
                                         BlockHitResult hit, ProjectileEntity projectile) {
        if (world instanceof ServerWorld server) strike(server, hit.getBlockPos(), projectile.getOwner());
    }

    @Override public void onDestroyedByExplosion(World world, BlockPos pos, Explosion explosion) {
        if (world instanceof ServerWorld server) burst(server, Vec3d.ofCenter(pos), explosion.getCausingEntity());
    }
}
