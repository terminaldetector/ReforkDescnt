package com.terminaldetector.drmd.client.portal;

import com.terminaldetector.drmd.client.compat.OptiFineBridge;
import com.terminaldetector.drmd.client.render.SubspacePrism;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.sky.SkyContinuum;
import com.terminaldetector.drmd.diag.DiagProblems;
import com.terminaldetector.drmd.diag.DiagTrace;
import com.terminaldetector.drmd.mixin.client.CameraAccessor;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import com.terminaldetector.drmd.client.flight.GuidedMissileClient;
import org.joml.Vector3f;

/** Shared native offscreen world view. Reflect or transform the camera, clip at the source/destination plane,
 * then composite depth-tested apertures with screen-space texture sampling. One target, no recursion. */
public final class OffscreenWorldView {
	private OffscreenWorldView() {}

	private static int depth = 0;

	private static Matrix4f frameProjection;
	private static Matrix4f framePosition;

	/** Keep diagnostic access to the primary camera even while a secondary view is drawn. */
	public static void register() {
        com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc->{
            if(mc.world!=lastWorld || !DescentConfig.mirrorReflection && !DescentConfig.portalSeeThrough) {
                if(!busy()) {
                    MirrorFramebuffer.release();
                    if (mc.world != lastWorld) PortalShaderBridge.release(); else PortalShaderBridge.releaseSurface();
                    frameProjection=null;framePosition=null;lastWorld=mc.world;
                    failedView=false;
                }
            }
        });
		WorldRenderEvents.START.register(context -> {
			if (busy()) return;
			frameProjection = new Matrix4f(context.projectionMatrix());
			framePosition = new Matrix4f(context.positionMatrix());
		});
	}

    private static net.minecraft.client.world.ClientWorld lastWorld;
    private static boolean packView;
    private static boolean failedView;

	/** The frame's projection, or null before the first world render of a session. */
	public static Matrix4f frameProjection() {
		return frameProjection;
	}

	/** The frame's position matrix — the camera rotation the world is being drawn with. */
	public static Matrix4f framePosition() {
		return framePosition;
	}

	/** How many of these views are on the stack — 0 outside one. */
	public static int depth() {
		return depth;
	}

	/** True while a view is being rendered, so callers can decline to start another. */
	public static boolean busy() {
		return depth > 0;
	}

    public record Frame(WorldRenderer renderer, RenderTickCounter tickCounter, Camera camera, GameRenderer gameRenderer,
                 LightmapTextureManager lightmap, Matrix4f position, Matrix4f projection, int sceneDepth) {}

    // Borrow the world depth texture only until GameRenderer returns in the same frame.
    // OptiFine composites into the main framebuffer and clears its depth in the meantime.
    private static Frame deferred;
    private static Vec3d destinationPlane;
    public static Vec3d destinationPlane() { return destinationPlane; }

    public static void frameStarted() { deferred = null; }

    private static int worldDepth() {
        int fbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        if (fbo == 0 || fbo == MinecraftClient.getInstance().getFramebuffer().fbo) return 0;
        if (GL30.glGetFramebufferAttachmentParameteri(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) != GL11.GL_TEXTURE) return 0;
        return GL30.glGetFramebufferAttachmentParameteri(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
    }

    public static void finishShaderFrame() {
        var frame = deferred;
        if (frame == null || busy()) return;
        deferred = null;
        if (OptiFineBridge.mode() != OptiFineBridge.Mode.SHADERS || OptiFineBridge.shadowPass()) return;
        var mc = MinecraftClient.getInstance();
        if (mc.world == null || frame.renderer() != mc.worldRenderer || !GL11.glIsTexture(frame.sceneDepth())
                || frame.sceneDepth() == mc.getFramebuffer().getDepthAttachment()) return;
        SubspacePrism.afterShaders(frame);
        if (!failedView && (PortalSeeThroughRenderer.scannedCount()!=0 || MirrorReflectionRenderer.scannedCount()!=0))
            drawViews(frame, true, true);
    }

    /** A secondary view must start after the primary WorldRenderer has returned.
     * Iris clears its pipeline at the end of each call, even with no shader pack. */
    public static void renderCompletedFrame(WorldRenderer renderer, RenderTickCounter tickCounter, Camera camera,
                                            GameRenderer gameRenderer, LightmapTextureManager lightmap,
                                            Matrix4f position, Matrix4f projection) {
        if (busy() || gameRenderer.isRenderingPanorama() || OptiFineBridge.shadowPass()) return;
        var mode = OptiFineBridge.mode();
        if (mode == OptiFineBridge.Mode.UNKNOWN) return;
        boolean surfaces = !failedView && (DescentConfig.portalSeeThrough || DescentConfig.mirrorReflection)
                && (PortalSeeThroughRenderer.scannedCount() != 0 || MirrorReflectionRenderer.scannedCount() != 0);
        boolean shaders = mode == OptiFineBridge.Mode.SHADERS;
        if (!surfaces && (shaders ? SubspacePrism.origin()==null : !GuidedMissileClient.wantsVideo())) return;
        int sceneDepth = shaders ? worldDepth() : 0;
        if (shaders && sceneDepth == 0) return;
        var frame = new Frame(renderer, tickCounter, camera, gameRenderer, lightmap,
                new Matrix4f(framePosition == null ? position : framePosition),
                new Matrix4f(frameProjection == null ? projection : frameProjection), sceneDepth);
        if (shaders) {
            deferred = frame;
            return;
        }
        drawViews(frame, surfaces, SkyContinuum.shaderPackActive() || mode == OptiFineBridge.Mode.FAST_RENDER);
    }

    private static void drawViews(Frame frame, boolean surfaces, boolean terrainOnly) {
        packView = terrainOnly;
        PortalShaderBridge.beginFrame(packView);
        if (frame.sceneDepth() == 0 && GuidedMissileClient.wantsVideo()) GuidedMissileClient.capture(frame, packView);
        if (!surfaces) return;
        try {
            // Reserve the one live pack-aware view for a linked portal when both surfaces are visible.
            if (packView) {
                PortalSeeThroughRenderer.renderFrame(frame);
                MirrorReflectionRenderer.renderFrame(frame);
            } else {
                MirrorReflectionRenderer.renderFrame(frame);
                PortalSeeThroughRenderer.renderFrame(frame);
            }
        } catch (RuntimeException | LinkageError failure) {
            failedView = true;
            DiagProblems.record("portal", "Secondary world view suspended: " + failure);
            com.terminaldetector.drmd.DescentMod.LOGGER.warn("Secondary world view suspended for this world", failure);
        }
    }

    /** Draw a transformed world and composite its depth-tested apertures. */
    static boolean render(Frame frame, CameraAccessor accessor, Vec3d viewPos, float viewYaw, float viewPitch,
                          Vec3d clipPoint, Vec3d clipNormal, MirrorScreenBounds.Box box, Matrix4f viewMatrix,
                          boolean reflected, java.util.List<PortalTransform.Vec3[]> apertures, boolean prism) {
		if (!box.valid() || apertures.isEmpty()) return false;
        if (!SurfaceComposite.ready()) {
            DiagProblems.record("portal", "surface composite shader is unavailable");
            return false;
        }
        Matrix4f clipped = clipped(frame.projection(),viewMatrix,viewPos,clipPoint,clipNormal);
        if (packView) return PortalShaderBridge.draw(frame,viewPos,clipPoint,clipNormal,viewMatrix,clipped,apertures,prism);
		Framebuffer target = MirrorFramebuffer.get();
		if (target == null) {
			// Ordinarily a minimised window, but it is also one of the ways a mirror shows nothing at
			// all, so it is worth being able to rule out rather than assume.
			DiagProblems.record("portal", "no off-screen target this frame — the window reports no area");
			return false;
		}

        Vec3d originalPos = frame.camera().getPos();
        destinationPlane=clipPoint;
        try {
            drawWorld(frame,accessor,target,viewPos,viewYaw,viewPitch,null,viewMatrix,clipped,frame.projection(),reflected);
        } finally {
            destinationPlane=null;
        }
        boolean composited = SurfaceComposite.draw(target,frame.projection(),frame.position(),originalPos,apertures,0,prism);
        if (composited) DiagTrace.count("view.drawn");
        RenderSystem.enableDepthTest();
        return composited;
    }

    /** Ordinary perspective into a caller-owned target, after the outer world pass. */
    public static boolean capture(Frame frame, Framebuffer target, Vec3d viewPos,
                                  Quaternionf rotation, Matrix4f projection) {
        if (busy()) return false;
        Vector3f direction = rotation.transform(new Vector3f(0,0,-1));
        float yaw = (float)Math.toDegrees(Math.atan2(-direction.x,direction.z));
        float pitch = (float)-Math.toDegrees(Math.asin(Math.clamp(direction.y,-1f,1f)));
        drawWorld(frame,(CameraAccessor)frame.camera(),target,viewPos,yaw,pitch,rotation,
                new Matrix4f().rotation(new Quaternionf(rotation).conjugate()),projection,projection,false);
        return true;
    }

    private static void drawWorld(Frame frame, CameraAccessor accessor, Framebuffer target, Vec3d viewPos,
                                  float viewYaw, float viewPitch, Quaternionf rotation, Matrix4f viewMatrix,
                                  Matrix4f projection, Matrix4f visibilityProjection, boolean reflected) {
        Camera camera=frame.camera();
        Vec3d originalPos=camera.getPos();
        var originalCamera = new BorrowedCameraState(camera,accessor);

		MinecraftClient mc = MinecraftClient.getInstance();
        Framebuffer mainTarget=mc.getFramebuffer();
        Matrix4f savedProjection=new Matrix4f(RenderSystem.getProjectionMatrix());
        Matrix4f savedModelView=new Matrix4f(RenderSystem.getModelViewMatrix());
        var savedSorting=RenderSystem.getVertexSorting();
        var savedShader=RenderSystem.getShader();
        var savedFog=com.terminaldetector.drmd.client.presentation.Ps1WorldFog.capture();
        int originalWinding = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_FRONT_FACE);
        var nestedTargets = new NestedViewTargets(frame.renderer());
		depth++;
		try {
			((com.terminaldetector.drmd.mixin.client.ViewFramebufferAccess)mc).drmd$framebuffer(target);
            accessor.drmd$invokeSetPos(viewPos);
			accessor.drmd$invokeSetRotation(viewYaw, viewPitch);
            if(rotation!=null){
                camera.getRotation().set(rotation);
                rotation.transform(camera.getHorizontalPlane().set(0,0,-1));
                rotation.transform(camera.getVerticalPlane().set(0,1,0));
                rotation.transform(camera.getDiagonalPlane().set(-1,0,0));
            }

			Matrix4f positionMatrix = new Matrix4f(viewMatrix);
			if (reflected) org.lwjgl.opengl.GL11.glFrontFace(originalWinding == org.lwjgl.opengl.GL11.GL_CCW
				? org.lwjgl.opengl.GL11.GL_CW : org.lwjgl.opengl.GL11.GL_CCW);
			// GameRenderer prepares visibility before the main render. A nested render must do
			// the same for its own camera; Sodium consumes this frustum when building its
			// visible section list, so reusing the outer one drops geometry behind the player.
			// Keep visibility conservative: vanilla expands this frustum around the camera.
			// An oblique near plane excludes that box and can make the expansion loop forever.
			// The actual draw still uses the oblique projection to clip at the aperture.
			frame.renderer().setupFrustum(viewPos, positionMatrix, visibilityProjection);

			target.setClearColor(0f, 0f, 0f, 1f);
			target.clear(MinecraftClient.IS_SYSTEM_MAC);
			target.beginWrite(true);

			frame.renderer().render(
					frame.tickCounter(),
					false, // renderBlockOutline: the outer view's own outline overlay, not meaningful here
					camera,
					frame.gameRenderer(),
					frame.lightmap(),
					// Vanilla's own order, which is positionMatrix first and projectionMatrix second —
					// passing them
					// the other way round is what the first live diagnostics report caught.
					positionMatrix,
					projection);
		} finally {
			// Restore in the reverse order of setup, and unconditionally: leaving the camera moved or the
			// off-screen target bound would corrupt every system that reads either next frame, not just
			// this one view's picture.
            try {
                nestedTargets.close();
                org.lwjgl.opengl.GL11.glFrontFace(originalWinding);
                target.endWrite();
                ((com.terminaldetector.drmd.mixin.client.ViewFramebufferAccess)mc).drmd$framebuffer(mainTarget);
                mainTarget.beginWrite(true);
            } finally {
                try {
                    originalCamera.close();
                    frame.renderer().setupFrustum(originalPos, frame.position(), frame.projection());
                    RenderSystem.setProjectionMatrix(savedProjection,savedSorting);
                    RenderSystem.getModelViewStack().set(savedModelView);
                    RenderSystem.applyModelViewMatrix();
                    RenderSystem.setShader(()->savedShader);
                    com.terminaldetector.drmd.client.presentation.Ps1WorldFog.restore(savedFog);
                } finally {
                    depth--;
                }
            }
		}


	}

    // The mirror glass protrudes 0.02 model units (0.00125 blocks). Both the
    // backing and its front face must lie behind the reflected near plane.
    private static final double CLIP_NUDGE = 1.0 / 256;

	/**
	 * Vanilla's projection with its near plane moved onto {@code clipPoint}/{@code clipNormal}, or
	 * vanilla's own unchanged when there is no plane to apply or it cannot be expressed.
	 *
	 * <p>The world is drawn camera-relative — the camera sits at the origin and {@code positionMatrix}
	 * is a pure rotation — so view space is reached by rotating the offset from the camera, with no
	 * translation to undo.
	 */
	private static Matrix4f clipped(Matrix4f projection, Matrix4f positionMatrix, Vec3d viewPos,
			Vec3d clipPoint, Vec3d clipNormal) {
		if (clipPoint == null || clipNormal == null) return projection;

		Vector3f viewNormal = positionMatrix.transformDirection(
				new Vector3f((float) clipNormal.x, (float) clipNormal.y, (float) clipNormal.z));
		Vec3d nudged = clipPoint.add(clipNormal.normalize().multiply(CLIP_NUDGE));
		Vector3f viewPoint = positionMatrix.transformPosition(new Vector3f(
				(float) (nudged.x - viewPos.x),
				(float) (nudged.y - viewPos.y),
				(float) (nudged.z - viewPos.z)));

		PortalTransform.Vec3 normal = new PortalTransform.Vec3(viewNormal.x, viewNormal.y, viewNormal.z);
		PortalTransform.Vec3 point = new PortalTransform.Vec3(viewPoint.x, viewPoint.y, viewPoint.z);

		float[] source = new float[16];
		projection.get(source);
		float[] bent = ObliqueNearPlane.apply(source, normal, ObliqueNearPlane.offsetFor(normal, point));
		// Null means the plane could not be expressed against this projection. Rendering unclipped shows
		// the wall this exists to remove, which is wrong but visible and diagnosable; a guessed clip
		// plane hides the world instead.
		if (bent == null) {
			// This is diagnostic outcome five, the one that reads as "the back of the destination block
			// instead of the room". Recording it turns that from something to be guessed at into
			// something the report already says.
			DiagProblems.record("portal", "clip plane refused (" + ObliqueNearPlane.lastRefusal()
					+ ") — the view will show the surface's own block and the wall behind it");
			return projection;
		}
		return new Matrix4f().set(bent);
	}
}
