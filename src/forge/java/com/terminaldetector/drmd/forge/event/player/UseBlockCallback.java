package com.terminaldetector.drmd.forge.event.player;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock;
import net.minecraftforge.eventbus.api.EventPriority;

@FunctionalInterface
public interface UseBlockCallback {
    Registration EVENT = listener -> MinecraftForge.EVENT_BUS.addListener(
            EventPriority.NORMAL, false, RightClickBlock.class, event -> {
                var result = listener.use(event.getEntity(), event.getLevel(), event.getHand(), event.getHitVec());
                if (result != ActionResult.PASS) {
                    event.setCancellationResult(result);
                    event.setCanceled(true);
                }
            });

    ActionResult use(PlayerEntity player, World world, Hand hand, BlockHitResult hit);

    @FunctionalInterface
    interface Registration {
        void register(UseBlockCallback listener);
    }
}
