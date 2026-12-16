package com.terminaldetector.drmd.world.orbit;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyJointRegistry;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.nbt.NbtCompound;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.energy.EnergySystem;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.Arrays;
import java.util.List;
import java.util.WeakHashMap;
import java.util.UUID;

/** Shared material frame of the paged station. Entity grids own all edits once materialized. */
final class OrbitalStationState {
    final OrbitalStationLaser laser = new OrbitalStationLaser();
    boolean started;
    long breach=-1;
    boolean reactorLost, pendingRupture, feedCut, capturedDock;

    /** Keep the campaign clock independent of chunk tickets. The physical
     * rupture still waits for the actual loaded neighbourhood. */
    boolean advanceBreach(long now,boolean restored) {
        if(reactorLost || breach<0 || !restored && now<breach) return false;
        breach=-1;
        if(!restored) reactorLost=pendingRupture=true;
        return true;
    }

    boolean consumeRupture() {
        if(!reactorLost || !pendingRupture) return false;
        pendingRupture=false;
        return true;
    }

    StationSignal signal() {
        if (reactorLost) return StationSignal.DESTROYED;
        if (breach>=0 || feedCut || !online(0) || circuits(0)==0) return StationSignal.OFFLINE;
        if (capturedDock || owners[3]!=null) return StationSignal.CAPTURED;
        return gridOnline()?StationSignal.ACTIVE:StationSignal.OFFLINE;
    }

    /** Import the old moving station exactly once. Its physical grids and
     * weld receipts stay in their saves. Never replay a shot from the old orbit. */
    void adoptHalo(NbtCompound fixed, StationSignal prior) {
        started=true;
        frame=null;
        laser.read(fixed.getCompound("laser"));
        if (fixed.contains("breach")) breach=fixed.getLong("breach");
        reactorLost=prior==StationSignal.DESTROYED;
        capturedDock=prior==StationSignal.CAPTURED;
        // The first page now docks to the real keel. The retired engineering weld
        // is no longer a grid connection and must not trip the entire power bus.
        welded &= ~1;
        broken &= ~1;
    }
    AsteroidOrbitSystem.BeltStationFrame frame;
    private int welded, broken;
    private int offline, deployed;
    // Two bits per district. A zero mask is also the safe default for pre-circuit saves.
    private int failedCircuits;
    private final UUID[] owners = new UUID[4];
    private boolean gravityBypass, passageLock;
    private final WeakHashMap<ServerPlayerEntity,Integer> briefed = new WeakHashMap<>();
    // Do not hold world references or scan the bridge conduits every five ticks.
    private final long[] revisions = new long[4];
    private final int[] entities = {-1,-1,-1,-1};
    private final boolean[] indicatorDirty = {true,true,true,true};
    private static final Vec3 DECK_GRAVITY=new Vec3(0,-4,0), ZERO=new Vec3(0,0,0);
    private static final int FIRST_WING=OrbitalStationPage.COUNT+1;

    int circuits(int wing) { return ~(failedCircuits >>> (wing*2)) & 3; }

