package com.terminaldetector.drmd.world.subspace;

import com.terminaldetector.drmd.DescentPlayerData;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.command.argument.IdentifierArgumentType;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.util.Identifier;
import com.terminaldetector.drmd.entity.ModBlocks;
import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.mob.SubspaceFormEntity;
import com.terminaldetector.drmd.forge.command.v2.CommandRegistrationCallback;
import com.terminaldetector.drmd.forge.event.lifecycle.v1.ServerTickEvents;
import com.terminaldetector.drmd.network.ModNetworking;
import com.terminaldetector.drmd.network.SubspaceSync;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.access.WorldAccess;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlockEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import com.terminaldetector.drmd.world.level.ArchonReactor;
import com.terminaldetector.drmd.world.level.ContinuumAltitudeProfile;
import net.minecraft.block.Block;
import net.minecraft.util.math.Box;
import net.minecraft.command.argument.BlockPosArgumentType;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.terminaldetector.drmd.world.subspace.SubspaceLayout.*;

/** Explicit, non-canonical expedition profile. Neither an inventory read nor loading the arena starts a fight. */
public final class SubspaceSystem extends PersistentState {
    private static final Type<SubspaceSystem> TYPE=new Type<>(SubspaceSystem::new,SubspaceSystem::read,null);
    private enum Stage { EMPTY, INSPECT, BUILD, LINK, OPEN }
    private Stage stage=Stage.EMPTY;
    private BlockPos entry, exit;
    private int cursor;
    // Schema 1 always uses the original skin. Schema 2 records an immutable route variant.
    private int variant=-1;
    // Keep the material of interrupted Sol 24 builds, including walls already half built.
    private boolean cubeWalls;
    // Existing worlds are free-play unless an operator explicitly selects the lunar scenario.
    private boolean campaign;
    final CampaignFinale finale=new CampaignFinale();
    boolean campaign(){return campaign && unsupported==null;}

    public static boolean activeCampaign(ServerWorld world) {
        return World.OVERWORLD.equals(world.getRegistryKey()) && get(world).campaign();
    }

    public static boolean lostEarth(ServerWorld world){
        if(!World.OVERWORLD.equals(world.getRegistryKey()))return false;
        var s=get(world);
        return s.campaign() && s.finale.lost();
    }

    public static boolean liberated(ServerWorld world){
        if(!World.OVERWORLD.equals(world.getRegistryKey()))return false;
        var s=get(world);
        return s.campaign() && s.finale.finished() && !s.finale.lost();
    }

    public static boolean pushOutcome(ServerPlayerEntity player){
        var world=player.getServerWorld();
        if(!activeCampaign(world))return false;
        var s=get(world);
        s.finale.send(player);
        return true;
    }
    private UUID lunarIncident;
    private transient ArchonReactor.Failure failure;
    private boolean shortcutInstalled;

    private List<Cell> plan(){return variant<0?legacyCells():cells();}

    static int variant(ServerWorld world,BlockPos origin) {
        long seed=world.getSeed();
        seed=31*seed+origin.getX();
        seed=31*seed+origin.getY();
        seed=31*seed+origin.getZ();
        return new java.util.SplittableRandom(seed).nextInt(VARIANTS);
    }

    static BlockPos anchor(BlockPos origin,int variant,boolean far) {
        var offset=shortcutEnd(variant,far);
        return origin.add(offset.x(),offset.y(),offset.z());
    }

    public static boolean sparse(ServerWorld world){
        var s=get(world);
        return s.stage==Stage.OPEN && s.variant>=0;
    }

    /** Only an entered pilot physically present in the expedition can request local guidance. */
    public static BlockPos insideOrigin(ServerPlayerEntity player){
        var s=get(player.getServerWorld());
        return s.stage==Stage.OPEN && (s.flags(player)&INSIDE)!=0 && s.contains(player)?s.exit:null;
    }

    private boolean contains(ServerPlayerEntity player){
        return SubspaceLayout.contains(player.getX()-exit.getX(),player.getY()-exit.getY(),player.getZ()-exit.getZ());
    }

