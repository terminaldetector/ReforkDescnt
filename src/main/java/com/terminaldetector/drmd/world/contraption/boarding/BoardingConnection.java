package com.terminaldetector.drmd.world.contraption.boarding;

/** Keeps vanilla movement baselines current while the server contact motor owns this player. */
public interface BoardingConnection {
    void drmd$bodyMovementOwned();
    /** Hover supplied by the server thrust integrator. No packet or position authority changes. */
    void drmd$freeFlightStep();
    void drmd$preserveBoardingPlacementOnConfirm(int epoch);
}
