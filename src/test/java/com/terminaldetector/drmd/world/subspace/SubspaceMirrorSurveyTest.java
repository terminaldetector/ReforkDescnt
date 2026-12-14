package com.terminaldetector.drmd.world.subspace;

import net.minecraft.nbt.NbtCompound;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static com.terminaldetector.drmd.world.subspace.SubspaceMirrorSurvey.*;
import static org.junit.jupiter.api.Assertions.*;

class SubspaceMirrorSurveyTest {
    @Test void onlyTheThreePhysicalMirrorWallsCount() {
        int west=0,east=0,back=0;
        for(var cell:SubspaceLayout.cells()) {
            int face=face(cell.x(),cell.y(),cell.z());
            assertEquals(cell.kind().mirror(),face!=0);
            if(face==WEST)west++;
            if(face==EAST)east++;
            if(face==BACK)back++;
        }
        assertEquals(25,west);
        assertEquals(25,east);
        assertEquals(25,back);
        assertEquals(0,face(10,0,28));
        assertEquals(0,face(7,0,31));
    }

    @Test void scansArePersonalIdempotentAndResumeFromDistinctFaces() {
        var pilot=UUID.randomUUID();
        var crew=UUID.randomUUID();
        var survey=new SubspaceMirrorSurvey();
        assertEquals(0,survey.phase(pilot));
        assertTrue(survey.record(pilot,BACK));
        assertFalse(survey.record(pilot,BACK));
        assertEquals(33,survey.phase(pilot));
        assertEquals(0,survey.phase(crew));
        assertTrue(survey.record(pilot,WEST));
        var restored=new SubspaceMirrorSurvey();
        var tag=survey.write();
        tag.putByte(crew.toString(),(byte)127);
        restored.read(tag,Set.of(pilot,crew));
        assertEquals(0,restored.phase(crew));
        assertEquals(66,restored.phase(pilot));
        assertFalse(restored.record(pilot,WEST));
        assertTrue(restored.record(pilot,EAST));
        assertEquals(100,restored.phase(pilot));
        assertThrows(IllegalArgumentException.class,()->restored.record(crew,EAST|WEST));
        restored.read(restored.write(),Set.of(crew));
        assertEquals(0,restored.count(pilot));
        restored.read(new NbtCompound(),Set.of(pilot));
        assertEquals(0,restored.phase(pilot));
    }
}
