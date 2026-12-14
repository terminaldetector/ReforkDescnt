package com.terminaldetector.drmd.world.level;

import net.minecraft.nbt.NbtCompound;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LunarDebrisBeltTest {
    @Test void onlyTheBreachPublishesAndReloadDoesNotRespawnRetiredTracks() {
        var state=new ArchonReactor.State();
        state.sever(3,100);
        assertFalse(state.reserveDebris(63));
        state.advance(700);
        var event=state.failure(42,PlanetScale.LIGHT);
        var ids=new HashSet<UUID>();
        int edge=PlanetScale.LIGHT.moonEdge();
        for(int i=0;i<LunarDebrisBelt.COUNT;i++) {
            assertTrue(ids.add(LunarDebrisBelt.id(event.eventId(),i)));
            var p=LunarDebrisBelt.pose(event.eventId(),event.tick(),edge,i,1100);
            var q=LunarDebrisBelt.pose(event.eventId(),event.tick(),edge,i,1101);
            var at=p.centre();
            assertTrue(PlanetScale.LIGHT.moonDepth(at.x,at.y,at.z)<-LunarDebrisBelt.radius(i));
            assertTrue(p.velocity().distanceTo(q.centre().subtract(at).multiply(20))<.001);
            if (i%2!=0) assertTrue(state.reserveDebris(i));
        }
        var saved=state.writeNbt(new NbtCompound(),null);
        var restored=ArchonReactor.State.read(saved,null);
        assertEquals(event,restored.failure(42,PlanetScale.LIGHT));
        for (int i=0;i<LunarDebrisBelt.COUNT;i++) assertEquals(i%2==0,restored.reserveDebris(i));
        assertEquals(-1L,restored.beltMask);
        saved.putInt("lunarBeltMask",1);
        assertFalse(ArchonReactor.State.read(saved,null).writable());
    }
}
