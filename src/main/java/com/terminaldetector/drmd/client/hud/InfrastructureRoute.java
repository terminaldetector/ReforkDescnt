package com.terminaldetector.drmd.client.hud;

import com.terminaldetector.drmd.world.level.PlanetGeology.Zone;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure.Node;
import com.terminaldetector.drmd.world.level.PlanetScale;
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

    record Stop(Zone zone, Node node, Vec3d point) {}
    record Leg(Stop next, double distance, double remaining, boolean arrived) {}
    private record Edge(int a, int b, Vec3d delta, double lengthSquared) {}

    private final Stop[] stops = new Stop[MOUTH + 2];
    private final List<Edge> edges = new ArrayList<>();
    private final int[] next = new int[stops.length];
    private final double[] costs = new double[stops.length];
    private final int goal;
    private final int approach;

    InfrastructureRoute(PlanetScale scale, Zone zone, Node node, Node entrance) {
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
        Vec3d entry = stops[approach].point;
        double dx = player.x-entry.x, dz = player.z-entry.z;
        double clearance = entrance()==Node.MAIN ? 10 : 5;
        if (player.y > APPROACH_Y + REACHED || (player.y >= 0 && dx*dx+dz*dz > clearance*clearance
                && !insideOtherShaft(player))) return leg(player, approach);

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
