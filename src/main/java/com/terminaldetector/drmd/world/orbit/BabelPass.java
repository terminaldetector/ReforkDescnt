package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.world.level.BabelComplex;
import com.terminaldetector.drmd.world.level.BabelComplex.Site;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

import java.util.Locale;

/** A forecast at the tower's surveyed centreline, using server game ticks.
 * The window is the time the dock itself spends above the 300-block port radius. */
final class BabelPass {
    private BabelPass() {}
    private static final OrbitalBeltSector DOCK=OrbitalBeltSector.LASER_DOCK;
    private static final int PERIOD=OrbitalBeltSector.CYCLE_TICKS;

    record Window(int enter, int centre, int leave, AsteroidOrbitRecord.Pose crossing) {}

    static boolean overhead(Site site,Vec3d point) {
        double x=point.x-site.x(), z=point.z-site.z();
        return x*x+z*z<=BabelComplex.RADIUS*BabelComplex.RADIUS && point.y>site.topY();
    }

    static Window window(Site site, int cycleOffset, long worldTime) {
        // Natural sites lie at the ascending (+X) and descending (-X) nodes.
        // Solve the centre first and use the actual tilted track for both bounds.
        int node=Math.floorMod((site.x()>0?0:PERIOD/2)-cycleOffset,PERIOD);
        var crossing=DOCK.poseAt(cycleOffset,node);
        if(!overhead(site,crossing.centre())) throw new IllegalArgumentException("Not a polar belt crossing");
        // Horizontal separation from this node increases up to the opposite
        // node. Both sides are symmetric; the interior distance includes the edge.
        int inside=0, outside=PERIOD/2;
        while(outside-inside>1) {
            int dt=(inside+outside)>>>1;
            if(overhead(site,DOCK.poseAt(cycleOffset,node+dt).centre()))inside=dt;
            else outside=dt;
        }
        int centre=Math.floorMod(node-Math.floorMod(worldTime,PERIOD),PERIOD);
        // After transit the same window remains open until its trailing edge.
        if(centre>=PERIOD-inside)centre-=PERIOD;
        return new Window(centre-inside,centre,centre+inside,crossing);
    }

    private static Text text(String id,Object... args) {
        return Text.translatable("citadel.drmd.pass."+id,args);
    }

    private static String time(int ticks) {
        int seconds=(ticks+19)/20;
        return String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60);
    }

    static Text estimate(Site site,int offset,long now) {
        var pass=window(site,offset,now);
        var peak=pass.crossing().centre();
        var direction=text(pass.crossing().velocity().y>0?"ascending":"descending");
        var message=(pass.enter()<=0
                ?Text.translatable("citadel.drmd.pass.open",time(pass.leave()))
                :Text.translatable("citadel.drmd.pass.wait",time(pass.enter()),time(pass.leave())));
        var transit = pass.centre()<0 ? text("past",time(-pass.centre())) : text("future",time(pass.centre()));
        return message.append(" ").append(transit).append("\n").append(text("node",direction,site.x(),Math.round(peak.y),site.z(),
                Math.round(peak.y)-site.topY())).append("\n")
                .append(sight(site,DOCK.poseAt(offset,Math.floorMod(now,PERIOD)).centre()));
    }

    /** The terminal samples once per second while an observer is at the
     * tower. Each event falls in a single 20-tick interval, without a timer
     * per pilot or any persisted flags. */
    static Text signal(Site site,int offset,long now) {
        var pass=window(site,offset,now);
        if(pass.enter()>580 && pass.enter()<=600)return text("incoming");
        if(pass.enter()<=0 && pass.enter()>-20)return text("entry");
        if(pass.centre()<=0 && pass.centre()>-20)return text("zenith");
        return null;
    }

    static Text actual(Site site,Vec3d point,boolean lastSeen) {
        if(point==null) return text("unknown");
        return Text.translatable("citadel.drmd.pass."+(lastSeen?"paused":overhead(site,point)?"overhead":"physical"))
                .append("\n").append(sight(site,point));
    }

    private static Text sight(Site site,Vec3d current) {
        double dx=current.x-site.x(),dz=current.z-site.z(),dy=current.y-site.topY();
        double horizontal=Math.hypot(dx,dz);
        // Clockwise from Minecraft north (-Z). Azimuth is undefined at zenith.
        long azimuth=Math.floorMod(Math.round(Math.toDegrees(Math.atan2(dx,-dz))),360);
        long elevation=Math.round(Math.toDegrees(Math.atan2(dy,horizontal)));
        long distance=Math.round(Math.hypot(horizontal,dy));
        return horizontal<.01 ? text("vertical",elevation,distance) : text("aim",azimuth,elevation,distance);
    }
}
