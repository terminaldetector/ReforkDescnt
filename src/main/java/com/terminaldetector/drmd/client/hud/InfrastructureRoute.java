package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure.Node;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.LunarTransferRoute;
import com.terminaldetector.drmd.world.level.PlanetSurvey;
import com.terminaldetector.drmd.world.level.BabelComplex;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import com.terminaldetector.drmd.world.orbit.EarthHalo;
import com.terminaldetector.drmd.world.orbit.CitadelPier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A fixed graph of authored passages. No block lookup, chunk requests or world references. */
final class InfrastructureRoute {
    private static final Node[] NODES = Node.values();
    private static final Zone[] ZONES = Zone.values();
    private static final int MOUTH = NODES.length * ZONES.length;
    private static final int APPROACH_Y = 124;
    private static final double REACHED = 6;
    private static final int LANE_INSET = 512;
    private static final int RIM_PASS = EarthHalo.WIDTH/2 + 128;

    // Ten degrees at the equator, 11.25 degrees on a meridian. Even on Extreme
    // the straight segments between beacons clear the surface by over 2 km.
    private static final int BELT_STEPS = Math.ceilDiv(36, EarthHalo.SECTORS), POLE_STEPS = 8;

    enum Transfer {
        LAUNCH, FAR, APPROACH, LOWER, UPPER,
        CRUST, LOGISTICS, INDUSTRY, RESEARCH, COMMAND, SHIELD, REACTOR,
        CITADEL(0), SPIRE(1), GALLERY(2), RELAY(3),
        SHAFT, FREIGHT, HALO, BABEL;

        final int sector;
        Transfer() { this(-1); }
        Transfer(int sector) { this.sector = sector; }

        boolean selectable(BabelComplex.Site babel) {
            return this == BABEL ? babel != null : ordinal() < SHAFT.ordinal();
        }
    }

    record Stop(Zone zone, Node node, Vec3d point, Transfer transfer) {
        Stop(Zone zone, Node node, Vec3d point) { this(zone,node,point,null); }
        Stop(Transfer target, int x, int y) {
            this(null,null,new Vec3d(x+.5,y+.5,LunarTransferRoute.Z+.5),target);
        }
    }
    record Leg(Stop next, double distance, double remaining, boolean arrived) {}
    private record Edge(int a, int b, Vec3d delta, double lengthSquared) {}

    private final PlanetScale scale;
    private final boolean columnWorld;
    private final Stop[] stops;
    private final List<Edge> edges = new ArrayList<>();
    private final int[] next;
    private final double[] costs;
    private final int goal;
    private final int approach;
    private int dockEntry = -1;

    // The original column worlds have no underground spherical shafts. Guide
    // above the local terrain, through the open interior and into the real berth.
    InfrastructureRoute(Transfer sector) {
        if (sector.sector < 0) throw new IllegalArgumentException("not a belt sector");
        columnWorld = true;
        scale = EarthHalo.LEGACY_SCALE;
        int i = sector.sector;
        int offset = EarthHalo.LEGACY_DECK_Y - EarthHalo.deckY(scale);
        var dock = ringPort(scale,i).up(offset);
        var inner = EarthHalo.worldPos(scale,i,0,LANE_INSET,i==0 ? CitadelPier.BERTH : 184).up(offset);
        stops = new Stop[] {
                new Stop(null,null,Vec3d.ofCenter(inner),Transfer.HALO),
                new Stop(null,null,Vec3d.ofCenter(dock),sector)
        };
        approach = dockEntry = 0;
        goal = 1;
        costs = new double[2];
        next = new int[2];
        connect(0,1);
        solve();
    }

    /** All physical junctions are separate from the workshop or bay they lead to.
     * The cargo trunk terminates at L2, the pilot trunk exits at the far pole. */
    InfrastructureRoute(PlanetScale scale, Transfer target) {
        this(scale,target,null);
    }

