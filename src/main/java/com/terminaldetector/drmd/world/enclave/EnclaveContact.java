package com.terminaldetector.drmd.world.enclave;

import com.terminaldetector.drmd.network.BabelSync;
import com.terminaldetector.drmd.world.event.WorldEventState;
import com.terminaldetector.drmd.network.SubspaceSync;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.babel.BabelSystem;
import com.terminaldetector.drmd.world.subspace.SubspaceSystem;
import net.minecraft.block.Blocks;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.village.VillagerProfession;

import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;

import static com.terminaldetector.drmd.world.enclave.EnclaveReport.*;

/** No background scan or access to unloaded terrain. Only called on an actual herald interaction. */
final class EnclaveContact {
    private EnclaveContact() {}
    private record Speaker(Role role, UUID id, Text name) {}

    private static Text text(String key,Object... args) {
        return Text.translatable("dialogue.drmd.contact."+key,args);
    }

    private static Role profession(VillagerEntity resident) {
        var job=resident.getVillagerData().getProfession();
        if(job==VillagerProfession.CARTOGRAPHER)return Role.CARTOGRAPHER;
        if(job==VillagerProfession.LIBRARIAN)return Role.LIBRARIAN;
        if(job==VillagerProfession.ARMORER || job==VillagerProfession.TOOLSMITH || job==VillagerProfession.WEAPONSMITH)
            return Role.SMITH;
        return Role.HERALD;
    }

    private static Speaker speaker(ServerWorld world,ServerPlayerEntity player,BlockPos pos,EnclaveSite site) {
        var nearest=world.getEntitiesByClass(VillagerEntity.class,new Box(pos).expand(6),
                v->v.isAlive() && !v.isBaby() && !v.isSleeping() && !v.isAiDisabled() && v.getCustomer()==null
                        && v.squaredDistanceTo(player)<=36 && profession(v)!=Role.HERALD && v.canSee(player))
                .stream().min(Comparator.comparingDouble(v->v.squaredDistanceTo(player)));
        if(nearest.isPresent()){
            var v=nearest.get();
            return new Speaker(profession(v),v.getUuid(),v.getName());
        }
        return new Speaker(Role.HERALD,null,text("origin."+site.origin.id));
    }

    // Apart from records already supplied by the visitor, the site knows local landmarks
    // and technical contacts can read public beacons. Never report the private state of other players.
    static boolean canShare(int reputation,int hostility) {
        return reputation>=0 && (hostility<3 || reputation>=3);
    }
    static String babel(BabelSync.View v,boolean survey,boolean technical,boolean local) {
        if(!v.available() || v.target()==null || (!v.seen() && !survey && !local))return null;
        return switch(v.objective()){
            case 1 -> "approach";
            case 2 -> "terminal";
            case 3 -> technical ? "relay" : null;
            case 4 -> v.repaired() ? "service" : null;
            case 5 -> v.powered() ? "lift" : null;
            case 6 -> technical ? "missing" : null;
            case 7 -> technical ? "backup" : null;
            default -> null;
        };
    }
    static String expedition(SubspaceSync.View v,boolean survey,boolean technical,boolean local) {
        if(!v.available() || v.target()==null)return null;
        return switch(v.objective()){
            case 1 -> (v.entered() || local || survey) ? "gate" : null;
            case 2 -> v.entered() && technical ? "charge" : null;
            // Deliberately do not retain a moving boss position or disclose unseen arena details.
            case 4 -> v.defeated() && v.energy() ? "vault" : null;
            case 5 -> v.claimed() ? "return" : null;
            case 6 -> v.returned() ? "home" : null;
            case 7 -> v.entered() && technical ? "broken" : null;
            default -> null;
        };
    }

    private static boolean local(BlockPos a,BlockPos b) {
        return b!=null && a.getSquaredDistance(b)<=EnclaveSite.CELL*EnclaveSite.CELL;
    }

