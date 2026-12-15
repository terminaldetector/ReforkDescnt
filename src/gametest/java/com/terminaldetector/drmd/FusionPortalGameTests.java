package com.terminaldetector.drmd;

import com.terminaldetector.drmd.entity.*;
import com.terminaldetector.drmd.flight.FlightSystem;
import com.terminaldetector.drmd.weapon.core.*;
import com.terminaldetector.drmd.weapon.items.ModItems;
import com.terminaldetector.drmd.world.portal.mirror.*;
import net.minecraftforge.gametest.GameTestPrefix;
import net.minecraft.block.Blocks;
import net.minecraft.item.*;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.*;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.*;

@GameTestPrefix("drmd.fusionportalgametests")
public final class FusionPortalGameTests {
    @GameTest(templateName="drmd:portal_lab")
    public void mirrorAndPortalFramesUseVisibleBlockModels(TestContext c) {
        for(var block:new net.minecraft.block.Block[]{ModWorldBlocks.MIRROR,ModWorldBlocks.CHARGED_MIRROR,ModWorldBlocks.PORTAL_PANEL})
            c.assertTrue(block.getDefaultState().getRenderType()==net.minecraft.block.BlockRenderType.MODEL,"placed frame has a visible model: "+block);
        c.complete();
    }
    @GameTest(templateName="drmd:portal_lab")
    public void adjacentMirrorFramesJoinAndRestoreAfterRemovalOnAllFaces(TestContext c) {
        var world=c.getWorld();var origin=c.getAbsolutePos(new BlockPos(2,7,2));
        for(var block:new net.minecraft.block.Block[]{ModWorldBlocks.MIRROR,ModWorldBlocks.CHARGED_MIRROR})
        for(var facing:Direction.values()) {
            var direction=MirrorEdges.directions(facing)[1];var neighbour=origin.offset(direction);
            var state=block.getDefaultState().with(net.minecraft.state.property.Properties.FACING,facing);
            world.setBlockState(origin,state,3);world.setBlockState(neighbour,state,3);
            c.assertTrue(!world.getBlockState(origin).get(MirrorEdges.FRAME[1]),"shared edge removed "+facing);
            c.assertTrue(!world.getBlockState(neighbour).get(MirrorEdges.FRAME[0]),"reverse edge removed "+facing);
            world.setBlockState(neighbour,Blocks.AIR.getDefaultState(),3);
            c.assertTrue(world.getBlockState(origin).get(MirrorEdges.FRAME[1]),"frame restored after break "+facing);
            world.setBlockState(origin,Blocks.AIR.getDefaultState(),3);
        }
        c.complete();
    }
    @GameTest(templateName="drmd:portal_lab")
    public void linkedAndDifferentMirrorTypesKeepTheirOwnFrames(TestContext c) {
        var world=c.getWorld();var a=c.getAbsolutePos(new BlockPos(2,7,2));var b=a.east();
        world.setBlockState(a,ModWorldBlocks.MIRROR.getDefaultState(),3);
        world.setBlockState(b,ModWorldBlocks.CHARGED_MIRROR.getDefaultState(),3);
        c.assertTrue(world.getBlockState(a).get(MirrorEdges.FRAME[1]),"different materials retain frame");
        world.setBlockState(a,ModWorldBlocks.CHARGED_MIRROR.getDefaultState(),3);
        c.assertTrue(!world.getBlockState(a).get(MirrorEdges.FRAME[1]),"same materials join");
        world.setBlockState(b,world.getBlockState(b).with(ChargedMirrorBlock.LINKED,true),3);
        c.assertTrue(world.getBlockState(a).get(MirrorEdges.FRAME[1]),"portal does not join mirror");
        c.complete();
    }
    @GameTest(templateName="drmd:portal_lab")
    public void legacyDisconnectedFramesReconcileWithoutRebuildingTheWall(TestContext c) {
        var world=c.getWorld();var a=c.getAbsolutePos(new BlockPos(2,7,2));var b=a.east();
        world.setBlockState(a,ModWorldBlocks.MIRROR.getDefaultState(),net.minecraft.block.Block.NOTIFY_LISTENERS | net.minecraft.block.Block.FORCE_STATE);
        world.setBlockState(b,ModWorldBlocks.MIRROR.getDefaultState(),net.minecraft.block.Block.NOTIFY_LISTENERS | net.minecraft.block.Block.FORCE_STATE);
        c.assertTrue(world.getBlockState(a).get(MirrorEdges.FRAME[1]),"legacy state initially has its full frame");
        c.waitAndRun(2,()->{
            c.assertTrue(!world.getBlockState(a).get(MirrorEdges.FRAME[1]),"loaded wall is joined by native ticker");
            c.assertTrue(!world.getBlockState(b).get(MirrorEdges.FRAME[0]),"both legacy edges reconciled");
            c.complete();
        });
    }
    @GameTest(templateName="drmd:portal_lab")
    public void legacyCleanupDoesNotDiscardAnUnrelatedEntityWithAStoredUuid(TestContext c) {
        var world=c.getWorld();var entity=new net.minecraft.entity.decoration.ArmorStandEntity(world,0,0,0);
        world.spawnEntity(entity);
        LegacyPortalEntities.detach(world,entity.getUuid());
        c.assertTrue(!entity.isRemoved(),"migration only retires the owned external entity type");
        entity.discard();c.complete();
    }
    private record Pair(BlockPos near,BlockPos far,boolean panels) {}
    private Pair pair(TestContext c,boolean panels) {
        var w=c.getWorld();var near=c.getAbsolutePos(new BlockPos(4,6,10));var far=near.north(6);
        for(var p:BlockPos.iterate(far.add(-1,-1,-1),near.add(1,3,1)))w.setBlockState(p,Blocks.AIR.getDefaultState(),2);
        var block=panels?ModWorldBlocks.PORTAL_PANEL:ModWorldBlocks.CHARGED_MIRROR;
        w.setBlockState(near,block.getDefaultState().with(net.minecraft.state.property.Properties.FACING,Direction.NORTH),3);
        w.setBlockState(far,block.getDefaultState().with(net.minecraft.state.property.Properties.FACING,Direction.SOUTH),3);
        return new Pair(near,far,panels);
    }
    private boolean linked(TestContext c,Pair p) {
        if(p.panels())return c.getWorld().getBlockState(p.near()).get(PortalPanelBlock.LINKED)
                && c.getWorld().getBlockState(p.far()).get(PortalPanelBlock.LINKED);
        return c.getWorld().getBlockState(p.near()).get(ChargedMirrorBlock.LINKED)
                && c.getWorld().getBlockState(p.far()).get(ChargedMirrorBlock.LINKED);
    }
    private ServerPlayerEntity player(TestContext c,Pair p) {
        var player=c.createMockCreativeServerPlayerInWorld();
        var data=DescentPlayerData.get(player);FlightSystem.disable(player,data);
        data.setShipAttitude(0,0,1,0,1,0);
        player.setYaw(0);player.setPitch(0);player.setPosition(Vec3d.ofCenter(p.near().north(2)));
        return player;
    }
    @GameTest(templateName="drmd:portal_lab")
    public void placementAloneDoesNotActivateAPortalPair(TestContext c) {
        var p=pair(c,true);c.assertTrue(!linked(c,p),"placement alone leaves panels inactive");
        c.complete();
    }

