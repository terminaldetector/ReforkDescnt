package com.terminaldetector.drmd.world.threat;

import com.mojang.authlib.GameProfile;
import com.terminaldetector.drmd.DescentPlayerData;
import com.terminaldetector.drmd.entity.*;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.datafixer.Schemas;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.*;
import net.minecraft.util.math.*;
import net.minecraft.world.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import static com.terminaldetector.drmd.world.threat.ThreatProgress.*;

/** Real server events, real Survival connection, natural target acquisition and disk persistence.
 * No setTarget, manual entity ticks, production clock jumps or global forced-chunk flags. */
@GameTestPrefix("drmd.survivalthreatgametests")
public final class SurvivalThreatGameTests {
    private static Point point(Vec3d p){return new Point(p.x,p.y,p.z);}
    private static ThreatProgress ready(Vec3d at){return new ThreatProgress(new Snapshot(Phase.QUIET,GRACE_TICKS,0,0,0,-1,-1,false,0,point(at),point(at)));}
    private static ThreatProgress warning(Vec3d at,long now,long until){return new ThreatProgress(new Snapshot(Phase.WARNING,GRACE_TICKS,now,until,0,now,-1,false,0,point(at),point(at)));}
    private static ThreatProgress searching(Vec3d at,long now){return new ThreatProgress(new Snapshot(Phase.SEARCHING,GRACE_TICKS,now,now+SEARCH_TICKS,now+SEARCH_TICKS+HUNT_TICKS,now,-1,false,0,point(at),point(at)));}

