package com.terminaldetector.drmd.world;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.level.ContinuumTerrain;
import com.terminaldetector.drmd.world.level.EngineeredTerrain;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.level.LunarTerrain;
import com.terminaldetector.drmd.world.psychedelic.InfinityPsychedelicTerrain;
import com.terminaldetector.drmd.forge.resource.ResourceManagerHelper;
import com.terminaldetector.drmd.forge.resource.ResourcePackActivationType;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import com.terminaldetector.drmd.forge.loader.ModContainer;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/**
 * Registers the opt-in legacy tall column and the native-cubic lunar world data packs.
 * Existing saves keep their configured packs and dimension type.
 */
public final class DrmdBuiltinPacks {
	private DrmdBuiltinPacks() {}

	public static void register() {
		ModContainer mod = PlatformLoader.getInstance().getModContainer(DescentMod.MOD_ID)
				.orElseThrow(() -> new IllegalStateException(DescentMod.MOD_ID + " has no ModContainer at init"));
		registerProfilePack(mod, "world_profiles");
		ResourcePackActivationType activation = ResourcePackActivationType.NORMAL;
		boolean registered = ResourceManagerHelper.registerBuiltinResourcePack(
				Identifier.of(DescentMod.MOD_ID, "advanced_column"), mod,
				Text.translatable("pack.drmd.advanced_column"), activation);
		if (registered) {
			DescentMod.LOGGER.info("Advanced-column pack registered, default activation={}", activation);
		} else {
			DescentMod.LOGGER.warn("Could not register the advanced_column built-in pack — "
					+ "resourcepacks/advanced_column may be missing from the jar.");
		}
		if (PlatformLoader.getInstance().isModLoaded("bettercubicchunks")) {
			ContinuumTerrain.register();
			EngineeredTerrain.register();
			InfinityPsychedelicTerrain.register();
			registerProfilePack(mod, "ungravity_continuum");
			boolean huge = ContinuumAltitudeProfile.canAddressCubicMoon();
            if (huge) registerProfilePack(mod, "ungravity_cubic_moon");
            registerProfilePack(mod, huge ? "engineered_huge" : "engineered_tall");
			registerProfilePack(mod, "infinity_psychedelic");
			LunarTerrain.register();
			if (!ResourceManagerHelper.registerBuiltinResourcePack(
					Identifier.of(DescentMod.MOD_ID, "lunar_column"), mod,
					Text.translatable("pack.drmd.lunar_column"), ResourcePackActivationType.NORMAL)) {
				DescentMod.LOGGER.warn("Could not register the lunar_column built-in pack.");
			}
		}
	}

	private static void registerProfilePack(ModContainer mod, String name) {
		if (!ResourceManagerHelper.registerBuiltinResourcePack(Identifier.of(DescentMod.MOD_ID, name), mod,
				Text.translatable("pack.drmd." + name), ResourcePackActivationType.DEFAULT_ENABLED)) {
			DescentMod.LOGGER.warn("Could not register the {} built-in pack.", name);
		}
	}
}
