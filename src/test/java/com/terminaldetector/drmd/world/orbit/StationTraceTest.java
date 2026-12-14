package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.network.BeltCatalogueSync.StationPose;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem.BeltStationFrame;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class StationTraceTest {
    @Test void physicalReceiptsKeepIndependentPosesAndRejectDuplicates() {
        var parts=new ArrayList<StationTrace>();
        var sector=OrbitalBeltSector.LASER_DOCK;
        var dimension=Identifier.ofVanilla("overworld");
        for(int member=-1;member<=sector.maxMember();member++){
            if(member>0 && member<=BeltArcMember.COUNT)continue;
            var frame=new BeltStationFrame(160,sector.poseAt(500+member,160));
            parts.add(new StationTrace(new UUID(0,member),member,frame,1<<(member+1)));
        }
        assertEquals(19,parts.size());
        var packet=new StationPose(dimension,Optional.empty(),parts,9);
        var data=new RegistryByteBuf(Unpooled.buffer(),DynamicRegistryManager.EMPTY);
        try {
            StationPose.CODEC.encode(data,packet);
            assertTrue(data.readableBytes()<3000);
            assertEquals(packet,StationPose.CODEC.decode(data));
            assertFalse(data.isReadable());
        }finally{data.release();}
        var dock=parts.get(1);
        assertThrows(IllegalArgumentException.class,()->new StationPose(dimension,Optional.empty(),List.of(dock,dock),0));
        assertThrows(IllegalArgumentException.class,()->new StationTrace(dock.id(),1,dock.frame(),-1));
        assertThrows(IllegalArgumentException.class,()->new StationPose(dimension,Optional.empty(),parts,16));
    }

    @Test void ruinsAndMajorFragmentsReuseAnalyticMeshesWithoutClashingWithTheDock() {
        var parts=new ArrayList<StationTrace>();
        var sector=OrbitalBeltSector.LASER_DOCK;
        var frame=new BeltStationFrame(6,sector.poseAt(1,6));
        var slots=new java.util.HashSet<Integer>();
        for(int member=-1;member<=sector.maxMember();member++)
            if (member<=0 || member>BeltArcMember.COUNT)
                parts.add(new StationTrace(new UUID(0,member),member,frame,-1));
        for(var node:OrbitalBeltSector.values()) {
            if(node==sector)continue;
            var receipt=new StationTrace(new UUID(1,node.ordinal()),StationTrace.ruinMember(node,0),frame,-1);
            assertEquals(node.ordinal(),receipt.ruinMesh());
            assertTrue(slots.add(receipt.ruinMesh()));
            parts.add(receipt);
        }
        for(var fragment:CitadelFragment.ALL){
            var receipt=new StationTrace(new UUID(2,fragment.ordinal()),
                    StationTrace.ruinMember(fragment.sector,fragment.member),frame,-1);
            assertEquals(fragment.mesh(),receipt.ruinMesh());
            assertTrue(slots.add(receipt.ruinMesh()));
            parts.add(receipt);
        }
        assertEquals(StationTrace.LIMIT,parts.size());
        var packet=new StationPose(Identifier.ofVanilla("overworld"),Optional.of(frame),parts,0);
        var buf=new RegistryByteBuf(Unpooled.buffer(),DynamicRegistryManager.EMPTY);
        try {
            StationPose.CODEC.encode(buf,packet);
            assertEquals(packet,StationPose.CODEC.decode(buf));
            assertFalse(buf.isReadable());
        } finally {buf.release();}
    }

    @Test void unloadedBodyKeepsItsLastMaterialOriginAndStopsDrifting() {
        var frame=new BeltStationFrame(600,OrbitalBeltSector.LASER_DOCK.poseAt(728,600));
        var tag=new NbtCompound();
        StationTrace.write(tag,"part",frame);
        var loaded=StationTrace.read(tag,"part");
        assertNotNull(loaded);
        assertEquals(frame.pose().centre(),loaded.sample(90000).centre());
        assertEquals(frame.pose().rotation(),loaded.sample(90000).rotation());
        assertNotEquals(frame.sample(605).centre(),loaded.sample(605).centre());
        assertSame(loaded,StationTrace.freeze(loaded));
        tag.getCompound("part").putDouble("qw",Double.NaN);
        assertNull(StationTrace.read(tag,"part"));
        assertNull(StationTrace.read(tag,"legacy"));
    }

    @Test void damageSlicesUseTheLocalAxisOfEachDesign(){
        int spans=StationTrace.slices(new BlockPos(0,15,0),true)|StationTrace.slices(new BlockPos(6,15,0),true);
        assertEquals(5,spans);
        assertEquals(0,spans&StationTrace.slices(new BlockPos(4,15,0),true));
        assertEquals(1<<24,StationTrace.slices(new BlockPos(6,49,0),false));
        assertEquals(1<<30,StationTrace.slices(new BlockPos(90,0,0),true));
    }
}
