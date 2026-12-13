package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.nbt.NbtCompound;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import net.minecraft.block.Blocks;
import net.minecraft.state.property.Properties;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.UUID;

/** Shared material frame of the paged station. Entity grids own all edits once materialized. */
final class OrbitalStationState {
    final OrbitalStationLaser laser = new OrbitalStationLaser();
    boolean started;
    AsteroidOrbitSystem.BeltStationFrame frame;
    private int welded, broken;
    private int offline, deployed;
    private static final Vec3 DECK_GRAVITY=new Vec3(0,-4,0), ZERO=new Vec3(0,0,0);
    private static final int FIRST_WING=OrbitalStationPage.COUNT+1;

    boolean gridOnline(){return online(0)&&online(3);}
    private boolean online(int wing){
        int severed=1<<(FIRST_WING+wing-1);
        return (broken&(severed|((1<<CitadelMount.PAGE)-1)))==0&&(offline&(1<<wing))==0;
    }
    private int destroyed;
    int powerLoss(){
        int loss=0;
        for(int i=0;i<4;i++)if(!online(0)||!online(i))loss|=1<<i;
        return loss;
    }
    String districtStatus(int wing){
        int bit=1<<wing;
        if((destroyed&bit)!=0)return "DESTROYED";
        if((broken&(1<<(FIRST_WING+wing-1)))!=0)return "DETACHED";
        if(!online(wing))return "ISOLATED";
        return online(0)?"ONLINE":"POWER_LOSS";
    }

    // Unloaded physical sections keep their last observed switch position.
    // The guard ledger is separate from the switch mask: cycling a lever does not farm mobs.
    boolean updateDistricts(ServerWorld world,List<UUID> pages,java.util.function.Predicate<UUID> destroyed){
        if(!started||pages.size()<FIRST_WING+4)return false;
        int previous=offline,previousGuards=deployed,previousBreaks=broken,previousLost=this.destroyed;
        if(destroyed.test(pages.get(CitadelMount.PAGE)))broken|=1<<(CitadelMount.PAGE-1);
        for(int i=0;i<4;i++){
            int bit=1<<i;
            var id=pages.get(FIRST_WING+i);
            if(destroyed.test(id)){this.destroyed|=bit;offline|=bit;continue;}
            var body=BodySpatialIndex.find(world,id).orElse(null);
            if(body==null)continue;
            var p=CitadelWing.switchPos(i);
            var lever=body.getLocalBlock(p);
            if(!body.getLocalBlock(BlockPos.ORIGIN).isAir()&&lever.isOf(Blocks.LEVER)
                    &&lever.get(Properties.POWERED)&&!body.getLocalBlock(p.down()).isAir())offline&=~bit;
            else offline|=bit;
        }
        for(int i=0;i<4;i++){
            var body=BodySpatialIndex.find(world,pages.get(FIRST_WING+i)).orElse(null);
            if(body==null)continue;
            var gravity=online(0)&&online(i)?DECK_GRAVITY:ZERO;
            if(!gravity.equals(body.passengerGravity()))body.setPassengerGravity(gravity);
            if(!online(i)||!online(1)||!gridOnline()||(deployed&(1<<i))!=0
                    ||world.getDifficulty()==Difficulty.PEACEFUL||world.getTime()%40!=0||body.boardingMotionPaused())continue;
            var bay=CitadelWing.guardPos(i);
            if(body.getLocalBlock(bay.down()).isAir())continue;
            var pos=body.localToWorld(Vec3d.ofCenter(bay).add(0,1.5,0));
            boolean approached=world.getPlayers().stream().anyMatch(player->{
                var mode=player.interactionManager.getGameMode();
                return (mode==GameMode.SURVIVAL||mode==GameMode.ADVENTURE)&&player.isAlive()&&player.squaredDistanceTo(pos)<48*48;
            });
            if(!approached||!world.shouldTickEntity(BlockPos.ofFloored(pos)))continue;
            var guard=i==2?ModEntities.SCANNER.create(world):ModEntities.ORB.create(world);
            if(guard==null)continue;
            guard.setPosition(pos);
            if(!world.isSpaceEmpty(guard,guard.getBoundingBox())||!world.getOtherEntities(body,guard.getBoundingBox()).isEmpty())continue;
            var box=guard.getBoundingBox();
            var centre=box.getCenter();
            var volume=new com.terminaldetector.drmd.physics.collision.OrientedBox(new Vec3(centre.x,centre.y,centre.z),
                new Vec3(box.getLengthX()/2,box.getLengthY()/2,box.getLengthZ()/2),Quat.IDENTITY);
            if(body.collisionQuery().hasContact(volume,0))continue;
            guard.setVelocity(body.surfaceVelocityAt(pos).multiply(.05));
            guard.setPersistent();
            if(world.spawnEntity(guard))deployed|=1<<i;
        }
        return previousLost!=this.destroyed||previous!=offline||previousGuards!=deployed||previousBreaks!=broken;
    }

