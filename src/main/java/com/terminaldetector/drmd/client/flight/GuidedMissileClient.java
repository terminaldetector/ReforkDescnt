package com.terminaldetector.drmd.client.flight;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.hud.FlightPalette;
import com.terminaldetector.drmd.client.hud.TerrainMap3d;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.client.portal.PortalShaderBridge;
import com.terminaldetector.drmd.weapon.projectile.GuidedMissileControl;
import com.terminaldetector.drmd.weapon.projectile.GuidedMissileControl.Input;
import com.terminaldetector.drmd.weapon.projectile.GuidedMissileControl.Phase;
import com.terminaldetector.drmd.weapon.projectile.GuidedMissileControl.State;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.keybinding.v1.KeyBindingHelper;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayConnectionEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import com.terminaldetector.drmd.forge.client.rendering.v1.HudRenderCallback;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.UUID;

/** Missile video from authoritative poses. The main camera remains attached to the local player. */
public final class GuidedMissileClient {
    private static final int VIDEO_WIDTH = 320;
    private static final int VIDEO_HEIGHT = 180;
    private static final long FRAME_NANOS = 50_000_000L;
    private static final long SNAPSHOT_NANOS = FRAME_NANOS * GuidedMissileControl.SNAPSHOT_INTERVAL;
    private static final float MOUSE_GAIN = 0.025f;
    private static KeyBinding controlKey;
    private static final SessionHistory history = new SessionHistory();
    private static Link link;
    private static Framebuffer video;
    private static ClientWorld videoWorld;
    private static int cameraProjectileId = -1;
    private static long nextFrame;
    private static boolean hasFrame;
    private static boolean terrainVideo;
    private static ShaderProgram videoShader;

    private GuidedMissileClient() {}

