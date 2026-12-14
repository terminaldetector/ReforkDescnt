package com.terminaldetector.drmd;

import com.terminaldetector.drmd.flight.GrappleAnchor;
import com.terminaldetector.drmd.world.geometry.*;
import com.terminaldetector.drmd.world.micro.*;
import com.terminaldetector.drmd.world.build.AdaptivePlacement;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.world.GameMode;

@GameTestPrefix("drmd.hybridterraingametests")
public class HybridTerrainGameTests {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "trim-states")
    public void vanillaTrimFollowsOccupiedHalfAfterReplacement(TestContext ctx) {
        var world=ctx.getWorld();
        var origin=ctx.getAbsolutePos(new BlockPos(4,5,4));
        var material=new HybridTerrain.Data(Blocks.STONE.getDefaultState(),MicroGrid.FULL,true);
        world.setBlockState(origin,material.source(),2);
        var lower=Blocks.STONE_SLAB.getDefaultState();
        var upper=lower.with(net.minecraft.block.SlabBlock.TYPE,net.minecraft.block.enums.SlabType.TOP);
        var stair=Blocks.STONE_STAIRS.getDefaultState().with(net.minecraft.block.StairsBlock.FACING,Direction.SOUTH);
        for (var state:java.util.List.of(lower,upper,stair,lower)) {
            world.setBlockState(origin.east(),state,2);
            var capture=HybridTerrain.snapshot(world,origin,material);
            long expected=MicroGrid.build((x,y,z)-> state==upper ? y>=2 : y<2 || state==stair && z>=2);
            ctx.assertTrue(capture.at(1,0,0).mask()==expected,"trim occupancy after placement "+state);
            var mesh=new HybridMesh(capture);
            int fixed=state==upper?4:0;
            ctx.assertTrue(mesh.vertex(4,fixed,0).x()==1 && mesh.vertex(4,4-fixed,0).x()<1,
                    "the open corner stays rounded beside "+state);
            if(state==stair) ctx.assertTrue(mesh.vertex(4,4,4).x()==1,"upper tread meets the bank");
        }
        DescentMod.LOGGER.info("HYRENDER_TRIM_PASS lower upper stair lower");
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void flightWindowReusesOnlyOneCaptureAndPreservesOccupiedVolume(TestContext ctx) {
        var world = ctx.getWorld();
        var origin = ctx.getAbsolutePos(new BlockPos(4, 4, 4));
        var stone = Blocks.STONE.getDefaultState();
        for (var p : BlockPos.iterate(origin.add(-3, -1, -2), origin.add(3, 2, 2)))
            world.setBlockState(p, stone, 2);
        var edge = origin.add(-3, 1, 1);
        world.setBlockState(edge, Blocks.AIR.getDefaultState(), 2);
        world.setBlockState(origin.add(-3, 0, -1), Blocks.OAK_LOG.getDefaultState(), 2);
        world.setBlockState(origin.add(3, 0, 0), Blocks.STONE_STAIRS.getDefaultState(), 2);
        var cut = origin.add(3, 1, 1);
        ctx.assertTrue(CarvedBlock.replace(world, cut, stone, MicroGrid.clear(MicroGrid.FULL, 0, 2, 1)) != null,
                "damaged stone adjacent to route");
        int[] reads = {0};
        var window = new HybridTerrain.CollisionWindow(world, p -> {
            reads[0]++;
            return world.getBlockState(p);
        }, origin.getY(), origin.getY()+1, origin.getZ()-1, origin.getZ()+1);
        for (int x=-2; x<=2; x++) for (int y=0; y<=1; y++) for (int z=-1; z<=1; z++) {
            var p = origin.add(x, y, z);
            var a = window.shape(stone, p);
            var b = NaturalGeometry.shape(stone, world, p);
            ctx.assertTrue(!net.minecraft.util.shape.VoxelShapes.matchesAnywhere(a, b,
                    net.minecraft.util.function.BooleanBiFunction.NOT_SAME), "surface volume differs at " + p);
        }
        ctx.assertTrue(reads[0] <= 7*4*5, "each halo position sampled at most once during the sweep");
        world.setBlockState(origin.up(), Blocks.AIR.getDefaultState(), 2);
        var next = new HybridTerrain.CollisionWindow(world, world::getBlockState,
                origin.getY(), origin.getY(), origin.getZ(), origin.getZ());
        ctx.assertTrue(next.shape(stone, origin) == NaturalGeometry.shape(stone, world, origin),
                "next capture reads an opening immediately");
        DescentMod.LOGGER.info("HYRENDER_WINDOW_PASS blocks=30 reads={} separateReads=780", reads[0]);
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void foliageDecayStatesHideOnlyMaterialThatStillTouches(TestContext ctx) {
        var world = ctx.getWorld();
        var origin = ctx.getAbsolutePos(new BlockPos(4, 5, 4));
        var neighbour = origin.east();
        var leaves = Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.DISTANCE, 1);
        var fartherLeaves = leaves.with(LeavesBlock.DISTANCE, 2).with(LeavesBlock.PERSISTENT, true);
        world.setBlockState(origin, leaves, 2);
        world.setBlockState(neighbour, fartherLeaves, 2);
        var material = new HybridTerrain.Data(leaves, MicroGrid.FULL, true);
        var intact = new HybridMesh(HybridTerrain.snapshot(world, origin, material));
        ctx.assertTrue(intact.faces().stream().noneMatch(face -> face.direction() == Direction.EAST.getId()),
                "touching leaf blocks of the same species have no hidden face across a decay boundary");

        long mask = MicroGrid.clear(MicroGrid.FULL, 0, 1, 1);
        var carved = CarvedBlock.replace(world, neighbour, fartherLeaves, mask);
        ctx.assertTrue(carved != null && carved.source() == fartherLeaves && carved.mask() == mask,
                "a damaged canopy keeps its native material, decay state and occupancy");
        var damaged = new HybridMesh(HybridTerrain.snapshot(world, origin, material));
        var exposed = damaged.faces().stream().filter(face -> face.direction() == Direction.EAST.getId()).toList();
        ctx.assertTrue(exposed.size() == 1 && exposed.getFirst().vertices().stream()
                .map(HybridMesh.Vertex::texturePosition).allMatch(p -> p.x() == 1
                        && p.y() >= .25 && p.y() <= .5 && p.z() >= .25 && p.z() <= .5),
                "removing one touching quarter cell exposes just its patch");

        world.setBlockState(neighbour, Blocks.BIRCH_LEAVES.getDefaultState(), 2);
        var otherSpecies = new HybridMesh(HybridTerrain.snapshot(world, origin, material));
        ctx.assertTrue(otherSpecies.faces().stream().anyMatch(face -> face.direction() == Direction.EAST.getId()),
                "distinct translucent leaf materials retain their interface");
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void travelledTerrainStillCachesNewFlightCollisionShapes(TestContext ctx) {
        var solid = new HybridMesh.Block(-1L, false, true, true);
        var cells = new java.util.ArrayList<>(java.util.Collections.nCopies(27, HybridMesh.Block.AIR));
        cells.set(13, solid);
        for (int pattern = 0; pattern <= 4096; pattern++) {
            for (int bit = 0; bit < 13; bit++)
                cells.set(bit, (pattern & (1 << bit)) == 0 ? HybridMesh.Block.AIR : solid);
            NaturalGeometry.shape(new HybridMesh.Neighbourhood(cells));
        }
        cells.set(13, new HybridMesh.Block(1L, true, false, true));
        var target = new HybridMesh.Neighbourhood(cells);
        var result = NaturalGeometry.shape(target);
        ctx.assertTrue(result instanceof BoundedHybridShape, "the new partial shape is rasterized");
        var shape = (BoundedHybridShape)result;
        var expected = shape.getBoundingBoxes();
        var boxes = new java.util.ArrayList<net.minecraft.util.math.Box>();
        for (int pass = 0; pass < 128; pass++) {
            ctx.assertTrue(NaturalGeometry.shape(target) == shape, "a newly explored working set survives cache pressure");
            boxes.clear();
            shape.forEachBoardingBox((x, y, z, endX, endY, endZ) -> boxes.add(new net.minecraft.util.math.Box(x, y, z, endX, endY, endZ)));
            ctx.assertTrue(!boxes.isEmpty() && boxes.equals(expected), "same occupied collision boxes on every capture");
        }
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void grappleReleasesWhenCarvingRemovesItsRoundedContact(TestContext ctx) {
        var world = ctx.getWorld();
        var target = ctx.getAbsolutePos(new BlockPos(5, 5, 5));
        var stone = Blocks.DEEPSLATE.getDefaultState();
        world.setBlockState(target, stone);
        var carved = CarvedBlock.replace(world, target, stone, MicroGrid.FULL);
        ctx.assertTrue(carved != null, "natural carving fixture was admitted");
        var player = ctx.createMockCreativeServerPlayerInWorld();
        Vec3d eye = target.toCenterPos().add(-3, 0, 0);
        player.setPosition(eye.subtract(player.getEyePos().subtract(player.getPos())));
        try {
            var anchor = GrappleAnchor.acquire(player, new Vec3d(1, 0, 0), 7);
            ctx.assertTrue(anchor != null && anchor.block().equals(target) && anchor.face() == Direction.WEST,
                "the ray attaches to the facing terrain collider");
            ctx.assertTrue(anchor.point().x > target.getX() && anchor.supported(player, 7),
                "the hook uses the actual rounded collision surface inside the block");
            ctx.assertTrue(!anchor.supported(player, 8), "an old portal frame cannot retain an anchor");

            long eastHalf = MicroGrid.EMPTY;
            for (int x = 2; x < MicroGrid.EDGE; x++) for (int y = 0; y < MicroGrid.EDGE; y++) {
                for (int z = 0; z < MicroGrid.EDGE; z++) eastHalf = MicroGrid.set(eastHalf, x, y, z);
            }
            var state = world.getBlockState(target);
            carved.setMask(eastHalf);
            ctx.assertTrue(world.getBlockState(target).equals(state)
                    && !state.getCollisionShape(world, target).isEmpty() && !anchor.supported(player, 7),
                "losing the contact invalidates the hook while the original block still has other solid material");
        } finally {
            player.discard();
        }
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void naturalRockHardnessAffectsSharedMeshAndCollider(TestContext ctx) {
        var world = ctx.getWorld();
        var soil = ctx.getAbsolutePos(new BlockPos(2, 4, 2));
        var rock = soil.east(3);
        for (BlockPos pos : BlockPos.iterate(soil.add(-1, -1, -1), rock.add(1, 1, 1))) {
            world.setBlockState(pos, Blocks.AIR.getDefaultState());
        }
        var loose = Blocks.DIRT.getDefaultState();
        var dense = Blocks.DEEPSLATE.getDefaultState();
        world.setBlockState(soil, loose);
        world.setBlockState(rock, dense);
        var looseMesh = new HybridMesh(HybridTerrain.snapshot(world, soil,
                new HybridTerrain.Data(loose, MicroGrid.FULL, true)));
        var rockMesh = new HybridMesh(HybridTerrain.snapshot(world, rock,
                new HybridTerrain.Data(dense, MicroGrid.FULL, true)));
        double softCorner = looseMesh.vertex(0, 0, 0).x();
        double hardCorner = rockMesh.vertex(0, 0, 0).x();
        ctx.assertTrue(softCorner > hardCorner && hardCorner > 0,
                "loose soil rounds more while hard rock still has a non-cubic surface");
        var soilCollision = loose.getCollisionShape(world, soil).getBoundingBox();
        var rockCollision = dense.getCollisionShape(world, rock).getBoundingBox();
        ctx.assertTrue(soilCollision.minX > rockCollision.minX && rockCollision.minX > 0,
                "physical and rendered shapes respond in the same direction");
        ctx.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void normalAndToolPlacementSaveRigidMasonry(TestContext ctx) {
        var world = ctx.getWorld();
        var support = ctx.getAbsolutePos(new BlockPos(2, 4, 2));
        var placed = support.up();
        var second = placed.east(2);
        var natural = placed.east(5);
        var masonry = Blocks.DEEPSLATE.getDefaultState();
        world.setBlockState(support, Blocks.IRON_BLOCK.getDefaultState());
        world.setBlockState(natural, masonry);
        var player = ctx.createMockCreativeServerPlayerInWorld();
        player.changeGameMode(GameMode.SURVIVAL);
        player.setPosition(Vec3d.ofCenter(support.add(0, 1, 3)));
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.DEEPSLATE, 2));
        var ctxUse = new ItemUsageContext(player, Hand.MAIN_HAND,
                new BlockHitResult(Vec3d.ofCenter(support).add(0, .5, 0), Direction.UP, support, false));
        ctx.assertTrue(player.getMainHandStack().useOnBlock(ctxUse).isAccepted(), "held item placement succeeds");
        var built = world.getBlockState(placed);
        ctx.assertTrue(built.getBlock() instanceof RigidTerrainBlock && OrganicMaterials.materialSource(built).equals(masonry),
                "ordinary placement persists authored material in the block state");
        ctx.assertTrue(player.getMainHandStack().getCount() == 1, "held placement consumes one normal material");
        player.setStackInHand(Hand.OFF_HAND, new ItemStack(Items.DEEPSLATE));
        var rotated = masonry.with(net.minecraft.state.property.Properties.AXIS, Direction.Axis.X);
        var plan = AdaptivePlacement.plan(world, player, second, rotated, true);
        ctx.assertTrue(plan.ready(), "tool preview accepts masonry");
        ctx.assertTrue(AdaptivePlacement.placeState(world, player, second, plan.cells().getFirst().after(), true),
                "the planned state can be placed with its original material");
        var toolState = world.getBlockState(second);
        ctx.assertTrue(toolState.equals(plan.cells().getFirst().after())
                && OrganicMaterials.materialSource(toolState).equals(rotated) && player.getOffHandStack().isEmpty(),
                "tool placement retains orientation and consumes once");
        ctx.assertTrue(world.getBlockState(natural).equals(masonry) && NaturalGeometry.applies(masonry)
                && !NaturalGeometry.applies(built) && !NaturalGeometry.applies(toolState),
                "the same source has separate natural and authored geometry");
        ctx.assertTrue(world.getBlockEntity(placed) == null && world.getBlockEntity(second) == null,
                "placement provenance uses the chunk palette without block entities");
        player.discard();
        ctx.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE)
    public void authoringRejectsUnknownAndWorkerAccessBeforeAnyConversion(TestContext ctx) {
        var world=ctx.getWorld();var p=ctx.getAbsolutePos(new BlockPos(4,4,4));
        world.setBlockState(p,Blocks.STONE.getDefaultState());
        var far=p.add(8_000_000,0,0);
        ctx.assertTrue(!world.isChunkLoaded(far),"unknown authoring control starts absent");
        boolean unknown=false;
        try {HybridTerrainCommands.apply(world,far,far,true);}catch(IllegalArgumentException expected){unknown=true;}
        ctx.assertTrue(unknown && !world.isChunkLoaded(far),"unknown selection is refused without materializing its column");
        boolean worker=java.util.concurrent.CompletableFuture.supplyAsync(()-> {
            try {HybridTerrainCommands.apply(world,p,p,true);return false;}
            catch(IllegalArgumentException expected){return true;}
        }).join();
        ctx.assertTrue(worker && world.getBlockState(p).isOf(Blocks.STONE),"worker authoring cannot convert a loaded block");
        ctx.assertTrue(HybridTerrainCommands.apply(world,p,p,true)==1,"owner-thread loaded authoring still works");
        ctx.complete();
    }
    @GameTest(templateName=EMPTY_STRUCTURE)
    public void ordinaryGroundAndTreesShareSmoothCollisionWithoutReplacingStates(TestContext ctx) {
        var world=ctx.getWorld();var p=ctx.getAbsolutePos(new BlockPos(2,4,2));
        for(BlockPos q:BlockPos.iterate(p.add(-1,-1,-1),p.add(1,1,1)))world.setBlockState(q,Blocks.AIR.getDefaultState());
        for(var block:new net.minecraft.block.Block[]{Blocks.GRASS_BLOCK,Blocks.OAK_LOG,Blocks.OAK_LEAVES}) {
            var state=block.getDefaultState();world.setBlockState(p,state);
            var collision=state.getCollisionShape(world,p).getBoundingBox();
            ctx.assertTrue(collision.minX>.1 && collision.maxX<.9,"ordinary natural block is smoothed: "+block);
            ctx.assertTrue(state.getOutlineShape(world,p).getBoundingBox().equals(collision),"picking uses the same surface");
            ctx.assertTrue(world.getBlockState(p).equals(state) && world.getBlockEntity(p)==null,"preserve vanilla identity and properties");
        }
        world.setBlockState(p,Blocks.OAK_PLANKS.getDefaultState());
        ctx.assertTrue(world.getBlockState(p).getCollisionShape(world,p).getBoundingBox().minX==0,"authored planks stay rigid");
        world.setBlockState(p,Blocks.STONE.getDefaultState());BlockDamage.hit(world,p,Vec3d.ofCenter(p).add(.4,0,0),12);
        ctx.assertTrue(world.getBlockEntity(p) instanceof CarvedBlockEntity c && c.organic(),"damaged natural terrain retains smoothing");
        ctx.complete();
    }
    @GameTest(templateName=EMPTY_STRUCTURE)
    public void explicitOrganicModePreservesMaterialMaskAndSave(TestContext ctx) {
        var world=ctx.getWorld();var p=ctx.getAbsolutePos(new BlockPos(2,4,2));
        world.setBlockState(p,Blocks.STONE.getDefaultState());
        ctx.assertTrue(HybridTerrainCommands.apply(world,p,p,true)==1,"explicit conversion");
        ctx.assertTrue(world.getBlockEntity(p)==null && world.getBlockState(p).getBlock() instanceof OrganicBlock,"intact terrain has no BE");
        var snapshot=new HybridTerrain.Data(Blocks.STONE.getDefaultState(),MicroGrid.FULL,true);
        BlockDamage.hit(world,p,Vec3d.ofCenter(p).add(.4,0,0),12);
        var be=(CarvedBlockEntity)world.getBlockEntity(p);
        ctx.assertTrue(be.organic() && be.mask()!=MicroGrid.FULL,"damage retains organic mode");
        ctx.assertTrue(snapshot.mask()==MicroGrid.FULL,"immutable render snapshot");
        var nbt=be.createNbt(world.getRegistryManager());
        var copy=new CarvedBlockEntity(p,world.getBlockState(p));copy.read(nbt,world.getRegistryManager());
        ctx.assertTrue(copy.organic() && copy.mask()==be.mask() && copy.source().isOf(Blocks.STONE),"NBT round trip");
        long mask=be.mask();HybridTerrainCommands.apply(world,p,p,false);
        ctx.assertTrue(!be.organic() && be.mask()==mask,"rigid mode does not repair damage");ctx.complete();
    }
    @GameTest(templateName=EMPTY_STRUCTURE)
    public void collisionRecomputesWhenRigidNeighbourIsPlacedAndRemoved(TestContext ctx) {
        var world=ctx.getWorld();var p=ctx.getAbsolutePos(new BlockPos(2,4,2));
        for(BlockPos q:BlockPos.iterate(p.add(-1,-1,-1),p.add(1,1,1))) world.setBlockState(q,Blocks.AIR.getDefaultState());
        world.setBlockState(p,Blocks.STONE.getDefaultState());HybridTerrainCommands.apply(world,p,p,true);
        var state=world.getBlockState(p);var free=state.getCollisionShape(world,p).getBoundingBox();
        ctx.assertTrue(Math.abs(free.minX-.25)<1e-9 && Math.abs(free.maxX-.75)<1e-9,"dynamic shape is not a cached cube");
        world.setBlockState(p.east(),Blocks.STONE.getDefaultState());
        ctx.assertTrue(HybridTerrainCommands.apply(world,p.east(),p.east(),false)==1,"authored stone neighbour is rigid");
        ctx.assertTrue(Math.abs(state.getCollisionShape(world,p).getBoundingBox().maxX-1)<1e-9,"rigid neighbour pins shared face");
        world.setBlockState(p.east(),Blocks.AIR.getDefaultState());
        ctx.assertTrue(Math.abs(state.getCollisionShape(world,p).getBoundingBox().maxX-.75)<1e-9,"neighbour removal invalidates shape");ctx.complete();
    }
    @GameTest(templateName=EMPTY_STRUCTURE)
    public void organicSelectionSkipsUnsupportedAndCanRestoreIntactStone(TestContext ctx) {
        var world=ctx.getWorld();var p=ctx.getAbsolutePos(new BlockPos(1,4,2));
        world.setBlockState(p,Blocks.STONE.getDefaultState());world.setBlockState(p.east(),Blocks.CHEST.getDefaultState());
        world.setBlockState(p.east(2),Blocks.OAK_PLANKS.getDefaultState());
        ctx.assertTrue(HybridTerrainCommands.apply(world,p,p.east(2),true)==1,"allowlist and inventory guard");
        ctx.assertTrue(world.getBlockState(p.east()).isOf(Blocks.CHEST) && world.getBlockState(p.east(2)).isOf(Blocks.OAK_PLANKS),"unsupported blocks untouched");
        HybridTerrainCommands.apply(world,p,p,false);
        var authored=world.getBlockState(p);
        ctx.assertTrue(authored.getBlock() instanceof RigidTerrainBlock && OrganicMaterials.materialSource(authored).isOf(Blocks.STONE),
            "intact rigid mode keeps the same material with distinct shape provenance");
        boolean rejected=false;
        try { HybridTerrainCommands.apply(world,p,p.add(4096,0,0),true); } catch(IllegalArgumentException e) {rejected=true;}
        ctx.assertTrue(rejected && world.getBlockState(p).equals(authored),"oversized selection rejects before mutation");ctx.complete();
    }
    @GameTest(templateName=EMPTY_STRUCTURE)
    public void paletteIdentityAndNonDefaultPropertiesRoundTrip(TestContext ctx) {
        var world=ctx.getWorld();var p=ctx.getAbsolutePos(new BlockPos(2,4,2));
        world.setBlockState(p,Blocks.STONE.getDefaultState());HybridTerrainCommands.apply(world,p,p,true);
        var state=world.getBlockState(p);
        var encoded=net.minecraft.nbt.NbtHelper.fromBlockState(state);
        var decoded=net.minecraft.nbt.NbtHelper.toBlockState(world.getRegistryManager().getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BLOCK),encoded);
        ctx.assertTrue(state.equals(decoded) && world.getBlockEntity(p)==null,"palette roundtrip without BE");
        ctx.assertTrue(state.isIn(net.minecraft.registry.tag.BlockTags.PICKAXE_MINEABLE),"source tool category");
        HybridTerrainCommands.apply(world,p,p,false);
        var rigid=world.getBlockState(p);
        ctx.assertTrue(rigid.getBlock() instanceof RigidTerrainBlock && OrganicMaterials.materialSource(rigid).isOf(Blocks.STONE),
            "intact rigid roundtrip");
        var oriented=Blocks.DEEPSLATE.getDefaultState().with(net.minecraft.state.property.Properties.AXIS,net.minecraft.util.math.Direction.Axis.X);
        world.setBlockState(p,oriented);HybridTerrainCommands.apply(world,p,p,true);
        ctx.assertTrue(world.getBlockEntity(p) instanceof CarvedBlockEntity be && be.source().equals(oriented) && be.organic(),"non-default properties preserved");
        ctx.assertTrue(HybridTerrainCommands.apply(world,p,p,false)==1 && world.getBlockEntity(p)==null
            && OrganicMaterials.materialSource(world.getBlockState(p)).equals(oriented),"rigid palette keeps the original deepslate axis");
        ctx.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE)
    public void engineeredStoneKeepsItsGeometryWhenCarvedAndRestored(TestContext ctx) {
        var world=ctx.getWorld();
        var natural=ctx.getAbsolutePos(new BlockPos(2,4,2));
        var engineered=natural.east(3);
        for (BlockPos p:BlockPos.iterate(natural.add(-1,-1,-1),engineered.add(1,1,1))) {
            world.setBlockState(p,Blocks.AIR.getDefaultState());
        }
        var stone=Blocks.STONE.getDefaultState();
        world.setBlockState(natural,stone);
        world.setBlockState(engineered,stone);
        ctx.assertTrue(HybridTerrainCommands.apply(world,engineered,engineered,false)==1,"author rigid stone from the same base material");
        var rigid=world.getBlockState(engineered);
        var lookup=world.getRegistryManager().getWrapperOrThrow(net.minecraft.registry.RegistryKeys.BLOCK);
        var encoded=net.minecraft.nbt.NbtHelper.fromBlockState(rigid);
        ctx.assertTrue(net.minecraft.nbt.NbtHelper.toBlockState(lookup,encoded).equals(rigid) && world.getBlockEntity(engineered)==null,
            "intact rigidity persists in the palette without a block entity");
        ctx.assertTrue(world.getBlockState(natural).equals(stone) && NaturalGeometry.applies(stone)
            && stone.getCollisionShape(world,natural).getBoundingBox().minX>.1
            && !NaturalGeometry.applies(rigid),"legacy stone remains smooth while the rigid palette bypasses smoothing");
        ctx.assertTrue(rigid.getCollisionShape(world,engineered).getBoundingBox().minX==0
            && rigid.getOutlineShape(world,engineered).getBoundingBox().maxX==1,"collision and outline use the full authored cube");
        ctx.assertTrue(rigid.isIn(net.minecraft.registry.tag.BlockTags.PICKAXE_MINEABLE)
            && rigid.getBlock().getPickStack(world,engineered,rigid).isOf(net.minecraft.item.Items.STONE),"material and tool identity");
        var pickaxe=new net.minecraft.item.ItemStack(net.minecraft.item.Items.DIAMOND_PICKAXE);
        var drops=net.minecraft.block.Block.getDroppedStacks(rigid,world,engineered,null,null,pickaxe);
        ctx.assertTrue(drops.size()==1 && drops.getFirst().isOf(net.minecraft.item.Items.COBBLESTONE),
            "the normal stone loot table still applies to authored geometry");

        var mask=MicroGrid.FULL ^ 1L;
        var damaged=CarvedBlock.replace(world,engineered,rigid,mask);
        ctx.assertTrue(damaged!=null && damaged.authoredRigid() && !damaged.organic()
            && damaged.source().equals(stone),"first carve preserves the hard policy and true drop material");
        var partialState=world.getBlockState(engineered);
        var copy=new CarvedBlockEntity(engineered,partialState);
        copy.read(damaged.createNbt(world.getRegistryManager()),world.getRegistryManager());
        ctx.assertTrue(copy.authoredRigid() && !copy.organic() && copy.mask()==mask,"damage NBT preserves the authored mode");
        var repeated=CarvedBlock.replace(world,engineered,partialState,MicroGrid.FULL ^ 2L);
        ctx.assertTrue(repeated!=null && repeated.authoredRigid() && repeated.mask()==(mask & ~2L),"recarving preserves both policy and damage");
        CarvedBlock.restore(world,engineered);
        ctx.assertTrue(world.getBlockState(engineered).equals(rigid) && world.getBlockEntity(engineered)==null,
            "restoring damage returns the same authored cube");
        ctx.complete();
    }

}
