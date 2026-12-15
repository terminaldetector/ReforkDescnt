package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.weapon.core.DescentMineFire;
import net.minecraft.nbt.NbtCompound;

/** The four player variants float in place after deploying, including in a reloaded cube. */
record MineDeployment(int age, int deployTicks, float radius, int colour) {
    static double velocityScale(int age, int duration) {
        // Linear ease-out from the actual launch velocity. Do not accumulate a long,
        // sub-pixel drift and keep performing movement queries for 90 seconds.
        int remaining = duration - age;
        return remaining <= 0 ? 0 : remaining / (remaining + 1.0);
    }

    static MineDeployment read(NbtCompound tag, float damage, int life) {
        if (tag.contains("deployment", 10)) {
            var data=tag.getCompound("deployment");
            float radius=data.getFloat("distance");
            if (Float.isFinite(radius) && radius>0 && radius<=8) {
                return new MineDeployment(Math.clamp(data.getInt("age"),0,1800),
                        Math.clamp(data.getInt("ticks"),0,40),radius,data.getInt("colour") & 0xffffff);
            }
        }
        // Older saves wrote mesh and remaining life only. Damage disambiguates
        // the two 70-point variants using their old 45s and 90s lifetimes/scale.
        boolean generic=tag.getFloat("scale") < 1.125f;
        if (!generic) for (var type: DescentMineFire.Kind.values()) if (damage==type.splash)
            return new MineDeployment(Math.clamp(1800L-life,0,1800),14,type.proxRadius,type.color);
        return new MineDeployment(Math.clamp(900L-life,0,900),16,3.5f,0xB36BFF);
    }

    void write(NbtCompound tag) {
        var data=new NbtCompound();
        data.putInt("age",age);
        data.putInt("ticks",deployTicks);
        data.putFloat("distance",radius);
        data.putInt("colour",colour);
        tag.put("deployment",data);
    }
}
