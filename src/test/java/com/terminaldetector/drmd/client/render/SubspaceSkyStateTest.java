package com.terminaldetector.drmd.client.render;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SubspaceSkyStateTest {
    @Test void onlyTheThreeWallsReflectTheEnvironment() {
        int count=0;
        for (var cell:com.terminaldetector.drmd.world.subspace.SubspaceLayout.cells()) {
            boolean chamber=SubspaceSkyState.chamber(cell.x(),cell.y(),cell.z());
            assertEquals(cell.kind().mirror(),chamber);
            if (chamber) count++;
        }
        assertEquals(75,count);
    }

    @Test void mirrorsAndPausesDoNotSpeedUpTheTransition() {
        var sky=new SubspaceSkyState();
        assertEquals(0f,sky.update(15,0));
        for(int i=1;i<=60;i++){
            float expected=i/60f;
            assertEquals(expected,sky.update(15+i,100),.00001);
            assertEquals(expected,sky.update(15+i,100),.00001);
        }
        assertEquals(.95f,sky.update(78,0),.00001);
        sky.reset();
        assertEquals(.42f,sky.update(79,42),.00001);
    }

    @Test void onlyTheMirrorAlcoveFullyFoldsTheSky() {
        assertEquals(1f,SubspaceSkyState.fold(10.5,.5,28.5));
        assertEquals(0f,SubspaceSkyState.fold(.5,.5,.5));
        assertEquals(0f,SubspaceSkyState.fold(.5,1.5,46.5));
        for(int i=0;i<11;i++)assertTrue(SubspaceSkyState.fold(10.5+i,.5,28.5)>=SubspaceSkyState.fold(11.5+i,.5,28.5));
    }
}