    public static void register() {
        controlKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.drmd.guided_control",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_V, "key.category.drmd"));
        CoreShaderRegistrationCallback.EVENT.register(registrar -> registrar.register(Identifier.of("drmd","guided_video"),
                VertexFormats.POSITION_TEXTURE, shader -> videoShader = shader));
        ClientTickEvents.END_CLIENT_TICK.register(GuidedMissileClient::tick);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> reset());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> reset());
        ClientPlayNetworking.registerGlobalReceiver(State.ID, (state, context) -> accept(context.client(), state));
        HudRenderCallback.EVENT.register((draw, tick) -> {
            // The flight HUD draws this in the ordnance card's own scaled coordinates.
            if (link != null && (!DescentClientState.enabled || !DescentConfig.hud)) {
                int width = Math.min(140, draw.getScaledWindowWidth() / 2 - 22);
                drawInstrument(draw, draw.getScaledWindowWidth() - 8 - width, 20, width,
                        draw.getScaledWindowHeight() - 76);
            }
        });
    }

    public static boolean isCameraProjectile(int id) {
        return id == cameraProjectileId;
    }

    /** True only while the pilot has explicitly transferred their mouse look to this link. */
    public static boolean mouse(double mouseX, double mouseY) {
        var client = MinecraftClient.getInstance();
        if (link == null || !link.steering || !link.isCurrent(client) || !manualAvailable(client)) return false;
        link.yaw = MathHelper.clamp(link.yaw - mouseX * MOUSE_GAIN, -1, 1);
        link.pitch = MathHelper.clamp(link.pitch - mouseY * MOUSE_GAIN, -1, 1);
        return true;
    }

    private static boolean manualAvailable(MinecraftClient mc) {
        return hasFrame && videoShader != null && video != null && !link.panelHidden && !TerrainMap3d.isOpen()
                && mc.currentScreen == null && mc.isWindowFocused() && !mc.options.hudHidden && DescentCamera.ownsView();
    }

    /** Retain recent tokens after local release, until this connection closes. */
    static final class SessionHistory {
        private final LinkedHashSet<UUID> seen = new LinkedHashSet<>();

        boolean remember(UUID token) {
            if (!seen.add(token)) return false;
            if (seen.size() > 32) seen.removeFirst();
            return true;
        }

        static boolean follows(State previous, State next) {
            // Remaining lifetime is monotonically decreasing on the server.
            return previous.token().equals(next.token()) && previous.entityId() == next.entityId()
                    && next.lifeTicks() < previous.lifeTicks();
        }
    }

    private static void accept(MinecraftClient client, State state) {
        if (client.world == null || !client.world.getRegistryKey().getValue().equals(state.dimension())) return;
        if (!state.isOpen()) {
            history.remember(state.token());
            if (link != null && link.state.token().equals(state.token())) {
                clearLink();
                if (client.player != null && state.phase() == Phase.LOST) {
                    client.player.sendMessage(Text.translatable("hud.drmd.guided_lost"), true);
                }
            }
            return;
        }
        if (client.player == null || !client.player.isAlive() || client.player.isSpectator()
                || !validPose(state)) return;
        if (state.phase() == Phase.OPEN) {
            if (!history.remember(state.token())) return;
            clearLink();
            link = new Link(client.player, client.world, state);
        } else if (link != null && link.isCurrent(client) && SessionHistory.follows(link.state, state)) {
            link.update(state);
        }
    }

    private static boolean validPose(State state) {
        Vec3d p = state.position();
        var q = state.attitude();
        return state.lifeTicks() > 0 && Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z)
                && Double.isFinite(q.x()) && Double.isFinite(q.y()) && Double.isFinite(q.z()) && Double.isFinite(q.w());
    }

    private static void tick(MinecraftClient client) {
        if (video != null && videoWorld != client.world) deleteVideo();
        boolean pressed = false;
        while (controlKey.wasPressed()) pressed = true;
        if (link == null) return;
        if (!link.isCurrent(client) || !ClientPlayNetworking.canSend(Input.ID)) {
            clearLink();
            return;
        }
        if (link.steering && !manualAvailable(client)) {
            release();
            return;
        }
        if (client.isPaused()) return;
        if (++link.ticksWithoutState > GuidedMissileControl.LINK_TIMEOUT) {
            release();
            client.player.sendMessage(Text.translatable("hud.drmd.guided_lost"), true);
            return;
        }
        if (pressed && link.steering) {
            release();
            return;
        }
        if (pressed && manualAvailable(client)) {
            link.steering = true;
        }
        if (++link.ticksSinceInput >= GuidedMissileControl.LINK_TIMEOUT / 4 || link.yaw != 0 || link.pitch != 0) {
            ClientPlayNetworking.send(new Input(link.state.token(), link.sequence++, false,
                    (float) link.yaw, (float) link.pitch));
            link.yaw = link.pitch = 0;
            link.ticksSinceInput = 0;
        }
    }

    private static void release() {
        ClientPlayNetworking.send(new Input(link.state.token(), link.sequence++, true, 0, 0));
        clearLink();
    }

    private static void clearLink() {
        PortalShaderBridge.releaseGuided();
        link = null;
        hasFrame = false;
        terrainVideo = false;
        nextFrame = 0;
        cameraProjectileId = -1;
    }

    private static void deleteVideo() {
        if (video != null) video.delete();
        video = null;
        videoWorld = null;
        hasFrame = false;
    }

    private static void reset() {
        history.seen.clear();
        clearLink();
        deleteVideo();
    }

    public static boolean wantsVideo() {
        return link != null && !link.panelHidden && !link.videoFailed && !TerrainMap3d.isOpen();
    }

    public static void capture(OffscreenWorldView.Frame context, boolean shaderPack) {
        if (!wantsVideo() || OffscreenWorldView.busy()) return;
        var mc = MinecraftClient.getInstance();
        if (!link.isCurrent(mc) || mc.options.hudHidden || mc.isPaused() || mc.currentScreen != null) return;
        long now = System.nanoTime();
        if (nextFrame != 0 && now - nextFrame < 0) return;
        long period = link.steering ? FRAME_NANOS : FRAME_NANOS * 2;
        if (shaderPack) period *= 2;
        nextFrame = now + period;

        Pose pose = link.poseAt(now);
        var access = WorldAccess.of(link.world);
        if (!access.isVolumeAvailable(access.cubeAt(BlockPos.ofFloored(pose.position)))) {
            hasFrame = false;
            return;
        }
        Quaternionf attitude = pose.attitude;
        var look = attitude.transform(new Vector3f(0, 0, 1));
        Vec3d nose = pose.position.add(look.x * .25, look.y * .25, look.z * .25);
        if (access.isVolumeAvailable(access.cubeAt(BlockPos.ofFloored(nose)))) {
            var hit = link.world.raycast(new RaycastContext(pose.position, nose,
                    RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, link.owner));
            if (hit.getType() != HitResult.Type.MISS) nose = pose.position;
        } else {
            nose = pose.position;
        }
        // Minecraft's camera looks down -Z, while the physical attitude's forward is +Z.
        Quaternionf rotation = new Quaternionf(attitude).rotateY((float) Math.PI);
        float far = Math.max(32, context.gameRenderer().getViewDistance() * 2);
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(64),
                (float) VIDEO_WIDTH / VIDEO_HEIGHT, .05f, far);

        cameraProjectileId = link.state.entityId();
        try {
            terrainVideo = shaderPack;
            if (shaderPack) {
                var view = new Matrix4f().rotation(new Quaternionf(rotation).conjugate());
                hasFrame = PortalShaderBridge.captureGuided(context, GuidedMissileClient::target, nose,
                        new Vec3d(look.x, look.y, look.z), view, projection);
            } else {
                Framebuffer output = target();
                mc.getFramebuffer().beginWrite(true);
                hasFrame = OffscreenWorldView.capture(context, output, nose, rotation, projection);
            }
            // Leave time for the primary world on slow renderers, including the first terrain upload.
            long finished = System.nanoTime();
            nextFrame = now + Math.max(period, (finished - now) * 3);
        } catch (RuntimeException failure) {
            DescentMod.LOGGER.warn("Could not render the guided missile camera", failure);
            // Shared input never needs video. A broken secondary renderer cannot cancel the shot.
            if (link != null) link.videoFailed = true;
            PortalShaderBridge.releaseGuided();
            deleteVideo();
            mc.getFramebuffer().beginWrite(true);
        } finally {
            cameraProjectileId = -1;
        }
    }

    private static Framebuffer target() {
        if (video == null) {
            video = new VideoTarget();
            video.resize(VIDEO_WIDTH, VIDEO_HEIGHT, MinecraftClient.IS_SYSTEM_MAC);
            videoWorld = MinecraftClient.getInstance().world;
        }
        return video;
    }

    /** Dock the preview in a side column. Return the height used, including both labels. */
    public static int drawInstrument(DrawContext draw, int left, int top, int panelWidth, int available) {
        if (link == null) return 0;
        var mc = MinecraftClient.getInstance();
        if (!link.isCurrent(mc) || mc.options.hudHidden || mc.currentScreen != null
                || TerrainMap3d.isOpen()) return 0;
        Panel panel = Panel.fit(panelWidth, available);
        link.panelHidden = panel == null;
        var colors = FlightPalette.current();
        if (panel == null || link.videoFailed) {
            if (available < 14 || panelWidth < 78) return 0;
            draw.fill(left, top, left + panelWidth, top + 14, colors.background());
            label(draw, mc, Text.translatable("hud.drmd.guided_follow"), left + 3, top + 3, panelWidth - 6, colors.secondary());
            return 14;
        }
        int width = panel.width, height = panel.height;
        int x = left + (panelWidth - width) / 2;
        int y = top + 13;
        int signalColor = link.steering ? colors.primary() : colors.secondary();
        draw.fill(left, top, left + panelWidth, top + panel.total(), colors.background());
        draw.fill(left, top, left + panelWidth, top + 1, signalColor);
        boolean ready = hasFrame && video != null && videoShader != null;
        var action = !ready ? Text.translatable("hud.drmd.guided_follow") : Text.translatable(
                link.steering ? "hud.drmd.guided_release" : "hud.drmd.guided_steer", controlKey.getBoundKeyLocalizedText());
        label(draw, mc, action, left + 3, top + 3, panelWidth - 6, signalColor);
        if (ready) {
            draw.draw();
            drawVideo(draw, x, y, width, height);
            int centerX = x + width / 2;
            int centerY = y + height / 2;
            draw.fill(centerX - 4, centerY, centerX + 5, centerY + 1, signalColor);
            draw.fill(centerX, centerY - 4, centerX + 1, centerY + 5, signalColor);
            if (terrainVideo && height >= 48)
                label(draw, mc, Text.translatable("hud.drmd.guided_terrain"), x + 2, y + height - 10, width - 4, signalColor);
        } else {
            draw.fill(x, y, x + width, y + height, 0xFF1A2121);
            label(draw, mc, Text.translatable("hud.drmd.guided_wait"), x + 3, y + height / 2 - 4, width - 6, signalColor);
        }

        if (panel.footer) {
            int distance = (int) Math.round(link.state.position().distanceTo(mc.player.getPos()));
            String life = String.format(Locale.ROOT, "%.1f", link.state.lifeTicks() / 20.0);
            label(draw, mc, Text.translatable("hud.drmd.guided_range", distance, life),
                    left + 3, y + height + 2, panelWidth - 6, colors.text());
        }
        return panel.total();
    }

    static record Panel(int width, int height, boolean footer) {
        static Panel fit(int width, int available) {
            if (width < 78 || available < 47) return null;
            boolean footer = available >= 70;
            int h = Math.min(available - (footer ? 25 : 15), (width - 4) * VIDEO_HEIGHT / VIDEO_WIDTH);
            return new Panel(h * VIDEO_WIDTH / VIDEO_HEIGHT, h, footer);
        }

        int total() { return height + (footer ? 25 : 15); }
    }

    private static void label(DrawContext draw, MinecraftClient mc, Text text, int x, int y, int width, int color) {
        int size = mc.textRenderer.getWidth(text);
        float scale = size <= width ? 1 : width / (float) size;
        draw.getMatrices().push();
        try {
            draw.getMatrices().translate(x, y, 0);
            draw.getMatrices().scale(scale, scale, 1);
            draw.drawTextWithShadow(mc.textRenderer, text, 0, 0, color);
        } finally {
            draw.getMatrices().pop();
        }
    }

    private static void drawVideo(DrawContext draw, int x, int y, int width, int height) {
        var matrix = draw.getMatrices().peek().getPositionMatrix();
        var shader = RenderSystem.getShader();
        int texture = RenderSystem.getShaderTexture(0);
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        float[] color = RenderSystem.getShaderColor().clone();
        try {
            RenderSystem.disableDepthTest();
            // Iris can preserve zero alpha in the sky of a completed world frame. Video occupies an opaque window.
            RenderSystem.disableBlend();
            RenderSystem.setShader(() -> videoShader);
            RenderSystem.setShaderTexture(0, video.getColorAttachment());
            RenderSystem.setShaderColor(1, 1, 1, 1);
            var quad = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE);
            quad.vertex(matrix, x, y + height, 0).texture(0, 0);
            quad.vertex(matrix, x + width, y + height, 0).texture(1, 0);
            quad.vertex(matrix, x + width, y, 0).texture(1, 1);
            quad.vertex(matrix, x, y, 0).texture(0, 1);
            BufferRenderer.drawWithGlobalProgram(quad.end());
        } finally {
            if (depth) RenderSystem.enableDepthTest();
            if (blend) RenderSystem.enableBlend();
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, texture);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
        }
    }

    private static final class VideoTarget extends Framebuffer {
        private VideoTarget() { super(true); }
    }

    private record Pose(Vec3d position, Quaternionf attitude) {
        static Pose from(State state) {
            var q = state.attitude();
            return new Pose(state.position(), new Quaternionf(q.x(), q.y(), q.z(), q.w()).normalize());
        }
    }

    private static final class Link {
        private final ClientPlayerEntity owner;
        private final ClientWorld world;
        private State state;
        private Pose from;
        private Pose to;
        private long updatedAt;
        private int sequence;
        private int ticksWithoutState;
        private int ticksSinceInput;
        private boolean steering;
        private boolean panelHidden, videoFailed;
        private double yaw;
        private double pitch;

        Link(ClientPlayerEntity owner, ClientWorld world, State initial) {
            this.owner = owner;
            this.world = world;
            this.state = initial;
            from = to = Pose.from(initial);
            updatedAt = System.nanoTime();
        }

        boolean isCurrent(MinecraftClient client) {
            return client.player == owner && client.world == world && owner.isAlive()
                    && !owner.isSpectator() && client.getCameraEntity() == owner;
        }

        void update(State next) {
            long now = System.nanoTime();
            from = poseAt(now);
            to = Pose.from(next);
            state = next;
            updatedAt = now;
            ticksWithoutState = 0;
        }

        Pose poseAt(long now) {
            float progress = MathHelper.clamp((float) (now - updatedAt) / SNAPSHOT_NANOS, 0f, 1f);
            return new Pose(from.position.lerp(to.position, progress),
                    new Quaternionf(from.attitude).slerp(to.attitude, progress));
        }
    }
}
