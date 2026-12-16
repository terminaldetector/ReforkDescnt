package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.forge.registry.ForgeRegistries;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.entity.mob.CubeGuardEntity;
import com.terminaldetector.drmd.world.bombardment.AerialBombEntity;
import com.terminaldetector.drmd.world.mega.DroneSwarmEntity;
import com.terminaldetector.drmd.world.mega.ReactorKeeperEntity;
import com.terminaldetector.drmd.world.mega.SkyUfoEntity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public final class ModEntities {
    public static final EntityType<com.terminaldetector.drmd.entity.mob.SubspaceFormEntity> SUBSPACE_FORM =
        ForgeRegistries.entity(Registries.ENTITY_TYPE,Identifier.of(DescentMod.MOD_ID, "subspace_form"),
            EntityType.Builder.<com.terminaldetector.drmd.entity.mob.SubspaceFormEntity>create(
                com.terminaldetector.drmd.entity.mob.SubspaceFormEntity::new, SpawnGroup.MONSTER)
                .dimensions(1.5f,1.5f).maxTrackingRange(80).trackingTickInterval(2));

    public static final EntityType<SupporterEntity> SUPPORTER = ForgeRegistries.entity(Registries.ENTITY_TYPE,
        Identifier.of(DescentMod.MOD_ID,"supporter"),
        EntityType.Builder.<SupporterEntity>create(SupporterEntity::new,SpawnGroup.MISC)
            .dimensions(.75f,.65f).maxTrackingRange(10).trackingTickInterval(1).disableSaving().disableSummon());

    public static final EntityType<com.terminaldetector.drmd.world.contraption.BlockBodyEntity> BLOCK_BODY = ForgeRegistries.entity(Registries.ENTITY_TYPE, Identifier.of(DescentMod.MOD_ID, "block_body"),
        EntityType.Builder.<com.terminaldetector.drmd.world.contraption.BlockBodyEntity>create(
            com.terminaldetector.drmd.world.contraption.BlockBodyEntity::new, SpawnGroup.MISC)
            .dimensions(1, 1).maxTrackingRange(128).trackingTickInterval(1));

	public static final EntityType<RagdollEntity> RAGDOLL = ForgeRegistries.entity(Registries.ENTITY_TYPE, Identifier.of(DescentMod.MOD_ID, "ragdoll"),
			EntityType.Builder.<RagdollEntity>create(RagdollEntity::new, SpawnGroup.MISC)
					.dimensions(1.4f, 1.0f)
					.maxTrackingRange(128)
					.trackingTickInterval(1));

	public static final EntityType<ProjectileEntity> PROJECTILE = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "projectile"),
			EntityType.Builder.<ProjectileEntity>create(ProjectileEntity::new, SpawnGroup.MISC)
					.dimensions(0.35f, 0.35f)
					.maxTrackingRange(128)
					.trackingTickInterval(1));

	public static final EntityType<DroneEntity> DRONE = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "drone"),
			EntityType.Builder.<DroneEntity>create(DroneEntity::new, SpawnGroup.MONSTER)
					.dimensions(0.9f, 0.9f)
					.maxTrackingRange(96));

    public static final EntityType<OrbEntity> ORB=ForgeRegistries.entity(Registries.ENTITY_TYPE,Identifier.of(DescentMod.MOD_ID,"orb"),
        EntityType.Builder.<OrbEntity>create(OrbEntity::new,SpawnGroup.MONSTER)
            .dimensions(FlightEnemyKind.ORB.diameter,FlightEnemyKind.ORB.diameter).maxTrackingRange(96).trackingTickInterval(1));

    public static final EntityType<RocketDroneEntity> ROCKET=ForgeRegistries.entity(Registries.ENTITY_TYPE,Identifier.of(DescentMod.MOD_ID,"rocket"),
        EntityType.Builder.<RocketDroneEntity>create(RocketDroneEntity::new,SpawnGroup.MONSTER)
            .dimensions(FlightEnemyKind.ROCKET.diameter,FlightEnemyKind.ROCKET.diameter).maxTrackingRange(96).trackingTickInterval(1));

    public static final EntityType<JetEntity> JET=ForgeRegistries.entity(Registries.ENTITY_TYPE,Identifier.of(DescentMod.MOD_ID,"jet"),
        EntityType.Builder.<JetEntity>create(JetEntity::new,SpawnGroup.MONSTER)
            .dimensions(FlightEnemyKind.JET.diameter,FlightEnemyKind.JET.diameter).maxTrackingRange(96).trackingTickInterval(1));

    public static final EntityType<TeleportFlyerEntity> TELEPORT_FLYER=ForgeRegistries.entity(Registries.ENTITY_TYPE,Identifier.of(DescentMod.MOD_ID,"teleport_flyer"),
        EntityType.Builder.<TeleportFlyerEntity>create(TeleportFlyerEntity::new,SpawnGroup.MONSTER)
            .dimensions(FlightEnemyKind.TELEPORT_FLYER.diameter,FlightEnemyKind.TELEPORT_FLYER.diameter).maxTrackingRange(96).trackingTickInterval(1));

	public static final EntityType<AirMineEntity> AIR_MINE = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "air_mine"),
			EntityType.Builder.<AirMineEntity>create(AirMineEntity::new, SpawnGroup.MONSTER)
					.dimensions(0.6f, 0.6f)
					.maxTrackingRange(64));

	public static final EntityType<PyroShipEntity> PYRO_SHIP = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "pyro_ship"),
			EntityType.Builder.<PyroShipEntity>create(PyroShipEntity::new, SpawnGroup.MISC)
					.dimensions(2.2f, 1.2f)
					.maxTrackingRange(96)
					.trackingTickInterval(1));

	public static final EntityType<ReactorDisplayEntity> REACTOR_DISPLAY = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "reactor_display"),
			EntityType.Builder.<ReactorDisplayEntity>create(ReactorDisplayEntity::new, SpawnGroup.MISC)
					.dimensions(1.5f, 1.5f)
					.maxTrackingRange(64));

	public static final EntityType<DroneSwarmEntity> DRONE_SWARM = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "drone_swarm"),
			EntityType.Builder.<DroneSwarmEntity>create(DroneSwarmEntity::new, SpawnGroup.MISC)
					.dimensions(4.0f, 4.0f)
					.maxTrackingRange(256)
					.trackingTickInterval(5));

	public static final EntityType<ReactorKeeperEntity> REACTOR_KEEPER = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "reactor_keeper"),
			EntityType.Builder.<ReactorKeeperEntity>create(ReactorKeeperEntity::new, SpawnGroup.MONSTER)
					.dimensions(4.5f, 4.5f)
					.maxTrackingRange(160)
					.trackingTickInterval(2));

	public static final EntityType<AerialBombEntity> AERIAL_BOMB = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "aerial_bomb"),
			EntityType.Builder.<AerialBombEntity>create(AerialBombEntity::new, SpawnGroup.MISC)
					.dimensions(0.55f, 0.55f)
					.maxTrackingRange(256)
					.trackingTickInterval(1));

	public static final EntityType<com.terminaldetector.drmd.world.end.EndReactorBossEntity> END_REACTOR_BOSS = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "end_reactor_boss"),
			EntityType.Builder.<com.terminaldetector.drmd.world.end.EndReactorBossEntity>create(
							com.terminaldetector.drmd.world.end.EndReactorBossEntity::new, SpawnGroup.MONSTER)
					.dimensions(3.5f, 3.5f)
					.maxTrackingRange(160)
					.trackingTickInterval(2));

	public static final EntityType<SkyUfoEntity> SKY_UFO = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "sky_ufo"),
			// Covers the real hull footprint (SkyUfoHull.MAJOR=11 -> 23 wide, MINOR=4 -> 10 tall) now
			// that the entity itself provides collision while virtual (see SkyUfoEntity.getBoundingBox,
			// which overrides this declarative box with the hull's actual non-symmetric vertical profile
			// — this call still matters for the horizontal extent and for systems that read type-level
			// dimensions directly rather than a live instance's box).
			EntityType.Builder.<SkyUfoEntity>create(SkyUfoEntity::new, SpawnGroup.MISC)
					.dimensions(23.0f, 10.0f)
					.maxTrackingRange(256)
					.trackingTickInterval(2));

	// --- hybrid-cyberpunk ground & sentry roster ---

    /** Shapes keeps the actual Enderman standing silhouette, with ordinary CyberMob damage. */
    public static final EntityType<com.terminaldetector.drmd.entity.mob.ShapesInfantryEntity> SHAPES_INFANTRY = ForgeRegistries.entity(Registries.ENTITY_TYPE,Identifier.of(DescentMod.MOD_ID,"shapes_infantry"),
        EntityType.Builder.<com.terminaldetector.drmd.entity.mob.ShapesInfantryEntity>create(
            com.terminaldetector.drmd.entity.mob.ShapesInfantryEntity::new,SpawnGroup.MONSTER)
            .dimensions(.6f,2.9f).eyeHeight(2.55f).maxTrackingRange(96).trackingTickInterval(2));


	public static final EntityType<com.terminaldetector.drmd.entity.mob.TripodEntity> TRIPOD = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "tripod"),
			EntityType.Builder.<com.terminaldetector.drmd.entity.mob.TripodEntity>create(
							com.terminaldetector.drmd.entity.mob.TripodEntity::new, SpawnGroup.MONSTER)
					.dimensions(4.8f, 10.0f).eyeHeight(8.2f)
					.maxTrackingRange(96));

	public static final EntityType<com.terminaldetector.drmd.entity.mob.ScannerEntity> SCANNER = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "scanner"),
			EntityType.Builder.<com.terminaldetector.drmd.entity.mob.ScannerEntity>create(
							com.terminaldetector.drmd.entity.mob.ScannerEntity::new, SpawnGroup.MONSTER)
					.dimensions(1.0f, 1.0f)
					.maxTrackingRange(96)
					.trackingTickInterval(2));

	public static final EntityType<com.terminaldetector.drmd.entity.mob.SpiderTurretEntity> SPIDER_TURRET = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "spider_turret"),
			EntityType.Builder.<com.terminaldetector.drmd.entity.mob.SpiderTurretEntity>create(
							com.terminaldetector.drmd.entity.mob.SpiderTurretEntity::new, SpawnGroup.MONSTER)
					.dimensions(1.6f, 1.4f)
					.maxTrackingRange(96));

	/** Oblivion Seeker (рыскатель) — dark spherical End-faction pre-boss. */
	public static final EntityType<com.terminaldetector.drmd.entity.mob.OblivionSeekerEntity> OBLIVION_SEEKER = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "oblivion_seeker"),
			EntityType.Builder.<com.terminaldetector.drmd.entity.mob.OblivionSeekerEntity>create(
							com.terminaldetector.drmd.entity.mob.OblivionSeekerEntity::new, SpawnGroup.MONSTER)
					.dimensions(1.35f, 1.35f)
					.maxTrackingRange(128)
					.trackingTickInterval(2));

	public static final EntityType<LaserBarrierCartEntity> LASER_BARRIER_CART = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "laser_barrier_cart"),
			EntityType.Builder.<LaserBarrierCartEntity>create(LaserBarrierCartEntity::new, SpawnGroup.MISC)
					.dimensions(0.98f, 0.7f)
					.maxTrackingRange(80)
					.trackingTickInterval(2));

	public static final EntityType<CubeGuardEntity> CUBE_GUARD = ForgeRegistries.entity(Registries.ENTITY_TYPE,
			Identifier.of(DescentMod.MOD_ID, "cube_guard"),
			EntityType.Builder.<CubeGuardEntity>create(CubeGuardEntity::new, SpawnGroup.MONSTER)
					.dimensions(1.5f, 1.5f).eyeHeight(.75f).maxTrackingRange(10).trackingTickInterval(2));

	private ModEntities() {}

	public static void register() {
		ForgeRegistries.attributes(SUPPORTER,SupporterEntity::attributes);
		ForgeRegistries.attributes(CUBE_GUARD, CubeGuardEntity::attributes);
        ForgeRegistries.attributes(SUBSPACE_FORM,com.terminaldetector.drmd.entity.mob.SubspaceFormEntity::attributes);
        ForgeRegistries.attributes(DRONE, () ->  DroneEntity.createDroneAttributes());
        for(var kind:FlightEnemyKind.values())ForgeRegistries.attributes(kind.entityType(), () -> DroneEntity.createDroneAttributes());
        ForgeRegistries.attributes(SHAPES_INFANTRY, () ->
            com.terminaldetector.drmd.entity.mob.ShapesInfantryEntity.createShapesAttributes());
		ForgeRegistries.attributes(TRIPOD, () ->
				com.terminaldetector.drmd.entity.mob.TripodEntity.createTripodAttributes());
		ForgeRegistries.attributes(SCANNER, () ->
				com.terminaldetector.drmd.entity.mob.ScannerEntity.createScannerAttributes());
		ForgeRegistries.attributes(SPIDER_TURRET, () ->
				com.terminaldetector.drmd.entity.mob.SpiderTurretEntity.createSpiderTurretAttributes());
		ForgeRegistries.attributes(OBLIVION_SEEKER, () ->
				com.terminaldetector.drmd.entity.mob.OblivionSeekerEntity.createSeekerAttributes());
		ForgeRegistries.attributes(AIR_MINE, () ->  AirMineEntity.createAttributes());
		ForgeRegistries.attributes(REACTOR_KEEPER, () ->  ReactorKeeperEntity.createAttributes());
		ForgeRegistries.attributes(END_REACTOR_BOSS, () ->
				com.terminaldetector.drmd.world.end.EndReactorBossEntity.createAttributes());
		DescentMod.LOGGER.info("Registered DRMD entities (ragdoll + End boss + Sky UFO + laser cart)");
	}
}