    static AsteroidOrbitRecord.Pose physicalFrame(BlockBodyEntity body, BlockPos offset) {
        Vec3d origin = body.localToWorld(Vec3d.of(offset).multiply(-1));
        var spin = body.physics().angularVelocity();
        return new AsteroidOrbitRecord.Pose(origin, body.rotation(), body.surfaceVelocityAt(origin), new Vec3d(spin.x(), spin.y(), spin.z()));
    }

    boolean sample(ServerWorld world, List<UUID> pages) {
        if (!started) return false;
        var before = frame;
        boolean found = false;
        for (int page = 0; page < pages.size(); page++) {
            // A severed upper module cannot drive the unopened parts of the lower station.
            boolean wing=page>=FIRST_WING;
            if(wing&&(broken&((1<<CitadelMount.PAGE)-1))!=0)continue;
            if(page>0&&(broken&(1<<(page-1)))!=0){
                if(!wing)page=FIRST_WING-1;
                continue;
            }
            var body = BodySpatialIndex.find(world, pages.get(page)).orElse(null);
            if (body == null) continue;
            var pose = wing?CitadelMount.ALL[page-FIRST_WING].base(body):physicalFrame(body, page == 0 ? BlockPos.ORIGIN : OrbitalStationPage.offset(page));
            frame = new AsteroidOrbitSystem.BeltStationFrame(body.boardingMotionPaused() ? Long.MIN_VALUE : world.getTime(), pose);
            found = true;
            break;
        }
        if (!found && frame != null && frame.worldTick() != Long.MIN_VALUE) {
            frame = new AsteroidOrbitSystem.BeltStationFrame(Long.MIN_VALUE, frame.pose());
        }
        return !java.util.Objects.equals(before, frame);
    }

