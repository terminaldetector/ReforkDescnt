package com.terminaldetector.drmd.world.micro;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.RigidMaterial;
import com.terminaldetector.drmd.hyrender.core.RubblePile;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import java.util.List;
import java.util.function.BooleanSupplier;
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

/** One fractional balance per player and source material. Collapsing or
 * carrying a heap transfers its ownership but does not pay out the balance. */
public final class RubbleRecovery {
    public static final String MOVING_TAG = "drmd.rubble.intact";
    private static final String BALANCES = "drmd_rubble";
    private static final String PERSISTED = "PlayerPersisted";
    private final ServerPlayerEntity player;
    private final BlockState source;
    private final ItemStack tool;
    private final CellSnapshot cut;
    private final BooleanSupplier consume;

    private RubbleRecovery(ServerPlayerEntity player, BlockState source, CellSnapshot cut,
                           BooleanSupplier consume) {
        this.player = player;
        this.source = source;
        this.tool = player.getMainHandStack().copy();
        this.cut = cut;
        this.consume = consume;
    }

    private static boolean eligible(ServerWorld world, ServerPlayerEntity player, BlockState source) {
        if (world.restoringBlockSnapshots || !world.getServer().isOnThread()
                || player.getServerWorld()!=world || player.interactionManager.getGameMode()!=GameMode.SURVIVAL
                || !world.getGameRules().getBoolean(GameRules.DO_TILE_DROPS)) return false;
        var tool = player.getMainHandStack();
        return (tool.isEmpty() || tool.isIn(ItemTags.PICKAXES))
                && (CarvedBlock.materialProfile(source)!=RigidMaterial.METAL || player.canHarvest(source));
    }

    static RubbleRecovery capture(ServerWorld world, BlockPos pos, ServerPlayerEntity player) {
        if (!world.getServer().isOnThread() || !(world.getBlockEntity(pos) instanceof CarvedBlockEntity cell)
                || !cell.rubble() || !eligible(world,player,cell.source())) return null;
        var source = cell.source();
        var cut = cell.geometry();
        return new RubbleRecovery(player,source,cut,() -> cell.claimRemovedRubble(cut,source));
    }

    /** Only the intact, single-cell heap originally transferred from a
     * sleeping pile may pay out. An authored cell of equal shape cannot. */
    public static RubbleRecovery captureMoving(ServerPlayerEntity player, BlockBodyEntity body,
                                                BlockPos local, long revision) {
        var world = player.getServerWorld();
        if (!world.getServer().isOnThread() || body.getWorld()!=world || !body.physicsGravity()
                || body.cells().size()!=1 || body.shapeRevision()!=revision
                || BodySpatialIndex.find(world,body.getUuid()).orElse(null)!=body) return null;
        var cut = body.localCut(local);
        if (cut==null || !RubblePile.canRelocate(cut.mask(),revision,body.getCommandTags().contains(MOVING_TAG)))
            return null;
        var source = body.getLocalBlock(local);
        if (!CarvedBlock.rigidMaterial(source) || !eligible(world,player,source)) return null;
        // A discard from unloading or successful landing keeps the old cell
        // list. Only the actual last-cell edit empties it and advances revision.
        return new RubbleRecovery(player,source,cut,() -> body.isRemoved() && body.cells().isEmpty()
                && body.shapeRevision()==revision+1 && body.removeCommandTag(MOVING_TAG));
    }

    void commit(ServerWorld world, BlockPos pos) {
        for (var stack : redeem(world,pos)) Block.dropStack(world,pos,stack);
    }

    /** The caller owns drop placement and applies the contact velocity for a moving body. */
    public List<ItemStack> redeem(ServerWorld world, BlockPos pos) {
        if (!world.getServer().isOnThread() || player.getServerWorld()!=world || world.restoringBlockSnapshots
                || !world.getGameRules().getBoolean(GameRules.DO_TILE_DROPS) || !consume.getAsBoolean())
            return List.of();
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
        player.sendMessage(Text.translatable("drmd.rubble.recovered",source.getBlock().getName(),left),true);
        return total >= 64 ? Block.getDroppedStacks(source,world,pos,null,player,tool) : List.of();
    }
}
