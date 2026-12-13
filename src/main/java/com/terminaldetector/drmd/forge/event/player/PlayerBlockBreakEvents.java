package com.terminaldetector.drmd.forge.event.player;

import com.terminaldetector.drmd.forge.event.Hook;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Cancelable;

public final class PlayerBlockBreakEvents {
    private PlayerBlockBreakEvents() {}
    public static final Hook<After> AFTER = new Hook<>();
    public static final PermissionCheck BEFORE = new PermissionCheck();

    @FunctionalInterface
    public interface After {
        void afterBlockBreak(World world, PlayerEntity player, BlockPos pos, BlockState state, BlockEntity entity);
    }

    public static final class PermissionCheck {
        public PermissionCheck invoker() { return this; }

        public boolean beforeBlockBreak(World world, PlayerEntity player, BlockPos pos, BlockState state, BlockEntity entity) {
            return !MinecraftForge.EVENT_BUS.post(new PermissionProbe(world, pos, state, player));
        }
    }

    /** Construction probes claim protection before removing plants. Never award mission credit for a probe. */
    @Cancelable
    public static final class PermissionProbe extends BlockEvent.BreakEvent {
        private PermissionProbe(World world, BlockPos pos, BlockState state, PlayerEntity player) {
            super(world, pos, state, player);
        }
    }
}
