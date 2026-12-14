package com.terminaldetector.drmd;

import com.mojang.authlib.GameProfile;
import com.terminaldetector.drmd.entity.ModBlocks;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.flight.FlightSystem;
import com.terminaldetector.drmd.entity.mob.SubspaceFormEntity;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.portal.PortalTravel;
import com.terminaldetector.drmd.physics.GravyPhysics;
import com.terminaldetector.drmd.world.portal.mirror.MirrorBlockEntity;
import com.terminaldetector.drmd.world.portal.mirror.MirrorCubeBlock;
import com.terminaldetector.drmd.world.portal.mirror.PortalPanelBlock;
import com.terminaldetector.drmd.world.subspace.SubspaceLayout;
import com.terminaldetector.drmd.world.subspace.SubspaceSystem;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraftforge.gametest.GameTestPrefix;

import java.util.UUID;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class SubspaceMissionGameTests {
    private static final BlockPos ENTRY = new BlockPos(1428000,128,1428000);
    private static final BlockPos EXIT = ENTRY.add(32,0,-27);
    private static final BlockPos ENERGY = EXIT.add(-12,6,17);
    private static final BlockPos CACHE = EXIT.add(12,-5,17);
    private static final BlockPos VAULT = EXIT.add(0,1,46);
    private static final Box ARENA = new Box(EXIT.south(36)).expand(17,14,13);

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "subspace-mission", tickLimit = 550)
    public void survivalExpeditionRequiresEntryBossVaultAndReturn(TestContext c) {
        var world = c.getWorld();
        c.assertTrue(world.getDifficulty()!=Difficulty.PEACEFUL,"the boss requires a non-Peaceful world");
        var chunks = new AiFixtureChunks(world,EXIT.south(20),3);
        c.runAtEveryTick(new Runnable() {
            Participant visitor;
            int ticks;
            boolean entered, surveying;
            int cooldownTicks,enteredAt;
            int logins;
            int retries;
            SubspaceFormEntity interrupted;
            java.util.Set<UUID> guards;

            @Override public void run() {
                world.resetIdleTimeout();
                try {
                    if (++ticks >= 540) c.assertTrue(false,"expedition timed out at " +
                            (visitor==null ? "admission" : SubspaceSystem.view(visitor.player)));
                    if (visitor==null) {
                        if (!chunks.entityTicking(ENTRY,EXIT,ENERGY,CACHE,VAULT)) return;
                        visitor = connect(world,UUID.randomUUID(),true);
                        var owner=visitor.player;
                        var hand=net.minecraft.util.Hand.MAIN_HAND;
                        var footing=ENTRY.north(5).down(2);
                        world.setBlockState(footing,Blocks.STONE.getDefaultState(),Block.NOTIFY_LISTENERS);
                        owner.setPosition(Vec3d.ofBottomCenter(footing.up()));
                        var tool=ModItems.SUBSPACE_CALIBRATOR;
                        owner.setStackInHand(hand,new ItemStack(tool));
                        c.assertTrue(tool.use(world,owner,hand).getResult().isAccepted() && owner.isUsingItem(),
                                "a survival player can survey a free volume");
                        owner.stopUsingItem();
                        c.assertTrue(!owner.isUsingItem() && owner.getItemCooldownManager().isCoolingDown(tool)
                                && !tool.use(world,owner,hand).getResult().isAccepted(),
                                "debounce consecutive clicks after cancelling a survey");
                        return;
                    }
                    var player = visitor.player;
                    c.assertTrue(player.isAlive() && !player.isCreative() && !player.isSpectator(),"Survival visitor");
                    // EmbeddedChannel is absent from the socket tick list. Advance ordinary
                    // item use and cooldowns through the real player connection during the survey.
                    if (!entered && (!surveying || player.isUsingItem())) player.networkHandler.tick();
                    if (!surveying) {
                        c.assertTrue(++cooldownTicks<=5,"cooldown must expire in five player ticks");
                        var tool=ModItems.SUBSPACE_CALIBRATOR;
                        if(player.getItemCooldownManager().isCoolingDown(tool))return;
                        c.assertTrue(cooldownTicks==5,"holding starts five ticks after cancellation");
                        c.assertTrue(tool.use(world,player,net.minecraft.util.Hand.MAIN_HAND).getResult().isAccepted()
                                && player.isUsingItem(),"early release leaves the site open after cooldown");
                        surveying=true;
                        return;
                    }
                    if (!SubspaceSystem.view(player).available()) return;
                    if (!entered) {
                        c.assertTrue(player.getMainHandStack().isOf(ModItems.SUBSPACE_CALIBRATOR)
                                && !player.isUsingItem(),"the calibrator survives construction");
                        player.getInventory().clear();
                        c.assertTrue(SubspaceSystem.sparse(world),"calibrator starts an open-space expedition");
                        var shortcut=SubspaceSystem.shortcut(world);
                        c.assertTrue(shortcut.size()==2
                                && SubspaceSystem.isOpenGate(world,shortcut.getFirst(),shortcut.getLast())
                                && SubspaceSystem.isOpenGate(world,shortcut.getLast(),shortcut.getFirst())
                                && !SubspaceSystem.isOpenGate(world,ENTRY,shortcut.getFirst())
                                && world.getBlockState(shortcut.getFirst()).get(PortalPanelBlock.FACING)==Direction.NORTH
                                && world.getBlockState(shortcut.getLast()).get(PortalPanelBlock.FACING)==Direction.SOUTH,
                                "native shortcut is independent and reciprocal");
                        c.assertTrue(SubspaceSystem.chart(player)==null,"outside pilots must not get the internal chart");
                        checkMirrors(c,player);
                        enterAndActivate(c,player);
                        enteredAt = ticks;
                        entered = true;
                        c.assertTrue(SubspaceSystem.freeFlightInside(player),"departing in free flight");
                        reconnect();
                        return;
                    }
                    if(logins==1){
                        SupporterGameTests.checkRoute(c,player,EXIT,ENERGY,
                                com.terminaldetector.drmd.entity.SupporterRoute.Order.MIRRORS);
                        System.out.println("SUPPORTER_MIRROR_PASS afterReconnect=true");
                        var flight=DescentPlayerData.get(player);
                        c.assertTrue(flight.hasSavedFlightMode() && SubspaceSystem.freeFlightInside(player)
                                && player.hasNoGravity() && SubspaceSystem.view(player).objective()==3,
                                "reconnect must restore the pilot and the active encounter from disk");
                        FlightSystem.disable(player,flight);
                        c.assertTrue(!flight.isEnabled(),"switch to walking before a second disconnect");
                        reconnect();
                        return;
                    }
                    if(logins==2){
                        var walker=DescentPlayerData.get(player);
                        c.assertTrue(walker.hasSavedFlightMode() && !walker.isEnabled() && !player.hasNoGravity()
                                && SubspaceSystem.view(player).objective()==3,"a saved walker must stay on foot");
                        player.setNoGravity(true);
                        logins++;
                    }
                    if(interrupted!=null){
                        if(!interrupted.isRemoved())return;
                        interact(c,player,ENERGY,Direction.EAST,ModBlocks.SUBSPACE_ENERGY);
                        interrupted=null;
                        return;
                    }
                    var bosses = world.getEntitiesByClass(SubspaceFormEntity.class,ARENA,f->f.boss() && f.isAlive());
                    if (bosses.isEmpty()) return;
                    c.assertTrue(bosses.size()==1,"a repeated energy interaction must not duplicate the boss");
                    var group=world.getEntitiesByClass(SubspaceFormEntity.class,ARENA.expand(12),f->!f.boss()&&f.isAlive())
                            .stream().map(SubspaceFormEntity::getUuid).collect(java.util.stream.Collectors.toSet());
                    if(guards==null)guards=group;
                    c.assertTrue(guards.size()==2 && group.equals(guards),"retries must keep exactly the two original guards");
                    if(retries<2){
                        interrupted=bosses.getFirst();
                        var cause=retries++==0 ? world.getDamageSources().genericKill() : world.getDamageSources().outOfWorld();
                        c.assertTrue(interrupted.damage(cause,Float.MAX_VALUE) && !interrupted.isAlive(),"interruption death");
                        var pending=SubspaceSystem.view(player);
                        c.assertTrue(!pending.defeated() && !pending.energy() && pending.objective()==2
                                && ENERGY.equals(pending.target()),"interruption must re-arm the node without victory");
                        interact(c,player,VAULT,Direction.NORTH,ModBlocks.SUBSPACE_VAULT);
                        c.assertTrue(artifacts(player)==0,"no artifact from an interrupted encounter");
                        return;
                    }
                    if(ticks-enteredAt<=10)return; // Native arrival cooldown also applies after reconnect.
                    finishMission(c,player,bosses.getFirst());
                } catch (Throwable failure) {
                    close();
                    throw failure;
                }
                close();
                System.out.println("SUBSPACE_MISSION_PASS survival=1 calibrator=true edgeFlight=true lattice=true sparse=true shortcut=true idleZeroG=true mirrorCubes=50 prisms=25 mirrorAxes=3 chartDamage=true rejoin=flight,walk cache=true boss=1 retries=2 guards=2 repair=orphan,blocked,foreign artifacts=1 returned=true ticks="+ticks);
                c.complete();
            }

            private void reconnect() {
                UUID id=visitor.player.getUuid();
                visitor.close();
                visitor=null;
                DescentPlayerData.remove(id); // Force a disk round trip, never reuse a process-local flight mode.
                visitor=connect(world,id,false);
                logins++;
            }

            private void close() {
                try { if (visitor!=null) visitor.close(); }
                finally {
                    world.setBlockState(ENTRY.north(5).down(2),Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
                    chunks.close();
                }
            }
        });
    }

    private static void checkMirrors(TestContext c,ServerPlayerEntity player) {
        var world=c.getWorld();
        var initial=SubspaceSystem.view(player);
        int cubes=0, prisms=0;
        for(var cell:SubspaceLayout.cells()) {
            var pos=EXIT.add(cell.x(),cell.y(),cell.z());
            var state=world.getBlockState(pos);
            if(!cell.kind().mirror()) {
                var id=net.minecraft.registry.Registries.BLOCK.getId(state.getBlock());
                c.assertTrue(id.getNamespace().equals("drmd") && id.getPath().startsWith("subspace_"),
                        "unexpected material "+id);
                continue;
            }
            boolean rear=cell.z()==31;
            if(rear)prisms++;else cubes++;
            c.assertTrue(state.isOf(rear?ModWorldBlocks.MIRROR_PRISM:ModWorldBlocks.MIRROR_CUBE)
                            && world.getBlockEntity(pos) instanceof MirrorBlockEntity,
                    "incorrect mirror material or missing native block entity at "+pos);
            for(var side:Direction.values())c.assertTrue(MirrorCubeBlock.reflects(state,side),
                    "missing reflective face "+side+" at "+pos);
        }
        c.assertTrue(cubes==50 && prisms==25,"three complete 5x5 mirror walls");

        var probe=EXIT.south(16);
        var before=world.getBlockState(probe);
        c.assertTrue(before.isAir(),"free test cell in central flight lane");
        try {
            for(var axis:Direction.Axis.values()) {
                var desired=ModWorldBlocks.MIRROR_AXIS.getDefaultState().with(Properties.AXIS,axis);
                world.setBlockState(probe,desired,Block.NOTIFY_LISTENERS);
                var placed=world.getBlockState(probe);
                c.assertTrue(placed.equals(desired) && world.getBlockEntity(probe) instanceof MirrorBlockEntity,
                        "missing axial mirror or block entity for "+axis);
                for(var face:Direction.values())c.assertTrue(MirrorCubeBlock.reflects(placed,face)==(face.getAxis()==axis),
                        "axial mirror "+axis+" has wrong response on "+face);
            }
        } finally {
            world.setBlockState(probe,before,Block.NOTIFY_LISTENERS);
        }
        c.assertTrue(world.getBlockEntity(probe)==null && initial.equals(SubspaceSystem.view(player)),
                "mirror edits must leave the flight lane clear and preserve mission progress");
    }

    private static void enterAndActivate(TestContext c,ServerPlayerEntity player) {
        var initial = SubspaceSystem.view(player);
        c.assertTrue(initial.objective()==1 && ENTRY.equals(initial.target()) && !initial.entered()
                && !initial.energy() && !initial.claimed() && artifacts(player)==0,
                "building a gate is not entering it and does not require the artifact");
        c.assertTrue(c.getWorld().getBlockState(CACHE).isOf(ModBlocks.SUBSPACE_CACHE)
                && c.getWorld().getBlockEntity(CACHE) instanceof Inventory stock && !stock.isEmpty(),
                "the lower branch has a physical supply cache");
        c.assertTrue(ENTRY.equals(SubspaceSystem.guidedGate(player,true)), "guide offers the entrance before entry");
        var panel=c.getWorld().getBlockState(EXIT);
        c.getWorld().setBlockState(EXIT,panel.with(PortalPanelBlock.CHANNEL,1),Block.NOTIFY_LISTENERS);
        c.assertTrue(SubspaceSystem.guidedGate(player,true)==null && !SubspaceSystem.isOpenGate(c.getWorld(),ENTRY,EXIT)
                && SubspaceSystem.view(player).objective()==7,"a mismatched remote channel cannot impersonate an expedition gate");
        c.getWorld().setBlockState(EXIT,panel,Block.NOTIFY_LISTENERS);
        interact(c,player,ENERGY,Direction.EAST,ModBlocks.SUBSPACE_ENERGY);
        c.assertTrue(initial.equals(SubspaceSystem.view(player))
                        && c.getWorld().getEntitiesByClass(SubspaceFormEntity.class,ARENA,SubspaceFormEntity::boss).isEmpty(),
                "reaching the energy panel without using the gate must not start the encounter");
        var data=DescentPlayerData.get(player);
        FlightSystem.enableWithoutMount(player,data);
        c.assertTrue(data.isEnabled(),"visitor enters in free flight");
        // Feet are inside the upper edge, but the centre clears the gate above it.
        crossEntry(player,1.8);
        c.assertTrue(initial.equals(SubspaceSystem.view(player)) && Math.abs(player.getX()-ENTRY.getX()-.5)<1e-6,
                "a suit above the opening must not enter");
        // Feet drift below the lower edge while the torso passes through the aperture.
        crossEntry(player,-2.2);
        c.assertTrue(Math.abs(player.getX()-EXIT.getX()-.5)<1e-6 && Math.abs(player.getY()-(EXIT.getY()+.5-2.2))<1e-6
                && player.getZ()>EXIT.getZ()+1 && SubspaceSystem.freeFlightInside(player),
                "a lower-edge crossing preserves the pilot's actual vertical offset");
        data.setFlightVelocity(Vec3d.ZERO);
        data.setIdleTimer(FlightSystem.IDLE_GRAV_SEC+FlightSystem.IDLE_GRAV_RAMP);
        data.setGravityFactor(1f);
        FlightSystem.tick(player,data);
        c.assertTrue(data.getIdleTimer()==0 && data.getGravityFactor()==0 && data.getFlightVelocity().lengthSquared()<1e-12,
                "reading the map in subspace must not trigger terrestrial gravity or wind");
        var arrival = SubspaceSystem.view(player);
        var chart=SubspaceSystem.chart(player);
        var pair=SubspaceSystem.shortcut(c.getWorld());
        c.assertTrue(chart!=null && chart.returnOpen() && chart.exit().equals(EXIT) && chart.entry().equals(ENTRY)
                && CACHE.equals(chart.cache()) && pair.getFirst().equals(chart.near()) && pair.getLast().equals(chart.far()),
                "chart corresponds to both physical apertures and the shared cache");
        SupporterGameTests.checkExpeditionGuide(c,player,EXIT,ENERGY);
        var saved=player.getPos();
        var centrePanel=EXIT.add(7,0,28);
        var mirror=c.getWorld().getBlockState(centrePanel);
        c.assertTrue(SubspaceSystem.mirrorHint(player)==null,"no mirror guidance outside the pocket");
        try {
            player.setPosition(Vec3d.ofCenter(EXIT.add(10,0,28)).add(0,-player.getEyeHeight(player.getPose()),0));
            var target=SubspaceSystem.mirrorHint(player);
            c.assertTrue(target!=null && target.x>centrePanel.getX()+1 && target.x<centrePanel.getX()+1.5
                    && target.z==centrePanel.getZ()+.5,"marker is on the inside of the centre mirror");
            c.getWorld().setBlockState(centrePanel,Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
            var fallback=SubspaceSystem.mirrorHint(player);
            c.assertTrue(fallback!=null && !fallback.equals(target) && SubspaceSystem.chart(player).scannedWalls()==0,
                    "lost centre redirects the marker without crediting a survey");
        } finally {
            c.getWorld().setBlockState(centrePanel,mirror,Block.NOTIFY_LISTENERS);
            player.setPosition(saved);
        }
        c.assertTrue(arrival.objective()==2 && ENERGY.equals(arrival.target()) && arrival.entered()
                && !arrival.energy() && !arrival.claimed(),"entry alone gives no reward");
        interact(c,player,ENERGY,Direction.EAST,ModBlocks.SUBSPACE_ENERGY);
        var active = SubspaceSystem.view(player);
        c.assertTrue(active.objective()==3 && active.energy() && !active.defeated() && !active.claimed(),
                "energy enables the encounter");
        interact(c,player,ENERGY,Direction.EAST,ModBlocks.SUBSPACE_ENERGY);
        interact(c,player,VAULT,Direction.NORTH,ModBlocks.SUBSPACE_VAULT);
        c.assertTrue(!SubspaceSystem.view(player).claimed() && artifacts(player)==0,"locked vault until the boss dies");
    }

    private static void crossEntry(ServerPlayerEntity player,double footOffset) {
        player.setPosition(Vec3d.ofCenter(ENTRY).add(0,footOffset,-1.5));
        player.move(MovementType.SELF,new Vec3d(0,0,1.25));
        PortalTravel.carry(player.getServerWorld(),ENTRY,Direction.NORTH,EXIT,Direction.SOUTH,PortalPanelBlock.HALF_SPAN);
    }

    private static void finishMission(TestContext c,ServerPlayerEntity player,SubspaceFormEntity boss) {
        var world = c.getWorld();
        player.setPosition(boss.getPos().add(0,0,-2));
        c.assertTrue(boss.damage(world.getDamageSources().playerAttack(player),1000f) && !boss.isAlive(),
                "real combat death of the assigned final Form");
        var victory = SubspaceSystem.view(player);
        c.assertTrue(victory.objective()==4 && VAULT.equals(victory.target())
                && victory.defeated() && !victory.claimed() && artifacts(player)==0,
                "boss death unlocks the vault without granting the artifact");
        var bag=player.getInventory();
        for (int i=0;i<bag.main.size();i++) bag.setStack(i,new ItemStack(Items.STONE,64));
        interact(c,player,VAULT,Direction.NORTH,ModBlocks.SUBSPACE_VAULT);
        c.assertTrue(!SubspaceSystem.view(player).claimed() && artifacts(player)==0,
                "a full bag defers the claim without consuming the reward");
        bag.setStack(5,ItemStack.EMPTY);
        interact(c,player,VAULT,Direction.NORTH,ModBlocks.SUBSPACE_VAULT);
        var claim = SubspaceSystem.view(player);
        c.assertTrue(claim.objective()==5 && EXIT.equals(claim.target()) && claim.claimed()
                && !claim.returned() && artifacts(player)==1,"one artifact on personal vault use");
        interact(c,player,VAULT,Direction.NORTH,ModBlocks.SUBSPACE_VAULT);
        c.assertTrue(artifacts(player)==1 && world.getEntitiesByClass(ItemEntity.class,ARENA,
                e -> e.getStack().isOf(ModItems.SECOND_ARTIFACT)).isEmpty(),"no duplicate items in the bag or arena");
        var cache=(Inventory)world.getBlockEntity(CACHE);
        cache.clear();
        world.setBlockState(ENERGY,Blocks.STONE.getDefaultState(),Block.NOTIFY_LISTENERS);
        world.setBlockState(VAULT,Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
        c.assertTrue(!SubspaceSystem.repair(world) && world.getBlockState(ENERGY).isOf(Blocks.STONE)
                && world.getBlockState(VAULT).isAir(),"repair must preserve other builds");
        world.setBlockState(ENERGY,Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
        world.setBlockState(EXIT,Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
        c.assertTrue(SubspaceSystem.view(player).objective()==7 && !SubspaceSystem.chart(player).returnOpen(),
                "broken exit must not appear active");
        exerciseCalibratorRepair(c,player);
        c.assertTrue(world.getBlockState(ENERGY).isAir() && world.getBlockState(VAULT).isAir()
                && world.getBlockEntity(CACHE)==cache && cache.isEmpty() && artifacts(player)==1,
                "gate service never rebuilds other nodes, supplies or rewards");
        world.setBlockState(EXIT,Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
        world.setBlockState(ENTRY,Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
        world.setBlockState(ENTRY,ModWorldBlocks.PORTAL_PANEL.getDefaultState(),Block.NOTIFY_LISTENERS);
        var foreign=world.getBlockEntity(ENTRY);
        c.assertTrue(!SubspaceSystem.repair(world) && foreign!=null && world.getBlockEntity(ENTRY)==foreign
                && world.getBlockState(EXIT).isAir(), "a replacement at the same anchor is never adopted");
        world.setBlockState(ENTRY,Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
        c.assertTrue(SubspaceSystem.repair(world) && SubspaceSystem.repair(world)
                && world.getBlockState(ENERGY).isOf(ModBlocks.SUBSPACE_ENERGY)
                && world.getBlockState(VAULT).isOf(ModBlocks.SUBSPACE_VAULT)
                && SubspaceSystem.view(player).equals(claim),"repair restores both panels and nodes without a reset");
        interact(c,player,VAULT,Direction.NORTH,ModBlocks.SUBSPACE_VAULT);
        c.assertTrue(artifacts(player)==1 && world.getBlockEntity(CACHE)==cache && cache.isEmpty(),
                "repair cannot duplicate artifacts or restock the cache");
        var repairedChart=SubspaceSystem.chart(player);
        c.assertTrue(repairedChart.returnOpen(),"repaired pair returns to the chart");
        world.setBlockState(repairedChart.near(),Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
        world.setBlockState(CACHE,Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
        var changed=SubspaceSystem.chart(player);
        c.assertTrue(changed.near()==null && changed.far()==null && changed.cache()==null && changed.returnOpen()
                        && !com.terminaldetector.drmd.entity.SupporterService.action(player,9)
                        && SubspaceSystem.view(player).equals(claim),"losing optional landmarks preserves the main mission");
        // A wide formation must not split across the gate or complete the journal.
        var start=Vec3d.ofCenter(EXIT).add(0,-.9,1.5);
        player.setPosition(start);
        var cargo=new ItemEntity(world,start.x+3,start.y+1,start.z-1.5,new ItemStack(Items.QUARTZ));
        cargo.setPickupDelay(200);
        try{
            c.assertTrue(world.spawnEntity(cargo) && GravyPhysics.tryGrab(player,cargo,1f),"capture one real cargo entity");
            var outside=cargo.getPos();
            player.move(MovementType.SELF,new Vec3d(0,0,-1.25));
            PortalTravel.carry(world,EXIT,Direction.SOUTH,ENTRY,Direction.NORTH,PortalPanelBlock.HALF_SPAN);
            c.assertTrue(cargo.getPos().equals(outside) && !SubspaceSystem.view(player).returned()
                    && SubspaceSystem.insideOrigin(player)!=null,"the full formation must fit");
            player.setPosition(start);
            cargo.setPosition(start.x,start.y+1,start.z-1.5);
            player.move(MovementType.SELF,new Vec3d(0,0,-1.25));
            var offset=cargo.getPos().subtract(player.getPos());
            PortalTravel.carry(world,EXIT,Direction.SOUTH,ENTRY,Direction.NORTH,PortalPanelBlock.HALF_SPAN);
            c.assertTrue(world.getEntity(cargo.getUuid())==cargo && GravyPhysics.held(cargo.getUuid())
                    && cargo.getPos().subtract(player.getPos()).squaredDistanceTo(offset)<1e-9
                    && player.squaredDistanceTo(Vec3d.ofCenter(ENTRY))<16,"same cargo and relative pose after return");
        }finally{
            GravyPhysics.release(player);
            cargo.discard();
        }
        c.assertTrue(SubspaceSystem.chart(player)==null,"return closes the personal chart");
        var ended = SubspaceSystem.view(player);
        c.assertTrue(ended.objective()==6 && ended.returned() && ended.claimed() && artifacts(player)==1,
                "the return preserves both inventory and completion");
    }

    private static void exerciseCalibratorRepair(TestContext c,ServerPlayerEntity player) {
        var world=c.getWorld();
        player.setPosition(Vec3d.ofBottomCenter(EXIT.south(5)));
        var survivor=world.getBlockEntity(ENTRY);
        c.assertTrue(survivor!=null && survivor.createNbt(world.getRegistryManager()).containsUuid("subspaceRoute")
                && !survivor.toInitialChunkDataNbt(world.getRegistryManager()).contains("subspaceRoute"),
                "the server persists the original anchor even after unlink");
        var tool=ModItems.SUBSPACE_CALIBRATOR;
        var previous=player.getMainHandStack();
        var hand=net.minecraft.util.Hand.MAIN_HAND;
        var stack=new ItemStack(tool);
        player.setStackInHand(hand,stack);
        try{
            for(int pass=0;pass<2;pass++){
                player.getItemCooldownManager().remove(tool);
                c.assertTrue(tool.use(world,player,hand).getResult().isAccepted() && player.isUsingItem(),
                        "survival pilot can initiate repair from the far side");
                for(int left=tool.getMaxUseTime(stack,player);left>0;left--)tool.usageTick(world,player,stack,left);
                // A late edit cancels the first attempt. Never remove a block to clear the aperture.
                if(pass==0)world.setBlockState(EXIT.east(),Blocks.STONE.getDefaultState(),Block.NOTIFY_LISTENERS);
                c.assertTrue(tool.finishUsing(stack,world,player)==stack && stack.getCount()==1,
                        "calibrator stays reusable");
                player.stopUsingItem();
                if(pass==0){
                    c.assertTrue(world.getBlockState(EXIT).isAir() && world.getBlockEntity(ENTRY)==survivor
                            && world.getBlockState(EXIT.east()).isOf(Blocks.STONE),"late obstruction leaves both ends intact");
                    world.setBlockState(EXIT.east(),Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS);
                }
            }
            var fresh=world.getBlockEntity(EXIT);
            tool.finishUsing(stack,world,player);
            c.assertTrue(fresh!=null && fresh==world.getBlockEntity(EXIT) && survivor==world.getBlockEntity(ENTRY)
                    && SubspaceSystem.chart(player).returnOpen(),"a finished hold cannot replay or replace the survivor");
        }finally{
            player.stopUsingItem();
            player.setStackInHand(hand,previous);
        }
    }

    private static int artifacts(ServerPlayerEntity player) {
        return player.getInventory().count(ModItems.SECOND_ARTIFACT);
    }

    private static void interact(TestContext c,ServerPlayerEntity player,BlockPos pos,Direction face,Block expected) {
        var world=player.getServerWorld();
        var state=world.getBlockState(pos);
        c.assertTrue(state.isOf(expected),"expected the generated interaction block at "+pos);
        player.setPosition(Vec3d.ofBottomCenter(pos.offset(face)));
        var point=Vec3d.ofCenter(pos).add(Vec3d.of(face.getVector()).multiply(.5));
        state.onUse(world,player,new BlockHitResult(point,face,pos,false));
    }

    private record Participant(ServerPlayerEntity player,EmbeddedChannel channel) implements AutoCloseable {
        @Override public void close() {
            try { player.getServer().getPlayerManager().remove(player); }
            finally { player.discard(); channel.finishAndReleaseAll(); }
        }
    }

    // TestContext's creative mock overrides isCreative even after a Survival mode switch.
    private static Participant connect(ServerWorld world,UUID id,boolean fresh) {
        var data=ConnectedClientData.createDefault(new GameProfile(id,"subspace-visitor"),false);
        var player=new ServerPlayerEntity(world.getServer(),world,data.gameProfile(),data.syncedOptions());
        var connection=new ClientConnection(NetworkSide.SERVERBOUND);
        var participant=new Participant(player,new EmbeddedChannel(connection));
        try {
            world.getServer().getPlayerManager().onPlayerConnect(connection,player,data);
            if(!fresh)return participant;
            player.changeGameMode(GameMode.SURVIVAL);
            player.getInventory().clear();
            DescentPlayerData.get(player).setEnabled(false);
            player.setNoGravity(true);
            player.setPosition(Vec3d.ofBottomCenter(ENTRY.north(6)));
            return participant;
        } catch (Throwable failure) {
            participant.close();
            throw failure;
        }
    }
}
