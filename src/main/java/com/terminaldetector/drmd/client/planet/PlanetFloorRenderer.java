package com.terminaldetector.drmd.client.planet;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.world.compat.DistantHorizonsCompat;
import com.terminaldetector.drmd.world.planet.PlanetMap;
import com.terminaldetector.drmd.world.store.SurfaceSection;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/**
 * The internal far-terrain fallback uses {@link HorizonProjection} to preserve source sight lines.
 * For native cubic worlds, measured surfaces fill gaps in the current DH depth pass.
 * Legacy worlds retain the procedural backdrop and its altitude transition.
 */
public final class PlanetFloorRenderer {
    private static final float[] NO_MASK = new float[HorizonOrbitalHandoff.MAX_MASKS];
    private static final float[] NO_SHIFT = new float[HorizonOrbitalPixelSnap.COMPONENTS];
    private static final GroundHorizonCoverage GROUND_COVERAGE = new GroundHorizonCoverage();
	/** In the End there is no shared vertical, so the planet is placed at a chosen depth. */
	private static final double END_VIRTUAL_DROP = 900.0;

	private PlanetFloorRenderer() {}

	public static void register() {
		HorizonShader.register();
        HorizonVertexBuffer.register();
        VoxyCoverage.register();
        DhTerrainCoverage.register();
        com.terminaldetector.drmd.client.cloud.AltitudeCloudRenderer.register();
        WorldRenderEvents.BEFORE_ENTITIES.register(PlanetFloorRenderer::render);
	}

	private static void render(WorldRenderContext ctx) {
		if (!DescentConfig.hybridRender || !DescentConfig.planetFloor) return;
		// Not inside a mirror or portal view. That nested render moves the camera, and this callback
		// fires again within it — so the field was being rebuilt around the reflected eye and then drawn
		// from there, which is exactly the "horizon stuck to the camera" the second live session found.
		// The far world does not belong in a mirror anyway: it is the one thing a mirror cannot show
		// correctly, since the field is built for one eye.
		if (com.terminaldetector.drmd.client.portal.OffscreenWorldView.busy()
				|| com.terminaldetector.drmd.client.sky.SkyContinuum.shaderPackActive()) return;
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.player == null || mc.world == null) return;
		if (!PlanetClientState.INSTANCE.hasSeed()) return;

		boolean endDim = mc.world.getRegistryKey() == World.END;
		boolean overworld = mc.world.getRegistryKey() == World.OVERWORLD;
		if (!endDim && !overworld) return;
		if (VoxyCoverage.covers(mc.world)) return;
		boolean observedOnly = overworld && CubicAvailability.backend(mc.world) != CubicAvailability.Backend.STOCK;
        // Actual DH activity wins over its tick-cached config during a hot toggle.
        boolean dh = overworld && (DhTerrainCoverage.attempted(mc.world)
                || DistantHorizonsCompat.coverage(mc.world) != DistantHorizonsCompat.Coverage.NONE);
        if (dh && !observedOnly && !DescentConfig.planetFloorWithDistantHorizons) return;
		Vec3d cam = ctx.camera().getPos();
		float observedGround = PlanetClientState.INSTANCE.reliefY((int)Math.floor(cam.x), (int)Math.floor(cam.z));
		double altitude = observedGround != SurfaceSection.NO_HEIGHT
				? cam.y - observedGround + PlanetMap.SEA_LEVEL : cam.y;
		float alpha = overworld ? HorizonProjection.groundOpacity(altitude) : 1f;

		long seed = PlanetClientState.INSTANCE.seed();
		// In the column the eye is where it is and the map keeps the world's own heights. In the
		// End nothing ties the two verticals together, so the field is built for an eye hanging a
		// fixed distance above sea level and then hung under the camera wherever it is.
		double eyeY = endDim ? PlanetMap.SEA_LEVEL + END_VIRTUAL_DROP : cam.y;

		double viewBlocks = mc.options.getClampedViewDistance() * 16.0;
		double clip = viewBlocks * 4.0;
        float opacity = overworld ? GROUND_COVERAGE.opacity(mc, cam, seed, alpha, clip, observedOnly) : alpha;
        if (dh && observedOnly) {
            double drop = observedGround != SurfaceSection.NO_HEIGHT ? cam.y - observedGround
                    : cam.y - PlanetMap.SEA_LEVEL;
            opacity *= DhTerrainCoverage.altitudeWeight(drop, DistantHorizonsCompat.cubicVerticalViewDistance(mc.world));
        }
        if (opacity <= 0) return;
        var dhDepth = dh ? DhTerrainCoverage.depth(mc) : null;
        // The optional stock overlay remains a user choice. Native never draws
        // a second unmasked ground over an unrecognised third-party pass.
        if (dh && observedOnly && dhDepth == null && !DhTerrainCoverage.skipped(mc.world)) return;

		// Blend toward the orbit-band share by the same alpha the map itself faded in by, so the
		// reach boost has no seam of its own — it grows in exactly as the map becomes visible.
		double clipUse = HorizonProjection.CLIP_USE
				+ (HorizonProjection.CLIP_USE_ORBIT - HorizonProjection.CLIP_USE) * alpha;
		double reach = clip * clipUse;
		double inner = innerRadius(endDim, viewBlocks, clip, eyeY, seed, cam, observedOnly, observedGround);

