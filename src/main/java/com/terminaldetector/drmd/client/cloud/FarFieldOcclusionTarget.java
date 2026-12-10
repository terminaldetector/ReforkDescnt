package com.terminaldetector.drmd.client.cloud;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.terminaldetector.drmd.client.render.OffscreenGlState;
import org.lwjgl.opengl.*;
import java.nio.ByteBuffer;

/** Private RG32F true ray/opacity target. Never attaches to or clears a borrowed world target. */
final class FarFieldOcclusionTarget implements AutoCloseable {
    final int width,height;
    int framebuffer,texture,depth;
    FarFieldOcclusionTarget(int width,int height){
        if(!AltitudeCloudPolicy.acceptsTarget(width,height,RenderSystem.maxSupportedTextureSize()))throw new IllegalArgumentException("Cloud witness target exceeds96MiB/texture budget");
        this.width=width;this.height=height;
        try(var state=new OffscreenGlState()){
            framebuffer=GL30.glGenFramebuffers();texture=GL11.glGenTextures();depth=GL30.glGenRenderbuffers();
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);GlStateManager._bindTexture(texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,GL12.GL_CLAMP_TO_EDGE);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL30.GL_RG32F,width,height,0,GL30.GL_RG,GL11.GL_FLOAT,(ByteBuffer)null);
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER,depth);GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER,GL14.GL_DEPTH_COMPONENT24,width,height);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER,framebuffer);GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER,GL30.GL_COLOR_ATTACHMENT0,GL11.GL_TEXTURE_2D,texture,0);GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER,GL30.GL_DEPTH_ATTACHMENT,GL30.GL_RENDERBUFFER,depth);
            GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0);GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            int status=GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);if(status!=GL30.GL_FRAMEBUFFER_COMPLETE)throw new IllegalStateException("Cloud witness FBO incomplete: "+status);
        }catch(RuntimeException failure){close();throw failure;}
    }
    void begin(){
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER,framebuffer);RenderSystem.viewport(0,0,width,height);RenderSystem.disableScissor();RenderSystem.colorMask(true,true,true,true);RenderSystem.enableDepthTest();RenderSystem.depthFunc(GL11.GL_LESS);RenderSystem.depthMask(true);RenderSystem.disableBlend();RenderSystem.disableCull();GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK,GL11.GL_FILL);
        GL30.glClearBufferfv(GL11.GL_COLOR,0,new float[]{AltitudeCloudPolicy.MAX_RAY_DISTANCE,0,0,0});GL30.glClearBufferfv(GL11.GL_DEPTH,0,new float[]{1});
    }
    @Override public void close(){if(framebuffer!=0){GL30.glDeleteFramebuffers(framebuffer);framebuffer=0;}if(texture!=0){GL11.glDeleteTextures(texture);texture=0;}if(depth!=0){GL30.glDeleteRenderbuffers(depth);depth=0;}}

}
