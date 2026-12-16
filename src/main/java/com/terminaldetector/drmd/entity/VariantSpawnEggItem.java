package com.terminaldetector.drmd.entity;

import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.item.Item;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.Direction;
import net.minecraft.world.event.GameEvent;

import java.util.function.Consumer;

/** Configure variants without replacing the default egg for a shared entity type. */
public class VariantSpawnEggItem<T extends MobEntity> extends Item {
    private final EntityType<T> type;
    private final Consumer<T> variant;

    public VariantSpawnEggItem(EntityType<T> type, Consumer<T> variant) {
        super(new Settings());
        this.type = type;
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
        var configure = EntityType.<T>copier(world, stack, player).andThen(variant);
        var mob = type.spawn(world, configure, target, SpawnReason.SPAWN_EGG,
            true, side == Direction.UP && !clicked.equals(target));
        if (mob == null || world.getEntity(mob.getUuid()) != mob) return ActionResult.FAIL;

        stack.decrementUnlessCreative(1, player);
        world.emitGameEvent(player, GameEvent.ENTITY_PLACE, target);
        return ActionResult.CONSUME;
    }
}
