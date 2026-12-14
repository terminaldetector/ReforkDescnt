package com.terminaldetector.drmd;

import com.terminaldetector.drmd.aerisfixture.AerisPackAdmissionGameTests;
import com.terminaldetector.drmd.aerisfixture.AerisProfileState;
import com.terminaldetector.drmd.legacy.LegacyRetirementGameTests;
import com.terminaldetector.drmd.legacy.LegacyRetirementObservation;
import com.terminaldetector.drmd.stock.SurfaceStockFixtureState;
import com.terminaldetector.drmd.world.compat.NativeDeferredFluidStockGameTests;
import net.minecraftforge.event.RegisterGameTestsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Runs inside the developer-only test build of drmd, never the playable JAR. */
@Mod.EventBusSubscriber(modid = "drmd", bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ForgeGameTests {
    public static final String EMPTY_STRUCTURE = "drmd:empty";
    private ForgeGameTests() {}

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        // These fixtures require mutually exclusive initial pack lists or separate JVMs.
        if (SurfaceStockFixtureState.ENABLED) {
            event.register(SurfaceIngestHeightGameTests.class);
            event.register(NativeDeferredFluidStockGameTests.class);
        } else if (AerisProfileState.ENABLED) {
            event.register(AerisPackAdmissionGameTests.class);
        } else if (LegacyRetirementObservation.ENABLED) {
            event.register(LegacyRetirementGameTests.class);
        } else if (!System.getProperty("drmd.lifecycle.mode", "").isBlank()) {
            RagdollColdProbe.initialize();
            event.register(RagdollSoakGameTests.class);
        } else if (!System.getProperty("drmd.postcold.phase", "").isBlank()) {
            event.register(PostColdSettlementGameTests.class);
        } else {
            if (Boolean.getBoolean("drmd.gametest.supportloss")) {
                registerSupportTests(event);
                return;
            }
            registerDefault(event);
        }
    }

    private static void registerSupportTests(RegisterGameTestsEvent event) {
        event.register(SupportLossGameTests.class);
        event.register(HyRenderGameTests.class);
        event.register(RubbleGameTests.class);
        event.register(WorldChiselGameTests.class);
        event.register(BodyJointReleaseGameTests.class);
        event.register(TripodPhysicsGameTests.class);
        event.register(TripodCargoGameTests.class);
        event.register(UfoBeaconGameTests.class);
        event.register(ScannerOpticsGameTests.class);
        event.register(CitadelWingGameTests.class);
        event.register(com.terminaldetector.drmd.world.orbit.CitadelMountGameTests.class);
        event.register(FragmentRotationGameTests.class);
        event.register(PartGripGameTests.class);
        event.register(CreateWorkpieceGameTests.class);
        event.register(BoardingHandoverGameTests.class);
        event.register(FlyingTripodGameTests.class);
        event.register(SupporterGameTests.class);
        event.register(UnifiedInventoryGameTests.class);
        event.register(DoorGuideGameTests.class);
        event.register(BabelLiftGameTests.class);
        event.register(BabelMissionGameTests.class);
        event.register(SubspaceGateGameTests.class);
        event.register(SubspaceMissionGameTests.class);
    }

    private static void registerDefault(RegisterGameTestsEvent event) {
        event.register(ActorFrameGameTests.class);
        event.register(ArmedContactGameTests.class);
        event.register(BlastStructuralCollapseGameTests.class);
        registerSupportTests(event);
        event.register(BlockBodyGameTests.class);
        event.register(BoardingGameTests.class);
        event.register(BoardingVelocityGameTests.class);
        event.register(BodyAssemblyTransactionGameTests.class);
        event.register(BodyCombatGameTests.class);
        event.register(BodyContactGameTests.class);
        event.register(BodyDoorGameTests.class);
        event.register(BodyFractureGameTests.class);
        event.register(BodyHatchGameTests.class);
        event.register(BodyJointCommandGameTests.class);
        event.register(BodyJointRegistryGameTests.class);
        event.register(BodyJointRuntimeGameTests.class);
        event.register(BodyScaleGameTests.class);
        event.register(BodyVolumeGameTests.class);
        event.register(BodyWorldAccessGameTests.class);
        event.register(BombBayVelocityGameTests.class);
        event.register(ClimberFieldGravityGameTests.class);
        event.register(ClusterLifecycleGameTests.class);
        event.register(CollapseGameTests.class);
        event.register(ConstructionPlacementGameTests.class);
        event.register(ContainerSupplyGameTests.class);
        event.register(CubeLifecycleGameTests.class);
        event.register(CubicSnapshotRetirementGameTests.class);
        event.register(DrillSafetyGameTests.class);
        event.register(com.terminaldetector.drmd.world.engineer.DrillRecoveryGameTests.class);
        event.register(DroneCoverProbeGameTests.class);
        event.register(DroneFireAdmissionGameTests.class);
        event.register(DroneInventoryGameTests.class);
        event.register(DroneLoadoutGameTests.class);
        event.register(DronePlanningInterestGameTests.class);
        event.register(DroneQuietSupportGameTests.class);
        event.register(DroneRangeControlGameTests.class);
        event.register(DroneRouteGameTests.class);
        event.register(DroneSquadGuardGameTests.class);
        event.register(DroneSquadTaskGameTests.class);
        event.register(DroneSwarmGameTests.class);
        event.register(DroneTargetVolumeGameTests.class);
        event.register(DroneTriggerEdgeGameTests.class);
        event.register(DroneWreckKindGameTests.class);
        event.register(DroneWreckPoseGameTests.class);
        event.register(EnclaveHeraldBaselineGameTests.class);
        event.register(EnclaveMissionGameplayGameTests.class);
        event.register(EntityFieldGravityGameTests.class);
        event.register(FlightBodyPlayerGameTests.class);
        event.register(FlightEnemyIdentityGameTests.class);
        event.register(FlightRecoveryGameTests.class);
        event.register(FlyingRosterGravityGameTests.class);
        event.register(FootGravityRecoveryGameTests.class);
        event.register(FragmentBoardingGameTests.class);
        event.register(FusionPortalGameTests.class);
        event.register(GeneratedWorldDestructionGameTests.class);
        event.register(GenericControlCoreGameTests.class);
        event.register(GenericControlFireGameTests.class);
        event.register(GravityGunBehaviorGameTests.class);
        event.register(GravityWeaponGameTests.class);
        event.register(GravityWorldMaterialProofGameTests.class);
        event.register(HeavyOperatorGameTests.class);
        event.register(HullContactGameTests.class);
        event.register(HybridNavigationGameTests.class);
        event.register(HybridTerrainGameTests.class);
        event.register(HybridWaterGameTests.class);
        event.register(ItemResourceGameTests.class);
        event.register(JetMotorGameTests.class);
        event.register(LegacyFeatureAdmissionGameTests.class);
        event.register(LinearMechanismGameTests.class);
        event.register(LivingBodyContactGameTests.class);
        event.register(LooseItemBodyGameTests.class);
        event.register(LowerWorldRecoveryGameTests.class);
        event.register(MechanismGameTests.class);
        event.register(MicroDamageGameTests.class);
        event.register(MountedMechanismGameTests.class);
        event.register(OrbitalImpactGameTests.class);
        event.register(OrientedBodyGameTests.class);
        event.register(PhysicalUfoGameTests.class);
        event.register(PhysicsProfileGameTests.class);
        event.register(PlanetaryZoneContextGameTests.class);
        event.register(PlayerAaMixedBankGameTests.class);
        event.register(PlayerAaOpaqueFractureGameTests.class);
        event.register(PlayerAaOpaqueOwnershipGameTests.class);
        event.register(PlayerMechanismAaBaselineGameTests.class);
        event.register(PlayerMechanismAaGuardGameTests.class);
        event.register(PointDefenseGuardGameTests.class);
        event.register(PointDefenseInterceptionGameTests.class);
        event.register(PortalExitInterestGameTests.class);
        event.register(PortalExitSafetyGameTests.class);
        event.register(PortalPendingTravelGameTests.class);
        event.register(PortalProjectorGameTests.class);
        event.register(ProgrammedClusterGameTests.class);
        event.register(ProjectileVisualGameTests.class);
        event.register(RagdollGameTests.class);
        event.register(RagdollLifecycleGameTests.class);
        event.register(RagdollPortalTransferGameTests.class);
        event.register(RoundedTreeGameTests.class);
        event.register(ShapesInfantryGameTests.class);
        event.register(ShapesRelayGameTests.class);
        event.register(SharedCombatPassageGameTests.class);
        event.register(ShipGravityGameTests.class);
        event.register(SurfaceCombatGameTests.class);
        event.register(TeleportFlyerDataGameTests.class);
        event.register(TeleportFlyerGameTests.class);
        event.register(TeleportFlyerWreckGameTests.class);
        event.register(ThermalDrillGameTests.class);
        event.register(TypedCombatRouteGameTests.class);
        event.register(UfoAiGameTests.class);
        event.register(UfoReactorEscapeGameTests.class);
        event.register(UfoTurretAiGameTests.class);
        event.register(UfoWeaponGameTests.class);
        event.register(WorldAccessBatchGameTests.class);
        event.register(WorldAccessReadGameTests.class);
        event.register(com.terminaldetector.drmd.world.economy.PlasmaConvergenceGameTests.class);
        event.register(com.terminaldetector.drmd.world.economy.SurvivalEconomyGameTests.class);
        event.register(com.terminaldetector.drmd.world.level.ArchonShellGameTests.class);
        event.register(com.terminaldetector.drmd.world.level.OrbitalRuinStoreGameTests.class);
        event.register(com.terminaldetector.drmd.world.orbit.OrbitalBeltGameTests.class);
        event.register(com.terminaldetector.drmd.world.portal.DronePortalGameTests.class);
        event.register(com.terminaldetector.drmd.world.portal.PortalTransferGameTests.class);
        event.register(com.terminaldetector.drmd.world.threat.ReconAdmissionGameTests.class);
        event.register(com.terminaldetector.drmd.world.threat.SiegePlanCodecBaselineGameTests.class);
        event.register(com.terminaldetector.drmd.world.threat.SiegePlanStateGameTests.class);
        event.register(com.terminaldetector.drmd.world.threat.SurvivalThreatGameTests.class);
    }
}
