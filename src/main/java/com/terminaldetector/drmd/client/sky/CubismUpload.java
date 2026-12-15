package com.terminaldetector.drmd.client.sky;

import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.BufferAllocator;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Build private vertex data on one low-priority worker. Only the render thread touches GL. */
final class CubismUpload implements AutoCloseable {
    private static final Executor WORKER = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("drmd-cubism-mesh").daemon().priority(Thread.MIN_PRIORITY).factory());
    private final BufferAllocator memory;
    private BuiltBuffer vertices;

    private CubismUpload(VertexFormat.DrawMode mode, Consumer<BufferBuilder> emit) {
        memory = new BufferAllocator(1 << 20);
        try {
            var builder = new BufferBuilder(memory, mode, VertexFormats.POSITION_COLOR);
            emit.accept(builder);
            vertices = builder.end();
        } catch (RuntimeException | Error failure) {
            memory.close();
            throw failure;
        }
    }

    static CompletableFuture<CubismUpload> prepare(VertexFormat.DrawMode mode, Consumer<BufferBuilder> emit) {
        return CompletableFuture.supplyAsync(() -> new CubismUpload(mode, emit), WORKER);
    }

    // Cancellation alone would discard the reference to native memory on a world change.
    static void discard(CompletableFuture<CubismUpload> work) {
        if (work != null) work.thenAccept(CubismUpload::close);
    }

    void upload(VertexBuffer target) {
        target.bind();
        var data = vertices;
        vertices = null;
        target.upload(data); // VertexBuffer owns and closes the BuiltBuffer even if upload fails.
    }

    @Override public void close() {
        try {
            if (vertices != null) vertices.close();
        } finally {
            memory.close();
        }
    }
}
