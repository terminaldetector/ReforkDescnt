package com.terminaldetector.drmd.forge.resource;

import com.terminaldetector.drmd.forge.loader.ModContainer;
import net.minecraft.resource.DirectoryResourcePack;
import net.minecraft.resource.ResourcePackInfo;
import net.minecraft.resource.ResourcePackPosition;
import net.minecraft.resource.ResourcePackProfile;
import net.minecraft.resource.ResourcePackSource;
import net.minecraft.resource.ResourceType;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/** Collect shared registrations during mod construction, before Forge creates the pack repositories. */
public final class ResourceManagerHelper {
    private static final ResourceManagerHelper SERVER = new ResourceManagerHelper();
    private static final ResourceManagerHelper CLIENT = new ResourceManagerHelper();
    private static final Map<Identifier, DataPack> PACKS = new LinkedHashMap<>();
    private final Map<Identifier, SimpleSynchronousResourceReloadListener> listeners = new LinkedHashMap<>();

    private ResourceManagerHelper() {}

    public static ResourceManagerHelper get(ResourceType type) {
        return switch (type) {
            case SERVER_DATA -> SERVER;
            case CLIENT_RESOURCES -> CLIENT;
        };
    }

    public void registerReloadListener(SimpleSynchronousResourceReloadListener listener) {
        if (listeners.putIfAbsent(listener.getFabricId(), listener) != null) {
            throw new IllegalStateException("Duplicate reload listener " + listener.getFabricId());
        }
    }

    void registerWith(Consumer<SimpleSynchronousResourceReloadListener> registrar) {
        listeners.values().forEach(registrar);
    }

    public static boolean registerBuiltinResourcePack(Identifier id, ModContainer owner, Text title,
                                                      ResourcePackActivationType activation) {
        var root = owner.findResource("resourcepacks", id.getPath());
        if (!Files.isRegularFile(root.resolve("pack.mcmeta")) || !Files.isDirectory(root.resolve("data"))) {
            return false;
        }
        // Minecraft auto-selects previously unseen data packs according to their source. Keep legacy
        // dimension overrides opt-in and respect explicit disabling of the default profile in a save.
        var source = activation == ResourcePackActivationType.DEFAULT_ENABLED
                ? ResourcePackSource.BUILTIN
                : ResourcePackSource.create(ResourcePackSource.BUILTIN::decorate, false);
        var info = new ResourcePackInfo(id.toString(), title, source, Optional.empty());
        return PACKS.putIfAbsent(id, new DataPack(info, new DirectoryResourcePack.DirectoryBackedFactory(root))) == null;
    }

    static void findDataPacks(Consumer<ResourcePackProfile> accept) {
        for (var pack : PACKS.values()) {
            // Create fresh profiles on each scan, so a /reload sees updated pack metadata in development.
            var profile = ResourcePackProfile.create(pack.info, pack.factory, ResourceType.SERVER_DATA,
                    new ResourcePackPosition(false, ResourcePackProfile.InsertionPosition.TOP, false));
            if (profile != null) accept.accept(profile);
        }
    }

    private record DataPack(ResourcePackInfo info, ResourcePackProfile.PackFactory factory) {}
}
