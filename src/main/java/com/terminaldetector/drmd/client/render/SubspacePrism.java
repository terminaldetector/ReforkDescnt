package com.terminaldetector.drmd.client.render;

import com.terminaldetector.drmd.client.compat.OptiFineBridge;

import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.client.presentation.ScenePresentation;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.network.SubspaceSync;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.*;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/** Six kinetic rosettes sit beyond the physical shell. Draw before stained walls and after opaque terrain. */
public final class SubspacePrism {
    private SubspacePrism(){}
    private static final int SIDES=12, RINGS=16;
    private static final float TAU=(float)(2*Math.PI);
    // Reuse the same two rings for all faces. Only the render thread touches this scratch space.
    private static final float[] inner=new float[SIDES*2],outer=new float[SIDES*2];

    public static void register(){
        WorldRenderEvents.BEFORE_ENTITIES.register(SubspacePrism::render);
    }

    private static void render(WorldRenderContext ctx){
        var mc=MinecraftClient.getInstance();
        var pilot=mc.player;
        if(pilot==null || mc.world!=ctx.world() || mc.getCameraEntity()!=pilot || !pilot.isAlive()
                || pilot.isSpectator() || OffscreenWorldView.busy())return;
        var origin=SubspaceSync.originAt(ctx.world().getRegistryKey().getValue(),pilot.getX(),pilot.getY(),pilot.getZ());
        if(origin==null || OptiFineBridge.mode().ownsSky())return;

        var eye=ctx.camera().getPos();
        var basis=new Matrix4f(ctx.positionMatrix()).translate(
                (float)(origin.getX()+.5-eye.x),(float)(origin.getY()+1.5-eye.y),(float)(origin.getZ()+23-eye.z));
        float time=(ctx.world().getTime()%2400L+ctx.tickCounter().getTickDelta(false))*TAU/2400f;
        boolean cull=GL11.glIsEnabled(GL11.GL_CULL_FACE),depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean write=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        var shader=RenderSystem.getShader();
        var face=new Matrix4f();
        try {
            RenderSystem.disableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.setShader(GameRenderer::getPositionColorProgram);
            // An opaque distant background keeps daylight out even when the optional line raster is active.
            try(var fill=ScenePresentation.fillDebugPostprocess()){
                var sky=Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS,VertexFormats.POSITION_COLOR);
                for(int i=0;i<6;i++){
                    orient(face,basis,i);
                    sky.vertex(face,-44,-44,44).color(0xff06041d);
                    sky.vertex(face,44,-44,44).color(0xff110520);
                    sky.vertex(face,44,44,44).color(0xff03152a);
                    sky.vertex(face,-44,44,44).color(0xff0e0322);
                }
                BufferRenderer.drawWithGlobalProgram(sky.end());
            }
            var mesh=Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINES,VertexFormats.POSITION_COLOR);
            for(int i=0;i<6;i++){
                orient(face,basis,i);
                flower(mesh,face,time,i);
            }
            BufferRenderer.drawWithGlobalProgram(mesh.end());
        } finally {
            RenderSystem.depthMask(write);
            if(cull)RenderSystem.enableCull();
            if(!depth)RenderSystem.disableDepthTest();
            RenderSystem.setShader(()->shader);
        }
    }

    private static void orient(Matrix4f face,Matrix4f basis,int i){
        face.set(basis);
        if(i<4)face.rotateY(i*TAU/4);
        else face.rotateX(i==4?TAU/4:-TAU/4);
    }

    private static void flower(BufferBuilder mesh,Matrix4f face,float time,int side){
        float[] last=inner,next=outer;
        float phase=time+side*TAU/6,spin=(side%2==0?1:-1)*time;
        for(int k=0;k<RINGS;k++){
            float r=2+k*2.45f;
            float twist=spin+.49f*(float)Math.sin(k*.41+phase*2);
            float pulse=.15f*(float)Math.cos(k*.55-phase*3);
            float z=41-k*.48f;
            for(int j=0;j<SIDES;j++){
                float a=j*TAU/SIDES+twist;
                float radius=r*(1+(j%2==0?pulse:-pulse));
                next[2*j]=radius*(float)Math.cos(a);
                next[2*j+1]=radius*(float)Math.sin(a);
            }
            float hue=.5f+.5f*(float)Math.sin(phase*3-k*.58);
            for(int j=0;j<SIDES*2;j+=2){
                int u=(j+2)%(SIDES*2);
                ConstructScaffoldRenderer.line(mesh,face,next[j],next[j+1],z,next[u],next[u+1],z,
                        .12f+.85f*hue,.82f-.7f*hue,1,1);
                if(k>0)ConstructScaffoldRenderer.line(mesh,face,next[j],next[j+1],z,last[j],last[j+1],z+.48f,
                        .24f,.19f+.23f*hue,.68f,1);
            }
            var swap=last;last=next;next=swap;
        }
    }
}
