package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.weapon.core.DescentMineFire;
import com.terminaldetector.drmd.weapon.projectile.ProjectileFramework;
import com.terminaldetector.drmd.weapon.projectile.ProjectileKind;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MineDeploymentTest {
    @Test void settlesOnceWithoutDriftingForTheRemainingLifetime() {
        for (int delay:new int[]{0,1,14,16}) {
            double speed=1;
            for (int tick=1;tick<=1800;tick++) {
                speed*=MineDeployment.velocityScale(tick,delay);
                assertEquals(tick<delay,speed>0);
                if (tick<delay) assertEquals(1-tick/(double)delay,speed,1e-9);
            }
        }
    }

    @Test void allFourVariantsRestoreFromOldAndNewSaves() {
        for (var type:DescentMineFire.Kind.values()) {
            var tag=new NbtCompound();
            tag.putFloat("scale",1.15f);
            var before=new MineDeployment(7,14,type.proxRadius,type.color);
            assertEquals(before,MineDeployment.read(tag,type.splash,1793));
            before.write(tag);
            assertEquals(before,MineDeployment.read(tag,0,100));
            tag.remove("deployment");
            assertEquals(1000,MineDeployment.read(tag,type.splash,800).age());
        }
    }

    @Test void oneImpactDoesNotStartASecondBlastCallback() {
        var config=ProjectileFramework.config(ProjectileKind.PROXIMITY_MINE,null,Vec3d.ZERO,new Vec3d(0,1,0));
        assertTrue(config.worldBlast);
        assertNull(config.onHit);
    }
}
