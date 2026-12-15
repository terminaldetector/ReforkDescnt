package com.terminaldetector.drmd;

import com.mojang.authlib.GameProfile;
import com.terminaldetector.drmd.entity.ModWorldBlocks;
import com.terminaldetector.drmd.inventory.FlightCargo;
import com.terminaldetector.drmd.physics.PhysicsProfile;
import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.pickup.LootField;
import com.terminaldetector.drmd.weapon.core.DamageClass;
import com.terminaldetector.drmd.weapon.fx.WeaponFx;
import com.terminaldetector.drmd.world.engineer.HeavyDrillDrops;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.world.micro.TunnelCarving;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;
import java.util.ArrayList;
import java.util.UUID;

@GameTestPrefix("drmd.drillsafetygametests")
public final class DrillSafetyGameTests {
    @GameTest(templateName = "drmd:collapse_lab")
    public void poweredDrillStoresAcceptedLootAndDropsOnlyOverflow(TestContext context) {
        var world = context.getWorld();
        var rig = context.getAbsolutePos(new BlockPos(12, 9, 12));
        var target = rig.down();
        var outlet = rig.up();
        var area = new Box(target).expand(4);
        var rule = world.getGameRules().get(GameRules.DO_TILE_DROPS);
        boolean previous = rule.get();
        try {
            world.setBlockState(rig.east(), Blocks.REDSTONE_BLOCK.getDefaultState());
            world.setBlockState(rig, ModWorldBlocks.DRILL_RIG.getDefaultState());
            world.setBlockState(outlet, Blocks.BARREL.getDefaultState());
            var barrel = (net.minecraft.block.entity.BarrelBlockEntity)world.getBlockEntity(outlet);
            int limit = barrel.getMaxCount(new ItemStack(Items.DIRT));
            var active = world.getBlockState(rig);
            context.assertTrue(active.get(com.terminaldetector.drmd.world.engineer.DrillRigBlock.ACTIVE), "redstone powers the rig");
            for (int pass = 0; pass < 3; pass++) {
                rule.set(pass != 2, world.getServer());
                barrel.clear();
                if (pass == 1) {
                    for (int i = 1; i < barrel.size(); i++) barrel.setStack(i, new ItemStack(Items.STONE, limit));
                    barrel.setStack(0, new ItemStack(Items.DIRT, limit-1));
                }
                BlockPos.iterate(target.add(-1, 0, -1), target.add(1, 0, 1))
                        .forEach(p -> world.setBlockState(p, Blocks.DIRT.getDefaultState()));
                active.scheduledTick(world, rig, world.getRandom());
                var drops = world.getEntitiesByClass(ItemEntity.class, area, e -> e.getStack().isOf(Items.DIRT));
                int loose = drops.stream().mapToInt(e -> e.getStack().getCount()).sum();
                int stored = barrel.count(Items.DIRT);
                context.assertTrue(drops.size() <= 1, "a 3x3 pulse publishes a single stack of matching overflow");
                context.assertTrue(world.getBlockState(target).isAir(), "only a successful cut supplies the output");
                int expectedStored = pass == 0 ? 9 : pass == 1 ? limit : 0;
                context.assertTrue(stored == expectedStored && loose == (pass == 1 ? 8 : 0),
                        "inventory + overflow for pass " + pass + ": " + stored + " stored / " + loose + " loose");
                var reload = new net.minecraft.block.entity.BarrelBlockEntity(outlet, world.getBlockState(outlet));
                reload.read(barrel.createNbt(world.getRegistryManager()), world.getRegistryManager());
                context.assertTrue(reload.count(Items.DIRT) == stored, "receiver NBT owns the accepted stock");
                drops.forEach(ItemEntity::discard);
            }
        } finally {
            rule.set(previous, world.getServer());
            var receiver = world.getBlockEntity(outlet);
            if (receiver instanceof net.minecraft.inventory.Inventory inventory) inventory.clear();
            world.removeBlock(rig, false);
        }
        context.complete();
    }

