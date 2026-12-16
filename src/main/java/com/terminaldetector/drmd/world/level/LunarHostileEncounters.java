package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.ai.AiRole;
import com.terminaldetector.drmd.ai.HostileEnvironment;
import com.terminaldetector.drmd.ai.LunarDronePattern;
import com.terminaldetector.drmd.d6.D6ChunkPos;
import com.terminaldetector.drmd.entity.*;
import com.terminaldetector.drmd.entity.mob.ShapesInfantryEntity;
import com.terminaldetector.drmd.entity.mob.TripodEntity;
import com.terminaldetector.drmd.entity.mob.TripodClass;
import com.terminaldetector.drmd.entity.mob.TripodSupport;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.end.EndReactorBossEntity;
import com.terminaldetector.drmd.world.mega.ReactorKeeperEntity;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.*;
import net.minecraft.entity.*;
import net.minecraft.block.Blocks;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.*;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.math.*;
import net.minecraft.world.*;
import java.lang.ref.WeakReference;
import java.util.*;

/** Finite, saved encounters in loaded districts and around the exterior of the Archon Moon.
 * Actors keep their registered AI, movement, damage, energy and weapon clocks.
 * No terrain edits, generation requests, tickets, proxy players or manual entity ticks.
 */
public final class LunarHostileEncounters {
    public static final int INTERVAL=10, MAX_PER_PLAYER=24, MAX_WORLD=96;
    public static final int MAX_SPAWNS=2, MAX_SITES=8, MAX_BLOCK_READS=4096;
    public static final int MAX_OWNER_RECORDS=256, LIFETIME=6000, LOST_PLAYER_GRACE=200;
    public static final String TAG_PREFIX="drmd_lunar/", MARKER="drmd.lunar.mob";
    private static final String SAVE="drmd_lunar_encounters";
    private static final int PLAYER_CHECKS=32, RANGE=160;
    private static final Map<ServerWorld,Frame> FRAMES=new WeakHashMap<>();
    private static boolean registered;
    private enum Special { NONE, SHAPES_ROCKET, KEEPER, BOSS }
    record Variant(String key,EntityType<? extends MobEntity> type,AiRole role,boolean flying,Special special) {
        boolean ambient() { return special != Special.BOSS && special != Special.KEEPER; }

        MobEntity create(ServerWorld world) {
            var mob = type.create(world);
            if (mob instanceof TripodEntity walker) {
                walker.setTripodClass(key.equals("tripod") ? TripodClass.LIGHT : TripodClass.parse(key.substring(7)));
            }
            if (mob instanceof DroneEntity drone && role != null) drone.applyRole(role);
            if (mob instanceof ShapesInfantryEntity && special == Special.SHAPES_ROCKET)
                mob.equipStack(EquipmentSlot.MAINHAND, new ItemStack(ModItems.ROCKET_DUAL));
            return mob;
        }
    }
    private static final List<Variant> ROSTER=roster();
    private record Lease(UUID owner,String kind,long born,long until) {}
    private record Cursor(int variant,int site) {}
    private static final class Frame {
        final Map<UUID,WeakReference<MobEntity>> loaded=new HashMap<>();
        final Map<UUID,Long> absent=new HashMap<>();
        int playerCursor,sites,reads,spawned;long tick=Long.MIN_VALUE;
    }
    public record Stats(int reservedActors,int loadedActors,int sites,int blockReads,int spawned) {}
    private LunarHostileEncounters() {}

