package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.forge.event.player.PlayerBlockBreakEvents;
import com.terminaldetector.drmd.physics.GravyPhysics;
import com.terminaldetector.drmd.weapon.core.WeaponCore;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** The server samples the same visible cell throughout a continuous use. The normal
 * assembly transaction transfers ownership and rolls back a failed entity spawn. */
public final class GravityBlockPull {
    private static final int HOLD_TICKS = 20;
    private record Pull(RegistryKey<World> world, BlockPos pos, BlockState state, int epoch, int start,
                        GravyPhysics.Mode mode, float cost) {}
    private static final Map<ServerPlayerEntity, Pull> PENDING = new WeakHashMap<>();

    private GravityBlockPull() {}

    private static BlockPos trace(ServerPlayerEntity player, GravyPhysics.Mode mode) {
        var world = player.getServerWorld();
        var eye = player.getEyePos();
        var aim = WeaponCore.aimDir(player).normalize();
        var end = WorldEditSafety.loadedEnd(world, eye, eye.add(aim.multiply(mode == GravyPhysics.Mode.RAIL ? 24 : 18)));
        if (end.squaredDistanceTo(eye) < 1e-8) return null;
        var hit = world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        return hit.getBlockPos().toImmutable();
    }

    private static boolean permitted(ServerPlayerEntity player, BlockPos pos, BlockState state, GravyPhysics.Mode mode) {
        var world = player.getServerWorld();
        if (!WorldEditSafety.mayChange(world, pos, player) || !player.canModifyAt(world, pos)
                || WorldAccess.of(world).readIfLoaded(pos).orElse(null) != state
                || !StructuralMaterials.eligible(state) || CreateAssembly.protectedComponent(state)
                || !BlockBodyEntity.supports(state) || world.getBlockEntity(pos) != null
                || !(state.isOf(ModWorldBlocks.BLAST_BARREL) || StructuralMaterials.passive(state))) return false;
        return mode.accepts(0, 0, CarvedBlock.materialProfile(state).density());
    }

    public static boolean begin(ServerPlayerEntity player, GravyPhysics.Mode mode, float cost) {
        if (mode == null || mode == GravyPhysics.Mode.SHIFT || !player.getServerWorld().getServer().isOnThread()
                || GravyPhysics.isHolding(player) || player.isUsingItem() || player.isRemoved()
                || !(DescentPlayerData.get(player).getGravyEnergy() >= cost)) return false;
        var pos = trace(player, mode);
        if (pos == null) return false;
        var state = WorldAccess.of(player.getServerWorld()).readIfLoaded(pos).orElse(null);
        if (state == null || !permitted(player, pos, state, mode)) return false;
        PENDING.put(player, new Pull(player.getWorld().getRegistryKey(), pos, state, DescentPlayerData.get(player).portalEpoch(),
                player.getServerWorld().getServer().getTicks(), mode, cost));
        player.sendMessage(Text.translatable("message.drmd.gravity_pull.hold"), true);
        return true;
    }

    public static void cancel(ServerPlayerEntity player) { PENDING.remove(player); }

    public static void tick(ServerPlayerEntity player, ItemStack stack) {
        advance(player, stack, true);
    }

    // The arsenal validates the held mask and exact socket stack before each call.
    public static void tickBank(ServerPlayerEntity player, ItemStack stack) {
        advance(player, stack, false);
    }

    private static void advance(ServerPlayerEntity player, ItemStack stack, boolean vanillaUse) {
        var pull = PENDING.get(player);
        if (pull == null) return; // Keep use active until release. Holding must never auto-throw.
        var world = player.getServerWorld();
        var data = DescentPlayerData.get(player);
        int elapsed = world.getServer().getTicks() - pull.start;
        if (elapsed < 0 || elapsed > HOLD_TICKS + 100 || !player.isAlive() || player.isRemoved()
                || player.getMainHandStack() != stack || !pull.world.equals(world.getRegistryKey())
                || data.portalEpoch() != pull.epoch || GravyPhysics.isHolding(player)
                || !(data.getGravyEnergy() >= pull.cost) || !pull.pos.equals(trace(player, pull.mode))
                || WorldAccess.of(world).readIfLoaded(pull.pos).orElse(null) != pull.state) {
            DescentMod.LOGGER.debug("Gravity pull lost focus at {} after {} ticks", pull.pos, elapsed);
            cancel(player);
            player.stopUsingItem();
            return;
        }
        if (elapsed < HOLD_TICKS) {
            if ((elapsed & 3) == 0) {
                var c = Vec3d.ofCenter(pull.pos);
                world.spawnParticles(ParticleTypes.REVERSE_PORTAL, c.x, c.y, c.z, 6, .45, .45, .45, .03);
            }
            return;
        }
        // An equipped drone bank drives usageTick with its own stack and clears
        // vanilla's active hand. Recheck both the bank identity and the live stack.
        cancel(player);
        if (!permitted(player, pull.pos, pull.state, pull.mode)
                || !PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(world, player, pull.pos, pull.state, null)
                || player.getWorld() != world || !permitted(player, pull.pos, pull.state, pull.mode)
                || (vanillaUse && !player.isUsingItem()) || player.getMainHandStack() != stack || !(data.getGravyEnergy() >= pull.cost)) {
            player.sendMessage(Text.translatable("message.drmd.gravity_pull.denied"), true);
            return;
        }
        BlockBodyEntity body;
        try {
            body = BlockBodyEntity.assembleSelection(world, Map.of(pull.pos, pull.state));
        } catch (IllegalArgumentException | IllegalStateException refused) {
            DescentMod.LOGGER.debug("Gravity block transfer refused at {}", pull.pos, refused);
            player.sendMessage(Text.translatable("message.drmd.gravity_pull.denied"), true);
            return;
        }
        body.setPhysicsGravity(true);
        if (GravyPhysics.tryGrab(player, pull.mode, List.of(body)) != 1) {
            player.sendMessage(Text.translatable("message.drmd.gravity_pull.denied"), true);
            return;
        }
        data.setGravyEnergy(data.getGravyEnergy() - pull.cost);
        player.sendMessage(Text.translatable("message.drmd.gravity_pull.ready"), true);
    }
}
