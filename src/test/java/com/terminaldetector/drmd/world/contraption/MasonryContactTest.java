package com.terminaldetector.drmd.world.contraption;

import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.hyrender.core.RigidMaterial;
import org.junit.jupiter.api.Test;
import com.terminaldetector.drmd.physics.collision.BodyTopology;
import com.terminaldetector.drmd.physics.collision.BodyTopology.Cell;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import static org.junit.jupiter.api.Assertions.*;

class MasonryContactTest {
    @Test void projectedQuarterPatchesUseTheSameTangentsOnBothSidesOfEverySeam() {
        for (int x=0; x<4; x++) for (int y=0; y<4; y++) for (int z=0; z<4; z++) {
            long mask = MicroGrid.set(0L,x,y,z);
            for (int sign : new int[]{-1, 1}) {
                int edge = sign < 0 ? 0 : 3;
                assertEquals(x==edge ? 1<<(4*y+z) : 0, MasonryContact.face(mask,sign,0,0));
                assertEquals(y==edge ? 1<<(4*z+x) : 0, MasonryContact.face(mask,0,sign,0));
                assertEquals(z==edge ? 1<<(4*y+x) : 0, MasonryContact.face(mask,0,0,sign));
            }
        }
    }

    @Test void seamUsesActualOverlapAndBondTypeRatherThanTotalMass() {
        long lower = MicroGrid.build((x,y,z) -> y < 3 || x < 2);
        int top = MasonryContact.face(lower,0,1,0);
        assertEquals(8, Integer.bitCount(top));
        assertTrue(MasonryContact.holds(Integer.bitCount(top)/16.0, 1, false));
        long upper = MicroGrid.build((x,y,z) -> y > 0 || x >= 2);
        assertEquals(0, top & MasonryContact.face(upper,0,-1,0));
        assertTrue(MasonryContact.holds(2.0/16,1,true));
        assertFalse(MasonryContact.holds(2.0/16,1,false));
        assertFalse(MasonryContact.holds(1.0/16,1,true));
        assertFalse(MasonryContact.holds(0,0,true));
    }

    @Test void timberSplintersBeforeMasonryWhileContinuousConcreteBondsWithOnePatch() {
        long one = MicroGrid.set(0,0,3,0);
        long two = MicroGrid.set(one,1,3,0);
        long three = MicroGrid.set(two,2,3,0);
        long full = MicroGrid.FULL;
        assertTrue(MasonryContact.bonded(one,full,0,1,0,RigidMaterial.CONCRETE,true));
        assertFalse(MasonryContact.bonded(one,full,0,1,0,RigidMaterial.MASONRY,true));
        assertFalse(MasonryContact.bonded(two,full,0,1,0,RigidMaterial.TIMBER,true));
        assertTrue(MasonryContact.bonded(three,full,0,1,0,RigidMaterial.TIMBER,true));
        for (var material : RigidMaterial.values()) {
            assertFalse(MasonryContact.bonded(three,full,0,1,0,material,false));
            assertFalse(MasonryContact.bonded(full,three,0,-1,0,material,false));
        }
    }

    @Test void partialFootprintIsClippedWithoutRoundingToWholePatches() {
        int left = 0x3333;
        assertEquals(0, MasonryContact.clipped(left,.5,0,1,1));
        assertEquals(.25, MasonryContact.clipped(left,0,.5,1,1));
        double post = MasonryContact.clipped(left,7./16,7./16,9./16,9./16);
        assertEquals(2./256, post);
        assertTrue(MasonryContact.holds(post,4./256,false));
        assertEquals(1, MasonryContact.clipped(0xffff,-1,-1,2,2));
    }

    @Test void aMissingFaceCannotReplaceARealBridgeOnTheMovingHull() {
        var left = new Cell(0,0,0);
        var right = new Cell(1,0,0);
        var bridge = new Cell(0,1,0);
        var before = Set.of(left,right,bridge,new Cell(1,1,0));
        var removed = Set.of(bridge);
        var after = new HashSet<>(before);
        after.removeAll(removed);
        long cut = MicroGrid.build((x,y,z) -> x != 3);
        BiPredicate<Cell,Cell> contact = (a,b) -> MasonryContact.bonded(
                a.equals(left) ? cut : MicroGrid.FULL, b.equals(left) ? cut : MicroGrid.FULL,
                b.x()-a.x(), b.y()-a.y(), b.z()-a.z(), true);
        assertTrue(BodyTopology.afterRemoval(before, after, removed).detached().isEmpty());
        assertEquals(List.of(Set.of(left)),
                BodyTopology.afterRemoval(before, after, removed, contact, contact).detached());

        var secondBridge = Set.of(new Cell(0,-1,0),new Cell(1,-1,0));
        var twoBridges = new HashSet<>(before);
        twoBridges.addAll(secondBridge);
        after.addAll(secondBridge);
        assertTrue(BodyTopology.afterRemoval(twoBridges, after, removed, contact, contact).detached().isEmpty());

        // Removing a cell that never touched the neighbour must not break a legacy assembly.
        assertTrue(BodyTopology.afterRemoval(Set.of(left,right,bridge), Set.of(bridge,right),
                Set.of(left), contact, contact).detached().isEmpty());
    }
}
