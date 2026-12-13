package com.terminaldetector.drmd.mixin.forge;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.stream.Stream;

/** OptiFine J1 replaces Direction with a version missing the Forge 52.1.2 addition. */
@Mixin(World.class)
abstract class ForgeNeighborOrderMixin {
    @Unique private static final List<Direction> drmd$missingOrder = drmd$resolveOrder();

    @Unique
    private static List<Direction> drmd$resolveOrder() {
        try {
            Direction.class.getMethod("getUpdateOrder");
            return null;
        } catch (NoSuchMethodException missing) {
            // Match Forge's horizontal plane followed by its vertical plane, once per JVM.
            return Stream.concat(Direction.Type.HORIZONTAL.stream(), Direction.Type.VERTICAL.stream()).toList();
        }
    }

    @WrapOperation(method = "updateComparators", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/math/Direction;getUpdateOrder()Ljava/util/List;"))
    private List<Direction> drmd$orderForComparators(Operation<List<Direction>> original) {
        return drmd$missingOrder == null ? original.call() : drmd$missingOrder;
    }
}