    InfrastructureRoute(PlanetScale scale, Transfer target, BabelComplex.Site babel) {
        if (!target.selectable(babel))
            throw new IllegalArgumentException("unavailable transfer");
        columnWorld = false;
        this.scale = scale;
        var route = LunarTransferRoute.of(scale);
        var ids = Transfer.values();
        int x = LunarTransferRoute.PILOT_X, west = LunarTransferRoute.CARGO_X;
        int spine = Transfer.SHAFT.ordinal();
        int cargo = spine + LunarTransferRoute.STATIONS + 7;
        int ring = cargo+4, summit = ring+1 + EarthHalo.SECTORS*(BELT_STEPS+POLE_STEPS-1);
        stops = new Stop[summit+(babel==null?0:1)];
        next = new int[stops.length];
        costs = new double[stops.length];
        approach = Transfer.LAUNCH.ordinal();
        goal = target==Transfer.BABEL ? summit : target.ordinal();
        stops[approach] = new Stop(Transfer.LAUNCH,x,LunarTransferRoute.LAUNCH_Y);
        stops[cargo] = new Stop(Transfer.FREIGHT,west,LunarTransferRoute.LAUNCH_Y);
        connect(approach,cargo);
        // Reach the transfer axis above Babel and below the first lunar workshop.
        // A single chord to the equatorial station goes straight through the planet.
        int radius=EarthHalo.radius(scale), equator=EarthHalo.deckY(scale);
        stops[ring] = new Stop(Transfer.HALO,x,equator+radius);
        connect(approach,ring);
        if (babel!=null) {
            stops[summit]=new Stop(null,null,new Vec3d(babel.x()+BabelComplex.LAUNCH_PAD+.5,
                    babel.topY()+4.5,babel.z()+.5),Transfer.BABEL);
            connect(ring,summit);
        }
        connectHalo(ring, radius, equator);
        int previous = ring;
        for (int i=0; i<LunarTransferRoute.STATIONS; i++) {
            int deck = route.deck(i)+3;
            int branch = Transfer.FAR.ordinal()+i, junction = spine+i;
            stops[branch] = new Stop(ids[branch],route.repairDeck(i).getX(),deck);
            stops[junction] = new Stop(Transfer.SHAFT,x,deck);
            connect(branch,junction);
            if (i==LunarTransferRoute.STATIONS-1) break;
            connect(previous,junction);
            previous = junction;
            stops[cargo+i+1] = new Stop(Transfer.FREIGHT,west,deck);
            connect(cargo+i,cargo+i+1);
            connect(junction,cargo+i+1);
        }
        for (int i=0; i<7; i++) {
            int y = PlanetSurvey.lunarY(scale,i);
            int bay = Transfer.CRUST.ordinal()+i, junction = spine+LunarTransferRoute.STATIONS+i;
            stops[bay] = new Stop(ids[bay],west,y);
            stops[junction] = new Stop(Transfer.SHAFT,x,y);
            connect(previous,junction);
            connect(junction,bay);
            previous = junction;
        }
        connect(cargo+3,Transfer.CRUST.ordinal());
        connect(Transfer.CRUST.ordinal(),Transfer.LOGISTICS.ordinal());
        connect(previous,spine+LunarTransferRoute.STATIONS-1);
        solve();
    }

    static BlockPos ringPort(PlanetScale scale, int sector) {
        return sector == 0 ? EarthHalo.worldPos(scale, 0, 0, CitadelPier.DECK+5, CitadelPier.BERTH)
                : EarthHalo.approach(scale, sector);
    }

    /** The lane is on the Earth-facing side. Its chords curve away from the
     * stations, and each port's final leg runs along its local deck normal. */
    private void connectHalo(int pole, int radius, int equator) {
        int belt = pole + 1, count = EarthHalo.SECTORS * BELT_STEPS;
        int laneRadius = radius-LANE_INSET;
        for (var target : Transfer.values()) {
            int sector = target.sector;
            if (sector < 0) continue;
            BlockPos dock = ringPort(scale, sector);
            stops[target.ordinal()] = new Stop(null, null, Vec3d.ofCenter(dock), target);
            int holding = belt + sector * BELT_STEPS;
            if (target.ordinal()==goal) dockEntry=holding;
            int tangent = EarthHalo.centerX(scale,sector)/radius * dock.getZ()
                    - EarthHalo.centerZ(scale,sector)/radius * dock.getX();
            Vec3d entry = Vec3d.ofCenter(EarthHalo.worldPos(scale,sector,0,LANE_INSET,tangent));
            stops[holding] = new Stop(null, null, entry, Transfer.HALO);
            connect(holding, target.ordinal());
            for (int i=1; i<BELT_STEPS; i++) {
                double angle = (sector*BELT_STEPS+i) * (2*Math.PI/count);
                stops[holding+i] = new Stop(null, null, new Vec3d(laneRadius*Math.cos(angle)+.5,
                        equator+.5, laneRadius*Math.sin(angle)+.5), Transfer.HALO);
            }
            int last = pole;
            for (int i=1; i<POLE_STEPS; i++) {
                int waypoint = belt + count + sector*(POLE_STEPS-1) + i-1;
                double angle = i * (Math.PI / (2*POLE_STEPS));
                double radial = Math.sin(angle);
                stops[waypoint] = new Stop(null, null, new Vec3d((entry.x-.5)*radial+.5,
                        equator + radius*Math.cos(angle)+.5, (entry.z-.5)*radial+.5), Transfer.HALO);
                connect(last, waypoint);
                last = waypoint;
            }
            connect(last, holding);
        }
        for (int i=0; i<count; i++) connect(belt+i, belt+(i+1)%count);
    }

