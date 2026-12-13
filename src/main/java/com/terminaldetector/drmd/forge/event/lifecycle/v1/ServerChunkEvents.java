package com.terminaldetector.drmd.forge.event.lifecycle.v1;

import com.terminaldetector.drmd.forge.event.Hook;
import java.util.function.BiConsumer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.chunk.WorldChunk;

public final class ServerChunkEvents {
    private ServerChunkEvents() {}
    public static final Hook<BiConsumer<ServerWorld, WorldChunk>> CHUNK_LOAD = new Hook<>();
}
