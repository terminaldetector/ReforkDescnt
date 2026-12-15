package com.terminaldetector.drmd.world.portal.gun;

import com.terminaldetector.drmd.forge.event.lifecycle.v1.*;
import com.terminaldetector.drmd.world.portal.PortalExitInterest;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import java.util.*;
import static com.terminaldetector.drmd.world.portal.gun.PortalProjector.Result;

/** Only shots crossing a missing cube need state. One flight per player and colour. */
public final class PortalFlight {
    private static final int CAP=4, MAX_IDLE=1200, MAX_LIFETIME=12000;
    private record Key(UUID player,int slot) {}
    private record Shot(int start,int lastProgress,PortalGunRay.Cursor ray,PortalExitInterest.BeamWindow window) {}
    private static final Map<ServerWorld,Map<Key,Shot>> ACTIVE=new WeakHashMap<>();
    private PortalFlight() {}

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(PortalFlight::tick);
        ServerWorldEvents.UNLOAD.register((server,world)->close(world));
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{for(var world:server.getWorlds())close(world);});
    }

    static Result launch(ServerPlayerEntity player,int slot,Vec3d direction) {
        var world=player.getServerWorld();
        if(!world.getServer().isOnThread() || !player.isAlive() || player.isSpectator()
                || !player.getAbilities().allowModifyWorld)return Result.DENIED;
        var key=new Key(player.getUuid(),slot);
        var pending=ACTIVE.get(world);
        if(pending!=null)remove(world,pending,key);
        var cursor=new PortalGunRay.Cursor(player.getEyePos(),direction,true,slot);
        var ray=cursor.advance(player);
        if(ray.hit()!=null)return PortalProjector.place(player,slot,ray.hit());
        if(!ray.unavailable())return Result.NO_SURFACE;
        pending=ACTIVE.computeIfAbsent(world,w->new LinkedHashMap<>());
        if(pending.size()>=CAP)return Result.UNAVAILABLE;
        pending.put(key,new Shot(world.getServer().getTicks(),world.getServer().getTicks(),cursor,new PortalExitInterest.BeamWindow()));
        return Result.IN_FLIGHT;
    }

    private static void tick(ServerWorld world) {
        var shots=ACTIVE.get(world);
        if(shots==null)return;
        int now=world.getServer().getTicks();
        for(var key:List.copyOf(shots.keySet())) {
            var shot=shots.get(key);
            if(shot==null)continue;
            var player=world.getServer().getPlayerManager().getPlayer(key.player());
            if(player==null || !player.isAlive() || player.isRemoved() || player.getWorld()!=world
                    || player.isSpectator() || !player.getAbilities().allowModifyWorld) {
                remove(world,shots,key);
                continue;
            }
            var cursor=shot.ray();
            Result result=Result.UNAVAILABLE;
            if(now-shot.start()<MAX_LIFETIME && now-shot.lastProgress()<MAX_IDLE
                    && shot.window().request(world,cursor.waitPoint(),cursor.lookAhead(),4)) {
                int previous=cursor.travelled();
                var ray=cursor.advance(player);
                if(ray.unavailable()) {
                    if(cursor.travelled()>previous)shots.put(key,new Shot(shot.start(),now,cursor,shot.window()));
                    if((now-shot.start())%40==39)
                        player.sendMessage(Text.translatable("message.drmd.projector.distance",cursor.travelled(),PortalProjector.RANGE),true);
                    continue;
                }
                result=ray.hit()==null?Result.NO_SURFACE:PortalProjector.place(player,key.slot(),ray.hit());
            }
            remove(world,shots,key);
            PortalProjectorItem.report(player,key.slot(),result);
        }
        if(shots.isEmpty())ACTIVE.remove(world);
    }

    static void cancel(ServerWorld world,UUID owner) {
        var shots=ACTIVE.get(world);
        if(shots!=null)for(int i=1;i<=2;i++)remove(world,shots,new Key(owner,i));
    }
    private static void remove(ServerWorld world,Map<Key,Shot> shots,Key key) {
        var shot=shots.remove(key);
        if(shot!=null)shot.window().close(world);
    }
    private static void close(ServerWorld world) {
        var shots=ACTIVE.remove(world);
        if(shots!=null)for(var shot:shots.values())shot.window().close(world);
    }
}
