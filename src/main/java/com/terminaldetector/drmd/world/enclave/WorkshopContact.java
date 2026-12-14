package com.terminaldetector.drmd.world.enclave;

import com.terminaldetector.drmd.network.IntelSync;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem;
import com.terminaldetector.drmd.world.orbit.StationSignal;
import com.terminaldetector.drmd.world.babel.BabelSystem;
import com.terminaldetector.drmd.world.level.BabelComplex.Point;
import com.terminaldetector.drmd.world.level.BabelComplex.Site;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.UUID;

import static com.terminaldetector.drmd.world.enclave.WorkshopLog.Bus;
import static com.terminaldetector.drmd.world.level.HiddenWorkshop.*;

/** Service controls are the blocks in the world. The journal only stores accounts of visits. */
final class WorkshopContact {
    private WorkshopContact() {}

    private static BlockPos at(Site site,Point point) {
        return new BlockPos(site.x()+point.x(),site.y()+point.y(),site.z()+point.z());
    }

    static EnclaveSite site(ServerWorld world,BlockPos pos) {
        var district=DistrictService.at(world,pos);
        if(district!=null)return EnclaveSite.settlement(world.getSeed(),pos,district.slot);
        Site site=BabelSystem.site(world);
        if(site!=null) {
            var market=at(site,MARKET);
            if(pos.equals(market) || pos.equals(at(site,DESK)) || pos.equals(at(site,SPARE)))
                return EnclaveSite.workshop(world.getSeed(),market);
        }
        return EnclaveSite.generate(world.getSeed(),pos);
    }

    static boolean refresh(ServerWorld world,Site site,FactionMemory memory) {
        var access=WorldAccess.of(world);
        var control=access.readIfLoaded(at(site,CONTROL));
        if(control.isEmpty())return false;
        var feed=access.readIfLoaded(at(site,FEED));
        if(feed.isEmpty())return false;
        var bus=control.get().isOf(Blocks.COPPER_BLOCK) ? Bus.LOCAL :
                control.get().isOf(Blocks.CHISELED_POLISHED_BLACKSTONE) ? Bus.REMOTE : Bus.CUT;
        if(memory.workshop.observe(bus,feed.get().isOf(Blocks.REDSTONE_BLOCK),world.getTime()))
            memory.markDirty();
        return memory.workshop.bus()!=Bus.UNKNOWN;
    }

    private static Text text(String key,Object... args) {
        return Text.translatable("dialogue.drmd.contact."+key,args);
    }

    /** A dated conversation or a physical inspection. A player who already rewired the bus
     * can commission it at either panel, even if the market was destroyed before the first visit. */
    static boolean inspect(ServerWorld world,ServerPlayerEntity player,BlockPos pos,FactionMemory memory,
                        EnclaveReport.Role role,UUID speaker) {
        Site site=BabelSystem.site(world);
        boolean lower=!pos.equals(at(site,MARKET));
        boolean live=refresh(world,site,memory);
        var log=memory.workshop;
        var id=player.getUuid();
        String clue;
        Point target;
        if (!live && lower) {
            player.sendMessage(text("line_wait"),false);
            return false;
        }
        if (lower && log.commission(id)) {
            memory.addRep(id,EnclaveOrigin.ENGINEERS,5);
            player.sendMessage(text("line_signed"),false);
        }
        if (log.bus()!=Bus.UNKNOWN && !log.powered()) {
            clue="line_feed";
            target=FEED;
        } else if (log.bus()==Bus.CUT) {
            clue="line_cut";
            target=CONTROL;
        } else if (log.local()) {
            clue="line_local";
            target=DESK;
        } else if (lower) {
            clue="line_remote";
            target=CONTROL;
        } else {
            clue="line_entrance";
            target=COVER;
            player.sendMessage(text("line_bypass",at(site,BYPASS).toShortString()),false);
        }
        var goal=at(site,target);
        var news=new EnclaveReport(EnclaveReport.Topic.WORKSHOP,clue,goal,pos,EnclaveOrigin.ENGINEERS,
                role,speaker,world.getTime());
        if(memory.recordReport(id,news))IntelSync.send(player,EnclaveReport.view(memory,id));
        player.sendMessage(text(clue,goal.toShortString()),false);
        if(log.local()) player.sendMessage(text("line_price"),false);
        return true;
    }

    /** One purchased pack uses a real kit from the same shared stock as repairs. */
    static void buy(ServerWorld world,ServerPlayerEntity player,EnclaveSite site,FactionMemory memory) {
        if(!memory.workshop.local()) {
            player.sendMessage(text("line_limited"),false);
            return;
        }
        int slot=player.getInventory().getEmptySlot();
        if(slot<0) {
            player.sendMessage(Text.translatable("message.drmd.subspace.full"),true);
            return;
        }
        // A lead alone is not a supply route. Check the physical dock again before payment.
        var report=memory.report(player.getUuid(),EnclaveReport.Topic.ORBITAL);
        boolean free=com.terminaldetector.drmd.world.subspace.SubspaceSystem.liberated(world);
        boolean route=report!=null && report.canBrief()
                && AsteroidOrbitSystem.stationSignal(world)==StationSignal.CAPTURED;
        if(!memory.exchangeKit(site,player.getUuid(),world.getServer().getTicks(),false))return;
        var held=player.getMainHandStack();
        held.decrement(1);
        player.getInventory().setStack(slot,new ItemStack(Items.COPPER_INGOT,free||route?5:3));
        player.getInventory().markDirty();
        player.currentScreenHandler.sendContentUpdates();
        player.sendMessage(text(free?"line_free":route?"line_route":"line_pack"),false);
    }
}