    // House power and deck gravity are independent of autonomous operation.
    boolean gridOnline(){
        return !capturedDock && online(0) && online(3) && owners[3]==null && circuits(0)!=0 && circuits(3)!=0;
    }
    private boolean online(int wing){
        int severed=1<<(FIRST_WING+wing-1);
        return !reactorLost && breach<0 && (broken&(severed|((1<<CitadelMount.PAGE)-1)))==0&&(offline&(1<<wing))==0;
    }
    private int destroyed, previousIndicator;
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
        if (!online(0)) return "POWER_LOSS";
        return owners[wing]==null?"ONLINE":"CAPTURED";
    }

    private boolean samplePanel(int wing, BlockBodyEntity body) {
        if (entities[wing]==body.getId() && revisions[wing]==body.shapeRevision()) return false;
        entities[wing]=body.getId();
        revisions[wing]=body.shapeRevision();
        indicatorDirty[wing]=true;
        var previous=owners[wing];
        int old=offline, oldCircuits=failedCircuits;
        for (int lane=0;lane<2;lane++) {
            int bit=1<<(wing*2+lane);
            if (CitadelPlant.fault(body,wing,lane)==null) failedCircuits&=~bit;
            else failedCircuits|=bit;
        }
        if (CitadelWing.fed(body,wing)) offline&=~(1<<wing);
        else {
            offline|=1<<wing;
            // Loss of generation is temporary. A removed terminal itself loses its credentials.
            if (!CitadelWing.panel(body,wing)) release(wing);
        }
        return old!=offline || oldCircuits!=failedCircuits || previous!=owners[wing];
    }

    boolean rememberPanel(int wing,BlockBodyEntity body) {
        boolean changed=samplePanel(wing,body);
        entities[wing]=-1;
        return changed;
    }

    private void release(int wing) {
        owners[wing]=null;
        if (wing==3) capturedDock=false;
        if (wing==0) gravityBypass=false;
        if (wing==3) passageLock=false;
    }

    private static Text label(int wing) {
        return Text.translatable("citadel.drmd.district."+wing);
    }

    private static void notice(ServerPlayerEntity player,String key,Object... values) {
        player.sendMessage(Text.translatable("citadel.drmd."+key,values),false);
    }

    private void reportFaults(ServerPlayerEntity player, int wing, BlockBodyEntity body) {
        if (circuits(wing)==3 || (destroyed & (1<<wing))!=0) return;
        notice(player,"circuits",Text.translatable("citadel.drmd.machine."+wing),Integer.bitCount(circuits(wing)));
        if (body==null) return;
        for (int lane=0;lane<2;lane++) {
            var part=CitadelPlant.fault(body,wing,lane);
            if (part!=null) notice(player,"repair_at",part.material().getName(),part.cell().toShortString());
        }
    }

    void usePassage(ServerPlayerEntity player,BlockBodyEntity body,int wing,BlockPos local) {
        samplePanel(wing,body);
        if (!online(0) || !online(wing)) notice(player,"offline",label(wing));
        // The two command masts transmit to independent lanes in the district's
        // local frame. A severed lane falls back to local operation immediately.
        else if (passageLock && online(3) && (circuits(3)&(local.getZ()<0?1:2))!=0
                && !player.getUuid().equals(owners[3]) && !player.getUuid().equals(owners[wing]))
            notice(player,"lock_denied");
        else if (!CitadelWing.togglePassage(player,body,wing,local)) notice(player,"passage_blocked");
    }

    /** Access is acquired in person. Repeated use services the selected function.
     * Power cycling and releasing a claim never reset the one-shot garrison budget. */
    void access(ServerPlayerEntity player, BlockBodyEntity body, int wing, Runnable readArchive) {
        var actor=player.getUuid();
        samplePanel(wing,body);
        if(owners[wing]!=null && !owners[wing].equals(actor)) {
            notice(player,"occupied",label(wing));
            return;
        }
        if(player.isSneaking() && owners[wing]!=null) {
            release(wing);
            notice(player,"release",label(wing));
            return;
        }
        if (!online(0) || !online(wing)) {
            notice(player,"offline",label(wing));
            return;
        }
        reportFaults(player,wing,body);
        if(owners[wing]==null) {
            owners[wing]=actor;
            notice(player,"claim",label(wing));
            notice(player,"service."+wing);
            if(wing==1)notice(player,"dock_hint");
            if(wing==3)notice(player,"lock_hint");
            return;
        }
        // Keep emergency gravity and local diagnostics available even with the machines down.
        if ((wing==1 || wing==2) && circuits(wing)==0) return;
        switch(wing) {
            case 0 -> {
                gravityBypass=!gravityBypass;
                notice(player,gravityBypass?"gravity_off":"gravity_on");
            }
            case 1 -> service(player,Integer.bitCount(circuits(wing)));
            case 2 -> {
                if(!CitadelWing.openBypass(player,body,circuits(wing))) notice(player,"blocked");
                readArchive.run();
            }
            case 3 -> {
                if (player.getOffHandStack().isOf(Items.REDSTONE)) {
                    if (!passageLock && circuits(3)==0) return;
                    passageLock=!passageLock;
                    if (passageLock) notice(player,"lock_enabled",Integer.bitCount(circuits(3)));
                    else notice(player,"lock_disabled");
                    return;
                }
                if (passageLock) notice(player,"lock_enabled",Integer.bitCount(circuits(3)));
                notice(player,"lock_hint");
                for(int i=0;i<4;i++) {
                    if (i!=wing) {
                        if (circuits(wing)==0) continue;
                        reportFaults(player,i,null);
                    }
                    String status=districtStatus(i).toLowerCase(java.util.Locale.ROOT);
                    notice(player,"report",label(i),Text.translatable("citadel.drmd.state."+status),
                            Text.translatable("citadel.drmd."+((deployed&(1<<i))!=0?"deployed":"standby")));
                }
            }
        }
    }

    /** Capturing production makes its six existing machine beds service the
     * owner's suit. The arm on a failed line cannot borrow the other line's feed. */
    boolean serviceDock(ServerPlayerEntity player,BlockBodyEntity workshop) {
        if(!player.getUuid().equals(owners[1])||!player.isAlive()||player.isSpectator()||player.hasVehicle()
                ||player.getWorld()!=workshop.getWorld()||workshop.isRemoved()
                ||!online(0)||!online(1)||circuits(1)==0)return false;
        var data=DescentPlayerData.get(player);
        if(!data.isEnabled()||!CitadelWing.onServiceBed(workshop,player.getBoundingBox().getCenter(),circuits(1)))return false;
        boolean energy=data.getEnergy()<data.getEnergyMax();
        boolean shield=data.getShield()<data.getShieldMax();
        if(!energy&&!shield)return false;
        if(energy)EnergySystem.add(data,10f);
        if(shield)data.setShield(Math.min(data.getShieldMax(),data.getShield()+10f));
        return true;
    }

    private static void service(ServerPlayerEntity player,int lines) {
        var tool=player.getOffHandStack();
        if (tool.getCount()!=1 || !tool.isDamageable() || !tool.isDamaged()) {
            notice(player,"service.1");
            return;
        }
        var inventory=player.getInventory();
        if (!player.isCreative()) {
            int slot=0;
            while (slot<36 && !inventory.getStack(slot).isOf(Items.IRON_INGOT)) slot++;
            if (slot==36) { notice(player,"need_iron"); return; }
            inventory.getStack(slot).decrement(1);
        }
        int restored=Math.min(tool.getDamage(),Math.clamp(tool.getMaxDamage()/(lines==2?4:8),1,64*lines));
        tool.setDamage(tool.getDamage()-restored);
        inventory.markDirty();
        player.currentScreenHandler.sendContentUpdates();
        notice(player,"repaired",restored);
    }

    /** One district hint per player session, only at the actual local panel. */
    private void brief(ServerWorld world,BlockBodyEntity body,int wing) {
        if (world.getTime()%20!=0 || !CitadelWing.panel(body,wing)) return;
        var panel=body.localToWorld(Vec3d.ofCenter(CitadelWing.switchPos(wing)));
        int flag=1<<wing;
        for(var player:world.getPlayers()) {
            if (!player.isAlive() || player.isSpectator() || player.squaredDistanceTo(panel)>12*12)continue;
            int seen=briefed.getOrDefault(player,0);
            if((seen&flag)!=0)continue;
            briefed.put(player,seen|flag);
            notice(player,"intro",label(wing));
        }
    }

    // Unloaded physical sections keep their last observed switch position.
    // The guard ledger is separate from the switch mask: cycling a lever does not farm mobs.
    boolean updateDistricts(ServerWorld world,List<UUID> pages,java.util.function.Predicate<UUID> destroyed){
        if(!started||pages.size()<FIRST_WING+4)return false;
        int previous=offline,previousGuards=deployed,previousBreaks=broken,previousLost=this.destroyed;
        boolean changed=false;
        // A destroyed segment below the hub cannot carry the bus even if it was never
        // welded while the player was nearby. No chunk loads to inspect absent parts.
        for (int page=1;page<=CitadelMount.PAGE;page++)
            if(destroyed.test(pages.get(page))) broken|=1<<(page-1);
        for(int i=0;i<4;i++){
            int bit=1<<i;
            var id=pages.get(FIRST_WING+i);
            if(destroyed.test(id)){this.destroyed|=bit;offline|=bit;release(i);continue;}
            var body=BodySpatialIndex.find(world,id).orElse(null);
            if(body!=null) changed|=samplePanel(i,body);
        }
        int lost=powerLoss();
        for(int i=0;i<4;i++){
            var body=BodySpatialIndex.find(world,pages.get(FIRST_WING+i)).orElse(null);
            if(body==null)continue;
            brief(world,body,i);
            boolean active=(lost&(1<<i))==0;
            var gravity=active&&!gravityBypass?DECK_GRAVITY:ZERO;
            body.setPassengerRoomGravity(gravity);
            if(indicatorDirty[i] || (previousIndicator&(1<<i))!=(lost&(1<<i))) {
                CitadelWing.indicate(body,active,circuits(i));
                indicatorDirty[i]=false;
            }
            if(i==1&&active&&owners[1]!=null&&world.getTime()%10==0&&!body.boardingMotionPaused()) {
                var pilot=world.getServer().getPlayerManager().getPlayer(owners[1]);
                if(pilot!=null&&serviceDock(pilot,body)) {
                    var data=DescentPlayerData.get(pilot);
                    ModNetworking.syncPlayer(pilot,data);
                    pilot.sendMessage(Text.translatable("citadel.drmd.dock_charge",
                            Math.round(data.getEnergy()),Math.round(data.getShield())),true);
                }
            }
            if(!active || owners[i]!=null || owners[1]!=null || circuits(1)==0
                    ||!online(1)||!gridOnline()||(deployed&(1<<i))!=0
                    ||world.getDifficulty()==Difficulty.PEACEFUL||world.getTime()%(circuits(1)==3?40:80)!=0||body.boardingMotionPaused())continue;
            var bay=CitadelWing.guardPos(i);
            if(body.getLocalBlock(bay.down()).isAir())continue;
            var pos=body.localToWorld(Vec3d.ofCenter(bay).add(0,1.5,0));
            int range=24*Integer.bitCount(circuits(3));
            boolean approached=world.getPlayers().stream().anyMatch(player->{
                var mode=player.interactionManager.getGameMode();
                return (mode==GameMode.SURVIVAL||mode==GameMode.ADVENTURE)&&player.isAlive()&&player.squaredDistanceTo(pos)<range*range;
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
        previousIndicator=lost;
        return changed||previousLost!=this.destroyed||previous!=offline||previousGuards!=deployed||previousBreaks!=broken;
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
    boolean updateWelds(ServerWorld world, UUID station, List<UUID> pages) {
        return updateWelds(world,station,null,pages);
    }

    boolean updateWelds(ServerWorld world, UUID station, UUID engineering, List<UUID> pages) {
        if (!started) return false;
        var registry = BodyJointRegistry.get(world);
        int oldWelded = welded, oldBroken = broken;
        for (int page = engineering==null?2:1; page < pages.size(); page++) {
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
            var mate = mount==null?OrbitalStationPage.BOTTOM_SOCKET:BlockPos.ORIGIN;
            // Dormant interfaces have no live solver link. Removing either
            // physical attachment still severs a previously connected assembly.
            if ((lower!=null && lower.getLocalBlock(socket).isAir())
                    || (upper!=null && upper.getLocalBlock(mate).isAir())) {
                if (prior!=null) registry.remove(id);
                welded&=~bit;
                broken|=bit;
                continue;
            }
            Vec3d joint = lower != null ? lower.localToWorld(Vec3d.ofCenter(socket)) :
                    upper != null ? upper.localToWorld(Vec3d.ofCenter(mate)) : null;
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
        station.putLong("breach",breach);
        station.putBoolean("reactorLost",reactorLost);
        station.putBoolean("pendingRupture",pendingRupture);
        station.putBoolean("feedCut",feedCut);
        station.putBoolean("capturedDock",capturedDock);
        station.putInt("welded", welded);
        station.putInt("broken", broken);
        station.putInt("destroyed",destroyed);
        station.putInt("failedCircuits",failedCircuits);
        for (int i=0;i<4;i++) if (owners[i]!=null) station.putUuid("districtOwner"+i,owners[i]);
        if (gravityBypass) station.putBoolean("gravityBypass",true);
        if (passageLock) station.putBoolean("passageLock",true);
        station.putInt("offline",offline);station.putInt("deployed",deployed);
        if (frame != null && !HaloFrame.fixed(frame)) {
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
        breach=tag.contains("breach")?tag.getLong("breach"):-1;
        reactorLost=tag.getBoolean("reactorLost");
        pendingRupture=reactorLost && tag.getBoolean("pendingRupture");
        feedCut=tag.getBoolean("feedCut");
        capturedDock=tag.getBoolean("capturedDock");
        destroyed=tag.getInt("destroyed")&15;
        failedCircuits=tag.getInt("failedCircuits")&255;
        Arrays.fill(entities,-1);
        for (int i=0;i<4;i++) owners[i]=tag.containsUuid("districtOwner"+i) && (destroyed&(1<<i))==0
                ? tag.getUuid("districtOwner"+i) : null;
        gravityBypass=owners[0]!=null && tag.getBoolean("gravityBypass");
        passageLock=owners[3]!=null && tag.getBoolean("passageLock");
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
