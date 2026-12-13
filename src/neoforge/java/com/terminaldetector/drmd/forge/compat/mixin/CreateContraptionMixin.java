package com.terminaldetector.drmd.forge.compat.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.contraption.CreateAssembly;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Native Create 6.0.10 has no event for these two operations. No Create types
 * in the signatures so the NeoForge profile can also start without Create. */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.Contraption", remap = false)
abstract class CreateContraptionMixin {
    @Unique private boolean drmd$reportedObstruction;

    // The second call filters neighbours BEFORE Create checks glue. A failed side
    // probe normally leaves the glued block behind. Let Create discover its own
    // attachments so a connected mask reaches the FIRST check and aborts assembly
    // with the native unmovable-block exception. Preserve the forced push check.
    @ModifyExpressionValue(method = "moveBlock", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lcom/simibubi/create/content/contraptions/Contraption;movementAllowed(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z",
            remap = false), remap = false, require = 1, allow = 1)
    private boolean drmd$discoverAttachment(boolean allowed, @Local(index = 14) BlockState neighbour,
                                            @Local(index = 12) Direction side, @Local(index = 2) Direction forced) {
        return allowed || side != forced && CreateAssembly.ownsGeometry(neighbour);
    }

    // Native disassembly does not call BlockMovementChecks. Use its obstructed
    // destination branch, which handles the incoming block under Create's own
    // drop rules. Never remove the carrier, mint an extra drop or orphan a bearing.
    @WrapOperation(method = "addBlocksToWorld", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getDestroySpeed(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)F",
            remap = false), remap = false, require = 1, allow = 1)
    private float drmd$protectDestination(BlockState target, BlockView view, BlockPos pos,
                                          Operation<Float> original) {
        if (!CreateAssembly.ownsGeometry(target)) return original.call(target, view, pos);
        if (!drmd$reportedObstruction && view instanceof ServerWorld world) {
            drmd$reportedObstruction = true;
            DescentMod.LOGGER.warn("Create landing in {} obstructed by HyRender geometry at {}. Create drop rules apply.",
                    world.getRegistryKey().getValue(), pos);
            var message = Text.translatable("message.drmd.mechanism.create_landing", pos.toShortString());
            var centre = Vec3d.ofCenter(pos);
            for (var player : world.getPlayers())
                if (player.squaredDistanceTo(centre) <= 32 * 32) player.sendMessage(message, true);
        }
        return -1;
    }
}
