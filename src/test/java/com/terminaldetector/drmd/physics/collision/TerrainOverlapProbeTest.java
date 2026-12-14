package com.terminaldetector.drmd.physics.collision;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import org.junit.jupiter.api.Test;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class TerrainOverlapProbeTest {
    @Test void firstSolidAndNormalMatchTheOriginalOrientedQueryAcrossSeams() {
        var random = new Random(4567);
        var cells = new ArrayList<CompoundCollider.Cell>();
        for (int i=0; i<256; i++)
            if (i%5!=0) cells.add(new CompoundCollider.Cell(i&7, i>>>6, i>>>3&7));
        var group = CompoundCollider.sections(List.of(CompoundCollider.cells(cells.subList(0,99)),
                CompoundCollider.cells(cells.subList(99,cells.size()))));
        var pos = new Vec3(-384320.5, 80161.5, 163841.125);
        var com = new Vec3(3.5, 2, 4);
        int hits=0;
        for (int step=0; step<40; step++) {
            var inverse=step==0 ? Quat.IDENTITY : new Quat(random.nextDouble(),random.nextDouble(),
                    random.nextDouble(),random.nextDouble()).normalized();
            var probe=new TerrainOverlapProbe(inverse,pos,com);
            for(int i=0;i<128;i++) {
                var min=pos.plus(new Vec3(random.nextInt(-80,80), random.nextInt(-64,64), random.nextInt(-80,80)).scaled(.0625));
                var max=min.plus(new Vec3(.125,.0625,.75));
                var world=new BodyBounds(min,max);
                var obstacle=new OrientedBox(inverse.rotate(world.centre().minus(pos)).plus(com),world.half(),inverse);
                probe.section(group);
                probe.visit(min.x(),min.y(),min.z(),max.x(),max.y(),max.z());
                BodyBounds hit=null;
                for(var leaf:group.query(obstacle.bounds())) {
                    var contact=OrientedBox.axisAligned(leaf).contact(obstacle,0).orElse(null);
                    if(contact==null || contact.penetration()<=1e-6) continue;
                    hit=leaf;
                    hits++;
                    assertEquals(contact.normal(),probe.normal());
                    assertEquals(world,probe.world());
                    break;
                }
                assertSame(hit,probe.solid());
                assertEquals(hit!=null,probe.hit());
            }
        }
        assertTrue(hits>500 && hits<4000);
    }

    @Test void tangentAndSubThresholdContactDoNotMaskALaterHit() {
        var origin=new Vec3(0,0,0);
        var probe=new TerrainOverlapProbe(Quat.IDENTITY,origin,origin);
        probe.section(CompoundCollider.cells(List.of(new CompoundCollider.Cell(0,0,0))));
        for(double gap:new double[]{0,1e-6,-.9e-6}) {
            probe.visit(1+gap,0,0,2,1,1);
            assertFalse(probe.hit());
        }
        probe.visit(1-1.1e-6,0,0,2,1,1);
        assertTrue(probe.hit());
        probe.visit(0,.8,0,1,2,1);
        assertEquals(-1,probe.normal().x());
    }
}
