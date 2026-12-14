package com.terminaldetector.drmd.world.subspace;

import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.PlanetDepth;
import com.terminaldetector.drmd.world.level.PlanetGeology;
import net.minecraft.nbt.NbtCompound;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CampaignFinaleTest {
    @Test void allEndingsSurviveReloadWithoutReopeningTheChoiceOrTruncatingTheCore() {
        var pilot=UUID.randomUUID();
        var opening=new CampaignFinale();
        assertTrue(opening.authorize(pilot,null));
        assertFalse(opening.finished());
        for(var scale:PlanetScale.values()){
            var pos=CampaignFinale.core(scale);
            assertEquals(PlanetGeology.Zone.CORE,PlanetDepth.at(scale,pos.getX(),pos.getY(),pos.getZ()));
            for(var route:CampaignFinale.Route.values()){
                NbtCompound save=opening.write();
                save.putString("outcome",route.name());
                save.putLong("tick",87442);
                save.putIntArray("terminal",new int[]{pos.getX(),pos.getY(),pos.getZ()});
                var restored=new CampaignFinale();
                restored.read(save);
                assertTrue(restored.finished());
                assertEquals(route!=CampaignFinale.Route.LIBERATION,restored.lost());
                assertFalse(restored.authorize(UUID.randomUUID(),null));
                assertEquals(save,restored.write());
            }
        }
    }
}