    /** Keep native constraints only for locally occupied interfaces. A broken material weld never reforms. */
    boolean updateWelds(ServerWorld world, UUID station, UUID engineering, List<UUID> pages) {
        if (!started) return false;
        var registry = BodyJointRegistry.get(world);
        int oldWelded = welded, oldBroken = broken;
        for (int page = 1; page < pages.size(); page++) {
            int bit = 1 << (page - 1);
            if ((broken & bit) != 0) continue;
            UUID id = OrbitalStationPage.weldId(station, page);
            var mount=page<FIRST_WING?null:CitadelMount.ALL[page-FIRST_WING];
            UUID belowId = page == 1 ? engineering : pages.get(mount!=null?CitadelMount.PAGE:page-1);
            var prior = registry.find(id).orElse(null);
            if ((welded & bit) != 0 && prior == null ||
                    prior != null && (!prior.a().body().equals(belowId) || !prior.b().body().equals(pages.get(page)))) {
                welded &= ~bit;
                broken |= bit;
                continue;
            }
            var lower = BodySpatialIndex.find(world, belowId).orElse(null);
            var upper = BodySpatialIndex.find(world, pages.get(page)).orElse(null);
            var socket = mount!=null?mount.socket:page == 1 ? OrbitalStationEngineering.TOP_SOCKET : OrbitalStationPage.roofSocket(page - 1);
            Vec3d joint = lower != null ? lower.localToWorld(Vec3d.ofCenter(socket)) :
                    upper != null ? upper.localToWorld(Vec3d.ofCenter(mount==null?OrbitalStationPage.BOTTOM_SOCKET:BlockPos.ORIGIN)) : null;
            boolean nearby = joint != null && world.getPlayers().stream().anyMatch(p -> p.isAlive() && !p.isSpectator() && p.squaredDistanceTo(joint) < 56 * 56);
            if (prior != null) {
                if (nearby) welded |= bit;
                else {
                    registry.remove(id);
                    welded &= ~bit;
                }
            } else if (nearby && lower != null && upper != null && (mount==null?OrbitalStationPage.dockingFacesMeet(lower, socket, upper):mount.aligned(lower,upper))) {
                if (registry.links().size() >= BodyJointRegistry.MAX_JOINTS ||
                        registry.forBody(belowId).size() >= BodyJointRegistry.MAX_PER_BODY ||
                        registry.forBody(upper.getUuid()).size() >= BodyJointRegistry.MAX_PER_BODY) continue;
                if(mount==null)OrbitalStationPage.weld(world,id,lower,socket,upper);
                else registry.add(world,lower,upper,mount.link(id,belowId,upper.getUuid()));
                welded |= bit;
            }
        }
        return welded != oldWelded || broken != oldBroken;
    }

    void write(NbtCompound tag) {
        if (laser.hasState()) tag.put("LaserCycle", laser.write());
        if (!started) return;
        var station = new NbtCompound();
        station.putInt("layout", 1);
        station.putInt("welded", welded);
        station.putInt("broken", broken);
        station.putInt("destroyed",destroyed);
        station.putInt("offline",offline);station.putInt("deployed",deployed);
        if (frame != null) {
            var p = frame.pose();
            put(station,"origin", p.centre()); put(station,"velocity", p.velocity()); put(station,"spin", p.angularVelocity());
            station.putDouble("qx",p.rotation().x()); station.putDouble("qy",p.rotation().y());
            station.putDouble("qz",p.rotation().z()); station.putDouble("qw",p.rotation().w());
        }
        tag.put("Station", station);
    }

    void read(NbtCompound outer) {
        var tag = outer.getCompound("Station");
        laser.read(outer.contains("LaserCycle") ? outer.getCompound("LaserCycle") : tag.getCompound("laser"));
        if (tag.getInt("layout") != 1) return;
        started = true;
        destroyed=tag.getInt("destroyed")&15;
        offline=tag.getInt("offline")&15;deployed=tag.getInt("deployed")&15;
        welded = tag.getInt("welded"); broken = tag.getInt("broken");
        if (tag.contains("originX") && tag.contains("qw")) {
            var q = new Quat(tag.getDouble("qx"),tag.getDouble("qy"),tag.getDouble("qz"),tag.getDouble("qw"));
            var pose = new AsteroidOrbitRecord.Pose(get(tag,"origin"), q, get(tag,"velocity"), get(tag,"spin"));
            frame = new AsteroidOrbitSystem.BeltStationFrame(Long.MIN_VALUE, pose); // Server time cannot replay absent physical ticks.
        }
    }

    private static Vec3d get(NbtCompound tag,String key) {
        return new Vec3d(tag.getDouble(key+"X"), tag.getDouble(key+"Y"), tag.getDouble(key+"Z"));
    }
    private static void put(NbtCompound tag,String key,Vec3d v) {
        tag.putDouble(key+"X",v.x); tag.putDouble(key+"Y",v.y); tag.putDouble(key+"Z",v.z);
    }
}
