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
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/** The measured horizon fills only uncovered pixels of a completed main-camera DH pass.
 * Observe the clear AND apply events. Other views cannot publish or consume this texture. */
public final class DhTerrainCoverage {
    private static final Frame<World> MAIN = new Frame<>();
    private static int displayedSession;
    private static boolean displayed, lastDisplayed;

    private DhTerrainCoverage() {}

    static void register() {
        WorldRenderEvents.START.register(ctx -> {
            if (OffscreenWorldView.busy()) return;
            MAIN.begin(ctx.world());
            lastDisplayed = displayed && displayedSession == PlanetClientState.INSTANCE.session();
            displayed = false;
        });
        WorldRenderEvents.END.register(ctx -> {
            if (!OffscreenWorldView.busy()) MAIN.begin(null);
        });
    }

    private static boolean excluded() {
        return OffscreenWorldView.busy() || OptiFineBridge.shadowPass() || OptiFineBridge.mode().ownsTargets()
                || SkyContinuum.shaderPackActive() || !DescentConfig.hybridRender || !DescentConfig.planetFloor;
    }

    public static void cleared() {
        if (!excluded()) MAIN.clear(MinecraftClient.getInstance().world);
    }

    public static void applied() {
        if (!excluded()) MAIN.apply(MinecraftClient.getInstance().world);
    }

    static DistantHorizonsCompat.Depth depth(MinecraftClient client) {
        if (!MAIN.ready(client.world) || excluded()) return null;
        var depth = DistantHorizonsCompat.currentDepth();
        if (depth == null || !GL11.glIsTexture(depth.texture())) return null;
        var main = client.getFramebuffer();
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
            displayedSession = PlanetClientState.INSTANCE.session();
            displayed = HorizonVertexBuffer.hasSurface();
            return true;
        } finally {
            // A DH resize can retire the texture immediately after this pass.
            shader.addSampler("DhTerrainDepth", -1);
            target.set(0f, 0f, -1f);
        }
    }

    /** The sky is drawn before terrain. Retire its redundant coarse ingress survey only
     * after the detailed field was actually displayed. This never grants depth access. */
    public static boolean replacesSkySurvey(World world) {
        return lastDisplayed && MAIN.owner == world && world != null && !excluded();
    }

    static final class Frame<W> {
        private W owner;
        private boolean cleared, applied;
        void begin(W world) {
            owner = world;
            cleared = applied = false;
        }
        void clear(W world) {
            if (owner != null && owner == world) {
                cleared = true;
                applied = false;
            }
        }
        void apply(W world) {
            if (owner != null && owner == world && cleared) {
                applied = true;
                cleared = false;
            }
        }
        boolean ready(W world) { return applied && owner == world && owner != null; }
    }
}
