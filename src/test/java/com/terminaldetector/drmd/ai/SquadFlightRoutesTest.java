package com.terminaldetector.drmd.ai;

import com.terminaldetector.drmd.ai.BoundedFlightPath.Cell;
import com.terminaldetector.drmd.ai.SquadFlightRoutes.Request;
import com.terminaldetector.drmd.hyrender.core.GeometryChanges;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SquadFlightRoutesTest {
    private static final Vec3d START=new Vec3d(-11.5,80_000.5,20.5);
    private static final Vec3d END=START.add(2,0,0);
    private static final UUID TARGET=new UUID(0,42);
    private static final List<Cell> PATH=List.of(new Cell(0,0,0),new Cell(0,1,0),new Cell(0,2,0),
            new Cell(0,3,0),new Cell(0,4,0),new Cell(1,4,0),new Cell(2,4,0),
            new Cell(2,3,0),new Cell(2,2,0),new Cell(2,1,0),new Cell(2,0,0));
    private static final SquadFlightRoutes.Bounds BOUNDS=SquadFlightRoutes.Bounds.of(START,END,START,PATH,3);
    private final GeometryChanges changes=new GeometryChanges();
    private final SquadFlightRoutes routes=new SquadFlightRoutes();
    private final Request lead=pilot(1),wing=pilot(2);
    private static Request pilot(int id){return new Request(new UUID(0,id),5,TARGET,true,START,END,1,1);}
    private SquadFlightRoutes.Trail find(long tick){return routes.find(wing,tick,0,r->true);}

    @Test void oneSearchAndStaggeredEntryForMatchingPilots() {
        var trail=routes.begin(lead,10,START,changes.subscribe());
        assertSame(trail,find(11));
        assertFalse(trail.open(11));
        assertTrue(trail.path().isEmpty());
        routes.publish(trail,12,PATH,BOUNDS,.25);
        assertFalse(find(15).open(15));
        assertTrue(find(16).open(16));
        assertEquals(PATH,find(16).path());
        trail.entered(16,.5);
        assertFalse(find(16).open(16));
        assertTrue(find(18).open(18));
        assertNull(find(61));
    }

    @Test void routeNeverUpdatesRadioFixOrLeaksBetweenTeamsAndPortalFrames() {
        var trail=routes.begin(lead,10,START,changes.subscribe());
        routes.publish(trail,12,PATH,BOUNDS,.25);
        assertNull(routes.find(lead,16,0,r->true));
        assertNull(routes.find(wing,16,0,r->false));
        assertNull(routes.find(wing,16,10,r->true));
        assertNull(routes.find(new Request(wing.pilot(),5,TARGET,false,START,END,1,1),16,0,r->true));
        assertNull(routes.find(new Request(wing.pilot(),5,TARGET,true,START,END.add(.1,0,0),1,1),16,0,r->true));
        assertNull(routes.find(new Request(wing.pilot(),5,lead.pilot(),true,START,END,1,1),16,0,r->true));
        assertNull(routes.find(new Request(wing.pilot(),5,TARGET,true,START.add(0,4,0),END,1,1),16,0,r->true));
        assertNull(routes.find(new Request(wing.pilot(),5,TARGET,true,START,END,1,1.5),16,0,r->true));
        assertSame(trail,find(16));
        routes.forget(lead.pilot());
        assertNull(find(17));
    }

    @Test void roofEditsInvalidateEvenOffAxisDetoursDuringAndAfterSearch() {
        var trail=routes.begin(lead,10,START,changes.subscribe());
        changes.changed(-11,80_004,20);
        routes.publish(trail,11,PATH,BOUNDS,.5);
        assertNull(find(13));
        trail=routes.begin(lead,20,START,changes.subscribe());
        routes.publish(trail,21,PATH,BOUNDS,.5);
        changes.changed(-11,80_100,20);
        assertSame(trail,find(23));
        changes.changed(-11,80_004,20);
        assertNull(find(24));
        assertNull(find(25));
    }

    @Test void stalledAndCancelledLeadersCannotBlockOrOverwriteReplacements() {
        var stalled=routes.begin(lead,10,START,changes.subscribe());
        assertNull(find(23));
        var replacement=routes.begin(lead,23,START,changes.subscribe());
        routes.publish(stalled,24,PATH,BOUNDS,.5);
        routes.abandon(stalled);
        assertSame(replacement,find(24));
        routes.abandon(replacement);
        assertNull(find(25));
    }
}
