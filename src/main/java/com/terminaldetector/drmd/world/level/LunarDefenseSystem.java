package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.client.portal.PortalTransform.Vec3;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.mechanism.HeavyOperatorSystem;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerEntityEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerLifecycleEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerWorldEvents;
import com.terminaldetector.drmd.world.mega.SkyUfoBeaconItem;
import com.terminaldetector.drmd.world.mega.SkyUfoEntity;
import net.minecraft.block.Blocks;
import net.minecraft.world.GameRules;
import net.minecraft.world.Difficulty;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.PersistentState;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.UUID;

/** Two finite surface stations and one powered logistics hangar.
 * No terrain edits, generation requests, remote tickets, replacement actors or new gun AI.
 * Cleared sites remain cleared; unloading an intact sentry never creates a replacement. */
public final class LunarDefenseSystem {
    private static final String SAVE_KEY="drmd_lunar_defenses",TAG="drmd.lunar.sentry.",STATION="drmd.lunar.station.v1=";
    private static final String HANGAR="drmd.lunar.hangar.1";
    private static final int CADENCE=20,ACTIVATION_RANGE=72,MAX_PLAYERS_PER_CHECK=32;
    private static final Quat UNDERSIDE=ImmPtlQuaternions.rotationByDegrees(new Vec3(1,0,0),180);
    private static final Map<ServerWorld,Visits> VISITS=new WeakHashMap<>();
    private static final class Visits {int playerCursor,siteCursor,hangarCursor;boolean warned;}
    record Site(int id,int x,int z,boolean upper) {
        Vec3d reference(ContinuumAltitudeProfile.MoonBounds moon){
            int pole=upper?moon.maxY():moon.minY();
            return new Vec3d(x+.5,pole+(upper?4:-4),z+.5);
        }
        Quat rotation(){return upper?new Quat(0,0,0,1):UNDERSIDE;}
    }
    /** Saved physical control reference, never a per-tick pose assignment. */
    public record Station(Vec3 origin,Quat rotation){
        public Station{
            double n=rotation.x()*rotation.x()+rotation.y()*rotation.y()+rotation.z()*rotation.z()+rotation.w()*rotation.w();
            if(!Double.isFinite(origin.lengthSquared())||!Double.isFinite(n)||Math.abs(n-1)>.000001)
                throw new IllegalArgumentException("invalid station reference");
        }
        public Vec3 centre(Vec3 localCentre){return origin.plus(rotation.rotate(localCentre));}
        public Vec3 angularError(Quat current){
            var delta=ImmPtlQuaternions.hamiltonProduct(rotation,current.inverse()).normalized();
            var axis=new Vec3(delta.x(),delta.y(),delta.z());double length=axis.length();
            return length<1e-8?new Vec3(0,0,0):axis.scaled((delta.w()<0?-1:1)*2*Math.atan2(length,Math.abs(delta.w()))/length);
        }
        String tag(){return STATION+origin.x()+","+origin.y()+","+origin.z()+","+rotation.x()+","+rotation.y()+","+rotation.z()+","+rotation.w();}
    }
    public static boolean isSentry(BlockBodyEntity body){return body.getCommandTags().contains(TAG+0)||body.getCommandTags().contains(TAG+1);}
    public static Optional<Station> station(BlockBodyEntity root){
        if(!isSentry(root)||!ContinuumAltitudeProfile.hasCubicMoon(root.getWorld()))return Optional.empty();
        Station reference=null;
        for(var tag:root.getCommandTags())if(tag.startsWith("drmd.lunar.station.")){
            var decoded=readStation(tag);if(reference!=null||decoded.isEmpty())return Optional.empty();reference=decoded.get();
        }
        return Optional.ofNullable(reference);
    }
    static Optional<Station> readStation(String tag){
        if(!tag.startsWith(STATION))return Optional.empty();
        var parts=tag.substring(STATION.length()).split(",",-1);if(parts.length!=7)return Optional.empty();
        try{return Optional.of(new Station(new Vec3(Double.parseDouble(parts[0]),Double.parseDouble(parts[1]),Double.parseDouble(parts[2])),
            new Quat(Double.parseDouble(parts[3]),Double.parseDouble(parts[4]),Double.parseDouble(parts[5]),Double.parseDouble(parts[6]))));}
        catch(IllegalArgumentException invalid){return Optional.empty();}
    }
    private LunarDefenseSystem(){}
    public static void register(){
        ServerTickEvents.END_WORLD_TICK.register(LunarDefenseSystem::tick);
        // Loaded entity provenance repairs an older interrupted authoring save, never absence.
        ServerEntityEvents.ENTITY_LOAD.register((entity,world)->{
            if(!(entity instanceof BlockBodyEntity)||!ContinuumAltitudeProfile.hasCubicMoon(world))return;
            if(entity instanceof SkyUfoEntity && entity.getCommandTags().contains(HANGAR))
                saved(world).reserveHangar(entity.getUuid());
            for(int id=0;id<2;id++)if(entity.getCommandTags().contains(TAG+id))saved(world).reserve(id);
        });
        ServerWorldEvents.UNLOAD.register((server,world)->VISITS.remove(world));
        ServerLifecycleEvents.SERVER_STOPPED.register(server->VISITS.clear());
    }
    static List<Site> sites(long seed){
        long mix=seed^(seed>>>32)^0x4c554e41524cL;
        int side=(mix&1)==0?1:-1,z=((int)(mix>>>1)&3)*8-12;
        return List.of(new Site(0,ContinuumAltitudeProfile.MOON_LANDING_X+24*side,z,false),
            new Site(1,ContinuumAltitudeProfile.MOON_LANDING_X-24*side,-z,true));
    }
    private static void tick(ServerWorld world){
        if(world.getTime()%CADENCE!=0||!ContinuumAltitudeProfile.hasCubicMoon(world)||world.getPlayers().isEmpty())return;
        var visit=VISITS.computeIfAbsent(world,w->new Visits());var players=world.getPlayers();
        int count=Math.min(MAX_PLAYERS_PER_CHECK,players.size()),first=Math.floorMod(visit.playerCursor,players.size());
        visit.playerCursor=(first+count)%players.size();
        var ledger=saved(world);
        if(ledger.readOnly())return;
        var scale=PlanetScale.of(world);
        if(scale!=null && ledger.hangar==null && world.getTime()%40==0
                && launch(world,scale,ledger,visit)) return;
        var sites=sites(world.getSeed());
        var moon=ContinuumAltitudeProfile.moonBounds(world);
        for(int n=0;n<sites.size();n++){
            var site=sites.get(Math.floorMod(visit.siteCursor++,sites.size()));
            if(ledger.claimed(site.id()))continue;
            var reference=site.reference(moon);
            boolean entrant=false;
            for(int i=0;i<count;i++){
                var p=players.get((first+i)%players.size());
                if(p.isAlive()&&!p.isSpectator()&&!p.isCreative()
                    &&p.getPos().squaredDistanceTo(reference)<=ACTIVATION_RANGE*ACTIVATION_RANGE){entrant=true;break;}
            }
            if(!entrant)continue;
            Vec3d origin=origin(world,site,moon);if(origin==null)continue;
            // Reserve before entity publication. The existing factory rolls back all three
            // bodies/joints on failure; a normal unload or destruction never clears this bit.
            if(!ledger.reserve(site.id()))continue;
            try{
                var assembly=HeavyOperatorSystem.assembleLaserSentry(world,origin,site.rotation());
                for(var body:assembly.bodies())body.addCommandTag(TAG+site.id());
                assembly.base().addCommandTag(new Station(new Vec3(origin.x,origin.y,origin.z),site.rotation()).tag());
                DescentMod.LOGGER.info("Lunar laser sentry {} deployed at {} (three physical modules)",site.id(),origin);
            }catch(IllegalArgumentException|IllegalStateException refused){
                ledger.releaseUnpublished(site.id());
                if(!visit.warned){visit.warned=true;DescentMod.LOGGER.debug("Lunar sentry waits for a clear, available assembly site",refused);}
            }
            return; // At most one bounded authoring attempt per world and second.
        }
    }
    /** A single persisted hull. Power, the ship and the full launch envelope
     * have to be present together. Never replenish a captured or destroyed UFO. */
    private static boolean launch(ServerWorld world,PlanetScale scale,Saved ledger,Visits visit) {
        if (world.getDifficulty()==Difficulty.PEACEFUL || !world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING)
                || !com.terminaldetector.drmd.world.fate.WorldEndings.allowMachineSpawn(world.getServer())) return false;
        var power=LunarDistricts.of(scale).hangarPower();
        var players=world.getPlayers();
        boolean nearby=false;
        for(int i=0;i<Math.min(MAX_PLAYERS_PER_CHECK,players.size());i++) {
            var player=players.get(Math.floorMod(visit.hangarCursor++,players.size()));
            if(player.isAlive() && !player.isSpectator() && !player.isCreative()
                    && power.getSquaredDistance(player.getPos())<=96*96) { nearby=true;break; }
        }
        if(!nearby || ArchonReactor.isFailed(world)) return false;
        var access=WorldAccess.of(world);
        if(access.readIfLoaded(power).filter(s->s.isOf(Blocks.REDSTONE_BLOCK)).isEmpty()) return false;
        // The four powered lamps are also the hardwired clamps around the supply.
        for (var side:net.minecraft.util.math.Direction.Type.HORIZONTAL)
            if (access.readIfLoaded(power.offset(side)).filter(s->s.isOf(Blocks.REDSTONE_LAMP)
                    && s.get(net.minecraft.state.property.Properties.LIT)).isEmpty()) return false;
        var ship=SkyUfoBeaconItem.prepareLaunch(world,power.east(32).up(16)).ship();
        if (ship==null || !ship.addCommandTag(HANGAR) || !ledger.reserveHangar(ship.getUuid())) return false;
        if (world.spawnEntity(ship)) return true;
        ledger.releaseHangar(ship.getUuid());
        return false;
    }

    private static Vec3d origin(ServerWorld world,Site site,ContinuumAltitudeProfile.MoonBounds moon){
        if(!site.upper()){
            // Density is exactly zero at the analytic base: read the real first
            // solid skin instead of assuming that boundary block became stone.
            int base=moon.minY();
            if(!available(world,new Box(site.x()-4,base-8,site.z()-5,site.x()+7,base+19,site.z()+5)))return null;
            var access=WorldAccess.of(world);int lowest=Integer.MAX_VALUE;
            for(int x=site.x()-2;x<=site.x()+4;x++)for(int z=site.z()-3;z<=site.z()+1;z++){
                boolean found=false;
                for(int y=base;y<base+17;y++){
                    var p=new BlockPos(x,y,z);var state=access.readIfLoaded(p);if(state.isEmpty())return null;
                    if(!state.get().getCollisionShape(world,p).isEmpty()){lowest=Math.min(lowest,y);found=true;break;}
                }
                if(!found)return null; // An excavated or missing mount is respected.
            }
            // Local +Y is the outward -world-Y normal. The root deck touches the
            // first solid skin; gun/joint geometry extends into actual vacuum.
            return new Vec3d(site.x(),lowest-1,site.z());
        }
        // No heightmap query: it could request a remote native column. Read a fixed
        // 35-column/128-block envelope, only after every queried cube is FULL.
        int top=moon.maxY(),bottom=top-128;
        if(!available(world,new Box(site.x()-3,bottom-1,site.z()-3,site.x()+7,top+9,site.z()+5)))return null;
        var access=WorldAccess.of(world);int highest=Integer.MIN_VALUE;
        for(int x=site.x()-2;x<=site.x()+4;x++)for(int z=site.z()-2;z<=site.z()+2;z++){
            boolean found=false;
            for(int y=top-1;y>=bottom;y--){
                var p=new BlockPos(x,y,z);var state=access.readIfLoaded(p);
                if(state.isEmpty())return null;
                if(!state.get().getCollisionShape(world,p).isEmpty()) {highest=Math.max(highest,y);found=true;break;}
            }
            if(!found)return null;
        }
        return new Vec3d(site.x(),highest+2,site.z());
    }
    private static boolean available(ServerWorld world,Box bounds){
        if(bounds.minY<world.getBottomY()||bounds.maxY>world.getTopY()||!world.getWorldBorder().contains(bounds))return false;
        var access=WorldAccess.of(world);
        var low=D6ChunkPos.ofBlock((int)Math.floor(bounds.minX)-1,(int)Math.floor(bounds.minY)-1,(int)Math.floor(bounds.minZ)-1);
        var high=D6ChunkPos.ofBlock((int)Math.floor(bounds.maxX)+1,(int)Math.floor(bounds.maxY)+1,(int)Math.floor(bounds.maxZ)+1);
        int checks=0;
        for(int x=low.x();x<=high.x();x++)for(int y=low.y();y<=high.y();y++)for(int z=low.z();z<=high.z();z++){
            if(++checks>64||!access.isVolumeAvailable(new D6ChunkPos(x,y,z)))return false;
        }
        return true;
    }
    private static Saved saved(ServerWorld world){return world.getPersistentStateManager().getOrCreate(new PersistentState.Type<>(Saved::new,Saved::read,null),SAVE_KEY);}
    static final class Saved extends PersistentState {
        private int deployed;private NbtCompound opaque;
        private UUID hangar;
        boolean reserveHangar(UUID id){
            if(id==null || readOnly() || hangar!=null)return false;
            hangar=id;markDirty();return true;
        }
        private void releaseHangar(UUID id){
            if(!readOnly() && id.equals(hangar)){hangar=null;markDirty();}
        }
        boolean readOnly(){return opaque!=null;}
        boolean claimed(int id){return id<0||id>=2||readOnly()||(deployed&(1<<id))!=0;}
        boolean reserve(int id){if(claimed(id))return false;deployed|=1<<id;markDirty();return true;}
        void releaseUnpublished(int id){if(!readOnly()&&id>=0&&id<2){deployed&=~(1<<id);markDirty();}}
        static Saved read(NbtCompound n,RegistryWrapper.WrapperLookup registries){
            var s=new Saved();
            if(!n.contains("schema",NbtElement.INT_TYPE)||n.getInt("schema")!=1
                ||!n.contains("deployed",NbtElement.INT_TYPE)||n.getInt("deployed")<0||(n.getInt("deployed")&~3)!=0)s.opaque=n.copy();
            else if (n.contains("hangar") && !n.containsUuid("hangar")) s.opaque=n.copy();
            else {
                s.deployed=n.getInt("deployed");
                if(n.containsUuid("hangar"))s.hangar=n.getUuid("hangar");
            }
            return s;
        }
        @Override public NbtCompound writeNbt(NbtCompound n,RegistryWrapper.WrapperLookup registries){
            if(opaque!=null)return opaque.copy();
            if(hangar!=null)n.putUuid("hangar",hangar);
            n.putInt("schema",1);n.putInt("deployed",deployed);return n;
        }
    }
}
