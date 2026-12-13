package com.terminaldetector.drmd.forge.loader;

import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.forgespi.language.IModInfo;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Read the installed Forge mods and the paths selected by the active launcher profile. */
public final class PlatformLoader {
    private static final PlatformLoader INSTANCE = new PlatformLoader();

    private PlatformLoader() {}

    public static PlatformLoader getInstance() { return INSTANCE; }

    public Path getConfigDir() { return FMLPaths.CONFIGDIR.get(); }
    public Path getGameDir() { return FMLPaths.GAMEDIR.get(); }
    public boolean isDevelopmentEnvironment() { return !FMLEnvironment.production; }
    public List<IModInfo> getAllMods() { return ModList.get().getMods(); }
    public boolean isModLoaded(String id) { return ModList.get().isLoaded(id); }

    public Optional<ModContainer> getModContainer(String id) {
        return ModList.get().getModContainerById(id).map(mod -> new ModContainer(mod.getModInfo()));
    }
}