    InfrastructureRoute(PlanetScale scale, Zone zone, Node node, Node entrance) {
        columnWorld = false;
        this.scale = scale;
        stops = new Stop[MOUTH + 2];
        next = new int[stops.length];
        costs = new double[stops.length];
        for (var layer : ZONES) for (var type : NODES) {
            BlockPos pos = PlanetInfrastructure.position(scale, layer, type);
            stops[index(layer, type)] = new Stop(layer, type, Vec3d.ofCenter(pos));
        }
        for (var type : List.of(Node.MAIN, Node.SERVICE)) {
            int entry = mouth(type);
            var shaft = stops[index(Zone.SURFACE, type)].point;
            stops[entry] = new Stop(null, type, new Vec3d(shaft.x, APPROACH_Y, shaft.z));
            int previous = entry;
            for (var layer : ZONES) {
                int junction = index(layer, type);
                connect(previous, junction);
                previous = junction;
            }
        }
        for (var layer : ZONES) for (var type : NODES) {
            for (var to : PlanetInfrastructure.neighbors(type)) {
                if (type.ordinal() < to.ordinal()) connect(index(layer,type), index(layer,to));
            }
        }
        goal = index(zone, node);
        approach = mouth(entrance);
        solve();
    }

    private void solve() {
        // Solve once on destination change. Each tick only projects onto the closest passage.
        Arrays.fill(costs, Double.POSITIVE_INFINITY);
        Arrays.fill(next, -1);
        costs[goal] = 0;
        boolean[] settled = new boolean[stops.length];
        for (int i=0; i<stops.length; i++) {
            int best = -1;
            for (int j=0; j<stops.length; j++)
                if (!settled[j] && (best < 0 || costs[j] < costs[best])) best = j;
            settled[best] = true;
            for (var edge : edges) {
                int other = edge.a == best ? edge.b : edge.b == best ? edge.a : -1;
                if (other < 0 || settled[other]) continue;
                double cost = costs[best] + Math.sqrt(edge.lengthSquared);
                if (cost < costs[other]) {
                    costs[other] = cost;
                    next[other] = best;
                }
            }
        }
    }

    private static int index(Zone zone, Node node) { return zone.ordinal()*NODES.length+node.ordinal(); }
    private static int mouth(Node node) { return node == Node.SERVICE ? MOUTH+1 : MOUTH; }

    private void connect(int a, int b) {
        var delta = stops[b].point.subtract(stops[a].point);
        edges.add(new Edge(a,b,delta,delta.lengthSquared()));
    }

    Stop destination() { return stops[goal]; }
    Node entrance() { return stops[approach].node; }

    Leg guide(Vec3d player) {
        if (columnWorld) {
            Leg direct = closestPassage(player);
            // Reach orbital altitude before the long horizontal flight.
            if (player.y < EarthHalo.LEGACY_DECK_Y - RIM_PASS
                    && Math.hypot(player.x, player.z) < EarthHalo.radius(scale) - LANE_INSET) {
                var above = new Vec3d(player.x, EarthHalo.LEGACY_DECK_Y + .5, player.z);
                double height = above.y - player.y;
                return new Leg(new Stop(null,null,above,Transfer.HALO),height,
                        height + closestPassage(above).remaining,false);
            }
            return aroundRim(player,direct);
        }
        if (destination().transfer()!=null) {
            // The shipyard is below world zero. Do not send a pilot already on
            // that side of the globe straight back through the crust to launch.
            if (player.y<LunarTransferRoute.LAUNCH_Y-REACHED
                    && scale.depth(player.x,player.y,player.z)>-ContinuumAltitudeProfile.END_START)
                return leg(player,approach);
            return aroundRim(player,closestPassage(player));
        }
        Vec3d entry = stops[approach].point;
        double dx = player.x-entry.x, dz = player.z-entry.z;
        double clearance = entrance()==Node.MAIN ? 10 : 5;
        if (player.y > APPROACH_Y + REACHED || (player.y >= 0 && dx*dx+dz*dz > clearance*clearance
                && !insideOtherShaft(player))) return leg(player, approach);

        return closestPassage(player);
    }

