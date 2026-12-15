package com.terminaldetector.drmd.world.contraption.boarding;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;

/** Keeps vanilla movement baselines current while the server contact motor owns this player. */
public interface BoardingConnection {
    static boolean changedSection(ChunkSectionPos watched, BlockPos feet) {
        return watched.getSectionX() != (feet.getX() >> 4)
                || watched.getSectionY() != (feet.getY() >> 4)
                || watched.getSectionZ() != (feet.getZ() >> 4);
    }

    /** A vehicle crossing a section must not depend on the next input packet
     * from its rider. Never modify the movement baseline for a mounted player. */
    static void watchPosition(ServerPlayerEntity player) {
        if (!player.isRemoved() && BoardingConnection.changedSection(player.getWatchedSection(),player.getBlockPos())) {
            player.getServerWorld().getChunkManager().updatePosition(player);
            if (Boolean.getBoolean("drmd.flightTrace") && player.age%10==0
                    && BoardingConnection.changedSection(player.getWatchedSection(),player.getBlockPos()))
                com.terminaldetector.drmd.DescentMod.LOGGER.warn("FLIGHT_WATCH_MISS player={} age={} pos={} watched={}",
                        player.getId(),player.age,player.getPos(),player.getWatchedSection());
        }
    }

    void drmd$bodyMovementOwned();
    /** Hover supplied by the server thrust integrator. No packet or position authority changes. */
    void drmd$freeFlightStep();
    void drmd$preserveBoardingPlacementOnConfirm(int epoch);
}
