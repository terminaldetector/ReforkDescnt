package com.terminaldetector.drmd.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.compat.OptiFineBridge;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.client.portal.PortalSeeThroughRenderer;
import com.terminaldetector.drmd.client.portal.MirrorReflectionRenderer;
import com.terminaldetector.drmd.client.presentation.ScenePresentation;
import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.network.SubspaceSync;
import com.terminaldetector.drmd.world.subspace.SubspaceLayout;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.render.*;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/** Directional sky enclosed by the expedition volume. Six quads, no block scans or particle entities. */
public final class SubspacePrism {
    private static ShaderProgram shader;
    private static final SubspaceSkyState state = new SubspaceSkyState();
    private static final int[] FACES = {0,1,3,2, 4,6,7,5, 0,4,5,1, 2,3,7,6, 0,2,6,4, 1,5,7,3};
    private SubspacePrism() {}

    public static void register() {
        CoreShaderRegistrationCallback.EVENT.register(c -> c.register(Identifier.of("drmd","subspace_prism"),
                VertexFormats.POSITION, program -> shader=program));
        WorldRenderEvents.BEFORE_ENTITIES.register(SubspacePrism::render);
        com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.world==null || !SubspaceSync.hasSky(mc.world.getRegistryKey().getValue())) state.reset();
        });
    }

    public static BlockPos origin() {
        var mc=MinecraftClient.getInstance();
        var player=mc.player;
        if (player==null || mc.world==null || mc.getCameraEntity()!=player || !player.isAlive() || player.isSpectator())
            return null;
        return SubspaceSync.originAt(mc.world.getRegistryKey().getValue(),player.getX(),player.getY(),player.getZ());
    }

    private static void render(WorldRenderContext ctx) {
        if (OptiFineBridge.mode().ownsSky() || ctx.world()!=MinecraftClient.getInstance().world) return;
        var origin=OffscreenWorldView.busy() ? remoteOrigin(OffscreenWorldView.destinationPlane()) : origin();
        if (origin==null) return;
        draw(origin,ctx.camera().getPos(),ctx.positionMatrix(),ctx.projectionMatrix(),ctx.tickCounter(),0,false);
    }

    private static BlockPos remoteOrigin(Vec3d at) {
        if (at==null) return null;
        var mc=MinecraftClient.getInstance();
        if (mc.world==null || mc.player==null || mc.getCameraEntity()!=mc.player ||
                mc.player.isSpectator() || !mc.player.isAlive()) return null;
        var o=origin();
        if (o!=null && SubspaceLayout.contains(at.x-o.getX(),at.y-o.getY(),at.z-o.getZ())) return o;
        return SubspaceSync.previewOrigin(mc.world.getRegistryKey().getValue(),
                PortalSeeThroughRenderer.activeSource(),at.x,at.y,at.z);
    }

    /** Fill the private terrain target before its opaque tiles, without changing its depth. */
    public static void preview(OffscreenWorldView.Frame frame,Vec3d eye,Vec3d at,Matrix4f view) {
        var o=remoteOrigin(at);
        if (o!=null) draw(o,eye,view,frame.projection(),frame.tickCounter(),0,true);
    }

    /** Only after the external composite. Sample the actual world depth, never its shadow camera. */
    public static void afterShaders(OffscreenWorldView.Frame frame) {
        var o=origin();
        if (o==null || frame.sceneDepth()==0) return;
        var main=MinecraftClient.getInstance().getFramebuffer();
        try (var gl=new OffscreenGlState()) {
            if (gl.drawFramebuffer()!=main.fbo || !gl.coversTarget(main.textureWidth,main.textureHeight)) return;
            gl.plainSampler(0);
            draw(o,frame.camera().getPos(),frame.position(),frame.projection(),frame.tickCounter(),frame.sceneDepth(),false);
        }
    }

    private static void draw(BlockPos o,Vec3d eye,Matrix4f view,Matrix4f projection,RenderTickCounter ticks,
                             int sceneDepth, boolean preview) {
        if (shader==null) return;
        var mc=MinecraftClient.getInstance();
        var player=mc.player;
        long age=mc.world.getTime();
        float delta=ticks.getTickDelta(false);
        boolean calm=DescentConfig.subspaceCalm;
        float phase=state.update(age+(double)delta,SubspaceSync.phase(mc.world.getRegistryKey().getValue()));
        float clock=calm ? 0 : (float)((Math.floorMod(age,14400L)+delta)*Math.PI/7200);
        var focus=PortalSeeThroughRenderer.activeSource()==null ? player.getPos() : eye;
        float fold=SubspaceSkyState.fold(focus.x-o.getX(),focus.y-o.getY(),focus.z-o.getZ());
        boolean cull=GL11.glIsEnabled(GL11.GL_CULL_FACE),depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean write=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),blend=GL11.glIsEnabled(GL11.GL_BLEND);
        int func=GL11.glGetInteger(GL11.GL_DEPTH_FUNC),texture=RenderSystem.getShaderTexture(0);
        var previous=RenderSystem.getShader();
        try (var fill=ScenePresentation.fillDebugPostprocess()) {
            RenderSystem.disableCull();
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(sceneDepth==0 && !preview);
            RenderSystem.setShader(()->shader);
            RenderSystem.setShaderTexture(0,sceneDepth);
            shader.getUniform("Prism").set(0f);
            shader.getUniform("RayScale").set(1f,1f,1f);
            shader.getUniform("SkyMatrix").set(new Matrix4f(projection).mul(view));
            shader.getUniform("Dynamics").set(clock,phase,fold,calm?0f:1f);
            var main=mc.getFramebuffer();
            shader.getUniform("Scene").set((float)main.textureWidth,(float)main.textureHeight,sceneDepth==0?0f:1f);
            // A small margin keeps the near plane inside the shell on entry and at the outermost nodes.
            float x=(float)(o.getX()+.5-eye.x),y=(float)(o.getY()+1.5-eye.y),z=(float)(o.getZ()+23-eye.z);
            var mesh=Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS,VertexFormats.POSITION);
            for (int i:FACES) mesh.vertex(x+((i&1)==0?-20:20),y+((i&2)==0?-16:16),z+((i&4)==0?-28:28));
            BufferRenderer.drawWithGlobalProgram(mesh.end());
            // The last bounce on a chamber wall reflects the environment. Full views
            // composite over it later. No recursive world render or additional FBO.
            if (!preview && DescentConfig.mirrorReflection) {
                RenderSystem.depthMask(false);
                // One batch per normal axis and coating, even for islands of split cubes.
                var surfaces=MirrorReflectionRenderer.surfaces();
                for (int batch=0;batch<6;batch++) {
                    BufferBuilder panes=null;
                    for (var surface : surfaces) {
                        var face=surface.anchor();
                        var axis=face.facing().getAxis();
                        if (axis.ordinal()+(surface.prism()?3:0)!=batch || !surface.faces(eye)) continue;
                        var pos=face.pos();
                        int dx=pos.getX()-o.getX(),dy=pos.getY()-o.getY(),dz=pos.getZ()-o.getZ();
                        if (surface.cube() ? !SubspaceLayout.contains(dx,dy,dz) : !SubspaceSkyState.chamber(dx,dy,dz)) continue;
                        if (panes==null) {
                            var normal=face.normal();
                            shader.getUniform("Prism").set(surface.prism()?1f:0f);
                            shader.getUniform("RayScale").set(normal.x==0?1f:-1f,normal.y==0?1f:-1f,normal.z==0?1f:-1f);
                            panes=Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS,VertexFormats.POSITION);
                        }
                        for (var polygon:surface.apertures()) for (var p:polygon)
                            panes.vertex((float)(p.x()-eye.x),(float)(p.y()-eye.y),(float)(p.z()-eye.z));
                    }
                    if (panes!=null) BufferRenderer.drawWithGlobalProgram(panes.end());
                }
            }
        } finally {
            RenderSystem.depthMask(write);
            RenderSystem.depthFunc(func);
            if (cull) RenderSystem.enableCull();
            if (!depth) RenderSystem.disableDepthTest();
            if (blend) RenderSystem.enableBlend();
            RenderSystem.setShaderTexture(0,texture);
            RenderSystem.setShader(()->previous);
        }
    }
}