    private void clickPanel(TestContext c, ServerPlayerEntity player, BlockPos anchor) {
        var world = c.getWorld();
        var facing = world.getBlockState(anchor).get(PortalPanelBlock.FACING);
        var normal = Vec3d.of(facing.getVector());
        var face = Vec3d.ofCenter(anchor).add(normal.multiply(.5));
        player.setPosition(face.add(normal.multiply(2)).add(player.getPos().subtract(player.getEyePos())));
        // Load the fixture's ray/shape halo independently of other GameTests.
        for (var point : new Vec3d[]{player.getEyePos(), Vec3d.ofCenter(anchor)}) {
            var at = BlockPos.ofFloored(point);
            for (int x=-1; x<=1; x++) for (int z=-1; z<=1; z++)
                world.getChunk((at.getX() >> 4) + x, (at.getZ() >> 4) + z);
        }
        var hit = new BlockHitResult(face, facing, anchor, false);
        var result = player.interactionManager.interactBlock(player, world, player.getMainHandStack(), Hand.MAIN_HAND, hit);
        c.assertTrue(result.isAccepted(), "ordinary block interaction reached the panel at " + anchor);
    }

    private void assertFree(TestContext c, BlockPos pos) {
        c.assertTrue(!c.getWorld().getBlockState(pos).get(PortalPanelBlock.LINKED)
                && c.getWorld().getBlockEntity(pos) instanceof PortalPanelBlockEntity panel
                && !panel.isLinked() && panel.getLinkPartnerPos() == null && panel.getLinkPartnerDim() == null,
                "no partial block or block entity link at " + pos);
    }

