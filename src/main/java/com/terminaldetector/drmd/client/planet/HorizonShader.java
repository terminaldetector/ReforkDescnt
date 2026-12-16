package com.terminaldetector.drmd.client.planet;

import com.terminaldetector.drmd.forge.client.rendering.v1.CoreShaderRegistrationCallback;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;

/** Camera-current radial projection of world-anchored source vertices; GPU geometry stays cached. */
public final class HorizonShader {
    private static ShaderProgram program;
    private static final String[] OPACITY = names("OrbitalOpacity", HorizonOrbitalHandoff.UNIFORM_VECTORS);
    private static final String[] SHIFTS = names("OrbitalPixelShift", HorizonOrbitalPixelSnap.COMPONENTS / 4);
    private static String[] names(String field, int count) {
        String[] result = new String[count];
        for (int i = 0; i < count; i++) result[i] = field + "[" + i + "]";
        return result;
    }
    private HorizonShader() {}
    public static void register() {
        CoreShaderRegistrationCallback.EVENT.register(context->context.register(
                Identifier.of("drmd","horizon_world"),VertexFormats.POSITION_TEXTURE_COLOR,shader->program=shader));
    }
    public static ShaderProgram program() { return program; }
    public static void position(float x,float y,float z,float inner,float reach) {
        if(program==null) return;
        program.getUniform("FieldOriginDelta").set(x,y,z);
        program.getUniform("InnerRadius").set(inner);
        program.getUniform("FieldReach").set(reach);
        program.getUniform("FieldOuterRadius").set(HorizonExtent.outerRadius());
        com.terminaldetector.drmd.client.presentation.Ps1WorldFog.uniforms(program);
    }

    /** Exactly the same immutable frame mask is supplied to colour and cloud semantic draws. */
    public static void orbitalMask(ShaderProgram shader,float[] values) {
        if(values.length!=HorizonOrbitalHandoff.MAX_MASKS)throw new IllegalArgumentException("orbital shader mask length");
        for(int i=0;i<HorizonOrbitalHandoff.UNIFORM_VECTORS;i++) {
            var uniform=shader.getUniform(OPACITY[i]);
            if(uniform==null)throw new IllegalStateException("missing orbital shader uniform "+i);
            int at=i*4;uniform.set(values[at],values[at+1],values[at+2],values[at+3]);
        }
    }

    /** Bounded per-object NDC offsets. Reset every draw, including neutral Native/Debug passes. */
    public static void orbitalPixelShift(ShaderProgram shader,float[] shifts) {
        if(shifts.length!=HorizonOrbitalPixelSnap.COMPONENTS)throw new IllegalArgumentException("orbital pixel shift length");
        for(int i=0;i<8;i++) {
            var uniform=shader.getUniform(SHIFTS[i]);
            if(uniform==null)throw new IllegalStateException("missing orbital pixel shift uniform "+i);
            int at=i*4;uniform.set(shifts[at],shifts[at+1],shifts[at+2],shifts[at+3]);
        }
    }

    /** The limb is evaluated only on the Earth geometry, in source coordinates. */
    static void atmosphere(double eyeY, float skyAngle, boolean continuum,
                           HorizonChart chart, net.minecraft.util.math.Vec3d eye) {
        if (program == null) return;
        var world = net.minecraft.client.MinecraftClient.getInstance().world;
        var air = com.terminaldetector.drmd.client.sky.RegionalCloudRenderer.ambient(world);
        float density = com.terminaldetector.drmd.client.sky.RegionalCloudRenderer.haze(world);
        program.getUniform("WeatherAir").set((float)air.x,(float)air.y,(float)air.z,density);
        float strength = continuum ? HorizonExtent.airglow(eyeY) : 0f;
        double angle = skyAngle * 2 * Math.PI;
        program.getUniform("EarthLimb").set(strength, (float) -Math.sin(angle), (float) Math.cos(angle));
        var chartEye = program.getUniform("ChartEye");
        if (chart == null) chartEye.set(0f,0f,0f,0f);
        else chartEye.set((float)eye.x,(float)(eye.y-chart.scale().earthCenterY()),(float)eye.z,
                (float)(chart.face().sign()*(chart.face().axis()+1)));
    }
}
