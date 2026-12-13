package com.terminaldetector.drmd;

import com.terminaldetector.drmd.client.portal.PortalTransform.Quat;
import com.terminaldetector.drmd.world.contraption.BlockBodyEntity;
import com.terminaldetector.drmd.world.contraption.BodyBlockInteraction;
import com.terminaldetector.drmd.world.micro.MicroGrid;
import com.terminaldetector.drmd.world.contraption.BodyBlockInteraction.Precision;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.Items;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

import java.util.List;

/** Exercise the actual edit packet path with a server player, including the survival tool charge. */
final class MovingPickChecks {
    private MovingPickChecks() {}

    static void verify(TestContext c, BlockPos at) {
        var world = c.getWorld();
        var local = BlockPos.ORIGIN.east();
        var cell = new BlockBodyEntity.Cell(local, Blocks.BRICKS.getDefaultState());
        var body = BlockBodyEntity.createLocal(world, List.of(cell), Vec3d.of(at),
                new Quat(0,1,0,0), new Vec3d(.1,0,0), Vec3d.ZERO);
        var player = c.createMockCreativeServerPlayerInWorld();
        try {
            player.changeGameMode(GameMode.SURVIVAL);
            DescentPlayerData.get(player).setEnabled(false);
            var pick = Items.IRON_PICKAXE.getDefaultStack();
            player.setStackInHand(Hand.MAIN_HAND,pick);
            body.tick();
            // Yaw 180° on the hull means a southward world ray enters its positive local Z face.
            var face = body.localToWorld(new Vec3d(1.375,.625,1));
            player.setPosition(face.add(0, player.getY()-player.getEyeY(), -2));
            player.setYaw(0);
            player.setPitch(0);
            var request = new BodyBlockInteraction.Edit(body.getUuid(),body.shapeRevision(),local,BodyBlockInteraction.CUT);
            player.setSneaking(false);
            c.assertTrue(!BodyBlockInteraction.receive(player,request), "standing cannot request a precision cut");
            player.setSneaking(true);
            var full = new BodyBlockInteraction.Edit(request.body(),request.revision(),local,BodyBlockInteraction.MINE);
            c.assertTrue(!BodyBlockInteraction.receive(player,full), "sneaking pick never starts whole-cell mining");
            c.assertTrue(BodyBlockInteraction.receive(player,request), "survival precision hit on a moving brick");
            c.assertTrue(!BodyBlockInteraction.receive(player,request), "stale precision request rejected");
            var cut = body.localCut(local);
            long expected = MicroGrid.clear(MicroGrid.FULL,1,2,3);
            c.assertTrue(cut != null && cut.mask() == expected && body.shapeRevision() > request.revision()
                    && body.getLocalBlock(local).isOf(Blocks.BRICKS), "one bit at the local ray entry, retaining brick");
            c.assertTrue(pick.getDamage() == 1 && world.getEntitiesByClass(ItemEntity.class,
                    new Box(at).expand(3), Entity::isAlive).isEmpty(), "one durability point and no whole block drops");
            System.out.println("HYRENDER_PICK_PASS local=1,2,3 remaining=63/64 survival=true durability=1 drops=0");
        } finally {
            player.discard();
            body.discard();
        }
        verifyPersonalFlight(c, at);
    }

    private static void verifyPersonalFlight(TestContext c, BlockPos at) {
        var world = c.getWorld();
        var dimension = world.getRegistryKey().getValue();
        var local = BlockPos.ORIGIN;
        var cell = new BlockBodyEntity.Cell(local, Blocks.OAK_PLANKS.getDefaultState());
        var body = BlockBodyEntity.createLocal(world, List.of(cell), Vec3d.of(at),
                new Quat(0,1,0,0), new Vec3d(.1,0,0), Vec3d.ZERO);
        var player = c.createMockCreativeServerPlayerInWorld();
        try {
            player.changeGameMode(GameMode.SURVIVAL);
            var data = DescentPlayerData.get(player);
            data.setEnabled(true);
            data.setShipAttitude(0,0,1,1,0,0); // rolled 90 degrees
            player.setYaw(180); // stale vanilla aim points away from the hull
            player.setPitch(0);
            player.setSneaking(false);
            var axe = Items.IRON_AXE.getDefaultStack();
            player.setStackInHand(Hand.MAIN_HAND,axe);
            body.tick();
            var face = body.localToWorld(new Vec3d(.375,.625,1));
            player.setPosition(face.add(0, player.getY()-player.getEyeY(), -2));
            var beforeTransfer = new Precision(dimension,true,data.portalEpoch(),body.getUuid(),local,body.shapeRevision());
            var request = new Precision(dimension,true,data.nextPortalEpoch(),body.getUuid(),local,body.shapeRevision());
            var buffer = new RegistryByteBuf(Unpooled.buffer(),world.getRegistryManager());
            try {
                for (var intent : List.of(request, new Precision(dimension,false,0,null,
                        new BlockPos(-78_123,523_287,-12_345),Long.MAX_VALUE))) {
                    Precision.CODEC.encode(buffer,intent);
                    c.assertTrue(Precision.CODEC.decode(buffer).equals(intent) && buffer.readableBytes()==0,
                            "flight ownership and cubic coordinates survive the wire");
                }
            } finally {
                buffer.release();
            }
            c.assertTrue(!BodyBlockInteraction.receivePrecision(player,beforeTransfer), "reject pre-portal intent");
            player.setStackInHand(Hand.MAIN_HAND,Items.IRON_PICKAXE.getDefaultStack());
            c.assertTrue(!BodyBlockInteraction.receivePrecision(player,request) && body.localCut(local)==null,
                    "a pickaxe must not shave planks");
            player.setStackInHand(Hand.MAIN_HAND,axe);
            c.assertTrue(BodyBlockInteraction.receivePrecision(player,request), "use server attitude for a rolled pilot");
            var immediate = new Precision(dimension,true,data.portalEpoch(),body.getUuid(),local,body.shapeRevision());
            c.assertTrue(!BodyBlockInteraction.receivePrecision(player,immediate), "fresh revision cannot bypass cooldown");
            var cut = body.localCut(local);
            c.assertTrue(cut!=null && cut.mask()==MicroGrid.clear(MicroGrid.FULL,1,2,3)
                    && axe.getDamage()==1 && world.getEntitiesByClass(ItemEntity.class,
                    new Box(at).expand(3), Entity::isAlive).isEmpty(),
                    "one quarter-cell at the rotated entry and one durability charge, no duplicate loot");
            System.out.println("HYRENDER_6DOF_PICK_PASS stalePortal=true roll=true axe=true cooldown=true cubicWire=true");
        } finally {
            player.discard();
            body.discard();
        }
    }
}
