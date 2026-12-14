package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * Two continuous vertical trunks join the same six districts. The local graph is
 * mirrored between levels. Its edges define both the pilot's route and the actual
 * tunnels carved by the BCC generator. No tickets, world lookups or per-sample graph.
 */
public final class PlanetInfrastructure {
    public enum Node {
        MAIN(0,0), HUB(0,80), SERVICE(0,160),
        HANGAR(192,80), POWER(192,192), DEPOT(192,-32), MARKET(-152,80);

        final int u, z;
        Node(int u,int z) { this.u=u; this.z=z; }
    }

    // Edges use the longest horizontal coordinate as their interpolation axis.
    // The service bypass is deliberately narrower than the main ship gallery.
    private static final class Link {
        final Node from, to;
        final int width, height, start, end, across;
        final double slope;
        final boolean alongX;

        Link(Node from, Node to, int width, int height) {
            this.from=from; this.to=to; this.width=width; this.height=height;
            alongX=Math.abs(to.u-from.u)>Math.abs(to.z-from.z);
            start=alongX?from.u:from.z;
            end=alongX?to.u:to.z;
            across=alongX?from.z:from.u;
            slope=((alongX?to.z:to.u)-across)/(double)(end-start);
        }

        double wall(int u,int h,int z) {
            int d=alongX?u:z;
            double offset=(alongX?z:u)-across-(d-start)*slope;
            return Math.max(Math.max(start-d,d-end),Math.max(Math.abs(offset)-width,h-height));
        }
    }

    private static final Link[] LINKS={
            new Link(Node.MARKET,Node.HUB,16,14),
            new Link(Node.MARKET,Node.SERVICE,12,12),
            new Link(Node.MAIN,Node.HUB,13,12),
            new Link(Node.HUB,Node.SERVICE,13,12),
            new Link(Node.HUB,Node.HANGAR,16,14),
            new Link(Node.MAIN,Node.DEPOT,12,12),
            new Link(Node.DEPOT,Node.HANGAR,12,12),
            new Link(Node.HANGAR,Node.POWER,9,9),
            new Link(Node.SERVICE,Node.POWER,8,8)
    };
    private static final List<List<Node>> NEIGHBORS=adjacency();
    private static final int SHAFT=ContinuumTerrain.SHAFT_X;
    private static final int PANEL=216;
    private static final int EXTENT=60;
    private static final District[][] DISTRICTS=build();
    private PlanetInfrastructure() {}

    private static List<List<Node>> adjacency() {
        var result=new ArrayList<List<Node>>();
        for (Node node:Node.values()) {
            var exits=new ArrayList<Node>();
            for (Link link:LINKS) {
                if (link.from==node) exits.add(link.to);
                if (link.to==node) exits.add(link.from);
            }
            result.add(List.copyOf(exits));
        }
        return List.copyOf(result);
    }

    private static District[][] build() {
        var scales=PlanetScale.values();
        var zones=Zone.values();
        var districts=new District[scales.length][zones.length];
        for (var scale:scales) for (var zone:zones)
            districts[scale.ordinal()][zone.ordinal()]=new District(scale,zone);
        return districts;
    }

    private static final class District {
        final Zone zone;
        final int y, sign;
        final BlockPos[] centers;
        final BlockPos power, cache;

        District(PlanetScale scale,Zone zone) {
            this.zone=zone;
            y=PlanetGeology.hubY(scale,zone.ordinal());
            sign=(zone.ordinal()&1)==0 ? 1:-1;
            centers=new BlockPos[Node.values().length];
            for (Node node:Node.values()) centers[node.ordinal()]=new BlockPos(SHAFT+sign*node.u,y,node.z);
            power=new BlockPos(SHAFT+sign*PANEL,y,Node.POWER.z);
            cache=new BlockPos(SHAFT+sign*PANEL,y,Node.DEPOT.z);
        }

        double rooms(int u,int h,int z) {
            if (u < -240 || u > 264) return 128;
            int i=zone.ordinal();
            int cross=Math.abs(z-Node.HUB.z);
            // Preserve the old bay and leave a narrower bulkhead to the flight hangar.
            double hub=Math.max(Math.max(-u-20,u-60-12*i),Math.max(cross-30-4*i,h-16-4*i));
            int side=Math.abs(u-Node.HANGAR.u);
            double hangar=Math.max(side-44-2*i,Math.max(cross-36-2*i,h-24-2*i));
            // A half-block inset makes the first solid sample on both outer walls
            // land on the intended block, independent of the mirror and Y lattice.
            int end=Math.min(Math.abs(z-Node.DEPOT.z),Math.abs(z-Node.POWER.z));
            double plant=Math.max(side-(PANEL-Node.POWER.u-.5),Math.max(end-24,h-18));
            double market=Math.max(Math.abs(u-Node.MARKET.u)-72,Math.max(cross-56,h-22));
            double wall=Math.min(market,Math.min(hub,Math.min(hangar,plant)));
            if (h<=26) for (Link link:LINKS) wall=Math.min(wall,link.wall(u,h,z));
            return wall;
        }
    }

    public static List<Node> neighbors(Node node) { return NEIGHBORS.get(node.ordinal()); }

