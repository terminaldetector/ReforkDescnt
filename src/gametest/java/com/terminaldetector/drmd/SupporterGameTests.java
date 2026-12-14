package com.terminaldetector.drmd;

import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.SupporterEntity;
import com.terminaldetector.drmd.entity.SupporterFlare;
import com.terminaldetector.drmd.entity.SupporterService;
import com.terminaldetector.drmd.entity.SupporterRoute;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.subspace.SubspaceSystem;
import com.terminaldetector.drmd.world.subspace.SubspaceCache;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.LightType;
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class SupporterGameTests {
    /** Executed with a real open expedition and an entered Survival pilot. */
    static void checkExpeditionGuide(TestContext c,ServerPlayerEntity pilot,BlockPos gate,BlockPos energy) {
        c.assertTrue(SupporterService.action(pilot,8) && (SupporterService.flags(pilot)&37)==37,
                "guide to objective deploys the helper with a server-owned route");
        c.assertTrue(SupporterService.action(pilot,5),"dismiss the guide");
        c.assertTrue(SupporterService.action(pilot,2) && (SupporterService.flags(pilot)&37)==5,
                "return order is distinct from the objective order");
        c.assertTrue(SupporterService.action(pilot,5),"release the second route");
        var chart=SubspaceSystem.chart(pilot);
        c.assertTrue(chart!=null && chart.cache()!=null,"loaded cache in the entered pilot's chart");
        var cache=chart.cache();
        var stock=c.getWorld().getBlockEntity(cache);
        c.assertTrue(stock instanceof SubspaceCache.Storage box && !box.isEmpty(),
                "a cache order points at physical storage");
        var before=SubspaceSystem.view(pilot);
        c.assertTrue(SupporterService.action(pilot,9) && (SupporterService.flags(pilot)&101)==69,
                "cache order deploys a guide distinct from objective and exit orders");
        c.assertTrue(SupporterService.action(pilot,5),"release the cache route");
        c.assertTrue(chart.liveWalls()==7 && chart.scannedWalls()==0 && chart.alcove().equals(gate.add(10,0,28)),
                "all three real walls are available and no survey is granted by entry");
        c.assertTrue(SupporterService.action(pilot,10),"a guide can be called from the mirror chart");
        c.assertTrue(SupporterService.action(pilot,5),"release the mirror route");
        // Three searches plus one replan exhaust the per-world tick budget.
        for(var order:SupporterRoute.Order.values()) {
            if(order!=SupporterRoute.Order.MIRRORS) checkRoute(c,pilot,gate,energy,order);
        }
        c.assertTrue(before.equals(SubspaceSystem.view(pilot)) && stock==c.getWorld().getBlockEntity(cache)
                        && !((SubspaceCache.Storage)stock).isEmpty(),
                "showing the cache must not change the mission or take shared supplies");
        System.out.println("SUPPORTER_EXPEDITION_PASS route=objective,return autoDeploy=true cacheRoute=true blockedApproachRerouted=true");
    }

    static void checkRoute(TestContext c,ServerPlayerEntity pilot,BlockPos gate,BlockPos energy,SupporterRoute.Order order) {
        var chart=SubspaceSystem.chart(pilot);
        var cache=chart.cache();
        var target=switch(order){
            case EXIT -> gate.south(2);
            case OBJECTIVE -> energy;
            case CACHE -> cache;
            case MIRRORS -> chart.alcove();
        };
        var at=Vec3d.ofCenter(switch(order){
            case EXIT -> gate.south(6);
            case OBJECTIVE -> energy.east(4);
            case CACHE -> cache.west(4);
            case MIRRORS -> chart.alcove().north(6);
        });
        var route=new SupporterRoute(c.getWorld(),at,pilot,order);
        int hops=0;
        // Shut the sightline after the last hop was planned. The old approach
        // remains occupiable, but the pilot can no longer see the energy node.
        var wall=energy.east();
        var original=c.getWorld().getBlockState(wall);
        var obscured=Vec3d.ofCenter(energy.east(2));
        boolean changed=false;
        try {
            for(int i=0;i<12 && !route.done() && !route.failed();i++) {
                if(order==SupporterRoute.Order.OBJECTIVE && !changed && at.equals(obscured)){
                    c.assertTrue(original.isAir() && c.getWorld().setBlockState(wall,Blocks.BEDROCK.getDefaultState(),2),
                            "late obstruction between energy panel and last waypoint");
                    changed=true;
                }
                var next=route.next(at);
                if(next!=null){at=next;hops++;}
            }
            if(order==SupporterRoute.Order.OBJECTIVE)
                c.assertTrue(changed && !at.equals(obscured),"guide finds a visible side after the sightline closes");
        } finally {
            if(changed)c.getWorld().setBlockState(wall,original,2);
        }
        c.assertTrue(route.expedition() && route.done() && hops>1 && !route.trailOnly()
                && at.squaredDistanceTo(Vec3d.ofCenter(target))<=(order==SupporterRoute.Order.OBJECTIVE?4:1),
                "expedition guide reaches "+target+" from the room, at "+at+" hops="+hops);
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "supporter-orders", tickLimit = 560)
    public void oneCompanionPlacesRealTorchAndOnlyDefendsWithModule(TestContext c) {
        var world = c.getWorld();
        // Do not share the scanner, fragment and flying tripod columns. Their
        // entities and physics continue ticking when another ticket brings them back.
        var at = new BlockPos(1417001,104,1417001);
        // Outside the placed torch's light radius, but within the player's 32-block aiming range.
        var wall = at.south(20).up();
        var hit = wall.north();
        var chunks = new AiFixtureChunks(world,at,2);
        c.runAtEveryTick(new Runnable() {
            ServerPlayerEntity owner;
            SupporterEntity companion;
            ZombieEntity zombie;
            int waiting, elapsed, search, launch, impact, expiry;
            boolean propagated, dimmed;
            float initialHealth;

            @Override public void run() {
                try {
                    world.resetIdleTimeout();
                    if (owner==null) {
                        if (!chunks.entityTicking(at,at.add(-8,0,-8),at.add(8,0,8),wall)) {
                            c.assertTrue(++waiting<90, "supporter fixture needs entity ticking");
                            return;
                        }
                        setup();
                        return;
                    }
                    elapsed++;
                    if (launch!=0) {
                        observeFlare();
                        return;
                    }
                    if(search!=0){
                        c.assertTrue(world.getBlockState(at.up(7)).isOf(Blocks.IRON_BLOCK), "roof must stay supported after the opening is cut");
                        if(companion.guiding()){
                            c.assertTrue(elapsed-search<155,"guide timed out at "+companion.getPos());
                            return;
                        }
                        c.assertTrue(companion.holding()&&world.isSkyVisible(companion.getBlockPos())
                            &&companion.getBlockPos().getX()==at.getX()+3 && companion.getBlockPos().getZ()==at.getZ(),
                            "guide reaches real opening in roof "+companion.getPos()+" at="+at+" offset="+companion.getBlockPos().subtract(at)
                            +" sky="+world.isSkyVisible(companion.getBlockPos())+" holding="+companion.holding()
                            +" owner="+owner.getPos()+" elapsed="+(elapsed-search)+" open="+world.isSkyVisible(at.east(3).up()));
                        aimAtWall();
                        return;
                    }
                    zombie.setTarget(owner);
                    c.assertTrue(companion.isAlive() && owner.isAlive(), "companion and owner survive the encounter");
                    if (elapsed<=50) {
                        c.assertTrue(!companion.upgraded() && zombie.getHealth()==initialHealth,
                                "unarmed supporter must remain passive, tick="+elapsed+" source="+zombie.getRecentDamageSource()
                                +" attacker="+zombie.getAttacker()+" pos="+zombie.getPos());
                        if (elapsed==50) {
                            c.assertTrue(companion.age>=45 && zombie.age>=45, "both actors really ticked during passive phase");
                            owner.getInventory().setStack(12,new ItemStack(ModItems.SUPPORTER_DEFENSE_MODULE));
                            c.assertTrue((SupporterService.flags(owner)&16)!=0, "inventory module enables defense");
                        }
                        return;
                    }
                    if (zombie.getHealth()==initialHealth) {
                        c.assertTrue(elapsed<155, "no defensive response to the owner's nearby attacker");
                        return;
                    }
                    c.assertTrue(zombie.getHealth()<initialHealth && zombie.getAttacker()==companion,
                            "damage attributed to the equipped companion");
                    c.assertTrue(owner.getInventory().count(ModItems.SUPPORTER_DEFENSE_MODULE)==1,
                            "equipped module remains a single inventory item");
                    owner.getInventory().setStack(12,ItemStack.EMPTY);
                    c.assertTrue((SupporterService.flags(owner)&16)==0, "removing module revokes defense");
                    zombie.discard();
                    world.setBlockState(at.east(3).up(7),Blocks.AIR.getDefaultState(),3);
                    search=elapsed;
                    c.assertTrue(SupporterService.action(owner,2),"search for daylight after defense");
                } catch (Throwable failure) {
                    close();
                    throw failure;
                }
            }

            private void aimAtWall() {
                // Place the test wall after the guide has completed the existing route.
                for (int x=-2;x<=2;x++) {
                    world.setBlockState(wall.add(x,-2,0),Blocks.BEDROCK.getDefaultState(),2);
                    for (int y=-1;y<=3;y++)
                        world.setBlockState(wall.add(x,y,0),Blocks.IRON_BLOCK.getDefaultState(),2);
                }
                var aim=Vec3d.ofCenter(wall).subtract(owner.getEyePos());
                owner.setYaw((float)Math.toDegrees(Math.atan2(-aim.x,aim.z)));
                owner.setPitch((float)Math.toDegrees(Math.atan2(-aim.y,aim.horizontalLength())));
                c.assertTrue(world.getBlockState(hit).isOf(Blocks.AIR) && world.getLightLevel(LightType.BLOCK,hit)==0,
                        "unlit face outside torch radius");
                launch=elapsed;
                c.assertTrue(SupporterService.action(owner,7), "companion accepts aimed light order");
                c.assertTrue(world.getBlockState(hit).isAir(), "light must travel from the companion to the wall");
            }

            private void observeFlare() {
                var state=world.getBlockState(hit);
                if (impact==0) {
                    if (!state.isOf(SupporterFlare.LIGHT)) {
                        c.assertTrue(elapsed-launch<24,"no light on the expected impact face "+hit+" state="+state);
                        return;
                    }
                    impact=elapsed;
                    c.assertTrue(impact-launch>=10,"twenty-block flight cannot arrive instantly");
                    c.assertTrue(state.getLuminance()==11, "full light on impact");
                }
                if (state.isOf(SupporterFlare.LIGHT)) {
                    c.assertTrue(expiry==0 && elapsed-impact<=SupporterFlare.LIFETIME+5,
                            "single flare expires on its scheduled tick");
                    c.assertTrue(state.getLuminance()>0 && state.getLuminance()<=11,
                            "temporary light stays below the snow melt threshold");
                    if (state.getLuminance()==6) dimmed=true;
                    // Wait for Minecraft's lighting engine, independently of the block's own emissive property.
                    if (world.getLightLevel(LightType.BLOCK,hit.north())>0) propagated=true;
                    return;
                }
                if (expiry==0) expiry=elapsed;
                c.assertTrue(propagated && dimmed && expiry-impact>=SupporterFlare.LIFETIME-1,
                        "flare lifecycle propagated="+propagated+" dimmed="+dimmed+" duration="+(expiry-impact));
                c.assertTrue(state.isOf(Blocks.AIR), "original air restored on expiry");
                if (world.getLightLevel(LightType.BLOCK,hit)!=0 || world.getLightLevel(LightType.BLOCK,hit.north())!=0) {
                    c.assertTrue(elapsed-expiry<40,"residual block light after the flare expired");
                    return;
                }
                for (var p : BlockPos.iterate(wall.add(-2,-1,0),wall.add(2,3,0)))
                    c.assertTrue(world.getBlockState(p).isOf(Blocks.IRON_BLOCK),"light must leave the entire wall intact");
                c.assertTrue(owner.getInventory().count(Items.TORCH)==2 && onlyCompanion()==companion,
                        "light order preserves torch inventory and companion identity");
                c.assertTrue(SupporterService.action(owner,5)&&SupporterService.flags(owner)==0
                        &&companion.isRemoved(),"dismiss clears the only companion");
                System.out.println("SUPPORTER_PASS oneOwner=true torches=1 passiveTicks=50 defenseTicks="+(search-50)
                        +" exitTicks="+(launch-search)+" flightTicks="+(impact-launch)+" lightTicks="+(expiry-impact));
                close();
                c.complete();
            }

            private void setup() {
                // A shaded deck excludes daylight damage during both halves of the comparison.
                for (var p : BlockPos.iterate(at.add(-8,-1,-8),at.add(8,-1,8))) {
                    world.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState(),2);
                    world.setBlockState(p.up(8),Blocks.IRON_BLOCK.getDefaultState(),2);
                }
                // Removing a roof tile is a real support-loss event in Expanded.
                // Keep the remaining roof attached to fixed piers throughout the route.
                for (int x:new int[]{-7,7}) for(int z:new int[]{-7,7}) for(int y=0;y<7;y++)
                    world.setBlockState(at.add(x,y,z),Blocks.BEDROCK.getDefaultState(),2);
                owner=c.createMockCreativeServerPlayerInWorld();
                owner.changeGameMode(GameMode.SURVIVAL);
                owner.getInventory().clear();
                owner.setPosition(Vec3d.ofBottomCenter(at));
                owner.setYaw(0);
                owner.setNoGravity(true);
                owner.setVelocity(Vec3d.ZERO);
                DescentPlayerData.get(owner).setEnabled(false);
                c.assertTrue(owner.interactionManager.getGameMode()==GameMode.SURVIVAL
                        && world.getEntity(owner.getUuid())==owner, "live Survival owner");
                c.assertTrue(!SupporterService.action(owner,9) && SupporterService.flags(owner)==0,
                        "cache orders cannot summon a guide outside an expedition");
                c.assertTrue(SupporterService.flags(owner)==0 && SupporterService.action(owner,0), "first summon");
                companion=onlyCompanion();
                c.assertTrue(SupporterService.action(owner,0) && onlyCompanion()==companion, "recall keeps identity");
                c.assertTrue((SupporterService.flags(owner)&17)==1, "active and unarmed by default");
                c.assertTrue(SupporterService.action(owner,3) && (SupporterService.flags(owner)&8)!=0, "hold");
                c.assertTrue(SupporterService.action(owner,4) && (SupporterService.flags(owner)&8)==0, "follow");
                int light=SupporterService.flags(owner)&2;
                c.assertTrue(SupporterService.action(owner,1) && (SupporterService.flags(owner)&2)!=light,
                        "automatic light toggle");
                if ((SupporterService.flags(owner)&2)!=0) SupporterService.action(owner,1);
                c.assertTrue(SupporterService.action(owner,2) && (SupporterService.flags(owner)&4)!=0
                        && !SupporterService.action(owner,2), "start a route and suppress duplicate search");
                c.assertTrue(SupporterService.action(owner,4) && (SupporterService.flags(owner)&4)==0,
                        "follow cancels the active route");
                owner.getInventory().setStack(0,new ItemStack(Items.APPLE,2));
                owner.getInventory().setStack(10,new ItemStack(Items.TORCH,3));
                c.assertTrue(SupporterService.action(owner,6), "manual light request accepted");
                c.assertTrue(!SupporterService.action(owner,6), "same-tick duplicate light suppressed");
                c.assertTrue(owner.getMainHandStack().isOf(Items.APPLE) && owner.getMainHandStack().getCount()==2,
                        "backpack placement restores held stack");
                int placed=0;
                for (var p : BlockPos.iterate(at.add(-8,0,-8),at.add(8,0,8)))
                    if (world.getBlockState(p).isOf(Blocks.TORCH)) placed++;
                c.assertTrue(placed==1 && owner.getInventory().count(Items.TORCH)==2,
                        "one torch transferred from the Survival inventory to the deck");
                zombie=EntityType.ZOMBIE.create(world);
                // Avoid a daylight ignition while the new roof is still propagating skylight.
                // A pumpkin has no armour points. Both phases still require actual health checks.
                zombie.equipStack(EquipmentSlot.HEAD,new ItemStack(Items.CARVED_PUMPKIN));
                zombie.setPersistent();
                zombie.setAiDisabled(true);
                zombie.setPosition(Vec3d.ofBottomCenter(at.west(2)));
                zombie.setTarget(owner);
                c.assertTrue(world.spawnEntity(zombie), "spawn nearby aggressor");
                initialHealth=zombie.getHealth();
            }

            private SupporterEntity onlyCompanion() {
                var bots=world.getEntitiesByClass(SupporterEntity.class,new Box(at).expand(20),e->e.isAlive());
                c.assertTrue(bots.size()==1 && bots.getFirst().getType()==ModEntities.SUPPORTER,
                        "exactly one real companion");
                return bots.getFirst();
            }

            private void close() {
                if (zombie!=null) zombie.discard();
                if (companion!=null) companion.discard();
                if (owner!=null) owner.discard();
                chunks.close();
            }
        });
    }
}
