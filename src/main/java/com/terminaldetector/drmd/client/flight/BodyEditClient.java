package com.terminaldetector.drmd.client.flight;
import com.terminaldetector.drmd.client.DescentClientState;
import com.terminaldetector.drmd.client.input.DroneCombatInput;
import com.terminaldetector.drmd.client.input.DescentKeybinds;
import com.terminaldetector.drmd.world.micro.WorldChisel;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyBlockInteraction;
import com.terminaldetector.drmd.world.contraption.FragmentCarry;
import com.terminaldetector.drmd.world.contraption.PartGrip;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.physics.PhysicsProfile;
import com.terminaldetector.drmd.world.portal.gun.PortalProjectorItem;
import com.terminaldetector.drmd.forge.client.event.lifecycle.v1.ClientTickEvents;
import com.terminaldetector.drmd.forge.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Hand;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
public final class BodyEditClient {
 private static BodyBlockInteraction.Edit mining,carrying;
 private static int lastCarry,lastTurn;
 private static boolean precisionHeld, gripping;
 private static int gripPulse;
 private static net.minecraft.client.network.ClientPlayerEntity owner;
 private static int lastMine=-100,lastPlace=-100;
 private BodyEditClient(){}
 public static void register(){
  ClientPlayNetworking.registerGlobalReceiver(BodyBlockInteraction.Edit.ID,(edit,ctx)->{
   var c=ctx.client();
   if(edit.action()!=BodyBlockInteraction.CARRY || c.player==null || c.player!=ctx.player())return;
   // Adopt the server-created rubble body without waiting for a second click.
   // A short click or late acknowledgement must release the exact grip.
   if(!eligible(c)||!c.isWindowFocused()||!emptyHand(c)||c.options.attackKey.isPressed()
       ||!c.options.useKey.isPressed()||gripping
       ||(carrying!=null&&!carrying.body().equals(edit.body()))){
    ClientPlayNetworking.send(new BodyBlockInteraction.Edit(edit.body(),edit.revision(),edit.local(),BodyBlockInteraction.RELEASE));
    return;
   }
   owner=c.player;
   stop();
   carrying=edit;
   lastCarry=lastTurn=owner.age-3;
  });
  ClientTickEvents.END_CLIENT_TICK.register(c->{
  if(owner!=c.player){owner=c.player;lastMine=lastPlace=-100;mining=carrying=null;precisionHeld=gripping=false;}
  if(!c.options.attackKey.isPressed())precisionHeld=false;
  if(gripping){
   if(!gripTool(c) || !c.options.useKey.isPressed() || c.options.attackKey.isPressed()){
    if(c.player!=null && c.world!=null && ClientPlayNetworking.canSend(PartGrip.Input.ID))
     gripInput(c,PartGrip.RELEASE);
    gripping=false;
   }else if(c.player.age-gripPulse>=3){
    int turn=turnKey(c);
    gripInput(c,turn==0?PartGrip.PULSE:turn);
   }
  }
  if(mining!=null&&(!eligible(c)||!c.options.attackKey.isPressed()))stop();
  if(carrying!=null){
   if(!eligible(c)||c.options.attackKey.isPressed()||!emptyHand(c))release(c);
   else if(!c.options.useKey.isPressed())release(c,c.isWindowFocused()&&c.player.isSneaking());
   else {
    int turn=turnKey(c);
    if(turn!=0&&c.player.age-lastTurn>=3){
     lastCarry=lastTurn=c.player.age;
     ClientPlayNetworking.send(new BodyBlockInteraction.Edit(carrying.body(),carrying.revision(),carrying.local(),turn));
    }else if(c.player.age-lastCarry>=3){lastCarry=c.player.age;ClientPlayNetworking.send(carrying);}
   }
  }
 });}
 private static boolean gripTool(MinecraftClient c){
  return freeHandInput(c) && c.isWindowFocused() && !c.player.hasVehicle() && !c.player.isUsingItem()
      && c.player.getMainHandStack().isOf(ModWorldBlocks.PHYSICS_GRIP)
      && DescentClientState.physicsProfile==PhysicsProfile.EXPANDED && ClientPlayNetworking.canSend(PartGrip.Input.ID);
 }
 private static void gripInput(MinecraftClient c,int action){
  gripPulse=c.player.age;
  if(action==PartGrip.START && DescentClientState.enabled)DescentKeybinds.sendInput(c);
  ClientPlayNetworking.send(new PartGrip.Input(c.world.getRegistryKey().getValue(),ShipAttitudeClient.portalEpoch,action));
 }
 private static int turnKey(MinecraftClient c){
  if(!c.isWindowFocused()||UfoControlClient.active())return 0;
  long window=c.getWindow().getHandle();
  if(InputUtil.isKeyPressed(window,GLFW.GLFW_KEY_UP))return BodyBlockInteraction.PITCH_UP;
  if(InputUtil.isKeyPressed(window,GLFW.GLFW_KEY_DOWN))return BodyBlockInteraction.PITCH_DOWN;
  if(InputUtil.isKeyPressed(window,GLFW.GLFW_KEY_LEFT))return BodyBlockInteraction.YAW_LEFT;
  if(InputUtil.isKeyPressed(window,GLFW.GLFW_KEY_RIGHT))return BodyBlockInteraction.YAW_RIGHT;
  if(InputUtil.isKeyPressed(window,GLFW.GLFW_KEY_PAGE_UP))return BodyBlockInteraction.ROLL_LEFT;
  if(InputUtil.isKeyPressed(window,GLFW.GLFW_KEY_PAGE_DOWN))return BodyBlockInteraction.ROLL_RIGHT;
  return 0;
 }
 private static boolean emptyHand(MinecraftClient c){
  return DescentClientState.physicsProfile==PhysicsProfile.EXPANDED&&c.player.getMainHandStack().isEmpty()&&!c.player.isUsingItem();
 }
 private static void release(MinecraftClient c){release(c,false);}
 private static void release(MinecraftClient c,boolean setDown){
  if(carrying==null)return;
  if(c.player!=null&&owner==c.player&&ClientPlayNetworking.canSend(BodyBlockInteraction.Edit.ID))
   ClientPlayNetworking.send(new BodyBlockInteraction.Edit(carrying.body(),carrying.revision(),carrying.local(),setDown?BodyBlockInteraction.SET_DOWN:BodyBlockInteraction.RELEASE));
  carrying=null;
 }
 /** A broken tool can leave an empty hand, which otherwise activates the drone on the same press. */
 public static boolean cutting(MinecraftClient c){return precisionHeld && c.player!=null && owner==c.player;}