    @GameTest(templateName="drmd:collapse_lab")
    public void blastPacksNativeLootBeforeSpawnAndHonorsTileDrops(TestContext context) {
        var world = context.getWorld();
        var center = context.getAbsolutePos(new BlockPos(12,8,12));
        var positions = BlockPos.stream(center.add(-2,-2,-2), center.add(1,1,1))
            .map(BlockPos::toImmutable).toList();
        var area = new Box(center).expand(6);
        var profile = PhysicsProfileState.get(world);
        var originalProfile = profile.profile();
        var rule = world.getGameRules().get(GameRules.DO_TILE_DROPS);
        boolean originalDrops = rule.get();
        try {
            profile.set(PhysicsProfile.EXPANDED);
            for (boolean spawnDrops : new boolean[]{true,false}) {
                rule.set(spawnDrops, world.getServer());
                positions.forEach(pos -> world.setBlockState(pos, Blocks.DIRT.getDefaultState(), 2));
                WeaponFx.explode(null, world, Vec3d.ofCenter(center), 0, 9, DamageClass.ENERGY, true);
                long removed = positions.stream().filter(pos -> world.getBlockState(pos).isAir()).count();
                var drops = world.getEntitiesByClass(ItemEntity.class, area, item -> item.getStack().isOf(Items.DIRT));
                int total = drops.stream().mapToInt(item -> item.getStack().getCount()).sum();
                context.assertTrue(removed == positions.size(), "all 64 soil blocks hit by the actual blast");
                org.slf4j.LoggerFactory.getLogger(DrillSafetyGameTests.class).info(
                    "Blast loot: rule={}, broken={}, entities={}, items={}", spawnDrops, removed, drops.size(), total);
                if (spawnDrops) {
                    context.assertTrue(total == removed && drops.size() <= 8,
                        "the blast keeps every loot item with at most 8 local stack entities, actual " + drops.size());
                    drops.forEach(ItemEntity::discard);
                } else {
                    context.assertTrue(drops.isEmpty(), "disabled tile drops produce no block loot");
                    world.setBlockState(center, Blocks.STONE.getDefaultState(), 2);
                    try (var heavy = new HeavyDrillDrops(world, null, Vec3d.ofCenter(center))) {
                        context.assertTrue(heavy.breakBlock(center), "heavy drill still cuts when tile drops are disabled");
                    }
                    context.assertTrue(world.getEntitiesByClass(ItemEntity.class, area,
                        item -> item.getStack().isOf(Items.COBBLESTONE)).isEmpty(), "the heavy drill honors the same rule");
                }
            }
        } finally {
            rule.set(originalDrops, world.getServer());
            profile.set(originalProfile);
            world.getEntitiesByClass(ItemEntity.class, area, item -> item.getStack().isOf(Items.DIRT))
                .forEach(ItemEntity::discard);
        }
        context.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE)
    public void consecutiveHeavyCutsReuseOneStackAndRespectReservedLoot(TestContext context) {
        var world = context.getWorld();
        var at = context.getAbsolutePos(new BlockPos(4,5,4));
        var output = Vec3d.ofCenter(at);
        var reserved = new ItemEntity(world, output.x, output.y, output.z, new ItemStack(Items.COBBLESTONE));
        reserved.setOwner(UUID.randomUUID());
        var area = new net.minecraft.util.math.Box(at).expand(3);
        context.assertTrue(world.spawnEntity(reserved), "reserved vanilla item admitted");
        try {
            for (int pulse = 0; pulse < 12; pulse++) {
                var cut = pulse < 6 ? at : at.east(2);
                world.setBlockState(cut, Blocks.STONE.getDefaultState(), 2);
                try (var drops = new HeavyDrillDrops(world, null, Vec3d.ofCenter(cut))) {
                    context.assertTrue(drops.breakBlock(cut), "normal heavy cut");
                }
            }
            var items = world.getEntitiesByClass(ItemEntity.class, area, ItemEntity::isAlive);
            var newItems = items.stream().filter(item -> item != reserved).toList();
            context.assertTrue(newItems.size() == 1 && newItems.getFirst().getStack().getCount() == 12
                && reserved.getStack().getCount() == 1, "12 cuts yield one ordinary stack and preserve reserved ownership");
        } finally {
            world.getEntitiesByClass(ItemEntity.class, area, ItemEntity::isAlive).forEach(ItemEntity::discard);
        }
        context.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE)
    public void denseFlightLootBoundsUpdatesAndIgnoresTheCornersOfTheQueryBox(TestContext context) {
        var world = context.getWorld();
        var center = Vec3d.ofCenter(context.getAbsolutePos(new BlockPos(7,6,7)));
        var profile = new GameProfile(UUID.randomUUID(), "loot-perf");
        var player = new ServerPlayerEntity(world.getServer(), world, profile,
            ConnectedClientData.createDefault(profile, false).syncedOptions());
        player.setPosition(center);
        var data = DescentPlayerData.get(player);
        var items = new ArrayList<ItemEntity>();
        try {
            for (int n = 0; n < 512; n++) {
                var item = new ItemEntity(world, center.x + 3, center.y, center.z, new ItemStack(Items.COBBLESTONE), 0, 0, 0);
                context.assertTrue(world.spawnEntity(item), "loose item admitted");
                items.add(item);
            }
            var outside = new ItemEntity(world, center.x + 6, center.y, center.z + 6, new ItemStack(Items.COBBLESTONE), 0, 0, 0);
            context.assertTrue(world.spawnEntity(outside), "corner item admitted");
            var reserved = new ItemEntity(world, center.x + 1, center.y, center.z, new ItemStack(Items.COBBLESTONE), 0, 0, 0);
            reserved.setOwner(UUID.randomUUID());
            context.assertTrue(world.spawnEntity(reserved), "reserved item admitted");
            items.add(outside);
            items.add(reserved);
            LootField.tick(player, data);
            context.assertTrue(items.stream().noneMatch(item -> item.getVelocity().lengthSquared() > 0), "walk mode leaves the field off");
            data.setEnabled(true);
            LootField.tick(player, data);
            long moved = items.stream().filter(item -> item.getVelocity().lengthSquared() > 0).count();
            context.assertTrue(moved == LootField.MAX_ITEMS_PER_TICK && items.stream().allMatch(ItemEntity::isAlive)
                && outside.getVelocity().equals(Vec3d.ZERO) && reserved.getVelocity().equals(Vec3d.ZERO),
                "512 eligible drops have 64 updates; outer and reserved drops keep their native movement");
        } finally {
            items.forEach(ItemEntity::discard);
            DescentPlayerData.remove(player.getUuid());
            player.discard();
        }
        context.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="dense-loot-window")
    public void pendingFlightLootRechecksReservationsAndRange(TestContext context) {
        var world = context.getWorld();
        var center = Vec3d.ofCenter(context.getAbsolutePos(new BlockPos(7,6,7)));
        var profile = new GameProfile(UUID.randomUUID(), "loot-window");
        var player = new ServerPlayerEntity(world.getServer(), world, profile,
            ConnectedClientData.createDefault(profile,false).syncedOptions());
        player.setPosition(center);
        var data = DescentPlayerData.get(player);
        data.setEnabled(true);
        var items = new ArrayList<ItemEntity>();
        Runnable cleanup = () -> {
            items.forEach(ItemEntity::discard);
            DescentPlayerData.remove(player.getUuid());
            player.discard();
        };
        try {
            for (int i=0; i<128; i++) {
                var stack = new ItemStack(Items.COBBLESTONE,64);
                var item = new ItemEntity(world,center.x+3,center.y,center.z,stack,0,0,0);
                item.setNoGravity(true);
                context.assertTrue(world.spawnEntity(item),"full stack spawned");
                items.add(item);
            }
            LootField.tick(player,data);
            LootField.tick(player,data);
            var pending = items.stream().filter(item -> item.getVelocity().lengthSquared()==0).toList();
            context.assertTrue(pending.size()==64,"one impulse batch per server tick");
            pending.get(0).setOwner(UUID.randomUUID());
            pending.get(1).setPosition(center.add(10,0,0));
            pending.get(2).setPickupDelay(20);
            context.waitAndRun(1, () -> {
                try {
                    LootField.tick(player,data);
                    context.assertTrue(pending.subList(0,3).stream().allMatch(item -> item.getVelocity().x==0),
                        "new owner, changed range and pickup delay respected");
                    context.assertTrue(pending.subList(3,64).stream().allMatch(item -> item.getVelocity().x<0),
                        "second batch receives the next impulse");
                    context.assertTrue(items.stream().allMatch(item -> item.isAlive() && item.getStack().getCount()==64),
                        "window does not merge or consume ordinary items");
                    context.complete();
                } finally { cleanup.run(); }
            });
        } catch (Throwable failure) {
            cleanup.run();
            throw failure;
        }
    }