    @GameTest(templateName="drmd:portal_lab")
    public void twoClicksJoinWholeTileWallsAndRemovalOnlyUnlinksOneCell(TestContext c) {
        var p = pair(c, true);
        var world = c.getWorld();
        var player = player(c, p);
        try {
            var tile = ModWorldBlocks.PORTAL_TILE.getDefaultState();
            for (int x = 0; x < 2; x++) for (int y = 0; y < 2; y++) {
                world.setBlockState(p.near().add(x,y,0), tile.with(PortalPanelBlock.FACING, Direction.NORTH), 3);
                world.setBlockState(p.far().add(x,y,0), tile.with(PortalPanelBlock.FACING, Direction.SOUTH), 3);
            }
            var corner = p.near().west();
            world.setBlockState(corner, tile.with(PortalPanelBlock.FACING, Direction.EAST), 3);
            player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            clickPanel(c, player, p.near().east().up());
            clickPanel(c, player, p.far());
            assertFree(c, corner);
            for (int x = 0; x < 2; x++) for (int y = 0; y < 2; y++) {
                var a = p.near().add(x,y,0);
                var b = p.far().add(x,y,0);
                c.assertTrue(PortalPanelBlock.span(world.getBlockState(a)) == .5
                        && world.getBlockEntity(a) instanceof PortalPanelBlockEntity source
                        && world.getBlockEntity(b) instanceof PortalPanelBlockEntity target
                        && b.equals(source.getLinkPartnerPos()) && a.equals(target.getLinkPartnerPos()),
                        "the two clicks can address different corners of the walls");
            }
            world.setBlockState(p.near().east(), Blocks.AIR.getDefaultState(), 3);
            assertFree(c, p.far().east());
            c.assertTrue(linked(c, p), "removing one tile preserves the rest of the wall");
        } finally { player.discard(); }
        c.complete();
    }

    @GameTest(templateName="drmd:portal_lab")
    public void tileSelectionRejectsChangedGeometryAndSameStateReplacement(TestContext c) {
        var p = pair(c, true);
        var world = c.getWorld();
        var player = player(c, p);
        try {
            var tile = ModWorldBlocks.PORTAL_TILE.getDefaultState();
            var a = tile.with(PortalPanelBlock.FACING, Direction.NORTH);
            var b = tile.with(PortalPanelBlock.FACING, Direction.SOUTH);
            world.setBlockState(p.near(), a, 3);
            world.setBlockState(p.near().east(), a, 3);
            world.setBlockState(p.far(), b, 3);
            world.setBlockState(p.far().up(), b, 3);
            player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            clickPanel(c, player, p.near());
            clickPanel(c, player, p.far());
            assertFree(c, p.near());
            assertFree(c, p.far().up());
            world.setBlockState(p.far().up(), Blocks.AIR.getDefaultState(), 3);
            world.setBlockState(p.far().east(), b, 3);
            clickPanel(c, player, p.near());
            world.setBlockState(p.near().east(), Blocks.AIR.getDefaultState(), 3);
            world.setBlockState(p.near().east(), a, 3);
            clickPanel(c, player, p.far());
            for (var cell : new BlockPos[]{p.near(), p.near().east(), p.far(), p.far().east()}) assertFree(c, cell);
        } finally { player.discard(); }
        c.complete();
    }

    @GameTest(templateName="drmd:portal_lab")
    public void emptyHandLinksOnlyTheTwoClickedAnchors(TestContext c) {
        var p = pair(c, true);
        var player = player(c, p);
        var world = c.getWorld();
        try {
            var neighbour = p.near().east(4);
            world.setBlockState(neighbour, world.getBlockState(p.near()), 3);
            world.setBlockState(p.far(), world.getBlockState(p.far()).with(PortalPanelBlock.FACING, Direction.EAST), 3);
            world.setBlockState(p.far().east(2), Blocks.AIR.getDefaultState(), 3);
            player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            clickPanel(c, player, p.near());
            clickPanel(c, player, p.near());
            assertFree(c, p.near());
            clickPanel(c, player, p.far());
            c.assertTrue(linked(c, p), "perpendicular panels activate using empty-hand interactions");
            assertFree(c, neighbour);
            for (var at : new BlockPos[]{p.near(), p.far()}) {
                var other = at.equals(p.near()) ? p.far() : p.near();
                var panel = (PortalPanelBlockEntity)world.getBlockEntity(at);
                c.assertTrue(panel.isLinked() && other.equals(panel.getLinkPartnerPos())
                        && world.getRegistryKey().equals(panel.getLinkPartnerDim()), "reciprocal native link at " + at);
            }
            world.setBlockState(p.near(), Blocks.AIR.getDefaultState(), 3);
            assertFree(c, p.far());
        } finally { player.discard(); }
        c.complete();
    }

