package com.terminaldetector.drmd.world.portal.mirror;

import com.terminaldetector.drmd.diag.DiagTrace;
import com.terminaldetector.drmd.world.portal.gun.PortalProjector;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

import java.util.Locale;

/** Fires a neutral panel for the existing Fusion linking mechanic. */
public class PortalGunItem extends Item {
	public PortalGunItem(Settings settings) {
		super(settings);
	}

	@Override
	public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
		ItemStack stack = user.getStackInHand(hand);
		if (world.isClient) return TypedActionResult.success(stack);
		if (!(user instanceof ServerPlayerEntity player)) return TypedActionResult.fail(stack);
		var placement = PortalProjector.fireLegacy(player, player.getRotationVec(1f));
		if (placement.result() != PortalProjector.Result.PLACED) {
			player.sendMessage(Text.translatable("message.drmd.projector." + placement.result().name().toLowerCase(Locale.ROOT)), true);
			return TypedActionResult.fail(stack);
		}
		DiagTrace.record("portal", "portal gun placed a panel at " + placement.anchor());
		player.getServerWorld().playSound(null, placement.anchor(), SoundEvents.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.PLAYERS, 0.9f, 1.2f);
		return TypedActionResult.success(stack);
	}
}