    public static BlockPos position(PlanetScale scale, Zone zone, Node node) {
        return DISTRICTS[scale.ordinal()][zone.ordinal()].centers[node.ordinal()];
    }

    public static BlockPos powerCell(PlanetScale scale, Zone zone) {
        return DISTRICTS[scale.ordinal()][zone.ordinal()].power;
    }

    public static BlockPos depotCache(PlanetScale scale, Zone zone) {
        return DISTRICTS[scale.ordinal()][zone.ordinal()].cache;
    }

    /** Includes the four-block lining so looking up a switch returns its owning district. */
    public static Zone district(PlanetScale scale,int x,int y,int z) {
        if (scale==null || passage(scale,x,y,z)>4) return null;
        var district=near(DISTRICTS[scale.ordinal()],y);
        return district==null?null:district.zone;
    }

    private static District near(District[] levels,int y) {
        // Centres are sorted in descending Y with at least 500 blocks between them.
        int lo=0,hi=levels.length-1;
        while (lo<=hi) {
            int mid=(lo+hi)>>>1;
            int delta=y-levels[mid].y;
            if (delta>EXTENT) hi=mid-1;
            else if (delta < -EXTENT) lo=mid+1;
            else return levels[mid];
        }
        return null;
    }

    static double passage(PlanetScale scale,int x,int y,int z) {
        int dx=x-SHAFT;
        if (Math.abs(dx)>264 || z < -80 || z>240 || y>128) return 128;
        var levels=DISTRICTS[scale.ordinal()];
        int floor=levels[levels.length-1].y-20;
        if (y<floor-EXTENT) return 128;
        double wall=128;
        if (Math.abs(dx)<=48) {
            int service=z-Node.SERVICE.z;
            // Flared surface entrances are legible at speed, including on Light.
            double flare=Math.clamp((y-20)*.25,0,12);
            if (Math.abs(z)<=48) wall=Math.sqrt(dx*dx+z*z)-16-flare;
            else if (Math.abs(service)<=32) wall=Math.sqrt(dx*dx+service*service)-9-flare*.5;
            wall=Math.max(wall,floor-y);
        }
        var district=near(levels,y);
        if (district==null) return wall;
        return Math.min(wall,district.rooms(dx*district.sign,Math.abs(y-district.y),z));
    }

    enum Marking {
        POWER_CELL, INDICATOR, CACHE, BEZEL, HAZARD, LAMP, CABLE, RIB, WALL,
        GREEN, ORANGE, CYAN, RED, YELLOW, PURPLE
    }

    /** Called only on the lining. Shapes are defined in the mirrored frame as well,
     * so chevrons still lead to the right bay on west-facing levels. */
    static Marking marking(PlanetScale scale,int x,int y,int z) {
        var level=near(DISTRICTS[scale.ordinal()],y);
        int dx=x-SHAFT;
        if (level==null) {
            int offset=z<80 ? z : z-Node.SERVICE.z;
            if (Math.abs(dx)<2 || Math.abs(offset)<2) {
                if ((y&15)<3) return Marking.LAMP;
                return z<80 ? Marking.CABLE : Marking.CYAN;
            }
            if (y>20 && (y&7)<3) return ((x+z)&7)<4 ? Marking.HAZARD : Marking.WALL;
            return (y&31)<3 ? Marking.RIB : Marking.WALL;
        }

        int u=dx*level.sign;
        int h=Math.abs(y-level.y);
        if (u==PANEL) {
            int power=Math.abs(z-Node.POWER.z);
            int depot=Math.abs(z-Node.DEPOT.z);
            if (power+h==0) return Marking.POWER_CELL;
            if (power+h==1) return Marking.INDICATOR;
            if (depot+h==0) return Marking.CACHE;
            int edge=Math.max(h,Math.min(power,depot));
            if (edge<=2) return Marking.BEZEL;
            if (edge==3) return power<depot ? Marking.YELLOW : Marking.LAMP;
        }
        // A continuous copper run leads from the power room to its hangar.
        if (h<=1 && u>=140 && z>=Node.HANGAR.z) return Marking.CABLE;
        // Bright bands above each cross-gallery signal a shaft exit even from far away.
        if (Math.abs(u)<=24 && Math.abs(h-21)<2) return Marking.LAMP;
        if (h>=2 && h<=4 && ((u+z)&15)<4) return Marking.LAMP;
        if (u>=24 && h>=7) {
            int lateral=Math.abs(z-Node.HUB.z);
            if (lateral<=6 && ((u+lateral)&15)<3) return Marking.LAMP;
            if (lateral>48 && Math.abs(u-Node.HANGAR.u)<3) return Marking.CABLE;
        }
        if (h<=2 || h>=16 && h<=18) return switch (level.zone) {
            case SURFACE -> Marking.GREEN;
            case INDUSTRY -> Marking.ORANGE;
            case RESEARCH -> Marking.CYAN;
            case FORTRESS -> Marking.RED;
            case ENERGY -> Marking.YELLOW;
            case CORE -> Marking.PURPLE;
        };
        if (h>=6 && h<=8 && u>136)
            return ((z+u)&7)<4 ? Marking.HAZARD : Marking.WALL;
        return (h&15)<2 ? Marking.RIB : Marking.WALL;
    }
}
