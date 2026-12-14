package com.terminaldetector.drmd.world.subspace;

import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.ModBlocks;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.flight.FlightSystem;
import com.terminaldetector.drmd.forge.event.player.UseBlockCallback;
import com.terminaldetector.drmd.forge.networking.v1.ServerPlayNetworking;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.level.*;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem;
import com.terminaldetector.drmd.world.orbit.StationSignal;
import net.minecraft.block.Blocks;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.Locale;
import java.util.UUID;
import java.util.WeakHashMap;

/** No command commits an ending. The selected pilot must make a fresh interaction with
 * real infrastructure, using the author-defined item or the returned expedition artifact.
 * Saved outcomes stop the relevant simulation without erasing world data. */
final class CampaignFinale {
    enum Route { DIRECT, LIBERATION, RETURN }
    private record Intent(Route route,long until,BlockPos pos) {}
    private final WeakHashMap<ServerPlayerEntity,Intent> pending=new WeakHashMap<>();
    private Identifier directItem;
    private UUID pilot;
    private Route outcome;
    private long tick;
    private BlockPos terminal;

    boolean finished(){return outcome!=null;}
    boolean lost(){return finished() && outcome!=Route.LIBERATION;}

    static BlockPos core(PlanetScale scale) {
        return scale==null ? new BlockPos(ContinuumTerrain.SHAFT_X,ContinuumTerrain.SHAFT_BOTTOM_Y,
                ContinuumTerrain.SHAFT_Z) : PlanetInfrastructure.powerCell(scale,PlanetGeology.Zone.CORE);
    }

    NbtCompound write(){
        var n=new NbtCompound();
        if(directItem!=null)n.putString("item",directItem.toString());
        if(pilot!=null)n.putUuid("pilot",pilot);
        if(finished()){
            n.putString("outcome",outcome.name());
            n.putLong("tick",tick);
            n.putIntArray("terminal",new int[]{terminal.getX(),terminal.getY(),terminal.getZ()});
        }
        return n;
    }

    void read(NbtCompound n){
        if(n.containsUuid("pilot"))pilot=n.getUuid("pilot");
        if(n.contains("item"))directItem=Identifier.tryParse(n.getString("item"));
        if(!n.contains("outcome"))return;
        var pos=n.getIntArray("terminal");
        if(pos.length!=3 || pilot==null || !n.contains("tick"))throw new IllegalArgumentException("campaign");
        outcome=Route.valueOf(n.getString("outcome"));
        tick=n.getLong("tick");
        terminal=new BlockPos(pos[0],pos[1],pos[2]);
    }

    static Text text(String key,Object... args){
        return Text.translatable("message.drmd.campaign."+key,args);
    }

    Text status(){
        if(finished())return text("record",text(outcome.name().toLowerCase(Locale.ROOT)),tick/24000+1,terminal.toShortString());
        if(pilot==null)return text("nominate");
        return text("ready",pilot.toString(),directItem==null?"—":directItem.toString());
    }

    boolean authorize(UUID pilot,Identifier item) {
        if(finished())return false;
        if(item!=null && (!Registries.ITEM.containsId(item) || Registries.ITEM.get(item)==Items.AIR
                || Registries.ITEM.get(item)==ModItems.SECOND_ARTIFACT))return false;
        this.pilot=pilot;
        directItem=item;
        pending.clear();
        return true;
    }

    private boolean survivor(ServerPlayerEntity p){
        return !finished() && p.getUuid().equals(pilot) && p.isAlive() && !p.isRemoved()
                && p.getServerWorld().getRegistryKey().equals(World.OVERWORLD)
                && p.interactionManager.getGameMode()==GameMode.SURVIVAL && p.getAbilities().allowModifyWorld;
    }

    private boolean available(ServerPlayerEntity player,Route route){
        var world=player.getServerWorld();
        return switch(route){
            case LIBERATION -> AsteroidOrbitSystem.stationSignal(world)==StationSignal.DESTROYED;
            case DIRECT -> directItem!=null && Registries.ITEM.containsId(directItem)
                    && player.getMainHandStack().isOf(Registries.ITEM.get(directItem));
            case RETURN -> ArchonReactor.isFailed(world) && SubspaceSystem.view(player).returned()
                    && player.getMainHandStack().isOf(ModItems.SECOND_ARTIFACT);
        };
    }

