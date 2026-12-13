package com.terminaldetector.drmd;

import com.terminaldetector.drmd.entity.ModEntities;
import com.terminaldetector.drmd.entity.SupporterEntity;
import com.terminaldetector.drmd.entity.SupporterService;
import com.terminaldetector.drmd.weapon.items.ModItems;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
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
import net.minecraftforge.gametest.GameTestPrefix;

import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

@GameTestPrefix("drmd.supportlossgametests")
public final class SupporterGameTests {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "supporter-orders", tickLimit = 280)
    public void oneCompanionPlacesRealTorchAndOnlyDefendsWithModule(TestContext c) {
        var world = c.getWorld();
        var at = c.getAbsolutePos(new BlockPos(608000,164,65000));
        var chunks = new AiFixtureChunks(world,at,1);
        c.runAtEveryTick(new Runnable() {
            ServerPlayerEntity owner;
            SupporterEntity companion;
            ZombieEntity zombie;
            int waiting, elapsed, search;
            float initialHealth;

            @Override public void run() {
                try {
                    world.resetIdleTimeout();
                    if (owner==null) {
                        if (!chunks.entityTicking(at,at.add(-8,0,-8),at.add(8,0,8))) {
                            c.assertTrue(++waiting<90, "supporter fixture needs entity ticking");
                            return;
                        }
                        setup();
                        return;
                    }
                    elapsed++;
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
                        c.assertTrue(SupporterService.action(owner,5)&&SupporterService.flags(owner)==0
                            &&companion.isRemoved(),"dismiss clears the only companion");
                        System.out.println("SUPPORTER_PASS oneOwner=true torches=1 passiveTicks=50 defenseTicks="+(search-50)+" exitTicks="+(elapsed-search));
                        close();c.complete();return;
                    }
                    zombie.setTarget(owner);
                    c.assertTrue(companion.isAlive() && owner.isAlive(), "companion and owner survive the encounter");
                    if (elapsed<=50) {
                        c.assertTrue(zombie.getHealth()==initialHealth, "unarmed supporter must remain passive");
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