    /** Call once after ModEntities attributes/registrations are ready. */
    public static void register(){
        if(registered)return;registered=true;
        ServerTickEvents.END_WORLD_TICK.register(LunarHostileEncounters::tick);
        ServerEntityEvents.ENTITY_LOAD.register((entity,world)->loaded(world,entity));
        ServerEntityEvents.ENTITY_UNLOAD.register((entity,world)->{
            LunarDronePattern.onUnload(world,entity);
            var frame=FRAMES.get(world);if(frame!=null){frame.loaded.remove(entity.getUuid());frame.absent.remove(entity.getUuid());}
            if(entity instanceof MobEntity&&hasTag(entity)&&ContinuumAltitudeProfile.hasCubicMoon(world)){
                var reason=entity.getRemovalReason();
                if(reason==Entity.RemovalReason.KILLED||reason==Entity.RemovalReason.DISCARDED){
                    var state=saved(world);if(state.available()&&owns(state,entity)!=null)state.release(entity.getUuid());
                }
            }
        });
        ServerWorldEvents.UNLOAD.register((server,world)->{FRAMES.remove(world);LunarDronePattern.forget(world);});
        ServerLifecycleEvents.SERVER_STOPPED.register(server->FRAMES.clear());
    }
    public static Stats stats(ServerWorld world){
        var f=FRAMES.get(world);return f==null?new Stats(0,0,0,0,0):new Stats(saved(world).actors.size(),f.loaded.size(),f.sites,f.reads,f.spawned);
    }
    public static List<String> rosterKeys(){return ROSTER.stream().map(Variant::key).toList();}

