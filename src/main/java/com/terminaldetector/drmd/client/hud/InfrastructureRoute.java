package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure.Node;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.level.LunarTransferRoute;
import com.terminaldetector.drmd.world.level.PlanetSurvey;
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

    enum Transfer { LAUNCH, FAR, APPROACH, LOWER, UPPER,
        CRUST, LOGISTICS, INDUSTRY, RESEARCH, COMMAND, SHIELD, REACTOR,
        SHAFT, FREIGHT }

    record Stop(Zone zone, Node node, Vec3d point, Transfer transfer) {
        Stop(Zone zone, Node node, Vec3d point) { this(zone,node,point,null); }
        Stop(Transfer target, int x, int y) {
            this(null,null,new Vec3d(x+.5,y+.5,LunarTransferRoute.Z+.5),target);
        }
    }
    record Leg(Stop next, double distance, double remaining, boolean arrived) {}
    private record Edge(int a, int b, Vec3d delta, double lengthSquared) {}

    private final Stop[] stops;
    private final List<Edge> edges = new ArrayList<>();
    private final int[] next;
    private final double[] costs;
    private final int goal;
    private final int approach;

    /** All physical junctions are separate from the workshop or bay they lead to.
     * The cargo trunk terminates at L2, the pilot trunk exits at the far pole. */
    InfrastructureRoute(PlanetScale scale, Transfer target) {
        if (target.ordinal()>=Transfer.SHAFT.ordinal()) throw new IllegalArgumentException("junction only");
        var route = LunarTransferRoute.of(scale);
        var ids = Transfer.values();
        int x = LunarTransferRoute.PILOT_X, west = LunarTransferRoute.CARGO_X;
        int spine = Transfer.SHAFT.ordinal();
        int cargo = spine + LunarTransferRoute.STATIONS + 7;
        stops = new Stop[cargo+4];
        next = new int[stops.length];
        costs = new double[stops.length];
        approach = Transfer.LAUNCH.ordinal();
        goal = target.ordinal();
        stops[approach] = new Stop(Transfer.LAUNCH,x,LunarTransferRoute.LAUNCH_Y);
        stops[cargo] = new Stop(Transfer.FREIGHT,west,LunarTransferRoute.LAUNCH_Y);
        connect(approach,cargo);
        int previous = approach;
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

    InfrastructureRoute(PlanetScale scale, Zone zone, Node node, Node entrance) {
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
        if (destination().transfer()!=null) {
            if (player.y<LunarTransferRoute.LAUNCH_Y-REACHED) return leg(player,approach);
            return closestPassage(player);
        }
        Vec3d entry = stops[approach].point;
        double dx = player.x-entry.x, dz = player.z-entry.z;
        double clearance = entrance()==Node.MAIN ? 10 : 5;
        if (player.y > APPROACH_Y + REACHED || (player.y >= 0 && dx*dx+dz*dz > clearance*clearance
                && !insideOtherShaft(player))) return leg(player, approach);

        return closestPassage(player);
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
    record Bearing(double right, double up, double forward) {}
    static Bearing bearing(Vec3d delta, Vec3d forward, Vec3d up) {
        return new Bearing(delta.dotProduct(forward.crossProduct(up)),delta.dotProduct(up),delta.dotProduct(forward));
    }
}
