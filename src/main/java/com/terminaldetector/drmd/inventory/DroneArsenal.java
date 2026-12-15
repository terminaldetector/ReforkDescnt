package com.terminaldetector.drmd.inventory;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.*;
import com.terminaldetector.drmd.weapon.items.DescentWeaponItem;
import com.terminaldetector.drmd.weapon.projectile.GuidedMissileControl;
import com.terminaldetector.drmd.world.portal.gun.PortalProjectorItem;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import java.util.*;
/** Server-owned button state and ordinary item firing, including charged/continuous item lifecycles. */
public final class DroneArsenal {
 public static final int MODULE_MODIFIER=1<<4;
 private DroneArsenal(){}
 public static int sector(ItemStack stack){return FlightRack.sector(stack);}
 public static boolean supported(ItemStack stack){return sector(stack)>=0;}
 public static boolean exclusive(ItemStack stack){return FlightRack.exclusive(stack);}
 private static final Map<UUID,Controls> STATES=new HashMap<>();
 private static final class Controls {
  final DroneLoadout.Pilot pilot;
  final boolean flying;
  Controls(ServerPlayerEntity p){pilot=new DroneLoadout.Pilot(p);flying=DescentPlayerData.get(p).isEnabled();}
  int mask,edges,moduleEdges;long received;
  final int[] lastCycles={-1,-1,-1,-1,-1,-1,-1};
  int lastMine=-1;
  final Hold[] holds=new Hold[DroneSlot.COUNT];
  final ItemStack[] edgeStacks=new ItemStack[DroneSlot.COUNT];
 }
 private static final class Hold {ItemStack stack;int age,max;Hold(ItemStack s,int max){stack=s;this.max=max;}}
 public static ItemStack weapon(PlayerEntity p,int channel){
  return weapon(p,channel,DescentPlayerData.get(p).isEnabled());
 }
 public static ItemStack weapon(PlayerEntity p,int channel,boolean flying){
  if(channel<0 || channel==4 || channel>=DroneSlot.COUNT)return ItemStack.EMPTY;
  var hand=p.getMainHandStack();
  if(flying){
   var rack=DroneLoadout.of(p);
   var socket=rack.getStack(channel);
   if(channel>=5 && !rack.getStack(channel-5).isEmpty() && (exclusive(socket)||exclusive(rack.getStack(channel-5))))return ItemStack.EMPTY;
   if(supported(socket))return socket;
   if(channel<2 && !rack.getStack(channel+5).isEmpty())return ItemStack.EMPTY;
   // A cassette already in the backpack is a usable upper bay. Never
   // render a dummy mount after the last stack has been consumed.
   if(channel==FlightRack.UPPER && socket.isEmpty()){
    if(sector(hand)==FlightRack.UPPER)return hand;
    return FlightRack.first(p,FlightRack.UPPER);
   }
   if(channel==FlightRack.LOWER && sector(hand)==FlightRack.LOWER)return hand;
  }
  if(channel>=2 || hand.getItem() instanceof PortalProjectorItem)return ItemStack.EMPTY;
  return supported(hand)?hand:ItemStack.EMPTY;
 }
 public static boolean hasRightWeapon(PlayerEntity player){
  return player!=null && (DescentPlayerData.get(player).isEnabled()
    || player.getVehicle() instanceof PyroShipEntity ship && ship.isSolGlider());
 }
 private static Controls controls(ServerPlayerEntity p,boolean create){
  var state=STATES.get(p.getUuid());
  if(state!=null && (!state.pilot.matches(p) || state.flying!=DescentPlayerData.get(p).isEnabled())){
   STATES.remove(p.getUuid());
   cancel(p,state);
   GuidedMissileControl.release(p);
   state=null;
  }
  if(state==null && create)STATES.put(p.getUuid(),state=new Controls(p));
  return state;
 }
 private static boolean canMix(ServerPlayerEntity p){
  return DescentPlayerData.get(p).isEnabled() && canUse(p) && !p.isUsingItem();
 }
 private static boolean canUse(ServerPlayerEntity p){
  return DroneLoadout.pilotValid(p)
    && !com.terminaldetector.drmd.world.mega.UfoControlSystem.controls(p) && !DroneLoadout.menuOpen(p)
    && p.currentScreenHandler==p.playerScreenHandler && p.currentScreenHandler.getCursorStack().isEmpty();
 }
 public static void cycle(ServerPlayerEntity p,int bank){
  if(bank<0||bank==4||bank>=DroneSlot.COUNT||!canMix(p))return;
  if(bank>=5 && p.getVehicle() instanceof PyroShipEntity ship && !ship.isSolGlider())return;
  var s=controls(p,true);
  int tick=p.getServerWorld().getServer().getTicks();
  if(s.lastCycles[bank]==tick)return;
  s.lastCycles[bank]=tick;
  var rack=DroneLoadout.of(p);
  var old=rack.getStack(bank);
  if(!old.isEmpty()&&!supported(old))return;
  int slot=FlightRack.next(p,bank,weapon(p,bank));
  if(slot<0)return;
  var spare=p.getInventory().getStack(slot);
  for(int i=0;i<s.holds.length;i++){
   var hold=s.holds[i];
   if(hold!=null && (i==bank||hold.stack==spare||hold.stack==old))stop(p,s,i);
  }
  if(!FlightRack.equip(rack,bank,p.getInventory(),slot))return;
  int bit=1<<bank;
  s.edges&=~bit;s.moduleEdges&=~bit;s.edgeStacks[bank]=null;
  if(isGuided(old))GuidedMissileControl.release(p);
  p.playerScreenHandler.sendContentUpdates();
  com.terminaldetector.drmd.network.ModNetworking.syncPlayer(p,DescentPlayerData.get(p));
 }
 private static boolean isGuided(ItemStack stack){
  return stack.getItem() instanceof DescentWeaponItem item && "guided".equals(item.getDef().behavior);
 }
 public static void mine(ServerPlayerEntity p){
  if(!canMix(p))return;
  var s=controls(p,true);
  int tick=p.getServerWorld().getServer().getTicks();
  if(s.lastMine==tick)return;
  s.lastMine=tick;
  var selected=p.getMainHandStack();
  if(sector(selected)!=FlightRack.MINE){
   var rack=DroneLoadout.of(p);
   for(int i=0;i<rack.size();i++)if(i!=4 && sector(rack.getStack(i))==FlightRack.MINE){selected=rack.getStack(i);break;}
   if(sector(selected)!=FlightRack.MINE)selected=FlightRack.first(p,FlightRack.MINE);
  }
  if(selected.isEmpty()){
   p.sendMessage(net.minecraft.text.Text.translatable("message.drmd.no_mine"),true);return;
  }
  final ItemStack stack=selected;
  if(!p.getItemCooldownManager().isCoolingDown(stack.getItem()))
   withHand(p,stack,()->stack.getItem().use(p.getWorld(),p,Hand.MAIN_HAND));
 }
 public static void receive(ServerPlayerEntity p,int mask){
  var s=controls(p,true);
   s.received=p.getWorld().getTime();
   if(!canUse(p)){cancel(p,s);return;}
   int banks = hasRightWeapon(p) ? DroneSlot.COUNT : 3;
   int next=(banks==3?mask&3:FlightRack.expand(mask)),rising=next&~s.mask;
   for(int i=0;i<banks;i++){
    if(i==4)continue;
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
  state.holds[i]=null;
  // A transfer may move a charged stack directly into another player's hands.
  // Never re-equip that reference or complete its release from the old pilot.
  if(h.stack.isEmpty() || h.stack!=weapon(p,i)){
   if(pulling(h,h.stack))com.terminaldetector.drmd.world.contraption.GravityBlockPull.cancel(p);
   com.terminaldetector.drmd.network.ModNetworking.weaponLoad(p,0);
   return;
  }
  withHand(p,h.stack,()->h.stack.getItem().onStoppedUsing(h.stack,p.getWorld(),p,Math.max(0,h.max-h.age)));
 }
 private static void cancel(ServerPlayerEntity p,Controls state){
   for (var hold : state.holds) if (hold!=null && pulling(hold,hold.stack))
       com.terminaldetector.drmd.world.contraption.GravityBlockPull.cancel(p);
   if(p.isAlive() && java.util.Arrays.stream(state.holds).anyMatch(java.util.Objects::nonNull))com.terminaldetector.drmd.network.ModNetworking.weaponLoad(p,0);
    state.mask=0;clearEdges(state);java.util.Arrays.fill(state.holds,null);
 }
 public static void tick(ServerPlayerEntity p){
  // Expire a detached menu even for pilots who never used a trigger.
  DroneLoadout.menuOpen(p);
  var state=controls(p,false);if(state==null)return;
  long silent = p.getWorld().getTime()-state.received;
  if(!canUse(p)||silent>6||silent<0){
   // A paused charge cannot finish without a fresh held input. This keeps a
   // low-frame-rate client from starting again at zero on every heartbeat.
   if(silent>6 && silent<=100 && canUse(p)) {
     int paused=0;
     for (int i=0;i<state.holds.length;i++) {
       if ((state.mask&(1<<i))!=0 && pulling(state.holds[i],weapon(p,i))) paused|=1<<i;
       else state.holds[i]=null;
     }
     if(paused!=0){state.mask=paused;clearEdges(state);return;}
   }
   cancel(p,state);return;
  }
   int banks = hasRightWeapon(p) ? DroneSlot.COUNT : 3;
   if(banks == 3){
    for(int i=3;i<DroneSlot.COUNT;i++)if(state.holds[i]!=null)stop(p,state,i);
    state.mask&=3;state.edges&=3;state.moduleEdges&=3;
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
   // The same physical fallback stack may appear in several sockets.
   // Resolve once before any of them can consume a stack or mutate the hand.
   for(int i=0;i<banks;i++)if((requested&(1<<i))!=0){
    var active=weapon(p,i);
    if(active.isEmpty()){requested&=~(1<<i);continue;}
    for(int j=i+1;j<banks;j++)if((requested&(1<<j))!=0){
     var other=weapon(p,j);
     if(other==active || (j==FlightRack.partner(i) && active.getItem()==other.getItem()))requested&=~(1<<j);
    }
   }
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
   // Only a fresh edge can release an active Guided link; this is
   // allowed during cooldown, and never consumes a second round.
   if(isGuided(selected) && ((taps&(1<<i))==0 || GuidedMissileControl.release(p)))continue;
   if(p.getItemCooldownManager().isCoolingDown(selected.getItem()))continue;
   if(selected.getItem() instanceof com.terminaldetector.drmd.world.bombardment.BombardmentItems.BombBayItem bay
       && !bay.programmable() && (taps & (1<<i))==0)continue;
   if(selected.getItem() instanceof PortalProjectorItem){
     if((taps&(1<<i))!=0){
      int side=(modules&(1<<i))!=0?2:1;
      withHand(p,selected,()->PortalProjectorItem.trigger(p,side,p.isSneaking() && side==2));
     }
     continue;
   }
   if((modules&taps&(1<<i))!=0 && selected.getItem() instanceof DescentWeaponItem item && item.gravityMode()!=null){
     withHand(p,selected,()->item.useHeldModule(p));
     continue;
   }
   int max=selected.getMaxUseTime(p);
   final int bank=FlightRack.trigger(i);
   withHand(p,selected,()->{if(selected.getItem() instanceof com.terminaldetector.drmd.world.bombardment.BombardmentItems.BombBayItem bomb&&bomb.programmable())bomb.useBank(p.getWorld(),p,Hand.MAIN_HAND,bank);else selected.getItem().use(p.getWorld(),p,Hand.MAIN_HAND);});
    if(selected.isEmpty() && p.getVehicle() instanceof PyroShipEntity ship)ship.syncLoadout();
    if(max>0 && p.isUsingItem()){
     state.holds[i]=new Hold(selected,max);p.clearActiveItem();
     if(!held)stop(p,state,i); // Already released: one real age-zero charged tap.
    }
  }
 }
 public static void clear(UUID id){STATES.remove(id);DroneLoadout.clear(id);}
 public static void clear(){STATES.clear();DroneLoadout.clear();}
}