		PlanetSurfaceMesh mesh = PlanetClientState.INSTANCE.mesh(cam.x, eyeY, cam.z, inner, reach, observedOnly);
		// Null for the first frames of a world: the field is built on drmd-horizon now, and this asks
		// for it rather than waiting. Drawing nothing for a frame or two is what buys never spending
		// 26ms of one — see PlanetClientState.mesh.
		if (mesh == null || HorizonShader.program() == null) return;
        mesh = HorizonVertexBuffer.select(mesh, PlanetClientState.INSTANCE.session(),
                com.terminaldetector.drmd.client.DescentClientState.lostEarth());
        if (mesh == null || mesh.quads == 0) return;

		// In 1.21 the object stack is local; positionMatrix is the terrain view, including camera rotation.
		Matrix4f mat = new Matrix4f(ctx.positionMatrix());
        float dx = (float)(mesh.originX-cam.x), dy = endDim ? 0f : (float)(mesh.originY-cam.y);
        float dz = (float)(mesh.originZ-cam.z);
        if (!HorizonVertexBuffer.cull(mat, dx, dy, dz, (float)inner, (float)reach)) return;
        float[] orbitalMask = mesh.orbitalKeys.isEmpty() ? NO_MASK : HorizonOrbitalView.sample(mc,mesh,cam);
        // The shader receives source-space parallax and compresses around this frame's eye.
        // Translating already-compressed vertices was not the same projection and made the
        // terrain swing/crawl between rebuilds, especially during fast lateral flight.
        var orbitalShift = mesh.orbitalKeys.isEmpty() ? NO_SHIFT : HorizonOrbitalPixelSnap.shifts(mesh.orbitalKeys,cam.x,cam.y,cam.z,mat,
                RenderSystem.getProjectionMatrix(),mc.getFramebuffer().textureWidth,mc.getFramebuffer().textureHeight,
                (float)inner,(float)reach,com.terminaldetector.drmd.client.presentation.ScenePresentation.inLowResolutionWorld());
        HorizonShader.orbitalMask(HorizonShader.program(),orbitalMask);
        HorizonShader.orbitalPixelShift(HorizonShader.program(),orbitalShift);
        HorizonShader.position(dx, dy, dz, (float)inner, (float)reach);
        HorizonShader.atmosphere(cam.y, mc.world.getSkyAngle(ctx.tickCounter().getTickDelta(false)),
                observedOnly && com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile.applies(mc.world));

		boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST), write = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
		boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE), blend = GL11.glIsEnabled(GL11.GL_BLEND);
		int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
		int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
		var previous = RenderSystem.getShader();
		var color = RenderSystem.getShaderColor().clone();
		try {
			RenderSystem.depthMask(false);
			RenderSystem.enableBlend();
			RenderSystem.defaultBlendFunc();
			RenderSystem.disableCull(); // Skirts and sampled patches are visible from either side.
			RenderSystem.enableDepthTest();
			RenderSystem.setShader(HorizonShader::program);
			RenderSystem.setShaderColor(1f, 1f, 1f, opacity);
			if (!HorizonVertexBuffer.prepare(mesh)) return;
            if (!DhTerrainCoverage.draw(mat, dhDepth)) return;
			com.terminaldetector.drmd.client.cloud.AltitudeCloudRenderer.captureFar(mesh, mat,
						dx, dy, dz, (float) inner, (float) reach, orbitalMask, orbitalShift);
		} finally {
			RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
			RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
			if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
			if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
			if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
			RenderSystem.depthMask(write);
			RenderSystem.setShader(() -> previous);
		}
	}

	/**
	 * Horizontal radius out to which the game is still drawing the real ground.
	 *
	 * <p>Two limits, whichever bites first: chunks are only sent within the view distance, and
	 * nothing is drawn past the far plane at all. From the band the ground is usually past the far
	 * plane already, which gives zero — the map owns the whole view down. From lower, or with a very
	 * long view distance, real terrain reaches further and the map starts outside it.
	 *
	 * <p>Whatever it comes to, the compression is the identity inside it, so the map's first cells
	 * are drawn at their true distance and continue the real ground rather than stepping off it.
	 */
	private static double innerRadius(boolean endDim, double viewBlocks, double clip,
									  double eyeY, long seed, Vec3d cam, boolean observedOnly, float observedGround) {
		if (endDim) return 0.0; // no Overworld ground below the End to collide with
		if (observedOnly && observedGround == SurfaceSection.NO_HEIGHT) return viewBlocks;
		double ground = observedGround != SurfaceSection.NO_HEIGHT ? observedGround
				: Math.max(PlanetMap.SEA_LEVEL, PlanetMap.height(seed, cam.x, cam.z));
		double drop = eyeY - ground;
		double byClip = clip * clip - drop * drop;
		if (byClip <= 0) return 0.0;
		return Math.min(viewBlocks, Math.sqrt(byClip));
	}
}