    @GameTest(templateName=EMPTY_STRUCTURE)
    public void publicHeavyDropsAndBoundaryRingRejectUnknownAndKeepUnbreakableMaterial(TestContext context) {
        var world=context.getWorld();var at=context.getAbsolutePos(new BlockPos(4,5,4));
        var far=new BlockPos(((at.getX()+8_000_000)>>4)*16+8,at.getY(),((at.getZ())>>4)*16+8);
        context.assertTrue(!world.isChunkLoaded(far),"direct public mining target starts unknown");
        try(var drops=new com.terminaldetector.drmd.world.engineer.HeavyDrillDrops(world,null,Vec3d.ofCenter(at))) {
            context.assertTrue(!drops.breakBlock(far),"drop adapter refuses before unknown block/BE/loot queries");
        }
        context.assertTrue(TunnelCarving.carveBoundaryRing(world,far.getX(),far.getZ(),1.4,far.getY(),far.getY())==0
            &&!world.isChunkLoaded(far),"boundary authoring also retains unknown storage");
        world.setBlockState(at,Blocks.BEDROCK.getDefaultState(),2);
        try(var drops=new com.terminaldetector.drmd.world.engineer.HeavyDrillDrops(world,null,Vec3d.ofCenter(at))) {
            context.assertTrue(!drops.breakBlock(at)&&world.getBlockState(at).isOf(Blocks.BEDROCK),"direct helper cannot bypass hardness protection");
            world.setBlockState(at,Blocks.STONE.getDefaultState(),2);
            context.assertTrue(drops.breakBlock(at)&&world.getBlockState(at).isAir(),"known ordinary material still yields one normal break");
        }
        context.complete();
    }
    @GameTest(templateName="drmd:collapse_lab")
    public void heavyBoreBatchesLootAndStopsAddingEntitiesAtLocalCap(TestContext context) {
        var world=context.getWorld();var at=context.getAbsolutePos(new BlockPos(12,8,12));
        var area=new net.minecraft.util.math.Box(at).expand(12);
        world.getEntitiesByClass(net.minecraft.entity.ItemEntity.class,area,e->true).forEach(net.minecraft.entity.Entity::discard);
        for(var p:BlockPos.iterate(at.add(-3,-3,-3),at.add(3,3,3)))world.setBlockState(p,Blocks.STONE.getDefaultState(),2);
        int changed=TunnelCarving.carveCapsule(world,Vec3d.ofCenter(at),Vec3d.ofCenter(at).add(0,0,2),3,null,true);
        var items=world.getEntitiesByClass(net.minecraft.entity.ItemEntity.class,area,e->true);
        context.assertTrue(changed>20 && !items.isEmpty() && items.size()<=HeavyDrillDrops.MAX_NEW_ENTITIES,"large bore honors the pulse budget");
        context.assertTrue(items.stream().mapToInt(e->e.getStack().getCount()).sum()>items.size(),"resources are aggregated into stacks");
        items.forEach(net.minecraft.entity.Entity::discard);
        for(int i=0;i<HeavyDrillDrops.MAX_NEARBY_ENTITIES;i++)world.spawnEntity(new net.minecraft.entity.ItemEntity(world,at.getX()+.5,at.getY()+.5,at.getZ()+.5,
            new net.minecraft.item.ItemStack(net.minecraft.item.Items.COBBLESTONE)));
        for(var p:BlockPos.iterate(at.add(-3,-3,-3),at.add(3,3,3)))world.setBlockState(p,Blocks.STONE.getDefaultState(),2);
        context.assertTrue(TunnelCarving.carveCapsule(world,Vec3d.ofCenter(at),Vec3d.ofCenter(at).add(0,0,2),3,null,true)>0,"bore still advances at the item cap");
        context.assertTrue(world.getEntitiesByClass(net.minecraft.entity.ItemEntity.class,area,e->true).size()==HeavyDrillDrops.MAX_NEARBY_ENTITIES,"repeated heavy bore cannot grow local item population");
        world.getEntitiesByClass(net.minecraft.entity.ItemEntity.class,area,e->true).forEach(net.minecraft.entity.Entity::discard);
        context.complete();
    }
    @GameTest(templateName="drmd:collapse_lab",batchId="drill-cargo")
    public void flightDrillRoutesOnlyFreshLootToCargo(TestContext c) {
        var world=c.getWorld();
        var at=c.getAbsolutePos(new BlockPos(12,8,12));
        var output=Vec3d.ofCenter(at);
        var profile=new GameProfile(UUID.randomUUID(),"drill-cargo");
        var pilot=new ServerPlayerEntity(world.getServer(),world,profile,
                ConnectedClientData.createDefault(profile,false).syncedOptions());
        pilot.setPosition(output.add(0,0,2));
        var inventory=pilot.getInventory();
        var nearby=new Box(at).expand(1);
        try {
            for(int i=0;i<4;i++)world.setBlockState(at.up(i),Blocks.STONE.getDefaultState(),2);
            DescentPlayerData.get(pilot).setEnabled(false);
            var first=new HeavyDrillDrops(world,pilot,output);
            try(first) {
                c.assertTrue(first.breakBlock(at) && first.breakBlock(at.up()),"two successful cuts");
            }
            first.close();
            c.assertTrue(inventory.count(Items.COBBLESTONE)==2
                    && world.getEntitiesByClass(ItemEntity.class,nearby,ItemEntity::isAlive).isEmpty(),
                    "survival drill delivers once without loose items");
            DescentPlayerData.get(pilot).setEnabled(true);
            int limit = inventory.getMaxCount(new ItemStack(Items.COBBLESTONE));
            for(int i=1;i<36;i++)inventory.setStack(i,new ItemStack(Items.DIRT,limit));
            inventory.setStack(0,new ItemStack(Items.COBBLESTONE,limit-1));
            var prior=new ItemEntity(world,output.x,output.y,output.z,new ItemStack(Items.COBBLESTONE,5));
            c.assertTrue(world.spawnEntity(prior),"existing public drop");
            c.assertTrue(FlightCargo.pages(pilot)==0, "base flight hold has no expansion");
            try(var second=new HeavyDrillDrops(world,pilot,output)) {
                c.assertTrue(second.breakBlock(at.up(2)) && second.breakBlock(at.up(3)),"partial cargo");
                c.assertTrue(inventory.count(Items.COBBLESTONE)==limit-1,"no premature delivery");
            }
            c.assertTrue(inventory.count(Items.COBBLESTONE)==limit && prior.getStack().getCount()==5
                    && world.getEntitiesByClass(ItemEntity.class,nearby,ItemEntity::isAlive).size()==1,
                    "only fresh overflow discarded, public drops untouched");
            prior.setOwner(UUID.randomUUID());
            for (int i=1;i<HeavyDrillDrops.MAX_NEARBY_ENTITIES;i++) {
                var item=new ItemEntity(world,output.x,output.y,output.z,new ItemStack(Items.DIRT,limit));
                c.assertTrue(world.spawnEntity(item),"saturate nearby item limit");
            }
            inventory.setStack(0,new ItemStack(Items.COBBLESTONE,limit-1));
            inventory.setStack(1,ItemStack.EMPTY);
            world.setBlockState(at,Blocks.STONE.getDefaultState(),2);
            world.setBlockState(at.up(),Blocks.DIRT.getDefaultState(),2);
            world.setBlockState(at.up(2),Blocks.STONE.getDefaultState(),2);
            try (var capped=new HeavyDrillDrops(world,pilot,output)) {
                c.assertTrue(capped.breakBlock(at) && capped.breakBlock(at.up())
                        && capped.breakBlock(at.up(2)),"6DoF keeps cutting at the local entity cap");
            }
            c.assertTrue(inventory.count(Items.COBBLESTONE)==limit+1 && inventory.getStack(1).isOf(Items.COBBLESTONE)
                    && inventory.getStack(1).getCount()==1 && prior.getStack().getCount()==5
                    && world.getBlockState(at.up(2)).isAir()
                    && world.getEntitiesByClass(ItemEntity.class,nearby,ItemEntity::isAlive).size()==HeavyDrillDrops.MAX_NEARBY_ENTITIES,
                    "fresh material grouped per stroke, public and private drops stay intact");
            inventory.setStack(1,new ItemStack(Items.COBBLESTONE,limit));
            for (int tier=2; tier<=3; tier++) {
                c.assertTrue(FlightCargo.upgrade(pilot,tier),"unlock next hold");
                var page=FlightCargo.page(pilot,tier-2);
                int cargoLimit=page.getMaxCount(new ItemStack(Items.COBBLESTONE));
                for (int i=0; i<page.size()-1; i++) page.setStack(i,new ItemStack(Items.DIRT,cargoLimit));
                page.setStack(page.size()-1,new ItemStack(Items.COBBLESTONE,cargoLimit-1));
                world.setBlockState(at,Blocks.STONE.getDefaultState(),2);
                world.setBlockState(at.up(),Blocks.STONE.getDefaultState(),2);
                try (var expanded=new HeavyDrillDrops(world,pilot,output)) {
                    c.assertTrue(expanded.breakBlock(at) && expanded.breakBlock(at.up()),"cut past hold capacity");
                }
                c.assertTrue(page.count(Items.COBBLESTONE)==cargoLimit
                                && inventory.count(Items.COBBLESTONE)==2*limit
                                && prior.getStack().getCount()==5
                                && world.getEntitiesByClass(ItemEntity.class,nearby,ItemEntity::isAlive).size()==HeavyDrillDrops.MAX_NEARBY_ENTITIES,
                        "only excess beyond unlocked cargo is discarded, tier " + tier);
            }
            System.out.println("DRILL_CARGO_PASS direct=2 pages=2 capped=3 protected=true newEntities=0");
        } finally {
            world.getEntitiesByClass(ItemEntity.class,nearby,ItemEntity::isAlive).forEach(ItemEntity::discard);
            DescentPlayerData.remove(pilot.getUuid());
            pilot.discard();
        }
        c.complete();
    }