    /** Vanilla TestServer disables mob spawning by default. Temporarily exercise the
     * real Survival rule and restore it after the last test-owned fixture leaves. */
    private static final class Rules implements AutoCloseable {
        private static final Map<ServerWorld,Rules> ACTIVE=new IdentityHashMap<>();
        final ServerWorld world;final boolean original;int users;
        private Rules(ServerWorld w){world=w;original=w.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);}
        static Rules acquire(ServerWorld w){var r=ACTIVE.computeIfAbsent(w,Rules::new);r.users++;w.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true,w.getServer());return r;}
        public void close(){if(--users==0){ACTIVE.remove(world);world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(original,world.getServer());}}
    }

    /** Exactly Vanilla's TestContext connection recipe, using a normal player instead of
     * its permanently-creative anonymous subclass. Existing enemy predicates remain unmodified. */
    private static final class Player implements AutoCloseable {
        final ServerPlayerEntity entity;final EmbeddedChannel channel;final ClientConnection connection;boolean closed;
        Player(TestContext c,Vec3d at){
            var w=c.getWorld();var client=ConnectedClientData.createDefault(new GameProfile(UUID.randomUUID(),"threat-fixture"),false);
            entity=new ServerPlayerEntity(w.getServer(),w,client.gameProfile(),client.syncedOptions());
            connection=new ClientConnection(NetworkSide.SERVERBOUND);channel=new EmbeddedChannel(connection);
            w.getServer().getPlayerManager().onPlayerConnect(connection,entity,client);
            try{
                entity.changeGameMode(GameMode.SURVIVAL);entity.getAbilities().flying=false;entity.setNoGravity(true);
                entity.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE,2_000,4,false,false));
                DescentPlayerData.get(entity).setEnabled(false);entity.setPosition(at);entity.setVelocity(Vec3d.ZERO);
                c.assertTrue(!entity.isCreative()&&!entity.isSpectator()&&entity.interactionManager.getGameMode()==GameMode.SURVIVAL,"ordinary server player really is Survival for the existing natural drone AI");
                c.assertTrue(w.getDifficulty()!=Difficulty.PEACEFUL&&w.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING),"fixture requires normal enabled Survival encounters");
            }catch(Throwable failure){close();throw failure;}
        }
        void ordinaryNetworkTicks(TestContext c){
            var at=entity.getPos();float yaw=entity.getYaw(),pitch=entity.getPitch();var acknowledged=new HashSet<Integer>();
            Runnable acknowledge=()->{channel.runPendingTasks();channel.flushOutbound();for(var packet:List.copyOf(channel.outboundMessages()))
                if(packet instanceof net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket teleport&&acknowledged.add(teleport.getTeleportId()))channel.writeInbound(new net.minecraft.network.packet.c2s.play.TeleportConfirmC2SPacket(teleport.getTeleportId()));};
            acknowledge.run();entity.teleport(entity.getServerWorld(),at.x,at.y,at.z,Set.of(),yaw,pitch);acknowledge.run();
            try{c.assertTrue(!acknowledged.isEmpty()&&!com.terminaldetector.drmd.NativePlayerProbe.teleportPending(entity.networkHandler),"actual native teleport acknowledgements clear initial/reposition pending state before normal cooldown ticks");
            }catch(ReflectiveOperationException failure){throw new IllegalStateException(failure);}
            c.assertTrue(!entity.getServer().getNetworkIo().getConnections().contains(connection),"one actual connection schedule");entity.getServer().getNetworkIo().getConnections().add(connection);
        }
        public void close(){if(closed)return;closed=true;entity.getServer().getNetworkIo().getConnections().remove(connection);entity.getServer().getPlayerManager().remove(entity);entity.discard();channel.finishAndReleaseAll();}
    }
    private static final class Lease implements AutoCloseable {
        private static final ChunkTicketType<UUID> TYPE=ChunkTicketType.create("drmd_threat_fixture",Comparator.<UUID>naturalOrder());
        final ServerWorld world;final UUID id=UUID.randomUUID();final Set<ChunkPos> columns=new LinkedHashSet<>();
        Lease(ServerWorld world,BlockPos centre){
            this.world=world;world.resetIdleTimeout();
            for(int x=-4;x<=4;x++)for(int z=-4;z<=4;z++){var p=new ChunkPos((centre.getX()>>4)+x,(centre.getZ()>>4)+z);columns.add(p);world.getChunkManager().addTicket(TYPE,p,2,id);}
            // Entity-ticking tickets need a FULL neighbor region. This is test setup only.
            for(int x=-6;x<=6;x++)for(int z=-6;z<=6;z++)world.getChunk((centre.getX()>>4)+x,(centre.getZ()>>4)+z);
        }
        boolean ready(){for(var p:columns)if(!world.shouldTickEntity(p.getStartPos()))return false;return true;}
        public void close(){for(var p:columns)world.getChunkManager().removeTicket(TYPE,p,2,id);}
    }
    private static final class Fixture implements AutoCloseable {
        final TestContext c;final ServerWorld w;final Vec3d at;final Player player;final Lease lease;final Rules rules;
        final List<Entity> owned=new ArrayList<>();final Map<BlockPos,BlockState> blocks=new HashMap<>();boolean closed;
        Fixture(TestContext c,Vec3d at,Lease lease){this.c=c;w=c.getWorld();this.at=at;this.lease=lease;rules=Rules.acquire(w);try{player=new Player(c,at);}catch(Throwable failure){rules.close();if(lease!=null)lease.close();throw failure;}}
        SurvivalThreatState state(){return SurvivalThreatState.get(w);}
        List<DroneEntity> patrol(){var out=new ArrayList<DroneEntity>();for(var actor:state().actors())if(actor.getValue().owner().equals(player.entity.getUuid())){var entity=w.getEntity(actor.getKey());if(entity instanceof DroneEntity drone)out.add(drone);}return out;}
        DroneEntity victim(){var d=ModEntities.ORB.create(w);d.setPosition(at.add(3,0,0));d.setAiDisabled(true);c.assertTrue(w.spawnEntity(d),"real canonical victim spawned");owned.add(d);return d;}
        void kill(DroneEntity d,net.minecraft.entity.damage.DamageSource source){
            var box=d.getBoundingBox().expand(5);var before=new HashSet<UUID>();for(var e:w.getOtherEntities(null,box))before.add(e.getUuid());
            c.assertTrue(d.damage(source,1_000_000)&&!d.isAlive(),"real lethal damage reaches the registered AFTER_DEATH callback");
            for(var e:w.getOtherEntities(null,box))if(!before.contains(e.getUuid()))owned.add(e);
        }
        void seal(Vec3d centre){var root=BlockPos.ofFloored(centre);for(int x=-2;x<=2;x++)for(int y=-1;y<=3;y++)for(int z=-2;z<=2;z++)if(Math.abs(x)==2||Math.abs(z)==2||y==-1||y==3){var p=root.add(x,y,z);blocks.put(p,w.getBlockState(p));w.setBlockState(p,Blocks.BEDROCK.getDefaultState(),3);}}
        public void close(){
            if(closed)return;closed=true;
            for(var actor:state().actors())if(actor.getValue().owner().equals(player.entity.getUuid())){var e=w.getEntity(actor.getKey());if(e!=null)e.discard();state().removeActor(actor.getKey());}
            for(var e:owned)e.discard();for(var e:blocks.entrySet())w.setBlockState(e.getKey(),e.getValue(),3);
            try{player.close();}finally{rules.close();if(lease!=null)lease.close();}
        }
    }
    private void admitted(TestContext c,Consumer<Fixture> start){admitted(c,false,start);}
    private void admitted(TestContext c,boolean afterDecision,Consumer<Fixture> start){
        var pos=c.getAbsolutePos(new BlockPos(8,220,8));var lease=new Lease(c.getWorld(),pos);int[] wait={0};boolean[] started={false};
        // One repeating task registered before iteration; never add a repeating task from it.
        c.runAtEveryTick(()->{if(started[0])return;if(!lease.ready()){if(++wait[0]<80)return;started[0]=true;lease.close();c.assertTrue(false,"threat fixture requires actual entity-ticking columns");return;}
            // Start just after a director pass so that the deferred death is
            // observable before a regular pass can create/advance the ledger.
            if(afterDecision && c.getWorld().getServer().getTicks()%SurvivalThreatDirector.INTERVAL!=1)return;
            started[0]=true;var f=new Fixture(c,Vec3d.ofCenter(pos),lease);try{start.accept(f);}catch(Throwable failure){f.close();throw failure;}});
    }
    private static void budgets(TestContext c){var s=SurvivalThreatDirector.stats(c.getWorld());c.assertTrue(s.players()<=SurvivalThreatDirector.PLAYER_CHECKS&&s.candidates()<=SurvivalThreatDirector.CANDIDATE_CHECKS&&s.sight()<=SurvivalThreatDirector.SIGHT_CHECKS&&s.spawned()<=SurvivalThreatDirector.SPAWNS&&s.roster()<=2*SurvivalThreatState.MAX_ACTORS,"one world pass obeys bounded player/roster/candidate/sight/spawn work: "+s);}

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="threat-confirmed-signal",tickLimit=100)
    public void onlyAnActualSurvivalMachineKillCreatesAnAttributedDeduplicatedAlarm(TestContext c){
        // Forge dispatches non-cancelled deaths and joins at the next level
        // boundary. Keep each mode/rule in force until its callback has run.
        class Signal {
            Fixture fixture;
            DroneEntity actual,orphan;
            Point at;
            int stage;
            long lastTick=Long.MIN_VALUE;

            void tick(){
                var f=fixture;
                if(f==null||lastTick==f.w.getTime())return;
                lastTick=f.w.getTime();
                try {
                    var state=f.state();var p=f.player.entity;
                    switch(stage++){
                        case 0 -> {
                            c.assertTrue(f.w.getEntity(p.getUuid())==p&&f.w.shouldTickEntity(p.getBlockPos()),
                                "actual current Survival principal is admitted in the real entity-ticking fixture before death callbacks");
                            var live=f.victim();
                            c.assertTrue(!SurvivalThreatDirector.confirmedKill(f.w,p,live)&&state.progress(p.getUuid()).isEmpty(),"live damage or an arbitrary nearest player cannot fabricate a kill");
                            p.changeGameMode(GameMode.CREATIVE);
                            f.kill(live,p.getDamageSources().playerAttack(p));
                        }
                        case 1 -> {
                            c.assertTrue(state.progress(p.getUuid()).isEmpty(),"real creative kill is ignored");
                            p.changeGameMode(GameMode.SURVIVAL);
                            f.kill(f.victim(),f.w.getDamageSources().generic());
                        }
                        case 2 -> {
                            c.assertTrue(state.progress(p.getUuid()).isEmpty(),"environmental death is not attributed to a nearby player");
                            f.w.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false,f.w.getServer());
                            f.kill(f.victim(),p.getDamageSources().playerAttack(p));
                        }
                        case 3 -> {
                            c.assertTrue(state.progress(p.getUuid()).isEmpty(),"the actual disabled Survival spawn rule prevents threat creation");
                            f.w.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true,f.w.getServer());
                            actual=f.victim();at=point(actual.getPos());
                            c.assertTrue(f.w.getEntity(actual.getUuid())==actual&&f.w.shouldTickEntity(actual.getBlockPos()),
                                "positive signal requires the actual tracked/ticking victim, not merely an accepted pending spawn");
                            f.kill(actual,p.getDamageSources().playerAttack(p));
                        }
                        case 4 -> {
                            var alarm=state.progress(p.getUuid()).orElseThrow();
                            c.assertTrue(alarm.pending()&&alarm.phase()==Phase.QUIET&&alarm.origin().equals(at),"registered real death records the actual alarm location while preserving novice grace");
                            c.assertTrue(!SurvivalThreatDirector.confirmedKill(f.w,p,actual)&&state.progress(p.getUuid()).orElseThrow().equals(alarm),"repeated callback cannot reset the persisted alarm");
                            var alias=ModEntities.ORB.create(f.w);alias.setUuid(actual.getUuid());alias.setHealth(0);
                            c.assertTrue(!SurvivalThreatDirector.confirmedKill(f.w,p,alias),"a dead UUID alias is not the world's actual confirmed victim");budgets(c);
                            orphan=ModEntities.ORB.create(f.w);orphan.setPosition(f.at.add(7,0,0));orphan.addCommandTag("drmd.threat");
                            orphan.addCommandTag("drmd.threat.faction="+SurvivalThreatState.FACTION);
                            orphan.addCommandTag("drmd.threat.owner="+p.getUuid());
                            orphan.addCommandTag("drmd.threat.until="+(f.w.getTime()+1_000));
                            f.owned.add(orphan);
                            c.assertTrue(f.w.spawnEntity(orphan),"orphan actually enters the Forge admission queue");
                        }
                        case 5 -> {
                            c.assertTrue(orphan.isRemoved()&&state.rosterSize(p.getUuid())==0,"unloaded actors absent from the persisted roster are retired on actual entity admission, never revived outside its cap");
                            fixture=null;f.close();c.complete();
                        }
                    }
                }catch(Throwable failure){fixture=null;f.close();throw failure;}
            }
        }
        var signal=new Signal();
        c.runAtEveryTick(signal::tick);
        admitted(c,true,f->{signal.fixture=f;signal.tick();});
    }
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="threat-persisted-ledger",tickLimit=100)
    public void actualPersistentStateFilesRestoreCooldownRosterAndVictimDeduplication(TestContext c) throws Exception {
        var state=new SurvivalThreatState();var owner=UUID.randomUUID();var second=UUID.randomUUID();var victim=UUID.randomUUID();var at=new Vec3d(20,220,20);long now=c.getWorld().getTime();
        state.restorePlayer(owner,searching(at,now));var a=UUID.randomUUID();var b=UUID.randomUUID();c.assertTrue(state.addActor(owner,a,now+4_800)&&state.addActor(owner,b,now+4_800),"two initial roster slots");state.cancel(owner,now);
        c.assertTrue(state.alarm(second,victim,point(at),now),"separate confirmed alarm before persistence");var expected=state.progress(owner).orElseThrow();
        var directory=Files.createTempDirectory("drmd-threat-save-");
        try{
            var lookup=c.getWorld().getRegistryManager();var manager=new PersistentStateManager(directory.toFile(),Schemas.getFixer(),lookup);manager.set(SurvivalThreatState.ID,state);manager.save();
            c.assertTrue(Files.size(directory.resolve(SurvivalThreatState.ID+".dat"))>0,"real Minecraft PersistentState writer produced a compressed save");
            var reopened=new PersistentStateManager(directory.toFile(),Schemas.getFixer(),lookup);var restored=reopened.getOrCreate(new PersistentState.Type<>(SurvivalThreatState::new,SurvivalThreatState::fromNbt,null),SurvivalThreatState.ID);
            c.assertTrue(restored!=state&&restored.progress(owner).orElseThrow().equals(expected),"new manager reads exactly the remaining cooldown and lifetime allowance from disk");
            c.assertTrue(restored.rosterSize(owner)==2&&restored.actor(a).expires()==now+200&&restored.actor(b).expires()==now+200,"unloaded roster identities and shortened retirement deadline survive");
            c.assertTrue(!restored.alarm(second,victim,point(at),now+1)&&!restored.canDeploy(owner),"reload cannot duplicate a confirmed signal or mint a new cooldown wave");
            var malformed=state.writeNbt(new NbtCompound(),lookup);malformed.getCompound("players").put("bad-uuid",new NbtCompound());
            c.assertTrue(SurvivalThreatState.fromNbt(malformed,lookup).progress(owner).orElseThrow().equals(expected),"one corrupt participant cannot erase a valid saved encounter");
        }finally{Files.deleteIfExists(directory.resolve(SurvivalThreatState.ID+".dat"));Files.deleteIfExists(directory);}
        c.complete();
    }
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="threat-warning",tickLimit=160)
    public void noDroneAppearsBeforeThePersistedWarningDeadline(TestContext c){admitted(c,f->{
        long until=f.w.getTime()+30;f.state().restorePlayer(f.player.entity.getUuid(),warning(f.at,f.w.getTime(),until));
        c.waitAndRun(20,()->{try{c.assertTrue(f.state().rosterSize(f.player.entity.getUuid())==0&&f.state().progress(f.player.entity.getUuid()).orElseThrow().phase()==Phase.WARNING,"actual world ticks before warning deadline cannot create an invisible early wave");budgets(c);}finally{f.close();}c.complete();});
    });}
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="threat-natural-search",tickLimit=440)
    public void realReconAcquiresNaturallyLosesSightAndStopsAfterItsPairIsDefeated(TestContext c){
        Fixture[] live={null};boolean[] covered={false};long[] seenAt={0};Point[] known={null};
        c.runAtEveryTick(()->{var f=live[0];if(f==null||covered[0])return;budgets(c);var snapshot=f.state().progress(f.player.entity.getUuid()).orElseThrow();
            if(snapshot.phase()!=Phase.HUNTING||f.patrol().size()!=2)return;covered[0]=true;
            try{
                c.assertTrue(f.patrol().stream().anyMatch(d->d.getTarget()==f.player.entity),"existing selectors, not scripted target injection, acquired the ordinary Survival player");
                c.assertTrue(f.patrol().stream().allMatch(d->d instanceof FlightEnemyEntity typed&&typed.kind()==FlightEnemyKind.ORB),"recon uses the actual ORB identity rather than a role alias or village artillery");
                known[0]=snapshot.known();seenAt[0]=f.w.getTime();var hiding=f.player.entity.getPos().add(6,0,0);f.seal(hiding);f.player.entity.setPosition(hiding);f.player.entity.setVelocity(Vec3d.ZERO);
            }catch(Throwable failure){f.close();live[0]=null;throw failure;}
            c.waitAndRun(LOST_SIGHT_TICKS+15,()->{try{
                var hidden=f.state().progress(f.player.entity.getUuid()).orElseThrow();c.assertTrue(hidden.phase()==Phase.SEARCHING&&hidden.known().equals(known[0])&&hidden.lastSeen()<=seenAt[0],"solid world cover causes search at the last real sighting, never omniscient hidden tracking: "+hidden);
                c.assertTrue(hidden.spawned()==2&&f.state().rosterSize(f.player.entity.getUuid())==2,"no replacement swarm is silently added during the encounter");
                for(var d:f.patrol())f.kill(d,f.player.entity.getDamageSources().playerAttack(f.player.entity));
                c.waitAndRun(10,()->{try{var done=f.state().progress(f.player.entity.getUuid()).orElseThrow();c.assertTrue(done.phase()==Phase.COOLDOWN&&f.state().rosterSize(f.player.entity.getUuid())==0&&!done.pending(),"destroying the real recon pair starts cooldown without recursively provoking another pair");budgets(c);}finally{f.close();live[0]=null;}c.complete();});
            }catch(Throwable failure){f.close();live[0]=null;throw failure;}});
        });
        admitted(c,f->{live[0]=f;f.state().restorePlayer(f.player.entity.getUuid(),warning(f.at,f.w.getTime(),f.w.getTime()+5));
            c.waitAndRun(120,()->{if(!covered[0]){try{c.assertTrue(false,"bounded loaded recon must naturally find the real Survival target: "+f.state().progress(f.player.entity.getUuid())+" actors="+f.patrol().size()+" stats="+SurvivalThreatDirector.stats(f.w));}finally{f.close();live[0]=null;}}});
        });
    }
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="threat-unavailable",tickLimit=100)
    public void unavailableAlarmVolumesCannotCreateActorsOrGenerateChunks(TestContext c){
        var f=new Fixture(c,Vec3d.ofCenter(c.getAbsolutePos(new BlockPos(8,220,8))),null);var p=f.player.entity;
        // The owner is actually nearby, but every prospective recon origin is beyond world height.
        var edge=new Vec3d(p.getX(),f.w.getTopY()+80,p.getZ());p.setPosition(edge);f.state().restorePlayer(p.getUuid(),searching(edge,f.w.getTime()));
        c.waitAndRun(20,()->{try{
            c.assertTrue(f.state().rosterSize(p.getUuid())==0,"unknown/out-of-height candidates fail closed");var stats=SurvivalThreatDirector.stats(f.w);c.assertTrue(stats.candidates()>0&&stats.candidates()<=8&&stats.spawned()==0,"bounded real director ran and rejected candidates: "+stats);
            // Compare one synchronous director call; normal player streaming may legitimately
            // load chunks between world ticks and must not be mistaken for director generation.
            int loadedBefore=f.w.getChunkManager().getLoadedChunkCount();SurvivalThreatDirector.tick(f.w);
            c.assertTrue(f.w.getChunkManager().getLoadedChunkCount()==loadedBefore,"rejected recon candidates cannot request extra chunks");budgets(c);
        }finally{f.close();}c.complete();});
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="threat-siege-real-cover",tickLimit=900)
    public void aNaturallyObservedExistingPairEntersFiniteSiegeAndRealCoverReturnsItToSearch(TestContext c){pressure(c,false);}
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="threat-siege-real-escape",tickLimit=1_000)
    public void escapingAnActualSiegeStopsNewFireAndTheSamePairPhysicallyRetreatsBeforeRetirement(TestContext c){pressure(c,true);}
    private void pressure(TestContext c,boolean escape){
        Fixture[] live={null};boolean[] done={false},pressing={false},retiring={false},movedAway={false};
        long[] huntAt={-1},decisionAt={-1},retreatAt={-1};Point[] known={null};int[] ticks={0};
        var actors=new LinkedHashSet<UUID>();var alreadyFlying=new HashSet<UUID>();var beforeRetreat=new HashMap<UUID,Vec3d>();
        // This sole assertion driver is registered before admission; never register work from its callbacks.
        c.runAtEveryTick(()->{
            var f=live[0];if(done[0]||f==null)return;
            try{
                f.w.resetIdleTimeout();ticks[0]++;budgets(c);long now=f.w.getTime();
                var progress=f.state().progress(f.player.entity.getUuid()).orElseThrow();var patrol=f.patrol();
                if(!pressing[0]){
                    c.assertTrue(ticks[0]<620,"normal own-LOS pair enters pressure after its full hunt dwell: "+progress);
                    if(progress.phase()==Phase.HUNTING&&huntAt[0]<0)huntAt[0]=progress.since();
                    if(progress.phase()!=Phase.SIEGE)return;
                    c.assertTrue(huntAt[0]>=0&&progress.since()-huntAt[0]>=WARNING_TICKS&&progress.lastSeen()>=now-SurvivalThreatDirector.INTERVAL,
                        "actual fresh own observation after400ordinary hunt ticks, no timer/target injection: "+progress);
                    c.assertTrue(patrol.size()==2&&progress.spawned()==2&&patrol.stream().allMatch(d->d instanceof OrbEntity&&d.getRole()==com.terminaldetector.drmd.ai.AiRole.ASSAULT
                        &&d.getCommandTags().contains("drmd.threat.faction="+SurvivalThreatState.FACTION)),"same two original attributed ORBs, no replacement rocket role or larger wave");
                    c.assertTrue(patrol.stream().anyMatch(d->d.getTarget()==f.player.entity&&d.canSee(f.player.entity)),"normal actor target selectors actually saw the eligible Survival player");
                    var copy=SurvivalThreatState.fromNbt(f.state().writeNbt(new NbtCompound(),f.w.getRegistryManager()),f.w.getRegistryManager());
                    c.assertTrue(copy.progress(f.player.entity.getUuid()).orElseThrow().equals(progress)&&copy.rosterSize(f.player.entity.getUuid())==2,
                        "actual runtime SIEGE and finite roster survive the normal saved-state codec");
                    c.assertTrue(patrol.stream().allMatch(d->!d.isPersistent()&&SurvivalThreatDirector.leasesDespawn(d)&&d.cannotDespawn()),"real dynamic finite lease must survive Vanilla128m distance despawn without a saved persistent bit");
                    for(var d:patrol)actors.add(d.getUuid());known[0]=progress.known();decisionAt[0]=now;pressing[0]=true;
                    System.out.println("THREAT_PRESSURE_DECISION escape="+escape+" player="+f.player.entity.getPos()+" world="+now+" actors="+pressureActors(f,patrol));
                    if(escape){
                        // One deliberate player escape, in the same ticketed columns and inside real world height.
                        var at=f.player.entity.getPos();double dy=at.y-f.w.getBottomY()>162?-161:161;
                        var destination=at.add(0,dy,0);
                        c.assertTrue(destination.y>=f.w.getBottomY()&&destination.y+f.player.entity.getHeight()<f.w.getTopY(),"real escape stays in world bounds");
                        f.player.entity.setPosition(destination);f.player.entity.setVelocity(Vec3d.ZERO);
                    }else{
                        shelterOutsidePatrol(f,patrol);
                    }
                    return;
                }
                c.assertTrue(progress.spawned()==2,"pressure cannot reset the lifetime pair allowance");
                if(!escape){
                    if(now-decisionAt[0]<LOST_SIGHT_TICKS+SurvivalThreatDirector.INTERVAL+5)return;
                    c.assertTrue(progress.phase()==Phase.SEARCHING&&progress.known().equals(known[0])&&progress.lastSeen()<=decisionAt[0],
                        "real opaque cover breaks siege and preserves only the last genuinely seen position: "+progress);
                    c.assertTrue(patrol.size()==2&&patrol.stream().allMatch(d->actors.contains(d.getUuid())),"same living pair, no refill during hidden search");
                    done[0]=true;f.close();c.complete();return;
                }
                if(!retiring[0]){
                    c.assertTrue(now-decisionAt[0]<=SurvivalThreatDirector.INTERVAL+5,"escaping the alarm area promptly ends pressure");
                    if(progress.phase()!=Phase.COOLDOWN)return;
                    retiring[0]=true;retreatAt[0]=now;
                    System.out.println("THREAT_PRESSURE_RETREAT player="+f.player.entity.getPos()+" world="+now+" actors="+pressureActors(f,patrol));
                    for(var d:patrol){
                        beforeRetreat.put(d.getUuid(),d.getPos());var actor=f.state().actor(d.getUuid());
                        c.assertTrue(actor!=null&&actor.expires()<=now+LOST_SIGHT_TICKS&&SurvivalThreatDirector.retreatFrom(d)!=null,
                            "saved finite retirement and real owned AI retreat authority");
                        c.assertTrue(!d.isPersistent()&&SurvivalThreatDirector.leasesDespawn(d)&&d.cannotDespawn(),"bounded cooldown retreat keeps its actual dynamic lease without mutating saved persistence");
                        float energy=d.getModEnergy();c.assertTrue(!d.tryFireAt(f.player.entity)&&d.getModEnergy()==energy,"retiring patrol refuses a fresh actual weapon action without energy debit");
                    }
                    for(var entity:f.w.iterateEntities())if(entity instanceof ProjectileEntity shot&&actors.contains(shot.getOwnerUuid()))alreadyFlying.add(shot.getUuid());
                }
                for(var entity:f.w.iterateEntities())if(entity instanceof ProjectileEntity shot&&actors.contains(shot.getOwnerUuid()))
                    c.assertTrue(alreadyFlying.contains(shot.getUuid()),"existing rounds keep normal flight; no new patrol projectile is emitted after cooldown");
                var remembered=new Vec3d(known[0].x(),known[0].y(),known[0].z());
                for(var d:patrol){var before=beforeRetreat.get(d.getUuid());
                    if(before!=null&&d.getPos().squaredDistanceTo(remembered)>before.squaredDistanceTo(remembered)+.05&&d.getVelocity().lengthSquared()>1e-8)movedAway[0]=true;
                }
                if(now-retreatAt[0]>=25){
                    if(!movedAway[0])System.out.println("THREAT_PRESSURE_NO_MOVEMENT before="+beforeRetreat+" known="+known[0]+" world="+now+" actors="+pressureActors(f,patrol));
                    c.assertTrue(movedAway[0],"normal flight AI physically retreats from last observation, no follow teleport or velocity injection");
                }
                if(now-retreatAt[0]<LOST_SIGHT_TICKS+SurvivalThreatDirector.INTERVAL+10)return;
                c.assertTrue(progress.phase()==Phase.COOLDOWN&&f.state().rosterSize(f.player.entity.getUuid())==0
                    &&actors.stream().allMatch(id->f.w.getEntity(id)==null||f.w.getEntity(id).isRemoved()),"the pair retires despite earlier visible hunting; no self-extending patrol or recursive wave");
                done[0]=true;f.close();c.complete();
            }catch(Throwable failure){done[0]=true;f.close();throw failure;}
        });
        admitted(c,f->{live[0]=f;f.state().restorePlayer(f.player.entity.getUuid(),searching(f.at,f.w.getTime()));});
    }
    /** Existing bounded physical shelter admission shared by the original pressure proof. */
    private static Vec3d shelterOutsidePatrol(Fixture f,List<DroneEntity> patrol){
        // After400ticks of real combat an ORB may already be inside the old player
        // room. Choose one bounded real shelter excluding the actual attacking hulls.
        Vec3d hiding=null;
        for(var shift:new Vec3d[]{new Vec3d(8,0,0),new Vec3d(-8,0,0),new Vec3d(0,0,8),new Vec3d(0,0,-8),new Vec3d(0,8,0),new Vec3d(0,-8,0)}){
            var candidate=f.player.entity.getPos().add(shift);var centre=BlockPos.ofFloored(candidate);
            var room=new Box(Vec3d.of(centre.add(-2,-1,-2)),Vec3d.of(centre.add(3,4,3))).expand(1);
            if(room.minY<f.w.getBottomY()||room.maxY>f.w.getTopY()||patrol.stream().anyMatch(d->room.intersects(d.getBoundingBox())))continue;
            if(!com.terminaldetector.drmd.world.edit.WorldEditSafety.loadedSegment(f.w,f.player.entity.getEyePos(),candidate.add(0,f.player.entity.getStandingEyeHeight(),0)))continue;
            hiding=candidate;break;
        }
        f.c.assertTrue(hiding!=null,"real cover admission excludes every current pressure ORB within six fixed loaded candidates");
        f.seal(hiding);f.player.entity.setPosition(hiding);f.player.entity.setVelocity(Vec3d.ZERO);
        f.c.assertTrue(patrol.stream().allMatch(d->f.w.raycast(new RaycastContext(d.getEyePos(),f.player.entity.getEyePos(),RaycastContext.ShapeType.COLLIDER,RaycastContext.FluidHandling.NONE,d)).getType()==net.minecraft.util.hit.HitResult.Type.BLOCK),
            "fresh real material blocks all outside attackers after the single legitimate shelter entry");
        System.out.println("THREAT_PRESSURE_COVER player="+hiding+" world="+f.w.getTime()+" actors="+pressureActors(f,patrol));
        return hiding;
    }
    private static Object pressureActors(Fixture f,List<DroneEntity> patrol){
        return patrol.stream().limit(2).map(d->d.getUuid()+" age="+d.age+" pos="+d.getPos()+" v="+d.getVelocity()+" persistent="+d.isPersistent()+" lease="+SurvivalThreatDirector.leasesDespawn(d)
            +" alive="+d.isAlive()+" removed="+d.isRemoved()+" aiOff="+d.isAiDisabled()+" ticking="+f.w.shouldTickEntity(d.getBlockPos())
            +" retreat="+SurvivalThreatDirector.retreatFrom(d)).toList();
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="threat-coherent-day-night",tickLimit=2_400)
    public void oneRealDuskToNightHuntSupportsWarningShelterAndEscapeWithoutRenewingThePair(TestContext c){
        Fixture[] live={null};boolean[] done={false},clock={false},oldCycle={false},day={false},night={false},alarmObserved={false};
        long[] oldDay={0},started={0},warningAt={-1},hiddenAt={-1},escapeAt={-1},coolAt={-1};Point[] remembered={null};
        var actors=new LinkedHashSet<UUID>();var roundsAtCooldown=new HashSet<UUID>();int[] stage={0};
        Runnable close=()->{var f=live[0];if(f==null)return;
            try{f.close();}finally{if(clock[0]){f.w.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(oldCycle[0],f.w.getServer());
                f.w.setTimeOfDay(oldDay[0]+(oldCycle[0]?f.w.getTime()-started[0]:0));clock[0]=false;}}
        };
        c.runAtEveryTick(()->{var f=live[0];if(f==null||done[0])return;try{
            f.w.resetIdleTimeout();budgets(c);long now=f.w.getTime(),elapsed=now-started[0],sky=f.w.getTimeOfDay();
            c.assertTrue(sky==11_800+elapsed,"day/night advances on the real ordinary daylight clock without in-event jumps");
            day[0]|=f.w.isDay();night[0]|=day[0]&&f.w.isNight();
            var owner=f.player.entity;var progress=f.state().progress(owner.getUuid()).orElseThrow();var patrol=f.patrol();
            c.assertTrue(owner.isAlive()&&!owner.isCreative()&&!owner.isSpectator(),"same actual connected Survival owner remains eligible");
            if(elapsed==0)return;
            if(!alarmObserved[0]){
                c.assertTrue(progress.pending(),"real attributed death event, not a direct alarm/advance call");
                alarmObserved[0]=true;
            }
            if(warningAt[0]<0){
                c.assertTrue(elapsed<20,"confirmed actual kill reaches the ordinary warning decision");
                if(progress.phase()!=Phase.WARNING)return;warningAt[0]=progress.since();
                c.assertTrue(progress.until()-progress.since()==WARNING_TICKS&&progress.pending()==false,"full400tick warning, not a shortened fixture alarm");
            }
            if(now<warningAt[0]+WARNING_TICKS){c.assertTrue(progress.phase()==Phase.WARNING&&patrol.isEmpty(),"no attack wave before full telegraph");return;}
            if(stage[0]==0){
                c.assertTrue(elapsed<1_600,"naturally acquired pressure reaches the genuine night interval: "+progress+" sky="+sky+" night="+f.w.isNight());
                if(progress.phase()!=Phase.SIEGE||!night[0])return;
                c.assertTrue(day[0]&&f.w.isNight()&&patrol.size()==2&&progress.spawned()==2&&patrol.stream().anyMatch(d->d.getTarget()==owner&&d.canSee(owner)),
                    "same event naturally crosses actual day/night and acquires its own eligible player");
                for(var d:patrol){actors.add(d.getUuid());c.assertTrue(d.getCommandTags().contains("drmd.threat.faction="+SurvivalThreatState.FACTION),"real original faction attribution");}
                remembered[0]=progress.known();hiddenAt[0]=now;shelterOutsidePatrol(f,patrol);stage[0]=1;
                System.out.println("DAY_NIGHT_HUNT shelter world="+now+" sky="+sky+" actors="+actors+" warningAt="+warningAt[0]);return;
            }
            if(stage[0]==1){
                if(now-hiddenAt[0]<LOST_SIGHT_TICKS+SurvivalThreatDirector.INTERVAL+5)return;
                c.assertTrue(progress.phase()==Phase.SEARCHING&&progress.known().equals(remembered[0])&&progress.lastSeen()<=hiddenAt[0],
                    "night shelter stops observation; searching follows only the actual remembered point");
                c.assertTrue(patrol.size()==2&&patrol.stream().allMatch(d->actors.contains(d.getUuid()))&&progress.spawned()==2,"shelter cannot mint a replacement wave");
                var at=owner.getPos();double dy=at.y-f.w.getBottomY()>162?-161:161;var destination=at.add(0,dy,0);
                c.assertTrue(destination.y>=f.w.getBottomY()&&destination.y+owner.getHeight()<f.w.getTopY(),"escape stays in the same loaded columns and dimension bounds");
                owner.setPosition(destination);owner.setVelocity(Vec3d.ZERO);escapeAt[0]=now;stage[0]=2;
                System.out.println("DAY_NIGHT_HUNT escape world="+now+" sky="+sky+" known="+remembered[0]);return;
            }
            if(stage[0]==2){
                c.assertTrue(now-escapeAt[0]<=SurvivalThreatDirector.INTERVAL+5,"escape promptly ends the same hunt");if(progress.phase()!=Phase.COOLDOWN)return;
                coolAt[0]=now;stage[0]=3;
                for(var entity:f.w.iterateEntities())if(entity instanceof ProjectileEntity shot&&actors.contains(shot.getOwnerUuid()))roundsAtCooldown.add(shot.getUuid());
            }
            c.assertTrue(progress.phase()==Phase.COOLDOWN&&progress.spawned()==2&&!progress.pending(),"one finite recovery, no recursive alarm or pair refill");
            for(var entity:f.w.iterateEntities())if(entity instanceof ProjectileEntity shot&&actors.contains(shot.getOwnerUuid()))
                c.assertTrue(roundsAtCooldown.contains(shot.getUuid()),"actual night escape stops new fire while old rounds keep ordinary flight");
            if(now-coolAt[0]<LOST_SIGHT_TICKS+SurvivalThreatDirector.INTERVAL+10)return;
            c.assertTrue(f.state().rosterSize(owner.getUuid())==0&&actors.stream().allMatch(id->f.w.getEntity(id)==null||f.w.getEntity(id).isRemoved()),"the actual original pair retires at its bounded recovery deadline");
            c.assertTrue(day[0]&&night[0]&&sky>11_800&&now>started[0],"observed real day/night and normal world-clock progress, not synthetic state advancement");
            System.out.println("DAY_NIGHT_HUNT_PASS elapsed="+elapsed+" sky="+sky+" warningAt="+warningAt[0]+" shelterAt="+hiddenAt[0]+" escapeAt="+escapeAt[0]+" cooldownAt="+coolAt[0]+" ids="+actors);
            done[0]=true;close.run();c.complete();
        }catch(Throwable failure){done[0]=true;close.run();throw failure;}});
        admitted(c,true,f->{live[0]=f;try{
            c.assertTrue(f.w.getDimension().hasSkyLight(),"ordinary sky-lit world for an actual day/night event");
            oldDay[0]=f.w.getTimeOfDay();oldCycle[0]=f.w.getGameRules().getBoolean(GameRules.DO_DAYLIGHT_CYCLE);started[0]=f.w.getTime();clock[0]=true;
            f.w.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(true,f.w.getServer());f.w.setTimeOfDay(11_800); // Initial fixture setup only.
            f.state().restorePlayer(f.player.entity.getUuid(),ready(f.at)); // Mature-player prerequisite; no claim to repeat12k novice-clock proof.
            var victim=f.victim();f.kill(victim,f.player.entity.getDamageSources().playerAttack(f.player.entity));
        }catch(Throwable failure){done[0]=true;close.run();throw failure;}});
    }
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="rocket-pair-real-base",tickLimit=1_100)
    public void twoActualGroundRocketeersGiveFullWarningBeforeTheirFiniteRealRocketsDamageAnUnprotectedBase(TestContext c){rocketPair(c,0);}
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="rocket-pair-real-defense",tickLimit=1_100)
    public void ordinaryPlayerPlasmaCanDefeatTheActualPairDuringItsWarningWithoutReplacementActors(TestContext c){rocketPair(c,1);}
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="rocket-pair-real-escape",tickLimit=1_100)
    public void legitimateEscapeStopsNewMissilesAndTheSameGroundPairPhysicallyRetreatsThenRetires(TestContext c){rocketPair(c,2);}
    private void rocketPair(TestContext c,int scenario){
        Fixture[] live={null};RocketSiegeRuntime.Deployment[] deployment={null};boolean[] done={false},damaged={false},retreated={false};
        int[] phase={0};long[] began={0},decision={0},shotAt={0};var initialPositions=new HashMap<UUID,Vec3d>();var movingShots=new HashMap<UUID,Vec3d>();
        var actorIds=new HashSet<UUID>();var beforeEntities=new HashSet<UUID>();var baseCells=new ArrayList<BlockPos>();
        var admittedActors=new HashMap<UUID,com.terminaldetector.drmd.entity.mob.ShapesInfantryEntity>();
        c.runAtEveryTick(()->{
            var f=live[0];if(f==null||done[0])return;
            try{
                f.w.resetIdleTimeout();long now=f.w.getTime();c.assertTrue(now-began[0]<950,"finite rocket scene="+scenario+" damage="+damaged[0]+" movingAt="+shotAt[0]+" plan="+f.state().siegePlan(deployment[0].plan()).map(s->s.phase()+"/acks="+s.acks().size()).orElse("missing"));
                var stats=RocketSiegeRuntime.stats(f.w);c.assertTrue(stats.actors()<=8&&stats.pairs()<=4&&stats.sight()<=32&&stats.shots()<=40&&stats.actors()+f.state().actorCount()<=8,"real pair shares the world actor cap and bounded sight work");
                var snapshot=f.state().siegePlan(deployment[0].plan()).orElseThrow();
                for(var id:actorIds){var e=f.w.getEntity(id);if(e instanceof com.terminaldetector.drmd.entity.mob.ShapesInfantryEntity a&&admittedActors.putIfAbsent(id,a)==null)f.owned.add(a);}
                var actors=new ArrayList<>(admittedActors.values());
                for(var shot:f.w.getEntitiesByClass(ProjectileEntity.class,new Box(f.at,f.at).expand(90),e->actorIds.contains(e.getOwnerUuid()))){
                    f.owned.add(shot);c.assertTrue(shot.getMeshKind()==ProjectileEntity.MESH_ROCKET&&shot.getDamageClass()==com.terminaldetector.drmd.weapon.core.DamageClass.EXPLOSIVE,"real authored RPG rounds, not renamed ORB bolts");
                    var old=movingShots.put(shot.getUuid(),shot.getPos());if(old!=null&&old.distanceTo(shot.getPos())>.1)shotAt[0]=now;
                }
                if(now<deployment[0].warningEnds())c.assertTrue(snapshot.acks().isEmpty()&&movingShots.isEmpty(),"all400 ordinary warning ticks remain nonfiring despite actual targets");
                if(scenario==1){
                    if(actors.stream().allMatch(a->!a.isAlive())&&actors.size()==2){
                        for(var e:f.w.getOtherEntities(f.player.entity,new Box(f.at,f.at).expand(70)))if(!beforeEntities.contains(e.getUuid()))f.owned.add(e);
                        c.assertTrue(now<deployment[0].warningEnds()&&snapshot.acks().isEmpty()&&RocketSiegeRuntime.actorCount(f.w)==0,"normal player counterfire defeats both actual slots before a rocket; no replacement wave");done[0]=true;f.close();c.complete();return;
                    }
                    var target=actors.stream().filter(Entity::isAlive).findFirst().orElse(null);if(target!=null&&now-decision[0]>=12){
                        var player=f.player.entity;var direction=target.getBoundingBox().getCenter().subtract(player.getEyePos()).normalize();var angles=com.terminaldetector.drmd.client.portal.PortalTransform.vectorToYawPitch(new com.terminaldetector.drmd.client.portal.PortalTransform.Vec3(direction.x,direction.y,direction.z));
                        player.setYaw((float)angles.yawDegrees());player.setPitch((float)angles.pitchDegrees());player.setHeadYaw(player.getYaw());
                        var result=player.interactionManager.interactItem(player,f.w,player.getMainHandStack(),net.minecraft.util.Hand.MAIN_HAND);
                        c.assertTrue(result.isAccepted(),"ordinary plasma use; energy="+DescentPlayerData.get(player).getEnergy()+" cooldown="+player.getItemCooldownManager().getCooldownProgress(player.getMainHandStack().getItem(),0));decision[0]=now;
                    }return;
                }
                if(scenario==0){
                    for(var p:baseCells)if(!f.w.getBlockState(p).isOf(Blocks.OAK_PLANKS))damaged[0]=true;
                    if(!damaged[0]||snapshot.acks().isEmpty()||shotAt[0]==0)return;
                    c.assertTrue(snapshot.acks().size()<=10&&snapshot.acks().stream().allMatch(a->a.at()>=deployment[0].warningEnds())
                        &&snapshot.acks().stream().filter(a->a.slot()==0).count()<=5&&snapshot.acks().stream().filter(a->a.slot()==1).count()<=5,"real emitted projectile UUIDs spend only their own five-shot allowance after full warning");
                    c.assertTrue(f.state().rosterSize(f.player.entity.getUuid())==0&&actors.size()==2&&actors.stream().allMatch(a->a.hasInfantryGun()&&a.infantryRole()==com.terminaldetector.drmd.ai.AiRole.RPG),"exact ground infantry pair; existing ORB recon is not swapped or issued as an extra wave");done[0]=true;f.close();c.complete();return;
                }
                if(phase[0]==0){if(snapshot.acks().isEmpty()||shotAt[0]==0)return;decision[0]=now;for(var a:actors)initialPositions.put(a.getUuid(),a.getPos());
                    f.player.entity.setPosition(f.at.add(165,0,0));phase[0]=1;return;}
                c.assertTrue(snapshot.acks().stream().noneMatch(a->a.at()>decision[0]),"escaping source knowledge cannot produce a fresh missile even with an old native target");
                for(var a:actors)if(a.isAlive()&&initialPositions.containsKey(a.getUuid())&&a.getPos().distanceTo(f.at)>initialPositions.get(a.getUuid()).distanceTo(f.at)+.15)retreated[0]=true;
                if(snapshot.phase()!=SiegePlan.Phase.COOLDOWN)return;
                c.assertTrue(retreated[0]&&RocketSiegeRuntime.actorCount(f.w)==0&&snapshot.cooldownEnds()>now,"the same finite pair really navigates away and retires; recovery prevents immediate replay");done[0]=true;f.close();c.complete();
            }catch(Throwable failure){done[0]=true;f.close();throw failure;}
        });
        admitted(c,f->{live[0]=f;try{
            var root=BlockPos.ofFloored(f.at);var site=root.up();
            for(int x=-4;x<=4;x++)for(int z=-4;z<=4;z++){var p=root.add(x,-1,z);f.blocks.put(p,f.w.getBlockState(p));f.w.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState(),3);}
            for(int z=-56;z<=-18;z++)for(int sign:new int[]{-1,1})for(int dx=-3;dx<=3;dx++){
                int x=sign*(int)Math.round(-z*10.0/22)+dx;var p=root.add(x,-1,z);f.blocks.put(p,f.w.getBlockState(p));f.w.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState(),3);
            }
            for(int x=-1;x<=1;x++)for(int y=0;y<=2;y++){var p=root.add(x,y,0);baseCells.add(p);f.blocks.put(p,f.w.getBlockState(p));f.w.setBlockState(p,(scenario==0?Blocks.OAK_PLANKS:Blocks.OBSIDIAN).getDefaultState(),3);}
            f.player.entity.setPosition(f.at.add(0,4,4));var left=Vec3d.ofBottomCenter(root.add(-10,0,-22));var right=Vec3d.ofBottomCenter(root.add(10,0,-22));
            c.assertTrue(SurvivalThreatDirector.deployRocketPair(f.w,f.player.entity,site,left,right).isEmpty(),"genuine new Survival participant cannot bypass novice grace or issue armed pressure");
            f.state().restorePlayer(f.player.entity.getUuid(),ready(f.at)); // Same independently proven mature-clock prerequisite as existing pressure tests.
            beforeEntities.addAll(f.w.getOtherEntities(null,new Box(f.at,f.at).expand(90)).stream().map(Entity::getUuid).toList());
            deployment[0]=SurvivalThreatDirector.deployRocketPair(f.w,f.player.entity,site,left,right).orElseThrow();began[0]=f.w.getTime();
            c.assertTrue(deployment[0].warningEnds()-began[0]==WARNING_TICKS,"full warning starts at actual deployment, never an expired intent timestamp");
            actorIds.add(deployment[0].first());actorIds.add(deployment[0].second());for(var id:actorIds){var a=f.w.getEntity(id);if(a!=null)f.owned.add(a);}
            c.assertTrue(SurvivalThreatDirector.deployRocketPair(f.w,f.player.entity,site,left,right).isEmpty(),"one owner cannot replay deployment for an invisible second pair");
            if(scenario==1){f.player.ordinaryNetworkTicks(c);f.player.entity.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,new net.minecraft.item.ItemStack(com.terminaldetector.drmd.weapon.items.ModItems.PLASMA));
                c.assertTrue(DescentPlayerData.get(f.player.entity).getEnergy()>=8,"declared player defense has real initial energy; its ordinary recipe is covered by the separate Survival economy gate");}
        }catch(Throwable failure){done[0]=true;f.close();throw failure;}});
    }
}
