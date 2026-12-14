package com.terminaldetector.drmd.world.atmosphere;

import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.subspace.SubspaceSystem;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;

/** Optional late campaign. Only exposed surface pilots see the front or take cold damage.
 * Radial weather shielding is shared with flying hulls. No optical heightmap or forced chunks. */
public final class LunarWinter {
    private LunarWinter() {}

    public static void tick(ServerWorld world,long failureTick) {
        long age=world.getTime()-failureTick;
        if(age<0 || world.getPlayers().isEmpty())return;
        var scale=PlanetScale.of(world);
        boolean gust=Math.floorMod(age,1200)<800;
        var cold=world.getDamageSources().freeze();
        for(var player:world.getPlayers()){
            if (!player.isAlive() || player.isSpectator() || player.isCreative() || player.hasVehicle()) continue;
            var eye=player.getEyePos();
            double altitude=scale==null ? eye.y-63 : -scale.depth(eye.x,eye.y,eye.z);
            if(altitude < -32 || altitude > 384 || SubspaceSystem.insideOrigin(player)!=null)continue;
            Vec3d up=scale==null ? new Vec3d(0,1,0) : eye.subtract(0,scale.earthCenterY(),0).normalize();
            if(!RegionalWeather.exposed(world,eye,up))continue;
            world.spawnParticles(player,ParticleTypes.SNOWFLAKE,false,eye.x,eye.y,eye.z,
                    gust?10:4,2.5,2.5,2.5,.015);
            if(!gust || !player.canFreeze() || world.getDifficulty()==Difficulty.PEACEFUL) continue;
            if(world.getTime()%100==0) {
                player.sendMessage(Text.translatable("message.drmd.subspace.frost"),true);
                if(age>=400)player.damage(cold,1f);
            }
        }
    }
}
