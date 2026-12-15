package com.terminaldetector.drmd.world.contraption.mech;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;
import java.util.List;

public final class MechHangarItem extends Item {
    private static Runnable open = () -> {};
    public MechHangarItem(Settings settings) { super(settings); }
    public static void installClient(Runnable callback) { open = callback; }

    @Override public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        var stack = user.getStackInHand(hand);
        if (hand!=Hand.MAIN_HAND || !user.getAbilities().creativeMode) {
            if (!world.isClient) user.sendMessage(Text.translatable("message.drmd.mech.access"),true);
            return TypedActionResult.fail(stack);
        }
        if (world.isClient) open.run();
        return TypedActionResult.success(stack);
    }
    @Override public ActionResult useOnBlock(ItemUsageContext context) {
        var player = context.getPlayer();
        return player==null ? ActionResult.FAIL : use(context.getWorld(),player,context.getHand()).getResult();
    }
    @Override public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable("tooltip.drmd.mech_hangar"));
    }
}
