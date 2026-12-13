package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;

/** Projects background geometry to clear depth for the lunar silhouette and legacy sky. */
public final class SkyEnvelopeShader {
    private static ShaderProgram program;

    private SkyEnvelopeShader() {}

    public static void register() {
        Ps1SkyBackground.register();
        LunarCelestialRenderer.register();
        BeltCatalogueRenderer.register();
        CoreShaderRegistrationCallback.EVENT.register(context -> context.register(
                Identifier.of("drmd", "sky_envelope"), VertexFormats.POSITION_COLOR,
                shader -> program = shader));
    }

    public static ShaderProgram program() { return program; }
}