    private static List<Variant> roster(){
        var out=new ArrayList<Variant>();
        for(var role:AiRole.values())out.add(new Variant("drone_"+role.id,ModEntities.DRONE,role,true,Special.NONE));
        for(var kind:FlightEnemyKind.values())out.add(new Variant(kind.id,kind.entityType(),kind.defaultRole,true,Special.NONE));
        out.add(new Variant("shapes_laser",ModEntities.SHAPES_INFANTRY,null,false,Special.NONE));
        out.add(new Variant("shapes_rocket",ModEntities.SHAPES_INFANTRY,null,false,Special.SHAPES_ROCKET));
        for(var size:TripodClass.values())out.add(new Variant(size==TripodClass.LIGHT?"tripod":"tripod_"+size.id(),ModEntities.TRIPOD,null,size==TripodClass.FLYING,Special.NONE));
        out.add(new Variant("scanner",ModEntities.SCANNER,null,true,Special.NONE));
        out.add(new Variant("spider_turret",ModEntities.SPIDER_TURRET,null,false,Special.NONE));
        out.add(new Variant("oblivion_seeker",ModEntities.OBLIVION_SEEKER,null,true,Special.NONE));
        out.add(new Variant("air_mine",ModEntities.AIR_MINE,null,true,Special.NONE));
        out.add(new Variant("reactor_keeper",ModEntities.REACTOR_KEEPER,null,true,Special.KEEPER));
        out.add(new Variant("end_reactor_boss",ModEntities.END_REACTOR_BOSS,null,true,Special.BOSS));
        out.add(new Variant("cube_guard",ModEntities.CUBE_GUARD,null,true,Special.NONE));
        return List.copyOf(out);
    }
    static List<Variant> ambientRoster() { return ROSTER.stream().filter(Variant::ambient).toList(); }
    private static Variant variant(String key){for(var v:ROSTER)if(v.key.equals(key))return v;return null;}
    private static boolean eligible(ServerWorld world,ServerPlayerEntity player){
        return !player.isRemoved()&&player.getWorld()==world&&player.isAlive()&&!player.isCreative()&&!player.isSpectator()
            &&LunarPatrol.inRange(PlanetScale.of(world),player.getPos());
    }
    private static boolean hasTag(Entity entity){return entity.getCommandTags().stream().anyMatch(t->t.startsWith(TAG_PREFIX));}
    private static String tag(Saved s,Lease lease){return TAG_PREFIX+s.nonce+"/"+lease.owner+"/"+lease.born+"/"+lease.until+"/"+lease.kind;}
    private static Lease owns(Saved s,Entity entity){
        if(!(entity instanceof MobEntity))return null;
        for(var t:entity.getCommandTags())if(t.startsWith(TAG_PREFIX))try{
            var p=t.substring(TAG_PREFIX.length()).split("/",-1);if(p.length!=5||!UUID.fromString(p[0]).equals(s.nonce))continue;
            var lease=new Lease(UUID.fromString(p[1]),p[4],Long.parseLong(p[2]),Long.parseLong(p[3]));var kind=variant(lease.kind);
            if(kind!=null&&entity.getType()==kind.type&&lease.born>=0&&lease.until>lease.born&&lease.until-lease.born==LIFETIME)return lease;
        }catch(IllegalArgumentException malformed){/* Unknown/user entities are never cleanup targets. */}
        return null;
    }
    private static void loaded(ServerWorld world,Entity entity){
        LunarDronePattern.onLoad(world,entity);
        if(!(entity instanceof MobEntity mob)||!hasTag(entity)||!ContinuumAltitudeProfile.hasCubicMoon(world))return;
        var state=saved(world);if(!state.available())return;var lease=owns(state,entity);if(lease==null)return;
        if(world.getTime()>=lease.until){state.release(entity.getUuid());entity.discard();return;}
        var known=state.actors.get(entity.getUuid());
        if(known!=null&&!known.equals(lease))return;
        if(known==null&&!state.reserve(entity.getUuid(),lease)){entity.discard();return;}
        if(mob instanceof DroneEntity drone)drone.assignLunarPatrol(LunarPatrol.district(PlanetScale.of(world),drone.getPos()));
        FRAMES.computeIfAbsent(world,w->new Frame()).loaded.put(entity.getUuid(),new WeakReference<>(mob));
    }
    private static void tick(ServerWorld world){
        if(!ContinuumAltitudeProfile.hasCubicMoon(world)||world.getServer().getTicks()%INTERVAL!=0)return;
        var frame=FRAMES.computeIfAbsent(world,w->new Frame());long tick=world.getServer().getTicks();if(frame.tick==tick)return;frame.tick=tick;
        frame.sites=frame.reads=frame.spawned=0;var state=saved(world);if(!state.available())return;
        long now=world.getTime();cleanup(world,state,frame,now);
        if(now<0||now>Long.MAX_VALUE-LIFETIME||!BestiarySpawns.enabled(world))return;
        // Rotate over the actual connection roster: no permanent first128-player cutoff.
        var players=world.getServer().getPlayerManager().getPlayerList();if(players.isEmpty())return;
        for(int i=0;i<Math.min(PLAYER_CHECKS,players.size())&&frame.spawned<MAX_SPAWNS&&frame.sites<MAX_SITES;i++){
            var player=players.get(Math.floorMod(frame.playerCursor++,players.size()));
            if(!eligible(world,player)||state.count(player.getUuid())>=MAX_PER_PLAYER||state.actors.size()>=MAX_WORLD)continue;
            attempt(world,state,frame,player,now);
        }
    }
    private static void cleanup(ServerWorld world,Saved state,Frame frame,long now){
        for(var entry:List.copyOf(state.actors.entrySet())){
            var id=entry.getKey();var lease=entry.getValue();var ref=frame.loaded.get(id);var mob=ref==null?null:ref.get();
            if(mob!=null&&(mob.isRemoved()||mob.getWorld()!=world)){frame.loaded.remove(id);mob=null;}
            if(now>=lease.until){if(mob!=null&&lease.equals(owns(state,mob)))mob.discard();state.release(id);frame.absent.remove(id);continue;}
            if(mob==null)continue; // Unloaded is not dead. Its reservation survives until expiry/reload.
            if(!lease.equals(owns(state,mob))){state.release(id);frame.loaded.remove(id);continue;}
            var owner=world.getServer().getPlayerManager().getPlayer(lease.owner);
            boolean near=owner!=null&&eligible(world,owner)&&owner.squaredDistanceTo(mob)<=RANGE*RANGE;
            if(!near){long lost=frame.absent.computeIfAbsent(id,k->now);if(now-lost>=LOST_PLAYER_GRACE){mob.discard();state.release(id);frame.absent.remove(id);}continue;}
            frame.absent.remove(id);
            if((mob.getTarget()==null||!HostileEnvironment.isHostileTarget(mob,mob.getTarget()))&&visible(world,mob,owner))mob.setTarget(owner);
        }
        frame.loaded.entrySet().removeIf(e->!state.actors.containsKey(e.getKey())||e.getValue().get()==null);
    }
    private static boolean visible(ServerWorld world,MobEntity mob,ServerPlayerEntity player){
        return HostileEnvironment.isHostileTarget(mob,player)&&mob.canTarget(player)
            &&WorldEditSafety.loadedSegment(world,mob.getEyePos(),player.getEyePos())&&mob.canSee(player);
    }
    private static void attempt(ServerWorld world,Saved state,Frame frame,ServerPlayerEntity player,long now){
        var cursor=state.cursor(player.getUuid());if(cursor==null)return;
        var playerPos=player.getPos();
        var scale=PlanetScale.of(world);
        var layer=LunarPatrol.district(scale,playerPos);
        if(layer==ArchonMoon.Layer.SHIELD||layer==ArchonMoon.Layer.REACTOR){
            var phase=ArchonReactor.phase(world);
            if(phase==com.terminaldetector.drmd.world.end.EndReactorState.Phase.CRITICAL
                ||phase==com.terminaldetector.drmd.world.end.EndReactorState.Phase.DEFEATED)return;
        }
        var district=LunarPatrol.districtRoster(layer);
        boolean darkApproach = district.isEmpty() && LunarPhase.illumination(world, playerPos) < .2f;
        var choice=district.isEmpty()?ROSTER.get(Math.floorMod(cursor.variant,ROSTER.size()))
            :variant(district.get(Math.floorMod(cursor.variant,district.size())));
        int rareLimit=choice.special==Special.BOSS?1:choice.special==Special.KEEPER?2:MAX_WORLD;
        if(state.kindCount(choice.key)>=rareLimit){state.advance(player.getUuid(),true);return;}
        for(int n=0;n<2&&frame.sites<MAX_SITES&&frame.reads<MAX_BLOCK_READS;n++){
            frame.sites++;cursor=state.cursor(player.getUuid());int index=cursor.site;state.advance(player.getUuid(),false);
            var candidate=LunarPatrol.candidate(playerPos,index,player.getUuid().hashCode(),choice.flying);
            if (darkApproach && choice.flying) candidate = playerPos.lerp(candidate, .82);
            if(!LunarPatrol.inRange(scale,candidate))continue;
            int x=MathHelper.floor(candidate.x),z=MathHelper.floor(candidate.z);
            double y=candidate.y;
            if(!choice.flying){
                var floor=floorY(world,frame,x,z,MathHelper.floor(candidate.y));
                if(floor==null)continue;
                y=floor+.02;
            }
            var at=new Vec3d(x+.5,y,z+.5);
            if(!LunarPatrol.inRange(scale,at))continue;
            var mob=choice.create(world);if(mob==null)continue;
            boolean close=false;for(var other:world.getServer().getPlayerManager().getPlayerList())if(other.getWorld()==world&&!other.isRemoved()&&other.isAlive()&&other.squaredDistanceTo(at)<20*20){close=true;break;}if(close){mob.discard();continue;}
            if(mob instanceof ReactorKeeperEntity keeper){keeper.setLunarEncounter();keeper.setAnchor(at);}
            if(mob instanceof EndReactorBossEntity boss){boss.setLunarEncounter();boss.setAnchor(at);}
            mob.refreshPositionAndAngles(at.x,at.y,at.z,player.getYaw()+180,0);
            var box=mob.getBoundingBox();
            if(!world.getWorldBorder().contains(box)||!volumeLoaded(world,box.expand(1),mob instanceof TripodEntity)||!world.shouldTickEntity(mob.getBlockPos())
                ||!world.isSpaceEmpty(mob,box)||world.containsFluid(box)||overlap(world,mob,box)||!visible(world,mob,player)){mob.discard();continue;}
            if(mob instanceof TripodEntity walker&&!choice.flying){
                var support=TripodSupport.sample(walker);
                if(!support.known()||support.mask()!=7){mob.discard();continue;}
            }
            mob.setAiDisabled(false);mob.setPersistent();var follow=mob.getAttributeInstance(EntityAttributes.GENERIC_FOLLOW_RANGE);if(follow!=null)follow.setBaseValue(Math.max(96,follow.getBaseValue()));
            mob.setTarget(player);var lease=new Lease(player.getUuid(),choice.key,now,now+LIFETIME);
            if(!mob.addCommandTag(MARKER)||!mob.addCommandTag(tag(state,lease))||!state.reserve(mob.getUuid(),lease)){mob.discard();return;}
            if(!world.spawnEntity(mob)){state.release(mob.getUuid());mob.discard();continue;}
            frame.loaded.put(mob.getUuid(),new WeakReference<>(mob));state.advance(player.getUuid(),true);frame.spawned++;return;
        }
        // A large actor that cannot fit at the current sites must not block the rest of the roster.
        state.advance(player.getUuid(),true);
    }
    private static Double floorY(ServerWorld world,Frame frame,int x,int z,int nearY){
        var access=WorldAccess.of(world);var p=new BlockPos.Mutable();
        // Only a loaded floor near the players' flight path can support a walking actor.
        for(int y=nearY+12;y>=nearY-96;y--){
            if(frame.reads>=MAX_BLOCK_READS)return null;
            frame.reads++;p.set(x,y,z);var value=access.readIfLoaded(p);if(value.isEmpty())return null;
            var block=value.get();if(!block.getFluidState().isEmpty())return null;
            if(block.isAir())continue;
            if(!WorldEditSafety.neighbourhoodLoaded(world,p))return null;
            var shape=block.getCollisionShape(world,p);
            if(shape.isEmpty())continue;
            if(block.isSideSolidFullSquare(world,p,Direction.UP))return y+shape.getMax(Direction.Axis.Y);
            if(block.isOf(Blocks.SNOW)){
                if(frame.reads>=MAX_BLOCK_READS)return null;
                frame.reads++;var support=access.readIfLoaded(p.down());
                if(support.isPresent()&&support.get().getFluidState().isEmpty()&&support.get().isSideSolidFullSquare(world,p.down(),Direction.UP))
                    return y+shape.getMax(Direction.Axis.Y);
            }
            return null;
        }
        return null;
    }
    static boolean volumeLoaded(ServerWorld world,Box box,boolean walker){
        if(box.minY<world.getBottomY()||box.maxY>=world.getTopY())return false;
        int x0=MathHelper.floor(box.minX),x1=MathHelper.floor(box.maxX);
        int y0=MathHelper.floor(box.minY),y1=MathHelper.floor(box.maxY);
        int z0=MathHelper.floor(box.minZ),z1=MathHelper.floor(box.maxZ);
        // Even a 10-block scout exceeds the old 512-cell limit with the one-block halo.
        if((long)(x1-x0+1)*(y1-y0+1)*(z1-z0+1)>(walker?65536:512))return false;
        if((long)((x1>>4)-(x0>>4)+1)*((y1>>4)-(y0>>4)+1)*((z1>>4)-(z0>>4)+1)>64)return false;
        var access=WorldAccess.of(world);
        for(int x=x0>>4;x<=x1>>4;x++)for(int y=y0>>4;y<=y1>>4;y++)for(int z=z0>>4;z<=z1>>4;z++){
            if(!access.isVolumeAvailable(new D6ChunkPos(x,y,z)))return false;
        }
        return true;
    }
    static boolean overlap(ServerWorld world,MobEntity mob,Box box){
        var living=new ArrayList<LivingEntity>(1);world.collectEntitiesByType(TypeFilter.instanceOf(LivingEntity.class),box.expand(.4),e->e!=mob&&e.isAlive(),living,1);if(!living.isEmpty())return true;
        var bodies=BodySpatialIndex.query(world,box.expand(.1));if(bodies.size()>16)return true;
        var lo=new com.terminaldetector.drmd.client.portal.PortalTransform.Vec3(box.minX,box.minY,box.minZ);var hi=new com.terminaldetector.drmd.client.portal.PortalTransform.Vec3(box.maxX,box.maxY,box.maxZ);
        var shape=com.terminaldetector.drmd.physics.collision.OrientedBox.axisAligned(new com.terminaldetector.drmd.physics.collision.BodyBounds(lo,hi));
        return bodies.stream().anyMatch(b->b.collisionQuery().contacts(shape,0).stream().anyMatch(hit->hit.penetration()>1e-6));
    }
    private static Saved saved(ServerWorld world){return world.getPersistentStateManager().getOrCreate(new PersistentState.Type<>(Saved::new,Saved::read,null),SAVE);}
    private static final class Saved extends PersistentState {
        UUID nonce=UUID.randomUUID();final Map<UUID,Lease> actors=new LinkedHashMap<>();final Map<UUID,Cursor> owners=new LinkedHashMap<>();NbtCompound opaque;
        boolean available(){return opaque==null;}
        int count(UUID owner){int n=0;for(var a:actors.values())if(a.owner.equals(owner))n++;return n;}
        int kindCount(String kind){int n=0;for(var a:actors.values())if(a.kind.equals(kind))n++;return n;}
        Cursor cursor(UUID owner){
            var old=owners.get(owner);if(old!=null)return old;
            if(owners.size()>=MAX_OWNER_RECORDS){var it=owners.keySet().iterator();while(it.hasNext()){if(count(it.next())==0){it.remove();break;}}}
            if(owners.size()>=MAX_OWNER_RECORDS)return null;var created=new Cursor(0,0);owners.put(owner,created);markDirty();return created;
        }
        void advance(UUID owner,boolean kind){var c=cursor(owner);if(c!=null){owners.put(owner,new Cursor(Math.floorMod(c.variant+(kind?1:0),ROSTER.size()),(c.site+(kind?0:1))&65535));markDirty();}}
        boolean reserve(UUID id,Lease lease){if(!available()||actors.containsKey(id)||actors.size()>=MAX_WORLD||count(lease.owner)>=MAX_PER_PLAYER)return false;var v=variant(lease.kind);if(v==null||v.special==Special.BOSS&&kindCount(lease.kind)>=1||v.special==Special.KEEPER&&kindCount(lease.kind)>=2)return false;actors.put(id,lease);markDirty();return true;}
        void release(UUID id){if(actors.remove(id)!=null)markDirty();}
        @Override public NbtCompound writeNbt(NbtCompound nbt,RegistryWrapper.WrapperLookup lookup){
            if(opaque!=null)return opaque.copy();nbt.putInt("version",1);nbt.putUuid("nonce",nonce);var actorRows=new NbtList();
            actors.forEach((id,a)->{var row=new NbtCompound();row.putUuid("id",id);row.putUuid("owner",a.owner);row.putString("kind",a.kind);row.putLong("born",a.born);row.putLong("until",a.until);actorRows.add(row);});nbt.put("actors",actorRows);var ownerRows=new NbtList();
            for(var e:owners.entrySet()){var row=new NbtCompound();row.putUuid("owner",e.getKey());row.putInt("variant",e.getValue().variant);row.putInt("site",e.getValue().site);ownerRows.add(row);}nbt.put("owners",ownerRows);return nbt;
        }
        static Saved read(NbtCompound nbt,RegistryWrapper.WrapperLookup lookup){
            var state=new Saved();try{
                var actors=nbt.getList("actors",NbtElement.COMPOUND_TYPE);var owners=nbt.getList("owners",NbtElement.COMPOUND_TYPE);
                if(nbt.getInt("version")!=1||!nbt.containsUuid("nonce")||!nbt.contains("actors",NbtElement.LIST_TYPE)||!nbt.contains("owners",NbtElement.LIST_TYPE)||actors.size()>MAX_WORLD||owners.size()>MAX_OWNER_RECORDS)throw new IllegalArgumentException("unknown ledger");state.nonce=nbt.getUuid("nonce");
                for(int i=0;i<actors.size();i++){var a=actors.getCompound(i);if(!a.containsUuid("id")||!a.containsUuid("owner"))throw new IllegalArgumentException("invalid actor");var lease=new Lease(a.getUuid("owner"),a.getString("kind"),a.getLong("born"),a.getLong("until"));if(variant(lease.kind)==null||lease.born<0||lease.until<=lease.born||lease.until-lease.born!=LIFETIME||state.actors.containsKey(a.getUuid("id"))||!state.reserve(a.getUuid("id"),lease))throw new IllegalArgumentException("invalid actor lease");}
                for(int i=0;i<owners.size();i++){var a=owners.getCompound(i);if(!a.containsUuid("owner")||state.owners.containsKey(a.getUuid("owner")))throw new IllegalArgumentException("invalid owner");state.owners.put(a.getUuid("owner"),new Cursor(Math.floorMod(a.getInt("variant"),ROSTER.size()),a.getInt("site")&65535));}
            }catch(RuntimeException invalid){state.opaque=nbt.copy();state.actors.clear();state.owners.clear();}return state;
        }
    }
}
