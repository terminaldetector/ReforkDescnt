package com.terminaldetector.drmd.inventory;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.*;
import com.terminaldetector.drmd.weapon.items.DescentWeaponItem;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import java.util.*;
/** Server-owned button state and ordinary item firing, including charged/continuous item lifecycles. */
public final class DroneArsenal {
 public static final int MODULE_MODIFIER=1<<4;
 private DroneArsenal(){}
 public static boolean supported(ItemStack stack){return stack.getItem() instanceof DescentWeaponItem
  || stack.getItem() instanceof com.terminaldetector.drmd.world.engineer.EngineerTools.MiningLaserItem
  || stack.getItem() instanceof com.terminaldetector.drmd.world.engineer.EngineerTools.TunnelLaserItem
  || stack.getItem() instanceof com.terminaldetector.drmd.world.engineer.EngineerTools.RepairLaserItem
  || stack.getItem() instanceof com.terminaldetector.drmd.world.bombardment.BombardmentItems.BombBayItem bomb&&bomb.programmable();}

 private static final Map<UUID,Controls> STATES=new HashMap<>();
 private static final class Controls {
  int mask,edges,moduleEdges;long received;final Hold[] holds=new Hold[4];
  final ItemStack[] edgeStacks=new ItemStack[4];
 }
 private static final class Hold {ItemStack stack;int age,max;Hold(ItemStack s,int max){stack=s;this.max=max;}}
 public static ItemStack weapon(net.minecraft.entity.player.PlayerEntity p,int channel){
  if(channel<0 || channel>3 || (channel==3 && !hasRightWeapon(p)))return ItemStack.EMPTY;
  if(DescentPlayerData.get(p).isEnabled()){
   var s=DroneLoadout.of(p).getStack(channel);if(supported(s))return s;
  }
  return channel<2 && supported(p.getMainHandStack())?p.getMainHandStack():ItemStack.EMPTY;
 }
 public static boolean hasRightWeapon(net.minecraft.entity.player.PlayerEntity player){
  return player != null && player.getVehicle() instanceof PyroShipEntity ship && ship.isSolGlider();
 }
 public static void receive(ServerPlayerEntity p,int mask){
  var s=STATES.computeIfAbsent(p.getUuid(),id->new Controls());
   s.received=p.getWorld().getTime();
   if(com.terminaldetector.drmd.world.mega.UfoControlSystem.controls(p)||!p.isAlive()||p.isSpectator()||DroneLoadout.menuOpen(p)||p.currentScreenHandler!=p.playerScreenHandler){s.mask=0;clearEdges(s);return;}
   int banks = hasRightWeapon(p) ? 4 : 3;
   int next=mask & ((1 << banks) - 1),rising=next&~s.mask;
   for(int i=0;i<banks;i++){
    int bit=1<<i;var selected=weapon(p,i);
    if((s.edges&bit)!=0 && s.edgeStacks[i]!=selected){s.edges&=~bit;s.moduleEdges&=~bit;s.edgeStacks[i]=null;}
    if((rising&bit)!=0 && !selected.isEmpty() && (s.edges&bit)==0){
     s.edges|=bit;s.edgeStacks[i]=selected;
     // Keep the modifier of the triggering press even if release arrives in this tick.
     if((mask&MODULE_MODIFIER)!=0)s.moduleEdges|=bit;
    }
   }
   // A press and release may arrive before the next server simulation tick.
   // Retain at most one edge per bank, without changing the latest held mask.
   s.mask=next;
 }
 private static boolean pulling(Hold hold,ItemStack current) {
   return hold!=null && hold.stack==current && current.getItem() instanceof DescentWeaponItem tool
          && tool.gravityMode()!=null;
 }
 private static void clearEdges(Controls s){s.edges=s.moduleEdges=0;Arrays.fill(s.edgeStacks,null);}
 private static void withHand(ServerPlayerEntity p,ItemStack stack,Runnable action){
  var previous=p.getMainHandStack();p.setStackInHand(Hand.MAIN_HAND,stack);
  try{action.run();}finally{p.setStackInHand(Hand.MAIN_HAND,previous);}
 }
 private static void stop(ServerPlayerEntity p,Controls state,int i){var h=state.holds[i];if(h==null)return;
  withHand(p,h.stack,()->h.stack.getItem().onStoppedUsing(h.stack,p.getWorld(),p,Math.max(0,h.max-h.age)));
  state.holds[i]=null;
 }
 public static void tick(ServerPlayerEntity p){
  var state=STATES.get(p.getUuid());if(state==null)return;
  long silent = p.getWorld().getTime()-state.received;
  if(com.terminaldetector.drmd.world.mega.UfoControlSystem.controls(p)||!p.isAlive()||p.isSpectator()||DroneLoadout.menuOpen(p)||p.currentScreenHandler!=p.playerScreenHandler||silent>6){
   // A paused charge cannot finish without a fresh held input. This keeps a
   // low-frame-rate client from starting again at zero on every heartbeat.
   if(silent>6 && silent<=100 && p.isAlive() && !p.isSpectator() && p.currentScreenHandler==p.playerScreenHandler
       && !DroneLoadout.menuOpen(p) && !com.terminaldetector.drmd.world.mega.UfoControlSystem.controls(p)) {
     int paused=0;
     for (int i=0;i<state.holds.length;i++) {
       if ((state.mask&(1<<i))!=0 && pulling(state.holds[i],weapon(p,i))) paused|=1<<i;
       else state.holds[i]=null;
     }
     if(paused!=0){state.mask=paused;clearEdges(state);return;}
   }
   for (var hold : state.holds) if (hold!=null && pulling(hold,hold.stack))
       com.terminaldetector.drmd.world.contraption.GravityBlockPull.cancel(p);
   if(p.isAlive() && java.util.Arrays.stream(state.holds).anyMatch(java.util.Objects::nonNull))com.terminaldetector.drmd.network.ModNetworking.weaponLoad(p,0);
    state.mask=0;clearEdges(state);java.util.Arrays.fill(state.holds,null);return;
  }
   int banks = hasRightWeapon(p) ? 4 : 3;
   if(banks == 3 && ((state.mask & 8) != 0 || state.holds[3] != null || (state.edges & 8) != 0)){
     if (state.holds[3] != null) com.terminaldetector.drmd.network.ModNetworking.weaponLoad(p,0);
     state.mask&=7;state.edges&=7;state.edgeStacks[3]=null;state.holds[3]=null;
   }
   int taps=state.edges,modules=state.moduleEdges;state.edges=state.moduleEdges=0;
   for(int i=0;i<banks;i++){
    if((taps&(1<<i))!=0 && state.edgeStacks[i]!=weapon(p,i))taps&=~(1<<i);
    state.edgeStacks[i]=null;
   }
   // Consume before cooldown/selection checks: rejected taps are never queued
   // for a later shot, even if the cooldown or selected item subsequently changes.
   int requested=state.mask|taps;
   // Gravity tools toggle on a fresh press. Holding the button must never
   // turn a capture or a rejected trophy action into a later throw.
   for(int i=0;i<banks;i++)if((requested&~taps&(1<<i))!=0
       && weapon(p,i).getItem() instanceof DescentWeaponItem item && item.gravityMode()!=null
       && !pulling(state.holds[i],weapon(p,i)))requested&=~(1<<i);
   // A physical stack already charging on a held bank owns that lifecycle.
   // A fallback click on another bank must not release or restart its charge.
   for(int i=0;i<banks;i++){
    var hold=state.holds[i];int bit=1<<i;
    if(hold==null || (state.mask&requested&bit)==0 || hold.stack!=weapon(p,i))continue;
    for(int j=0;j<banks;j++)if(j!=i && weapon(p,j)==hold.stack)requested&=~(1<<j);
   }
   for(int i=1;i<banks;i++)if((requested&1)!=0 && weapon(p,i)==weapon(p,0))requested&=~(1<<i);
   int heldMask=state.mask&requested;
   // Finish genuinely released/replaced charges first, so their real stop
   // cooldown is visible before a new bank tries to start another use.
   for(int i=0;i<banks;i++){
    var hold=state.holds[i];
    if(hold!=null && ((heldMask&(1<<i))==0 || hold.stack!=weapon(p,i)))stop(p,state,i);
   }
  for(int i=0;i<banks;i++){
    var selected=weapon(p,i);var hold=state.holds[i];boolean held=(heldMask&(1<<i))!=0,pressed=(requested&(1<<i))!=0;
   if(!pressed || selected.isEmpty())continue;
   if(hold!=null){
     hold.age++;
     if(pulling(hold,selected)){
       withHand(p,selected,()->com.terminaldetector.drmd.world.contraption.GravityBlockPull.tickBank(p,selected));
     }else{
       withHand(p,selected,()->selected.getItem().usageTick(p.getWorld(),p,selected,Math.max(0,hold.max-hold.age)));
     }
     if(hold.age>=hold.max)stop(p,state,i);
     continue;
   }
   if(p.getItemCooldownManager().isCoolingDown(selected.getItem()))continue;
   if((modules&taps&(1<<i))!=0 && selected.getItem() instanceof DescentWeaponItem item && item.gravityMode()!=null){
     withHand(p,selected,()->item.useHeldModule(p));
     continue;
   }
   int max=selected.getMaxUseTime(p);
   final int bank=i;
   withHand(p,selected,()->{if(selected.getItem() instanceof com.terminaldetector.drmd.world.bombardment.BombardmentItems.BombBayItem bomb&&bomb.programmable())bomb.useBank(p.getWorld(),p,Hand.MAIN_HAND,bank);else selected.getItem().use(p.getWorld(),p,Hand.MAIN_HAND);});
    if(max>0 && p.isUsingItem()){
     state.holds[i]=new Hold(selected,max);p.clearActiveItem();
     if(!held)stop(p,state,i); // Already released: one real age-zero charged tap.
    }
  }
 }
 public static void clear(UUID id){STATES.remove(id);}
 public static void clear(){STATES.clear();}
}
