package com.terminaldetector.drmd;

import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.RubblePile;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyBlockInteraction;
import com.terminaldetector.drmd.world.contraption.FragmentCarry;
import com.terminaldetector.drmd.world.micro.BlockDamage;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import net.minecraft.nbt.NbtCompound;
import com.terminaldetector.drmd.world.micro.MicroStore;
import com.terminaldetector.drmd.world.micro.RubbleRecovery;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.world.GameMode;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.gametest.GameTestPrefix;

import java.util.List;

@GameTestPrefix("drmd.supportlossgametests")
public final class RubbleGameTests {
    private static BlockBodyEntity drop(ServerWorld world, BlockPos at, double height, long mask) {
        var cell = new BlockBodyEntity.Cell(BlockPos.ORIGIN, Blocks.BRICKS.getDefaultState(),
                new CellSnapshot(mask, 10, 73));
        var body = BlockBodyEntity.createLocal(world, List.of(cell), Vec3d.of(at).add(0, height, 0));
        body.setPhysicsGravity(true);
        return body;
    }

    @GameTest(templateName=ForgeGameTests.EMPTY_STRUCTURE,batchId="hyrender-rockfall",tickLimit=300)
    public void aFinalRockCutReleasesOnlyRemainingCobble(TestContext c) {
        var world = c.getWorld();
        var at = c.getAbsolutePos(new BlockPos(608256,141,65000));
        var chunks = new AiFixtureChunks(world,at,1);
        c.runAtEveryTick(() -> {
            if (!chunks.entityTicking(at)) return;
            var area = new Box(at).expand(3);
            var drops = world.getGameRules().get(net.minecraft.world.GameRules.DO_TILE_DROPS);
            var grief = world.getGameRules().get(net.minecraft.world.GameRules.DO_MOB_GRIEFING);
            boolean oldDrops = drops.get(), oldGrief = grief.get();
            try {
                drops.set(true,world.getServer());
                grief.set(true,world.getServer());
                var stone = Blocks.STONE.getDefaultState();
                world.setBlockState(at,stone,2);
                var remnant = CarvedBlock.replace(world,at,stone,0xFFFFL);
                c.assertTrue(remnant != null && remnant.organic(),"natural stone remnant");
                c.assertTrue(BlockDamage.hit(world,at,Vec3d.ofCenter(at).add(0,-.375,0),500)
                        && world.getBlockState(at).isAir(),"cut removes last layer");
                var bodies = world.getEntitiesByClass(BlockBodyEntity.class,area,Entity::isAlive);
                c.assertTrue(bodies.size()==1 && bodies.getFirst().getLocalBlock(BlockPos.ORIGIN).isOf(Blocks.COBBLESTONE)
                        && Long.bitCount(bodies.getFirst().localCut(BlockPos.ORIGIN).mask())==16
                        && world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive).isEmpty(),
                        "last layer becomes 16/64 of cobblestone without a second drop");
                System.out.println("HYRENDER_ROCK_RUBBLE_PASS volume=16/64 cobblestone=true");
            } finally {
                drops.set(oldDrops,world.getServer());
                grief.set(oldGrief,world.getServer());
                for(var body:world.getEntitiesByClass(BlockBodyEntity.class,area,Entity::isAlive))body.discard();
                world.setBlockState(at,Blocks.AIR.getDefaultState(),2);
                chunks.close();
            }
            c.complete();
        });
    }

    @GameTest(templateName=ForgeGameTests.EMPTY_STRUCTURE,batchId="hyrender-rubble-physical",tickLimit=300)
    public void masonryChipsBecomeRecoverablePhysicalRubble(TestContext c) {
        var world = c.getWorld();
        var at = c.getAbsolutePos(new BlockPos(608128,141,65000));
        var chunks = new AiFixtureChunks(world,at,1);
        c.runAtEveryTick(() -> {
            if (!chunks.entityTicking(at)) return;
            var player = c.createMockCreativeServerPlayerInWorld();
            var area = new Box(at).expand(3);
            var drops = world.getGameRules().get(net.minecraft.world.GameRules.DO_TILE_DROPS);
            var grief = world.getGameRules().get(net.minecraft.world.GameRules.DO_MOB_GRIEFING);
            boolean oldDrops = drops.get(), oldGrief = grief.get();
            try {
                drops.set(true,world.getServer());
                grief.set(true,world.getServer());
                player.changeGameMode(GameMode.SURVIVAL);
                player.setPosition(Vec3d.ofCenter(at).add(0,0,-2.5));
                player.setStackInHand(Hand.MAIN_HAND,new ItemStack(Items.IRON_PICKAXE));
                world.setBlockState(at.down(),Blocks.BEDROCK.getDefaultState(),2);
                world.setBlockState(at,Blocks.BRICKS.getDefaultState(),2);
                BlockDamage.hit(world,at,Vec3d.ofCenter(at).add(.5,0,0),12);
                c.assertTrue(world.getBlockEntity(at) instanceof CarvedBlockEntity,"real hit carves the wall");
                var wall = (CarvedBlockEntity)world.getBlockEntity(at);
                int lost = 64 - Long.bitCount(wall.mask());
                var chips = world.getEntitiesByClass(BlockBodyEntity.class,area,Entity::isAlive);
                c.assertTrue(lost > 0 && chips.size()==1
                        && Long.bitCount(chips.getFirst().localCut(BlockPos.ORIGIN).mask())==lost,
                        "only the removed quarters leave the wall");
                c.assertTrue(player.interactionManager.tryBreakBlock(at) && world.getBlockState(at).isAir(),
                        "ordinary survival mining removes the remnant");
                var bodies = world.getEntitiesByClass(BlockBodyEntity.class,area,Entity::isAlive);
                int volume = 0;
                for (var body : bodies) {
                    var cut = body.localCut(BlockPos.ORIGIN);
                    c.assertTrue(body.physicsGravity() && body.getLocalBlock(BlockPos.ORIGIN).isOf(Blocks.BRICKS)
                            && cut != null && RubblePile.canRelocate(cut.mask(),body.shapeRevision(),
                            body.getCommandTags().contains(RubbleRecovery.MOVING_TAG)),
                            "a real recoverable loose brick fragment");
                    volume += Long.bitCount(cut.mask());
                }
                c.assertTrue(volume==64 && bodies.size()<=3
                        && world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive).isEmpty(),
                        "the chip and the remaining wall own exactly one brick without duplicated loot");
                System.out.println("HYRENDER_PHYSICAL_RUBBLE_PASS chipped="+lost+" recovered="+volume);
            } finally {
                drops.set(oldDrops,world.getServer());
                grief.set(oldGrief,world.getServer());
                for (var body : world.getEntitiesByClass(BlockBodyEntity.class,area,Entity::isAlive)) body.discard();
                for (var item : world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive)) item.discard();
                world.setBlockState(at,Blocks.AIR.getDefaultState(),2);
                world.setBlockState(at.down(),Blocks.AIR.getDefaultState(),2);
                player.discard();
                chunks.close();
            }
            c.complete();
        });
    }

    @GameTest(templateName=ForgeGameTests.EMPTY_STRUCTURE, batchId="hyrender-rubble-carry", tickLimit=300)
    public void emptyHandsLiftOnlyLooseMaterialAndRestoreItsReceipt(TestContext c) {
        var world = c.getWorld();
        var at = c.getAbsolutePos(new BlockPos(608032,141,65000));
        var chunks = new AiFixtureChunks(world,at,1);
        var material = Blocks.BRICKS.getDefaultState();
        var cut = new CellSnapshot(RubblePile.combine(0,0xffffL),23,92);
        c.runAtEveryTick(() -> {
            if (!chunks.entityTicking(at)) return;
            var player = c.createMockCreativeServerPlayerInWorld();
            var area = new Box(at).expand(1);
            try {
                player.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
                DescentPlayerData.get(player).setEnabled(false);
                player.setSneaking(true);
                player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,net.minecraft.item.ItemStack.EMPTY);
                player.setStackInHand(net.minecraft.util.Hand.OFF_HAND,net.minecraft.item.ItemStack.EMPTY);
                player.setPosition(Vec3d.of(at).add(.5,.125+player.getY()-player.getEyeY(),-2));
                player.setYaw(0);
                player.setPitch(0);
                world.setBlockState(at.down(),Blocks.BEDROCK.getDefaultState(),2);
                c.assertTrue(CarvedBlock.restoreRigid(world,at,material,cut),"real rigid owner");
                c.assertTrue(!FragmentCarry.liftRubble(player,at),"a matching carved shape alone is not loose");
                var original = (CarvedBlockEntity)world.getBlockEntity(at);
                c.assertTrue(original.markRubble(world,cut),"loose provenance admitted");
                player.setYaw(180);
                c.assertTrue(!FragmentCarry.liftRubble(player,at),"cannot lift behind the player's back");
                player.setYaw(0);
                c.assertTrue(FragmentCarry.liftRubble(player,at),"real line of sight lifts the sleeping pile");
                var bodies = world.getEntitiesByClass(BlockBodyEntity.class,area,Entity::isAlive);
                c.assertTrue(world.getBlockState(at).isAir() && bodies.size()==1,"one physical owner");
                var body = bodies.getFirst();
                c.assertTrue(FragmentCarry.held(body.getUuid()) && cut.equals(body.localCut(BlockPos.ORIGIN)),
                        "grip takes the original material and receipt");
                var land = new BodyBlockInteraction.Edit(body.getUuid(),body.shapeRevision(),
                        BlockPos.ORIGIN,BodyBlockInteraction.SET_DOWN);
                c.assertTrue(BodyBlockInteraction.receive(player,land),"supported crouch release");
                c.assertTrue(body.isRemoved() && world.getBlockEntity(at) instanceof CarvedBlockEntity pile
                        && pile.rubble() && cut.equals(pile.geometry()) && pile.source()==material
                        && world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive).isEmpty(),
                        "settled pile stays reusable without duplicate loot");
                System.out.println("HYRENDER_RUBBLE_CARRY_PASS volume=16/64 receipt=true drops=0");
            } finally {
                for (var body : world.getEntitiesByClass(BlockBodyEntity.class,area,Entity::isAlive)) {
                    BodyBlockInteraction.receive(player,new BodyBlockInteraction.Edit(body.getUuid(),
                            body.shapeRevision(),BlockPos.ORIGIN,BodyBlockInteraction.RELEASE));
                    body.discard();
                }
                player.discard();
                chunks.close();
            }
            c.complete();
        });
    }

    @GameTest(templateName=ForgeGameTests.EMPTY_STRUCTURE,batchId="hyrender-rubble-harvest",tickLimit=300)
    public void harvestingThreeHalvesReturnsOneMatchingBlockWithoutDuplicateLoot(TestContext c) {
        var world = c.getWorld();
        var at = c.getAbsolutePos(new BlockPos(608048,141,65000));
        var chunks = new AiFixtureChunks(world,at,1);
        var half = new CellSnapshot(RubblePile.combine(0,0xffffffffL),22,91);
        c.runAtEveryTick(() -> {
            if (!chunks.entityTicking(at)) return;
            var player = c.createMockCreativeServerPlayerInWorld();
            var area = new Box(at).expand(2);
            var rule = world.getGameRules().get(net.minecraft.world.GameRules.DO_TILE_DROPS);
            boolean original = rule.get();
            try {
                rule.set(true,world.getServer());
                player.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
                player.setPosition(Vec3d.ofCenter(at).add(0,0,-2.5));
                player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,net.minecraft.item.ItemStack.EMPTY);
                world.setBlockState(at.down(),Blocks.BEDROCK.getDefaultState(),2);
                for (int i=0; i<3; i++) {
                    var material = (i==1 ? Blocks.OAK_PLANKS : Blocks.BRICKS).getDefaultState();
                    c.assertTrue(CarvedBlock.restoreRigid(world,at,material,half)
                            && world.getBlockEntity(at) instanceof CarvedBlockEntity pile && pile.markRubble(world,half),
                            "a real half-block of loose material");
                    if (i==2) player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND,
                            new net.minecraft.item.ItemStack(net.minecraft.item.Items.IRON_PICKAXE));
                    c.assertTrue(player.interactionManager.tryBreakBlock(at) && world.getBlockState(at).isAir(),
                            "ordinary player break consumes the heap");
                    var loot = world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive);
                    if (i<2) c.assertTrue(loot.isEmpty(),"incomplete balances of different materials cannot combine");
                    else c.assertTrue(loot.size()==1 && loot.getFirst().getStack().isOf(Blocks.BRICKS.asItem())
                            && loot.getFirst().getStack().getCount()==1,"two matching halves yield one block");
                }
                System.out.println("HYRENDER_RUBBLE_HARVEST_PASS brick=64/64 wood=32/64 items=1");
            } finally {
                rule.set(original,world.getServer());
                for (var item : world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive)) item.discard();
                player.discard();
                chunks.close();
            }
            c.complete();
        });
    }

    @GameTest(templateName=ForgeGameTests.EMPTY_STRUCTURE,batchId="hyrender-rubble-moving-harvest",tickLimit=400)
    public void liftedAndSettledHalvesShareOneMaterialBalance(TestContext c) {
        var world = c.getWorld();
        var at = c.getAbsolutePos(new BlockPos(608064,141,65000));
        var chunks = new AiFixtureChunks(world,at,1);
        var area = new Box(at).expand(3);
        var rule = world.getGameRules().get(net.minecraft.world.GameRules.DO_TILE_DROPS);
        boolean original = rule.get();
        var cut = new CellSnapshot(RubblePile.combine(0,0xffffffffL),22,91);
        var material = Blocks.BRICKS.getDefaultState();
        class Harvest {
            ServerPlayerEntity player;
            BlockBodyEntity body;
            BodyBlockInteraction.Edit mine;
            RubbleRecovery replay;
            long start;

            void heap() {
                c.assertTrue(CarvedBlock.restoreRigid(world,at,material,cut)
                        && world.getBlockEntity(at) instanceof CarvedBlockEntity pile && pile.markRubble(world,cut),
                        "a real half heap");
            }

            void begin() {
                rule.set(true,world.getServer());
                player = c.createMockCreativeServerPlayerInWorld();
                player.changeGameMode(GameMode.SURVIVAL);
                DescentPlayerData.get(player).setEnabled(false);
                player.setNoGravity(true);
                player.setStackInHand(Hand.MAIN_HAND,ItemStack.EMPTY);
                player.setStackInHand(Hand.OFF_HAND,ItemStack.EMPTY);
                player.setPosition(Vec3d.of(at).add(.5,.125+player.getY()-player.getEyeY(),-2));
                player.setYaw(0);
                player.setPitch(0);
                world.setBlockState(at.down(),Blocks.BEDROCK.getDefaultState(),2);
                heap();
                c.assertTrue(player.interactionManager.tryBreakBlock(at) && world.getBlockState(at).isAir(),
                        "bare hands collect the first stationary half");
                heap();
                player.setSneaking(true);
                c.assertTrue(FragmentCarry.liftRubble(player,at),"lift second half without mining");
                body = world.getEntitiesByClass(BlockBodyEntity.class,area,Entity::isAlive).getFirst();
                long revision = body.shapeRevision();
                c.assertTrue(BodyBlockInteraction.receive(player,new BodyBlockInteraction.Edit(body.getUuid(),
                        revision,BlockPos.ORIGIN,BodyBlockInteraction.RELEASE)),"release loose body");
                player.setSneaking(false);
                // This ordinary slow tool can take longer than the automatic
                // settlement deadline. Continued mining must retain its owner.
                player.setStackInHand(Hand.MAIN_HAND,new ItemStack(Items.WOODEN_PICKAXE));
                mine = new BodyBlockInteraction.Edit(body.getUuid(),revision,BlockPos.ORIGIN,BodyBlockInteraction.MINE);
                replay = RubbleRecovery.captureMoving(player,body,BlockPos.ORIGIN,revision);
                c.assertTrue(replay!=null && replay.redeem(world,at).isEmpty()
                        && RubbleRecovery.captureMoving(player,body,BlockPos.ORIGIN,revision+1)==null
                        && world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive).isEmpty(),
                        "neither a live body nor a stale edit pays out");
                start = world.getTime();
            }

            void tick() {
                try {
                    if (!chunks.entityTicking(at)) return;
                    if (player==null) { begin(); return; }
                    c.assertTrue(world.getTime()-start<220,"continued mining must complete even across the settlement deadline");
                    if (!body.isRemoved()) {
                        c.assertTrue(BodyBlockInteraction.receive(player,mine),"real mining ray still sees the lifted heap");
                        BodyBlockInteraction.tick(player);
                        if (!body.isRemoved()) return;
                    }
                    c.assertTrue(body.cells().isEmpty() && player.getMainHandStack().getDamage()==1
                            && !BodyBlockInteraction.receive(player,mine) && replay.redeem(world,at).isEmpty(),
                            "a consumed body cannot be mined or redeemed twice");
                    var loot = world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive);
                    c.assertTrue(loot.size()==1 && loot.getFirst().getStack().isOf(Items.BRICKS)
                            && loot.getFirst().getStack().getCount()==1,"one ordinary payout for 32+32 occupied cells");
                    heap();
                    c.assertTrue(player.interactionManager.tryBreakBlock(at)
                            && world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive).size()==1,
                            "replay did not add a hidden half to the next balance");
                    System.out.println("HYRENDER_RUBBLE_MOVING_HARVEST_PASS settled=32 moving=32 items=1 replay=false ticks="+(world.getTime()-start));
                    close();
                    c.complete();
                } catch (Throwable failure) { close(); throw failure; }
            }

            void close() {
                rule.set(original,world.getServer());
                for (var item : world.getEntitiesByClass(ItemEntity.class,area,Entity::isAlive)) item.discard();
                if (body!=null) body.discard();
                if (player!=null) player.discard();
                chunks.close();
            }
        }
        var harvest = new Harvest();
        c.runAtEveryTick(harvest::tick);
    }

    @GameTest(templateName=ForgeGameTests.EMPTY_STRUCTURE, batchId="hyrender-rubble-resettle", tickLimit=1650)
    public void fullPileSleepsAgainAfterLosingItsSupport(TestContext c) {
        var world = c.getWorld();
        var at = new BlockPos(-9, 251, 1536120);
        var area = new Box(at).expand(3);
        var chunks = AiFixtureChunks.request(world, at, 1);
        var material = Blocks.BRICKS.getDefaultState();
        var cut = new CellSnapshot(RubblePile.combine(RubblePile.combine(0, 0xffffL), 0xffffffffL), 20, 80);
        var falling = new BlockBodyEntity[1];
        long[] start = {-1};
        c.runAtEveryTick(() -> {
            try {
                world.resetIdleTimeout();
                c.assertTrue(c.getTick() < 1640, "waiting for full pile to resettle");
                if (!chunks.entityTicking(at)) return;
                if (start[0] < 0) {
                    // A flat landing pad keeps this a provenance test independent of rolling off a crest.
                    for (int x=-1; x<=1; x++) for (int z=-1; z<=1; z++)
                        world.setBlockState(at.add(x, -2, z), Blocks.BEDROCK.getDefaultState(), 2);
                    world.setBlockState(at.down(), Blocks.BEDROCK.getDefaultState(), 2);
                    c.assertTrue(CarvedBlock.restoreRigid(world, at, material, cut)
                            && world.getBlockEntity(at) instanceof CarvedBlockEntity pile
                            && pile.markRubble(world, cut), "initial full pile");
                    world.setBlockState(at.down(), Blocks.AIR.getDefaultState(), 3);
                    start[0] = world.getTime();
                    return;
                }
                c.assertTrue(world.getTime() - start[0] < 280, "full heap stayed mobile");
                if (falling[0] == null) {
                    if (!world.getBlockState(at).isAir()) return;
                    var bodies = world.getEntitiesByClass(BlockBodyEntity.class, area, Entity::isAlive);
                    c.assertTrue(bodies.size() == 1 && cut.equals(bodies.getFirst().localCut(BlockPos.ORIGIN)),
                            "full pile woke exactly once");
                    var body = falling[0] = bodies.getFirst();
                    // Reload both the body's geometry and the vanilla entity metadata in flight.
                    var saved = body.writeNbt(new NbtCompound());
                    body.getCommandTags().clear();
                    body.readNbt(saved);
                    return;
                }
                if (!falling[0].isRemoved()) return;
                c.assertTrue(world.getBlockEntity(at.down()) instanceof CarvedBlockEntity pile
                        && pile.rubble() && pile.source() == material && cut.equals(pile.geometry())
                        && MicroStore.get(world).mask(at.down()) == cut.mask()
                        && world.getEntitiesByClass(BlockBodyEntity.class, area, Entity::isAlive).isEmpty()
                        && world.getEntitiesByClass(ItemEntity.class, area, Entity::isAlive).isEmpty(),
                        "the original heap now owns the lower cell with no duplicate actor or drops");
                System.out.println("HYRENDER_RUBBLE_RESETTLE_PASS volume=48/64 receipt=true airborneReload=true drops=0");
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                for (var body : world.getEntitiesByClass(BlockBodyEntity.class, area, Entity::isAlive)) body.discard();
                chunks.close();
                throw failure;
            }
        });
    }

    @GameTest(templateName=ForgeGameTests.EMPTY_STRUCTURE, batchId="hyrender-rubble", tickLimit=1650)
    public void sleepingShardsMergePersistAndWakeWhenUnsupported(TestContext c) {
        var world = c.getWorld();
        var at = new BlockPos(-9, 251, 1536087);
        var area = new Box(at).expand(3);
        // The entire three-block observation box lies inside this column.
        // Keep its FULL halo, without eight unrelated entity-ticking leases.
        var chunks = AiFixtureChunks.request(world, at, 0);
        var falling = new BlockBodyEntity[2];
        long[] phase = {-1};
        c.runAtEveryTick(() -> {
            try {
                world.resetIdleTimeout();
                if (c.getTick() >= 1640) c.assertTrue(false,
                        "rubble timeout first="+(falling[0]!=null)+" second="+(falling[1]!=null)
                        +" phase="+phase[0]+" "+chunks.readiness(at));
                if (!chunks.entityTicking(at)) return;
                if (falling[0] == null) {
                    world.setBlockState(at.down(), Blocks.BEDROCK.getDefaultState(), 2);
                    falling[0] = drop(world, at, .01, 0xffffL);
                    phase[0] = world.getTime();
                    return;
                }
                long elapsed = world.getTime() - phase[0];
                if (phase[0] >= 0 && elapsed > 180) {
                    var stuck = falling[1] == null ? falling[0] : falling[1];
                    c.assertTrue(false,"Shard " + (falling[1] == null ? 1 : 2) + " remained mobile at " + stuck.physicsCentre() + " v="
                            + stuck.physicsVelocity() + " spin=" + stuck.physicsAngularVelocity());
                }
                if (falling[1] == null) {
                    if (!falling[0].isRemoved()) return;
                    c.assertTrue(elapsed >= 39 && world.getBlockEntity(at) instanceof CarvedBlockEntity pile
                            && pile.rubble() && pile.mask() == RubblePile.combine(0, 0xffffL), "first settled pile");
                    falling[1] = drop(world, at, .51, 0x660L);
                    phase[0] = world.getTime();
                    return;
                }
                long expected = RubblePile.combine(RubblePile.combine(0, 0xffffL), 0x660L);
                if (phase[0] >= 0) {
                    if (!falling[1].isRemoved()) return;
                    var pile = (CarvedBlockEntity) world.getBlockEntity(at);
                    c.assertTrue(pile != null && pile.rubble() && pile.mask() == expected
                            && MicroStore.get(world).mask(at) == expected, "one owner for all twenty quarter cells");
                    var state = world.getBlockState(at);
                    var saved = pile.createNbt(world.getRegistryManager());
                    world.setBlockState(at, Blocks.AIR.getDefaultState(), 2);
                    world.setBlockState(at, state, 2);
                    var loaded = (CarvedBlockEntity) world.getBlockEntity(at);
                    loaded.read(saved, world.getRegistryManager());
                    c.assertTrue(loaded.rubble() && loaded.mask() == expected && loaded.source().isOf(Blocks.BRICKS)
                            && !loaded.appendRubble(world, pile.geometry(), loaded.source(), 1)
                            && !loaded.appendRubble(world, loaded.geometry(), Blocks.STONE.getDefaultState(), 1),
                            "reload keeps material and rejects stale and mixed appends");
                    var shape = state.getCollisionShape(world, at);
                    c.assertTrue(Math.abs(shape.getBoundingBox().maxY - .5) < 1e-6, "half-height crest");
                    world.setBlockState(at.down(), Blocks.AIR.getDefaultState(), 3);
                    phase[0] = -1;
                    return;
                }
                if (!world.getBlockState(at).isAir()) return;
                var bodies = world.getEntitiesByClass(BlockBodyEntity.class, area, Entity::isAlive);
                c.assertTrue(bodies.size() == 1 && bodies.getFirst().localCut(BlockPos.ORIGIN).mask() == expected
                        && Math.abs(bodies.getFirst().physicsMass() - 20.0/64) < 1e-8
                        && world.getEntitiesByClass(ItemEntity.class, area, Entity::isAlive).isEmpty(),
                        "support loss returns the pile to one body without drops");
                System.out.println("HYRENDER_RUBBLE_PASS merged=20/64 collision=true reload=true wake=true drops=0");
                bodies.getFirst().discard();
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                for (var body : world.getEntitiesByClass(BlockBodyEntity.class, area, Entity::isAlive)) body.discard();
                chunks.close();
                throw failure;
            }
        });
    }
}
