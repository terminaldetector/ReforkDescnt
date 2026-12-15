package com.terminaldetector.drmd.client.sky;

import com.terminaldetector.drmd.world.level.TechCity;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MeridianTest {
    @Test void silhouetteMatchesAllRealRoofsWorkshopMastsAndCentralBeacon(){
        var mesh=MeridianMesh.build();
        int[] peaks=new int[64];
        int[] central={0}, lamps={0}, points={0};
        boolean[] terrace=new boolean[12];
        mesh.emit((x,y,z,c)->{
            points[0]++;
            int r=(int)Math.max(Math.abs(x-.5f),Math.abs(z-.5f));
            if(r>TechCity.RADIUS || y>TechCity.HEIGHT+1 || y< -35)fail("outside district");
            if(r<1)central[0]=Math.max(central[0],(int)y);
            if((c>>>24)==1)lamps[0]++;
            if(y>=9 && y<=97 && ((int)y-1)%8==0){
                int level=((int)y-9)/8;
                if(r==55-level*4)terrace[level]=true;
            }
            if(y>25 && r>=64 && r<128){
                int parcel=(((int)z+128)>>5)*8+(((int)x+128)>>5);
                peaks[parcel]=Math.max(peaks[parcel],(int)y);
            }
        });
        assertEquals(mesh.quads()*4,points[0]);
        assertTrue(mesh.quads()<24000,"bounded surface mesh");
        assertTrue(lamps[0]>256);
        for(boolean present:terrace)assertTrue(present);
        assertEquals(TechCity.HEIGHT+1,central[0]);
        int towers=0;
        for(int i=0;i<64;i++){
            int x=(i%8)*32-112,z=(i/8)*32-112;
            if(Math.max(Math.abs(x),Math.abs(z))<64)continue;
            int high=0;
            for(int h=TechCity.HEIGHT;h>0;h--){
                if(cell(x+6,h,z-6)!=TechCity.Cell.AIR || cell(x+5,h,z)!=TechCity.Cell.AIR){
                    high=h+1;
                    break;
                }
            }
            assertEquals(high,peaks[i],"parcel "+x+","+z);
            towers++;
        }
        assertEquals(48,towers);
    }

    private static TechCity.Cell cell(int x,int y,int z){
        return TechCity.cell(TechCity.CENTER_X+x,TechCity.DECK_Y+y,TechCity.CENTER_Z+z);
    }

    @Test void onlyReadyVerticalSectionsOwnFacesAndDepartureClearsTheMask(){
        var c=MeridianMesh.build().sections;
        assertEquals(228,c.rows.length);
        int x=TechCity.CENTER_X>>4, y=TechCity.DECK_Y>>4, z=TechCity.CENTER_Z>>4;
        int bit=1<<(x-MeridianCoverage.X);
        int bottom=(y-MeridianCoverage.Y)*19+z-MeridianCoverage.Z;
        int peak=((TechCity.DECK_Y+TechCity.HEIGHT)>>4)-y;
        assertFalse(c.sample(x,y,z,16,(u,v,w)->u==x && v==y && w==z));
        assertEquals(bit,(int)c.rows[bottom]);
        assertEquals(0,(int)c.rows[bottom+peak*19]);
        assertTrue(c.sample(x,y,z,16,(u,v,w)->true));
        assertNotEquals(0,bit&(int)c.rows[bottom+peak*19]);
        assertFalse(c.sample(x-32,y,z,4,(u,v,w)->fail("wrapped client slot queried")));
        for(float row:c.rows)assertEquals(0,(int)row);
    }
}
