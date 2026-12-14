package com.terminaldetector.drmd.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IntelSyncTest {
    private final Identifier world = Identifier.of("minecraft","overworld");
    private final Identifier other = Identifier.of("minecraft","the_end");
    private final BlockPos herald = new BlockPos(-175, -25000, 29);
    private final IntelSync.Note gate = new IntelSync.Note("gate", new BlockPos(7000,523287,-925),
            herald,"miners","smith",83012);

    @AfterEach void close() { IntelSync.receive(null); }

    private void deliver(IntelSync.Note babel, IntelSync.Note expedition) {
        deliver(babel,expedition,null);
    }

    private void deliver(IntelSync.Note babel, IntelSync.Note expedition, IntelSync.Note orbital) {
        var workshop=new IntelSync.Note("line_feed",herald.up(),herald,"engineers","herald",512);
        var archive = new IntelSync.Note("live_dock",new BlockPos(5,410221,16),herald,"archive","archive",788);
        var packet = new IntelSync.Snapshot(new IntelSync.View(babel, expedition, orbital, workshop, java.util.List.of(archive)));
        var b = new RegistryByteBuf(Unpooled.buffer(),DynamicRegistryManager.EMPTY);
        try {
            IntelSync.Snapshot.CODEC.encode(b,packet);
            var copy = IntelSync.Snapshot.CODEC.decode(b);
            assertEquals(packet,copy);
            assertEquals(0,b.readableBytes());
            IntelSync.receive(copy);
        } finally { b.release(); }
    }

    @Test void personalPinIsScopedToWorldAndSession() {
        deliver(null,gate);
        IntelSync.pin(other,gate,false);
        assertNull(IntelSync.pin(world));
        IntelSync.pin(world,gate,false);
        assertEquals(new IntelSync.Pin(gate.target(),false),IntelSync.pin(world));
        assertNull(IntelSync.current(other).expedition());
        assertNull(IntelSync.pin(other));
        IntelSync.pin(world,gate,true);
        assertEquals(new IntelSync.Pin(herald,true),IntelSync.pin(world));
        IntelSync.pin(world,gate,true);
        assertNull(IntelSync.pin(world));
        IntelSync.pin(world,gate,true);
        close();
        assertNull(IntelSync.current(world).expedition());
        deliver(null,gate);
        assertNull(IntelSync.pin(world));
    }

    @Test void newReportsDoNotSilentlyRedirectThePlayer() {
        var babel = new IntelSync.Note("relay",herald.up(),herald,"miners","herald",92211);
        deliver(null,gate);
        IntelSync.pin(world,gate,false);
        deliver(babel,gate);
        assertTrue(IntelSync.selected(world,gate,false));
        deliver(babel,new IntelSync.Note("home",herald.down(),herald,"miners","smith",100000));
        assertNull(IntelSync.pin(world));
        IntelSync.pin(world,gate,false);
        assertNull(IntelSync.pin(world));
        IntelSync.pin(world,babel,false);
        deliver(null,null);
        assertNull(IntelSync.pin(world));
    }

    @Test void inspectingAPinnedImpactKeepsItsLocationButANewIncidentClearsIt() {
        var pending=new IntelSync.Note("station",gate.target(),herald,"miners","smith",45000,45,23000,false);
        var inspected=new IntelSync.Note("station",gate.target(),herald,"miners","smith",45000,45,23000,true);
        deliver(null,gate,pending);
        IntelSync.pin(world,pending,false);
        deliver(null,gate,inspected);
        assertTrue(IntelSync.selected(world,inspected,false));
        var report=new IntelSync.Note("station",gate.target(),herald,"miners","smith",45000,45,23000,true,"offline",75120);
        deliver(null,gate,report);
        assertTrue(IntelSync.selected(world,report,false));
        assertEquals(gate.target(),IntelSync.pin(world).pos());
        deliver(null,gate,new IntelSync.Note("debris",gate.target(),herald,"miners","smith",83000,46,81000,false));
        assertNull(IntelSync.pin(world));
    }
}