    /** A pilot outside the cylinder must first pass the nearer axial rim,
     * then move inboard before descending into the equatorial lane. */
    private Leg aroundRim(Vec3d player, Leg direct) {
        int radius = EarthHalo.radius(scale);
        double lane = radius-LANE_INSET;
        double r2 = player.x*player.x + player.z*player.z;
        if (r2 <= (lane+REACHED)*(lane+REACHED)) return direct;
        double equator = columnWorld ? destination().point.y : EarthHalo.deckY(scale)+.5;
        double y = player.y-equator;
        boolean clear = Math.abs(y)>=RIM_PASS-REACHED;
        if (!clear && r2<=(double)radius*radius) return direct;
        if (clear && Math.copySign(1,y)*(direct.next.point.y-equator)>=RIM_PASS) return direct;
        double bypassY=equator+Math.copySign(RIM_PASS,y);
        double ratio=lane/Math.sqrt(r2);
        var inner = new Vec3d(player.x*ratio,bypassY,player.z*ratio);
        var via = clear ? inner : new Vec3d(player.x,bypassY,player.z);
        double distance=player.distanceTo(via);
        double remaining=distance+via.distanceTo(inner)+closestPassage(inner).remaining;
        return new Leg(new Stop(null,null,via,Transfer.HALO),distance,remaining,false);
    }

    private Leg closestPassage(Vec3d player) {
        // Never draw a shortcut through rock between unrelated galleries. Project onto
        // one real segment and choose the cheaper of its two exits, even during reversal.
        double nearest = Double.POSITIVE_INFINITY;
        int exit = goal;
        for (var edge : edges) {
            Vec3d a=stops[edge.a].point, d=edge.delta;
            double x=player.x-a.x, y=player.y-a.y, z=player.z-a.z;
            double t=Math.clamp((x*d.x+y*d.y+z*d.z)/edge.lengthSquared,0,1);
            x-=d.x*t; y-=d.y*t; z-=d.z*t;
            double error=x*x+y*y+z*z;
            if (error>=nearest) continue;
            nearest=error;
            double length=Math.sqrt(edge.lengthSquared);
            exit = costs[edge.a]+t*length <= costs[edge.b]+(1-t)*length ? edge.a : edge.b;
        }
        if (next[exit]>=0 && player.squaredDistanceTo(stops[exit].point)<=REACHED*REACHED) exit=next[exit];
        if (exit==goal && dockEntry>=0) {
            // Approaching from the side would clip a docking frame. Join the
            // open centre line before flying the last radial segment.
            Vec3d dock=stops[goal].point, entry=stops[dockEntry].point;
            double side=dock.x==entry.x ? player.x-dock.x : player.z-dock.z;
            if (Math.hypot(side,player.y-dock.y)>REACHED) exit=dockEntry;
        }
        return leg(player, exit);
    }

    private boolean insideOtherShaft(Vec3d player) {
        Vec3d other = stops[approach==MOUTH?MOUTH+1:MOUTH].point;
        double dx=other.x-player.x, dz=other.z-player.z;
        return player.y < APPROACH_Y && dx*dx+dz*dz <= 64;
    }

    private Leg leg(Vec3d player, int exit) {
        double distance = player.distanceTo(stops[exit].point);
        return new Leg(stops[exit], distance, distance+costs[exit], exit==goal && distance<=REACHED);
    }

    /** Components in the live camera basis. The forward × up vector is screen right. */
    record Bearing(double right, double up, double forward) {
        int degrees() { return (int)Math.round(Math.toDegrees(Math.atan2(Math.hypot(right, up), forward))); }
    }
    static Bearing bearing(Vec3d delta, Vec3d forward, Vec3d up) {
        return new Bearing(delta.dotProduct(forward.crossProduct(up)),delta.dotProduct(up),delta.dotProduct(forward));
    }
}
