package com.terminaldetector.drmd.world.geometry;

import net.minecraft.block.Block;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.PillarBlock;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import static org.junit.jupiter.api.Assertions.*;

class HybridOwnershipTest {
    static class ModLog extends PillarBlock {
        ModLog(Settings settings) { super(settings); }
    }
    static class ModLeaves extends LeavesBlock {
        ModLeaves(Settings settings) { super(settings); }
    }
    abstract static class Machine extends PillarBlock implements BlockEntityProvider {
        Machine(Settings settings) { super(settings); }
    }

    @Test void candidateTypesNeedNoTagBindingButMachinesCannotBecomeLogs() {
        assertTrue(HybridOwnership.ordinaryTree("forest",ModLog.class));
        assertTrue(HybridOwnership.ordinaryTree("forest",ModLeaves.class));
        assertTrue(HybridOwnership.ordinaryTree("minecraft",PillarBlock.class));
        assertFalse(HybridOwnership.ordinaryTree("create",ModLog.class));
        assertFalse(HybridOwnership.ordinaryTree("copycat",Machine.class));
        assertFalse(HybridOwnership.ordinaryTree("forest",Block.class));
    }

    @Test void virtualContraptionAndPonderPackagesHaveExactBoundaries() {
        assertTrue(HybridOwnership.createPackage("com.simibubi.create.content.contraptions.render.VirtualRenderWorld"));
        assertTrue(HybridOwnership.createPackage("net.createmod.ponder.foundation.PonderWorld"));
        assertFalse(HybridOwnership.createPackage("com.simibubi.createtrees.ForestWorld"));
        assertFalse(HybridOwnership.createPackage("net.minecraft.server.world.ServerWorld"));
    }

    @Test void aMovingInterfacePinsTheSeamWithoutHidingGroundBehindTheMechanism() {
        var cells=new ArrayList<>(Collections.nCopies(27,HybridMesh.Block.AIR));
        cells.set(13,new HybridMesh.Block(-1,true,false,true));
        cells.set(14,HybridTerrain.DYNAMIC_ANCHOR);
        var mesh=new HybridMesh(new HybridMesh.Neighbourhood(cells));
        assertTrue(mesh.faces().stream().anyMatch(f->f.direction()==5));
        for(int y=0;y<=4;y++)for(int z=0;z<=4;z++)
            assertEquals(new HybridMesh.Point(1,y*.25,z*.25),mesh.vertex(4,y,z));
    }
}
