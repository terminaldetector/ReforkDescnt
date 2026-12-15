package com.terminaldetector.drmd.world.warp;

import com.terminaldetector.drmd.world.build.AdaptivePlacement;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.contraption.boarding.BoardingSystem;
import com.terminaldetector.drmd.world.gravity.FootGravitySystem;
import com.terminaldetector.drmd.world.gravity.GravityMount;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.List;

public final class CombatWarpModuleItem extends Item {
    private static final int COOLDOWN = 80;

    public CombatWarpModuleItem(Settings settings) {
        super(settings.maxCount(1));
    }

    @Override public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        var stack = user.getStackInHand(hand);
        if (!user.isAlive() || user.isSpectator() || user.getItemCooldownManager().isCoolingDown(this)) {
            return TypedActionResult.fail(stack);
        }
        if (world.isClient) return TypedActionResult.success(stack);
        if (!(user instanceof ServerPlayerEntity player) || !(world instanceof ServerWorld server)
                || !server.getServer().isOnThread()) return TypedActionResult.fail(stack);
        if (player.hasVehicle() || player.hasPassengers() || player.isSleeping() || BoardingSystem.drives(player)) {
            player.sendMessage(Text.translatable("message.drmd.warp.dismount"), true);
            return TypedActionResult.fail(stack);
        }
        var up = FootGravitySystem.isActive(player) ? FootGravitySystem.getUp(player) : new Vec3d(0, 1, 0);
        var offset = WarpPath.offset(player.getBoundingBox(), AdaptivePlacement.aim(player),
                player.isOnGround() ? up : null, box -> clear(server, player, box));
        if (offset.lengthSquared() < .99) {
            player.sendMessage(Text.translatable("message.drmd.warp.blocked"), true);
            return TypedActionResult.fail(stack);
        }

        var origin = player.getBoundingBox().getCenter();
        var exit = player.getPos().add(offset);
        player.requestTeleport(exit.x, exit.y, exit.z);
        player.setVelocity(Vec3d.ZERO);
        player.velocityModified = true;
        player.fallDistance = 0;
        player.getItemCooldownManager().set(this, COOLDOWN);
        flash(server, origin, .82f);
        flash(server, origin.add(offset), 1.24f);
        return TypedActionResult.consume(stack);
    }

    private static boolean clear(ServerWorld world, ServerPlayerEntity player, Box box) {
        return box.minY >= world.getBottomY() && box.maxY <= world.getTopY()
                && box.minX >= world.getWorldBorder().getBoundWest() && box.maxX <= world.getWorldBorder().getBoundEast()
                && box.minZ >= world.getWorldBorder().getBoundNorth() && box.maxZ <= world.getWorldBorder().getBoundSouth()
                && GravityMount.loadedSpace(world, box) && world.isSpaceEmpty(player, box)
                && !world.containsFluid(box) && BodySpatialIndex.query(world, box).isEmpty()
                && world.getOtherEntities(player, box, e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator()).isEmpty();
    }

    private static void flash(ServerWorld world, Vec3d p, float pitch) {
        world.spawnParticles(ParticleTypes.REVERSE_PORTAL, p.x, p.y, p.z, 16, .24, .38, .24, .06);
        world.playSound(null, p.x, p.y, p.z, SoundEvents.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, .65f, pitch);
    }

    @Override public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> lines, TooltipType type) {
        super.appendTooltip(stack, context, lines, type);
        lines.add(Text.translatable("tooltip.drmd.warp.use", WarpPath.RANGE));
        lines.add(Text.translatable("tooltip.drmd.warp.cooldown", COOLDOWN / 20));
    }
}
