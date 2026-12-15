package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.client.compat.OptiFineBridge;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.client.render.OffscreenGlState;
import com.terminaldetector.drmd.client.sky.SkyContinuum;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.world.compat.DistantHorizonsCompat;
import net.minecraft.client.MinecraftClient;
import net.minecraft.world.World;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;

/** The measured horizon fills only uncovered pixels of a completed main-camera DH pass.
 * Observe the clear AND apply events. Other views cannot publish or consume this texture. */
public final class DhTerrainCoverage {
    private static final Frame<World> MAIN = new Frame<>();
    private static int displayedSession, verifiedSession = -1, compositeSession = -1;
    private static Vec3d displayedEye;
    private static final Quaternionf displayedRotation = new Quaternionf();
    private static DistantHorizonsCompat.Depth copied;
    private static int targetFbo, targetWidth, targetHeight, targetColour;
    private static boolean displayed, lastDisplayed;

    private DhTerrainCoverage() {}

    static void register() {
        WorldRenderEvents.START.register(ctx -> {
            if (OffscreenWorldView.busy()) return;
            MAIN.begin(ctx.world());
            copied = null;
            lastDisplayed = displayed && displayedSession == PlanetClientState.INSTANCE.session()
                    && displayedEye.squaredDistanceTo(ctx.camera().getPos()) < 256 * 256
                    && Math.abs(displayedRotation.dot(ctx.camera().getRotation())) > .966f;
            displayed = false;
        });
        WorldRenderEvents.END.register(ctx -> {
            if (!OffscreenWorldView.busy()) {
                MAIN.begin(null);
                copied = null;
            }
        });
    }

    private static boolean excluded() {
        return OffscreenWorldView.busy() || OptiFineBridge.shadowPass() || OptiFineBridge.mode().ownsTargets()
                || SkyContinuum.shaderPackActive() || !DescentConfig.hybridRender
                || !(DescentConfig.planetFloor || DescentConfig.levelSky);
    }

    public static void enteredTerrain() {
        if (!excluded()) {
            MAIN.enter(MinecraftClient.getInstance().world);
            copied = null;
        }
    }

    public static void finishedLods() {
        if (!excluded()) MAIN.finish(MinecraftClient.getInstance().world);
    }

    static boolean attempted(World world) { return MAIN.attempted(world); }

    /** DH can return early, e.g. when its level is between renderers. Only a
     * known hook pair in this session can tell a skipped pass from missing hooks. */
    public static boolean skipped(World world) {
        return MAIN.skipped(world) && verifiedSession == PlanetClientState.INSTANCE.session() && !excluded();
    }

    public static void cleared() {
        if (!excluded()) MAIN.clear(MinecraftClient.getInstance().world);
    }

    public static void applied(Object params) {
        if (excluded()) return;
        var client = MinecraftClient.getInstance();
        MAIN.apply(client.world);
        if (!MAIN.ready(client.world)) return;
        var main = client.getFramebuffer();
        targetFbo = main.fbo;
        targetColour = main.getColorAttachment();
        targetWidth = main.textureWidth;
        targetHeight = main.textureHeight;
        copied = DistantHorizonsCompat.currentDepth();
        DhAirPerspective.capture(copied == null ? null : params);
        DhHorizonProbe.inspect(params,copied);
        if (copied != null && MAIN.entered) verifiedSession = PlanetClientState.INSTANCE.session();
    }

    public static DistantHorizonsCompat.Depth depth(MinecraftClient client) {
        if (!MAIN.ready(client.world) || copied == null || excluded()) return null;
        var main = client.getFramebuffer();
        if (main.fbo != targetFbo || main.getColorAttachment() != targetColour
                || main.textureWidth != targetWidth || main.textureHeight != targetHeight) return null;
        var depth = DistantHorizonsCompat.currentDepth();
        if (!copied.equals(depth) || !GL11.glIsTexture(depth.texture())) return null;
        // Never sample an attachment of the target being written.
        if (depth.texture() == main.getDepthAttachment() || depth.texture() == main.getColorAttachment()) return null;
        return depth;
    }

    /** Keep the measured cap out of local cave openings. Reach full weight
     * before the normal BCC vertical loading window disappears below the eye. */
    static float altitudeWeight(double drop, int verticalRadius) {
        if (!Double.isFinite(drop)) return 0;
        double end = verticalRadius > 0 ? Math.clamp(verticalRadius, 48, 192) : 128;
        double t = Math.clamp((drop - end * .5) / (end * .5), 0, 1);
        return (float) (t * t * (3 - 2 * t));
    }

    static boolean draw(Matrix4f view, DistantHorizonsCompat.Depth depth) {
        var shader = HorizonShader.program();
        var target = shader.getUniform("DhTarget");
        if (depth == null) {
            if (target != null) target.set(0f, 0f, -1f);
            HorizonVertexBuffer.draw(view);
            noteDisplayed();
            return true;
        }
        if (target == null) return false;
        var main = MinecraftClient.getInstance().getFramebuffer();
        try (var saved = new OffscreenGlState()) {
            if (main.fbo != saved.drawFramebuffer() || !saved.coversTarget(main.textureWidth, main.textureHeight))
                return false;
            saved.plainSampler(0);
            shader.addSampler("DhTerrainDepth", depth.texture());
            target.set((float) main.textureWidth, (float) main.textureHeight, depth.farDepth());
            HorizonVertexBuffer.draw(view);
            noteDisplayed();
            if (displayed && compositeSession != displayedSession) {
                compositeSession = displayedSession;
                com.terminaldetector.drmd.DescentMod.LOGGER.info(
                        "Voxel Horizons composed measured surface with DH depth at {}x{}, clear {}",
                        main.textureWidth, main.textureHeight, depth.farDepth());
            }
            return true;
        } finally {
            // A DH resize can retire the texture immediately after this pass.
            shader.addSampler("DhTerrainDepth", -1);
            target.set(0f, 0f, -1f);
        }
    }

    private static void noteDisplayed() {
        displayed = HorizonVertexBuffer.hasSurface();
        if (!displayed) return;
        var camera = MinecraftClient.getInstance().gameRenderer.getCamera();
        displayedSession = PlanetClientState.INSTANCE.session();
        displayedEye = camera.getPos();
        displayedRotation.set(camera.getRotation());
    }

    /** The sky is drawn before terrain. Retire its redundant coarse ingress survey only
     * after the detailed field was actually displayed. This never grants depth access. */
    public static boolean replacesSkySurvey(World world) {
        return lastDisplayed && MAIN.owner == world && world != null && !excluded();
    }

    static final class Frame<W> {
        private W owner;
        private boolean entered, touched, finished, cleared, applied;
        void begin(W world) {
            owner = world;
            entered = touched = finished = cleared = applied = false;
        }
        void enter(W world) {
            if (owner == null || owner != world) return;
            // A cancelled renderTerrain cannot lend its clear to another invocation.
            entered = touched = true;
            cleared = applied = false;
        }
        void finish(W world) {
            if (owner != null && owner == world) finished = true;
        }
        boolean attempted(W world) { return touched && owner == world && owner != null; }
        boolean skipped(W world) { return finished && !touched && owner == world && owner != null; }
        void clear(W world) {
            if (owner != null && owner == world) {
                touched = true;
                cleared = true;
                applied = false;
            }
        }
        void apply(W world) {
            if (owner != null && owner == world) {
                touched = true;
                applied = cleared;
                cleared = false;
            }
        }
        boolean ready(W world) { return applied && owner == world && owner != null; }
    }
}