    /** Immutable world positions of the generated shortcut, excluding missing or unloaded ends. */
    public static List<BlockPos> shortcut(ServerWorld world){
        var s=get(world);
        if(s.stage!=Stage.OPEN || !s.shortcutInstalled)return List.of();
        var a=anchor(s.exit,s.variant,false);
        var b=anchor(s.exit,s.variant,true);
        var access=WorldAccess.of(world);
        if(access.readIfLoaded(a).isEmpty() || access.readIfLoaded(b).isEmpty()
                || broken(world,a,b) || broken(world,b,a))return List.of();
        return List.of(a,b);
    }
    private int coating=-1;
    private UUID boss;
    private boolean defeated, guardsDeployed;
    private long victoryTime;
    private static final int ENTERED=1, INSIDE=2, ENERGY=4, CLAIMED=8, RETURNED=16;
    private final Map<UUID,Integer> members=new HashMap<>();
    private NbtCompound unsupported;
    private long retryAt;

    static SubspaceSystem get(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE,"drmd_subspace");
    }

    private static BlockPos position(NbtCompound tag,String key) {
        int[] v=tag.getIntArray(key);
        if(v.length!=3 || Math.abs((long)v[0])>30000000 || Math.abs((long)v[2])>30000000
                || Math.abs((long)v[1])>1048576) throw new IllegalArgumentException(key);
        return new BlockPos(v[0],v[1],v[2]);
    }

    private static SubspaceSystem read(NbtCompound tag, RegistryWrapper.WrapperLookup lookup) {
        var s=new SubspaceSystem();
        try {
            int schema=tag.getInt("schema");
            if((schema<1 || schema>3) || !tag.contains("members",NbtElement.COMPOUND_TYPE))
                throw new IllegalArgumentException("schema");
            s.stage=Stage.valueOf(tag.getString("stage"));
            s.campaign=tag.getBoolean("campaign");
            if(s.campaign)s.finale.read(tag.getCompound("finale"));
            if(tag.containsUuid("lunarIncident"))s.lunarIncident=tag.getUuid("lunarIncident");
            if(schema>=2) {
                s.cubeWalls=schema==3;
                if(!tag.contains("variant",NbtElement.INT_TYPE))throw new IllegalArgumentException("variant");
                s.variant=tag.getInt("variant");
                s.shortcutInstalled=tag.getBoolean("shortcut");
                if(s.variant<0 || s.variant>=VARIANTS || s.shortcutInstalled && s.stage!=Stage.OPEN)
                    throw new IllegalArgumentException("route");
            }
            if(s.stage!=Stage.EMPTY) {
                s.entry=position(tag,"entry");
                s.exit=position(tag,"exit");
                if(!SubspaceScene.separate(s.entry,s.exit))throw new IllegalArgumentException("overlap");
            }
            s.cursor=tag.getInt("cursor");
            if(tag.contains("coating",NbtElement.INT_TYPE)){
                s.coating=tag.getInt("coating");
                if(s.coating< -1||s.coating>s.plan().size() || schema>=2 && s.coating!=s.plan().size())throw new IllegalArgumentException("coating");
            }
            if(s.cursor<0 || s.cursor>(s.stage==Stage.INSPECT?SubspaceScene.VOLUME:s.plan().size()))
                throw new IllegalArgumentException("cursor");
            // An interrupted preflight restarts from the beginning, without editing blocks.
            if(s.stage==Stage.INSPECT)s.cursor=0;
            if(tag.containsUuid("boss"))s.boss=tag.getUuid("boss");
            s.guardsDeployed=s.boss!=null || tag.getBoolean("guardsDeployed");
            s.defeated=tag.getBoolean("defeated");
            s.victoryTime=tag.getLong("victoryTime");
            var rows=tag.getCompound("members");
            if(rows.getSize()!=tag.getInt("count") || rows.getSize()>32768 || (s.defeated && s.boss==null))
                throw new IllegalArgumentException("mission");
            for(String key:rows.getKeys()){
                UUID player=UUID.fromString(key);
                int flags=rows.getByte(key);
                if(!player.toString().equals(key) || (flags&ENTERED)==0 || (flags&~31)!=0
                        || ((flags&CLAIMED)!=0 && (!s.defeated || (flags&ENERGY)==0))
                        || ((flags&RETURNED)!=0 && (flags&CLAIMED)==0))
                    throw new IllegalArgumentException("progress");
                s.members.put(player,flags);
            }
            return s;
        } catch(IllegalArgumentException malformed) {
            var closed=new SubspaceSystem();
            closed.unsupported=tag.copy();
            com.terminaldetector.drmd.DescentMod.LOGGER.error("Subspace progress is unreadable, preserving original data",malformed);
            return closed;
        }
    }

    private static int[] xyz(BlockPos p){return new int[]{p.getX(),p.getY(),p.getZ()};}
    @Override public NbtCompound writeNbt(NbtCompound tag,RegistryWrapper.WrapperLookup lookup) {
        if(unsupported!=null)return unsupported.copy();
        tag.putInt("schema",variant<0?1:cubeWalls?3:2);
        if(variant>=0) {
            tag.putInt("variant",variant);
            tag.putBoolean("shortcut",shortcutInstalled);
        }
        tag.putString("stage",stage.name());
        tag.putBoolean("campaign",campaign);
        if(campaign)tag.put("finale",finale.write());else tag.remove("finale");
        if(lunarIncident!=null)tag.putUuid("lunarIncident",lunarIncident);
        if(stage!=Stage.EMPTY){
            tag.putIntArray("entry",xyz(entry));
            tag.putIntArray("exit",xyz(exit));
        }
        tag.putInt("cursor",cursor);
        tag.putInt("coating",coating);
        if(boss!=null)tag.putUuid("boss",boss);
        tag.putBoolean("guardsDeployed",guardsDeployed);
        tag.putBoolean("defeated",defeated);
        tag.putLong("victoryTime",victoryTime);
        var rows=new NbtCompound();
        members.forEach((id,flags)->rows.putByte(id.toString(),flags.byteValue()));
        tag.put("members",rows);
        tag.putInt("count",members.size());
        return tag;
    }

    static Text placementStatus(ServerWorld world){
        var s=get(world);
        if(s.unsupported!=null)return Text.translatable("message.drmd.subspace.rejected");
        if(s.finale.finished())return s.finale.status();
        if(s.stage==Stage.EMPTY && s.awaitLunar(world))return Text.translatable("message.drmd.subspace.await_lunar");
        return s.stage==Stage.EMPTY?null:s.status();
    }

    private boolean awaitLunar(ServerWorld world) {
        return campaign && (!ContinuumAltitudeProfile.hasCubicMoon(world) || !ArchonReactor.isFailed(world));
    }

    private void climate(ServerWorld world) {
        if (failure==null)failure=ArchonReactor.failure(world);
        if(failure==null)return;
        if(!failure.eventId().equals(lunarIncident)){
            lunarIncident=failure.eventId();
            markDirty();
            for(var player:world.getPlayers())hint(player,"lunar_outage");
        }
        com.terminaldetector.drmd.world.atmosphere.LunarWinter.tick(world,failure.tick());
    }

    private Text status(){
        var message=Text.translatable("message.drmd.subspace.status",stage.name(),entry==null?"—":entry.toShortString(),
                exit==null?"—":exit.toShortString(),cursor);
        if(coating>=0 && coating<plan().size())message.append(Text.translatable("message.drmd.subspace.coating",coating,plan().size()));
        return message;
    }

    private static int nominate(ServerCommandSource source,ServerPlayerEntity pilot,Identifier item){
        var world=source.getWorld();
        var s=get(world);
        if(!activeCampaign(world) || pilot.getServerWorld()!=world || !s.finale.authorize(pilot.getUuid(),item)){
            source.sendError(CampaignFinale.text("nominate"));
            return 0;
        }
        s.markDirty();
        pilot.sendMessage(s.finale.status(),false);
        source.sendFeedback(s.finale::status,true);
        return 1;
    }

    private static int choose(ServerCommandSource source,CampaignFinale.Route route) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if(!activeCampaign(source.getWorld())) {
            source.sendError(CampaignFinale.text("pilot"));
            return 0;
        }
        var p=source.getPlayerOrThrow();
        p.sendMessage(get(p.getServerWorld()).finale.choose(p,route),false);
        return 1;
    }

    public static void register(){
        SubspaceSync.register();
        CampaignFinale.register();
        ServerTickEvents.END_WORLD_TICK.register(SubspaceSystem::tick);
        CommandRegistrationCallback.EVENT.register((dispatcher,access,environment)->
            dispatcher.register(CommandManager.literal("ugsubspace")
                .executes(ctx->{
                    var source=ctx.getSource();
                    var s=get(source.getWorld());
                    source.sendFeedback(s::status,false);
                    if(s.campaign) {
                        source.sendFeedback(s.finale::status,false);
                        var incident=ArchonReactor.failure(source.getWorld());
                        if(incident==null)source.sendFeedback(()->Text.translatable("message.drmd.subspace.await_lunar"),false);
                        else source.sendFeedback(()->Text.translatable("message.drmd.subspace.lunar_trace",
                                incident.tick()/24000+1,incident.eventId().toString()),false);
                    }
                    return 1;
                })
                .then(CommandManager.literal("pilot").requires(src->src.hasPermissionLevel(2))
                    .then(CommandManager.argument("pilot",EntityArgumentType.player())
                        .executes(ctx->nominate(ctx.getSource(),EntityArgumentType.getPlayer(ctx,"pilot"),null))
                        .then(CommandManager.argument("item",IdentifierArgumentType.identifier())
                            .executes(ctx->nominate(ctx.getSource(),EntityArgumentType.getPlayer(ctx,"pilot"),
                                    IdentifierArgumentType.getIdentifier(ctx,"item"))))))
                .then(CommandManager.literal("choose")
                    .then(CommandManager.literal("direct").executes(ctx->choose(ctx.getSource(),CampaignFinale.Route.DIRECT)))
                    .then(CommandManager.literal("liberation").executes(ctx->choose(ctx.getSource(),CampaignFinale.Route.LIBERATION)))
                    .then(CommandManager.literal("return").executes(ctx->choose(ctx.getSource(),CampaignFinale.Route.RETURN))))
                .then(CommandManager.literal("campaign").requires(src->src.hasPermissionLevel(2))
                    .then(CommandManager.argument("enabled",com.mojang.brigadier.arguments.BoolArgumentType.bool())
                        .executes(ctx->{
                            var source=ctx.getSource();
                            var world=source.getWorld();
                            var s=get(world);
                            boolean enabled=com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx,"enabled");
                            if(!World.OVERWORLD.equals(world.getRegistryKey()) || s.unsupported!=null ||
                                    s.finale.finished() || s.stage!=Stage.EMPTY || enabled && !ContinuumAltitudeProfile.hasCubicMoon(world)){
                                source.sendError(Text.translatable("message.drmd.subspace.campaign_locked"));
                                return 0;
                            }
                            if(!enabled)s.finale.authorize(null,null);
                            s.campaign=enabled;
                            s.markDirty();
                            source.sendFeedback(()->Text.translatable("message.drmd.subspace.campaign_"+(enabled?"on":"off")),true);
                            return 1;
                        })))
                .then(CommandManager.literal("wireframe").requires(src->src.hasPermissionLevel(2))
                    .executes(ctx->{
                        var source=ctx.getSource();
                        var world=source.getWorld();
                        var s=get(world);
                        if(s.stage!=Stage.OPEN || s.variant>=0 || s.coating>=0 || !SubspaceScene.loaded(world,s.exit)){
                            source.sendError(Text.translatable("message.drmd.subspace.coating_blocked"));
                            return 0;
                        }
                        s.coating=0;
                        s.markDirty();
                        source.sendFeedback(s::status,true);
                        return 1;
                    }))
                .then(CommandManager.literal("repair").requires(src->src.hasPermissionLevel(2))
                    .executes(ctx->{
                        var source=ctx.getSource();
                        if(!repair(source.getWorld())){
                            source.sendError(Text.translatable("message.drmd.subspace.repair_blocked"));
                            return 0;
                        }
                        source.sendFeedback(()->Text.translatable("message.drmd.subspace.repaired"),true);
                        return 1;
                    }))
                .then(CommandManager.literal("expedition").requires(src->src.hasPermissionLevel(2))
                    .then(CommandManager.argument("entry",BlockPosArgumentType.blockPos())
                        .then(CommandManager.argument("exit",BlockPosArgumentType.blockPos()).executes(ctx->{
                            var source=ctx.getSource();
                            if(!start(source.getWorld(),BlockPosArgumentType.getBlockPos(ctx,"entry"),
                                    BlockPosArgumentType.getBlockPos(ctx,"exit"))){
                                source.sendError(Text.translatable("message.drmd.subspace.rejected"));
                                return 0;
                            }
                            source.sendFeedback(()->Text.translatable("message.drmd.subspace.started"),true);
                            return 1;
                        }))))));
    }

    public static boolean start(ServerWorld world,BlockPos entry,BlockPos exit){
        if(!world.getServer().isOnThread() || !World.OVERWORLD.equals(world.getRegistryKey()))return false;
        var s=get(world);
        if(s.unsupported!=null || s.stage!=Stage.EMPTY || s.finale.finished() || s.awaitLunar(world) || !SubspaceScene.separate(entry,exit)
                || !SubspaceGate.ready(world,entry,exit) || !SubspaceScene.loaded(world,exit))return false;
        s.entry=entry.toImmutable();
        s.exit=exit.toImmutable();
        s.cursor=0;
        s.variant=variant(world,s.exit);
        s.cubeWalls=true;
        s.shortcutInstalled=false;
        s.coating=s.plan().size();
        s.stage=Stage.INSPECT;
        s.markDirty();
        return true;
    }

    /** Operator service only. Never replay a build, refill the cache, or touch player progress. */
    public static boolean repair(ServerWorld world){
        if(!world.getServer().isOnThread() || !World.OVERWORLD.equals(world.getRegistryKey()))return false;
        var s=get(world);
        if(s.stage!=Stage.OPEN)return false;
        var access=WorldAccess.of(world);
        if(access.readIfLoaded(s.entry).isEmpty() || access.readIfLoaded(s.exit).isEmpty()
                || !repairable(world,s.energy(),ModBlocks.SUBSPACE_ENERGY)
                || !repairable(world,s.vault(),ModBlocks.SUBSPACE_VAULT))return false;
        // The native installer refuses either occupied anchor, including an orphan panel.
        if((broken(world,s.entry,s.exit) || broken(world,s.exit,s.entry))
                && !SubspaceGate.install(world,s.entry,s.exit))return false;
        return restore(world,s.energy(),ModBlocks.SUBSPACE_ENERGY)
                && restore(world,s.vault(),ModBlocks.SUBSPACE_VAULT);
    }

    private static boolean repairable(ServerWorld world,BlockPos pos,Block block){
        var state=WorldAccess.of(world).readIfLoaded(pos).orElse(null);
        return state!=null && (state.isOf(block)
                || state.isAir() && state.getFluidState().isEmpty() && !state.hasBlockEntity()
                && world.getWorldBorder().contains(pos) && world.getBlockEntity(pos)==null
                && BodySpatialIndex.otherEntities(world,null,new Box(pos),e->!e.isRemoved()).isEmpty());
    }

    private static boolean restore(ServerWorld world,BlockPos pos,Block block){
        // Recheck after every edit, including panel callbacks.
        if(!repairable(world,pos,block))return false;
        return world.getBlockState(pos).isOf(block)
                || world.setBlockState(pos,block.getDefaultState(),Block.NOTIFY_LISTENERS);
    }

    private void assemble(ServerWorld world){
        if(world.getTime()<retryAt)return;
        if(!SubspaceScene.loaded(world,exit)){retryAt=world.getTime()+20;return;}
        if(stage==Stage.INSPECT){
            cursor=SubspaceScene.inspect(world,exit,cursor);
            if(cursor<0){
                stage=Stage.EMPTY;
                entry=exit=null;
                cursor=0;
                notifyOperators(world,"occupied");
            }else if(cursor==SubspaceScene.VOLUME){
                cursor=0;
                stage=Stage.BUILD;
            }
        }else if(stage==Stage.BUILD){
            int next=SubspaceScene.place(world,exit,cursor,plan(),cubeWalls);
            if(next==cursor){retryAt=world.getTime()+20;return;}
            cursor=next;
            if(cursor==plan().size())stage=Stage.LINK;
        }else if(stage==Stage.LINK){
            if(!SubspaceGate.install(world,entry,exit)){retryAt=world.getTime()+20;return;}
            // The shortcut is optional. Never stall the primary route or touch an
            // occupied end if a player has entered its clearance volume meanwhile.
            if(variant>=0)shortcutInstalled=SubspaceGate.install(world,
                    anchor(exit,variant,false),anchor(exit,variant,true));
            stage=Stage.OPEN;
            notifyOperators(world,"opened");
        }
        markDirty();
    }

    private static void notifyOperators(ServerWorld world,String message){
        var text=Text.translatable("message.drmd.subspace."+message);
        world.getServer().sendMessage(text);
        for(var player:world.getPlayers())if(player.hasPermissionLevel(2))player.sendMessage(text,false);
    }

    private static void tick(ServerWorld world){
        if(!world.getRegistryKey().equals(World.OVERWORLD))return;
        var s=get(world);
        if(s.campaign && !s.finale.lost() && world.getTime()%20==0)s.climate(world);
        if(s.stage!=Stage.EMPTY && s.stage!=Stage.OPEN)s.assemble(world);
        if(s.stage==Stage.OPEN && s.variant<0 && s.coating>=0 && s.coating<s.plan().size() && world.getTime()>=s.retryAt){
            if(SubspaceScene.loaded(world,s.exit)){
                int next=SubspaceScene.resurface(world,s.exit,s.coating);
                if(next!=s.coating){
                    s.coating=next;
                    s.markDirty();
                    if(next==s.plan().size())notifyOperators(world,"coated");
                }else s.retryAt=world.getTime()+20;
            }else s.retryAt=world.getTime()+20;
        }
        if(s.stage==Stage.OPEN && world.getTime()%10==0)
            for(var player:world.getPlayers())s.sync(player);
    }

    private BlockPos energy(){return exit.add(ENERGY_X,ENERGY_Y,ENERGY_Z);}
    private BlockPos vault(){return exit.add(VAULT_X,VAULT_Y,VAULT_Z);}
    private BlockPos arena(){return exit.add(BOSS_X,BOSS_Y,BOSS_Z);}
    private int flags(ServerPlayerEntity p){return members.getOrDefault(p.getUuid(),0);}
    /** Only inspect loaded landmarks. A missing end disables the pair, never the whole expedition. */
    private boolean openPair(ServerWorld world) {
        var access=WorldAccess.of(world);
        return access.readIfLoaded(entry).isPresent() && access.readIfLoaded(exit).isPresent()
                && !broken(world,entry,exit) && !broken(world,exit,entry);
    }

    public static SubspaceSync.Chart chart(ServerPlayerEntity player) {
        var world=player.getServerWorld();
        var s=get(world);
        if (s.stage!=Stage.OPEN || (s.flags(player)&INSIDE)==0 || !s.contains(player)) return null;
        var cache=s.exit.add(CACHE_X,CACHE_Y,CACHE_Z);
        boolean present=WorldAccess.of(world).readIfLoaded(cache).isPresent()
                && (world.getBlockEntity(cache) instanceof SubspaceCache.Storage
                    || s.variant<0 && world.getBlockEntity(cache) instanceof net.minecraft.block.entity.BarrelBlockEntity);
        var pair=shortcut(world);
        return new SubspaceSync.Chart(s.entry,s.exit,present?cache:null,pair.isEmpty()?null:pair.getFirst(),
                pair.isEmpty()?null:pair.getLast(),s.openPair(world));
    }

    private void sync(ServerPlayerEntity player){
        boolean inside=stage==Stage.OPEN && (flags(player)&(INSIDE|ENTERED))==(INSIDE|ENTERED);
        var chart=chart(player);
        // Outside the room only the main link is needed to paint a view through its aperture.
        if (chart==null && stage==Stage.OPEN && player.squaredDistanceTo(Vec3d.ofCenter(entry))<=48*48
                && openPair(player.getServerWorld()))
            chart=new SubspaceSync.Chart(entry,exit,null,null,null,true);
        SubspaceSync.send(player,view(player),inside?exit:null,chart);
    }
    private void update(ServerPlayerEntity p,int next){
        members.put(p.getUuid(),next);
        markDirty();
        sync(p);
    }
    private static void hint(ServerPlayerEntity player,String message){
        player.sendMessage(Text.translatable("message.drmd.subspace."+message),false);
    }

    /** Restrict expedition aperture rules to the active route, in either direction. */
    public static boolean isOpenGate(ServerWorld world, BlockPos from, BlockPos to) {
        if (!World.OVERWORLD.equals(world.getRegistryKey())) return false;
        var s = get(world);
        if(s.stage!=Stage.OPEN)return false;
        if(from.equals(s.entry) && to.equals(s.exit) || from.equals(s.exit) && to.equals(s.entry))return true;
        if(!s.shortcutInstalled)return false;
        var a=anchor(s.exit,s.variant,false);
        var b=anchor(s.exit,s.variant,true);
        return from.equals(a) && to.equals(b) || from.equals(b) && to.equals(a);
    }

    /** Only called after PortalTransfer has committed all members of the crossing. */
    public static void crossed(ServerPlayerEntity player,BlockPos source,BlockPos destination){
        if(player.isSpectator() || !player.isAlive())return;
        var world=player.getServerWorld();
        var s=get(world);
        if(s.stage!=Stage.OPEN)return;
        int flags=s.flags(player);
        if(source.equals(s.entry) && destination.equals(s.exit)){
            if(flags==0 && s.members.size()>=32768)return;
            s.update(player,flags|ENTERED|INSIDE);
            hint(player,"enter");
        }else if(source.equals(s.exit) && destination.equals(s.entry) && (flags&INSIDE)!=0){
            s.update(player,(flags&~INSIDE)|((flags&CLAIMED)!=0?RETURNED:0));
            hint(player,(flags&CLAIMED)!=0?"complete":"leave");
        }
    }

    /** An unfinished itinerary alone is insufficient: a respawn or another portal can move the pilot out. */
    public static boolean freeFlightInside(ServerPlayerEntity player){
        var world=player.getServerWorld();
        if(!World.OVERWORLD.equals(world.getRegistryKey()) || !DescentPlayerData.get(player).isEnabled()
                || !player.isAlive() || player.isSpectator() || player.isSleeping() || player.isFallFlying()
                || player.hasVehicle() || player.hasPassengers() || player.getAbilities().flying
                || com.terminaldetector.drmd.world.contraption.boarding.BoardingPose.active(player)
                || com.terminaldetector.drmd.world.gravity.FootGravitySystem.isActive(player))return false;
        var s=get(world);
        return s.stage==Stage.OPEN && (s.flags(player)&INSIDE)!=0
                && SubspaceScene.bounds(s.exit).contains(player.getPos());
    }

    private static boolean broken(ServerWorld world,BlockPos at,BlockPos far){
        if(WorldAccess.of(world).readIfLoaded(at).isEmpty())return false;
        return !(world.getBlockEntity(at) instanceof PortalPanelBlockEntity panel)
                || !panel.isLinked() || !far.equals(panel.getLinkPartnerPos());
    }

    public static SubspaceSync.View view(ServerPlayerEntity player){
        var world=player.getServerWorld();
        var s=get(world);
        if(s.stage!=Stage.OPEN)return SubspaceSync.NONE;
        int flags=s.flags(player);
        boolean entered=(flags&ENTERED)!=0, inside=(flags&INSIDE)!=0, energy=(flags&ENERGY)!=0;
        boolean won=entered&&s.defeated, claimed=(flags&CLAIMED)!=0, returned=(flags&RETURNED)!=0;
        int goal=!inside ? (returned?6:1) : !energy?2 : !won?3 : !claimed?4:5;
        BlockPos target=switch(goal){
            case 2 -> s.energy();
            case 3 -> world.getEntity(s.boss) instanceof SubspaceFormEntity form ? form.getBlockPos() : s.arena();
            case 4 -> s.vault();
            case 5 -> s.exit;
            default -> s.entry;
        };
        if(goal==1 && broken(world,s.entry,s.exit) || goal==5 && broken(world,s.exit,s.entry)
                || goal==2 && WorldAccess.of(world).readIfLoaded(target).filter(b->!b.isOf(ModBlocks.SUBSPACE_ENERGY)).isPresent()
                || goal==4 && WorldAccess.of(world).readIfLoaded(target).filter(b->!b.isOf(ModBlocks.SUBSPACE_VAULT)).isPresent())goal=7;
        return new SubspaceSync.View(true,entered,energy,won,claimed,returned,target,goal);
    }

    private static SubspaceFormEntity spawn(ServerWorld world,BlockPos home,boolean boss){
        if(world.getDifficulty()==Difficulty.PEACEFUL || WorldAccess.of(world).readIfLoaded(home).isEmpty())return null;
        var form=ModEntities.SUBSPACE_FORM.create(world);
        if(form==null)return null;
        form.setPosition(Vec3d.ofBottomCenter(home));
        form.configure(home,boss);
        if(!world.isSpaceEmpty(form,form.getBoundingBox()) || !world.spawnEntity(form))return null;
        return form;
    }

    public static void use(ServerPlayerEntity player,BlockPos pos){
        var world=player.getServerWorld();
        var s=get(world);
        if(s.stage!=Stage.OPEN || !player.isAlive() || player.isSpectator()
                ||!player.canInteractWithBlockAt(pos,0))return;
        int flags=s.flags(player);
        if((flags&INSIDE)==0){hint(player,"gate");return;}
        var state=WorldAccess.of(world).readIfLoaded(pos).orElse(null);
        if(state==null)return;
        if(pos.equals(s.energy()) && state.isOf(ModBlocks.SUBSPACE_ENERGY)){
            if(s.boss==null){
                var form=spawn(world,s.arena(),true);
                if(form==null){hint(player,"blocked");return;}
                s.boss=form.getUuid();
                s.markDirty();
                if(!s.guardsDeployed){
                    s.guardsDeployed=true;
                    spawn(world,s.exit.add(7,-5,21),false);
                    spawn(world,s.exit.add(-7,6,22),false);
                }
            }
            var data=DescentPlayerData.get(player);
            data.setEnergy(data.getEnergyMax());
            ModNetworking.syncPlayer(player,data);
            s.update(player,flags|ENERGY);
            hint(player,"charged");
        }else if(pos.equals(s.vault()) && state.isOf(ModBlocks.SUBSPACE_VAULT)){
            if((flags&CLAIMED)!=0){hint(player,"already");return;}
            if(!s.defeated || (flags&ENERGY)==0){hint(player,"locked");return;}
            var inv=player.getInventory();
            int slot=inv.getEmptySlot();
            if(slot<0){hint(player,"full");return;}
            inv.setStack(slot,new ItemStack(ModItems.SECOND_ARTIFACT));
            s.update(player,flags|CLAIMED);
            hint(player,"claimed");
        }
    }

    public static void bossDied(ServerWorld world,SubspaceFormEntity form,boolean victory){
        var s=get(world);
        if(s.stage!=Stage.OPEN || s.defeated || !form.boss() || !form.isDead()
                || form.getWorld()!=world || !form.getUuid().equals(s.boss))return;
        if(victory){
            s.defeated=true;
            s.victoryTime=world.getTime();
        }else{
            // Only a confirmed non-rewarding death can re-arm the encounter. An unloaded UUID is valid.
            s.boss=null;
            s.members.replaceAll((id,flags)->flags&~ENERGY);
        }
        s.markDirty();
        for(var player:world.getPlayers())if((s.flags(player)&INSIDE)!=0){
            hint(player,victory?"victory":"retry");
            s.sync(player);
        }
    }
}
