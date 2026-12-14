package com.terminaldetector.drmd;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.entity.model.DroneAirframe;
import com.terminaldetector.drmd.entity.model.DroneModuleRig;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DroneModuleRigTest {
    @Test void everyRoleAndItsRecessedSocketsFitTheSameFiveMovingBodies(){
        int broken=DroneModuleRig.valid(-1);
        for(var role:AiRole.values())for(int state:new int[]{0,broken}){
            var airframe=DroneAirframe.forRole(role);
            var rig=DroneModuleRig.get(role,null,state);
            var wreck=rig.wreck(1);
            assertEquals(5,wreck.segments().size());
            assertEquals(rig.mass,wreck.segments().stream().mapToDouble(s->s.mass()).sum(),1e-8);
            for(var joint:wreck.joints()){
                var p=wreck.segments().get(joint.second()).restPosition();
                assertEquals(0,p.plus(joint.secondAnchor()).minus(joint.firstAnchor()).length(),1e-8);
            }
            for(int i=0;i<5;i++){
                var s=wreck.segments().get(i);var c=s.restPosition();var h=s.halfExtents();
                for(boolean near:new boolean[]{false,true}){
                    var panels=airframe.surfaces(i,near,state);
                    assertFalse(panels.isEmpty());
                    for(var surface:panels)for(var v:surface.face().vertices()){
                        assertTrue(Math.abs(v.x()-c.x())<=h.x()+1e-5&&Math.abs(v.y()-c.y())<=h.y()+1e-5
                            &&Math.abs(v.z()-c.z())<=h.z()+1e-5,role+" "+s.id()+" "+v);
                        assertTrue(v.x()*v.x()+v.y()*v.y()+v.z()*v.z()<=.45*.45);
                    }
                }
            }
        }
    }

    @Test void losingPortOnlyRecessesThatBayInTheBankedActorAndItsWreck(){
        int port=DroneModuleRig.PORT;
        int damaged=DroneModuleRig.change(0,port,100);
        assertEquals(damaged,DroneModuleRig.valid(damaged));
        var live=DroneModuleRig.get(AiRole.SUPPORT,null,0);
        var broken=DroneModuleRig.get(AiRole.SUPPORT,null,damaged);
        var q=new Quat(0,0,1,0); // 180 degrees bank. Port is now at positive world X.
        var centre=new Vec3d(23,70243,-19);
        var hit=live.trace(centre.add(.6,0,1),centre.add(.6,0,-1),centre,q,2).orElseThrow();
        assertEquals(port,live.module(DroneModuleRig.local(hit,centre,q,2),null));
        assertTrue(broken.trace(centre.add(.6,0,1),centre.add(.6,0,-1),centre,q,2).isEmpty());
        assertTrue(broken.trace(centre.add(-.6,0,1),centre.add(-.6,0,-1),centre,q,2).isPresent());
        assertTrue(broken.mass<live.mass);
        assertSame(live,DroneModuleRig.get(AiRole.SUPPORT,null,DroneModuleRig.change(damaged,port,-48)));
    }
}
