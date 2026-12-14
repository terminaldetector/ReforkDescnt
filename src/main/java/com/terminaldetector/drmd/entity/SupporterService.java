package com.terminaldetector.drmd.entity;

import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.subspace.SubspaceSystem;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** One transient companion per player session. Equipment always remains in the player's inventory. */
public final class SupporterService {
    private static final WeakHashMap<ServerPlayerEntity,WeakReference<SupporterEntity>> ACTIVE=new WeakHashMap<>();
    private SupporterService(){}

    static boolean equipped(ServerPlayerEntity owner){
        var bag=owner.getInventory();
        for(int i=0;i<bag.size();i++)if(bag.getStack(i).isOf(ModItems.SUPPORTER_DEFENSE_MODULE))return true;
        return false;
    }

    static SupporterEntity active(ServerPlayerEntity owner){
        var ref=ACTIVE.get(owner);
        var bot=ref==null?null:ref.get();
        return bot!=null&&bot.isAlive()&&bot.getWorld()==owner.getWorld()?bot:null;
    }

    public static int flags(ServerPlayerEntity owner){
        var bot=active(owner);
        return (equipped(owner)?16:0)|(bot==null?0:1|(bot.lighting()?2:0)|(bot.guiding()?4:0)|(bot.holding()?8:0)|(bot.guidingObjective()?32:0)|(bot.guidingCache()?64:0));
    }

    static void report(ServerPlayerEntity owner,String key){
        owner.sendMessage(Text.translatable("message.drmd.supporter."+key),true);
    }

    public static boolean action(ServerPlayerEntity owner,int action){
        var world=owner.getServerWorld();
        if(!world.getServer().isOnThread()||!owner.isAlive()||owner.isSpectator()||action<0||action>10)return false;
        var bot=active(owner);
        boolean expedition=(action==2||action>=8)&&SubspaceSystem.insideOrigin(owner)!=null
                || action==8 && SubspaceSystem.guidedGate(owner,true)!=null;
        if(action>=8&&!expedition)return false;
        if(action==9||action==10){
            var chart=SubspaceSystem.chart(owner);
            if(chart==null||(action==9?chart.cache():chart.alcove())==null){
                report(owner,action==9?"cache_lost":"unavailable");
                return false;
            }
        }
        // The old helper may still be waiting on the far side of a portal.
        if(action==0&&bot==null || expedition&&(bot==null || bot.squaredDistanceTo(owner)>100)){
            var drone=ModEntities.SUPPORTER.create(world);
            if(drone==null)return false;
            Vec3d eye=owner.getEyePos();
            for(int i=0;i<8;i++){
                var spot=eye.add(Vec3d.fromPolar(0,owner.getYaw()+45*i).multiply(1.65)).add(0,-.3,0);
                if(!WorldEditSafety.loadedSegment(world,eye,spot)||!drone.clearAt(spot)||!drone.clearLine(eye,spot))continue;
                drone.setPosition(spot);
                drone.assign(owner);
                if(!world.spawnEntity(drone))return false;
                ACTIVE.put(owner,new WeakReference<>(drone));
                if(bot!=null){bot.stopRoute();bot.discard();}
                if(expedition)return drone.order(owner,action);
                report(owner,"summoned");
                return true;
            }
            report(owner,"blocked");
            return false;
        }
        if(bot==null){report(owner,"missing");return false;}
        if(action==5){
            ACTIVE.remove(owner);
            bot.stopRoute();
            bot.discard();
            report(owner,"dismissed");
            return true;
        }
        return bot.order(owner,action);
    }
}