    @GameTest(templateName="drmd:portal_lab")
    public void sneakCancelsAndOrdinaryItemsAreNotConsumed(TestContext c) {
        var p = pair(c, true);
        var player = player(c, p);
        try {
            player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            clickPanel(c, player, p.near());
            player.setSneaking(true);
            clickPanel(c, player, p.near());
            player.setSneaking(false);
            clickPanel(c, player, p.far());
            assertFree(c, p.near());
            assertFree(c, p.far());
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.STICK, 3));
            clickPanel(c, player, p.near());
            c.assertTrue(linked(c, p) && player.getMainHandStack().getCount() == 3, "inert held item preserved");
        } finally { player.discard(); }
        c.complete();
    }

    @GameTest(templateName="drmd:portal_lab")
    public void selectionDoesNotFollowReplacementOrExpeditionSurvivor(TestContext c) {
        var p = pair(c, true);
        var player = player(c, p);
        var world = c.getWorld();
        try {
            player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            clickPanel(c, player, p.near());
            var original = world.getBlockState(p.near());
            world.setBlockState(p.near(), Blocks.AIR.getDefaultState(), 3);
            world.setBlockState(p.near(), original, 3);
            clickPanel(c, player, p.far());
            assertFree(c, p.near());
            assertFree(c, p.far());
            clickPanel(c, player, p.near());
            var survivor = (PortalPanelBlockEntity)world.getBlockEntity(p.near());
            var token = java.util.UUID.randomUUID();
            survivor.linkExpedition(token, p.far());
            survivor.clearLink();
            clickPanel(c, player, p.far());
            assertFree(c, p.near());
            assertFree(c, p.far());
            c.assertTrue(survivor.belongsToExpedition(token), "surviving expedition anchor keeps repair provenance");
        } finally { player.discard(); }
        c.complete();
    }

    @GameTest(templateName="drmd:portal_lab")
    public void panelUseHonoursToolsAndPermissionLoss(TestContext c) {
        var p = pair(c, true);
        var player = player(c, p);
        var world = c.getWorld();
        try {
            var hit = new BlockHitResult(Vec3d.ofCenter(p.near()), Direction.NORTH, p.near(), false);
            for (var item : new Item[]{ModWorldBlocks.MIRROR_LINKER_SAME_DIMENSION, ModWorldBlocks.PORTAL_PROJECTOR,
                    ModWorldBlocks.PORTAL_GUN, Items.STONE, Items.APPLE}) {
                player.setStackInHand(Hand.MAIN_HAND, new ItemStack(item));
                c.assertTrue(world.getBlockState(p.near()).onUse(world, player, hit) == net.minecraft.util.ActionResult.PASS,
                        "item interaction remains available for " + item);
            }
            player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            clickPanel(c, player, p.near());
            player.getAbilities().allowModifyWorld = false;
            clickPanel(c, player, p.far());
            assertFree(c, p.near());
            assertFree(c, p.far());
        } finally { player.getAbilities().allowModifyWorld = true; player.discard(); }
        c.complete();
    }

    private void clickRouter(TestContext c, ServerPlayerEntity player, BlockPos pos) {
        var face = Vec3d.ofCenter(pos).add(0, 0, -.5);
        player.setPosition(face.add(0, 0, -1).add(player.getPos().subtract(player.getEyePos())));
        var hit = new BlockHitResult(face, Direction.NORTH, pos, false);
        var result = player.interactionManager.interactBlock(player, c.getWorld(), player.getMainHandStack(), Hand.MAIN_HAND, hit);
        c.assertTrue(result.isAccepted(), "router accepted ordinary interaction");
    }

    @GameTest(templateName="drmd:portal_lab")
    public void routerStoresSwitchesAndDisconnectsOnlyItsOwnEndpoints(TestContext c) {
        var p = pair(c, true);
        var player = player(c, p);
        var world = c.getWorld();
        var alternate = p.far().east(4);
        var controller = alternate.south(4);
        try {
            world.setBlockState(alternate, world.getBlockState(p.far()), 3);
            for (int i=1; i<=3; i++) world.setBlockState(alternate.south(i), Blocks.AIR.getDefaultState(), 3);
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(ModWorldBlocks.PORTAL_ROUTER));
            clickPanel(c, player, p.near());
            clickPanel(c, player, p.far());
            clickPanel(c, player, alternate);
            assertFree(c, p.near());
            var state = ModWorldBlocks.PORTAL_ROUTER.getDefaultState();
            world.setBlockState(controller, state, 3);
            ModWorldBlocks.PORTAL_ROUTER.onPlaced(world, controller, state, player, player.getMainHandStack());
            c.assertTrue(linked(c, p), "first recorded exit activated on placement");
            assertFree(c, alternate);
            var router = world.getBlockEntity(controller);
            var tag = router.createNbt(world.getRegistryManager());
            router.read(tag, world.getRegistryManager());
            player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
            clickRouter(c, player, controller);
            assertFree(c, p.far());
            var source = (PortalPanelBlockEntity)world.getBlockEntity(p.near());
            c.assertTrue(alternate.equals(source.getLinkPartnerPos()) && p.near().equals(
                    ((PortalPanelBlockEntity)world.getBlockEntity(alternate)).getLinkPartnerPos()),
                    "reload retained the second exit and reciprocal routing");
            c.assertTrue(!source.toInitialChunkDataNbt(world.getRegistryManager()).contains("portalAddress"),
                    "private address is not in client data");
            player.setSneaking(true);
            clickRouter(c, player, controller);
            assertFree(c, p.near());
            assertFree(c, alternate);
            player.setSneaking(false);
            var old = world.getBlockState(p.far());
            world.setBlockState(p.far(), Blocks.AIR.getDefaultState(), 3);
            world.setBlockState(p.far(), old, 3);
            clickRouter(c, player, controller);
            assertFree(c, p.far());
            c.assertTrue(alternate.equals(source.getLinkPartnerPos()), "replacement skipped even at the same address coordinates");
            world.setBlockState(controller, Blocks.AIR.getDefaultState(), 3);
            assertFree(c, p.near());
            assertFree(c, alternate);
        } finally { player.discard(); }
        c.complete();
    }
    @GameTest(templateName="drmd:portal_lab",tickLimit=200)
    public void oneMinimumFusionShotActivatesBothPanelsAfterSwitchingWeapons(TestContext c) {
        var p=pair(c,true);var player=player(c,p);
        var desired=Vec3d.ofCenter(p.near()).add(0,0,-2);
        var muzzle=WeaponCore.muzzleFor(player,"fusion",1);
        player.setPosition(player.getPos().add(desired.subtract(muzzle)));
        var stack=new ItemStack(ModItems.FUSION);player.setStackInHand(Hand.MAIN_HAND,stack);
        ModItems.FUSION.onStoppedUsing(stack,c.getWorld(),player,ModItems.FUSION.getMaxUseTime(stack,player));
        player.setStackInHand(Hand.MAIN_HAND,ItemStack.EMPTY);
        awaitOutcome(c,player,()->linked(c,p),"one minimum-charge Fusion hit powers both ends even after a weapon switch");
    }
    @GameTest(templateName="drmd:portal_lab",tickLimit=200)
    public void fusionProjectileKeepsActivationAndOwnerAfterNbtReload(TestContext c) {
        var p=pair(c,false);var player=player(c,p);
        var original=new ProjectileEntity(ModEntities.PROJECTILE,c.getWorld());
        original.setOwner(player);original.setFusionPortalCharge(true);original.setLifeTicks(100);
        original.setPosition(Vec3d.ofCenter(p.near()).add(0,0,-2));original.setVelocity(0,0,3);
        var nbt=new NbtCompound();original.writeNbt(nbt);
        var restored=new ProjectileEntity(ModEntities.PROJECTILE,c.getWorld());restored.readNbt(nbt);
        c.getWorld().spawnEntity(restored);
        awaitOutcome(c,player,()->linked(c,p),"restored Fusion projectile powers charged mirrors without a key");
    }
    @GameTest(templateName="drmd:portal_lab",tickLimit=200)
    public void holdingFusionDoesNotTurnAnotherProjectileIntoAnActivationShot(TestContext c) {
        var p=pair(c,true);var player=player(c,p);player.setStackInHand(Hand.MAIN_HAND,new ItemStack(ModItems.FUSION));
        var shot=new ProjectileEntity(ModEntities.PROJECTILE,c.getWorld());shot.setOwner(player);shot.setLifeTicks(100);
        shot.setPosition(Vec3d.ofCenter(p.near()).add(0,0,-2));shot.setVelocity(0,0,3);c.getWorld().spawnEntity(shot);
        awaitOutcome(c,player,()->{
            if(!shot.isRemoved() && shot.age<5)return false;
            c.assertTrue(!linked(c,p),"activation comes from the fired weapon, not the current hand");return true;
        },"ordinary projectile must actually tick or hit before checking non-activation");
    }
    /** Chunk activation is asynchronous: observe the outcome rather than five global ticks. */
    private void awaitOutcome(TestContext c,ServerPlayerEntity player,java.util.function.BooleanSupplier outcome,String message) {
        boolean[] finished={false};
        Runnable cleanup=()->{
            for(var shot:c.getWorld().getEntitiesByClass(ProjectileEntity.class,player.getBoundingBox().expand(32),s->s.getOwnerLiving()==player))shot.discard();
            player.discard();
        };
        for(int tick=1;tick<199;tick++)c.runAtTick(tick,()->{
            if(finished[0])return;
            try {
                if(!outcome.getAsBoolean())return;
                finished[0]=true;cleanup.run();c.complete();
            } catch(Throwable failure){finished[0]=true;cleanup.run();throw failure;}
        });
        c.runAtTick(199,()->{
            if(!finished[0])try {c.assertTrue(false,message);} finally {cleanup.run();}
        });
    }

    @GameTest(templateName="drmd:portal_lab")
    public void fusionDoesNotLinkThroughWallsOrWithoutModificationPermission(TestContext c) {
        var p=pair(c,true);var player=player(c,p);var w=c.getWorld();
        w.setBlockState(p.near().north(3),Blocks.STONE.getDefaultState(),2);
        c.assertTrue(!FusionPortalActivation.activate(w,p.near(),Direction.NORTH,player) && !linked(c,p),"wall stops pairing");
        w.setBlockState(p.near().north(3),Blocks.AIR.getDefaultState(),2);player.getAbilities().allowModifyWorld=false;
        c.assertTrue(!FusionPortalActivation.activate(w,p.near(),Direction.NORTH,player) && !linked(c,p),"adventure permissions are respected");
        player.getAbilities().allowModifyWorld=true;player.discard();c.complete();
    }
    @GameTest(templateName="drmd:portal_lab")
    public void legacyKeyDoesNotActivateOrConsumeItself(TestContext c) {
        var p=pair(c,false);var player=player(c,p);var key=new ItemStack(ModWorldBlocks.MIRROR_LINKER_SAME_DIMENSION);
        player.setStackInHand(Hand.MAIN_HAND,key);
        var use=new ItemUsageContext(player,Hand.MAIN_HAND,new BlockHitResult(Vec3d.ofCenter(p.near()),Direction.NORTH,p.near(),false));
        key.getItem().useOnBlock(use);
        c.assertTrue(!linked(c,p) && key.getCount()==1,"legacy keys remain inert and are not consumed");player.discard();c.complete();
    }
    @GameTest(templateName="drmd:portal_lab")
    public void fusionRequiresTheFrontFaceAndRepeatedActivationIsIdempotent(TestContext c) {
        var p=pair(c,true);var player=player(c,p);var w=c.getWorld();
        c.assertTrue(!FusionPortalActivation.activate(w,p.near(),Direction.SOUTH,player) && !linked(c,p),"back face is not an activation target");
        c.assertTrue(FusionPortalActivation.activate(w,p.near(),Direction.NORTH,player) && linked(c,p),"front face powers the pair");
        c.assertTrue(FusionPortalActivation.activate(w,p.near(),Direction.NORTH,player) && linked(c,p),"second impact preserves the active pair");
        c.assertTrue(((PortalPanelBlockEntity)w.getBlockEntity(p.near())).getLinkPartnerPos().equals(p.far()),"partner stays unchanged");
        player.discard();c.complete();
    }
}
