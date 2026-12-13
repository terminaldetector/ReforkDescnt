package com.terminaldetector.drmd.forge.loader;

import net.minecraftforge.forgespi.language.IModInfo;

import java.nio.file.Path;

/** Resolve resources through the owning mod file, including Forge's mounted JAR filesystem. */
public record ModContainer(IModInfo info) {
    public String version() { return info.getVersion().toString(); }

    public Path findResource(String... path) {
        return info.getOwningFile().getFile().findResource(path);
    }
}
