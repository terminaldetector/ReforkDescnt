package com.terminaldetector.drmd.forge.client.rendering.v1;

import com.terminaldetector.drmd.forge.client.ForgeClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.util.Identifier;
import net.minecraftforge.client.event.RegisterShadersEvent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.function.Consumer;

public enum CoreShaderRegistrationCallback {
    EVENT;

    public void register(Consumer<Registrar> callback) {
        ForgeClient.onModEvent(RegisterShadersEvent.class, event -> callback.accept(new Registrar(event)));
    }

    public record Registrar(RegisterShadersEvent event) {
        public void register(Identifier id, VertexFormat format, Consumer<ShaderProgram> loaded) {
            // The event supplies a fresh resource provider for each reload. Publish only after linking.
            try {
                event.registerShader(new ShaderProgram(event.getResourceProvider(), id, format), loaded);
            } catch (IOException failure) {
                throw new UncheckedIOException("Loading core shader " + id, failure);
            }
        }
    }
}
