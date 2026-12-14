package com.terminaldetector.drmd.world.end;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.World;

import java.util.List;

/** Creative summons are reusable. Never trust client-side coordinates for a boss. */
public final class PrimeCallItem extends Item {
    private final boolean dragon;

    public PrimeCallItem(boolean dragon) {
        super(new Settings().maxCount(1));
        this.dragon = dragon;
    }

    @Override public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        var stack = user.getStackInHand(hand);
        if (world.isClient) return TypedActionResult.success(stack);
        if (!(world instanceof ServerWorld server) || !user.isCreative() || !user.isAlive()
                || user.getItemCooldownManager().isCoolingDown(this)) return TypedActionResult.fail(stack);
        var forward = Vec3d.fromPolar(0, user.getYaw());
        var position = user.getPos().add(forward.multiply(dragon ? 20 : 12)).add(0, dragon ? 12 : 5, 0);
        if (world.getDifficulty() == Difficulty.PEACEFUL || !(PrimeBosses.summon(server, position, dragon)
                || dragon && PrimeBosses.summon(server, user.getPos().add(forward.multiply(10)).add(0, 10, 0), true))) {
            user.sendMessage(Text.translatable(world.getDifficulty() == Difficulty.PEACEFUL
                    ? "message.drmd.prime.peaceful" : "message.drmd.prime.blocked"), true);
            return TypedActionResult.fail(stack);
        }
        user.getItemCooldownManager().set(this, 100);
        user.sendMessage(Text.translatable("message.drmd.prime.called",
                Text.translatable(dragon ? "entity.drmd.prime_dragon" : "entity.drmd.prime_wither")), true);
        return TypedActionResult.consume(stack);
    }

    @Override public ActionResult useOnBlock(ItemUsageContext context) {
        var player = context.getPlayer();
        return player == null ? ActionResult.FAIL : use(context.getWorld(), player, context.getHand()).getResult();
    }

    @Override public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> lines, TooltipType type) {
        lines.add(Text.translatable("tooltip.drmd.prime.call"));
        lines.add(Text.translatable(dragon ? "tooltip.drmd.prime.dragon" : "tooltip.drmd.prime.wither"));
    }
}