    private static boolean forge(ServerWorld world,BlockPos herald) {
        var access=WorldAccess.of(world);
        for(var p:BlockPos.iterate(herald.add(-2,0,-2),herald.add(2,0,2))){
            var state=access.readIfLoaded(p).orElse(null);
            if(state!=null && state.isOf(Blocks.BLAST_FURNACE) && state.get(Properties.LIT))return true;
        }
        return false;
    }

    static int service(int pressure,int tech,boolean smith) {
        if(pressure==0 || (tech==0 && !smith))return 0;
        return 8*(pressure+tech+(smith?2:0));
    }

    private static void stock(ServerPlayerEntity player, FactionMemory memory, EnclaveSite site) {
        player.sendMessage(text("kits",memory.stock(site),EnclaveSupply.capacity(site)),false);
    }

    static void talk(ServerWorld world,ServerPlayerEntity player,BlockPos pos,EnclaveSite site,FactionMemory memory) {
        var owner=player.getUuid();
        var rep=memory.getRep(owner,site.origin);
        var npc=speaker(world,player,pos,site);
        boolean workshop=site.isWorkshop();
        if(workshop && !pos.equals(site.anchor)) {
            // The maintenance console accepts field repairs even from an unwelcome visitor.
            if(!WorkshopContact.inspect(world,player,pos,memory,npc.role(),npc.id()))return;
            rep=memory.getRep(owner,site.origin);
        }
        if(!canShare(rep,site.hostility)){
            say(player,npc,text("refusal"));return;
        }
        int points=service(site.resourcePressure,site.techLevel,npc.role()==Role.SMITH);
        var tool=player.getOffHandStack();
        var payment=player.getMainHandStack();
        if(site.districtSlot>=0){
            var mode=DistrictService.inspect(world,player,site);
            if(mode==DistrictService.Mode.OFF)points=0;
            if(mode==DistrictService.Mode.RESERVE)points/=2;
            if(payment.isOf(Items.EMERALD) && tool.isEmpty()){
                if(mode==DistrictService.Mode.ONLINE)DistrictService.buy(world,player,site,memory);
                stock(player,memory,site);
                return;
            }
        }
        if(workshop) {
            if(pos.equals(site.anchor))WorkshopContact.inspect(world,player,pos,memory,npc.role(),npc.id());
            if(!memory.workshop.operating()) points=0;
            else if(!memory.workshop.local()) points/=2;
            if(payment.isOf(Items.EMERALD) && tool.isEmpty()){
                WorkshopContact.buy(world,player,site,memory);
                stock(player,memory,site);
                return;
            }
        }
        boolean repairs=tool.getCount()==1 && tool.isDamaged() && tool.isDamageable();
        if(payment.isOf(Items.RAW_IRON) && tool.isEmpty()){
            if(points==0){say(player,npc,text("no_stock"));return;}
            if(memory.stock(site)>=EnclaveSupply.capacity(site)){say(player,npc,text("stock_full"));return;}
            if(!memory.exchangeKit(site,owner,world.getServer().getTicks(),true))return;
            payment.decrement(1);
            player.getInventory().markDirty();
            player.currentScreenHandler.sendContentUpdates();
            say(player,npc,text("supplied"));
            stock(player,memory,site);
            return;
        }
        if(repairs && payment.isOf(Items.IRON_INGOT)){
            if(points==0){say(player,npc,text("no_stock"));return;}
            if(memory.stock(site)==0){stock(player,memory,site);return;}
            if(!forge(world,pos)){say(player,npc,text("cold"));return;}
            int restored=Math.min(points,tool.getDamage());
            if(!memory.exchangeKit(site,owner,world.getServer().getTicks(),false))return;
            tool.setDamage(tool.getDamage()-restored);
            payment.decrement(1);
            player.getInventory().markDirty();
            player.currentScreenHandler.sendContentUpdates();
            say(player,npc,text("repaired",restored));
            stock(player,memory,site);
            return;
        }

        if(payment.isEmpty() && tool.isEmpty() && CyberGolemKind.forTech(site.techLevel)!=null)
            say(player,npc,text("golem"));
        var b=BabelSystem.view(player);
        var e=SubspaceSystem.view(player);
        boolean survey=npc.role()==Role.CARTOGRAPHER || npc.role()==Role.LIBRARIAN || site.techLevel>=2;
        boolean technical=npc.role()==Role.SMITH || site.origin==EnclaveOrigin.ENGINEERS || site.origin==EnclaveOrigin.MINERS;
        String lift=babel(b,survey,technical,local(pos,b.target()));
        String gate=expedition(e,survey,technical,local(pos,e.target()));
        EnclaveReport report=null;
        if(gate!=null) report=new EnclaveReport(Topic.EXPEDITION,gate,e.target(),pos,site.origin,npc.role(),npc.id(),world.getTime());
        if(lift!=null && (report==null || report.sameSourceAndNews(memory.report(owner,Topic.EXPEDITION))))
            report=new EnclaveReport(Topic.BABEL,lift,b.target(),pos,site.origin,npc.role(),npc.id(),world.getTime());
        var previous = memory.report(owner,Topic.ORBITAL);
        // The first conversation after inspection reports the consequence, even if a newer strike exists.
        // No polling, no reward and no access to another visitor's journal.
        if (previous != null && previous.canBrief()) {
            var signal = com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem.stationSignal(world);
            if (memory.briefStation(owner,signal,world.getTime())) {
                say(player,npc,text("dock_"+memory.report(owner,Topic.ORBITAL).signalKey()));
                com.terminaldetector.drmd.network.IntelSync.send(player, EnclaveReport.view(memory, owner));
                return;
            }
        }
        var impact=OrbitalSurvey.lead(WorldEventState.get(world).recentImpacts(),previous,pos,survey);
        if(impact!=null){
            String clue=switch(impact.kind()){
                case STATION -> "station";
                case DEBRIS -> "debris";
                case UNKNOWN -> "impact";
            };
            report=new EnclaveReport(Topic.ORBITAL,clue,impact.changed().getFirst(),pos,site.origin,npc.role(),npc.id(),
                    world.getTime(),impact.id(),impact.tick(),false);
        }
        if(report==null) say(player,npc,EnclaveDialogue.line(site,world.getTime()));
        else {
            boolean fresh=memory.recordReport(owner,report);
            say(player,npc,text(report.clue(),report.target().toShortString()));
            if(fresh){
                if(report.topic()==Topic.ORBITAL && !OrbitalSurvey.complete(player,memory))
                    player.sendMessage(text("survey_task",report.eventId()),false);
                com.terminaldetector.drmd.network.IntelSync.send(player, EnclaveReport.view(memory, owner));
                player.sendMessage(text("stored"),true);
            }
        }
        if(points>0 && (repairs || (tool.isEmpty() && payment.isEmpty()))){
            if(memory.stock(site)>0)player.sendMessage(text("price",points),false);
            stock(player,memory,site);
        }
    }

    private static void say(ServerPlayerEntity player,Speaker speaker,Text message) {
        player.sendMessage(speaker.name().copy().formatted(Formatting.GOLD)
                .append(Text.literal("  ").append(message).formatted(Formatting.WHITE)),false);
    }

    static int recall(ServerPlayerEntity player) {
        var memory=FactionMemory.of(player.getServerWorld());
        int shown=0;
        for(var topic:Topic.values()){
            var report=memory.report(player.getUuid(),topic);
            if(report==null)continue;
            var role=text("role."+report.role().name().toLowerCase(Locale.ROOT));
            var source=text("origin."+report.origin().id);
            player.sendMessage(text("record",source,role,report.herald().toShortString(),report.tick()/24000+1,
                text(report.clue(),report.target().toShortString())),false);
            if(topic==Topic.ORBITAL)
                player.sendMessage(text(report.inspected()?"survey_seen":"survey_task",report.eventId()),false);
            if (report.canBrief()) player.sendMessage(text("dock_"+(report.station()==null?"return":report.signalKey())),false);
            shown++;
        }
        if(shown==0)player.sendMessage(text("empty"),false);
        return shown;
    }
}
