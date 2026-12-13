package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.physics.collision.BodyBounds;
import com.terminaldetector.drmd.physics.collision.CompoundCollider;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ColliderOrderTest {
    // The solver resolves equal-time impacts in traversal order. Preserve that order
    // even for coincident centres and negative, high or fractional coordinates.
    private static void reference(List<BodyBounds> boxes,List<Integer> ids,List<BodyBounds> out) {
        if (ids.size()==1) {out.add(boxes.get(ids.getFirst()));return;}
        var region=ids.stream().map(boxes::get).reduce(BodyBounds::union).orElseThrow();
        Vec3 size=region.max().minus(region.min());
        int axis=size.x()>=size.y()&&size.x()>=size.z()?0:size.y()>=size.z()?1:2;
        ids.sort(Comparator.<Integer>comparingDouble(i->BodyBounds.component(boxes.get(i).centre(),axis)).thenComparingInt(i->i));
        reference(boxes,ids.subList(0,ids.size()/2),out);
        reference(boxes,ids.subList(ids.size()/2,ids.size()),out);
    }

    @Test void deterministicOrderMatchesRecursiveMedianOnUnevenSplits() {
        var random=new Random(37);
        for(int count:new int[]{1,2,3,13,64,1025}) {
            var boxes=new ArrayList<BodyBounds>();
            var ids=new ArrayList<Integer>();
            for(int i=0;i<count;i++) {
                var c=new Vec3(random.nextInt(9)-5,523200+random.nextInt(7),random.nextInt(3));
                var extent=new Vec3(.0625*(1+i%4),.125,.5);
                boxes.add(new BodyBounds(c.minus(extent),c.plus(extent)));ids.add(i);
            }
            var expected=new ArrayList<BodyBounds>();
            reference(boxes,ids,expected);
            var actual=new CompoundCollider(boxes);
            var all=actual.query(actual.bounds().orElseThrow());
            assertEquals(count,all.size());
            for(int i=0;i<count;i++)assertSame(expected.get(i),all.get(i));
            for(var sample:boxes.subList(0,Math.min(count,24)))
                assertEquals(expected.stream().filter(sample::intersects).toList(),actual.query(sample));
        }
    }
}
