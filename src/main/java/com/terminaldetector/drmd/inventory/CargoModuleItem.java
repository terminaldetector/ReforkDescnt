package com.terminaldetector.drmd.inventory;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

import java.util.List;

/** A single permanent cargo expansion. The hold belongs to its pilot, never to the stack. */
public final class CargoModuleItem extends Item {
    private final int targetTier;

    public CargoModuleItem(int targetTier) {
        super(new Settings().maxCount(1));
        if (targetTier != 2 && targetTier != 3) throw new IllegalArgumentException("Invalid cargo tier");
        this.targetTier = targetTier;
    }

    @Override public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        var stack = user.getStackInHand(hand);
        if (world.isClient) return TypedActionResult.success(stack);
        if (!(user instanceof ServerPlayerEntity pilot) || !pilot.isAlive() || pilot.isSpectator()
                || !stack.isOf(this)) return TypedActionResult.fail(stack);

        int current = FlightCargo.tier(pilot);
        if (current >= targetTier) {
            pilot.sendMessage(Text.translatable("message.drmd.cargo_module.installed", current), true);
            return TypedActionResult.fail(stack);
        }
        if (current != targetTier - 1) {
            pilot.sendMessage(Text.translatable("message.drmd.cargo_module.requires", targetTier - 1), true);
            return TypedActionResult.fail(stack);
        }
        if (!FlightCargo.upgrade(pilot, targetTier)) {
            pilot.sendMessage(Text.translatable("message.drmd.cargo_module.failed"), true);
            return TypedActionResult.fail(stack);
        }
        if (!pilot.isCreative()) stack.decrement(1);
        world.playSound(null, pilot.getBlockPos(), SoundEvents.BLOCK_BEACON_ACTIVATE,
                SoundCategory.PLAYERS, .45f, targetTier == 2 ? 1.1f : 1.35f);
        pilot.sendMessage(Text.translatable("message.drmd.cargo_module.upgraded", targetTier, 54 * (targetTier - 1)), true);
        return TypedActionResult.consume(stack);
    }

    @Override public ActionResult useOnBlock(ItemUsageContext context) {
        var player = context.getPlayer();
        return player == null ? ActionResult.FAIL : use(context.getWorld(), player, context.getHand()).getResult();
    }

    @Override public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> lines, TooltipType type) {
        lines.add(Text.translatable("tooltip.drmd.cargo_module.capacity", 54 * (targetTier - 1))
                .formatted(targetTier == 2 ? Formatting.AQUA : Formatting.LIGHT_PURPLE));
        lines.add(Text.translatable("tooltip.drmd.cargo_module.install", targetTier - 1).formatted(Formatting.GRAY));
    }
}
