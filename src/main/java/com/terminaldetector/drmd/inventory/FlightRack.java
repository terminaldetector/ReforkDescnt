package com.terminaldetector.drmd.inventory;

import com.terminaldetector.drmd.weapon.items.DescentWeaponItem;
import com.terminaldetector.drmd.world.bombardment.BombardmentItems;
import com.terminaldetector.drmd.world.engineer.EngineerTools;
import com.terminaldetector.drmd.world.portal.gun.PortalProjectorItem;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;

/** Four triggers, two pairs and two single sockets. The vanilla backpack is the magazine of spare modules.
 * Only the server exchanges stacks. No extra inventory or serialised slot indices. */
public final class FlightRack {
    private FlightRack() {}
    public static final int PRIMARY=0, SECONDARY=1, LOWER=2, UPPER=3, MINE=4;
    private static final int MAIN_SLOTS=36;

    static int category(String category, String behavior) {
        if (behavior.startsWith("gravity_") || behavior.equals("gravy") || behavior.startsWith("drill")) return LOWER;
        return switch(category) {
            case "rocket" -> SECONDARY;
            case "mine" -> MINE;
            default -> PRIMARY;
        };
    }

    public static int partner(int socket) {
        return switch(socket){case 0,1 -> socket+5; case 5,6 -> socket-5; default -> -1;};
    }

    public static int trigger(int socket) { return socket>=5 ? socket-5 : socket; }

    static int expand(int buttons) {
        return (buttons&15) | ((buttons&3)<<5);
    }

    static boolean exclusive(String category,String behavior) {
        return category.equals("unique") || category.equals("experimental") || category.equals("heavy")
            || switch(behavior) {
                case "mega_missile","rocket_mega","earthshaker","rocket_heavy","mega_laser","fusion","gravity_rail" -> true;
                default -> false;
            };
    }

    public static boolean exclusive(ItemStack stack) {
        var item=stack.getItem();
        if(item instanceof DescentWeaponItem w)return exclusive(w.getDef().category,w.getDef().behavior);
        return item instanceof PortalProjectorItem || item instanceof EngineerTools.TunnelLaserItem
            || item instanceof BombardmentItems.BombBayItem b && b.getOrdnance().heavyCluster;
    }

    public static boolean accepts(Inventory rack,int slot,ItemStack candidate) {
        if(slot<0||slot==4||slot>=DroneSlot.COUNT||slot>=rack.size()||sector(candidate)<0)return false;
        int other=partner(slot);
        if(other<0 || other>=rack.size())return true;
        var peer=rack.getStack(other);
        return peer.isEmpty() || (!exclusive(peer)&&!exclusive(candidate));
    }

    public static int sector(ItemStack stack) {
        if (stack.isEmpty()) return -1;
        var item=stack.getItem();
        if (item instanceof DescentWeaponItem weapon)
            return category(weapon.getDef().category,weapon.getDef().behavior);
        if (item instanceof EngineerTools.MiningLaserItem || item instanceof EngineerTools.TunnelLaserItem
                || item instanceof EngineerTools.RepairLaserItem || item instanceof PortalProjectorItem) return LOWER;
        if (item instanceof BombardmentItems.BombBayItem bomb && bomb.getOrdnance().cluster) return UPPER;
        return -1;
    }

    public static ItemStack first(PlayerEntity player,int sector) {
        var inventory=player.getInventory();
        for(int i=0;i<MAIN_SLOTS;i++) {
            var stack=inventory.getStack(i);
            if(sector(stack)==sector)return stack;
        }
        return ItemStack.EMPTY;
    }

    /** Order by registered item, not by the slot just swapped out. Otherwise
     * scrolling repeatedly alternates between the same two items forever. */
    static boolean closer(int current,int best,int candidate) {
        if (candidate<0 || candidate==current)return false;
        if (best<0)return true;
        if ((best>current)!=(candidate>current))return candidate>current;
        return candidate<best;
    }

    public static int next(PlayerEntity player,int bank,ItemStack active) {
        int button=trigger(bank);
        int group=button<LOWER || active.isEmpty()?button:sector(active);
        var rack=DroneLoadout.of(player);
        int current=active.isEmpty()?-1:Registries.ITEM.getRawId(active.getItem());
        int slot=-1,best=-1;
        var inventory=player.getInventory();
        for(int i=0;i<MAIN_SLOTS;i++) {
            var stack=inventory.getStack(i);
            if (sector(stack)!=group || stack==active || !accepts(rack,bank,stack)) continue;
            int id=Registries.ITEM.getRawId(stack.getItem());
            if(closer(current,best,id)){slot=i;best=id;}
        }
        return slot;
    }

    /** Refuse the exchange before splitting if the old item has nowhere to go. */
    static boolean equip(Inventory rack,int bank,Inventory inventory,int slot) {
        int limit=Math.min(MAIN_SLOTS,inventory.size());
        if(rack==inventory || slot<0 || slot>=limit || bank<0 || bank>=rack.size())return false;
        var old=rack.getStack(bank);
        if(!old.isEmpty() && old.getCount()>inventory.getMaxCount(old))return false;
        var picked=inventory.getStack(slot);
        if (!accepts(rack,bank,picked) || picked==old || (!old.isEmpty() && sector(old)<0))return false;
        int destination=slot;
        if(picked.getCount()>1 && !old.isEmpty()){
            destination=-1;
            for(int i=0;i<limit;i++){
                if(i==slot || !inventory.isValid(i,old))continue;
                var other=inventory.getStack(i);
                if(other==old)return false;
                if(other.isEmpty()){if(destination<0)destination=i;}
                else if(ItemStack.areItemsAndComponentsEqual(other,old)
                        && other.getCount()<=inventory.getMaxCount(other)-old.getCount()){
                    destination=i; break;
                }
            }
            if(destination<0)return false;
        }else if(!old.isEmpty() && !inventory.isValid(slot,old))return false;
        var replacement=inventory.removeStack(slot,1);
        if(replacement.isEmpty())return false;
        if(!old.isEmpty()){
            var dest=inventory.getStack(destination);
            if(dest.isEmpty())inventory.setStack(destination,old);
            else dest.increment(old.getCount());
        }
        rack.setStack(bank,replacement);
        rack.markDirty();
        inventory.markDirty();
        return true;
    }
}
