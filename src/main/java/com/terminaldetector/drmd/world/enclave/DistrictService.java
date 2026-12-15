package com.terminaldetector.drmd.world.enclave;

import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.level.DistrictSettlement;
import com.terminaldetector.drmd.world.level.PlanetInfrastructure;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.threat.SurvivalThreatState;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.village.VillagerProfession;
import net.minecraft.world.GameRules;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

/** Services read the same physical switch as the patrol. Discovery does not create any cubes. */
final class DistrictService {
    private DistrictService(){}
    enum Mode { OFF, RESERVE, ONLINE }

    static DistrictSettlement at(ServerWorld world,BlockPos pos) {
        var site=DistrictSettlement.near(PlanetScale.of(world),pos.getX(),pos.getY(),pos.getZ());
        return site!=null && site.herald.equals(pos) ? site : null;
    }

    private static Text text(String key,Object... args) {
        return Text.translatable("dialogue.drmd.district."+key,args);
    }

    static int routes(ServerPlayerEntity player) {
        var world=player.getServerWorld();
        var scale=PlanetScale.of(world);
        if(scale==null)return 0;
        for(int i=0;i<=6;i++){
            var district=DistrictSettlement.get(scale,i);
            var name=district.zone==null ? Text.translatable("message.drmd.build_mode.surface")
                    : Text.translatable("hud.drmd.route.zone."+district.zone.name().toLowerCase(Locale.ROOT));
            var site=EnclaveSite.settlement(world.getSeed(),district.herald,i);
            player.sendMessage(text("route",name,site.techLevel,district.herald.toShortString()),false);
        }
        return 7;
    }

    private static Mode power(ServerWorld world,WorldAccess access,PlanetScale scale,DistrictSettlement district) {
        if(access.readIfLoaded(district.feed).filter(s->s.isOf(Blocks.REDSTONE_BLOCK)).isEmpty())return Mode.OFF;
        if(district.zone==null)return Mode.ONLINE;
        // Before the first survey, an intact generated district is assumed. A recorded
        // outage survives unloading the power room, even when the market is still loaded.
        var feed=PlanetInfrastructure.powerCell(scale,district.zone);
        boolean on=access.readIfLoaded(feed).map(s->s.isOf(Blocks.REDSTONE_BLOCK))
            .orElseGet(()->SurvivalThreatState.get(world).districtOnline(district.zone).orElse(true));
        return on?Mode.ONLINE:Mode.RESERVE;
    }

    static Mode inspect(ServerWorld world, ServerPlayerEntity player, EnclaveSite site) {
        var scale=PlanetScale.of(world);
        var district=DistrictSettlement.get(scale,site.districtSlot);
        var mode=power(world,WorldAccess.of(world),scale,district);
        var status=switch(mode){
            case OFF -> text("off",district.feed.toShortString());
            case RESERVE -> text("reserve",PlanetInfrastructure.powerCell(scale,district.zone).toShortString());
            case ONLINE -> {
                var pack=goods(site.districtSlot);
                yield text("status",site.techLevel,text("online"),pack.getName(),pack.getCount());
            }
        };
        player.sendMessage(status,false);
        return mode;
    }

    private static ItemStack goods(int slot){
        return switch(slot){
            case 0 -> new ItemStack(Items.BREAD,4);
            case 1 -> new ItemStack(Items.TORCH,16);
            case 2 -> new ItemStack(Items.COPPER_INGOT,6);
            case 3 -> new ItemStack(Items.AMETHYST_SHARD,6);
            case 4 -> new ItemStack(Items.IRON_INGOT,3);
            case 5 -> new ItemStack(Items.REDSTONE_BLOCK);
            default -> new ItemStack(Items.DIAMOND);
        };
    }

    static void buy(ServerWorld world,ServerPlayerEntity player,EnclaveSite site,FactionMemory memory){
        var inv=player.getInventory();
        int slot=inv.getEmptySlot();
        if(slot<0){
            player.sendMessage(Text.translatable("message.drmd.subspace.full"),true);
            return;
        }
        var pack=goods(site.districtSlot);
        if(!memory.exchangeKit(site,player.getUuid(),world.getServer().getTicks(),false))return;
        player.getMainHandStack().decrement(1);
        inv.setStack(slot,pack);
        inv.markDirty();
        player.currentScreenHandler.sendContentUpdates();
        player.sendMessage(pack.getName(),true);
    }

