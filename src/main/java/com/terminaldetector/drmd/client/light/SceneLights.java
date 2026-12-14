package com.terminaldetector.drmd.client.light;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.compat.OptiFineBridge;
import com.terminaldetector.drmd.client.config.DescentConfig;
import com.terminaldetector.drmd.client.portal.OffscreenWorldView;
import com.terminaldetector.drmd.client.presentation.ScenePresentation;
import com.terminaldetector.drmd.client.sky.SkyContinuum;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderContext;
import com.terminaldetector.drmd.forge.client.rendering.v1.WorldRenderEvents;
import com.terminaldetector.drmd.forge.resource.ResourceManagerHelper;
import com.terminaldetector.drmd.forge.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import static org.lwjgl.opengl.GL32C.*;

/** Deferred colour on visible world surfaces. One depth snapshot and one instanced
 * draw per lit view, before cockpit/HUD or the PS1 colour quantizer. */
public final class SceneLights {
    private static final LightCollector lights=new LightCollector();
    private static final Matrix4f vp=new Matrix4f(), inverse=new Matrix4f();
    private static final float[] matrix=new float[16];
    private static int program,vao,depth,width,height,forwardLoc,inverseLoc,aLoc,bLoc,tintLoc,depthLoc;
    private static boolean failed;
    private SceneLights(){}

