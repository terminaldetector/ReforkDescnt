package com.terminaldetector.drmd.world.warp;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.GameRules;

/** Called once for the Archon variant by the server death listener. */
public final class ShapeArchonCore {
    private ShapeArchonCore() {}

    public static void drop(IronGolemEntity archon) {
        if (archon.getWorld() instanceof ServerWorld world
                && world.getGameRules().getBoolean(GameRules.DO_MOB_LOOT)
                && archon.getPrimeAdversary() instanceof ServerPlayerEntity) {
            archon.dropStack(new ItemStack(ModWorldBlocks.SHAPE_ARCHON_CORE));
        }
    }
}
