package com.terminaldetector.drmd.client.input;
import net.minecraft.client.MinecraftClient;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.ButtonBlock;
import net.minecraft.block.CraftingTableBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import com.terminaldetector.drmd.world.babel.BabelPanel;
import com.terminaldetector.drmd.world.enclave.EnclaveHeraldBlock;
import com.terminaldetector.drmd.world.mega.BridgeCameraBlock;
import com.terminaldetector.drmd.world.reactor.ReactorPartBlock;
import com.terminaldetector.drmd.client.flight.BodyEditClient;
import com.terminaldetector.drmd.world.subspace.SubspaceNode;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.inventory.DroneArsenal;
import com.terminaldetector.drmd.inventory.FlightRack;
import net.minecraft.item.ItemStack;
import net.minecraft.client.option.KeyBinding;
import com.terminaldetector.drmd.weapon.items.DescentWeaponItem;
import com.terminaldetector.drmd.world.portal.gun.PortalProjectorItem;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import com.terminaldetector.drmd.network.ModNetworking;
public final class DroneCombatInput {
 private static int last,age,taps;
 private static final FlightUsePress usePress=new FlightUsePress();
 // Vanilla consumes key clicks before the flight tick. Keep a short click even
 // if its press and release were delivered by the same rendered frame.
 public static void tap(MinecraftClient client, int bit){
  if(owner==client.player)taps|=bit;
 }
 public static boolean ownsMouse(MinecraftClient c){
  if(com.terminaldetector.drmd.client.flight.UfoControlClient.active()||c.player==null||c.player.isSpectator()||c.currentScreen!=null)return false;
  var stack=c.player.getMainHandStack();
  if(stack.getItem() instanceof PortalProjectorItem)return false;
  return stack.getItem() instanceof DescentWeaponItem || stack.getItem() instanceof com.terminaldetector.drmd.world.bombardment.BombardmentItems.BombBayItem bomb&&bomb.programmable() || DescentClientState.enabled && (stack.isEmpty() || com.terminaldetector.drmd.inventory.DroneArsenal.supported(stack));
 }
 /** Static panels, routers, locator, generator, containers and Create machinery provide
  * block entities. Keep the ordinary interaction path so item use and reach stay vanilla. */
 private static boolean worldControl(MinecraftClient c){
  if(c.world==null || !(c.crosshairTarget instanceof BlockHitResult hit)
    || hit.getType()!=HitResult.Type.BLOCK || !c.player.canInteractWithBlockAt(hit.getBlockPos(),0))return false;
  var block=c.world.getBlockState(hit.getBlockPos()).getBlock();
  return block instanceof BlockEntityProvider || block instanceof SubspaceNode || block instanceof BabelPanel
      || block instanceof EnclaveHeraldBlock || block instanceof BridgeCameraBlock || block instanceof ReactorPartBlock
      || block instanceof DoorBlock || block instanceof TrapdoorBlock || block instanceof FenceGateBlock
      || block instanceof ButtonBlock || block instanceof LeverBlock || block instanceof CraftingTableBlock;
 }
 /** Called only from doItemUse. Resolve the press once so a moving door, an exhausted
  * stack or an offhand beacon cannot also activate a module on the same held key. */
 public static boolean handleUse(MinecraftClient c){
  if(c.player==null)return false;
  if(owner!=c.player){reset();owner=c.player;}
  if(!ownsMouse(c)){
   usePress.release();
   usePress.route(FlightUsePress.Route.VANILLA);
   return false;
  }
  if(!usePress.claimed()){
   boolean empty=c.player.getMainHandStack().isEmpty();
   if(empty && !c.player.getOffHandStack().isEmpty())usePress.route(FlightUsePress.Route.VANILLA);
   else if(empty && BodyEditClient.useFlightControl(c))usePress.route(FlightUsePress.Route.CONTROL);
   else if(empty && worldControl(c))usePress.route(FlightUsePress.Route.VANILLA);
   else usePress.route(FlightUsePress.Route.MODULE);
  }
  if(usePress.module())tap(c,2);
  return usePress.consumed();
 }
 /** Same supported socket/fallback selection used by the server; no inventory mutation. */
 public static ItemStack weapon(MinecraftClient c,int channel){
  return c.player==null ? ItemStack.EMPTY : DroneArsenal.weapon(c.player,channel,DescentClientState.enabled);
 }
 public static ItemStack primary(MinecraftClient c){return weapon(c,0);}
 private static final ModuleButton lower=new ModuleButton(),upper=new ModuleButton();
 private static double scroll;
 private static int pending;
 private static Object owner;
 private static boolean piloting(MinecraftClient c){
  return DescentClientState.enabled && c.player!=null && c.world!=null && c.player.isAlive()
    && c.currentScreen==null && c.isWindowFocused() && !c.isPaused()
    && !com.terminaldetector.drmd.client.hud.TerrainMap3d.isOpen()
    && !com.terminaldetector.drmd.client.flight.UfoControlClient.active()
    && com.terminaldetector.drmd.client.flight.DescentCamera.ownsView();
 }
 // onScroll runs before the next client tick. Coalesce touchpad packets
 // per socket and let the server select from the player's real inventory.
 public static boolean scroll(MinecraftClient c,double dy){
  if(!piloting(c)||!ownsMouse(c)||!Double.isFinite(dy)||dy==0){
   scroll=0;return false;
  }
  int bank=dy>0 ? 0 : 1;
  if(DescentKeybinds.flightPrecision.isPressed())bank+=5;
  var current=weapon(c,bank);
  if(current.isEmpty() && FlightRack.next(c.player,bank,current)<0)return false;
  if(scroll*dy<0)scroll=0;
  scroll+=dy;
  if(Math.abs(scroll)>=1.0-1e-6){
   pending|=1<<bank;
   scroll%=1.;
  }
  return true;
 }
 public static boolean ownsPick(MinecraftClient c){
  if(!piloting(c))return false;
  var key=c.options.pickItemKey.getBoundKeyTranslationKey();
  return key.equals(DescentKeybinds.auxiliary.getBoundKeyTranslationKey())
      || key.equals(DescentKeybinds.solRightWeapon.getBoundKeyTranslationKey());
 }
 public static boolean held(MinecraftClient c,int socket){return (last & (1<<FlightRack.trigger(socket)))!=0;}
 public static boolean megaActive(MinecraftClient c){
  if(!ownsMouse(c))return false;
  for(int i=0;i<7;i++)if(i!=4 && held(c,i) && weapon(c,i).getItem() instanceof DescentWeaponItem w &&
      "mega_laser".equals(w.getDef().behavior))return true;
  return false;
 }
 static void reset(){owner=null;last=age=pending=taps=0;scroll=0;lower.clear();upper.clear();usePress.release();}
 private static int clicks(KeyBinding key){
  int n=0;while(key.wasPressed())n++;
  return n;
 }
 private static int module(MinecraftClient c,int bank,ModuleButton button,KeyBinding key,int presses){
  boolean down=key.isPressed();
  boolean swap=(down||presses>0) && !DescentKeybinds.flightPrecision.isPressed()
       && FlightRack.next(c.player,bank,weapon(c,bank))>=0;
  var result=button.tick(down,presses,swap);
  if(result==ModuleButton.Result.CYCLE)pending|=1<<bank;
  return result==ModuleButton.Result.FIRE?1<<bank:0;
 }
 private static void action(String name){
  ClientPlayNetworking.send(new ModNetworking.ActionPayload(name));
 }
 public static void tick(MinecraftClient c){
  if(c.player==null){reset();return;}
  if(owner!=c.player){reset();owner=c.player;}
  int lo=clicks(DescentKeybinds.auxiliary),hi=clicks(DescentKeybinds.solRightWeapon);
  int mines=clicks(DescentKeybinds.mine);
  int edges=taps;
  taps=0;
  if(!c.options.useKey.isPressed() || !c.isWindowFocused() || c.currentScreen!=null)usePress.release();
  boolean attack=((edges&1)!=0||c.options.attackKey.isPressed()) && !com.terminaldetector.drmd.client.flight.BodyEditClient.cutting(c);
  int mask=ownsMouse(c) && c.isWindowFocused() && !com.terminaldetector.drmd.client.hud.TerrainMap3d.isOpen()
      ?(attack?1:0)|(((edges&2)!=0||usePress.module())?2:0):0;
  if(piloting(c)){
   mask|=module(c,2,lower,DescentKeybinds.auxiliary,lo);
   mask|=module(c,3,upper,DescentKeybinds.solRightWeapon,hi);
   if(mines>0)action("flight_mine");
   for(int bits=pending;bits!=0;bits&=bits-1)action("sector_"+Integer.numberOfTrailingZeros(bits));
  }else{lower.clear();upper.clear();scroll=0;}
  pending=0;
  if(mask!=0 && DescentKeybinds.flightPrecision.isPressed())mask|=DroneArsenal.MODULE_MODIFIER;
  if(mask!=last||mask!=0 && ++age>=2){ClientPlayNetworking.send(new ModNetworking.DroneTriggerPayload(mask));last=mask;age=0;}
 }
}