    public static void register(){
        WorldRenderEvents.AFTER_TRANSLUCENT.register(SceneLights::draw);
        ClientTickEvents.END_CLIENT_TICK.register(c->{
            if (c.world==null || !DescentConfig.dynamicLights) {
                BlockLights.clear();
                if (depth!=0) release();
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(c->release());
        ResourceManagerHelper.get(ResourceType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener(){
            public Identifier getReloadId(){return Identifier.of("drmd","scene_lights");}
            public void reload(ResourceManager resources){MinecraftClient.getInstance().execute(SceneLights::release);}
        });
    }

    private static void release() {
        if(program!=0)glDeleteProgram(program);
        if(vao!=0)glDeleteVertexArrays(vao);
        if(depth!=0)glDeleteTextures(depth);
        program=vao=depth=width=height=0;
        failed=false;
        BlockLights.clear();
    }

    private static void draw(WorldRenderContext context) {
        if(failed || !DescentConfig.dynamicLights || context.world()==null || OffscreenWorldView.busy()
                || ScenePresentation.inWireframeWorld() || OptiFineBridge.mode().ownsTargets()
                || SkyContinuum.shaderPackActive() || context.gameRenderer().isRenderingPanorama()) return;
        var target=MinecraftClient.getInstance().getFramebuffer();
        if(target.fbo<=0 || target.textureWidth<1 || target.textureHeight<1 || target.getDepthAttachment()<=0) return;
        try {
            vp.set(context.projectionMatrix()).mul(context.positionMatrix());
            if(!vp.invert(inverse).isFinite())return;
            var eye=context.camera().getPos();
            float delta=context.tickCounter().getTickDelta(false);
            lights.begin(eye,vp);
            ProjectileLights.collect(context.world(),eye,delta,lights);
            lights.blocks();
            BlockLights.collect(context.world(),eye,delta,lights);
            if(lights.size==0 || glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)!=target.fbo) return;
            if(program==0) prepare();
            illuminate(target);
        } catch (RuntimeException | IOException | LinkageError ex) {
            release();
            failed=true;
            DescentMod.LOGGER.warn("Scene lights disabled until resource reload",ex);
        }
    }

    private static int compile(String name,int type) throws IOException {
        var key=Identifier.of("drmd","shaders/light/scene."+name);
        var resource=MinecraftClient.getInstance().getResourceManager().getResource(key)
                .orElseThrow(()->new IOException("Missing "+key));
        String text;
        try(var in=resource.getInputStream()){text=new String(in.readAllBytes(), StandardCharsets.UTF_8);}
        int shader=glCreateShader(type);
        glShaderSource(shader,text);
        glCompileShader(shader);
        if(glGetShaderi(shader,GL_COMPILE_STATUS)==0) {
            var info=glGetShaderInfoLog(shader);
            glDeleteShader(shader);
            throw new IOException(key+" "+info);
        }
        return shader;
    }

    private static void prepare() throws IOException {
        int vertex=compile("vsh",GL_VERTEX_SHADER), fragment=0;
        try {
            fragment=compile("fsh",GL_FRAGMENT_SHADER);
            program=glCreateProgram();
            glAttachShader(program,vertex);
            glAttachShader(program,fragment);
            glLinkProgram(program);
            if(glGetProgrami(program,GL_LINK_STATUS)==0)throw new IOException(glGetProgramInfoLog(program));
        } finally {
            glDeleteShader(vertex);
            if(fragment!=0)glDeleteShader(fragment);
        }
        forwardLoc=glGetUniformLocation(program,"VP");
        inverseLoc=glGetUniformLocation(program,"InverseVP");
        aLoc=glGetUniformLocation(program,"A[0]");
        bLoc=glGetUniformLocation(program,"B[0]");
        tintLoc=glGetUniformLocation(program,"Tint[0]");
        depthLoc=glGetUniformLocation(program,"Depth");
        vao=glGenVertexArrays();
        depth=glGenTextures();
    }

    private static void enable(int cap,boolean on) {if(on)glEnable(cap);else glDisable(cap);}

    // Raw GL state is restored before handing control back to Minecraft's state cache.
    private static void illuminate(Framebuffer target) {
        int oldProgram=glGetInteger(GL_CURRENT_PROGRAM),oldVao=glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int read=glGetInteger(GL_READ_FRAMEBUFFER_BINDING), unit=glGetInteger(GL_ACTIVE_TEXTURE);
        boolean test=glIsEnabled(GL_DEPTH_TEST),blend=glIsEnabled(GL_BLEND),cull=glIsEnabled(GL_CULL_FACE);
        int src=glGetInteger(GL_BLEND_SRC_RGB),dst=glGetInteger(GL_BLEND_DST_RGB);
        int srcA=glGetInteger(GL_BLEND_SRC_ALPHA),dstA=glGetInteger(GL_BLEND_DST_ALPHA);
        int eq=glGetInteger(GL_BLEND_EQUATION_RGB),eqA=glGetInteger(GL_BLEND_EQUATION_ALPHA);
        glActiveTexture(GL_TEXTURE0);
        int binding=glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            glBindTexture(GL_TEXTURE_2D,depth);
            if(width!=target.textureWidth || height!=target.textureHeight) {
                width=target.textureWidth; height=target.textureHeight;
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
                glTexImage2D(GL_TEXTURE_2D,0,GL_DEPTH_COMPONENT24,width,height,0,GL_DEPTH_COMPONENT,GL_UNSIGNED_INT,0L);
            }
            // Never sample an attachment of the active draw framebuffer.
            glBindFramebuffer(GL_READ_FRAMEBUFFER,target.fbo);
            glCopyTexSubImage2D(GL_TEXTURE_2D,0,0,0,0,0,width,height);
            glUseProgram(program);
            glBindVertexArray(vao);
            glUniform1i(depthLoc,0);
            glUniformMatrix4fv(forwardLoc,false,vp.get(matrix));
            glUniformMatrix4fv(inverseLoc,false,inverse.get(matrix));
            glUniform4fv(aLoc,lights.start);
            glUniform4fv(bLoc,lights.end);
            glUniform4fv(tintLoc,lights.tint);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_CULL_FACE);
            glEnable(GL_BLEND);
            glBlendEquation(GL_FUNC_ADD);
            glBlendFuncSeparate(GL_ONE_MINUS_DST_COLOR,GL_ONE,GL_ZERO,GL_ONE);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP,0,4,lights.size);
        } finally {
            glBlendFuncSeparate(src,dst,srcA,dstA);
            glBlendEquationSeparate(eq,eqA);
            enable(GL_BLEND,blend);enable(GL_DEPTH_TEST,test);enable(GL_CULL_FACE,cull);
            glBindVertexArray(oldVao);
            glUseProgram(oldProgram);
            glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
            glBindTexture(GL_TEXTURE_2D,binding);
            glActiveTexture(unit);
        }
    }
}
