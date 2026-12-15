package com.terminaldetector.drmd.client.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import java.util.HashMap;
import java.util.Map;

/** Cosmetic server-authoritative gravity load; never drives capture/launch physics. */
public final class WeaponLoadState {
    private static ClientWorld world;
    private static final Map<Integer,Float> LOADS=new HashMap<>();
    private static int capturedBy = -1, captureTick;
    private WeaponLoadState() {}
    private static void checkWorld() {
        var current=MinecraftClient.getInstance().world;
        if(current!=world) { LOADS.clear(); capturedBy=-1; world=current; }
    }
    public static void accept(int id,float load) {
        checkWorld(); if(!Float.isFinite(load)) return;
        if(load<=0) {
            LOADS.remove(id);
            if(capturedBy==id)capturedBy=-1;
            return;
        }
        var player=MinecraftClient.getInstance().player;
        if(LOADS.put(id,Math.clamp(load,0,1))==null && player!=null && player.getId()==id){
            capturedBy=id;
            captureTick=player.age;
        }
    }
    static float capturePulse(int id, float delta) {
        var player=MinecraftClient.getInstance().player;
        if(player==null || id!=capturedBy)return 0;
        float elapsed=player.age-captureTick+delta;
        return elapsed<0 ? 0 : Math.max(0,1-elapsed/12);
    }
    public static float get(int id) { checkWorld(); return LOADS.getOrDefault(id,0f); }
}
