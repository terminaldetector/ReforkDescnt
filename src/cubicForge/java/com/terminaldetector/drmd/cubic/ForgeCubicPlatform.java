package com.terminaldetector.drmd.cubic;

import dev.fallingcloud.bettercubicchunks.platform.IPlatformHelper;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.file.Path;

/**
 * Better Cubic Chunks can request this service during mixin selection and BlockPos bootstrap,
 * before constructors run. Only consult loader metadata here. No game or mod singletons.
 */
public final class ForgeCubicPlatform implements IPlatformHelper {
    public ForgeCubicPlatform() {}

    @Override
    public String getPlatformName() {
        return "Forge";
    }

    @Override
    public boolean isModLoaded(String id) {
        var loading = FMLLoader.getLoadingModList();
        return loading != null && loading.getModFileById(id) != null;
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return !FMLLoader.isProduction();
    }

    @Override
    public Path getConfigDirectory() {
        return FMLPaths.CONFIGDIR.get();
    }

    @Override
    public boolean isClient() {
        return FMLLoader.getDist() == Dist.CLIENT;
    }
}
