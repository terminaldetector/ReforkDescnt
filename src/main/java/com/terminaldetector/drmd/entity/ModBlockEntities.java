package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.forge.registry.ForgeRegistries;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.subspace.SubspaceCache;
import com.terminaldetector.drmd.world.gravity.GravityGeneratorBlockEntity;
import com.terminaldetector.drmd.world.locator.LocatorCoreBlockEntity;
import com.terminaldetector.drmd.world.soil.SixDSoilBlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public final class ModBlockEntities {
	public static BlockEntityType<SixDSoilBlockEntity> SIX_D_SOIL;
	public static BlockEntityType<GravityGeneratorBlockEntity> GRAVITY_GENERATOR;
	public static BlockEntityType<LocatorCoreBlockEntity> LOCATOR_CORE;
	public static BlockEntityType<com.terminaldetector.drmd.world.micro.CarvedBlockEntity> CARVED;
	public static BlockEntityType<com.terminaldetector.drmd.world.portal.mirror.MirrorBlockEntity> MIRROR;
	public static BlockEntityType<com.terminaldetector.drmd.world.portal.mirror.ChargedMirrorBlockEntity> CHARGED_MIRROR;
	public static BlockEntityType<com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlockEntity> PORTAL_PANEL;

	public static BlockEntityType<SubspaceCache.Storage> SUBSPACE_CACHE;
	public static BlockEntityType<com.terminaldetector.drmd.world.portal.mirror.PortalRouterBlock.Router> PORTAL_ROUTER;

	private ModBlockEntities() {}

	public static void register() {
		PORTAL_ROUTER = ForgeRegistries.register(Registries.BLOCK_ENTITY_TYPE,
				Identifier.of(DescentMod.MOD_ID, "portal_router"),
				BlockEntityType.Builder.create(com.terminaldetector.drmd.world.portal.mirror.PortalRouterBlock.Router::new,
						ModWorldBlocks.PORTAL_ROUTER).build(null));
        SUBSPACE_CACHE=ForgeRegistries.register(Registries.BLOCK_ENTITY_TYPE,
                Identifier.of(DescentMod.MOD_ID,"subspace_cache"),
                BlockEntityType.Builder.create(SubspaceCache.Storage::new,ModBlocks.SUBSPACE_CACHE).build(null));
		SIX_D_SOIL = ForgeRegistries.register(Registries.BLOCK_ENTITY_TYPE,
				Identifier.of(DescentMod.MOD_ID, "six_d_soil"),
				BlockEntityType.Builder.create(SixDSoilBlockEntity::new, ModWorldBlocks.SIX_D_SOIL).build(null));
		GRAVITY_GENERATOR = ForgeRegistries.register(Registries.BLOCK_ENTITY_TYPE,
				Identifier.of(DescentMod.MOD_ID, "gravity_generator"),
				BlockEntityType.Builder.create(GravityGeneratorBlockEntity::new, ModWorldBlocks.GRAVITY_GENERATOR).build(null));
		LOCATOR_CORE = ForgeRegistries.register(Registries.BLOCK_ENTITY_TYPE,
				Identifier.of(DescentMod.MOD_ID, "locator_core"),
				BlockEntityType.Builder.create(LocatorCoreBlockEntity::new, ModWorldBlocks.LOCATOR_CORE).build(null));
		CARVED = ForgeRegistries.register(Registries.BLOCK_ENTITY_TYPE,
				Identifier.of(DescentMod.MOD_ID, "carved"),
				BlockEntityType.Builder.create(
						com.terminaldetector.drmd.world.micro.CarvedBlockEntity::new,
						ModWorldBlocks.CARVED).build(null));
		MIRROR = ForgeRegistries.register(Registries.BLOCK_ENTITY_TYPE,
				Identifier.of(DescentMod.MOD_ID, "mirror"),
				BlockEntityType.Builder.create(
						com.terminaldetector.drmd.world.portal.mirror.MirrorBlockEntity::new,
						ModWorldBlocks.MIRROR, ModWorldBlocks.MIRROR_PANEL, ModWorldBlocks.MIRROR_CUBE,
						ModWorldBlocks.MIRROR_PRISM, ModWorldBlocks.MIRROR_AXIS).build(null));
		CHARGED_MIRROR = ForgeRegistries.register(Registries.BLOCK_ENTITY_TYPE,
				Identifier.of(DescentMod.MOD_ID, "charged_mirror"),
				BlockEntityType.Builder.create(
						com.terminaldetector.drmd.world.portal.mirror.ChargedMirrorBlockEntity::new,
						ModWorldBlocks.CHARGED_MIRROR).build(null));
		PORTAL_PANEL = ForgeRegistries.register(Registries.BLOCK_ENTITY_TYPE,
				Identifier.of(DescentMod.MOD_ID, "portal_panel"),
				BlockEntityType.Builder.create(
						com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlockEntity::new,
						ModWorldBlocks.PORTAL_PANEL, ModWorldBlocks.PORTAL_TILE).build(null));
		DescentMod.LOGGER.info("Registered DRMD block entities");
	}
}
