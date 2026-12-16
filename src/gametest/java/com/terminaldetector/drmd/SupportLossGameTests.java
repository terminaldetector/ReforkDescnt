package com.terminaldetector.drmd;

import com.terminaldetector.drmd.physics.PhysicsProfileState;
import com.terminaldetector.drmd.hyrender.core.CellSnapshot;
import com.terminaldetector.drmd.hyrender.core.EditRequest;
import com.terminaldetector.drmd.world.micro.CarvedBlock;
import com.terminaldetector.drmd.world.micro.CarvedBlockEntity;
import net.minecraft.block.enums.SlabType;
import com.terminaldetector.drmd.world.enclave.OrbitalSurveyFixture;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodySpatialIndex;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.state.property.Properties;
import com.terminaldetector.drmd.world.geometry.HybridTerrain;
import net.minecraft.test.GameTest;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import com.terminaldetector.drmd.world.geometry.BoundedHybridShape;
import com.terminaldetector.drmd.world.geometry.HybridMesh;
import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import net.minecraftforge.gametest.GameTestPrefix;
import static com.terminaldetector.drmd.ForgeGameTests.EMPTY_STRUCTURE;

/** Only normal world edits and ticks. Never calls the queue or body integrator directly. */
@GameTestPrefix("drmd.supportlossgametests")
public final class SupportLossGameTests {
    @GameTest(templateName=EMPTY_STRUCTURE,batchId="support-tilted-roof",tickLimit=240)
    public void tiltedRoofSettlesOnFourPiersAndWakesWhenTheyAreRemoved(TestContext c) {
        var world=c.getWorld();
        var origin=new BlockPos(608000,163,65000);
        var chunks=new AiFixtureChunks(world,origin,1);
        var piers=java.util.List.of(origin,origin.east(4),origin.south(4),origin.south(4).east(4));
        BlockBodyEntity[] roof={null};
        long[] removed={-1};
        c.runAtEveryTick(()->{
            world.resetIdleTimeout();
            if(roof[0]==null) {
                if(!chunks.entityTicking(origin,origin.south(4).east(4)))return;
                for(var p:piers)world.setBlockState(p,Blocks.BEDROCK.getDefaultState(),2);
                var cells=new java.util.ArrayList<BlockBodyEntity.Cell>();
                for(int x=0;x<5;x++)for(int z=0;z<5;z++)
                    cells.add(new BlockBodyEntity.Cell(new BlockPos(x,0,z),Blocks.OAK_PLANKS.getDefaultState()));
                var q=new Quat(3.335218244730419e-5,3.374120073223589e-17,-.00010612362838560604,.9999999938127038);
                roof[0]=BlockBodyEntity.createLocal(world,cells,Vec3d.of(origin.up()).add(0,.005,0),q,Vec3d.ZERO,Vec3d.ZERO);
                roof[0].setPhysicsGravity(true);
                return;
            }
            var body=roof[0];
            double height=body.physicsCentre().y-origin.getY();
            if(removed[0]<0) {
                c.assertTrue(c.getTick()<220 && height>1.49,"roof did not settle: "+height);
                if(body.supportedTicks()<22)return;
                c.assertTrue(Math.abs(height-1.5)<.00001 && body.cells().size()==25,"grid changed on contact");
                for(var p:piers)world.setBlockState(p,Blocks.AIR.getDefaultState(),3);
                removed[0]=world.getTime();
                return;
            }
            if(world.getTime()-removed[0]<3)return;
            c.assertTrue(body.supportedTicks()==0 && height<1.4 && body.physics().linearVelocity().y()<0,
                    "removing support must wake the roof");
            body.discard();
            chunks.close();
            c.complete();
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="support-loss",tickLimit=240)
    public void aCutTransfersOnlyDisconnectedMaterialAndGravityMovesIt(TestContext c) {
        var world=c.getWorld();
        var roof=c.getAbsolutePos(new BlockPos(600000,100,65000));
        var pillar=roof.down();
        var other=pillar.east(8);
        var single=roof.west(12);
        var protectedCell=roof.north(12);
        var rebuilt=roof.south(12);
        var tree=roof.east(12);
        var chunks=new AiFixtureChunks(world,roof,1);
        long[] start={-1};
        c.runAtEveryTick(()->{
            world.resetIdleTimeout();
            if(start[0]<0){
                if(!chunks.entityTicking(roof,single,protectedCell,rebuilt,tree))return;
                c.assertTrue(PhysicsProfileState.expanded(world),"Expanded physics required");
                start[0]=world.getTime();
                for(var p:java.util.List.of(pillar,other,single.down(),protectedCell.down(),rebuilt.down(),tree.down())) {
                    world.setBlockState(p.down(),Blocks.BEDROCK.getDefaultState(),2);
                    world.setBlockState(p,Blocks.BRICKS.getDefaultState(),2);
                }
                for(int x=-8;x<=8;x++)for(int z=-8;z<=8;z++)
                    world.setBlockState(roof.add(x,0,z),((x&1)==0?Blocks.STONE:Blocks.OAK_PLANKS).getDefaultState(),2);
                world.setBlockState(single,Blocks.IRON_BLOCK.getDefaultState(),2);
                world.setBlockState(rebuilt,Blocks.GLASS.getDefaultState(),2);
                world.setBlockState(protectedCell,Blocks.BRICKS.getDefaultState(),2);
                world.setBlockState(protectedCell.up(),Blocks.CHEST.getDefaultState(),2);
                // The remaining anchor is reached through the storage block.
                world.setBlockState(protectedCell.up().north(),Blocks.BEDROCK.getDefaultState(),2);
                for(int y=0;y<4;y++)world.setBlockState(tree.up(y),Blocks.OAK_LOG.getDefaultState(),2);
                world.setBlockState(tree.up(4),Blocks.OAK_LEAVES.getDefaultState(),2);
                world.breakBlock(pillar,false);
                world.breakBlock(single.down(),false);
                world.breakBlock(protectedCell.down(),false);
                world.breakBlock(rebuilt.down(),false);
                world.setBlockState(rebuilt.down(),Blocks.BRICKS.getDefaultState(),2);
                world.setBlockState(tree.down(),Blocks.AIR.getDefaultState(),2);
                return;
            }
            long elapsed=world.getTime()-start[0];
            if(elapsed==8){
                c.assertTrue(world.getBlockState(roof).isOf(Blocks.STONE),"second pillar retains the roof");
                world.breakBlock(other,false);
            }
            if(elapsed<24)return;
            var bodies=BodySpatialIndex.query(world,new Box(roof).expand(25)).stream()
                .filter(BlockBodyEntity::physicsGravity).toList();
            String info=" elapsed="+elapsed+" sizes="+bodies.stream().map(b->b.cells().size()).toList();
            c.assertTrue(world.getBlockState(protectedCell).isOf(Blocks.BRICKS)
                &&world.getBlockEntity(protectedCell.up())!=null,"preserve container"+info);
            c.assertTrue(world.getBlockState(rebuilt).isOf(Blocks.GLASS),"replacement support retained"+info);
            for(int size:new int[]{1,5,289}) {
                var matches=bodies.stream().filter(b->b.cells().size()==size).toList();
                c.assertTrue(matches.size()==1,"one falling section of size "+size+info);
                double initial=roof.getY()+(size==5?2.5:.5);
                c.assertTrue(matches.getFirst().physicsCentre().y<initial-.15,"gravity lowered section "+size+info);
            }
            c.assertTrue(bodies.size()==3&&world.getBlockState(single).isAir()&&world.getBlockState(tree).isAir()
                &&world.getBlockState(tree.up(4)).isAir(),"single transfer of canopy and isolated block"+info);
            for(int x=-8;x<=8;x++)for(int z=-8;z<=8;z++)c.assertTrue(world.getBlockState(roof.add(x,0,z)).isAir(),"no static roof copies");
            System.out.println("SUPPORT_LOSS_PASS"+info);
            bodies.forEach(BlockBodyEntity::discard);
            chunks.close();
            c.complete();
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="support-branches",tickLimit=240)
    public void diagonalBranchesAndPlacedCrownsLoseOnlyTheirLastSupport(TestContext c) {
        var world=c.getWorld();
        var trunk=c.getAbsolutePos(new BlockPos(613000,135,65000));
        var branch=trunk.up(3).east();
        var adjacent=trunk.up(3).west();
        var trim=trunk.south(5);
        var chunks=new AiFixtureChunks(world,trunk,1);
        long[] start={-1};
        c.runAtEveryTick(()->{
            world.resetIdleTimeout();
            if(start[0]<0){
                if(!chunks.entityTicking(trunk,branch.east(),adjacent.west(),trim))return;
                start[0]=world.getTime();
                for(var p:java.util.List.of(trunk,trim)) {
                    world.setBlockState(p.down(2),Blocks.BEDROCK.getDefaultState(),2);
                    world.setBlockState(p.down(),Blocks.OAK_LOG.getDefaultState(),2);
                }
                for(int i=0;i<3;i++)world.setBlockState(trunk.up(i),Blocks.OAK_LOG.getDefaultState(),2);
                world.setBlockState(branch,Blocks.OAK_LOG.getDefaultState(),2);
                world.setBlockState(branch.east(),Blocks.OAK_LOG.getDefaultState(),2);
                world.setBlockState(adjacent,Blocks.OAK_LOG.getDefaultState(),2);
                world.setBlockState(adjacent.west(),Blocks.BEDROCK.getDefaultState(),2);
                var leaf=Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT,true);
                world.setBlockState(trim,Blocks.OAK_LOG.getDefaultState(),2);
                world.setBlockState(trim.up(),leaf,2);
                world.setBlockState(trim.up(2),leaf,2);
                world.breakBlock(trunk.down(),false);
                world.breakBlock(trim.down(),false);
                return;
            }
            if(world.getTime()-start[0]<18)return;
            c.assertTrue(world.getBlockState(trunk).isAir()&&world.getBlockState(branch).isAir()
                    &&world.getBlockState(branch.east()).isAir(),"diagonal fork left in the air");
            c.assertTrue(world.getBlockState(adjacent).isOf(Blocks.OAK_LOG),"standing log moved");
            c.assertTrue(world.getBlockState(trim.up(2)).isAir(),"persistent canopy left behind");
            var bodies=BodySpatialIndex.query(world,new Box(trunk).expand(30)).stream()
                    .filter(BlockBodyEntity::physicsGravity).toList();
            var cells=bodies.stream().flatMap(body->body.cells().stream()).toList();
            c.assertTrue(cells.stream().filter(cell->cell.state().isOf(Blocks.OAK_LOG)).count()==6
                    &&cells.stream().filter(cell->cell.state().isOf(Blocks.OAK_LEAVES)).count()==2,
                    "detached cells must transfer exactly once");
            bodies.forEach(BlockBodyEntity::discard);
            chunks.close();
            c.complete();
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="support-crown",tickLimit=240)
    public void decoratedTowersAndLargeCrownsFallAfterTheirLastRootIsCut(TestContext c) {
        var world=c.getWorld();
        var tree=c.getAbsolutePos(new BlockPos(610000,130,65000));
        var tower=tree.east(12);
        var chunks=new AiFixtureChunks(world,tree,1);
        long[] start={-1};
        c.runAtEveryTick(()->{
            world.resetIdleTimeout();
            if(start[0]<0){
                if(!chunks.entityTicking(tree.west(5),tree.south(5),tree.north(5),tower))return;
                start[0]=world.getTime();
                for(var p:java.util.List.of(tree,tower)) {
                    world.setBlockState(p.down(2),Blocks.BEDROCK.getDefaultState(),2);
                    world.setBlockState(p.down(),(p.equals(tree)?Blocks.OAK_LOG:Blocks.BRICKS).getDefaultState(),2);
                }
                for(int y=0;y<28;y++)world.setBlockState(tree.up(y),Blocks.OAK_LOG.getDefaultState(),2);
                // Eight diamond layers, each with 60 natural leaves. No random-tick decay required.
                for(int y=20;y<28;y++)for(int x=-5;x<=5;x++)for(int z=-5;z<=5;z++) {
                    int distance=Math.abs(x)+Math.abs(z);
                    if(distance==0||distance>5)continue;
                    world.setBlockState(tree.add(x,y,z),Blocks.OAK_LEAVES.getDefaultState()
                            .with(LeavesBlock.DISTANCE,distance),2);
                }
                for(int y=0;y<8;y++)world.setBlockState(tower.up(y),Blocks.BRICKS.getDefaultState(),2);
                world.setBlockState(tower.up(8),Blocks.TORCH.getDefaultState(),2);
                world.breakBlock(tree.down(),false);
                world.breakBlock(tower.down(),false);
                return;
            }
            if(world.getTime()-start[0]<24)return;
            var bodies=BodySpatialIndex.query(world,new Box(tree).expand(36)).stream()
                    .filter(BlockBodyEntity::physicsGravity).toList();
            var detail=" sizes="+bodies.stream().map(b->b.cells().size()).toList();
            c.assertTrue(bodies.size()==2 && bodies.stream().anyMatch(b->b.cells().size()==508
                    && b.cells().stream().filter(cell->cell.state().isOf(Blocks.OAK_LEAVES)).count()==480
                    && b.physicsAngularVelocity().lengthSquared()>1e-8),
                    "all 28 logs and 480 natural leaves transfer together"+detail);
            c.assertTrue(bodies.stream().anyMatch(b->b.cells().size()==8)
                    && world.getBlockState(tower.up(8)).isAir(),"a torch cannot suspend a wall"+detail);
            c.assertTrue(world.getBlockState(tree).isAir() && world.getBlockState(tree.up(27).west(5)).isAir()
                    && world.getBlockState(tower.up(7)).isAir(),"no static copies"+detail);
            System.out.println("SUPPORT_CROWN_PASS"+detail);
            bodies.forEach(BlockBodyEntity::discard);
            chunks.close();
            c.complete();
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="enclave-orbit",tickLimit=300)
    public void anImpactCanBeReportedAndInspectedOnlyOnce(TestContext c) {
        var herald = new BlockPos(1536072, 124, 1536072);
        var ground = herald.east(24);
        var chunks = new AiFixtureChunks(c.getWorld(), herald.east(12), 1);
        var survey = new OrbitalSurveyFixture(c, herald, ground);
        c.runAtEveryTick(() -> {
            c.getWorld().resetIdleTimeout();
            try {
                c.assertTrue(c.getTick() < 290, "timed out waiting for the orbital report or inspection");
                if (!chunks.entityTicking(herald, ground) || !survey.tick()) return;
                survey.close();
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                try { survey.close(); } finally { chunks.close(); }
                throw failure;
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="body-carry")
    public void carryAndRelease(TestContext c) {
        new BodyWorldAccessGameTests().emptyHandCarriesOnePhysicalOwnerAndReleasePreservesGravity(c);
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="high-rise",tickLimit=300)
    public void wholeBuildingAndBamboo(TestContext c) {
        var world=c.getWorld();
        var floor=c.getAbsolutePos(new BlockPos(602000,135,65000));
        var bamboo=floor.east(15);
        var chunks=new AiFixtureChunks(world,floor,1);
        long[] start={-1};
        int[] count={0};
        c.runAtEveryTick(()->{
            world.resetIdleTimeout();
            if(start[0]<0) {
                if(!chunks.entityTicking(floor.add(-10,0,-10),floor.add(10,0,10),bamboo))return;
                start[0]=world.getTime();
                for (int x=-10;x<=10;x++) for (int z=-10;z<=10;z++)
                    world.setBlockState(floor.add(x,-2,z),Blocks.BEDROCK.getDefaultState(),2);
                world.setBlockState(floor.down(),Blocks.BRICKS.getDefaultState(),2);
                // Eight storeys with slabs at each level and a hollow interior.
                for (int y=0;y<32;y++) for(int x=-10;x<=10;x++) for(int z=-10;z<=10;z++) {
                    if(y%4!=0 && Math.max(Math.abs(x),Math.abs(z))<10) continue;
                    world.setBlockState(floor.add(x,y,z),(y%4==0?Blocks.STONE:Blocks.BRICKS).getDefaultState(),2);
                    count[0]++;
                }
                // Rest the hatch on the top wall, not on an empty interior cell.
                world.setBlockState(floor.up(32).east(10), Blocks.SPRUCE_TRAPDOOR.getDefaultState(),2);
                world.setBlockState(bamboo.down(2),Blocks.BEDROCK.getDefaultState(),2);
                world.setBlockState(bamboo.down(),Blocks.DIRT.getDefaultState(),2);
                for(int i=0;i<7;i++)world.setBlockState(bamboo.up(i),Blocks.BAMBOO.getDefaultState(),2);
                var stem=world.getBlockState(bamboo).getCollisionShape(world,bamboo).getBoundingBox();
                c.assertTrue(stem.maxX-stem.minX>0 && stem.maxX-stem.minX<.3,"thin live bamboo collision");
                c.assertTrue(!Blocks.SUGAR_CANE.getDefaultState().getCollisionShape(world,bamboo).isEmpty(),
                        "sugar cane has a collision volume in Expanded");
                world.breakBlock(bamboo,false);
                world.breakBlock(floor.down(),false);
                return;
            }
            if(world.getTime()-start[0]<45)return;
            var bodies=BodySpatialIndex.query(world,new Box(floor).expand(64)).stream()
                    .filter(BlockBodyEntity::physicsGravity).toList();
            var blocks=bodies.stream().flatMap(b->b.cells().stream()).toList();
            var detail=" cells="+blocks.size()+" masonry="+count[0]+" sizes="+bodies.stream().map(b->b.cells().size()).toList();
            c.assertTrue(world.getBlockState(bamboo.down()).isOf(Blocks.DIRT),"root soil stays on its foundation"+detail);
            c.assertTrue(bodies.size()==2 && bodies.stream().anyMatch(b -> b.cells().size()==count[0]+1),
                    "one connected building, one detached stalk"+detail);
            c.assertTrue(blocks.stream().filter(p->p.state().isOf(Blocks.BAMBOO)).count()==6,"whole thin column"+detail);
            c.assertTrue(blocks.stream().filter(p->p.state().isOf(Blocks.STONE)||p.state().isOf(Blocks.BRICKS)).count()==count[0],
                    "every wall and floor cell moves exactly once"+detail);
            c.assertTrue(bodies.stream().anyMatch(b->b.cells().stream().anyMatch(p->p.state().isOf(Blocks.SPRUCE_TRAPDOOR)
                    && b.canUseLocalBlock(p.pos()))),"working trapdoor"+detail);
            c.assertTrue(world.getBlockState(floor).isAir()&&world.getBlockState(floor.east(10).up(31)).isAir(),
                    "a full column was transferred"+detail);
            var building=bodies.stream().filter(b->b.cells().size()==count[0]+1).findFirst().orElseThrow();
            // Use the centre rather than a particular local cell: the assembly origin may vary.
            double initialY=floor.getY()+(8*441*14.5+8*3*80*16.5+32.5)/5449.0;
            double drop=initialY-building.physicsCentre().y;
            c.assertTrue(drop>.8 && drop<1.2,"large body lands on its floor without tunneling, drop="+drop);
            System.out.println("HIGH_RISE_PASS"+detail+" drop="+drop);
            bodies.forEach(BlockBodyEntity::discard);
            chunks.close();
            c.complete();
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="support-wet-contact",tickLimit=400)
    public void waterInAMissingBearingPatchNeverSuspendsAMasonryLoad(TestContext c) {
        var world = c.getWorld();
        var slab = c.getAbsolutePos(new BlockPos(608096,141,65000));
        var carved = slab.east(4);
        var retained = slab.west(4);
        var dry = slab.west(8);
        var area = new Box(dry).union(new Box(carved)).expand(2);
        var chunks = new AiFixtureChunks(world,slab,1);
        var brick = Blocks.BRICKS.getDefaultState();
        var bottom = Blocks.STONE_SLAB.getDefaultState().with(Properties.SLAB_TYPE,SlabType.BOTTOM);
        var wetBottom = bottom.with(Properties.WATERLOGGED,true);
        var wetTop = wetBottom.with(Properties.SLAB_TYPE,SlabType.TOP);
        long[] start = {-1};
        c.runAtEveryTick(() -> {
            try {
                world.resetIdleTimeout();
                c.assertTrue(c.getTick()<395,"waiting for the loaded slab fixture");
                if (start[0]<0) {
                    if (!chunks.entityTicking(dry,retained,slab,carved)) return;
                    for (var at : java.util.List.of(dry,retained,slab,carved)) {
                        world.setBlockState(at.down(),Blocks.BEDROCK.getDefaultState(),2);
                        for (var side : Direction.Type.HORIZONTAL)
                            world.setBlockState(at.offset(side),Blocks.BEDROCK.getDefaultState(),2);
                        if (!at.equals(carved)) world.setBlockState(at,brick,2);
                        world.setBlockState(at.up(),brick,2);
                    }
                    world.setBlockState(slab,wetTop,2);
                    world.setBlockState(retained,wetTop,2);
                    var initial = new CellSnapshot(0x00ff_ffff_ffff_ffffL,9,90);
                    c.assertTrue(CarvedBlock.restoreRigid(world,carved,brick,initial),"real partial bearing");
                    world.setBlockState(carved,CarvedBlock.withFluid(world.getBlockState(carved),
                            Blocks.WATER.getDefaultState().getFluidState()),2);
                    start[0] = world.getTime();
                    return;
                }
                long elapsed = world.getTime()-start[0];
                if (elapsed==6) {
                    c.assertTrue(BodySpatialIndex.query(world,area).isEmpty()
                            && world.getBlockState(slab.up())==brick && world.getBlockState(carved.up())==brick,
                            "waterlogged upper face and the last eight patches initially hold both loads");
                    world.setBlockState(slab,wetBottom,2);
                    world.setBlockState(dry,bottom,2);
                    var edge = (CarvedBlockEntity)world.getBlockEntity(carved);
                    c.assertTrue(edge!=null && !edge.transferableRigid()
                            && edge.submit(new EditRequest(91,9,0x00ff_0000_0000_0000L,0)),
                            "take away the final bearing patches without draining the carrier");
                }
                if (elapsed<18) return;
                var bodies = BodySpatialIndex.query(world,area).stream().filter(BlockBodyEntity::physicsGravity).toList();
                c.assertTrue(bodies.size()==3 && bodies.stream().allMatch(body ->
                        body.cells().size()==1 && body.cells().getFirst().state()==brick),
                        "only the three disconnected bricks transfer once, bodies="+bodies.size());
                for (var at : java.util.List.of(dry,slab,carved)) {
                    c.assertTrue(world.getBlockState(at.up()).isAir() && bodies.stream().anyMatch(body ->
                            Math.abs(body.physicsCentre().x-(at.getX()+.5))<.5 && body.physicsCentre().y<at.getY()+1.4),
                            "the load falls into the actual gap above "+at);
                }
                c.assertTrue(world.getBlockState(dry)==bottom && world.getBlockState(slab)==wetBottom
                        && world.getBlockState(retained)==wetTop && world.getBlockState(retained.up())==brick
                        && world.getBlockEntity(carved) instanceof CarvedBlockEntity piece
                        && piece.mask()==0xffff_ffff_ffffL && !piece.transferableRigid()
                        && world.getFluidState(carved).isStill() && world.getFluidState(slab).isStill(),
                        "all supports, water and the uncut top-supported control remain in the world");
                System.out.println("SUPPORT_WET_CONTACT_PASS bodies=3 retained=1 wetMask=48/64");
                bodies.forEach(BlockBodyEntity::discard);
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                for (var body : BodySpatialIndex.query(world,area)) body.discard();
                chunks.close();
                throw failure;
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="support-wet-free",tickLimit=240)
    public void removingTheLastSideBraceReleasesBothWetOwnersButLeavesTheirWater(TestContext c) {
        var world=c.getWorld();
        var slab=c.getAbsolutePos(new BlockPos(608352,141,65000));
        var carved=slab.east(6);
        var area=new Box(slab).union(new Box(carved)).expand(5);
        var chunks=new AiFixtureChunks(world,slab,1);
        var brick=Blocks.BRICKS.getDefaultState();
        long[] start={-1};
        c.runAtEveryTick(()->{
            world.resetIdleTimeout();
            if(start[0]<0) {
                if (!chunks.entityTicking(slab,carved)) return;
                for (var at:java.util.List.of(slab,carved)) {
                    world.setBlockState(at.north(),Blocks.BEDROCK.getDefaultState(),2);
                    world.setBlockState(at.up(),brick,2);
                }
                world.setBlockState(slab,Blocks.STONE_SLAB.getDefaultState().with(Properties.SLAB_TYPE,SlabType.TOP)
                        .with(Properties.WATERLOGGED,true),2);
                c.assertTrue(CarvedBlock.restoreRigid(world,carved,brick,new CellSnapshot(~1L,9,90)),"wet masonry");
                world.setBlockState(carved,CarvedBlock.withFluid(world.getBlockState(carved),
                        Blocks.WATER.getDefaultState().getFluidState()),2);
                start[0]=world.getTime();
                return;
            }
            long elapsed=world.getTime()-start[0];
            if(elapsed==4) for(var at:java.util.List.of(slab,carved)) {
                c.assertTrue(world.getBlockState(at.up())==brick && world.getFluidState(at).isStill(),"anchored wet load");
                world.breakBlock(at.north(),false);
            }
            if(elapsed<16)return;
            var bodies=BodySpatialIndex.query(world,area);
            c.assertTrue(bodies.stream().flatMap(body->body.cells().stream())
                    .filter(cell->cell.state()==brick&&cell.cut()==null).count()==2,"two complete loads detach");
            for(var at:java.util.List.of(slab,carved)) {
                c.assertTrue(world.getBlockState(at).isOf(Blocks.WATER) && world.getFluidState(at).isStill()
                        && world.getBlockState(at.up()).isAir(),"retained native fluid and detached load at "+at);
                world.setBlockState(at,Blocks.AIR.getDefaultState(),2);
            }
            bodies.forEach(BlockBodyEntity::discard);
            chunks.close();
            c.complete();
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="support-mast",tickLimit=1250)
    public void anAnchorBeyondOneHullRetainsTheEntireMastUntilRemoved(TestContext c) {
        var world = c.getWorld();
        var base = new BlockPos(-6, 141, 1536092);
        var upperBrace = base.up(132);
        var area = new Box(base).union(new Box(upperBrace)).expand(1);
        var chunks = AiFixtureChunks.request(world, base, 1);
        long[] start = {-1};
        c.runAtEveryTick(() -> {
            try {
                world.resetIdleTimeout();
                c.assertTrue(c.getTick() < 1240, "waiting for split mast and ticking column");
                if (start[0] < 0) {
                    if (!chunks.entityTicking(base,upperBrace)) return;
                    var brick = Blocks.BRICKS.getDefaultState();
                    world.setBlockState(base.down(2),Blocks.BEDROCK.getDefaultState(),2);
                    world.setBlockState(base.down(),brick,2);
                    for (int y=0; y<132; y++) world.setBlockState(base.up(y),brick,2);
                    world.setBlockState(upperBrace,Blocks.BEDROCK.getDefaultState(),2);
                    var cut = com.terminaldetector.drmd.world.micro.CarvedBlock.replace(world,base.down(),brick,0xffffffffL);
                    c.assertTrue(cut != null && cut.transferableRigid(), "cut away upper half of lower support");
                    start[0] = world.getTime();
                    return;
                }
                var elapsed = world.getTime() - start[0];
                if (elapsed == 10) {
                    c.assertTrue(BodySpatialIndex.query(world,area).isEmpty(), "distant brace keeps all 132 blocks");
                    for (int y=0; y<132; y++) c.assertTrue(world.getBlockState(base.up(y)).isOf(Blocks.BRICKS),
                            "no premature transfer at " + y);
                    world.setBlockState(upperBrace,Blocks.AIR.getDefaultState(),3);
                }
                if (elapsed < 20) return;
                var bodies = BodySpatialIndex.query(world,area).stream().filter(BlockBodyEntity::physicsGravity).toList();
                var sizes = bodies.stream().map(body -> body.cells().size()).sorted().toList();
                c.assertTrue(sizes.equals(java.util.List.of(4,128)), "two gravity bodies, got " + sizes);
                for (int y=0; y<132; y++) c.assertTrue(world.getBlockState(base.up(y)).isAir(),
                        "no static duplicate at " + y);
                c.assertTrue(world.getBlockEntity(base.down()) instanceof com.terminaldetector.drmd.world.micro.CarvedBlockEntity piece
                        && piece.mask() == 0xffffffffL, "lower half stays on its own foundation");
                System.out.println("SUPPORT_MAST_PASS anchored=132 sizes=" + sizes + " retained=32/64");
                bodies.forEach(BlockBodyEntity::discard);
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                for (var body : BodySpatialIndex.query(world,area)) body.discard();
                chunks.close();
                throw failure;
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="support-rebrace",tickLimit=1250)
    public void aNewBraceStopsPendingSectionsUntilRemoved(TestContext c) {
        var world = c.getWorld();
        var base = new BlockPos(-7,141,1536262);
        var brace = base.up(132);
        var area = new Box(base).union(new Box(brace.add(1,0,1))).expand(2);
        var chunks = AiFixtureChunks.request(world,base,1);
        int[] moved = {-1};
        long[] heldSince = {-1};
        c.runAtEveryTick(() -> {
            try {
                world.resetIdleTimeout();
                c.assertTrue(c.getTick()<1240,"waiting for tower transfer");
                if (moved[0] < 0) {
                    if (!chunks.entityTicking(base,brace)) return;
                    world.setBlockState(base.down(),Blocks.BEDROCK.getDefaultState(),2);
                    for (var p : BlockPos.iterate(base,brace.add(1,-1,1)))
                        world.setBlockState(p,Blocks.BRICKS.getDefaultState(),2);
                    world.setBlockState(base.down(),Blocks.AIR.getDefaultState(),3);
                    moved[0] = 0;
                    return;
                }
                if (moved[0] == 0) {
                    if (!world.getBlockState(base).isAir()) return;
                    var first = BodySpatialIndex.query(world,area).stream().filter(BlockBodyEntity::physicsGravity).toList();
                    moved[0] = first.stream().mapToInt(body -> body.cells().size()).sum();
                    c.assertTrue(moved[0]>384 && moved[0]<=512,"first section within 128-block span");
                    first.forEach(BlockBodyEntity::discard);
                    world.setBlockState(brace,Blocks.BEDROCK.getDefaultState(),2);
                    heldSince[0] = world.getTime();
                    return;
                }
                long elapsed = world.getTime() - heldSince[0];
                if (elapsed == 12) {
                    int retained = 0;
                    for (var p : BlockPos.iterate(base,brace.add(1,-1,1)))
                        if (world.getBlockState(p).isOf(Blocks.BRICKS)) retained++;
                    c.assertTrue(retained + moved[0] == 528,"new brace holds every pending brick");
                    world.setBlockState(brace,Blocks.AIR.getDefaultState(),3);
                }
                if (elapsed < 13 || !world.getBlockState(brace.down()).isAir()) return;
                var last = BodySpatialIndex.query(world,area).stream().filter(BlockBodyEntity::physicsGravity).toList();
                int released = last.stream().mapToInt(body -> body.cells().size()).sum();
                c.assertTrue(released + moved[0] == 528,"each section transferred exactly once");
                System.out.println("SUPPORT_REBRACE_PASS first=" + moved[0] + " retained=" + released);
                last.forEach(BlockBodyEntity::discard);
                chunks.close();
                c.complete();
            } catch (Throwable failure) {
                for (var body : BodySpatialIndex.query(world,area)) body.discard();
                chunks.close();
                throw failure;
            }
        });
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="canopy-listeners")
    public void leafDecayUpdatesKeepTheirLiveShape(TestContext c) {
        var world=c.getWorld();
        var pos=c.getAbsolutePos(new BlockPos(4,5,4));
        var initial=Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.DISTANCE,1);
        world.setBlockState(pos.east(),initial,2);
        world.setBlockState(pos,initial,2);
        var shape=initial.getCollisionShape(world,pos);
        c.assertTrue(shape instanceof BoundedHybridShape && !shape.isEmpty(),"live canopy required");
        int updates=0;
        for(int i=1;i<=14;i++) {
            var previous=world.getBlockState(pos);
            var next=initial.with(LeavesBlock.DISTANCE,i%7+1).with(LeavesBlock.PERSISTENT,i>=7 && i<14);
            c.assertTrue(HybridTerrain.unchangedCanopy(world,previous,next),"same canopy despite decay");
            world.setBlockState(pos,next,2);
            c.assertTrue(world.getBlockState(pos)==next && next.getCollisionShape(world,pos)==shape,
                    "leaf state must update and retain the actual occupied volume");
            updates++;
        }
        for(var changed:java.util.List.of(initial.with(Properties.WATERLOGGED,true),
                Blocks.BIRCH_LEAVES.getDefaultState(),Blocks.OAK_LOG.getDefaultState(),Blocks.AIR.getDefaultState()))
            c.assertTrue(!HybridTerrain.unchangedCanopy(world,initial,changed),"provider change must be compared");
        world.setBlockState(pos,Blocks.AIR.getDefaultState(),2);
        c.assertTrue(world.getBlockState(pos).getCollisionShape(world,pos).isEmpty(),"removed leaves leave no collider");
        System.out.println("CANOPY_UPDATE_PASS updates="+updates+" waterSpeciesAndRemoval=true");
        c.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="fluid-boundary")
    public void fluidBoundaryMatchesExactTerrain(TestContext c) {
        var random=new java.util.Random(390);
        var ground=new HybridMesh.Block(-1L,true,false,true);
        var slab=VoxelShapes.cuboid(0,0,0,1,.5,1);
        int checks=0,warped=0;
        for(int i=0;i<40;i++) {
            var blocks=new java.util.ArrayList<HybridMesh.Block>();
            for(int j=0;j<27;j++)
                blocks.add(i==0 || j==13 || i>1 && random.nextBoolean() ? ground : HybridMesh.Block.AIR);
            if(i>1 && i%4==0)blocks.set(12,new HybridMesh.Block(random.nextLong(),true,false,true));
            var key=new HybridMesh.Neighbourhood(blocks);
            var fast=BoundedHybridShape.fluidBoundary(key);
            var exact=BoundedHybridShape.from(new HybridMesh(key));
            if(exact instanceof BoundedHybridShape)warped++;
            for(var d:Direction.values())for(var other:java.util.List.of(VoxelShapes.empty(),slab,VoxelShapes.fullCube())) {
                c.assertTrue(VoxelShapes.adjacentSidesCoverSquare(other,fast,d)==VoxelShapes.adjacentSidesCoverSquare(other,exact,d)
                        && VoxelShapes.adjacentSidesCoverSquare(fast,other,d)==VoxelShapes.adjacentSidesCoverSquare(exact,other,d)
                        && VoxelShapes.isSideCovered(other,fast,d)==VoxelShapes.isSideCovered(other,exact,d),
                        "fluid contact changed for neighbourhood "+i+" direction "+d);
                checks+=3;
            }
        }
        c.assertTrue(warped>0 && warped<40,"must exercise padded and canonical shapes");
        System.out.println("FLUID_BOUNDARY_PASS comparisons="+checks+" warped="+warped);
        c.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="folding-gate")
    public void aRayThroughAnOpenMovingGateBelongsToTheWallBehindIt(TestContext c) {
        var gate = Blocks.OAK_FENCE_GATE.getDefaultState().with(Properties.OPEN,true)
                .with(Properties.HORIZONTAL_FACING,Direction.SOUTH);
        var wall = BlockPos.ORIGIN.south(2);
        var rotation = com.terminaldetector.drmd.vendor.immptl.ImmPtlQuaternions.rotationByRadians(
                new com.terminaldetector.drmd.client.portal.PortalTransform.Vec3(1,2,3).normalized(),.52);
        var body = BlockBodyEntity.createLocal(c.getWorld(), java.util.List.of(
                new BlockBodyEntity.Cell(BlockPos.ORIGIN,gate),
                new BlockBodyEntity.Cell(wall,Blocks.BRICKS.getDefaultState())),
                Vec3d.of(c.getAbsolutePos(new BlockPos(6,4,6))), rotation, Vec3d.ZERO, Vec3d.ZERO);
        try {
            var access = new com.terminaldetector.drmd.world.contraption.BlockBodyWorldAccess(body);
            var start = body.localToWorld(new Vec3d(.5,.7,-1));
            var end = body.localToWorld(new Vec3d(.5,.7,4));
            c.assertTrue(body.canUseLocalBlock(BlockPos.ORIGIN), "a folded gate can be closed");
            c.assertTrue(access.raycastBlockBody(start,end).orElseThrow().localBlock().equals(wall),
                    "empty interval is not a grip or a hit");
            var side = access.raycastBlockBody(body.localToWorld(new Vec3d(.1,.7,-1)),
                    body.localToWorld(new Vec3d(.1,.7,4))).orElseThrow();
            c.assertTrue(side.localBlock().equals(BlockPos.ORIGIN),"the folded leaf remains physical");
            c.assertTrue(body.setLocalBlock(BlockPos.ORIGIN,gate.with(Properties.OPEN,false)),
                    "close folded gate in flight");
            c.assertTrue(access.raycastBlockBody(start,end).orElseThrow().localBlock().equals(BlockPos.ORIGIN),
                    "the occupant changes immediately with the collider");
        } finally { body.discard(); }
        c.complete();
    }

    @GameTest(templateName=EMPTY_STRUCTURE,batchId="supported-plate",tickLimit=300)
    public void widePlateWakesWhenFeetAreRemoved(TestContext c) {
        var world=c.getWorld();
        var shape=BoundedHybridShape.from(java.util.List.of(
                new HybridMesh.Bounds(-.125,0,0,.25,.75,1),
                new HybridMesh.Bounds(.75,0,0,1.125,.75,1)));
        var reference=shape.getBoundingBoxes().stream().map(b->b.offset(-16.5,523200.25,3.5)).toList();
        for(int pass=0;pass<2;pass++) {
            var moved=shape.offset(-16.5,523200.25,3.5);
            c.assertTrue(reference.equals(moved.getBoundingBoxes()) && moved.getBoundingBox().minX==-16.625,
                    "cold and warm translated terrain must preserve all boxes around the opening");
        }
        var origin=new BlockPos(605000,160,65000);
        var chunks=new AiFixtureChunks(world,origin.add(8,0,8),1);
        var piers=java.util.List.of(origin.add(1,0,1),origin.add(1,0,14),origin.add(14,0,1),origin.add(14,0,14));
        BlockBodyEntity[] plate={null};
        long[] removed={-1};
        c.runAtEveryTick(()->{
            world.resetIdleTimeout();
            if(plate[0]==null) {
                if(!chunks.entityTicking(origin,origin.add(15,0,15)))return;
                for(var p:piers)world.setBlockState(p,Blocks.IRON_BLOCK.getDefaultState(),2);
                var cells=new java.util.ArrayList<BlockBodyEntity.Cell>();
                for(int x=0;x<16;x++)for(int z=0;z<16;z++)
                    cells.add(new BlockBodyEntity.Cell(new BlockPos(x,0,z),Blocks.BRICKS.getDefaultState()));
                plate[0]=BlockBodyEntity.createLocal(world,cells,Vec3d.of(origin.up(2)),Quat.IDENTITY,Vec3d.ZERO,Vec3d.ZERO);
                plate[0].setPhysicsGravity(true);
                return;
            }
            var body=plate[0];
            double height=body.physicsCentre().y-origin.getY();
            if(removed[0]<0) {
                c.assertTrue(c.getTick()<275 && height>1.49,"plate did not balance, height="+height+" ticks="+body.supportedTicks());
                if(body.supportedTicks()<8)return;
                c.assertTrue(Math.abs(height-1.5)<.00001 && body.physics().angularMomentum().lengthSquared()==0,
                        "balanced load has no angular drift");
                for(var p:piers)world.setBlockState(p,Blocks.AIR.getDefaultState(),3);
                removed[0]=world.getTime();
                return;
            }
            if(world.getTime()-removed[0]<3)return;
            c.assertTrue(body.supportedTicks()==0 && height<1.4 && body.physics().linearVelocity().y()<0,
                    "removing support resumes gravity, height="+height);
            System.out.println("GRAVITY_SUPPORT_PASS cells=256 piers=4 balancedTicks=8 awake=true height="+height);
            body.discard();
            chunks.close();
            c.complete();
        });
    }
}
