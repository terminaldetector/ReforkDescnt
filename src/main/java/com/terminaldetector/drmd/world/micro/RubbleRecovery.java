package com.terminaldetector.drmd.world.micro;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.RigidMaterial;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;

/** One material balance per actual player. A fraction is never a placeable
 * item. A carried heap, drill, explosion or loot-table preview cannot claim it. */
record RubbleRecovery(ServerPlayerEntity player, CarvedBlockEntity owner, CellSnapshot cut,
                      BlockState source, ItemStack tool) {
    private static final String BALANCES = "drmd_rubble";
    private static final String PERSISTED = "PlayerPersisted";

    static RubbleRecovery capture(ServerWorld world, BlockPos pos, ServerPlayerEntity player) {
        if (world.restoringBlockSnapshots || !world.getServer().isOnThread()
                || player.getServerWorld()!=world || player.interactionManager.getGameMode()!=GameMode.SURVIVAL
                || !world.getGameRules().getBoolean(GameRules.DO_TILE_DROPS)
                || !(world.getBlockEntity(pos) instanceof CarvedBlockEntity cell) || !cell.rubble()) return null;
        var tool = player.getMainHandStack();
        if (!tool.isEmpty() && !tool.isIn(ItemTags.PICKAXES)) return null;
        var source = cell.source();
        if (CarvedBlock.materialProfile(source)==RigidMaterial.METAL && !player.canHarvest(source)) return null;
        return new RubbleRecovery(player,cell,cell.geometry(),source,tool.copy());
    }

    void commit(ServerWorld world, BlockPos pos) {
        if (world.restoringBlockSnapshots || !world.getGameRules().getBoolean(GameRules.DO_TILE_DROPS)
                || !owner.claimRemovedRubble(cut,source)) return;
        // Forge copies this compound on player clone. Persist integers only,
        // keyed by the exact source block, never by the generic carved carrier.
        var user = player.getPersistentData();
        var retained = user.getCompound(PERSISTED);
        var balances = retained.getCompound(BALANCES);
        var key = Registries.BLOCK.getId(source.getBlock()).toString();
        int previous = balances.getInt(key);
        int total = (previous>=0 && previous<64 ? previous : 0) + Long.bitCount(cut.mask());
        int left = total % 64;
        if (left == 0) balances.remove(key);
        else balances.putInt(key,left);
        retained.put(BALANCES,balances);
        user.put(PERSISTED,retained);
        // Spend the balance before entering any modded loot or spawn callbacks.
        if (total >= 64) {
            for (var stack : Block.getDroppedStacks(source,world,pos,null,player,tool))
                Block.dropStack(world,pos,stack);
        }
        player.sendMessage(Text.translatable("drmd.rubble.recovered",source.getBlock().getName(),left),true);
    }
}
