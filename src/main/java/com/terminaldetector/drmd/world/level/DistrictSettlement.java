package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import net.minecraft.util.math.BlockPos;
import static com.terminaldetector.drmd.world.level.BabelComplex.Cell;
import static com.terminaldetector.drmd.world.level.BabelComplex.Cell.*;

/** Generated at block precision in the same BCC material pass as Babel. No post-load stamping. */
public final class DistrictSettlement {
    private static final DistrictSettlement[][] SITES=sites();
    public final int slot;
    public final Zone zone;
    public final BlockPos center, herald, feed;
    private final int sign;
    private final PlanetScale scale;

    private DistrictSettlement(PlanetScale scale, Zone zone, BlockPos center) {
        this.scale=scale;
        this.zone=zone;
        this.slot=zone==null?0:1+zone.ordinal();
        this.center=center;
        sign=zone==null || (zone.ordinal()&1)==0 ? 1:-1;
        herald=center.add(0,-11,-12);
        feed=herald.add(3*sign,0,0);
    }

    private static DistrictSettlement[][] sites(){
        var result=new DistrictSettlement[PlanetScale.values().length][1+Zone.values().length];
        for(var scale:PlanetScale.values()){
            var row=result[scale.ordinal()];
            row[0]=new DistrictSettlement(scale,null,new BlockPos(136,86,104));
            for(var zone:Zone.values()) row[1+zone.ordinal()]=new DistrictSettlement(scale,zone,
                    PlanetInfrastructure.position(scale,zone,PlanetInfrastructure.Node.MARKET));
        }
        return result;
    }

    public static DistrictSettlement get(PlanetScale scale,int slot){return SITES[scale.ordinal()][slot];}

    /** Include a full density sample margin to preserve narrow windows and stairwells. */
    public static DistrictSettlement near(PlanetScale scale,int x,int y,int z){
        if(scale==null || y>126 || z<20 || z>164 || x<28 || x>484)return null;
        var row=SITES[scale.ordinal()];
        if(y>=46)return Math.abs(x-136)<=76 && Math.abs(z-104)<=60?row[0]:null;
        if(z>140 || y>0)return null;
        for(int i=1;i<row.length;i++){
            var site=row[i];
            int dy=y-site.center.getY();
            if(dy>32)return null;
            if(dy>=-32)return Math.abs(x-site.center.getX())<=76?site:null;
        }
        return null;
    }

    Cell cell(int x,int y,int z){
        int u=(x-center.getX())*sign, v=z-center.getZ(), h=y-center.getY()+12;
        int a=Math.abs(u),b=Math.abs(v);
        // A south-facing ramp climbs from the landing headland to the surface market.
        if(zone==null && a<=7 && v>=-56 && v<=-49){
            int top=v+49;
            if(h>top)return AIR;
            if(h==top)return a==7?LIGHT:STAIR_SOUTH;
            return FRAME;
        }
        if(a>=72 || b>=56 || h>=34 || h<0){
            if(zone!=null) {
                if(h<0 && a<72 && b<56)return FRAME;
                return PlanetGeology.passage(scale,x,y,z)<0?AIR:FRAME;
            }
            if(h<0 && a<72 && b<56)return h>=-6?FRAME:ROCK;
            return h<=-7?ROCK:AIR;
        }
        if(h==0) {
            if(a==7 || b==7)return ((a+b)&7)==0?LIGHT:GUIDE;
            if(v>=0 && u>=0 && Math.abs(v*19-u*10)<13)return HAZARD;
            if(a%16==0 && b%8==0)return LIGHT;
            return (a<7 || b<7)?DECK:FRAME;
        }
        if(v==-12 && h==1 && a<=4)return switch(u){
            case 0 -> HERALD;
            case 1 -> FORGE;
            case -1 -> WORKBENCH;
            case -2 -> SERVICE;
            case 3 -> POWER;
            case 4 -> INDICATOR;
            default -> PANEL;
        };
        // Beacon above the counter, outside the central approach.
        if(v==-12 && a<=5 && h<=6) {
            if(a==5)return h==5?LIGHT:RIB;
            if(h==6)return a==3?INDICATOR:a==0?LIGHT:PANEL;
        }
        // Leave the complete service bypass clear, including its vertical clearance.
        if(u>0 && v>0 && zone!=null)return AIR;
        if(a<18 || a>64 || b<19 || b>50)return AIR;
        int dx=a-41,dz=b-19;
        int floors=2+Math.floorMod(slot+(u>0?1:0)+(v>0?2:0),3);
        if(h>floors*7)return AIR;
        if(Math.abs(dx)==23 || dz==0 || dz==31) {
            if(h<5 && (dz==0 && Math.abs(dx)<=3 || a==18 && Math.abs(dz-15)<=3))return AIR;
            if(h%7==0)return h==floors*7?PANEL:FRAME;
            if(h%7>=2 && h%7<=5 && (a+b)%6!=0)return GLASS;
            return (a+b)%6==0?RIB:slot%2==0?SHELL:COOLANT;
        }
        // Alternating flights with a landing on each storey.
        int floor=(h-1)/7, step=1+(h-1)%7;
        if(Math.abs(dx)<=3 && dz>=11 && dz<=17) {
            boolean outward=floor%2==0;
            boolean flight=outward?dx<0:dx>0;
            if(flight && dz==(outward?10+step:18-step))return (v>0)==outward?STAIR_SOUTH:STAIR_NORTH;
            // The next flight starts on the opposite side of this landing.
            return !flight && step==7?DECK:AIR;
        }
        if(step==7)return dx%10==0 && dz%8==0?LIGHT:DECK;
        if(step==1 && Math.abs(dx)==17 && dz%8==0)return switch((floor+slot)%3){
            case 0 -> WORKBENCH;
            case 1 -> SERVICE;
            default -> dz==16 && dx>0?FORGE:PANEL;
        };
        return AIR;
    }
}