 private static boolean freeHandInput(MinecraftClient c){
  return c.player!=null && c.world!=null && c.currentScreen==null && !c.player.isSpectator()
      && !UfoControlClient.active() && !DroneCombatInput.ownsMouse(c)
      && !(c.player.getMainHandStack().getItem() instanceof PortalProjectorItem)
      && ClientPlayNetworking.canSend(BodyBlockInteraction.Edit.ID);
 }
 private static boolean eligible(MinecraftClient c){return !DescentClientState.enabled && freeHandInput(c);}

 private static BodyBlockInteraction.BodyPose pose(BlockBodyEntity b){
  var predicted=BoardingClient.bodyView(b,1);
  return predicted==null ? new BodyBlockInteraction.BodyPose(b.massPosition(),b.rotation())
      : new BodyBlockInteraction.BodyPose(predicted.position(),predicted.rotation());
 }
 private static BodyBlockInteraction.Target target(MinecraftClient c){
  if(owner!=c.player){owner=c.player;lastMine=lastPlace=-100;mining=carrying=null;precisionHeld=gripping=false;}
  return eligible(c)?BodyBlockInteraction.target(c.player,c.player.getEyePos(),BodyBlockInteraction.viewDirection(c.player),
      Math.min(16,c.player.getBlockInteractionRange()),BodyEditClient::pose).orElse(null):null;
 }
 public static boolean mine(MinecraftClient c,boolean held){
  if(!held){stop();return false;}
  if(owner!=c.player){owner=c.player;lastMine=lastPlace=-100;mining=carrying=null;precisionHeld=gripping=false;}
  release(c);
  if(!freeHandInput(c)){stop();return cutting(c);}
  var player=c.player;
  boolean flight=DescentClientState.enabled;
  // Shift already owns dash in personal flight. Keep this gesture separate and rebindable.
  boolean modifier=flight ? DescentKeybinds.flightPrecision.isPressed()
      : player.isSneaking() || c.options.sneakKey.isPressed();
  boolean precision=modifier && !player.isUsingItem() && !player.hasVehicle()
      && BodyBlockInteraction.precisionTool(player.getMainHandStack())
      && ClientPlayNetworking.canSend(BodyBlockInteraction.Precision.ID);
  // Releasing the modifier, wearing out the tool or crossing a hole while still holding
  // attack must not convert the next frame into a full creative break.
  if(precisionHeld && (!precision || player.age-lastMine<4))return true;
  if(flight && !precision){stop();return false;}
  if(flight && !ShipAttitudeClient.isPrimed()){stop();return true;}

  var ray=flight ? ShipAttitudeClient.get().forward() : BodyBlockInteraction.viewDirection(player);
  var sight=BodyBlockInteraction.sight(player,player.getEyePos(),ray,Math.min(16,player.getBlockInteractionRange()),
      BodyEditClient::pose,precision && DescentClientState.physicsProfile==PhysicsProfile.EXPANDED);
  var target=sight.body();
  if(precision){
   BodyBlockInteraction.Precision intent=null;
   var dimension=c.world.getRegistryKey().getValue();
   int epoch=ShipAttitudeClient.portalEpoch;
   boolean supported=false;
   if(target!=null && BlockBodyEntity.canCutMaterial(target.body().getLocalBlock(target.hit().localBlock()))){
    supported=true;
    if(BodyBlockInteraction.precisionTarget(player,target)){
     var hit=target.hit();
     intent=new BodyBlockInteraction.Precision(dimension,flight,epoch,target.body().getUuid(),hit.localBlock(),hit.revision());
    }
   }else if(sight.terrain()!=null){
    var pos=sight.terrain().getBlockPos();
    long revision=WorldChisel.revision(c.world,pos);
    supported=revision>=0;
    if(supported && WorldChisel.toolMatches(player,pos))
     intent=new BodyBlockInteraction.Precision(dimension,flight,epoch,null,pos,revision);
   }
   // A wrong tool on an editable surface must not turn a chip into a whole block break.
   if(supported){
    stop();
    precisionHeld=true;
    if(intent!=null && player.age-lastMine>=4){
     lastMine=player.age;
     // Deliver any changed attitude first, through the usual portal-epoch checked input path.
     if(flight)DescentKeybinds.sendInput(c);
     ClientPlayNetworking.send(intent);
     player.swingHand(Hand.MAIN_HAND);
    }
    return true;
   }
  }
  if(precisionHeld || flight || target==null){stop();return precisionHeld || flight;}
  if(player.age-lastMine<2)return true;
  lastMine=player.age;
  var hit=target.hit();
  mining=new BodyBlockInteraction.Edit(target.body().getUuid(),hit.revision(),hit.localBlock(),BodyBlockInteraction.MINE);
  ClientPlayNetworking.send(mining);
  player.swingHand(Hand.MAIN_HAND);return true;
 }
 public static boolean place(MinecraftClient c){
  if(c.player!=null && c.player.getMainHandStack().getItem() instanceof com.terminaldetector.drmd.world.contraption.mech.MechHangarItem)return false;
  if(gripTool(c)){
   if(!gripping && !c.options.attackKey.isPressed()){
    stop();
    release(c);
    gripping=true;
    gripInput(c,PartGrip.START);
    c.player.swingHand(Hand.MAIN_HAND);
   }
   return true;
  }
  // In flight the empty hand belongs to the drone. Only the wrench can operate
  // a nearby moving door, hatch or lever. Never enter the placement/carry path.
  if(DescentClientState.enabled){
   if(!freeHandInput(c) || !c.player.getMainHandStack().isOf(ModWorldBlocks.MECHANISM_WRENCH)
       || c.player.hasVehicle() || c.player.isUsingItem() || !ShipAttitudeClient.isPrimed())return false;
   var target=BodyBlockInteraction.target(c.player,c.player.getEyePos(),ShipAttitudeClient.get().forward(),
       Math.min(16,c.player.getBlockInteractionRange()),BodyEditClient::pose).orElse(null);
   if(target==null || !BodyBlockInteraction.flightControl(target.body().getLocalBlock(target.hit().localBlock())))return false;
   return sendEdit(c,target,BodyBlockInteraction.USE);
  }
  if(carrying!=null&&owner==c.player&&eligible(c)&&emptyHand(c))return true;
  var target=target(c);if(target==null)return false;
  if(emptyHand(c)&&!c.options.attackKey.isPressed()&&FragmentCarry.candidate(target.body())
       &&!target.body().getLocalBlock(target.hit().localBlock()).isOf(ModWorldBlocks.SHIP_CAMERA)){
   stop();
   lastCarry=c.player.age;lastTurn=lastCarry-3;
   carrying=new BodyBlockInteraction.Edit(target.body().getUuid(),target.hit().revision(),target.hit().localBlock(),BodyBlockInteraction.CARRY);
   ClientPlayNetworking.send(carrying);
   c.player.swingHand(Hand.MAIN_HAND);
   return true;
  }
  var hit=target.hit();boolean use=target.body().canUseLocalBlock(hit.localBlock(),c.player.getMainHandStack())&&!(c.player.isSneaking()&&c.player.getMainHandStack().getItem() instanceof net.minecraft.item.BlockItem);
  if(!use&&!(c.player.getMainHandStack().getItem() instanceof net.minecraft.item.BlockItem))return false;
  return sendEdit(c,target,use?BodyBlockInteraction.USE:BodyBlockInteraction.PLACE);
 }
 private static boolean sendEdit(MinecraftClient c,BodyBlockInteraction.Target target,int action){
  if(c.player.age-lastPlace<4)return true;
  lastPlace=c.player.age;
  var hit=target.hit();
  ClientPlayNetworking.send(new BodyBlockInteraction.Edit(target.body().getUuid(),hit.revision(),hit.localBlock(),action));
  c.player.swingHand(Hand.MAIN_HAND);
  return true;
 }
 private static void stop(){if(mining!=null){var c=MinecraftClient.getInstance();if(c.player!=null&&ClientPlayNetworking.canSend(BodyBlockInteraction.Edit.ID))ClientPlayNetworking.send(new BodyBlockInteraction.Edit(mining.body(),mining.revision(),mining.local(),BodyBlockInteraction.STOP));mining=null;}}
}
