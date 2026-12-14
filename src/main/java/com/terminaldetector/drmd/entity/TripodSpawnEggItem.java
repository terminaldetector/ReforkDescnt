package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.item.Item;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.Direction;
import net.minecraft.world.event.GameEvent;

/** Variant eggs share one entity type. Leave vanilla's type-to-egg lookup pointing at the light egg. */
public final class TripodSpawnEggItem extends Item {
    private final TripodClass variant;

    public TripodSpawnEggItem(TripodClass variant) {
        super(new Settings());
        this.variant = variant;
    }

    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        if (!(context.getWorld() instanceof ServerWorld world)) return ActionResult.SUCCESS;
        var clicked = context.getBlockPos();
        var side = context.getSide();
        var target = world.getBlockState(clicked).getCollisionShape(world, clicked).isEmpty()
            ? clicked : clicked.offset(side);
        if (world.isOutOfHeightLimit(target) || !world.getWorldBorder().contains(target)) return ActionResult.FAIL;

        var player = context.getPlayer();
        var stack = context.getStack();
        // Apply after any item data and before the server publishes the mob to tracking clients.
        var configure = EntityType.<TripodEntity>copier(world, stack, player)
            .andThen(mob -> mob.setTripodClass(variant));
        var mob = ModEntities.TRIPOD.spawn(world, configure, target, SpawnReason.SPAWN_EGG,
            true, side == Direction.UP && !clicked.equals(target));
        if (mob == null || world.getEntity(mob.getUuid()) != mob) return ActionResult.FAIL;

        stack.decrementUnlessCreative(1, player);
        world.emitGameEvent(player, GameEvent.ENTITY_PLACE, target);
        return ActionResult.CONSUME;
    }
}
