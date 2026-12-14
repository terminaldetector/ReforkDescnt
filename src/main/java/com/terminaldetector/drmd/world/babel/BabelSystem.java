package com.terminaldetector.drmd.world.babel;

import com.terminaldetector.drmd.entity.ModBlocks;
import com.terminaldetector.drmd.forge.command.v2.CommandRegistrationCallback;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.network.BabelSync;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.edit.WorldEditSafety;
import com.terminaldetector.drmd.world.level.BabelComplex;
import com.terminaldetector.drmd.world.level.PlanetCoast;
import com.terminaldetector.drmd.world.level.PlanetScale;
import com.terminaldetector.drmd.world.orbit.AsteroidOrbitSystem;
import net.minecraft.block.Block;
import net.minecraft.command.argument.BlockPosArgumentType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.PersistentState;

import static com.terminaldetector.drmd.world.level.BabelComplex.*;

/** One physical circuit per world with independent knowledge and contributions per player. */
public final class BabelSystem extends PersistentState {
    private static final Type<BabelSystem> TYPE = new Type<>(BabelSystem::new,BabelSystem::read,null);
    private final BabelLedger ledger = new BabelLedger();
    private Site manual;
    private int lostTerminals;

    private static BabelSystem get(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE,"drmd_babel");
    }

    private static BabelSystem read(NbtCompound tag, RegistryWrapper.WrapperLookup lookup) {
        var result = new BabelSystem();
        result.ledger.read(tag.getCompound("Ledger"));
        var origin = tag.getIntArray("Station");
        if (origin.length==3) result.manual = new Site(origin[0],origin[1],origin[2]);
        result.lostTerminals = tag.getInt("LostTerminals") & 3;
        return result;
    }

    @Override public NbtCompound writeNbt(NbtCompound tag, RegistryWrapper.WrapperLookup lookup) {
        tag.put("Ledger",ledger.write());
        if (manual!=null) tag.putIntArray("Station",new int[]{manual.x(),manual.y(),manual.z()});
        tag.putInt("LostTerminals",lostTerminals);
        return tag;
    }

    public static void register() {
        BabelSync.register();
        BabelLift.register();
        ServerTickEvents.END_WORLD_TICK.register(BabelSystem::tick);
        CommandRegistrationCallback.EVENT.register((dispatcher,access,environment) ->
            dispatcher.register(CommandManager.literal("drmdbabel")
                .then(CommandManager.literal("pass").executes(ctx->{
                    var source=ctx.getSource();
                    var report=AsteroidOrbitSystem.babelPass(source.getWorld());
                    source.sendFeedback(()->report,false);
                    return 1;
                }))
                .then(CommandManager.literal("bind").requires(src->src.hasPermissionLevel(2))
                .then(CommandManager.argument("relay",BlockPosArgumentType.blockPos()).executes(ctx->{
                    var source=ctx.getSource();
                    if (!bind(source.getWorld(),BlockPosArgumentType.getBlockPos(ctx,"relay"))) {
                        source.sendError(Text.translatable("message.drmd.babel.unbound"));
                        return 0;
                    }
                    source.sendFeedback(()->Text.translatable("message.drmd.babel.bound"),true);
                    return 1;
                })))));
    }

    public static Site site(ServerWorld world) {
        var scale = PlanetScale.of(world);
        return scale==null ? get(world).manual :
            BabelComplex.site(scale,PlanetCoast.seed(world.getChunkManager().getNoiseConfig()));
    }

    static BlockPos at(Site site,Point offset) {
        return new BlockPos(site.x()+offset.x(),site.y()+offset.y(),site.z()+offset.z());
    }

    private static boolean present(ServerWorld world,BlockPos pos,Block expected) {
        return WorldAccess.of(world).readIfLoaded(pos).filter(s->s.isOf(expected)).isPresent();
    }

    /** Map authors may supply the layout in a non-Continuum save. Never move an existing circuit. */
    public static boolean bind(ServerWorld world,BlockPos pos) {
        if (PlanetScale.of(world)!=null || !present(world,pos,ModBlocks.BABEL_RELAY)) return false;
        var state=get(world);
        var origin=new Site(pos.getX()-RELAY.x(),pos.getY()-RELAY.y(),pos.getZ()-RELAY.z());
        if (!state.ledger.available()) return false;
        if (state.manual!=null) return state.manual.equals(origin);
        for (Point p:new Point[]{TERMINAL_A,TERMINAL_B,RELAY,LIFT_BOTTOM,LIFT_TOP,LIFT_CENTER}) {
            var target=at(origin,p);
            if (world.isOutOfHeightLimit(target) || !world.getWorldBorder().contains(target)) return false;
        }
        state.manual=origin;
        state.markDirty();
        return true;
    }

    private void changed(boolean value) { if (value) markDirty(); }

    /** An unloaded cube is unknown. Only an observed removal or state change cuts power. */
    private void checkRelay(ServerWorld world,Site site) {
        WorldAccess.of(world).readIfLoaded(at(site,RELAY)).ifPresent(block->{
            if (!block.isOf(ModBlocks.BABEL_RELAY)) changed(ledger.disable(true));
            else if (ledger.missing() || !block.get(Properties.POWERED)) changed(ledger.disable(false));
        });
    }

    static void removed(ServerWorld world,BlockPos pos) {
        var site=site(world);
        if (site!=null && at(site,RELAY).equals(pos)) {
            var state=get(world);
            state.changed(state.ledger.disable(true));
        }
    }

    public static boolean powered(ServerWorld world,BlockPos pad) {
        return powered(world,pad,false);
    }

    // Only the departure console may leave the loaded volume during a ride.
    static boolean powered(ServerWorld world,BlockPos pad,boolean departed) {
        var site=site(world);
        if (site==null || !(pad.equals(at(site,LIFT_BOTTOM)) || pad.equals(at(site,LIFT_TOP)))
                || !WorldAccess.of(world).readIfLoaded(pad).map(s->s.isOf(ModBlocks.BABEL_LIFT)).orElse(departed)) return false;
        var state=get(world);
        state.checkRelay(world,site);
        return state.ledger.available() && state.ledger.powered();
    }

    private static void hint(ServerPlayerEntity player,String key) {
        player.sendMessage(Text.translatable("message.drmd.babel."+key),true);
    }

    private static boolean reachable(ServerPlayerEntity player,BlockPos pos) {
        return player.isAlive() && !player.isSpectator() && player.canInteractWithBlockAt(pos,0);
    }

    public static boolean repair(ServerPlayerEntity player,BlockPos pos) {
        var world=player.getServerWorld();
        var site=site(world);
        if (site==null || !pos.equals(at(site,RELAY)) || !reachable(player,pos)
                || !WorldEditSafety.mayChange(world,pos,player) || !present(world,pos,ModBlocks.BABEL_RELAY)) {
            hint(player,"inactive");
            return false;
        }
        var state=get(world);
        var ledger=state.ledger;
        var id=player.getUuid();
        state.checkRelay(world,site);
        state.changed(ledger.observe(id));
        boolean service=ledger.canService(id);
        if (!service && !ledger.canRepair(id)) {
            hint(player,ledger.powered() ? "online" : "inactive");
            return false;
        }
        var held=player.getMainHandStack();
        if (!held.isOf(Items.COPPER_INGOT)) {
            hint(player,"copper");
            return false;
        }
        if (service) {
            if (!ledger.service(id)) return false;
        } else {
            var block=world.getBlockState(pos);
            if (!block.get(Properties.POWERED) &&
                    !world.setBlockState(pos,block.with(Properties.POWERED,true),Block.NOTIFY_ALL)) return false;
            if (!world.getBlockState(pos).isOf(ModBlocks.BABEL_RELAY) || !ledger.repair(id)) return false;
        }
        if (!player.getAbilities().creativeMode) held.decrement(1);
        state.markDirty();
        hint(player,service ? "service" : "repaired");
        BabelSync.send(player,view(player));
        return true;
    }

    public static void terminal(ServerPlayerEntity player,BlockPos pos) {
        var world=player.getServerWorld();
        var site=site(world);
        if (site==null || !(pos.equals(at(site,TERMINAL_A)) || pos.equals(at(site,TERMINAL_B)))
                || !reachable(player,pos) || !present(world,pos,ModBlocks.BABEL_TERMINAL)) {
            hint(player,"inactive");
            return;
        }
        var state=get(world);
        var ledger=state.ledger;
        var id=player.getUuid();
        state.checkRelay(world,site);
        state.changed(ledger.observe(id));
        state.changed(ledger.inform(id));
        String message;
        if (!ledger.informed(id) || !ledger.available()) message="inactive";
        else if (!ledger.powered()) message=ledger.missing() ? "missing" : "request";
        else if (ledger.claimed(id)) message="done";
        else if (!ledger.repaired(id)) message="backup";
        else {
            var inventory=player.getInventory();
            int slot=inventory.getEmptySlot();
            if (slot<0) message="full";
            else if (!ledger.claim(id)) message="inactive";
            else {
                inventory.setStack(slot,new ItemStack(ModItems.SURVEY_MAP_MODULE));
                state.markDirty();
                message="reward";
            }
        }
        player.sendMessage(Text.translatable("message.drmd.babel."+message),false);
        if (ledger.powered() && PlanetScale.of(world)!=null)
            player.sendMessage(AsteroidOrbitSystem.babelPass(world),false);
        var market=at(site,com.terminaldetector.drmd.world.level.HiddenWorkshop.MARKET);
        if(present(world,market,com.terminaldetector.drmd.entity.ModWorldBlocks.ENCLAVE_HERALD))
            player.sendMessage(Text.translatable("dialogue.drmd.contact.line_market",market.toShortString()),false);
        BabelSync.send(player,view(player));
    }

    private void checkTerminal(ServerWorld world,BlockPos pos,int mask) {
        WorldAccess.of(world).readIfLoaded(pos).ifPresent(block->{
            int before=lostTerminals;
            if (block.isOf(ModBlocks.BABEL_TERMINAL)) lostTerminals &= ~mask;
            else lostTerminals |= mask;
            changed(before!=lostTerminals);
        });
    }

    private static BlockPos nearer(ServerPlayerEntity player,BlockPos a,BlockPos b) {
        return a.getSquaredDistance(player.getPos())<=b.getSquaredDistance(player.getPos()) ? a : b;
    }

    public static BabelSync.View view(ServerPlayerEntity player) {
        var world=player.getServerWorld();
        var site=site(world);
        if (site==null) return BabelSync.NONE;
        var state=get(world);
        var log=state.ledger;
        if (!log.available()) return BabelSync.NONE;
        var id=player.getUuid();
        boolean seen=log.seen(id), info=log.informed(id), fixed=log.repaired(id), paid=log.claimed(id);
        int goal=!seen ? 1 : !info ? 2 : log.missing() ? 6 : !log.powered() ? 3 :
                !fixed ? 7 : !paid ? 4 : 5;
        BlockPos target=switch(goal) {
            case 1 -> new BlockPos(site.x(),site.y()+1,site.z()+320);
            case 2,4 -> {
                var a=at(site,TERMINAL_A);
                var b=at(site,TERMINAL_B);
                yield switch(state.lostTerminals) {
                    case 1 -> b;
                    case 2 -> a;
                    default -> nearer(player,a,b);
                };
            }
            case 5 -> nearer(player,at(site,LIFT_TOP),at(site,LIFT_BOTTOM));
            default -> at(site,RELAY);
        };
        return new BabelSync.View(true,seen,info,fixed,seen && log.powered(),paid,log.revision(),target,goal);
    }

    private static void tick(ServerWorld world) {
        if (world.getTime()%10!=0 || world.getPlayers().isEmpty()) return;
        var site=site(world);
        if (site!=null) {
            var state=get(world);
            state.checkRelay(world,site);
            var a=at(site,TERMINAL_A);
            var b=at(site,TERMINAL_B);
            state.checkTerminal(world,a,1);
            state.checkTerminal(world,b,2);
            var relay=at(site,RELAY);
            boolean watch=state.ledger.powered() && world.getTime()%20==0;
            boolean sampled=false;
            Text cue=null;
            for (var player:world.getPlayers()) {
                if(watch && player.isAlive() && !player.isSpectator()
                        && site.receivesTransit(player.getX(),player.getY(),player.getZ())) {
                    if(!sampled) {
                        cue=AsteroidOrbitSystem.babelSignal(world,site);
                        sampled=true;
                    }
                    if(cue!=null)player.sendMessage(cue,true);
                }
                if (player.isSpectator() || !player.isAlive() || state.ledger.seen(player.getUuid())) continue;
                var point=player.getPos();
                if (a.getSquaredDistance(point)<=576 && present(world,a,ModBlocks.BABEL_TERMINAL)
                        || b.getSquaredDistance(point)<=576 && present(world,b,ModBlocks.BABEL_TERMINAL)
                        || relay.getSquaredDistance(point)<=576 && present(world,relay,ModBlocks.BABEL_RELAY))
                    state.changed(state.ledger.observe(player.getUuid()));
            }
        }
        for (var player:world.getPlayers()) BabelSync.send(player,view(player));
    }
}
