package com.terminaldetector.drmd.inventory;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.PyroShipEntity;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.*;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.collection.DefaultedList;
/** Free-flight equipment uses real persisted items; a mounted hull retains its own inventory. */
public final class DroneLoadout {
 private DroneLoadout(){}
 // The player menu remains container zero while open. Track its input ownership separately.
 // UUID and container id both survive a respawn. Bind input and transfers to
 // the actual player, world and vehicle that opened this session.
 static final class Pilot {
  private final WeakReference<Object> player,world,hull;
  Pilot(Object p,Object w,Object ship) {
   player=new WeakReference<>(p);
   world=new WeakReference<>(w);
   hull=ship==null?null:new WeakReference<>(ship);
  }
  Pilot(PlayerEntity p){this(p,p.getWorld(),p.getVehicle());}
  boolean matches(Object p,Object w,Object ship){
   return player.get()==p && world.get()==w && (hull==null?ship==null:ship!=null && ship==hull.get());
  }
  boolean matches(PlayerEntity p){return matches(p,p.getWorld(),p.getVehicle());}
 }
 private static final Map<UUID,Pilot> OPEN=new HashMap<>();
 static void clear(UUID id){OPEN.remove(id);}
 static void clear(){OPEN.clear();}
 static boolean pilotValid(PlayerEntity p){
  return p.isAlive() && !p.isRemoved() && !p.isSpectator()
     && (!(p.getVehicle() instanceof PyroShipEntity ship) || (!ship.isRemoved() && !ship.isPersonalGlider()
         && ship.getWorld()==p.getWorld() && ship.getFirstPassenger()==p));
 }
 public static boolean menuOpen(PlayerEntity player){
  if(player.getWorld().isClient)return false;
  var session=OPEN.get(player.getUuid());
  if(session==null)return false;
  if(session.matches(player) && player.currentScreenHandler==player.playerScreenHandler && pilotValid(player))return true;
  OPEN.remove(player.getUuid());
  return false;
 }
 public static void setMenuOpen(net.minecraft.server.network.ServerPlayerEntity player,boolean open){
  if(open && player.currentScreenHandler==player.playerScreenHandler && pilotValid(player)){
   OPEN.put(player.getUuid(),new Pilot(player));
   DroneArsenal.tick(player);
  }else OPEN.remove(player.getUuid());
 }
 public static Inventory of(PlayerEntity p){return p.getVehicle() instanceof PyroShipEntity ship?ship.solLoadout():DescentPlayerData.get(p).droneLoadout();}

 public static NbtCompound save(PlayerEntity p) {
  var data = DescentPlayerData.get(p);
  var inv = data.droneLoadout();
  var list = DefaultedList.ofSize(inv.size(), ItemStack.EMPTY);
  for (int i = 0; i < inv.size(); i++) list.set(i, inv.getStack(i));
  var n = new NbtCompound();
  Inventories.writeNbt(n, list, p.getRegistryManager());
  n.putInt("CargoTier", FlightCargo.tier(p));
  n.putBoolean("GliderParked", data.isGliderParked());
  return n;
 }

 public static void load(PlayerEntity p, NbtCompound n) {
  var data = DescentPlayerData.get(p);
  // The authoritative berth is in DrmdData. This flag is only a rendering hint.
  if (p.getWorld().isClient) data.setGliderParked(n.getBoolean("GliderParked"));
  FlightCargo.mirrorTier(p, n.getInt("CargoTier"));
  var inv = data.droneLoadout();
  var list = DefaultedList.ofSize(inv.size(), ItemStack.EMPTY);
  Inventories.readNbt(n, list, p.getRegistryManager());
  for (int i = 0; i < inv.size(); i++) inv.setStack(i, list.get(i));
 }
}