    @GameTest(templateName="drmd:collapse_lab",batchId="drill-backpressure")
    public void heavyDrillReservesLootBeforeRemovingMaterial(TestContext c) {
        var world = c.getWorld();
        var at = c.getAbsolutePos(new BlockPos(12,8,12));
        var output = Vec3d.ofCenter(at);
        var items = new ArrayList<ItemEntity>();
        int limit = new ItemStack(Items.COBBLESTONE).getMaxCount();
        try {
            for (int i=0; i<HeavyDrillDrops.MAX_NEARBY_ENTITIES; i++) {
                var item = new ItemEntity(world,output.x,output.y,output.z,
                        new ItemStack(Items.COBBLESTONE,i==0?1:i==1?limit-1:limit));
                if (i==0) item.setOwner(UUID.randomUUID());
                c.assertTrue(world.spawnEntity(item),"test pile admitted");
                items.add(item);
            }
            world.setBlockState(at, Blocks.STONE.getDefaultState(), 2);
            world.setBlockState(at.up(), Blocks.STONE.getDefaultState(), 2);
            var drops = new HeavyDrillDrops(world,null,output);
            try (drops) {
                c.assertTrue(drops.breakBlock(at),"last unreserved space can be used");
                c.assertTrue(!drops.breakBlock(at.up()),"overflow refused before removal");
            }
            drops.close();
            c.assertTrue(world.getBlockState(at.up()).isOf(Blocks.STONE)
                    && items.get(0).getStack().getCount()==1 && items.get(1).getStack().getCount()==limit,
                    "protected stack unchanged and excess material intact");
            items.get(2).discard();
            try (var retry = new HeavyDrillDrops(world,null,output)) {
                c.assertTrue(retry.breakBlock(at.up()),"new pulse resumes after making room");
            }
            var pile = world.getEntitiesByClass(ItemEntity.class,new Box(at).expand(1),ItemEntity::isAlive);
            c.assertTrue(pile.size()==HeavyDrillDrops.MAX_NEARBY_ENTITIES
                    && pile.stream().mapToInt(e->e.getStack().getCount()).sum()==(HeavyDrillDrops.MAX_NEARBY_ENTITIES-2)*limit+2,
                    "retry creates exactly one additional item within the local limit");
        } finally {
            world.getEntitiesByClass(ItemEntity.class,new Box(at).expand(1),ItemEntity::isAlive)
                    .forEach(ItemEntity::discard);
        }
        c.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE)
    public void softenedStoneMakesProgressInsteadOfReturningCobblestoneForever(TestContext context) {
        var world=context.getWorld();var at=context.getAbsolutePos(new BlockPos(4,5,4));world.setBlockState(at,Blocks.STONE.getDefaultState(),2);
        context.assertTrue(WeaponFx.melt(world,at,2,null),"first material stage applied");
        context.assertTrue(WeaponFx.melt(world,at,2,null) && world.getBlockState(at).isAir(),"second stage actually removes material");context.complete();
    }
    @GameTest(templateName=EMPTY_STRUCTURE)
    public void hotRockDoesNotCreateLavaAndProtectedBlocksOrContainersStayIntact(TestContext context) {
        var world=context.getWorld();var at=context.getAbsolutePos(new BlockPos(4,5,4));world.setBlockState(at,Blocks.NETHERRACK.getDefaultState(),2);
        WeaponFx.melt(world,at,2,null);context.assertTrue(world.getFluidState(at).isEmpty(),"mining does not create a lava source");
        world.setBlockState(at,Blocks.BEDROCK.getDefaultState(),2);context.assertTrue(!WeaponFx.melt(world,at,3,null) && world.getBlockState(at).isOf(Blocks.BEDROCK),"bedrock preserved");
        world.setBlockState(at,Blocks.CHEST.getDefaultState(),2);context.assertTrue(!WeaponFx.melt(world,at,3,null) && world.getBlockEntity(at)!=null,"container not replaced by a heat palette");context.complete();
    }
    @GameTest(templateName=EMPTY_STRUCTURE)
    public void repeatingOneBoreDoesNotRewriteIdenticalBoundaryMasks(TestContext context) {
        var world=context.getWorld();var at=context.getAbsolutePos(new BlockPos(5,5,5));
        for(var p:BlockPos.iterate(at.add(-2,-2,-2),at.add(2,2,2)))world.setBlockState(p,Blocks.STONE.getDefaultState(),2);
        Vec3d middle=Vec3d.ofCenter(at);
        int first=TunnelCarving.carveCapsule(world,middle,middle.add(0,1,0),1.1,null);
        int second=TunnelCarving.carveCapsule(world,middle,middle.add(0,1,0),1.1,null);
        context.assertTrue(first>0 && second==0,"same bore only counts real geometry changes");context.complete();
    }
    @GameTest(templateName=EMPTY_STRUCTURE)
    public void carvedFragmentsRemainMineableWhileContainersAreProtected(TestContext context) {
        var world=context.getWorld();var at=context.getAbsolutePos(new BlockPos(4,5,4));
        world.setBlockState(at,Blocks.STONE.getDefaultState(),2);
        var fragment=com.terminaldetector.drmd.world.micro.CarvedBlock.replace(world,at,Blocks.STONE.getDefaultState(),~1L);
        context.assertTrue(fragment!=null,"fixture uses the real persistent microblock");
        context.assertTrue(WeaponFx.melt(world,at,2,null) && world.getBlockState(at).isAir(),"container guard does not make an already carved wall unmineable");
        context.complete();
    }
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="registered-hand-drill-profiles")
    public void actualHandDrillsCutDifferentBoreProfilesWithoutOpeningProtectedMaterial(TestContext c) {
        var world = c.getWorld();
        var origin = new BlockPos(62088, 120, 97000);
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
            world.getChunk((origin.getX() >> 4) + x, (origin.getZ() >> 4) + z);
        var player = c.createMockCreativeServerPlayerInWorld();
        var stone = Blocks.STONE.getDefaultState();
        try {
            DescentPlayerData.get(player).setEnabled(false);
            player.setSneaking(false);
            player.setYaw(0);
            player.setHeadYaw(0);
            player.setPitch(0);
            player.setPosition(origin.getX() + .5, origin.getY() + .5 - player.getEyeHeight(player.getPose()), origin.getZ() - 3.5);
            for (var pos : BlockPos.iterate(origin.add(-4, -2, 0), origin.add(4, 2, 5))) world.setBlockState(pos, stone, 2);
            var side = origin.east(2);
            var depth = origin.south(3);
            var protection = origin.west();
            world.setBlockState(protection, Blocks.CHEST.getDefaultState(), 2);

            pulse(world, player, ModWorldBlocks.MINING_LASER);
            c.assertTrue(world.getBlockState(origin).isAir(), "registered first tier opens the contact block in one mechanical pulse");
            c.assertTrue(world.getBlockEntity(side) instanceof CarvedBlockEntity edge && edge.mask() != MicroGrid.FULL,
                    "the regular first tier now reaches into the second neighboring block with a partial Hybrid boundary");
            c.assertTrue(world.getBlockState(origin.east(3)).equals(stone) && world.getBlockState(depth).equals(stone),
                    "the wider tool still has finite width and stops short of the test's deep cell");
            c.assertTrue(world.getBlockState(protection).isOf(Blocks.CHEST) && world.getBlockEntity(protection) != null,
                    "the cut leaves the adjacent inventory intact");

            for (var pos : BlockPos.iterate(origin.add(-4, -2, 0), origin.add(4, 2, 5))) world.setBlockState(pos, stone, 2);
            pulse(world, player, ModWorldBlocks.PILOT_DRILL_LASER);
            c.assertTrue(world.getBlockState(side).equals(stone) && !world.getBlockState(depth).equals(stone),
                    "registered pilot drill trades side expansion for a genuinely deeper cut");

            world.setBlockState(origin, Blocks.CHEST.getDefaultState(), 2);
            world.setBlockState(origin.south(), stone, 2);
            pulse(world, player, ModWorldBlocks.MINING_LASER);
            c.assertTrue(world.getBlockState(origin).isOf(Blocks.CHEST) && world.getBlockEntity(origin) != null
                    && world.getBlockState(origin.south()).equals(stone), "a protected direct hit cannot trigger fallback excavation behind it");

            world.setBlockState(origin, stone, 2);
            world.setBlockState(origin.east(), stone, 2);
            var opaque = CarvedBlock.replace(world, origin.east(), stone, MicroGrid.FULL);
            c.assertTrue(opaque != null, "a real persisted carved neighbor is present");
            var tag = opaque.createNbt(world.getRegistryManager());
            var future = new net.minecraft.nbt.NbtCompound();
            future.putInt("schema", 37);
            tag.put("thermalDrill", future);
            opaque.read(tag, world.getRegistryManager());
            pulse(world, player, ModWorldBlocks.MINING_LASER);
            c.assertTrue(world.getBlockEntity(origin.east()) == opaque && opaque.thermalReadOnly()
                    && tag.equals(opaque.createNbt(world.getRegistryManager())), "a fully intersected future thermal cell remains byte-exact");
        } finally {
            player.stopUsingItem();
            DescentPlayerData.remove(player.getUuid());
            player.discard();
        }
        c.complete();
    }

    private static void pulse(ServerWorld world, ServerPlayerEntity player, Item item) {
        var stack = new ItemStack(item);
        player.setStackInHand(Hand.MAIN_HAND, stack);
        item.use(world, player, Hand.MAIN_HAND);
        item.usageTick(world, player, stack, 72000);
        player.stopUsingItem();
    }

    @GameTest(templateName=EMPTY_STRUCTURE)
    public void remoteMiningCannotPullAnUnloadedChunkIntoMemory(TestContext context) {
        var world=context.getWorld();var far=new BlockPos(500000,80,500000);
        context.assertTrue(!world.isChunkLoaded(far),"fixture remote target starts unloaded");
        context.assertTrue(!WeaponFx.melt(world,far,3,null) && !world.isChunkLoaded(far),"guard runs before block-state reads");context.complete();
    }
}