    Text choose(ServerPlayerEntity player,Route route){
        pending.remove(player);
        if(!survivor(player))return text("pilot");
        if(!available(player,route))return text("need_"+route.name().toLowerCase(Locale.ROOT));
        var world=player.getServerWorld();
        BlockPos target=route==Route.LIBERATION?null:core(PlanetScale.of(world));
        if(target!=null && !player.canInteractWithBlockAt(target,0))return text("approach",target.toShortString());
        pending.put(player,new Intent(route,world.getTime()+400,target));
        return target==null?text("confirm_liberation"):text("confirm",target.toShortString());
    }

    static void register(){
        UseBlockCallback.EVENT.register((actor,level,hand,hit)->{
            if(hand!=Hand.MAIN_HAND || !(level instanceof ServerWorld world)
                    || !(actor instanceof ServerPlayerEntity p) || !World.OVERWORLD.equals(world.getRegistryKey())
                    || !world.getServer().isOnThread())return ActionResult.PASS;
            var story=SubspaceSystem.get(world);
            return story.campaign() ? story.finale.commit(story,p,hit) : ActionResult.PASS;
        });
    }

    private ActionResult commit(SubspaceSystem story,ServerPlayerEntity p,BlockHitResult hit){
        var intent=pending.get(p);
        if(intent==null)return ActionResult.PASS;
        var world=p.getServerWorld();
        if(!survivor(p) || world.getTime()>intent.until) {
            pending.remove(p);
            return ActionResult.PASS;
        }
        var pos=hit.getBlockPos();
        if(intent.pos!=null && !intent.pos.equals(pos))return ActionResult.PASS;
        if(!p.canInteractWithBlockAt(pos,0) || !world.canPlayerModifyAt(p,pos) || !p.canModifyAt(world,pos))
            return ActionResult.PASS;
        var state=WorldAccess.of(world).readIfLoaded(pos).orElse(null);
        if(state==null || (intent.route==Route.LIBERATION
                ? !state.isOf(ModWorldBlocks.ENCLAVE_HERALD) && !state.isOf(ModBlocks.BABEL_TERMINAL)
                : !state.isOf(Blocks.REDSTONE_BLOCK)))return ActionResult.PASS;
        var eye=p.getEyePos();
        Vec3d delta=hit.getPos().subtract(eye);
        if(!Double.isFinite(delta.lengthSquared()) || delta.length()>p.getBlockInteractionRange()+.01)
            return ActionResult.FAIL;
        var end=hit.getPos().add(delta.normalize().multiply(.005));
        if(!WorldEditSafety.loadedSegment(world,eye,end))return ActionResult.FAIL;
        var ray=world.raycast(new RaycastContext(eye,end,RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,p));
        if(ray.getType()!=HitResult.Type.BLOCK || !ray.getBlockPos().equals(pos))return ActionResult.FAIL;
        pending.remove(p);
        if(!available(p,intent.route)){
            p.sendMessage(text("changed"),false);
            return ActionResult.FAIL;
        }
        // Commit once on the server thread before any outbound packet or callback.
        terminal=pos.toImmutable();
        tick=world.getTime();
        outcome=intent.route;
        story.markDirty();
        if(lost())p.getMainHandStack().decrement(1);
        p.getInventory().markDirty();
        p.currentScreenHandler.sendContentUpdates();
        for(var member:world.getPlayers())send(member);
        return ActionResult.SUCCESS;
    }

    void send(ServerPlayerEntity player){
        if(!finished())return;
        if(lost() && player.getUuid().equals(pilot) && !player.hasVehicle()
                && !DescentPlayerData.get(player).isEnabled())
            FlightSystem.enableWithoutMount(player,DescentPlayerData.get(player));
        player.sendMessage(status(),false);
        if(ServerPlayNetworking.canSend(player,ModNetworking.FatePayload.ID))
            ServerPlayNetworking.send(player,new ModNetworking.FatePayload("CAMPAIGN_"+outcome.name(),0));
    }
}
