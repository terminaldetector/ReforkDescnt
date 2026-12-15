package com.terminaldetector.drmd.client.cloud;

import com.terminaldetector.drmd.client.planet.DhTerrainCoverage;
import com.terminaldetector.drmd.client.planet.PlanetClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.planet.DhAirPerspective;
import com.terminaldetector.drmd.client.render.OffscreenGlState;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import com.terminaldetector.drmd.world.compat.DistantHorizonsCompat;
import com.terminaldetector.drmd.world.level.TechCity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/** Clip weather by native geometry and the verified DH depth of this camera and frame. */
public final class RegionalCloudShader {
    private static ShaderProgram program;

    private RegionalCloudShader() {}

    public static void register() {
        CoreShaderRegistrationCallback.EVENT.register(context -> context.register(
                Identifier.of("drmd", "regional_clouds"), VertexFormats.POSITION_TEXTURE_COLOR,
                shader -> program = shader));
    }

    public static boolean needsEarlyPass(MinecraftClient client) {
        return DistantHorizonsCompat.coverage(client.world) != DistantHorizonsCompat.Coverage.NONE
                && DhTerrainCoverage.depth(client) == null && !DhTerrainCoverage.skipped(client.world);
    }

    public static void draw(VertexBuffer buffer, Vec3d anchor, Vec3d eye, int earthCentre,
                            Matrix4f matrix, Matrix4f projection, double glow, boolean sky) {
        var client = MinecraftClient.getInstance();
        if (program == null) return;
        boolean dh = !sky && DistantHorizonsCompat.coverage(client.world) != DistantHorizonsCompat.Coverage.NONE;
        var depth = dh ? DhTerrainCoverage.depth(client) : null;
        if (dh && depth == null && !DhTerrainCoverage.skipped(client.world)) return;
        var target = program.getUniform("DhTarget");
        var city = program.getUniform("City");
        var coast = program.getUniform("Coast");
        var offset = program.getUniform("EyeOffset");
        var anchorUp = program.getUniform("PlanetAnchor");
        if (target == null || city == null || coast == null || offset == null || anchorUp == null
                || program.getUniform("CloudDepth") == null) return;
        DhAirPerspective.setCloudDepth(program, depth != null);
        offset.set((float)(eye.x-anchor.x), (float)(eye.y-anchor.y), (float)(eye.z-anchor.z));
        anchorUp.set((float)anchor.x, (float)(anchor.y-earthCentre), (float)anchor.z);
        city.set((float)(anchor.x - TechCity.CENTER_X), (float)(anchor.y - TechCity.DECK_Y),
                (float)(anchor.z - TechCity.CENTER_Z), (float)glow);
        var station = PlanetClientState.INSTANCE.coastStation();
        if (!DescentConfig.cubismFarView || sky) coast.set(0f,0f,0f,-1f);
        else if (station == null) coast.set(0f,0f,0f,0f);
        else coast.set((float)(anchor.x - station.getX() - .5), (float)(anchor.y - station.getY() - .5),
                (float)(anchor.z - station.getZ() - .5), 1f);
        buffer.bind();
        if (depth == null) {
            target.set(0f, 0f, -1f);
            buffer.draw(matrix, projection, program);
            return;
        }
        var main = client.getFramebuffer();
        try (var state = new OffscreenGlState()) {
            if (main.fbo != state.drawFramebuffer() || !state.coversTarget(main.textureWidth, main.textureHeight)) return;
            state.plainSampler(0);
            target.set((float)main.textureWidth, (float)main.textureHeight, depth.farDepth());
            program.addSampler("DhTerrainDepth", depth.texture());
            buffer.draw(matrix, projection, program);
        } finally {
            program.addSampler("DhTerrainDepth", -1);
            target.set(0f, 0f, -1f);
        }
    }
}
