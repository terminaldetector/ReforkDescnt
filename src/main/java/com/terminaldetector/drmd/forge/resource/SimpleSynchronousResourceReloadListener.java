package com.terminaldetector.drmd.forge.resource;

import net.minecraft.resource.SynchronousResourceReloader;
import net.minecraft.util.Identifier;

public interface SimpleSynchronousResourceReloadListener extends SynchronousResourceReloader {
    Identifier getReloadId();

    @Override
    default String getName() { return getReloadId().toString(); }
}
