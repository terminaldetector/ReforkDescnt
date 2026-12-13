package com.terminaldetector.drmd.forge.compat;

import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.api.contraption.BlockMovementChecks.CheckResult;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.engineer.DrillRigBlock;
import com.terminaldetector.drmd.world.engineer.TunnelDrillRigBlock;
import net.minecraft.block.BlockState;

/** Only link Create classes after the loader reports Create and registries are populated. */
public final class CreateIntegration {
    private CreateIntegration() {}

    public static void install() {
        BlockMovementChecks.registerMovementAllowedCheck((state, world, pos) -> movement(state));
        DescentMod.LOGGER.info("Ungravity registered Create contraption movement rules");
    }

    // Keep active scheduled work and spatial links at their source coordinates.
    // PASS leaves the final decision to Create and other addons, including for idle rigs.
    static CheckResult movement(BlockState state) {
        if (state.isOf(ModWorldBlocks.DRILL_RIG) && state.get(DrillRigBlock.ACTIVE)
                || state.isOf(ModWorldBlocks.TUNNEL_DRILL_RIG) && state.get(TunnelDrillRigBlock.ACTIVE)
                || state.isOf(ModWorldBlocks.PORTAL_PANEL) || state.isOf(ModWorldBlocks.CHARGED_MIRROR)
                || state.isOf(ModWorldBlocks.GRAVITY_GENERATOR) || state.isOf(ModWorldBlocks.CARVED))
            return CheckResult.FAIL;
        return CheckResult.PASS;
    }
}
