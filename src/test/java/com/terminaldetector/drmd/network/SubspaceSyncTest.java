package com.terminaldetector.drmd.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SubspaceSyncTest {
    private final Identifier world=Identifier.of("minecraft","overworld");
    private final BlockPos exit=new BlockPos(-300_000,510_000,750_000);

    @AfterEach void disconnect(){SubspaceSync.receive(null);}

    private void deliver(SubspaceSync.View view, BlockPos origin){
        deliver(view,origin,0);
    }

    private void deliver(SubspaceSync.View view, BlockPos origin, int phase){
        var data=new RegistryByteBuf(Unpooled.buffer(),DynamicRegistryManager.EMPTY);
        try {
            var sent=new SubspaceSync.Snapshot(world,view,origin,phase);
            SubspaceSync.Snapshot.CODEC.encode(data,sent);
            var got=SubspaceSync.Snapshot.CODEC.decode(data);
            assertEquals(sent,got);
            assertEquals(0,data.readableBytes());
            SubspaceSync.receive(got);
        } finally { data.release(); }
    }

    private boolean local(double x,double y,double z){
        return SubspaceSync.inside(world,exit.getX()+x,exit.getY()+y,exit.getZ()+z);
    }

    @Test void rasterTracksPhysicalBoundsEvenDuringMovingObjective(){
        deliver(new SubspaceSync.View(true,true,true,false,false,false,exit.add(6,8,36),3),exit);
        assertTrue(local(-18,-12,-3));
        assertTrue(local(18.99,14.99,48.99));
        assertFalse(local(19,0,0));
        assertFalse(local(0,-12.01,0));
        assertFalse(local(0,0,49));
        assertFalse(SubspaceSync.inside(Identifier.of("minecraft","the_end"),exit.getX(),exit.getY(),exit.getZ()));
    }

    @Test void repairedGateExitAndDisconnectDoNotLeaveWireframeOn(){
        var broken=new SubspaceSync.View(true,true,true,true,true,false,exit,7);
        deliver(broken,exit);
        assertTrue(local(0,0,2));
        deliver(new SubspaceSync.View(true,true,true,true,true,true,exit.add(-32,0,27),6),null);
        assertFalse(local(0,0,2));
        deliver(broken,exit);
        SubspaceSync.receive(null);
        assertFalse(local(0,0,2));
    }

    @Test void phaseFollowsOnlyTheCurrentRouteWithoutChangingObjectives(){
        var v=new SubspaceSync.View(true,true,false,false,false,false,exit.add(-12,6,17),2);
        for (int phase : new int[]{0, 1, 57, 100, 0, 73}) {
            deliver(v,exit,phase);
            assertEquals(phase,SubspaceSync.phase(world));
            assertEquals(v,SubspaceSync.current(world));
            assertEquals(0,SubspaceSync.phase(Identifier.of("minecraft","the_end")));
        }
        deliver(v,null);
        assertEquals(0,SubspaceSync.phase(world));
        deliver(v,exit,100);
        SubspaceSync.receive(null);
        assertEquals(0,SubspaceSync.phase(world));
    }

    @Test void rejectsInvalidIntensityAndRemoteSky(){
        assertThrows(IllegalArgumentException.class,()->new SubspaceSync.Snapshot(world,SubspaceSync.NONE,null,1));
        var data=new RegistryByteBuf(Unpooled.buffer(),DynamicRegistryManager.EMPTY);
        try {
            data.writeIdentifier(world);
            data.writeByte(1|2|64);
            data.writeByte(2);
            for(int i=0;i<3;i++)data.writeInt(i);
            data.writeByte(101);
            for(int i=0;i<3;i++)data.writeInt(i);
            assertThrows(IllegalArgumentException.class,()->SubspaceSync.Snapshot.CODEC.decode(data));
        } finally { data.release(); }
    }
}