    static void tick(ServerWorld world) {
        if(world.getTime()%40!=13 || world.getPlayers().isEmpty())return;
        var scale=PlanetScale.of(world);
        if(scale==null)return;
        int sampled=0;
        for(var player:world.getPlayers()){
            if(!player.isAlive() || player.isSpectator())continue;
            var p=player.getBlockPos();
            var site=DistrictSettlement.near(scale,p.getX(),p.getY(),p.getZ());
            if(site==null || (sampled & (1<<site.slot))!=0 || site.herald.getSquaredDistance(p)>48*48)continue;
            sampled|=1<<site.slot;
            var access=WorldAccess.of(world);
            if(access.readIfLoaded(site.feed).isEmpty())continue;
            var mode=power(world,access,scale,site);
            // The two overhead banks are separate from the emergency floor lights.
            // Never restore a fixture that has been removed or replaced.
            for(int dx=-3;dx<=3;dx+=3){
                var lamp=site.herald.add(dx,5,0);
                var state=access.readIfLoaded(lamp).orElse(null);
                if(state==null || !state.isOf(Blocks.REDSTONE_LAMP))continue;
                boolean active=mode==Mode.ONLINE || mode==Mode.RESERVE && dx<0;
                if(state.get(Properties.LIT)!=active && world.getWorldBorder().contains(lamp))
                    world.setBlockState(lamp,state.with(Properties.LIT,active),Block.NOTIFY_LISTENERS|Block.FORCE_STATE);
            }
            if(mode==Mode.OFF || !world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING)
                    || access.readIfLoaded(site.herald).filter(s->s.isOf(ModWorldBlocks.ENCLAVE_HERALD)).isEmpty())continue;
            var memory=FactionMemory.of(world);
            settle(world,access,memory,site,0);
            if(mode==Mode.ONLINE && site.slot!=1)settle(world,access,memory,site,1);
            CyberGolems.settle(world,site,memory);
        }
    }

    // Receipts are permanent. Moving an NPC, unloading a room or losing a resident
    // does not authorize a replacement. Vanilla owns the villager's AI and offers.
    private static void settle(ServerWorld world,WorldAccess access,FactionMemory memory,
                               DistrictSettlement site,int index){
        int bit=2*site.slot+index;
        if(memory.arrived(bit))return;
        var foot=site.herald.add(index==0?-2:2,0,2);
        if(!world.shouldTickEntity(foot) || !world.getWorldBorder().contains(foot)
                || access.readIfLoaded(foot.down()).filter(s->s.isOf(Blocks.SMOOTH_STONE)).isEmpty()
                || access.readIfLoaded(foot).filter(s->s.isAir()).isEmpty()
                || access.readIfLoaded(foot.up()).filter(s->s.isAir()).isEmpty())return;
        UUID uuid=UUID.nameUUIDFromBytes(("drmd:settler:"+world.getSeed()+":"+bit).getBytes(StandardCharsets.UTF_8));
        if(world.getEntity(uuid)!=null){memory.recordArrival(bit);return;}
        var npc=EntityType.VILLAGER.create(world);
        if(npc==null)return;
        npc.refreshPositionAndAngles(foot.getX()+.5,foot.getY(),foot.getZ()+.5,0,0);
        if(!world.isSpaceEmpty(npc,npc.getBoundingBox()) || !world.getOtherEntities(npc,npc.getBoundingBox()).isEmpty()) {
            npc.discard();
            return;
        }
        npc.setUuid(uuid);
        npc.setPersistent();
        npc.setVillagerData(npc.getVillagerData().withProfession(index==0?
                VillagerProfession.TOOLSMITH:VillagerProfession.ARMORER));
        if(world.spawnEntity(npc))memory.recordArrival(bit);
        else npc.discard();
    }
}
